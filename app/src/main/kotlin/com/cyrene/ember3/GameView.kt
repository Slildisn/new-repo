package com.cyrene.ember3

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.cyrene.ember3.core.DataLoader
import com.cyrene.ember3.core.Engine
import com.cyrene.ember3.core.GameData
import com.cyrene.ember3.core.NightRun
import com.cyrene.ember3.core.NightState
import com.cyrene.ember3.core.RunState
import com.cyrene.ember3.core.RunSummary
import com.cyrene.ember3.core.TuningParams

/** 画面状态机。 */
enum class Screen { TITLE, SELECT, TUNING, DAY, NIGHT, RESULT }

/** GameView 向宿主（MainActivity）请求的能力：音频与 SAF。 */
interface GameHost {
    fun pauseBgm()
    fun resumeBgm()
    fun releaseBgm()
    fun requestOpenSave()
    fun requestCreateDocument(kind: String, fileName: String, content: String)
}

/**
 * 整个游戏的自绘 View：
 * - 1280x720 虚拟舞台等比缩放居中（扣除刘海/系统栏安全区），触摸坐标反算回虚拟坐标；
 * - 状态机 TITLE / SELECT / TUNING / DAY / NIGHT / RESULT；
 * - 夜间用 postDelayed(~16ms) 驱动 NightRun.tick(dt)，切后台/返回时立即停止；
 * - 按钮为自绘矩形 + Hit 列表命中，不依赖任何 AndroidX / 资源 R。
 */
class GameView(context: Context, private val host: GameHost) : View(context) {

    // ---------- 数据与持久化 ----------

    val data: GameData = loadGameData(context)
        ?: GameData(emptyList(), emptyList(), emptyList(), emptyList(), TuningParams())
    val dataOk: Boolean = data.characters.size >= 3 && data.rooms.isNotEmpty() && data.waves.isNotEmpty()

    var params: TuningParams = TuningParams.fromJson(data.defaultParams.toJson())
        private set

    var screen: Screen = Screen.TITLE
        private set

    var run: RunState? = null
        private set
    var night: NightRun? = null
        private set
    var summary: RunSummary? = null
        private set

    /** 上次保存到本机的结算（标题页展示）。 */
    var lastSummary: RunSummary? = null
        private set
    var lastSavedAt: Long = 0L
        private set

    /** 本局结算是否已写入 SharedPreferences（结算页底部提示）。 */
    var resultSaved: Boolean = false
        private set

    /** 已选角色 id（保持点选顺序）。 */
    val selected: MutableSet<String> = LinkedHashSet()

    /** 轻提示（错误/成功反馈），绘制在最上层。 */
    var notice: String = ""
        private set
    private var noticeUntil: Long = 0L

    /** 当前按下的按钮 id，用于按压态视觉。 */
    var pressedId: String? = null
        private set

    /** 最近一次集中火力点击的虚拟坐标与时间（用于准星扩散动效）。 */
    var tapX: Float = 640f
        private set
    var tapY: Float = 360f
        private set
    var tapAt: Long = 0L
        private set

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---------- 舞台缩放 / 安全区 ----------

    private var stageScale = 1f
    private var stageOx = 0f
    private var stageOy = 0f
    private var safeLeft = 0
    private var safeTop = 0
    private var safeRight = 0
    private var safeBottom = 0

    // ---------- 命中 ----------

    private val hits = ArrayList<Hit>()
    private var hitsScreen: Screen? = null

    // ---------- 夜间循环 ----------

