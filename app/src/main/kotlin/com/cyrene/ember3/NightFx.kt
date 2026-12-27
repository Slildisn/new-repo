package com.cyrene.ember3

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.cyrene.ember3.core.EnemyInfo
import com.cyrene.ember3.core.NightRun
import com.cyrene.ember3.core.Shot
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 夜晚战斗的「表现层」。
 *
 * 核心逻辑（NightRun）只负责数值：敌人列表/血量/接近进度、弹匣、手动射击、空袭。
 * 这里只做动画与命中反馈，不改任何规则：
 *  - 敌人位置 = 由 core 的 lane + progress 推出的屏幕坐标（enemyX/enemyY），绘制与 hit-test 共用同一函数；
 *  - 每个敌人有稳定的视觉槽位（按 id 同步，id 消失 → 碎裂淡出；新 id → 淡入）；
 *  - 手动射击：枪口火光 + 弹道 tracer + 命中白闪 + "-N" 飘字 + 击杀碎片；
 *  - 空袭：范围闪光/冲击环 + 全灭碎片；
 *  - 基地受击：红闪 + 场景震动 + 敌人前扑；
 *  - 全部由 update(n, dt) 的 dt 驱动；暂停时不调 update，动画自然冻结；
 *  - 所有对象池固定长度（敌人/碎片/飘字/弹道），运行期不产生列表增长，避免 GC 抖动。
 */

private const val MAX_ENEMIES = 96
private const val MAX_SHARDS = 128
private const val MAX_FLOATS = 18
private const val MAX_TRACERS = 8

private const val HIT_TIME = 0.16f
private const val DIE_TIME = 0.34f
private const val MUZZLE_TIME = 0.15f
private const val TAP_TIME = 0.24f

private const val ENEMY_TOP_Y = 186f
private const val ENEMY_BOTTOM_Y = 390f
private const val LANE_CENTER_X = 640f
private const val LANE_GAP = 150f

private const val SHOOTER_X = 640f
private const val SHOOTER_Y = 494f
private const val GUN_LEN = 26f

private class EnemyVis {
    var active = false
    var id = 0
    var special = false
    var lane = 2
    var progress = 0f
    var hp = 0.0
    var maxHp = 1.0
    var appear = 0f
    var hit = 0f
    var lunge = 0f
    var dying = false
    var dieT = 0f
}

private class Shard {
    var active = false
    var x = 0f
    var y = 0f
    var vx = 0f
    var vy = 0f
    var age = 0f
    var life = 0.4f
    var size = 2.5f
    var color = 0
}

private class FloatText {
    var active = false
    var x = 0f
    var y = 0f
    var age = 0f
    var life = 0.65f
    var size = 22f
    var color = 0
    var drift = 0f
    var text = ""
}

private class Tracer {
    var active = false
    var x1 = 0f
    var y1 = 0f
    var x2 = 0f
    var y2 = 0f
    var age = 0f
    var life = 0.12f
}

class NightFx {
    companion object {
        /** 夜晚可开火的「瞄准区」（舞台虚拟纵坐标）；HUD/消息/标题不误触开火。 */
        const val AIM_TOP = 145f
        const val AIM_BOTTOM = 434f
    }

    var clock = 0f
        private set
    var shake = 0f
        private set
    var redFlash = 0f
        private set
    var airstrikeFlash = 0f
        private set
    var muzzleX = 640f
        private set
    var muzzleY = 468f
        private set
    var aimX = 640f
        private set
    var aimY = 250f
        private set

    private var muzzle = 0f
    private var tapAge = 9f
    private var tapX = 0f
    private var tapY = 0f
    private var tapWarn = false
    private var lastBarricade = 0.0
    private var fxSeq = 0

    private val enemies = Array(MAX_ENEMIES) { EnemyVis() }
    private val shards = Array(MAX_SHARDS) { Shard() }
    private val floats = Array(MAX_FLOATS) { FloatText() }
    private val tracers = Array(MAX_TRACERS) { Tracer() }
    private var shardCursor = 0
    private var floatCursor = 0
    private var tracerCursor = 0

    // ======================================================================
    // 生命周期
    // ======================================================================

