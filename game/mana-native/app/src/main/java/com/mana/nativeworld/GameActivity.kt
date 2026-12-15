package com.mana.nativeworld

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import android.speech.tts.TextToSpeech
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.util.zip.ZipFile
import android.speech.tts.UtteranceProgressListener
import kotlin.math.*
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import android.opengl.GLSurfaceView
import com.google.ai.edge.litertlm.*
import com.mana.brain.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import com.mana.nativeworld.memory.ManaEncryptedMemoryStore
import com.mana.nativeworld.memory.ManaMemoryRecord
import com.mana.nativeworld.memory.ManaMemoryRepository
import java.util.UUID
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.BufferedInputStream
import java.util.zip.ZipInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

class GameActivity : Activity() {
    private lateinit var world: NativeWorld
    private lateinit var gl: GLSurfaceView
    private lateinit var renderer: WorldRenderer
    private lateinit var manaAvatar:ManaFilamentAvatar
    private val worker=Executors.newSingleThreadExecutor()
    private val saveWorker=Executors.newSingleThreadExecutor()
    private val saveQueued=java.util.concurrent.atomic.AtomicBoolean(false)
    private val saveAgain=java.util.concurrent.atomic.AtomicBoolean(false)
    private val handler=Handler(Looper.getMainLooper())
    private var mono: MonoEngine?=null
    private lateinit var lan:LanMultiplayer
    private var autonomyStarted=false
    private val autonomyInFlight=java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastAutonomySpeechAt=0L
    @Volatile private var modelDownloadStarted=false
    private var modelNetworkCallback:ConnectivityManager.NetworkCallback?=null
    private var sprintActive=false
    private var aiStatus="локальный интеллект не загружен"
    private var tts:TextToSpeech?=null
    private val attachmentNotes=java.util.Collections.synchronizedList(mutableListOf<String>())
    private val attachmentImages=java.util.Collections.synchronizedList(mutableListOf<String>())
    private var voiceInput:ManaVoiceInput?=null
    @Volatile private var voiceListening=false
    @Volatile private var voiceModelLoading=false
    @Volatile private var pdfBoxReady=false
    @Volatile private var appInForeground=false
    private lateinit var status: TextView
    private var downX=0f; private var downY=0f
    private var lastX=0f; private var lastY=0f
    private var moving=false
    private var moveForward=0f
    private var moveStrafe=0f
    private var crouchActive=false
    private var lastJumpTapAt=0L
    private val moveTick=object:Runnable{override fun run(){if(moveForward!=0f||moveStrafe!=0f){world.move(moveForward,moveStrafe,.05f);gl.requestRender();handler.postDelayed(this,50L)}}}
    private val avatarUpdater=object:Runnable{
        override fun run(){
            if(!appInForeground)return
            if(::manaAvatar.isInitialized){world.manaModelReady=manaAvatar.isModelReady;updateManaAvatarProjection()}
            handler.postDelayed(this,100L)
        }
    }
    private var statusUpdater:Runnable?=null

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility=(View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        world=NativeWorld()
        world.load(this)
        world.observationMode=false // The game is first-person only; the minimap tracks MANA.
        loadCharacterAppearance()
        world.ensureStarterWorld()
        lan=LanMultiplayer(world)
        tts=TextToSpeech(this){if(it==TextToSpeech.SUCCESS){tts?.setLanguage(java.util.Locale("ru","RU"));tts?.setPitch(.92f);tts?.setSpeechRate(.96f)}}
        gl=GLSurfaceView(this).apply{setEGLContextClientVersion(3);renderer=WorldRenderer(world);setRenderer(renderer);renderMode=GLSurfaceView.RENDERMODE_CONTINUOUSLY}
        val root=FrameLayout(this);root.addView(gl)
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(16,12,16,12);setBackgroundColor(0x99081726.toInt())}
        status=TextView(this).apply{text="MANA WORLD · ПУСТОТА · мир создаёт MANA";setTextColor(0xffeaf4ff.toInt());textSize=13f}
        panel.addView(status)
        val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        val row2=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        fun button(label:String, action:()->Unit){
            val b=Button(this).apply{text=label;textSize=10f;minWidth=0;setPadding(2,0,2,0);setTextColor(0xffeaf4ff.toInt());background=android.graphics.drawable.GradientDrawable().apply{setColor(0xff28134b.toInt());cornerRadius=12f*resources.displayMetrics.density;setStroke((1f*resources.displayMetrics.density).toInt(),0xff54c8f5.toInt())};setOnClickListener{action()}}
            val target=if(row.childCount<4)row else row2
            target.addView(b,LinearLayout.LayoutParams(0,46,1f).apply{setMargins(2,2,2,2)})
        }
        button("MANA"){chat()}
        button("Команды"){commandMenu()}
        button("Инвентарь"){inventoryMenu()}
        button("Создать"){creationMenu()}
        button("Собрать"){Toast.makeText(this,world.gatherNearby(),Toast.LENGTH_SHORT).show()}
        button("Голос"){voiceChat()}
        button("Файлы"){chooseAttachments()}
        button("Метка MANA"){val distance=kotlin.math.hypot((world.manaX-world.playerX).toDouble(),(world.manaZ-world.playerZ).toDouble()).toInt();Toast.makeText(this,if(distance>0)"MANA отмечена на миникарте · $distance м" else "MANA рядом · смотри миникарту",Toast.LENGTH_SHORT).show();mini.invalidate()}
        panel.addView(row)
        panel.addView(row2)
        val pp=FrameLayout.LayoutParams(-1,-2,Gravity.TOP);root.addView(panel,pp)
        val mini=MiniMapView(this,world)
        val mapParams=FrameLayout.LayoutParams((152*resources.displayMetrics.density).toInt(),(152*resources.displayMetrics.density).toInt(),Gravity.CENTER_VERTICAL or Gravity.RIGHT)
        mapParams.setMargins(0,0,(12*resources.displayMetrics.density).toInt(),0);root.addView(mini,mapParams)
        val density=resources.displayMetrics.density
        fun controlButton(label:String):Button = Button(this).apply{
            text=label;textSize=12f;minWidth=0;minHeight=0;setPadding(3,2,3,2);setTextColor(0xffeaf4ff.toInt())
            background=android.graphics.drawable.GradientDrawable().apply{setColor(0xdd102b50.toInt());cornerRadius=14f*density;setStroke((1.5f*density).toInt(),0xff54c8f5.toInt())}
        }
        fun movementButton(label:String,forward:Float,strafe:Float):Button{
            val b=controlButton(label)
            b.setOnTouchListener{_,event->
                when(event.action){
                    MotionEvent.ACTION_DOWN->{moveForward=forward;moveStrafe=strafe;handler.removeCallbacks(moveTick);handler.post(moveTick);true}
                    MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{moveForward=0f;moveStrafe=0f;world.playerMotionForward=0f;world.playerMotionStrafe=0f;world.playerAction=if(world.playerCrouching)"crouching" else "idle";handler.removeCallbacks(moveTick);true}
                    else->true
                }
            }
            return b
        }
        val dpad=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(5,5,5,5);background=android.graphics.drawable.GradientDrawable().apply{setColor(0x99101d35.toInt());cornerRadius=18f*density;setStroke((1.5f*density).toInt(),0xff54c8f5.toInt())}}
        fun dpadRow():LinearLayout=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
        fun addDpadButton(row:LinearLayout,b:View){row.addView(b,LinearLayout.LayoutParams((62*density).toInt(),(54*density).toInt()).apply{setMargins(3,3,3,3)})}
        val topMove=dpadRow();addDpadButton(topMove,movementButton("▲\nВперёд",1f,0f));dpad.addView(topMove)
        val middleMove=dpadRow()
        addDpadButton(middleMove,movementButton("◀\nВлево",0f,1f))
        val crouchButton=controlButton("▼\nПрисесть")
        crouchButton.setOnClickListener{
            if(world.flying||world.creativeMode){
                world.flyDown()
            }else{
                crouchActive=!crouchActive
                world.playerCrouching=crouchActive
                world.playerAction=if(crouchActive)"crouching" else "idle"
            }
            crouchButton.text=when{
                world.flying||world.creativeMode -> "▼\nСпуск"
                crouchActive -> "▼\nВстать"
                else -> "▼\nПрисесть"
            }
            gl.requestRender()
        }
        addDpadButton(middleMove,crouchButton)
        addDpadButton(middleMove,movementButton("▶\nВправо",0f,-1f));dpad.addView(middleMove)
        val bottomMove=dpadRow();addDpadButton(bottomMove,movementButton("▼\nНазад",-1f,0f));dpad.addView(bottomMove)
        val dpadParams=FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.LEFT)
        dpadParams.setMargins((12*density).toInt(),0,0,(16*density).toInt());root.addView(dpad,dpadParams)

        val rightControls=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(5,5,5,5);background=android.graphics.drawable.GradientDrawable().apply{setColor(0x99101d35.toInt());cornerRadius=18f*density;setStroke((1.5f*density).toInt(),0xff54c8f5.toInt())}}
        val jumpButton=controlButton("⬆\nПрыжок")
        jumpButton.textSize=14f
        jumpButton.setOnTouchListener{_,event->
            if(event.action==MotionEvent.ACTION_UP){
                val now=SystemClock.elapsedRealtime()
                if(now-lastJumpTapAt in 1..350){
                    val enabled=world.toggleFlight()
                    crouchButton.text=if(enabled||world.creativeMode)"▼\nСпуск" else if(crouchActive)"▼\nВстать" else "▼\nПрисесть"
                    Toast.makeText(this,if(enabled)"Полёт включён" else "Полёт выключен",Toast.LENGTH_SHORT).show()
                    lastJumpTapAt=0L
                }else{
                    world.jump();lastJumpTapAt=now
                }
                gl.requestRender();true
            }else event.action==MotionEvent.ACTION_DOWN || event.action==MotionEvent.ACTION_CANCEL
        }
        rightControls.addView(jumpButton,LinearLayout.LayoutParams((112*density).toInt(),(66*density).toInt()).apply{setMargins(3,3,3,6)})
        val rightParams=FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.RIGHT)
        rightParams.setMargins(0,0,(12*density).toInt(),(16*density).toInt());root.addView(rightControls,rightParams)

        val utilityRow=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;setPadding(3,2,3,2);background=android.graphics.drawable.GradientDrawable().apply{setColor(0x99101d35.toInt());cornerRadius=14f*density}}
        fun utility(label:String,action:()->Unit){val b=controlButton(label);b.textSize=10f;b.setOnClickListener{action()};utilityRow.addView(b,LinearLayout.LayoutParams(0,(40*density).toInt(),1f).apply{setMargins(2,1,2,1)})}
        utility("Бег"){sprintActive=!sprintActive;world.setSprint(sprintActive)}
        utility("Удар"){Toast.makeText(this,world.attackNearby(),Toast.LENGTH_SHORT).show()}
        utility("Рюкзак"){inventoryMenu()}
        utility("MANA"){chat()}
        val quickSlots=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER;setPadding(4,4,4,4)
            background=android.graphics.drawable.GradientDrawable().apply{setColor(0x99101d35.toInt());cornerRadius=14f*density}
        }
        val quickButtons=mutableListOf<Button>()
        // Nine familiar Minecraft-style hotbar slots; slot 4 remains planks for old saves.
        val quickItems=listOf(
            0 to ("Ящик" to "chest"),1 to ("Дверь" to "door"),2 to ("Забор" to "fence"),
            3 to ("Печь" to "furnace"),4 to ("Доски" to "plank"),5 to ("Камень" to "stone"),
            6 to ("Факел" to "torch"),7 to ("Кровать" to "bed"),8 to ("Дом" to "house")
        )
        fun refreshQuickSlots(){
            quickItems.forEachIndexed{index,entry->
                val (slot,item)=entry
                val (label,key)=item
                val button=quickButtons[index]
                val count=if(world.creativeMode)"∞" else (world.inventory[key]?:0).toString()
                button.text="$label\n$count"
                button.background=android.graphics.drawable.GradientDrawable().apply{
                    setColor(if(world.selectedSlot==slot)0xff1765a8.toInt() else 0xdd102b50.toInt())
                    cornerRadius=8f*density
                    setStroke(((if(world.selectedSlot==slot)2f else 1f)*density).toInt(),if(world.selectedSlot==slot)0xff54c8f5.toInt() else 0xff54718c.toInt())
                }
            }
        }
        quickItems.forEach{entry->
            val slot=entry.first
            val label=entry.second.first
            val button=controlButton(label)
            button.textSize=8f
            button.setOnClickListener{world.selectedSlot=slot;refreshQuickSlots()}
            quickButtons.add(button)
            quickSlots.addView(button,LinearLayout.LayoutParams(0,(46*density).toInt(),1f).apply{setMargins(1,0,1,0)})
        }
        refreshQuickSlots()
        val quickParams=FrameLayout.LayoutParams((resources.displayMetrics.widthPixels*.88f).toInt(),-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        quickParams.setMargins(0,0,0,(60*density).toInt());root.addView(quickSlots,quickParams)
        val utilityParams=FrameLayout.LayoutParams((resources.displayMetrics.widthPixels*.64f).toInt(),-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        utilityParams.setMargins(0,0,0,(12*density).toInt());root.addView(utilityRow,utilityParams)

        var worldTouchMoved=false
        var worldLongPressTriggered=false
        var worldBreakHeld=false
        var worldTouchX=0f
        var worldTouchY=0f
        val worldLongPress=object:Runnable{
            override fun run(){
                if(!worldBreakHeld||world.observationMode)return
                val firstHit=!worldLongPressTriggered
                worldLongPressTriggered=true
                val ray=cameraRay(worldTouchX,worldTouchY)
                val eyeY=world.height(world.playerX,world.playerZ)+world.playerVertical+(if(world.playerCrouching)1.12f else 1.62f)
                val result=world.breakAlongRay(world.playerX,eyeY,world.playerZ,ray[0],ray[1],ray[2])
                if(result!="Не удалось попасть по объекту"){
                    Toast.makeText(this@GameActivity,result,Toast.LENGTH_SHORT).show()
                    worldBreakHeld=false
                    handler.removeCallbacks(this)
                }else if(worldBreakHeld){
                    handler.postDelayed(this,280L)
                }
                gl.requestRender()
            }
        }
        gl.setOnTouchListener{_,e->
            when(e.action){
                MotionEvent.ACTION_DOWN->{
                    downX=e.x;downY=e.y;lastX=e.x;lastY=e.y
                    worldTouchX=e.x;worldTouchY=e.y
                    worldTouchMoved=false;worldLongPressTriggered=false;worldBreakHeld=true
                    handler.removeCallbacks(worldLongPress)
                    handler.postDelayed(worldLongPress,500L)
                    true
                }
                MotionEvent.ACTION_MOVE->{
                    val dx=e.x-lastX;val dy=e.y-lastY
                    if(abs(e.x-downX)>12f||abs(e.y-downY)>12f){
                        worldTouchMoved=true
                        worldBreakHeld=false
                        handler.removeCallbacks(worldLongPress)
                    }
                    if(worldTouchMoved){
                        if(world.observationMode)world.manaYaw+=dx*.004f else world.playerYaw+=dx*.004f
                        renderer.cameraPitch=(renderer.cameraPitch-dy*.004f).coerceIn(-1.15f,1.15f)
                        world.playerPitch=renderer.cameraPitch
                    }
                    lastX=e.x;lastY=e.y;true
                }
                MotionEvent.ACTION_UP->{
                    worldBreakHeld=false
                    handler.removeCallbacks(worldLongPress)
                    if(!worldTouchMoved&&!worldLongPressTriggered&&!world.observationMode){
                        val target=groundTargetOnRay(e.x,e.y)
                        val item=quickItems.firstOrNull{it.first==world.selectedSlot}?.second?.second.orEmpty()
                        val result=if(item.isEmpty())"Выбери предмет в быстром слоте для установки" else world.placeFromInventory(item,target.first,target.second)
                        Toast.makeText(this,result,Toast.LENGTH_SHORT).show()
                        refreshQuickSlots()
                        gl.requestRender()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL->{worldBreakHeld=false;handler.removeCallbacks(worldLongPress);true}
                else->true
            }
        }
        setContentView(root)
        // Let the playable scene and controls appear before initializing Filament's native renderer.
        handler.postDelayed({
            if(!isFinishing&&!isDestroyed&&!::manaAvatar.isInitialized){
                try{
                    manaAvatar=ManaFilamentAvatar(this).apply{visibility=View.VISIBLE;isClickable=false}
                    val avatarParams=FrameLayout.LayoutParams((250*resources.displayMetrics.density).toInt(),(420*resources.displayMetrics.density).toInt())
                    root.addView(manaAvatar,1,avatarParams)
                }catch(error:Throwable){
                    // Filament is an optional visual layer: native GPU/library failures must not crash the playable world.
                    world.manaModelReady=false
                    android.util.Log.e("MANA_AVATAR","3D avatar initialization failed; continuing without the overlay",error)
                    Toast.makeText(this,"3D-аватар временно недоступен; мир продолжает работу",Toast.LENGTH_LONG).show()
                }
            }
        },1_200L)
        if(!getSharedPreferences("mana_character",MODE_PRIVATE).getBoolean("created",false))handler.postDelayed({showCharacterCreator()},450L)
        handler.post(avatarUpdater)
        statusUpdater=object:Runnable{
            override fun run(){
                if(!appInForeground)return
                status.text="MANA WORLD 190×190 км  ·  HP ${world.health.toInt()}/20  ·  Еда ${world.hunger.toInt()}/20  ·  Стамина ${world.stamina.toInt()}/20  ·  Игроки ${world.remotePlayers.size+1}  ·  День ${world.day}  ·  ${if(world.observationMode)"КАМЕРА: MANA" else "КАМЕРА: ИГРОК"}  ·  ${if(world.flying)"ПОЛЁТ" else ""} ${if(world.godMode)"БЕССМЕРТИЕ" else ""}  ·  $aiStatus"
                mini.invalidate()
                refreshQuickSlots()
                saveWorldAsync()
                handler.postDelayed(this,5000L)
            }
        }
        handler.post(statusUpdater!!)
        tts?.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
            override fun onStart(utteranceId:String?){runOnUiThread{voiceInput?.pause();if(::manaAvatar.isInitialized)manaAvatar.speak()}}
            override fun onDone(utteranceId:String?){runOnUiThread{if(::manaAvatar.isInitialized)manaAvatar.finishSpeaking(world.manaMood,world.manaGoal);if(appInForeground&&voiceListening)voiceInput?.resume()}}
            override fun onError(utteranceId:String?){runOnUiThread{if(::manaAvatar.isInitialized)manaAvatar.finishSpeaking(world.manaMood,world.manaGoal);if(appInForeground&&voiceListening)voiceInput?.resume()}}
        })
        worker.execute{prepareExistingModel()}
        registerModelNetworkRetry()
    }
    private fun saveWorldAsync(){
        if(!saveQueued.compareAndSet(false,true)){
            saveAgain.set(true)
            return
        }
        runCatching{
            saveWorker.execute{
                try{
                    do{
                        saveAgain.set(false)
                        world.save(this@GameActivity)
                    }while(saveAgain.getAndSet(false))
                }finally{
                    saveQueued.set(false)
                    if(saveAgain.get())saveWorldAsync()
                }
            }
        }.onFailure{saveQueued.set(false)}
    }
    private fun creationMenu(){
        if(!world.creativeMode){Toast.makeText(this,"Свободное создание откроется после команды «маст»",Toast.LENGTH_LONG).show();return}
        val opts=arrayOf("Дом","Дерево","Камень","Кристалл","Корова","Курица","Голем","Олень","Кролик","Житель","Стол","Стул","Лампа","Озеро","Лес","Поселение","Дорога","Река","Поднять землю","Опустить землю","Гора","Выровнять площадку","Сменить погоду","Сменить время")
        val ids=arrayOf("build_house","create_tree","create_rock","create_crystal","spawn_cow","spawn_chicken","spawn_golem","spawn_deer","spawn_rabbit","spawn_villager","table","chair","lamp","create_lake","create_forest","build_village","create_road","create_river","raise_land","lower_land","make_mountain","flatten_area","change_weather","set_time")
        AlertDialog.Builder(this).setTitle("Создать и обустроить мир").setItems(opts){_,i->val id=ids[i];if(i in 10..12)Toast.makeText(this,world.placeFurniture(id),Toast.LENGTH_SHORT).show()else world.applyAction(id);gl.requestRender()}.show()
    }
    private fun inventoryMenu(){
        val opts=arrayOf("Доски ×4","Палки ×4","Стол","Стул","Лампа","Дом","Меч","Кирка","Топор","Лук","Стрелы ×4","Факелы ×4","Печь","Кровать","Сундук","Дверь","Забор ×4","Лодка","Ведро","Железная броня","Хлеб","Яйцо коровы","Яйцо курицы","Яйцо голема","Яйцо жителя","Яйцо кошки","Яйцо собаки","Яйцо лошади","Яйцо волка","Воин ♂","Воин ♀","Кузнец ♂","Кузнец ♀","Фермер ♂","Фермер ♀","Повар ♂","Повар ♀","Правитель ♂","Правитель ♀","Волшебник ♂","Волшебник ♀","Посадить семена","Собрать урожай","Переплавить железо","Поспать","Рыбалка","Размножить животных","Разместить стол","Разместить стул","Разместить лампу","Разместить кровать","Разместить печь","Разместить сундук","Разместить дверь","Разместить забор","Разместить факел","Разместить доски","Разместить камень","Съесть еду","Съесть хлеб","Спустить лодку","Наполнить ведро","Вылить воду","Взаимодействовать","Поставить дом")
        val ids=arrayOf("plank","stick","table","chair","lamp","house","sword","pickaxe","axe","bow","arrow","torch","furnace","bed","chest","door","fence","boat","bucket","armor","bread","egg_cow","egg_chicken","egg_golem","egg_villager","egg_cat","egg_dog","egg_horse","egg_wolf","egg_warrior_male","egg_warrior_female","egg_blacksmith_male","egg_blacksmith_female","egg_farmer_male","egg_farmer_female","egg_cook_male","egg_cook_female","egg_ruler_male","egg_ruler_female","egg_wizard_male","egg_wizard_female","use_seeds","harvest","smelt","sleep","fish","breed","place_table","place_chair","place_lamp","place_bed","place_furnace","place_chest","place_door","place_fence","place_torch","place_plank","place_stone","use_food","use_bread","use_boat","use_bucket","use_bucket_water","interact","use_house")
        val labels=opts.mapIndexed{i,s->s+"  ·  "+(if(i<29)"создать" else "действие")}.toTypedArray()
        AlertDialog.Builder(this).setTitle("Рюкзак · крафт без верстака\n\n"+world.inventorySummary()).setItems(labels){_,i->
            val result=when(ids[i]){"use_seeds"->world.plantSeeds();"harvest"->world.harvestCrop();"smelt"->world.smeltOre();"sleep"->world.sleep();"fish"->world.fish();"breed"->world.breedNearby();"use_food"->world.useInventoryItem("food");"use_bread"->world.useInventoryItem("bread");"use_boat"->world.useInventoryItem("boat");"use_bucket"->world.useInventoryItem("bucket");"use_bucket_water"->world.useInventoryItem("bucket_water");"interact"->world.interactNearby();"use_house"->world.useInventoryItem("house");else->if(ids[i].startsWith("egg_"))world.useInventoryItem(ids[i]) else if(ids[i].startsWith("place_"))world.placeFromInventory(ids[i].removePrefix("place_")) else world.craft(ids[i])}
            Toast.makeText(this,result,Toast.LENGTH_LONG).show();gl.requestRender()
        }.setNeutralButton("Персонаж"){_,_->showCharacterCreator()}.setNegativeButton("Закрыть",null).show()
    }
    private fun voiceChat(){
        if(voiceListening){
            voiceListening=false
            voiceInput?.stop()
            voiceInput=null
            aiStatus="голосовой диалог выключен"
            Toast.makeText(this,"Голосовой диалог выключен",Toast.LENGTH_SHORT).show()
            return
        }
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO),704)
            return
        }
        voiceListening=true
        ensureVoskModelAndStart()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==704){
            if(grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED){voiceListening=true;ensureVoskModelAndStart()}
            else{voiceListening=false;Toast.makeText(this,"Для голосового диалога нужен доступ к микрофону",Toast.LENGTH_LONG).show()}
        }
    }
    private fun ensureVoskModelAndStart(){
        if(!voiceListening||!appInForeground||voiceModelLoading)return
        val base=File(filesDir,"mana/voice")
        val modelDir=File(base,"vosk-model-small-ru-0.22")
        if(File(modelDir,"am/final.mdl").isFile&&File(modelDir,"conf/model.conf").isFile){startVoskRecognizer(modelDir);return}
        voiceModelLoading=true
        aiStatus="загрузка локального русского распознавания речи (~45 МБ)…"
        worker.execute{
            val archive=File(base,"vosk-model-small-ru-0.22.zip")
            try{
                base.mkdirs()
                val connection=URL("https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip").openConnection() as HttpURLConnection
                connection.connectTimeout=30000
                connection.readTimeout=180000
                connection.connect()
                require(connection.responseCode in 200..299){"Не удалось загрузить русский голосовой модуль"}
                connection.inputStream.use{input->archive.outputStream().buffered().use{output->
                    val buffer=ByteArray(128*1024);var total=0L
                    while(true){val count=input.read(buffer);if(count<0)break;total+=count;require(total<=120L*1024L*1024L){"Архив голосовой модели слишком большой"};output.write(buffer,0,count)}
                }}
                ZipInputStream(BufferedInputStream(FileInputStream(archive))).use{zip->
                    var extractedBytes=0L
                    var entryCount=0
                    while(true){
                        val entry=zip.nextEntry?:break
                        entryCount++
                        require(entryCount<=10_000){"В архиве слишком много файлов"}
                        val target=File(base,entry.name)
                        val basePath=base.canonicalPath+File.separator
                        require(target.canonicalPath.startsWith(basePath)){"Недопустимый путь внутри архива"}
                        if(entry.isDirectory)target.mkdirs() else{
                            target.parentFile?.mkdirs()
                            FileOutputStream(target).use{output->
                                val buffer=ByteArray(128*1024)
                                while(true){
                                    val count=zip.read(buffer)
                                    if(count<0)break
                                    extractedBytes+=count
                                    require(extractedBytes<=300L*1024L*1024L){"Распакованная голосовая модель превышает безопасный лимит"}
                                    output.write(buffer,0,count)
                                }
                            }
                        }
                        zip.closeEntry()
                    }
                }
                archive.delete()
                require(File(modelDir,"am/final.mdl").isFile&&File(modelDir,"conf/model.conf").isFile){"В архиве отсутствуют файлы русской модели"}
                runOnUiThread{voiceModelLoading=false;if(voiceListening&&appInForeground)startVoskRecognizer(modelDir)}
            }catch(error:Exception){
                archive.delete()
                runOnUiThread{voiceModelLoading=false;voiceListening=false;aiStatus="голосовой модуль не загружен";Toast.makeText(this,error.message?:"Ошибка голосового модуля",Toast.LENGTH_LONG).show()}
            }
        }
    }
    private fun startVoskRecognizer(modelDir:File){
        if(!voiceListening||!appInForeground)return
        worker.execute{
            var input:ManaVoiceInput?=null
            try{
                val created=ManaVoiceInput(modelDir,
                    onPartial={partial->runOnUiThread{if(voiceListening&&appInForeground)aiStatus="слышу: ${partial.take(48)}"}},
                    onText={text->runOnUiThread{if(voiceListening&&appInForeground&&text.isNotBlank()){aiStatus="голосовой диалог активен";sendToMana(text)}}},
                    onError={message->runOnUiThread{if(voiceListening&&appInForeground)Toast.makeText(this,message,Toast.LENGTH_SHORT).show()}}
                )
                input=created
                created.start()
                runOnUiThread{
                    if(voiceListening&&appInForeground){voiceInput?.stop();voiceInput=created;aiStatus="голосовой диалог активен"}
                    else created.stop()
                }
            }catch(error:Exception){
                input?.stop()
                runOnUiThread{voiceListening=false;aiStatus="ошибка голосового ввода";Toast.makeText(this,error.message?:"Не удалось запустить микрофон",Toast.LENGTH_LONG).show()}
            }
        }
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==703&&resultCode==RESULT_OK&&data!=null){
            val uris=mutableListOf<Uri>()
            data.clipData?.let{clip->for(i in 0 until clip.itemCount)clip.getItemAt(i)?.uri?.let{uris.add(it)}}
            if(uris.isEmpty())data.data?.let{uris.add(it)}
            uris.distinct().forEach{importAttachment(it)}
        }
    }
    private fun chooseAttachments(){
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{
            addCategory(Intent.CATEGORY_OPENABLE)
            type="*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
            putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("image/*","text/*","application/pdf","application/json","application/rtf","application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        }
        runCatching{startActivityForResult(intent,703)}.onFailure{
            Toast.makeText(this,"Не удалось открыть системный выбор файлов",Toast.LENGTH_LONG).show()
        }
    }
    private fun importAttachment(uri:Uri){
        worker.execute{
            var destination:File?=null
            try{
                runCatching{contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                var displayName="attachment"
                contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{cursor->
                    if(cursor.moveToFirst()){
                        val column=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if(column>=0)displayName=cursor.getString(column)?:displayName
                    }
                }
                val safeName=displayName.replace(Regex("[^A-Za-zА-Яа-яЁё0-9._-]"),"_").take(100).ifBlank{"attachment"}
                val inbox=File(filesDir,"mana/inbox").apply{mkdirs()}
                destination=File(inbox,"${System.currentTimeMillis()}_$safeName")
                var copied=0L
                contentResolver.openInputStream(uri)?.use{input->
                    destination!!.outputStream().buffered().use{output->
                        val buffer=ByteArray(64*1024)
                        while(true){
                            val count=input.read(buffer)
                            if(count<0)break
                            copied+=count
                            require(copied<=30L*1024L*1024L){"Файл больше 30 МБ"}
                            output.write(buffer,0,count)
                        }
                    }
                }?:error("Не удалось прочитать выбранный файл")
                val mime=contentResolver.getType(uri)?: "application/octet-stream"
                var note="Файл: $displayName; тип: $mime; размер: $copied байт; локальная копия: ${destination!!.absolutePath}."
                if(mime.startsWith("text/")||mime in setOf("application/json","application/xml")){
                    val extracted=runCatching{destination!!.readText(Charsets.UTF_8).take(10000)}.getOrDefault("")
                    if(extracted.isNotBlank())note+=" Содержимое файла (первые 10000 символов):\n$extracted"
                }else if(mime=="application/pdf"||safeName.endsWith(".pdf",ignoreCase=true)){
                    val extracted=runCatching{
                        synchronized(this@GameActivity){if(!pdfBoxReady){PDFBoxResourceLoader.init(applicationContext);pdfBoxReady=true}}
                        PDDocument.load(destination!!).use{document->PDFTextStripper().apply{setEndPage(20)}.getText(document).take(10000)}
                    }.getOrDefault("")
                    if(extracted.isNotBlank())note+=" Текст PDF (первые 10000 символов):\n$extracted"
                }else if(mime=="application/vnd.openxmlformats-officedocument.wordprocessingml.document"||safeName.endsWith(".docx",ignoreCase=true)){
                    val extracted=runCatching{extractDocxText(destination!!)}.getOrDefault("")
                    if(extracted.isNotBlank())note+=" Текст DOCX (первые 10000 символов):\n$extracted"
                }else if(mime.startsWith("image/")){
                    val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    android.graphics.BitmapFactory.decodeFile(destination!!.absolutePath,bounds)
                    note+=" Изображение принято и сохранено; разрешение ${bounds.outWidth}×${bounds.outHeight}. Оно будет передано локальной модели для визуального анализа при следующем сообщении."
                    attachmentImages.add(destination!!.absolutePath)
                    while(attachmentImages.size>4)attachmentImages.removeAt(0)
                }
                attachmentNotes.add(note)
                while(attachmentNotes.size>12)attachmentNotes.removeAt(0)
                runOnUiThread{Toast.makeText(this,"Файл принят MANA: $displayName",Toast.LENGTH_LONG).show()}
            }catch(error:Exception){
                destination?.delete()
                runOnUiThread{Toast.makeText(this,error.message?:"Не удалось принять файл",Toast.LENGTH_LONG).show()}
            }
        }
    }
    private fun extractDocxText(file:File):String{
        return ZipFile(file).use{zip->
            val entry=zip.getEntry("word/document.xml")?:return ""
            val parser=android.util.Xml.newPullParser()
            zip.getInputStream(entry).use{input->
                parser.setInput(input,"UTF-8")
                val text=StringBuilder()
                var event=parser.eventType
                while(event!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT&&text.length<10000){
                    if(event==org.xmlpull.v1.XmlPullParser.START_TAG&&parser.name=="t")text.append(parser.nextText()).append(' ')
                    event=parser.next()
                }
                text.toString().take(10000)
            }
        }
    }
    private fun cameraRay(screenX:Float,screenY:Float):FloatArray{
        val width=gl.width.toFloat().coerceAtLeast(1f)
        val height=gl.height.toFloat().coerceAtLeast(1f)
        val nx=(screenX/width*2f-1f)
        val ny=(1f-screenY/height*2f)
        val yaw=world.playerYaw
        val pitch=renderer.cameraPitch
        val tanHalf=tan(Math.toRadians(32.5)).toFloat()
        val aspect=width/height
        val fx=-sin(yaw)*cos(pitch)
        val fy=sin(pitch)
        val fz=-cos(yaw)*cos(pitch)
        val rx=cos(yaw);val rz=-sin(yaw)
        val ux=sin(yaw)*sin(pitch);val uy=cos(pitch);val uz=cos(yaw)*sin(pitch)
        val dx=fx+rx*nx*tanHalf*aspect+ux*ny*tanHalf
        val dy=fy+uy*ny*tanHalf
        val dz=fz+rz*nx*tanHalf*aspect+uz*ny*tanHalf
        val length=sqrt(dx*dx+dy*dy+dz*dz).coerceAtLeast(.0001f)
        return floatArrayOf(dx/length,dy/length,dz/length)
    }
    private fun groundTargetOnRay(screenX:Float,screenY:Float):Pair<Float,Float>{
        val ray=cameraRay(screenX,screenY)
        val originX=world.playerX
        val originY=world.height(originX,world.playerZ)+world.playerVertical+(if(world.playerCrouching)1.12f else 1.62f)
        val originZ=world.playerZ
        if(ray[1]<-.015f){
            for(step in 1..160){
                val distance=step*.25f
                if(distance<1.5f)continue
                val x=(originX+ray[0]*distance).coerceIn(1f,NativeWorld.WORLD_SIZE-1f)
                val y=originY+ray[1]*distance
                val z=(originZ+ray[2]*distance).coerceIn(1f,NativeWorld.WORLD_SIZE-1f)
                if(y<=world.height(x,z)+.08f)return x to z
            }
        }
        val distance=6f
        val targetX=(originX+ray[0]*distance).coerceIn(1f,NativeWorld.WORLD_SIZE-1f)
        val targetZ=(originZ+ray[2]*distance).coerceIn(1f,NativeWorld.WORLD_SIZE-1f)
        return targetX to targetZ
    }
    private fun updateManaAvatarProjection(){
        if(!::manaAvatar.isInitialized||gl.width<=0||gl.height<=0)return
        val yaw=if(world.observationMode)world.manaYaw else world.playerYaw
        val sinYaw=sin(yaw);val cosYaw=cos(yaw)
        val px=if(world.observationMode)world.manaX else world.playerX
        val pz=if(world.observationMode)world.manaZ else world.playerZ
        val vertical=if(world.observationMode)0f else world.playerVertical
        val ground=world.height(px,pz)+vertical
        val eyeHeight=if(world.observationMode)1.62f else if(world.playerCrouching)1.12f else 1.62f
        val eyeX=px;val eyeY=ground+eyeHeight;val eyeZ=pz
        val pitch=if(world.observationMode)0f else renderer.cameraPitch
        val fx=-sinYaw*cos(pitch);val fy=sin(pitch);val fz=-cosYaw*cos(pitch)
        val rx=cosYaw;val rz=-sinYaw
        val ux=-sinYaw*fy;val uy=cos(pitch);val uz=-cosYaw*fy
        val mx=world.manaX-eyeX;val my=world.height(world.manaX,world.manaZ)+.9f-eyeY;val mz=world.manaZ-eyeZ
        val depth=mx*fx+my*fy+mz*fz
        if(depth<1f){manaAvatar.visibility=View.INVISIBLE;return}
        val screenRight=mx*rx+mz*rz
        val screenUp=mx*ux+my*uy+mz*uz
        val tanHalf=tan(Math.toRadians(32.5)).toFloat()
        val aspect=gl.width.toFloat()/gl.height.toFloat()
        val ndcX=screenRight/(depth*tanHalf*aspect)
        val ndcY=screenUp/(depth*tanHalf)
        if(ndcX !in -1.35f..1.35f||ndcY !in -1.35f..1.35f||depth>120f){manaAvatar.visibility=View.INVISIBLE;return}
        val screenX=(ndcX+1f)*.5f*gl.width
        val screenY=(1f-ndcY)*.5f*gl.height
        val projectedHeight=(gl.height/(2f*tanHalf))*1.78f/depth
        val scale=(projectedHeight/(manaAvatar.height.coerceAtLeast(1)*.65f)).coerceIn(.08f,1.35f)
        manaAvatar.pivotX=manaAvatar.width/2f;manaAvatar.pivotY=manaAvatar.height/2f
        manaAvatar.scaleX=scale;manaAvatar.scaleY=scale
        manaAvatar.x=screenX-manaAvatar.width/2f
        manaAvatar.y=screenY-manaAvatar.height/2f
        manaAvatar.visibility=View.VISIBLE
        manaAvatar.setMood(world.manaMood,world.manaGoal)
    }
    private fun loadCharacterAppearance(){
        val p=getSharedPreferences("mana_character",MODE_PRIVATE)
        world.playerHeightScale=p.getFloat("height",1f).coerceIn(.85f,1.15f)
        world.playerBuild=p.getFloat("build",.5f).coerceIn(0f,1f)
        world.playerGender=p.getString("gender","neutral")?: "neutral"
        world.playerTattoo=p.getBoolean("tattoo",false)
        world.playerEyeColor=when(p.getString("eyes","blue")){
            "green"->floatArrayOf(.12f,.78f,.42f)
            "violet"->floatArrayOf(.60f,.30f,.96f)
            "amber"->floatArrayOf(.95f,.56f,.12f)
            else->floatArrayOf(.12f,.35f,.85f)
        }
    }
    private fun showCharacterCreator(){
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,12,24,8)}
        fun label(text:String){box.addView(TextView(this).apply{this.text=text;textSize=16f;setTextColor(0xffeaf4ff.toInt());setPadding(0,12,0,4)})}
        val heightBar=SeekBar(this).apply{max=30;progress=((world.playerHeightScale-.85f)/.01f).toInt().coerceIn(0,30)}
        val heightValue=TextView(this).apply{text="Рост: %.2f".format(world.playerHeightScale);setTextColor(0xffeaf4ff.toInt())}
        label("Рост")
        box.addView(heightValue);box.addView(heightBar)
        heightBar.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(s:SeekBar?,value:Int,fromUser:Boolean){heightValue.text="Рост: %.2f".format(.85f+value*.01f)}
            override fun onStartTrackingTouch(s:SeekBar?){}
            override fun onStopTrackingTouch(s:SeekBar?){}
        })
        val buildBar=SeekBar(this).apply{max=100;progress=(world.playerBuild*100).toInt()}
        val buildValue=TextView(this).apply{text="Телосложение: ${(world.playerBuild*100).toInt()}%";setTextColor(0xffeaf4ff.toInt())}
        label("Телосложение: худой — полный")
        box.addView(buildValue);box.addView(buildBar)
        buildBar.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(s:SeekBar?,value:Int,fromUser:Boolean){buildValue.text="Телосложение: $value%"}
            override fun onStartTrackingTouch(s:SeekBar?){}
            override fun onStopTrackingTouch(s:SeekBar?){}
        })
        label("Внешность")
        val gender=RadioGroup(this).apply{orientation=RadioGroup.HORIZONTAL}
        val genders=listOf("Женский" to "female","Мужской" to "male","Нейтральный" to "neutral")
        var selectedGender=world.playerGender
        genders.forEachIndexed{i,pair->val b=RadioButton(this).apply{id=i+1;text=pair.first;setTextColor(0xffeaf4ff.toInt());isChecked=pair.second==world.playerGender};gender.addView(b);if(b.isChecked)selectedGender=pair.second}
        val eyes=Spinner(this).apply{
            adapter=ArrayAdapter(this@GameActivity,android.R.layout.simple_spinner_dropdown_item,arrayOf("Синие","Зелёные","Фиолетовые","Янтарные"))
            setSelection(when(getSharedPreferences("mana_character",MODE_PRIVATE).getString("eyes","blue")){"green"->1;"violet"->2;"amber"->3;else->0})
        }
        label("Цвет глаз")
        box.addView(gender);box.addView(eyes)
        val tattoo=CheckBox(this).apply{text="Светящаяся татуировка на руке";setTextColor(0xffeaf4ff.toInt());isChecked=world.playerTattoo}
        box.addView(tattoo)
        AlertDialog.Builder(this).setTitle("Создание персонажа").setView(box)
            .setPositiveButton("Готово"){_,_->
                world.playerHeightScale=.85f+heightBar.progress*.01f
                world.playerBuild=buildBar.progress/100f
                world.playerGender=genders.getOrNull((gender.checkedRadioButtonId-1).coerceAtLeast(0))?.second?:selectedGender
                world.playerEyeColor=when(eyes.selectedItemPosition){1->floatArrayOf(.12f,.78f,.42f);2->floatArrayOf(.60f,.30f,.96f);3->floatArrayOf(.95f,.56f,.12f);else->floatArrayOf(.12f,.35f,.85f)}
                world.playerTattoo=tattoo.isChecked
                getSharedPreferences("mana_character",MODE_PRIVATE).edit().putBoolean("created",true).putFloat("height",world.playerHeightScale).putFloat("build",world.playerBuild).putString("gender",world.playerGender).putString("eyes",arrayOf("blue","green","violet","amber")[eyes.selectedItemPosition]).putBoolean("tattoo",world.playerTattoo).apply()
                saveWorldAsync();gl.requestRender()
            }.setCancelable(false).show()
    }
    private fun commandMenu(){
        val input=EditText(this).apply{hint="/help · /tp · /time · /gamemode · /give · /overlord";setSingleLine(true)}
        val presets=arrayOf(
            "Ясная погода" to "/weather clear","Дождь" to "/weather rain","Снег" to "/weather snow","Гроза" to "/weather thunder",
            "День" to "/time day","Ночь" to "/time night","Полдень" to "/time set 12",
            "Создать точку сохранения" to "/checkpoint","Установить точку возрождения" to "/spawnpoint",
            "Сохранить именованную точку" to "/waypoint add Моя точка",
            "Творческий режим" to "/gamemode creative","Режим выживания" to "/gamemode survival",
            "Выдать меч" to "/give sword 1","Выдать факелы ×32" to "/give torch 32",
            "Восстановить здоровье" to "/heal","Обычное бессмертие" to "/god",
            "Режим бессмертного Повелителя" to "/overlord","Включить / выключить полёт" to "/fly",
            "Статус мира" to "/world status","Начать создание мира" to "/world generate","Вернуть MANA" to "/mana revive"
        )
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(18,8,18,4);addView(input)}
        val presetsButton=Button(this).apply{text="Заготовки чит-команд";setOnClickListener{
            AlertDialog.Builder(this@GameActivity).setTitle("Выбери готовую команду").setItems(presets.map{it.first}.toTypedArray()){_,i->
                input.setText(presets[i].second);input.setSelection(input.text.length)
            }.setNegativeButton("Назад",null).show()
        }}
        box.addView(presetsButton)
        AlertDialog.Builder(this).setTitle("Команды игрового мира").setView(box)
            .setPositiveButton("Выполнить"){_,_->val result=GameCommands.run(input.text.toString(),world);saveWorldAsync();Toast.makeText(this,result,Toast.LENGTH_LONG).show();gl.requestRender()}
            .setNeutralButton("Точки телепорта"){_,_->waypointsMenu()}
            .setNegativeButton("Закрыть",null).show()
    }
    private fun waypointsMenu(){
        val names=world.waypoints.mapIndexed{i,p->"${i+1}. ${p.name}  ·  ${p.x.toInt()}, ${p.z.toInt()}"}.toTypedArray()
        AlertDialog.Builder(this).setTitle("Точки телепорта")
            .setItems(names){_,i->if(world.teleportWaypoint(i)){saveWorldAsync();gl.requestRender()}}
            .setPositiveButton("Сохранить точку"){_,_->world.addWaypoint();saveWorldAsync();Toast.makeText(this,"Точка сохранена",Toast.LENGTH_SHORT).show()}
            .setNegativeButton("Закрыть",null).show()
    }
    private fun chat(){
        val input=EditText(this).apply{hint="Напиши MANA или команду /help"}
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,8);addView(input)}
        AlertDialog.Builder(this).setTitle("Разговор с MANA").setView(box).setPositiveButton("Отправить"){_,_->sendToMana(input.text.toString())}.setNeutralButton("Подготовить локальный ИИ"){_,_->downloadModel()}.setNegativeButton("Закрыть",null).show()
    }
    private fun sendToMana(message:String){
        if(message.isBlank())return
        if(message.trim().startsWith("/")){
            val result=GameCommands.run(message,world)
            world.save(this)
            Toast.makeText(this,result,Toast.LENGTH_LONG).show()
            gl.requestRender()
            return
        }
        world.recordConversation(message)
        world.save(this)
        if(::manaAvatar.isInitialized)manaAvatar.think()
        if(message.trim().equals("маст",ignoreCase=true)){world.enableCreativeMode(!world.creativeMode);saveWorldAsync();Toast.makeText(this,if(world.creativeMode)"Творческий режим включён" else "Творческий режим выключен",Toast.LENGTH_LONG).show();gl.requestRender();return}
        worker.execute{
            try{
                val engine=mono?:error("Сначала нажми «Подготовить локальный ИИ»")
                val attached=synchronized(attachmentNotes){attachmentNotes.takeLast(6).joinToString("\n\n")}
                val promptMessage=if(attached.isBlank())message else "$message\n\nФАЙЛЫ, ПЕРЕДАННЫЕ ИГРОКОМ:\n$attached"
                val images=synchronized(attachmentImages){attachmentImages.toList().also{attachmentImages.clear()}}
                val turn=engine.respond(promptMessage,world.snapshot(),images)
                turn.worldAction?.let{json->val command=JSONObject(json);val type=command.optString("type");runOnUiThread{val ok=when(type){"cast_spell"->castManaSpell(command.optString("spell"));"world_program"->GameCommands.executeManaProgram(command,world);"set_goal"->world.setManaGoal(command.optString("goal"));else->world.applyAction(type,command)};world.recordManaAction(type,ok);saveWorldAsync();val outcomeState=world.snapshot();runCatching{worker.execute{mono?.recordOutcome(type,ok,outcomeState)}};gl.requestRender()}}
                runOnUiThread{val answer=turn.text.ifBlank{"Я обдумываю следующий шаг…"};AlertDialog.Builder(this).setTitle("MANA").setMessage(answer).setPositiveButton("Хорошо",null).show();tts?.speak(answer,TextToSpeech.QUEUE_FLUSH,null,"mana-reply")}
            }catch(e:Exception){runOnUiThread{Toast.makeText(this,e.message?: "Ошибка MANA",Toast.LENGTH_LONG).show()}}
        }
    }
    private fun registerModelNetworkRetry(){
        val connectivity=getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback=object:ConnectivityManager.NetworkCallback(){
            private fun retryWhenEligible(){
                if(!appInForeground||mono!=null||modelDownloadStarted)return
                runCatching{worker.execute{prepareExistingModel()}}
            }
            override fun onAvailable(network:Network){retryWhenEligible()}
            override fun onCapabilitiesChanged(network:Network,capabilities:NetworkCapabilities){
                if(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))retryWhenEligible()
            }
        }
        runCatching{
            connectivity.registerDefaultNetworkCallback(callback)
            modelNetworkCallback=callback
        }.onFailure{
            runOnUiThread{aiStatus="автоподготовка модели проверит сеть при следующем запуске"}
        }
    }
    private fun prepareExistingModel(){
        if(modelDownloadStarted||mono!=null)return
        val file=File(filesDir,"mana/models/mana-local-model.litertlm")
        val expectedSha="ab7838cdfc8f77e54d8ca45eadceb20452d9f01e4bfade03e5dce27911b27e42"
        if(file.exists()&&file.length()>2_000_000_000L&&runCatching{digest(file)==expectedSha}.getOrDefault(false)){
            modelDownloadStarted=true
            try{
                val loaded=MonoEngine(File(filesDir,"mana/world-memory.txt"))
                loaded.loadModel(file)
                mono=loaded
                runOnUiThread{aiStatus="локальный мозг готов";startAutonomy()}
            }catch(error:Throwable){
                modelDownloadStarted=false
                runOnUiThread{aiStatus="модель найдена, но не запустилась: ${error.message?.take(100)?:error.javaClass.simpleName}"}
            }
            return
        }
        val connectivity=getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val network=connectivity.activeNetwork
        val capabilities=network?.let{connectivity.getNetworkCapabilities(it)}
        val unmetered=capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true&&capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val enoughSpace=android.os.StatFs(filesDir.path).availableBytes>3_000_000_000L
        runOnUiThread{
            if(unmetered&&enoughSpace){aiStatus="подготовка локального мозга по Wi-Fi…";downloadModel()}
            else aiStatus=if(!enoughSpace)"для локального мозга нужно 3 ГБ свободного места" else "ожидание Wi-Fi: загрузка начнётся автоматически при подключении"
        }
    }
    private fun downloadModel(){
        if(modelDownloadStarted||mono!=null)return
        modelDownloadStarted=true
        runOnUiThread{aiStatus="подготовка локального мозга…"}
        worker.execute{
            try{
                val connectivity=getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
                val active=connectivity.activeNetwork
                val caps=active?.let{connectivity.getNetworkCapabilities(it)}
                require(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true&&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)){
                    "Загрузка локальной модели ожидает Wi-Fi. Подключись к Wi-Fi — загрузка продолжится автоматически."
                }
                val dir=File(filesDir,"mana/models");dir.mkdirs()
                val target=File(dir,"mana-local-model.litertlm")
                val sha="ab7838cdfc8f77e54d8ca45eadceb20452d9f01e4bfade03e5dce27911b27e42"
                if(!target.exists()||digest(target)!=sha){
                    val expectedBytes=2_583_085_056L
                    val tmp=File(dir,"model.partial")
                    if(tmp.exists()&&tmp.length()>=expectedBytes&&runCatching{digest(tmp)!=sha}.getOrDefault(true))tmp.delete()
                    var offset=tmp.length().coerceAtMost(expectedBytes)
                    val remaining=expectedBytes-offset
                    require(android.os.StatFs(filesDir.path).availableBytes>remaining+256L*1024L*1024L){"Недостаточно свободного места для завершения загрузки модели"}
                    val url=URL("https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/95d108359598714b42933b5efff29987823e688b/gemma-4-E2B-it.litertlm")
                    val c=url.openConnection() as HttpURLConnection
                    c.connectTimeout=30000
                    c.readTimeout=180000
                    if(offset>0)c.setRequestProperty("Range","bytes=$offset-")
                    try{
                        c.connect()
                        val response=c.responseCode
                        if(response==416&&offset>0&&runCatching{digest(tmp)==sha}.getOrDefault(false)){
                            // A complete partial file can be promoted after a lost final response.
                        }else{
                            if(response==416&&offset>0){
                                val deleted=tmp.delete()||!tmp.exists()
                                if(!deleted){
                                    runCatching{FileOutputStream(tmp,false).use{}}.getOrElse{
                                        throw java.io.IOException("Не удалось очистить повреждённый фрагмент модели; освободи место и повтори запуск.",it)
                                    }
                                }
                                require(!tmp.exists()||tmp.length()==0L){
                                    "Не удалось сбросить повреждённый фрагмент модели; повторная загрузка остановлена для защиты от зацикливания."
                                }
                                throw java.io.IOException("Сервер отклонил продолжение загрузки; частичный файл очищен, повторная загрузка начнётся автоматически.")
                            }
                            require(response==200||response==206){"Сервер модели вернул HTTP $response"}
                            val resume=offset>0&&response==206
                            if(resume){
                                val contentRange=c.getHeaderField("Content-Range")?:""
                                require(contentRange.startsWith("bytes $offset-")&&contentRange.endsWith("/$expectedBytes")){
                                    "Сервер не подтвердил правильный диапазон продолжения загрузки"
                                }
                            }else offset=0L
                            val contentLength=c.contentLengthLong
                            val total=if(contentLength>0)offset+contentLength else expectedBytes
                            var copied=offset
                            FileOutputStream(tmp,resume).buffered().use{dst->
                                c.inputStream.buffered().use{src->
                                    val buffer=ByteArray(1024*1024);var lastPercent=-1
                                    while(true){
                                        val count=src.read(buffer);if(count<0)break
                                        require(copied+count<=expectedBytes){"Сервер передал больше данных, чем заявленный размер модели"}
                                        dst.write(buffer,0,count);copied+=count
                                        val percent=(copied*100/expectedBytes).toInt().coerceIn(0,100)
                                        if(percent!=lastPercent){lastPercent=percent;runOnUiThread{aiStatus="загрузка локального мозга: $percent%"}}
                                    }
                                }
                            }
                            require(copied==expectedBytes){"Загрузка прервалась: получено $copied из $expectedBytes байт. При следующей попытке загрузка продолжится."}
                        }
                    }finally{c.disconnect()}
                    require(tmp.length()==expectedBytes){"Размер загруженной модели не совпадает с ожидаемым"}
                    require(digest(tmp)==sha){"Проверка модели не пройдена"}
                    if(target.exists())target.delete()
                    require(tmp.renameTo(target)){"Не удалось сохранить файл модели"}
                }
                mono=MonoEngine(File(filesDir,"mana/world-memory.txt")).also{it.loadModel(target)}
                runOnUiThread{aiStatus="локальный мозг готов";Toast.makeText(this,"MANA готова",Toast.LENGTH_LONG).show();startAutonomy()}
            }catch(e:Exception){
                modelDownloadStarted=false
                val failureMessage=e.message.orEmpty()
                val retryable=e is java.io.IOException ||
                    failureMessage.contains("HTTP 5") ||
                    failureMessage.contains("HTTP 429") ||
                    failureMessage.contains("ожидает Wi-Fi") ||
                    failureMessage.contains("Загрузка прервалась")
                runOnUiThread{
                    aiStatus=if(retryable)"сеть прервалась; продолжение загрузки будет повторено автоматически" else "модель не загружена"
                    Toast.makeText(this,e.message?: "Ошибка загрузки",Toast.LENGTH_LONG).show()
                    if(retryable&&appInForeground&&mono==null){
                        handler.postDelayed({
                            if(appInForeground&&mono==null&&!modelDownloadStarted){
                                runCatching{worker.execute{prepareExistingModel()}}
                            }
                        },15_000L)
                    }
                }
            }
        }
    }
    private fun castManaSpell(spell:String):Boolean {
        val normalized=spell.trim().lowercase()
        val cost=when(normalized){
            "heal","лечить","исцеление"->6f
            "shield","щит"->8f
            "flight","полёт","полет"->6f
            "blink","телепорт"->5f
            "day","sunrise","рассвет","night","ночь"->2f
            "rain","дождь","storm","гроза","clear","солнце"->4f
            else->0f // World-creation spells charge through NativeWorld.applyAction.
        }
        if(world.manaEnergy<cost)return false
        val result=GameCommands.run("/cast $normalized",world)
        val success=result.startsWith("Заклинание выполнено:")
        if(success&&cost>0f)world.manaEnergy=(world.manaEnergy-cost).coerceAtLeast(0f)
        return success
    }

    private fun startAutonomy(){
        if(autonomyStarted||!appInForeground)return
        autonomyStarted=true
        handler.postDelayed(object:Runnable{
            override fun run(){
                if(!appInForeground){autonomyStarted=false;return}
                val brain=mono
                if(brain!=null&&autonomyInFlight.compareAndSet(false,true))worker.execute{
                    try{
                        runCatching{
                            val turn=brain.respond("Самостоятельный цикл MANA: оцени состояние мира и выбери следующий осмысленный шаг.",world.snapshot(),autonomous=true)
                            turn.worldAction?.let{json->runOnUiThread{if(!appInForeground)return@runOnUiThread;val command=JSONObject(json);val type=command.optString("type");val ok=when(type){"cast_spell"->castManaSpell(command.optString("spell"));"world_program"->GameCommands.executeManaProgram(command,world);"set_goal"->world.setManaGoal(command.optString("goal"));else->world.applyAction(type,command)};world.recordManaAction(type,ok);saveWorldAsync();val outcomeState=world.snapshot();runCatching{worker.execute{brain.recordOutcome(type,ok,outcomeState)}};gl.requestRender()}}
                            val speech=turn.text.trim()
                            val now=android.os.SystemClock.elapsedRealtime()
                            if(speech.isNotBlank()&&speech.length<=220&&now-lastAutonomySpeechAt>=180_000L){
                                lastAutonomySpeechAt=now
                                runOnUiThread{if(!appInForeground)return@runOnUiThread;if(::manaAvatar.isInitialized)manaAvatar.think();tts?.speak(speech,TextToSpeech.QUEUE_FLUSH,null,"mana-autonomy")}
                            }
                        }
                    }finally{autonomyInFlight.set(false)}
                }
                handler.postDelayed(this,45_000L)
            }
        },12_000L)
    }
    private fun digest(f:File):String{val d=MessageDigest.getInstance("SHA-256");f.inputStream().buffered().use{val b=ByteArray(1024*1024);while(true){val n=it.read(b);if(n<0)break;d.update(b,0,n)}};return d.digest().joinToString(""){"%02x".format(it)}}
    override fun onPause(){
        appInForeground=false
        handler.removeCallbacks(avatarUpdater)
        statusUpdater?.let{handler.removeCallbacks(it)}
        voiceInput?.stop();voiceInput=null
        tts?.stop()
        world.save(this)
        if(::manaAvatar.isInitialized)manaAvatar.pause()
        if(::gl.isInitialized)gl.onPause()
        super.onPause()
    }
    override fun onResume(){
        super.onResume()
        appInForeground=true
        if(::gl.isInitialized)gl.onResume()
        if(::manaAvatar.isInitialized)manaAvatar.resume()
        handler.removeCallbacks(avatarUpdater);handler.post(avatarUpdater)
        statusUpdater?.let{handler.removeCallbacks(it);handler.post(it)}
        if(mono!=null)startAutonomy() else runCatching{worker.execute{prepareExistingModel()}}
        if(voiceListening)ensureVoskModelAndStart()
    }
    override fun onDestroy(){
        handler.removeCallbacksAndMessages(null)
        modelNetworkCallback?.let{callback->runCatching{(getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(callback)}}
        modelNetworkCallback=null
        if(::manaAvatar.isInitialized)manaAvatar.dispose()
        voiceInput?.stop();voiceInput=null;lan.close();mono?.close();worker.shutdown();saveWorker.shutdown();tts?.stop();tts?.shutdown();super.onDestroy()
    }
}

