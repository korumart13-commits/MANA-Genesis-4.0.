extends Node3D
## MANA Virtual World: compact mobile-first survival/creative sandbox.
const AVATAR := "res://assets/characters/mana_avatar_genesis_casual.gltf"
var avatar_style := "casual"
var avatar_accessory := true
var character_name := "MANA"
var player_skin_tone := "light"
var player_outfit_style := "blue"
const SAVE_PATH := "user://mana_virtual_world.cfg"
const WORLD_SIZE := 48.0 # Compact room-first starter region.
const WORLD_EXTENT := 190000.0 # 190 km region streamed in small chunks as it is explored.
const STREAM_CHUNK_SIZE := 48.0
const STREAM_RADIUS := 1
const RESOURCE_COUNT := 10
var player: CharacterBody3D
var camera: Camera3D
var mana: Node3D
var mana_target := Vector3.ZERO
var mana_energy := 100.0
var mana_inventory := {"wood": 0, "stone": 0, "crystal": 0}
var mana_memory: Array[String] = []
var mana_goal := "explore"
var mana_mood := "curious"
var mana_social := 50.0
var mana_decision_timer := 0.0
var mana_ai_override_timer := 0.0
var mana_last_animation := ""
var mana_interaction_cooldown := 0.0
var observation_mode := false
var map_panel: Control
var player_marker: ColorRect
var mana_marker: ColorRect
var held := {"forward": false, "back": false, "left": false, "right": false}
var inventory := {"wood": 0, "stone": 0, "crystal": 0}
var resource_nodes: Array[Node3D] = []
var wildlife: Array[Node3D] = []
var peaceful_villagers: Array[Node3D] = []
var creative_eggs := {"deer": 99, "rabbit": 99, "villager": 99}
var wildlife_targets: Dictionary = {}
var remote_players: Dictionary = {}
var network_send_timer := 0.0
var house_nodes: Array[Node3D] = []
var creative := true
var mana_world_creation_started := false
var day_time := 0.32
var autosave_timer := 0.0
var hud_label: Label
var message_label: Label
var world_rng := RandomNumberGenerator.new()
var world_seed: int = 0
var streamed_chunks: Dictionary = {}
var pending_chunk_keys: Array[Vector2i] = []
var stream_update_timer := 0.0
var collected_resource_ids: Array[int] = []
var noise := FastNoiseLite.new()
var startup_label: Label

func _ready() -> void:
    _make_startup_overlay()
    _write_startup_log("BOOT: scene entered")
    _configure_input()
    var saved_config := ConfigFile.new()
    if saved_config.load(SAVE_PATH) == OK:
        world_seed = int(saved_config.get_value("world", "seed", 0))
        avatar_style = str(saved_config.get_value("character", "style", "casual"))
        avatar_accessory = bool(saved_config.get_value("character", "accessory", true))
        character_name = str(saved_config.get_value("character", "name", "MANA"))
        player_skin_tone = str(saved_config.get_value("player_avatar", "skin", "light"))
        player_outfit_style = str(saved_config.get_value("player_avatar", "outfit", "blue"))
    if world_seed == 0:
        world_rng.randomize()
        world_seed = int(world_rng.randi())
    world_rng.seed = world_seed
    noise.seed = world_seed
    noise.frequency = 0.018
    call_deferred("_build_world_in_stages")


func _build_world_in_stages() -> void:
    # Bring the playable scene up first. Decorative systems are generated only
    # after the player, MANA and HUD are visible and input can be processed.
    _set_startup_status("Создаём окружение…")
    _make_environment()
    await get_tree().process_frame
    _set_startup_status("Формируем рельеф…")
    _make_terrain()
    _make_starting_room()
    await get_tree().process_frame
    _make_water_bodies()
    await get_tree().process_frame
    _set_startup_status("Подготавливаем персонажей…")
    _make_player()
    await get_tree().process_frame
    _make_mana()
    await get_tree().process_frame
    _make_hud()
    _load_world()
    await get_tree().process_frame
    _set_startup_status("Мир открыт · загружаем окружение…")
    _write_startup_log("BOOT: playable scene ready; mana=%s" % str(mana != null))
    _say("Добро пожаловать в игру")
    var character_config := ConfigFile.new()
    var has_character_setup := character_config.load(SAVE_PATH) == OK and bool(character_config.get_value("character", "setup_done", false))
    if not has_character_setup:
        call_deferred("_show_character_setup")
    get_tree().create_timer(2.0).timeout.connect(func():
        if is_instance_valid(startup_label): startup_label.get_parent().queue_free()
    )
    get_tree().create_timer(8.0).timeout.connect(_mana_begin_world_creation)


func _build_world_decoration_in_background() -> void:
    await get_tree().create_timer(1.0).timeout
    _set_startup_status("Добавляем растительность…")
    _make_grass()
    await get_tree().process_frame
    _make_forests()
    await get_tree().process_frame
    _make_wildlife()
    await get_tree().process_frame
    _make_village()
    await get_tree().process_frame
    _make_resources()
    await get_tree().process_frame
    _update_world_streaming(true)
    _write_startup_log("BOOT: world decoration ready; resources=%d houses=%d" % [resource_nodes.size(), house_nodes.size()])

func _unhandled_input(event: InputEvent) -> void:
    var viewport_width := get_viewport().get_visible_rect().size.x
    if event is InputEventScreenDrag and event.position.x > viewport_width * 0.35:
        player.rotation.y -= event.relative.x * 0.004
        camera.rotation_degrees.x = clampf(camera.rotation_degrees.x - event.relative.y * 0.12, -65.0, 5.0)
    elif event is InputEventMouseMotion and Input.is_mouse_button_pressed(MOUSE_BUTTON_RIGHT):
        player.rotation.y -= event.relative.x * 0.004
        camera.rotation_degrees.x = clampf(camera.rotation_degrees.x - event.relative.y * 0.12, -65.0, 5.0)

func _process(delta: float) -> void:
    day_time = fposmod(day_time + delta / 900.0, 1.0)
    autosave_timer += delta
    stream_update_timer += delta
    if stream_update_timer >= 1.0:
        stream_update_timer = 0.0
        _update_world_streaming(false)
    if autosave_timer >= 30.0:
        autosave_timer = 0.0
        _save_world()
    var sun := get_node_or_null("Sun") as DirectionalLight3D
    if sun:
        sun.rotation_degrees.x = -90.0 + day_time * 360.0
        sun.light_energy = 0.18 + maxf(0.0, sin(day_time * TAU)) * 0.9
    if player:
        _move_player(delta)
        _follow_camera(delta)
        _think_mana(delta)
        _move_mana(delta)
        mana_interaction_cooldown = maxf(0.0, mana_interaction_cooldown - delta)
        _update_wildlife(delta)
        _update_network_players(delta)
    _refresh_hud()

func _notification(what: int) -> void:
    if what == NOTIFICATION_WM_CLOSE_REQUEST or what == NOTIFICATION_APPLICATION_PAUSED:
        _save_world()

func _make_startup_overlay() -> void:
    var layer := CanvasLayer.new()
    layer.name = "StartupFallback"
    add_child(layer)
    var panel := PanelContainer.new()
    panel.position = Vector2(18, 18)
    panel.custom_minimum_size = Vector2(280, 54)
    layer.add_child(panel)
    startup_label = Label.new()
    startup_label.text = "Игра загружается…"
    startup_label.add_theme_font_size_override("font_size", 18)
    panel.add_child(startup_label)

func _set_startup_status(value: String) -> void:
    if is_instance_valid(startup_label): startup_label.text = value
    _write_startup_log(value)

func _write_startup_log(value: String) -> void:
    print("[MANA-STARTUP] ", value)
    var file := FileAccess.open("user://mana_startup.log", FileAccess.READ_WRITE)
    if file == null:
        file = FileAccess.open("user://mana_startup.log", FileAccess.WRITE)
    if file != null:
        file.seek_end()
        file.store_line(Time.get_datetime_string_from_system() + " | " + value)
        file.close()

func _make_environment() -> void:
    var env_node := WorldEnvironment.new()
    var env := Environment.new()
    env.background_mode = Environment.BG_SKY
    var sky := Sky.new()
    var sky_mat := ProceduralSkyMaterial.new()
    sky_mat.sky_top_color = Color("#102b50")
    sky_mat.sky_horizon_color = Color("#9cb8d0")
    sky_mat.ground_bottom_color = Color("#172536")
    sky_mat.ground_horizon_color = Color("#71869a")
    sky.sky_material = sky_mat
    env.sky = sky
    env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
    env.ambient_light_color = Color("#9bb6d2")
    env.ambient_light_energy = 0.55
    env.tonemap_mode = Environment.TONE_MAPPER_FILMIC
    env.fog_enabled = true
    env.fog_light_color = Color("#9cb8d0")
    env.fog_density = 0.0018
    env_node.environment = env
    add_child(env_node)
    var sun := DirectionalLight3D.new()
    sun.name = "Sun"
    sun.rotation_degrees = Vector3(-38, -28, 0)
    sun.light_color = Color("#ffe4c2")
    sun.shadow_enabled = false # Mobile-first startup/performance; enable high-quality shadows on capable devices.
    add_child(sun)

func _terrain_height(x: float, z: float) -> float:
    var base := noise.get_noise_2d(x, z) * 4.2 + sin(x * 0.025) * 1.2
    # Carve a winding river channel and a shallow lake basin into the land.
    var river_x := sin(z * 0.035) * 13.0
    var river_distance := absf(x - river_x)
    var river_cut := 2.8 * (1.0 - clampf(river_distance / 5.0, 0.0, 1.0))
    var lake_distance := Vector2(x + 43.0, z + 28.0).length()
    var lake_cut := 3.2 * (1.0 - clampf(lake_distance / 17.0, 0.0, 1.0))
    base -= maxf(river_cut, lake_cut)
    # Shoreline slopes down to the sea outside the playable land boundary.
    var half := WORLD_EXTENT * 0.5
    var edge_distance := minf(half - absf(x), half - absf(z))
    if edge_distance < 22.0:
        var t := clampf(edge_distance / 22.0, 0.0, 1.0)
        t = t * t * (3.0 - 2.0 * t)
        base = lerpf(-4.65, base, t)
    return base

func _water_material(color: Color, transparency: float = 0.18) -> StandardMaterial3D:
    var material := StandardMaterial3D.new()
    material.albedo_color = Color(color.r, color.g, color.b, 1.0 - transparency)
    material.roughness = 0.18
    material.metallic = 0.08
    material.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
    material.cull_mode = BaseMaterial3D.CULL_DISABLED
    return material

