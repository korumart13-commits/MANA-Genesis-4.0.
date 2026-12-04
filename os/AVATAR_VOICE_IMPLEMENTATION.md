# MANA avatar and voice — Android integration status

## Current Android app implementation

- The user-facing full-body avatar is rendered by ManaFloatingAvatarService and
  ManaAvatarPreviewActivity through SceneView 4.18.0 / Filament and the bundled glTF
  variants. ManaAvatar3DView.kt is a separate procedural OpenGL prototype; it is not
  the current SceneView renderer used by the floating avatar.
- The same original MANA character identity is kept across base, casual and evening outfits.
- ManaAvatarState is the shared Compose-observable interaction state. The available
  glTF clips are Idle, Speaking, Happy and Playful; UI state is deliberately
  mapped only to those existing clips.
- Text chat drives a thinking status, successful response/happy state and TTS state.
- Android speech recognition drives a listening state; on-device recognition is preferred
  when available. System recognition is only launched through the documented consent/fallback.
- Android TextToSpeech drives the speaking clip through utterance start/done/error callbacks.
- Tapping or dragging the floating avatar acknowledges user interaction; tapping opens
  the assistant. The full-screen 3D preview also reacts to a tap and displays a live status.
- The overlay is non-focusable and does not inject touch input into the foreground app.
  The user must explicitly grant Android's “display over other apps” permission. A
  persistent foreground notification exposes a stop action.

## Automated checks and current status

- ManaAvatarStateTest adds JVM tests for idle/touch, listening/thinking, speaking and
  completion transitions.
- tools/validate_mana_gltf.py checks glTF structure and the four animation clips.
- tools/validate_mana_game_pack.py checks the standalone Godot companion project.
- CI results must be read for the exact feature commit. Historical passing builds do not
  prove the current commit compiles.
- Emulator instrumentation is still an acceptance requirement. Previous API 29/33/36
  emulator runs failed because the Android emulator did not expose a working package
  manager service; unit/build success on the preceding step is not instrumentation success.
- Physical testing on the realme RMX5566RU / RE645F is still required for GPU rendering,
  frame rate, battery, thermal behavior, touch, speech and process lifecycle.

## Honest limitations

This avatar is a digital character, not a human and not a guarantee of human-equivalent
abilities. It can only reflect supported phone/app events and act through Android APIs,
installed apps and permissions. Calls, messages, contacts, purchases and other meaningful
actions remain permission- and confirmation-gated.

The packaged model is an articulated glTF node model, not a production weighted skeleton
with facial blendshapes or inverse kinematics. Speaking is a looping clip selected while
TTS speaks; phoneme-level viseme synchronisation is not implemented. The model contains
no dedicated listening/thinking/walking/running/waving/sitting/dancing clips. Listening
currently reuses Playful; thinking uses Idle with a separate status label. The
standalone Godot apartment and waypoint roaming are not bundled in the Android APK and
do not establish real-world autonomy.

## Next acceptance gates

1. Pass Gradle compile and JVM unit tests on the exact feature commit.
2. Resolve emulator boot/package-manager instability and pass instrumentation for avatar
   preview, overlay permission, interaction and teardown.
3. Install on the owner's realme device and measure runtime behavior.
4. Add a rigged character, facial blendshapes, phoneme-driven visemes, richer motion clips
   and accessible reduced-motion fallback.
5. Port the app-level avatar service into the integrated Soong MANA OS only after the
   target platform build exists.
