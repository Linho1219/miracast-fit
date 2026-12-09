package cc.linho.miracastfit;

import android.content.Context;
import android.graphics.PointF;
import android.provider.Settings;
import android.util.Log;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import io.github.libxposed.api.XposedModule;

public final class MirrorModule extends XposedModule {
    private static final String TAG = "MiracastFit";

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        try {
            Class<?> service = param.getClassLoader().loadClass("com.android.server.audio.AudioService");
            Field ctx = field(service, "mContext");
            hook(service.getDeclaredMethod("systemReady")).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    new MediaRoutePolicy((Context) ctx.get(chain.getThisObject())).start();
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    Log.w(TAG, "Could not initialize media routing", e);
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(TAG, "Unsupported audio framework", e);
        }
        try {
            ClassLoader loader = param.getClassLoader();
            Class<?> recorder = Class.forName("com.android.server.wm.ContentRecorder", false, loader);
            Field target = field(recorder, "mDisplayContent");
            Field recorded = field(recorder, "mRecordedWindowContainer");
            Class<?> display = target.getType();
            Method info = display.getDeclaredMethod("getDisplayInfo");
            info.setAccessible(true);
            Field type = field(info.getReturnType(), "type");
            Field uniqueId = field(info.getReturnType(), "uniqueId");
            Field sourceId = field(display, "mDisplayId");
            Field wm = field(display, "mWmService");
            Field context = field(wm.getType(), "mContext");
            Method scaling = recorder.getDeclaredMethod("computeScaling",
                    int.class, int.class, float.class, float.class, int.class, int.class,
                    float.class, float.class, PointF.class);

            // ART may inline this tiny method into either ROM caller.
            deoptimizeCaller(recorder, "updateMirroredSurface");
            try {
                deoptimizeCaller(Class.forName("com.android.server.wm.ContentRecorderImpl", false,
                        loader), "updateMirroredSurfaceWithRotation");
            } catch (ClassNotFoundException ignored) {
                // Optional vendor implementation.
            }
            hook(scaling).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    List<?> args = chain.getArgs();
                    int sw = (int) args.get(0), sh = (int) args.get(1);
                    int dw = (int) args.get(4), dh = (int) args.get(5);
                    if (sw <= sh || sh <= 0 || dw <= dh || dh <= 0) return result;
                    Object instance = chain.getThisObject();
                    Object source = recorded.get(instance);
                    if (!display.isInstance(source)) return result;
                    Object destination = target.get(instance);
                    Object di = info.invoke(destination);
                    String id = (String) uniqueId.get(di);
                    // Display.TYPE_WIFI is hidden in the public SDK.
                    if (type.getInt(di) != 3 || id == null || !id.startsWith("wifi:")) return result;
                    int sourceDisplayId = sourceId.getInt(source);
                    if (sourceDisplayId != 0) {
                        // MiLink runs the cast app on a separate display whose ID changes per session.
                        Object sourceInfo = info.invoke(source);
                        if (type.getInt(sourceInfo) != 5 // Display.TYPE_VIRTUAL
                                || !"com.milink.service".equals(field(sourceInfo.getClass(), "ownerPackageName").get(sourceInfo))
                                || !"com.miui.miracast_extended_screen".equals(field(sourceInfo.getClass(), "name").get(sourceInfo))) {
                            return result;
                        }
                    }
                    Context ctx = (Context) context.get(wm.get(destination));
                    if (Settings.Global.getInt(ctx.getContentResolver(), SettingsAppKt.MODE_KEY, 0) != 1) return result;
                    float cover = Math.max((float) dw / sw, (float) dh / sh);
                    ((PointF) args.get(8)).set(cover, cover);
                    Log.i(TAG, "Cover " + sw + "x" + sh + " -> " + dw + "x" + dh + " from display " + sourceDisplayId);
                } catch (Exception e) {
                    Log.w(TAG, "Could not adjust mirror scale", e);
                }
                return result;
            });
            Log.i(TAG, "Installed mirror scale hook");
        } catch (Exception | LinkageError e) {
            Log.w(TAG, "Unsupported display framework", e);
        }
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!"com.milink.service".equals(param.getPackageName())) return;
        try {
            new CastAudio(this, param.getClassLoader()).install();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(TAG, "Unsupported MiLink audio routing", e);
        }
    }

    private void deoptimizeCaller(Class<?> owner, String name) {
        for (Method method : owner.getDeclaredMethods()) {
            if (method.getName().equals(name)) deoptimize(method);
        }
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // Some fields are inherited from WindowContainer.
            }
        }
        throw new NoSuchFieldException(name);
    }
}
