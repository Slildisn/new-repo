package com.cyrene.ember3

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.cyrene.ember3.core.Engine
import com.cyrene.ember3.core.NightState
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

// ==========================================================================
// 公共文案 / 小工具
//
// 说明：所有屏幕的「整屏背景」（渐变/主题柔光/星空/暗角/夜晚远景与防线）由
// GameView.drawFullBackground() 与 drawNightWide() 在 View 坐标里铺满全屏，
// 本文件只画 16:9 舞台内的前景（卡片/文字/按钮/敌人/特效/HUD）；舞台内不再画
// 不透明底色，因此 20:9 两侧不会出现黑边或接缝。
// ==========================================================================

private fun skillTag(skill: String): String = when (skill) {
    "repair_bonus" -> "白天 · 修电台"
    "action_bonus" -> "白天 · 行动点"
    "damage_reduction" -> "夜晚 · 减伤"
    "jam_resist" -> "夜晚 · 抗干扰"
    "loot_bonus" -> "白天 · 搜刮"
    else -> "被动"
}

private fun skillFlavor(skill: String): String = when (skill) {
    "repair_bonus" -> "修电台更快，更早把进度推到 100% 解锁空袭"
    "action_bonus" -> "白天多 2 小时，能多搜一间房或多修一次"
    "damage_reduction" -> "夜间基地受到的伤害降低，守得更久"
    "jam_resist" -> "第二波干扰减弱，电台与空袭更可靠"
    "loot_bonus" -> "搜刮废料更多，调校台更从容"
    else -> "在白天与夜晚提供被动加成"
}

private fun winLabel(won: Boolean): String = if (won) "守夜成功" else "守夜失败"

private fun clockText(seconds: Double): String {
    val s = maxOf(0, seconds.toInt())
    return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
}

/** 比例条用的颜色：绿 → 金 → 红。 */
private fun hpColor(frac: Float): Int = when {
    frac > 0.5f -> Palette.GREEN
    frac > 0.25f -> Palette.GOLD
    else -> Palette.RED
}

/** 通用返回按钮（绘制 + 登记命中）。 */
private fun GameView.drawBackButton(
    c: Canvas, id: String, label: String,
    x: Float = 1132f, y: Float = 34f, w: Float = 108f, h: Float = 40f
) {
    val r = RectF(x, y, x + w, y + h)
    Ui.smallButton(c, r, label, pressed = pressedId == id)
    hit(id, r)
}

// ==========================================================================
// TITLE 标题
// ==========================================================================

