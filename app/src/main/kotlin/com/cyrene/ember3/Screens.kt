package com.cyrene.ember3

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import com.cyrene.ember3.core.Engine
import com.cyrene.ember3.core.NightRun
import com.cyrene.ember3.core.NightState
import java.util.Locale
import kotlin.math.sin

// ==========================================================================
// 公共装饰 / 文案
// ==========================================================================

private fun backdrop(c: Canvas, glow: Int = Palette.GOLD, gx: Float = 1100f, gy: Float = 100f) {
    Ui.background(c)
    Ui.glow(c, gx, gy, 560f, glow, 0.16f)
    Ui.glow(c, 140f, 660f, 440f, Palette.PINK, 0.09f)
    Ui.glow(c, 1180f, 660f, 400f, Palette.GOLD, 0.07f)
}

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

/** 标题 + 返回按钮的通用页头；返回按钮命中 id 由调用方登记。 */
private fun GameView.drawBackButton(c: Canvas, id: String, label: String, x: Float = 1132f, y: Float = 34f, w: Float = 108f, h: Float = 40f) {
    val r = RectF(x, y, x + w, y + h)
    Ui.smallButton(c, r, label, pressed = pressedId == id)
    hit(id, r)
}

// ==========================================================================
// TITLE 标题
// ==========================================================================

