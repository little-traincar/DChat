package com.dchat.app.ui.chat

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dchat.app.ui.IconBtn
import com.dchat.app.ui.lang.LocalStrings
import com.dchat.app.ui.theme.LocalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private const val TILE_SIZE = 256f
private const val MIN_ZOOM = 3f
private const val INITIAL_ZOOM = 16f
private const val MAX_ZOOM = 18f

private val tileClient = OkHttpClient.Builder()
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(12, TimeUnit.SECONDS)
    .build()

private fun worldX(lng: Double, n: Double): Double = (lng + 180.0) / 360.0 * n

private fun worldY(lat: Double, n: Double): Double {
    val rad = Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878))
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n
}

private fun lngOfWorld(x: Double, n: Double): Double = x / n * 360.0 - 180.0

private fun latOfWorld(y: Double, n: Double): Double {
    val t = PI - 2.0 * PI * y / n
    return Math.toDegrees(atan(sinh(t)))
}

/** 内置地图页：OSM 栅格瓦片 + 拖动/双指缩放，位置卡片点开即看（不依赖第三方地图 App）。 */
@Composable
fun MapScreen(
    lat: Double,
    lng: Double,
    place: String,
    detail: String,
    onBack: () -> Unit
) {
    val c = LocalColors.current
    val L = LocalStrings.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 中国境内用高德瓦片（GCJ-02，需先转换坐标）；境外统一用 OSM（WGS-84 原样）
    val inChina = isInChina(lat, lng)
    val gcj = if (inChina) runCatching { wgsToGcj(lat, lng) }.getOrNull() ?: (lat to lng) else (lat to lng)
    val mapLat = gcj.first
    val mapLng = gcj.second
    val tileSource = if (inChina) "amap" else "osm"
    val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    val failed = remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(INITIAL_ZOOM) }
    var centerLat by remember { mutableStateOf(mapLat) }
    var centerLng by remember { mutableStateOf(mapLng) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val markerLabel = place.ifBlank { detail }.ifBlank { L.chat.locationLabel }

    fun openExternal() {
        val geo = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(markerLabel)})")
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, geo).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Toast.makeText(ctx, L.chat.locationOpenFailed, Toast.LENGTH_SHORT).show()
        }
    }

    // 需要哪些瓦片：由中心/缩放/画布尺寸决定；缺失的按批拉取
    LaunchedEffect(centerLat, centerLng, zoom, canvasSize, tileSource) {
        val w = canvasSize.width
        val h = canvasSize.height
        if (w <= 0 || h <= 0) return@LaunchedEffect
        val tileZoom = zoom.roundToInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
        val n = 2.0.pow(tileZoom)
        val scale = 2.0.pow((zoom - tileZoom).toDouble()).toFloat()
        val tilePx = TILE_SIZE * scale
        val cx = worldX(centerLng, n)
        val cy = worldY(centerLat, n)
        val halfW = w / 2f / tilePx
        val halfH = h / 2f / tilePx
        val x0 = floor(cx - halfW).toInt()
        val x1 = floor(cx + halfW).toInt()
        val y0 = floor(cy - halfH).toInt()
        val y1 = floor(cy + halfH).toInt()
        val max = (n.toInt() - 1)
        for (tx in x0..x1) {
            for (ty in y0..y1) {
                if (ty < 0 || ty > max) continue
                val wrappedX = ((tx % n.toInt()) + n.toInt()) % n.toInt()
                val key = "$tileSource/$tileZoom/$wrappedX/$ty"
                if (tiles.containsKey(key)) continue
                scope.launch {
                    val bmp = withContext(Dispatchers.IO) { fetchTile(tileZoom, wrappedX, ty, tileSource) }
                    if (bmp != null) tiles[key] = bmp.asImageBitmap() else failed.value = true
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFFE8EEF4))) {
        Canvas(
            Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoomChange, _ ->
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        if (w <= 0f || h <= 0f) return@detectTransformGestures
                        val tileZoom = zoom.roundToInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
                        val n = 2.0.pow(tileZoom)
                        val scale = 2.0.pow((zoom - tileZoom).toDouble()).toFloat()
                        val tilePx = TILE_SIZE * scale
                        // 先处理双指缩放：保持 centroid 下的地理点不动
                        var newLat = centerLat
                        var newLng = centerLng
                        if (zoomChange != 1f) {
                            val gx = centroid.x - w / 2f
                            val gy = centroid.y - h / 2f
                            val cx = worldX(centerLng, n) + gx / tilePx
                            val cy = worldY(centerLat, n) + gy / tilePx
                            val geoLat = latOfWorld(cy, n)
                            val geoLng = lngOfWorld(cx, n)
                            val newZoom = (zoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            val newTileZoom = newZoom.roundToInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
                            val newN = 2.0.pow(newTileZoom)
                            val newScale = 2.0.pow((newZoom - newTileZoom).toDouble()).toFloat()
                            val newTilePx = TILE_SIZE * newScale
                            val ngx = worldX(geoLng, newN) - gx / newTilePx
                            val ngy = worldY(geoLat, newN) - gy / newTilePx
                            newLat = latOfWorld(ngy, newN)
                            newLng = lngOfWorld(ngx, newN)
                            zoom = newZoom
                        }
                        // 再处理拖动
                        val dx = pan.x / tilePx
                        val dy = pan.y / tilePx
                        val nx = worldX(newLng, n) - dx
                        val ny = worldY(newLat, n) - dy
                        centerLat = latOfWorld(ny, n)
                        centerLng = lngOfWorld(nx, n)
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val tileZoom = zoom.roundToInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
            val n = 2.0.pow(tileZoom)
            val scale = 2.0.pow((zoom - tileZoom).toDouble()).toFloat()
            val tilePx = TILE_SIZE * scale
            val cx = worldX(centerLng, n)
            val cy = worldY(centerLat, n)
            val halfW = w / 2f / tilePx
            val halfH = h / 2f / tilePx
            val x0 = floor(cx - halfW).toInt()
            val x1 = floor(cx + halfW).toInt()
            val y0 = floor(cy - halfH).toInt()
            val y1 = floor(cy + halfH).toInt()
            val max = (n.toInt() - 1)
            for (tx in x0..x1) {
                for (ty in y0..y1) {
                    if (ty < 0 || ty > max) continue
                    val wrappedX = ((tx % n.toInt()) + n.toInt()) % n.toInt()
                    val bmp = tiles["$tileSource/$tileZoom/$wrappedX/$ty"] ?: continue
                    val left = ((tx - cx) * tilePx + w / 2f).roundToInt()
                    val top = ((ty - cy) * tilePx + h / 2f).roundToInt()
                    drawImage(
                        image = bmp,
                        dstOffset = IntOffset(left, top),
                        dstSize = IntSize(tilePx.roundToInt(), tilePx.roundToInt())
                    )
                }
            }
            // 目标位置标记
            val mx = ((worldX(mapLng, n) - cx) * tilePx + w / 2f).toFloat()
            val my = ((worldY(mapLat, n) - cy) * tilePx + h / 2f).toFloat()
            if (mx in -80f..(w + 80f) && my in -80f..(h + 80f)) {
                drawCircle(Color(0x33000000), radius = 13.dp.toPx(), center = Offset(mx, my + 2.dp.toPx()))
                drawCircle(Color.White, radius = 10.dp.toPx(), center = Offset(mx, my))
                drawCircle(c.brand, radius = 6.5.dp.toPx(), center = Offset(mx, my))
                drawCircle(Color.White, radius = 10.dp.toPx(), center = Offset(mx, my), style = Stroke(2.dp.toPx()))
            }
        }

        // 顶栏
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .background(Color(0xF7FFFFFF))
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBtn(Icons.Rounded.ArrowBackIosNew, onBack, iconSize = 18.dp, tint = c.text1)
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(markerLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text1, maxLines = 1)
                Text(
                    "%.5f, %.5f".format(lat, lng),
                    fontSize = 10.5.sp,
                    color = c.text3
                )
            }
            IconButton(onClick = {
                centerLat = mapLat
                centerLng = mapLng
                zoom = INITIAL_ZOOM
            }) { Icon(Icons.Rounded.MyLocation, contentDescription = null, tint = c.text2) }
        }

        // 底部信息卡
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(12.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(c.bg2)
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Place, contentDescription = null, tint = c.brand, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(markerLabel, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = c.text1, maxLines = 2)
                    if (detail.isNotBlank()) {
                        Text(detail, fontSize = 11.5.sp, color = c.text3, maxLines = 2)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.brand)
                        .clickable { openExternal() }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(L.chat.mapOpenExternal, fontSize = 12.5.sp, color = Color.White, fontWeight = FontWeight.Medium)
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.bg3)
                        .clickable { onBack() }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(L.common.close, fontSize = 12.5.sp, color = c.text1)
                }
            }
            if (failed.value) {
                Spacer(Modifier.height(8.dp))
                Text(L.chat.mapLoadFailed, fontSize = 10.5.sp, color = c.danger)
            }
        }

        Text(
            if (inChina) "© 高德地图" else "© OpenStreetMap contributors",
            fontSize = 9.sp,
            color = Color(0x99000000),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 2.dp)
        )
    }
}

