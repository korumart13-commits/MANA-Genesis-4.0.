package com.mana.nativeworld

import org.json.JSONObject

import kotlin.math.sqrt
import kotlin.math.pow

object GameCommands {
    private const val HELP = "/world status|generate|void · /tp x y z · /time day|night|set 0-24 · /weather clear|rain|snow|thunder · /difficulty peaceful|easy|normal|hard · /gamemode creative|survival · /gamerule keepInventory true|false · /spawnpoint · /setworldspawn · /locate village · /give id [n] · /god · /overlord · /heal · /checkpoint · /mana revive · /fly · /summon · /cast spell · /kill · /clear · /waypoint add|list|tp номер"

    private fun castSpell(args:List<String>,world:NativeWorld):String {
        if(args.isEmpty())return "Заклинания: heal, shield, flight, blink, day, night, rain, storm, clear, forest, lake, river, mountain, village, tree, crystal, wolf, deer, cat, dog, rabbit, golem"
        val name=args.joinToString("_").lowercase().replace(" ","_")
        if(name=="list")return "Доступные заклинания: heal, shield, flight, blink, day, night, rain, storm, clear, forest, lake, river, mountain, village, tree, crystal, wolf, deer, cat, dog, rabbit, golem"
        when(name){
            "heal","лечить","исцеление"->{world.health=20f;world.hunger=20f;return "Заклинание выполнено: восстановлены здоровье и сытость"}
            "shield","щит"->{world.godMode=true;return "Заклинание выполнено: защитный режим включён"}
            "flight","полёт","полет"->{val enabled=world.toggleFlight();return "Заклинание выполнено: полёт "+if(enabled)"включён" else "выключен"}
            "blink","телепорт"->{val x=(world.playerX-kotlin.math.sin(world.playerYaw)*18f).coerceIn(1f,NativeWorld.WORLD_SIZE-1f);val z=(world.playerZ-kotlin.math.cos(world.playerYaw)*18f).coerceIn(1f,NativeWorld.WORLD_SIZE-1f);world.teleport(x,world.height(x,z)+1f,z);return "Заклинание выполнено: короткое перемещение"}
            "day","sunrise","рассвет"->{world.dayTime=.72f;return "Заклинание выполнено: наступил рассвет"}
            "night","ночь"->{world.dayTime=.02f;return "Заклинание выполнено: наступила ночь"}
            "rain","дождь"->{world.weather="rain";return "Заклинание выполнено: пошёл дождь"}
            "storm","гроза"->{world.weather="thunder";return "Заклинание выполнено: началась гроза"}
            "clear","солнце"->{world.weather="clear";return "Заклинание выполнено: небо прояснилось"}
        }
        val action=when(name){
            "forest","лес"->"create_forest"
            "lake","озеро"->"create_lake"
            "river","река"->"create_river"
            "mountain","гора"->"make_mountain"
            "village","поселение"->"build_village"
            "tree","дерево"->"create_tree"
            "crystal","кристалл"->"create_crystal"
            "wolf","волк","summon_wolf"->"spawn_wolf"
            "deer","олень","summon_deer"->"spawn_deer"
            "cat","кошка","summon_cat"->"spawn_cat"
            "dog","собака","summon_dog"->"spawn_dog"
            "rabbit","кролик","summon_rabbit"->"spawn_rabbit"
            "golem","голем","summon_golem"->"spawn_golem"
            else->return "Неизвестное заклинание. Введи /cast list"
        }
        val params=org.json.JSONObject()
            .put("x",(world.playerX-kotlin.math.sin(world.playerYaw)*8f).coerceIn(1f,NativeWorld.WORLD_SIZE-1f))
            .put("z",(world.playerZ-kotlin.math.cos(world.playerYaw)*8f).coerceIn(1f,NativeWorld.WORLD_SIZE-1f))
            .put("radius",when(action){"create_forest"->28;"create_lake"->18;"create_river"->34;"make_mountain"->24;else->12})
            .put("count",when(action){"create_forest"->24;"build_village"->6;"create_river"->18;else->1})
            .put("height",26)
        return if(world.applyAction(action,params))"Заклинание выполнено: $name" else "Заклинание не сработало: рядом уже есть такой объект или действие сейчас недоступно"
    }

