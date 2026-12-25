package app.glass.center;

import android.app.KeyguardManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class Hook implements IXposedHookLoadPackage {
    private boolean hooked, tracking, dragging;
    private float startY, lastY, speed;
    private Center center;

    @Override
    public void handleLoadPackage(LoadPackageParam p) {
        if (hooked || !"com.android.systemui".equals(p.processName)) return;
        hooked = true;
        XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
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
        XposedBridge.log("GlassCenter 0.1: SystemUI подключён");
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
