J='app/src/main/java/app/glass/center/'
def sub(f,a,b):
    s=open(J+f).read(); assert a in s,(f,a); open(J+f,'w').write(s.replace(a,b,1))
C='Center.java'
sub(C,'import android.graphics.PixelFormat;\nimport android.graphics.Typeface;','import android.app.WallpaperManager;\nimport android.graphics.*;\nimport android.graphics.drawable.Drawable;\nimport android.graphics.drawable.Icon;')
sub(C,'    private boolean connected;','''    private boolean connected;
    private Bitmap wall, soft;
    private int wallId = -2;''')
sub(C,'''        root.setBackgroundColor(0x59000000);''','''        loadWallpaper();
        if (wall == null) root.setBackgroundColor(0x99000000);
        root.setWillNotDraw(false);''')
sub(C,'86, 0xFFFFFFFF, "sans-serif-light"','88, 0xD8FFFFFF, "sans-serif-medium"')
sub(C,'        scroll.addView(list);','''        scroll.addView(list);
        final LinearLayout cards = list;
        scroll.setOnScrollChangeListener((v, a, b, c, d) -> {
            for (int i = 0; i < cards.getChildCount(); i++) cards.getChildAt(i).invalidate();
        });''')
sub(C,'                WindowManager.LayoutParams.FLAG_BLUR_BEHIND\n','                WindowManager.LayoutParams.FLAG_BLUR_BEHIND\n                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED\n')
sub(C,'        if (root != null) root.setTranslationY(Math.min(0, -height() + distance * 1.6f));','        if (root != null) move(Math.min(0, -height() + distance * 1.6f));')
sub(C,'setDuration(320)\n','setDuration(420)\n                .setUpdateListener(a -> { if (root != null) root.invalidate(); })\n')
sub(C,'if (e.getActionMasked() == MotionEvent.ACTION_MOVE) setTranslationY(Math.min(0, dy));','if (e.getActionMasked() == MotionEvent.ACTION_MOVE) move(Math.min(0, dy));')
sub(C,'        Root(Context c) { super(c); }','''        private final Paint paint = new Paint();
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
            paint.setShader(glass);
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        }''')
# карточки
sub(C,'        LinearLayout card = new LinearLayout(context);\n','        LinearLayout card = new Card();\n')
s=open(J+C).read()
i=s.index('        GradientDrawable glass = round(0x38FFFFFF, 24);'); k=s.index('        LinearLayout column = new LinearLayout(context);',i)
s=s[:i]+'''        card.addView(avatar(sbn), new LinearLayout.LayoutParams(dp(46), dp(46)));
        card.setGravity(Gravity.CENTER_VERTICAL);

'''+s[k:]
s=s.replace('v.setTranslationX(dx);','v.setTranslationX(dx);\n                    v.invalidate();')
s=s.replace('text(title, 15,','text(String.valueOf(title == null ? "" : title), 15,').replace('text(body, 14,','text(String.valueOf(body == null ? "" : body), 14,')
s=s.replace('DateFormat.getTimeFormat(context).format(sbn.getPostTime())','age(sbn.getPostTime())')
extra='''
    void open() {
        show();
        settle(true);
    }

    private void move(float y) {
        root.setTranslationY(y);
        root.invalidate();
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
            for (int i = 0; i < 3; i++) {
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
          "uniform shader img; uniform float2 size; uniform float lift; uniform float dp;"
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
        + "  c += half3(smoothstep(-3.0 * dp, 0.0, d) * 0.55 * lift + bend * 0.12);"
        + "  return half4(c, 1.0);"
        + "}";

    // карточка: размытые обои, преломление и цветная кайма у края, блик по диагонали
    private static final String CARD =
          "uniform shader img; uniform float2 size; uniform float2 at; uniform float dp;"
        + "half4 main(float2 p) {"
        + "  float rad = 24.0 * dp;"
        + "  float2 v = p - size * 0.5;"
        + "  float2 q = abs(v) - size * 0.5 + rad;"
        + "  float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rad;"
        + "  float a = clamp(0.5 - d, 0.0, 1.0);"
        + "  float e = clamp(1.0 + d / (20.0 * dp), 0.0, 1.0);"
        + "  float2 n = normalize(v / size + 0.0001);"
        + "  float2 shift = -n * e * e * e * 30.0 * dp;"
        + "  float2 uv = p + at + shift;"
        + "  half3 c = half3(img.eval(uv + shift * 0.12).r, img.eval(uv).g, img.eval(uv - shift * 0.12).b);"
        + "  c = mix(c, half3(1.0), 0.13);"
        + "  float light = abs(dot(n, float2(0.5, 0.866)));"
        + "  c += half3(smoothstep(-1.8 * dp, 0.0, d) * (0.1 + 0.6 * light * light));"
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
            glass.setFloatUniform("dp", density);
            paint.setShader(glass);
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        }
    }

    /** Свайп вверх'''
s=s.replace('\n    /** Свайп вверх',extra,1)
open(J+C,'w').write(s)

H='Hook.java'
sub(H,'    private float startY, lastY, speed;','    private float startY, lastY, speed, shadeX, shadeY;')
sub(H,'''                if (!param.thisObject.getClass().getName()
''','''                if (param.thisObject.getClass().getName()
                        .equals("com.android.systemui.shade.NotificationShadeWindowView")) {
                    try {
                        shade((ViewGroup) param.thisObject, (MotionEvent) param.args[0]);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                    return;
                }
                if (!param.thisObject.getClass().getName()
''')
sub(H,'    private boolean touch(','''    // свайп вправо из пункта управления открывает стоковые уведомления: заменяем их своими
    private void shade(ViewGroup window, MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            shadeX = e.getRawX();
            shadeY = e.getRawY();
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
        }, 250);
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

    private boolean touch(''')
sub(H,'import android.app.KeyguardManager;','import android.app.KeyguardManager;\nimport android.content.Context;\nimport android.graphics.Rect;')
sub(H,'GlassCenter 0.1','GlassCenter 0.2')