func _make_starting_room() -> void:
    var wall := _material(Color("#17263b"))
    var floor := _material(Color("#26364a"))
    _room_box("RoomFloor", Vector3(0, -0.18, 0), Vector3(28, 0.36, 22), floor)
    _room_box("RoomBackWall", Vector3(0, 2.6, -11), Vector3(28, 5.2, 0.35), wall)
    _room_box("RoomLeftWall", Vector3(-14, 2.6, 0), Vector3(0.35, 5.2, 22), wall)
    _room_box("RoomRightWall", Vector3(14, 2.6, 0), Vector3(0.35, 5.2, 22), wall)
    _room_box("RoomFrontLeft", Vector3(-10.5, 2.6, 11), Vector3(7, 5.2, 0.35), wall)
    _room_box("RoomFrontRight", Vector3(10.5, 2.6, 11), Vector3(7, 5.2, 0.35), wall)
    _room_box("RoomLight", Vector3(0, 5.18, 0), Vector3(8, 0.08, 0.18), _material(Color("#54c8f5")))
    _room_box("Bed", Vector3(-8.5, 0.32, -5.5), Vector3(4.5, 0.55, 6), _material(Color("#33445e")))
    _room_box("Desk", Vector3(7, 0.72, -7.5), Vector3(4, 0.18, 1.8), _material(Color("#493b35")))

func _room_box(label: String, at: Vector3, dimensions: Vector3, material: Material) -> void:
    var body := StaticBody3D.new()
    body.name = label
    body.position = at
    var visual := MeshInstance3D.new()
    var mesh := BoxMesh.new()
    mesh.size = dimensions
    visual.mesh = mesh
    visual.material_override = material
    body.add_child(visual)
    var collision := CollisionShape3D.new()
    var shape := BoxShape3D.new()
    shape.size = dimensions
    collision.shape = shape
    body.add_child(collision)
    add_child(body)

func _mana_begin_world_creation() -> void:
    if mana_world_creation_started:
        return
    mana_world_creation_started = true
    _say("MANA пробуждает мир за пределами комнаты…")
    _build_world_decoration_in_background()

func _show_goddess_creation() -> void:
    _show_creation_dialog("MANA")

func _show_player_creation() -> void:
    _show_creation_dialog("Игрок")

func _show_creation_dialog(creator: String) -> void:
    var dialog := AcceptDialog.new()
    dialog.title = "Создание мира — " + creator
    dialog.dialog_text = "Опиши, что нужно создать или изменить в мире."
    dialog.min_size = Vector2i(460, 180)
    var input := LineEdit.new()
    input.placeholder_text = "Например: дом, лес, озеро, олень, житель…"
    input.custom_minimum_size = Vector2(420, 44)
    dialog.add_child(input)
    dialog.confirmed.connect(func(): _create_goddess_object(input.text.strip_edges(), creator))
    add_child(dialog)
    dialog.popup_centered()

func _create_goddess_object(request: String, creator: String = "MANA") -> void:
    var prompt := request.to_lower()
    if prompt.is_empty():
        return
    creative = true
    var actor: Node3D = mana if creator == "MANA" and is_instance_valid(mana) else player
    var at := actor.global_position + (-actor.global_transform.basis.z * 6.0)
    at.y = _terrain_height(at.x, at.z)
    if prompt.contains("мир") or prompt.contains("ландшафт"):
        _mana_begin_world_creation()
        return
    if prompt.contains("дом") or prompt.contains("здани") or prompt.contains("башн"):
        _make_house(at)
        _say(creator + " создал(а) постройку")
    elif prompt.contains("дерев") or prompt.contains("лес"):
        _make_tree(at)
        _say(creator + " создал(а) дерево")
    elif prompt.contains("кам") or prompt.contains("кристалл"):
        _make_rock(at, prompt.contains("кристалл"))
        _say(creator + " создал(а) ресурс")
    elif prompt.contains("олень") or prompt.contains("кролик") or prompt.contains("жител"):
        var kind := "deer" if prompt.contains("олень") else ("rabbit" if prompt.contains("кролик") else "villager")
        _spawn_creature(kind)
    elif prompt.contains("озер") or prompt.contains("вод") :
        var lake := MeshInstance3D.new()
        var lake_mesh := CylinderMesh.new()
        lake_mesh.top_radius = 7.0
        lake_mesh.bottom_radius = 7.0
        lake_mesh.height = 0.08
        lake.mesh = lake_mesh
        lake.position = at + Vector3(0, -0.35, 0)
        lake.material_override = _water_material(Color("#2386a8"), 0.14)
        add_child(lake)
        _say(creator + " создал(а) водоём")
    else:
        var artifact := MeshInstance3D.new()
        var crystal := SphereMesh.new()
        crystal.radius = 1.0
        crystal.height = 2.0
        artifact.mesh = crystal
        artifact.position = at + Vector3(0, 1.0, 0)
        artifact.material_override = _material(Color("#54c8f5"))
        add_child(artifact)
        _say(creator + " создал(а) временный объект-прототип: " + request)
    _save_world()

func _make_water_bodies() -> void:
    # Ocean surrounds the island; it is deliberately outside the land-area boundary.
    var ocean := MeshInstance3D.new()
    ocean.name = "OuterSea"
    var ocean_mesh := PlaneMesh.new()
    ocean_mesh.size = Vector2(WORLD_EXTENT * 1.6, WORLD_EXTENT * 1.6)
    ocean.mesh = ocean_mesh
    ocean.position.y = -4.72
    ocean.material_override = _water_material(Color("#17658a"), 0.10)
    add_child(ocean)

    # Inland lake in its own basin.
    var lake := MeshInstance3D.new()
    lake.name = "Lake"
    var lake_mesh := CylinderMesh.new()
    lake_mesh.top_radius = 4.8
    lake_mesh.bottom_radius = 4.8
    lake_mesh.height = 0.08
    lake.mesh = lake_mesh
    lake.position = Vector3(0.0, -1.62, -18.0)
    lake.material_override = _water_material(Color("#2386a8"), 0.12)
    add_child(lake)

    # A curved river ribbon crossing the island.
    var river_tool := SurfaceTool.new()
    river_tool.begin(Mesh.PRIMITIVE_TRIANGLES)
    var segments := 96
    for i in range(segments):
        var z0 := -WORLD_SIZE * 0.47 + float(i) * WORLD_SIZE * 0.94 / segments
        var z1 := -WORLD_SIZE * 0.47 + float(i + 1) * WORLD_SIZE * 0.94 / segments
        var x0 := sin(z0 * 0.035) * 13.0
        var x1 := sin(z1 * 0.035) * 13.0
        var a := Vector3(x0 - 2.1, -1.48, z0)
        var b := Vector3(x0 + 2.1, -1.48, z0)
        var d := Vector3(x1 + 2.1, -1.48, z1)
        var e := Vector3(x1 - 2.1, -1.48, z1)
        river_tool.add_vertex(a); river_tool.add_vertex(e); river_tool.add_vertex(b)
        river_tool.add_vertex(b); river_tool.add_vertex(e); river_tool.add_vertex(d)
    river_tool.generate_normals()
    var river := MeshInstance3D.new()
    river.name = "River"
    river.mesh = river_tool.commit()
    river.material_override = _water_material(Color("#2789aa"), 0.14)
    add_child(river)

func _make_terrain() -> void:
    var st := SurfaceTool.new()
    st.begin(Mesh.PRIMITIVE_TRIANGLES)
    var half := WORLD_SIZE * 0.5
    var step := 4.0
    var count := int(WORLD_SIZE / step)
    for z in range(count):
        for x in range(count):
            var x0 := -half + x * step
            var z0 := -half + z * step
            var x1 := x0 + step
            var z1 := z0 + step
            var a := Vector3(x0, _terrain_height(x0, z0), z0)
            var b := Vector3(x1, _terrain_height(x1, z0), z0)
            var c := Vector3(x0, _terrain_height(x0, z1), z1)
            var d := Vector3(x1, _terrain_height(x1, z1), z1)
            var h := (a.y + b.y + c.y + d.y) * 0.25
            var patch := noise.get_noise_2d(x0 * 2.3, z0 * 2.3)
            var terrain_color := Color("#526b43").lerp(Color("#78845a"), clampf((h + 3.0) / 8.0, 0.0, 0.55))
            terrain_color = terrain_color.lerp(Color("#394f38"), clampf((patch + 0.25) * 0.35, 0.0, 0.22))
            st.set_color(terrain_color); st.set_uv(Vector2(0, 0)); st.add_vertex(a)
            st.set_color(terrain_color); st.set_uv(Vector2(0, 1)); st.add_vertex(c)
            st.set_color(terrain_color); st.set_uv(Vector2(1, 0)); st.add_vertex(b)
            st.set_color(terrain_color); st.set_uv(Vector2(1, 0)); st.add_vertex(b)
            st.set_color(terrain_color); st.set_uv(Vector2(0, 1)); st.add_vertex(c)
            st.set_color(terrain_color); st.set_uv(Vector2(1, 1)); st.add_vertex(d)
    st.generate_normals()
    var mesh := st.commit()
    if mesh == null or mesh.get_surface_count() == 0:
        _write_startup_log("WARNING: procedural terrain unavailable; using fallback plane")
        var fallback := MeshInstance3D.new()
        var plane := PlaneMesh.new()
        plane.size = Vector2(WORLD_SIZE, WORLD_SIZE)
        fallback.mesh = plane
        fallback.material_override = _material(Color("#4d6852"))
        add_child(fallback)
        return
    var terrain := MeshInstance3D.new()
    terrain.name = "Terrain"
    terrain.mesh = mesh
    var mat := StandardMaterial3D.new()
    mat.vertex_color_use_as_albedo = true
    mat.roughness = 1.0
    terrain.material_override = mat
    add_child(terrain)
    # Player grounding is calculated from the same height function; avoid expensive mobile trimesh cooking.



func _update_world_streaming(force: bool = false) -> void:
    if player == null:
        return
    var center_x := int(floor(player.global_position.x / STREAM_CHUNK_SIZE))
    var center_z := int(floor(player.global_position.z / STREAM_CHUNK_SIZE))
    var wanted: Dictionary = {}
    for cx in range(center_x - STREAM_RADIUS, center_x + STREAM_RADIUS + 1):
        for cz in range(center_z - STREAM_RADIUS, center_z + STREAM_RADIUS + 1):
            var key := Vector2i(cx, cz)
            if absf(float(cx) * STREAM_CHUNK_SIZE) > WORLD_EXTENT * 0.5 + STREAM_CHUNK_SIZE or absf(float(cz) * STREAM_CHUNK_SIZE) > WORLD_EXTENT * 0.5 + STREAM_CHUNK_SIZE:
                continue
            wanted[key] = true
            if not streamed_chunks.has(key) and not pending_chunk_keys.has(key):
                pending_chunk_keys.append(key)
    # MANA has her own exploration frontier; stream land around her even when the player stays home.
    if mana != null and is_instance_valid(mana):
        var mana_center_x := int(floor(mana.global_position.x / STREAM_CHUNK_SIZE))
        var mana_center_z := int(floor(mana.global_position.z / STREAM_CHUNK_SIZE))
        for cx in range(mana_center_x - 1, mana_center_x + 2):
            for cz in range(mana_center_z - 1, mana_center_z + 2):
                var mana_key := Vector2i(cx, cz)
                if absf(float(cx) * STREAM_CHUNK_SIZE) > WORLD_EXTENT * 0.5 + STREAM_CHUNK_SIZE or absf(float(cz) * STREAM_CHUNK_SIZE) > WORLD_EXTENT * 0.5 + STREAM_CHUNK_SIZE:
                    continue
                wanted[mana_key] = true
                if not streamed_chunks.has(mana_key) and not pending_chunk_keys.has(mana_key):
                    pending_chunk_keys.append(mana_key)
    # Build at most one terrain chunk per streaming tick to avoid Android frame stalls.
    while not pending_chunk_keys.is_empty():
        var next_key: Vector2i = pending_chunk_keys.pop_front()
        if wanted.has(next_key) and not streamed_chunks.has(next_key):
            _create_world_chunk(next_key)
            break
    for key in streamed_chunks.keys():
        if not wanted.has(key):
            var old_chunk: Node = streamed_chunks[key]
            if is_instance_valid(old_chunk):
                for resource in resource_nodes.duplicate():
                    if is_instance_valid(resource) and old_chunk.is_ancestor_of(resource):
                        resource_nodes.erase(resource)
                old_chunk.queue_free()
            streamed_chunks.erase(key)


