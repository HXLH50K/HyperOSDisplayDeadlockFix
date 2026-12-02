package io.github.libxposed.api;

public interface XposedModuleInterface {
    interface ModuleLoadedParam {
        boolean isSystemServer();
        String getProcessName();
    }

    interface SystemServerStartingParam {
        ClassLoader getClassLoader();
    }

    interface PackageLoadedParam {}
    interface PackageReadyParam {}

    default void onModuleLoaded(ModuleLoadedParam param) {}
    default void onSystemServerStarting(SystemServerStartingParam param) {}
    default void onPackageLoaded(PackageLoadedParam param) {}
    default void onPackageReady(PackageReadyParam param) {}
}
