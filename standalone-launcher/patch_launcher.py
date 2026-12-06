#!/usr/bin/env python3
"""Apply the maintained MANA rigged-avatar integration to the standalone launcher source."""
from pathlib import Path
import sys

root = Path(sys.argv[1])
app = root / "app/src/main"

def patch(path, replacements):
    p = root / path
    text = p.read_text(encoding="utf-8")
    original = text
    for old, new in replacements:
        if new.strip() in text:
            continue
        if old not in text:
            raise SystemExit(f"Patch anchor not found in {path}: {old[:90]!r}")
        text = text.replace(old, new, 1)
    if text != original:
        p.write_text(text, encoding="utf-8")

patch("app/src/main/java/com/mana/launcher/shell/AvatarStateStore.kt", [
('    val accessoryEnabled: Boolean = true\n)',
 '    val accessoryEnabled: Boolean = true,\n    val animationName: String = "Idle"\n)'),
('            accessoryEnabled = p.getBoolean("accessory", true)\n',
 '            accessoryEnabled = p.getBoolean("accessory", true),\n            animationName = p.getString("animation", "Idle")?.takeIf { it in SUPPORTED_ANIMATIONS } ?: "Idle"\n'),
('    private fun update(context: Context, transform: (AvatarUiState) -> AvatarUiState) {\n',
 '''    fun setAnimation(context: Context, value: String) {
        require(value in SUPPORTED_ANIMATIONS) { "Unsupported MANA avatar animation: $value" }
        update(context) { it.copy(animationName = value, isSpeaking = false) }
    }

    val SUPPORTED_ANIMATIONS = setOf(
        "Idle", "Speaking", "Happy", "Playful", "Listening", "Thinking",
        "Wave", "Walk", "Run", "Nod", "Laugh", "Dance", "Sit", "Surprised"
    )

    private fun update(context: Context, transform: (AvatarUiState) -> AvatarUiState) {
'''),
('            .putBoolean("accessory", next.accessoryEnabled)\n',
 '            .putBoolean("accessory", next.accessoryEnabled)\n            .putString("animation", next.animationName)\n')
])

launcher_path = "app/src/main/java/com/mana/launcher/shell/LauncherHome.kt"
p = root / launcher_path
text = p.read_text(encoding="utf-8")
if "import androidx.compose.foundation.horizontalScroll" not in text:
    text = text.replace("import androidx.compose.foundation.layout.width\n",
                        "import androidx.compose.foundation.layout.width\nimport androidx.compose.foundation.horizontalScroll\nimport androidx.compose.foundation.rememberScrollState\n", 1)
old_row = '''            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MoodButton("Спокойно", selected = avatarState.expressionIndex == 0, modifier = Modifier.weight(1f)) {
                    AvatarStateStore.setSpeaking(context, false)
                    AvatarStateStore.setExpression(context, 0)
                }
                MoodButton("Радость", selected = avatarState.expressionIndex == 1, modifier = Modifier.weight(1f)) {
                    AvatarStateStore.setSpeaking(context, false)
                    AvatarStateStore.setExpression(context, 1)
                }
                MoodButton("Игриво", selected = avatarState.expressionIndex == 2, modifier = Modifier.weight(1f)) {
                    AvatarStateStore.setSpeaking(context, false)
                    AvatarStateStore.setExpression(context, 2)
                }
            }
'''
new_row = '''            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val animationLabels = listOf(
                    "Покой" to "Idle", "Речь" to "Speaking", "Радость" to "Happy",
                    "Игриво" to "Playful", "Слушаю" to "Listening", "Думаю" to "Thinking",
                    "Привет" to "Wave", "Иду" to "Walk", "Бег" to "Run", "Кивок" to "Nod",
                    "Смех" to "Laugh", "Танец" to "Dance", "Сесть" to "Sit", "Удивление" to "Surprised"
                )
                animationLabels.forEach { (label, clip) ->
                    AnimationChip(
                        label = label,
                        selected = avatarState.animationName == clip,
                        onClick = { AvatarStateStore.setAnimation(context, clip) }
                    )
                }
            }
'''
if old_row in text:
    text = text.replace(old_row, new_row, 1)
elif "val animationLabels = listOf(" not in text:
    raise SystemExit("LauncherHome mood control anchor missing")
old_anim = '''    val animationName = when {
        state.isSpeaking -> "Speaking"
        state.expressionIndex == 1 -> "Happy"
        state.expressionIndex == 2 -> "Playful"
        else -> "Idle"
    }
'''
new_anim = '''    val animationName = when {
        state.isSpeaking -> "Speaking"
        else -> state.animationName
    }
'''
if old_anim in text:
    text = text.replace(old_anim, new_anim, 1)
if "private fun AnimationChip(" not in text:
    anchor = "@Composable\nprivate fun MoodButton("
    chip = '''@Composable
private fun AnimationChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        color = if (selected) Blue else Color(0xFF0B2039),
        shape = RoundedCornerShape(13.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Glow else Color(0x332D77AD))
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else MutedText,
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            maxLines = 1
        )
    }
}

'''
    if anchor not in text:
        raise SystemExit("LauncherHome AnimationChip insertion anchor missing")
    text = text.replace(anchor, chip + anchor, 1)
p.write_text(text, encoding="utf-8")

