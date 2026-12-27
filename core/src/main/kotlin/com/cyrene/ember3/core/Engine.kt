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

    fun canLoot(run: RunState, idx: Int): Boolean =
        idx in run.looted.indices && !run.looted[idx] && run.hours >= run.data.rooms[idx].hours

    /** 返回获得废料；-1 表示不可搜刮。 */
    fun loot(run: RunState, idx: Int): Int {
        if (!canLoot(run, idx)) return -1
        val room = run.data.rooms[idx]
        run.hours -= room.hours
        val gain = lootScrap(run, room)
        run.scrap += gain
        run.noise += noisePerLoot(run)
        run.looted[idx] = true
        run.log.add("搜刮 ${room.name}：+${gain} 废料，噪音 +${noisePerLoot(run)}")
        return gain
    }

    fun canRepair(run: RunState): Boolean = run.hours >= run.params.repairHours && run.repair < 100

    /** 返回修电台进度增量；-1 表示不可修。 */
    fun repair(run: RunState): Int {
        if (!canRepair(run)) return -1
        run.hours -= run.params.repairHours
        val gain = repairGain(run)
        run.repair = minOf(100, run.repair + gain)
        run.log.add("修电台：进度 +${gain}（当前 ${run.repair}%）")
        return gain
    }

    fun startNight(run: RunState): NightRun {
        val w2 = run.data.waves.getOrNull(1) ?: run.data.waves.last()
        val jam = run.params.jamStrength * (1.0 - jamResist(run))
        val cfg = NightConfig(
            waves = run.data.waves,
            waveCounts = listOf(run.params.wave1Count, run.params.wave2Count),
            specialCount = run.params.specialCount,
            specialHp = w2.specialHp,
            specialDamage = run.params.specialDamage,
            enemyDamage = run.params.enemyDamage,
            ammoDamage = ammo(run),
            fireRate = run.params.fireRate,
            barricade = barricadeMax(run).toDouble(),
            damageReduction = damageReduction(run),
            jam = jam,
            airstrikeAvailable = run.repair >= 100,
            airstrikeDamage = 200.0
        )
        return NightRun(cfg)
    }

    fun summary(run: RunState, night: NightRun): RunSummary {
        val won = night.state == NightState.WON
        val waveReached = night.waveIndex + 1
        val score = run.scrap + run.repair * 2 + (if (won) (night.barricade.toInt() * 2 + 40) else 0) + waveReached * 10
        return RunSummary(won, waveReached, night.barricade, score, run.scrap, run.repair, run.noise)
    }
}
