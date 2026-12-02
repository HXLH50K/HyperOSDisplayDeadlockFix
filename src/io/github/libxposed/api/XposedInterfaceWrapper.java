package io.github.libxposed.api;

import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.ParcelFileDescriptor;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;

public abstract class XposedInterfaceWrapper implements XposedInterface {
    public XposedInterfaceWrapper() {}

    @Override public final int getApiVersion() { throw new UnsupportedOperationException(); }
    @Override public final String getFrameworkName() { throw new UnsupportedOperationException(); }
    @Override public final String getFrameworkVersion() { throw new UnsupportedOperationException(); }
    @Override public final long getFrameworkVersionCode() { throw new UnsupportedOperationException(); }
    @Override public final long getFrameworkProperties() { throw new UnsupportedOperationException(); }
    @Override public final ApplicationInfo getModuleApplicationInfo() { throw new UnsupportedOperationException(); }
    @Override public final SharedPreferences getRemotePreferences(String group) { throw new UnsupportedOperationException(); }
    @Override public final String[] listRemoteFiles() { throw new UnsupportedOperationException(); }
    @Override public final ParcelFileDescriptor openRemoteFile(String name) { throw new UnsupportedOperationException(); }
    @Override public final HookBuilder hook(Executable origin) { throw new UnsupportedOperationException(); }
    @Override public final HookBuilder hookClassInitializer(Class<?> origin) { throw new UnsupportedOperationException(); }
    @Override public final boolean deoptimize(Executable executable) { throw new UnsupportedOperationException(); }
    @Override public final <T> Invoker<T, Method> getInvoker(Method origin) { throw new UnsupportedOperationException(); }
    @Override public final <T> CtorInvoker<T> getInvoker(Constructor<T> origin) { throw new UnsupportedOperationException(); }
    @Override public final void log(int priority, String tag, String msg) { throw new UnsupportedOperationException(); }
    @Override public final void log(int priority, String tag, String msg, Throwable tr) { throw new UnsupportedOperationException(); }
}
