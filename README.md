# HyperOS Display Deadlock Fix

LSPosed (libxposed API 101) module that fixes a 3-thread `system_server` Watchdog deadlock in HyperOS 4 (`OS4.0.0.14.XNCCNXM`, Xiaomi 14 `houji`, Android 17).

## Root Cause

In HyperOS 4 `/system_ext/framework/miui-services.jar`, `DisplayPowerControllerImpl.registerRotationWatcher(boolean)` is called synchronously while `PowerManagerService` holds `DisplayBrightnessController.mLock`, and directly invokes `WindowManagerService.watchRotation()` / `removeRotationWatcher()`, which acquires `WindowManagerGlobalLock`.

This violates AOSP's global lock order (`WindowManagerGlobalLock -> DisplayManagerService$SyncRoot -> DisplayBrightnessController.mLock`), creating a 3-thread deadlock cycle during screen on/off transitions with auto-brightness enabled:

1. `WindowManagerGlobalLock` → waits `DisplayManagerService$SyncRoot` (`DisplayContent.applySurfaceChangesTransaction` → `DisplayManagerServiceImpl.setSceneMaxRefreshRate`)
2. `DisplayManagerService$SyncRoot` → waits `DisplayBrightnessController.mLock` (`BrightnessSynchronizer.onDisplayChanged` → `DisplayManagerService.getBrightnessInternal`)
3. `DisplayBrightnessController.mLock` → waits `WindowManagerGlobalLock` (`AutomaticBrightnessControllerImpl.configure` → `DisplayPowerControllerImpl.registerRotationWatcher` → `WindowManagerService.watchRotation`)

## Fix

Hooks `com.android.server.display.DisplayPowerControllerImpl.registerRotationWatcher(boolean)` in `system_server` (`system` scope) and dispatches calls to the original implementation (`Invoker.Type.ORIGIN`) onto a dedicated single-threaded daemon `HandlerThread` (`HyperOSRotationWatcherFix`) with request coalescing.

- Original thread returns immediately without acquiring `WindowManagerGlobalLock`.
- Worker thread executes `watchRotation` / `removeRotationWatcher` serially without holding `DisplayBrightnessController.mLock`, preserving order and idempotency.
- Deoptimizes `AutomaticBrightnessControllerImpl.setRotationListenerEnable` and `configure` to prevent ART inlining.

## Safety & KernelSU Safe Mode

- Pure LSPosed module; does not modify or mount any system partition files.
- Entering KernelSU Safe Mode disables `zygisk_lsposed` and automatically disables this module.
- All hook installation and invocation paths are wrapped in `try/catch (Throwable)` so ROM updates cannot cause bootloops.

## Build

Requires JDK 17+ and Android SDK (`build-tools` 36.0.0, `platforms/android-36`):

```powershell
.\build.ps1
```

Output: `build\out\HyperOSDisplayDeadlockFix-v1.0.0.apk`

## Verification

After enabling in LSPosed (`system` scope) and rebooting, lock/unlock the screen and check:

```powershell
adb shell "su -c 'logcat -d -s HyperOSDisplayDeadlockFix:*'"
```
