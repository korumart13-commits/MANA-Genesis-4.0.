# MANA Genesis 4.0 — avatar assets and Android runtime

## Character assets

The original MANA character is stored as embedded-buffer glTF 2.0 assets under
launcher/app/src/main/assets/. Six variants preserve the same 49 animated body/face/hair
joint nodes plus a separate weighted-mesh layer and stable character identity: base, casual and evening outfits, each with and
without the accessory. Each model is one connected transform hierarchy rooted at
upper_body (22 body/limb children); the head owns 26 face/hair children. The default scene has one `mana_avatar_root` with the original 49-joint hierarchy and 49 separate skinned-mesh nodes; all 99 nodes are reachable exactly once. The Godot project contains byte-identical copies under
game/mana-xz-world/assets/characters. The 26 face and hair parts are parented under the
animated head node; their local transforms and facial animation keys are recalculated so
eyes, mouth, ears and hair follow head turns without moving the neutral bind pose.

The bundled animation library now contains fourteen clips:

- Idle — breathing/idle motion and blinking.
- Speaking — mouth motion selected by Android TTS callbacks.
- Happy and Playful — expressions and face reactions.
- Listening — attentive head and brow pose.
- Thinking — head tilt, upward gaze and hand-to-chin pose.
- Wave — repeated greeting gesture.
- Walk and Run — in-place alternating leg, boot and arm cycles.
- Nod — affirmative head gesture.
- Laugh — mouth, eye and head reaction.
- Dance — repeated upper-body, arm and leg motion.
- Sit — seated/standing pose transition.
- Surprised — widened eyes, raised brows and open mouth.

The six glTF variants now include a real glTF skinning structure: 49 joint nodes, 49 skinned mesh nodes, 49 skin bindings and normalized `JOINTS_0`/`WEIGHTS_0` vertex attributes. Each separate mesh part is currently rigidly weighted to its matching joint; this is skeletal skinning, but not smooth multi-joint deformation. Head turns
now carry all attached face and hair pieces as one local hierarchy; the clips still use
rigid node transforms rather than weighted skin deformation. They are original MANA
assets and do not reuse extracted MiSide meshes, textures or game assets.

## Android renderers and interaction

- The Android full-body renderer uses SceneView 4.18.0 / Filament and the packaged glTF.
- ManaAvatarPreviewActivity displays the model full-screen, supports camera gestures,
  shows the live interaction status and exposes manual animation controls.
- ManaFloatingAvatarService hosts the model in a transparent, draggable,
  non-focusable overlay after the owner explicitly grants Android's overlay permission.
  Dragging acknowledges interaction; tapping opens the MANA assistant. It displays the
  same live state and uses the same glTF clip selection as the full-screen preview.
- ManaAvatarState is the shared Compose-observable state for preview and overlay:
  - normal: Idle;
  - microphone capture: Listening;
  - model processing: Thinking;
  - TTS playback: Speaking;
  - completed answer: Happy;
  - touch/drag acknowledgement: Wave.
- The full-screen preview offers Wave, Walk, Run, Nod, Laugh, Dance, Sit, Surprised and
  Idle as manual demonstration clips. Unsupported animation names are rejected.
- MainActivity connects chat submission, on-device/system speech recognition, microphone
  permission denial, TTS start/done/error/stop, cloud confirmation cancellation and input
  focus to this shared state. Active utterance IDs prevent late callbacks from an old
  response from overwriting the current avatar state; a new text or voice request stops
  the previous spoken response.
- The owner can change outfit/accessory in MANA settings; the floating service reloads
  the selected asset. The overlay does not capture keyboard focus or inject touches into
  another foreground app.
- A separate Godot apartment prototype exists under game/mana-xz-world. It uses Walk
  while moving between apartment waypoints and mood/expression clips while idle. It is
  source only and is not embedded in this Android APK.

## Verification

- ManaAvatarStateTest checks idle, touch, listening, thinking, speech, completion and
  manual clip selection.
- ManaAvatarAssetSmokeTest runs on Android instrumentation, reads all six packaged outfits,
  verifies embedded base64 buffer lengths and fourteen clip names, and launches preview.
- tools/validate_mana_gltf.py validates embedded buffers, accessors, animation channels,
  keyframe types/counts/times and all fourteen required clips for every launcher model variant.
- tools/validate_mana_game_pack.py validates the standalone Godot project, all six outfit
  assets, all fourteen clips and roaming/reaction wiring. The CI also imports Godot 4.3
  headlessly, checks the imported AnimationPlayer clip set and runs the apartment scene.
- Gradle/CI must verify compilation and unit tests after these changes.
- A successful Android build does not prove GPU rendering, frame rate, battery use,
  thermal behavior, overlay lifecycle or OEM firmware behavior. Those require emulator
  and physical-device tests, including the owner's realme RMX5566.

## Honest limits and next acceptance gates

This is an animated digital companion, not a human being and not a promise of human-level
capabilities. It cannot perform arbitrary real-world actions just by animating. MANA can
only invoke phone features exposed through Android APIs, installed apps and granted
permissions; consequential actions still require the appropriate user confirmation.

The model now has a weighted skeletal skinning layer with rigid per-part weights. It is not yet a production deformation rig: joint weights are not blended across mesh seams, inverse kinematics, detailed hair strands and clothing physics remain unimplemented. The upper_body root carries torso movement through the connected body tree and
the head carries its facial/hair hierarchy. Limb clips animate rigid mesh-part transforms;
when the torso rotates, child rotation keys are converted to local quaternions so the
world-space limb poses are preserved. The model still lacks weighted mesh deformation and
physical joint constraints. Speaking is a general mouth loop selected during TTS, not phoneme-level
viseme/lip synchronisation. Walk and Run are in-place cycles; the Godot parent node moves
between waypoints separately. Sit is a stylized pose transition rather than a physically
accurate chair interaction. The Godot apartment remains a separate source project and is
not an Android APK capability.

Acceptance gates still open:
1. Successful Gradle tests/build for the exact feature commit.
2. Emulator instrumentation that verifies preview rendering, clip playback, tap/drag
   reaction and service teardown.
3. Physical install on the realme RMX5566RU / RE645F with checks for rendering, touch,
   speech, lifecycle, performance, thermals and battery.
4. Production-quality weighted skeleton, IK, facial blendshapes/visemes and phoneme-driven
   lip movement.
5. Integration of the renderer/service into a future qualified Soong MANA OS product;
   this APK is not a system ROM or privileged System UI.
