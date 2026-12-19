package io.github.libxposed.api;

/** 编译桩：运行时由 LSPosed 提供真实实现。 */
public interface XposedModuleInterface {

    interface ModuleLoadedParam {
        boolean isSystemServer();
        String getProcessName();
    }

    interface PackageLoadedParam {
        String getPackageName();
        android.content.pm.ApplicationInfo getApplicationInfo();
        boolean isFirstPackage();
        ClassLoader getDefaultClassLoader();
    }

    interface PackageReadyParam extends PackageLoadedParam {
        ClassLoader getClassLoader();
    }

    interface SystemServerStartingParam {
        ClassLoader getClassLoader();
    }

    default void onModuleLoaded(ModuleLoadedParam param) { }

    default void onPackageLoaded(PackageLoadedParam param) { }

    default void onPackageReady(PackageReadyParam param) { }

    default void onSystemServerStarting(SystemServerStartingParam param) { }
}