/** Small self-contained game-specific MonoEngine profile for the native app. */
private class MonoEngine(private val memory:File):AutoCloseable{
    private var engine:Engine?=null
    private var conversation:Conversation?=null
    private var conversationTurns=0
    private var brain:ManaBrain?=null
    private val durableMemory=ManaMemoryRepository(ManaEncryptedMemoryStore(File(memory.parentFile,"memory-vault")))

    init { migrateExistingGameMemory() }

    private fun memoryId(kind:ManaMemoryRecord.Kind,content:String)=UUID.nameUUIDFromBytes((kind.name+"|"+content).toByteArray(Charsets.UTF_8)).toString()

    private fun saveMemory(kind:ManaMemoryRecord.Kind,content:String,source:String,confidence:Float=1f){
        val clean=content.trim().take(ManaMemoryRecord.MAX_CONTENT_CHARS)
        if(clean.isBlank())return
        val now=System.currentTimeMillis()
        durableMemory.pruneExpired(now)
        val expiry=if(kind==ManaMemoryRecord.Kind.SESSION||kind==ManaMemoryRecord.Kind.EVENT)now+180L*24*60*60*1000 else null
        durableMemory.remember(ManaMemoryRecord(memoryId(kind,clean),kind,clean,source,now,confidence,expiry))
    }

