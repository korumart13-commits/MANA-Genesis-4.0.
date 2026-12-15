package com.mana.nativeworld

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

data class WorldThing(val type: String, var x: Float, var z: Float, var growth: Float = 0f)
data class TerrainEdit(val x:Float,val z:Float,val radius:Float,val delta:Float)
data class WorldWaypoint(val name:String,val x:Float,val y:Float,val z:Float)
data class WorldBiomePatch(val biome:String,val x:Float,val z:Float,val radius:Float)
private data class WorldEditCheckpoint(val label:String,val things:List<WorldThing>,val terrainEdits:List<TerrainEdit>,val biomePatches:List<WorldBiomePatch>)

class NativeWorld {
    companion object {
        const val WORLD_SIZE = 190_000f
        const val CHUNK_SIZE = 64f
        const val CHUNKS_PER_SIDE = 2_969
        const val VIEW_RADIUS = 2
        const val DAY_LENGTH_SECONDS = 600f
    }
    var playerX = 95_000f
    var playerZ = 95_000f
    var playerYaw = 0f
    var playerPitch = 0f
    var playerAction = "idle"
    var playerMotionForward = 0f
    var playerMotionStrafe = 0f
    var playerCrouching = false
    var playerHeightScale = 1f
    var playerBuild = .5f
    var playerEyeColor = floatArrayOf(.12f,.35f,.85f)
    var playerTattoo = false
    var playerGender = "neutral"
    var observationMode = false
    var manaYaw = 0f
    var playerVertical = 0f
    var verticalVelocity = 0f
    var grounded = true
    var health = 20f
    var hunger = 20f
    var stamina = 20f
    var sprinting = false
    var creativeMode = false
    @Volatile var worldCreated = false
    var godMode = false
    var overlordMode = false
    var manaHealth = 20f
    var manaDefeated = false
    private val overlordHitCounts = HashMap<Int,Int>()
    var keepInventory = false
    var difficulty = "normal"
    var spawnX = 95_000f
    var spawnZ = 95_000f
    var flying = false
    var inBoat = false
    var selectedSlot = 4
    var elapsedSurvival = 0f
    var hostileAttackTimer = 0f
    var hostileSpawnTimer = 0f
    var manaX = 95_000f
    var manaZ = 94_996f
    var manaMood = "curious"
    var manaGoal = "explore"
    var manaModelReady = false
    var manaAffinity = 50f
    var manaEnergy = 85f
    var manaSilence = 0f
    var manaCuriosity = 72f
    var manaTrust = 55f
    var manaBond = 50f
    var manaLastAction = "познакомиться с миром"
    var manaLastActionDay = 1
    var manaLastPlayerMessage = ""
    private val manaActionHistory = mutableListOf<String>()
    var dayTime = 0.4f
    var day = 1
    var weather = "clear"
    val things = mutableListOf<WorldThing>()
    val waypoints = mutableListOf<WorldWaypoint>()
    val remotePlayers = ConcurrentHashMap<String,RemotePlayer>()
    val remoteWorldThings = ConcurrentHashMap<String,List<WorldThing>>()
    val remoteTerrainEdits = ConcurrentHashMap<String,List<TerrainEdit>>()
    val terrainEdits = mutableListOf<TerrainEdit>()
    var terrainRevision = 0
    @Volatile private var cachedTerrainEdits:List<TerrainEdit> = emptyList()
    val inventory = linkedMapOf("wood" to 0, "stone" to 0, "iron_ore" to 0, "iron_ingot" to 0, "plank" to 0, "stick" to 0, "table" to 0, "chair" to 0, "lamp" to 0, "food" to 0, "bread" to 0, "seeds" to 0, "wheat" to 0, "sword" to 0, "pickaxe" to 0, "axe" to 0, "bow" to 0, "arrow" to 0, "torch" to 0, "furnace" to 0, "bed" to 0, "chest" to 0, "door" to 0, "fence" to 0, "boat" to 0, "bucket" to 0, "bucket_water" to 0, "armor" to 0, "house" to 0, "placed_plank" to 0, "placed_stone" to 0, "egg_cow" to 0, "egg_chicken" to 0, "egg_golem" to 0, "egg_villager" to 0, "egg_cat" to 0, "egg_dog" to 0, "egg_horse" to 0, "egg_wolf" to 0, "egg_warrior_male" to 0, "egg_warrior_female" to 0, "egg_blacksmith_male" to 0, "egg_blacksmith_female" to 0, "egg_farmer_male" to 0, "egg_farmer_female" to 0, "egg_cook_male" to 0, "egg_cook_female" to 0, "egg_ruler_male" to 0, "egg_ruler_female" to 0, "egg_wizard_male" to 0, "egg_wizard_female" to 0)
    val biomePatches = mutableListOf<WorldBiomePatch>()
    private val generatedChunks = HashSet<Long>()
    private val seed = 1337
    private var manaWanderAngle = 0f
    private var entitySimulationAccumulator = 0f
    private var lastEditCheckpoint:WorldEditCheckpoint? = null