    private val programOps=setOf(
        "follow_player","explore","rest","gather","create_forest","build_village","create_lake",
        "raise_land","lower_land","make_mountain","flatten_area","create_river","create_road",
        "create_tree","plant_tree","create_rock","create_crystal","build_house","spawn_deer",
        "spawn_rabbit","spawn_villager","spawn_cow","spawn_chicken","spawn_golem","spawn_cat",
        "spawn_dog","spawn_wolf","spawn_bear","spawn_horse","spawn_zombie","spawn_skeleton",
        "spawn_spider","spawn_creeper","set_weather","set_time","pattern","clear_area","reset_terrain","restore_checkpoint"
    )
    private val programStepKeys=setOf("op","x","z","dx","dz","radius","count","height","weather","time","entity","shape","spacing")

    /** Validate a bounded, typed in-game program. No source code or reflection is executed. */
    fun validateManaProgram(program:JSONObject):Boolean {
        val steps=program.optJSONArray("steps")?:return false
        if(steps.length() !in 1..12)return false
        var destructiveCount=0
        var hasRestore=false
        for(i in 0 until steps.length()){
            val step=steps.optJSONObject(i)?:return false
            val keys=mutableSetOf<String>();val iterator=step.keys();while(iterator.hasNext())keys.add(iterator.next())
            if(keys.isEmpty()||!keys.all{it in programStepKeys})return false
            val op=step.optString("op")
            if(op=="clear_area"||op=="reset_terrain")destructiveCount++
            if(op=="restore_checkpoint")hasRestore=true
            if(op !in programOps)return false
            if(step.has("x")!=step.has("z")||step.has("dx")!=step.has("dz"))return false
            if(step.has("x")&&step.has("dx"))return false
            if(step.has("x")&&(!step.optDouble("x",Double.NaN).isFinite()||!step.optDouble("z",Double.NaN).isFinite()||step.optDouble("x") !in 1.0..(NativeWorld.WORLD_SIZE-1f).toDouble()||step.optDouble("z") !in 1.0..(NativeWorld.WORLD_SIZE-1f).toDouble()))return false
            if(step.has("dx")&&(!step.optDouble("dx",Double.NaN).isFinite()||!step.optDouble("dz",Double.NaN).isFinite()||step.optDouble("dx") !in -500.0..500.0||step.optDouble("dz") !in -500.0..500.0))return false
            if(step.has("radius")&&(!step.optDouble("radius",Double.NaN).isFinite()||step.optDouble("radius") !in 2.0..80.0))return false
            if(step.has("count")&&step.optInt("count",-1) !in 1..40)return false
            if(step.has("height")&&(!step.optDouble("height",Double.NaN).isFinite()||step.optDouble("height") !in -20.0..80.0))return false
            if(op=="pattern"&&step.optString("entity") !in setOf("create_tree","create_rock","create_crystal","build_house","create_road","create_lake","spawn_deer","spawn_rabbit","spawn_villager","spawn_cow","spawn_chicken","spawn_golem","spawn_cat","spawn_dog","spawn_wolf","spawn_bear","spawn_horse","spawn_zombie","spawn_skeleton","spawn_spider","spawn_creeper"))return false
            if(op=="pattern"&&step.optString("shape") !in setOf("line","circle","spiral","grid","scatter"))return false
            if(op=="pattern"&&(!step.has("count")||!step.has("radius")))return false
            if(step.has("spacing")&&(!step.optDouble("spacing",Double.NaN).isFinite()||step.optDouble("spacing") !in 2.0..30.0))return false
            if(op=="pattern"&&keys.any{it !in setOf("op","entity","shape","x","z","dx","dz","radius","count","spacing")})return false
            if(op in setOf("clear_area","reset_terrain")&&keys.any{it !in setOf("op","x","z","dx","dz","radius")})return false
            if(op=="restore_checkpoint"&&keys!=setOf("op"))return false
            if(op=="set_weather"&&step.optString("weather") !in setOf("clear","rain","snow","thunder"))return false
            if(op=="set_time"&&(!step.has("time")||!step.optDouble("time",Double.NaN).isFinite()||step.optDouble("time") !in 0.0..1.0))return false
            if(op=="set_weather"&&keys!=setOf("op","weather"))return false
            if(op=="set_time"&&keys!=setOf("op","time"))return false
        }
        if(destructiveCount>1||(hasRestore&&steps.length()!=1))return false
        return true
    }

