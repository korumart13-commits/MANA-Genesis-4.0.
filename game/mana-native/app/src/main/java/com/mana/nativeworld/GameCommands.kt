package com.mana.nativeworld

import kotlin.math.sqrt
import kotlin.math.pow

object GameCommands {
    private const val HELP = "/tp x y z · /time day|night|set 0-24 · /weather clear|rain|snow|thunder · /difficulty peaceful|easy|normal|hard · /gamemode creative|survival · /gamerule keepInventory true|false · /spawnpoint · /setworldspawn · /locate village · /give id [n] · /god · /fly · /summon · /kill · /clear · /waypoint add|list|tp номер"

    private fun coordinate(raw:String,current:Float):Float {
        if(raw=="~")return current
        if(raw.startsWith("~"))return current+(raw.drop(1).toFloatOrNull()?:0f)
        return raw.toFloatOrNull()?:current
    }

    fun run(line:String,world:NativeWorld):String {
        val parts=line.trim().removePrefix("/").split(Regex("\\s+")).filter{it.isNotBlank()}
        if(parts.isEmpty())return ""
        when(parts[0].lowercase()){
            "help"->return HELP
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
                    "creative","март","1"->{world.enableCreativeMode(true);return "Творческий режим включён"}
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
