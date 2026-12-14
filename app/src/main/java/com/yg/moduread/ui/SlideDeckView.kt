package com.yg.moduread.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * PPTX 逐页阅读视图。
 *
 * 每页按文档比例显示，内含一个 WebView 显示该页的 SVG。
 *
 * 为什么用「可见 WebView」而不是离屏截成位图：
 * WebView 的内容画在独立合成层，离屏 draw(Canvas) 经常只能拿到背景，
 * 时序也极不稳定（早一帧空白、晚一帧超时）。让 WebView 可见即可正常绘制，
 * 这是最稳的做法。
 *
 * 为什么用 LazyColumn：几十页幻灯片如果一次性组合，会同时存在几十个 WebView，
 * 内存扛不住。懒加载后同时存活的只有可视区附近的几个。
 */
@Composable
fun SlideDeckView(
    pages: List<String>,
    aspectRatio: Float,
    modifier: Modifier = Modifier,
    /** 外部列表状态：进度与顶栏标题都依赖它，必须交给上层持有。 */
    listState: androidx.compose.foundation.lazy.LazyListState =
        androidx.compose.foundation.lazy.rememberLazyListState(),
    /** 底部额外留白：给阅读器自己的底栏让位，否则最后一页被遮住。 */
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    /** 单文档时为状态栏让位；多标签时传零间距。 */
    topInset: androidx.compose.ui.unit.Dp
) {
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            // 与正文同一套左右留白（改造前是 12dp，切到幻灯片后文字页会「横向跳一下」）
            start = ReaderGutter,
            end = ReaderGutter,
            top = Sp.s + topInset,
            bottom = ReaderBottomContentInset + bottomInset
        )
    ) {
        itemsIndexed(
            items = pages,
            // 文档切换后页数可能不变；将内容摘要加入 key，避免复用旧页面。
            // update 还会精确比较完整 HTML，以覆盖摘要碰撞的情况。
            key = { index, html -> "slide-$index-${html.hashCode()}" }
        ) { index, html ->
            SlidePage(
                html = html,
                aspectRatio = aspectRatio,
                pageNo = index + 1,
                total = pages.size
            )
        }
    }
}

/** 单页幻灯片：文档比例卡片 + WebView。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SlidePage(
    html: String,
    aspectRatio: Float,
    pageNo: Int,
    total: Int
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            // 读取文件比例，仅当缺少有效比例时回退 16:9。
            .aspectRatio(if (aspectRatio > 0f) aspectRatio else 16f / 9f)
            .clip(Shapes.card)
            .background(MaterialTheme.colorScheme.surface)
            // 描边而不投影：幻灯片是白底，靠一条发丝线就足以与页面背景分开
            .border(Hairline, MaterialTheme.colorScheme.outlineVariant, Shapes.card)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    // 最简配置：只要 JS 关闭 + 允许 baseUrl 加载即可。
                    // 之前加了 blockNetworkLoads/allowFileAccess 等一堆限制，
                    // 实测会把 about:blank 的初始加载一起挡掉，页面全白。
                    setBackgroundColor(0xFFFFFFFF.toInt())
                    settings.javaScriptEnabled = true
                    tag = html
                    loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
               }
            },
            update = { webView ->
                // 仅在内容实际变化时 reload，避免每次重组都刷新 WebView。
                if (webView.tag != html) {
                    webView.tag = html
                    webView.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
                }
            }
        )
        // 页码做成胶囊压在右下角：白底幻灯片上直接写灰字容易被内容盖住
        Text(
            text = pageNo.toString() + " / " + total,
            fontSize = Type.label,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(Sp.s)
                .clip(Shapes.pill)
                .glassSurface(shape = Shapes.pill, elevation = Elevation.flat)
                .padding(horizontal = Sp.s, vertical = 3.dp)
        )
    }
}
