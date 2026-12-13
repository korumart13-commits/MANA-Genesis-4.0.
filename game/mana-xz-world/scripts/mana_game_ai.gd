extends Node
class_name ManaGameAI

signal response_chunk(text: String)
signal response_finished
signal response_ready(text: String)
signal world_action_received(action: Dictionary)
signal status_changed(text: String)
signal speech_received(text: String)

const PLUGIN_NAME := "MANAInGameBrain"
var _plugin: Object
var _last_response := ""

func _ready() -> void:
    if Engine.has_singleton(PLUGIN_NAME):
        _plugin = Engine.get_singleton(PLUGIN_NAME)
        _plugin.mana_model_ready.connect(_on_model_ready)
        _plugin.mana_model_error.connect(_on_model_error)
        _plugin.mana_model_download_progress.connect(_on_model_download_progress)
        _plugin.mana_response_chunk.connect(_on_response_chunk)
        _plugin.mana_response_finished.connect(_on_response_finished)
        _plugin.mana_response_complete.connect(_on_response_complete)
        _plugin.mana_world_action.connect(_on_world_action)
        _plugin.mana_speech_result.connect(_on_speech_result)
        _plugin.mana_speech_error.connect(func(message: String): status_changed.emit(message))
        status_changed.emit("Локальный игровой ИИ подключён")
    else:
        status_changed.emit("Локальный игровой ИИ доступен в Android-сборке")

func is_available() -> bool:
    return _plugin != null

func is_model_ready() -> bool:
    return _plugin != null and _plugin.isModelReady()

func choose_model() -> void:
    if _plugin != null:
        _plugin.chooseModel()
    else:
        status_changed.emit("Нативный игровой ИИ не подключён")

func download_default_model() -> void:
    if _plugin != null:
        _plugin.downloadDefaultModel()
    else:
        status_changed.emit("Нативный MonoEngine доступен в Android-сборке")

func ask(message: String, world_state: String) -> void:
    _last_response = ""
    if _plugin == null:
        status_changed.emit("Нативный игровой ИИ не подключён")
    elif not _plugin.isModelReady():
        status_changed.emit("Сначала выбери локальную модель .litertlm")
    else:
        _plugin.sendMessage(message, world_state)

func speak(text: String) -> void:
    if _plugin != null:
        _plugin.speak(text)

func listen() -> void:
    if _plugin != null:
        _plugin.startListening()

func _on_model_ready(name: String) -> void:
    status_changed.emit("MonoEngine запущен · " + name)

func _on_model_download_progress(message: String) -> void:
    status_changed.emit(message)

func _on_model_error(message: String) -> void:
    status_changed.emit(message)
    response_finished.emit()

func _on_response_chunk(chunk: String) -> void:
    _last_response += chunk
    response_chunk.emit(chunk)

func _on_response_complete(text: String) -> void:
    _last_response = text.strip_edges()
    response_ready.emit(_last_response)

func _on_world_action(payload: String) -> void:
    var parsed: Variant = JSON.parse_string(payload)
    if parsed is Dictionary:
        world_action_received.emit(parsed)

func _on_response_finished() -> void:
    response_finished.emit()
    if not _last_response.is_empty():
        speak(_last_response)

func _on_speech_result(text: String) -> void:
    speech_received.emit(text)