private fun fetchTile(z: Int, x: Int, y: Int, source: String): android.graphics.Bitmap? {
    // 区域判断偶尔会在边境/邻国出错：首选源失败时自动换另一个源兜底
    val first = downloadTile(z, x, y, source)
    if (first != null) return first
    return downloadTile(z, x, y, if (source == "amap") "osm" else "amap")
}

private fun downloadTile(z: Int, x: Int, y: Int, source: String): android.graphics.Bitmap? = runCatching {
    val url = if (source == "amap") {
        "https://webrd0${((x + y) % 4 + 1)}.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&z=$z&x=$x&y=$y"
    } else {
        "https://tile.openstreetmap.org/$z/$x/$y.png"
    }
    val req = Request.Builder()
        .url(url)
        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) DChat/1.0")
        .build()
    tileClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return null
        val bytes = resp.body?.bytes() ?: return null
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
}.getOrNull()

private fun wgsToGcj(lat: Double, lng: Double): Pair<Double, Double> {
    val a = 6378245.0
    val ee = 0.00669342162296594323
    fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
        ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * Math.sin(y * PI) + 40.0 * Math.sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * Math.sin(y / 12.0 * PI) + 320.0 * Math.sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }
    fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
        ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * Math.sin(x * PI) + 40.0 * Math.sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * Math.sin(x / 12.0 * PI) + 300.0 * Math.sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
    val dLat = transformLat(lng - 105.0, lat - 35.0)
    val dLng = transformLng(lng - 105.0, lat - 35.0)
    val radLat = lat / 180.0 * PI
    var magic = Math.sin(radLat)
    magic = 1 - ee * magic * magic
    val sqrtMagic = Math.sqrt(magic)
    val dLat2 = (dLat * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * PI)
    val dLng2 = (dLng * 180.0) / (a / sqrtMagic * Math.cos(radLat) * PI)
    return (lat + dLat2) to (lng + dLng2)
}

