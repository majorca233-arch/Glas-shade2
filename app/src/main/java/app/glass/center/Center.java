package app.glass.center;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.*;
import android.app.WallpaperManager;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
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
    private FrameLayout shell;
    private float solid;
    private WindowManager.LayoutParams params;
    private android.content.SharedPreferences prefs;
    private int opt(String key, int def) { return prefs.getInt(key, def); }
    private android.animation.ValueAnimator fade;
    private final java.util.Set<String> expanded = new java.util.HashSet<>();
    private LinearLayout list;
    private ScrollView scroll;
    private boolean connected;
    private Bitmap wall, soft;
    private int wallId = -2;

    Center(Context c) {
        context = c;
        wm = c.getSystemService(WindowManager.class);
        density = c.getResources().getDisplayMetrics().density;
        prefs = c.getSharedPreferences("glass_center", 0);
        c.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                android.content.SharedPreferences.Editor edit = prefs.edit();
                for (String key : new String[]{"blur", "tint", "radius", "clock", "wallpaper", "buttons"}) {
                    if (i.hasExtra(key)) edit.putInt(key, Math.max(0, Math.min(100, i.getIntExtra(key, 0))));
                }
                edit.apply();
                wall = null;
                remove();
            }
        }, new IntentFilter("app.glass.center.CONFIG"), 2);
        try {
            XposedHelpers.callMethod(this, "registerAsSystemService", c,
                    new ComponentName(c.getPackageName(), "GlassCenter"), -1);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        c.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) { remove(); }
        }, closeFilter(), 2);
    }

    @Override public void onListenerConnected() { connected = true; refresh(); }
    @Override public void onNotificationPosted(StatusBarNotification n) { refresh(); }
    @Override public void onNotificationRemoved(StatusBarNotification n) { refresh(); }

    private static IntentFilter closeFilter() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        return filter;
    }
    private void solid(float to) {
        if (fade != null) fade.cancel();
        fade = android.animation.ValueAnimator.ofFloat(solid, to);
        fade.setDuration(280);
        fade.addUpdateListener(a -> {
            solid = (float) a.getAnimatedValue();
            if (root != null) root.invalidate();
        });
        fade.start();
    }
    // карточки «выпрыгивают» по очереди вслед за панелью
    private void pop() {
        if (root == null || list == null) return;
        float rest = Math.max(0, Math.min(1, -root.getTranslationY() / height()));
        int radius = (int) (dp(opt("blur", 40)) * (1 - rest));
        if (params != null && shell != null && Math.abs(params.getBlurBehindRadius() - radius) > 3) {
            params.setBlurBehindRadius(radius);
            wm.updateViewLayout(shell, params);
        }
        for (int i = 0; i < list.getChildCount(); i++) {
            View v = list.getChildAt(i);
            v.setTranslationY(rest * dp(45) * Math.min(i + 1, 6));
            v.setScaleX(1 - rest * 0.18f);
            v.setScaleY(1 - rest * 0.18f);
        }
    }
    private TextView circle(String label, int size, View.OnClickListener click) {
        TextView button = text(label, size / 3 + 3, 0xFFFFFFFF, "sans-serif");
        button.setGravity(Gravity.CENTER);
        GradientDrawable glass = round(0x40000000, size / 2);
        glass.setStroke(dp(1), 0x66FFFFFF);
        button.setBackground(glass);
        button.setOnClickListener(click);
        button.setOnTouchListener((v, e) -> {
            boolean down = e.getActionMasked() == MotionEvent.ACTION_DOWN
                    || e.getActionMasked() == MotionEvent.ACTION_MOVE;
            v.animate().scaleX(down ? 1.18f : 1).scaleY(down ? 1.18f : 1).setDuration(160).start();
            return false;
        });
        return button;
    }
    private boolean light;
    private void torch() {
        try {
            android.hardware.camera2.CameraManager cameras =
                    context.getSystemService(android.hardware.camera2.CameraManager.class);
            light = !light;
            cameras.setTorchMode(cameras.getCameraIdList()[0], light);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }
    private void camera() {
        try {
            context.startActivity(new Intent("android.media.action.STILL_IMAGE_CAMERA")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            remove();
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }
    private int dp(float v) { return (int) (v * density); }
    private int height() { return context.getResources().getDisplayMetrics().heightPixels + dp(100); }

    void show() {
        if (root != null) return;
        root = new Root(context);
        root.setOrientation(LinearLayout.VERTICAL);
        loadWallpaper();
        if (wall == null) root.setBackgroundColor(0x99000000);
        root.setWillNotDraw(false);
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
        int face = opt("clock", 0);
        style(clock, 92, 0xCCFFFFFF, face == 1 ? "serif" : face == 2 ? "sans-serif-medium" : "sans-serif-thin");
        clock.setShadowLayer(dp(16), 0, dp(3), 0x66000000);
        clock.setGravity(Gravity.CENTER);
        root.addView(clock);

        LinearLayout title = new LinearLayout(context);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(dp(6), dp(8), 0, dp(10));
        title.addView(text("Центр уведомлений", 21, 0xFFFFFFFF, "sans-serif-medium"),
                new LinearLayout.LayoutParams(0, -2, 1));
        title.addView(circle("✕", 30, v -> {
            try { cancelAllNotifications(); } catch (Throwable t) { XposedBridge.log(t); }
        }), new LinearLayout.LayoutParams(dp(30), dp(30)));
        root.addView(title);
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        final LinearLayout cards = list;
        scroll.setOnScrollChangeListener((v, a, b, c, d) -> {
            for (int i = 0; i < cards.getChildCount(); i++) cards.getChildAt(i).invalidate();
        });
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        if (opt("buttons", 1) == 1) {
            LinearLayout bottom = new LinearLayout(context);
            bottom.setPadding(dp(22), dp(8), dp(22), dp(6));
            bottom.addView(circle("🔦", 54, v -> torch()), new LinearLayout.LayoutParams(dp(54), dp(54)));
            bottom.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
            bottom.addView(circle("📷", 54, v -> camera()), new LinearLayout.LayoutParams(dp(54), dp(54)));
            root.addView(bottom);
        }
        // окно само забирает все касания, а панель двигается внутри него
        shell = new FrameLayout(context);
        shell.setClickable(true);
        shell.addView(root, new FrameLayout.LayoutParams(-1, -1));
        // 2009 = TYPE_KEYGUARD_DIALOG: выше приложений и шторки
        WindowManager.LayoutParams lp = params = new WindowManager.LayoutParams(-1, -1, 2009,
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.setFitInsetsTypes(0);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        root.setTranslationY(-height());
        wm.addView(shell, lp);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        refresh();
    }

    void drag(float distance) {
        if (root != null) move(Math.min(0, -height() + distance * 1.6f));
    }

    void settle(boolean open) {
        if (root == null) return;
        root.animate().translationY(open ? 0 : -height()).setDuration(420)
                .setUpdateListener(a -> { if (root != null) { root.invalidate(); pop(); } })
                .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.9f, 0.25f, 1.08f))
                .withEndAction(() -> { if (open) solid(opt("wallpaper", 1)); else remove(); }).start();
        if (!open) solid(0);
    }

    private void remove() {
        if (root == null) return;
        root.animate().cancel();
        wm.removeView(shell);
        shell = null;
        solid = 0;
        expanded.clear();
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
                java.util.Map<String, java.util.List<StatusBarNotification>> groups = new java.util.LinkedHashMap<>();
                for (StatusBarNotification n : all) {
                    if (valid(n)) groups.computeIfAbsent(n.getPackageName(), k -> new java.util.ArrayList<>()).add(n);
                }
                for (java.util.List<StatusBarNotification> group : groups.values()) group(group);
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

    private boolean valid(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        return (n.flags & Notification.FLAG_GROUP_SUMMARY) == 0
                && !(TextUtils.isEmpty(n.extras.getCharSequence(Notification.EXTRA_TITLE))
                && TextUtils.isEmpty(n.extras.getCharSequence(Notification.EXTRA_TEXT)));
    }

    private void group(java.util.List<StatusBarNotification> group) {
        StatusBarNotification first = group.get(0);
        String key = first.getPackageName();
        if (group.size() == 1) {
            card(first, () -> open(first));
        } else if (expanded.contains(key)) {
            CharSequence app = key;
            try {
                app = context.getPackageManager().getApplicationLabel(
                        context.getPackageManager().getApplicationInfo(key, 0));
            } catch (Exception ignored) { }
            TextView header = text(app + "  ·  Свернуть", 15, 0xFFFFFFFF, "sans-serif-medium");
            header.setPadding(dp(8), dp(8), dp(8), dp(10));
            header.setOnClickListener(v -> { expanded.remove(key); refresh(); });
            list.addView(header);
            for (StatusBarNotification n : group) card(n, () -> open(n));
        } else {
            View top = card(first, () -> { expanded.add(key); refresh(); });
            ((LinearLayout.LayoutParams) top.getLayoutParams()).bottomMargin = 0;
            TextView more = text("ещё " + (group.size() - 1), 11, 0xCCFFFFFF, "sans-serif");
            more.setGravity(Gravity.CENTER);
            more.setBackground(round(0x33FFFFFF, 12));
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, dp(18));
            under.setMargins(dp(20), dp(-2), dp(20), dp(11));
            list.addView(more, under);
        }
    }

    private View card(StatusBarNotification sbn, Runnable click) {
        Notification n = sbn.getNotification();
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence body = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        LinearLayout card = new Card();
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.addView(avatar(sbn), new LinearLayout.LayoutParams(dp(46), dp(46)));
        card.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(12), 0, 0, 0);
        LinearLayout head = new LinearLayout(context);
        TextView name = text(String.valueOf(title == null ? "" : title), 15, 0xFFFFFFFF, "sans-serif-medium");
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(text(age(sbn.getPostTime()),
                12, 0x99FFFFFF, "sans-serif"));
        column.addView(head);
        TextView message = text(String.valueOf(body == null ? "" : body), 14, 0xDDFFFFFF, "sans-serif");
        message.setMaxLines(3);
        message.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(message);
        card.addView(column, new LinearLayout.LayoutParams(0, -2, 1));

        card.setOnClickListener(v -> click.run());
        card.setOnTouchListener(new View.OnTouchListener() {
            float x0;
            boolean swiping;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x0 = e.getRawX(); swiping = false; }
                float dx = e.getRawX() - x0;
                if (!swiping && dx > dp(12) && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    swiping = true;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    v.setPressed(false);
                    v.cancelLongPress();
                }
                if (!swiping) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    v.setTranslationX(Math.max(0, dx));
                    v.invalidate();
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                        && dx > v.getWidth() / 3f && sbn.isClearable()) {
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
        return card;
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

    void open() {
        show();
        settle(true);
    }

    private void move(float y) {
        root.setTranslationY(y);
        root.invalidate();
        if (solid > 0 && (fade == null || !fade.isRunning())) solid(0);
        pop();
    }

    private String age(long time) {
        long minutes = (System.currentTimeMillis() - time) / 60000;
        if (minutes < 1) return "сейчас";
        if (minutes < 60) return minutes + " мин назад";
        return DateFormat.getTimeFormat(context).format(time);
    }

    private View avatar(StatusBarNotification sbn) {
        Drawable app = null, large = null;
        try {
            app = context.getPackageManager().getApplicationIcon(sbn.getPackageName());
            Icon icon = sbn.getNotification().getLargeIcon();
            if (icon != null) large = icon.loadDrawable(context);
        } catch (Exception ignored) { }
        FrameLayout box = new FrameLayout(context);
        ImageView main = new ImageView(context);
        main.setImageDrawable(large != null ? large : app);
        box.addView(main, new FrameLayout.LayoutParams(dp(42), dp(42)));
        if (large != null) {
            main.setScaleType(ImageView.ScaleType.CENTER_CROP);
            main.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setOval(0, 0, v.getWidth(), v.getHeight()); }
            });
            main.setClipToOutline(true);
            ImageView badge = new ImageView(context);
            badge.setImageDrawable(app);
            box.addView(badge, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.BOTTOM | Gravity.RIGHT));
        }
        return box;
    }

    private void loadWallpaper() {
        try {
            WallpaperManager manager = WallpaperManager.getInstance(context);
            int id = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            int w = context.getResources().getDisplayMetrics().widthPixels;
            int h = wm.getMaximumWindowMetrics().getBounds().height();
            if (wall != null && id == wallId && wall.getWidth() == w && wall.getHeight() == h) return;
            Drawable d = manager.getDrawable();
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            float scale = Math.max((float) w / d.getIntrinsicWidth(), (float) h / d.getIntrinsicHeight());
            int dw = Math.round(d.getIntrinsicWidth() * scale), dh = Math.round(d.getIntrinsicHeight() * scale);
            d = d.mutate();
            d.setBounds((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2);
            d.draw(new Canvas(b));
            Bitmap small = b;
            for (int i = 0; i < 4; i++) {
                small = Bitmap.createScaledBitmap(small, small.getWidth() / 2, small.getHeight() / 2, true);
            }
            wall = b;
            soft = small;
            wallId = id;
        } catch (Throwable t) {
            XposedBridge.log(t);
            wall = soft = null;
        }
    }

    private static RuntimeShader shader(String code) {
        try {
            return new RuntimeShader(code);
        } catch (Throwable t) {
            XposedBridge.log(t);
            return null;
        }
    }

    // край панели: пока она движется, обои преломляются как в линзе
    private static final String SHEET =
          "uniform shader img; uniform float2 size; uniform float lift; uniform float dp; uniform float solid;"
        + "half4 main(float2 p) {"
        + "  float rad = 1.0 + 56.0 * dp * lift;"
        + "  float2 q = float2(abs(p.x - size.x * 0.5), p.y) - float2(size.x * 0.5, size.y) + rad;"
        + "  float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rad;"
        + "  if (d > 0.0) return half4(0.0);"
        + "  float band = 80.0 * dp;"
        + "  float e = clamp(1.0 + d / band, 0.0, 1.0);"
        + "  float bend = e * e * lift;"
        + "  float2 uv = p - float2((p.x - size.x * 0.5) * 0.16 * bend, band * 0.8 * bend);"
        + "  half3 c = img.eval(uv).rgb * 0.82;"
        + "  float rim = smoothstep(-3.0 * dp, 0.0, d) * 0.7 + e * e * e * 0.28;"
        + "  float a = mix(0.12, 1.0, solid);"
        + "  half3 col = mix(half3(1.0), c, solid);"
        + "  return half4(min(col * a + rim * (1.0 - solid * 0.8), half3(1.0)), clamp(a + rim, 0.0, 1.0));"
        + "}";

    // карточка: размытые обои, преломление и цветная кайма у края, блик по диагонали
    private static final String CARD =
          "uniform shader img; uniform float2 size; uniform float2 at; uniform float dp; uniform float tint; uniform float radius;"
        + "half4 main(float2 p) {"
        + "  float rad = min(radius * dp, size.y * 0.5);"
        + "  float2 v = p - size * 0.5;"
        + "  float2 q = abs(v) - size * 0.5 + rad;"
        + "  float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rad;"
        + "  float a = clamp(0.5 - d, 0.0, 1.0);"
        + "  float e = clamp(1.0 + d / (28.0 * dp), 0.0, 1.0);"
        + "  float2 n = normalize(v / size + 0.0001);"
        + "  float2 shift = -n * e * e * e * 52.0 * dp;"
        + "  float2 uv = p + at + shift;"
        + "  half3 c = half3(img.eval(uv + shift * 0.12).r, img.eval(uv).g, img.eval(uv - shift * 0.12).b);"
        + "  float lum = dot(c, half3(0.3, 0.6, 0.1)); c = clamp(mix(half3(lum), c, 1.5), 0.0, 1.0) * (1.0 - tint) + 0.03;"
        + "  float light = abs(dot(n, float2(0.5, 0.866)));"
        + "  float edge = smoothstep(-1.6 * dp, 0.0, d); float glow = e * e * pow(light, 6.0);"
        + "  c += half3(edge * (0.08 + 0.75 * pow(light, 4.0)) + glow * 0.16 + 0.05 * clamp(1.0 - p.y / size.y, 0.0, 1.0));"
        + "  return half4(c * a, a);"
        + "}";

    private class Card extends LinearLayout {
        private final Paint paint = new Paint();
        private RuntimeShader glass;

        Card() {
            super(Center.this.context);
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (glass == null && soft != null) glass = shader(CARD);
            if (glass == null || soft == null || !canvas.isHardwareAccelerated()) {
                paint.setShader(null);
                paint.setColor(0x38FFFFFF);
                canvas.drawRoundRect(0, 0, getWidth(), getHeight(), dp(24), dp(24), paint);
                return;
            }
            float x = getLeft() + getTranslationX(), y = getTop();
            for (ViewParent p = getParent(); p != root && p instanceof View; p = p.getParent()) {
                View v = (View) p;
                x += v.getLeft() - v.getScrollX();
                y += v.getTop() - v.getScrollY();
            }
            BitmapShader image = new BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            image.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            Matrix m = new Matrix();
            m.setScale((float) wall.getWidth() / soft.getWidth(), (float) wall.getHeight() / soft.getHeight());
            image.setLocalMatrix(m);
            glass.setInputShader("img", image);
            glass.setFloatUniform("size", getWidth(), getHeight());
            glass.setFloatUniform("at", x, y);
            glass.setFloatUniform("tint", opt("tint", 22) / 100f);
            glass.setFloatUniform("radius", opt("radius", 28));
            glass.setFloatUniform("dp", density);
            paint.setShader(glass);
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        }
    }

    private void quickPanel() {
        remove();
        try {
            XposedHelpers.callMethod(context.getSystemService("statusbar"), "expandSettingsPanel");
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    /** Свайп вверх закрывает панель, когда список долистан до конца. */
    private class Root extends LinearLayout {
        private float y0, x0;

        private final Paint paint = new Paint();
        private RuntimeShader glass;

        Root(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            if (wall == null) return;
            if (glass == null) glass = shader(SHEET);
            if (glass == null || !canvas.isHardwareAccelerated()) {
                canvas.drawBitmap(wall, 0, 0, null);
                return;
            }
            glass.setInputShader("img", new BitmapShader(wall, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            glass.setFloatUniform("size", getWidth(), getHeight());
            glass.setFloatUniform("lift", Math.min(1f, Math.max(0f, -getTranslationY() / dp(80))));
            glass.setFloatUniform("dp", density);
            glass.setFloatUniform("solid", solid);
            paint.setShader(glass);
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { y0 = e.getRawY(); x0 = e.getRawX(); }
            float dy = e.getRawY() - y0;
            if (e.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
            float dx = e.getRawX() - x0;
            if (dx < -dp(60) && -dx > Math.abs(dy) * 1.5f) {
                quickPanel();
                return true;
            }
            boolean fromBottom = y0 > getHeight() - dp(110);
            return dy < -dp(12) && -dy > Math.abs(dx) && (fromBottom || !scroll.canScrollVertically(1));
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float dy = e.getRawY() - y0;
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) move(Math.min(0, dy));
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
