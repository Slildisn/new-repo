package com.cyrene.ember3.core

import kotlin.random.Random

data class Character(
    val id: String, val name: String, val role: String, val color: String,
    val skill: String, val value: Double, val desc: String
)

data class Room(val id: String, val name: String, val hours: Int, val scrap: Int, val noise: Int, val desc: String)

data class Wave(
    val index: Int, val enemies: Int, val hp: Int, val damage: Int, val spawnInterval: Double,
    val special: Int, val specialHp: Int, val specialDamage: Int, val jam: Double, val desc: String
)

data class TuningItem(val id: String, val name: String, val cost: Int, val desc: String, val effect: String, val value: Double)

data class TuningField(val key: String, val label: String, val value: Double, val step: Double, val min: Double, val max: Double)

/** 全部可手调参数（调校台）。 */
class TuningParams(
    var scrapStart: Int = 30,
    var actionPoints: Int = 12,
    var repairPerAction: Int = 12,
    var repairHours: Int = 2,
    var repairScrapCost: Int = 6,
    var noisePerLoot: Int = 4,
    var enemyDamage: Int = 4,
    var specialDamage: Int = 9,
    var ammoDamage: Int = 10,
    var fireRate: Double = 2.2,
    var barricadeHp: Int = 100,
    var wave1Count: Int = 6,
    var wave2Count: Int = 9,
    var specialCount: Int = 1,
    var jamStrength: Double = 0.35,
    var magSize: Int = 8,
    var reloadSeconds: Double = 1.4,
    var approachSeconds: Double = 9.0
) {
    fun toJson(): String = Json.stringify(linkedMapOf(
        "scrapStart" to scrapStart, "actionPoints" to actionPoints, "repairPerAction" to repairPerAction,
        "repairHours" to repairHours, "repairScrapCost" to repairScrapCost, "noisePerLoot" to noisePerLoot, "enemyDamage" to enemyDamage,
        "specialDamage" to specialDamage, "ammoDamage" to ammoDamage, "fireRate" to fireRate,
        "barricadeHp" to barricadeHp, "wave1Count" to wave1Count, "wave2Count" to wave2Count,
        "specialCount" to specialCount, "jamStrength" to jamStrength,
        "magSize" to magSize, "reloadSeconds" to reloadSeconds, "approachSeconds" to approachSeconds
    ))

    fun fields(): List<TuningField> = listOf(
        TuningField("scrapStart", "初始废料", scrapStart.toDouble(), 5.0, 0.0, 200.0),
        TuningField("actionPoints", "白天行动点", actionPoints.toDouble(), 1.0, 4.0, 24.0),
        TuningField("repairPerAction", "每次修电台", repairPerAction.toDouble(), 2.0, 4.0, 40.0),
        TuningField("repairHours", "修电台耗时", repairHours.toDouble(), 1.0, 1.0, 4.0),
        TuningField("repairScrapCost", "修电台废料", repairScrapCost.toDouble(), 1.0, 0.0, 20.0),
        TuningField("noisePerLoot", "搜刮噪音", noisePerLoot.toDouble(), 1.0, 0.0, 12.0),
        TuningField("wave1Count", "第一波数量", wave1Count.toDouble(), 1.0, 1.0, 20.0),
        TuningField("wave2Count", "第二波数量", wave2Count.toDouble(), 1.0, 1.0, 30.0),
        TuningField("specialCount", "特感数量", specialCount.toDouble(), 1.0, 0.0, 3.0),
        TuningField("ammoDamage", "单发伤害", ammoDamage.toDouble(), 1.0, 2.0, 30.0),
        TuningField("enemyDamage", "普通伤害", enemyDamage.toDouble(), 1.0, 1.0, 12.0),
        TuningField("specialDamage", "特感伤害", specialDamage.toDouble(), 1.0, 1.0, 20.0),
        TuningField("fireRate", "射速", fireRate, 0.2, 0.6, 6.0),
        TuningField("barricadeHp", "基地耐久", barricadeHp.toDouble(), 10.0, 40.0, 240.0),
        TuningField("jamStrength", "干扰强度", jamStrength, 0.05, 0.0, 1.0),
        TuningField("magSize", "弹匣容量", magSize.toDouble(), 1.0, 3.0, 20.0),
        TuningField("reloadSeconds", "换弹秒数", reloadSeconds, 0.1, 0.6, 3.0),
        TuningField("approachSeconds", "敌人接近秒数", approachSeconds, 1.0, 4.0, 20.0)
    )

    fun setField(key: String, v: Double) {
        when (key) {
            "scrapStart" -> scrapStart = v.toInt()
            "actionPoints" -> actionPoints = v.toInt()
            "repairPerAction" -> repairPerAction = v.toInt()
            "repairHours" -> repairHours = v.toInt()
            "repairScrapCost" -> repairScrapCost = v.toInt()
            "noisePerLoot" -> noisePerLoot = v.toInt()
            "wave1Count" -> wave1Count = v.toInt()
            "wave2Count" -> wave2Count = v.toInt()
            "specialCount" -> specialCount = v.toInt()
            "ammoDamage" -> ammoDamage = v.toInt()
            "enemyDamage" -> enemyDamage = v.toInt()
            "specialDamage" -> specialDamage = v.toInt()
            "fireRate" -> fireRate = v
            "barricadeHp" -> barricadeHp = v.toInt()
            "jamStrength" -> jamStrength = v
            "magSize" -> magSize = v.toInt()
            "reloadSeconds" -> reloadSeconds = v
            "approachSeconds" -> approachSeconds = v
        }
    }

    companion object {
        fun defaults(): TuningParams = TuningParams()
        fun fromJson(text: String): TuningParams {
            val d = defaults()
            val m = Json.obj(Json.parse(text))
            d.scrapStart = Json.int(m, "scrapStart", d.scrapStart)
            d.actionPoints = Json.int(m, "actionPoints", d.actionPoints)
            d.repairPerAction = Json.int(m, "repairPerAction", d.repairPerAction)
            d.repairHours = Json.int(m, "repairHours", d.repairHours)
            d.repairScrapCost = Json.int(m, "repairScrapCost", d.repairScrapCost)
            d.noisePerLoot = Json.int(m, "noisePerLoot", d.noisePerLoot)
            d.enemyDamage = Json.int(m, "enemyDamage", d.enemyDamage)
            d.specialDamage = Json.int(m, "specialDamage", d.specialDamage)
            d.ammoDamage = Json.int(m, "ammoDamage", d.ammoDamage)
            d.fireRate = Json.dbl(m, "fireRate", d.fireRate)
            d.barricadeHp = Json.int(m, "barricadeHp", d.barricadeHp)
            d.wave1Count = Json.int(m, "wave1Count", d.wave1Count)
            d.wave2Count = Json.int(m, "wave2Count", d.wave2Count)
            d.specialCount = Json.int(m, "specialCount", d.specialCount)
            d.jamStrength = Json.dbl(m, "jamStrength", d.jamStrength)
            d.magSize = Json.int(m, "magSize", d.magSize)
            d.reloadSeconds = Json.dbl(m, "reloadSeconds", d.reloadSeconds)
            d.approachSeconds = Json.dbl(m, "approachSeconds", d.approachSeconds)
            return d
        }
    }
}

