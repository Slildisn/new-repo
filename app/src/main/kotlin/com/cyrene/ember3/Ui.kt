package com.cyrene.ember3

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.cyrene.ember3.core.TuningField
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 虚拟舞台尺寸：所有绘制与命中检测都在这 1280x720 坐标系内完成。 */
const val STAGE_W = 1280f
const val STAGE_H = 720f

/** 深色暗金配色（与主题 #0c0a14 一致）。 */
object Palette {
    val BG = 0xFF0C0A14.toInt()
    val BG_2 = 0xFF140F21.toInt()
    val PANEL = 0xFF171029.toInt()
    val PANEL_HI = 0xFF221839.toInt()
    val PANEL_DIM = 0xFF120E1F.toInt()
    val LINE = 0xFF342A4F.toInt()
    val LINE_SOFT = 0xFF261E3C.toInt()
    val GOLD = 0xFFD4A359.toInt()
    val GOLD_DIM = 0xFF8A6A3B.toInt()
    val ACCENT = 0xFFF6D899.toInt()
    val PINK = 0xFFF48FB1.toInt()
    val GREEN = 0xFF7EE0A8.toInt()
    val RED = 0xFFE05A6D.toInt()
    val TEXT = 0xFFEDE7F6.toInt()
    val MUTED = 0xFF9A90B3.toInt()
    val DIM = 0xFF6A6182.toInt()
    val INK = 0xFF1A1226.toInt()
    val WHITE = 0xFFFFFFFF.toInt()
}

/** 命中区域：由绘制阶段登记，触摸阶段按虚拟坐标逆序命中。 */
class Hit(val id: String, val rect: RectF)

