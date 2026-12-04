package com.mana.launcher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Safe recovery hub. It diagnoses and opens owner-controlled Android settings;
 * it never writes vehicle ECUs, resets radios silently, wipes user data or flashes firmware.
 */
class ManaRecoveryHubActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(4, 7, 14)
        window.navigationBarColor = android.graphics.Color.rgb(4, 7, 14)
        setContent { ManaRecoveryHubScreen() }
    }
}

@androidx.compose.runtime.Composable
private fun ManaRecoveryHubScreen() {
    val context = LocalContext.current
    val navy = Color(0xFF071426)
    val panel = Color(0xFF102B50)
    val accent = Color(0xFF54C8F5)
    val foreground = Color(0xFFEAF4FF)
    val muted = Color(0xFF91A9C5)

    fun openSettings(action: String, fallback: String = Settings.ACTION_SETTINGS) {
        runCatching { context.startActivity(Intent(action)) }
            .onFailure { context.startActivity(Intent(fallback)) }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(navy).verticalScroll(rememberScrollState()).padding(18.dp)
    ) {
        Text("MANA • RECOVERY", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Центр восстановления", color = foreground, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Диагностика, безопасные подсказки и переходы к штатным инструментам Android.", color = muted, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))

        RecoveryTile(
            "🚘  ДИАГНОСТИКА АВТОМОБИЛЯ",
            "Чтение стандартных датчиков OBD-II через уже сопряжённый ELM327 Bluetooth Classic SPP. Только Mode 01: обороты, скорость, охлаждающая жидкость и напряжение. Никаких сбросов ошибок или команд управления.",
            "Открыть OBD-II монитор",
            panel, foreground, muted
        ) {
            context.startActivity(Intent(context, ManaVehicleDiagnosticsActivity::class.java))
        }

        Spacer(Modifier.height(10.dp))
        RecoveryTile(
            "◉  ВОССТАНОВЛЕНИЕ СВЯЗИ",
            "Проверка доступных настроек Wi-Fi, мобильной сети и Bluetooth. Сброс сетевых параметров выполняется только владельцем в системных настройках Android.",
            "Открыть настройки сети",
            panel, foreground, muted
        ) { openSettings(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS) }

        Spacer(Modifier.height(10.dp))
        RecoveryTile(
            "⚙  ВОССТАНОВЛЕНИЕ СИСТЕМЫ",
            "Проверка состояния MANA Engine, локальной модели, памяти и журналов. Затем — штатные настройки приложений и хранилища. Очистка данных, сброс телефона, root и прошивка не запускаются автоматически.",
            "Запустить диагностику MANA",
            panel, foreground, muted
        ) { context.startActivity(Intent(context, ManaSystemStatusActivity::class.java)) }

        Spacer(Modifier.height(10.dp))
        RecoveryTile(
            "▣  РАЗРЕШЕНИЯ И ХРАНИЛИЩЕ",
            "Проверь разрешения MANA и доступное место перед восстановлением модели или приложения. Ничего не удаляется.",
            "Открыть сведения о MANA",
            panel, foreground, muted
        ) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        }

        Spacer(Modifier.height(18.dp))
        Text(
            "Границы безопасности: для реальной диагностики автомобиля нужен совместимый OBD-II адаптер и отдельный проверенный протокол. MANA не будет выдавать предположение за диагностику и не станет отправлять команды, влияющие на тормоза, двигатель, рулевое управление или подушки безопасности.",
            color = muted, fontSize = 11.sp
        )
    }
}

@androidx.compose.runtime.Composable
private fun RecoveryTile(
    title: String,
    description: String,
    action: String,
    panel: Color,
    foreground: Color,
    muted: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(15.dp)
    ) {
        Text(title, color = foreground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(7.dp))
        Text(description, color = muted, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF1765A8))
                .clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(action, color = foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