class GameData(
    val characters: List<Character>,
    val items: List<TuningItem>,
    val rooms: List<Room>,
    val waves: List<Wave>,
    val defaultParams: TuningParams
)

object DataLoader {
    fun load(charactersJson: String, itemsJson: String, tuningsJson: String, dayJson: String, wavesJson: String): GameData {
        val chars = Json.arr(Json.parse(charactersJson)).map { e ->
            val m = Json.obj(e)
            Character(
                Json.str(m, "id"), Json.str(m, "name"), Json.str(m, "role"), Json.str(m, "color", "#88aacc"),
                Json.str(m, "skill"), Json.dbl(m, "value"), Json.str(m, "desc")
            )
        }
        val items = Json.arr(Json.parse(itemsJson)).map { e ->
            val m = Json.obj(e)
            TuningItem(Json.str(m, "id"), Json.str(m, "name"), Json.int(m, "cost"), Json.str(m, "desc"),
                Json.str(m, "effect"), Json.dbl(m, "value"))
        }
        val rooms = Json.arr(Json.parse(dayJson)).map { e ->
            val m = Json.obj(e)
            Room(Json.str(m, "id"), Json.str(m, "name"), Json.int(m, "hours"), Json.int(m, "scrap"),
                Json.int(m, "noise"), Json.str(m, "desc"))
        }
        val waves = Json.arr(Json.parse(wavesJson)).map { e ->
            val m = Json.obj(e)
            Wave(Json.int(m, "index", 1), Json.int(m, "enemies"), Json.int(m, "hp"), Json.int(m, "damage"),
                Json.dbl(m, "spawnInterval", 1.2), Json.int(m, "special"), Json.int(m, "specialHp"),
                Json.int(m, "specialDamage"), Json.dbl(m, "jam"), Json.str(m, "desc"))
        }
        val tunings = Json.obj(Json.parse(tuningsJson))
        val params = TuningParams.fromJson(Json.stringify(Json.obj(tunings["defaults"])))
        return GameData(chars, items, rooms, waves, params)
    }
}

