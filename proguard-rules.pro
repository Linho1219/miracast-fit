# LSPosed loads this class by name from META-INF/xposed/java_init.list.
-keep class cc.linho.miracastfit.MirrorModule extends io.github.libxposed.api.XposedModule {
    public <init>();
    public void onPackageReady(...);
    public void onSystemServerStarting(...);
}
