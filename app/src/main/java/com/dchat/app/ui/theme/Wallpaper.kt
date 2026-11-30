package com.dchat.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 会话背景渲染（聊天页与设置页预览共用，保证所见即所得）。
 *
 * @param mode 0=铺满（cover 居中）/ 1=拉伸（FillBounds）/ 2=截取（cover + 用户缩放/平移）
 * @param zoom 仅 mode=2 生效，1=刚好铺满
 * @param cropX/cropY 仅 mode=2 生效，0.5=居中，0=露出右侧/下侧，1=露出左侧/上侧
 */
@Composable
fun Wallpaper(
    bitmap: ImageBitmap,
    mode: Int,
    zoom: Float,
    cropX: Float,
    cropY: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier) {
        val bw = size.width
        val bh = size.height
        val iw = bitmap.width.toFloat()
        val ih = bitmap.height.toFloat()
        if (bw <= 0f || bh <= 0f || iw <= 0f || ih <= 0f) return@Canvas
        if (mode == 1) {
            drawImage(
                image = bitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(bitmap.width, bitmap.height),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(bw.roundToInt(), bh.roundToInt()),
                filterQuality = FilterQuality.Medium
            )
            return@Canvas
        }
        val cover = max(bw / iw, bh / ih)
        val z = if (mode == 2) zoom.coerceIn(1f, 4f) else 1f
        val sw = iw * cover * z
        val sh = ih * cover * z
        val maxPanX = ((sw - bw) / 2f).coerceAtLeast(0f)
        val maxPanY = ((sh - bh) / 2f).coerceAtLeast(0f)
        val panX = if (mode == 2) (cropX.coerceIn(0f, 1f) - 0.5f) * 2f * maxPanX else 0f
        val panY = if (mode == 2) (cropY.coerceIn(0f, 1f) - 0.5f) * 2f * maxPanY else 0f
        val left = (bw - sw) / 2f + panX
        val top = (bh - sh) / 2f + panY
        drawImage(
            image = bitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
            dstSize = IntSize(sw.roundToInt().coerceAtLeast(1), sh.roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.Medium
        )
    }
}