    fun reset(n: NightRun) {
        clock = 0f
        shake = 0f
        redFlash = 0f
        airstrikeFlash = 0f
        muzzle = 0f
        tapAge = 9f
        tapX = 0f
        tapY = 0f
        tapWarn = false
        lastBarricade = n.barricade
        fxSeq = 0
        for (e in enemies) {
            e.active = false
            e.dying = false
            e.hit = 0f
            e.lunge = 0f
        }
        for (s in shards) s.active = false
        for (f in floats) f.active = false
        for (t in tracers) t.active = false
        shardCursor = 0
        floatCursor = 0
        tracerCursor = 0
        aimAt(null)
    }

    // ======================================================================
    // 输入 / 事件
    // ======================================================================

    /** 基于绘制坐标的命中检测：返回敌人 id，未命中返回 -1（→ core 打最靠前的敌人）。 */
    fun hitAt(vx: Float, vy: Float): Int {
        var best: EnemyVis? = null
        var bestD = Float.MAX_VALUE
        for (e in enemies) {
            if (!e.active || e.dying) continue
            val x = enemyX(e)
            val y = enemyY(e)
            val r = if (e.special) 42f else 34f
            val dx = vx - x
            val dy = vy - y
            val d = dx * dx + dy * dy
            if (d <= r * r && d < bestD) {
                bestD = d
                best = e
            }
        }
        return best?.id ?: -1
    }

    /** 一枪打出去了：枪口火光 + tracer + 命中白闪 + "-N" 飘字 +（击杀时）碎裂。 */
    fun onShot(shot: Shot, tx: Float, ty: Float) {
        tapX = tx
        tapY = ty
        tapAge = 0f
        tapWarn = false
        val target = findVis(shot.targetId) ?: frontmostVis()
        if (target == null) return
        aimAt(target)
        val ex = enemyX(target)
        val ey = enemyY(target)
        target.hit = HIT_TIME
        spawnTracer(ex, ey)
        muzzle = MUZZLE_TIME
        val dmg = maxOf(1, Math.round(shot.damage).toInt())
        spawnFloat(
            ex, ey - (if (target.special) 34f else 20f), "-$dmg",
            life = 0.68f, size = if (target.special) 26f else 23f, color = Palette.ACCENT
        )
        emitHitSparks(ex, ey, target.special)
        if (shot.killed) kill(target)
    }

    /** 空枪/换弹中/无目标：只给一个红色点按环；具体原因由 core 的 message 显示在横幅上。 */
    fun onShotMiss(tx: Float, ty: Float) {
        tapX = tx
        tapY = ty
        tapAge = 0f
        tapWarn = true
    }

    /** 空袭成功：范围闪光 + 冲击环 + 大飘字；消失的敌人由下一次 sync 碎裂。 */
    fun onAirstrike(n: NightRun) {
        airstrikeFlash = 1f
        tapAge = 9f
        val dmg = maxOf(1, (n.config.airstrikeDamage * (1.0 - n.jamming)).toInt())
        spawnFloat(640f, 320f, "-$dmg", life = 0.9f, size = 30f, color = Palette.PINK)
        for (k in 0 until 14) {
            val ang = Ui.hash01(k, 3.1f) * 6.2831853f
            val spd = 80f + Ui.hash01(k, 7.7f) * 240f
            emitShard(
                640f + cos(ang) * 60f, 320f + sin(ang) * 30f,
                cos(ang) * spd, sin(ang) * spd - 40f,
                0.35f + Ui.hash01(k, 2.2f) * 0.35f,
                2.5f + Ui.hash01(k, 5.5f) * 3f,
                if (k % 3 == 0) Palette.ACCENT else Palette.PINK
            )
        }
        aimAt(null)
    }

    // ======================================================================
    // 每帧同步（由 GameView 在 tick / 操作后调用；dt=0 表示只同步状态不推进时间）
    // ======================================================================