func _create_world_chunk(key: Vector2i) -> void:
    # Each tile is generated independently; the 190 km region is never built as one giant mesh.
    # The original 180 m home clearing is authored separately and occupies chunk (0, 0).
    if key == Vector2i.ZERO:
        return
    var origin_x := float(key.x) * STREAM_CHUNK_SIZE
    var origin_z := float(key.y) * STREAM_CHUNK_SIZE
    var divisions := 6
    var step := STREAM_CHUNK_SIZE / float(divisions)
    var st := SurfaceTool.new()
    st.begin(Mesh.PRIMITIVE_TRIANGLES)
    for z in range(divisions):
        for x in range(divisions):
            var x0 := origin_x - STREAM_CHUNK_SIZE * 0.5 + float(x) * step
            var z0 := origin_z - STREAM_CHUNK_SIZE * 0.5 + float(z) * step
            var x1 := x0 + step
            var z1 := z0 + step
            var a := Vector3(x0, _terrain_height(x0, z0), z0)
            var b := Vector3(x1, _terrain_height(x1, z0), z0)
            var c := Vector3(x0, _terrain_height(x0, z1), z1)
            var d := Vector3(x1, _terrain_height(x1, z1), z1)
            var h := (a.y + b.y + c.y + d.y) * 0.25
            var shade := clampf((noise.get_noise_2d(x0 * 0.4, z0 * 0.4) + 1.0) * 0.5, 0.0, 1.0)
            var ground := Color("#405b39").lerp(Color("#84905c"), shade * 0.48)
            if h < -2.0:
                ground = Color("#76664a")
            st.set_color(ground); st.add_vertex(a)
            st.set_color(ground); st.add_vertex(c)
            st.set_color(ground); st.add_vertex(b)
            st.set_color(ground); st.add_vertex(b)
            st.set_color(ground); st.add_vertex(c)
            st.set_color(ground); st.add_vertex(d)
    st.generate_normals()
    var mesh := st.commit()
    if mesh == null:
        return
    var chunk := Node3D.new()
    chunk.name = "WorldChunk_%d_%d" % [key.x, key.y]
    chunk.set_meta("chunk_key", key)
    var ground_mesh := MeshInstance3D.new()
    ground_mesh.mesh = mesh
    var ground_mat := StandardMaterial3D.new()
    ground_mat.vertex_color_use_as_albedo = true
    ground_mat.roughness = 1.0
    ground_mesh.material_override = ground_mat
    chunk.add_child(ground_mesh)
    var collider := StaticBody3D.new()
    var collision := CollisionShape3D.new()
    # Chunk ground is visual-only; player height is sampled from procedural terrain.

    # Deterministic forest dressing means revisiting a tile restores the same landscape.
    var tree_mesh := CylinderMesh.new()
    tree_mesh.top_radius = 0.12
    tree_mesh.bottom_radius = 0.19
    tree_mesh.height = 2.2
    var tree_multi := MultiMesh.new()
    tree_multi.transform_format = MultiMesh.TRANSFORM_3D
    tree_multi.mesh = tree_mesh
    var crown_mesh := SphereMesh.new()
    crown_mesh.radius = 1.0
    crown_mesh.height = 1.8
    var crown_multi := MultiMesh.new()
    crown_multi.transform_format = MultiMesh.TRANSFORM_3D
    crown_multi.mesh = crown_mesh
    var rng := RandomNumberGenerator.new()
    rng.seed = abs(key.x * 73856093 ^ key.y * 19349663 ^ world_seed)
    var tree_positions: Array[Vector3] = []
    for i in range(5):
        var tx := rng.randf_range(origin_x - STREAM_CHUNK_SIZE * 0.42, origin_x + STREAM_CHUNK_SIZE * 0.42)
        var tz := rng.randf_range(origin_z - STREAM_CHUNK_SIZE * 0.42, origin_z + STREAM_CHUNK_SIZE * 0.42)
        var river_x := sin(tz * 0.035) * 13.0
        if absf(tx - river_x) < 8.0 or Vector2(tx + 43.0, tz + 28.0).length() < 20.0:
            continue
        tree_positions.append(Vector3(tx, _terrain_height(tx, tz), tz))
    tree_multi.instance_count = tree_positions.size()
    crown_multi.instance_count = tree_positions.size()
    for i in range(tree_positions.size()):
        var p := tree_positions[i]
        var scale := rng.randf_range(0.8, 1.5)
        tree_multi.set_instance_transform(i, Transform3D(Basis.IDENTITY.scaled(Vector3.ONE * scale), p + Vector3(0, 1.1 * scale, 0)))
        crown_multi.set_instance_transform(i, Transform3D(Basis.IDENTITY.scaled(Vector3.ONE * scale), p + Vector3(0, 2.35 * scale, 0)))
    var trunks := MultiMeshInstance3D.new()
    trunks.multimesh = tree_multi
    trunks.material_override = _material(Color("#59432e"))
    chunk.add_child(trunks)
    var crowns := MultiMeshInstance3D.new()
    crowns.multimesh = crown_multi
    crowns.material_override = _material(Color("#315b42"))
    chunk.add_child(crowns)

    # Collectible resource kit in every explored tile: timber, stone and rare crystal.
    for resource_index in range(3):
        var rx := rng.randf_range(origin_x - STREAM_CHUNK_SIZE * 0.42, origin_x + STREAM_CHUNK_SIZE * 0.42)
        var rz := rng.randf_range(origin_z - STREAM_CHUNK_SIZE * 0.42, origin_z + STREAM_CHUNK_SIZE * 0.42)
        var rp := Vector3(rx, _terrain_height(rx, rz), rz)
        var resource_node := Node3D.new()
        resource_node.name = "ChunkResource_%d" % resource_index
        resource_node.position = rp
        var kind := "wood" if resource_index == 0 else ("crystal" if resource_index == 2 and rng.randf() < 0.22 else "stone")
        if kind == "wood":
            var trunk := MeshInstance3D.new()
            var trunk_shape := CylinderMesh.new()
            trunk_shape.top_radius = 0.16
            trunk_shape.bottom_radius = 0.23
            trunk_shape.height = 2.0
            trunk.mesh = trunk_shape
            trunk.position.y = 1.0
            trunk.material_override = _material(Color("#59432e"))
            resource_node.add_child(trunk)
            var crown := MeshInstance3D.new()
            var crown_shape := SphereMesh.new()
            crown_shape.radius = 1.0
            crown.mesh = crown_shape
            crown.position.y = 2.2
            crown.material_override = _material(Color("#315b42"))
            resource_node.add_child(crown)
        else:
            var ore := MeshInstance3D.new()
            var ore_shape := SphereMesh.new()
            ore_shape.radius = 0.65
            ore_shape.height = 0.9
            ore.mesh = ore_shape
            ore.position.y = 0.35
            ore.material_override = _material(Color("#4b8da5") if kind == "crystal" else Color("#777d83"))
            resource_node.add_child(ore)
        var chunk_resource_id: int = 1000000 + abs(int((key.x * 73856093) ^ (key.y * 19349663))) * 10 + resource_index
        if not collected_resource_ids.has(chunk_resource_id):
            resource_node.set_meta("kind", kind)
            resource_node.set_meta("amount", 3 if kind == "wood" else 2)
            resource_node.set_meta("resource_id", chunk_resource_id)
            chunk.add_child(resource_node)
            resource_nodes.append(resource_node)

    add_child(chunk)
    streamed_chunks[key] = chunk

func _make_grass() -> void:
    # Lightweight crossed grass cards: dense enough to read as a field, but mobile-friendly.
    var blade := PlaneMesh.new()
    blade.size = Vector2(0.22, 0.62)
    var grass_material := StandardMaterial3D.new()
    grass_material.albedo_color = Color("#78934d")
    grass_material.roughness = 1.0
    grass_material.cull_mode = BaseMaterial3D.CULL_DISABLED
    grass_material.shading_mode = BaseMaterial3D.SHADING_MODE_PER_PIXEL
    blade.material = grass_material
    var multi := MultiMesh.new()
    multi.transform_format = MultiMesh.TRANSFORM_3D
    multi.mesh = blade
    multi.instance_count = 140
    var rng := RandomNumberGenerator.new()
    rng.seed = world_seed ^ 0x4D414E41
    for i in range(multi.instance_count):
        var x := rng.randf_range(-WORLD_SIZE * 0.46, WORLD_SIZE * 0.46)
        var z := rng.randf_range(-WORLD_SIZE * 0.46, WORLD_SIZE * 0.46)
        var river_x := sin(z * 0.035) * 13.0
        if Vector2(x, z).length() < 13.0 or absf(x - river_x) < 4.5 or Vector2(x, z + 18.0).length() < 5.5:
            continue
        var pos := Vector3(x, _terrain_height(x, z) + 0.31, z)
        var yaw := rng.randf_range(0.0, TAU)
        var tilt := Basis(Vector3.RIGHT, deg_to_rad(90.0)) * Basis(Vector3.UP, yaw)
        var transform := Transform3D(tilt.scaled(Vector3.ONE * rng.randf_range(0.65, 1.35)), pos)
        multi.set_instance_transform(i, transform)
    var grass_field := MultiMeshInstance3D.new()
    grass_field.name = "GrassField"
    grass_field.multimesh = multi
    add_child(grass_field)
    var crossed := MultiMesh.new()
    crossed.transform_format = MultiMesh.TRANSFORM_3D
    crossed.mesh = blade
    crossed.instance_count = multi.instance_count
    for i in range(crossed.instance_count):
        var original := multi.get_instance_transform(i)
        var crossed_basis := original.basis * Basis(Vector3.UP, PI * 0.5)
        crossed.set_instance_transform(i, Transform3D(crossed_basis, original.origin))
    var grass_cross := MultiMeshInstance3D.new()
    grass_cross.name = "GrassFieldCrossed"
    grass_cross.multimesh = crossed
    add_child(grass_cross)