    fun height(x: Float, z: Float): Float {
        val n = valueNoise(x * .0015f, z * .0015f) * .5f + .5f
        val detail = valueNoise(x * .006f, z * .006f) * 2f
        val h = n.pow(2.2f) * 70f + detail
        val d = sqrt((x - WORLD_SIZE * .5f).pow(2) + (z - WORLD_SIZE * .5f).pow(2))
        val base=if(worldCreated) 6f + (h - 6f) * ((d - 25f) / 120f).coerceIn(0f, 1f) else 0f
        val edits=cachedTerrainEdits
        val sculpt=edits.sumOf{edit->val distance=sqrt((x-edit.x).pow(2)+(z-edit.z).pow(2));if(distance>=edit.radius)0.0 else (edit.delta*(1f-distance/edit.radius).pow(2)).toDouble()}.toFloat()
        return (base+sculpt).coerceIn(-4f,180f)
    }
    fun biomeAt(x:Float,z:Float):String {
        if(!worldCreated)return "void"
        val authored=synchronized(biomePatches){biomePatches.lastOrNull{sqrt((x-it.x).pow(2)+(z-it.z).pow(2))<=it.radius}?.biome}
        if(authored!=null)return authored
        // Biomes are generated only after MANA or the player creates the world.
        val centerX=WORLD_SIZE*.5f
        val centerZ=WORLD_SIZE*.5f
        if(sqrt((x-centerX).pow(2)+(z-centerZ).pow(2))<720f)return "circus"
        val heat=valueNoise(x*.00055f+31f,z*.00055f+19f)
        val moisture=valueNoise(x*.0009f-17f,z*.0009f+43f)
        val elevation=height(x,z)
        return when {elevation>50f->"highlands";heat<-.35f->"snow";heat>.35f&&moisture<-.05f->"desert";moisture>.22f->"forest";else->"plains"}
    }
    fun isWater(x:Float,z:Float):Boolean {
        return synchronized(things) {
            things.any { lake ->
                val waterRadius = if (lake.growth > 0f) lake.growth else 11f
                lake.type == "create_lake" && sqrt((lake.x-x).pow(2)+(lake.z-z).pow(2)) < waterRadius
            }
        }
    }
    private fun hash(x: Int, z: Int): Float {
        var n = x * 374761393 + z * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0x7fffffff).toFloat() / 1073741823.5f - 1f
    }
    private fun smooth(t: Float) = t * t * (3f - 2f * t)
    private fun valueNoise(x: Float, z: Float): Float {
        val ix = floor(x).toInt(); val iz = floor(z).toInt()
        val fx = smooth(x - ix); val fz = smooth(z - iz)
        val a = hash(ix, iz); val b = hash(ix + 1, iz)
        val c = hash(ix, iz + 1); val d = hash(ix + 1, iz + 1)
        return (a + (b-a)*fx) + ((c+(d-c)*fx) - (a+(b-a)*fx))*fz
    }
    fun ensureStarterWorld(){
        // A fresh save gets one safe platform; loaded worlds are left untouched.
        if(!worldCreated){
            synchronized(things){if(things.none{it.type=="spawn_platform"})things.add(WorldThing("spawn_platform",playerX,playerZ))}
            if((manaX==95_004f&&manaZ==95_004f)||(manaX==playerX+2f&&manaZ==playerZ+2f)){
                // Also migrate the old starter offset: it placed MANA behind the
                // default -Z camera, making the avatar invisible on the first launch.
                manaX=playerX-sin(playerYaw)*4f
                manaZ=playerZ-cos(playerYaw)*4f
            }
            if(inventory.values.all{it==0}){
                // Keep the first spawn deliberately sparse: the player and MANA
                // should gather and create the world instead of inheriting a full kit.
                inventory["wood"]=3
                inventory["stone"]=2
                inventory["food"]=2
                inventory["torch"]=1
            }
        }
    }
    fun resetWorldToVoid(){
        worldCreated=false
        synchronized(things){things.clear();things.add(WorldThing("spawn_platform",playerX,playerZ))}
        synchronized(terrainEdits){terrainEdits.clear();terrainRevision++;refreshTerrainCache()}
        generatedChunks.clear()
        inventory.keys.toList().forEach{inventory[it]=0}
        playerVertical=0f;verticalVelocity=0f;grounded=true;flying=false;inBoat=false
        manaX=playerX-sin(playerYaw)*4f;manaZ=playerZ-cos(playerYaw)*4f;manaGoal="create";manaMood="curious";manaEnergy=100f
    }
    fun ensureChunkResources(cx:Int,cz:Int) {
        if(!worldCreated)return
        val key=(cx.toLong() shl 32) or (cz.toLong() and 0xffffffffL)
        if(!generatedChunks.add(key)) return
        val rng=Random(key xor seed.toLong())
        repeat(14){i->
            val x=cx*CHUNK_SIZE+rng.nextFloat()*CHUNK_SIZE
            val z=cz*CHUNK_SIZE+rng.nextFloat()*CHUNK_SIZE
            if(sqrt((x-WORLD_SIZE*.5f).pow(2)+(z-WORLD_SIZE*.5f).pow(2))<15f || height(x,z)>48f)return@repeat
            val type=when(i){in 0..7->if(biomeAt(x,z)=="desert")"resource_rock" else "resource_tree";in 8..11->"resource_rock";12->"resource_iron";else->"resource_wheat"}
            synchronized(things){things.add(WorldThing(type,x,z))}
        }
    }
    fun tick(delta: Float) {
        dayTime += delta / DAY_LENGTH_SECONDS
        if (dayTime >= 1f) { dayTime -= 1f; day++ }
        if(flying||creativeMode){verticalVelocity=0f}else{verticalVelocity -= (if(isWater(playerX,playerZ)) 7f else 22f) * delta;playerVertical += verticalVelocity * delta;if(playerVertical <= 0f){playerVertical=0f;verticalVelocity=0f;grounded=true}}
        elapsedSurvival += delta
        if(overlordMode){health=20f;hunger=20f;stamina=20f}
        if(elapsedSurvival >= 30f&&difficulty!="peaceful"){hunger=(hunger-.12f).coerceAtLeast(0f);if(hunger<=0f&&!godMode&&!overlordMode)health=(health-.25f).coerceAtLeast(0f);elapsedSurvival=0f}
        if((hunger>0f||difficulty=="peaceful") && health<20f)health=(health+(if(difficulty=="peaceful").08f else .015f)*delta).coerceAtMost(20f)
        if(sprinting && stamina>0f){stamina=(stamina-5f*delta).coerceAtLeast(0f);if(stamina==0f)sprinting=false}
        else stamina=(stamina+3f*delta).coerceAtMost(20f)
        manaSilence+=delta
        manaWanderAngle+=delta*.16f
        if(manaEnergy>=18f&&(manaGoal=="explore"||manaGoal=="companion"||manaGoal=="познакомиться с миром")){
            val distanceToPlayer=sqrt((manaX-playerX).pow(2)+(manaZ-playerZ).pow(2))
            val orbit=if(distanceToPlayer>24f)4.5f else 7f
            val targetX=(playerX+cos(manaWanderAngle)*orbit).coerceIn(1f,WORLD_SIZE-1f)
            val targetZ=(playerZ+sin(manaWanderAngle)*orbit).coerceIn(1f,WORLD_SIZE-1f)
            val dx=targetX-manaX;val dz=targetZ-manaZ
            val distance=sqrt(dx*dx+dz*dz)
            if(distance>.15f){
                val step=minOf(1.15f*delta,distance)
                manaX=(manaX+dx/distance*step).coerceIn(1f,WORLD_SIZE-1f)
                manaZ=(manaZ+dz/distance*step).coerceIn(1f,WORLD_SIZE-1f)
                manaYaw=atan2(dx,dz)
                manaEnergy=(manaEnergy-.025f*delta).coerceAtLeast(0f)
            }
        }else if(manaEnergy<18f){
            manaEnergy=(manaEnergy+.45f*delta).coerceAtMost(100f)
            if(manaEnergy>=18f&&manaMood=="tired")manaMood="curious"
        }
        val manaDistance=sqrt((manaX-playerX).pow(2)+(manaZ-playerZ).pow(2))
        if(manaDistance<8f&&manaMood=="lonely")manaMood="happy" else if(manaSilence>150f&&manaMood!="tired")manaMood="lonely"
        if(manaEnergy<18f)manaMood="tired"
        hostileAttackTimer+=delta
        hostileSpawnTimer+=delta
        if(difficulty=="peaceful"){synchronized(things){things.removeAll{it.type in setOf("spawn_zombie","spawn_skeleton","spawn_spider","spawn_creeper")}}}
        else if(worldCreated&&dayTime>.72f&&hostileSpawnTimer>(when(difficulty){"easy"->58f;"hard"->24f;else->38f})){val a=Random((playerX*17+playerZ*31+day.toFloat()).toLong());synchronized(things){things.add(WorldThing(if(a.nextBoolean())"spawn_zombie" else "spawn_spider",(playerX+35f+a.nextFloat()*25f).coerceIn(1f,WORLD_SIZE-1f),(playerZ-35f-a.nextFloat()*25f).coerceIn(1f,WORLD_SIZE-1f)))};hostileSpawnTimer=0f}
        // Simulate nearby life at 5 Hz instead of traversing every saved entity on every render frame.
        entitySimulationAccumulator+=delta
        if(entitySimulationAccumulator>=.2f){
            val entityDelta=entitySimulationAccumulator
            entitySimulationAccumulator=0f
            val px=playerX;val pz=playerZ;val mx=manaX;val mz=manaZ
            val activeRadiusSq=240f*240f
            synchronized(things){
                for(t in things){
                    val playerDx=px-t.x;val playerDz=pz-t.z
                    val manaDx=mx-t.x;val manaDz=mz-t.z
                    val playerDistanceSq=playerDx*playerDx+playerDz*playerDz
                    val manaDistanceSq=manaDx*manaDx+manaDz*manaDz
                    if(playerDistanceSq>activeRadiusSq&&manaDistanceSq>activeRadiusSq)continue
                    if(t.type=="crop")t.growth=(t.growth+entityDelta).coerceAtMost(120f)
                    val hostile=t.type=="spawn_zombie"||t.type=="spawn_skeleton"||t.type=="spawn_spider"||t.type=="spawn_creeper"
                    val dist=sqrt(playerDistanceSq)
                    if(hostile&&dist>1f&&dist<90f){t.x+=playerDx/dist*1.1f*entityDelta;t.z+=playerDz/dist*1.1f*entityDelta}
                    if(!creativeMode&&!godMode&&!overlordMode&&hostile&&dist<2.2f&&hostileAttackTimer>1.3f){val armorFactor=if((inventory["armor"]?:0)>0).45f else 1f;val damage=when(difficulty){"easy"->1f;"hard"->3.5f;else->2f};health=(health-damage*armorFactor).coerceAtLeast(0f);hostileAttackTimer=0f}
                    val speed=when(t.type){"spawn_rabbit"->1.2f;"spawn_chicken"->.85f;"spawn_deer","spawn_horse"->.95f;"spawn_cow"->.42f;"spawn_villager"->.55f;"spawn_golem","spawn_bear"->.18f;"spawn_cat","spawn_dog"->.75f;"spawn_wolf"->.90f;else->0f}
                    if(speed>0f&&!hostile){val angle=dayTime*6.28318f+t.x*.013f+t.z*.017f;t.x=(t.x+cos(angle)*speed*entityDelta).coerceIn(1f,WORLD_SIZE-1f);t.z=(t.z+sin(angle)*speed*entityDelta).coerceIn(1f,WORLD_SIZE-1f)}
                }
            }
        }
        if(health<=0f&&!godMode&&!overlordMode){playerX=spawnX;playerZ=spawnZ;playerVertical=0f;health=20f;hunger=10f;if(!keepInventory)inventory.keys.toList().forEach{k->inventory[k]=0}}
    }
    private fun canOccupy(x:Float,z:Float):Boolean {
        // Check the shared entity list under its lock; avoid copying the entire
        // world list on every movement tick.
        return synchronized(things){
            things.none{t->
                val radius=when{t.type=="build_house"->4.1f;t.type=="resource_rock"||t.type=="create_rock"->1.35f;t.type=="resource_tree"||t.type=="create_tree"->.95f;t.type.startsWith("placed_")->1.0f;t.type.startsWith("spawn_")->.65f;else->0f}
                radius>0f&&sqrt((t.x-x).pow(2)+(t.z-z).pow(2))<radius
            }
        }
    }
    fun move(forward: Float, strafe: Float, delta: Float) {
        playerMotionForward=forward.coerceIn(-1f,1f)
        playerMotionStrafe=strafe.coerceIn(-1f,1f)
        playerAction=when {
            playerCrouching -> "crouching"
            sprinting && (forward!=0f || strafe!=0f) -> "sprinting"
            forward!=0f || strafe!=0f -> "walking"
            else -> "idle"
        }
        if(inBoat&&!isWater(playerX,playerZ))inBoat=false
        val waterFactor=if(isWater(playerX,playerZ)) .58f else 1f
        val crouchFactor=if(playerCrouching).32f else 1f
        val speed = (if(creativeMode) 18f else if(inBoat&&isWater(playerX,playerZ)) 14f else if(sprinting && stamina>0f && hunger>0f) 12f else 7f) * delta * waterFactor * crouchFactor
        val sin = sin(playerYaw); val cos = cos(playerYaw)
        val nextX=(playerX+(-sin*forward+cos*strafe)*speed).coerceIn(1f,WORLD_SIZE-1f)
        val nextZ=(playerZ+(-cos*forward-sin*strafe)*speed).coerceIn(1f,WORLD_SIZE-1f)
        if(canOccupy(nextX,playerZ))playerX=nextX
        if(canOccupy(playerX,nextZ))playerZ=nextZ
    }
    fun jump():Boolean { if(flying||creativeMode){playerAction="flying";playerVertical=(playerVertical+2f).coerceAtMost(160f);return true};if(!grounded || stamina<2f)return false;playerAction="jumping";verticalVelocity=8.5f;grounded=false;stamina=(stamina-2f).coerceAtLeast(0f);return true }
    fun flyDown(){if(flying||creativeMode)playerVertical=(playerVertical-2f).coerceAtLeast(0f)}
    fun toggleFlight():Boolean {flying=!flying;if(!flying&&playerVertical<=0f)grounded=true;return flying}
    fun teleport(x:Float,y:Float,z:Float){playerX=x.coerceIn(1f,WORLD_SIZE-1f);playerZ=z.coerceIn(1f,WORLD_SIZE-1f);playerVertical=(y-height(playerX,playerZ)).coerceIn(0f,160f);verticalVelocity=0f;grounded=playerVertical<=0f;inBoat=false}
    fun addWaypoint(name:String="Точка ${waypoints.size+1}"){if(waypoints.size<50)waypoints.add(WorldWaypoint(name.take(32),playerX,height(playerX,playerZ)+playerVertical,playerZ))}
    fun setSpawnPoint(x:Float=playerX,z:Float=playerZ){spawnX=x.coerceIn(1f,WORLD_SIZE-1f);spawnZ=z.coerceIn(1f,WORLD_SIZE-1f)}
    fun teleportWaypoint(index:Int):Boolean{val point=waypoints.getOrNull(index)?:return false;teleport(point.x,point.y+2f,point.z);return true}
    fun leaveBoat(){inBoat=false}
    fun enableCreativeMode(enabled:Boolean){creativeMode=enabled;if(enabled){health=20f;hunger=20f;stamina=20f}}
    fun breakNearby(targetX:Float=playerX,targetZ:Float=playerZ):String {
        val target=synchronized(things){things.minByOrNull{sqrt((it.x-targetX).pow(2)+(it.z-targetZ).pow(2))}}?:return "Здесь нечего добывать"
        if(sqrt((target.x-targetX).pow(2)+(target.z-targetZ).pow(2))>5f)return "Наведись на объект ближе"
        synchronized(things){things.remove(target)}
        val drop=when{target.type.contains("tree")->"wood";target.type.contains("rock")->"stone";target.type=="resource_iron"->"iron_ore";target.type=="resource_wheat"->"seeds";target.type=="crop"->"wheat";target.type.startsWith("spawn_")->"food";target.type=="build_house"->"plank";else->null}
        if(drop!=null)inventory[drop]=(inventory[drop]?:0)+if(creativeMode)0 else 1
        return "Объект удалён"+if(drop!=null&& !creativeMode)"; получено: $drop" else ""
    }
    fun breakAlongRay(originX:Float,originY:Float,originZ:Float,dirX:Float,dirY:Float,dirZ:Float,maxDistance:Float=18f):String {
        val candidate=synchronized(things){
            things.mapNotNull{thing->
                val centerY=height(thing.x,thing.z)+when{
                    thing.type=="build_house"->2.2f
                    thing.type.contains("tree")->3.2f
                    thing.type.startsWith("spawn_")->1.15f
                    thing.type=="resource_rock"||thing.type=="create_rock"->.7f
                    else->.65f
                }
                val rx=thing.x-originX;val ry=centerY-originY;val rz=thing.z-originZ
                val along=rx*dirX+ry*dirY+rz*dirZ
                if(along<1f||along>maxDistance)null else{
                    val dx=rx-dirX*along;val dy=ry-dirY*along;val dz=rz-dirZ*along
                    val radius=when{
                        thing.type=="build_house"->3.4f
                        thing.type.contains("tree")->1.8f
                        thing.type.startsWith("spawn_")->1.05f
                        thing.type=="resource_rock"||thing.type=="create_rock"->1.2f
                        else->.9f
                    }
                    val distanceSquared=dx*dx+dy*dy+dz*dz
                    if(distanceSquared<=radius*radius)thing to along else null
                }
            }.minByOrNull{it.second}?.first
        }?:return "Не удалось попасть по объекту"
        synchronized(things){things.remove(candidate)}
        val drop=when{
            candidate.type.contains("tree")->"wood"
            candidate.type.contains("rock")->"stone"
            candidate.type=="resource_iron"->"iron_ore"
            candidate.type=="resource_wheat"->"seeds"
            candidate.type=="crop"->"wheat"
            candidate.type.startsWith("spawn_")->"food"
            candidate.type=="build_house"->"plank"
            else->null
        }
        if(drop!=null)inventory[drop]=(inventory[drop]?:0)+if(creativeMode)0 else 1
        return "Объект удалён"+if(drop!=null&&!creativeMode)"; получено: $drop" else ""
    }

    fun useInventoryItem(id:String):String {
        if(id=="house"){
            if(!creativeMode&&(inventory["house"]?:0)<=0)return "Нет готового дома в рюкзаке"
            if(!creativeMode)inventory["house"]=(inventory["house"]?:0)-1
            val x=(playerX-sin(playerYaw)*6f).coerceIn(1f,WORLD_SIZE-1f);val z=(playerZ-cos(playerYaw)*6f).coerceIn(1f,WORLD_SIZE-1f)
            synchronized(things){things.add(WorldThing("build_house",x,z))};return "Дом установлен"
        }
        if(id=="bucket"){
            if(!creativeMode&&(inventory["bucket"]?:0)<=0)return "Нет ведра"
            if(!isWater(playerX,playerZ))return "Подойди к воде, чтобы наполнить ведро"
            if(!creativeMode){inventory["bucket"]=(inventory["bucket"]?:0)-1;inventory["bucket_water"]=(inventory["bucket_water"]?:0)+1}
            return "Ведро наполнено водой"
        }
        if(id=="bucket_water"){
            if(!creativeMode&&(inventory["bucket_water"]?:0)<=0)return "Ведро пусто"
            if(!creativeMode){inventory["bucket_water"]=(inventory["bucket_water"]?:0)-1;inventory["bucket"]=(inventory["bucket"]?:0)+1}
            val x=(playerX-sin(playerYaw)*3f).coerceIn(1f,WORLD_SIZE-1f);val z=(playerZ-cos(playerYaw)*3f).coerceIn(1f,WORLD_SIZE-1f)
            synchronized(things){things.add(WorldThing("create_lake",x,z))};return "Вода вылита"
        }
        if(id=="boat"){
            if(!isWater(playerX,playerZ))return "Лодку можно спустить только на воду"
            if(!creativeMode&&(inventory["boat"]?:0)<=0)return "Нет лодки"
            if(!creativeMode)inventory["boat"]=(inventory["boat"]?:0)-1
            inBoat=true;synchronized(things){things.add(WorldThing("placed_boat",playerX,playerZ))};return "Ты сел в лодку"
        }
        val professionEggs=setOf("egg_warrior_male","egg_warrior_female","egg_blacksmith_male","egg_blacksmith_female","egg_farmer_male","egg_farmer_female","egg_cook_male","egg_cook_female","egg_ruler_male","egg_ruler_female","egg_wizard_male","egg_wizard_female")
        val creature=when(id){"egg_cow"->"spawn_cow";"egg_chicken"->"spawn_chicken";"egg_golem"->"spawn_golem";"egg_villager"->"spawn_villager";"egg_cat"->"spawn_cat";"egg_dog"->"spawn_dog";"egg_horse"->"spawn_horse";"egg_wolf"->"spawn_wolf";else->if(id in professionEggs)"spawn_human_"+id.removePrefix("egg_") else null}
        if(creature!=null){
            if(!creativeMode&&(inventory[id]?:0)<=0)return "Нет такого яйца"
            if(!creativeMode)inventory[id]=(inventory[id]?:0)-1
            val x=(playerX-sin(playerYaw)*4f).coerceIn(1f,WORLD_SIZE-1f);val z=(playerZ-cos(playerYaw)*4f).coerceIn(1f,WORLD_SIZE-1f)
            synchronized(things){things.add(WorldThing(creature,x,z))}
            return "Существо появилось в мире"
        }
        return when(id){"seeds"->plantSeeds();"food","bread"->eatFood();"wheat"->breedNearby();else->placeFromInventory(id)}
    }
    fun interactNearby():String {
        val villager=synchronized(things){things.filter{it.type=="spawn_villager"}.minByOrNull{sqrt((it.x-playerX).pow(2)+(it.z-playerZ).pow(2))}}
            ?:return "Поблизости нет жителей"
        if(sqrt((villager.x-playerX).pow(2)+(villager.z-playerZ).pow(2))>6f)return "Подойди к жителю"
        manaAffinity=(manaAffinity+.2f).coerceAtMost(100f);return "Житель приветствует тебя"
    }
    fun placeFromInventory(id:String,targetX:Float=(playerX-sin(playerYaw)*3f),targetZ:Float=(playerZ-cos(playerYaw)*3f)):String {
        if(id=="table"||id=="chair"||id=="lamp")return placeFurniture(id)
        val placeTypes=mapOf("plank" to "placed_plank","stone" to "placed_stone","torch" to "placed_torch","chest" to "placed_chest","door" to "placed_door","fence" to "placed_fence","furnace" to "placed_furnace","bed" to "placed_bed","boat" to "placed_boat","house" to "build_house")
        val type=placeTypes[id]?:return "Этот предмет нельзя разместить"
        val cost=id
        if(!creativeMode&&(inventory[cost]?:0)<=0)return "Предмет закончился"
        if(!creativeMode)inventory[cost]=(inventory[cost]?:0)-1
        val x=targetX.coerceIn(1f,WORLD_SIZE-1f);val z=targetZ.coerceIn(1f,WORLD_SIZE-1f)
        synchronized(things){things.add(WorldThing(type,x,z))};return "Размещено: $id"
    }
    fun setSprint(enabled:Boolean){sprinting=enabled&&stamina>0f&&hunger>0f;playerAction=if(sprinting)"sprinting" else if(playerCrouching)"crouching" else "idle"}
    fun recordConversation(message:String=""){manaSilence=0f;manaAffinity=(manaAffinity+0.35f).coerceAtMost(100f);manaTrust=(manaTrust+0.12f).coerceAtMost(100f);manaBond=(manaBond+0.18f).coerceAtMost(100f);manaCuriosity=(manaCuriosity+0.08f).coerceAtMost(100f);manaEnergy=(manaEnergy+2f).coerceAtMost(100f);manaLastPlayerMessage=message.trim().take(180);if(manaMood=="lonely"||manaMood=="tired")manaMood="happy"}
    fun recordManaAction(action:String,success:Boolean){
        synchronized(manaActionHistory){
            manaActionHistory.add("$day:${if(success)"OK" else "FAILED"}:$action")
            while(manaActionHistory.size>12)manaActionHistory.removeAt(0)
        }
        if(success){
            manaLastAction=action
            manaLastActionDay=day
            manaCuriosity=(manaCuriosity+if(action in setOf("explore","create_forest","build_village","make_mountain","create_river"))1.2f else .25f).coerceAtMost(100f)
        }
    }
    private fun hasNearbyThing(type:String,x:Float,z:Float,distance:Float):Boolean =
        synchronized(things){things.any{it.type==type&&hypot(it.x-x,it.z-z)<distance}}
    private fun creationWouldDuplicate(type:String,x:Float,z:Float,radius:Float,biome:String?=null):Boolean = when(type){
        "create_tree","plant_tree" -> hasNearbyThing("create_tree",x,z,5f)
        "create_rock" -> hasNearbyThing("create_rock",x,z,5f)
        "create_crystal" -> hasNearbyThing("create_crystal",x,z,5f)
        "build_house" -> hasNearbyThing("build_house",x,z,12f)
        "create_lake" -> isWater(x,z)
        "create_forest" -> synchronized(things){things.count{it.type=="create_tree"&&hypot(it.x-x,it.z-z)<radius*1.35f}>=max(5,(radius/5f).toInt())}
        "build_village" -> synchronized(things){things.count{it.type=="build_house"&&hypot(it.x-x,it.z-z)<radius*1.7f}>=3}
        "create_road" -> hasNearbyThing("create_road",x,z,3f)
        "create_biome" -> synchronized(biomePatches){
            biomePatches.any{patch->patch.biome==biome&&hypot(patch.x-x,patch.z-z)<minOf(patch.radius,radius)*0.8f}
        }
        else -> if(type.startsWith("spawn_"))hasNearbyThing(type,x,z,4f) else false
    }
    fun attackNearby():String {
        val ranged=(inventory["bow"]?:0)>0&&(inventory["arrow"]?:0)>0
        val reach=if(ranged)36f else if((inventory["sword"]?:0)>0)5f else 2.5f
        if(overlordMode&&!manaDefeated){
            val manaDistance=sqrt((manaX-playerX).pow(2)+(manaZ-playerZ).pow(2))
            if(manaDistance<=reach){
                manaHealth=(manaHealth-7f).coerceAtLeast(0f)
                if(manaHealth<=0f){manaDefeated=true;manaMood="defeated";manaGoal="defeated by the Overlord";return "MANA побеждена. Вернуть её можно командой /mana revive"}
                return "Удар по MANA: ${((20f-manaHealth)/7f).toInt().coerceIn(1,2)}/3"
            }
        }
        val target=synchronized(things){things.filter{it.type.startsWith("spawn_")}.minByOrNull{sqrt((it.x-playerX).pow(2)+(it.z-playerZ).pow(2))}}?:return "Поблизости нет существ"
        val distance=sqrt((target.x-playerX).pow(2)+(target.z-playerZ).pow(2))
        if(distance>reach)return "Подойди ближе или возьми лук"
        if(ranged&&distance>5f)inventory["arrow"]=(inventory["arrow"]?:0)-1
        if(overlordMode){
            val key=System.identityHashCode(target)
            val hits=(overlordHitCounts[key]?:0)+1
            if(hits<3){overlordHitCounts[key]=hits;return "Удар Повелителя: $hits/3"}
            overlordHitCounts.remove(key)
        }
        synchronized(things){things.remove(target)}
        if(target.type=="spawn_cow"||target.type=="spawn_deer"||target.type=="spawn_chicken"||target.type=="spawn_rabbit")inventory["food"]=(inventory["food"]?:0)+1
        return if(overlordMode)"Существо уничтожено силой Повелителя" else "Атака выполнена"
    }
    fun reviveMana():String {
        manaDefeated=false;manaHealth=20f;manaMood="curious";manaGoal="explore";manaEnergy=manaEnergy.coerceAtLeast(35f)
        return "MANA возвращена в мир"
    }
    fun eatFood():String {
        if(creativeMode){hunger=20f;return "В творческом режиме еда не расходуется"}
        val key=if((inventory["bread"]?:0)>0)"bread" else "food"
        if((inventory[key]?:0)<=0)return "В рюкзаке нет еды"
        inventory[key]=(inventory[key]?:0)-1;hunger=(hunger+if(key=="bread")7f else 5f).coerceAtMost(20f);return "Ты поел"
    }
    fun plantSeeds():String {
        if(!creativeMode&&(inventory["seeds"]?:0)<=0)return "Нет семян"
        if(!creativeMode)inventory["seeds"]=(inventory["seeds"]?:0)-1
        val x=(playerX-sin(playerYaw)*3f).coerceIn(1f,WORLD_SIZE-1f);val z=(playerZ-cos(playerYaw)*3f).coerceIn(1f,WORLD_SIZE-1f)
        synchronized(things){things.add(WorldThing("crop",x,z))}
        return "Семена посажены"
    }
    fun harvestCrop():String {
        val crop=synchronized(things){things.filter{it.type=="crop"}.minByOrNull{sqrt((it.x-playerX).pow(2)+(it.z-playerZ).pow(2))}}
            ?:return "Рядом нет посевов"
        if(sqrt((crop.x-playerX).pow(2)+(crop.z-playerZ).pow(2))>7f)return "Подойди к посевам"
        if(crop.growth<45f)return "Урожай ещё растёт"
        synchronized(things){things.remove(crop)}
        inventory["wheat"]=(inventory["wheat"]?:0)+2;inventory["seeds"]=(inventory["seeds"]?:0)+1
        return "Урожай собран"
    }
    fun smeltOre():String {
        if(!creativeMode&&(inventory["iron_ore"]?:0)<=0)return "Нет железной руды"
        val furnace=synchronized(things){things.any{it.type=="placed_furnace"&&sqrt((it.x-playerX).pow(2)+(it.z-playerZ).pow(2))<7f}}
        if(!creativeMode&&!furnace)return "Сначала размести печь рядом"
        if(!creativeMode)inventory["iron_ore"]=(inventory["iron_ore"]?:0)-1
        inventory["iron_ingot"]=(inventory["iron_ingot"]?:0)+1;return "Железный слиток готов"
    }
    fun sleep():String {
        val bed=synchronized(things){things.any{it.type=="placed_bed"&&sqrt((it.x-playerX).pow(2)+(it.z-playerZ).pow(2))<7f}}
        if(!creativeMode&&!bed)return "Нужно поставить кровать рядом"
        day++;dayTime=.32f;health=(health+4f).coerceAtMost(20f);return "Ты поспал. Наступило утро"
    }
    fun fish():String {
        if(!isWater(playerX,playerZ))return "Нужен берег или вода рядом"
        inventory["food"]=(inventory["food"]?:0)+1;return "Ты поймал рыбу"
    }
    fun breedNearby():String {
        if(!creativeMode&&(inventory["wheat"]?:0)<=0)return "Нужно немного пшеницы"
        val animals=synchronized(things){things.filter{it.type=="spawn_cow"||it.type=="spawn_chicken"||it.type=="spawn_deer"}.filter{sqrt((it.x-playerX).pow(2)+(it.z-playerZ).pow(2))<12f}.take(2)}
        if(animals.size<2)return "Найди рядом двух животных"
        if(!creativeMode)inventory["wheat"]=(inventory["wheat"]?:0)-1
        synchronized(things){things.add(WorldThing(animals.first().type,playerX+2f,playerZ+2f))}
        return "Появилось новое животное"
    }
    fun placeFurniture(id:String):String {
        val cost=when(id){"table"->mapOf("table" to 1);"chair"->mapOf("chair" to 1);"lamp"->mapOf("lamp" to 1);else->return "Нельзя разместить этот предмет"}
        val key=cost.keys.first()
        if(!creativeMode&&(inventory[key]?:0)<=0)return "Сначала создай предмет в крафте"
        if(!creativeMode)inventory[key]=(inventory[key]?:0)-1
        val x=(playerX-sin(playerYaw)*3f).coerceIn(1f,WORLD_SIZE-1f)
        val z=(playerZ-cos(playerYaw)*3f).coerceIn(1f,WORLD_SIZE-1f)
        synchronized(things){things.add(WorldThing("placed_$id",x,z))};return "Размещено: $id"
    }
    private fun gatherAt(x:Float,z:Float):String {
        val nearest=synchronized(things){things.filter{it.type=="resource_tree"||it.type=="resource_rock"||it.type=="resource_iron"||it.type=="resource_wheat"}.minByOrNull{sqrt((it.x-x).pow(2)+(it.z-z).pow(2))}}
            ?:return "Рядом нет ресурсов"
        val d=sqrt((nearest.x-x).pow(2)+(nearest.z-z).pow(2))
        if(d>9f)return "Ресурсы слишком далеко"
        synchronized(things){things.remove(nearest)}
        val item=when(nearest.type){"resource_tree"->"wood";"resource_iron"->"iron_ore";"resource_wheat"->"seeds";else->"stone"}
        inventory[item]=(inventory[item]?:0)+1
        return when(item){"wood"->"Получено дерево";"iron_ore"->"Получена железная руда";"seeds"->"Получены семена";else->"Получен камень"}
    }
    fun gatherNearby():String = gatherAt(playerX,playerZ)
    fun craft(id:String):String {
        val recipes=mapOf(
            "plank" to (mapOf("wood" to 1) to 4),
            "stick" to (mapOf("plank" to 2) to 4),
            "table" to (mapOf("plank" to 4) to 1),
            "chair" to (mapOf("plank" to 3,"stick" to 2) to 1),
            "lamp" to (mapOf("stick" to 1,"stone" to 1) to 1),
            "house" to (mapOf("plank" to 20,"stone" to 10) to 1),
            "egg_cow" to (mapOf("plank" to 2,"stone" to 1) to 1),
            "egg_chicken" to (mapOf("plank" to 1,"stone" to 1) to 1),
            "egg_golem" to (mapOf("stone" to 8,"plank" to 2) to 1),
            "egg_villager" to (mapOf("plank" to 3,"stone" to 1) to 1),
            "egg_cat" to (mapOf("plank" to 2,"wheat" to 1) to 1),
            "egg_dog" to (mapOf("plank" to 2,"stone" to 1) to 1),
            "egg_horse" to (mapOf("plank" to 4,"wheat" to 2) to 1),
            "egg_wolf" to (mapOf("plank" to 2,"stone" to 2) to 1),
            "sword" to (mapOf("plank" to 2,"stick" to 1,"stone" to 2) to 1),
            "pickaxe" to (mapOf("plank" to 3,"stick" to 2,"stone" to 3) to 1),
            "axe" to (mapOf("plank" to 3,"stick" to 2,"stone" to 2) to 1),
            "bow" to (mapOf("stick" to 3,"wheat" to 2) to 1),
            "arrow" to (mapOf("stick" to 1,"stone" to 1) to 4),
            "torch" to (mapOf("stick" to 1,"plank" to 1) to 4),
            "furnace" to (mapOf("stone" to 8) to 1),
            "bed" to (mapOf("plank" to 8,"wheat" to 3) to 1),
            "chest" to (mapOf("plank" to 8) to 1),
            "door" to (mapOf("plank" to 6) to 1),
            "fence" to (mapOf("plank" to 4,"stick" to 2) to 4),
            "boat" to (mapOf("plank" to 5) to 1),
            "bucket" to (mapOf("iron_ingot" to 3) to 1),
            "armor" to (mapOf("iron_ingot" to 12) to 1),
            "bread" to (mapOf("wheat" to 3) to 1)
        )
        val recipe=recipes[id]?:return "Неизвестный рецепт"
        if(!creativeMode&&recipe.first.any{(k,v)->(inventory[k]?:0)<v})return "Не хватает ресурсов"
        if(!creativeMode)recipe.first.forEach{(k,v)->inventory[k]=(inventory[k]?:0)-v}
        inventory[id]=(inventory[id]?:0)+recipe.second
        return "Создано: " + id + " ×" + recipe.second
    }
    /** World actions update mood and action history, but only setManaGoal may replace the durable long-term intention. */
    fun applyAction(type:String,command:JSONObject?=null):Boolean {
        val defaultX=manaX-sin(manaYaw)*7f
        val defaultZ=manaZ-cos(manaYaw)*7f
        val x=command?.optDouble("x",defaultX.toDouble())?.toFloat()?.takeIf{it.isFinite()}?.coerceIn(1f,WORLD_SIZE-1f)?:defaultX.coerceIn(1f,WORLD_SIZE-1f)
        val z=command?.optDouble("z",defaultZ.toDouble())?.toFloat()?.takeIf{it.isFinite()}?.coerceIn(1f,WORLD_SIZE-1f)?:defaultZ.coerceIn(1f,WORLD_SIZE-1f)
        val radius=(command?.optDouble("radius",12.0)?:12.0).toFloat().coerceIn(2f,80f)
        val count=(command?.optInt("count",14)?:14).coerceIn(1,40)
        val heightDelta=(command?.optDouble("height",58.0)?:58.0).toFloat().coerceIn(-20f,80f)
        val biomeName=if(type=="create_biome")command?.optString("biome","crystal_grove")?.lowercase()?.takeIf{it in setOf("crystal_grove","volcanic","mushroom_forest","bioluminescent","autumn_forest","swamp","lavender_fields","canyon","coral_coast","glass_desert","frozen_lake","starfall","circus")}else null
        val actionEnergyCost=when(type){
            "create_biome"->10f
            "create_forest"->8f+count*.35f
            "build_village"->12f+count.coerceAtMost(12)*1.2f
            "create_lake"->14f+radius*.15f
            "raise_land","lower_land","make_mountain"->10f+radius*.2f
            "flatten_area"->8f+radius*.1f
            "create_river"->15f+count*.5f
            "create_road"->6f+count*.25f
            "change_weather"->4f
            "set_time"->2f
            "create_tree","plant_tree","create_rock","create_crystal","build_house"->3f
            "spawn_deer","spawn_rabbit","spawn_villager","spawn_cow","spawn_chicken","spawn_golem","spawn_cat","spawn_dog","spawn_wolf","spawn_bear","spawn_horse","spawn_zombie","spawn_skeleton","spawn_spider","spawn_creeper"->4f
            "explore"->7f
            "gather"->5f
            "follow_player"->2f
            else->0f
        }
        if((type=="create_biome"&&biomeName==null)||manaEnergy<actionEnergyCost)return false
        if(creationWouldDuplicate(type,x,z,radius,biomeName))return false
        val worldBuildingActions=setOf("create_tree","plant_tree","create_rock","create_crystal","build_house",
            "spawn_deer","spawn_rabbit","spawn_villager","spawn_cow","spawn_chicken","spawn_golem",
            "spawn_cat","spawn_dog","spawn_wolf","spawn_bear","spawn_horse","create_forest","build_village",
            "create_lake","raise_land","lower_land","make_mountain","flatten_area","create_river",
            "create_road","create_biome")
        if(type in worldBuildingActions&&!worldCreated){worldCreated=true;terrainRevision++}
        when(type) {
            "create_biome" -> {
                val biome=biomeName?:return false
                synchronized(biomePatches){biomePatches.add(WorldBiomePatch(biome,x,z,radius));if(biomePatches.size>128)biomePatches.removeAt(0)}
                manaEnergy=(manaEnergy-10f).coerceAtLeast(0f);manaMood="inspired"
            }
            "follow_player" -> {manaX=playerX-sin(playerYaw)*2.2f;manaZ=playerZ-cos(playerYaw)*2.2f;manaYaw=atan2(playerX-manaX,playerZ-manaZ);manaEnergy=(manaEnergy-2f).coerceAtLeast(0f);manaMood="happy"}
            "explore" -> {val angle=dayTime*6.28318f+manaX*.007f;manaYaw=atan2(cos(angle),sin(angle));manaX=(manaX+cos(angle)*16f).coerceIn(1f,WORLD_SIZE-1f);manaZ=(manaZ+sin(angle)*16f).coerceIn(1f,WORLD_SIZE-1f);manaEnergy=(manaEnergy-7f).coerceAtLeast(0f);manaMood="curious"}
            "rest" -> {manaEnergy=(manaEnergy+28f).coerceAtMost(100f);manaMood="relaxed"}
            "gather" -> {
                if(!worldCreated)return false
                // MANA must be able to discover resources around her own location,
                // even when the player camera has never visited those chunks.
                ensureChunkResources((manaX/CHUNK_SIZE).toInt(),(manaZ/CHUNK_SIZE).toInt())
                val nearest=synchronized(things){things.filter{it.type=="resource_tree"||it.type=="resource_rock"||it.type=="resource_iron"||it.type=="resource_wheat"}.minByOrNull{sqrt((it.x-manaX).pow(2)+(it.z-manaZ).pow(2))}}
                    ?:return false
                val dx=nearest.x-manaX;val dz=nearest.z-manaZ
                val distance=sqrt(dx*dx+dz*dz)
                if(distance>9f){
                    manaYaw=atan2(dx,dz)
                    manaX=(manaX+dx/distance*minOf(12f,distance)).coerceIn(1f,WORLD_SIZE-1f)
                    manaZ=(manaZ+dz/distance*minOf(12f,distance)).coerceIn(1f,WORLD_SIZE-1f)
                    manaMood="curious"
                }else{
                    if(!gatherAt(manaX,manaZ).startsWith("Получ"))return false
                    manaMood="satisfied"
                }
                manaEnergy=(manaEnergy-5f).coerceAtLeast(0f)
            }
            "create_forest" -> {synchronized(things){repeat(count){i->val a=i*2.399f;val r=radius*sqrt((i+.5f)/count);things.add(WorldThing("create_tree",x+cos(a)*r,z+sin(a)*r))}};manaEnergy=(manaEnergy-(8f+count*.35f)).coerceAtLeast(0f);manaMood="inspired"}
            "build_village" -> {val homes=count.coerceAtMost(12);synchronized(things){repeat(homes){i->val a=i*2.399f;val r=radius;val hx=(x+cos(a)*r).coerceIn(1f,WORLD_SIZE-1f);val hz=(z+sin(a)*r).coerceIn(1f,WORLD_SIZE-1f);things.add(WorldThing("build_house",hx,hz));things.add(WorldThing("spawn_villager",hx+3f,hz+3f))}};manaEnergy=(manaEnergy-(12f+homes*1.2f)).coerceAtLeast(0f);manaMood="proud"}
            "create_lake" -> {synchronized(terrainEdits){terrainEdits.add(TerrainEdit(x,z,radius,-4f));terrainRevision++;refreshTerrainCache()};synchronized(things){things.add(WorldThing("create_lake",x,z,radius))};manaEnergy=(manaEnergy-(14f+radius*.15f)).coerceAtLeast(0f);manaMood="inspired"}
            "raise_land" -> {synchronized(terrainEdits){terrainEdits.add(TerrainEdit(x,z,radius,heightDelta.coerceAtLeast(1f)));terrainRevision++;refreshTerrainCache()};manaEnergy=(manaEnergy-(10f+radius*.2f)).coerceAtLeast(0f);manaMood="focused"}
            "lower_land" -> {synchronized(terrainEdits){terrainEdits.add(TerrainEdit(x,z,radius,-abs(heightDelta).coerceAtLeast(1f)));terrainRevision++;refreshTerrainCache()};manaEnergy=(manaEnergy-(10f+radius*.2f)).coerceAtLeast(0f);manaMood="focused"}
            "make_mountain" -> {synchronized(terrainEdits){terrainEdits.add(TerrainEdit(x,z,radius,heightDelta.coerceAtLeast(8f)));terrainRevision++;refreshTerrainCache()};manaEnergy=(manaEnergy-(10f+radius*.2f)).coerceAtLeast(0f);manaMood="inspired"}
            "flatten_area" -> {val delta=8f-height(x,z);synchronized(terrainEdits){terrainEdits.add(TerrainEdit(x,z,radius,delta));terrainRevision++;refreshTerrainCache()};manaEnergy=(manaEnergy-(8f+radius*.1f)).coerceAtLeast(0f);manaMood="focused"}
            "create_river" -> {repeat(count){i->val distance=i*radius/count*1.7f;val rx=(x+cos(manaYaw)*distance).coerceIn(1f,WORLD_SIZE-1f);val rz=(z+sin(manaYaw)*distance).coerceIn(1f,WORLD_SIZE-1f);synchronized(terrainEdits){terrainEdits.add(TerrainEdit(rx,rz,(radius/count*1.3f).coerceAtLeast(3f),-3f))};synchronized(things){things.add(WorldThing("create_lake",rx,rz,(radius/count*1.3f).coerceAtLeast(3f)))}};terrainRevision++;refreshTerrainCache();manaEnergy=(manaEnergy-(15f+count*.5f)).coerceAtLeast(0f);manaMood="inspired"}
            "create_road" -> {synchronized(things){repeat(count){i->val distance=i*2.5f;things.add(WorldThing("create_road",x+cos(manaYaw)*distance,z+sin(manaYaw)*distance,radius.coerceAtMost(4f)))}};manaEnergy=(manaEnergy-(6f+count*.25f)).coerceAtLeast(0f);manaMood="focused"}
            "change_weather" -> {weather=when(weather){"clear"->"rain";"rain"->"snow";else->"clear"};manaEnergy=(manaEnergy-4f).coerceAtLeast(0f);manaMood="playful"}
            "set_time" -> {dayTime=if(dayTime>.5f).25f else .75f;manaEnergy=(manaEnergy-2f).coerceAtLeast(0f)}
            "create_tree","plant_tree","create_rock","create_crystal","build_house","spawn_deer","spawn_rabbit","spawn_villager","spawn_cow","spawn_chicken","spawn_golem","spawn_cat","spawn_dog","spawn_wolf","spawn_bear","spawn_horse","spawn_zombie","spawn_skeleton","spawn_spider","spawn_creeper" -> {synchronized(things){things.add(WorldThing(if(type=="plant_tree")"create_tree" else type,x,z))};manaEnergy=(manaEnergy-(if(type.startsWith("spawn_"))4f else 3f)).coerceAtLeast(0f);manaMood="inspired"}
            else -> return false
        }
        manaLastAction=type
        manaLastActionDay=day
        return true
    }
    /** Destructive edits are bounded and reversible; the spawn platform is protected. */
    fun clearAreaWithCheckpoint(x:Float,z:Float,radius:Float):Boolean = synchronized(this) {
        val removedThings=synchronized(things){things.filter{it.type!="spawn_platform"&&hypot(it.x-x,it.z-z)<=radius}.map{it.copy()}}
        val removedEdits=synchronized(terrainEdits){terrainEdits.filter{hypot(it.x-x,it.z-z)<=radius}.toList()}
        val removedBiomes=synchronized(biomePatches){biomePatches.filter{hypot(it.x-x,it.z-z)<=radius}.toList()}
        if(removedThings.isEmpty()&&removedEdits.isEmpty()&&removedBiomes.isEmpty())return@synchronized false
        if(removedThings.size+removedEdits.size+removedBiomes.size>500)return@synchronized false
        val cost=4f+removedThings.size*.08f+removedEdits.size*.12f+removedBiomes.size*.2f
        if(manaEnergy<cost)return@synchronized false
        lastEditCheckpoint=WorldEditCheckpoint("clear_area",removedThings,removedEdits,removedBiomes)
        synchronized(things){things.removeAll{it.type!="spawn_platform"&&hypot(it.x-x,it.z-z)<=radius}}
        synchronized(terrainEdits){terrainEdits.removeAll{hypot(it.x-x,it.z-z)<=radius}}
        synchronized(biomePatches){biomePatches.removeAll{hypot(it.x-x,it.z-z)<=radius}}
        if(removedEdits.isNotEmpty()){terrainRevision++;refreshTerrainCache()}
        manaEnergy=(manaEnergy-cost).coerceAtLeast(0f)
        true
    }
    fun resetTerrainWithCheckpoint(x:Float,z:Float,radius:Float):Boolean = synchronized(this) {
        val removed=synchronized(terrainEdits){terrainEdits.filter{hypot(it.x-x,it.z-z)<=radius}.toList()}
        if(removed.isEmpty()||removed.size>500)return@synchronized false
        val cost=5f+removed.size*.15f
        if(manaEnergy<cost)return@synchronized false
        lastEditCheckpoint=WorldEditCheckpoint("reset_terrain",emptyList(),removed,emptyList())
        synchronized(terrainEdits){terrainEdits.removeAll{hypot(it.x-x,it.z-z)<=radius}}
        terrainRevision++;refreshTerrainCache()
        manaEnergy=(manaEnergy-cost).coerceAtLeast(0f)
        true
    }
    fun restoreLastEditCheckpoint():Boolean = synchronized(this) {
        val checkpoint=lastEditCheckpoint?:return@synchronized false
        synchronized(things){
            checkpoint.things.forEach{saved->
                val exists=things.any{it.type==saved.type&&it.x==saved.x&&it.z==saved.z&&it.growth==saved.growth}
                if(!exists)things.add(saved.copy())
            }
        }
        synchronized(terrainEdits){
            checkpoint.terrainEdits.forEach{saved->if(!terrainEdits.contains(saved))terrainEdits.add(saved)}
        }
        synchronized(biomePatches){
            checkpoint.biomePatches.forEach{saved->if(!biomePatches.contains(saved))biomePatches.add(saved)}
        }
        if(checkpoint.terrainEdits.isNotEmpty()){terrainRevision++;refreshTerrainCache()}
        lastEditCheckpoint=null
        true
    }
    /** Store a concise, resumable intention for MANA; saved with the world state. */
    fun setManaGoal(goal:String):Boolean {
        val clean=goal.trim().replace(Regex("[\\p{Cntrl}]")," ").replace(Regex("\\s+")," ")
        if(clean.length !in 3..120)return false
        manaGoal=clean
        manaLastAction="поставлена цель: $clean"
        manaLastActionDay=day
        return true
    }
    fun inventorySummary():String = inventory.filterValues{it>0}.entries.joinToString("\n"){ it.key + ": " + it.value }.ifBlank{"Пусто"}
    fun save(context:Context) {
        val root=JSONObject().put("x",playerX).put("z",playerZ).put("yaw",playerYaw).put("playerPitch",playerPitch).put("playerAction",playerAction).put("playerMotionForward",playerMotionForward).put("playerMotionStrafe",playerMotionStrafe).put("observationMode",observationMode).put("manaYaw",manaYaw).put("playerVertical",playerVertical).put("verticalVelocity",verticalVelocity).put("health",health).put("hunger",hunger).put("stamina",stamina).put("creativeMode",creativeMode).put("godMode",godMode).put("overlordMode",overlordMode).put("manaHealth",manaHealth).put("manaDefeated",manaDefeated).put("keepInventory",keepInventory).put("difficulty",difficulty).put("spawnX",spawnX).put("spawnZ",spawnZ).put("flying",flying).put("inBoat",inBoat).put("weather",weather).put("manaX",manaX).put("manaZ",manaZ).put("manaMood",manaMood).put("manaGoal",manaGoal).put("manaAffinity",manaAffinity).put("manaEnergy",manaEnergy).put("manaSilence",manaSilence).put("manaCuriosity",manaCuriosity).put("manaTrust",manaTrust).put("manaBond",manaBond).put("manaLastAction",manaLastAction).put("manaLastActionDay",manaLastActionDay).put("manaLastPlayerMessage",manaLastPlayerMessage).put("time",dayTime).put("day",day).put("worldCreated",worldCreated)
        val items=JSONObject();inventory.forEach{(k,v)->items.put(k,v)};root.put("inventory",items)
        val edits=JSONArray();synchronized(terrainEdits){terrainEdits.forEach{e->edits.put(JSONObject().put("x",e.x).put("z",e.z).put("radius",e.radius).put("delta",e.delta))}};root.put("terrainEdits",edits);val actionHistory=JSONArray();synchronized(manaActionHistory){manaActionHistory.forEach{actionHistory.put(it)}};root.put("manaActionHistory",actionHistory)
        val biomeJson=JSONArray();synchronized(biomePatches){biomePatches.forEach{b->biomeJson.put(JSONObject().put("biome",b.biome).put("x",b.x).put("z",b.z).put("radius",b.radius))}};root.put("biomePatches",biomeJson)
        val objects=JSONArray()
        synchronized(things){things.forEach{t->objects.put(JSONObject().put("type",t.type).put("x",t.x).put("z",t.z).put("growth",t.growth))}}
        root.put("things",objects)
        val generated=JSONArray();generatedChunks.forEach{generated.put(it.toString())};root.put("generatedResourceChunks",generated)
        lastEditCheckpoint?.let{checkpoint->
            val cp=JSONObject().put("label",checkpoint.label)
            val cpThings=JSONArray();checkpoint.things.forEach{t->cpThings.put(JSONObject().put("type",t.type).put("x",t.x).put("z",t.z).put("growth",t.growth))}
            val cpEdits=JSONArray();checkpoint.terrainEdits.forEach{e->cpEdits.put(JSONObject().put("x",e.x).put("z",e.z).put("radius",e.radius).put("delta",e.delta))}
            val cpBiomes=JSONArray();checkpoint.biomePatches.forEach{b->cpBiomes.put(JSONObject().put("biome",b.biome).put("x",b.x).put("z",b.z).put("radius",b.radius))}
            root.put("editCheckpoint",cp.put("things",cpThings).put("terrainEdits",cpEdits).put("biomePatches",cpBiomes))
        }
        val points=JSONArray();waypoints.forEach{points.put(JSONObject().put("name",it.name).put("x",it.x).put("y",it.y).put("z",it.z))};root.put("waypoints",points)
        val prefs=context.getSharedPreferences("mana_world_save",Context.MODE_PRIVATE)
        val serialized=root.toString()
        // World saves can exceed SharedPreferences' practical size. Use atomic files,
        // keep the last valid save as backup, and retain legacy preferences for migration.
        runCatching {
            val directory=java.io.File(context.filesDir,"mana-world").apply{if(!exists())mkdirs()}
            val primary=java.io.File(directory,"world.json")
            val backup=java.io.File(directory,"world.backup.json")
            val temp=java.io.File(directory,"world.json.tmp")
            val previousIsValid=primary.isFile&&runCatching{JSONObject(primary.readText(Charsets.UTF_8))}.isSuccess
            if(previousIsValid){
                java.nio.file.Files.copy(primary.toPath(),backup.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }else if(!backup.isFile){
                // First migration: preserve a valid legacy SharedPreferences save as backup.
                val legacy=prefs.getString("world",null)
                if(legacy!=null&&runCatching{JSONObject(legacy)}.isSuccess)backup.writeText(legacy,Charsets.UTF_8)
            }
            java.io.FileOutputStream(temp).use{stream->stream.write(serialized.toByteArray(Charsets.UTF_8));stream.fd.sync()}
            try {
                java.nio.file.Files.move(temp.toPath(),primary.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch(_:Exception) {
                if(!temp.renameTo(primary))throw java.io.IOException("Не удалось атомарно сохранить мир")
            }
        }.onFailure { android.util.Log.e("MANA_SAVE","File save failed; preserving legacy save",it) }
        // Keep a compact legacy copy for rollback/migration; the full world lives in files.
        runCatching {
            if(serialized.length<=900_000){
                val old=prefs.getString("world",null)
                val editor=prefs.edit()
                if(old!=null&&runCatching{JSONObject(old)}.isSuccess)editor.putString("world_backup",old)
                editor.putString("world",serialized).apply()
            }
        }
    }
    fun load(context:Context) {
        val prefs=context.getSharedPreferences("mana_world_save",Context.MODE_PRIVATE)
        val directory=java.io.File(context.filesDir,"mana-world")
        val filePrimary=java.io.File(directory,"world.json")
        val fileBackup=java.io.File(directory,"world.backup.json")
        val primary=runCatching{if(filePrimary.isFile)filePrimary.readText(Charsets.UTF_8)else null}.getOrNull()
        val legacyPrimary=prefs.getString("world",null)
        val backup=runCatching{if(fileBackup.isFile)fileBackup.readText(Charsets.UTF_8)else null}.getOrNull()
        val legacyBackup=prefs.getString("world_backup",null)
        fun structurallyValid(candidate:String?):Boolean {
            if(candidate==null)return false
            return runCatching {
                val parsed=JSONObject(candidate)
                fun objectArray(array:JSONArray?,max:Int,numberKeys:Array<String> = emptyArray()):Boolean {
                    if(array==null)return true
                    if(array.length()>max)return false
                    for(i in 0 until array.length()){
                        val item=array.optJSONObject(i)?:return false
                        for(key in numberKeys)if(item.has(key)&&!item.optDouble(key,Double.NaN).isFinite())return false
                    }
                    return true
                }
                fun finiteNumbers(vararg keys:String):Boolean =
                    keys.all{key->!parsed.has(key)||parsed.optDouble(key,Double.NaN).isFinite()}
                val inventoryObject=parsed.optJSONObject("inventory")
                val checkpoint=parsed.optJSONObject("editCheckpoint")
                val checkpointArraysValid=checkpoint==null ||
                    (objectArray(checkpoint.optJSONArray("things"),500,arrayOf("x","z","growth")) &&
                     objectArray(checkpoint.optJSONArray("terrainEdits"),500,arrayOf("x","z","radius","delta")) &&
                     objectArray(checkpoint.optJSONArray("biomePatches"),500,arrayOf("x","z","radius")))
                (inventoryObject!=null||!parsed.has("inventory")) &&
                    (checkpoint!=null||!parsed.has("editCheckpoint")) &&
                    objectArray(parsed.optJSONArray("things"),250000,arrayOf("x","z","growth")) &&
                    (parsed.optJSONArray("generatedResourceChunks")?.length() ?: 0)<=100000 &&
                    objectArray(parsed.optJSONArray("terrainEdits"),10000,arrayOf("x","z","radius","delta")) &&
                    objectArray(parsed.optJSONArray("biomePatches"),10000,arrayOf("x","z","radius")) &&
                    objectArray(parsed.optJSONArray("waypoints"),2000,arrayOf("x","y","z")) &&
                    finiteNumbers("x","z","yaw","playerPitch","manaX","manaZ","spawnX","spawnZ",
                        "playerVertical","verticalVelocity","health","hunger","stamina","manaHealth",
                        "manaEnergy","manaAffinity","manaSilence","manaCuriosity","manaTrust","manaBond",
                        "time") && checkpointArraysValid
            }.getOrDefault(false)
        }
        // Validate every candidate independently: a corrupt new-format file must
        // never hide a still-valid legacy SharedPreferences save.
        val raw=listOf(primary,legacyPrimary,backup,legacyBackup).firstOrNull{structurallyValid(it)}
            ?:return
        runCatching {
            val root=JSONObject(raw)
            // Loading the same save twice must replace the in-memory world, never duplicate it.
            synchronized(things){things.clear()}
            synchronized(terrainEdits){terrainEdits.clear()}
            synchronized(waypoints){waypoints.clear()}
            biomePatches.clear()
            generatedChunks.clear()
            root.optJSONArray("generatedResourceChunks")?.let{saved->for(i in 0 until saved.length()){val raw=saved.optString(i,"");raw.toLongOrNull()?.let{generatedChunks.add(it)}}}
            lastEditCheckpoint=null
            playerX=root.optDouble("x",95_000.0).toFloat();playerZ=root.optDouble("z",95_000.0).toFloat()
            playerYaw=root.optDouble("yaw",0.0).toFloat();playerPitch=root.optDouble("playerPitch",0.0).toFloat().coerceIn(-1.3f,1.3f);playerAction=root.optString("playerAction","idle");playerMotionForward=root.optDouble("playerMotionForward",0.0).toFloat().coerceIn(-1f,1f);playerMotionStrafe=root.optDouble("playerMotionStrafe",0.0).toFloat().coerceIn(-1f,1f);observationMode=root.optBoolean("observationMode",false);manaYaw=root.optDouble("manaYaw",0.0).toFloat();playerVertical=root.optDouble("playerVertical",0.0).toFloat();verticalVelocity=root.optDouble("verticalVelocity",0.0).toFloat();health=root.optDouble("health",20.0).toFloat();hunger=root.optDouble("hunger",20.0).toFloat();stamina=root.optDouble("stamina",20.0).toFloat();creativeMode=root.optBoolean("creativeMode",false);godMode=root.optBoolean("godMode",false);overlordMode=root.optBoolean("overlordMode",false);manaHealth=root.optDouble("manaHealth",20.0).toFloat().coerceIn(0f,20f);manaDefeated=root.optBoolean("manaDefeated",false);keepInventory=root.optBoolean("keepInventory",false);difficulty=root.optString("difficulty","normal");spawnX=root.optDouble("spawnX",95_000.0).toFloat();spawnZ=root.optDouble("spawnZ",95_000.0).toFloat();flying=root.optBoolean("flying",false);inBoat=root.optBoolean("inBoat",false);weather=root.optString("weather","clear");manaX=root.optDouble("manaX",playerX-sin(playerYaw)*4.0).toFloat();manaZ=root.optDouble("manaZ",playerZ-cos(playerYaw)*4.0).toFloat();manaMood=root.optString("manaMood","curious");manaGoal=root.optString("manaGoal","explore");manaAffinity=root.optDouble("manaAffinity",50.0).toFloat();manaEnergy=root.optDouble("manaEnergy",85.0).toFloat();manaSilence=root.optDouble("manaSilence",0.0).toFloat();manaCuriosity=root.optDouble("manaCuriosity",72.0).toFloat();manaTrust=root.optDouble("manaTrust",55.0).toFloat();manaBond=root.optDouble("manaBond",50.0).toFloat();manaLastAction=root.optString("manaLastAction","познакомиться с миром");manaLastActionDay=root.optInt("manaLastActionDay",1);manaLastPlayerMessage=root.optString("manaLastPlayerMessage","");synchronized(manaActionHistory){manaActionHistory.clear();val history=root.optJSONArray("manaActionHistory");if(history!=null)for(i in 0 until history.length())manaActionHistory.add(history.optString(i))};dayTime=root.optDouble("time",.4).toFloat();day=root.optInt("day",1);worldCreated=root.optBoolean("worldCreated",true)
            val items=root.optJSONObject("inventory");if(items!=null)inventory.keys.forEach{k->inventory[k]=items.optInt(k,0)}
            biomePatches.clear();val savedBiomes=root.optJSONArray("biomePatches");if(savedBiomes!=null)for(i in 0 until savedBiomes.length()){val b=savedBiomes.optJSONObject(i)?:continue;val name=b.optString("biome");if(name in setOf("crystal_grove","volcanic","mushroom_forest","bioluminescent","autumn_forest","swamp","lavender_fields","canyon","coral_coast","glass_desert","frozen_lake","starfall","circus")){biomePatches.add(WorldBiomePatch(name,b.optDouble("x",0.0).toFloat(),b.optDouble("z",0.0).toFloat(),b.optDouble("radius",20.0).toFloat().coerceIn(2f,80f)))}}
            val edits=root.optJSONArray("terrainEdits");if(edits!=null)for(i in 0 until edits.length()){val e=edits.getJSONObject(i);terrainEdits.add(TerrainEdit(e.optDouble("x",0.0).toFloat(),e.optDouble("z",0.0).toFloat(),e.optDouble("radius",10.0).toFloat(),e.optDouble("delta",0.0).toFloat()))};terrainRevision=terrainEdits.size;refreshTerrainCache()
            val points=root.optJSONArray("waypoints");if(points!=null)for(i in 0 until points.length()){val p=points.getJSONObject(i);waypoints.add(WorldWaypoint(p.optString("name","Точка ${i+1}"),p.optDouble("x",0.0).toFloat(),p.optDouble("y",0.0).toFloat(),p.optDouble("z",0.0).toFloat()))}
            lastEditCheckpoint=null
            root.optJSONObject("editCheckpoint")?.let{cp->
                val cpThings=mutableListOf<WorldThing>();val savedThings=cp.optJSONArray("things")
                if(savedThings!=null&&savedThings.length()<=500)for(i in 0 until savedThings.length()){val t=savedThings.optJSONObject(i)?:continue;cpThings.add(WorldThing(t.optString("type"),t.optDouble("x",0.0).toFloat(),t.optDouble("z",0.0).toFloat(),t.optDouble("growth",0.0).toFloat()))}
                val cpEdits=mutableListOf<TerrainEdit>();val savedEdits=cp.optJSONArray("terrainEdits")
                if(savedEdits!=null&&savedEdits.length()<=500)for(i in 0 until savedEdits.length()){val e=savedEdits.optJSONObject(i)?:continue;cpEdits.add(TerrainEdit(e.optDouble("x",0.0).toFloat(),e.optDouble("z",0.0).toFloat(),e.optDouble("radius",10.0).toFloat(),e.optDouble("delta",0.0).toFloat()))}
                val cpBiomes=mutableListOf<WorldBiomePatch>();val savedBiomes=cp.optJSONArray("biomePatches")
                if(savedBiomes!=null&&savedBiomes.length()<=500)for(i in 0 until savedBiomes.length()){val b=savedBiomes.optJSONObject(i)?:continue;val name=b.optString("biome");if(name in setOf("crystal_grove","volcanic","mushroom_forest","bioluminescent","autumn_forest","swamp","lavender_fields","canyon","coral_coast","glass_desert","frozen_lake","starfall","circus"))cpBiomes.add(WorldBiomePatch(name,b.optDouble("x",0.0).toFloat(),b.optDouble("z",0.0).toFloat(),b.optDouble("radius",20.0).toFloat().coerceIn(2f,80f)))}
                if(cpThings.size+cpEdits.size+cpBiomes.size<=500&&(cpThings.isNotEmpty()||cpEdits.isNotEmpty()||cpBiomes.isNotEmpty()))lastEditCheckpoint=WorldEditCheckpoint(cp.optString("label","world_edit"),cpThings,cpEdits,cpBiomes)
            }
            val objects=root.optJSONArray("things")
            if(objects!=null)for(i in 0 until objects.length()){
                val o=objects.getJSONObject(i);val type=o.optString("type")
                val x=o.optDouble("x",0.0).toFloat();val z=o.optDouble("z",0.0).toFloat()
                things.add(WorldThing(type,x,z,o.optDouble("growth",0.0).toFloat()))
                if(type=="resource_tree"||type=="resource_rock"||type=="resource_iron"||type=="resource_wheat"){
                    val cx=(x/CHUNK_SIZE).toInt();val cz=(z/CHUNK_SIZE).toInt()
                    generatedChunks.add((cx.toLong() shl 32) or (cz.toLong() and 0xffffffffL))
                }
            }
        }
    }
    fun visibleThings():List<WorldThing> = synchronized(things){things.toList()}
    fun renderThingCount():Int = synchronized(things){things.size} + remoteWorldThings.values.sumOf { it.size }
    fun renderThings():List<WorldThing>{
        val local=visibleThings()
        val keys=local.map{"${it.type}:${it.x.toInt()}:${it.z.toInt()}"}.toHashSet()
        val remote=remoteWorldThings.values.flatten().filterNot{"${it.type}:${it.x.toInt()}:${it.z.toInt()}" in keys}
        return local+remote
    }
    fun terrainEditsNear(x:Float,z:Float,radius:Float):List<TerrainEdit> = synchronized(terrainEdits){terrainEdits.filter{sqrt((it.x-x).pow(2)+(it.z-z).pow(2))<radius}}
    fun retainResourceChunks(active:Set<Long>){
        // Resource depletion is persistent world state, not a render-cache detail.
        // Keep generated chunk keys and remaining resources when the camera moves away;
        // otherwise revisiting a chunk silently respawns harvested resources.
    }
    fun refreshTerrainCache(){cachedTerrainEdits=(synchronized(terrainEdits){terrainEdits.toList()}+remoteTerrainEdits.values.flatten()).distinct()}
    fun snapshot(): String {
        val entitySnapshot=renderThings()
        val peerSummary=remotePlayers.values.joinToString("; "){it.id}
        val nearby=entitySnapshot.map{t->
            val playerDistance=sqrt((t.x-playerX).pow(2)+(t.z-playerZ).pow(2))
            val manaDistance=sqrt((t.x-manaX).pow(2)+(t.z-manaZ).pow(2))
            Triple(t,minOf(playerDistance,manaDistance),t.type)
        }.filter{it.second<180f}.sortedBy{it.second}.take(18)
            .joinToString("; "){it.third+" на "+it.second.toInt()+"м"}
        val recentManaActions=synchronized(manaActionHistory){manaActionHistory.takeLast(6).joinToString(", ").ifBlank{"пока нет"}}
        val gazeX=-sin(playerYaw)*cos(playerPitch)
        val gazeY=sin(playerPitch)
        val gazeZ=-cos(playerYaw)*cos(playerPitch)
        val gazeTarget=entitySnapshot.mapNotNull{thing->
            val dx=thing.x-playerX;val dz=thing.z-playerZ
            val distance=hypot(dx,dz)
            if(distance<.5f||distance>45f)null else {
                val alignment=(dx/distance)*gazeX+(dz/distance)*gazeZ
                if(alignment>.82f)thing.type to distance else null
            }
        }.minByOrNull{it.second}?.first ?: "не выделена"
        val playerPose=when{playerCrouching->"присел";!grounded->"в воздухе";inBoat->"в лодке";else->"стоит"}
        val playerBiome=biomeAt(playerX,playerZ)
        val manaBiome=biomeAt(manaX,manaZ)
        val authoredBiomes=synchronized(biomePatches){biomePatches.takeLast(8).joinToString(", "){"${it.biome} (${it.x.toInt()},${it.z.toInt()}, радиус ${it.radius.toInt()}м)"}.ifBlank{"нет"}}
        return "Мир 190×190 км, чанки 64м, состояние: "+(if(worldCreated)"созданный мир" else "пустота")+". Текущий биом игрока %s; текущий биом MANA %s. ИГРОК КАК ПЕРСОНАЖ: позиция %.1f, %.1f, высота %.1f; поворот корпуса yaw %.2f; направление взгляда (%.2f, %.2f, %.2f); поза %s; действие %s; вектор движения вперёд/вбок (%.1f, %.1f); внимание направлено на: %s; скорость/режим бега %s; приседание %s. MANA %.1f, %.1f; настроение %s; цель %s; связь с игроком %.0f/100; доверие %.0f/100; близость %.0f/100; любознательность %.0f/100; энергия %.0f/100; прошлый шаг %s (день %d); последние действия MANA (OK/FAILED): %s; авторские биомы: %s; последнее сообщение игрока: %s; погода %s; день %d, время %.2f; здоровье %.0f/20; сытость %.0f/20; выносливость %.0f/20; творческий режим %s; игроков рядом %d [%s]; объектов %d; рядом: %s; инвентарь: %s".format(playerBiome,manaBiome,playerX,playerZ,height(playerX,playerZ),playerYaw,gazeX,gazeY,gazeZ,playerPose,playerAction,playerMotionForward,playerMotionStrafe,gazeTarget,sprinting,playerCrouching,manaX,manaZ,manaMood,manaGoal,manaAffinity,manaTrust,manaBond,manaCuriosity,manaEnergy,manaLastAction,manaLastActionDay,recentManaActions,authoredBiomes,manaLastPlayerMessage,weather,day,dayTime,health,hunger,stamina,creativeMode,remotePlayers.size,peerSummary,entitySnapshot.size,nearby,inventorySummary())
    }
}
