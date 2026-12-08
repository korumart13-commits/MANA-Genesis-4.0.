package com.mana.controlcenter;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * MANA's non-privileged quick-control dashboard.
 *
 * It reports public device metrics and opens the real Android settings UI.
 * It deliberately does not pretend to toggle protected radios or kill apps.
 */
public final class ManaControlCenterActivity extends Activity {
    private static final int BACKGROUND = Color.rgb(7, 20, 38);
    private static final int SURFACE = Color.rgb(16, 43, 80);
    private static final int SURFACE_ALT = Color.rgb(12, 34, 63);
    private static final int ACCENT = Color.rgb(84, 200, 245);
    private static final int PRIMARY = Color.rgb(234, 244, 255);
    private static final int SECONDARY = Color.rgb(164, 190, 216);
    private static final int OUTLINE = Color.rgb(30, 75, 116);

    private TextView ramValue;
    private TextView ramDetails;
    private MemoryRingView ramRing;
    private TextView batteryValue;
    private TextView batteryDetails;
    private TextView storageValue;
    private TextView storageDetails;
    private TextView deviceValue;
    private TextView deviceDetails;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(26), dp(20), dp(28));
        scroll.addView(root);

        addText(root, "MANA", 29, PRIMARY, true);
        addText(root, "Центр управления", 17, ACCENT, true, dp(2), 0);
        addText(root,
                "Состояние устройства и быстрые переходы к системным функциям Android.",
                12, SECONDARY, false, dp(6), dp(18));

        addMetrics(root);
        addText(root, "Быстрые действия", 19, PRIMARY, true, dp(22), dp(8));
        addActionGrid(root, new SettingAction[] {
                new SettingAction("Wi-Fi", "Сети и подключение", Settings.ACTION_WIFI_SETTINGS),
                new SettingAction("Bluetooth", "Наушники и устройства", Settings.ACTION_BLUETOOTH_SETTINGS),
                new SettingAction("Мобильная сеть", "SIM и оператор", Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
                new SettingAction("Геолокация", "Служба местоположения", Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        });
        addText(root, "Экран и звук", 19, PRIMARY, true, dp(20), dp(8));
        addActionGrid(root, new SettingAction[] {
                new SettingAction("Экран", "Яркость и дисплей", Settings.ACTION_DISPLAY_SETTINGS),
                new SettingAction("Звук", "Громкость и вибрация", Settings.ACTION_SOUND_SETTINGS),
                new SettingAction("Уведомления", "Системные уведомления", Settings.ACTION_APP_NOTIFICATION_SETTINGS),
                new SettingAction("Энергия", "Режим экономии батареи", Settings.ACTION_BATTERY_SAVER_SETTINGS)
        });
        addText(root, "Система и защита", 19, PRIMARY, true, dp(20), dp(8));
        addActionGrid(root, new SettingAction[] {
                new SettingAction("Приложения", "Установленные приложения", Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
                new SettingAction("Безопасность", "Защита и блокировка", Settings.ACTION_SECURITY_SETTINGS),
                new SettingAction("Приватность", "Панель конфиденциальности", Settings.ACTION_PRIVACY_SETTINGS),
                new SettingAction("Доступность", "Специальные возможности", Settings.ACTION_ACCESSIBILITY_SETTINGS)
        });

        View allSettings = actionCardView(new SettingAction("Все настройки Android",
                "Открыть штатное приложение системных настроек",
                Settings.ACTION_SETTINGS));
        root.addView(allSettings, margins(-1, dp(68), 0, dp(12), 0, 0));

        LinearLayout note = new LinearLayout(this);
        note.setOrientation(LinearLayout.VERTICAL);
        note.setPadding(dp(14), dp(13), dp(14), dp(13));
        note.setBackground(rounded(SURFACE_ALT, dp(14), OUTLINE));
        addText(note, "Работа с памятью", 13, ACCENT, true);
        addText(note,
                "Показатели RAM — системная оценка Android. MANA не завершает фоновые приложения "
                        + "и не обещает «очистку» оперативной памяти: Android сам управляет процессами "
                        + "и кэшем. Изменения Wi-Fi, Bluetooth и других защищённых параметров "
                        + "выполняются только в штатных системных экранах.",
                12, SECONDARY, false, dp(5), 0);
        root.addView(note, margins(-1, -2, 0, dp(18), 0, 0));

        TextView refresh = text("Обновить показатели", 13, ACCENT, true);
        refresh.setGravity(Gravity.CENTER);
        refresh.setPadding(dp(12), dp(12), dp(12), dp(12));
        refresh.setClickable(true);
        refresh.setFocusable(true);
        refresh.setOnClickListener(v -> refreshMetrics());
        root.addView(refresh, margins(-1, -2, 0, dp(8), 0, 0));

        setContentView(scroll);
        refreshMetrics();
    }

    private void addMetrics(LinearLayout root) {
        LinearLayout ramCard = createCard();
        addText(ramCard, "ОПЕРАТИВНАЯ ПАМЯТЬ", 11, ACCENT, true);
        LinearLayout ramSummary = new LinearLayout(this);
        ramSummary.setOrientation(LinearLayout.HORIZONTAL);
        ramSummary.setGravity(Gravity.CENTER_VERTICAL);
        ramRing = new MemoryRingView(this);
        ramSummary.addView(ramRing, new LinearLayout.LayoutParams(dp(124), dp(124)));

        LinearLayout ramLabels = new LinearLayout(this);
        ramLabels.setOrientation(LinearLayout.VERTICAL);
        ramLabels.setPadding(dp(13), 0, 0, 0);
        ramValue = text("Сбор данных…", 19, PRIMARY, true);
        ramLabels.addView(ramValue, margins(-1, -2, 0, dp(5), 0, 0));
        ramDetails = text("Показатели RAM", 12, SECONDARY, false);
        ramLabels.addView(ramDetails, margins(-1, -2, 0, 0, 0, 0));
        ramSummary.addView(ramLabels, new LinearLayout.LayoutParams(0, -2, 1f));
        ramCard.addView(ramSummary, margins(-1, -2, 0, dp(8), 0, 0));
        root.addView(ramCard, margins(-1, -2, 0, 0, 0, dp(10)));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout batteryCard = createCard();
        addText(batteryCard, "БАТАРЕЯ", 11, ACCENT, true);
        batteryValue = text("—", 20, PRIMARY, true);
        batteryCard.addView(batteryValue, margins(-1, -2, 0, dp(5), 0, 0));
        batteryDetails = text("Состояние недоступно", 11, SECONDARY, false);
        batteryCard.addView(batteryDetails);
        row.addView(batteryCard, new LinearLayout.LayoutParams(0, -1, 1f));

        LinearLayout storageCard = createCard();
        addText(storageCard, "ХРАНИЛИЩЕ", 11, ACCENT, true);
        storageValue = text("—", 20, PRIMARY, true);
        storageCard.addView(storageValue, margins(-1, -2, 0, dp(5), 0, 0));
        storageDetails = text("Состояние недоступно", 11, SECONDARY, false);
        storageCard.addView(storageDetails);
        LinearLayout.LayoutParams storageParams = new LinearLayout.LayoutParams(0, -1, 1f);
        storageParams.leftMargin = dp(8);
        row.addView(storageCard, storageParams);
        root.addView(row, margins(-1, -2, 0, 0, 0, dp(10)));

        LinearLayout deviceCard = createCard();
        addText(deviceCard, "УСТРОЙСТВО", 11, ACCENT, true);
        deviceValue = text("—", 16, PRIMARY, true);
        deviceCard.addView(deviceValue, margins(-1, -2, 0, dp(5), 0, 0));
        deviceDetails = text("Android", 11, SECONDARY, false);
        deviceCard.addView(deviceDetails);
        root.addView(deviceCard, margins(-1, -2, 0, 0, 0, 0));
    }

    private void refreshMetrics() {
        refreshMemory();
        refreshBattery();
        refreshStorage();
        refreshDevice();
    }

    private void refreshMemory() {
        try {
            ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (manager == null) throw new IllegalStateException("ActivityManager недоступен");
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            manager.getMemoryInfo(info);
            long total = Math.max(0L, info.totalMem);
            long available = Math.max(0L, Math.min(info.availMem, total));
            long used = Math.max(0L, total - available);
            int percent = total == 0L ? 0 : (int) Math.min(100L, used * 100L / total);

            ramValue.setText(formatBytes(used) + " используется");
            ramDetails.setText(formatBytes(available) + " доступно из " + formatBytes(total)
                    + (info.lowMemory ? " • Android сообщает о низком запасе RAM" : " • системный запас доступен"));
            ramRing.setUsage(percent);
        } catch (Exception error) {
            ramValue.setText("Недоступно");
            ramDetails.setText("Android не предоставил сведения об оперативной памяти");
            ramRing.setUsage(0);
        }
    }

    private void refreshBattery() {
        try {
            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) throw new IllegalStateException("Battery status unavailable");
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level < 0 || scale <= 0) throw new IllegalStateException("Battery level unavailable");
            int percent = Math.max(0, Math.min(100, level * 100 / scale));
            int state = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            String label;
            if (state == BatteryManager.BATTERY_STATUS_CHARGING) label = "Заряжается";
            else if (state == BatteryManager.BATTERY_STATUS_FULL) label = "Полностью заряжена";
            else if (plugged != 0) label = "Подключена к питанию";
            else label = "Работа от батареи";
            batteryValue.setText(percent + "%");
            batteryDetails.setText(label);
        } catch (Exception error) {
            batteryValue.setText("Недоступно");
            batteryDetails.setText("Нет данных батареи");
        }
    }

    private void refreshStorage() {
        try {
            StatFs stats = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            long total = Math.max(0L, stats.getTotalBytes());
            long available = Math.max(0L, Math.min(stats.getAvailableBytes(), total));
            long used = Math.max(0L, total - available);
            storageValue.setText(formatBytes(available) + " свободно");
            storageDetails.setText(formatBytes(used) + " занято");
        } catch (Exception error) {
            storageValue.setText("Недоступно");
            storageDetails.setText("Нет доступа к статистике хранилища");
        }
    }

    private void refreshDevice() {
        deviceValue.setText(android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
        deviceDetails.setText("Android " + android.os.Build.VERSION.RELEASE
                + " • API " + android.os.Build.VERSION.SDK_INT);
    }

    private void addActionGrid(LinearLayout root, SettingAction[] actions) {
        for (int i = 0; i < actions.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(actionCardView(actions[i]), new LinearLayout.LayoutParams(0, dp(76), 1f));
            if (i + 1 < actions.length) {
                LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, dp(76), 1f);
                right.leftMargin = dp(8);
                row.addView(actionCardView(actions[i + 1]), right);
            } else {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, dp(76), 1f));
            }
            root.addView(row, margins(-1, -2, 0, 0, 0, dp(8)));
        }
    }

    private View actionCardView(SettingAction action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(13), dp(9), dp(13), dp(9));
        card.setBackground(rounded(SURFACE_ALT, dp(14), OUTLINE));
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription(action.title + ". " + action.description);
        card.setOnClickListener(v -> openSettings(action));

        card.addView(text(action.title, 14, PRIMARY, true));
        card.addView(text(action.description, 11, SECONDARY, false),
                margins(-1, -2, 0, dp(3), 0, 0));
        return card;
    }

    private void openSettings(SettingAction action) {
        Intent intent = new Intent(action.action);
        if (Settings.ACTION_APP_NOTIFICATION_SETTINGS.equals(action.action)) {
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        }
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
                Toast.makeText(this,
                        "Отдельный экран недоступен. Открыты общие настройки Android.",
                        Toast.LENGTH_LONG).show();
            } catch (ActivityNotFoundException | SecurityException failure) {
                Toast.makeText(this, "Android не предоставил экран настроек.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        card.setBackground(rounded(SURFACE, dp(15), OUTLINE));
        return card;
    }

    private void addText(LinearLayout parent, String value, int size, int color, boolean bold) {
        addText(parent, value, size, color, bold, 0, 0);
    }

    private void addText(LinearLayout parent, String value, int size, int color,
            boolean bold, int top, int bottom) {
        parent.addView(text(value, size, color, bold), margins(-1, -2, 0, top, 0, bottom));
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

    private LinearLayout.LayoutParams margins(int width, int height,
            int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(left, top, right, bottom);
        return params;
    }

    private String formatBytes(long bytes) {
        return Formatter.formatFileSize(this, bytes);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    /**
     * Circular RAM usage indicator. Values are supplied by ActivityManager;
     * this view only visualizes them and does not change memory allocation.
     */
    private final class MemoryRingView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcBounds = new RectF();
        private int usagePercent;

        MemoryRingView(android.content.Context context) {
            super(context);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(dp(10));
            trackPaint.setStrokeCap(Paint.Cap.ROUND);
            trackPaint.setColor(OUTLINE);

            valuePaint.setColor(PRIMARY);
            valuePaint.setTextAlign(Paint.Align.CENTER);
            valuePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            valuePaint.setTextSize(dp(23));

            labelPaint.setColor(SECONDARY);
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTextSize(dp(10));
            progressPaint.setStyle(Paint.Style.STROKE);
            progressPaint.setStrokeWidth(dp(10));
            progressPaint.setStrokeCap(Paint.Cap.ROUND);
            progressPaint.setColor(ACCENT);
        }

        void setUsage(int percent) {
            usagePercent = Math.max(0, Math.min(100, percent));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float inset = dp(13);
            arcBounds.set(inset, inset, getWidth() - inset, getHeight() - inset);

            canvas.drawArc(arcBounds, -90f, 360f, false, trackPaint);
            canvas.drawArc(arcBounds, -90f, usagePercent * 3.6f, false, progressPaint);

            Paint.FontMetrics metrics = valuePaint.getFontMetrics();
            float valueBaseline = cy - (metrics.ascent + metrics.descent) / 2f - dp(5);
            canvas.drawText(usagePercent + "%", cx, valueBaseline, valuePaint);
            canvas.drawText("используется", cx, cy + dp(22), labelPaint);
        }

        private int dp(int value) {
            return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
        }
    }

    private static final class SettingAction {
        final String title;
        final String description;
        final String action;

        SettingAction(String title, String description, String action) {
            this.title = title;
            this.description = description;
            this.action = action;
        }
    }
}