    fun update(n: NightRun, dt: Float) {
        if (dt > 0f) {
            clock += dt
            if (muzzle > 0f) muzzle = maxOf(0f, muzzle - dt)
            if (redFlash > 0f) redFlash = maxOf(0f, redFlash - dt * 2.4f)
            if (shake > 0f) shake = maxOf(0f, shake - dt * 4.6f)
            if (airstrikeFlash > 0f) airstrikeFlash = maxOf(0f, airstrikeFlash - dt * 1.15f)
            if (tapAge < 9f) tapAge += dt
        }

        val list = n.enemies

        // 1) 快照里消失的存活敌人 → 碎裂淡出（空袭、以及任何非 onShot 的击杀）
        for (e in enemies) {
            if (!e.active || e.dying) continue
            var found = false
            for (info in list) {
                if (info.id == e.id) {
                    found = true
                    break
                }
            }
            if (!found) kill(e)
        }

        // 2) 同步/新增（屏幕位置继续由 lane + progress 推导）
        for (info in list) {
            var v: EnemyVis? = null
            for (e in enemies) {
                if (e.active && e.id == info.id) {
                    v = e
                    break
                }
            }
            if (v == null) {
                v = spawnVis(info)
                if (v == null) continue
            }
            v.lane = info.lane
            v.special = info.special
            v.hp = info.hp
            v.maxHp = info.maxHp
            if (!v.dying && dt > 0f) {
                // 平滑追随 core 的 progress（core 每 tick 推进，这里只做视觉缓动）
                v.progress += (info.progress - v.progress) * minOf(1f, dt * 14f)
                if (v.progress > info.progress) v.progress = info.progress
                if (v.progress < 0f) v.progress = 0f
            }
        }

        // 3) 计时器
        for (e in enemies) {
            if (!e.active) continue
            if (e.appear < 1f) e.appear = minOf(1f, e.appear + dt * 4f)
            if (e.hit > 0f) e.hit = maxOf(0f, e.hit - dt)
            if (e.lunge > 0f) e.lunge = maxOf(0f, e.lunge - dt * 3.4f)
            if (e.dying) {
                e.dieT += dt
                if (e.dieT >= DIE_TIME) {
                    e.active = false
                    e.dying = false
                }
            }
        }

        // 4) 基地受损：红闪 + 震动 + 已到基地的敌人前扑 + 撞击火花
        val barDelta = lastBarricade - n.barricade
        if (barDelta > 0.05) {
            redFlash = minOf(1f, redFlash + 0.55f + (barDelta * 0.012f).toFloat())
            shake = minOf(1f, shake + 0.55f + (barDelta * 0.02f).toFloat())
            fxSeq++
            for (e in enemies) {
                if (e.active && !e.dying && e.progress >= 0.94f) e.lunge = 1f
            }
            val bx = 500f + Ui.hash01(fxSeq, 5.1f) * 280f
            for (k in 0 until 5) {
                val ang = -1.5708f + (Ui.hash01(k + fxSeq * 7, 4.4f) - 0.5f) * 2.2f
                val spd = 60f + Ui.hash01(k + fxSeq * 3, 2.8f) * 150f
                emitShard(
                    bx, 436f, cos(ang) * spd, sin(ang) * spd,
                    0.3f + Ui.hash01(k, 6.2f) * 0.25f,
                    2f + Ui.hash01(k, 1.5f) * 2f,
                    if (k % 2 == 0) Palette.RED else Palette.PINK
                )
            }
        }
        lastBarricade = n.barricade

        // 5) 枪手瞄准：优先特感，其次最靠近基地的普通敌人（与 core 的优先目标一致）
        if (dt > 0f) aimAt(aimTarget())

        // 6) 特效推进
        for (t in tracers) {
            if (!t.active) continue
            t.age += dt
            if (t.age >= t.life) t.active = false
        }
        for (s in shards) {
            if (!s.active) continue
            s.age += dt
            if (s.age >= s.life) {
                s.active = false
                continue
            }
            s.x += s.vx * dt
            s.y += s.vy * dt
            s.vy += 220f * dt
            s.vx *= (1f - 1.2f * dt).coerceAtLeast(0f)
        }
        for (f in floats) {
            if (!f.active) continue
            f.age += dt
            if (f.age >= f.life) f.active = false
        }
    }

    // ======================================================================
    // 坐标（绘制 + hit-test 共用）
    // ======================================================================

    private fun enemyX(e: EnemyVis): Float {
        val base = LANE_CENTER_X + (e.lane - 2) * LANE_GAP
        val jitter = ((e.id * 37) % 29 - 14).toFloat()
        val curve = sin(e.progress * 3.1415927f) * (if (e.id % 2 == 0) 18f else -18f)
        val wob = sin(clock * 1.3f + e.id * 0.9f) * 4f
        return base + jitter + curve + wob
    }

    private fun enemyY(e: EnemyVis): Float {
        val base = ENEMY_TOP_Y + e.progress * (ENEMY_BOTTOM_Y - ENEMY_TOP_Y)
        val bob = sin(clock * 2.5f + e.id * 1.7f) * 4f
        return base + bob + e.lunge * 11f
    }

