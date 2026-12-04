package my.bridge.com.news

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private val BrandBlue = Color(0xFF1A6EE8)

/**
 * 新闻原文内嵌阅读页（v0.3.027）。
 *
 * WebView 在程序内打开新闻链接，不跳系统浏览器（复用家谱页 FamilyTreeWebPage 范式）：
 * - 顶部栏：返回 / 标题（单行省略）/ 刷新 / 「浏览器」兜底按钮；
 * - 返回键：WebView 有后退栈则 goBack，否则关闭详情回列表。
 *
 * 兜底说明：个别站点（微博/百度/知乎等移动页）可能引导跳转其 App 或展示不佳，
 * 右上角「浏览器」按钮保留系统浏览器打开能力。
 */
@Composable
fun NewsReader(url: String, title: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }

    // 返回键链（后注册优先）：① 兜底关闭详情；② WebView 后退栈优先接管。
    BackHandler { onClose() }
    BackHandler(enabled = webView?.canGoBack() == true) { webView?.goBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // 顶部栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { webView?.reload() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = BrandBlue)
            }
            Text(
                "浏览器",
                fontSize = 13.sp,
                color = BrandBlue,
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .clickable { openExternal(context, url) },
            )
        }

        // WebView 内容区
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        settings.configureReader()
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

    // 销毁时释放 WebView
    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }
}

/** 系统浏览器打开（兜底）。 */
private fun openExternal(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show()
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun WebSettings.configureReader() {
    javaScriptEnabled = true
    // DOM storage 必开（部分站点依赖 localStorage 正常渲染）
    domStorageEnabled = true
    // 让 viewport 生效，适配移动端页面
    loadWithOverviewMode = true
    useWideViewPort = true
    // 支持缩放查看细节
    builtInZoomControls = true
    displayZoomControls = false
}
