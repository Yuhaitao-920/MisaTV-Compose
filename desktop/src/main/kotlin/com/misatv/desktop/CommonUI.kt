package com.misatv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image as SkiaImage

private val imageHttp = OkHttpClient.Builder().build()

/**
 * 网络图片（桌面版无 coil，用 okhttp + Skia 直接解码）。
 * 失败或空 URL 显示占位色块 + 首字，绝不影响页面渲染。
 */
@Composable
fun NetImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: String = "",
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    var loaded by remember(url) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(url) {
        bitmap = null; loaded = false
        if (url.isBlank()) { loaded = true; return@LaunchedEffect }
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url)
                    .header("User-Agent", "Mozilla/5.0")
                    .header("Referer", url.substringBefore("/?").let { u ->
                        val idx = u.indexOf("://")
                        if (idx >= 0) u.substring(0, u.indexOf('/', idx + 3).let { if (it < 0) u.length else it }) + "/" else ""
                    })
                    .build()
                imageHttp.newCall(req).execute().use { resp ->
                    val bytes = resp.body?.bytes() ?: return@use null
                    SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
                }
            }.getOrNull()
        }
        bitmap = bmp; loaded = true
    }
    Box(modifier = modifier.background(AppColors.Card), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            androidx.compose.foundation.Image(bitmap!!, contentDescription = placeholder, modifier = Modifier.fillMaxSize(), contentScale = contentScale)
        } else {
            val ch = placeholder.trim().take(1).ifBlank { "影" }
            Text(ch, color = AppColors.Primary.copy(alpha = 0.5f), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            if (!loaded) CircularProgressIndicator(modifier = Modifier.size(20.dp), color = AppColors.Primary, strokeWidth = 2.dp)
        }
    }
}

/** 二级/三级页通用骨架：顶部返回栏 + 内容区。覆盖在主 Tab 之上。 */
@Composable
fun SubPageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize().background(AppColors.appBackground)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().background(AppColors.Glass)
                    .border(0.5.dp, AppColors.GlassBorder)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = AppColors.Text)
                }
                Text(title, color = AppColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                actions()
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

/** 分组标题。 */
@Composable
fun SectionTitle(text: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Box(modifier = Modifier.width(3.dp).height(16.dp).clip(RoundedCornerShape(2.dp)).background(AppColors.Primary))
        Spacer(Modifier.width(8.dp))
        Text(text, color = AppColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 信息行（标签 + 值）。 */
@Composable
fun InfoRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text("$label：", color = AppColors.TextMuted, fontSize = 13.sp)
        Text(value, color = AppColors.Text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