    private fun aimAt(target: EnemyVis?) {
        if (target != null && target.active && !target.dying) {
            aimX = enemyX(target)
            aimY = enemyY(target)
        } else {
            aimX = LANE_CENTER_X
            aimY = 250f
        }
        val dx = aimX - SHOOTER_X
        val dy = aimY - SHOOTER_Y
        val len = sqrt(dx * dx + dy * dy)
        if (len > 0.001f) {
            muzzleX = SHOOTER_X + dx / len * GUN_LEN
            muzzleY = SHOOTER_Y + dy / len * GUN_LEN
        } else {
            muzzleX = SHOOTER_X
            muzzleY = SHOOTER_Y - GUN_LEN
        }
    }

    // ======================================================================
    // 对象池
    // ======================================================================

    private fun spawnVis(info: EnemyInfo): EnemyVis? {
        for (e in enemies) {
            if (!e.active) {
                e.active = true
                e.id = info.id
                e.special = info.special
                e.lane = info.lane
                e.progress = info.progress
                e.hp = info.hp
                e.maxHp = info.maxHp
                e.appear = 0f
                e.hit = 0f
                e.lunge = 0f
                e.dying = false
                e.dieT = 0f
                return e
            }
        }
        return null
    }

    private fun findVis(id: Int): EnemyVis? {
        for (e in enemies) {
            if (e.active && !e.dying && e.id == id) return e
        }
        return null
    }

    private fun frontmostVis(): EnemyVis? {
        var best: EnemyVis? = null
        for (e in enemies) {
            if (!e.active || e.dying) continue
            if (best == null || e.progress > best.progress) best = e
        }
        return best
    }

    private fun aimTarget(): EnemyVis? {
        var best: EnemyVis? = null
        for (e in enemies) {
            if (e.active && !e.dying && e.special) {
                if (best == null || e.progress > best.progress) best = e
            }
        }
        if (best != null) return best
        for (e in enemies) {
            if (e.active && !e.dying && !e.special) {
                if (best == null || e.progress > best.progress) best = e
            }
        }
        return best
    }

    private fun kill(e: EnemyVis) {
        if (!e.active || e.dying) return
        e.dying = true
        e.dieT = 0f
        e.lunge = 0f
        val x = enemyX(e)
        val y = enemyY(e)
        val count = if (e.special) 11 else 6
        for (k in 0 until count) {
            val ang = Ui.hash01(e.id * 31 + k, 2.3f) * 6.2831853f
            val spd = 70f + Ui.hash01(e.id * 17 + k, 6.1f) * 190f
            emitShard(
                x, y, cos(ang) * spd, sin(ang) * spd - 45f,
                0.3f + Ui.hash01(k, 3.3f) * 0.28f,
                2.2f + Ui.hash01(k, 9.7f) * 2.8f,
                when (k % 4) {
                    0 -> Palette.PINK
                    1 -> Palette.ACCENT
                    2 -> Palette.RED
                    else -> 0xFFFFE9E9.toInt()
                }
            )
        }
    }

    private fun emitHitSparks(x: Float, y: Float, special: Boolean) {
        val count = if (special) 4 else 3
        val base = if (special) 21 else 11
        for (k in 0 until count) {
            val ang = Ui.hash01(base + k, 1.1f) * 6.2831853f
            val spd = 70f + Ui.hash01(base + k, 8.7f) * 120f
            emitShard(
                x, y, cos(ang) * spd, sin(ang) * spd - 20f,
                0.16f + Ui.hash01(base + k, 3.9f) * 0.12f,
                1.8f + Ui.hash01(base + k, 6.6f) * 1.8f,
                if (k % 2 == 0) 0xFFFFFFFF.toInt() else Palette.ACCENT
            )
        }
    }

    private fun emitShard(x: Float, y: Float, vx: Float, vy: Float, life: Float, size: Float, color: Int) {
        val s = shards[shardCursor]
        shardCursor = (shardCursor + 1) % MAX_SHARDS
        s.active = true
        s.x = x
        s.y = y
        s.vx = vx
        s.vy = vy
        s.age = 0f
        s.life = life
        s.size = size
        s.color = color
    }

    private fun spawnTracer(tx: Float, ty: Float) {
        val t = tracers[tracerCursor]
        tracerCursor = (tracerCursor + 1) % MAX_TRACERS
        t.active = true
        t.x1 = muzzleX
        t.y1 = muzzleY
        t.x2 = tx
        t.y2 = ty
        t.age = 0f
        t.life = 0.12f
    }

