package io.github.libxposed.api;

import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.ParcelFileDescriptor;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

public interface XposedInterface {
    int API_101 = 101;
    int PRIORITY_DEFAULT = 50;
    int PRIORITY_HIGHEST = Integer.MAX_VALUE;
    int PRIORITY_LOWEST = Integer.MIN_VALUE;

    interface Chain {
        Object getThisObject();
        Object getArg(int index);
        List<Object> getArgs();
        Executable getExecutable();
        Object proceed() throws Throwable;
        Object proceed(Object[] args) throws Throwable;
        Object proceedWith(Object thisObject) throws Throwable;
        Object proceedWith(Object thisObject, Object[] args) throws Throwable;
    }

    @FunctionalInterface
    interface Hooker {
        Object intercept(Chain chain) throws Throwable;
    }

    interface HookHandle {
        Executable getExecutable();
        void unhook();
    }

    interface HookBuilder {
        HookBuilder setPriority(int priority);
        HookBuilder setId(String id);
        HookHandle intercept(Hooker hooker);
    }

    interface Invoker<T, U> {
        interface Type {
            final class Origin implements Type {
                public Origin() {}
            }

            Origin ORIGIN = new Origin();
        }

        Invoker<T, U> setType(Type type);
        Object invoke(Object thisObject, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException;
        Object invokeSpecial(Object thisObject, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException;
    }

    interface CtorInvoker<T> {}

    int getApiVersion();
    String getFrameworkName();
    String getFrameworkVersion();
    long getFrameworkVersionCode();
    long getFrameworkProperties();
    ApplicationInfo getModuleApplicationInfo();
    SharedPreferences getRemotePreferences(String group);
    String[] listRemoteFiles();
    ParcelFileDescriptor openRemoteFile(String name);

    HookBuilder hook(Executable origin);
    HookBuilder hookClassInitializer(Class<?> origin);
    boolean deoptimize(Executable executable);
    <T> Invoker<T, Method> getInvoker(Method origin);
    <T> CtorInvoker<T> getInvoker(Constructor<T> origin);

    void log(int priority, String tag, String msg);
    void log(int priority, String tag, String msg, Throwable tr);
}
