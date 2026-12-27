package com.cyrene.ember3.core

/** 白天阶段规则（纯逻辑，无 Android 依赖）。 */
object Engine {
    fun startRun(squad: List<Character>, params: TuningParams, data: GameData): RunState {
        val bonusHours = squad.filter { it.skill == "action_bonus" }.sumOf { it.value }.toInt()
        val st = RunState(data, squad, params, params.scrapStart, params.actionPoints + bonusHours)
        st.log.add("小队出发：" + squad.joinToString("、") { it.name })
        return st
    }

    fun noisePerLoot(run: RunState): Int {
        val sil = if (run.hasUpgrade("silence")) 2 else 0
        return maxOf(0, run.params.noisePerLoot - sil)
    }

    fun repairGain(run: RunState): Int {
        val base = run.params.repairPerAction * (1.0 + run.skill("repair_bonus")) + (if (run.hasUpgrade("radioamp")) 12 else 0)
        return base.toInt()
    }

    fun lootScrap(run: RunState, room: Room): Int = (room.scrap * (1.0 + run.skill("loot_bonus"))).toInt()

    fun barricadeMax(run: RunState): Int = run.params.barricadeHp + (if (run.hasUpgrade("grid")) 30 else 0)

    fun ammo(run: RunState): Double = run.params.ammoDamage * (1.0 + (if (run.hasUpgrade("ammo")) 0.25 else 0.0))

    fun damageReduction(run: RunState): Double = run.skill("damage_reduction")

    fun jamResist(run: RunState): Double = run.skill("jam_resist")

    fun canBuy(run: RunState, item: TuningItem): Boolean =
        run.upgrades.size < 2 && !run.hasUpgrade(item.id) && run.scrap >= item.cost

    fun buy(run: RunState, item: TuningItem): Boolean {
        if (!canBuy(run, item)) return false
        run.scrap -= item.cost
        run.upgrades.add(item.id)
        run.log.add("调校台购买：${item.name}")
        return true
    }

    fun canLoot(run: RunState, idx: Int, deep: Boolean = false): Boolean =
        idx in run.looted.indices && !run.looted[idx] && run.hours >= run.data.rooms[idx].hours

    /**
     * 搜刮。deep=false 快搜：基础物资、基础噪音；
     * deep=true 深挖：物资 +50%，噪音翻倍，且 +1「引怪」（今晚第二波多 1 只敌人）。
     * 返回获得废料；-1 表示不可搜刮。
     */
    fun loot(run: RunState, idx: Int, deep: Boolean = false): Int {
        if (!canLoot(run, idx, deep)) return -1
        takeSnapshot(run)
        val room = run.data.rooms[idx]
        run.hours -= room.hours
        val base = lootScrap(run, room)
        val gain = if (deep) base * 3 / 2 else base
        val noiseAdd = noisePerLoot(run) * (if (deep) 2 else 1)
        run.scrap += gain
        run.noise += noiseAdd
        if (deep) run.lured += 1
        run.looted[idx] = true
        run.log.add((if (deep) "深挖 " else "搜刮 ") + "${room.name}：+${gain} 废料，噪音 +${noiseAdd}" + (if (deep) "，引怪 +1" else ""))
        rollEvent(run)
        return gain
    }

    /** 噪音对夜晚的第二波额外敌人（含引怪）。 */
    fun expectedEnemyExtra(run: RunState): Int = run.lured + run.noise / 10

    /** 噪音引来的额外特感数量。 */
    fun expectedSpecialExtra(run: RunState): Int = run.noise / 40

    /** 噪音带来的额外军方干扰。 */
    fun expectedNoiseJam(run: RunState): Double = run.noise * 0.004

    /** 今晚额外敌人的简称（= expectedEnemyExtra）。 */
    fun expectedExtraEnemies(run: RunState): Int = expectedEnemyExtra(run)

    fun canRepair(run: RunState): Boolean =
        run.hours >= run.params.repairHours && run.repair < 100 && run.scrap >= run.params.repairScrapCost

