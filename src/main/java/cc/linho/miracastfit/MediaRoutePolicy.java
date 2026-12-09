package cc.linho.miracastfit;

import android.content.*;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.media.AudioAttributes;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.List;

/** Owns the temporary media strategy preference in system_server. */
final class MediaRoutePolicy implements DisplayManager.DisplayListener {
    static final String ROUTE_CHANGED = "cc.linho.miracastfit.MILINK_ROUTE_CHANGED";
    private static final int WFD_PROXY = 0x2000000, PREFERRED = 1, DISABLED = 2;
    private final Context context;
    private final DisplayManager displays;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Class<?> system = Class.forName("android.media.AudioSystem");
    private final Constructor<?> device = Class.forName("android.media.AudioDeviceAttributes")
            .getConstructor(int.class, String.class);
    private final Method displayType = Display.class.getMethod("getType");
    private final int strategy;
    private List<Object> previous = List.of();
    private Object owned;
    private boolean forcedApp;
    private boolean excludedProxy;
    private final Runnable reconcile = () -> update(false);

    MediaRoutePolicy(Context context) throws ReflectiveOperationException {
        this.context = context;
        displays = context.getSystemService(DisplayManager.class);
        Class<?> product = Class.forName("android.media.audiopolicy.AudioProductStrategy");
        AudioAttributes media = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
        Object entry = product.getMethod("getAudioProductStrategyForAudioAttributes", AudioAttributes.class, boolean.class)
                .invoke(null, media, false);
        if (entry == null) throw new IllegalStateException("No media strategy");
        strategy = (int) product.getMethod("getId").invoke(entry);
    }

    void start() {
        displays.registerDisplayListener(this, handler);
        context.getContentResolver().registerContentObserver(Settings.Global.getUriFor(SettingsAppKt.AUDIO_KEY),
                false, new ContentObserver(handler) {
                    @Override public void onChange(boolean self) { update(false); }
                });
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) { update(true); }
        }, new IntentFilter(ROUTE_CHANGED), "android.permission.MODIFY_AUDIO_ROUTING", handler, Context.RECEIVER_EXPORTED);
        handler.post(reconcile);
    }

    @Override public void onDisplayAdded(int id) { update(false); }
    @Override public void onDisplayRemoved(int id) { update(false); }
    @Override public void onDisplayChanged(int id) { handler.removeCallbacks(reconcile); handler.post(reconcile); }

    private List<Object> current(int role) throws ReflectiveOperationException {
        ArrayList<Object> list = new ArrayList<>();
        int status = (int) system.getMethod("getDevicesForRoleAndStrategy", int.class, int.class, List.class)
                .invoke(null, strategy, role, list);
        // HyperOS returns AUDIO_STATUS_ERROR with an empty list when no role is assigned.
        if (status != 0 && status != -2 && !(status == 1 && list.isEmpty())) throw new IllegalStateException("read media role: " + status);
        return list;
    }

    private void set(int role, List<Object> devices) throws ReflectiveOperationException {
        int result = devices.isEmpty()
                ? (int) system.getMethod("clearDevicesRoleForStrategy", int.class, int.class)
                        .invoke(null, strategy, role)
                : (int) system.getMethod("setDevicesRoleForStrategy", int.class, int.class, List.class)
                        .invoke(null, strategy, role, devices);
        if (result != 0) throw new IllegalStateException("set media role: " + result);
    }

    // Leave all local devices eligible, including devices connected during a cast.
    private void excludeProxy(Object proxy, boolean exclude, boolean refresh) throws ReflectiveOperationException {
        if (exclude) {
            List<Object> disabled = current(DISABLED);
            if (!disabled.contains(proxy)) {
                disabled.add(proxy);
                set(DISABLED, disabled);
                excludedProxy = true;
            } else if (refresh) {
                // Re-evaluate existing tracks after MiLink releases their UID route.
                set(DISABLED, disabled);
            }
        } else if (excludedProxy) {
            List<Object> disabled = current(DISABLED);
            if (disabled.contains(proxy)) {
                int result = (int) system.getMethod("removeDevicesRoleForStrategy", int.class, int.class, List.class)
                        .invoke(null, strategy, DISABLED, List.of(proxy));
                if (result != 0) throw new IllegalStateException("remove excluded proxy: " + result);
            }
            excludedProxy = false;
        }
    }
    private void update(boolean routeChanged) {
        try {
            boolean wifi = false, app = false;
            for (Display d : displays.getDisplays()) {
                int type = (int) displayType.invoke(d);
                wifi |= type == 3;
                app |= type == 5 && "com.miui.miracast_extended_screen".equals(d.getName());
            }
            int mode = Settings.Global.getInt(context.getContentResolver(), SettingsAppKt.AUDIO_KEY, 0);
            // Application casting already has a UID-specific remote path. Keep other apps local.
            Object proxy = device.newInstance(WFD_PROXY, "");
            boolean local = wifi && mode == 1;
            boolean remoteMirror = wifi && mode == 2 && !app;
            boolean releasingApp = forcedApp && (!wifi || !app || mode == 0);
            excludeProxy(proxy, local || (releasingApp && !remoteMirror), routeChanged);
            if (remoteMirror) {
                if (owned == null || routeChanged) {
                    List<Object> actual = current(PREFERRED);
                    if (owned == null || !actual.equals(List.of(owned))) previous = actual;
                    set(PREFERRED, List.of(proxy));
                    owned = proxy;
                }
            } else if (owned != null) {
                if (current(PREFERRED).equals(List.of(owned))) set(PREFERRED, previous);
                owned = null;
            }
            if (releasingApp && !local) excludeProxy(proxy, false, false);
            forcedApp = wifi && app && mode != 0;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w("MiracastFit", "Could not update media output", e);
        }
    }
}
