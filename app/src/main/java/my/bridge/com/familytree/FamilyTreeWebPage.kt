package my.bridge.com.familytree

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 家谱页顶层 UI 状态（项目惯例：无 NavHost，状态驱动覆盖层）。
 *
 * 工具页「家谱」宫格点击时置 [showPage] = true，由 MainScreen 内容区以覆盖层方式
 * 组合本页；页内 BackHandler 后组合、优先接管返回键。
 */
object FamilyTreeUiState {
    /** 是否显示家谱页。 */
    var showPage by mutableStateOf(false)
}

/**
 * 「家谱」内嵌页（集成 familytree 项目的第四端，v0.3.020）。
 *
 * 客户端内嵌 WebView 打开家谱前端（Vue3，已做移动端适配），复用 AdminWebPage 范式：
 * - 未配置 URL → 显示地址输入框，填好保存后加载；
 * - 已配置 → 直接加载，顶部常驻「刷新 + 改地址」工具条；
 * - 返回键 → WebView 有后退栈则 goBack，否则关闭本页回工具页。
 *
 * 登录态：家谱自建账号（admin/admin123），token 存家谱 origin 的 localStorage；
 * WebView 已开 domStorageEnabled，浏览器自动持久化，客户端无需额外存取 token。
 */
@Composable
fun FamilyTreeWebPage() {
    val context = LocalContext.current
    var url by remember { mutableStateOf(FamilyTreePrefs.url(context)) }
    var input by remember { mutableStateOf(url) }
    var editing by remember { mutableStateOf(url.isBlank()) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    val load: (String) -> Unit = { target ->
        if (FamilyTreePrefs.isValid(target)) {
            FamilyTreePrefs.setUrl(context, target)
            url = target
            input = target
            editing = false
            webView?.loadUrl(target)
        }
    }

    // 返回键链（对齐 AdminWebPage 范式，Compose BackHandler 后注册优先）：
    // ① 兜底：直接关闭本页回工具页（优先级最低）。
    BackHandler { FamilyTreeUiState.showPage = false }
    // ② 编辑态 / WebView 后退栈优先接管。
    BackHandler(enabled = editing || webView?.canGoBack() == true) {
        if (editing) {
            editing = false
        } else {
            webView?.goBack()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // 顶部工具条：返回箭头 + 标题 + 刷新 + 改地址
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { FamilyTreeUiState.showPage = false }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                "家谱",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.weight(1f))
            if (!editing) {
                IconButton(onClick = { webView?.reload() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = Color(0xFF1A6EE8))
                }
                Text(
                    "改地址",
                    fontSize = 13.sp,
                    color = Color(0xFF1A6EE8),
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .clickable { editing = true },
                )
            }
        }

        // 地址编辑区（未配置或点「改地址」时显示）
        if (editing) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("家谱地址") },
                    placeholder = { Text(FamilyTreePrefs.DEFAULT_URL) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { load(input) },
                    enabled = FamilyTreePrefs.isValid(input),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("打开")
                }
            }
        }

        // WebView 内容区
        if (!editing && url.isNotBlank()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            configureSettings(settings)
                            webViewClient = WebViewClient()
                            webChromeClient = WebChromeClient()
                            webView = this
                            loadUrl(url)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    // 页面销毁时释放 WebView
    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureSettings(settings: WebSettings) {
    settings.javaScriptEnabled = true
    // ★ 关键：DOM storage 必开，否则家谱的 localStorage 登录态（token）
    //   存不住，每次进都要重新登录。
    settings.domStorageEnabled = true
    // 让 viewport 生效，配合家谱移动端适配（@media max-width:900px）
    settings.loadWithOverviewMode = true
    settings.useWideViewPort = true
    // 支持缩放（族谱树需要缩放查看细节）
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
}