fun GameView.drawTitle(c: Canvas) {
    // 舞台内只保留少量金色余烬；星点/渐变/光晕/暗角由全屏背景负责
    for (i in 0 until 24) {
        val x = 80f + Ui.hash01(i, 2.3f) * 1120f
        val y = 96f + Ui.hash01(i, 6.7f) * 560f
        val r = 1.2f + (i % 3) * 0.7f
        val a = 0.13f + (i % 4) * 0.05f
        Ui.circle(c, x, y, r, Ui.alpha(if (i % 3 == 0) Palette.PINK else Palette.GOLD, a))
    }

    Ui.text(c, "CYRENE 档案 · 第 9 作", 640f, 64f, 14.5f, Palette.MUTED, align = Paint.Align.CENTER)
    Ui.text(c, "余烬3", 640f, 204f, 104f, Palette.GOLD, bold = true, align = Paint.Align.CENTER)
    Ui.roundRect(c, RectF(574f, 226f, 706f, 230f), Palette.GOLD, radius = 2f)
    Ui.circle(c, 564f, 228f, 2.6f, Palette.GOLD)
    Ui.circle(c, 716f, 228f, 2.6f, Palette.GOLD)
    Ui.text(c, "残响十年之后 · CYRENE 第9作", 640f, 272f, 24f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
    Ui.text(c, "电台将熄，余烬未冷。今夜，守住最后一段频率。", 640f, 314f, 18f, Palette.MUTED, align = Paint.Align.CENTER)

    // 按钮
    val startR = RectF(470f, 370f, 810f, 436f)
    Ui.primaryButton(c, startR, "开始游戏", enabled = dataOk, pressed = pressedId == "start", size = 24f)
    if (dataOk) hit("start", startR)

    val importR = RectF(470f, 456f, 810f, 508f)
    Ui.secondaryButton(c, importR, "导入存档", enabled = dataOk, pressed = pressedId == "import", size = 19f)
    if (dataOk) hit("import", importR)

    // 上次存档摘要 / 空状态 / 数据错误
    val last = lastSummary
    if (!dataOk) {
        Ui.roundRect(c, RectF(350f, 548f, 930f, 630f), Palette.PANEL, Ui.alpha(Palette.RED, 0.6f), 16f, 1.6f)
        Ui.text(c, "数据加载失败：请检查 assets/data 下的 5 个 JSON", 640f, 596f, 17f, Palette.RED, bold = true, align = Paint.Align.CENTER)
    } else if (last != null) {
        val cardR = RectF(350f, 544f, 930f, 664f)
        Ui.roundRect(c, cardR, Palette.PANEL, Ui.alpha(Palette.GOLD, 0.32f), 16f, 1.4f)
        Ui.roundRect(c, RectF(366f, 560f, 370f, 648f), Palette.GOLD, radius = 2f)
        Ui.text(c, "上次存档", 388f, 580f, 17f, Palette.GOLD, bold = true)
        val won = last.nightWon
        val statusColor = if (won) Palette.GREEN else Palette.RED
        Ui.pill(
            c, 474f, 558f, winLabel(won), 13f,
            fg = statusColor, bg = Ui.alpha(statusColor, 0.13f), stroke = Ui.alpha(statusColor, 0.5f),
            bold = true, padH = 11f, h = 26f
        )
        Ui.text(c, "得分 ${last.score}", 908f, 580f, 21f, Palette.ACCENT, bold = true, align = Paint.Align.RIGHT)
        val specTxt = if (last.specialsTotal > 0) "  ·  特感 ${last.specialKills}/${last.specialsTotal}" else ""
        Ui.text(
            c,
            "电台 ${last.repair}%  ·  基地 ${last.barricadeLeft.toInt()}  ·  废料 ${last.scrapLeft}  ·  噪音 ${last.noise}  ·  波次 ${last.waveReached}/2$specTxt",
            388f, 614f, 15f, Palette.MUTED
        )
        Ui.text(c, "保存于 ${Ui.formatDateTime(lastSavedAt)}", 388f, 644f, 13f, Palette.DIM)
        Ui.text(c, "可在结算页保存 / 导出，或在此导入", 908f, 644f, 12.5f, Palette.DIM, align = Paint.Align.RIGHT)
    } else {
        Ui.roundRect(c, RectF(350f, 548f, 930f, 630f), Ui.alpha(Palette.PANEL, 0.75f), Palette.LINE, 16f, 1.2f)
        Ui.text(c, "尚无本机存档 · 完成一局后可在结算页保存", 640f, 595f, 15.5f, Palette.DIM, align = Paint.Align.CENTER)
    }

    Ui.text(c, "v0.1.0 · 离线单机 · 原生 Kotlin / Canvas 自绘", 640f, 700f, 12.5f, Palette.DIM, align = Paint.Align.CENTER)
}

// ==========================================================================
// SELECT 选人（5 选 3）
// ==========================================================================

fun GameView.drawSelect(c: Canvas) {
    Ui.text(c, "集结小队", 44f, 72f, 38f, Palette.GOLD, bold = true)
    Ui.text(c, "从 5 名幸存者中挑选 3 名出发 · 技能决定白天效率与夜晚防线", 44f, 104f, 16f, Palette.MUTED)

    val count = selected.size
    Ui.text(
        c, "已选 $count / 3", 1124f, 72f, 21f,
        if (count == 3) Palette.GREEN else Palette.ACCENT, bold = true, align = Paint.Align.RIGHT
    )
    drawBackButton(c, "select_back", "返回")

    val chars = data.characters
    val n = minOf(chars.size, 5)
    val cardW = 228f
    val gap = 16f
    val totalW = n * cardW + (n - 1) * gap
    val x0 = (STAGE_W - totalW) * 0.5f
    val top = 142f
    val cardH = 446f

    for (i in 0 until n) {
        val ch = chars[i]
        val x = x0 + i * (cardW + gap)
        val r = RectF(x, top, x + cardW, top + cardH)
        val sel = selected.contains(ch.id)
        val pressed = pressedId == "char:${ch.id}"
        val col = Ui.color(ch.color, Palette.GOLD)
        val cx = x + cardW * 0.5f

        Ui.roundRect(
            c, r,
            if (sel) 0xFF201839.toInt() else if (pressed) Palette.PANEL_HI else Palette.PANEL,
            if (sel) Palette.GOLD else Palette.LINE,
            18f, if (sel) 2.4f else 1.4f
        )
        Ui.roundRect(c, RectF(x + 22f, top + 14f, x + 66f, top + 18f), col, radius = 2f)
        val bx = x + cardW - 28f
        val by = top + 28f
        if (sel) {
            Ui.circle(c, bx, by, 14f, Palette.GOLD)
            Ui.text(c, "✓", bx, by + 5.5f, 16f, Palette.INK, bold = true, align = Paint.Align.CENTER)
        } else {
            Ui.ring(c, bx, by, 13f, Palette.LINE, 1.6f)
        }
        Ui.circle(c, cx, top + 88f, 48f, Ui.alpha(col, 0.16f))
        Ui.circle(c, cx, top + 88f, 42f, 0xFF141020.toInt())
        Ui.ring(c, cx, top + 88f, 42f, col, 2.4f)
        val initial = if (ch.name.isNotEmpty()) ch.name.substring(0, 1) else "?"
        Ui.text(c, initial, cx, top + 88f + 13f, 36f, col, bold = true, align = Paint.Align.CENTER)

        Ui.text(c, ch.name, cx, top + 164f, 30f, if (sel) Palette.ACCENT else Palette.TEXT, bold = true, align = Paint.Align.CENTER)
        Ui.text(c, ch.role, cx, top + 192f, 14.5f, Ui.alpha(col, 0.95f), align = Paint.Align.CENTER)
        Ui.line(c, x + 26f, top + 210f, x + cardW - 26f, top + 210f, Palette.LINE, 1.2f)

        val tag = skillTag(ch.skill)
        val tagW = Ui.textWidth(tag, 13f, true) + 24f
        Ui.pill(
            c, cx - tagW * 0.5f, top + 224f, tag, 13f,
            fg = col, bg = Ui.alpha(col, 0.10f), stroke = Ui.alpha(col, 0.38f),
            bold = true, padH = 12f, h = 26f
        )

        val descLines = Ui.wrapLines(ch.desc, 18f, cardW - 40f, true)
        descLines.forEachIndexed { li, line ->
            Ui.text(c, line, cx, top + 292f + li * 25f, 18f, if (sel) Palette.ACCENT else Palette.TEXT, bold = true, align = Paint.Align.CENTER)
        }

        val flavorLines = Ui.wrapLines(skillFlavor(ch.skill), 13.5f, cardW - 36f)
        flavorLines.forEachIndexed { li, line ->
            Ui.text(c, line, cx, top + 350f + li * 18f, 13.5f, Palette.MUTED, align = Paint.Align.CENTER)
        }

        Ui.text(
            c, if (sel) "已编入小队" else "点击选择", cx, top + 420f, 14f,
            if (sel) Palette.GREEN else Palette.DIM, bold = sel, align = Paint.Align.CENTER
        )
        hit("char:${ch.id}", r)
    }

    val goR = RectF(480f, 612f, 800f, 676f)
    val ready = selected.size == 3
    Ui.primaryButton(c, goR, "出发 · 前往调校台", enabled = ready, pressed = pressedId == "select_go", size = 22f)
    if (ready) hit("select_go", goR)

    val hint = when {
        selected.size == 3 -> "小队已满员，可以出发"
        selected.size == 2 -> "还需选择 1 名幸存者"
        selected.size == 1 -> "还需选择 2 名幸存者"
        else -> "请选择 3 名幸存者"
    }
    Ui.text(c, hint, 640f, 702f, 13.5f, if (ready) Palette.GREEN else Palette.DIM, align = Paint.Align.CENTER)
}

// ==========================================================================
// TUNING 调校台（18 项参数：两列 × 9 行）
// ==========================================================================

fun GameView.drawTuning(c: Canvas) {
    val r = run ?: return

    Ui.text(c, "调校台", 44f, 70f, 38f, Palette.GOLD, bold = true)
    Ui.text(c, "出发前最后整备：用废料换装备，或手动微调规则参数", 44f, 100f, 16f, Palette.MUTED)
    drawBackButton(c, "tune_back", "返回")

    // 状态胶囊
    var cx = 44f
    cx += Ui.pill(c, cx, 112f, "废料 ${r.scrap}", 15f, Palette.GOLD, Palette.PANEL_HI, Ui.alpha(Palette.GOLD, 0.5f), bold = true, padH = 14f, h = 32f) + 10f
    cx += Ui.pill(c, cx, 112f, "行动点 ${r.hours}", 15f, Palette.ACCENT, Palette.PANEL_HI, Ui.alpha(Palette.ACCENT, 0.4f), bold = true, padH = 14f, h = 32f) + 10f
    cx += Ui.pill(c, cx, 112f, "装备 ${r.upgrades.size} / 2", 15f, Palette.MUTED, Palette.PANEL_HI, Palette.LINE, padH = 14f, h = 32f) + 10f
    cx += Ui.pill(c, cx, 112f, "小队 ${r.squad.joinToString(" · ") { it.name }}", 15f, Palette.MUTED, Palette.PANEL_HI, Palette.LINE, padH = 14f, h = 32f) + 10f

    // ---------- 左：装备强化 ----------
    Ui.roundRect(c, RectF(40f, 160f, 628f, 558f), Palette.PANEL, Palette.LINE, 18f, 1.4f)
    Ui.text(c, "装备强化", 64f, 194f, 20f, Palette.GOLD, bold = true)
    Ui.text(c, "最多 2 项", 604f, 194f, 13f, Palette.MUTED, align = Paint.Align.RIGHT)

    val items = data.items.take(4)
    for (i in items.indices) {
        val item = items[i]
        val col = i % 2
        val row = i / 2
        val x = 60f + col * 280f
        val y = 210f + row * 144f
        val owned = r.hasUpgrade(item.id)
        val canBuy = Engine.canBuy(r, item)
        val full = r.upgrades.size >= 2
        val pressed = pressedId == "buy:${item.id}"

        Ui.roundRect(
            c, RectF(x, y, x + 268f, y + 132f),
            if (owned) 0xFF16231F.toInt() else if (pressed) Palette.PANEL_HI else Palette.PANEL,
            if (owned) Ui.alpha(Palette.GREEN, 0.55f) else if (canBuy) Ui.alpha(Palette.GOLD, 0.45f) else Palette.LINE,
            14f, 1.4f
        )
        Ui.text(c, item.name, x + 16f, y + 30f, 20f, if (owned) Palette.GREEN else Palette.TEXT, bold = true)
        Ui.text(
            c, "${item.cost} 废料", x + 252f, y + 30f, 15f,
            if (owned) Palette.DIM else if (canBuy) Palette.GOLD else Palette.MUTED,
            bold = true, align = Paint.Align.RIGHT
        )
        Ui.text(c, Ui.fit(item.desc, 14f, 236f), x + 16f, y + 57f, 14f, Palette.MUTED)

        val br = RectF(x + 14f, y + 78f, x + 254f, y + 118f)
        when {
            owned -> {
                Ui.roundRect(c, br, Ui.alpha(Palette.GREEN, 0.14f), Ui.alpha(Palette.GREEN, 0.5f), 10f, 1.3f)
                Ui.text(c, "已装备 ✓", br.centerX(), br.centerY() + 5.5f, 16f, Palette.GREEN, bold = true, align = Paint.Align.CENTER)
            }
            canBuy -> {
                Ui.roundRect(c, br, if (pressed) 0xFF3A2C52.toInt() else Ui.alpha(Palette.GOLD, 0.16f), Palette.GOLD, 10f, 1.3f)
                Ui.text(c, "购买 · ${item.cost} 废料", br.centerX(), br.centerY() + 5.5f, 16f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
                hit("buy:${item.id}", br)
            }
            full -> {
                Ui.roundRect(c, br, Palette.PANEL_DIM, Palette.LINE_SOFT, 10f, 1.2f)
                Ui.text(c, "装备位已满", br.centerX(), br.centerY() + 5.5f, 15f, Palette.DIM, align = Paint.Align.CENTER)
            }
            else -> {
                Ui.roundRect(c, br, Palette.PANEL_DIM, Palette.LINE_SOFT, 10f, 1.2f)
                Ui.text(
                    c, "废料不足（还差 ${item.cost - r.scrap}）", br.centerX(), br.centerY() + 5.5f, 15f,
                    Palette.DIM, align = Paint.Align.CENTER
                )
            }
        }
    }
    Ui.text(c, "· 装备效果在夜晚生效，购买后立即扣除废料。", 64f, 514f, 13.5f, Palette.MUTED)
    Ui.text(c, "· 修改「初始废料 / 白天行动点」会重算本局并保留已购装备。", 64f, 536f, 13.5f, Palette.MUTED)

    // ---------- 右：规则调校（18 项 → 两列 × 9 行） ----------
    Ui.roundRect(c, RectF(648f, 160f, 1240f, 558f), Palette.PANEL, Palette.LINE, 18f, 1.4f)
    Ui.text(c, "规则调校", 672f, 194f, 20f, Palette.GOLD, bold = true)
    Ui.text(c, "改动即时生效 · 共 ${params.fields().size} 项", 1216f, 194f, 13f, Palette.MUTED, align = Paint.Align.RIGHT)

    val fields = params.fields()
    for (i in fields.indices) {
        val col = i / 9
        if (col > 1) break
        val f = fields[i]
        val row = i % 9
        val colX = 672f + col * 282f
        val rowTop = 210f + row * 38f
        val canDec = f.value > f.min + 1e-6
        val canInc = f.value < f.max - 1e-6

        Ui.text(c, f.label, colX, rowTop + 26f, 15f, Palette.TEXT)
        val minusR = RectF(colX + 162f, rowTop + 5f, colX + 188f, rowTop + 31f)
        val plusR = RectF(colX + 236f, rowTop + 5f, colX + 262f, rowTop + 31f)
        Ui.stepButton(c, minusR, "-", canDec, pressedId == "param_dec:${f.key}")
        if (canDec) hit("param_dec:${f.key}", minusR)
        Ui.text(c, Ui.formatParam(f), colX + 212f, rowTop + 26f, 16.5f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
        Ui.stepButton(c, plusR, "+", canInc, pressedId == "param_inc:${f.key}")
        if (canInc) hit("param_inc:${f.key}", plusR)
        if (row < 8) Ui.line(c, colX, rowTop + 37f, colX + 262f, rowTop + 37f, Palette.LINE_SOFT, 1f)
    }

    // ---------- 底部：日志 + 按钮 ----------
    Ui.text(c, "准备日志", 44f, 598f, 13f, Palette.GOLD, bold = true)
    val logLines = r.log.takeLast(2)
    if (logLines.isEmpty()) {
        Ui.text(c, "暂无记录", 44f, 626f, 15f, Palette.DIM)
    } else {
        logLines.forEachIndexed { i, line ->
            Ui.text(c, Ui.fit(line, 15f, 650f), 44f, 626f + i * 22f, 15f, if (i == logLines.size - 1) Palette.TEXT else Palette.MUTED)
        }
    }

    val exportR = RectF(748f, 634f, 976f, 690f)
    Ui.secondaryButton(c, exportR, "导出参数JSON", pressed = pressedId == "tune_export", size = 18f)
    hit("tune_export", exportR)

    val dayR = RectF(992f, 626f, 1240f, 696f)
    Ui.primaryButton(c, dayR, "开始白天 →", pressed = pressedId == "tune_day", size = 23f)
    hit("tune_day", dayR)
}

// ==========================================================================
// DAY 白天：快搜 / 深挖、修电台（耗行动点+废料）、事件、反悔、噪音预估
// ==========================================================================

fun GameView.drawDay(c: Canvas) {
    val r = run ?: return
    val extraEnemy = Engine.expectedEnemyExtra(r)
    val extraSpecial = Engine.expectedSpecialExtra(r)
    val extraJam = Engine.expectedNoiseJam(r)
    val jamPct = Math.round(extraJam * 100.0).toInt()
    val repaired = r.repair >= 100
    val repairHours = r.params.repairHours
    val costScrap = r.params.repairScrapCost

    // ---------- 页头 ----------
    Ui.text(c, "白天 · 搜刮与修复", 44f, 58f, 34f, Palette.GOLD, bold = true)
    drawBackButton(c, "day_back", "返回标题", x = 1124f, y = 26f, w = 116f, h = 38f)

    // ---------- 随机事件条（显著常驻；每次行动后会闪出轻提示） ----------
    val ev = r.lastEvent
    Ui.roundRect(
        c, RectF(40f, 70f, 1240f, 104f),
        if (ev.isEmpty()) Palette.PANEL else 0xFF241B3A.toInt(),
        if (ev.isEmpty()) Palette.LINE else Ui.alpha(Palette.GOLD, 0.72f),
        10f, 1.5f
    )
    val epW = Ui.pill(
        c, 52f, 76f, if (ev.isEmpty()) "提示" else "事件", 12.5f,
        if (ev.isEmpty()) Palette.MUTED else Palette.ACCENT,
        Palette.PANEL_HI, Ui.alpha(Palette.GOLD, 0.45f), bold = true, padH = 10f, h = 22f
    )
    if (ev.isEmpty()) {
        Ui.text(
            c,
            "快搜稳妥；深挖 +50% 废料 · 噪音翻倍 · 引怪 +1；修电台额外消耗废料，每次行动都可能触发随机事件。",
            52f + epW + 10f, 90f, 14f, Palette.MUTED
        )
    } else {
        Ui.text(c, Ui.fit(ev, 15f, 1070f, true), 52f + epW + 10f, 90f, 15f, Palette.ACCENT, bold = true)
    }

    // ---------- 状态瓦片 ----------
    val bonusHours = r.squad.filter { it.skill == "action_bonus" }.sumOf { it.value }.toInt()
    val totalHours = r.params.actionPoints + bonusHours
    drawStatTile(c, 40f, 112f, 288f, "废料", "${r.scrap}", Palette.GOLD, "可用于调校")
    drawStatTile(c, 344f, 112f, 288f, "剩余小时", "${r.hours} / $totalHours", Palette.ACCENT, "行动点")
    drawStatTile(
        c, 648f, 112f, 288f, "电台修复", "${r.repair}%",
        if (repaired) Palette.GREEN else Palette.ACCENT,
        if (repaired) "空袭解锁" else "满 100% 解锁"
    )
    drawStatTile(c, 952f, 112f, 288f, "噪音", "${r.noise}", if (r.noise > 0) Palette.PINK else Palette.MUTED, "深挖翻倍")

    // ---------- 噪音 → 今晚预估（一行） ----------
    Ui.roundRect(c, RectF(40f, 190f, 1240f, 216f), Palette.PANEL, Palette.LINE_SOFT, 8f, 1.1f)
    run {
        var tx = 54f
        val parts = arrayOf(
            Triple("噪音 ${r.noise}", Palette.PINK, true),
            Triple(" → 今晚 ", Palette.MUTED, false),
            Triple("+$extraEnemy 敌人", if (extraEnemy > 0) Palette.ACCENT else Palette.MUTED, true),
            Triple(" / ", Palette.DIM, false),
            Triple("+$extraSpecial 特感", if (extraSpecial > 0) Palette.PINK else Palette.MUTED, true),
            Triple(" / ", Palette.DIM, false),
            Triple("干扰 +$jamPct%", if (jamPct > 0) Palette.ACCENT else Palette.MUTED, true)
        )
        for ((txt, col, bold) in parts) {
            Ui.text(c, txt, tx, 208f, 14.5f, col, bold = bold)
            tx += Ui.textWidth(txt, 14.5f, bold)
        }
    }
    Ui.text(
        c, "噪音每 10 点 +1 敌人 · 每 40 点 +1 特感 · 深挖 +1 引怪",
        1226f, 208f, 11.5f, Palette.DIM, align = Paint.Align.RIGHT
    )

    // ---------- 房间（快搜 / 深挖） ----------
    for (idx in 0 until minOf(r.data.rooms.size, 4)) {
        val room = r.data.rooms[idx]
        val y = 226f + idx * 86f
        val looted = idx in r.looted.indices && r.looted[idx]
        val canLoot = Engine.canLoot(r, idx, false)
        val baseGain = Engine.lootScrap(r, room)
        val gainQ = baseGain
        val gainD = baseGain * 3 / 2
        val nQ = Engine.noisePerLoot(r)
        val nD = nQ * 2

        Ui.roundRect(
            c, RectF(40f, y, 822f, y + 80f),
            if (looted) Palette.PANEL_DIM else Palette.PANEL,
            if (looted) Palette.LINE_SOFT else if (canLoot) Ui.alpha(Palette.GOLD, 0.34f) else Palette.LINE,
            14f, 1.3f
        )
        Ui.text(c, room.name, 60f, y + 29f, 19f, if (looted) Palette.MUTED else Palette.TEXT, bold = true)
        val nameW = Ui.textWidth(room.name, 19f, true)
        Ui.pill(
            c, 60f + nameW + 10f, y + 13f, "耗时 ${room.hours}h", 12f,
            Palette.MUTED, 0xFF1F1836.toInt(), Palette.LINE_SOFT, padH = 8f, h = 22f
        )
        Ui.text(c, String.format(Locale.US, "%02d", idx + 1), 398f, y + 29f, 13.5f, Ui.alpha(Palette.GOLD, 0.38f), bold = true, align = Paint.Align.RIGHT)
        Ui.text(c, Ui.fit(room.desc, 13.5f, 330f), 60f, y + 56f, 13.5f, Palette.MUTED)

        if (looted) {
            val sr = RectF(408f, y + 11f, 806f, y + 69f)
            Ui.roundRect(c, sr, Ui.alpha(Palette.GREEN, 0.07f), Ui.alpha(Palette.GREEN, 0.32f), 11f, 1.3f)
            Ui.text(c, "已搜刮 ✓", sr.centerX(), sr.centerY() + 6f, 16f, Ui.alpha(Palette.GREEN, 0.85f), bold = true, align = Paint.Align.CENTER)
        } else {
            drawLootButton(
                c, "loot_fast:$idx", 408f, y + 9f, 194f, 62f,
                "快搜 · ${room.hours}h", "废料 +$gainQ · 噪音 +$nQ",
                enabled = canLoot, pressed = pressedId == "loot_fast:$idx", deep = false, needHours = room.hours
            )
            drawLootButton(
                c, "loot_deep:$idx", 612f, y + 9f, 194f, 62f,
                "深挖 · ${room.hours}h", "废料 +$gainD · 噪音 +$nD · 引怪 +1",
                enabled = canLoot, pressed = pressedId == "loot_deep:$idx", deep = true, needHours = room.hours
            )
        }
    }

    // ---------- 右：修电台（耗行动点 + 废料） ----------
    Ui.roundRect(
        c, RectF(846f, 226f, 1240f, 564f), Palette.PANEL,
        if (repaired) Ui.alpha(Palette.GREEN, 0.55f) else Palette.LINE, 18f, 1.4f
    )
    Ui.text(c, "修电台", 874f, 264f, 22f, Palette.GOLD, bold = true)
    Ui.text(c, "目标 100%", 1212f, 264f, 13f, Palette.MUTED, align = Paint.Align.RIGHT)
    Ui.text(c, "当前修复进度", 874f, 294f, 13f, Palette.MUTED)
    Ui.text(c, "${r.repair}%", 874f, 354f, 58f, if (repaired) Palette.GREEN else Palette.ACCENT, bold = true)
    Ui.progress(c, RectF(874f, 370f, 1212f, 390f), r.repair / 100f, if (repaired) Palette.GREEN else Palette.GOLD)

    val gain = Engine.repairGain(r)
    val canRepair = Engine.canRepair(r)
    Ui.text(c, "每次 +$gain% · 耗 ${repairHours}h + $costScrap 废料", 874f, 422f, 14.5f, Palette.ACCENT, bold = true)
    when {
        repaired -> Ui.text(c, "电台已修复 · 空袭支援已解锁", 874f, 446f, 13.5f, Palette.GREEN)
        canRepair -> Ui.text(c, "修好电台即可在夜间呼叫空袭支援", 874f, 446f, 13.5f, Palette.MUTED)
        r.hours < repairHours -> Ui.text(c, "行动点不足，无法继续修复", 874f, 446f, 13.5f, Palette.RED)
        else -> Ui.text(c, "废料不足（需 $costScrap），无法继续修复", 874f, 446f, 13.5f, Palette.RED)
    }

    val br = RectF(874f, 466f, 1212f, 528f)
    when {
        repaired -> {
            Ui.roundRect(c, br, Ui.alpha(Palette.GREEN, 0.12f), Ui.alpha(Palette.GREEN, 0.45f), 14f, 1.5f)
            Ui.text(c, "电台已修复 ✓", br.centerX(), br.centerY() + 7f, 20f, Palette.GREEN, bold = true, align = Paint.Align.CENTER)
        }
        canRepair -> {
            Ui.primaryButton(
                c, br, "修电台 · +$gain%（耗 ${repairHours}h + $costScrap 废料）",
                pressed = pressedId == "repair", size = 17.5f
            )
            hit("repair", br)
        }
        r.hours < repairHours -> Ui.primaryButton(c, br, "行动点不足（需 ${repairHours}h）", enabled = false, size = 18f)
        else -> Ui.primaryButton(c, br, "废料不足（需 $costScrap 废料）", enabled = false, size = 18f)
    }

    val equipNames = r.upgrades.mapNotNull { id -> data.items.firstOrNull { it.id == id }?.name }
    Ui.text(
        c, Ui.fit("装备：" + (if (equipNames.isEmpty()) "无" else equipNames.joinToString(" · ")), 13f, 338f),
        874f, 550f, 13f, Palette.MUTED
    )

    // ---------- 日志（最近 5 行） ----------
    Ui.roundRect(c, RectF(40f, 578f, 800f, 700f), Palette.PANEL, Palette.LINE, 14f, 1.3f)
    Ui.roundRect(c, RectF(56f, 594f, 59f, 684f), Palette.GOLD, radius = 2f)
    val logLines = r.log.takeLast(5)
    if (logLines.isEmpty()) {
        Ui.text(c, "暂无行动记录", 74f, 610f, 14f, Palette.DIM)
    } else {
        logLines.forEachIndexed { i, line ->
            val isLast = i == logLines.size - 1
            Ui.text(c, Ui.fit(line, 14f, 696f), 74f, 602f + i * 18f, 14f, if (isLast) Palette.ACCENT else Palette.MUTED, bold = isLast)
        }
    }

    // ---------- 反悔（每局一次） ----------
    val canUndo = !r.undoUsed && r.snapshot != null
    val ur = RectF(816f, 612f, 956f, 678f)
    if (canUndo) {
        Ui.roundRect(c, ur, if (pressedId == "day_undo") 0xFF30234C.toInt() else Palette.PANEL_HI, Ui.alpha(Palette.GOLD, 0.65f), 13f, 1.4f)
        Ui.text(c, "反悔", ur.centerX(), 639f, 18f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
        Ui.text(c, "撤销上一步", ur.centerX(), 660f, 11.5f, Palette.MUTED, align = Paint.Align.CENTER)
        hit("day_undo", ur)
    } else {
        Ui.roundRect(c, ur, Palette.PANEL_DIM, Palette.LINE_SOFT, 13f, 1.2f)
        Ui.text(c, if (r.undoUsed) "反悔已用" else "反悔", ur.centerX(), 639f, 17f, Palette.DIM, bold = true, align = Paint.Align.CENTER)
        Ui.text(c, if (r.undoUsed) "本局已使用" else "暂无可撤销", ur.centerX(), 660f, 11.5f, Palette.DIM, align = Paint.Align.CENTER)
    }

    // ---------- 提前进入夜晚（始终可点） ----------
    val nightHint = if (r.hours > 0) "提前进入夜晚 · 剩余 ${r.hours}h 作废" else "行动点已用完 · 可直接进入夜晚"
    Ui.text(
        c, nightHint, 1106f, 598f, 12.5f,
        if (r.hours > 0) Palette.ACCENT else Palette.MUTED, bold = r.hours > 0, align = Paint.Align.CENTER
    )
    val nightR = RectF(972f, 610f, 1240f, 684f)
    Ui.primaryButton(c, nightR, "进入夜晚 →", pressed = pressedId == "day_night", size = 24f)
    hit("day_night", nightR)
}

private fun drawStatTile(c: Canvas, x: Float, y: Float, w: Float, label: String, value: String, color: Int, sub: String) {
    Ui.roundRect(c, RectF(x, y, x + w, y + 70f), Palette.PANEL, Palette.LINE, 14f, 1.2f)
    Ui.roundRect(c, RectF(x + 14f, y + 16f, x + 18f, y + 54f), color, radius = 2f)
    Ui.text(c, label, x + 30f, y + 27f, 13f, Palette.MUTED)
    Ui.text(c, value, x + 30f, y + 58f, 26f, color, bold = true)
    if (sub.isNotEmpty()) Ui.text(c, sub, x + w - 14f, y + 58f, 12.5f, Palette.DIM, align = Paint.Align.RIGHT)
}

/** 快搜 / 深挖双行按钮；enabled 时登记命中。 */
private fun GameView.drawLootButton(
    c: Canvas, id: String, x: Float, y: Float, w: Float, h: Float,
    line1: String, line2: String, enabled: Boolean, pressed: Boolean, deep: Boolean, needHours: Int
) {
    val r = RectF(x, y, x + w, y + h)
    if (!enabled) {
        Ui.roundRect(c, r, Palette.PANEL_DIM, Palette.LINE_SOFT, 11f, 1.2f)
        Ui.text(c, line1, r.centerX(), y + 27f, 14.5f, Palette.DIM, bold = true, align = Paint.Align.CENTER)
        Ui.text(c, "行动点不足（需 ${needHours}h）", r.centerX(), y + 48f, 12f, Palette.DIM, align = Paint.Align.CENTER)
        return
    }
    if (deep) {
        Ui.roundRect(
            c, r,
            if (pressed) 0xFF4A2740.toInt() else Ui.alpha(Palette.PINK, 0.10f),
            Ui.alpha(Palette.PINK, 0.66f), 11f, 1.3f
        )
        Ui.text(c, line1, r.centerX(), y + 27f, 15f, Palette.PINK, bold = true, align = Paint.Align.CENTER)
        Ui.text(c, line2, r.centerX(), y + 48f, 12f, Palette.TEXT, align = Paint.Align.CENTER)
    } else {
        Ui.roundRect(
            c, r,
            if (pressed) 0xFF3A2C52.toInt() else Ui.alpha(Palette.GOLD, 0.14f),
            Palette.GOLD, 11f, 1.3f
        )
        Ui.text(c, line1, r.centerX(), y + 27f, 15f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
        Ui.text(c, line2, r.centerX(), y + 48f, 12f, Palette.TEXT, align = Paint.Align.CENTER)
    }
    hit(id, r)
}

// ==========================================================================
// NIGHT 场景剪影（铺满整屏的远景：废墟 / 雾 / 电台塔 / 防线 / 枪手）
// ==========================================================================

private const val NIGHT_RUIN_BASE = 452f

/** 夜晚远景层：在舞台变换下绘制，但横向铺满整屏（不受 16:9 裁剪），与全屏背景无缝。 */
fun GameView.drawNightWide(c: Canvas, left: Float, right: Float) {
    val fx = nightFx
    val t = fx.clock
    val shx = sin(t * 71f) * fx.shake * 3.2f
    val shy = cos(t * 57f) * fx.shake * 2.2f
    c.save()
    c.translate(shx, shy)
    drawNightRuins(c, left, right, t)
    drawNightFog(c, left, right)
    drawRadioTower(c, t)
    drawNightEmbers(c, left, right, t)
    drawDefenseBack(c, left, right)
    drawShooter(c, fx)
    drawDefenseFront(c, left, right)
    c.restore()
}

/** 远景废墟：按 k 确定性生成，可向两侧无限延伸；窗灯轻微闪烁。 */
private fun drawNightRuins(c: Canvas, left: Float, right: Float, clock: Float) {
    val step = 86f
    val k0 = floor(left / step).toInt() - 1
    val k1 = ceil(right / step).toInt() + 1
    for (k in k0..k1) {
        val seed = k * 13 + 7
        val bw = 44f + Ui.hash01(seed, 1.7f) * 58f
        val bh = 44f + Ui.hash01(seed, 4.3f) * 66f
        val x = k * step + (Ui.hash01(seed, 7.1f) - 0.5f) * 14f
        val top = NIGHT_RUIN_BASE - bh
        val tone = Ui.hash01(seed, 9.9f)
        val fill = if (tone > 0.5f) 0xFF17122F.toInt() else 0xFF1C1638.toInt()
        Ui.roundRect(c, RectF(x, top, x + bw, NIGHT_RUIN_BASE), fill, radius = 2f)
        // 断口 / 天台小结构
        if (tone > 0.32f) {
            val sw = bw * 0.32f
            val sh = 8f + Ui.hash01(seed, 2.4f) * 16f
            Ui.roundRect(c, RectF(x + 4f, top - sh, x + 4f + sw, top + 2f), fill, radius = 2f)
        }
        // 顶部微光（给剪影一点边）
        Ui.line(c, x + 3f, top + 1f, x + bw - 3f, top + 1f, Ui.alpha(Palette.GOLD, 0.10f + 0.12f * tone), 1.4f)
        // 零星窗灯
        val cols = 2 + (seed and 1)
        for (wc in 0 until cols) {
            for (wr in 0 until 3) {
                if (Ui.hash01(seed + wc * 5 + wr * 11, 5.5f) < 0.46f) continue
                val wx = x + 10f + wc * ((bw - 22f) / cols)
                val wy = top + 13f + wr * 17f
                if (wy + 7f > NIGHT_RUIN_BASE - 8f) continue
                val lit = Ui.hash01(seed + wc * 3 + wr * 7, 8.8f)
                val wcCol = if (lit > 0.74f) Palette.PINK else Palette.ACCENT
                val flick = 0.55f + 0.45f * sin(clock * (0.6f + lit * 1.7f) + seed + wr * 1.3f)
                val a = (0.12f + 0.24f * lit * flick).coerceIn(0f, 0.42f)
                Ui.roundRect(c, RectF(wx, wy, wx + 5f, wy + 7f), Ui.alpha(wcCol, a), radius = 1f)
            }
        }
        // 楼顶天线 + 警示灯
        if (tone < 0.22f && bw > 52f) {
            val ax = x + bw * 0.62f
            Ui.line(c, ax, top, ax, top - 18f, 0xFF2A2148.toInt(), 1.8f)
            val blink = 0.4f + 0.6f * (0.5f + 0.5f * sin(clock * 2.2f + seed))
            Ui.circle(c, ax, top - 19f, 1.8f, Ui.alpha(Palette.RED, 0.75f * blink))
        }
    }
}

/** 地平线雾带：把废墟底部与战斗区柔和衔接。 */
private fun drawNightFog(c: Canvas, left: Float, right: Float) {
    Ui.fogBand(c, left, 300f, right, 440f, 0xFF4C3A80.toInt(), 0.22f)
    Ui.fogBand(c, left, 326f, right, 490f, 0xFF2A1B45.toInt(), 0.90f)
    Ui.glow(c, 640f, 444f, 520f, Palette.NIGHT_BLUE, 0.10f)
}

/** 左侧电台塔：桁架剪影 + 顶部信号灯 + 扩散信号环 + 小碟形天线。 */
private fun drawRadioTower(c: Canvas, clock: Float) {
    val cx = 96f
    val baseY = 502f
    val topY = 170f
    Ui.roundRect(c, RectF(68f, 494f, 126f, 508f), 0xFF0D0B1A.toInt(), 0xFF2A2148.toInt(), 4f, 1.2f)

    val segs = 7
    val halfBase = 22f
    val halfTop = 5f
    for (i in 0 until segs) {
        val y0 = baseY - (baseY - topY) * i / segs
        val y1 = baseY - (baseY - topY) * (i + 1) / segs
        val h0 = halfBase - (halfBase - halfTop) * i / segs
        val h1 = halfBase - (halfBase - halfTop) * (i + 1) / segs
        Ui.line(c, cx - h0, y0, cx - h1, y1, 0xFF221C40.toInt(), 2.8f)
        Ui.line(c, cx + h0, y0, cx + h1, y1, Ui.alpha(Palette.GOLD, 0.46f), 2.2f)
        Ui.line(c, cx - h0, y0, cx + h1, y1, 0xFF3A3060.toInt(), 1.2f)
        Ui.line(c, cx + h0, y0, cx - h1, y1, 0xFF332A54.toInt(), 1.2f)
    }
    for (i in 1 until segs) {
        val y = baseY - (baseY - topY) * i / segs
        val h = halfBase - (halfBase - halfTop) * i / segs
        Ui.line(c, cx - h, y, cx + h, y, 0xFF332A54.toInt(), 1.4f)
    }

    // 桅杆 + 信号灯
    Ui.line(c, cx, topY, cx, 146f, 0xFF3A3060.toInt(), 2.4f)
    val pulse = 0.5f + 0.5f * sin(clock * 3.0f)
    Ui.glow(c, cx, 142f, 34f, Palette.RED, 0.28f + 0.22f * pulse)
    Ui.circle(c, cx, 142f, 4.2f, Ui.alpha(Palette.PINK, 0.75f + 0.25f * pulse))
    Ui.circle(c, cx, 142f, 2.0f, Palette.ACCENT)
    for (k in 0 until 2) {
        val ph = ((clock * 0.42f + k * 0.5f) % 1f + 1f) % 1f
        Ui.ring(c, cx, 142f, 9f + 42f * ph, Ui.alpha(Palette.PINK, 0.32f * (1f - ph)), 1.8f)
    }

    // 小碟形天线
    Ui.line(c, cx + 10f, 236f, cx + 30f, 224f, 0xFF3A3060.toInt(), 2f)
    Ui.oval(c, cx + 34f, 221f, 8f, 11f, 0xFF2A2148.toInt())
    Ui.ring(c, cx + 34f, 221f, 11f, Ui.alpha(Palette.GOLD, 0.35f), 1.2f)

    // 塔身小灯
    val blink2 = 0.35f + 0.65f * (0.5f + 0.5f * sin(clock * 1.7f + 1.3f))
    Ui.circle(c, cx + 22f, 300f, 2.2f, Ui.alpha(Palette.ACCENT, 0.35f + 0.4f * blink2))
}

/** 防线后层：低墙、铁丝网立柱/折线、后排沙袋（横向铺满整屏）。 */
private fun drawDefenseBack(c: Canvas, left: Float, right: Float) {
    Ui.roundRect(c, RectF(left, 512f, right, 534f), 0xFF0C0A18.toInt(), radius = 3f)
    Ui.line(c, left + 8f, 513f, right - 8f, 513f, Ui.alpha(Palette.GOLD, 0.18f), 1.4f)

    // 铁丝网
    val postStep = 128f
    val k0 = floor(left / postStep).toInt() - 1
    val k1 = ceil(right / postStep).toInt() + 1
    var prevX = 0f
    var prevTop = 0f
    var hasPrev = false
    for (k in k0..k1) {
        val x = k * postStep + 24f
        val top = 482f + Ui.hash01(k, 3.1f) * 7f
        Ui.line(c, x, top, x, 512f, 0xFF3A3058.toInt(), 2.2f)
        Ui.circle(c, x, top, 2.4f, 0xFF4A3D6B.toInt())
        if (hasPrev) {
            Ui.line(c, prevX, prevTop + 5f, x, top + 6f, Ui.alpha(0xFF7A6AA0.toInt(), 0.55f), 1.1f)
            Ui.line(c, prevX, prevTop + 13f, x, top + 15f, Ui.alpha(0xFF7A6AA0.toInt(), 0.42f), 1.1f)
        }
        prevX = x
        prevTop = top
        hasPrev = true
    }

    // 后排沙袋
    val bagStep = 58f
    val b0 = floor(left / bagStep).toInt() - 1
    val b1 = ceil(right / bagStep).toInt() + 1
    for (k in b0..b1) {
        val x = k * bagStep + (Ui.hash01(k, 6.6f) - 0.5f) * 12f
        val y = 494f + (k and 1) * 7f
        Ui.roundRect(c, RectF(x, y, x + 52f, y + 19f), 0xFF1B1633.toInt(), 0xFF342B54.toInt(), 10f, 1.2f)
        Ui.line(c, x + 11f, y + 5f, x + 41f, y + 5f, Ui.alpha(Palette.GOLD, 0.13f), 1.1f)
    }
}

/** 下方中部的射手剪影：步枪指向当前瞄准目标，枪口坐标来自 NightFx。 */
private fun drawShooter(c: Canvas, fx: NightFx) {
    val sx = 640f
    // 躯干 / 背包 / 头盔 / 护目镜
    Ui.roundRect(c, RectF(sx - 23f, 490f, sx + 23f, 534f), 0xFF0E0C1C.toInt(), 0xFF2A2348.toInt(), 11f, 1.3f)
    Ui.roundRect(c, RectF(sx + 17f, 494f, sx + 31f, 520f), 0xFF17132C.toInt(), 0xFF2A2348.toInt(), 5f, 1.1f)
    Ui.circle(c, sx, 483f, 10.5f, 0xFF12101F.toInt())
    Ui.roundRect(c, RectF(sx - 12.5f, 470f, sx + 12.5f, 485f), 0xFF1A1630.toInt(), 0xFF332A54.toInt(), 9f, 1.2f)
    Ui.line(c, sx - 7f, 486.5f, sx + 7f, 486.5f, Ui.alpha(Palette.GOLD, 0.5f), 1.7f)
    // 手臂
    Ui.line(c, sx - 18f, 506f, sx - 6f, 494f, 0xFF1A1630.toInt(), 5.5f)
    Ui.line(c, sx + 18f, 506f, sx + 6f, 494f, 0xFF1A1630.toInt(), 5.5f)
    // 步枪：肩点 → 枪口
    Ui.line(c, sx, 494f, fx.muzzleX, fx.muzzleY, 0xFF070612.toInt(), 5.6f)
    Ui.line(c, sx, 494f, fx.muzzleX, fx.muzzleY, Ui.alpha(Palette.GOLD, 0.42f), 1.6f)
    Ui.circle(c, fx.muzzleX, fx.muzzleY, 2.8f, 0xFF3A3058.toInt())
}

/** 防线前层：前排沙袋（遮住射手下半身；横向铺满整屏）。 */
private fun drawDefenseFront(c: Canvas, left: Float, right: Float) {
    val step = 56f
    val k0 = floor(left / step).toInt() - 1
    val k1 = ceil(right / step).toInt() + 1
    for (k in k0..k1) {
        val x = k * step + (Ui.hash01(k, 2.9f) - 0.5f) * 10f
        val y = 508f + (k and 1) * 6f
        Ui.roundRect(c, RectF(x, y, x + 54f, y + 23f), 0xFF231C3E.toInt(), 0xFF3D3260.toInt(), 11f, 1.4f)
        Ui.line(c, x + 12f, y + 6f, x + 42f, y + 6f, Ui.alpha(Palette.GOLD, 0.16f), 1.2f)
    }
}

/** 舞台内火星（横向铺满整屏，避免 20:9 两侧在舞台边界处断掉）。 */
private fun drawNightEmbers(c: Canvas, left: Float, right: Float, clock: Float) {
    val w = right - left
    for (i in 0 until 34) {
        val bx = left + Ui.hash01(i, 2.1f) * w
        val speed = 14f + (i % 6) * 8f
        val by = 150f + ((Ui.hash01(i, 5.3f) * 380f + clock * speed) % 380f)
        val wob = sin(clock * (0.7f + (i % 4) * 0.28f) + i * 1.3f) * 14f
        val a = 0.10f + 0.16f * (0.5f + 0.5f * sin(clock * 1.9f + i * 1.9f))
        val col = if (i % 4 == 0) Palette.PINK else Palette.GOLD
        Ui.circle(c, bx + wob, by, 1.5f + (i % 3) * 0.7f, Ui.alpha(col, a))
    }
}

// ==========================================================================
// NIGHT 顶部/HUD/战斗层（16:9 舞台内）
// ==========================================================================

fun GameView.drawNight(c: Canvas) {
    val n = night ?: return
    val fx = nightFx
    val t = fx.clock

    // ---------- 顶部信息（不随震动） ----------
    Ui.text(c, "夜晚 · 守卫电台", 48f, 64f, 28f, Palette.GOLD, bold = true)
    val titleW = Ui.textWidth("夜晚 · 守卫电台", 28f, true)
    Ui.pill(
        c, 48f + titleW + 16f, 38f, "波次 ${n.waveIndex + 1} / ${n.totalWaves}", 15f,
        Palette.ACCENT, Palette.PANEL_HI, Ui.alpha(Palette.GOLD, 0.55f), bold = true, padH = 14f, h = 32f
    )
    val jamPct = (n.jamming * 100.0).toInt()
    Ui.pill(
        c, 800f, 39f, "军方干扰 $jamPct%", 13.5f,
        if (jamPct > 0) Palette.PINK else Palette.GREEN,
        if (jamPct > 0) Ui.alpha(Palette.PINK, 0.12f) else Ui.alpha(Palette.GREEN, 0.10f),
        if (jamPct > 0) Ui.alpha(Palette.PINK, 0.5f) else Ui.alpha(Palette.GREEN, 0.45f),
        bold = true, padH = 12f, h = 30f
    )
    Ui.text(
        c, "特感 ${n.specialKills}/${n.specialTotal}", 1032f, 60f, 14.5f,
        when {
            n.specialTotal == 0 -> Palette.MUTED
            n.specialKills >= n.specialTotal -> Palette.GREEN
            else -> Palette.PINK
        },
        bold = true, align = Paint.Align.RIGHT
    )
    Ui.text(c, "已击杀 ${n.killed}", 1130f, 60f, 14.5f, Palette.MUTED, align = Paint.Align.RIGHT)
    Ui.text(c, "用时 ${clockText(n.time)}", 1232f, 60f, 14.5f, Palette.MUTED, align = Paint.Align.RIGHT)

    // ---------- 战斗层（随基地受击轻微震动） ----------
    val shx = sin(t * 71f) * fx.shake * 3.2f
    val shy = cos(t * 57f) * fx.shake * 2.2f
    c.save()
    c.translate(shx, shy)

    fx.drawEnemies(c)
    fx.drawAirstrike(c)

    // 基地耐久条（在敌人下方、防线之上）
    val frac = if (n.barricadeMax > 0.0) (n.barricade / n.barricadeMax).toFloat().coerceIn(0f, 1f) else 0f
    val hurting = fx.redFlash > 0.22f || frac <= 0.25f
    Ui.text(c, "基地耐久", 240f, 424f, 13.5f, if (hurting) Palette.RED else Palette.MUTED, bold = hurting)
    Ui.text(
        c, "${n.barricade.toInt()} / ${n.barricadeMax.toInt()}", 1040f, 424f, 17f,
        if (hurting) Palette.RED else Palette.ACCENT, bold = true, align = Paint.Align.RIGHT
    )
    Ui.progress(c, RectF(240f, 434f, 1040f, 456f), frac, hpColor(frac), 0xFF241C3A.toInt())
    for (k in 1..3) {
        val x = 240f + 200f * k
        Ui.line(c, x, 438f, x, 452f, Ui.alpha(Palette.BG, 0.6f), 2f)
    }

    // 枪口火光 / 弹道 / 碎片 / 飘字 / 点击环
    fx.drawMuzzle(c)
    fx.drawTracers(c)
    fx.drawShards(c)
    fx.drawFloats(c)
    fx.drawTap(c)
    c.restore()

    // ---------- 消息横幅 + 倒计时（压在场景上方，保证可读） ----------
    val msg = if (n.message.isNotEmpty()) n.message else "点击敌人开火"
    val msgColor = when {
        n.state == NightState.WON -> Palette.GREEN
        n.state == NightState.LOST -> Palette.RED
        n.message.contains("弹匣空了") -> Palette.RED
        n.message.contains("装填完毕") -> Palette.GREEN
        n.message.contains("空袭") || n.message.contains("干扰") || n.message.contains("第二波") -> Palette.PINK
        else -> Palette.ACCENT
    }
    val mw = Ui.textWidth(msg, 19f, true) + 56f
    Ui.roundRect(
        c, RectF(640f - mw * 0.5f, 92f, 640f + mw * 0.5f, 136f),
        Ui.alpha(Palette.PANEL, 0.93f), Ui.alpha(Palette.GOLD, 0.35f), 22f, 1.2f
    )
    Ui.text(c, msg, 640f, 122f, 19f, msgColor, bold = true, align = Paint.Align.CENTER)
    if (n.waveGap > 0.0 && n.state == NightState.RUNNING) {
        Ui.text(c, "下一波来袭倒计时 ${String.format(Locale.US, "%.1f", n.waveGap)}s", 640f, 160f, 13.5f, Palette.MUTED, align = Paint.Align.CENTER)
    }

    // ---------- 底部 HUD（不随震动） ----------
    // A：剩余敌人
    Ui.roundRect(c, RectF(48f, 532f, 360f, 628f), Palette.PANEL, Palette.LINE, 14f, 1.2f)
    Ui.text(c, "剩余敌人", 70f, 558f, 13f, Palette.MUTED)
    Ui.text(c, "${n.aliveNormal + n.aliveSpecial}", 70f, 606f, 38f, Palette.ACCENT, bold = true)
    val normalTxt = "普通 ${n.aliveNormal}"
    Ui.text(c, normalTxt, 150f, 600f, 14.5f, Palette.MUTED)
    val normalW = Ui.textWidth(normalTxt, 14.5f)
    Ui.text(
        c, " · 特感 ${n.aliveSpecial}", 150f + normalW, 600f, 14.5f,
        if (n.aliveSpecial > 0) Palette.PINK else Palette.MUTED
    )

    // B：弹匣 + 换弹
    val mag = n.ammoMax
    val reloadSeconds = n.config.reloadSeconds
    val reloadProg = if (n.reloading && reloadSeconds > 0.0) {
        (1.0 - n.reloadLeft / reloadSeconds).coerceIn(0.0, 1.0)
    } else {
        0.0
    }
    val loading = if (n.reloading) (mag * reloadProg).toInt() else 0
    Ui.roundRect(
        c, RectF(376f, 532f, 896f, 628f), Palette.PANEL,
        if (n.ammo <= 0 && !n.reloading) Ui.alpha(Palette.RED, 0.55f) else Palette.LINE, 14f, 1.2f
    )
    Ui.text(c, "弹匣", 398f, 558f, 13f, Palette.MUTED)
    val ammoCol = when {
        n.reloading -> Palette.MUTED
        n.ammo <= 0 -> Palette.RED
        else -> Palette.ACCENT
    }
    Ui.text(c, "${n.ammo} / $mag", 398f, 606f, 32f, ammoCol, bold = true)

    val pipsL = 516f
    val pipsR = 758f
    val pipGap = if (mag > 10) 4f else 7f
    var pipW = ((pipsR - pipsL) - pipGap * (mag - 1)) / mag
    if (pipW > 26f) pipW = 26f
    if (pipW < 3f) pipW = 3f
    val pipsTotal = mag * pipW + (mag - 1) * pipGap
    val pipsX = pipsL + (pipsR - pipsL - pipsTotal) * 0.5f
    for (i in 0 until mag) {
        val px = pipsX + i * (pipW + pipGap)
        val pr = RectF(px, 590f, px + pipW, 605f)
        when {
            i < n.ammo -> Ui.roundRect(c, pr, if (n.ammo <= 0) Palette.RED else Palette.ACCENT, radius = 3f)
            i < n.ammo + loading -> Ui.roundRect(c, pr, Ui.alpha(Palette.ACCENT, 0.36f), radius = 3f)
            else -> Ui.roundRect(c, pr, Palette.PANEL_DIM, Palette.LINE_SOFT, 3f, 1f)
        }
    }

    val rr = RectF(772f, 546f, 872f, 614f)
    when {
        n.reloading -> {
            Ui.roundRect(c, rr, Palette.PANEL_DIM, Ui.alpha(Palette.GOLD, 0.45f), 12f, 1.3f)
            Ui.text(c, "换弹中", rr.centerX(), 568f, 13.5f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
            Ui.text(c, String.format(Locale.US, "%.1fs", maxOf(0.0, n.reloadLeft)), rr.centerX(), 588f, 15f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
            Ui.progress(c, RectF(rr.left + 10f, 598f, rr.right - 10f, 604f), reloadProg.toFloat(), Palette.GOLD, 0xFF2A2140.toInt())
        }
        n.ammo < mag -> {
            val pressed = pressedId == "night_reload"
            if (n.ammo <= 0) {
                // 弹匣空了：金色主按钮 + 脉冲外环，引导换弹
                Ui.roundRect(c, rr, if (pressed) 0xFFB88A4B.toInt() else Palette.GOLD, Palette.ACCENT, 12f, 1.6f)
                Ui.text(c, "换弹", rr.centerX(), rr.centerY() + 7f, 21f, Palette.INK, bold = true, align = Paint.Align.CENTER)
                val pulse = 0.5f + 0.5f * sin(t * 5f)
                Ui.roundRect(
                    c, RectF(rr.left - 3f, rr.top - 3f, rr.right + 3f, rr.bottom + 3f), 0,
                    Ui.alpha(Palette.ACCENT, 0.25f + 0.45f * pulse), 14f, 2f
                )
            } else {
                Ui.roundRect(c, rr, if (pressed) 0xFF3A2C52.toInt() else Ui.alpha(Palette.GOLD, 0.15f), Palette.GOLD, 12f, 1.4f)
                Ui.text(c, "换弹", rr.centerX(), rr.centerY() + 7f, 21f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
            }
            hit("night_reload", rr)
        }
        else -> {
            Ui.roundRect(c, rr, Palette.PANEL_DIM, Palette.LINE_SOFT, 12f, 1.2f)
            Ui.text(c, "弹匣已满", rr.centerX(), rr.centerY() + 5f, 13.5f, Palette.DIM, align = Paint.Align.CENTER)
        }
    }

    // C：空袭（手动）
    val aR = RectF(912f, 532f, 1232f, 628f)
    val canStrike = n.airstrikeAvailable && !n.airstrikeUsed && n.state == NightState.RUNNING
    if (canStrike) {
        Ui.roundRect(c, aR, if (pressedId == "night_airstrike") 0xFFC24A5C.toInt() else Palette.RED, Palette.PINK, 16f, 1.5f)
        Ui.text(c, "空袭支援", aR.centerX(), 568f, 22f, Palette.INK, bold = true, align = Paint.Align.CENTER)
        val dmg = (n.config.airstrikeDamage * (1.0 - n.jamming)).toInt()
        Ui.text(c, "预计伤害 $dmg", aR.centerX(), 598f, 13.5f, Ui.alpha(Palette.INK, 0.82f), bold = true, align = Paint.Align.CENTER)
        hit("night_airstrike", aR)
    } else {
        Ui.roundRect(c, aR, Palette.PANEL, Palette.LINE, 16f, 1.2f)
        val title: String
        val sub: String
        when {
            n.airstrikeUsed -> {
                title = "空袭已使用"
                sub = "支援已抵达"
            }
            !n.airstrikeAvailable -> {
                title = "空袭未解锁"
                sub = "电台修复至 100%"
            }
            else -> {
                title = "空袭待命"
                sub = "守夜结束"
            }
        }
        Ui.text(c, title, aR.centerX(), 568f, 19f, Palette.DIM, bold = true, align = Paint.Align.CENTER)
        Ui.text(c, sub, aR.centerX(), 598f, 13f, Palette.DIM, align = Paint.Align.CENTER)
    }

    // ---------- 底部提示 ----------
    Ui.text(c, "点击敌人开火 · 点空白处打最靠前", 640f, 668f, 17f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
    Ui.text(c, "弹匣空了点「换弹」 · 返回键可放弃本局", 640f, 694f, 13f, Palette.DIM, align = Paint.Align.CENTER)
}

// ==========================================================================
// RESULT 结算（含特感击杀 / 噪音影响 / 角色贡献）
// ==========================================================================

fun GameView.drawResult(c: Canvas) {
    val s = summary ?: return
    val won = s.nightWon

    Ui.text(c, "NIGHT REPORT · 守夜结算", 640f, 36f, 14f, Palette.MUTED, align = Paint.Align.CENTER)
    Ui.text(c, if (won) "守夜成功" else "防线失守", 640f, 100f, 58f, if (won) Palette.GREEN else Palette.RED, bold = true, align = Paint.Align.CENTER)
    Ui.roundRect(c, RectF(580f, 116f, 700f, 120f), if (won) Palette.GREEN else Palette.RED, radius = 2f)
    Ui.text(
        c, if (won) "天亮了，电台还在响。" else "余烬未灭，下一次会更好。",
        640f, 148f, 18.5f, Palette.MUTED, align = Paint.Align.CENTER
    )

    // ---------- 得分 + 统计卡 ----------
    Ui.roundRect(
        c, RectF(300f, 166f, 980f, 402f), Palette.PANEL,
        if (won) Ui.alpha(Palette.GOLD, 0.4f) else Ui.alpha(Palette.RED, 0.4f), 20f, 1.6f
    )
    Ui.text(c, "本局得分", 640f, 194f, 13f, Palette.MUTED, align = Paint.Align.CENTER)
    Ui.text(c, "${s.score}", 640f, 254f, 64f, Palette.GOLD, bold = true, align = Paint.Align.CENTER)
    Ui.line(c, 344f, 272f, 936f, 272f, Palette.LINE, 1.2f)

    val labels = arrayOf("剩余废料", "电台修复", "噪音", "基地耐久", "到达波次", "特感击杀")
    val values = arrayOf(
        "${s.scrapLeft}", "${s.repair}%", "${s.noise}",
        "${s.barricadeLeft.toInt()}", "${s.waveReached} / 2", "${s.specialKills} / ${s.specialsTotal}"
    )
    val colors = arrayOf(
        Palette.GOLD,
        if (s.repair >= 100) Palette.GREEN else Palette.ACCENT,
        Palette.PINK,
        if (s.barricadeLeft > 0.0) Palette.GREEN else Palette.RED,
        Palette.ACCENT,
        if (s.specialsTotal > 0 && s.specialKills >= s.specialsTotal) Palette.GREEN else Palette.PINK
    )
    for (i in 0 until 6) {
        val x = 380f + i * 104f
        Ui.text(c, labels[i], x, 296f, 12f, Palette.MUTED, align = Paint.Align.CENTER)
        Ui.text(c, values[i], x, 328f, 22f, colors[i], bold = true, align = Paint.Align.CENTER)
    }

    // 噪音影响一行
    val jamPct = Math.round(s.noiseJam * 100.0).toInt()
    val nA = "噪音影响"
    val nB = "：+${s.noiseEnemies} 敌人 · 干扰 +$jamPct%"
    val nAW = Ui.textWidth(nA, 14f, true)
    val nBW = Ui.textWidth(nB, 14f, true)
    val nX = 640f - (nAW + nBW) * 0.5f
    Ui.text(c, nA, nX, 364f, 14f, Palette.PINK, bold = true)
    Ui.text(c, nB, nX + nAW, 364f, 14f, Palette.ACCENT, bold = true)

    // ---------- 角色贡献（按站位；技能描述从 data.characters 按名字匹配） ----------
    Ui.text(c, "角色贡献", 328f, 428f, 12.5f, Palette.GOLD, bold = true)
    Ui.text(c, "按站位统计击杀", 952f, 428f, 11.5f, Palette.DIM, align = Paint.Align.RIGHT)
    val names = s.squadNames
    val kills = s.kills
    val slots = maxOf(names.size, kills.size)
    if (slots <= 0) {
        Ui.text(c, "暂无站位数据（导入存档不含小队信息）", 328f, 454f, 13.5f, Palette.DIM)
    } else {
        for (i in 0 until minOf(slots, 3)) {
            val x = 328f + i * 212f
            val name = names.getOrNull(i) ?: "站位 ${i + 1}"
            val k = kills.getOrNull(i) ?: 0
            Ui.text(c, name, x, 454f, 17f, Palette.TEXT, bold = true)
            Ui.text(c, "击杀 $k", x + 198f, 454f, 13.5f, Palette.ACCENT, bold = true, align = Paint.Align.RIGHT)
            val desc = data.characters.firstOrNull { it.name == name }?.desc
            if (!desc.isNullOrEmpty()) {
                Ui.text(c, Ui.fit(desc, 12.5f, 198f), x, 476f, 12.5f, Palette.MUTED)
            }
        }
    }

    // ---------- 操作按钮 ----------
    val exportR = RectF(372f, 500f, 672f, 560f)
    Ui.primaryButton(c, exportR, "保存并导出JSON", pressed = pressedId == "res_export", size = 21f)
    hit("res_export", exportR)

    val saveR = RectF(688f, 500f, 908f, 560f)
    Ui.secondaryButton(c, saveR, "仅保存到本机", pressed = pressedId == "res_save", size = 19f)
    hit("res_save", saveR)

    val paramsR = RectF(442f, 574f, 642f, 622f)
    Ui.secondaryButton(c, paramsR, "导出参数JSON", pressed = pressedId == "res_params", size = 17f)
    hit("res_params", paramsR)

    val titleR = RectF(658f, 574f, 838f, 622f)
    Ui.ghostButton(c, titleR, "返回标题", pressed = pressedId == "res_title", size = 17f)
    hit("res_title", titleR)

    Ui.text(c, "导出的存档 JSON 可在标题页「导入存档」；参数 JSON 可跨设备复用。", 640f, 656f, 13.5f, Palette.MUTED, align = Paint.Align.CENTER)
    if (resultSaved) {
        val time = if (lastSavedAt > 0L) " · ${Ui.formatDateTime(lastSavedAt)}" else ""
        Ui.text(c, "✓ 本局已保存到本机$time", 640f, 684f, 14f, Palette.GREEN, bold = true, align = Paint.Align.CENTER)
    } else {
        Ui.text(c, "本局尚未保存 · 可点「仅保存到本机」", 640f, 684f, 13.5f, Palette.DIM, align = Paint.Align.CENTER)
    }
}