patch("app/src/main/aidl/com/mana/launcher/shell/IAvatarControl.aidl", [
('    void setSpeaking(String pairingToken, boolean speaking);\n',
 '    void setSpeaking(String pairingToken, boolean speaking);\n    void setAnimation(String pairingToken, String animationName);\n')
])
patch("app/src/main/java/com/mana/launcher/shell/AvatarControlService.kt", [
('''        override fun setSpeaking(pairingToken: String?, speaking: Boolean) {
            authorize(pairingToken)
            AvatarStateStore.setSpeaking(applicationContext, speaking)
        }
''',
 '''        override fun setSpeaking(pairingToken: String?, speaking: Boolean) {
            authorize(pairingToken)
            AvatarStateStore.setSpeaking(applicationContext, speaking)
        }

        override fun setAnimation(pairingToken: String?, animationName: String?) {
            authorize(pairingToken)
            AvatarStateStore.setAnimation(applicationContext, animationName ?: "Idle")
        }
''')
])

validator = root / "scripts/check_assets.py"
v = validator.read_text(encoding="utf-8")
v = v.replace(
    'required = {"Idle", "Speaking", "Happy", "Playful"}',
    'required = {"Idle", "Speaking", "Happy", "Playful", "Listening", "Thinking", "Wave", "Walk", "Run", "Nod", "Laugh", "Dance", "Sit", "Surprised"}'
)
v = v.replace(
    '''    if len(data.get("nodes", [])) < 40:
        raise SystemExit(f"{name}: expected articulated full-body model, found too few nodes")
''',
    '''    if len(data.get("nodes", [])) < 90:
        raise SystemExit(f"{name}: expected rigged full-body model, found too few nodes")
    if len(data.get("skins", [])) != 49:
        raise SystemExit(f"{name}: expected 49 skeletal skin bindings, found {len(data.get('skins', []))}")
    mesh_nodes = [node for node in data.get("nodes", []) if "mesh" in node]
    skinned_nodes = [node for node in mesh_nodes if "skin" in node]
    if len(mesh_nodes) != 51 or len(skinned_nodes) != 51:
        raise SystemExit(f"{name}: expected 51 skinned mesh nodes including fingers, found {len(skinned_nodes)}")
    attributes = [primitive.get("attributes", {}) for mesh in data.get("meshes", []) for primitive in mesh.get("primitives", [])]
    if not attributes or not all("JOINTS_0" in a and "WEIGHTS_0" in a for a in attributes):
        raise SystemExit(f"{name}: JOINTS_0 / WEIGHTS_0 skinning attributes missing")
'''
)
v = v.replace(
    'print(f"OK: {len(EXPECTED)} glTF variants, 4 animation clips each, standalone manifest/dependencies")',
    'print(f"OK: {len(EXPECTED)} rigged glTF variants, 14 animation clips each, standalone manifest/dependencies")'
)
validator.write_text(v, encoding="utf-8")
print("Rigged avatar integration applied.")


# Keep Binder-driven expression changes visible in the 3D scene. Explicit
# animation selections take precedence; expression-only requests resolve to
# the corresponding built-in facial/body clip.
state_path = root / "app/src/main/java/com/mana/launcher/shell/AvatarStateStore.kt"
state_text = state_path.read_text(encoding="utf-8")
state_text = state_text.replace(
    'fun setExpression(context: Context, value: Int) = update(context) { it.copy(expressionIndex = value.coerceIn(0, 2)) }',
    'fun setExpression(context: Context, value: Int) = update(context) { it.copy(expressionIndex = value.coerceIn(0, 2), animationName = "Idle") }'
)
state_text = state_text.replace(
    'update(context) { it.copy(animationName = value, isSpeaking = false) }',
    'update(context) { it.copy(animationName = value, expressionIndex = 0, isSpeaking = false) }'
)
if "internal fun resolveAvatarAnimation(" not in state_text:
    state_text += '''

/** Resolves the visible clip for either an explicit animation or a Brain expression request. */
internal fun resolveAvatarAnimation(state: AvatarUiState): String = when {
    state.isSpeaking -> "Speaking"
    state.animationName != "Idle" -> state.animationName
    state.expressionIndex == 1 -> "Happy"
    state.expressionIndex == 2 -> "Playful"
    else -> "Idle"
}
'''
state_path.write_text(state_text, encoding="utf-8")

home_path = root / "app/src/main/java/com/mana/launcher/shell/LauncherHome.kt"
home_text = home_path.read_text(encoding="utf-8")
home_text = home_text.replace(
    '''    val animationName = when {
        state.isSpeaking -> "Speaking"
        else -> state.animationName
    }
''',
    '    val animationName = resolveAvatarAnimation(state)\n'
)
home_path.write_text(home_text, encoding="utf-8")

test_path = root / "app/src/test/java/com/mana/launcher/shell/AvatarAnimationResolverTest.kt"
test_path.parent.mkdir(parents=True, exist_ok=True)
test_path.write_text('''package com.mana.launcher.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class AvatarAnimationResolverTest {
    @Test fun calmExpressionUsesIdleClip() {
        assertEquals("Idle", resolveAvatarAnimation(AvatarUiState()))
    }

    @Test fun happyExpressionUsesHappyClip() {
        assertEquals("Happy", resolveAvatarAnimation(AvatarUiState(expressionIndex = 1)))
    }

    @Test fun playfulExpressionUsesPlayfulClip() {
        assertEquals("Playful", resolveAvatarAnimation(AvatarUiState(expressionIndex = 2)))
    }

    @Test fun speakingOverridesOtherSelections() {
        assertEquals("Speaking", resolveAvatarAnimation(
            AvatarUiState(expressionIndex = 2, animationName = "Dance", isSpeaking = true)
        ))
    }

    @Test fun explicitAnimationOverridesExpression() {
        assertEquals("Wave", resolveAvatarAnimation(
            AvatarUiState(expressionIndex = 1, animationName = "Wave")
        ))
    }
}
''', encoding="utf-8")
