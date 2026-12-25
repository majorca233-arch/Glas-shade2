package app.glass.hook;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class Hook implements IXposedHookLoadPackage {
    private static final String ACTION = "app.glass.hook.OPEN";
    private static final String BAR = "com.android.systemui.statusbar.phone.PhoneStatusBarView";
    private boolean tracking, sent, registered;
    private float startY;
    private boolean systemUiHooked;
    private int probes = 40;

    @Override
    public void handleLoadPackage(LoadPackageParam p) {
        XposedBridge.log("GlassHook 1.3: загружен в " + p.packageName + ", процесс " + p.processName);
        if (p.packageName.equals("app.glass")) hookGlass(p.classLoader);
        // на One UI 9 в основном процессе SystemUI пакет называется "system", поэтому смотрим на процесс
        if (p.processName.equals("com.android.systemui") && !systemUiHooked) {
            systemUiHooked = true;
            hookSystemUi();
        }
    }

    private void hookGlass(ClassLoader cl) {
        XposedHelpers.findAndHookMethod("app.glass.Shade", cl, "onListenerConnected", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (registered) return;
                final Object shade = param.thisObject;
                BroadcastReceiver receiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context c, Intent i) {
                        XposedBridge.log("GlassHook: GlassShade получил сигнал");
                        try {
                            Object current = XposedHelpers.getStaticObjectField(shade.getClass(), "instance");
                            if (current == null || (boolean) XposedHelpers.callMethod(current, "locked")) return;
                            XposedHelpers.callMethod(current, "show");
                            XposedHelpers.callMethod(current, "set", 0.02f);
                            XposedHelpers.callMethod(current, "settle", true);
                            setResultCode(Activity.RESULT_OK);
                        } catch (Throwable t) {
                            XposedBridge.log(t);
                        }
                    }
                };
                // только системные приложения с этим разрешением могут открыть шторку
                ((Context) shade).registerReceiver(receiver, new IntentFilter(ACTION),
                        "android.permission.STATUS_BAR_SERVICE", null, Context.RECEIVER_EXPORTED);
                registered = true;
                XposedBridge.log("GlassHook: GlassShade готов");
            }
        });
    }

    private void hookSystemUi() {
        XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                MotionEvent probe = (MotionEvent) param.args[0];
                View view = (View) param.thisObject;
                // диагностика: какие классы получают касание у верхнего края
                if (probes > 0 && probe.getActionMasked() == MotionEvent.ACTION_DOWN
                        && probe.getRawY() < 40 * view.getResources().getDisplayMetrics().density) {
                    probes--;
                    XposedBridge.log("GlassHook касание: " + view.getClass().getName());
                }
                if (!view.getClass().getName().equals(BAR)) return;
                View bar = (View) param.thisObject;
                MotionEvent e = (MotionEvent) param.args[0];
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    KeyguardManager km = bar.getContext().getSystemService(KeyguardManager.class);
                    // правая треть остаётся стоковой: там быстрые настройки
                    float width = bar.getResources().getDisplayMetrics().widthPixels;
                    tracking = !km.isKeyguardLocked() && e.getRawX() < width * 2 / 3;
                    sent = false;
                    startY = e.getRawY();
                }
                if (!tracking) return;
                float threshold = 20 * bar.getResources().getDisplayMetrics().density;
                if (!sent && action == MotionEvent.ACTION_MOVE && e.getRawY() - startY > threshold) {
                    sent = true;
                    XposedBridge.log("GlassHook: свайп пойман");
                    open(bar.getContext());
                }
                param.setResult(true);
            }
        });
        XposedBridge.log("GlassHook: SystemUI подключён");
    }

    private void open(final Context context) {
        Intent intent = new Intent(ACTION).setPackage("app.glass");
        context.sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                XposedBridge.log("GlassHook: ответ GlassShade " + getResultCode());
                if (getResultCode() == Activity.RESULT_OK) return;
                // GlassShade не ответил: открываем обычную шторку
                try {
                    Object statusBar = context.getSystemService("statusbar");
                    XposedHelpers.callMethod(statusBar, "expandNotificationsPanel");
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        }, null, Activity.RESULT_CANCELED, null, null);
    }
}
