package com.cyrene.ember3.core

enum class NightState { RUNNING, WON, LOST }

data class NightConfig(
    val waves: List<Wave>,
    val waveCounts: List<Int>,
    val specialCount: Int,
    val specialHp: Int,
    val specialDamage: Int,
    val enemyDamage: Int,
    val ammoDamage: Double,
    val fireRate: Double,
    val barricade: Double,
    val damageReduction: Double,
    val jam: Double,
    val airstrikeAvailable: Boolean,
    val airstrikeDamage: Double,
    val magSize: Int = 8,
    val reloadSeconds: Double = 1.4,
    val approachSeconds: Double = 9.0,
    val squadNames: List<String> = emptyList()
)

/** 单个敌人的只读视图（UI 用 lane 决定横向位置，progress 决定接近程度）。 */
data class EnemyInfo(
    val id: Int, val hp: Double, val maxHp: Double,
    val special: Boolean, val lane: Int, val progress: Float
)

/** 一次手动射击的结果（UI 用来出飘字/枪口火光）。 */
data class Shot(val targetId: Int, val damage: Double, val killed: Boolean, val ammoLeft: Int)

/**
 * 夜晚两波防守模拟（手动射击版）：
 * - 没有任何自动开火；只有 UI 调 shoot() 才会对敌人造成伤害。
 * - 敌人从不同 lane 接近，progress 到 1 后持续攻击基地，不点真的会掉耐久。
 * - 弹匣 / 换弹 / 空袭全部由玩家手动触发。
 */
class NightRun(val config: NightConfig) {
    private data class Enemy(
        var id: Int, var hp: Double, val maxHp: Double, val special: Boolean,
        val lane: Int, var progress: Float = 0f, var nextAttack: Double = 0.6
    )

    val totalWaves: Int = config.waveCounts.size
    var waveIndex: Int = 0
        private set
    var waveTotal: Int = config.waveCounts[0]
        private set
    var spawned: Int = 0
        private set
    var barricade: Double = config.barricade
        private set
    val barricadeMax: Double = config.barricade
    var state: NightState = NightState.RUNNING
        private set
    var jamming: Double = 0.0
        private set
    var airstrikeAvailable: Boolean = config.airstrikeAvailable
    var airstrikeUsed: Boolean = false
        private set
    var message: String = ""
        private set
    var time: Double = 0.0
        private set
    var killed: Int = 0
        private set
    var waveGap: Double = 0.0
        private set

    var ammo: Int = config.magSize
        private set
    val ammoMax: Int = config.magSize
    var reloading: Boolean = false
        private set
    var reloadLeft: Double = 0.0
        private set

    private val list = ArrayList<Enemy>()
    private var nextEnemyId = 1
    private var spawnTimer = 0.3
    private var attackTimer = 1.0
    private var specialSpawned = 0
    var specialKills: Int = 0
        private set
    val specialTotal: Int = config.specialCount
    val killsBySlot: IntArray = IntArray(maxOf(1, config.squadNames.size))

    val aliveNormal: Int get() = list.count { !it.special }
    val aliveSpecial: Int get() = list.count { it.special }

    /** UI 每帧读取的敌人快照。 */
    val enemies: List<EnemyInfo>
        get() = list.map { EnemyInfo(it.id, it.hp, it.maxHp, it.special, it.lane, it.progress) }

    init {
        startWave(0)
    }

    private fun startWave(w: Int) {
        waveIndex = w
        waveTotal = config.waveCounts.getOrElse(w) { 0 }
        spawned = 0
        spawnTimer = 0.35
        jamming = if (w >= 1) config.jam else 0.0
        specialSpawned = 0
        message = if (w == 0) "第一波来袭 · 点击敌人开火" else "第二波：咆哮者出现，军方干扰启动"
    }

    private fun waveHp(w: Int): Double = config.waves.getOrElse(w) { config.waves.last() }.hp.toDouble()

    private fun spawnInterval(w: Int): Double =
        config.waves.getOrElse(w) { config.waves.last() }.spawnInterval

    private fun addEnemy(special: Boolean) {
        val lane = (nextEnemyId + waveIndex * 2) % 5
        val hp = if (special) config.specialHp.toDouble() else waveHp(waveIndex)
        list.add(Enemy(nextEnemyId++, hp, hp, special, lane))
    }

    private fun recordKill(e: Enemy) {
        if (e.special) specialKills++
        killsBySlot[killed % killsBySlot.size]++
        killed++
    }

