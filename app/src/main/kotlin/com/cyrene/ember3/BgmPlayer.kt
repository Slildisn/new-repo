package com.cyrene.ember3

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File

/**
 * 单一 MediaPlayer 循环 BGM。
 * - resume()/pause()/release() 均为幂等；同一时刻只有一个 player，避免叠音。
 * - 资源是 assets/bgm.wav（2s / 220Hz / 16-bit mono / 22050Hz，整数周期可无缝循环）。
 * - 首次播放时复制到 cacheDir，再用文件路径 setDataSource，规避压缩 assets 的 openFd 限制。
 * - 任何音频异常都被吞掉，不影响游戏本身。
 */
class BgmPlayer(private val context: Context) {
    private var player: MediaPlayer? = null
    private var released = false

    /** 开始或恢复播放；已播放时不重复 start。 */
    fun resume() {
        if (released) return
        val existing = player
        if (existing != null) {
            try {
                if (!existing.isPlaying) existing.start()
                return
            } catch (e: Exception) {
                player = null
                safeRelease(existing)
            }
        }
        var created: MediaPlayer? = null
        try {
            val file = bgmFile()
            val mp = MediaPlayer()
            created = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setOnErrorListener { _, _, _ ->
                if (player === mp) player = null
                safeRelease(mp)
                true
            }
            mp.setDataSource(file.absolutePath)
            mp.isLooping = true
            mp.setVolume(0.42f, 0.42f)
            mp.prepare()
            mp.start()
            player = mp
        } catch (e: Exception) {
            if (created != null) safeRelease(created)
            player = null
        }
    }

    /** 切后台暂停（保留 player 以便快速恢复）。 */
    fun pause() {
        val p = player ?: return
        try {
            if (p.isPlaying) p.pause()
        } catch (e: Exception) {
            // 忽略：下一次 resume 会发现状态异常并重建
        }
    }

    /** Activity 销毁时调用；之后不再接受 resume。 */
    fun release() {
        released = true
        val p = player
        player = null
        if (p != null) safeRelease(p)
    }

    private fun safeRelease(mp: MediaPlayer) {
        try {
            if (mp.isPlaying) mp.stop()
        } catch (e: Exception) {
            // ignore
        }
        try {
            mp.release()
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun bgmFile(): File {
        val f = File(context.cacheDir, "ember3_bgm.wav")
        if (!f.exists() || f.length() < 1024L) {
            context.assets.open("bgm.wav").use { input ->
                f.outputStream().use { out -> input.copyTo(out) }
            }
        }
        return f
    }
}
