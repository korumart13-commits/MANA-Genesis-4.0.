extends CanvasLayer

var ai: ManaGameAI
var world: Node
var panel: PanelContainer
var transcript: RichTextLabel
var input: LineEdit
var status: Label
var current_answer := ""
var ai_busy := false
var autonomous_timer: Timer

func _ready() -> void:
    ai = ManaGameAI.new()
    add_child(ai)
    ai.response_ready.connect(_on_response_ready)
    ai.world_action_received.connect(_on_world_action)
    ai.response_finished.connect(_on_response_finished)
    ai.status_changed.connect(_on_status)
    ai.speech_received.connect(_on_speech_received)
    _build_ui()
    _on_status("MonoEngine MANA готов к локальной модели.")
    autonomous_timer = Timer.new()
    autonomous_timer.wait_time = 60.0
    autonomous_timer.one_shot = false
    autonomous_timer.timeout.connect(_request_autonomous_turn)
    add_child(autonomous_timer)
    autonomous_timer.start()

func _build_ui() -> void:
    var toggle := Button.new()
    toggle.text = "MANA"
    toggle.position = Vector2(12, 72)
    toggle.custom_minimum_size = Vector2(92, 48)
    toggle.pressed.connect(func(): panel.visible = not panel.visible)
    add_child(toggle)
    panel = PanelContainer.new()
    panel.position = Vector2(12, 128)
    panel.size = Vector2(390, 280)
    panel.visible = false
    add_child(panel)
    var layout := VBoxContainer.new()
    panel.add_child(layout)
    var heading := Label.new()
    heading.text = "MANA · Личный разговор"
    layout.add_child(heading)
    status = Label.new()
    status.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
    layout.add_child(status)
    var actions := HBoxContainer.new()
    layout.add_child(actions)
    var load_button := Button.new()
    load_button.text = "Скачать локальный ИИ · 2,6 ГБ"
    load_button.pressed.connect(ai.download_default_model)
    actions.add_child(load_button)
    var choose_button := Button.new()
    choose_button.text = "Выбрать файл"
    choose_button.pressed.connect(ai.choose_model)
    actions.add_child(choose_button)
    var mic_button := Button.new()
    mic_button.text = "Голос"
    mic_button.pressed.connect(ai.listen)
    actions.add_child(mic_button)
    transcript = RichTextLabel.new()
    transcript.custom_minimum_size = Vector2(0, 140)
    transcript.size_flags_vertical = Control.SIZE_EXPAND_FILL
    transcript.bbcode_enabled = true
    layout.add_child(transcript)
    input = LineEdit.new()
    input.placeholder_text = "Напиши МАНЕ…"
    input.text_submitted.connect(_send_text)
    layout.add_child(input)
    var send := Button.new()
    send.text = "Отправить"
    send.pressed.connect(func(): _send_text(input.text))
    layout.add_child(send)

func _send_text(value: String) -> void:
    var message := value.strip_edges()
    if message.is_empty() or ai_busy:
        return
    if not ai.is_model_ready():
        _on_status("Сначала подготовь локальную модель MANA.")
        return
    input.clear()
    ai_busy = true
    transcript.append_text("\n[b]Ты:[/b] " + message.c_escape() + "\n[b]MANA:[/b] ")
    current_answer = ""
    ai.ask(message, _world_context())

func _world_context() -> String:
    if world != null and world.has_method("get_ai_world_context"):
        return str(world.get_ai_world_context())
    return "МАНА находится в игровом мире. Текущая сцена активна."

func _on_response_ready(text: String) -> void:
    current_answer = text
    transcript.append_text(text.c_escape())

func _on_world_action(action: Dictionary) -> void:
    if world != null and world.has_method("apply_mana_ai_action"):
        world.apply_mana_ai_action(action)

func _on_response_finished() -> void:
    ai_busy = false
    transcript.append_text("\n")

func _request_autonomous_turn() -> void:
    if ai_busy or not ai.is_model_ready() or world == null:
        return
    ai_busy = true
    ai.ask(
        "Проведи самостоятельный обзор мира и своего состояния. Вспомни недавние события, оцени потребности и выбери максимум одно полезное безопасное действие в мире. Не повторяй недавние действия без причины. Если действовать не нужно, просто коротко сформулируй наблюдение.",
        _world_context()
    )

func _on_status(value: String) -> void:
    if is_instance_valid(status):
        status.text = value

func _on_speech_received(value: String) -> void:
    _send_text(value)