func _make_forests() -> void:
    # Two batched meshes keep hundreds of decorative trees inexpensive on mobile.
    var trunk_mesh := CylinderMesh.new()
    trunk_mesh.top_radius = 0.16
    trunk_mesh.bottom_radius = 0.24
    trunk_mesh.height = 2.4
    var crown_mesh := SphereMesh.new()
    crown_mesh.radius = 1.15
    crown_mesh.height = 2.1
    var trunk_multi := MultiMesh.new()
    trunk_multi.transform_format = MultiMesh.TRANSFORM_3D
    trunk_multi.mesh = trunk_mesh
    var crown_multi := MultiMesh.new()
    crown_multi.transform_format = MultiMesh.TRANSFORM_3D
    crown_multi.mesh = crown_mesh
    var rng := RandomNumberGenerator.new()
    rng.seed = world_seed ^ 0x464F5245
    var placements: Array[Vector3] = []
    for i in range(7):
        var x := rng.randf_range(-WORLD_SIZE * 0.44, WORLD_SIZE * 0.44)
        var z := rng.randf_range(-WORLD_SIZE * 0.44, WORLD_SIZE * 0.44)
        var river_x := sin(z * 0.035) * 13.0
        if Vector2(x, z).length() < 13.0 or absf(x - river_x) < 4.8 or Vector2(x, z + 18.0).length() < 6.0:
            continue
        placements.append(Vector3(x, _terrain_height(x, z), z))
    trunk_multi.instance_count = placements.size()
    crown_multi.instance_count = placements.size()
    for i in range(placements.size()):
        var p := placements[i]
        var scale := rng.randf_range(0.75, 1.35)
        var yaw := rng.randf_range(0.0, TAU)
        trunk_multi.set_instance_transform(i, Transform3D(Basis(Vector3.UP, yaw).scaled(Vector3(scale, scale, scale)), p + Vector3(0, 1.2 * scale, 0)))
        crown_multi.set_instance_transform(i, Transform3D(Basis(Vector3.UP, yaw).scaled(Vector3.ONE * scale), p + Vector3(0, 2.65 * scale, 0)))
    var trunks := MultiMeshInstance3D.new()
    trunks.name = "ForestTrunks"
    trunks.multimesh = trunk_multi
    trunks.material_override = _material(Color("#59432e"))
    add_child(trunks)
    var crowns := MultiMeshInstance3D.new()
    crowns.name = "ForestCanopies"
    crowns.multimesh = crown_multi
    crowns.material_override = _material(Color("#315b42"))
    add_child(crowns)

func _material(color: Color, roughness: float = 0.86) -> StandardMaterial3D:
    var m := StandardMaterial3D.new()
    m.albedo_color = color
    m.roughness = roughness
    return m

func _make_tree(at: Vector3) -> void:
    var tree := Node3D.new()
    tree.position = at
    var trunk := MeshInstance3D.new()
    var trunk_mesh := CylinderMesh.new()
    trunk_mesh.top_radius = 0.18
    trunk_mesh.bottom_radius = 0.27
    trunk_mesh.height = 2.2
    trunk.mesh = trunk_mesh
    trunk.position.y = 1.1
    trunk.material_override = _material(Color("#59432e"))
    tree.add_child(trunk)
    var crown := MeshInstance3D.new()
    var crown_mesh := SphereMesh.new()
    crown_mesh.radius = 1.25
    crown_mesh.height = 2.3
    crown.mesh = crown_mesh
    crown.position.y = 2.65
    crown.material_override = _material(Color("#315b42"))
    tree.add_child(crown)
    add_child(tree)
    resource_nodes.append(tree)
    tree.set_meta("kind", "wood")
    tree.set_meta("amount", 3)

func _make_rock(at: Vector3, crystal: bool = false) -> void:
    var rock := MeshInstance3D.new()
    var mesh := SphereMesh.new()
    mesh.radius = 0.7
    mesh.height = 1.0
    rock.mesh = mesh
    rock.position = at + Vector3(0, 0.35, 0)
    rock.scale = Vector3(1.25, 0.8, 1.0)
    rock.material_override = _material(Color("#4b8da5") if crystal else Color("#777d83"), 0.65)
    add_child(rock)
    resource_nodes.append(rock)
    rock.set_meta("kind", "crystal" if crystal else "stone")
    rock.set_meta("amount", 2)


func _make_wildlife() -> void:
    # Small autonomous wildlife population makes the home region feel inhabited.
    var rng := RandomNumberGenerator.new()
    rng.seed = world_seed ^ 0x57494C44
    for i in range(6):
        var animal := Node3D.new()
        animal.name = "Wildlife_%02d" % i
        var is_rabbit := i >= 3
        var body := MeshInstance3D.new()
        var body_mesh := SphereMesh.new()
        body_mesh.radius = 0.48 if not is_rabbit else 0.28
        body_mesh.height = 0.82 if not is_rabbit else 0.5
        body.mesh = body_mesh
        body.scale = Vector3(1.0, 0.85, 1.45)
        body.position.y = 0.72 if not is_rabbit else 0.34
        body.material_override = _material(Color("#8b674b") if not is_rabbit else Color("#b5a18a"))
        animal.add_child(body)
        var head := MeshInstance3D.new()
        var head_mesh := SphereMesh.new()
        head_mesh.radius = 0.24 if not is_rabbit else 0.16
        head_mesh.height = 0.42 if not is_rabbit else 0.28
        head.mesh = head_mesh
        head.position = Vector3(0, 1.12 if not is_rabbit else 0.58, -0.48)
        head.material_override = _material(Color("#a77d5c") if not is_rabbit else Color("#cbb89f"))
        animal.add_child(head)
        if is_rabbit:
            for side in [-1.0, 1.0]:
                var ear := MeshInstance3D.new()
                var ear_mesh := CapsuleMesh.new()
                ear_mesh.radius = 0.055
                ear_mesh.height = 0.42
                ear.mesh = ear_mesh
                ear.position = Vector3(side * 0.11, 0.91, -0.48)
                ear.rotation.z = side * 0.18
                ear.material_override = _material(Color("#b5a18a"))
                animal.add_child(ear)
        var x := rng.randf_range(-WORLD_SIZE * 0.42, WORLD_SIZE * 0.42)
        var z := rng.randf_range(-WORLD_SIZE * 0.42, WORLD_SIZE * 0.42)
        if Vector2(x, z).length() < 13.0:
            x = clampf(x + 15.0, -WORLD_SIZE * 0.42, WORLD_SIZE * 0.42)
        animal.position = Vector3(x, _terrain_height(x, z), z)
        add_child(animal)
        wildlife.append(animal)
        wildlife_targets[animal.get_instance_id()] = animal.position + Vector3(rng.randf_range(-18, 18), 0, rng.randf_range(-18, 18))


func _update_wildlife(delta: float) -> void:
    for animal in wildlife:
        if not is_instance_valid(animal):
            continue
        var key := animal.get_instance_id()
        var target: Vector3 = wildlife_targets.get(key, animal.position)
        if animal.global_position.distance_to(target) < 1.2:
            var rng := RandomNumberGenerator.new()
            rng.seed = int(Time.get_ticks_msec()) ^ int(key)
            target = animal.global_position + Vector3(rng.randf_range(-22, 22), 0, rng.randf_range(-22, 22))
            target.x = clampf(target.x, -WORLD_SIZE * 0.46, WORLD_SIZE * 0.46)
            target.z = clampf(target.z, -WORLD_SIZE * 0.46, WORLD_SIZE * 0.46)
            wildlife_targets[key] = target
        var direction := target - animal.global_position
        direction.y = 0.0
        if direction.length() > 0.2:
            animal.global_position = animal.global_position.move_toward(Vector3(target.x, _terrain_height(target.x, target.z), target.z), delta * 1.1)
            animal.rotation.y = lerp_angle(animal.rotation.y, atan2(direction.x, direction.z), delta * 2.5)
        animal.position.y = _terrain_height(animal.position.x, animal.position.z)




func _show_device_link() -> void:
    var window := Window.new()
    window.title = "Связь устройств MANA"
    window.size = Vector2i(430, 280)
    window.transient = true
    window.exclusive = true
    var layout := VBoxContainer.new()
    layout.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
    layout.add_theme_constant_override("separation", 10)
    layout.add_theme_constant_override("margin_left", 16)
    layout.add_theme_constant_override("margin_right", 16)
    layout.add_theme_constant_override("margin_top", 16)
    layout.add_theme_constant_override("margin_bottom", 16)
    window.add_child(layout)
    var info := Label.new()
    info.text = "Соединение по одной Wi-Fi сети · порт 7777\nНа первом телефоне нажми «Создать мир», на втором введи IP первого."
    info.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
    layout.add_child(info)
    var address := LineEdit.new()
    address.placeholder_text = "IP первого устройства, например 192.168.1.10"
    layout.add_child(address)
    var host_button := Button.new()
    host_button.text = "Создать мир (сервер)"
    host_button.pressed.connect(func():
        _host_multiplayer_world()
        window.queue_free()
    )
    layout.add_child(host_button)
    var join_button := Button.new()
    join_button.text = "Подключиться к миру"
    join_button.pressed.connect(func():
        _join_multiplayer_world(address.text.strip_edges())
        window.queue_free()
    )
    layout.add_child(join_button)
    var close_button := Button.new()
    close_button.text = "Закрыть"
    close_button.pressed.connect(func(): window.queue_free())
    layout.add_child(close_button)
    add_child(window)
    window.popup_centered()


func _host_multiplayer_world() -> void:
    var peer := ENetMultiplayerPeer.new()
    var error := peer.create_server(7777, 8)
    if error != OK:
        _say("Не удалось создать сервер: %s" % error_string(error))
        return
    multiplayer.multiplayer_peer = peer
    _connect_multiplayer_signals()
    _say("Мир открыт для 8 устройств · порт 7777")


func _join_multiplayer_world(address: String) -> void:
    if address.is_empty():
        _say("Введи локальный IP первого телефона")
        return
    var peer := ENetMultiplayerPeer.new()
    var error := peer.create_client(address, 7777)
    if error != OK:
        _say("Не удалось подключиться: %s" % error_string(error))
        return
    multiplayer.multiplayer_peer = peer
    _connect_multiplayer_signals()
    _say("Подключаемся к миру MANA…")


func _connect_multiplayer_signals() -> void:
    if not multiplayer.peer_connected.is_connected(_on_world_peer_connected):
        multiplayer.peer_connected.connect(_on_world_peer_connected)
    if not multiplayer.peer_disconnected.is_connected(_on_world_peer_disconnected):
        multiplayer.peer_disconnected.connect(_on_world_peer_disconnected)
    if not multiplayer.connected_to_server.is_connected(_on_world_connected):
        multiplayer.connected_to_server.connect(_on_world_connected)
    if not multiplayer.connection_failed.is_connected(_on_world_connection_failed):
        multiplayer.connection_failed.connect(_on_world_connection_failed)


func _on_world_connected() -> void:
    _say("Устройство подключено к миру MANA")


func _on_world_connection_failed() -> void:
    _say("Связь не установлена. Проверьте одну Wi-Fi сеть и IP")


func _on_world_peer_connected(peer_id: int) -> void:
    _say("К миру подключилось устройство %d" % peer_id)
    if multiplayer.is_server() and player != null:
        rpc("_apply_player_state", multiplayer.get_unique_id(), player.global_position, player.rotation.y)
        for existing_id in remote_players.keys():
            var existing: Node3D = remote_players[existing_id]
            if is_instance_valid(existing):
                rpc("_apply_player_state", int(existing_id), existing.global_position, existing.rotation.y)


