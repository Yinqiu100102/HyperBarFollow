package io.github.libxposed.api;

import java.lang.reflect.Executable;
import java.util.List;

/** 编译桩：运行时由 LSPosed 提供真实实现。 */
public interface XposedInterface {

    interface Chain {
        Executable getExecutable();
        Object getThisObject();
        List<Object> getArgs();
        Object proceed() throws Throwable;
    }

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

    HookBuilder hook(Executable origin);

    void log(int priority, String tag, String msg);

    void log(int priority, String tag, String msg, Throwable tr);
}
