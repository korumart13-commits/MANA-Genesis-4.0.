package com.mana.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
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
        }
    }
}
