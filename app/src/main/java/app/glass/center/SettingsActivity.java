package app.glass.center;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.*;

public class SettingsActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout box;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("ui", 0);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(60, 180, 60, 120);
        label("Откройте центр уведомлений хотя бы раз, потом меняйте настройки.");
        slider("Размытие при открытии", "blur", 40, 100);
        slider("Затемнение стекла", "tint", 22, 70);
        slider("Скругление карточек", "radius", 28, 40);
        slider("Часы: 0 тонкие, 1 с засечками, 2 жирные", "clock", 0, 2);
        slider("Фон: 0 размытый экран, 1 обои", "wallpaper", 1, 1);
        slider("Кнопки фонарика и камеры: 0 нет, 1 да", "buttons", 1, 1);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
    }

    private TextView label(String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(16);
        view.setPadding(0, 40, 0, 10);
        box.addView(view);
        return view;
    }

    private void slider(String title, String key, int def, int max) {
        int value = prefs.getInt(key, def);
        TextView text = label(title + ": " + value);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { text.setText(title + ": " + v); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                prefs.edit().putInt(key, s.getProgress()).apply();
                sendBroadcast(new Intent("app.glass.center.CONFIG")
                        .setPackage("com.android.systemui").putExtra(key, s.getProgress()));
            }
        });
        box.addView(bar);
    }
}
