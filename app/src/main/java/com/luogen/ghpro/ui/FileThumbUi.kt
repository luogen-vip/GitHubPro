package com.luogen.ghpro.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luogen.ghpro.util.FileThumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 本地文件图标/缩略图：安装包显示真实应用图标，视频显示首帧，图片显示缩略图。
 *
 * 是否预留位置完全由文件名决定（[FileThumb.hasThumb]），先占一个等大的占位格，
 * 解码完成后原地替换，列表滚动不会因为图标异步到货而整体抖动。
 * 真拿不到（文件损坏、不是真安装包）就把占位格收掉，保留原来的类型标签，不显示假图标。
 */
@Composable
fun FileThumbIcon(
    file: File?,
    size: Dp = 36.dp,
    corner: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    if (file == null || !FileThumb.hasThumb(file.name)) return
    val ctx = LocalContext.current
    val stamp = remember(file.path) { file.length() to file.lastModified() }
    var bmp by remember(file.path, stamp) { mutableStateOf<Bitmap?>(FileThumb.cached(file)) }
    var settled by remember(file.path, stamp) { mutableStateOf(bmp != null) }
    LaunchedEffect(file.path, stamp) {
        if (bmp == null) {
            bmp = withContext(Dispatchers.IO) {
                runCatching { if (file.isFile) FileThumb.bitmap(ctx, file) else null }.getOrNull()
            }
        }
        settled = true
    }
    val bitmap = bmp
    if (bitmap == null && settled) return
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size)
            )
        }
    }
}