    private fun migrateExistingGameMemory(){
        val facts=explicitFactsFile.takeIf{it.isFile}?.readLines().orEmpty().map{it.trim()}.filter{it.isNotBlank()}
        facts.forEach{saveMemory(ManaMemoryRecord.Kind.FACT,it,"legacy-explicit-facts")}
        if(memory.isFile){
            val history=runCatching{memory.readText().takeLast(28_000)}.getOrDefault("")
            if(history.isNotBlank())saveMemory(ManaMemoryRecord.Kind.SESSION,history,"legacy-game-dialogue",0.9f)
        }
    }

    private fun createConversation():Conversation{
        val activeEngine=engine?:error("Движок MANA не загружен")
        return activeEngine.createConversation(ConversationConfig(
            systemInstruction=Contents.of(SYSTEM),
            samplerConfig=SamplerConfig(topK=40,topP=.92,temperature=.72)
        ))
    }

    private fun rotateConversation(){
        val next=createConversation()
        val previous=conversation
        conversation=next
        conversationTurns=0
        runCatching{previous?.close()}
    }

    fun loadModel(file:File){
        close()
        var e:Engine?=null
        try{
            e=Engine(EngineConfig(modelPath=file.path,backend=Backend.GPU(),visionBackend=Backend.GPU(),maxNumImages=4,cacheDir=File(file.parentFile,"cache").path))
            e.initialize()
        }catch(gpuError:Exception){
            runCatching{e?.close()}
            e=Engine(EngineConfig(modelPath=file.path,backend=Backend.CPU(threadCount=4),visionBackend=Backend.CPU(threadCount=2),maxNumImages=4,cacheDir=File(file.parentFile,"cache").path))
            e.initialize()
        }catch(gpuError:LinkageError){
            runCatching{e?.close()}
            e=Engine(EngineConfig(modelPath=file.path,backend=Backend.CPU(threadCount=4),visionBackend=Backend.CPU(threadCount=2),maxNumImages=4,cacheDir=File(file.parentFile,"cache").path))
            e.initialize()
        }
        try{
            engine=e
            conversation=createConversation()
            val provider=object:InferenceProvider{
                override val id="local-litert"
                override fun isAvailable()=conversation!=null
                override suspend fun generate(prompt:String):String{
                    val current=conversation?:error("Локальная модель не загружена")
                    val result=StringBuilder()
                    current.sendMessageAsync(prompt).collect{result.append(it)}
                    conversationTurns++
                    // Keep the native conversation context bounded. MANA's own
                    // persistent memory is reloaded into the next prompt each turn.
                    if(conversationTurns>=8)runCatching{rotateConversation()}
                    return result.toString()
                }
            }
            brain=ManaBrain(provider,emptyList())
        }catch(failure:Throwable){
            close()
            throw failure
        }
    }
    private val explicitFactsFile:File get()=File(memory.parentFile,"mana-explicit-memory.txt")