    private var hostResumed = false
    private var lastTick = 0L
    private var endPending = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            val n = night
            if (!hostResumed || screen != Screen.NIGHT || n == null) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastTick).coerceAtLeast(0L) / 1000f).coerceAtMost(0.06f)
            lastTick = now
            n.tick(dt)
            invalidate()
            if (n.state == NightState.RUNNING) {
                postDelayed(this, TICK_MS)
            } else {
                scheduleNightEnd()
            }
        }
    }

    private val nightEndRunnable = Runnable {
        endPending = false
        val n = night ?: return@Runnable
        if (screen == Screen.NIGHT) finishNight(n)
    }

    private val noticeRunnable = Runnable {
        if (SystemClock.uptimeMillis() >= noticeUntil) {
            notice = ""
            invalidate()
        }
    }

    init {
        isFocusable = true
        loadPrefs()
    }

    // ======================================================================
    // 宿主生命周期
    // ======================================================================

    /** onPause：停夜间 tick、暂停 BGM。 */
    fun onHostPause() {
        hostResumed = false
        pressedId = null
        removeCallbacks(tickRunnable)
        host.pauseBgm()
    }

    /** onResume：恢复 BGM；若正在守夜则恢复 tick（已结束则补结算跳转）。 */
    fun onHostResume() {
        hostResumed = true
        host.resumeBgm()
        if (notice.isNotEmpty() && SystemClock.uptimeMillis() > noticeUntil) {
            notice = ""
            removeCallbacks(noticeRunnable)
        }
        if (screen == Screen.NIGHT) {
            val n = night
            if (n != null) {
                if (n.state == NightState.RUNNING) startTick() else scheduleNightEnd()
            }
        }
        invalidate()
    }

    /** onDestroy：停所有回调并释放 BGM。 */
    fun onHostDestroy() {
        hostResumed = false
        removeCallbacks(tickRunnable)
        removeCallbacks(nightEndRunnable)
        removeCallbacks(noticeRunnable)
        host.releaseBgm()
    }

    // ======================================================================
    // 安全区 / 缩放
    // ======================================================================

    /** MainActivity 把 WindowInsets 安全区（像素）传进来。 */
    fun setSafeArea(left: Int, top: Int, right: Int, bottom: Int) {
        if (left == safeLeft && top == safeTop && right == safeRight && bottom == safeBottom) return
        safeLeft = left
        safeTop = top
        safeRight = right
        safeBottom = bottom
        computeStage()
        invalidate()
    }

    private fun computeStage() {
        val availW = width - safeLeft - safeRight
        val availH = height - safeTop - safeBottom
        if (width <= 0 || height <= 0 || availW <= 0 || availH <= 0) {
            stageScale = 1f
            stageOx = 0f
            stageOy = 0f
            return
        }
        val s = minOf(availW.toFloat() / STAGE_W, availH.toFloat() / STAGE_H)
        stageScale = s
        stageOx = safeLeft + (availW - STAGE_W * s) * 0.5f
        stageOy = safeTop + (availH - STAGE_H * s) * 0.5f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeStage()
    }

    // ======================================================================
    // 绘制
    // ======================================================================

    override fun onDraw(canvas: Canvas) {
        hits.clear()
        canvas.drawColor(Palette.BG)
        if (width <= 0 || height <= 0) {
            hitsScreen = screen
            return
        }
        computeStage()
        canvas.save()
        canvas.translate(stageOx, stageOy)
        canvas.scale(stageScale, stageScale)
        canvas.clipRect(0f, 0f, STAGE_W, STAGE_H)
        when (screen) {
            Screen.TITLE -> drawTitle(canvas)
            Screen.SELECT -> drawSelect(canvas)
            Screen.TUNING -> drawTuning(canvas)
            Screen.DAY -> drawDay(canvas)
            Screen.NIGHT -> drawNight(canvas)
            Screen.RESULT -> drawResult(canvas)
        }
        drawNotice(canvas)
        canvas.restore()
        hitsScreen = screen
    }

    private fun drawNotice(c: Canvas) {
        if (notice.isEmpty()) return
        if (SystemClock.uptimeMillis() > noticeUntil) {
            notice = ""
            return
        }
        val shown = Ui.fit(notice, 18f, 860f, true)
        val w = Ui.textWidth(shown, 18f, true) + 64f
        val r = RectF((STAGE_W - w) * 0.5f, 660f, (STAGE_W + w) * 0.5f, 706f)
        Ui.roundRect(c, r, 0xFF1D1533.toInt(), Ui.alpha(Palette.GOLD, 0.75f), 23f, 1.4f)
        Ui.text(c, shown, STAGE_W * 0.5f, 691f, 18f, Palette.ACCENT, bold = true, align = Paint.Align.CENTER)
    }

    /** 由画面绘制代码登记可点击区域（虚拟坐标）。 */
    fun hit(id: String, rect: RectF) {
        hits.add(Hit(id, rect))
    }

    fun hit(id: String, x: Float, y: Float, w: Float, h: Float) {
        hits.add(Hit(id, RectF(x, y, x + w, y + h)))
    }

    private fun hitAt(vx: Float, vy: Float): Hit? {
        if (hitsScreen != screen) return null
        for (i in hits.indices.reversed()) {
            val h = hits[i]
            if (h.rect.contains(vx, vy)) return h
        }
        return null
    }

    // ======================================================================
    // 触摸
    // ======================================================================

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val s = if (stageScale > 0.0001f) stageScale else 1f
        val vx = (event.x - stageOx) / s
        val vy = (event.y - stageOy) / s
        val inStage = vx >= 0f && vx <= STAGE_W && vy >= 0f && vy <= STAGE_H
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedId = if (inStage) hitAt(vx, vy)?.id else null
                if (pressedId != null) invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val id = pressedId
                pressedId = null
                if (screen == Screen.NIGHT) {
                    if (id == null) {
                        // 夜间点击画面（非空袭按钮）= 集中火力
                        if (inStage) doFocusFire(vx, vy)
                    } else {
                        val h = hitAt(vx, vy)
                        if (h != null && h.id == id) activate(id)
                    }
                } else if (id != null) {
                    val h = hitAt(vx, vy)
                    if (h != null && h.id == id) activate(id)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedId = null
                invalidate()
                return true
            }
        }
        return true
    }

    // ======================================================================
    // 返回键
    // ======================================================================

    /** 返回 true 表示已消费；TITLE 返回 false，由 Activity 结束。 */
    fun handleBack(): Boolean {
        when (screen) {
            Screen.TITLE -> return false
            Screen.SELECT -> switchTo(Screen.TITLE)
            Screen.TUNING -> {
                run = null
                switchTo(Screen.SELECT)
            }
            Screen.DAY -> abandonToTitle()
            Screen.NIGHT -> abandonToTitle()
            Screen.RESULT -> {
                run = null
                night = null
                summary = null
                switchTo(Screen.TITLE)
            }
        }
        return true
    }

    private fun abandonToTitle() {
        night = null
        run = null
        summary = null
        switchTo(Screen.TITLE)
    }

    // ======================================================================
    // 页面切换 / 轻提示
    // ======================================================================

    private fun switchTo(next: Screen) {
        if (screen == Screen.NIGHT && next != Screen.NIGHT) {
            removeCallbacks(tickRunnable)
            removeCallbacks(nightEndRunnable)
            endPending = false
        }
        clearNotice()
        pressedId = null
        screen = next
        invalidate()
    }

    private fun clearNotice() {
        notice = ""
        noticeUntil = 0L
        removeCallbacks(noticeRunnable)
    }

    private fun flash(msg: String) {
        notice = msg
        noticeUntil = SystemClock.uptimeMillis() + NOTICE_MS
        removeCallbacks(noticeRunnable)
        if (isAttachedToWindow) postDelayed(noticeRunnable, NOTICE_MS + 40L)
        invalidate()
    }

    // ======================================================================
    // 动作分发
    // ======================================================================

    private fun activate(id: String) {
        when {
            id == "start" -> startNewGame()
            id == "import" -> host.requestOpenSave()
            id.startsWith("char:") -> toggleCharacter(id.removePrefix("char:"))
            id == "select_go" -> beginRunFromSelect()
            id == "select_back" -> switchTo(Screen.TITLE)
            id.startsWith("buy:") -> buyItem(id.removePrefix("buy:"))
            id.startsWith("param_dec:") -> stepParam(id.removePrefix("param_dec:"), -1)
            id.startsWith("param_inc:") -> stepParam(id.removePrefix("param_inc:"), 1)
            id == "tune_export" -> host.requestCreateDocument("params", "ember3-params.json", params.toJson())
            id == "tune_back" -> {
                run = null
                switchTo(Screen.SELECT)
            }
            id == "tune_day" -> switchTo(Screen.DAY)
            id.startsWith("loot:") -> doLoot(id.removePrefix("loot:").toIntOrNull() ?: -1)
            id == "repair" -> doRepair()
            id == "day_night" -> enterNight()
            id == "day_back" -> abandonToTitle()
            id == "night_airstrike" -> doAirstrike()
            id == "res_export" -> saveAndExport()
            id == "res_save" -> saveOnly()
            id == "res_params" -> host.requestCreateDocument("params", "ember3-params.json", params.toJson())
            id == "res_title" -> {
                run = null
                night = null
                summary = null
                switchTo(Screen.TITLE)
            }
        }
    }

    // ---------- 标题 / 选人 ----------

    private fun startNewGame() {
        if (!dataOk) {
            flash("数据加载失败：请检查 assets/data 下的 JSON")
            return
        }
        selected.clear()
        params = freshParams()
        run = null
        night = null
        summary = null
        resultSaved = false
        switchTo(Screen.SELECT)
    }

    private fun toggleCharacter(id: String) {
        if (data.characters.none { it.id == id }) return
        if (selected.contains(id)) {
            selected.remove(id)
        } else if (selected.size >= MAX_SELECTED) {
            flash("最多选择 3 名幸存者")
            return
        } else {
            selected.add(id)
        }
        invalidate()
    }

    private fun beginRunFromSelect() {
        val squad = data.characters.filter { selected.contains(it.id) }
        if (squad.size != MAX_SELECTED) {
            flash("请选择 3 名幸存者")
            return
        }
        run = Engine.startRun(squad, params, data)
        switchTo(Screen.TUNING)
    }

    // ---------- 调校台 ----------

    private fun buyItem(id: String) {
        val r = run ?: return
        val item = data.items.firstOrNull { it.id == id } ?: return
        if (!Engine.canBuy(r, item)) {
            flash(
                when {
                    r.hasUpgrade(item.id) -> "已装备：${item.name}"
                    r.upgrades.size >= 2 -> "装备位已满（最多 2 项）"
                    else -> "废料不足，还差 ${item.cost - r.scrap}"
                }
            )
            return
        }
        if (Engine.buy(r, item)) {
            flash("已购买：${item.name}")
            invalidate()
        }
    }

    /** 参数改动后按当前规则重算本局（保留已购装备；买不起的会被移除）。 */
    private fun rebuildRun() {
        val old = run ?: return
        val owned = old.upgrades.toList()
        val fresh = Engine.startRun(old.squad, params, data)
        for (id in owned) {
            val item = data.items.firstOrNull { it.id == id } ?: continue
            Engine.buy(fresh, item)
        }
        run = fresh
    }

    private fun stepParam(key: String, dir: Int) {
        if (run == null) return
        val f = params.fields().firstOrNull { it.key == key } ?: return
        val raw = (f.value + dir * f.step).coerceIn(f.min, f.max)
        val nv = snapValue(raw, f.step).coerceIn(f.min, f.max)
        if (nv == f.value) return
        params.setField(key, nv)
        rebuildRun()
        invalidate()
    }

    // ---------- 白天 ----------

    private fun doLoot(idx: Int) {
        val r = run ?: return
        val room = data.rooms.getOrNull(idx)
        val gain = Engine.loot(r, idx)
        if (gain >= 0) {
            flash("搜刮 ${room?.name ?: "房间"}：+$gain 废料")
        } else {
            flash("当前无法搜刮该房间")
        }
        invalidate()
    }

    private fun doRepair() {
        val r = run ?: return
        val gain = Engine.repair(r)
        if (gain >= 0) {
            flash("电台修复 +$gain% · 当前 ${r.repair}%")
        } else {
            flash("当前无法修电台")
        }
        invalidate()
    }

    private fun enterNight() {
        val r = run ?: return
        val n = Engine.startNight(r)
        night = n
        endPending = false
        removeCallbacks(nightEndRunnable)
        tapAt = 0L
        switchTo(Screen.NIGHT)
        startTick()
    }

    // ---------- 夜晚 ----------

    private fun startTick() {
        removeCallbacks(tickRunnable)
        lastTick = SystemClock.uptimeMillis()
        if (hostResumed && screen == Screen.NIGHT) {
            postDelayed(tickRunnable, TICK_MS)
        }
    }

    private fun scheduleNightEnd() {
        if (endPending) return
        endPending = true
        removeCallbacks(nightEndRunnable)
        postDelayed(nightEndRunnable, NIGHT_END_DELAY_MS)
    }

    private fun finishNight(n: NightRun) {
        removeCallbacks(tickRunnable)
        removeCallbacks(nightEndRunnable)
        endPending = false
        val r = run ?: return
        if (screen != Screen.NIGHT || night !== n) return
        if (n.state == NightState.RUNNING) return
        summary = Engine.summary(r, n)
        resultSaved = false
        switchTo(Screen.RESULT)
    }

    private fun doFocusFire(vx: Float, vy: Float) {
        val n = night ?: return
        if (n.state != NightState.RUNNING) return
        tapX = vx.coerceIn(0f, STAGE_W)
        tapY = vy.coerceIn(0f, STAGE_H)
        tapAt = SystemClock.uptimeMillis()
        n.focusFire()
        invalidate()
    }

    private fun doAirstrike() {
        val n = night ?: return
        if (n.state != NightState.RUNNING) return
        if (n.callAirstrike()) {
            invalidate()
        } else {
            flash("空袭不可用")
        }
    }

    // ---------- 结算 / 存档 ----------

    private fun saveAndExport() {
        val r = run ?: return
        val s = summary ?: return
        val text = SaveSupport.encode(r, s)
        persistRaw(text, s)
        resultSaved = true
        host.requestCreateDocument("save", "ember3-save.json", text)
        invalidate()
    }

    private fun saveOnly() {
        val r = run ?: return
        val s = summary ?: return
        persistRaw(SaveSupport.encode(r, s), s)
        resultSaved = true
        flash("已保存到本机")
    }

    private fun persistRaw(rawText: String, s: RunSummary) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_SAVE, rawText)
            .putString(KEY_SUMMARY, SaveSupport.summaryToJson(s))
            .putLong(KEY_TIME, now)
            .commit()
        lastSummary = s
        lastSavedAt = now
    }

    private fun loadPrefs() {
        lastSummary = SaveSupport.summaryFromJson(prefs.getString(KEY_SUMMARY, null))
        lastSavedAt = prefs.getLong(KEY_TIME, 0L)
    }

    /** SAF 读取完成后由 MainActivity 回调；text == null 表示取消或读取失败。 */
    fun onSaveImported(text: String?) {
        if (text == null) {
            flash("未选择存档文件，或读取失败")
            return
        }
        if (!dataOk) {
            flash("数据加载失败，无法导入存档")
            return
        }
        val imported = SaveSupport.decode(text)
        if (imported == null) {
            flash("存档格式无效，无法导入")
            return
        }
        val validIds = imported.squadIds
            .filter { id -> data.characters.any { it.id == id } }
            .distinct()
            .take(MAX_SELECTED)
        if (validIds.isEmpty()) {
            flash("存档中的小队角色不存在")
            return
        }
        params = sanitizeParams(imported.params)
        selected.clear()
        selected.addAll(validIds)
        run = null
        night = null
        summary = null
        resultSaved = false
        persistRaw(text, imported.summary)
        val squad = data.characters.filter { selected.contains(it.id) }
        if (squad.size == MAX_SELECTED) {
            run = Engine.startRun(squad, params, data)
            switchTo(Screen.TUNING)
            flash("存档已导入：参数与小队已恢复")
        } else {
            switchTo(Screen.SELECT)
            flash("存档小队不足 3 人，请重新选择")
        }
    }

    /** SAF 写入完成后由 MainActivity 回调。 */
    fun onExportFinished(kind: String, ok: Boolean) {
        when (kind) {
            "save" -> flash(if (ok) "存档已导出：ember3-save.json" else "未导出文件（本局已保存到本机）")
            else -> flash(if (ok) "参数已导出：ember3-params.json" else "未导出参数文件")
        }
    }

    // ======================================================================
    // 工具
    // ======================================================================

    private fun freshParams(): TuningParams = TuningParams.fromJson(data.defaultParams.toJson())

    /** 把参数吸附到步进网格并限制在 min..max 内（导入存档后防止越界值）。 */
    private fun sanitizeParams(p: TuningParams): TuningParams {
        for (f in p.fields()) {
            val v = snapValue(f.value.coerceIn(f.min, f.max), f.step).coerceIn(f.min, f.max)
            p.setField(f.key, v)
        }
        return p
    }

    private fun snapValue(v: Double, step: Double): Double {
        val decimals = when {
            step >= 1.0 -> 0
            step >= 0.1 -> 1
            else -> 2
        }
        var p = 1.0
        repeat(decimals) { p *= 10.0 }
        return Math.round(v * p).toDouble() / p
    }

    companion object {
        private const val PREFS_NAME = "ember3_prefs"
        private const val KEY_SAVE = "last_save"
        private const val KEY_SUMMARY = "last_summary"
        private const val KEY_TIME = "last_time"
        private const val MAX_SELECTED = 3
        private const val TICK_MS = 16L
        private const val NIGHT_END_DELAY_MS = 1000L
        private const val NOTICE_MS = 1800L
    }
}

/** 从 assets/data 读取 5 个 JSON 并交给 core 的 DataLoader（全部 UTF-8 文本）。 */
private fun loadGameData(context: Context): GameData? {
    return try {
        fun read(name: String): String =
            context.assets.open("data/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
        DataLoader.load(
            read("characters.json"),
            read("items.json"),
            read("tunings.json"),
            read("day.json"),
            read("waves.json")
        )
    } catch (e: Exception) {
        null
    }
}
