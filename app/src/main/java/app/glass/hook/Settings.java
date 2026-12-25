package app.glass.hook;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;

public class Settings extends Activity {
    private static final String SERVICE = "app.glass/app.glass.Shot";

    // разрешения нужны самому GlassShade, поэтому выдаём их ему
    private static final String GRANT =
            "appops set app.glass ACCESS_RESTRICTED_SETTINGS allow; "
            + "appops set app.glass SYSTEM_ALERT_WINDOW allow; "
            + "cmd notification allow_listener app.glass/app.glass.Shade; "
            + "cur=$(settings get secure enabled_accessibility_services); "
            + "case \"$cur\" in *" + SERVICE + "*) ;; "
            + "null|'') settings put secure enabled_accessibility_services " + SERVICE + " ;; "
            + "*) settings put secure enabled_accessibility_services \"$cur:" + SERVICE + "\" ;; esac; "
            + "settings put secure accessibility_enabled 1; echo Готово";

    private static final String CHECK =
            "echo PID GlassShade: $(pidof app.glass); "
            + "am broadcast -a app.glass.hook.OPEN -p app.glass; "
            + "sleep 1; grep -rh -A4 GlassHook /data/adb/lspd/log/ | grep -v касание | tail -n 25";

    private TextView output;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad * 3, pad, pad * 3);

        button(box, "Выдать все разрешения (рут)", () -> root(GRANT));
        button(box, "Открыть настройки GlassShade", () -> {
            Intent i = getPackageManager().getLaunchIntentForPackage("app.glass");
            if (i != null) startActivity(i);
            else output.setText("GlassShade не установлен");
        });
        button(box, "Перезапустить SystemUI", () -> root("killall com.android.systemui; echo Готово"));
        button(box, "Проверить открытие шторки", () -> root(CHECK));

        output = new TextView(this);
        output.setTextIsSelectable(true);
        output.setText("Сначала дайте этому приложению рут в KernelSU.");
        box.addView(output);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
    }

    private void button(LinearLayout box, String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setOnClickListener(v -> action.run());
        box.addView(b);
    }

    private void root(String command) {
        output.setText("Выполняю…");
        new Thread(() -> {
            StringBuilder text = new StringBuilder();
            try {
                Process p = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null) text.append(line).append('\n');
                text.append("Код выхода: ").append(p.waitFor());
            } catch (Exception e) {
                text.append("Нет рута: ").append(e);
            }
            runOnUiThread(() -> output.setText(text.toString()));
        }).start();
    }
}
