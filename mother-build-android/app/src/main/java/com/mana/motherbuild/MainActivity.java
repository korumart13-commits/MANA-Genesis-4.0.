package com.mana.motherbuild;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Map;
import java.util.UUID;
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
    private static final int REQUEST_IMPORT_ARCHIVE = 3104;
    private static final long MAX_ARCHIVE_BYTES = 200L * 1024L * 1024L;

    private SharedPreferences prefs;
    private LinearLayout root, projects;
    private EditText taskInput, bridgeUrl, bridgeToken;
    private TextView status;
    private Button checkButton, importButton;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService workerExecutor;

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
        workerExecutor = Executors.newSingleThreadExecutor();
        buildUi();
        renderProjects();
        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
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

        status = text("Готова принимать задания и архивы проектов от MANA.", 13, 0xff9ec9e8, false);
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

        root.addView(section("Передача проекта от MANA"));
        TextView handoffNote = text(
            "MANA может передать ZIP-архив через системную функцию «Поделиться». Архив будет помещён в отдельную папку приложения и безопасно распакован. Файлы проекта не запускаются автоматически.",
            13, 0xffb8cbe0, false
        );
        pad(handoffNote);
        root.addView(handoffNote);

        importButton = button("Выбрать архив проекта");
        importButton.setOnClickListener(v -> chooseArchive());
        root.addView(importButton);

        root.addView(section("Проекты и принятые архивы"));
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
            "Проверка соединения не передаёт исходный код и не запускает сборку. Автоматическая обработка заданий появится после подключения совместимого исполнителя MANA.",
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
        String id = UUID.randomUUID().toString();
        try {
            JSONObject record = new JSONObject();
            record.put("kind", "task");
            record.put("id", id);
            record.put("name", task);
            record.put("status", "Сохранено локально");
            record.put("createdAt", System.currentTimeMillis());
            prefs.edit().putString("project_" + id, record.toString()).apply();
            taskInput.setText("");
            renderProjects();
            statusMessage("Задание сохранено на устройстве. Сервер MANA ещё не получил его.", 0xffffcc80);
        } catch (Exception error) {
            statusMessage("Не удалось сохранить задание.", 0xffffcc80);
        }
    }

    private void chooseArchive() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_IMPORT_ARCHIVE);
        } catch (Exception error) {
            statusMessage("Не удалось открыть выбор файлов.", 0xffffcc80);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_IMPORT_ARCHIVE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            importArchive(data.getData());
        }
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri uri = null;
        String taskDescription = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (taskDescription == null || taskDescription.trim().isEmpty()) {
            taskDescription = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        }
        if (taskDescription == null) taskDescription = "";
        taskDescription = taskDescription.trim();
        if (taskDescription.length() > 8000) taskDescription = taskDescription.substring(0, 8000);

        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            Object shared = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (shared instanceof Uri) uri = (Uri) shared;
        } else if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            uri = intent.getData();
        }

        if (uri != null) {
            // The sender explicitly selected this app as the recipient.
            importArchive(uri, taskDescription);
        }
    }

    private String displayName(Uri uri) {
        String name = null;
        ContentResolver resolver = getContentResolver();
        try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) name = cursor.getString(index);
            }
        } catch (Exception ignored) { }

        if (name == null || name.trim().isEmpty()) {
            String segment = uri.getLastPathSegment();
            name = segment == null ? "project.zip" : segment;
        }
        name = name.replaceAll("[\\\\r\\\\n\\\\p{Cntrl}]", "_").trim();
        if (name.length() > 100) name = name.substring(name.length() - 100);
        return name;
    }

    private void importArchive(Uri uri) {
        importArchive(uri, "");
    }

    private void importArchive(Uri uri, String taskDescription) {
        if (uri == null) return;
        importButton.setEnabled(false);
        statusMessage("Принимаю архив проекта…", 0xff9ec9e8);
        final String archiveName = displayName(uri);
        final String incomingTask = taskDescription == null ? "" : taskDescription.trim();
        workerExecutor.execute(() -> {
            String id = UUID.randomUUID().toString();
            File projectRoot = new File(getFilesDir(), "projects/" + id);
            File archive = new File(projectRoot, "source.zip");
            File workspace = new File(projectRoot, "workspace");

            try {
                if (!projectRoot.mkdirs() && !projectRoot.isDirectory()) {
                    throw new java.io.IOException("Не удалось создать папку проекта.");
                }
                long copied = copyUriToFile(uri, archive);
                if (copied <= 0) throw new java.io.IOException("Получен пустой архив.");

                ProjectArchiveManager.ExtractionResult result =
                    ProjectArchiveManager.extractZip(archive, workspace);
                ProjectAnalyzer.Analysis analysis = ProjectAnalyzer.analyze(workspace);

                JSONObject record = new JSONObject();
                record.put("kind", "archive");
                record.put("id", id);
                record.put("name", archiveName);
                record.put("task", incomingTask);
                record.put("files", result.files);
                record.put("entries", result.entries);
                record.put("bytes", result.unpackedBytes);
                record.put("archiveBytes", copied);
                record.put("analysisType", analysis.type);
                record.put("builder", analysis.builder);
                record.put("analysisReport", analysis.report());
                record.put("status", incomingTask.isEmpty()
                    ? "Исходники приняты и проанализированы; сборка не запускалась"
                    : "Задача и исходники приняты и проанализированы");
                record.put("createdAt", System.currentTimeMillis());

                prefs.edit().putString("project_" + id, record.toString()).apply();
                mainHandler.post(() -> {
                    importButton.setEnabled(true);
                    renderProjects();
                    statusMessage(
                        "Принят проект: " + analysis.type + " • " + result.files +
                        " файлов. Отчёт готов; автоматическая сборка ещё не подключена.",
                        0xff9ee6b2
                    );
                });
            } catch (Exception error) {
                ProjectArchiveManager.deleteRecursively(projectRoot);
                String message = error.getMessage() == null ? "Неподдерживаемый или повреждённый архив." : error.getMessage();
                mainHandler.post(() -> {
                    importButton.setEnabled(true);
                    statusMessage("Не удалось принять проект: " + message, 0xffffcc80);
                });
            }
        });
    }

    private long copyUriToFile(Uri uri, File destination) throws Exception {
        long total = 0;
        byte[] buffer = new byte[16 * 1024];
        ContentResolver resolver = getContentResolver();
        InputStream input = resolver.openInputStream(uri);
        if (input == null) throw new java.io.IOException("Не удалось открыть переданный файл.");

        try (InputStream source = input; FileOutputStream output = new FileOutputStream(destination)) {
            int read;
            while ((read = source.read(buffer)) != -1) {
                total += read;
                if (total > MAX_ARCHIVE_BYTES) {
                    throw new java.io.IOException("Архив превышает лимит 200 МБ.");
                }
                output.write(buffer, 0, read);
            }
            output.flush();
        }
        return total;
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

            String id = key.substring("project_".length());
            JSONObject record = null;
            try {
                record = new JSONObject((String) raw);
            } catch (Exception ignored) { }

            final JSONObject projectRecord = record;
            boolean isArchive = projectRecord != null && "archive".equals(projectRecord.optString("kind"));
            String titleText = projectRecord == null ? (String) raw : projectRecord.optString("name", "Проект");
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(0xff102b50);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));

            TextView title = text(titleText, 15, Color.WHITE, true);
            card.addView(title);

            if (isArchive) {
                card.addView(text(
                    projectRecord.optString("analysisType", "Тип проекта не определён") + " • " +
                    projectRecord.optString("builder", "Среда сборки не определена"),
                    12, 0xff9ec9e8, false
                ));
                card.addView(text(
                    projectRecord.optInt("files") + " файлов • " + formatBytes(projectRecord.optLong("bytes")) + " распаковано",
                    12, 0xff9ec9e8, false
                ));
                card.addView(text(projectRecord.optString("status", "Архив принят"), 12, 0xff9ee6b2, false));
                Button reportButton = button("Передать отчёт MANA");
                reportButton.setOnClickListener(v -> shareProjectReport(projectRecord));
                card.addView(reportButton);
                Button details = button("О проекте");
                details.setOnClickListener(v -> showArchiveDetails(projectRecord));
                card.addView(details);
            } else {
                String taskStatus = projectRecord == null ? "Сохранено в ранней версии" : projectRecord.optString("status", "Сохранено локально");
                card.addView(text(taskStatus + " • не отправлено на сервер", 12, 0xff9ec9e8, false));
            }

            Button remove = button("Удалить");
            remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Удалить запись?")
                .setMessage("Запись и её локальные файлы будут удалены.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> {
                    if (isArchive) {
                        ProjectArchiveManager.deleteRecursively(new File(getFilesDir(), "projects/" + id));
                    }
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
            projects.addView(text("Пока нет проектов. Создай задание или передай ZIP от MANA.", 14, 0xffb8cbe0, false));
        }
    }

    private void showArchiveDetails(JSONObject record) {
        String id = record.optString("id");
        File workspace = new File(getFilesDir(), "projects/" + id + "/workspace");
        String[] children = workspace.list();
        StringBuilder message = new StringBuilder();
        message.append("Файлов: ").append(record.optInt("files"));
        message.append("\nРазмер после распаковки: ").append(formatBytes(record.optLong("bytes")));
        message.append("\nАрхив: ").append(record.optString("name"));
        String task = record.optString("task", "").trim();
        if (!task.isEmpty()) {
            message.append("\n\nЗадание MANA:\n").append(task);
        }
        message.append("\nПапка создана внутри защищённого хранилища приложения.");
        message.append("\n\n").append(record.optString("analysisReport", "Предварительный анализ не сохранён."));
        message.append("\nИсходники не запускались. Исполнитель сборки пока не подключён.");
        if (children != null && children.length > 0) {
            message.append("\n\nКорневые элементы:");
            int shown = 0;
            for (String child : children) {
                if (shown++ >= 8) break;
                message.append("\n• ").append(child);
            }
            if (children.length > 8) message.append("\n…и ещё ").append(children.length - 8);
        }
        new AlertDialog.Builder(this)
            .setTitle("Сведения о проекте")
            .setMessage(message.toString())
            .setPositiveButton("Закрыть", null)
            .show();
    }


    private void shareProjectReport(JSONObject record) {
        String report = record.optString("analysisReport", "Отчёт анализа отсутствует.");
        String task = record.optString("task", "").trim();
        StringBuilder content = new StringBuilder();
        content.append("MANA PROJECT REPORT\n");
        content.append("Проект: ").append(record.optString("name", "Без названия")).append("\n");
        if (!task.isEmpty()) content.append("Задание MANA: ").append(task).append("\n");
        content.append("\n").append(report);
        content.append("\nОтчёт создан без запуска кода проекта.");
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "Отчёт проекта: " + record.optString("name", "MANA"));
        send.putExtra(Intent.EXTRA_TEXT, content.toString());
        try {
            startActivity(Intent.createChooser(send, "Передать отчёт MANA"));
        } catch (Exception error) {
            statusMessage("Не удалось открыть передачу отчёта.", 0xffffcc80);
        }
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " Б";
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f КБ", bytes / 1024.0);
        return String.format(java.util.Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0));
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
            // A remote server must use HTTPS.
        } else if ("http".equalsIgnoreCase(scheme)
            && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host))) {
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
        workerExecutor.execute(() -> {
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
                        "Связь подтверждена: сервер ответил HTTP 200 с ключом доступа. Передача проектов ещё не настроена.",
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
        if (workerExecutor != null) workerExecutor.shutdownNow();
        super.onDestroy();
    }
}
