extends Node3D
## One persistent MANA identity; mood-driven wardrobe and autonomous apartment roaming.
signal mood_changed(mood: String)
signal outfit_changed(asset_path: String)

const OUTFITS := {
    "calm": "res://assets/characters/mana_avatar_genesis.gltf",
    "playful": "res://assets/characters/mana_avatar_genesis_casual.gltf",
    "focused": "res://assets/characters/mana_avatar_genesis_no_accessory.gltf",
    "happy": "res://assets/characters/mana_avatar_genesis_evening.gltf"
}
const WAYPOINTS := [
    Vector3(-1.0, 0.0, 0.7), Vector3(-2.4, 0.0, 0.6),
    Vector3(-3.2, 0.0, -0.6), Vector3(-1.0, 0.0, -2.1),
    Vector3(1.4, 0.0, -1.2), Vector3(2.2, 0.0, 0.4),
    Vector3(4.0, 0.0, 0.1), Vector3(4.0, 0.0, 2.9),
    Vector3(0.7, 0.0, 2.4)
]
const REQUIRED_ANIMATIONS := [
    "Idle", "Speaking", "Happy", "Playful", "Listening", "Thinking",
    "Wave", "Walk", "Run", "Nod", "Laugh", "Dance", "Sit", "Surprised"
]
@export var movement_speed: float = 1.05
@export var mood_interval_seconds: float = 42.0
var _model: Node3D
var _animation_player: AnimationPlayer
var _target := Vector3.ZERO
var _moods := ["calm", "playful", "focused", "happy"]
var _mood_index := 0
var _life_timer: Timer
var _external_animation := ""
var _external_animation_persistent := false
var _reaction_time_remaining := 0.0
var _listening_active := false
var _thinking_active := false

func _ready() -> void:
    randomize()
    add_to_group("mana_companion")
    _load_outfit(OUTFITS["calm"])
    _choose_target()
    _life_timer = Timer.new()
    _life_timer.wait_time = mood_interval_seconds
    _life_timer.one_shot = false
    _life_timer.timeout.connect(_on_life_cycle)
    add_child(_life_timer)
    _life_timer.start()

func _process(delta: float) -> void:
    var distance := global_position.distance_to(_target)
    if distance > 0.12:
        var direction := (_target - global_position).normalized()
        global_position = global_position.move_toward(_target, movement_speed * delta)
        if direction.length() > 0.01:
            var desired_yaw := atan2(direction.x, direction.z)
            rotation.y = lerp_angle(rotation.y, desired_yaw, minf(delta * 4.0, 1.0))

    if _reaction_time_remaining > 0.0:
        _reaction_time_remaining = maxf(0.0, _reaction_time_remaining - delta)
    if not _external_animation.is_empty():
        if _external_animation_persistent or _reaction_time_remaining > 0.0:
            _play_mood_animation(_external_animation)
            return
        _external_animation = ""

    if distance > 0.12:
        _play_mood_animation("walk")
    else:
        _play_mood_animation(_moods[_mood_index])
        if randf() < delta * 0.18:
            _choose_target()

func _on_life_cycle() -> void:
    _mood_index = (_mood_index + 1 + randi_range(0, 1)) % _moods.size()
    var mood: String = _moods[_mood_index]
    mood_changed.emit(mood)
    _load_outfit(OUTFITS[mood])
    _choose_target()

func _choose_target() -> void:
    var candidate: Vector3 = WAYPOINTS[randi_range(0, WAYPOINTS.size() - 1)]
    if candidate.distance_to(global_position) < 0.8:
        candidate = WAYPOINTS[(WAYPOINTS.find(candidate) + 3) % WAYPOINTS.size()]
    _target = candidate

func _load_outfit(asset_path: String) -> void:
    var packed := load(asset_path) as PackedScene
    if packed == null:
        push_warning("MANA outfit asset unavailable: " + asset_path)
        return
    if _model != null:
        _model.queue_free()
    _model = packed.instantiate() as Node3D
    if _model == null:
        push_warning("MANA glTF root is not a Node3D: " + asset_path)
        return
    add_child(_model)
    _animation_player = _model.find_child("AnimationPlayer", true, false) as AnimationPlayer
    if _animation_player == null:
        push_error("MANA glTF is missing its AnimationPlayer: " + asset_path)
    else:
        for clip_name in REQUIRED_ANIMATIONS:
            if not _animation_player.has_animation(clip_name):
                push_error("MANA glTF animation is missing after import: " + clip_name + " in " + asset_path)
    outfit_changed.emit(asset_path)
    if not _external_animation.is_empty() and (_external_animation_persistent or _reaction_time_remaining > 0.0):
        _play_mood_animation(_external_animation)
    else:
        _play_mood_animation(_moods[_mood_index])

func _play_mood_animation(mood: String) -> void:
    if _animation_player == null:
        return
    var preferred := "Idle"
    match mood:
        "walk":
            preferred = "Walk"
        "run":
            preferred = "Run"
        "listening":
            preferred = "Listening"
        "thinking":
            preferred = "Thinking"
        "wave":
            preferred = "Wave"
        "happy":
            preferred = "Happy"
        "playful":
            preferred = "Playful"
        "laugh":
            preferred = "Laugh"
        "dance":
            preferred = "Dance"
        "sit":
            preferred = "Sit"
        "surprised":
            preferred = "Surprised"
    if _animation_player.has_animation(preferred) and _animation_player.current_animation != preferred:
        _animation_player.play(preferred)

## Public reaction hooks for a future native/game bridge.
func react_to_user() -> void:
    # Persistent conversation states take priority over a brief greeting reaction.
    if _listening_active or _thinking_active:
        return
    _external_animation = "wave"
    _external_animation_persistent = false
    _reaction_time_remaining = 1.8
    _play_mood_animation(_external_animation)

func set_listening_state(active: bool) -> void:
    _listening_active = active
    _refresh_external_animation()

func set_thinking_state(active: bool) -> void:
    _thinking_active = active
    _refresh_external_animation()

func _refresh_external_animation() -> void:
    if _thinking_active:
        _external_animation = "thinking"
        _external_animation_persistent = true
        _reaction_time_remaining = 0.0
    elif _listening_active:
        _external_animation = "listening"
        _external_animation_persistent = true
        _reaction_time_remaining = 0.0
    else:
        _external_animation = ""
        _external_animation_persistent = false
        _reaction_time_remaining = 0.0
