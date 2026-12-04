package com.mana.agent

import android.app.job.JobParameters
import android.app.job.JobService
import java.util.concurrent.Executors

class AgentJobService : JobService() {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onStartJob(params: JobParameters): Boolean {
        if (!AgentPrefs.autonomous(this)) return false
        executor.execute {
            try {
                val client = BridgeClient(this)
                val health = client.health()
                if (!health.ok) {
                    AgentLog.add(this, "Фоновый цикл: Bridge недоступен (${health.message}).")
                } else {
                    val claim = client.claimTask()
                    if (!claim.ok) {
                        AgentLog.add(this, "Не удалось получить задание: ${claim.message}")
                    } else {
                        val taskJson = claim.body?.optJSONObject("task")
                        if (taskJson != null) processTask(client, taskJson)
                        else AgentLog.add(this, "Фоновый цикл: новых заданий нет.")
                    }
                }
            } catch (e: Exception) {
                AgentLog.add(this, "Фоновый цикл завершился ошибкой: ${e.javaClass.simpleName}.")
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    private fun processTask(client: BridgeClient, source: org.json.JSONObject) {
        val envelope = org.json.JSONObject().put("protocol", "mana-agent/1").put("task", source)
        val task = AgentTask.parse(envelope)
        if (task == null) {
            AgentLog.add(this, "Отклонено задание с неверным форматом или истёкшим сроком.")
            return
        }
        val service = ManaAccessibilityService.active
        val status: String
        val summary: String
        when (task.action) {
            "status_report" -> {
                status = "completed"
                summary = "Agent online; Accessibility: ${service != null}; OCR: ${ObservationStore.capturedAt > 0}."
            }
            "inspect_ui" -> {
                val observed = ObservationStore.latestText
                if (observed.isBlank()) {
                    status = "blocked"
                    summary = "Нет свежего текста интерфейса. Запустите наблюдение и разрешите доступ к нужному приложению."
                } else if (task.requiresConfirmation) {
                    status = "blocked"
                    summary = "Brain пометил передачу данных требующей подтверждения; автоматическая передача отклонена."
                } else if (AgentPrefs.shareObservations(this)) {
                    val sent = client.submitObservation(observed)
                    status = if (sent.ok) "completed" else "blocked"
                    summary = if (sent.ok) "OCR передан по предварительно включённому разрешению пользователя."
                        else "Передача наблюдения не удалась: ${sent.message}"
                } else {
                    status = "blocked"
                    summary = "Передача Brain выключена настройкой приватности."
                }
            }
            "tap_text", "go_back" -> {
                val rejection = AgentTaskPolicy.rejectionReason(
                    action = task.action,
                    targetPackage = task.targetPackage,
                    targetText = task.targetText,
                    requiresConfirmation = task.requiresConfirmation,
                    automaticActionsEnabled = AgentPrefs.automaticActions(this),
                    allowedPackages = AgentPrefs.allowedPackages(this)
                )
                if (rejection != null || service == null) {
                    status = "blocked"
                    summary = rejection ?: "Служба Accessibility не включена пользователем."
                } else {
                    val done = if (task.action == "tap_text")
                        service.tapText(task.targetPackage, task.targetText)
                    else service.goBack(task.targetPackage)
                    status = if (done) "completed" else "blocked"
                    summary = if (done) "Разрешённое действие выполнено."
                        else "Действие не выполнено: цель не найдена или политика безопасности отклонила операцию."
                }
            }
            else -> {
                status = "blocked"
                summary = "Тип действия не поддерживается этой версией Agent."
            }
        }
        val posted = client.submitResult(task.id, status, summary)
        AgentLog.add(this, "Задание ${task.id.take(24)}: $status; отчёт Brain: ${posted.ok}.")
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