fun GameView.drawTitle(c: Canvas) {
    Ui.background(c, 0xFF0C0A14.toInt(), 0xFF150F22.toInt())
    Ui.glow(c, 640f, 150f, 580f, Palette.GOLD, 0.19f)
    Ui.glow(c, 130f, 650f, 430f, Palette.PINK, 0.10f)
    Ui.glow(c, 1150f, 630f, 430f, Palette.GOLD, 0.08f)

    // 静态余烬
    for (i in 0 until 28) {
        val x = 60f + ((i * 211.7f + 53f) % 1160f)
        val y = 90f + ((i * 97.3f + 31f) % 560f)
        val r = 1.3f + (i % 3) * 0.7f
        val a = 0.14f + (i % 4) * 0.05f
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
    Ui.primaryButton(
        c, startR, "开始游戏",
        enabled = dataOk, pressed = pressedId == "start", size = 24f
    )
    if (dataOk) hit("start", startR)

    val importR = RectF(470f, 456f, 810f, 508f)
    Ui.secondaryButton(
        c, importR, "导入存档",
        enabled = dataOk, pressed = pressedId == "import", size = 19f
    )
    if (dataOk) hit("import", importR)

    // 上次存档摘要 / 空状态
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
        Ui.text(
            c,
            "电台 ${last.repair}%  ·  基地 ${last.barricadeLeft.toInt()}  ·  废料 ${last.scrapLeft}  ·  噪音 ${last.noise}  ·  波次 ${last.waveReached}/2",
            388f, 614f, 15.5f, Palette.MUTED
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
    backdrop(c, Palette.GOLD, 1120f, 90f)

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
        // 顶部角色色条
        Ui.roundRect(c, RectF(x + 22f, top + 14f, x + 66f, top + 18f), col, radius = 2f)
        // 选择徽标
        val bx = x + cardW - 28f
        val by = top + 28f
        if (sel) {
            Ui.circle(c, bx, by, 14f, Palette.GOLD)
            Ui.text(c, "✓", bx, by + 5.5f, 16f, Palette.INK, bold = true, align = Paint.Align.CENTER)
        } else {
            Ui.ring(c, bx, by, 13f, Palette.LINE, 1.6f)
        }
        // 头像：角色色圆环 + 首字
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
// TUNING 调校台
// ==========================================================================

fun GameView.drawTuning(c: Canvas) {
    backdrop(c, Palette.GOLD, 1100f, 80f)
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

    // ---------- 右：规则调校 ----------
    Ui.roundRect(c, RectF(648f, 160f, 1240f, 558f), Palette.PANEL, Palette.LINE, 18f, 1.4f)
    Ui.text(c, "规则调校", 672f, 194f, 20f, Palette.GOLD, bold = true)
    Ui.text(c, "改动即时生效", 1216f, 194f, 13f, Palette.MUTED, align = Paint.Align.RIGHT)

    val fields = params.fields()
    for (i in fields.indices) {
        if (i >= 14) break
        val f = fields[i]
        val col = i / 7
        val row = i % 7
        val colX = 672f + col * 282f
        val rowTop = 210f + row * 44f
        val canDec = f.value > f.min + 1e-6
        val canInc = f.value < f.max - 1e-6

        Ui.text(c, f.label, colX, rowTop + 28f, 15.5f, Palette.TEXT)
        val minusR = RectF(colX + 162f, rowTop + 8f, colX + 188f, rowTop + 36f)
        val plusR = RectF(colX + 236f, rowTop + 8f, colX + 262f, rowTop + 36f)
        Ui.stepButton(c, minusR, "-", canDec, pressedId == "param_dec:${f.key}")
        if (canDec) hit("param_dec:${f.key}", minusR)
        Ui.text(c, Ui.formatParam(f), colX + 212f, rowTop + 28f, 17f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
        Ui.stepButton(c, plusR, "+", canInc, pressedId == "param_inc:${f.key}")
        if (canInc) hit("param_inc:${f.key}", plusR)
        if (row < 6) Ui.line(c, colX, rowTop + 43f, colX + 262f, rowTop + 43f, Palette.LINE_SOFT, 1f)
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
// DAY 白天
// ==========================================================================

fun GameView.drawDay(c: Canvas) {
    backdrop(c, Palette.GOLD, 1080f, 90f)
    val r = run ?: return

    Ui.text(c, "白天 · 搜刮与修复", 44f, 68f, 36f, Palette.GOLD, bold = true)
    Ui.text(c, "天黑之前，把能带的都带上；电台修到 100% 才能在夜里呼叫空袭。", 44f, 98f, 16f, Palette.MUTED)
    drawBackButton(c, "day_back", "返回标题", x = 1124f, y = 34f, w = 116f, h = 40f)

    // ---------- 状态瓦片 ----------
    val bonusHours = r.squad.filter { it.skill == "action_bonus" }.sumOf { it.value }.toInt()
    val totalHours = r.params.actionPoints + bonusHours
    val tileY = 110f
    // 1) 废料
    drawStatTile(c, 40f, tileY, "废料", "${r.scrap}", Palette.GOLD, "可用于调校")
    // 2) 剩余小时
    drawStatTile(c, 344f, tileY, "剩余小时", "${r.hours} / $totalHours", Palette.ACCENT, "行动点")
    // 3) 电台修复
    val repaired = r.repair >= 100
    drawStatTile(
        c, 648f, tileY, "电台修复", "${r.repair}%",
        if (repaired) Palette.GREEN else Palette.ACCENT,
        if (repaired) "空袭解锁" else "满 100% 解锁"
    )
    // 4) 噪音
    drawStatTile(c, 952f, tileY, "噪音", "${r.noise}", if (r.noise > 0) Palette.PINK else Palette.MUTED, "搜刮累积")

    // ---------- 房间 ----------
    val roomW = 384f
    val roomH = 178f
    for (idx in 0 until minOf(r.data.rooms.size, 4)) {
        val room = r.data.rooms[idx]
        val col = idx % 2
        val row = idx / 2
        val x = 40f + col * 398f
        val y = 198f + row * 190f
        val looted = idx in r.looted.indices && r.looted[idx]
        val canLoot = Engine.canLoot(r, idx)
        val pressed = pressedId == "loot:$idx"
        val gain = Engine.lootScrap(r, room)
        val noise = Engine.noisePerLoot(r)

        Ui.roundRect(
            c, RectF(x, y, x + roomW, y + roomH),
            if (looted) Palette.PANEL_DIM else Palette.PANEL,
            if (looted) Palette.LINE_SOFT else if (canLoot) Ui.alpha(Palette.GOLD, 0.42f) else Palette.LINE,
            16f, 1.4f
        )
        Ui.text(c, room.name, x + 20f, y + 32f, 20f, if (looted) Palette.MUTED else Palette.TEXT, bold = true)
        Ui.text(
            c, String.format(Locale.US, "%02d", idx + 1), x + roomW - 20f, y + 32f, 15f,
            Ui.alpha(Palette.GOLD, 0.38f), bold = true, align = Paint.Align.RIGHT
        )
        Ui.text(c, Ui.fit(room.desc, 14f, roomW - 40f), x + 20f, y + 58f, 14f, Palette.MUTED)

        // 信息胶囊：耗时 / 废料 / 噪音
        var tx = x + 20f
        tx += Ui.pill(c, tx, y + 74f, "耗时 ${room.hours}h", 13f, Palette.MUTED, 0xFF1F1836.toInt(), 0xFF2E2648.toInt(), padH = 9f, h = 24f) + 6f
        tx += Ui.pill(c, tx, y + 74f, "废料 +$gain", 13f, Palette.GOLD, Ui.alpha(Palette.GOLD, 0.10f), Ui.alpha(Palette.GOLD, 0.32f), bold = true, padH = 9f, h = 24f) + 6f
        tx += Ui.pill(c, tx, y + 74f, "噪音 +$noise", 13f, Palette.PINK, Ui.alpha(Palette.PINK, 0.08f), Ui.alpha(Palette.PINK, 0.28f), padH = 9f, h = 24f) + 6f

        val br = RectF(x + 16f, y + 116f, x + roomW - 16f, y + 160f)
        when {
            looted -> {
                Ui.roundRect(c, br, Ui.alpha(Palette.GREEN, 0.07f), Ui.alpha(Palette.GREEN, 0.3f), 11f, 1.3f)
                Ui.text(c, "已搜刮 ✓", br.centerX(), br.centerY() + 6f, 16f, Ui.alpha(Palette.GREEN, 0.8f), bold = true, align = Paint.Align.CENTER)
            }
            canLoot -> {
                Ui.roundRect(c, br, if (pressed) 0xFF3A2C52.toInt() else Ui.alpha(Palette.GOLD, 0.16f), Palette.GOLD, 11f, 1.3f)
                Ui.text(c, "搜刮 · 耗时 ${room.hours}h", br.centerX(), br.centerY() + 6f, 17f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
                hit("loot:$idx", br)
            }
            else -> {
                Ui.roundRect(c, br, Palette.PANEL_DIM, Palette.LINE_SOFT, 11f, 1.2f)
                Ui.text(c, "行动点不足（需 ${room.hours}h）", br.centerX(), br.centerY() + 6f, 15f, Palette.DIM, align = Paint.Align.CENTER)
            }
        }
    }

    // ---------- 右：修电台 ----------
    val panelR = RectF(846f, 198f, 1240f, 566f)
    Ui.roundRect(c, panelR, Palette.PANEL, if (repaired) Ui.alpha(Palette.GREEN, 0.55f) else Palette.LINE, 18f, 1.4f)
    Ui.text(c, "修电台", 874f, 238f, 22f, Palette.GOLD, bold = true)
    Ui.text(c, "目标 100%", 1212f, 238f, 13f, Palette.MUTED, align = Paint.Align.RIGHT)
    Ui.text(c, "当前修复进度", 874f, 268f, 13f, Palette.MUTED)
    Ui.text(c, "${r.repair}%", 874f, 332f, 62f, if (repaired) Palette.GREEN else Palette.ACCENT, bold = true)
    Ui.progress(c, RectF(874f, 348f, 1212f, 368f), r.repair / 100f, if (repaired) Palette.GREEN else Palette.GOLD)

    val gain = Engine.repairGain(r)
    val repairHours = r.params.repairHours
    val canRepair = Engine.canRepair(r)
    Ui.text(c, "每次 +$gain% · 耗时 ${repairHours}h", 874f, 404f, 16f, Palette.ACCENT, bold = true)
    when {
        repaired -> Ui.text(c, "电台已修复 · 空袭支援已解锁", 874f, 430f, 14f, Palette.GREEN)
        canRepair -> Ui.text(c, "修好电台即可在夜间呼叫空袭支援", 874f, 430f, 14f, Palette.MUTED)
        else -> Ui.text(c, "行动点不足，暂时无法继续修复", 874f, 430f, 14f, Palette.RED)
    }

    val br = RectF(874f, 452f, 1212f, 514f)
    when {
        repaired -> {
            Ui.roundRect(c, br, Ui.alpha(Palette.GREEN, 0.12f), Ui.alpha(Palette.GREEN, 0.45f), 14f, 1.5f)
            Ui.text(c, "电台已修复 ✓", br.centerX(), br.centerY() + 7f, 20f, Palette.GREEN, bold = true, align = Paint.Align.CENTER)
        }
        canRepair -> {
            Ui.primaryButton(c, br, "修电台 · +$gain%（耗时 ${repairHours}h）", pressed = pressedId == "repair", size = 20f)
            hit("repair", br)
        }
        else -> Ui.primaryButton(c, br, "行动点不足（需 ${repairHours}h）", enabled = false, size = 19f)
    }

    val equipNames = r.upgrades.mapNotNull { id -> data.items.firstOrNull { it.id == id }?.name }
    Ui.text(
        c, Ui.fit("装备：" + (if (equipNames.isEmpty()) "无" else equipNames.joinToString(" · ")), 13.5f, 338f),
        874f, 546f, 13.5f, Palette.MUTED
    )

    // ---------- 日志（最近 5 行） ----------
    Ui.roundRect(c, RectF(40f, 582f, 940f, 700f), Palette.PANEL, Palette.LINE, 14f, 1.3f)
    Ui.roundRect(c, RectF(56f, 596f, 59f, 686f), Palette.GOLD, radius = 2f)
    val logLines = r.log.takeLast(5)
    if (logLines.isEmpty()) {
        Ui.text(c, "暂无行动记录", 74f, 612f, 14.5f, Palette.DIM)
    } else {
        logLines.forEachIndexed { i, line ->
            val isLast = i == logLines.size - 1
            Ui.text(c, Ui.fit(line, 14.5f, 844f), 74f, 604f + i * 18f, 14.5f, if (isLast) Palette.ACCENT else Palette.MUTED, bold = isLast)
        }
    }

    // ---------- 进入夜晚 ----------
    Ui.text(c, "两波防守 · 守住电台", 1106f, 596f, 13f, Palette.MUTED, align = Paint.Align.CENTER)
    val nightR = RectF(972f, 608f, 1240f, 682f)
    Ui.primaryButton(c, nightR, "进入夜晚 →", pressed = pressedId == "day_night", size = 24f)
    hit("day_night", nightR)
}

private fun drawStatTile(c: Canvas, x: Float, y: Float, label: String, value: String, color: Int, sub: String) {
    Ui.roundRect(c, RectF(x, y, x + 288f, y + 74f), Palette.PANEL, Palette.LINE, 14f, 1.2f)
    Ui.roundRect(c, RectF(x + 14f, y + 17f, x + 18f, y + 57f), color, radius = 2f)
    Ui.text(c, label, x + 30f, y + 28f, 13f, Palette.MUTED)
    Ui.text(c, value, x + 30f, y + 60f, 26f, color, bold = true)
    if (sub.isNotEmpty()) {
        Ui.text(c, sub, x + 274f, y + 60f, 12.5f, Palette.DIM, align = Paint.Align.RIGHT)
    }
}

// ==========================================================================
// NIGHT 夜晚
// ==========================================================================

fun GameView.drawNight(c: Canvas) {
    val n = night ?: return
    val t = n.time.toFloat()

    // 夜色背景 + 红色危险光
    Ui.background(c, 0xFF0B0813.toInt(), 0xFF1C101E.toInt())
    Ui.glow(c, 640f, 130f, 560f, Palette.RED, 0.16f)
    Ui.glow(c, 100f, 620f, 420f, Palette.PINK, 0.10f)
    Ui.glow(c, 1190f, 580f, 420f, Palette.GOLD, 0.08f)

    // 飘动火星
    for (i in 0 until 34) {
        val sx = 70f + ((i * 173.3f + 41f) % 1140f)
        val speed = 16f + (i % 6) * 9f
        val sy = 110f + ((i * 71.9f + t * speed) % 470f)
        val wob = sin(t * (0.8f + (i % 4) * 0.3f) + i * 1.3f) * 14f
        val a = 0.10f + 0.16f * (0.5f + 0.5f * sin(t * 2.0f + i * 1.9f))
        val color = if (i % 4 == 0) Palette.PINK else Palette.GOLD
        Ui.circle(c, sx + wob, sy, 1.6f + (i % 3) * 0.8f, Ui.alpha(color, a))
    }

    // 顶部：标题 + 波次 + 用时
    Ui.text(c, "夜晚 · 守卫电台", 48f, 64f, 28f, Palette.GOLD, bold = true)
    val titleW = Ui.textWidth("夜晚 · 守卫电台", 28f, true)
    Ui.pill(
        c, 48f + titleW + 16f, 38f, "波次 ${n.waveIndex + 1} / ${n.totalWaves}", 15f,
        Palette.ACCENT, Palette.PANEL_HI, Ui.alpha(Palette.GOLD, 0.55f), bold = true, padH = 14f, h = 32f
    )
    Ui.text(c, "用时 ${clockText(n.time)}", 1232f, 60f, 15f, Palette.MUTED, align = Paint.Align.RIGHT)

    // 消息横幅
    val msg = if (n.message.isNotEmpty()) n.message else "守住防线"
    val msgColor = when {
        n.state == NightState.WON -> Palette.GREEN
        n.state == NightState.LOST -> Palette.RED
        n.jamming > 0.0 -> Palette.PINK
        else -> Palette.ACCENT
    }
    val mw = Ui.textWidth(msg, 20f, true) + 56f
    Ui.roundRect(c, RectF(640f - mw * 0.5f, 92f, 640f + mw * 0.5f, 136f), Ui.alpha(Palette.PANEL, 0.9f), Ui.alpha(Palette.GOLD, 0.35f), 22f, 1.2f)
    Ui.text(c, msg, 640f, 122f, 20f, msgColor, bold = true, align = Paint.Align.CENTER)
    if (n.waveGap > 0.0 && n.state == NightState.RUNNING) {
        Ui.text(c, "下一波来袭倒计时 ${String.format(Locale.US, "%.1f", n.waveGap)}s", 640f, 160f, 13.5f, Palette.MUTED, align = Paint.Align.CENTER)
    }

    // 敌群
    drawNightHorde(c, n, t)

    // 准星扩散效果
    val age = SystemClock.uptimeMillis() - tapAt
    if (age >= 0L && age <= 260L) {
        val f = age / 260f
        val rr = 12f + f * 28f
        val a = (1f - f) * 0.95f
        Ui.ring(c, tapX, tapY, rr, Ui.alpha(Palette.ACCENT, a), 2.5f)
        Ui.ring(c, tapX, tapY, 5f, Ui.alpha(Palette.ACCENT, a), 2f)
        Ui.line(c, tapX - rr - 9f, tapY, tapX - rr + 2f, tapY, Ui.alpha(Palette.ACCENT, a), 2.5f)
        Ui.line(c, tapX + rr - 2f, tapY, tapX + rr + 9f, tapY, Ui.alpha(Palette.ACCENT, a), 2.5f)
        Ui.line(c, tapX, tapY - rr - 9f, tapX, tapY - rr + 2f, Ui.alpha(Palette.ACCENT, a), 2.5f)
        Ui.line(c, tapX, tapY + rr - 2f, tapX, tapY + rr + 9f, Ui.alpha(Palette.ACCENT, a), 2.5f)
    }

    // 基地耐久条
    val frac = if (n.barricadeMax > 0.0) (n.barricade / n.barricadeMax).toFloat().coerceIn(0f, 1f) else 0f
    val barColor = when {
        frac > 0.5f -> Palette.GREEN
        frac > 0.25f -> Palette.GOLD
        else -> Palette.RED
    }
    Ui.text(c, "基地耐久", 240f, 440f, 14f, Palette.MUTED)
    Ui.text(
        c, "${n.barricade.toInt()} / ${n.barricadeMax.toInt()}", 1040f, 440f, 17f,
        if (frac <= 0.25f) Palette.RED else Palette.ACCENT, bold = true, align = Paint.Align.RIGHT
    )
    Ui.progress(c, RectF(240f, 452f, 1040f, 480f), frac, barColor, 0xFF241C3A.toInt())
    for (k in 1..3) {
        val x = 240f + 200f * k
        Ui.line(c, x, 456f, x, 476f, Ui.alpha(Palette.BG, 0.6f), 2f)
    }

    // ---------- 底部 HUD ----------
    // A：剩余敌人
    Ui.roundRect(c, RectF(48f, 532f, 372f, 624f), Palette.PANEL, Palette.LINE, 14f, 1.2f)
    Ui.text(c, "剩余敌人", 70f, 558f, 13f, Palette.MUTED)
    Ui.text(c, "${n.aliveNormal + n.aliveSpecial}", 70f, 606f, 38f, Palette.ACCENT, bold = true)
    val normalTxt = "普通 ${n.aliveNormal}"
    Ui.text(c, normalTxt, 156f, 600f, 14.5f, Palette.MUTED)
    val normalW = Ui.textWidth(normalTxt, 14.5f)
    Ui.text(
        c, " · 特感 ${n.aliveSpecial}", 156f + normalW, 600f, 14.5f,
        if (n.aliveSpecial > 0) Palette.PINK else Palette.MUTED
    )

    // B：军方干扰
    Ui.roundRect(c, RectF(388f, 532f, 712f, 624f), Palette.PANEL, Palette.LINE, 14f, 1.2f)
    val jamPct = (n.jamming * 100.0).toInt()
    Ui.text(c, "军方干扰", 410f, 558f, 13f, Palette.MUTED)
    val jamTxt = "$jamPct%"
    Ui.text(c, jamTxt, 410f, 600f, 34f, if (jamPct > 0) Palette.PINK else Palette.GREEN, bold = true)
    val jamW = Ui.textWidth(jamTxt, 34f, true)
    Ui.text(
        c, if (jamPct > 0) "空袭威力 -$jamPct%" else "信号清晰", 410f + jamW + 12f, 598f, 13.5f, Palette.MUTED
    )
    Ui.progress(c, RectF(410f, 608f, 690f, 616f), n.jamming.coerceIn(0.0, 1.0).toFloat(), Palette.PINK, 0xFF241C3A.toInt())

    // C：已击杀
    Ui.roundRect(c, RectF(728f, 532f, 952f, 624f), Palette.PANEL, Palette.LINE, 14f, 1.2f)
    Ui.text(c, "已击杀", 750f, 558f, 13f, Palette.MUTED)
    Ui.text(c, "${n.killed}", 750f, 606f, 38f, Palette.ACCENT, bold = true)
    val killW = Ui.textWidth("${n.killed}", 38f, true)
    Ui.text(c, "波次 ${n.waveIndex + 1} / ${n.totalWaves}", 750f + killW + 10f, 600f, 13.5f, Palette.MUTED)

    // 空袭
    val aR = RectF(972f, 532f, 1232f, 624f)
    val canStrike = n.airstrikeAvailable && !n.airstrikeUsed && n.state == NightState.RUNNING
    if (canStrike) {
        Ui.roundRect(c, aR, if (pressedId == "night_airstrike") 0xFFC24A5C.toInt() else Palette.RED, Palette.PINK, 16f, 1.5f)
        Ui.text(c, "空袭支援", aR.centerX(), 566f, 22f, Palette.INK, bold = true, align = Paint.Align.CENTER)
        val dmg = (n.config.airstrikeDamage * (1.0 - n.jamming)).toInt()
        Ui.text(c, "预计伤害 $dmg", aR.centerX(), 596f, 13.5f, Ui.alpha(Palette.INK, 0.82f), bold = true, align = Paint.Align.CENTER)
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
        Ui.text(c, title, aR.centerX(), 566f, 19f, Palette.DIM, bold = true, align = Paint.Align.CENTER)
        Ui.text(c, sub, aR.centerX(), 596f, 13f, Palette.DIM, align = Paint.Align.CENTER)
    }

    // 提示
    Ui.text(c, "点击画面集中火力", 640f, 668f, 18f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
    Ui.text(c, "返回键可放弃本局", 640f, 694f, 13f, Palette.DIM, align = Paint.Align.CENTER)
}

/** 敌群：普通感染者按 6 个一排居中排布；咆哮者更大、带脉动光环与名牌。 */
private fun drawNightHorde(c: Canvas, n: NightRun, t: Float) {
    val showNormal = minOf(n.aliveNormal, 30)
    val rows = (showNormal + 5) / 6
    for (row in 0 until rows) {
        val inRow = minOf(6, showNormal - row * 6)
        if (inRow <= 0) continue
        val startX = 640f - (inRow - 1) * 54f
        val baseY = 386f - row * 44f
        for (k in 0 until inRow) {
            val i = row * 6 + k
            val x = startX + k * 108f + sin(t * 1.2f + i * 0.9f) * 8f + ((i * 29) % 15 - 7)
            val y = baseY + sin(t * 2.6f + i * 1.7f) * 6f
            Ui.circle(c, x, y, 23f, Ui.alpha(Palette.RED, 0.10f))
            Ui.circle(c, x, y, 13f, Palette.RED)
            Ui.circle(c, x, y, 7.5f, 0xFF7A2C3D.toInt())
            Ui.circle(c, x - 4.6f, y - 3f, 1.9f, Palette.ACCENT)
            Ui.circle(c, x + 4.6f, y - 3f, 1.9f, Palette.ACCENT)
        }
    }
    val sp = minOf(n.aliveSpecial, 3)
    for (i in 0 until sp) {
        val x = 640f + (i - (sp - 1) * 0.5f) * 220f + sin(t * 1.1f + i * 1.7f) * 16f
        val y = 244f + (i % 2) * 22f + sin(t * 1.8f + i) * 8f
        val pulse = 0.5f + 0.5f * sin(t * 4f + i)
        Ui.circle(c, x, y, 42f + pulse * 6f, Ui.alpha(Palette.PINK, 0.10f + 0.06f * pulse))
        Ui.circle(c, x, y, 27f, Palette.PINK)
        Ui.circle(c, x, y, 18f, 0xFF9C3D63.toInt())
        Ui.circle(c, x - 9f, y - 5f, 3.2f, Palette.ACCENT)
        Ui.circle(c, x + 9f, y - 5f, 3.2f, Palette.ACCENT)
        Ui.text(c, "咆哮者", x, y + 50f, 13f, Palette.PINK, bold = true, align = Paint.Align.CENTER)
    }
}

// ==========================================================================
// RESULT 结算
// ==========================================================================

fun GameView.drawResult(c: Canvas) {
    val s = summary ?: return
    val won = s.nightWon
    Ui.background(c, 0xFF0B0813.toInt(), if (won) 0xFF141221.toInt() else 0xFF1C0E18.toInt())
    Ui.glow(c, 640f, 150f, 600f, if (won) Palette.GOLD else Palette.RED, 0.20f)
    Ui.glow(c, 120f, 650f, 420f, Palette.PINK, 0.08f)
    Ui.glow(c, 1160f, 650f, 420f, Palette.GREEN, 0.06f)

    Ui.text(c, "NIGHT REPORT · 守夜结算", 640f, 46f, 14f, Palette.MUTED, align = Paint.Align.CENTER)
    Ui.text(c, if (won) "守夜成功" else "防线失守", 640f, 120f, 64f, if (won) Palette.GREEN else Palette.RED, bold = true, align = Paint.Align.CENTER)
    Ui.roundRect(c, RectF(578f, 138f, 702f, 142f), if (won) Palette.GREEN else Palette.RED, radius = 2f)
    Ui.text(
        c, if (won) "天亮了，电台还在响。" else "余烬未灭，下一次会更好。",
        640f, 172f, 19f, Palette.MUTED, align = Paint.Align.CENTER
    )

    // 结算卡
    Ui.roundRect(c, RectF(300f, 194f, 980f, 420f), Palette.PANEL, if (won) Ui.alpha(Palette.GOLD, 0.4f) else Ui.alpha(Palette.RED, 0.4f), 20f, 1.6f)
    Ui.text(c, "本局得分", 640f, 228f, 13.5f, Palette.MUTED, align = Paint.Align.CENTER)
    Ui.text(c, "${s.score}", 640f, 300f, 74f, Palette.GOLD, bold = true, align = Paint.Align.CENTER)
    Ui.line(c, 344f, 322f, 936f, 322f, Palette.LINE, 1.2f)

    val labels = arrayOf("剩余废料", "电台修复", "噪音", "基地耐久", "到达波次")
    val values = arrayOf(
        "${s.scrapLeft}", "${s.repair}%", "${s.noise}",
        "${s.barricadeLeft.toInt()}", "${s.waveReached} / 2"
    )
    val colors = arrayOf(
        Palette.GOLD,
        if (s.repair >= 100) Palette.GREEN else Palette.ACCENT,
        Palette.PINK,
        if (s.barricadeLeft > 0.0) Palette.GREEN else Palette.RED,
        Palette.ACCENT
    )
    for (i in 0 until 5) {
        val x = 340f + i * 122f + 56f
        Ui.text(c, labels[i], x, 350f, 12.5f, Palette.MUTED, align = Paint.Align.CENTER)
        Ui.text(c, values[i], x, 390f, 24f, colors[i], bold = true, align = Paint.Align.CENTER)
    }

    // 操作按钮
    val exportR = RectF(372f, 446f, 672f, 510f)
    Ui.primaryButton(c, exportR, "保存并导出JSON", pressed = pressedId == "res_export", size = 21f)
    hit("res_export", exportR)

    val saveR = RectF(688f, 446f, 908f, 510f)
    Ui.secondaryButton(c, saveR, "仅保存到本机", pressed = pressedId == "res_save", size = 19f)
    hit("res_save", saveR)

    val paramsR = RectF(442f, 526f, 642f, 576f)
    Ui.secondaryButton(c, paramsR, "导出参数JSON", pressed = pressedId == "res_params", size = 17f)
    hit("res_params", paramsR)

    val titleR = RectF(658f, 526f, 838f, 576f)
    Ui.ghostButton(c, titleR, "返回标题", pressed = pressedId == "res_title", size = 17f)
    hit("res_title", titleR)

    Ui.text(c, "导出的存档 JSON 可在标题页「导入存档」；参数 JSON 可跨设备复用。", 640f, 622f, 13.5f, Palette.MUTED, align = Paint.Align.CENTER)
    if (resultSaved) {
        val time = if (lastSavedAt > 0L) " · ${Ui.formatDateTime(lastSavedAt)}" else ""
        Ui.text(c, "✓ 本局已保存到本机$time", 640f, 654f, 14f, Palette.GREEN, bold = true, align = Paint.Align.CENTER)
    } else {
        Ui.text(c, "本局尚未保存 · 可点「仅保存到本机」", 640f, 654f, 13.5f, Palette.DIM, align = Paint.Align.CENTER)
    }
}
