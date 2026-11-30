package com.dchat.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dchat.app.data.AppState
import com.dchat.app.ui.IconBtn
import com.dchat.app.ui.SectionLabel
import com.dchat.app.ui.SettingGroup
import com.dchat.app.ui.SettingRow
import com.dchat.app.ui.lang.LocalStrings
import com.dchat.app.ui.theme.LocalColors
import com.dchat.app.ui.theme.Wallpaper
import com.dchat.app.ui.theme.defaultWall
import kotlin.math.max
import kotlin.math.min

@Composable
fun BackgroundScreen(app: AppState, onBack: () -> Unit) {
    val c = LocalColors.current
    val L = LocalStrings.current
    val s = app.settings
    val cfg = LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val screenRatio = (cfg.screenHeightDp.toFloat() / cfg.screenWidthDp.toFloat()).coerceIn(1.2f, 2.6f)

    // 预览用的草稿：拖动/缩放只改草稿，点「保存」才写设置
    var zoom by remember { mutableStateOf(s.bgCropZoom) }
    var cropX by remember { mutableStateOf(s.bgCropX) }
    var cropY by remember { mutableStateOf(s.bgCropY) }
    LaunchedEffect(s.bgImage, s.bgImageVersion) {
        zoom = s.bgCropZoom
        cropX = s.bgCropX
        cropY = s.bgCropY
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val path = app.importImage(it, "wall.img", 1080)
            if (path != null) {
                app.updateSettings { st ->
                    st.copy(
                        bgImage = path,
                        bgImageVersion = System.currentTimeMillis(),
                        bgCropZoom = 1f,
                        bgCropX = 0.5f,
                        bgCropY = 0.5f
                    )
                }
            }
        }
    }

    val bmp: ImageBitmap? = remember(s.bgImage, s.bgImageVersion) {
        runCatching {
            s.bgImage?.let { p ->
                android.graphics.BitmapFactory.decodeFile(p)?.asImageBitmap()
            }
        }.getOrNull()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBtn(Icons.Rounded.ArrowBackIosNew, onBack, iconSize = 18.dp)
            Spacer(Modifier.width(4.dp))
            Text(L.misc.backgroundTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text1)
        }

        // 预览：按手机屏幕比例等比缩小（不缩太小），下方控件仍可见
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            val maxW = constraints.maxWidth.toFloat()
            val maxHdp = (cfg.screenHeightDp * 0.52f).dp
            var wDp = with(density) { maxW.toDp() }
            var hDp = wDp * screenRatio
            if (hDp > maxHdp) {
                hDp = maxHdp
                wDp = hDp / screenRatio
            }
            var previewSize by remember { mutableStateOf(IntSize.Zero) }
            Box(
                Modifier
                    .size(wDp, hDp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(defaultWall))
                    .onSizeChanged { previewSize = it }
                    .pointerInput(bmp, s.bgScale, previewSize) {
                        detectTransformGestures { _, pan, zoomChange, _ ->
                            if (s.bgScale != 2 || bmp == null) return@detectTransformGestures
                            val pw = previewSize.width.toFloat()
                            val ph = previewSize.height.toFloat()
                            if (pw <= 0f || ph <= 0f) return@detectTransformGestures
                            val cover = max(pw / bmp.width, ph / bmp.height)
                            val z = (zoom * zoomChange).coerceIn(1f, 4f)
                            val sw = bmp.width * cover * z
                            val sh = bmp.height * cover * z
                            val maxPanX = ((sw - pw) / 2f).coerceAtLeast(0.1f)
                            val maxPanY = ((sh - ph) / 2f).coerceAtLeast(0.1f)
                            cropX = (cropX + pan.x / (2f * maxPanX)).coerceIn(0f, 1f)
                            cropY = (cropY + pan.y / (2f * maxPanY)).coerceIn(0f, 1f)
                            zoom = z
                        }
                    }
            ) {
                if (bmp != null) {
                    Wallpaper(
                        bitmap = bmp,
                        mode = s.bgScale,
                        zoom = zoom,
                        cropX = cropX,
                        cropY = cropY,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x47000000))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(L.misc.backgroundPreview, fontSize = 11.sp, color = Color.White)
                }
                if (s.bgScale == 2 && bmp != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x66000000))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(L.misc.backgroundCropHint, fontSize = 10.5.sp, color = Color.White)
                    }
                }
            }
        }

        if (s.bgScale == 2) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    zoom = 1f
                    cropX = 0.5f
                    cropY = 0.5f
                }) { Text(L.misc.backgroundResetCrop, fontSize = 12.5.sp) }
                TextButton(onClick = {
                    app.updateSettings { st ->
                        st.copy(bgCropZoom = zoom, bgCropX = cropX, bgCropY = cropY)
                    }
                }) { Text(L.common.save, fontSize = 12.5.sp, color = c.brand) }
            }
        }

        SectionLabel(L.misc.sectionZoom)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(c.bg3)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf(L.misc.zoomFill, L.misc.zoomStretch, L.misc.zoomCrop).forEachIndexed { i, label ->
                val on = s.bgScale == i
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (on) c.bg else c.bg3)
                        .clickable { app.updateSettings { st -> st.copy(bgScale = i) } }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        fontSize = 12.5.sp,
                        color = if (on) c.text1 else c.text2,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        SectionLabel(L.misc.sectionImage)
        SettingGroup {
            SettingRow(L.misc.pickFromAlbum, onClick = { picker.launch("image/*") }, divider = true)
            SettingRow(L.misc.restoreDefault, value = L.misc.pureColor, onClick = {
                app.updateSettings { st ->
                    st.copy(
                        bgImage = null,
                        bgImageVersion = System.currentTimeMillis(),
                        bgCropZoom = 1f,
                        bgCropX = 0.5f,
                        bgCropY = 0.5f
                    )
                }
            })
        }

        Text(
            L.misc.backgroundHint,
            fontSize = 11.sp,
            color = c.text3,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
        )
        Spacer(Modifier.navigationBarsPadding())
        Spacer(Modifier.height(8.dp))
    }
}
