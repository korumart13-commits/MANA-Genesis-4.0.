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
                    val buffer=ByteArray(2048)
                    while(running){
                        val payload=JSONObject().put("id",id).put("x",world.playerX).put("z",world.playerZ).put("yaw",world.playerYaw).toString().toByteArray(Charsets.UTF_8)
                        s.send(DatagramPacket(payload,payload.size,InetAddress.getByName("255.255.255.255"),PORT))
                        try{
                            val packet=DatagramPacket(buffer,buffer.size)
                            s.receive(packet)
                            val data=JSONObject(String(packet.data,packet.offset,packet.length,Charsets.UTF_8))
                            val peer=data.optString("id")
                            if(peer.isNotBlank()&&peer!=id){
                                world.remotePlayers[peer]=RemotePlayer(peer,data.optDouble("x",0.0).toFloat(),data.optDouble("z",0.0).toFloat(),data.optDouble("yaw",0.0).toFloat(),System.currentTimeMillis())
                            }
                        }catch(_:SocketTimeoutException){}
                        val cutoff=System.currentTimeMillis()-3500L
                        world.remotePlayers.entries.removeAll{it.value.lastSeen<cutoff}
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
