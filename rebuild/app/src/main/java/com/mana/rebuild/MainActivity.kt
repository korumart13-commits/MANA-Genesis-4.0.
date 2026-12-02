package com.mana.rebuild

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.widget.TextView
import com.mana.rebuild.core.engine.ManaBrainEngine
import com.mana.rebuild.core.engine.ManaBrainService

/**
 * Minimal host screen for the clean rebuild.
 * It prefers an installed local v2 pair and falls back to the existing v1 checkpoint.
 */
class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private var brainService: ManaBrainService? = null
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? ManaBrainService.LocalBinder ?: run {
                statusView.text = "MANA Brain: ошибка подключения службы"
                return
            }
            val connectedService = binder.service()
            brainService = connectedService
            statusView.text = "MANA Brain: поиск локальной модели v2…"

            connectedService.loadModelV2().whenComplete { v2Result, v2Error ->
                if (v2Error == null && v2Result is ManaBrainEngine.V2LoadResult.Loaded) {
                    runOnUiThread {
                        statusView.text = "MANA Brain v2: локальная модель загружена"
                    }
                } else {
                    loadV1Fallback(connectedService)
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            brainService = null
            statusView.text = "MANA Brain: служба отключена"
        }
    }

    private fun loadV1Fallback(service: ManaBrainService) {
        runOnUiThread {
            statusView.text = "MANA Brain: проверка локальной модели v1…"
        }
        service.loadModel().whenComplete { result, error ->
            runOnUiThread {
                if (error != null) {
                    statusView.text = "MANA Brain: ошибка загрузки модели"
                } else {
                    statusView.text = when (result) {
                        is ManaBrainEngine.LoadResult.Loaded ->
                            "MANA Brain v1: локальная модель загружена"
                        is ManaBrainEngine.LoadResult.Rejected ->
                            "MANA Brain: локальная модель пока не установлена"
                        null -> "MANA Brain: неизвестное состояние"
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusView = TextView(this).apply {
            text = "MANA GENESIS\n\nПодключение локального Brain…"
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setTextColor(0xFFEAF4FF.toInt())
            setBackgroundColor(0xFF071426.toInt())
        }
        setContentView(statusView)
    }

    override fun onStart() {
        super.onStart()
        bound = bindService(
            Intent(this, ManaBrainService::class.java),
            connection,
            BIND_AUTO_CREATE
        )
        if (!bound) statusView.text = "MANA Brain: не удалось подключить службу"
    }

    override fun onStop() {
        if (bound) {
            unbindService(connection)
            bound = false
            brainService = null
        }
        super.onStop()
    }
}
