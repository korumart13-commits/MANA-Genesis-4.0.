package com.mana.nativeworld

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

class WorldRenderer(val world: NativeWorld) : GLSurfaceView.Renderer {
    @Volatile var cameraPitch = 0f
    private data class Chunk(val key: Long, val vertices: FloatBuffer, val indices: ShortBuffer, val count: Int)
    private val chunks = ConcurrentHashMap<Long, Chunk>()
    private val pendingChunks = ConcurrentHashMap.newKeySet<Long>()
    private val desiredChunkKeys = ConcurrentHashMap.newKeySet<Long>()
    private val chunkBuilder = Executors.newSingleThreadExecutor { task -> Thread(task, "MANA-chunk-builder").apply { isDaemon = true } }
    private var program = 0
    private var aPos = 0; private var aColor = 0; private var uMvp = 0; private var uLight = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val mvp = FloatArray(16)
    private var width = 1; private var height = 1
    private var lastChunkX = -1; private var lastChunkZ = -1
    private var lastManaChunkX = -1; private var lastManaChunkZ = -1
    private var lastTerrainRevision = -1
    private var lastTime = System.nanoTime()
    private var lastThings = 0
    private var frameCounter = 0
    private var framePacingCounter = 0
    private var thingBuffer: FloatBuffer? = null
    private var thingCount = 0
    private var circusBuffer:FloatBuffer?=null
    private var circusVertexCount=0
    private var circusTerrainRevision=-1
    private var circusBuiltAtNanos=0L
    private val identityMatrix = FloatArray(16).also { Matrix.setIdentityM(it,0) }
    private val backgroundVertices = FloatArray(36)
    private val backgroundBuffer = ByteBuffer.allocateDirect(36*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val glitchVertices = FloatArray(19*36)
    private val glitchBuffer = ByteBuffer.allocateDirect(19*36*4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(.12f,.055f,.22f,1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        val vs = """
            attribute vec3 aPosition; attribute vec3 aColor;
            uniform mat4 uMvp; varying vec3 vColor;
            void main(){ gl_Position=uMvp*vec4(aPosition,1.0); vColor=aColor; }
        """
        val fs = """
            precision mediump float; varying vec3 vColor; uniform float uLight;
            void main(){ gl_FragColor=vec4(vColor*uLight,1.0); }
        """
        program = link(vs,fs)
        aPos = GLES20.glGetAttribLocation(program,"aPosition")
        aColor = GLES20.glGetAttribLocation(program,"aColor")
        uMvp = GLES20.glGetUniformLocation(program,"uMvp")
        uLight = GLES20.glGetUniformLocation(program,"uLight")
        chunks.clear(); lastChunkX=-1
    }
    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width=w.coerceAtLeast(1); height=h.coerceAtLeast(1)
        GLES20.glViewport(0,0,width,height)
        Matrix.perspectiveM(projection,0,65f,width.toFloat()/height,0.5f,1200f)
    }
    override fun onDrawFrame(gl: GL10?) {
        // Cap expensive world updates and scene submission at ~30 FPS on mid-range phones.
        framePacingCounter++
        if(framePacingCounter % 2 != 0) return
        val now=System.nanoTime()
        val delta=((now-lastTime)/1e9).toFloat().coerceIn(0f,.08f); lastTime=now
        world.tick(delta)
        val cx=(world.playerX/NativeWorld.CHUNK_SIZE).toInt()
        val cz=(world.playerZ/NativeWorld.CHUNK_SIZE).toInt()
        val mcx=(world.manaX/NativeWorld.CHUNK_SIZE).toInt()
        val mcz=(world.manaZ/NativeWorld.CHUNK_SIZE).toInt()
        if(world.terrainRevision!=lastTerrainRevision){chunks.clear();lastChunkX=-1;lastChunkZ=-1;lastManaChunkX=-1;lastManaChunkZ=-1;lastTerrainRevision=world.terrainRevision}
        if(cx!=lastChunkX || cz!=lastChunkZ || mcx!=lastManaChunkX || mcz!=lastManaChunkZ){
            updateChunks(cx,cz,mcx,mcz)
            lastChunkX=cx;lastChunkZ=cz;lastManaChunkX=mcx;lastManaChunkZ=mcz
        }
        frameCounter++
        val entityCount=world.renderThingCount()
        if(entityCount!=lastThings || frameCounter%8==0){ buildThings(); lastThings=entityCount }
        val daylight=(sin((world.dayTime-.25f)*2f*PI.toFloat())*.5f+.5f).coerceIn(.08f,1f)
        val weatherDim=when(world.weather){"rain"->.72f;"snow"->.88f;"thunder"->.55f;else->1f}
        val snowLift=if(world.weather=="snow") .12f else 0f
        val lightning=if(world.weather=="thunder"&&((now/1_000_000L)%17000L)<110L).72f else 0f
        GLES20.glClearColor(((.025f+.34f*daylight)*weatherDim+snowLift+lightning).coerceAtMost(1f),((.04f+.49f*daylight)*weatherDim+snowLift+lightning).coerceAtMost(1f),((.10f+.61f*daylight)*weatherDim+snowLift+lightning).coerceAtMost(1f),1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val focusX=if(world.observationMode)world.manaX else world.playerX
        val focusZ=if(world.observationMode)world.manaZ else world.playerZ
        val cameraYaw=if(world.observationMode)world.manaYaw else world.playerYaw
        val cameraVertical=if(world.observationMode)0f else world.playerVertical
        val focusHeight=world.height(focusX,focusZ)+cameraVertical
        val eyeHeight=if(world.observationMode)1.62f else if(world.playerCrouching)1.12f else 1.62f
        val eyeX=focusX;val eyeY=focusHeight+eyeHeight;val eyeZ=focusZ
        val pitch=if(world.observationMode)0f else cameraPitch
        val lookX=eyeX-sin(cameraYaw)*cos(pitch)*12f
        val lookY=eyeY+sin(pitch)*12f
        val lookZ=eyeZ-cos(cameraYaw)*cos(pitch)*12f
        Matrix.setLookAtM(view,0,eyeX,eyeY,eyeZ,lookX,lookY,lookZ,0f,1f,0f)
        Matrix.multiplyMM(vp,0,projection,0,view,0)
        GLES20.glUseProgram(program)
        GLES20.glUniform1f(uLight,1f)
        drawBackground(daylight,weatherDim,snowLift)
        if(!world.worldCreated)drawVoidGlitches(now)
        drawCircusSet()
        val worldLight=(.34f+.66f*daylight)*weatherDim
        GLES20.glUniform1f(uLight,worldLight.coerceIn(.18f,1f))
        for(c in chunks.values) if(c.count>0)draw(c.vertices,c.indices,c.count)
        thingBuffer?.let { drawArrays(it,thingCount) }
        drawAvatars()
        GLES20.glUniform1f(uLight,1f)
        drawPrecipitation()
    }
    private fun drawBackground(daylight:Float,weatherDim:Float,snowLift:Float){
        val worldReady=world.worldCreated
        val hr=if(worldReady)(.34f+.30f*daylight)*weatherDim+snowLift else .018f
        val hg=if(worldReady)(.10f+.20f*daylight)*weatherDim+snowLift else .035f
        val hb=if(worldReady)(.38f+.28f*daylight)*weatherDim+snowLift else .09f
        val tr=if(worldReady)(.10f+.12f*daylight)*weatherDim+snowLift else .006f
        val tg=if(worldReady)(.035f+.08f*daylight)*weatherDim+snowLift else .008f
        val tb=if(worldReady)(.22f+.24f*daylight)*weatherDim+snowLift else .025f
        val v=backgroundVertices
        var p=0
        fun vertex(x:Float,y:Float,r:Float,g:Float,b:Float){
            v[p++]=x;v[p++]=y;v[p++]=0f;v[p++]=r;v[p++]=g;v[p++]=b
        }
        vertex(-1f,-1f,hr,hg,hb);vertex(1f,-1f,hr,hg,hb);vertex(1f,1f,tr,tg,tb)
        vertex(-1f,-1f,hr,hg,hb);vertex(1f,1f,tr,tg,tb);vertex(-1f,1f,tr,tg,tb)
        backgroundBuffer.clear();backgroundBuffer.put(v);backgroundBuffer.position(0)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glUniformMatrix4fv(uMvp,1,false,identityMatrix,0)
        GLES20.glEnableVertexAttribArray(aPos);GLES20.glVertexAttribPointer(aPos,3,GLES20.GL_FLOAT,false,24,backgroundBuffer)
        backgroundBuffer.position(3);GLES20.glEnableVertexAttribArray(aColor);GLES20.glVertexAttribPointer(aColor,3,GLES20.GL_FLOAT,false,24,backgroundBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,6);GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
    /**
     * The untouched starting world is intentionally not a bedroom or a furnished
     * landscape: it is a dark, broken void with a distant wall and sparse signal
     * fragments. The overlay is deterministic per frame window to avoid flicker
     * noise while still making the empty-space state visibly distinct.
     */
    private fun drawVoidGlitches(now:Long){
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        val values=glitchVertices
        var count=0
        fun quad(left:Float,bottom:Float,right:Float,top:Float,r:Float,g:Float,b:Float){
            fun vertex(x:Float,y:Float){
                values[count++]=x;values[count++]=y;values[count++]=0f
                values[count++]=r;values[count++]=g;values[count++]=b
            }
            vertex(left,bottom);vertex(right,bottom);vertex(right,top)
            vertex(left,bottom);vertex(right,top);vertex(left,top)
        }
        // A distant fractured wall, kept low in the field of view.
        quad(-1f,-.48f,1f,-.18f,.012f,.018f,.045f)
        quad(-1f,-.20f,-.56f,-.12f,.018f,.025f,.060f)
        quad(.42f,-.23f,1f,-.13f,.018f,.025f,.060f)
        val tick=(now/180_000_000L).toInt()
        for(i in 0 until 13){
            val seed=(i*1103515245L+tick.toLong()*12345L+1337L)
            val a=((seed ushr 8) and 1023L).toFloat()/1023f
            val b=((seed ushr 19) and 1023L).toFloat()/1023f
            val x=a*1.9f-.95f
            val y=b*1.15f-.62f
            val w=.012f+((seed ushr 3) and 31L).toFloat()*.0015f
            val h=.008f+((seed ushr 14) and 15L).toFloat()*.0018f
            val shade=if(i%4==0).055f else .012f
            quad(x,y,x+w,y+h,shade,shade*.9f,shade*1.8f)
            if(i%5==0)quad(x-.025f,y+.014f,x+w+.035f,y+.019f,.035f,.12f,.18f)
        }
        glitchBuffer.clear();glitchBuffer.put(values,0,count);glitchBuffer.position(0)
        GLES20.glUniformMatrix4fv(uMvp,1,false,identityMatrix,0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos,3,GLES20.GL_FLOAT,false,24,glitchBuffer)
        glitchBuffer.position(3)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor,3,GLES20.GL_FLOAT,false,24,glitchBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,count/6)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
    private fun updateChunks(cx:Int,cz:Int,manaCx:Int,manaCz:Int){
        val wanted=HashSet<Long>()
        val coordinates=ArrayList<Triple<Int,Int,Long>>()
        for(center in listOf(cx to cz,manaCx to manaCz)){
            for(dz in -1..1)for(dx in -1..1){
                val x=center.first+dx;val z=center.second+dz
                if(x !in 0 until NativeWorld.CHUNKS_PER_SIDE || z !in 0 until NativeWorld.CHUNKS_PER_SIDE)continue
                val key=(x.toLong() shl 32) or (z.toLong() and 0xffffffffL)
                wanted.add(key)
                coordinates.add(Triple(x,z,key))
            }
        }
        desiredChunkKeys.clear()
        desiredChunkKeys.addAll(wanted)
        chunks.keys.removeIf { it !in wanted }
        world.retainResourceChunks(wanted)
        for((x,z,key) in coordinates){
            if(!chunks.containsKey(key) && pendingChunks.add(key)){
                // Resource mutation stays on the GL thread; expensive mesh generation moves off it.
                world.ensureChunkResources(x,z)
                chunkBuilder.execute {
                    try {
                        val built=buildChunk(x,z,key)
                        if(key in desiredChunkKeys) chunks[key]=built
                    } finally {
                        pendingChunks.remove(key)
                    }
                }
            }
        }
    }
    private fun buildChunk(cx:Int,cz:Int,key:Long):Chunk{
        if(!world.worldCreated){
            val vertices=ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val indices=ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()).asShortBuffer()
            return Chunk(key,vertices,indices,0)
        }
        val res=17
        val step=NativeWorld.CHUNK_SIZE/(res-1)
        // Fixed-size primitive arrays avoid boxing thousands of Float/Short values
        // while a chunk is generated on the background worker.
        val vertices=FloatArray(res*res*6)
        var vp=0
        for(z in 0 until res) for(x in 0 until res){
            val wx=cx*NativeWorld.CHUNK_SIZE+x*step
            val wz=cz*NativeWorld.CHUNK_SIZE+z*step
            val y=world.height(wx,wz)
            val biome=world.biomeAt(wx,wz)
            var baseR=.28f;var baseG=.49f;var baseB=.25f
            when(biome){
                "circus"->{
                    val pulse=(sin(wx*.035f+wz*.021f)*.5f+.5f)
                    when(((pulse*4f).toInt()).coerceIn(0,3)){
                        0->{baseR=.52f;baseG=.16f;baseB=.66f}
                        1->{baseR=.10f;baseG=.48f;baseB=.62f}
                        2->{baseR=.72f;baseG=.22f;baseB=.43f}
                        else->{baseR=.62f;baseG=.43f;baseB=.16f}
                    }
                }
                "snow","frozen_lake"->{baseR=.82f;baseG=.86f;baseB=.91f}
                "desert","glass_desert"->{baseR=.72f;baseG=.61f;baseB=.39f}
                "forest","autumn_forest"->{baseR=if(biome=="autumn_forest").58f else .12f;baseG=if(biome=="autumn_forest").30f else .36f;baseB=if(biome=="autumn_forest").10f else .18f}
                "highlands","canyon"->{baseR=.42f;baseG=.44f;baseB=.43f}
                "crystal_grove"->{baseR=.24f;baseG=.48f;baseB=.78f}
                "volcanic"->{baseR=.32f;baseG=.12f;baseB=.10f}
                "mushroom_forest"->{baseR=.34f;baseG=.22f;baseB=.42f}
                "bioluminescent"->{baseR=.08f;baseG=.48f;baseB=.46f}
                "swamp"->{baseR=.22f;baseG=.30f;baseB=.18f}
                "lavender_fields"->{baseR=.48f;baseG=.34f;baseB=.62f}
                "coral_coast"->{baseR=.16f;baseG=.58f;baseB=.62f}
                "starfall"->{baseR=.18f;baseG=.18f;baseB=.34f}
                else->if(y<1.5f){baseR=.72f;baseG=.66f;baseB=.48f}
            }
            val slope=abs(world.height(wx+1f,wz)-world.height(wx-1f,wz))+abs(world.height(wx,wz+1f)-world.height(wx,wz-1f))
            val shade=(1.12f-slope*.045f+sin(wx*.018f+wz*.011f)*.035f).coerceIn(.58f,1.18f)
            vertices[vp++]=wx;vertices[vp++]=y;vertices[vp++]=wz
            vertices[vp++]=(baseR*shade).coerceIn(0f,1f)
            vertices[vp++]=(baseG*shade).coerceIn(0f,1f)
            vertices[vp++]=(baseB*shade).coerceIn(0f,1f)
        }
        val indexData=ShortArray((res-1)*(res-1)*6)
        var ip=0
        for(z in 0 until res-1) for(x in 0 until res-1){
            val a=z*res+x
            val b=a+1
            val c=a+res
            val d=c+1
            indexData[ip++]=a.toShort();indexData[ip++]=c.toShort();indexData[ip++]=b.toShort()
            indexData[ip++]=b.toShort();indexData[ip++]=c.toShort();indexData[ip++]=d.toShort()
        }
        val vb=ByteBuffer.allocateDirect(vertices.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        vb.put(vertices);vb.position(0)
        val ib=ByteBuffer.allocateDirect(indexData.size*2).order(ByteOrder.nativeOrder()).asShortBuffer()
        ib.put(indexData);ib.position(0)
        return Chunk(key,vb,ib,indexData.size)
    }
    private fun buildThings(){
        val v=ArrayList<Float>()
        val focusX=if(world.observationMode)world.manaX else world.playerX
        val focusZ=if(world.observationMode)world.manaZ else world.playerZ
        for(t in world.renderThings()){
            if(kotlin.math.sqrt((t.x-focusX)*(t.x-focusX)+(t.z-focusZ)*(t.z-focusZ))>NativeWorld.VIEW_RADIUS*NativeWorld.CHUNK_SIZE+80f) continue
            val y=world.height(t.x,t.z)
            if(t.type=="spawn_platform"){appendBox(v,t.x,y-.28f,t.z,12f,.55f,12f,floatArrayOf(.055f,.12f,.24f));appendBox(v,t.x,y+.02f,t.z,11.6f,.08f,11.6f,floatArrayOf(.08f,.42f,.62f));continue}
            if(t.type=="create_lake"){val r=if(t.growth>0f)t.growth else 11f;val waterY=y+(if(t.growth>0f)3.2f else .02f);appendBox(v,t.x,waterY,t.z,r*2f,.08f,r*2f,floatArrayOf(.08f,.36f,.62f));continue}
            if(t.type=="create_road"){val r=if(t.growth>0f)t.growth else 1.05f;appendBox(v,t.x,y+.04f,t.z,r*2f,.10f,r*2f,floatArrayOf(.34f,.34f,.36f));continue}
            if(t.type=="placed_table"){appendBox(v,t.x,y+.75f,t.z,1.4f,.12f,1.0f,floatArrayOf(.36f,.20f,.10f));appendBox(v,t.x,y,t.z,1.2f,.75f,.8f,floatArrayOf(.30f,.16f,.08f));continue}
            if(t.type=="placed_chair"){appendBox(v,t.x,y+.5f,t.z,.9f,.12f,.9f,floatArrayOf(.36f,.20f,.10f));appendBox(v,t.x,y+.5f,t.z+.35f,.9f,.9f,.12f,floatArrayOf(.30f,.16f,.08f));continue}
            if(t.type=="placed_lamp"){appendBox(v,t.x,y+.8f,t.z,.12f,1.6f,.12f,floatArrayOf(.28f,.22f,.12f));appendBox(v,t.x,y+1.65f,t.z,.38f,.38f,.38f,floatArrayOf(.98f,.80f,.30f));continue}
            if(t.type=="placed_plank"){appendBox(v,t.x,y+.18f,t.z,2f,.36f,2f,floatArrayOf(.52f,.32f,.16f));continue}
            if(t.type=="placed_stone"){appendBox(v,t.x,y+.30f,t.z,1.6f,.60f,1.6f,floatArrayOf(.42f,.44f,.48f));continue}
            if(t.type=="placed_chest"){appendBox(v,t.x,y+.45f,t.z,1.2f,.9f,.9f,floatArrayOf(.48f,.27f,.10f));appendBox(v,t.x,y+.42f,t.z-.47f,.18f,.18f,.04f,floatArrayOf(.90f,.72f,.28f));continue}
            if(t.type=="placed_door"){appendBox(v,t.x,y+1f,t.z,.9f,2f,.12f,floatArrayOf(.38f,.22f,.12f));continue}
            if(t.type=="placed_fence"){appendBox(v,t.x,y+.6f,t.z,.15f,1.2f,.15f,floatArrayOf(.42f,.25f,.12f));appendBox(v,t.x,y+.35f,t.z,.15f,.12f,1.8f,floatArrayOf(.42f,.25f,.12f));appendBox(v,t.x,y+.9f,t.z,.15f,.12f,1.8f,floatArrayOf(.42f,.25f,.12f));continue}
            if(t.type=="placed_furnace"){appendBox(v,t.x,y+.6f,t.z,1.2f,1.2f,1.2f,floatArrayOf(.34f,.36f,.40f));appendBox(v,t.x,y+.25f,t.z-.62f,.48f,.28f,.05f,floatArrayOf(.18f,.09f,.04f));continue}
            if(t.type=="placed_torch"){appendBox(v,t.x,y+.55f,t.z,.10f,1.1f,.10f,floatArrayOf(.35f,.20f,.10f));appendEllipsoid(v,t.x,y+1.18f,t.z,.16f,.20f,.16f,floatArrayOf(1f,.68f,.18f));continue}
            if(t.type=="placed_boat"){appendBox(v,t.x,y+.18f,t.z,2.4f,.30f,1.1f,floatArrayOf(.38f,.22f,.10f));appendBox(v,t.x,y+.40f,t.z-.42f,2.2f,.18f,.10f,floatArrayOf(.55f,.34f,.16f));continue}
            if(t.type=="placed_bed"){appendBox(v,t.x,y+.3f,t.z,1.2f,.35f,2f,floatArrayOf(.68f,.12f,.18f));appendBox(v,t.x,y+.48f,t.z-.72f,1.1f,.12f,.48f,floatArrayOf(.90f,.88f,.82f));continue}
            if(t.type=="crop"){val h=(t.growth/45f).coerceIn(.15f,1.1f);appendBox(v,t.x,y+h/2,t.z,.12f,h,.12f,floatArrayOf(.30f,.62f,.20f));appendBox(v,t.x+.16f,y+h*.7f,t.z,.32f,.08f,.08f,floatArrayOf(.62f,.55f,.18f));continue}
            if(t.type=="build_house"){
                appendBox(v,t.x,y,t.z,6f,3f,6f,floatArrayOf(.62f,.49f,.36f))
                val roof=floatArrayOf(-3.5f,3f,-3.5f,3.5f,3f,-3.5f,0f,5.5f,0f,3.5f,3f,-3.5f,3.5f,3f,3.5f,0f,5.5f,0f,3.5f,3f,3.5f,-3.5f,3f,3.5f,0f,5.5f,0f,-3.5f,3f,3.5f,-3.5f,3f,-3.5f,0f,5.5f,0f)
                for(i in roof.indices step 3){v.add(t.x+roof[i]);v.add(y+roof[i+1]);v.add(t.z+roof[i+2]);v.add(.30f);v.add(.12f);v.add(.12f)}
                continue
            }
            if(t.type=="resource_tree"||t.type=="create_tree") {appendBox(v,t.x,y,t.z,.55f,3f,.55f,floatArrayOf(.30f,.18f,.09f));appendEllipsoid(v,t.x,y+4.1f,t.z,1.8f,2.2f,1.8f,floatArrayOf(.08f,.32f,.14f));continue}
            if(t.type=="resource_wheat"){appendBox(v,t.x,y+.7f,t.z,.10f,1.4f,.10f,floatArrayOf(.35f,.48f,.14f));appendEllipsoid(v,t.x,y+1.25f,t.z,.28f,.38f,.28f,floatArrayOf(.78f,.66f,.22f));continue}
            if(t.type=="resource_iron"){appendEllipsoid(v,t.x,y+.65f,t.z,.9f,.75f,.8f,floatArrayOf(.44f,.47f,.50f));appendEllipsoid(v,t.x+.18f,y+.72f,t.z-.3f,.28f,.25f,.20f,floatArrayOf(.70f,.42f,.24f));continue}
            if(t.type.startsWith("spawn_")){
                val body=when(t.type){"spawn_cow"->floatArrayOf(.82f,.79f,.70f);"spawn_chicken"->floatArrayOf(.94f,.78f,.24f);"spawn_golem"->floatArrayOf(.38f,.42f,.46f);"spawn_villager"->floatArrayOf(.20f,.30f,.48f);"spawn_deer","spawn_horse"->floatArrayOf(.48f,.28f,.16f);"spawn_rabbit"->floatArrayOf(.88f,.84f,.78f);"spawn_wolf"->floatArrayOf(.42f,.44f,.48f);"spawn_bear"->floatArrayOf(.28f,.16f,.10f);"spawn_zombie"->floatArrayOf(.20f,.42f,.24f);"spawn_skeleton"->floatArrayOf(.78f,.76f,.70f);"spawn_spider"->floatArrayOf(.18f,.16f,.15f);"spawn_creeper"->floatArrayOf(.16f,.50f,.20f);else->floatArrayOf(.22f,.20f,.28f)}
                val scale=if(t.type=="spawn_golem"||t.type=="spawn_bear")1.55f else if(t.type=="spawn_chicken"||t.type=="spawn_rabbit"||t.type=="spawn_cat") .58f else 1f
                appendEllipsoid(v,t.x,y+.035f,t.z,.48f*scale,.035f,.38f*scale,floatArrayOf(.07f,.09f,.10f))
                when(t.type){
                    "spawn_villager","spawn_zombie","spawn_skeleton"->{
                        val skin=if(t.type=="spawn_skeleton")floatArrayOf(.82f,.80f,.73f)else floatArrayOf(.78f,.60f,.47f)
                        appendEllipsoid(v,t.x,y+.92f,t.z,.31f,.55f,.22f,body)
                        appendEllipsoid(v,t.x,y+1.58f,t.z-.025f,.235f,.27f,.22f,skin)
                        appendEllipsoid(v,t.x,y+1.78f,t.z+.035f,.25f,.12f,.23f,floatArrayOf(.12f,.075f,.045f))
                        appendEllipsoid(v,t.x-.39f,y+1.00f,t.z,.11f,.40f,.12f,body)
                        appendEllipsoid(v,t.x+.39f,y+1.00f,t.z,.11f,.40f,.12f,body)
                        appendEllipsoid(v,t.x-.17f,y+.30f,t.z,.13f,.31f,.14f,floatArrayOf(.12f,.13f,.18f))
                        appendEllipsoid(v,t.x+.17f,y+.30f,t.z,.13f,.31f,.14f,floatArrayOf(.12f,.13f,.18f))
                        if(t.type=="spawn_zombie")appendEllipsoid(v,t.x,y+1.58f,t.z-.22f,.035f,.035f,.025f,floatArrayOf(.82f,.08f,.06f))
                    }
                    "spawn_chicken","spawn_rabbit","spawn_cat"->{
                        appendEllipsoid(v,t.x,y+.48f*scale,t.z,.35f*scale,.32f*scale,.48f*scale,body)
                        appendEllipsoid(v,t.x,y+.78f*scale,t.z-.30f*scale,.23f*scale,.23f*scale,.22f*scale,body)
                        if(t.type=="spawn_rabbit"){appendEllipsoid(v,t.x-.12f*scale,y+1.10f*scale,t.z-.32f*scale,.07f*scale,.27f*scale,.07f*scale,body);appendEllipsoid(v,t.x+.12f*scale,y+1.10f*scale,t.z-.32f*scale,.07f*scale,.27f*scale,.07f*scale,body)}
                        else if(t.type=="spawn_chicken")appendEllipsoid(v,t.x,y+.79f*scale,t.z-.53f*scale,.10f*scale,.08f*scale,.14f*scale,floatArrayOf(.92f,.38f,.12f))
                        else{appendEllipsoid(v,t.x-.18f*scale,y+.98f*scale,t.z-.34f*scale,.07f*scale,.18f*scale,.07f*scale,body);appendEllipsoid(v,t.x+.18f*scale,y+.98f*scale,t.z-.34f*scale,.07f*scale,.18f*scale,.07f*scale,body)}
                        for(dx in listOf(-.20f,.20f))for(dz in listOf(-.25f,.25f))appendEllipsoid(v,t.x+dx*scale,y+.16f*scale,t.z+dz*scale,.075f*scale,.18f*scale,.075f*scale,body)
                    }
                    "spawn_human_warrior_male","spawn_human_warrior_female","spawn_human_blacksmith_male","spawn_human_blacksmith_female","spawn_human_farmer_male","spawn_human_farmer_female","spawn_human_cook_male","spawn_human_cook_female","spawn_human_ruler_male","spawn_human_ruler_female","spawn_human_wizard_male","spawn_human_wizard_female"->{
                        val parts=t.type.removePrefix("spawn_human_").split("_")
                        val profession=parts.getOrElse(0){"farmer"}
                        val female=parts.getOrElse(1){""}=="female"
                        val skin=floatArrayOf(.78f,.59f,.46f)
                        val hair=floatArrayOf(.13f,.075f,.045f)
                        val cloth=when(profession){"warrior"->floatArrayOf(.28f,.32f,.42f);"blacksmith"->floatArrayOf(.30f,.25f,.22f);"farmer"->floatArrayOf(.28f,.43f,.25f);"cook"->floatArrayOf(.78f,.76f,.70f);"ruler"->floatArrayOf(.30f,.20f,.48f);"wizard"->floatArrayOf(.12f,.20f,.42f);else->body}
                        val trim=when(profession){"warrior"->floatArrayOf(.72f,.28f,.18f);"blacksmith"->floatArrayOf(.72f,.48f,.22f);"farmer"->floatArrayOf(.72f,.56f,.25f);"cook"->floatArrayOf(.62f,.12f,.12f);"ruler"->floatArrayOf(.90f,.70f,.25f);"wizard"->floatArrayOf(.38f,.72f,.94f);else->floatArrayOf(.8f,.8f,.8f)}
                        val shoulder=if(female).25f else .29f
                        appendEllipsoid(v,t.x,y+.91f,t.z,.30f,.48f,.22f,cloth)
                        appendEllipsoid(v,t.x,y+1.55f,t.z-.025f,.225f,.26f,.205f,skin)
                        appendEllipsoid(v,t.x,y+1.78f,t.z+.02f,.235f,.12f,.22f,hair)
                        appendEllipsoid(v,t.x-.225f,y+1.55f,t.z-.005f,.065f,.22f,.09f,hair)
                        appendEllipsoid(v,t.x+.225f,y+1.55f,t.z-.005f,.065f,.22f,.09f,hair)
                        appendEllipsoid(v,t.x-.37f,y+1.02f,t.z,shoulder,.36f,.13f,cloth)
                        appendEllipsoid(v,t.x+.37f,y+1.02f,t.z,shoulder,.36f,.13f,cloth)
                        appendEllipsoid(v,t.x-.16f,y+.30f,t.z,.13f,.30f,.14f,floatArrayOf(.12f,.13f,.18f))
                        appendEllipsoid(v,t.x+.16f,y+.30f,t.z,.13f,.30f,.14f,floatArrayOf(.12f,.13f,.18f))
                        appendEllipsoid(v,t.x-.09f,y+1.58f,t.z-.205f,.025f,.025f,.018f,floatArrayOf(.08f,.12f,.20f))
                        appendEllipsoid(v,t.x+.09f,y+1.58f,t.z-.205f,.025f,.025f,.018f,floatArrayOf(.08f,.12f,.20f))
                        when(profession){
                            "warrior"->{appendBox(v,t.x,y+1.10f,t.z-.23f,.48f,.12f,.06f,trim);appendBox(v,t.x-.43f,y+1.10f,t.z,.20f,.22f,.24f,trim);appendBox(v,t.x+.43f,y+1.10f,t.z,.20f,.22f,.24f,trim);appendEllipsoid(v,t.x,y+1.94f,t.z,.28f,.12f,.26f,trim)}
                            "blacksmith"->{appendBox(v,t.x,y+.82f,t.z-.235f,.34f,.38f,.05f,floatArrayOf(.38f,.18f,.10f));appendEllipsoid(v,t.x,y+1.94f,t.z,.27f,.10f,.24f,floatArrayOf(.18f,.17f,.17f));appendBox(v,t.x+.52f,y+1.00f,t.z,.10f,.62f,.10f,trim);appendBox(v,t.x+.52f,y+1.34f,t.z,.28f,.14f,.18f,trim)}
                            "farmer"->{appendBox(v,t.x,y+1.08f,t.z-.23f,.44f,.42f,.05f,floatArrayOf(.52f,.30f,.14f));appendEllipsoid(v,t.x,y+1.94f,t.z,.31f,.10f,.28f,trim);appendBox(v,t.x,y+1.91f,t.z,.50f,.08f,.46f,trim)}
                            "cook"->{appendBox(v,t.x,y+.90f,t.z-.235f,.42f,.52f,.05f,floatArrayOf(.78f,.78f,.72f));appendEllipsoid(v,t.x,y+1.96f,t.z,.23f,.17f,.22f,floatArrayOf(.92f,.90f,.84f));appendEllipsoid(v,t.x,y+2.12f,t.z,.18f,.13f,.18f,floatArrayOf(.92f,.90f,.84f))}
                            "ruler"->{appendBox(v,t.x,y+1.00f,t.z-.24f,.46f,.18f,.05f,trim);appendEllipsoid(v,t.x,y+1.95f,t.z,.27f,.09f,.25f,trim);appendEllipsoid(v,t.x,y+2.07f,t.z,.055f,.16f,.055f,trim);appendBox(v,t.x,y+.42f,t.z-.22f,.52f,.14f,.05f,trim)}
                            "wizard"->{appendEllipsoid(v,t.x,y+1.00f,t.z,.34f,.57f,.25f,cloth);appendEllipsoid(v,t.x,y+1.91f,t.z,.34f,.10f,.32f,trim);appendEllipsoid(v,t.x,y+2.17f,t.z,.08f,.18f,.08f,trim);appendBox(v,t.x+.55f,y+.70f,t.z,.08f,1.30f,.08f,floatArrayOf(.30f,.20f,.12f));appendEllipsoid(v,t.x+.55f,y+1.43f,t.z,.16f,.18f,.16f,trim)}
                        }
                    }
                    "spawn_cow","spawn_deer","spawn_horse","spawn_wolf","spawn_bear"->{
                        val longBody=if(t.type=="spawn_bear") .72f else .88f
                        appendEllipsoid(v,t.x,y+.78f*scale,t.z,longBody*scale,.48f*scale,.43f*scale,body)
                        appendEllipsoid(v,t.x,y+1.03f*scale,t.z-.67f*scale,.29f*scale,.31f*scale,.34f*scale,body)
                        if(t.type=="spawn_cow"){appendEllipsoid(v,t.x-.19f,y+1.30f,t.z-.78f,.055f,.20f,.055f,floatArrayOf(.90f,.86f,.76f));appendEllipsoid(v,t.x+.19f,y+1.30f,t.z-.78f,.055f,.20f,.055f,floatArrayOf(.90f,.86f,.76f))}
                        if(t.type=="spawn_deer"){appendEllipsoid(v,t.x-.19f,y+1.53f,t.z-.73f,.045f,.32f,.045f,floatArrayOf(.55f,.39f,.20f));appendEllipsoid(v,t.x+.19f,y+1.53f,t.z-.73f,.045f,.32f,.045f,floatArrayOf(.55f,.39f,.20f))}
                        for(dx in listOf(-.28f,.28f))for(dz in listOf(-.27f,.27f))appendEllipsoid(v,t.x+dx*scale,y+.30f*scale,t.z+dz*scale,.12f*scale,.34f*scale,.12f*scale,body)
                    }
                    "spawn_golem"->{
                        appendEllipsoid(v,t.x,y+1.25f*scale,t.z,.52f*scale,.82f*scale,.38f*scale,body)
                        appendEllipsoid(v,t.x,y+2.18f*scale,t.z-.02f,.39f*scale,.40f*scale,.34f*scale,body)
                        appendEllipsoid(v,t.x-.66f*scale,y+1.35f*scale,t.z,.18f*scale,.65f*scale,.18f*scale,body)
                        appendEllipsoid(v,t.x+.66f*scale,y+1.35f*scale,t.z,.18f*scale,.65f*scale,.18f*scale,body)
                    }
                    else->{
                        appendEllipsoid(v,t.x,y+.72f*scale,t.z,.43f*scale,.55f*scale,.30f*scale,body)
                        appendEllipsoid(v,t.x,y+1.38f*scale,t.z-.03f,.30f*scale,.32f*scale,.27f*scale,body)
                        appendEllipsoid(v,t.x-.40f*scale,y+.78f*scale,t.z,.13f*scale,.44f*scale,.13f*scale,body)
                        appendEllipsoid(v,t.x+.40f*scale,y+.78f*scale,t.z,.13f*scale,.44f*scale,.13f*scale,body)
                    }
                }
                continue
            }
            val col=when(t.type){"create_tree","resource_tree"->floatArrayOf(.12f,.42f,.18f);"create_rock","resource_rock"->floatArrayOf(.40f,.42f,.45f);"create_crystal"->floatArrayOf(.18f,.72f,.92f);"spawn_cow"->floatArrayOf(.82f,.80f,.72f);"spawn_chicken"->floatArrayOf(.92f,.72f,.22f);"spawn_golem"->floatArrayOf(.38f,.42f,.46f);"spawn_villager"->floatArrayOf(.70f,.48f,.34f);"spawn_deer"->floatArrayOf(.52f,.30f,.17f);"spawn_rabbit"->floatArrayOf(.85f,.82f,.75f);else->floatArrayOf(.72f,.66f,.58f)}
            val r=when(t.type){"resource_tree","create_tree"->1.5f;"resource_rock","create_rock"->1.0f;else->1.2f}
            val top=when(t.type){"create_tree","resource_tree"->6f;"resource_rock","create_rock"->1.3f;else->2f}
            // A colored upright triangular prism/pyramid gives a visible 3D world object.
            val pts=floatArrayOf(-r,0f,-r, r,0f,-r, 0f,top,0f, r,0f,-r, r,0f,r, 0f,top,0f, r,0f,r, -r,0f,r, 0f,top,0f, -r,0f,r, -r,0f,-r, 0f,top,0f)
            for(i in pts.indices step 3){v.add(t.x+pts[i]);v.add(y+pts[i+1]);v.add(t.z+pts[i+2]);v.addAll(col.toList())}
        }
        val b=ByteBuffer.allocateDirect(v.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer();v.forEach{b.put(it)};b.position(0);thingBuffer=b;thingCount=v.size/6
    }
    // A permanent AI-hosted digital-circus landmark around the world spawn.
    // Geometry is procedural and deliberately lightweight for mid-range Android GPUs.
    private fun drawCircusSet(){
        if(!world.worldCreated)return
        val sx=NativeWorld.WORLD_SIZE*.5f
        val sz=NativeWorld.WORLD_SIZE*.5f
        val fx=if(world.observationMode)world.manaX else world.playerX
        val fz=if(world.observationMode)world.manaZ else world.playerZ
        if(sqrt((fx-sx).pow(2)+(fz-sz).pow(2))>300f)return
        val now=System.nanoTime()
        if(circusBuffer==null||circusTerrainRevision!=world.terrainRevision||now-circusBuiltAtNanos>=1_000_000_000L){
            val base=world.height(sx,sz)
            val v=ArrayList<Float>(12000)
            val dark=floatArrayOf(.10f,.035f,.20f)
            val gold=floatArrayOf(1f,.68f,.18f)
            val cyan=floatArrayOf(.12f,.78f,.95f)
            val pink=floatArrayOf(.96f,.16f,.48f)
            val violet=floatArrayOf(.40f,.16f,.82f)
            // Main performance plaza and concentric stage rings.
            appendBox(v,sx,base+.10f,sz,76f,.8f,76f,dark)
            appendBox(v,sx,base+.55f,sz,48f,.25f,48f,gold)
            appendBox(v,sx,base+.72f,sz,42f,.22f,42f,violet)
            appendBox(v,sx,base+.88f,sz,30f,.22f,30f,dark)
            // Striped circus canopy, built from triangular fabric panels.
            val roofY=base+25f
            val radius=23f
            for(i in 0 until 16){
                val a0=2f*PI.toFloat()*i/16f
                val a1=2f*PI.toFloat()*(i+1)/16f
                val col=when(i%4){0->pink;1->gold;2->cyan;else->violet}
                val p0=floatArrayOf(sx+cos(a0)*radius,roofY,sz+sin(a0)*radius)
                val p1=floatArrayOf(sx+cos(a1)*radius,roofY,sz+sin(a1)*radius)
                val tip=floatArrayOf(sx,roofY+13f,sz)
                for(p in arrayOf(p0,p1,tip)){v.add(p[0]);v.add(p[1]);v.add(p[2]);v.add(col[0]);v.add(col[1]);v.add(col[2])}
            }
            // Tall colored support columns and floating decorative lights.
            for(i in 0 until 12){
                val a=2f*PI.toFloat()*i/12f
                val x=sx+cos(a)*22f;val z=sz+sin(a)*22f
                val col=when(i%4){0->pink;1->gold;2->cyan;else->violet}
                appendBox(v,x,base+1f,z,1.1f,24f,1.1f,col)
                appendEllipsoid(v,x,base+26f,z,1.7f,1.7f,1.7f,col)
                val fx2=sx+cos(a)*34f;val fz2=sz+sin(a)*34f
                appendEllipsoid(v,fx2,base+13f+sin(a*3f)*2f,fz2,.9f,.9f,.9f,if(i%2==0)gold else cyan)
            }
            appendBox(v,sx,base+39f,sz,1.4f,10f,1.4f,gold)
            appendEllipsoid(v,sx,base+45f,sz,3f,3f,3f,pink)
            // Three animated-looking orbit bands make the circus skyline feel like a living digital simulation.
            for(ring in 0 until 3){
                val orbitRadius=43f+ring*9f
                val orbitHeight=base+58f+ring*8f
                val phase=world.dayTime*2f*PI.toFloat()*(if(ring==1)-.65f else 1f)+ring*.9f
                val tint=when(ring){0->cyan;1->pink;else->gold}
                for(k in 0 until 32){
                    val a=phase+k*2f*PI.toFloat()/32f
                    val wobble=sin(a*3f+world.dayTime*8f)*1.8f
                    appendEllipsoid(v,sx+cos(a)*orbitRadius,orbitHeight+wobble,sz+sin(a)*orbitRadius,.72f,.72f,.72f,tint)
                }
            }
            // Floating mini-realms around the main tent: islands are visual gateways to AI-created regions.
            val islands=arrayOf(
                floatArrayOf(-105f,54f,-72f),floatArrayOf(105f,66f,-72f),
                floatArrayOf(-132f,48f,78f),floatArrayOf(132f,58f,78f)
            )
            for((index,island) in islands.withIndex()){
                val ix=sx+island[0];val iy=base+island[1];val iz=sz+island[2]
                val accent=when(index%4){0->cyan;1->pink;2->gold;else->violet}
                appendBox(v,ix,iy,iz,34f,2.4f,30f,accent)
                appendBox(v,ix,iy-5f,iz,25f,8f,22f,dark)
                appendEllipsoid(v,ix-7f,iy+4f,iz-3f,3.2f,8f,3.2f,accent)
                appendEllipsoid(v,ix+7f,iy+3f,iz+4f,2.4f,6f,2.4f,if(index%2==0)gold else cyan)
                for(k in 0 until 5){
                    val a=k*2f*PI.toFloat()/5f
                    appendEllipsoid(v,ix+cos(a)*13f,iy+2.5f+sin(a*2f)*1.5f,iz+sin(a)*11f,1.1f,1.1f,1.1f,if(k%2==0)gold else pink)
                }
            }
            // Two luminous portal arches, each assembled from small emissive-looking spheres.
            for(gate in 0 until 2){
                val gx=sx+(if(gate==0)-62f else 62f);val gz=sz-48f
                val gc=if(gate==0)cyan else pink
                for(k in 0 until 20){
                    val a=2f*PI.toFloat()*k/20f
                    appendEllipsoid(v,gx+cos(a)*7f,base+12f+sin(a)*12f,gz,.82f,.82f,.82f,gc)
                }
                appendBox(v,gx-7.5f,base,gz,1.2f,13f,1.2f,gold)
                appendBox(v,gx+7.5f,base,gz,1.2f,13f,1.2f,gold)
                appendEllipsoid(v,gx,base+12f,gz,.8f,12f,.65f,violet)
            }
            val buffer=ByteBuffer.allocateDirect(v.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            v.forEach{buffer.put(it)}
            buffer.position(0)
            circusBuffer=buffer
            circusVertexCount=v.size/6
            circusTerrainRevision=world.terrainRevision
            circusBuiltAtNanos=now
        }
        circusBuffer?.let{drawArrays(it,circusVertexCount)}
    }
    private fun drawPrecipitation(){
        if(world.weather=="clear")return
        val v=ArrayList<Float>(90*36)
        for(i in 0 until 90){
            val x=world.playerX+((i*37)%120-60)
            val z=world.playerZ+((i*53)%120-60)
            val phase=(world.dayTime*210f+i*7.31f)%28f
            val y=world.height(x,z)+phase+2f
            if(world.weather=="rain"||world.weather=="thunder")appendBox(v,x,y,z,.025f,1.1f,.025f,floatArrayOf(.48f,.68f,.92f))
            else appendBox(v,x,y,z,.13f,.13f,.13f,floatArrayOf(.94f,.97f,1f))
        }
        val b=ByteBuffer.allocateDirect(v.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer();v.forEach{b.put(it)};b.position(0);drawArrays(b,v.size/6)
    }
    private fun drawAvatars(){
        val v=ArrayList<Float>(36*6*2)
        val py=world.height(world.playerX,world.playerZ)+world.playerVertical
        val hs=world.playerHeightScale.coerceIn(.85f,1.15f)
        val build=world.playerBuild.coerceIn(0f,1f)
        val female=world.playerGender=="female"
        val torsoWidth=(if(female).31f else .35f)+build*.09f
        val hipWidth=.28f+build*.13f
        val playerSkin=floatArrayOf(.91f,.78f,.70f)
        val clothes=floatArrayOf(.055f,.10f,.19f)
        val hair=floatArrayOf(.018f,.025f,.055f)
        val eye=world.playerEyeColor
        if(!world.observationMode){
            // First-person view: do not render the local full-body avatar inside its own camera.
            // Remote players and MANA remain visible as independent world entities.
        }
        if(!world.manaModelReady){
            val my=world.height(world.manaX,world.manaZ)
            appendEllipsoid(v,world.manaX,my+.36f,world.manaZ,.22f,.48f,.20f,floatArrayOf(.025f,.04f,.08f))
            appendEllipsoid(v,world.manaX,my+.88f,world.manaZ,.30f,.52f,.22f,floatArrayOf(.025f,.055f,.12f))
            appendEllipsoid(v,world.manaX,my+1.42f,world.manaZ-.015f,.235f,.29f,.22f,floatArrayOf(.91f,.77f,.70f))
            appendEllipsoid(v,world.manaX,my+1.57f,world.manaZ+.10f,.29f,.40f,.19f,floatArrayOf(.018f,.025f,.05f))
            appendEllipsoid(v,world.manaX-.245f,my+1.35f,world.manaZ,.105f,.48f,.12f,floatArrayOf(.018f,.025f,.05f))
            appendEllipsoid(v,world.manaX+.245f,my+1.35f,world.manaZ,.105f,.48f,.12f,floatArrayOf(.018f,.025f,.05f))
            appendEllipsoid(v,world.manaX-.095f,my+1.44f,world.manaZ-.215f,.052f,.055f,.028f,floatArrayOf(.08f,.32f,.92f))
            appendEllipsoid(v,world.manaX+.095f,my+1.44f,world.manaZ-.215f,.052f,.055f,.028f,floatArrayOf(.08f,.32f,.92f))
        }
        for(peer in world.remotePlayers.values){
            val distance=sqrt((peer.x-world.playerX).pow(2)+(peer.z-world.playerZ).pow(2))
            if(distance<NativeWorld.VIEW_RADIUS*NativeWorld.CHUNK_SIZE+100f){
                val ry=world.height(peer.x,peer.z)
                appendEllipsoid(v,peer.x,ry+.78f,peer.z,.27f,.48f,.22f,floatArrayOf(.72f,.55f,.42f))
                appendEllipsoid(v,peer.x,ry+1.42f,peer.z,.20f,.25f,.19f,floatArrayOf(.88f,.72f,.63f))
                appendEllipsoid(v,peer.x,ry+1.60f,peer.z+.04f,.24f,.28f,.18f,floatArrayOf(.10f,.22f,.40f))
            }
        }
        val b=ByteBuffer.allocateDirect(v.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer();v.forEach{b.put(it)};b.position(0)
        drawArrays(b,v.size/6)
    }
    private fun appendEllipsoid(out:MutableList<Float>,cx:Float,cy:Float,cz:Float,rx:Float,ry:Float,rz:Float,color:FloatArray){
        val rings=8;val slices=12
        fun vertex(phi:Float,theta:Float):FloatArray{
            val cp=cos(phi);val sp=sin(phi);val ct=cos(theta);val st=sin(theta)
            return floatArrayOf(cx+rx*cp*ct,cy+ry*sp,cz+rz*cp*st)
        }
        fun tri(a:FloatArray,b:FloatArray,d:FloatArray){
            for(p in arrayOf(a,b,d)){out.add(p[0]);out.add(p[1]);out.add(p[2]);out.add(color[0]);out.add(color[1]);out.add(color[2])}
        }
        for(r in 0 until rings){
            val p0=-PI.toFloat()/2f+PI.toFloat()*r/rings
            val p1=-PI.toFloat()/2f+PI.toFloat()*(r+1)/rings
            for(s in 0 until slices){
                val t0=2f*PI.toFloat()*s/slices;val t1=2f*PI.toFloat()*(s+1)/slices
                val a=vertex(p0,t0);val b=vertex(p1,t0);val d=vertex(p1,t1);val e=vertex(p0,t1)
                tri(a,b,d);tri(a,d,e)
            }
        }
    }
    private fun appendBox(out:MutableList<Float>,x:Float,y:Float,z:Float,w:Float,h:Float,d:Float,color:FloatArray){
        val x0=x-w/2;val x1=x+w/2;val y0=y;val y1=y+h;val z0=z-d/2;val z1=z+d/2
        val p=floatArrayOf(x0,y0,z0,x1,y0,z0,x1,y1,z0,x0,y1,z0,x0,y0,z1,x1,y0,z1,x1,y1,z1,x0,y1,z1)
        val faces=intArrayOf(0,1,2,0,2,3,5,4,7,5,7,6,4,0,3,4,3,7,1,5,6,1,6,2,3,2,6,3,6,7,4,5,1,4,1,0)
        for(j in faces){out.add(p[j*3]);out.add(p[j*3+1]);out.add(p[j*3+2]);out.add(color[0]);out.add(color[1]);out.add(color[2])}
    }
    private fun draw(v:FloatBuffer,i:ShortBuffer,count:Int){
        GLES20.glUniformMatrix4fv(uMvp,1,false,vp,0)
        v.position(0);GLES20.glEnableVertexAttribArray(aPos);GLES20.glVertexAttribPointer(aPos,3,GLES20.GL_FLOAT,false,24,v)
        v.position(3);GLES20.glEnableVertexAttribArray(aColor);GLES20.glVertexAttribPointer(aColor,3,GLES20.GL_FLOAT,false,24,v)
        i.position(0);GLES20.glDrawElements(GLES20.GL_TRIANGLES,count,GLES20.GL_UNSIGNED_SHORT,i)
    }
    private fun drawArrays(v:FloatBuffer,count:Int){
        GLES20.glUniformMatrix4fv(uMvp,1,false,vp,0)
        v.position(0);GLES20.glEnableVertexAttribArray(aPos);GLES20.glVertexAttribPointer(aPos,3,GLES20.GL_FLOAT,false,24,v)
        v.position(3);GLES20.glEnableVertexAttribArray(aColor);GLES20.glVertexAttribPointer(aColor,3,GLES20.GL_FLOAT,false,24,v)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,count)
    }
    private fun link(vs:String,fs:String):Int{
        fun compile(type:Int,src:String):Int{val s=GLES20.glCreateShader(type);GLES20.glShaderSource(s,src);GLES20.glCompileShader(s);val ok=IntArray(1);GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,ok,0);check(ok[0]==1){GLES20.glGetShaderInfoLog(s)};return s}
        val p=GLES20.glCreateProgram();GLES20.glAttachShader(p,compile(GLES20.GL_VERTEX_SHADER,vs));GLES20.glAttachShader(p,compile(GLES20.GL_FRAGMENT_SHADER,fs));GLES20.glLinkProgram(p);val ok=IntArray(1);GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,ok,0);check(ok[0]==1){GLES20.glGetProgramInfoLog(p)};return p
    }
}