/** 是否中国境内（粗略多边形 + 海南；边境/邻国判断失败时 fetchTile 会自动换源兜底） */
private fun isInChina(lat: Double, lng: Double): Boolean {
    if (lat in 18.0..20.3 && lng in 108.3..111.3) return true // 海南
    val poly = listOf(
        53.5 to 123.0, 53.3 to 126.5, 49.5 to 127.5, 45.0 to 131.0, 43.0 to 131.3, 42.4 to 130.7,
        41.0 to 128.0, 40.0 to 124.0, 39.0 to 121.0, 37.5 to 122.0, 34.0 to 120.0, 31.0 to 121.8,
        29.0 to 121.5, 27.0 to 120.0, 24.5 to 118.5, 23.0 to 116.5, 21.5 to 111.0, 21.5 to 108.5,
        22.5 to 106.7, 23.0 to 104.0, 22.0 to 101.0, 21.0 to 100.0, 22.0 to 99.0, 24.0 to 97.5,
        28.0 to 97.5, 28.5 to 95.0, 29.0 to 92.0, 28.0 to 89.0, 30.0 to 86.0, 31.0 to 80.0,
        34.0 to 78.0, 37.0 to 74.5, 40.0 to 73.5, 42.0 to 80.0, 45.0 to 82.0, 47.0 to 85.0,
        48.0 to 87.5, 50.0 to 88.0, 53.0 to 90.0, 53.5 to 100.0, 53.5 to 120.0
    )
    var inside = false
    var j = poly.size - 1
    for (i in poly.indices) {
        // poly 里是 (lat, lng)：这里解构成 x=lng, y=lat
        val (yi, xi) = poly[i]
        val (yj, xj) = poly[j]
        if ((yi > lat) != (yj > lat) && lng < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
        j = i
    }
    return inside
}