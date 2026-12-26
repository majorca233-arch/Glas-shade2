package app.glass.port;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.view.MotionEvent;
import android.view.HapticFeedbackConstants;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Rect;
import java.io.File;
import java.io.FileOutputStream;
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
    private Context host;
    private SharedPreferences prefs;
    private float shadeX, shadeY;
    private boolean hideStock, stockAtDown, fired;

    @Override public void initZygote(StartupParam p) { modulePath = p.modulePath; }

    @Override public void handleLoadPackage(LoadPackageParam p) {
        if (hooked || !"com.android.systemui".equals(p.processName)) return;
        hooked = true;
        XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                String name = param.thisObject.getClass().getName();
                if (name.endsWith(".NotificationShadeWindowView")) {
                    try { watch((ViewGroup) param.thisObject, (MotionEvent) param.args[0]); }
                    catch (Throwable t) { XposedBridge.log(t); }
                    return;
                }
                if (!name.equals("com.android.systemui.statusbar.phone.PhoneStatusBarView")) return;
                try {
                    if (touch((View) param.thisObject, (MotionEvent) param.args[0])) param.setResult(true);
                } catch (Throwable t) {
                    tracking = false;
                    XposedBridge.log(t);
                }
            }
        });
        XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchDraw", Canvas.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (hideStock && param.thisObject.getClass().getName().endsWith(".NotificationStackScrollLayout")) {
                    param.setResult(null);
                }
            }
        });
        XposedBridge.log("GlassPort 1.1: SystemUI подключён");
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

            prefs = base.getSharedPreferences("s", 0);
            listen(base);
            final AssetManager assets = (AssetManager) XposedHelpers.newInstance(AssetManager.class);
            XposedHelpers.callMethod(assets, "addAssetPath", modulePath);
            host = new ContextWrapper(base) {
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

    private int opt(String key, int def) { return prefs == null ? def : prefs.getInt(key, def); }

    private void haptic(View view) {
        if (opt("m_haptic", 1) == 1) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
    }

    /** Свайп вправо из пункта управления сразу открывает GlassShade, не дожидаясь стоковой шторки. */
    private void watch(ViewGroup window, MotionEvent e) {
        float density = window.getResources().getDisplayMetrics().density;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            shadeX = e.getRawX();
            shadeY = e.getRawY();
            stockAtDown = stockVisible(window);
            fired = false;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            window.postDelayed(() -> hideStock = false, 900);
        }
        if (action != MotionEvent.ACTION_MOVE || fired || stockAtDown || opt("m_replace", 1) == 0) return;
        float dx = e.getRawX() - shadeX, dy = Math.abs(e.getRawY() - shadeY);
        Context context = window.getContext();
        if (dx < 14 * density || dx < dy * 2
                || context.getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        if (created == null) start(context.getApplicationContext());
        if (XposedHelpers.getStaticObjectField(shadeClass, "instance") == null) return;
        hideStock = true;
        if (dx < 56 * density) return;
        fired = true;
        XposedHelpers.callMethod(context.getSystemService("statusbar"), "collapsePanels");
        haptic(window);
        XposedHelpers.callMethod(created, "show");
        XposedHelpers.callMethod(created, "set", 0.02f);
        XposedHelpers.callMethod(created, "settle", true);
    }

    private boolean stockVisible(View view) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() < 0.5f) return false;
        if (view.getClass().getName().endsWith(".NotificationStackScrollLayout")) {
            Rect r = new Rect();
            return view.getGlobalVisibleRect(r)
                    && r.width() > view.getResources().getDisplayMetrics().widthPixels / 2;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (stockVisible(group.getChildAt(i))) return true;
            }
        }
        return false;
    }

    /** Принимает настройки от экрана модуля и кладёт их туда, откуда читает GlassShade. */
    private void listen(final Context base) {
        base.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                try {
                    SharedPreferences.Editor edit = prefs.edit();
                    String key = i.getStringExtra("key");
                    if (key != null && key.equals("city")) {
                        edit.putString(key, i.getStringExtra("text")).remove("time").remove("temp");
                    } else if (key != null && (key.equals("liquid") || key.startsWith("w_"))) {
                        edit.putBoolean(key, i.getIntExtra("value", 0) == 1);
                    } else if (key != null && key.startsWith("m_")) {
                        edit.putInt(key, i.getIntExtra("value", 0));
                    } else if ("wall".equals(key)) {
                        File file = new File(base.getFilesDir(), "wall.png");
                        byte[] image = i.getByteArrayExtra("image");
                        if (image == null) file.delete();
                        else try (FileOutputStream out = new FileOutputStream(file)) { out.write(image); }
                    }
                    edit.apply();
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        }, new IntentFilter("app.glass.port.CONFIG"), Context.RECEIVER_EXPORTED);
    }

    private boolean touch(View bar, MotionEvent e) {
        float y = e.getRawY(), density = bar.getResources().getDisplayMetrics().density;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (created == null) start(bar.getContext().getApplicationContext());
            KeyguardManager km = bar.getContext().getSystemService(KeyguardManager.class);
            tracking = created != null && !km.isKeyguardLocked()
                    && XposedHelpers.getStaticObjectField(shadeClass, "instance") != null
                    && e.getRawX() < bar.getResources().getDisplayMetrics().widthPixels * opt("m_zone", 66) / 100f;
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
                haptic(bar);
                XposedHelpers.callMethod(created, "show");
            }
            if (dragging) {
                float height = ((Number) XposedHelpers.callMethod(created, "height")).floatValue();
                XposedHelpers.callMethod(created, "set", Math.min(1f, (y - startY) / height));
            }
        } else if (dragging && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            XposedHelpers.callMethod(created, "settle", speed >= -2 && y - startY > opt("m_distance", 80) * density);
        }
        return true;
    }
}
