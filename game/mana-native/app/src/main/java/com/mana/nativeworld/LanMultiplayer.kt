package com.mana.nativeworld

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.Executors

data class RemotePlayer(val id:String,val x:Float,val z:Float,val yaw:Float,val lastSeen:Long)

class LanMultiplayer(private val world:NativeWorld):AutoCloseable {
    private val id=UUID.randomUUID().toString().take(8)
    private val executor=Executors.newSingleThreadExecutor()
    @Volatile private var running=false
    @Volatile private var socket:DatagramSocket?=null
    fun start(){
        if(running)return
        running=true
        executor.execute {
            while(running){
                try{
                    val s=DatagramSocket(null)
                    s.reuseAddress=true
                    s.broadcast=true
                    s.soTimeout=180
                    s.bind(InetSocketAddress(PORT))
                    socket=s
                    val buffer=ByteArray(16384)
                    while(running){
                        val things=org.json.JSONArray()
                        world.visibleThings().filter{ kotlin.math.hypot((it.x-world.playerX).toDouble(),(it.z-world.playerZ).toDouble())<180.0 }.sortedBy{ kotlin.math.hypot((it.x-world.playerX).toDouble(),(it.z-world.playerZ).toDouble()) }.take(80).forEach{things.put(JSONObject().put("type",it.type).put("x",it.x).put("z",it.z).put("growth",it.growth))}
                        val edits=org.json.JSONArray()
                        world.terrainEditsNear(world.playerX,world.playerZ,220f).take(36).forEach{edits.put(JSONObject().put("x",it.x).put("z",it.z).put("radius",it.radius).put("delta",it.delta))}
                        val payload=JSONObject().put("id",id).put("x",world.playerX).put("z",world.playerZ).put("yaw",world.playerYaw).put("things",things).put("edits",edits).toString().toByteArray(Charsets.UTF_8)
                        s.send(DatagramPacket(payload,payload.size,InetAddress.getByName("255.255.255.255"),PORT))
                        try{
                            val packet=DatagramPacket(buffer,buffer.size)
                            s.receive(packet)
                            val data=JSONObject(String(packet.data,packet.offset,packet.length,Charsets.UTF_8))
                            val peer=data.optString("id")
                            if(peer.isNotBlank()&&peer!=id){
                                world.remotePlayers[peer]=RemotePlayer(peer,data.optDouble("x",0.0).toFloat(),data.optDouble("z",0.0).toFloat(),data.optDouble("yaw",0.0).toFloat(),System.currentTimeMillis())
                                val thingsArray=data.optJSONArray("things")
                                if(thingsArray!=null){
                                    val peerThings=ArrayList<WorldThing>()
                                    for(i in 0 until thingsArray.length()){val t=thingsArray.getJSONObject(i);peerThings.add(WorldThing(t.optString("type"),t.optDouble("x",0.0).toFloat(),t.optDouble("z",0.0).toFloat(),t.optDouble("growth",0.0).toFloat()))}
                                    // Each packet is a fresh nearby-world snapshot. Merging snapshots leaves
                                    // moving animals and players' old constructions duplicated forever.
                                    world.remoteWorldThings[peer]=peerThings
                                }
                                val editsArray=data.optJSONArray("edits")
                                if(editsArray!=null){
                                    val peerEdits=ArrayList<TerrainEdit>()
                                    for(i in 0 until editsArray.length()){val e=editsArray.getJSONObject(i);peerEdits.add(TerrainEdit(e.optDouble("x",0.0).toFloat(),e.optDouble("z",0.0).toFloat(),e.optDouble("radius",10.0).toFloat(),e.optDouble("delta",0.0).toFloat()))}
                                    val oldEdits=world.remoteTerrainEdits[peer].orEmpty()
                                    val combinedEdits=(oldEdits+peerEdits).distinct()
                                    if(oldEdits!=combinedEdits){world.remoteTerrainEdits[peer]=combinedEdits.takeLast(120);world.terrainRevision++;world.refreshTerrainCache()}
                                }
                            }
                        }catch(_:SocketTimeoutException){}
                        val cutoff=System.currentTimeMillis()-3500L
                        val expired=world.remotePlayers.values.filter{it.lastSeen<cutoff}.map{it.id}
                        for(peer in expired){
                            world.remotePlayers.remove(peer)
                            val departed=world.remoteWorldThings.remove(peer).orEmpty()
                            synchronized(world.things){departed.filterNot{it.type.startsWith("resource_")}.forEach{t->if(world.things.none{it.type==t.type&&it.x.toInt()==t.x.toInt()&&it.z.toInt()==t.z.toInt()})world.things.add(t.copy())}}
                            val edits=world.remoteTerrainEdits.remove(peer).orEmpty()
                            if(edits.isNotEmpty()){synchronized(world.terrainEdits){world.terrainEdits.addAll(edits)};world.terrainRevision++;world.refreshTerrainCache()}
                        }
                        Thread.sleep(220L)
                    }
                    s.close()
                }catch(_:Exception){
                    socket?.close();socket=null
                    if(running)try{Thread.sleep(1500L)}catch(_:InterruptedException){Thread.currentThread().interrupt();running=false}
                }
            }
        }
    }
    override fun close(){
        running=false
        socket?.close();socket=null
        executor.shutdownNow()
        world.remotePlayers.clear()
    }
    companion object{private const val PORT=38644}
}