    /** Interpret MANA-authored world instructions as a small domain-specific language. */
    fun executeManaProgram(program:JSONObject,world:NativeWorld):Boolean {
        if(!validateManaProgram(program))return false
        val steps=program.getJSONArray("steps")
        var completed=0
        var destructiveApplied=false
        for(i in 0 until steps.length()){
            val step=steps.getJSONObject(i)
            val op=step.getString("op")
            if(op=="set_weather"){
                if(world.manaEnergy<4f)break
                world.weather=step.getString("weather")
                world.manaEnergy=(world.manaEnergy-4f).coerceAtLeast(0f)
                completed++;continue
            }
            if(op=="set_time"){
                if(world.manaEnergy<2f)break
                world.dayTime=step.getDouble("time").toFloat().coerceIn(0f,.999f)
                world.manaEnergy=(world.manaEnergy-2f).coerceAtLeast(0f)
                completed++;continue
            }
            val x=if(step.has("x"))step.getDouble("x").toFloat() else if(step.has("dx"))(world.manaX+step.getDouble("dx").toFloat()).coerceIn(1f,NativeWorld.WORLD_SIZE-1f) else (world.manaX-kotlin.math.sin(world.manaYaw)*7f).coerceIn(1f,NativeWorld.WORLD_SIZE-1f)
            val z=if(step.has("z"))step.getDouble("z").toFloat() else if(step.has("dz"))(world.manaZ+step.getDouble("dz").toFloat()).coerceIn(1f,NativeWorld.WORLD_SIZE-1f) else (world.manaZ-kotlin.math.cos(world.manaYaw)*7f).coerceIn(1f,NativeWorld.WORLD_SIZE-1f)
            val radius=step.optDouble("radius",18.0).toFloat().coerceIn(2f,80f)
            val count=step.optInt("count",1).coerceIn(1,40)
            val height=step.optDouble("height",24.0).toFloat().coerceIn(-20f,80f)
            val ok=when(op){
                "clear_area"->world.clearAreaWithCheckpoint(x,z,radius)
                "reset_terrain"->world.resetTerrainWithCheckpoint(x,z,radius)
                "restore_checkpoint"->world.restoreLastEditCheckpoint()
                "pattern"->{
                    val entity=step.getString("entity")
                    val shape=step.getString("shape")
                    val spacing=step.optDouble("spacing",6.0).toFloat().coerceIn(2f,30f)
                    val rng=java.util.Random((x.toLong()*31L+z.toLong()*17L+world.day.toLong()*101L+i).toLong())
                    val positions=ArrayList<Pair<Float,Float>>(count)
                    for(n in 0 until count){
                        val angle=n*2.3999632f
                        val point=when(shape){
                            "line"->{val d=(n-(count-1)/2f)*spacing; x+kotlin.math.cos(world.manaYaw)*d to z+kotlin.math.sin(world.manaYaw)*d}
                            "circle"->{val a=2f*kotlin.math.PI.toFloat()*n/count; x+kotlin.math.cos(a)*radius to z+kotlin.math.sin(a)*radius}
                            "spiral"->{val r=radius*kotlin.math.sqrt((n+.5f)/count);x+kotlin.math.cos(angle)*r to z+kotlin.math.sin(angle)*r}
                            "grid"->{val cols=kotlin.math.ceil(kotlin.math.sqrt(count.toDouble())).toInt().coerceAtLeast(1);val d=(n%cols-(cols-1)/2f)*spacing;val e=(n/cols-(cols-1)/2f)*spacing;x+d to z+e}
                            else->{val a=rng.nextFloat()*2f*kotlin.math.PI.toFloat();val r=radius*kotlin.math.sqrt(rng.nextFloat());x+kotlin.math.cos(a)*r to z+kotlin.math.sin(a)*r}
                        }
                        positions.add(point.first.coerceIn(1f,NativeWorld.WORLD_SIZE-1f) to point.second.coerceIn(1f,NativeWorld.WORLD_SIZE-1f))
                    }
                    val unitCost=when{
                        entity.startsWith("spawn_")->4f
                        entity=="create_road"->2f
                        entity=="create_lake"->14f+spacing*.15f
                        else->3f
                    }
                    val totalCost=unitCost*count
                    if(world.manaEnergy<totalCost)false else{
                        world.worldCreated=true
                        if(entity=="create_lake"){
                            synchronized(world.terrainEdits){positions.forEach{(px,pz)->world.terrainEdits.add(TerrainEdit(px,pz,spacing,-4f))};world.terrainRevision++;world.refreshTerrainCache()}
                        }
                        synchronized(world.things){positions.forEach{(px,pz)->world.things.add(WorldThing(entity,px,pz,if(entity=="create_lake")spacing else 0f))}}
                        world.manaEnergy=(world.manaEnergy-totalCost).coerceAtLeast(0f)
                        true
                    }
                }
                else->world.applyAction(op,JSONObject().put("x",x).put("z",z).put("radius",radius).put("count",count).put("height",height))
            }
            if(ok){
                completed++
                if(op=="clear_area"||op=="reset_terrain")destructiveApplied=true
            }
        }
        val success=completed==steps.length()
        if(!success&&destructiveApplied)world.restoreLastEditCheckpoint()
        return success
    }

