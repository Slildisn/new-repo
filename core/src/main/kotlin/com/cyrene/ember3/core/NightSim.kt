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
    val airstrikeDamage: Double
)

/** 夜晚两波防守模拟，tick 驱动，可暂停。 */
class NightRun(val config: NightConfig) {
    val totalWaves: Int = config.waveCounts.size
    var waveIndex: Int = 0
        private set
    var waveTotal: Int = config.waveCounts[0]
        private set
    var spawned: Int = 0
        private set
    var aliveNormal: Int = 0
        private set
    var aliveSpecial: Int = 0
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

    private val normalHps = ArrayList<Double>()
    private val specialHps = ArrayList<Double>()
    private var spawnTimer = 0.3
    private var fireTimer = 0.0
    private var attackTimer = 2.5

    init {
        startWave(0)
    }

    private fun startWave(w: Int) {
        waveIndex = w
        waveTotal = config.waveCounts.getOrElse(w) { 0 }
        spawned = 0
        spawnTimer = 0.35
        jamming = if (w >= 1) config.jam else 0.0
        if (w == 1 && config.specialCount > 0) {
            repeat(config.specialCount) { specialHps.add(config.specialHp.toDouble()) }
        }
        message = if (w == 0) "第一波来袭" else "第二波：咆哮者出现，军方干扰启动"
    }

    private fun waveHp(w: Int): Double = config.waves.getOrElse(w) { config.waves.last() }.hp.toDouble()

    private fun spawnInterval(w: Int): Double =
        config.waves.getOrElse(w) { config.waves.last() }.spawnInterval

    private fun damageAll(amount: Double) {
        if (amount <= 0.0) return
        var left = amount
        // 先打特感
        var i = 0
        while (i < specialHps.size && left > 0) {
            val hp = specialHps[i]
            if (left >= hp) { left -= hp; specialHps.removeAt(i); killed++ } else { specialHps[i] = hp - left; left = 0.0 }
        }
        i = 0
        while (i < normalHps.size && left > 0) {
            val hp = normalHps[i]
            if (left >= hp) { left -= hp; normalHps.removeAt(i); killed++ } else { normalHps[i] = hp - left; left = 0.0 }
        }
        refreshAlive()
    }

    private fun targetDamage(amount: Double) {
        if (specialHps.isNotEmpty()) {
            val hp = specialHps[0]
            if (amount >= hp) { specialHps.removeAt(0); killed++ } else specialHps[0] = hp - amount
        } else if (normalHps.isNotEmpty()) {
            val hp = normalHps[0]
            if (amount >= hp) { normalHps.removeAt(0); killed++ } else normalHps[0] = hp - amount
        }
        refreshAlive()
    }

    private fun refreshAlive() {
        aliveNormal = normalHps.size
        aliveSpecial = specialHps.size
    }

    fun tick(dt: Float) {
        if (state != NightState.RUNNING) return
        if (dt <= 0f) return
        time += dt
        if (waveGap > 0.0) {
            waveGap -= dt
            if (waveGap <= 0.0) {
                waveGap = 0.0
                startWave(waveIndex + 1)
                return
            }
        }
        val w = waveIndex
        // 生成
        spawnTimer -= dt
        while (spawnTimer <= 0.0 && spawned < waveTotal) {
            normalHps.add(waveHp(w)); spawned++
            spawnTimer += spawnInterval(w)
        }
        refreshAlive()
        // 玩家开火
        fireTimer -= dt
        while (fireTimer <= 0.0 && (specialHps.isNotEmpty() || normalHps.isNotEmpty())) {
            targetDamage(config.ammoDamage)
            fireTimer += 1.0 / maxOf(0.2, config.fireRate)
        }
        if (specialHps.isEmpty() && normalHps.isEmpty()) {
            fireTimer = 0.0
        }
        // 敌人攻击
        attackTimer -= dt
        if (attackTimer <= 0.0 && (specialHps.isNotEmpty() || normalHps.isNotEmpty())) {
            attackTimer = 3.0
            val raw = specialHps.size * config.specialDamage + normalHps.size * config.enemyDamage
            barricade -= raw * (1.0 - config.damageReduction)
            if (barricade <= 0.0) {
                barricade = 0.0
                state = NightState.LOST
                message = "防线失守…"
                return
            }
        }
        // 波次结束判定
        if (spawned >= waveTotal && normalHps.isEmpty() && specialHps.isEmpty()) {
            if (attackTimer < 0.6) attackTimer = 0.6
            if (w >= totalWaves - 1) {
                state = NightState.WON
                message = "天亮了，防线守住了"
            } else if (waveGap <= 0.0) {
                waveGap = 1.6
                message = "短暂喘息…准备第二波"
            }
        }
    }

    /** 点击屏幕：集中火力，立即补一枪 80%。 */
    fun focusFire(): Boolean {
        if (state != NightState.RUNNING) return false
        if (specialHps.isEmpty() && normalHps.isEmpty()) return false
        targetDamage(config.ammoDamage * 0.8)
        return true
    }

    /** 电台修好才能呼叫空袭，干扰会削弱效果。 */
    fun callAirstrike(): Boolean {
        if (state != NightState.RUNNING) return false
        if (!airstrikeAvailable || airstrikeUsed) return false
        airstrikeUsed = true
        val dmg = config.airstrikeDamage * (1.0 - jamming)
        damageAll(dmg)
        message = "空袭支援抵达（干扰削弱 ${(jamming * 100).toInt()}%）"
        return true
    }
}
