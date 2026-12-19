package io.github.libxposed.api;

/** 编译桩：运行时由 LSPosed 提供真实实现（io.github.libxposed.api.XposedInterfaceWrapper）。 */
public abstract class XposedModule implements XposedInterface, XposedModuleInterface {

    public HookBuilder hook(java.lang.reflect.Executable origin) {
        return null;
    }

    public void log(int priority, String tag, String msg) { }

    public void log(int priority, String tag, String msg, Throwable tr) { }
}
