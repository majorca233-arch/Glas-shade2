package app.glass.port;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import dalvik.system.InMemoryDexClassLoader;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.zip.ZipFile;

public class Hook implements IXposedHookZygoteInit, IXposedHookLoadPackage {
    private static String modulePath;
    private boolean hooked, tracking, dragging;
    private float startY, lastY, speed;
    private Class<?> shadeClass;
    private Object created;

    @Override public void initZygote(StartupParam p) { modulePath = p.modulePath; }

    @Override public void handleLoadPackage(LoadPackageParam p) {
        if (hooked || !"com.android.systemui".equals(p.processName)) return;
        hooked = true;
        XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!param.thisObject.getClass().getName()
                        .equals("com.android.systemui.statusbar.phone.PhoneStatusBarView")) return;
                try {
                    if (touch((View) param.thisObject, (MotionEvent) param.args[0])) param.setResult(true);
                } catch (Throwable t) {
                    tracking = false;
                    XposedBridge.log(t);
                }
            }
        });
        XposedBridge.log("GlassPort 1.0: SystemUI подключён");
    }

    /** Запускаем оригинальный класс Shade как системный слушатель уведомлений. */
    private void start(Context base) {
        try (ZipFile apk = new ZipFile(modulePath);
             InputStream in = apk.getInputStream(apk.getEntry("assets/glass.dex"))) {
            ByteArrayOutputStream dex = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) dex.write(buffer, 0, n);
            ClassLoader loader = new InMemoryDexClassLoader(ByteBuffer.wrap(dex.toByteArray()),
                    Context.class.getClassLoader());
            shadeClass = loader.loadClass("app.glass.Shade");

            final AssetManager assets = (AssetManager) XposedHelpers.newInstance(AssetManager.class);
            XposedHelpers.callMethod(assets, "addAssetPath", modulePath);
            Context host = new ContextWrapper(base) {
                @Override public AssetManager getAssets() { return assets; }
                @Override public Context getApplicationContext() { return this; }
            };
            created = XposedHelpers.newInstance(shadeClass);
            XposedHelpers.callMethod(created, "attachBaseContext", host);
            XposedHelpers.callMethod(created, "registerAsSystemService", host,
                    new ComponentName(base.getPackageName(), "app.glass.Shade"), -1);
            XposedBridge.log("GlassPort: шторка запущена");
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private boolean touch(View bar, MotionEvent e) {
        float y = e.getRawY(), density = bar.getResources().getDisplayMetrics().density;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (created == null) start(bar.getContext().getApplicationContext());
            KeyguardManager km = bar.getContext().getSystemService(KeyguardManager.class);
            tracking = created != null && !km.isKeyguardLocked()
                    && XposedHelpers.getStaticObjectField(shadeClass, "instance") != null
                    && e.getRawX() < bar.getResources().getDisplayMetrics().widthPixels * 2 / 3f;
            dragging = false;
            startY = lastY = y;
            speed = 0;
        }
        if (!tracking) return false;
        if (action == MotionEvent.ACTION_MOVE) {
            speed = y - lastY;
            lastY = y;
            if (!dragging && y - startY > 8 * density) {
                dragging = true;
                XposedHelpers.callMethod(created, "show");
            }
            if (dragging) {
                float height = ((Number) XposedHelpers.callMethod(created, "height")).floatValue();
                XposedHelpers.callMethod(created, "set", Math.min(1f, (y - startY) / height));
            }
        } else if (dragging && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            XposedHelpers.callMethod(created, "settle", speed >= -2 && y - startY > 80 * density);
        }
        return true;
    }
}
