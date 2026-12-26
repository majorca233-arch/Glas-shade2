package app.glass.port;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.os.Bundle;
import android.widget.*;
import java.io.ByteArrayOutputStream;

public class Settings extends Activity {
    private SharedPreferences prefs;
    private LinearLayout box;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("ui", 0);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(60, 180, 60, 120);
        header("Сначала откройте шторку хотя бы раз. После изменений перезапустите SystemUI.");

        header("Оформление");
        toggle("Жидкое стекло", "liquid", false);
        button("Выбрать обои шторки", () -> startActivityForResult(
                new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1));
        button("Вернуть обои по умолчанию", () -> send(new Intent().putExtra("key", "wall")));

        header("Виджеты под часами");
        toggle("Заряд", "w_battery", false);
        toggle("Погода", "w_weather", false);
        toggle("Будильник", "w_alarm", false);
        toggle("Память", "w_storage", false);
        EditText city = new EditText(this);
        city.setHint("Город для погоды");
        city.setText(prefs.getString("city", ""));
        box.addView(city);
        button("Сохранить город", () -> {
            String name = city.getText().toString().trim();
            prefs.edit().putString("city", name).apply();
            send(new Intent().putExtra("key", "city").putExtra("text", name));
        });

        header("Жесты");
        slider("Зона свайпа, % ширины", "m_zone", 66, 30, 100);
        slider("Насколько тянуть для открытия", "m_distance", 80, 30, 250);
        toggle("Виброотклик", "m_haptic", true);
        toggle("Заменять стоковые уведомления в пункте управления", "m_replace", true);

        button("Перезапустить SystemUI (рут)", () -> {
            try {
                new ProcessBuilder("su", "-c", "killall com.android.systemui").start();
            } catch (Exception e) {
                Toast.makeText(this, "Нет рута", Toast.LENGTH_LONG).show();
            }
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
    }

    private void send(Intent data) {
        sendBroadcast(data.setAction("app.glass.port.CONFIG").setPackage("com.android.systemui"));
    }

    private void set(String key, int value) {
        prefs.edit().putInt(key, value).apply();
        send(new Intent().putExtra("key", key).putExtra("value", value));
    }

    private TextView header(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(17);
        view.setPadding(0, 50, 0, 10);
        box.addView(view);
        return view;
    }

    private void button(String text, Runnable action) {
        Button view = new Button(this);
        view.setText(text);
        view.setOnClickListener(v -> action.run());
        box.addView(view);
    }

    private void toggle(String text, String key, boolean def) {
        Switch view = new Switch(this);
        view.setText(text);
        view.setPadding(0, 24, 0, 24);
        view.setChecked(prefs.getInt(key, def ? 1 : 0) == 1);
        view.setOnCheckedChangeListener((v, on) -> set(key, on ? 1 : 0));
        box.addView(view);
    }

    private void slider(String title, String key, int def, int min, int max) {
        TextView label = header(title + ": " + prefs.getInt(key, def));
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(prefs.getInt(key, def));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { label.setText(title + ": " + v); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { set(key, s.getProgress()); }
        });
        box.addView(bar);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        try {
            Bitmap image = ImageDecoder.decodeBitmap(
                    ImageDecoder.createSource(getContentResolver(), data.getData()),
                    (decoder, info, source) -> {
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                        float scale = Math.min(1f, 1600f / Math.max(w, h));
                        decoder.setTargetSize((int) (w * scale), (int) (h * scale));
                    });
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            image.compress(Bitmap.CompressFormat.JPEG, 80, out);
            send(new Intent().putExtra("key", "wall").putExtra("image", out.toByteArray()));
        } catch (Exception e) {
            Toast.makeText(this, "Не удалось открыть картинку", Toast.LENGTH_LONG).show();
        }
    }
}