    private fun coordinate(raw:String,current:Float):Float {
        if(raw=="~")return current
        if(raw.startsWith("~"))return current+(raw.drop(1).toFloatOrNull()?:0f)
        return raw.toFloatOrNull()?:current
    }

    fun run(line:String,world:NativeWorld):String {
        val parts=line.trim().removePrefix("/").split(Regex("\\s+")).filter{it.isNotBlank()}
        if(parts.isEmpty())return ""
        when(parts[0].lowercase()){
            "cast","spell"->return castSpell(parts.drop(1),world)
            "help"->return HELP
            "world"->{
                when(parts.getOrNull(1)?.lowercase()){
                    "status"->return if(world.worldCreated)"Мир уже создан. MANA может продолжать его развивать." else "Пустое цифровое пространство. Мир ещё не создан."
                    "generate","create"->{if(!world.worldCreated){world.worldCreated=true;world.terrainRevision++};return "Генерация мира включена. Ландшафт будет создаваться по мере загрузки чанков."}
                    "void","reset"->{
                        world.resetWorldToVoid()
                        return "Мир очищен. Осталась только стартовая платформа."
                    }
                    else->return "Формат: /world status|generate|void"
                }
            }
            "tp"->{
                if(parts.size<4)return "Формат: /tp x y z"
                val x=coordinate(parts[1],world.playerX)
                val y=coordinate(parts[2],world.height(world.playerX,world.playerZ)+world.playerVertical)
                val z=coordinate(parts[3],world.playerZ)
                world.teleport(x,y,z);return "Телепортировано: %.0f %.0f %.0f".format(world.playerX,world.height(world.playerX,world.playerZ)+world.playerVertical,world.playerZ)
            }
            "time"->{
                if(parts.size<2)return "Формат: /time day|night|set 0-24"
                when(parts[1].lowercase()){
                    "day"->world.dayTime=.5f
                    "night"->world.dayTime=0f
                    "set"->{val hours=parts.getOrNull(2)?.toFloatOrNull()?:return "Укажи время от 0 до 24";world.dayTime=(hours/24f).coerceIn(0f,.999f)}
                    else->return "Формат: /time day|night|set 0-24"
                }
                return "Время изменено"
            }
            "weather"->{
                val mode=parts.getOrNull(1)?.lowercase()?:return "Формат: /weather clear|rain|snow|thunder"
                if(mode !in setOf("clear","rain","snow","thunder"))return "Неизвестная погода"
                world.weather=mode;return "Погода изменена: $mode"
            }
            "difficulty"->{
                val mode=parts.getOrNull(1)?.lowercase()?:return "Формат: /difficulty peaceful|easy|normal|hard"
                if(mode !in setOf("peaceful","easy","normal","hard"))return "Неизвестная сложность"
                world.difficulty=mode;return "Сложность: $mode"
            }
            "gamerule"->{
                if(parts.getOrNull(1)!="keepInventory")return "Доступно: /gamerule keepInventory true|false"
                val value=parts.getOrNull(2)?.toBooleanStrictOrNull()?:return "Укажи true или false"
                world.keepInventory=value;return "Сохранение инвентаря после смерти: $value"
            }
            "spawnpoint"->{world.setSpawnPoint();return "Точка возрождения установлена"}
            "setworldspawn"->{world.setSpawnPoint();return "Точка появления мира установлена"}
            "locate"->{
                val target=parts.getOrNull(1)?.lowercase()?:return "Формат: /locate village"
                if(target!="village")return "Пока доступно: village"
                val village=synchronized(world.things){world.things.filter{it.type=="build_house"}.minByOrNull{sqrt((it.x-world.playerX).pow(2)+(it.z-world.playerZ).pow(2))}}?:return "Посёлок ещё не найден"
                return "Ближайший дом: X ${village.x.toInt()}, Z ${village.z.toInt()}"
            }
            "gamemode"->{
                val mode=parts.getOrNull(1)?.lowercase()?:return "Формат: /gamemode creative|survival"
                when(mode){
                    "creative","маст","март","1"->{world.enableCreativeMode(true);return "Творческий режим включён"}
                    "survival","0"->{world.enableCreativeMode(false);world.flying=false;return "Режим выживания включён"}
                    else->return "Неизвестный режим"
                }
            }
            "give"->{
                val id=parts.getOrNull(1)?.lowercase()?:return "Формат: /give id [количество]"
                if(id !in world.inventory)return "Нет такого предмета: $id"
                val count=(parts.getOrNull(2)?.toIntOrNull()?:1).coerceIn(1,999)
                world.inventory[id]=(world.inventory[id]?:0)+count
                return "Выдано: $id ×$count"
            }
            "god"->{world.godMode=!world.godMode;return "Бессмертие: "+if(world.godMode)"включено" else "выключено"}
            "overlord"->{world.overlordMode=!world.overlordMode;if(world.overlordMode){world.health=20f;world.hunger=20f;world.stamina=20f};return "Режим бессмертного Повелителя: "+if(world.overlordMode)"ВКЛЮЧЁН — неуязвимость и сила трёх ударов" else "выключен"}
            "heal"->{world.health=20f;world.hunger=20f;world.stamina=20f;return "Здоровье, сытость и выносливость восстановлены"}
            "checkpoint"->{world.addWaypoint("Точка сохранения");world.setSpawnPoint();return "Точка сохранения создана и назначена точкой возрождения"}
            "mana"->{if(parts.getOrNull(1)?.lowercase()=="revive")return world.reviveMana();return "Формат: /mana revive"}
            "fly"->{val enabled=world.toggleFlight();return "Полёт: "+if(enabled)"включён" else "выключен"}
            "summon"->{
                val kind=parts.getOrNull(1)?.lowercase()?:return "Формат: /summon cow|chicken|golem|villager"
                val type=if(kind.startsWith("spawn_"))kind else "spawn_$kind"
                if(type !in setOf("spawn_cow","spawn_chicken","spawn_golem","spawn_villager","spawn_deer","spawn_rabbit","spawn_cat","spawn_dog","spawn_horse","spawn_wolf","spawn_bear","spawn_zombie","spawn_skeleton","spawn_spider","spawn_creeper"))return "Неизвестное существо"
                val x=(world.playerX-kotlin.math.sin(world.playerYaw)*4f).coerceIn(1f,NativeWorld.WORLD_SIZE-1f)
                val z=(world.playerZ-kotlin.math.cos(world.playerYaw)*4f).coerceIn(1f,NativeWorld.WORLD_SIZE-1f)
                synchronized(world.things){world.things.add(WorldThing(type,x,z))}
                return "Создано: $kind"
            }
            "kill"->{
                val target=synchronized(world.things){world.things.filter{it.type.startsWith("spawn_")}.minByOrNull{sqrt((it.x-world.playerX)*(it.x-world.playerX)+(it.z-world.playerZ)*(it.z-world.playerZ))}}
                    ?:return "Рядом нет существ"
                val distance=sqrt((target.x-world.playerX)*(target.x-world.playerX)+(target.z-world.playerZ)*(target.z-world.playerZ))
                if(distance>6f)return "Подойди ближе к существу"
                synchronized(world.things){world.things.remove(target)}
                return "Существо убрано"
            }
            "clear"->{world.inventory.keys.forEach{world.inventory[it]=0};return "Рюкзак очищен"}
            "waypoint"->{
                when(parts.getOrNull(1)?.lowercase()){
                    "add"->{val name=parts.drop(2).joinToString(" ").ifBlank{"Точка ${world.waypoints.size+1}"};world.addWaypoint(name);return "Точка сохранена: $name"}
                    "list"->{return if(world.waypoints.isEmpty())"Точек пока нет" else world.waypoints.mapIndexed{i,p->"${i+1}. ${p.name} (${p.x.toInt()}, ${p.z.toInt()})"}.joinToString("\n")}
                    "tp"->{val index=(parts.getOrNull(2)?.toIntOrNull()?:0)-1;return if(world.teleportWaypoint(index))"Телепорт к точке ${index+1}" else "Нет такой точки"}
                    else->return "Формат: /waypoint add [имя] | list | tp номер"
                }
            }
        }
        return "Неизвестная команда. /help"
    }
}