    private fun spawnFloat(x: Float, y: Float, text: String, life: Float, size: Float, color: Int) {
        val f = floats[floatCursor]
        floatCursor = (floatCursor + 1) % MAX_FLOATS
        f.active = true
        f.x = x + (Ui.hash01(fxSeq * 3 + 5, 2.7f) - 0.5f) * 14f
        f.y = y
        f.age = 0f
        f.life = life
        f.size = size
        f.color = color
        f.text = text
        f.drift = (Ui.hash01(fxSeq * 5 + 9, 6.3f) - 0.5f) * 18f
        fxSeq++
    }

    // ======================================================================
    // 绘制：敌人
    // ======================================================================

    fun drawEnemies(c: Canvas) {
        for (e in enemies) if (e.active && !e.dying && !e.special) drawEnemy(c, e)
        for (e in enemies) if (e.active && !e.dying && e.special) drawEnemy(c, e)
        for (e in enemies) if (e.active && e.dying) drawEnemy(c, e)
    }

    private fun drawEnemy(c: Canvas, e: EnemyVis) {
        val special = e.special
        val x = enemyX(e)
        val y = enemyY(e)
        val r = if (special) 27f else 13f
        val alpha: Float
        val scale: Float
        var dieP = -1f
        if (e.dying) {
            dieP = (e.dieT / DIE_TIME).coerceIn(0f, 1f)
            alpha = 1f - dieP
            scale = 1f - 0.45f * dieP
        } else {
            alpha = e.appear.coerceIn(0f, 1f)
            scale = 0.78f + 0.22f * alpha
        }
        val a = alpha.coerceIn(0f, 1f)
        if (a <= 0.01f) return
        val p = e.progress.coerceIn(0f, 1f)

        // 接近影子：越靠近基地越实
        val shadowY = y + r * 1.15f + 4f
        Ui.oval(
            c, x, shadowY, r * (0.72f + 0.38f * p), r * 0.38f,
            Ui.alpha(Palette.BLACK, (0.22f + 0.26f * p) * a)
        )

        // 到达基地的警报环
        if (!e.dying && p >= 0.96f) {
            val pulse = 0.5f + 0.5f * sin(clock * 6f + e.id)
            Ui.ring(c, x, y, r + 7f + 4f * pulse, Ui.alpha(Palette.RED, (0.35f + 0.35f * pulse) * a), 2.2f)
        }

        val glowCol = if (special) Palette.PINK else Palette.RED
        Ui.circle(c, x, y, r * (if (special) 1.62f else 1.7f) * scale, Ui.alpha(glowCol, 0.13f * a))

        // 特感：存活脉冲环 + 出场扩散环
        if (special) {
            val ph1 = ((clock * 0.8f + e.id * 0.37f) % 1f + 1f) % 1f
            val ph2 = ((clock * 0.8f + e.id * 0.37f + 0.5f) % 1f + 1f) % 1f
            Ui.ring(c, x, y, r * scale + 8f + 32f * ph1, Ui.alpha(Palette.PINK, 0.42f * (1f - ph1) * a), 2.4f)
            Ui.ring(c, x, y, r * scale + 8f + 32f * ph2, Ui.alpha(Palette.PINK, 0.26f * (1f - ph2) * a), 1.6f)
            if (!e.dying && e.appear < 1f) {
                Ui.ring(c, x, y, 28f + 70f * e.appear, Ui.alpha(Palette.ACCENT, 0.55f * (1f - e.appear) * a), 2.6f)
            }
        }
        if (e.dying && dieP >= 0f) {
            Ui.ring(c, x, y, r * (1f + dieP * 2.6f), Ui.alpha(Palette.ACCENT, 0.55f * (1f - dieP)), 2.4f)
        }

        // 身体
        if (special) {
            Ui.circle(c, x, y, 27f * scale, Ui.alpha(Palette.PINK, a))
            Ui.circle(c, x, y, 18f * scale, Ui.alpha(0xFF9C3D63.toInt(), a))
            Ui.circle(c, x - 9f * scale, y - 5f * scale, 3.4f * scale, Ui.alpha(Palette.ACCENT, a))
            Ui.circle(c, x + 9f * scale, y - 5f * scale, 3.4f * scale, Ui.alpha(Palette.ACCENT, a))
            Ui.line(c, x - 17f * scale, y - 13f * scale, x - 28f * scale, y - 27f * scale, Ui.alpha(Palette.PINK, 0.85f * a), 3f)
            Ui.line(c, x + 17f * scale, y - 13f * scale, x + 28f * scale, y - 27f * scale, Ui.alpha(Palette.PINK, 0.85f * a), 3f)
        } else {
            Ui.circle(c, x, y, 13f * scale, Ui.alpha(Palette.RED, a))
            Ui.circle(c, x, y, 7.6f * scale, Ui.alpha(0xFF7A2C3D.toInt(), a))
            Ui.circle(c, x - 4.6f * scale, y - 3f * scale, 1.9f * scale, Ui.alpha(Palette.ACCENT, a))
            Ui.circle(c, x + 4.6f * scale, y - 3f * scale, 1.9f * scale, Ui.alpha(Palette.ACCENT, a))
            Ui.line(c, x - 8f * scale, y - 9f * scale, x - 12f * scale, y - 17f * scale, Ui.alpha(0xFFB84457.toInt(), 0.9f * a), 2.2f)
            Ui.line(c, x + 8f * scale, y - 9f * scale, x + 12f * scale, y - 17f * scale, Ui.alpha(0xFFB84457.toInt(), 0.9f * a), 2.2f)
        }

        // 血条：特感常显；普通只在掉血后显示，避免画面过乱
        if (!e.dying && e.maxHp > 0.0 && (special || e.hp < e.maxHp - 0.001)) {
            val bw = if (special) 46f else 28f
            val bh = if (special) 5f else 3.5f
            val bx = x - bw * 0.5f
            val by = y - r * scale - (if (special) 14f else 11f)
            Ui.roundRect(c, RectF(bx, by, bx + bw, by + bh), Ui.alpha(Palette.BLACK, 0.62f * a), 0, bh * 0.5f)
            val frac = (e.hp / e.maxHp).coerceIn(0.0, 1.0).toFloat()
            if (frac > 0f) {
                val hc = when {
                    frac > 0.55f -> Palette.GREEN
                    frac > 0.28f -> Palette.ACCENT
                    else -> Palette.RED
                }
                Ui.roundRect(c, RectF(bx, by, bx + maxOf(bw * frac, bh), by + bh), Ui.alpha(hc, 0.95f * a), 0, bh * 0.5f)
            }
        }

        // 受击白闪 + 扩散白环
        if (e.hit > 0f) {
            val h = (e.hit / HIT_TIME).coerceIn(0f, 1f)
            Ui.circle(c, x, y, r * scale * 1.02f, Ui.alpha(0xFFFFFFFF.toInt(), 0.72f * h * a))
            Ui.ring(c, x, y, r * scale + (1f - h) * 24f, Ui.alpha(0xFFFFFFFF.toInt(), 0.85f * h * a), 2.4f)
        }

        // 特感名牌（放在右侧，避免与基地条/消息条相撞）
        if (special && a > 0.4f) {
            Ui.pill(
                c, x + r * scale + 8f, y - 10f, "咆哮者", 12.5f,
                fg = Ui.alpha(Palette.PINK, a), bg = Ui.alpha(Palette.PANEL, 0.82f * a),
                stroke = Ui.alpha(Palette.PINK, 0.45f * a), bold = true, padH = 7f, h = 20f
            )
        }
    }

