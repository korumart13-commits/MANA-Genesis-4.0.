package com.mana.settings;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Non-privileged MANA settings hub.
 *
 * This screen is a navigation layer only. Android owns protected settings
 * and performs every requested change in its own system UI.
 */
public final class ManaSettingsActivity extends Activity {
    private static final int BACKGROUND = Color.rgb(7, 20, 38);
    private static final int SURFACE = Color.rgb(16, 43, 80);
    private static final int SURFACE_ALT = Color.rgb(12, 34, 63);
    private static final int ACCENT = Color.rgb(84, 200, 245);
    private static final int PRIMARY = Color.rgb(234, 244, 255);
    private static final int SECONDARY = Color.rgb(164, 190, 216);
    private static final int OUTLINE = Color.rgb(30, 75, 116);
    private static final String MANA_LAUNCHER_PACKAGE = "com.mana.launcher";

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(BACKGROUND);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(28));
        scroll.addView(root);

        addText(root, "MANA Settings", 28, PRIMARY, true);
        addText(root, "Настройки устройства и оболочки", 14, ACCENT, true);
        addText(root,
                "Выбирай раздел — защищённые параметры откроются в штатном интерфейсе Android.",
                13, SECONDARY, false, dp(7), dp(18));

        addDeviceCard(root);

        addSection(root, "Подключения", "Сеть и внешние устройства",
                entry("Wi-Fi", "Сети, подключение и сохранённые точки", Settings.ACTION_WIFI_SETTINGS),
                entry("Bluetooth", "Наушники, часы и другие устройства", Settings.ACTION_BLUETOOTH_SETTINGS),
                entry("Мобильная сеть", "SIM, оператор и параметры мобильной сети", Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
                entry("Геолокация", "Системная служба определения местоположения", Settings.ACTION_LOCATION_SOURCE_SETTINGS));

        addSection(root, "Экран и оформление", "Визуальные и временные параметры",
                entry("Экран и яркость", "Яркость, размер текста и параметры дисплея", Settings.ACTION_DISPLAY_SETTINGS),
                entry("Звук и вибрация", "Громкость, мелодии и тактильная отдача", Settings.ACTION_SOUND_SETTINGS),
                entry("Дата и время", "Часовой пояс, время и автоматическая синхронизация", Settings.ACTION_DATE_SETTINGS));

        addSection(root, "Уведомления и приложения", "Управление установленными приложениями",
                entry("Уведомления MANA Settings", "Каналы и уведомления этого приложения",
                        Settings.ACTION_APP_NOTIFICATION_SETTINGS, getPackageName()),
                entry("Все приложения", "Сведения, остановка и управление приложениями",
                        Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
                entry("Разрешения MANA", "Открой системную карточку основного приложения MANA",
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, MANA_LAUNCHER_PACKAGE));

        addSection(root, "Конфиденциальность и защита", "Системные средства Android",
                entry("Конфиденциальность", "Панель конфиденциальности и связанные параметры",
                        Settings.ACTION_PRIVACY_SETTINGS),
                entry("Безопасность", "Блокировка экрана и доступные параметры защиты",
                        Settings.ACTION_SECURITY_SETTINGS),
                entry("Специальные возможности", "Экранный диктор, увеличение и управление",
                        Settings.ACTION_ACCESSIBILITY_SETTINGS));

        addSection(root, "Обслуживание устройства", "Ресурсы и сведения",
                entry("Батарея", "Энергосбережение и системная статистика батареи",
                        Settings.ACTION_BATTERY_SAVER_SETTINGS),
                entry("Хранилище", "Использование внутреннего пространства",
                        Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
                entry("О телефоне", "Сведения об устройстве и версиях системы",
                        Settings.ACTION_DEVICE_INFO_SETTINGS));

        addSection(root, "MANA Settings", "Параметры самого центра настроек",
                entry("Сведения о MANA Settings", "Версия приложения и системное управление им",
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, getPackageName()));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(dp(14), dp(13), dp(14), dp(13));
        footer.setBackground(rounded(SURFACE_ALT, dp(14), OUTLINE));
        addText(footer, "Важно", 13, ACCENT, true);
        addText(footer,
                "MANA Settings не подменяет Android System UI и не меняет защищённые параметры напрямую. "
                        + "Доступность отдельных экранов зависит от версии Android и прошивки производителя. "
                        + "Если экран отсутствует, откроется общий раздел настроек Android.",
                12, SECONDARY, false, dp(5), 0);
        root.addView(footer, marginParams(-1, -2, 0, dp(20), 0, 0));

        addText(root, "MANA OS • Settings module", 11, SECONDARY, false, dp(8), 0);
        setContentView(scroll);
    }

    private void addDeviceCard(LinearLayout root) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(14), dp(15), dp(14));
        card.setBackground(rounded(SURFACE, dp(16), OUTLINE));

        addText(card, "Текущее устройство", 13, ACCENT, true);
        String model = safe(Build.MANUFACTURER) + " " + safe(Build.MODEL);
        addText(card, model.trim(), 17, PRIMARY, true, dp(5), 0);
        addText(card, "Android " + safe(Build.VERSION.RELEASE)
                + " • API " + Build.VERSION.SDK_INT,
                12, SECONDARY, false, dp(4), 0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            addText(card, "Патч безопасности: " + safe(Build.VERSION.SECURITY_PATCH),
                    12, SECONDARY, false, dp(3), 0);
        }
        root.addView(card, marginParams(-1, -2, 0, dp(20), 0, 0));
    }

    private void addSection(LinearLayout root, String title, String subtitle, SettingEntry... entries) {
        addText(root, title, 18, PRIMARY, true, dp(17), dp(2));
        addText(root, subtitle, 12, SECONDARY, false, 0, dp(8));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(9), dp(5), dp(9), dp(5));
        card.setBackground(rounded(SURFACE_ALT, dp(16), OUTLINE));

        for (int i = 0; i < entries.length; i++) {
            addEntry(card, entries[i]);
            if (i < entries.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(OUTLINE);
                card.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
            }
        }
        root.addView(card, marginParams(-1, -2, 0, dp(5), 0, 0));
    }

    private void addEntry(LinearLayout parent, SettingEntry entry) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(12), dp(8), dp(12));
        row.setMinimumHeight(dp(68));
        row.setBackground(rounded(SURFACE, dp(11), Color.TRANSPARENT));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(entry.title + ". " + entry.description);
        row.setOnClickListener(view -> openEntry(entry));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(entry.title, 14, PRIMARY, true);
        TextView description = text(entry.description, 11, SECONDARY, false);
        labels.addView(title);
        labels.addView(description, marginParams(-1, -2, 0, dp(3), 0, 0));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView arrow = text("›", 27, ACCENT, false);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(28), -2));
        parent.addView(row, marginParams(-1, -2, 0, 0, 0, 0));
    }

    private void openEntry(SettingEntry entry) {
        Intent intent = new Intent(entry.action);
        if (entry.packageName != null) {
            if (Settings.ACTION_APPLICATION_DETAILS_SETTINGS.equals(entry.action)) {
                intent.setData(Uri.fromParts("package", entry.packageName, null));
            } else {
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, entry.packageName);
            }
        }

        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            openGeneralSettings(entry.title);
        }
    }

    private void openGeneralSettings(String requestedSection) {
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
            Toast.makeText(this,
                    "Отдельный экран «" + requestedSection
                            + "» недоступен. Открыты общие настройки Android.",
                    Toast.LENGTH_LONG).show();
        } catch (ActivityNotFoundException | SecurityException failure) {
            Toast.makeText(this, "Android не предоставил экран системных настроек.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private SettingEntry entry(String title, String description, String action) {
        return new SettingEntry(title, description, action, null);
    }

    private SettingEntry entry(String title, String description, String action, String packageName) {
        return new SettingEntry(title, description, action, packageName);
    }

    private void addText(LinearLayout parent, String value, int size, int color, boolean bold) {
        addText(parent, value, size, color, bold, 0, 0);
    }

    private void addText(LinearLayout parent, String value, int size, int color,
            boolean bold, int top, int bottom) {
        parent.addView(text(value, size, color, bold),
                marginParams(-1, -2, 0, top, 0, bottom));
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable rounded(int fill, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (stroke != Color.TRANSPARENT) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private LinearLayout.LayoutParams marginParams(int width, int height,
            int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(left, top, right, bottom);
        return params;
    }

    private String safe(String value) {
        return value == null || value.trim().isEmpty() ? "Неизвестно" : value;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static final class SettingEntry {
        final String title;
        final String description;
        final String action;
        final String packageName;

        SettingEntry(String title, String description, String action, String packageName) {
            this.title = title;
            this.description = description;
            this.action = action;
            this.packageName = packageName;
        }
    }
}