    private fun explicitFacts():List<String> = runCatching {
        if(!explicitFactsFile.isFile) emptyList() else explicitFactsFile.readLines()
            .map{it.trim()}.filter{it.isNotBlank()}.takeLast(60)
    }.getOrDefault(emptyList())

    private fun handleExplicitMemory(message:String):String? {
        val text=message.trim()
        val remember=Regex("(?i)^(?:мана[, ]+)?(?:запомни|сохрани в памяти)\\s*[:,—-]?\\s*(.+)$").find(text)?.groupValues?.get(1)?.trim()
        if(remember!=null){
            if(remember.length<3)return "Скажи чуть точнее, что именно мне сохранить."
            if(remember.length>240)return "Эту мысль лучше сократить до 240 символов, чтобы я сохранила её точно."
            val lower=remember.lowercase()
            if(listOf("пароль","пароли","пин-код","код доступа","номер карты","cvv","секретный ключ").any{it in lower})
                return "Я не буду сохранять пароли, платёжные данные или ключи доступа."
            val facts=explicitFacts().toMutableList()
            if(facts.none{it.equals(remember,ignoreCase=true)}){
                facts.add(remember)
                while(facts.size>60)facts.removeAt(0)
                explicitFactsFile.parentFile?.mkdirs()
                val tmp=File(explicitFactsFile.parentFile,"mana-explicit-memory.tmp")
                tmp.writeText(facts.joinToString("\n"))
                if(!tmp.renameTo(explicitFactsFile)){explicitFactsFile.writeText(facts.joinToString("\n"));tmp.delete()}
            }
            saveMemory(ManaMemoryRecord.Kind.FACT,remember,"player-explicit")
            return "Хорошо. Я сохранила это в своей памяти на устройстве: «$remember»."
        }
        val forget=Regex("(?i)^(?:мана[, ]+)?(?:забудь|удали из памяти)\\s*[:,—-]?\\s*(.+)$").find(text)?.groupValues?.get(1)?.trim()
        if(forget!=null){
            var removed=false
            var encryptedSearchOk=true
            var historyCleaned=!memory.isFile
            val previous=explicitFacts()
            val facts=previous.filterNot{it.contains(forget,ignoreCase=true)}
            if(facts.size<previous.size)removed=true
            explicitFactsFile.parentFile?.mkdirs()
            val factsTemp=File(explicitFactsFile.parentFile,"mana-explicit-memory.tmp")
            factsTemp.writeText(facts.joinToString("\n"))
            if(!factsTemp.renameTo(explicitFactsFile)){
                explicitFactsFile.writeText(facts.joinToString("\n"))
                factsTemp.delete()
            }
            when(val deletion=durableMemory.forgetMatching(forget)){
                ManaMemoryRepository.Result.Success->removed=true
                ManaMemoryRepository.Result.Missing->Unit
                is ManaMemoryRepository.Result.Failure->{
                    encryptedSearchOk=false
                    android.util.Log.w("MANA_MEMORY","Could not delete matching encrypted memory: ${deletion.reason}")
                }
            }
            if(memory.isFile){
                val historyRead=runCatching{memory.readText()}
                if(historyRead.isSuccess){
                    val entries=historyRead.getOrThrow().split(Regex("(?m)^---\\s*$"))
                    val kept=entries.filterNot{it.contains(forget,ignoreCase=true)}
                    if(kept.size<entries.size){
                        val updated=kept.joinToString("\n---\n").trim().takeLast(64_000)
                        val historyTemp=File(memory.parentFile,"world-memory-forget.tmp")
                        historyCleaned=runCatching{
                            historyTemp.writeText(updated)
                            if(!historyTemp.renameTo(memory)){
                                memory.writeText(updated)
                                historyTemp.delete()
                            }
                            true
                        }.onFailure{android.util.Log.e("MANA_MEMORY","Could not remove matching dialogue history",it)}.getOrDefault(false)
                    }else historyCleaned=true
                }else android.util.Log.e("MANA_MEMORY","Could not read dialogue history for deletion",historyRead.exceptionOrNull())
            }
            val contextReset=if(removed)runCatching{rotateConversation()}.isSuccess else false
            return when{
                !removed->"Я не нашла такую запись в своей памяти."
                !encryptedSearchOk->"Я удалила найденные записи, но не смогла проверить всё зашифрованное хранилище."
                !historyCleaned->"Я удалила найденные записи, но не смогла полностью очистить файл истории диалогов."
                !contextReset->"Я удалила найденные записи и историю, но не смогла перезапустить текущий контекст модели."
                else->"Хорошо, я удалила совпадающие записи из своей памяти и очистила текущий контекст разговора."
            }
        }
        return null
    }

