package my.bridge.com.player

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.core.view.WindowCompat
import my.bridge.com.core.common.DiagLog
import java.util.Locale

/**
 * 外部视频播放 Activity。
 *
 * 由系统「打开方式」或默认播放器入口拉起，专门承接 `ACTION_VIEW` 的视频类型请求：
 * - 独立于 Bridge 主界面，不经过首次服务器配置引导页与无界面锁；
 * - 直接初始化播放器并进入全屏播放页，退出即结束；
 * - 外部打开按临时播放处理，不写入观看历史与播放队列。
 */
class PlayerActivity : ComponentActivity() {

    private val tag = "播放器外部入口"

    /**
     * Activity 创建时初始化播放器并处理传入的视频地址。
     *
     * @param savedInstanceState 系统保存的状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        PlayerPlayback.init(applicationContext)
        handleViewIntent(intent)
        setContent {
            PlayerTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ComposeColor.Black),
                ) {
                    PlayerScreen(onExit = { finish() })
                }
            }
        }
    }

    /**
     * 已在前台时收到新的打开视频请求。
     *
     * @param intent 新的 Intent
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    /**
     * Activity 销毁时释放播放器资源。
     */
    override fun onDestroy() {
        if (isFinishing) {
            PlayerPlayback.release()
        }
        super.onDestroy()
    }

    /**
     * 解析 `ACTION_VIEW` 传入的视频地址并开始临时播放。
     *
     * 支持 `content://`、`file://`、`http/https`、`rtsp/rtsps`；
     * 其它未知 scheme 记录日志后忽略。
     *
     * @param intent 启动 Intent
     */
    private fun handleViewIntent(intent: Intent?) {
        val action = intent?.action
        val data = intent?.data
        val scheme = data?.scheme?.lowercase(Locale.ROOT).orEmpty()
        val supported = scheme in setOf("content", "file", "http", "https", "rtsp", "rtsps")
        if (action != Intent.ACTION_VIEW || data == null || !supported) {
            DiagLog.w(tag, "收到无法处理的打开请求：action=$action scheme=$scheme")
            finish()
            return
        }
        val rawName = resolveDisplayName(data, scheme)
        val source = if (scheme in setOf("http", "https", "rtsp", "rtsps")) {
            PlayerSource.STREAM
        } else {
            PlayerSource.LOCAL
        }
        val item = PlayerVideoItem(
            id = "external:${data}",
            title = PlayerFormats.stripExtension(rawName),
            fileName = rawName,
            uri = data.toString(),
            source = source,
            localPath = if (scheme == "file") data.path else null,
        )
        DiagLog.i(tag, "外部打开视频：$rawName（$scheme）")
        PlayerPlayback.playSingle(item, ephemeral = true)
    }

    /**
     * 解析视频的展示名称。
     *
     * 优先走 content provider 的 `DISPLAY_NAME`，失败时退回 URI 路径最后一段并解码。
     *
     * @param uri 视频 URI
     * @param scheme URI scheme
     * @return 文件名
     */
    private fun resolveDisplayName(uri: Uri, scheme: String): String {
        if (scheme == "content") {
            val fromProvider = runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
            }.getOrNull()
            if (!fromProvider.isNullOrBlank()) return fromProvider
        }
        val decoded = Uri.decode(uri.lastPathSegment.orEmpty())
        return decoded.ifBlank { uri.toString() }
    }
}