    // ======================================================================
    // 绘制：特效
    // ======================================================================

    fun drawAirstrike(c: Canvas) {
        if (airstrikeFlash <= 0f) return
        val f = airstrikeFlash.coerceIn(0f, 1f)
        val p = 1f - f
        Ui.glow(c, 640f, 300f, 430f, Palette.PINK, 0.34f * f)
        val rr = 70f + 560f * p
        Ui.ring(c, 640f, 300f, rr, Ui.alpha(Palette.ACCENT, 0.55f * f), 3.2f)
        Ui.ring(c, 640f, 300f, rr * 0.62f, Ui.alpha(Palette.PINK, 0.48f * f), 2.2f)
        Ui.line(c, 180f, 300f, 1100f, 300f, Ui.alpha(0xFFFFF3D6.toInt(), 0.5f * f), 10f * f + 2f)
    }

    fun drawMuzzle(c: Canvas) {
        if (muzzle <= 0f) return
        val f = (muzzle / MUZZLE_TIME).coerceIn(0f, 1f)
        val x = muzzleX
        val y = muzzleY
        Ui.glow(c, x, y, 46f, Palette.ACCENT, 0.58f * f)
        Ui.circle(c, x, y, 12f * f + 4f, Ui.alpha(0xFFFFF6DC.toInt(), 0.92f * f))
        Ui.circle(c, x, y, 20f * f + 5f, Ui.alpha(Palette.ACCENT, 0.32f * f))
        val dx = aimX - SHOOTER_X
        val dy = aimY - SHOOTER_Y
        val len = sqrt(dx * dx + dy * dy)
        if (len > 0.001f) {
            val ux = dx / len
            val uy = dy / len
            val vx = -uy
            val vy = ux
            val outer = 20f + 16f * f
            Ui.line(c, x + ux * 7f, y + uy * 7f, x + ux * outer, y + uy * outer, Ui.alpha(0xFFFFF6DC.toInt(), 0.9f * f), 3.2f)
            Ui.line(c, x + vx * 6f, y + vy * 6f, x + vx * outer * 0.7f, y + vy * outer * 0.7f, Ui.alpha(0xFFFFF6DC.toInt(), 0.78f * f), 2.4f)
            Ui.line(c, x - vx * 6f, y - vy * 6f, x - vx * outer * 0.7f, y - vy * outer * 0.7f, Ui.alpha(0xFFFFF6DC.toInt(), 0.78f * f), 2.4f)
        }
    }

