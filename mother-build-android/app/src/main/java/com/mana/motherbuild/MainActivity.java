package com.mana.motherbuild;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout root, projects;
    private EditText taskInput, bridgeUrl, bridgeToken;
    private TextView status;

    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density); }
    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD); return t;
    }
    private void pad(View v) { v.setPadding(dp(16),dp(12),dp(16),dp(12)); }
    private Button button(String label) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false); return b;
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("mother_build", MODE_PRIVATE);
        buildUi();
        renderProjects();
    }
    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18),dp(22),dp(18),dp(28)); root.setBackgroundColor(Color.rgb(7,20,38));
        scroll.addView(root); setContentView(scroll);

        TextView title = text("МАТЕРИНСКАЯ СБОРКА", 23, Color.WHITE, true); root.addView(title);
        TextView subtitle = text("Инструмент разработки под управлением MANA", 14, 0xff9ec9e8, false);
        root.addView(subtitle);

        status = text("Локальный режим • подключение MANA ещё не настроено", 13, 0xffffcc80, false);
        pad(status); root.addView(status);

        root.addView(section("Новое задание"));
        taskInput = new EditText(this); taskInput.setHint("Опиши, что нужно создать или изменить"); taskInput.setTextColor(Color.WHITE); taskInput.setHintTextColor(0xff9aaec3); taskInput.setMinLines(3); taskInput.setGravity(Gravity.TOP); root.addView(taskInput);
        Button create = button("Создать проект и сохранить задание");
        create.setOnClickListener(v -> createProject()); root.addView(create);

        root.addView(section("Проекты"));
        projects = new LinearLayout(this); projects.setOrientation(LinearLayout.VERTICAL); root.addView(projects);

        root.addView(section("Подключение MANA"));
        bridgeUrl = new EditText(this); bridgeUrl.setSingleLine(true); bridgeUrl.setTextColor(Color.WHITE); bridgeUrl.setHintTextColor(0xff9aaec3); bridgeUrl.setHint("Адрес защищённого MANA Bridge"); bridgeUrl.setText(prefs.getString("url","")); root.addView(bridgeUrl);
        bridgeToken = new EditText(this); bridgeToken.setSingleLine(true); bridgeToken.setInputType(129); bridgeToken.setTextColor(Color.WHITE); bridgeToken.setHintTextColor(0xff9aaec3); bridgeToken.setHint("Секретный ключ подключения"); bridgeToken.setText(prefs.getString("token","")); root.addView(bridgeToken);
        Button save = button("Сохранить подключение"); save.setOnClickListener(v -> {
            prefs.edit().putString("url",bridgeUrl.getText().toString().trim()).putString("token",bridgeToken.getText().toString()).apply();
            status.setText("Настройки сохранены. Проверка соединения ещё не выполнена.");
        }); root.addView(save);
        TextView note = text("Важно: приложение пока хранит проекты и задания на устройстве. Для автоматической обработки заданий MANA и настоящей сборки других приложений нужен совместимый сервер MANA и отдельный исполнитель сборки. Приложение не будет показывать фиктивный успех.", 13, 0xffb8cbe0, false);
        pad(note); root.addView(note);
    }
    private TextView section(String s) {
        TextView t = text(s,18,0xff54c8f5,true); t.setPadding(0,dp(22),0,dp(8)); return t;
    }
    private void createProject() {
        String task = taskInput.getText().toString().trim();
        if (task.isEmpty()) { taskInput.setError("Напиши задачу"); return; }
        String id = "project_" + System.currentTimeMillis();
        prefs.edit().putString(id, task).apply();
        taskInput.setText("");
        renderProjects();
        status.setText("Задание сохранено на устройстве. Ожидает подключения исполнителя.");
    }
    private void renderProjects() {
        projects.removeAllViews();
        java.util.Map<String,?> all = prefs.getAll();
        boolean found = false;
        for (String key : all.keySet()) {
            if (!key.startsWith("project_")) continue;
            found = true;
            LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(0xff102b50); card.setPadding(dp(12),dp(10),dp(12),dp(10));
            TextView t = text(String.valueOf(all.get(key)),15,Color.WHITE,true); card.addView(t);
            TextView state = text("Сохранено • ожидает обработки",12,0xff9ec9e8,false); card.addView(state);
            projects.addView(card);
            View gap = new View(this); projects.addView(gap,new LinearLayout.LayoutParams(1,dp(8)));
        }
        if (!found) projects.addView(text("Пока нет проектов. Создай первое задание выше.",14,0xffb8cbe0,false));
    }
}
