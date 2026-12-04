package com.mana.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Build
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class ManaAgentPairingActivity : Activity() {
    private var pairingToken: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent?.data
        val validRequest = callingPackage == "com.mana.agent" &&
            intent?.action == Intent.ACTION_VIEW &&
            data != null && data.scheme == "mana" && data.host == "agent" && data.path == "/pair"
        if (!validRequest) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        pairingToken = ManaAgentCredentials.getOrCreateToken(this)
        runCatching {
            val engineIntent = Intent(this, ManaEngineService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(engineIntent)
            else startService(engineIntent)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(30, 42, 30, 30)
            setBackgroundColor(Color.rgb(7, 20, 38))
        }
        root.addView(TextView(this).apply {
            text = "ПОДКЛЮЧЕНИЕ MANA AGENT"
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Отдельное приложение MANA Agent запрашивает доступ к единому MANA Brain на этом устройстве. Сервер будет слушать только локальный адрес 127.0.0.1 и не будет доступен из Wi-Fi или интернета."
            textSize = 15f
            setTextColor(Color.rgb(205, 226, 244))
            setPadding(0, 24, 0, 24)
        })
        root.addView(TextView(this).apply {
            text = "Адрес: ${ManaAgentCredentials.LOCAL_ENDPOINT}\nТокен хранится в Android Keystore и будет передан только приложению MANA Agent после твоего нажатия."
            textSize = 14f
            setTextColor(Color.rgb(84, 200, 245))
        })
        root.addView(Button(this).apply {
            text = "Разрешить подключение MANA Agent"
            setOnClickListener {
                val result = Intent()
                    .putExtra("mana_agent_endpoint", ManaAgentCredentials.LOCAL_ENDPOINT)
                    .putExtra("mana_agent_token", pairingToken)
                setResult(RESULT_OK, result)
                finish()
            }
        })
        root.addView(Button(this).apply {
            text = "Отозвать старый токен и выдать новый"
            setOnClickListener {
                pairingToken = ManaAgentCredentials.rotateToken(this@ManaAgentPairingActivity)
                setResult(RESULT_CANCELED)
                root.findViewWithTag<TextView>("pairing_status")?.text =
                    "Токен обновлён. Повтори подключение из MANA Agent."
            }
        })
        root.addView(TextView(this).apply {
            tag = "pairing_status"
            text = "Ничего не передаётся, пока ты не нажмёшь «Разрешить подключение»."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, 18, 0, 0)
        })
        setContentView(root)
    }
}
