package com.cyrene.ember3

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 单 Activity 宿主：
 * - 沉浸式全屏（API 30+ WindowInsetsController，旧版 systemUiVisibility）+ 刘海安全区转发给 GameView；
 * - 保持屏幕常亮；SAF 导入/导出（无存储权限，后台线程读写 ContentResolver 流）；
 * - 返回键分级交给 GameView；onPause/onResume/onDestroy 驱动 BGM 与夜间循环。
 */
class MainActivity : Activity(), GameHost {

    private lateinit var gameView: GameView
    private lateinit var bgm: BgmPlayer

    /** 当前挂起的 SAF 操作（简单标签）：open_save / export_save / export_params。 */
    private var pendingOp: String? = null
    /** 导出时暂存待写内容，避免回调前状态变化。 */
    private var pendingPayload: String? = null

    private val io: ExecutorService = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 游戏中保持亮屏（守夜时不熄屏）。
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        bgm = BgmPlayer(this)
        gameView = GameView(this, this)

        // 安全区：API 30+ 取 systemBars + displayCutout；旧版取 systemWindowInsets + (API 28+) displayCutout。
        gameView.setOnApplyWindowInsetsListener { _, insets ->
            val a = readInsets(insets)
            gameView.setSafeArea(a[0], a[1], a[2], a[3])
            insets
        }

        setContentView(gameView)
        applyImmersive()
        gameView.requestApplyInsets()
    }

    override fun onResume() {
        super.onResume()
        applyImmersive()
        gameView.onHostResume()
        gameView.requestApplyInsets()
    }

    override fun onPause() {
        gameView.onHostPause()
        super.onPause()
    }

    override fun onDestroy() {
        gameView.onHostDestroy()
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    // ======================================================================
    // 返回键：分级消费
    // ======================================================================

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (gameView.handleBack()) return
        // TITLE：交回系统结束 Activity。
        super.onBackPressed()
    }

    // ======================================================================
    // 沉浸式全屏
    // ======================================================================

    @Suppress("DEPRECATION")
    private fun applyImmersive() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            val controller = window.insetsController
            if (controller != null) {
                controller.hide(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                )
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        }
    }

    @Suppress("DEPRECATION")
    private fun readInsets(insets: WindowInsets): IntArray {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val i = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            return intArrayOf(i.left, i.top, i.right, i.bottom)
        }
        var l = insets.systemWindowInsetLeft
        var t = insets.systemWindowInsetTop
        var r = insets.systemWindowInsetRight
        var b = insets.systemWindowInsetBottom
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val cut = insets.displayCutout
            if (cut != null) {
                l = maxOf(l, cut.safeInsetLeft)
                t = maxOf(t, cut.safeInsetTop)
                r = maxOf(r, cut.safeInsetRight)
                b = maxOf(b, cut.safeInsetBottom)
            }
        }
        return intArrayOf(l, t, r, b)
    }

    // ======================================================================
    // GameHost：音频
    // ======================================================================

    override fun pauseBgm() {
        bgm.pause()
    }

    override fun resumeBgm() {
        bgm.resume()
    }

    override fun releaseBgm() {
        bgm.release()
    }

    // ======================================================================
    // GameHost：SAF
    // ======================================================================

    override fun requestOpenSave() {
        pendingOp = OP_OPEN
        pendingPayload = null
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQ_OPEN)
        } catch (e: Exception) {
            pendingOp = null
            gameView.onSaveImported(null)
        }
    }

    override fun requestCreateDocument(kind: String, fileName: String, content: String) {
        pendingOp = if (kind == "params") OP_EXPORT_PARAMS else OP_EXPORT_SAVE
        pendingPayload = content
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, fileName)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQ_CREATE)
        } catch (e: Exception) {
            pendingOp = null
            pendingPayload = null
            gameView.onExportFinished(if (kind == "params") "params" else "save", false)
        }
    }

    @Deprecated("Activity.startActivityForResult / onActivityResult 为平台旧 API，本工程不使用 AndroidX。")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_OPEN && requestCode != REQ_CREATE) return

        val op = pendingOp
        pendingOp = null
        val uri: Uri? = data?.data
        val payload = pendingPayload
        pendingPayload = null

        if (resultCode != RESULT_OK || uri == null) {
            when (op) {
                OP_OPEN -> gameView.onSaveImported(null)
                OP_EXPORT_SAVE -> gameView.onExportFinished("save", false)
                OP_EXPORT_PARAMS -> gameView.onExportFinished("params", false)
            }
            return
        }

        when (op) {
            OP_OPEN -> io.execute {
                val text = readDocument(uri)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) gameView.onSaveImported(text)
                }
            }
            OP_EXPORT_SAVE -> {
                val bytes = (payload ?: "").toByteArray(Charsets.UTF_8)
                io.execute {
                    val ok = writeDocument(uri, bytes)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) gameView.onExportFinished("save", ok)
                    }
                }
            }
            OP_EXPORT_PARAMS -> {
                val bytes = (payload ?: "").toByteArray(Charsets.UTF_8)
                io.execute {
                    val ok = writeDocument(uri, bytes)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) gameView.onExportFinished("params", ok)
                    }
                }
            }
        }
    }

    /** 后台线程：读取 SAF 文档（UTF-8，上限 1MB，防异常大文件）。 */
    private fun readDocument(uri: Uri): String? {
        return try {
            val input = contentResolver.openInputStream(uri) ?: return null
            input.use { ins ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_SAVE_BYTES) return null
                    out.write(buf, 0, n)
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 后台线程：写入 SAF 文档（先 "wt" 截断，失败退回 "w"）。 */
    private fun writeDocument(uri: Uri, bytes: ByteArray): Boolean {
        return try {
            val out = try {
                contentResolver.openOutputStream(uri, "wt")
            } catch (e: Exception) {
                null
            } ?: contentResolver.openOutputStream(uri, "w") ?: return false
            out.use { stream ->
                stream.write(bytes)
                stream.flush()
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        private const val REQ_OPEN = 4101
        private const val REQ_CREATE = 4102
        private const val OP_OPEN = "open_save"
        private const val OP_EXPORT_SAVE = "export_save"
        private const val OP_EXPORT_PARAMS = "export_params"
        private const val MAX_SAVE_BYTES = 1_000_000
    }
}