/** 自绘小工具：无第三方依赖，统一字体/圆角/按钮/进度条/文本换行。 */
object Ui {
    private val regularTf = Typeface.create("sans-serif", Typeface.NORMAL)
    private val mediumTf = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val boldTf = Typeface.create("sans-serif", Typeface.BOLD)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = regularTf }
    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = regularTf }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // ---------- 颜色 ----------

    fun color(hex: String, fallback: Int = Palette.MUTED): Int =
        try { Color.parseColor(hex) } catch (e: Exception) { fallback }

    fun alpha(color: Int, a: Float): Int {
        val v = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return Color.argb(v, Color.red(color), Color.green(color), Color.blue(color))
    }

    // ---------- 背景与光效 ----------

    fun background(c: Canvas, top: Int = Palette.BG, bottom: Int = Palette.BG_2) {
        backgroundPaint.shader = LinearGradient(
            0f, 0f, 0f, STAGE_H, top, bottom, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, STAGE_W, STAGE_H, backgroundPaint)
    }

    /** 径向柔光（中心亮、边缘全透明）。 */
    fun glow(c: Canvas, cx: Float, cy: Float, radius: Float, color: Int, strength: Float = 0.2f) {
        glowPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(alpha(color, strength), alpha(color, 0f)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, radius, glowPaint)
    }

    // ---------- 基础图形 ----------

    fun circle(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        if (r <= 0f) return
        fillPaint.color = color
        c.drawCircle(cx, cy, r, fillPaint)
    }

    fun ring(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, width: Float = 2f) {
        if (r <= 0f) return
        strokePaint.color = color
        strokePaint.strokeWidth = width
        c.drawCircle(cx, cy, r, strokePaint)
    }

    fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float = 1.5f) {
        strokePaint.color = color
        strokePaint.strokeWidth = width
        c.drawLine(x1, y1, x2, y2, strokePaint)
    }

    fun roundRect(
        c: Canvas, r: RectF, fill: Int, stroke: Int = 0,
        radius: Float = 16f, strokeWidth: Float = 1.5f
    ) {
        val rad = minOf(radius, minOf(r.width(), r.height()) * 0.5f).coerceAtLeast(0f)
        if (fill != 0) {
            fillPaint.color = fill
            c.drawRoundRect(r, rad, rad, fillPaint)
        }
        if (stroke != 0) {
            strokePaint.color = stroke
            strokePaint.strokeWidth = strokeWidth
            c.drawRoundRect(r, rad, rad, strokePaint)
        }
    }

    /** 圆角进度条。fraction 0..1。 */
    fun progress(c: Canvas, r: RectF, fraction: Float, color: Int, bg: Int = 0xFF241C3A.toInt()) {
        roundRect(c, r, bg, radius = r.height() * 0.5f)
        val f = fraction.coerceIn(0f, 1f)
        if (f <= 0f) return
        val w = maxOf(r.width() * f, r.height() * 0.8f)
        val end = minOf(r.right, r.left + w)
        roundRect(c, RectF(r.left, r.top, end, r.bottom), color, radius = r.height() * 0.5f)
    }

    // ---------- 文本 ----------

    fun text(
        c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int,
        bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT
    ) {
        if (s.isEmpty()) return
        textPaint.textSize = size
        textPaint.color = color
        textPaint.typeface = if (bold) boldTf else regularTf
        textPaint.textAlign = align
        c.drawText(s, x, y, textPaint)
    }

    fun textMedium(
        c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int,
        align: Paint.Align = Paint.Align.LEFT
    ) {
        if (s.isEmpty()) return
        textPaint.textSize = size
        textPaint.color = color
        textPaint.typeface = mediumTf
        textPaint.textAlign = align
        c.drawText(s, x, y, textPaint)
    }

    fun textWidth(s: String, size: Float, bold: Boolean = false): Float {
        measurePaint.textSize = size
        measurePaint.typeface = if (bold) boldTf else regularTf
        return measurePaint.measureText(s)
    }

    /** 按字符折行（中文无空格，逐字测量；英文/数字也按字符处理，短文案足够）。 */
    fun wrapLines(s: String, size: Float, maxWidth: Float, bold: Boolean = false): List<String> {
        val out = ArrayList<String>()
        for (para in s.split('\n')) {
            if (para.isEmpty()) {
                out.add("")
                continue
            }
            val sb = StringBuilder()
            for (ch in para) {
                val trial = sb.toString() + ch
                if (sb.isNotEmpty() && textWidth(trial, size, bold) > maxWidth) {
                    out.add(sb.toString())
                    sb.setLength(0)
                    sb.append(ch)
                } else {
                    sb.append(ch)
                }
            }
            if (sb.isNotEmpty()) out.add(sb.toString())
        }
        return out
    }

    /** 单行截断，超出加省略号。 */
    fun fit(s: String, size: Float, maxWidth: Float, bold: Boolean = false): String {
        if (textWidth(s, size, bold) <= maxWidth) return s
        var t = s
        while (t.isNotEmpty() && textWidth(t + "…", size, bold) > maxWidth) {
            t = t.substring(0, t.length - 1)
        }
        return t + "…"
    }

    // ---------- 按钮 ----------

    fun primaryButton(
        c: Canvas, r: RectF, label: String, enabled: Boolean = true,
        pressed: Boolean = false, size: Float = 21f
    ) {
        if (enabled) {
            roundRect(
                c, r,
                if (pressed) 0xFFB88A4B.toInt() else Palette.GOLD,
                stroke = Palette.ACCENT, radius = 14f, strokeWidth = 1.5f
            )
            text(c, label, r.centerX(), r.centerY() + size * 0.35f, size, Palette.INK, bold = true, align = Paint.Align.CENTER)
        } else {
            roundRect(c, r, Palette.PANEL_HI, stroke = Palette.LINE, radius = 14f, strokeWidth = 1.5f)
            text(c, label, r.centerX(), r.centerY() + size * 0.35f, size, Palette.DIM, bold = true, align = Paint.Align.CENTER)
        }
    }

    fun secondaryButton(
        c: Canvas, r: RectF, label: String, enabled: Boolean = true,
        pressed: Boolean = false, size: Float = 19f
    ) {
        val fill = when {
            !enabled -> Palette.PANEL
            pressed -> 0xFF30234C.toInt()
            else -> Palette.PANEL_HI
        }
        roundRect(
            c, r, fill,
            stroke = if (enabled) alpha(Palette.GOLD, 0.7f) else Palette.LINE,
            radius = 14f, strokeWidth = 1.5f
        )
        text(
            c, label, r.centerX(), r.centerY() + size * 0.35f, size,
            if (enabled) Palette.ACCENT else Palette.DIM, bold = true, align = Paint.Align.CENTER
        )
    }

    fun ghostButton(c: Canvas, r: RectF, label: String, pressed: Boolean = false, size: Float = 17f) {
        roundRect(
            c, r,
            if (pressed) Palette.PANEL_HI else 0,
            stroke = Palette.LINE, radius = 14f, strokeWidth = 1.4f
        )
        text(c, label, r.centerX(), r.centerY() + size * 0.35f, size, Palette.MUTED, align = Paint.Align.CENTER)
    }

    /** 小号返回按钮。 */
    fun smallButton(c: Canvas, r: RectF, label: String, pressed: Boolean = false, enabled: Boolean = true) {
        roundRect(
            c, r,
            if (pressed) Palette.PANEL_HI else Palette.PANEL,
            stroke = if (enabled) Palette.LINE else Palette.LINE_SOFT,
            radius = 10f, strokeWidth = 1.3f
        )
        text(
            c, label, r.centerX(), r.centerY() + 5.5f, 15f,
            if (enabled) Palette.MUTED else Palette.DIM, align = Paint.Align.CENTER
        )
    }

    /** 参数 +/- 小方钮。 */
    fun stepButton(c: Canvas, r: RectF, glyph: String, enabled: Boolean, pressed: Boolean) {
        val fill = when {
            !enabled -> Palette.PANEL_DIM
            pressed -> 0xFF33264F.toInt()
            else -> Palette.PANEL_HI
        }
        roundRect(
            c, r, fill,
            stroke = if (enabled) 0xFF4B3D6B.toInt() else Palette.LINE_SOFT,
            radius = 8f, strokeWidth = 1.2f
        )
        text(
            c, glyph, r.centerX(), r.centerY() + 8f, 22f,
            if (enabled) Palette.ACCENT else Palette.DIM, bold = true, align = Paint.Align.CENTER
        )
    }

    /** 胶囊标签；x/y 为左上角，返回绘制宽度（便于横向排布）。 */
    fun pill(
        c: Canvas, x: Float, y: Float, s: String, size: Float = 14f,
        fg: Int = Palette.ACCENT, bg: Int = Palette.PANEL_HI, stroke: Int = Palette.LINE,
        bold: Boolean = false, padH: Float = 12f, h: Float = 28f
    ): Float {
        val w = textWidth(s, size, bold) + padH * 2f
        roundRect(c, RectF(x, y, x + w, y + h), bg, stroke, h * 0.5f, 1.2f)
        text(c, s, x + w * 0.5f, y + h * 0.5f + size * 0.35f, size, fg, bold, Paint.Align.CENTER)
        return w
    }

    // ---------- 格式化 ----------

    fun formatParam(f: TuningField): String = when {
        f.step >= 1.0 -> f.value.toInt().toString()
        f.step >= 0.1 -> String.format(Locale.US, "%.1f", f.value)
        else -> String.format(Locale.US, "%.2f", f.value)
    }

    fun formatDateTime(ms: Long): String {
        if (ms <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
    }
}
