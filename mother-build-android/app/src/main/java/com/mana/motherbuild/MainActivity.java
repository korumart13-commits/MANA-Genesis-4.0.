package com.mana.motherbuild;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    private static final String KEY_ALIAS = "mother_build_bridge_token_v1";
    private static final String PREF_URL = "bridge_url";
    private static final String PREF_TOKEN_ENC = "bridge_token_enc";

    private SharedPreferences prefs;
    private LinearLayout root, projects;
    private EditText taskInput, bridgeUrl, bridgeToken;
    private TextView status;
    private Button checkButton;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService networkExecutor;

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }

    private void pad(View view) {
        view.setPadding(dp(16), dp(12), dp(16), dp(12));
    }

    private Button button(String label) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        return view;
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("mother_build", MODE_PRIVATE);
        networkExecutor = Executors.newSingleThreadExecutor();
        buildUi();
        renderProjects();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(28));
        root.setBackgroundColor(Color.rgb(7, 20, 38));
        scroll.addView(root);
        setContentView(scroll);

        root.addView(text("МАТЕРИНСКАЯ СБОРКА", 23, Color.WHITE, true));
        root.addView(text("Рабочее место разработки под управлением MANA", 14, 0xff9ec9e8, false));

        status = text("Задания пока сохраняются только на этом устройстве.", 13, 0xffffcc80, false);
        pad(status);
        root.addView(status);

        root.addView(section("Новое задание"));
        taskInput = new EditText(this);
        taskInput.setHint("Опиши, что нужно создать или изменить");
        taskInput.setTextColor(Color.WHITE);
        taskInput.setHintTextColor(0xff9aaec3);
        taskInput.setMinLines(3);
        taskInput.setGravity(Gravity.TOP);
        root.addView(taskInput);

        Button create = button("Сохранить задание");
        create.setOnClickListener(v -> createProject());
        root.addView(create);

        root.addView(section("Проекты"));
        projects = new LinearLayout(this);
        projects.setOrientation(LinearLayout.VERTICAL);
        root.addView(projects);

        root.addView(section("Подключение MANA"));
        bridgeUrl = new EditText(this);
        bridgeUrl.setSingleLine(true);
        bridgeUrl.setTextColor(Color.WHITE);
        bridgeUrl.setHintTextColor(0xff9aaec3);
        bridgeUrl.setHint("Адрес локального MANA Bridge");
        bridgeUrl.setText(prefs.getString(PREF_URL, "http://127.0.0.1:8765"));
        root.addView(bridgeUrl);

        bridgeToken = new EditText(this);
        bridgeToken.setSingleLine(true);
        bridgeToken.setInputType(129);
        bridgeToken.setTextColor(Color.WHITE);
        bridgeToken.setHintTextColor(0xff9aaec3);
        bridgeToken.setHint("Секретный ключ подключения");
        bridgeToken.setText(readSavedToken());
        root.addView(bridgeToken);

        Button save = button("Сохранить защищённое подключение");
        save.setOnClickListener(v -> saveConnection());
        root.addView(save);

        checkButton = button("Проверить связь с MANA");
        checkButton.setOnClickListener(v -> checkConnection());
        root.addView(checkButton);

        TextView note = text(
            "Проверка обращается только к корневому адресу сервера и проверяет ответ с ключом доступа. Она не отправляет исходный код и не запускает сборку. Передача проектов будет включена после согласования реального интерфейса MANA Bridge.",
            13, 0xffb8cbe0, false
        );
        pad(note);
        root.addView(note);
    }

    private TextView section(String value) {
        TextView view = text(value, 18, 0xff54c8f5, true);
        view.setPadding(0, dp(22), 0, dp(8));
        return view;
    }

    private void createProject() {
        String task = taskInput.getText().toString().trim();
        if (task.isEmpty()) {
            taskInput.setError("Напиши задачу");
            return;
        }

        String id = "project_" + System.currentTimeMillis();
        prefs.edit().putString(id, task).apply();
        taskInput.setText("");
        renderProjects();
        status.setText("Задание сохранено на устройстве. Сервер ещё не получил его.");
    }

    private void renderProjects() {
        projects.removeAllViews();
        Map<String, ?> all = prefs.getAll();
        boolean found = false;
        for (String key : all.keySet()) {
            if (!key.startsWith("project_")) continue;
            Object raw = all.get(key);
            if (!(raw instanceof String)) continue;
            found = true;

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(0xff102b50);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));

            TextView title = text((String) raw, 15, Color.WHITE, true);
            card.addView(title);
            card.addView(text("Сохранено локально • ожидает отправки", 12, 0xff9ec9e8, false));

            Button remove = button("Удалить задание");
            remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Удалить задание?")
                .setMessage("Это удалит сохранённое задание с устройства.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> {
                    prefs.edit().remove(key).apply();
                    renderProjects();
                })
                .show());
            card.addView(remove);

            projects.addView(card);
            View gap = new View(this);
            projects.addView(gap, new LinearLayout.LayoutParams(1, dp(8)));
        }

        if (!found) {
            projects.addView(text("Пока нет проектов. Создай первое задание выше.", 14, 0xffb8cbe0, false));
        }
    }

    private SecretKey getTokenKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
            );
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build();
            generator.init(spec);
            generator.generateKey();
        }
        return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
    }

    private String encryptToken(String token) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getTokenKey());
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(iv);
        output.write(encrypted);
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);
    }

    private String decryptToken(String encoded) throws Exception {
        byte[] payload = Base64.decode(encoded, Base64.NO_WRAP);
        if (payload.length <= 12) throw new IllegalArgumentException("Invalid encrypted token");
        byte[] iv = new byte[12];
        byte[] encrypted = new byte[payload.length - iv.length];
        System.arraycopy(payload, 0, iv, 0, iv.length);
        System.arraycopy(payload, iv.length, encrypted, 0, encrypted.length);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getTokenKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    }

    private String readSavedToken() {
        String encrypted = prefs.getString(PREF_TOKEN_ENC, "");
        if (!encrypted.isEmpty()) {
            try {
                return decryptToken(encrypted);
            } catch (Exception ignored) {
                statusMessage("Не удалось прочитать сохранённый ключ. Введи его заново.", 0xffffcc80);
                return "";
            }
        }

        // Migrate the token saved by the first prototype into Android Keystore encryption.
        String legacy = prefs.getString("token", "");
        if (!legacy.isEmpty()) {
            try {
                prefs.edit()
                    .putString(PREF_TOKEN_ENC, encryptToken(legacy))
                    .remove("token")
                    .apply();
                return legacy;
            } catch (Exception ignored) {
                statusMessage("Не удалось защитить старый ключ. Введи его заново.", 0xffffcc80);
            }
        }
        return "";
    }

    private String validateBaseUrl(String raw) throws Exception {
        URI uri = new URI(raw.trim());
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null || uri.getUserInfo() != null
            || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Укажи полный адрес сервера без логина, запроса и фрагмента.");
        }
        if (!"/".equals(uri.getPath()) && uri.getPath() != null && !uri.getPath().isEmpty()) {
            throw new IllegalArgumentException("Для проверки используй корневой адрес сервера.");
        }

        if ("https".equalsIgnoreCase(scheme)) {
            // Remote servers must use HTTPS.
        } else if ("http".equalsIgnoreCase(scheme)
            && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "::1".equals(host))) {
            // Plain HTTP is permitted only for this device's loopback Bridge.
        } else {
            throw new IllegalArgumentException("Для внешнего адреса нужен HTTPS. HTTP разрешён только для localhost.");
        }

        int port = uri.getPort();
        StringBuilder base = new StringBuilder(scheme.toLowerCase()).append("://").append(host);
        if (port >= 0) base.append(':').append(port);
        return base.toString();
    }

    private void saveConnection() {
        try {
            String base = validateBaseUrl(bridgeUrl.getText().toString());
            String token = bridgeToken.getText().toString();
            if (token.trim().isEmpty()) {
                bridgeToken.setError("Введи ключ доступа");
                return;
            }
            String encrypted = encryptToken(token);
            prefs.edit()
                .putString(PREF_URL, base)
                .putString(PREF_TOKEN_ENC, encrypted)
                .remove("token")
                .apply();
            bridgeUrl.setText(base);
            statusMessage("Адрес и ключ сохранены. Ключ хранится в зашифрованном виде на устройстве.", 0xff9ec9e8);
        } catch (Exception error) {
            statusMessage(error.getMessage() == null ? "Не удалось сохранить подключение." : error.getMessage(), 0xffffcc80);
        }
    }

    private void checkConnection() {
        final String base;
        final String token;
        try {
            base = validateBaseUrl(bridgeUrl.getText().toString());
            token = bridgeToken.getText().toString();
            if (token.trim().isEmpty()) {
                bridgeToken.setError("Введи ключ доступа");
                return;
            }
            String encrypted = encryptToken(token);
            prefs.edit()
                .putString(PREF_URL, base)
                .putString(PREF_TOKEN_ENC, encrypted)
                .remove("token")
                .apply();
            bridgeUrl.setText(base);
        } catch (Exception error) {
            statusMessage(error.getMessage() == null ? "Проверь адрес и ключ." : error.getMessage(), 0xffffcc80);
            return;
        }

        checkButton.setEnabled(false);
        statusMessage("Проверяю защищённое соединение…", 0xff9ec9e8);
        networkExecutor.execute(() -> {
            int responseCode = -1;
            String failure = null;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(base + "/").openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Authorization", "Bearer " + token);
                connection.setRequestProperty("Accept", "application/json, text/plain");
                responseCode = connection.getResponseCode();
            } catch (Exception error) {
                failure = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            } finally {
                if (connection != null) connection.disconnect();
            }

            final int code = responseCode;
            final String message = failure;
            mainHandler.post(() -> {
                checkButton.setEnabled(true);
                if (message != null) {
                    statusMessage("Не удалось связаться с сервером: " + message, 0xffffcc80);
                } else if (code == 200) {
                    statusMessage(
                        "Связь подтверждена: сервер ответил HTTP 200 с ключом доступа. Отправка заданий и сборка ещё не подключены.",
                        0xff9ee6b2
                    );
                } else if (code == 401 || code == 403) {
                    statusMessage("Сервер доступен, но ключ доступа не принят (HTTP " + code + ").", 0xffffcc80);
                } else {
                    statusMessage("Сервер ответил кодом HTTP " + code + ". Совместимость не подтверждена.", 0xffffcc80);
                }
            });
        });
    }

    private void statusMessage(String message, int color) {
        if (status != null) {
            status.setText(message);
            status.setTextColor(color);
        }
    }

    @Override
    protected void onDestroy() {
        if (networkExecutor != null) networkExecutor.shutdownNow();
        super.onDestroy();
    }
}
