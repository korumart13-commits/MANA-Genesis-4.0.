package com.mana.nativeworld

import android.content.Context
import com.mana.os.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Connects the existing MANA OS Microworld core to the native 3D game.
 * The store is app-private and persists simulation metadata; chat transcripts and secrets
 * are deliberately not copied into this simulation journal.
 */
class ManaMicroworldBridge(context: Context) {
    private val service = ManaMicroworldService(PreferencesMicroworldStore(context))
    private var rootSpaceId: String

    init {
        val existing = service.snapshot().spaces.firstOrNull()
        rootSpaceId = existing?.id ?: service.createSpace(
            name = "MANA Living World",
            description = "Persistent simulation space shared by MANA OS and the native world."
        ).id
    }

    @Synchronized
    fun recordPlayerTurn() {
        service.recordObservation(
            rootSpaceId,
            MicroworldEvidenceKind.USER_INPUT,
            "Игрок инициировал новый ход общения с MANA.",
            "game.native.player"
        )
    }

    @Synchronized
    fun recordWorldOutcome(action: String, success: Boolean, worldSummary: String) {
        val safeAction = action.take(120).ifBlank { "unknown" }
        val safeSummary = worldSummary.take(900)
        service.recordObservation(
            rootSpaceId,
            MicroworldEvidenceKind.SIMULATION,
            "Действие '$safeAction': ${if (success) "успешно" else "не выполнено"}. $safeSummary",
            "game.native.world.feedback"
        )
    }

    @Synchronized
    fun promptContext(): String {
        val snapshot = service.snapshot()
        val recent = snapshot.observations.takeLast(12)
        return buildString {
            append("ОБЩАЯ ПАМЯТЬ MANA MICROWORLD (revision=${snapshot.revision}): ")
            append("пространств=${snapshot.spaces.size}, объектов=${snapshot.objects.size}, ")
            append("наблюдений=${snapshot.observations.size}, экспериментов=${snapshot.experiments.size}.\n")
            append("Последние подтверждённые результаты симуляции:\n")
            recent.forEach { append("- ${it.statement}\n") }
            append("Используй эти записи как историю последствий, не выдумывай отсутствующие результаты.")
        }
    }

    private class PreferencesMicroworldStore(context: Context) : MicroworldStore {
        private val prefs = context.getSharedPreferences("mana_microworld_v1", Context.MODE_PRIVATE)

        @Synchronized
        override fun load(): MicroworldSnapshot {
            val raw = prefs.getString("snapshot", null) ?: return MicroworldSnapshot()
            val json = JSONObject(raw)
            fun instant(value: JSONObject, key: String) = Instant.ofEpochMilli(value.getLong(key))
            val spacesJson = json.getJSONArray("spaces")
            val spaces = List(spacesJson.length()) { i ->
                val x = spacesJson.getJSONObject(i)
                MicroworldSpace(x.getString("id"), x.getString("name"), x.optString("description"), x.optString("parentId").takeIf { it.isNotBlank() }, instant(x, "createdAt"))
            }
            val objectsJson = json.getJSONArray("objects")
            val objects = List(objectsJson.length()) { i ->
                val x = objectsJson.getJSONObject(i)
                val tagsJson = x.getJSONArray("tags")
                val tags = buildSet { for (n in 0 until tagsJson.length()) add(tagsJson.getString(n)) }
                MicroworldObject(x.getString("id"), x.getString("spaceId"), x.getString("name"), x.optString("description"), tags, instant(x, "createdAt"))
            }
            val observationsJson = json.getJSONArray("observations")
            val observations = List(observationsJson.length()) { i ->
                val x = observationsJson.getJSONObject(i)
                MicroworldObservation(x.getString("id"), x.optString("subjectId").takeIf { it.isNotBlank() }, MicroworldEvidenceKind.valueOf(x.getString("kind")), x.getString("statement"), x.getString("source"), instant(x, "observedAt"))
            }
            val experimentsJson = json.getJSONArray("experiments")
            val experiments = List(experimentsJson.length()) { i ->
                val x = experimentsJson.getJSONObject(i)
                val completed = if (x.isNull("completedAt")) null else Instant.ofEpochMilli(x.getLong("completedAt"))
                MicroworldExperiment(x.getString("id"), x.getString("spaceId"), x.getString("hypothesis"), x.getString("procedure"), MicroworldExperimentState.valueOf(x.getString("state")), x.optString("outcome").takeIf { it.isNotBlank() }, instant(x, "createdAt"), completed)
            }
            return MicroworldSnapshot(
                revision = json.getLong("revision"),
                runState = MicroworldRunState.valueOf(json.getString("runState")),
                spaces = spaces, objects = objects, observations = observations, experiments = experiments
            )
        }

        @Synchronized
        override fun save(snapshot: MicroworldSnapshot) {
            val json = JSONObject()
                .put("revision", snapshot.revision)
                .put("runState", snapshot.runState.name)
            json.put("spaces", JSONArray().apply {
                snapshot.spaces.forEach { x -> put(JSONObject().put("id", x.id).put("name", x.name).put("description", x.description).put("parentId", x.parentId ?: JSONObject.NULL).put("createdAt", x.createdAt.toEpochMilli())) }
            })
            json.put("objects", JSONArray().apply {
                snapshot.objects.forEach { x -> put(JSONObject().put("id", x.id).put("spaceId", x.spaceId).put("name", x.name).put("description", x.description).put("tags", JSONArray(x.tags.toList())).put("createdAt", x.createdAt.toEpochMilli())) }
            })
            json.put("observations", JSONArray().apply {
                snapshot.observations.forEach { x -> put(JSONObject().put("id", x.id).put("subjectId", x.subjectId ?: JSONObject.NULL).put("kind", x.kind.name).put("statement", x.statement).put("source", x.source).put("observedAt", x.observedAt.toEpochMilli())) }
            })
            json.put("experiments", JSONArray().apply {
                snapshot.experiments.forEach { x -> put(JSONObject().put("id", x.id).put("spaceId", x.spaceId).put("hypothesis", x.hypothesis).put("procedure", x.procedure).put("state", x.state.name).put("outcome", x.outcome ?: JSONObject.NULL).put("createdAt", x.createdAt.toEpochMilli()).put("completedAt", x.completedAt?.toEpochMilli() ?: JSONObject.NULL)) }
            })
            check(prefs.edit().putString("snapshot", json.toString()).commit()) {
                "Не удалось сохранить состояние MANA Microworld"
            }
        }
    }
}
