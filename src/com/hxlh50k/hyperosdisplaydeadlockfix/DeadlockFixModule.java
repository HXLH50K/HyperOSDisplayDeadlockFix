package com.hxlh50k.hyperosdisplaydeadlockfix;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Fixes a 3-thread lock-order inversion deadlock in HyperOS 4 system_server:
 *
 *   A: WindowManagerGlobalLock -> DisplayManagerService$SyncRoot
 *        (DisplayContent.applySurfaceChangesTransaction -> setSceneMaxRefreshRate / setDisplayProperties)
 *   B: DisplayManagerService$SyncRoot -> DisplayBrightnessController.mLock
 *        (BrightnessSynchronizer -> DisplayManagerService.getBrightnessInternal -> getScreenBrightnessSettingConstrained)
 *   C: DisplayBrightnessController.mLock -> WindowManagerGlobalLock   [VIOLATION]
 *        (DisplayBrightnessController.updateBrightness -> AutomaticBrightnessControllerImpl.configure
 *         -> DisplayPowerControllerImpl.registerRotationWatcher -> WindowManagerService.watchRotation)
 *
 * By dispatching DisplayPowerControllerImpl.registerRotationWatcher(boolean) onto a dedicated
 * single-threaded background HandlerThread, edge C is executed without holding
 * DisplayBrightnessController.mLock, breaking the cycle while preserving strict FIFO ordering
 * and original idempotency checks.
 */
public final class DeadlockFixModule extends XposedModule {
    private static final String TAG = "HyperOSDisplayDeadlockFix";
    private static final String TARGET_CLASS = "com.android.server.display.DisplayPowerControllerImpl";
    private static final String TARGET_METHOD = "registerRotationWatcher";
    private static final String CALLER_CLASS = "com.android.server.display.AutomaticBrightnessControllerImpl";

    private final Object stateLock = new Object();
    private final WeakHashMap<Object, PendingState> pendingStates = new WeakHashMap<>();
    private final AtomicLong asyncExecCount = new AtomicLong(0);

    private volatile HandlerThread workerThread;
    private volatile Handler workerHandler;

    private static final class PendingState {
        boolean desiredEnabled;
        long requestedSeq;
        long appliedSeq;
        boolean scheduled;
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        try {
            ClassLoader cl = param.getClassLoader();
            if (cl == null) {
                logBoth(Log.WARN, "SystemServer classLoader is null; skipping hook.");
                return;
            }

            Class<?> dpcImplClass = Class.forName(TARGET_CLASS, false, cl);
            Method registerMethod = dpcImplClass.getDeclaredMethod(TARGET_METHOD, boolean.class);
            registerMethod.setAccessible(true);

            // Prevent ART from inlining registerRotationWatcher into its caller.
            deoptimizeCallerQuietly(cl, CALLER_CLASS, "setRotationListenerEnable", boolean.class);
            deoptimizeCallerQuietly(cl, CALLER_CLASS, "configure", int.class, float.class, int.class, int.class);

            HandlerThread ht = new HandlerThread("HyperOSRotationWatcherFix", Process.THREAD_PRIORITY_BACKGROUND);
            ht.setDaemon(true);
            ht.start();
            this.workerThread = ht;
            this.workerHandler = new Handler(ht.getLooper());

            XposedInterface.Invoker<?, Method> originInvoker =
                    getInvoker(registerMethod).setType(XposedInterface.Invoker.Type.ORIGIN);

            hook(registerMethod)
                    .setId("hyperos.display.async-rotation-watcher")
                    .intercept(chain -> {
                        if (Thread.currentThread() == workerThread) {
                            return chain.proceed();
                        }

                        Object controller = chain.getThisObject();
                        Object arg0 = chain.getArg(0);
                        if (controller == null || !(arg0 instanceof Boolean)) {
                            return chain.proceed();
                        }

                        boolean enable = (Boolean) arg0;
                        Handler handler = workerHandler;
                        if (handler == null) {
                            return chain.proceed();
                        }

                        boolean needPost = false;
                        PendingState state;
                        synchronized (stateLock) {
                            state = pendingStates.get(controller);
                            if (state == null) {
                                state = new PendingState();
                                pendingStates.put(controller, state);
                            }
                            state.desiredEnabled = enable;
                            state.requestedSeq++;
                            if (!state.scheduled) {
                                state.scheduled = true;
                                needPost = true;
                            }
                        }

                        if (needPost) {
                            final PendingState finalState = state;
                            boolean posted = handler.post(() -> drainState(controller, finalState, originInvoker));
                            if (!posted) {
                                synchronized (stateLock) {
                                    finalState.scheduled = false;
                                }
                                logBoth(Log.ERROR, "Failed to post async registerRotationWatcher; falling back to sync.");
                                return chain.proceed();
                            }
                        }
                        return null;
                    });

            logBoth(Log.INFO, "Installed async hook on " + TARGET_CLASS + "." + TARGET_METHOD + "(boolean)");
        } catch (Throwable t) {
            logBoth(Log.ERROR, "Failed to install hook (system boot unaffected): " + t);
            log(Log.ERROR, TAG, "Hook installation exception", t);
        }
    }

    private void drainState(
            Object controller,
            PendingState state,
            XposedInterface.Invoker<?, Method> originInvoker) {
        while (true) {
            final boolean targetEnabled;
            final long seq;
            synchronized (stateLock) {
                if (state.appliedSeq == state.requestedSeq) {
                    state.scheduled = false;
                    return;
                }
                targetEnabled = state.desiredEnabled;
                seq = state.requestedSeq;
            }

            try {
                originInvoker.invoke(controller, targetEnabled);
                long n = asyncExecCount.incrementAndGet();
                if (n <= 10 || (n % 50 == 0)) {
                    Log.i(TAG, "Async registerRotationWatcher(" + targetEnabled
                            + ") completed on " + Thread.currentThread().getName()
                            + " (count=" + n + ")");
                    if (n <= 3) {
                        log(Log.INFO, TAG, "Async registerRotationWatcher(" + targetEnabled
                                + ") verified (count=" + n + ")");
                    }
                }
            } catch (Throwable t) {
                Log.e(TAG, "Error in async registerRotationWatcher(" + targetEnabled + ")", t);
                log(Log.ERROR, TAG, "Error in async registerRotationWatcher(" + targetEnabled + ")", t);
                synchronized (stateLock) {
                    state.scheduled = false;
                }
                return;
            }

            synchronized (stateLock) {
                state.appliedSeq = seq;
            }
        }
    }

    private void deoptimizeCallerQuietly(ClassLoader cl, String className, String methodName, Class<?>... params) {
        try {
            Class<?> cls = Class.forName(className, false, cl);
            Method m = cls.getDeclaredMethod(methodName, params);
            boolean ok = deoptimize(m);
            Log.d(TAG, "deoptimize " + className + "." + methodName + " => " + ok);
        } catch (Throwable t) {
            Log.w(TAG, "Optional deoptimize skipped for " + className + "." + methodName + ": " + t);
        }
    }

    private void logBoth(int priority, String msg) {
        Log.println(priority, TAG, msg);
        try {
            log(priority, TAG, msg);
        } catch (Throwable ignored) {
        }
    }
}