func _on_world_peer_disconnected(peer_id: int) -> void:
    if remote_players.has(peer_id):
        var avatar: Node3D = remote_players[peer_id]
        if is_instance_valid(avatar):
            avatar.queue_free()
        remote_players.erase(peer_id)
    _say("Устройство %d отключилось" % peer_id)


func _update_network_players(delta: float) -> void:
    if multiplayer.multiplayer_peer == null or multiplayer.multiplayer_peer.get_connection_status() != MultiplayerPeer.CONNECTION_CONNECTED:
        return
    network_send_timer += delta
    if network_send_timer < 0.12 or player == null:
        return
    network_send_timer = 0.0
    var own_id := multiplayer.get_unique_id()
    if multiplayer.is_server():
        rpc("_apply_player_state", own_id, player.global_position, player.rotation.y)
    else:
        rpc_id(1, "_receive_player_state", own_id, player.global_position, player.rotation.y)


@rpc("any_peer", "call_remote", "unreliable")
func _receive_player_state(peer_id: int, position: Vector3, yaw: float) -> void:
    if not multiplayer.is_server() or multiplayer.get_remote_sender_id() != peer_id:
        return
    _apply_player_state(peer_id, position, yaw)
    rpc("_apply_player_state", peer_id, position, yaw)


@rpc("authority", "call_remote", "unreliable")
func _apply_player_state(peer_id: int, position: Vector3, yaw: float) -> void:
    if peer_id == multiplayer.get_unique_id():
        return
    var avatar: Node3D = remote_players.get(peer_id)
    if not is_instance_valid(avatar):
        avatar = Node3D.new()
        avatar.name = "RemotePlayer_%d" % peer_id
        var visual := MeshInstance3D.new()
        var capsule := CapsuleMesh.new()
        capsule.radius = 0.42
        capsule.height = 1.8
        visual.mesh = capsule
        visual.position.y = 0.9
        visual.material_override = _material(Color("#54c8f5"))
        avatar.add_child(visual)
        add_child(avatar)
        remote_players[peer_id] = avatar
    avatar.global_position = position
    avatar.rotation.y = yaw


func _show_mana_diary() -> void:
    var dialog := AcceptDialog.new()
    dialog.title = "Личный дневник MANA"
    var lines := PackedStringArray()
    lines.append("Имя: %s" % character_name)
    lines.append("Настроение: %s" % mana_mood)
    lines.append("Сейчас: %s" % _mana_goal_text())
    lines.append("Энергия: %d%% · Общение: %d%%" % [int(mana_energy), int(mana_social)])
    lines.append("Собрано ею — дерево %d, камень %d, кристалл %d" % [mana_inventory["wood"], mana_inventory["stone"], mana_inventory["crystal"]])
    lines.append("")
    lines.append("Последние воспоминания:")
    for memory in mana_memory:
        lines.append("• " + str(memory))
    if mana_memory.is_empty():
        lines.append("Пока тихо. MANA только начинает свою историю.")
    dialog.dialog_text = "\n".join(lines)
    dialog.min_size = Vector2i(460, 420)
    add_child(dialog)
    dialog.popup_centered()



func _show_creature_eggs() -> void:
    if not creative:
        _say("Яйца существ доступны в творческом режиме")
        return
    var dialog := AcceptDialog.new()
    dialog.title = "Инвентарь · яйца призыва"
    dialog.dialog_text = "Выбери яйцо, чтобы создать существо рядом с игроком. В творческом режиме яйца не расходуются."
    dialog.min_size = Vector2i(430, 250)
    var content := VBoxContainer.new()
    dialog.add_child(content)
    for entry in [
        {"id": "deer", "label": "Яйцо оленя"},
        {"id": "rabbit", "label": "Яйцо кролика"},
        {"id": "villager", "label": "Яйцо мирного жителя"}
    ]:
        var button := Button.new()
        button.text = str(entry.label) + "  ×  ∞"
        var creature_id := str(entry.id)
        button.pressed.connect(func():
            _spawn_creature(creature_id)
            dialog.queue_free()
        )
        content.add_child(button)
    add_child(dialog)
    dialog.popup_centered()


func _spawn_creature(creature_id: String) -> void:
    if not creative:
        _say("Переключись в творческий режим")
        return
    var spawn_at := player.global_position + (-player.global_transform.basis.z * 3.0)
    spawn_at.y = _terrain_height(spawn_at.x, spawn_at.z)
    if creature_id == "villager":
        var villager := Node3D.new()
        villager.name = "PeacefulVillager_%d" % peaceful_villagers.size()
        var palette := [Color("#477da5"), Color("#8c684e"), Color("#6c8c62"), Color("#8b668f"), Color("#b17a50")]
        var outfit: Color = palette[peaceful_villagers.size() % palette.size()]
        var torso := MeshInstance3D.new()
        var torso_mesh := CapsuleMesh.new()
        torso_mesh.radius = 0.34
        torso_mesh.height = 1.05
        torso.mesh = torso_mesh
        torso.position.y = 0.95
        torso.material_override = _material(outfit)
        villager.add_child(torso)
        var head := MeshInstance3D.new()
        var head_mesh := SphereMesh.new()
        head_mesh.radius = 0.27
        head.mesh = head_mesh
        head.position.y = 1.72
        head.material_override = _material(Color("#d7ad91"))
        villager.add_child(head)
        var hair := MeshInstance3D.new()
        var hair_mesh := SphereMesh.new()
        hair_mesh.radius = 0.285
        hair_mesh.height = 0.28
        hair.mesh = hair_mesh
        hair.position.y = 1.91
        hair.material_override = _material([Color("#30251f"), Color("#75513b"), Color("#b9a17c")][peaceful_villagers.size() % 3])
        villager.add_child(hair)
        villager.position = spawn_at
        add_child(villager)
        peaceful_villagers.append(villager)
        _say("Мирный житель создан")
        return
    var animal := Node3D.new()
    animal.name = "Summoned_" + creature_id
    var rabbit := creature_id == "rabbit"
    var body := MeshInstance3D.new()
    var body_mesh := SphereMesh.new()
    body_mesh.radius = 0.28 if rabbit else 0.48
    body_mesh.height = 0.5 if rabbit else 0.82
    body.mesh = body_mesh
    body.scale = Vector3(1.0, 0.85, 1.45)
    body.position.y = 0.34 if rabbit else 0.72
    body.material_override = _material(Color("#b5a18a") if rabbit else Color("#8b674b"))
    animal.add_child(body)
    var head := MeshInstance3D.new()
    var head_mesh := SphereMesh.new()
    head_mesh.radius = 0.16 if rabbit else 0.24
    head.mesh = head_mesh
    head.position = Vector3(0, 0.58 if rabbit else 1.12, -0.48)
    head.material_override = _material(Color("#cbb89f") if rabbit else Color("#a77d5c"))
    animal.add_child(head)
    if rabbit:
        for side in [-1.0, 1.0]:
            var ear := MeshInstance3D.new()
            var ear_mesh := CapsuleMesh.new()
            ear_mesh.radius = 0.055
            ear_mesh.height = 0.42
            ear.mesh = ear_mesh
            ear.position = Vector3(side * 0.11, 0.91, -0.48)
            ear.rotation.z = side * 0.18
            ear.material_override = _material(Color("#b5a18a"))
            animal.add_child(ear)
    animal.position = spawn_at
    add_child(animal)
    wildlife.append(animal)
    wildlife_targets[animal.get_instance_id()] = spawn_at + Vector3(8, 0, 5)
    _say("Создано существо: " + ("кролик" if rabbit else "олень"))

func _show_cheat_console() -> void:
    var dialog := AcceptDialog.new()
    dialog.title = "Коды мира"
    dialog.dialog_text = "Введи код MANA. Коды меняют только сохранение этой игры."
    dialog.min_size = Vector2i(420, 180)
    var input := LineEdit.new()
    input.placeholder_text = "Например: MANA_FREEBUILD"
    input.custom_minimum_size = Vector2(360, 42)
    dialog.add_child(input)
    dialog.confirmed.connect(func():
        var code := input.text.strip_edges().to_upper()
        match code:
            "MANA_FREEBUILD":
                creative = true
                _say("Творческий режим открыт")
            "MANA_RESOURCES":
                inventory["wood"] = int(inventory["wood"]) + 100
                inventory["stone"] = int(inventory["stone"]) + 100
                inventory["crystal"] = int(inventory["crystal"]) + 50
                _say("Набор ресурсов добавлен")
            "MANA_ENERGY":
                mana_energy = 100.0
                _say("Энергия MANA восстановлена")
            "MANA_HOME":
                player.global_position = Vector3(0, _terrain_height(0, 0) + 1.0, 10)
                _say("Возвращение домой")
            "MANA_WORLD":
                _say("Мир: 190 км · чанки создаются при исследовании")
            _:
                _say("Неизвестный код")
        _save_world()
    )
    add_child(dialog)
    dialog.popup_centered()


func _make_resources() -> void:
    for i in range(RESOURCE_COUNT):
        var x := world_rng.randf_range(-WORLD_SIZE * 0.46, WORLD_SIZE * 0.46)
        var z := world_rng.randf_range(-WORLD_SIZE * 0.46, WORLD_SIZE * 0.46)
        if Vector2(x, z).length() < 15.0:
            x += 22.0
        var p := Vector3(x, _terrain_height(x, z), z)
        if i % 3 == 0:
            _make_rock(p, i % 9 == 0)
        else:
            _make_tree(p)
        if not resource_nodes.is_empty():
            resource_nodes.back().set_meta("resource_id", i)