    private fun damageAll(amount: Double) {
        if (amount <= 0.0) return
        val it = list.iterator()
        while (it.hasNext()) {
            val e = it.next()
            e.hp -= amount
            if (e.hp <= 0.0) {
                it.remove(); recordKill(e)
            }
        }
    }

    fun tick(dt: Float) {
        if (state != NightState.RUNNING || dt <= 0f) return
        time += dt
        val d = dt.toDouble()
        if (reloading) {
            reloadLeft -= d
            if (reloadLeft <= 0.0) {
                reloading = false
                reloadLeft = 0.0
                ammo = ammoMax
                message = "装填完毕"
            }
        }
        if (waveGap > 0.0) {
            waveGap -= d
            if (waveGap <= 0.0) {
                waveGap = 0.0
                startWave(waveIndex + 1)
                return
            }
        }
        val w = waveIndex
        // 生成敌人（第 2 波先放出特感，方便玩家看到并优先处理）
        if (w == 1 && specialSpawned < config.specialCount && spawned == 0) {
            while (specialSpawned < config.specialCount) { addEnemy(true); specialSpawned++ }
        }
        spawnTimer -= d
        while (spawnTimer <= 0.0 && spawned < waveTotal) {
            addEnemy(false); spawned++
            spawnTimer += spawnInterval(w)
        }
        // 接近
        val speed = 1.0 / maxOf(0.5, config.approachSeconds)
        for (e in list) {
            if (e.progress < 1f) {
                e.progress = (e.progress + (d * speed)).toFloat().coerceAtMost(1f)
            }
        }
        // 到达基地的敌人攻击
        attackTimer -= d
        if (attackTimer <= 0.0) {
            attackTimer = 1.0
            var dmg = 0.0
            for (e in list) {
                if (e.progress >= 1f) {
                    dmg += if (e.special) config.specialDamage.toDouble() else config.enemyDamage.toDouble()
                }
            }
            if (dmg > 0.0) {
                barricade -= dmg * (1.0 - config.damageReduction)
                if (barricade <= 0.0) {
                    barricade = 0.0
                    state = NightState.LOST
                    message = "防线失守…"
                    return
                }
            }
        }
        // 波次结束
        if (spawned >= waveTotal && list.isEmpty()) {
            if (w >= totalWaves - 1) {
                state = NightState.WON
                message = "天亮了，防线守住了"
            } else if (waveGap <= 0.0) {
                waveGap = 1.6
                message = "短暂喘息…准备第二波"
            }
        }
    }

    /** 最接近基地的敌人 id（点击空白瞄准区时打它）。 */
    fun frontmostId(): Int? = list.maxByOrNull { it.progress }?.id

    /**
     * 手动开火：targetId 为 UI 命中到的敌人 id；传 -1（或找不到）则打最靠前的敌人。
     * 返回 null 表示这一枪没打出去（换弹中 / 没子弹 / 没有目标）。
     */
    fun shoot(targetId: Int = -1): Shot? {
        if (state != NightState.RUNNING) return null
        if (reloading) { message = "换弹中…"; return null }
        if (ammo <= 0) { message = "弹匣空了 · 点「换弹」"; return null }
        if (list.isEmpty()) return null
        val target = list.firstOrNull { it.id == targetId } ?: list.maxByOrNull { it.progress } ?: return null
        val dmg = config.ammoDamage
        ammo--
        target.hp -= dmg
        var dead = false
        if (target.hp <= 0.0) {
            dead = true
            list.remove(target)
            recordKill(target)
        }
        if (ammo <= 0) message = "弹匣空了 · 点「换弹」"
        return Shot(target.id, dmg, dead, ammo)
    }

    fun reload(): Boolean {
        if (state != NightState.RUNNING) return false
        if (reloading || ammo >= ammoMax) return false
        reloading = true
        reloadLeft = config.reloadSeconds
        message = "换弹中…"
        return true
    }

    /** 电台修好才能呼叫空袭，干扰会削弱效果。 */
    fun callAirstrike(): Boolean {
        if (state != NightState.RUNNING) return false
        if (!airstrikeAvailable || airstrikeUsed) return false
        if (list.isEmpty()) return false
        airstrikeUsed = true
        val dmg = config.airstrikeDamage * (1.0 - jamming)
        damageAll(dmg)
        message = "空袭支援抵达（干扰削弱 ${(jamming * 100).toInt()}%）"
        return true
    }
}