    fun drawTracers(c: Canvas) {
        for (t in tracers) {
            if (!t.active) continue
            val p = (t.age / t.life).coerceIn(0f, 1f)
            val a = 1f - p
            Ui.line(c, t.x1, t.y1, t.x2, t.y2, Ui.alpha(Palette.PINK, 0.4f * a), 7f)
            Ui.line(c, t.x1, t.y1, t.x2, t.y2, Ui.alpha(0xFFFFF6E6.toInt(), 0.95f * a), 3f)
            Ui.circle(c, t.x2, t.y2, 5f * a + 2f, Ui.alpha(0xFFFFFFFF.toInt(), 0.9f * a))
        }
    }

    fun drawShards(c: Canvas) {
        for (s in shards) {
            if (!s.active) continue
            val p = (s.age / s.life).coerceIn(0f, 1f)
            val a = 1f - p
            Ui.line(c, s.x, s.y, s.x - s.vx * 0.02f, s.y - s.vy * 0.02f, Ui.alpha(s.color, a), maxOf(1.4f, s.size * (0.4f + 0.6f * a)))
            Ui.circle(c, s.x, s.y, s.size * 0.55f * a + 0.6f, Ui.alpha(s.color, a))
        }
    }

    fun drawFloats(c: Canvas) {
        for (f in floats) {
            if (!f.active) continue
            val p = (f.age / f.life).coerceIn(0f, 1f)
            val ease = 1f - (1f - p) * (1f - p)
            val x = f.x + f.drift * p
            val y = f.y - 44f * ease
            val a = (1f - p * p).coerceIn(0f, 1f)
            Ui.text(c, f.text, x + 1.6f, y + 1.6f, f.size, Ui.alpha(Palette.BLACK, 0.8f * a), bold = true, align = Paint.Align.CENTER)
            Ui.text(c, f.text, x, y, f.size, Ui.alpha(f.color, a), bold = true, align = Paint.Align.CENTER)
        }
    }

    fun drawTap(c: Canvas) {
        if (tapAge >= TAP_TIME) return
        val p = (tapAge / TAP_TIME).coerceIn(0f, 1f)
        val r = 11f + 28f * p
        val a = (1f - p) * 0.85f
        val col = if (tapWarn) Palette.RED else Palette.ACCENT
        Ui.ring(c, tapX, tapY, r, Ui.alpha(col, a), 2.2f)
        Ui.ring(c, tapX, tapY, 4f + 4f * p, Ui.alpha(col, a), 1.8f)
        Ui.line(c, tapX - r - 8f, tapY, tapX - r + 2f, tapY, Ui.alpha(col, a), 2f)
        Ui.line(c, tapX + r - 2f, tapY, tapX + r + 8f, tapY, Ui.alpha(col, a), 2f)
        Ui.line(c, tapX, tapY - r - 8f, tapX, tapY - r + 2f, Ui.alpha(col, a), 2f)
        Ui.line(c, tapX, tapY + r - 2f, tapX, tapY + r + 8f, Ui.alpha(col, a), 2f)
    }
}