func _make_house(at: Vector3, save_it: bool = true) -> void:
    var h := Node3D.new()
    h.position = at
    var wall := _material(Color("#b9a58b"))
    var roof := _material(Color("#3c4658"))
    var floor := _material(Color("#654b38"))
    _add_box(h, Vector3(0, 1.25, 0), Vector3(5, 2.5, 4), wall)
    _add_box(h, Vector3(0, 2.72, 0), Vector3(5.8, 0.18, 4.8), roof)
    var roof_left := MeshInstance3D.new()
    var roof_left_mesh := BoxMesh.new()
    roof_left_mesh.size = Vector3(3.1, 0.22, 4.9)
    roof_left.mesh = roof_left_mesh
    roof_left.position = Vector3(-1.35, 3.05, 0)
    roof_left.rotation.z = deg_to_rad(-22.0)
    roof_left.material_override = roof
    h.add_child(roof_left)
    var roof_right := MeshInstance3D.new()
    var roof_right_mesh := BoxMesh.new()
    roof_right_mesh.size = Vector3(3.1, 0.22, 4.9)
    roof_right.mesh = roof_right_mesh
    roof_right.position = Vector3(1.35, 3.05, 0)
    roof_right.rotation.z = deg_to_rad(22.0)
    roof_right.material_override = roof
    h.add_child(roof_right)
    _add_box(h, Vector3(0, 0.08, 0), Vector3(5.2, 0.16, 4.2), floor)
    _add_box(h, Vector3(0, 1.0, 2.02), Vector3(1.1, 2.0, 0.12), _material(Color("#49382f")))
    _add_box(h, Vector3(-1.6, 1.65, -2.04), Vector3(1.2, 0.9, 0.08), _material(Color("#74a9c5"), 0.25))
    _add_box(h, Vector3(1.6, 1.65, -2.04), Vector3(1.2, 0.9, 0.08), _material(Color("#74a9c5"), 0.25))
    # Furnished interior: bed, blanket, pillow, desk, chair, sofa and warm lamps.
    _add_box(h, Vector3(-1.25, 0.38, -0.75), Vector3(1.65, 0.45, 2.35), _material(Color("#4b526a")))
    _add_box(h, Vector3(-1.25, 0.66, -1.35), Vector3(1.45, 0.16, 0.55), _material(Color("#e5d9c8")))
    _add_box(h, Vector3(-1.25, 0.66, -0.35), Vector3(1.5, 0.16, 1.15), _material(Color("#416b8a")))
    _add_box(h, Vector3(1.25, 0.9, -1.35), Vector3(1.25, 0.12, 0.75), _material(Color("#75553b")))
    _add_box(h, Vector3(1.25, 0.46, -1.35), Vector3(0.12, 0.85, 0.12), _material(Color("#59432e")))
    _add_box(h, Vector3(1.25, 0.46, -0.75), Vector3(0.12, 0.85, 0.12), _material(Color("#59432e")))
    _add_box(h, Vector3(1.15, 0.45, 0.8), Vector3(1.8, 0.8, 0.75), _material(Color("#385c72")))
    _add_box(h, Vector3(1.15, 0.9, 0.8), Vector3(1.8, 0.16, 0.75), _material(Color("#547d91")))
    var lamp := OmniLight3D.new()
    lamp.position = Vector3(0, 2.35, 0)
    lamp.light_color = Color("#ffd9a1")
    lamp.light_energy = 0.55
    lamp.omni_range = 6.0
    h.add_child(lamp)
    add_child(h)
    house_nodes.append(h)
    if save_it:
        _save_world()

func _add_box(parent: Node3D, at: Vector3, size: Vector3, mat: Material) -> void:
    var mi := MeshInstance3D.new()
    var box := BoxMesh.new()
    box.size = size
    mi.mesh = box
    mi.position = at
    mi.material_override = mat
    parent.add_child(mi)

func _make_village() -> void:
    for p2 in [Vector2(-18.0, 15.0), Vector2(18.0, 15.0)]:
        var p := Vector3(p2.x, _terrain_height(p2.x, p2.y), p2.y)
        _make_house(p, false)

func _make_player() -> void:
    player = CharacterBody3D.new()
    player.name = "Player"
    player.position = Vector3(0, 1.0, 5.0)
    var capsule := CapsuleMesh.new()
    capsule.radius = 0.42
    capsule.height = 1.8
    var visual := MeshInstance3D.new()
    visual.mesh = capsule
    visual.position.y = 0.9
    visual.material_override = _material(_player_outfit_color())
    var player_head := MeshInstance3D.new()
    var player_head_mesh := SphereMesh.new()
    player_head_mesh.radius = 0.29
    player_head_mesh.height = 0.58
    player_head.mesh = player_head_mesh
    player_head.name = "PlayerHead"
    player_head.position = Vector3(0, 1.95, 0)
    player_head.material_override = _material(_player_skin_color())
    player.add_child(player_head)
    var player_hair := MeshInstance3D.new()
    var player_hair_mesh := SphereMesh.new()
    player_hair_mesh.radius = 0.30
    player_hair_mesh.height = 0.24
    player_hair.mesh = player_hair_mesh
    player_hair.position = Vector3(0, 2.17, 0)
    player_hair.material_override = _material(Color("#34251f"))
    player.add_child(player_hair)
    player.add_child(visual)
    var collision := CollisionShape3D.new()
    var shape := CapsuleShape3D.new()
    shape.radius = 0.42
    shape.height = 1.8
    collision.shape = shape
    collision.position.y = 0.9
    player.add_child(collision)
    add_child(player)
    camera = Camera3D.new()
    camera.position = Vector3(0, 5.5, 9.0)
    camera.rotation_degrees = Vector3(-22, 0, 0)
    player.add_child(camera)
    camera.current = true

func _make_mana() -> void:
    var avatar_path := AVATAR
    match avatar_style:
        "evening":
            avatar_path = "res://assets/characters/mana_avatar_genesis_evening.gltf" if avatar_accessory else "res://assets/characters/mana_avatar_genesis_evening_no_accessory.gltf"
        "genesis":
            avatar_path = "res://assets/characters/mana_avatar_genesis.gltf" if avatar_accessory else "res://assets/characters/mana_avatar_genesis_no_accessory.gltf"
        _:
            avatar_path = "res://assets/characters/mana_avatar_genesis_casual.gltf" if avatar_accessory else "res://assets/characters/mana_avatar_genesis_casual_no_accessory.gltf"
    var packed := load(avatar_path) as PackedScene
    if packed:
        mana = packed.instantiate() as Node3D
    else:
        _write_startup_log("WARNING: MANA avatar asset missing; spawning safe placeholder")
        mana = Node3D.new()
        var body := MeshInstance3D.new()
        var capsule := CapsuleMesh.new()
        capsule.radius = 0.38
        capsule.height = 1.65
        body.mesh = capsule
        body.position.y = 0.83
        body.material_override = _material(Color("#263f68"))
        mana.add_child(body)
        var head := MeshInstance3D.new()
        var head_mesh := SphereMesh.new()
        head_mesh.radius = 0.31
        head_mesh.height = 0.62
        head.mesh = head_mesh
        head.position.y = 1.82
        head.material_override = _material(Color("#e8c9bc"))
        mana.add_child(head)
    mana.position = Vector3(2, 0, 1.5)
    mana.scale = Vector3.ONE * 0.85
    add_child(mana)
    mana_target = mana.position

func _move_player(delta: float) -> void:
    var direction := Vector3.ZERO
    direction.z += -1.0 if held["forward"] else 0.0
    direction.z += 1.0 if held["back"] else 0.0
    direction.x += 1.0 if held["right"] else 0.0
    direction.x += -1.0 if held["left"] else 0.0
    direction += Vector3(Input.get_action_strength("move_right") - Input.get_action_strength("move_left"), 0, Input.get_action_strength("move_back") - Input.get_action_strength("move_forward"))
    direction = direction.normalized()
    var basis := camera.global_transform.basis
    var forward := -basis.z
    forward.y = 0
    forward = forward.normalized()
    var right := basis.x
    right.y = 0
    right = right.normalized()
    var motion := (right * direction.x + forward * -direction.z).normalized()
    player.velocity.x = motion.x * 6.0
    player.velocity.z = motion.z * 6.0
    player.velocity.y -= 20.0 * delta
    player.move_and_slide()
    var ground := _terrain_height(player.position.x, player.position.z)
    if player.position.y < ground + 0.9:
        player.position.y = ground + 0.9
        player.velocity.y = 0
    player.position.x = clampf(player.position.x, -WORLD_EXTENT * 0.5, WORLD_EXTENT * 0.5)
    player.position.z = clampf(player.position.z, -WORLD_EXTENT * 0.5, WORLD_EXTENT * 0.5)

func _follow_camera(delta: float) -> void:
    if observation_mode and mana:
        var target_position := mana.global_position + Vector3(0, 7.0, 10.0)
        camera.global_position = camera.global_position.lerp(target_position, minf(delta * 2.5, 1.0))
        camera.look_at(mana.global_position + Vector3(0, 1.0, 0), Vector3.UP)
    else:
        camera.position = camera.position.lerp(Vector3(0, 5.5, 9.0), minf(delta * 3.0, 1.0))

func _think_mana(delta: float) -> void:
    if mana == null:
        return
    mana_energy = maxf(0.0, mana_energy - delta * 0.045)
    if mana_ai_override_timer > 0.0:
        mana_ai_override_timer = maxf(0.0, mana_ai_override_timer - delta)
        return
    mana_decision_timer -= delta
    if mana_decision_timer > 0.0:
        return
    mana_decision_timer = 2.5
    if mana_goal == "rest" and mana_energy < 75.0:
        mana_target = mana.global_position
        return
    if mana_energy >= 75.0 and mana_goal == "rest":
        mana_goal = "explore"
    if mana_energy < 18.0:
        mana_goal = "rest"
        var home := Vector3.ZERO
        var best := INF
        for house in house_nodes:
            if is_instance_valid(house):
                var d := mana.global_position.distance_to(house.global_position)
                if d < best:
                    best = d
                    home = house.global_position
        mana_target = home
        return
    if int(mana_inventory["wood"]) >= 5 and int(mana_inventory["stone"]) >= 2:
        mana_goal = "build"
        mana_mood = "inspired"
        mana_target = mana.global_position
        return
    if mana.global_position.distance_to(player.global_position) > 4.0 and mana.global_position.distance_to(player.global_position) < 18.0 and world_rng.randf() < 0.22:
        mana_goal = "companion"
        mana_target = player.global_position + Vector3(world_rng.randf_range(-2.5, 2.5), 0, world_rng.randf_range(-2.5, 2.5))
        mana_mood = "friendly"
        return
    mana_goal = "gather"
    var nearest: Node3D
    var nearest_distance := 28.0
    for node in resource_nodes:
        if is_instance_valid(node):
            var d := mana.global_position.distance_to(node.global_position)
            if d < nearest_distance:
                nearest = node
                nearest_distance = d
    if nearest:
        mana_target = nearest.global_position
    else:
        mana_goal = "explore"
        mana_mood = "curious"
        mana_target = mana.global_position + Vector3(world_rng.randf_range(-24, 24), 0, world_rng.randf_range(-24, 24))
        mana_target.x = clampf(mana_target.x, -WORLD_EXTENT * 0.49, WORLD_EXTENT * 0.49)
        mana_target.z = clampf(mana_target.z, -WORLD_EXTENT * 0.49, WORLD_EXTENT * 0.49)

func _move_mana(delta: float) -> void:
    if mana == null:
        return
    var distance := mana.global_position.distance_to(mana_target)
    if distance > 1.15:
        mana.global_position = mana.global_position.move_toward(mana_target, delta * (1.25 if mana_goal != "rest" else 1.0))
        var direction := mana_target - mana.global_position
        direction.y = 0.0
        if direction.length() > 0.05:
            mana.rotation.y = lerp_angle(mana.rotation.y, atan2(direction.x, direction.z), delta * 3.0)
    else:
        _mana_arrived(delta)
    mana.position.y = _terrain_height(mana.position.x, mana.position.z)
    var ap := mana.find_child("AnimationPlayer", true, false) as AnimationPlayer
    if ap:
        var clip := "Walk" if distance > 1.15 else "Idle"
        if distance <= 1.15:
            match mana_goal:
                "companion": clip = "Wave"
                "build": clip = "Thinking"
                "rest": clip = "Sit"
                _:
                    if mana_mood == "happy" or mana_mood == "friendly": clip = "Happy"
                    elif mana_mood == "curious" or mana_mood == "inspired": clip = "Thinking"
        if ap.has_animation(clip) and mana_last_animation != clip:
            ap.play(clip)
            mana_last_animation = clip

