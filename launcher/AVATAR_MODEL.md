# MANA Genesis 4.0 — avatar assets and Android runtime

## Character assets

The original MANA character is stored as embedded-buffer glTF 2.0 assets under
launcher/app/src/main/assets/:

- mana_avatar_genesis.gltf — base dark-navy outfit and accessory.
- mana_avatar_genesis_no_accessory.gltf — base outfit without the hair ornament.
- mana_avatar_genesis_casual.gltf and ..._no_accessory.gltf.
- mana_avatar_genesis_evening.gltf and ..._no_accessory.gltf.

The variants preserve one visual identity and contain the same named full-body parts,
PBR materials and four named animation clips: Idle, Speaking, Happy and Playful.
The assets are original procedural geometry authored for MANA and do not
reuse extracted MiSide meshes, textures or game assets.

## Android renderers and interaction

- The Android full-body renderer uses SceneView 4.18.0 / Filament and the packaged glTF.
- ManaAvatarPreviewActivity displays the model full-screen, supports camera gestures,
  selects the current animation and shows the live interaction status.
- ManaFloatingAvatarService hosts the model in a transparent, draggable,
  non-focusable overlay after the owner explicitly grants Android's overlay permission.
  Dragging acknowledges interaction; tapping opens the MANA assistant.
- ManaAvatarState is the shared Compose-observable state for the preview and overlay.
  Its clip mapping only selects animations that exist in the bundled models:
  - idle / thinking: Idle (thinking has a distinct text status; no thinking clip exists);
  - listening / user acknowledgement: Playful;
  - spoken response: Speaking;
  - response completed / happy reaction: Happy.
- MainActivity connects chat submission, on-device/system speech recognition, microphone
  permission denial, TTS start/done/error and cancellation to this shared state.
- The chat panel provides an explicit action to open the full-screen 3D avatar.
- The owner can change outfit/accessory in MANA settings; the floating service reloads
  the selected asset. The overlay does not capture keyboard focus or inject touches into
  another foreground app.
- A separate Godot apartment prototype exists under game/mana-xz-world; it is source
  only and is not embedded in this Android APK.

## Verification

- ManaAvatarStateTest verifies idle, touch, listening, thinking, speech and completion
  state transitions on the JVM.
- tools/validate_mana_gltf.py validates glTF structure and the four expected clip names.
- tools/validate_mana_game_pack.py validates the standalone Godot source package path
  and required project files.
- Gradle/CI must still verify compilation and unit tests after these changes.
- A successful Android build does not prove GPU rendering, frame rate, battery use,
  thermal behavior, overlay lifecycle or OEM firmware behavior. Those require emulator
  and physical-device tests, including the owner's realme RMX5566.

## Honest limits and next acceptance gates

This is an animated digital companion, not a human being and not a promise of human-level
capabilities. It cannot perform arbitrary real-world actions just by animating. MANA can
only invoke phone features exposed through Android APIs, installed apps and granted
permissions; consequential actions still require the appropriate user confirmation.

The model is a stylized articulated node model, not yet a production weighted skeletal
character with full facial blendshapes, inverse kinematics, detailed hair strands or
clothing physics. Speaking is a clip selected for the TTS utterance; phoneme-level
viseme/lip synchronisation is not implemented. The current model has no dedicated
Listening, Thinking, Walk, Run, Wave, Sit or Dance clips; listening reuses Playful,
and thinking uses Idle plus a status label. The Godot apartment character's waypoint
movement is a separate prototype, not an Android app capability.

Acceptance gates still open:
1. Successful Gradle tests/build for the current feature branch.
2. Emulator instrumentation that verifies preview rendering, tap/drag reaction and service
   teardown; prior emulator attempts failed because the emulator's Android package service
   did not start, so they are not passing evidence.
3. Physical install on the realme RMX5566RU / RE645F with checks for rendering, touch,
   speech, lifecycle, performance, thermals and battery.
4. A properly rigged character, facial blendshapes/visemes, more natural motion clips and
   synchronized lip movement.
5. Integration of the renderer/service into a future qualified Soong MANA OS product;
   this APK is not a system ROM or privileged System UI.
