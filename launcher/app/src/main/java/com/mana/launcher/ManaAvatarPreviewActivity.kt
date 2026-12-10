package com.mana.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sceneview.SceneView
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelInstance
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.node.ModelNode

/** Full-body animated glTF preview; touch gestures orbit the character. */
class ManaAvatarPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(4, 7, 14)
        window.navigationBarColor = android.graphics.Color.rgb(4, 7, 14)
        val avatarAsset = ManaAvatarAssetSelector.assetName(this)
        setContent {
            val engine = rememberEngine()
            val modelLoader = rememberModelLoader(engine)
            val animationName = ManaAvatarState.animationName
            Box(modifier = Modifier.fillMaxSize()) {
                SceneView(
                    modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures(onTap = { ManaAvatarState.onUserInteraction() })
                    },
                    engine = engine,
                    modelLoader = modelLoader,
                    cameraManipulator = rememberCameraManipulator()
                ) {
                    rememberModelInstance(modelLoader, avatarAsset)?.let { instance ->
                        ModelNode(
                            modelInstance = instance,
                            scaleToUnits = 2.25f,
                            autoAnimate = false,
                            animationName = animationName,
                            animationLoop = true
                        )
                    }
                }
                BasicText(
                    text = ManaAvatarState.statusLabel,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(18.dp)
                        .background(Color(0xCC0A162A), RoundedCornerShape(18.dp))
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    style = TextStyle(color = Color.White, fontSize = 14.sp)
                )
                val animationChoices = listOf(
                    "Ожидание" to "Idle",
                    "Радость" to "Happy",
                    "Игриво" to "Playful",
                    "Привет" to "Wave",
                    "Ходьба" to "Walk",
                    "Бег" to "Run",
                    "Кивок" to "Nod",
                    "Смех" to "Laugh",
                    "Танец" to "Dance",
                    "Сесть" to "Sit",
                    "Удивление" to "Surprised"
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(10.dp)
                        .horizontalScroll(rememberScrollState())
                        .background(Color(0xCC0A162A), RoundedCornerShape(18.dp))
                ) {
                    animationChoices.forEach { (label, clip) ->
                        BasicText(
                            text = label,
                            modifier = Modifier
                                .clickable { ManaAvatarState.playAnimation(clip) }
                                .padding(horizontal = 10.dp, vertical = 12.dp),
                            style = TextStyle(color = Color.White, fontSize = 12.sp)
                        )
                    }
                }
            }
        }
    }
}
