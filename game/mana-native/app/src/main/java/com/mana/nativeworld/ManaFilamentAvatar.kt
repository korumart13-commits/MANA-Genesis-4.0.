package com.mana.nativeworld

import android.content.Context
import android.graphics.Color
import android.util.Base64
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import com.google.android.filament.Camera
import com.google.android.filament.View as FilamentView
import com.google.android.filament.android.UiHelper
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import java.nio.ByteBuffer

class ManaFilamentAvatar(context:Context):TextureView(context) {
    companion object { init { Utils.init() } }
    private var viewer:ModelViewer?=null
    private var activeAnimation=-1
    private var animationStartNanos=0L
    private val animationDurations=floatArrayOf(2f,.48f,1f,1.2f,1f,1f,1f,1f,.6f,1f,1f,1f,1f,1f)
    @Volatile var isModelReady=false
        private set
    private var manualAnimationUntil=0L
    private val choreographer=Choreographer.getInstance()
    private var frameRunning=false
    private var avatarFrameCounter=0
    private val frameCallback=object:Choreographer.FrameCallback{
        override fun doFrame(frameTimeNanos:Long){
            val current=viewer?:return
            if(!frameRunning)return
            try {
                avatarFrameCounter++
                if(avatarFrameCounter%2==0){
                    current.animator?.let{animator->
                        if(activeAnimation>=0&&animator.animationCount>activeAnimation){
                            if(animationStartNanos==0L)animationStartNanos=frameTimeNanos
                            val duration=animationDurations.getOrElse(activeAnimation){1f}.coerceAtLeast(.1f)
                            val elapsed=((frameTimeNanos-animationStartNanos).coerceAtLeast(0L)/1_000_000_000.0).toFloat()%duration
                            animator.applyAnimation(activeAnimation,elapsed)
                            animator.updateBoneMatrices()
                        }
                    }
                    current.render(frameTimeNanos)
                    if(!isModelReady&&current.asset!=null&&current.progress>=1f){
                        // A valid static glTF is still a usable 3D avatar. Do not keep
                        // the whole character hidden merely because an asset has no clips.
                        isModelReady=true
                        val animationCount=current.animator?.animationCount?:0
                        if(animationCount>0)setAnimation(0)
                        Log.i("MANA_AVATAR","MANA glTF ready; animations=$animationCount")
                    }
                }
            } catch (error:Throwable) {
                // A native renderer/animation fault must not take down the game Activity.
                Log.e("MANA_AVATAR","Avatar frame failed; disabling the 3D overlay and keeping the game alive",error)
                frameRunning=false
                isModelReady=false
                choreographer.removeFrameCallback(this)
                runCatching { current.destroyModel() }
                viewer=null
            }
            if(frameRunning)choreographer.postFrameCallback(this)
        }
    }
    init{
        isOpaque=false
        setLayerType(LAYER_TYPE_HARDWARE,null)
        surfaceTextureListener=object:SurfaceTextureListener{
            override fun onSurfaceTextureAvailable(surface:android.graphics.SurfaceTexture,width:Int,height:Int){initializeRenderer(width,height)}
            override fun onSurfaceTextureSizeChanged(surface:android.graphics.SurfaceTexture,width:Int,height:Int){resizeCamera(width,height)}
            override fun onSurfaceTextureUpdated(surface:android.graphics.SurfaceTexture){}
            override fun onSurfaceTextureDestroyed(surface:android.graphics.SurfaceTexture):Boolean{disposeRenderer();return true}
        }
    }
    private fun initializeRenderer(width:Int,height:Int){
        if(viewer!=null)return
        try {
            val helper=UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply{isOpaque=false}
            val v=ModelViewer(this,uiHelper=helper,manipulator=null)
            viewer=v
            v.view.blendMode=FilamentView.BlendMode.TRANSLUCENT
            val clear=v.renderer.clearOptions
            clear.clear=true
            clear.clearColor=floatArrayOf(0f,0f,0f,0f)
            v.renderer.clearOptions=clear
            v.scene.skybox=null
            v.view.antiAliasing=FilamentView.AntiAliasing.FXAA
            v.view.ambientOcclusionOptions=v.view.ambientOcclusionOptions.apply{enabled=true}
            // transformToUnitCube centers the avatar around the origin; keep the camera in front of it.
            v.camera.lookAt(0.0,0.35,3.2,0.0,0.0,0.0,0.0,1.0,0.0)
            resizeCamera(width,height)
            val model=context.assets.open("mana_avatar_genesis.gltf").use{it.readBytes()}
            v.loadModelGltf(ByteBuffer.wrap(model)){uri ->
                if(uri.startsWith("data:")&&uri.contains("base64,"))ByteBuffer.wrap(Base64.decode(uri.substringAfter("base64,"),Base64.DEFAULT)) else null
            }
            v.transformToUnitCube()
            setAnimation(0)
            frameRunning=true
            choreographer.postFrameCallback(frameCallback)
        } catch (error:Throwable) {
            Log.e("MANA_AVATAR","Could not initialize the 3D avatar; fallback avatar remains active",error)
            frameRunning=false
            isModelReady=false
            try { viewer?.destroyModel() } catch (cleanupError:Exception) {
                Log.w("MANA_AVATAR","Avatar cleanup after initialization failure also failed",cleanupError)
            }
            viewer=null
        }
    }
    private fun resizeCamera(width:Int,height:Int){
        val v=viewer?:return
        if(width<=0||height<=0)return
        v.camera.setProjection(42.0,width.toDouble()/height.toDouble(),0.05,100.0,Camera.Fov.VERTICAL)
    }
    fun setAnimation(index:Int){
        val v=viewer?:return
        val count=v.animator?.animationCount?:0
        if(count<=0)return
        val safe=index.coerceIn(0,count-1)
        if(safe==activeAnimation)return
        activeAnimation=safe
        animationStartNanos=System.nanoTime()
        v.animator?.applyAnimation(safe,0f)
        v.animator?.updateBoneMatrices()
    }
    fun setMood(mood:String,goal:String){
        if(System.currentTimeMillis()<manualAnimationUntil)return
        val animation=when{
            mood=="tired"||mood=="relaxed"->12
            mood=="lonely"->4
            mood=="happy"->2
            mood=="playful"->3
            mood=="inspired"||mood=="proud"->6
            goal=="explore"||goal=="gather"->7
            mood=="curious"->5
            else->0
        }
        setAnimation(animation)
    }
    fun speak(){manualAnimationUntil=Long.MAX_VALUE;setAnimation(1)}
    fun finishSpeaking(mood:String,goal:String){manualAnimationUntil=0L;setMood(mood,goal)}
    fun listen(){manualAnimationUntil=System.currentTimeMillis()+12_000L;setAnimation(4)}
    fun think(){manualAnimationUntil=System.currentTimeMillis()+30_000L;setAnimation(5)}
    fun wave(){manualAnimationUntil=System.currentTimeMillis()+4_000L;setAnimation(6)}
    fun pause(){frameRunning=false;choreographer.removeFrameCallback(frameCallback)}
    fun resume(){if(viewer!=null&&!frameRunning){frameRunning=true;choreographer.postFrameCallback(frameCallback)}}
    private fun disposeRenderer(){
        frameRunning=false
        choreographer.removeFrameCallback(frameCallback)
        try {
            viewer?.destroyModel()
        } catch (error:Throwable) {
            Log.w("MANA_AVATAR","Avatar model cleanup failed",error)
        } finally {
            viewer=null
        }
        activeAnimation=-1
        isModelReady=false
    }
    fun dispose(){disposeRenderer()}
}