func _mana_arrived(delta: float) -> void:
    if mana_goal == "gather":
        var found: Node3D
        for node in resource_nodes:
            if is_instance_valid(node) and mana.global_position.distance_to(node.global_position) < 2.2:
                found = node
                break
        if found:
            var resource_id := int(found.get_meta("resource_id", -1))
            if resource_id >= 0 and not collected_resource_ids.has(resource_id):
                collected_resource_ids.append(resource_id)
            var kind: String = found.get_meta("kind", "stone")
            mana_inventory[kind] = int(mana_inventory.get(kind, 0)) + int(found.get_meta("amount", 1))
            mana_memory.append("resource:" + kind)
            if mana_memory.size() > 24:
                mana_memory.pop_front()
            resource_nodes.erase(found)
            found.queue_free()
            mana_energy = maxf(0.0, mana_energy - 3.0)
            mana_decision_timer = 0.0
            _save_world()
    elif mana_goal == "build":
        var at := mana.global_position + Vector3(3.5, 0, 0)
        at.y = _terrain_height(at.x, at.z)
        _make_house(at)
        mana_inventory["wood"] = int(mana_inventory["wood"]) - 5
        mana_inventory["stone"] = int(mana_inventory["stone"]) - 2
        mana_memory.append("built:home")
        if mana_memory.size() > 32: mana_memory.pop_front()
        mana_goal = "rest"
        mana_energy = 42.0
        mana_decision_timer = 2.5
        _save_world()
        _say("MANA самостоятельно построила дом")
    elif mana_goal == "rest":
        mana_energy = minf(100.0, mana_energy + delta * 8.0)
        mana_mood = "relaxed"
        if mana_energy > 75.0:
            mana_goal = "explore"
            mana_decision_timer = 0.0
    elif mana_goal == "companion":
        mana_social = minf(100.0, mana_social + 8.0)
        mana_memory.append("visited:player")
        if mana_memory.size() > 32: mana_memory.pop_front()
        mana_goal = "explore"
        mana_mood = "happy"
        mana_decision_timer = 3.0
        if mana_interaction_cooldown <= 0.0:
            _say(character_name + ": Рада, что ты рядом!")
            mana_interaction_cooldown = 12.0



func _player_skin_color() -> Color:
    match player_skin_tone:
        "warm": return Color("#c98f70")
        "deep": return Color("#80533f")
        _ : return Color("#e0b9a2")


func _player_outfit_color() -> Color:
    match player_outfit_style:
        "dark": return Color("#26364d")
        "green": return Color("#496b50")
        "red": return Color("#8b4650")
        _ : return Color("#477da5")


func _show_player_appearance() -> void:
    var dialog := AcceptDialog.new()
    dialog.title = "Внешность игрока"
    dialog.dialog_text = "Это отдельный образ игрока. Внешность MANA не изменяется."
    dialog.min_size = Vector2i(420, 260)
    var content := VBoxContainer.new()
    dialog.add_child(content)
    var skin_picker := OptionButton.new()
    skin_picker.add_item("Светлый тон", 0)
    skin_picker.set_item_metadata(0, "light")
    skin_picker.add_item("Тёплый тон", 1)
    skin_picker.set_item_metadata(1, "warm")
    skin_picker.add_item("Тёмный тон", 2)
    skin_picker.set_item_metadata(2, "deep")
    content.add_child(skin_picker)
    var outfit_picker := OptionButton.new()
    for item in [{"label":"Синий", "id":"blue"},{"label":"Тёмный", "id":"dark"},{"label":"Зелёный", "id":"green"},{"label":"Красный", "id":"red"}]:
        outfit_picker.add_item(str(item.label))
        outfit_picker.set_item_metadata(outfit_picker.item_count - 1, str(item.id))
    content.add_child(outfit_picker)
    dialog.confirmed.connect(func():
        player_skin_tone = str(skin_picker.get_item_metadata(skin_picker.selected))
        player_outfit_style = str(outfit_picker.get_item_metadata(outfit_picker.selected))
        if is_instance_valid(player):
            var body := player.get_child(0) as MeshInstance3D
            if body: body.material_override = _material(_player_outfit_color())
            var head := player.get_node_or_null("PlayerHead") as MeshInstance3D
            if head: head.material_override = _material(_player_skin_color())
        _save_world()
        _say("Внешность игрока сохранена отдельно от MANA")
    )
    if player:
        var body := player.get_child(0) as MeshInstance3D
        if body: body.material_override = _material(_player_outfit_color())
        var head := player.get_node_or_null("PlayerHead") as MeshInstance3D
        if head: head.material_override = _material(_player_skin_color())
    add_child(dialog)
    dialog.popup_centered()

func _show_character_setup() -> void:
    var dialog := AcceptDialog.new()
    dialog.title = "Настройка персонажа"
    dialog.dialog_text = "Выбери исходный образ MANA. Его можно будет изменить в настройках игры."
    dialog.min_size = Vector2i(420, 260)
    var content := VBoxContainer.new()
    content.add_theme_constant_override("separation", 12)
    dialog.add_child(content)
    var style_label := Label.new()
    style_label.text = "Стиль одежды"
    content.add_child(style_label)
    var style_picker := OptionButton.new()
    style_picker.add_item("Повседневный", 0)
    style_picker.set_item_metadata(0, "casual")
    style_picker.add_item("Вечерний", 1)
    style_picker.set_item_metadata(1, "evening")
    style_picker.add_item("Genesis", 2)
    style_picker.set_item_metadata(2, "genesis")
    style_picker.select(0 if avatar_style == "casual" else (1 if avatar_style == "evening" else 2))
    content.add_child(style_picker)
    var accessory_toggle := CheckBox.new()
    accessory_toggle.text = "Аксессуар"
    accessory_toggle.button_pressed = avatar_accessory
    content.add_child(accessory_toggle)
    var name_label := Label.new()
    name_label.text = "Имя персонажа"
    content.add_child(name_label)
    var name_input := LineEdit.new()
    name_input.text = character_name
    name_input.placeholder_text = "MANA"
    content.add_child(name_input)
    dialog.confirmed.connect(func():
        avatar_style = str(style_picker.get_item_metadata(style_picker.selected))
        avatar_accessory = accessory_toggle.button_pressed
        character_name = name_input.text.strip_edges()
        if character_name.is_empty():
            character_name = "MANA"
        if is_instance_valid(mana):
            mana.queue_free()
        _make_mana()
        _save_world()
        _say("Начальный образ сохранён")
    )
    add_child(dialog)
    dialog.popup_centered()

func _make_hud() -> void:
    var layer := CanvasLayer.new()
    add_child(layer)
    var panel := PanelContainer.new()
    panel.position = Vector2(16, 16)
    panel.custom_minimum_size = Vector2(360, 116)
    layer.add_child(panel)
    hud_label = Label.new()
    hud_label.add_theme_font_size_override("font_size", 17)
    panel.add_child(hud_label)
    message_label = Label.new()
    message_label.position = Vector2(18, 116)
    message_label.add_theme_font_size_override("font_size", 18)
    layer.add_child(message_label)
    _make_button(layer, "↑", Vector2(42, -148), "forward")
    _make_button(layer, "↓", Vector2(42, -54), "back")
    _make_button(layer, "←", Vector2(0, -100), "left")
    _make_button(layer, "→", Vector2(84, -100), "right")
    _action_button(layer, "Собрать", Vector2(-190, -170), _collect_nearby)
    _action_button(layer, "Дом", Vector2(-190, -112), _craft_house)
    _action_button(layer, "Режим", Vector2(-190, -54), _toggle_creative)
    _action_button(layer, "Найти MANA", Vector2(-190, -228), _find_mana)
    _action_button(layer, "Сохранить", Vector2(-190, -286), _save_world)
    _action_button(layer, "Наблюдение", Vector2(-190, -344), _toggle_observation)
    _action_button(layer, "Яйца существ", Vector2(-190, -402), _show_creature_eggs)
    _action_button(layer, "Читы", Vector2(-190, -460), _show_cheat_console)
    _action_button(layer, "Дневник MANA", Vector2(-190, -518), _show_mana_diary)
    _action_button(layer, "Устройства", Vector2(-190, -576), _show_device_link)
    _action_button(layer, "Мой аватар", Vector2(-190, -634), _show_player_appearance)
    _action_button(layer, "Сила MANA", Vector2(-190, -692), _show_goddess_creation)
    _action_button(layer, "Создать мир", Vector2(-190, -750), _show_player_creation)
    _make_minimap(layer)
    var mana_chat := preload("res://scripts/mana_game_chat.gd").new()
    mana_chat.world = self
    add_child(mana_chat)

func get_ai_world_context() -> String:
    var player_position := player.global_position if is_instance_valid(player) else Vector3.ZERO
    var mana_position := mana.global_position if is_instance_valid(mana) else Vector3.ZERO
    var recent_memory := " | ".join(mana_memory.slice(maxi(0, mana_memory.size() - 5), mana_memory.size()))
    return "Позиция игрока: %s. Позиция MANA: %s. Настроение MANA: %s. Цель: %s. Энергия: %d%%. Социальность: %d%%. Инвентарь игрока: дерево %d, камень %d, кристалл %d. Инвентарь MANA: дерево %d, камень %d, кристалл %d. Построек: %d. Ресурсов поблизости в активной области: %d. Время игрового дня: %.2f. Режим: %s. Последние воспоминания MANA: %s. MANA может следовать за игроком, исследовать, отдыхать, собирать ресурсы, строить дом и создавать деревья, камни, кристаллы, оленей, кроликов и жителей." % [
        str(player_position), str(mana_position), mana_mood, _mana_goal_text(),
        int(mana_energy), int(mana_social), int(inventory.get("wood", 0)),
        int(inventory.get("stone", 0)), int(inventory.get("crystal", 0)),
        int(mana_inventory.get("wood", 0)), int(mana_inventory.get("stone", 0)),
        int(mana_inventory.get("crystal", 0)), house_nodes.size(), resource_nodes.size(),
        day_time, "творческий" if creative else "выживание", recent_memory
    ]

