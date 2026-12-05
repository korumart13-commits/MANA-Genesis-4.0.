# MANA avatar and voice — Android integration status

## Current Android app implementation

- ManaFloatingAvatarService and ManaAvatarPreviewActivity render the same full-body glTF
  identity through SceneView 4.18.0 / Filament.
- Six packaged variants provide base, casual and evening outfits with/without accessory.
  The node count, identity and animation names remain consistent across variants.
- ManaAvatarState is the shared Compose-observable interaction state. The fourteen
  available clips are Idle, Speaking, Happy, Playful, Listening, Thinking, Wave, Walk,
  Run, Nod, Laugh, Dance, Sit and Surprised.
- Text chat drives Thinking, answer completion drives Happy, and TTS start/done/error/stop
  callbacks drive Speaking and completion state. Utterance IDs reject stale callbacks;
  a new user text or voice request stops the previous response before switching states.
- Android speech recognition drives Listening; on-device recognition is preferred when
  available. System recognition uses the explicit Android recognizer flow.
- Tapping/dragging the floating avatar acknowledges the user with Wave; tapping opens
  the assistant. The full-screen preview supports camera gestures and exposes manual
  clip controls for idle, happy/playful expression, greeting, walking, running, nodding,
  laughing, dancing, sitting and surprise.
- Microphone permission denial, recognizer failure/cancellation, cloud-confirmation
  cancellation, TTS failure and engine failure reset the shared state instead of leaving
  the avatar stuck in a listening/thinking/speaking mode.
- The overlay is non-focusable and does not inject touch input into a foreground app.
  The user must explicitly grant Android's “display over other apps” permission. A
  persistent foreground notification exposes a stop action.
- The separate Godot apartment prototype now selects Walk during waypoint movement and
  offers public reaction hooks for user interaction, listening and thinking. It is not
  built into the Android APK.

## Automated checks and current status

- ManaAvatarStateTest covers automatic state transitions and manual animation selection.
- ManaAvatarAssetSmokeTest verifies all six packaged Android assets, embedded buffer lengths,
  fourteen animation names and full-screen preview activity startup on an emulator.
- tools/validate_mana_gltf.py validates all fourteen glTF clips, keyframe accessors and data references.
- tools/validate_mana_game_pack.py validates the six Godot outfit assets and clip names.
- The engineering CI downloads the pinned Godot 4.3 editor, imports the project headlessly,
  checks that the imported AnimationPlayer exposes all required clips and runs the main
  apartment scene for a short headless smoke test.
- CI results must be read for the exact feature commit. Historical passing builds do not
  prove the current commit compiles.
- Emulator instrumentation is still an acceptance requirement. Previous API 29/33/36
  emulator runs failed because the Android emulator did not expose a working package
  manager service; unit/build success is not instrumentation success.
- Physical testing on the realme RMX5566RU / RE645F is still required for GPU rendering,
  frame rate, battery, thermal behavior, touch, speech and process lifecycle.

## Honest limitations

This avatar is a digital character, not a human and not a guarantee of human-equivalent
abilities. It can only reflect supported phone/app events and act through Android APIs,
installed apps and permissions. Calls, messages, contacts, purchases and other meaningful
actions remain permission- and confirmation-gated.

The model is an articulated collection of separate glTF mesh nodes rather than a
production weighted skeleton with skinning, inverse kinematics or facial blendshapes.
Walk and Run animate limbs in place; the Godot parent transform performs separate
waypoint movement. Sit is a stylized pose rather than a physically grounded chair
interaction. Speaking uses a general mouth-motion clip; phoneme-level viseme
synchronisation and natural lip sync are not implemented. Clip keyframes are node
transforms, not captured human motion.

## Next acceptance gates

1. Pass Gradle compile and JVM unit tests on the exact feature commit.
2. Resolve emulator boot/package-manager instability and pass instrumentation for preview,
   clip playback, overlay permission, interaction and teardown.
3. Install on the owner's realme device and measure runtime behavior.
4. Add a weighted rig, IK, facial blendshapes, phoneme-driven visemes and richer motion
   capture/retargeting.
5. Port the app-level avatar service into the integrated Soong MANA OS only after the
   target platform build exists.


## Release gate — rig completion

The current six glTF variants remain articulated node-transform assets. A production skeletal rig is not yet implemented. Do not mark the avatar complete until all of the following are implemented and verified on every outfit variant:

- weighted skinning with a stable joint hierarchy and inverse bind matrices;
- constrained joint motion and inverse kinematics for arms, legs, hands and feet;
- facial blendshape or equivalent deformable facial controls;
- phoneme/viseme-driven lip synchronisation linked to TTS timestamps;
- locomotion with root motion or controller-driven displacement rather than in-place-only clips;
- Android instrumentation that renders the full SceneView/Filament preview, plays clips, tests touch/drag and validates lifecycle teardown;
- physical RMX5566 thermal, frame-time, memory and battery checks.

The existing 14 clips and node hierarchy are retained as a fallback while the rig is built. No existing avatar assets should be discarded or replaced without an owner-approved visual comparison.


## Weighted skeleton status

The six Android and Godot glTF variants now carry 49 animated joint nodes, 49 separate skinned-mesh nodes and 49 skin bindings. Each mesh part has normalized JOINTS_0/WEIGHTS_0 data rigidly bound to its matching joint. This establishes actual glTF skeletal skinning while preserving the existing 14 animation clips. It does not yet provide blended deformation across joints, inverse kinematics, facial blendshapes or phoneme-driven lip sync; these remain explicit release gates.
