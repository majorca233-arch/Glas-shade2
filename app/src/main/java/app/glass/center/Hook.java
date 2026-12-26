package app.glass.center;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class Hook implements IXposedHookLoadPackage {
    private boolean hooked, tracking, dragging;
    private float startY, lastY, speed, shadeX, shadeY;
    private Center center;
    private boolean hideStock;

    @Override
    public void handleLoadPackage(LoadPackageParam p) {
        if (hooked || !"com.android.systemui".equals(p.processName)) return;
        hooked = true;
        XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.thisObject.getClass().getName()
                        .equals("com.android.systemui.shade.NotificationShadeWindowView")) {
                    try {
                        shade((ViewGroup) param.thisObject, (MotionEvent) param.args[0]);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                    return;
                }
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
        XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchDraw", android.graphics.Canvas.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (hideStock && param.thisObject.getClass().getName().endsWith(".NotificationStackScrollLayout")) {
                    param.setResult(null);
                }
            }
        });
        XposedBridge.log("GlassCenter 0.5: SystemUI подключён");
    }

    // свайп вправо из пункта управления открывает стоковые уведомления: заменяем их своими
    private void shade(ViewGroup window, MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            shadeX = e.getRawX();
            shadeY = e.getRawY();
        }
        float moved = e.getRawX() - shadeX;
        // пока палец идёт вправо, стоковые карточки не рисуются, чтобы не мелькали
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !hideStock
                && moved > 16 * window.getResources().getDisplayMetrics().density
                && moved > Math.abs(e.getRawY() - shadeY) * 1.5f
                && !window.getContext().getSystemService(KeyguardManager.class).isKeyguardLocked()) {
            hideStock = true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            window.postDelayed(() -> hideStock = false, 900);
        }
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return;
        float dx = e.getRawX() - shadeX, dy = e.getRawY() - shadeY;
        float density = window.getResources().getDisplayMetrics().density;
        Context context = window.getContext();
        if (dx < 60 * density || dx < Math.abs(dy) * 1.5f
                || context.getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        window.postDelayed(() -> {
            try {
                boolean stock = visible(window);
                XposedBridge.log("GlassCenter: свайп в шторке, стоковые уведомления видны: " + stock);
                if (!stock) return;
                XposedHelpers.callMethod(context.getSystemService("statusbar"), "collapsePanels");
                if (center == null) center = new Center(context.getApplicationContext());
                center.open();
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
        }, 120);
    }

    private boolean visible(View view) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() < 0.5f) return false;
        if (view.getClass().getName().endsWith(".NotificationStackScrollLayout")) {
            Rect r = new Rect();
            return view.getGlobalVisibleRect(r)
                    && r.width() > view.getResources().getDisplayMetrics().widthPixels / 2;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (visible(group.getChildAt(i))) return true;
            }
        }
        return false;
    }

    private boolean touch(View bar, MotionEvent e) {
        float y = e.getRawY(), density = bar.getResources().getDisplayMetrics().density;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            KeyguardManager km = bar.getContext().getSystemService(KeyguardManager.class);
            // правая треть остаётся для пункта управления
            tracking = !km.isKeyguardLocked()
                    && e.getRawX() < bar.getResources().getDisplayMetrics().widthPixels * 2 / 3f;
            dragging = false;
            startY = lastY = y;
            speed = 0;
            if (tracking && center == null) center = new Center(bar.getContext().getApplicationContext());
        }
        if (!tracking) return false;
        if (action == MotionEvent.ACTION_MOVE) {
            speed = y - lastY;
            lastY = y;
            if (!dragging && y - startY > 8 * density) {
                dragging = true;
                center.show();
            }
            if (dragging) center.drag(y - startY);
        } else if (dragging && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            center.settle(action == MotionEvent.ACTION_UP && speed >= -2 && y - startY > 80 * density);
        }
        return true;
    }
}
