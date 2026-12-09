package cc.linho.miracastfit;

import android.content.Context;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;

import java.lang.reflect.Method;

/** MiLink on OS4.0.8.0 uses the same per-package helper for route updates and teardown. */
final class CastAudio {
    private final MirrorModule module;
    private final Method route, start, status, application, displayType;
    private final ThreadLocal<Boolean> inSessionUpdate = new ThreadLocal<>();
    private Context context;
    private String activePackage;
    private boolean requested;
    private boolean replaying;

    CastAudio(MirrorModule module, ClassLoader loader) throws ReflectiveOperationException {
        this.module = module;
        Class<?> manager = loader.loadClass("com.milink.ui.feature.CastModeManager");
        start = manager.getDeclaredMethod("b", String.class, boolean.class);
        status = manager.getDeclaredMethod("G", int.class);
        route = loader.loadClass("com.milink.util.e1").getDeclaredMethod("y", String.class, boolean.class);
        route.setAccessible(true);
        application = loader.loadClass("com.milink.ui.MiLinkApplication").getDeclaredMethod("n");
        application.setAccessible(true);
        displayType = Display.class.getDeclaredMethod("getType");
    }

    void install() {
        for (Method caller : new Method[]{start, status}) {
            module.deoptimize(caller);
            module.hook(caller).intercept(chain -> {
                Boolean previous = inSessionUpdate.get();
                inSessionUpdate.set(true);
                try {
                    return chain.proceed();
                } finally {
                    inSessionUpdate.set(previous);
                }
            });
        }
        module.hook(route).intercept(chain -> {
            synchronized (this) {
                if (replaying) return chain.proceed();
                activePackage = null;
                if (!Boolean.TRUE.equals(inSessionUpdate.get())) {
                    Object result = chain.proceed();
                    notifySystem();
                    return result;
                }
                Object[] args = chain.getArgs().toArray();
                try {
                    observe();
                    if (args[0] != null && wifiDisplayConnected()) {
                        requested = (boolean) args[1];
                        activePackage = (String) args[0];
                        args[1] = effective();
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    Log.w("MiracastFit", "Could not select MiLink audio route", e);
                }
                Object result = chain.proceed(args);
                notifySystem();
                return result;
            }
        });
    }

    private boolean wifiDisplayConnected() throws ReflectiveOperationException {
        for (Display display : context.getSystemService(DisplayManager.class).getDisplays()) {
            if ((int) displayType.invoke(display) == 3) return true;
        }
        return false;
    }

    private boolean effective() {
        int mode = Settings.Global.getInt(context.getContentResolver(), SettingsAppKt.AUDIO_KEY, 0);
        return mode == 1 ? false : mode == 2 || requested;
    }

    private void observe() throws ReflectiveOperationException {
        if (context != null) return;
        Context app = (Context) application.invoke(null);
        app.getContentResolver().registerContentObserver(Settings.Global.getUriFor(SettingsAppKt.AUDIO_KEY),
                false, new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override public void onChange(boolean selfChange) { refresh(); }
                });
        context = app;
    }

    private void notifySystem() {
        if (context != null) context.sendBroadcast(new android.content.Intent(MediaRoutePolicy.ROUTE_CHANGED)
                .setPackage("android"));
    }

    private synchronized void refresh() {
        if (activePackage == null) return;
        try {
            if (!wifiDisplayConnected()) {
                activePackage = null;
                return;
            }
            replaying = true;
            route.invoke(null, activePackage, effective());
            notifySystem();
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w("MiracastFit", "Could not refresh MiLink audio route", e);
        } finally {
            replaying = false;
        }
    }
}