    /** 返回修电台进度增量；-1 表示不可修（行动点/废料不足或已修满）。 */
    fun repair(run: RunState): Int {
        if (!canRepair(run)) return -1
        takeSnapshot(run)
        run.hours -= run.params.repairHours
        run.scrap -= run.params.repairScrapCost
        val gain = repairGain(run)
        run.repair = minOf(100, run.repair + gain)
        run.log.add("修电台：进度 +${gain}（当前 ${run.repair}%），废料 -${run.params.repairScrapCost}")
        rollEvent(run)
        return gain
    }

    private fun takeSnapshot(run: RunState) {
        run.snapshot = DaySnapshot(
            run.scrap, run.hours, run.repair, run.noise, run.lured,
            run.looted.copyOf(), run.upgrades.toList(), run.log.size
        )
    }

    /** 每次白天行动后的小事件（随机但由 run.rng 驱动，可复现）。 */
    private fun rollEvent(run: RunState) {
        val roll = run.rng.nextInt(100)
        when {
            roll < 12 -> {
                run.scrap += 3
                run.lastEvent = "事件：在杂物堆里翻到零件，废料 +3"
            }
            roll < 24 -> {
                run.noise += 2
                run.lastEvent = "事件：远处传来脚步声，噪音 +2"
            }
            roll < 32 -> {
                run.lured += 1
                run.noise += 1
                run.lastEvent = "事件：动静太大，引来了 1 只怪物，噪音 +1"
            }
            else -> run.lastEvent = "事件：暂时风平浪静"
        }
        run.log.add(run.lastEvent)
    }

    /** 反悔一次：撤销上一次白天行动（每局一次）。 */
    fun undo(run: RunState): Boolean {
        if (run.undoUsed) return false
        val sn = run.snapshot ?: return false
        run.scrap = sn.scrap
        run.hours = sn.hours
        run.repair = sn.repair
        run.noise = sn.noise
        run.lured = sn.lured
        System.arraycopy(sn.looted, 0, run.looted, 0, run.looted.size)
        run.upgrades.clear(); run.upgrades.addAll(sn.upgrades)
        while (run.log.size > sn.logSize) run.log.removeAt(run.log.size - 1)
        run.snapshot = null
        run.undoUsed = true
        run.lastEvent = "已撤销上一次行动（反悔机会已用完）"
        run.log.add(run.lastEvent)
        return true
    }

    fun startNight(run: RunState): NightRun {
        val w2 = run.data.waves.getOrNull(1) ?: run.data.waves.last()
        val jam = minOf(0.9, run.params.jamStrength * (1.0 - jamResist(run)) + expectedNoiseJam(run))
        val cfg = NightConfig(
            waves = run.data.waves,
            waveCounts = listOf(run.params.wave1Count, run.params.wave2Count + expectedEnemyExtra(run)),
            specialCount = run.params.specialCount + expectedSpecialExtra(run),
            specialHp = w2.specialHp,
            specialDamage = run.params.specialDamage,
            enemyDamage = run.params.enemyDamage,
            ammoDamage = ammo(run),
            fireRate = run.params.fireRate,
            barricade = barricadeMax(run).toDouble(),
            damageReduction = damageReduction(run),
            jam = jam,
            airstrikeAvailable = run.repair >= 100,
            airstrikeDamage = 200.0,
            magSize = run.params.magSize,
            reloadSeconds = run.params.reloadSeconds,
            approachSeconds = run.params.approachSeconds,
            squadNames = run.squad.map { it.name }
        )
        return NightRun(cfg)
    }

    fun summary(run: RunState, night: NightRun): RunSummary {
        val won = night.state == NightState.WON
        val waveReached = night.waveIndex + 1
        val score = run.scrap + run.repair * 2 + (if (won) (night.barricade.toInt() * 2 + 40) else 0) + waveReached * 10 + night.specialKills * 15
        return RunSummary(
            won, waveReached, night.barricade, score, run.scrap, run.repair, run.noise,
            specialKills = night.specialKills, specialsTotal = night.specialTotal,
            noiseEnemies = expectedEnemyExtra(run), noiseJam = expectedNoiseJam(run),
            squadNames = run.squad.map { it.name }, kills = night.killsBySlot.toList()
        )
    }
}
