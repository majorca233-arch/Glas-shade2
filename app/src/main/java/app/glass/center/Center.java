package app.glass.center;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.*;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.util.Arrays;

/** Окно центра уведомлений внутри SystemUI. */
class Center extends NotificationListenerService {
    private final Context context;
    private final WindowManager wm;
    private final float density;
    private Root root;
    private LinearLayout list;
    private ScrollView scroll;
    private boolean connected;

    Center(Context c) {
        context = c;
        wm = c.getSystemService(WindowManager.class);
        density = c.getResources().getDisplayMetrics().density;
        try {
            XposedHelpers.callMethod(this, "registerAsSystemService", c,
                    new ComponentName(c.getPackageName(), "GlassCenter"), -1);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        c.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) { remove(); }
        }, new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    @Override public void onListenerConnected() { connected = true; refresh(); }
    @Override public void onNotificationPosted(StatusBarNotification n) { refresh(); }
    @Override public void onNotificationRemoved(StatusBarNotification n) { refresh(); }

    private int dp(float v) { return (int) (v * density); }
    private int height() { return context.getResources().getDisplayMetrics().heightPixels + dp(100); }

    void show() {
        if (root != null) return;
        root = new Root(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0x59000000);
        root.setPadding(dp(14), dp(48), dp(14), dp(12));

        TextClock date = new TextClock(context);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        style(date, 20, 0xDDFFFFFF, "sans-serif-medium");
        date.setGravity(Gravity.CENTER);
        root.addView(date);
        TextClock clock = new TextClock(context);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        style(clock, 86, 0xFFFFFFFF, "sans-serif-light");
        clock.setGravity(Gravity.CENTER);
        root.addView(clock);

        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        View handle = new View(context);
        handle.setBackground(round(0xCCFFFFFF, 3));
        LinearLayout.LayoutParams h = new LinearLayout.LayoutParams(dp(130), dp(5));
        h.gravity = Gravity.CENTER_HORIZONTAL;
        h.topMargin = dp(10);
        root.addView(handle, h);

        // 2017 = TYPE_STATUS_BAR_SUB_PANEL, доступен только SystemUI
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, 2017,
                WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.setBlurBehindRadius(dp(40));
        lp.setFitInsetsTypes(0);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        root.setTranslationY(-height());
        wm.addView(root, lp);
        refresh();
    }

    void drag(float distance) {
        if (root != null) root.setTranslationY(Math.min(0, -height() + distance * 1.6f));
    }

    void settle(boolean open) {
        if (root == null) return;
        root.animate().translationY(open ? 0 : -height()).setDuration(320)
                .setInterpolator(new DecelerateInterpolator(2f))
                .withEndAction(open ? null : this::remove).start();
    }

    private void remove() {
        if (root == null) return;
        root.animate().cancel();
        wm.removeView(root);
        root = null;
        list = null;
    }

    private void refresh() {
        if (list == null) return;
        list.removeAllViews();
        try {
            StatusBarNotification[] all = connected ? getActiveNotifications() : null;
            if (all != null) {
                Arrays.sort(all, (a, b) -> Long.compare(b.getPostTime(), a.getPostTime()));
                for (StatusBarNotification n : all) card(n);
            }
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        if (list.getChildCount() == 0) {
            TextView empty = text("Нет уведомлений", 16, 0xAAFFFFFF, "sans-serif");
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(40), 0, 0);
            list.addView(empty);
        }
    }

    private void card(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence body = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0
                || (TextUtils.isEmpty(title) && TextUtils.isEmpty(body))) return;

        LinearLayout card = new LinearLayout(context);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable glass = round(0x38FFFFFF, 24);
        glass.setStroke(dp(1), 0x33FFFFFF);
        card.setBackground(glass);

        ImageView icon = new ImageView(context);
        try {
            icon.setImageDrawable(context.getPackageManager().getApplicationIcon(sbn.getPackageName()));
        } catch (Exception ignored) { }
        card.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(12), 0, 0, 0);
        LinearLayout head = new LinearLayout(context);
        TextView name = text(title, 15, 0xFFFFFFFF, "sans-serif-medium");
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(text(DateFormat.getTimeFormat(context).format(sbn.getPostTime()),
                12, 0x99FFFFFF, "sans-serif"));
        column.addView(head);
        TextView message = text(body, 14, 0xDDFFFFFF, "sans-serif");
        message.setMaxLines(3);
        message.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(message);
        card.addView(column, new LinearLayout.LayoutParams(0, -2, 1));

        card.setOnClickListener(v -> open(sbn));
        card.setOnTouchListener(new View.OnTouchListener() {
            float x0;
            boolean swiping;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x0 = e.getRawX(); swiping = false; }
                float dx = e.getRawX() - x0;
                if (!swiping && Math.abs(dx) > dp(12) && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    swiping = true;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    v.setPressed(false);
                    v.cancelLongPress();
                }
                if (!swiping) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    v.setTranslationX(dx);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                        && Math.abs(dx) > v.getWidth() / 3f && sbn.isClearable()) {
                    v.animate().translationX(Math.signum(dx) * v.getWidth() * 1.2f).alpha(0)
                            .withEndAction(() -> cancelNotification(sbn.getKey())).start();
                } else {
                    v.animate().translationX(0).start();
                }
                return true;
            }
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.bottomMargin = dp(9);
        list.addView(card, cp);
    }

    private void open(StatusBarNotification sbn) {
        PendingIntent intent = sbn.getNotification().contentIntent;
        if (intent == null) return;
        try {
            ActivityOptions options = ActivityOptions.makeBasic();
            options.setPendingIntentBackgroundActivityStartMode(1);
            intent.send(context, 0, null, null, null, null, options.toBundle());
            if ((sbn.getNotification().flags & Notification.FLAG_AUTO_CANCEL) != 0) {
                cancelNotification(sbn.getKey());
            }
            settle(false);
        } catch (Exception e) {
            XposedBridge.log(e);
        }
    }

    private TextView text(CharSequence value, int size, int color, String font) {
        TextView v = new TextView(context);
        v.setText(value);
        style(v, size, color, font);
        return v;
    }

    private void style(TextView v, int size, int color, String font) {
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Typeface.create(font, Typeface.NORMAL));
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    /** Свайп вверх закрывает панель, когда список долистан до конца. */
    private class Root extends LinearLayout {
        private float y0, x0;

        Root(Context c) { super(c); }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { y0 = e.getRawY(); x0 = e.getRawX(); }
            float dy = e.getRawY() - y0;
            return e.getActionMasked() == MotionEvent.ACTION_MOVE && dy < -dp(12)
                    && -dy > Math.abs(e.getRawX() - x0) && !scroll.canScrollVertically(1);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float dy = e.getRawY() - y0;
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) setTranslationY(Math.min(0, dy));
            if (e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL) Center.this.settle(dy > -dp(100));
            return true;
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) Center.this.settle(false);
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
    }
}