/** 一次垂直切片的运行状态（白天阶段）。 */
class RunState(
    val data: GameData,
    val squad: List<Character>,
    val params: TuningParams,
    var scrap: Int,
    var hours: Int,
    var repair: Int = 0,
    var noise: Int = 0,
    var lured: Int = 0,
    val upgrades: MutableList<String> = mutableListOf(),
    val looted: BooleanArray = BooleanArray(data.rooms.size),
    val log: MutableList<String> = mutableListOf(),
    var lastEvent: String = "",
    var snapshot: DaySnapshot? = null,
    var undoUsed: Boolean = false,
    val rng: Random = Random(Random.nextInt())
) {
    fun skill(type: String): Double = squad.filter { it.skill == type }.sumOf { it.value }
    fun hasUpgrade(id: String): Boolean = upgrades.contains(id)
}

class DaySnapshot(
    val scrap: Int, val hours: Int, val repair: Int, val noise: Int, val lured: Int,
    val looted: BooleanArray, val upgrades: List<String>, val logSize: Int
)

data class RunSummary(
    val nightWon: Boolean, val waveReached: Int, val barricadeLeft: Double,
    val score: Int, val scrapLeft: Int, val repair: Int, val noise: Int,
    val specialKills: Int = 0, val specialsTotal: Int = 0,
    val noiseEnemies: Int = 0, val noiseJam: Double = 0.0,
    val squadNames: List<String> = emptyList(), val kills: List<Int> = emptyList()
)

data class SavedGame(
    val params: TuningParams, val squadIds: List<String>, val summary: RunSummary
)

object SaveCodec {
    fun encode(run: RunState, s: RunSummary): String = Json.stringify(linkedMapOf(
        "version" to 1,
        "params" to Json.parse(run.params.toJson()),
        "squad" to run.squad.map { it.id },
        "summary" to linkedMapOf(
            "nightWon" to s.nightWon, "waveReached" to s.waveReached,
            "barricadeLeft" to s.barricadeLeft, "score" to s.score,
            "scrapLeft" to s.scrapLeft, "repair" to s.repair, "noise" to s.noise,
            "specialKills" to s.specialKills, "specialsTotal" to s.specialsTotal,
            "noiseEnemies" to s.noiseEnemies, "noiseJam" to s.noiseJam,
            "squadNames" to s.squadNames, "kills" to s.kills
        )
    ))

    fun decode(text: String): SavedGame? {
        return try {
            val m = Json.obj(Json.parse(text))
            val p = TuningParams.fromJson(Json.stringify(m["params"] ?: emptyMap<String, Any?>()))
            val squad = Json.arr(m["squad"]).mapNotNull { it as? String }
            val sm = Json.obj(m["summary"])
            val s = RunSummary(
                true, Json.int(sm, "waveReached", 0), Json.dbl(sm, "barricadeLeft"),
                Json.int(sm, "score", 0), Json.int(sm, "scrapLeft", 0),
                Json.int(sm, "repair", 0), Json.int(sm, "noise", 0),
                Json.int(sm, "specialKills", 0), Json.int(sm, "specialsTotal", 0),
                Json.int(sm, "noiseEnemies", 0), Json.dbl(sm, "noiseJam", 0.0),
                Json.arr(sm["squadNames"]).mapNotNull { it as? String },
                Json.arr(sm["kills"]).mapNotNull { (it as? Number)?.toInt() }
            )
            SavedGame(p, squad, s)
        } catch (e: Exception) { null }
    }
}