/** Small offline reference library; retrieval is bounded for the on-device model. */
object ManaKnowledge {
    private val topics=listOf(
        "survival" to """ВЫЖИВАНИЕ В ДИКОЙ ПРИРОДЕ
Главное правило: безопасность важнее добычи и героизма. Сначала остановись, оцени опасности, погоду, силы, травмы и возможность вернуться. Сообщи близким маршрут и время возвращения заранее; в незнакомой местности не уходи один без подготовки.
ОРИЕНТИРОВАНИЕ: карта и компас надёжнее телефона без связи. Отмечай точку старта, ориентиры и обратный маршрут; не пересекай опасные реки и не выходи на тонкий лёд. При потере ориентировки остановись, укройся и подай заметный сигнал, вместо хаотичного блуждания.
ВОДА: предпочитай проверенный источник. Прозрачность не означает безопасность. Воду из природного источника фильтруй от частиц и кипяти; кипячение — надёжный базовый способ обеззараживания от многих возбудителей. Химические загрязнители и морскую воду кипячение не удаляет. Не пей неизвестные жидкости и не ешь неизвестные растения или грибы.
УКРЫТИЕ И ТЕПЛО: защити себя от ветра, осадков и контакта с холодной землёй; сохраняй сухими базовые слои одежды. При холоде утепляйся постепенно, согревай туловище, избегай перегрева и пота. Намокание и ветер резко повышают риск переохлаждения.
ОГОНЬ: разводи только там, где это разрешено и безопасно; очисти площадку, держи воду/средство тушения рядом, не оставляй огонь без присмотра и полностью погаси угли. Не разводи огонь в закрытом помещении или палатке из-за угарного газа.
ПЕРВАЯ ПОМОЩЬ: сильное кровотечение — прямое непрерывное давление на рану и срочная помощь; подозрение на перелом — не выпрямлять конечность, обездвижить в найденном положении; при тяжёлом переохлаждении — бережно укрыть и вызвать экстренную помощь, не растирать и не согревать резко. При потере сознания, затруднённом дыхании, тяжёлой травме или отравлении — экстренные службы.
ЖИВОТНЫЕ И РАСТЕНИЯ: не приближайся, не корми и не загоняй диких животных; оставь им путь отхода. Избегай контакта с неизвестными грибами, ягодами и растениями. Учитывай местные правила, сезон, клещей и риск заражения.
ПЛАН: укрытие от непогоды, безопасная вода, тепло, сигнализация и возвращение/спасение — приоритеты. Не выдавай общие советы за гарантию безопасности: условия и местные рекомендации имеют значение.""",
        "spells" to """ПРОГРАММНОЕ КОЛДОВСТВО В ИГРОВОМ МИРЕ
Здесь «заклинание» — это понятная команда к безопасной игровой функции, а не произвольное выполнение кода. Не исполняй Kotlin, JavaScript, shell или строки через eval. Используй только белый список игровых действий и проверяй параметры.
ФОРМАТ: /cast ИМЯ. Справка: /cast list. Примеры: /cast forest, /cast lake, /cast mountain, /cast village, /cast wolf, /cast storm, /cast sunrise, /cast heal, /cast blink.
ПРОГРАММНОЕ МЫШЛЕНИЕ: заклинание можно описывать как алгоритм: входные параметры (цель, радиус, количество), проверки (границы мира, повтор объекта, доступность режима), действие (вызов конкретной функции мира), результат (подтверждение или понятная ошибка). Сначала проверяй допустимость и стоимость действия; не сообщай об успехе, пока движок его не подтвердил.
КОМАНДЫ МИРА: /time day|night|set N, /weather clear|rain|snow|thunder, /summon wolf, /tp x y z, /gamemode creative|survival. Они работают через игровые команды, не являются системными командами Android.
ОГРАНИЧЕНИЯ: нельзя вызывать несуществующие API, удалять сохранения, менять файлы устройства или выполнять произвольный код. Для новых заклинаний сначала требуется отдельная реализация и тест; не притворяйся, что неизвестная команда сработала.""",
        "programming" to """ОСНОВЫ ПРОГРАММИРОВАНИЯ ДЛЯ СОЗДАНИЯ ИГРОВЫХ МЕХАНИК
Алгоритм — конечная последовательность шагов; условие if выбирает ветку; цикл повторяет действие с ограничением; функция принимает параметры и возвращает результат. Проверяй входные значения, границы массива/мира, пустые данные и ошибки.
Для игрового сценария разделяй: намерение, проверку прав/режима, проверку ресурсов и расстояния, изменение состояния мира, сохранение, сообщение игроку. Не смешивай текстовое описание с реальным исполнением.
Псевдокод заклинания: если цель внутри мира и нет дубликата, вызвать разрешённое действие; иначе вернуть причину отказа. Ограничивай число создаваемых объектов и радиус воздействия, чтобы не перегрузить устройство."""
    )
    fun retrieve(query:String,maxChars:Int=3800):String {
        val words=Regex("[\\p{L}\\p{N}]{3,}").findAll(query.lowercase()).map{it.value}.toSet()
        val ranked=topics.map{(id,body)->
            val bodyWords=Regex("[\\p{L}\\p{N}]{3,}").findAll(body.lowercase()).map{it.value}.toSet()
            val score=words.count{it in bodyWords} + when(id){
                "survival"->if(listOf("выж","лес","вода","огонь","укрыт","ориентир","холод","животн").any{it in query.lowercase()})8 else 0
                "spells"->if(listOf("заклин","колдов","spell","cast","маг","закод","скрипт").any{it in query.lowercase()})10 else 0
                else->if(listOf("код","программ","алгоритм","функц","скрипт").any{it in query.lowercase()})5 else 0
            }
            id to score
        }.filter{it.second>0}.sortedByDescending{it.second}.take(2)
        if(ranked.isEmpty())return ""
        val out=StringBuilder("ЛОКАЛЬНАЯ СПРАВОЧНАЯ ПАМЯТЬ MANA (используй только подходящие сведения; отмечай неопределённость):\n")
        for((id,_) in ranked){val body=topics.first{it.first==id}.second;val remaining=maxChars-out.length;if(remaining<=0)break;out.append(body.take(remaining)).append("\n\n")}
        return out.toString().take(maxChars)
    }
}