func apply_mana_ai_action(action: Dictionary) -> void:
    if not is_instance_valid(mana):
        return
    var action_type := str(action.get("type", "")).strip_edges()
    var forward := -mana.global_transform.basis.z
    forward.y = 0.0
    forward = forward.normalized()
    var spawn_at := mana.global_position + forward * 6.0
    spawn_at.y = _terrain_height(spawn_at.x, spawn_at.z)
    mana_ai_override_timer = 24.0
    match action_type:
        "follow_player":
            if is_instance_valid(player):
                mana_goal = "companion"
                mana_target = player.global_position + Vector3(1.5, 0.0, 1.5)
                mana_mood = "friendly"
                _say("MANA решила побыть рядом")
        "explore":
            mana_goal = "explore"
            mana_target = mana.global_position + Vector3(world_rng.randf_range(-22.0, 22.0), 0.0, world_rng.randf_range(-22.0, 22.0))
            mana_target.x = clampf(mana_target.x, -WORLD_EXTENT * 0.49, WORLD_EXTENT * 0.49)
            mana_target.z = clampf(mana_target.z, -WORLD_EXTENT * 0.49, WORLD_EXTENT * 0.49)
            mana_mood = "curious"
            _say("MANA отправилась исследовать мир")
        "rest":
            mana_goal = "rest"
            mana_target = mana.global_position
            mana_mood = "calm"
            _say("MANA решила отдохнуть")
        "gather":
            var nearest: Node3D
            var nearest_distance := INF
            for resource in resource_nodes:
                if is_instance_valid(resource):
                    var distance := mana.global_position.distance_to(resource.global_position)
                    if distance < nearest_distance:
                        nearest = resource
                        nearest_distance = distance
            if nearest != null:
                mana_goal = "gather"
                mana_target = nearest.global_position
                _say("MANA направилась за ресурсами")
            else:
                mana_goal = "explore"
                mana_target = spawn_at + forward * 8.0
                _say("Поблизости нет ресурсов — MANA исследует местность")
        "build_house":
            _make_house(spawn_at)
            mana_goal = "build"
            mana_target = mana.global_position
            _say("MANA создала новый дом")
        "create_tree":
            _make_tree(spawn_at)
            mana_goal = "explore"
            mana_target = mana.global_position
            _say("MANA создала дерево")
        "create_rock":
            _make_rock(spawn_at, false)
            _say("MANA создала каменный ресурс")
        "create_crystal":
            _make_rock(spawn_at, true)
            _say("MANA создала кристалл")
        "spawn_deer", "spawn_rabbit", "spawn_villager":
            var creature_id := "deer" if action_type == "spawn_deer" else ("rabbit" if action_type == "spawn_rabbit" else "villager")
            var old_wildlife_count := wildlife.size()
            var old_villager_count := peaceful_villagers.size()
            _spawn_creature(creature_id)
            if creature_id == "villager" and peaceful_villagers.size() > old_villager_count:
                peaceful_villagers.back().global_position = spawn_at
            elif wildlife.size() > old_wildlife_count:
                wildlife.back().global_position = spawn_at
            _say("MANA создала: " + creature_id)
        _:
            mana_ai_override_timer = 0.0
            return
    _save_world()


func _make_button(layer: CanvasLayer, caption: String, offset: Vector2, key: String) -> void:
    var b := Button.new()
    b.text = caption
    var screen := get_viewport().get_visible_rect().size
    b.position = Vector2(30, screen.y - 120.0) + offset
    b.size = Vector2(52, 48)
    layer.add_child(b)
    b.button_down.connect(func(): held[key] = true)
    b.button_up.connect(func(): held[key] = false)

func _action_button(layer: CanvasLayer, caption: String, offset: Vector2, action: Callable) -> void:
    var b := Button.new()
    b.text = caption
    var screen := get_viewport().get_visible_rect().size
    b.position = screen + offset
    b.size = Vector2(172, 48)
    layer.add_child(b)
    b.pressed.connect(action)

func _make_minimap(layer: CanvasLayer) -> void:
    map_panel = Control.new()
    var screen := get_viewport().get_visible_rect().size
    map_panel.position = Vector2(maxf(12.0, screen.x - 198.0), 18.0)
    map_panel.size = Vector2(180, 180)
    layer.add_child(map_panel)
    var bg := ColorRect.new()
    bg.color = Color(0.025, 0.07, 0.12, 0.86)
    bg.size = Vector2(180, 180)
    map_panel.add_child(bg)
    var title := Label.new()
    title.text = "МИР"
    title.position = Vector2(8, 4)
    title.add_theme_font_size_override("font_size", 13)
    map_panel.add_child(title)
    player_marker = ColorRect.new()
    player_marker.color = Color("#54c8f5")
    player_marker.size = Vector2(9, 9)
    map_panel.add_child(player_marker)
    mana_marker = ColorRect.new()
    mana_marker.color = Color("#ff7db4")
    mana_marker.size = Vector2(9, 9)
    map_panel.add_child(mana_marker)

func _map_position(world_position: Vector3) -> Vector2:
    var half := WORLD_EXTENT * 0.5
    return Vector2(clampf((world_position.x + half) / WORLD_EXTENT * 160.0 + 10.0, 6.0, 166.0), clampf((world_position.z + half) / WORLD_EXTENT * 160.0 + 10.0, 20.0, 166.0))

func _toggle_observation() -> void:
    observation_mode = not observation_mode
    _say("Камера наблюдения: MANA" if observation_mode else "Камера: игрок")

func _collect_nearby() -> void:
    var nearest: Node3D
    var distance := 4.5
    for node in resource_nodes:
        if is_instance_valid(node):
            var d := player.global_position.distance_to(node.global_position)
            if d < distance:
                nearest = node
                distance = d
    if nearest == null:
        _say("Рядом нет ресурсов")
        return
    var resource_id := int(nearest.get_meta("resource_id", -1))
    if resource_id >= 0 and not collected_resource_ids.has(resource_id):
        collected_resource_ids.append(resource_id)
    var kind: String = nearest.get_meta("kind", "stone")
    inventory[kind] = int(inventory.get(kind, 0)) + int(nearest.get_meta("amount", 1))
    resource_nodes.erase(nearest)
    nearest.queue_free()
    _say("Получено: " + kind)
    _save_world()

func _craft_house() -> void:
    if not creative and (inventory["wood"] < 5 or inventory["stone"] < 2):
        _say("Нужно: 5 дерева и 2 камня")
        return
    if not creative:
        inventory["wood"] -= 5
        inventory["stone"] -= 2
    var at := player.position + Vector3(0, 0, -7)
    at.y = _terrain_height(at.x, at.z)
    _make_house(at)
    _save_world()
    _say("Дом построен целиком")

func _toggle_creative() -> void:
    creative = not creative
    _say("Творческий режим" if creative else "Режим выживания")

func _find_mana() -> void:
    if mana:
        camera.look_at(mana.global_position + Vector3(0, 1, 0), Vector3.UP)
        _say("MANA отмечена на карте")

func _refresh_hud() -> void:
    if player_marker and player:
        player_marker.position = _map_position(player.global_position)
    if mana_marker and mana:
        mana_marker.position = _map_position(mana.global_position)
    if hud_label:
        hud_label.text = "ИГРА  |  " + ("ТВОРЧЕСТВО" if creative else "ВЫЖИВАНИЕ") + "\nДерево: %d   Камень: %d   Кристалл: %d   Дома: %d" % [inventory["wood"], inventory["stone"], inventory["crystal"], house_nodes.size()] + "\n%s: %s · %s · энергия %d%%" % [character_name, _mana_goal_text(), mana_mood, int(mana_energy)]

func _mana_goal_text() -> String:
    match mana_goal:
        "gather": return "собирает ресурсы"
        "build": return "строит дом"
        "rest": return "отдыхает"
        "companion": return "ищет общения"
        "explore": return "исследует мир"
        _: return "самостоятельно действует"

func _say(text: String) -> void:
    if message_label:
        message_label.text = text
        get_tree().create_timer(2.4).timeout.connect(_clear_message)

func _clear_message() -> void:
    if is_instance_valid(message_label):
        message_label.text = ""

func _configure_input() -> void:
    var bindings := {"move_forward": KEY_W, "move_back": KEY_S, "move_left": KEY_A, "move_right": KEY_D}
    for action in bindings:
        if not InputMap.has_action(action):
            InputMap.add_action(action)
        var key := InputEventKey.new()
        key.physical_keycode = bindings[action]
        InputMap.action_add_event(action, key)

func _save_world() -> void:
    var cfg := ConfigFile.new()
    cfg.set_value("world", "seed", world_seed)
    cfg.set_value("character", "style", avatar_style)
    cfg.set_value("character", "accessory", avatar_accessory)
    cfg.set_value("character", "name", character_name)
    cfg.set_value("character", "setup_done", true)
    cfg.set_value("player_avatar", "skin", player_skin_tone)
    cfg.set_value("player_avatar", "outfit", player_outfit_style)
    cfg.set_value("world", "collected_resources", collected_resource_ids)
    cfg.set_value("inventory", "items", inventory)
    var positions: Array[Vector3] = []
    for h in house_nodes:
        if is_instance_valid(h): positions.append(h.position)
    cfg.set_value("world", "houses", positions)
    cfg.set_value("world", "creative", creative)
    cfg.set_value("world", "day_time", day_time)
    if player != null:
        cfg.set_value("player", "position", player.global_position)
    if mana != null:
        cfg.set_value("mana", "position", mana.global_position)
    cfg.set_value("mana", "energy", mana_energy)
    cfg.set_value("mana", "inventory", mana_inventory)
    cfg.set_value("mana", "memory", mana_memory)
    cfg.set_value("mana", "goal", mana_goal)
    cfg.set_value("mana", "mood", mana_mood)
    cfg.set_value("mana", "social", mana_social)
    cfg.set_value("mana", "target", mana_target)
    var err := cfg.save(SAVE_PATH)
    if err != OK: _say("Ошибка сохранения: %s" % err)

func _load_world() -> void:
    var cfg := ConfigFile.new()
    if cfg.load(SAVE_PATH) != OK: return
    world_seed = int(cfg.get_value("world", "seed", world_seed))
    collected_resource_ids.assign(cfg.get_value("world", "collected_resources", []))
    for node in resource_nodes.duplicate():
        var resource_id := int(node.get_meta("resource_id", -1))
        if collected_resource_ids.has(resource_id):
            resource_nodes.erase(node)
            node.queue_free()
    inventory = cfg.get_value("inventory", "items", inventory)
    player_skin_tone = str(cfg.get_value("player_avatar", "skin", player_skin_tone))
    player_outfit_style = str(cfg.get_value("player_avatar", "outfit", player_outfit_style))
    creative = cfg.get_value("world", "creative", false)
    day_time = float(cfg.get_value("world", "day_time", day_time))
    if player != null:
        var saved_player: Variant = cfg.get_value("player", "position", player.global_position)
        if saved_player is Vector3:
            player.global_position = saved_player
    if mana != null:
        var saved_mana: Variant = cfg.get_value("mana", "position", mana.global_position)
        if saved_mana is Vector3:
            mana.global_position = saved_mana
            mana_target = saved_mana
    mana_energy = cfg.get_value("mana", "energy", mana_energy)
    mana_inventory = cfg.get_value("mana", "inventory", mana_inventory)
    mana_memory = cfg.get_value("mana", "memory", mana_memory)
    mana_goal = cfg.get_value("mana", "goal", mana_goal)
    mana_mood = cfg.get_value("mana", "mood", mana_mood)
    mana_social = float(cfg.get_value("mana", "social", mana_social))
    var saved_target: Variant = cfg.get_value("mana", "target", mana_target)
    if saved_target is Vector3: mana_target = saved_target
    var positions: Array = cfg.get_value("world", "houses", [])
    if not positions.is_empty():
        for existing_house in house_nodes:
            if is_instance_valid(existing_house): existing_house.queue_free()
        house_nodes.clear()
        for p in positions:
            if p is Vector3: _make_house(p, false)
