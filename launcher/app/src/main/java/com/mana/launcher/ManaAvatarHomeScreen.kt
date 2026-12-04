package com.mana.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import io.github.sceneview.SceneView
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelInstance
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.node.ModelNode

/**
 * The primary MANA surface: one full-screen, animated 3D character.
 * Touching the avatar opens the conversation; no dashboard, tiles, or navigation
 * are drawn on the idle home screen.
 */
@Composable
internal fun ManaAvatarHomeScreen(
    onAvatarTap: () -> Unit,
    onAvatarLongPress: () -> Unit = {},
    onSwipeUp: () -> Unit = {},
    onSwipeDown: () -> Unit = {}
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("mana.settings", android.content.Context.MODE_PRIVATE)
    }
    var assetName by remember(preferences) {
        mutableStateOf(ManaAvatarAssetSelector.assetName(context))
    }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "avatar_outfit_index" || key == "avatar_accessory_enabled") {
                assetName = ManaAvatarAssetSelector.assetName(context)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val animationName = when {
        ManaAvatarState.isSpeaking || ManaAvatarState.expressionIndex == 3 -> "Speaking"
        ManaAvatarState.expressionIndex == 1 -> "Happy"
        ManaAvatarState.expressionIndex == 2 -> "Playful"
        else -> "Idle"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF030A15))
    ) {
        SceneView(
            modifier = Modifier.fillMaxSize(),
            engine = engine,
            modelLoader = modelLoader
        ) {
            key(assetName) {
                rememberModelInstance(modelLoader, assetName)?.let { instance ->
                    ModelNode(
                        modelInstance = instance,
                        scaleToUnits = 2.25f,
                        autoAnimate = false,
                        animationName = animationName,
                        animationLoop = true
                    )
                }
            }
        }

        // The character itself is the only idle-screen interaction target.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .combinedClickable(
                    onClick = onAvatarTap,
                    onLongClick = onAvatarLongPress
                )
                .pointerInput(Unit) {
                    var dragTotal = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onVerticalDrag = { change, amount ->
                            dragTotal += amount
                            change.consume()
                        },
                        onDragEnd = {
                            when {
                                dragTotal < -72f -> onSwipeUp()
                                dragTotal > 72f -> onSwipeDown()
                            }
                            dragTotal = 0f
                        },
                        onDragCancel = { dragTotal = 0f }
                    )
                }
        )
    }
}