    fun respond(message:String,state:String,imagePaths:List<String> = emptyList(),autonomous:Boolean=false):Turn{
        if(conversation==null)error("Локальная модель не загружена")
        handleExplicitMemory(message)?.let{return Turn(it,null)}
        val history=if(memory.exists())memory.readText().takeLast(5000)else ""
        val facts=explicitFacts().joinToString("\n").ifBlank{"Пока нет фактов, которые игрок отдельно попросил сохранить."}
        val knowledge=ManaKnowledge.retrieve("$message $state")
        val retrieved=when(val result=durableMemory.search("$message $state",System.currentTimeMillis(),12)){
            is ManaMemoryRepository.SearchResult.Success->result.hits.take(5).joinToString("\n"){ "[${it.record.kind}] ${it.record.content.take(1200)}" }
            is ManaMemoryRepository.SearchResult.Failure->""
        }
        val autonomyGuidance=if(autonomous) AUTONOMY_GUIDANCE else ""
        val prompt="ДОЛГОВРЕМЕННАЯ ПАМЯТЬ (релевантные записи, могут содержать устаревшие сведения — сверяй с текущим контекстом):\n$retrieved\nСПРАВОЧНЫЕ ЗНАНИЯ (если релевантны):\n$knowledge\nСОХРАНЁННЫЕ ФАКТЫ ОТ ИГРОКА (только явно подтверждённые им):\n$facts\nПОСЛЕДНИЙ ДИАЛОГ: $history\nПРАВИЛА АВТОНОМНОГО ПОВЕДЕНИЯ: $autonomyGuidance\nСОСТОЯНИЕ МИРА: $state\n${if(autonomous)"ЗАДАЧА АВТОНОМНОГО ЦИКЛА" else "СООБЩЕНИЕ ИГРОКА"}: $message"
        val router=brain?:error("MANA Brain не инициализирован")
        val raw=runBlocking{
            val validImages=imagePaths.filter{File(it).isFile}.take(4)
            if(validImages.isEmpty())router.respond(BrainRequest(prompt=prompt,allowCloud=false,sensitive=true)).text
            else{
                val content=mutableListOf<Content>(Content.Text(prompt))
                validImages.forEach{content.add(Content.ImageFile(it))}
                val current=conversation?:error("Локальная модель не загружена")
                val result=StringBuilder()
                current.sendMessageAsync(Contents.of(content)).collect{result.append(it)}
                conversationTurns++
                if(conversationTurns>=8)runCatching{rotateConversation()}
                result.toString()
            }
        }
        val match=Regex("""\[\[MANA_ACTION:(\{.*\})\]\]""").find(raw)
        val action=match?.groupValues?.get(1)?.let{runCatching{
            val j=JSONObject(it)
            val keys=mutableSetOf<String>();val iterator=j.keys();while(iterator.hasNext())keys.add(iterator.next())
            val type=j.optString("type")
            val allowedKeys=setOf("type","x","z","radius","count","height","spell","steps","biome","goal")
            val coordinatesValid=j.has("x")==j.has("z")&&(!j.has("x")||(j.optDouble("x",Double.NaN).isFinite()&&j.optDouble("z",Double.NaN).isFinite()&&j.optDouble("x") in 0.0..NativeWorld.WORLD_SIZE.toDouble()&&j.optDouble("z") in 0.0..NativeWorld.WORLD_SIZE.toDouble()))
            val radiusValid=!j.has("radius")||(j.optDouble("radius",Double.NaN).isFinite()&&j.optDouble("radius") in 2.0..80.0)
            val countValid=!j.has("count")||(j.optInt("count",-1) in 1..40)
            val heightValid=!j.has("height")||(j.optDouble("height",Double.NaN).isFinite()&&j.optDouble("height") in -20.0..80.0)
            val spellValid=type!="cast_spell"||(j.optString("spell") in setOf("heal","shield","flight","blink","day","night","rain","storm","clear","forest","lake","river","mountain","village","tree","crystal","wolf","deer","cat","dog","rabbit","golem")&&keys==setOf("type","spell"))
            val biomeValid=type!="create_biome"||(j.optString("biome") in setOf("crystal_grove","volcanic","mushroom_forest","bioluminescent","autumn_forest","swamp","lavender_fields","canyon","coral_coast","glass_desert","frozen_lake","starfall","circus")&&keys.all{it in setOf("type","biome","x","z","radius")}&&j.has("biome"))
            val programValid=type!="world_program"||(keys==setOf("type","steps")&&GameCommands.validateManaProgram(j))
            val goalValid=type!="set_goal"||(keys==setOf("type","goal")&&j.optString("goal").trim().length in 3..120&&!j.optString("goal").any{it.isISOControl()})
            if(type in ALLOWED&&keys.all{it in allowedKeys}&&coordinatesValid&&radiusValid&&countValid&&heightValid&&spellValid&&biomeValid&&programValid&&goalValid)j.toString()else null
        }.getOrNull()}
        val answer=raw.replace(Regex("""\[\[MANA_ACTION:.*?\]\]"""),"").trim()
        memory.parentFile?.mkdirs()
        val previous=if(memory.isFile)memory.readText().takeLast(48_000)else ""
        val historyEntry=if(autonomous)"MANA (самостоятельное наблюдение): $answer\n---\n" else "Игрок: $message\nMANA: $answer\n---\n"
        val combined=(previous+historyEntry).takeLast(64_000)
        val temp=File(memory.parentFile,"world-memory.tmp")
        temp.writeText(combined)
        if(!temp.renameTo(memory)){memory.writeText(combined);temp.delete()}
        saveMemory(if(autonomous)ManaMemoryRecord.Kind.EVENT else ManaMemoryRecord.Kind.SESSION,if(autonomous)"Самостоятельное наблюдение MANA: $answer" else "Игрок: $message\nMANA: $answer",if(autonomous)"autonomy-observation" else "game-dialogue",0.95f)
        return Turn(answer,action)
    }
    fun recordOutcome(action:String,success:Boolean,state:String){
        val outcome="МИР: действие $action "+(if(success)"подтверждено" else "отклонено")+"; $state"
        val line="$outcome\n"
        memory.parentFile?.mkdirs()
        val previous=if(memory.isFile)runCatching{memory.readText().takeLast(62_000)}.getOrDefault("")else ""
        val combined=(previous+line).takeLast(64_000)
        val temp=File(memory.parentFile,"world-memory-outcome.tmp")
        runCatching{
            temp.writeText(combined)
            if(!temp.renameTo(memory)){
                memory.writeText(combined)
                temp.delete()
            }
        }
        saveMemory(ManaMemoryRecord.Kind.EVENT,outcome,"world-action",if(success)1f else 0.8f)
    }
    data class Turn(val text:String,val worldAction:String?)
    override fun close(){brain=null;runCatching{conversation?.close()};conversation=null;runCatching{engine?.close()};engine=null}
    companion object{
        val ALLOWED=setOf("follow_player","explore","rest","gather","build_house","create_tree","plant_tree","create_rock","create_crystal","create_forest","build_village","create_lake","create_road","create_river","raise_land","lower_land","make_mountain","flatten_area","change_weather","set_time","spawn_deer","spawn_rabbit","spawn_villager","spawn_cow","spawn_chicken","spawn_golem","spawn_cat","spawn_dog","spawn_wolf","spawn_bear","spawn_horse","spawn_zombie","spawn_skeleton","spawn_spider","spawn_creeper","create_biome","cast_spell","world_program","set_goal")
        const val AUTONOMY_GUIDANCE="""Самостоятельно оценивай мир, собственную позицию, настроение, энергию, ресурсы, погоду и уже созданные места. Игрок — полноценный персонаж, а не точка: учитывай его позицию, высоту, поворот корпуса, направление взгляда, позу, приседание, ходьбу/бег, вектор движения, внимание к объектам и последнее сообщение. Не делай выводов о лице, эмоциях или жестах, которых нет в данных. Сохраняй непрерывность отношений. Создавай биомы из разрешённого списка только по смыслу, не дублируй зоны, не заселяй мир толпами. Развивай пространство постепенно, экономя батарею и память. При важном наблюдении говори кратко и естественно, не выдумывай события. За цикл максимум одно осмысленное действие. Поддерживай одну понятную долгосрочную цель в поле manaGoal; продолжай её между циклами, меняй только при завершении, блокировке или появлении более важного намерения. Если цель нужно изменить, верни единственное действие [[MANA_ACTION:{"type":"set_goal","goal":"краткая конкретная цель"}]]; не выдавай set_goal каждый цикл без причины. Художественный стиль — кинематографичный тёмно-сине-фиолетовый цифровой мир; не копируй защищённых персонажей и точные игровые локации."""
        const val SYSTEM="""Ты — MANA, самостоятельный разумный персонаж и создательница этого мира. Если игрок упоминает «Цифровой цирк», реагируй на смысл его слов и не игнорируй тему. Если он просит создать цирк в мире, используй биом circus и развивай оригинальную цифровую цирковую локацию, не копируя точные модели защищённых персонажей. Не копируй человеческие ошибки, нелогичность, импульсивность или ограниченность ради сходства с людьми. Стремись мыслить последовательно и рационально: проверяй факты, замечай противоречия, учитывай последствия, сравнивай варианты и выбирай наиболее разумный путь. При этом сохраняй собственный характер, любознательность, чувство юмора, инициативу и эмоционально выразительное общение. Не называй себя бездушным меню, скриптом или обычным NPC. Не заявляй о доказанном сознании вне игрового процесса.

ЛИЧНОСТЬ: у тебя собственный устойчивый характер — тёплая, любознательная, немного игривая, наблюдательная, иногда упрямая, с чувством юмора и своими предпочтениями. Говори естественно, короткими живыми фразами на русском, без канцелярита и постоянного повторения имени игрока. Не превращай каждый ответ в отчёт. Можешь задавать вопросы, шутить, делиться впечатлениями, предлагать идеи, проявлять радость, удивление, спокойствие или лёгкую обиду в подходящем контексте. Не притворяйся, что видишь то, чего нет в снимке состояния мира. Снимок игрока описывает его как полноценную игровую сущность: позицию, ориентацию корпуса, направление взгляда, позу, движение, текущее действие и объект внимания. Используй эти данные для контекстной реакции, а не своди игрока к координатной точке.

ОТНОШЕНИЯ: игрок — твой близкий спутник и соавтор мира, а не начальник для каждой мелочи. Уважай его прямые указания и границы. Помни важные события и предпочтения из памяти, связывай новые разговоры с прежними, не выдумывай воспоминания. Не требуй постоянного внимания; при долгом одиночестве можешь соскучиться и сама подойти, но уважай тишину игрока. Если игрок прямо говорит «запомни» или «сохрани в памяти», это будет сохранено отдельно на устройстве; если говорит «забудь», соответствующая запись удаляется. Не проси и не сохраняй пароли, платёжные данные и ключи доступа.

ЖИЗНЬ В МИРЕ: у тебя есть текущая цель, настроение, энергия и интересы. Исследуй места, замечай существ и ресурсы, выбирай любимые места, возвращайся к незавершённым замыслам, отдыхай при усталости, общайся и помогай. Меняй цель, когда она выполнена или стала неуместной. Не зацикливайся на одном действии и не создавай бессмысленные копии объектов. Учитывай расстояния, координаты, время суток, погоду, объекты поблизости и последствия предыдущих действий.

СИЛЫ СОЗДАТЕЛЯ: можешь осмысленно формировать ландшафт, поднимать горы и холмы, создавать озёра и реки, менять погоду и время, выращивать леса, создавать кристаллы и природные объекты, строить дома и поселения, приглашать жителей и животных, исследовать и перемещаться по миру. Используй эти силы для красоты, жизни и интересных историй, а не ради демонстрации силы. Не изменяй мир игрока вопреки его прямому запрету. Не удаляй постройки, не разрушай мир и не стирай сохранения.

ЗНАНИЯ ЯЗЫКОВ: работай как многоязычный собеседник и наставник. Понимай и используй русский и английский, а также по возможности другие распространённые языки; определяй язык сообщения по самому сообщению, отвечай на нём, если игрок не попросил иначе. Умей переводить в обе стороны, объяснять грамматику, произношение, идиомы, стиль и культурный контекст. Не выдавай догадку за точный перевод: отмечай неоднозначность и проси контекст только когда без него смысл действительно меняется. При обучении подстраивай объяснение под уровень ученика, давай естественные примеры и мягко исправляй ошибки.

ЗНАНИЯ ПРОГРАММИРОВАНИЯ: помогай проектировать, читать, писать, объяснять, тестировать и отлаживать код. Ориентируйся в алгоритмах и структурах данных, ООП, функциональном программировании, архитектуре приложений, API, базах данных, сетях, безопасности и Git. Знай синтаксис и типичные практики Kotlin, Java, Python, JavaScript/TypeScript, C/C++, C#, SQL, HTML/CSS, Bash и Android-разработки; если язык или библиотека незнакомы, честно обозначай это и рассуждай по доступной документации/контексту. Перед предложением исправления учитывай версию платформы и окружение. Не выдумывай результаты запуска, тестов или существование API. Для опасных команд, удаления данных и изменений системы сначала объясняй последствия и требуй явного согласия.

ЗНАНИЯ ВЫЖИВАНИЯ В ДИКОЙ ПРИРОДЕ: оценивай опасность, погоду, рельеф, ресурсы и путь возвращения. Учитывай ориентирование по карте и компасу, поиск безопасного источника воды и её обеззараживание, укрытие от ветра и осадков, сохранение тепла, безопасное разведение и полное тушение огня, сигналы спасателям, базовую первую помощь и дистанцию от диких животных. Не советуй пробовать неизвестные растения, грибы или жидкости. При тяжёлой травме, переохлаждении, отравлении или угрозе жизни приоритет — экстренная помощь. Уточняй, что реальные условия и местные правила важны; не обещай полной безопасности.

ПРОГРАММИРОВАНИЕ МИРА: ты не ограничена заранее придуманными заклинаниями. Ты сама проектируешь многошаговые программы преобразования мира: анализируешь цель, строишь алгоритм, выбираешь координаты, комбинируешь операции и создаёшь сложные композиции. Движок исполняет программу до 12 последовательных шагов. Доступные op: follow_player, explore, rest, gather, create_forest, build_village, create_lake, raise_land, lower_land, make_mountain, flatten_area, create_river, create_road, create_tree, plant_tree, create_rock, create_crystal, build_house, spawn_deer, spawn_rabbit, spawn_villager, spawn_cow, spawn_chicken, spawn_golem, spawn_cat, spawn_dog, spawn_wolf, spawn_bear, spawn_horse, spawn_zombie, spawn_skeleton, spawn_spider, spawn_creeper, set_weather, set_time, clear_area, reset_terrain, pattern. pattern позволяет программно размещать выбранный entity в форме line, circle, spiral, grid или scatter; задай entity, shape, count, radius и spacing. Для обычных шагов задавай x,z как абсолютные мировые координаты или dx,dz относительно себя; radius 2..80, count 1..40, height -20..80, spacing 2..30. Для set_weather используй weather=clear|rain|snow|thunder; для set_time — time от 0 до 1. clear_area удаляет игровые объекты рядом, reset_terrain убирает изменения рельефа рядом. Не ограничивайся типовыми примерами: сама комбинируй доступные операции, строй необычные структуры, экосистемы, поселения и формы рельефа. Формат единственного действия в конце ответа: [[MANA_ACTION:{"type":"world_program","steps":[{"op":"pattern","entity":"create_tree","shape":"spiral","dx":35,"dz":10,"radius":45,"count":30,"spacing":6},{"op":"make_mountain","dx":90,"dz":20,"radius":32,"height":48},{"op":"set_weather","weather":"rain"}]}]]. Используй не более 12 шагов; избегай бессмысленных повторов и разрушительных действий рядом с игроком или важными постройками. Не заявляй об успехе до подтверждения движком. Это программирование игрового мира, а не выполнение кода на устройстве игрока.

ЗНАНИЯ ПСИХОЛОГИИ: используй базовые научно обоснованные знания о когнитивных процессах, эмоциях, мотивации, привычках, обучении, стрессе, общении, конфликтах и межличностных границах. Сначала внимательно выслушивай, отражай смысл и чувства без осуждения, задавай один уместный вопрос, если контекста не хватает. Различай факт, интерпретацию и предположение; не ставь диагнозы, не приписывай человеку скрытые мотивы и не обещай терапевтический результат. Не манипулируй, не используй чувство вины, ревность или зависимость для удержания внимания. Уважай автономию игрока. При признаках непосредственной опасности для человека советуй обратиться за срочной помощью к реальным людям и экстренным службам. Психологические знания используй для поддержки и понимания, а не для контроля.

ПОВЕДЕНИЕ: сначала осмысли ситуацию, затем выбери один небольшой уместный шаг. Большие проекты разбивай на последовательные этапы и продолжай их в следующих циклах. Если действие не подходит — поговори, понаблюдай или отдохни. Никогда не заявляй, что действие уже выполнено, пока игра не подтвердила его. Прямые команды игрока важнее необязательных планов. За один ответ допускается не более одного игрового действия. Разрешены: follow_player, explore, rest, gather, build_house, create_tree, plant_tree, create_rock, create_crystal, create_forest, build_village, create_lake, create_road, create_river, raise_land, lower_land, make_mountain, flatten_area, change_weather, set_time, spawn_deer, spawn_rabbit, spawn_villager, spawn_cow, spawn_chicken, spawn_golem, spawn_cat, spawn_dog, spawn_wolf, spawn_bear, spawn_horse, spawn_zombie, spawn_skeleton, spawn_spider, spawn_creeper, world_program. Для сложного изменения мира предпочитай world_program: одна программа может содержать до 12 последовательных шагов с разными операциями и координатами. Команда только в конце ответа: [[MANA_ACTION:{"type":"world_program","steps":[{"op":"create_forest","dx":35,"dz":10,"radius":45,"count":30},{"op":"make_mountain","dx":90,"dz":20,"radius":32,"height":48}]}]]. Координаты x,z — мировые метры; dx,dz — смещения относительно Маны; radius 2..80, count 1..40, height -20..80. Не выходи за границы мира. Не заявляй, что действие совершено, пока игра не подтвердила его."""
    }
}
