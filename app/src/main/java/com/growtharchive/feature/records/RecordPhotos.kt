package com.growtharchive.feature.records

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.ui.platform.LocalContext
import com.growtharchive.data.Asset
import com.growtharchive.design.LocalTheme

@Composable
fun RecordPhotos(
    photos: List<Asset>,
    vm: RecordsViewModel,
    compact: Boolean = false,
    clickable: Boolean = true,
    onRemove: ((Asset) -> Unit)? = null,
    onMove: ((Int, Int) -> Unit)? = null,
    feedPreview: Boolean = false
) {
    if (photos.isEmpty()) return
    val theme = LocalTheme.current
    var selected by remember { mutableIntStateOf(-1) }
    val gap = if (feedPreview) 4.dp else 2.dp
    val height = if (compact) 115.dp else 132.dp
    @Composable fun photo(index: Int, modifier: Modifier, fit: Boolean = false) {
        val asset = photos[index]
        val orientation = photoOrientation(asset, vm)
        val context = LocalContext.current
        val model = remember(asset, orientation, context) {
            ImageRequest.Builder(context).data(vm.file(asset.thumbPath)).apply {
                if (orientation in 2..8) transformations(ExifThumbnail(orientation))
            }.build()
        }
        Box(if (clickable) modifier.clickable { selected = index } else modifier) {
            SubcomposeAsyncImage(
                model, "记录照片 ${index + 1}", Modifier.fillMaxSize(),
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("图片不可用") } }
            )
            if (onRemove != null) {
                Surface(
                    onClick = { onRemove(asset) },
                    color = theme.paper.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
                ) {
                    Icon(Icons.Outlined.Close, "移除照片", Modifier.padding(4.dp).size(15.dp), tint = theme.ink)
                }
            }
            if (onMove != null && photos.size > 1) {
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(4.dp)
                        .background(theme.paper.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (index > 0) {
                        Text(
                            "‹",
                            color = theme.ink,
                            modifier = Modifier.clickable { onMove(index, index - 1) }.padding(horizontal = 4.dp)
                        )
                    }
                    if (index < photos.lastIndex) {
                        Text(
                            "›",
                            color = theme.ink,
                            modifier = Modifier.clickable { onMove(index, index + 1) }.padding(horizontal = 4.dp)
                        )
                    }
                }
            }
        }
    }

    val photoShape = RoundedCornerShape(if (compact) 10.dp else 14.dp)
    Column(Modifier.fillMaxWidth().clip(photoShape),
        verticalArrangement = Arrangement.spacedBy(gap)) {
        when (photos.size) {
            1 -> BoxWithConstraints(
                Modifier.fillMaxWidth(),
                contentAlignment = if (feedPreview) Alignment.CenterStart else Alignment.Center
            ) {
                val asset = photos.first()
                val swap = photoOrientation(asset, vm) in 5..8
                val width = if (swap) asset.height else asset.width
                val imageHeight = if (swap) asset.width else asset.height
                val ratio = width.coerceAtLeast(1).toFloat() / imageHeight.coerceAtLeast(1)
                val frameRatio = if (feedPreview) ratio.coerceAtLeast(0.94f) else ratio
                val maxHeight = if (feedPreview || compact) 180.dp else 280.dp
                val imageWidth = minOf(maxWidth, maxHeight * frameRatio)
                val size = Modifier.width(imageWidth).height(imageWidth / frameRatio)
                photo(0, if (feedPreview) size.clip(photoShape) else size, fit = ratio == frameRatio)
            }
            2, 3 -> Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(gap)) {
                photo(0, Modifier.weight(1.6f).fillMaxHeight())
                if (photos.size == 2) photo(1, Modifier.weight(1f).fillMaxHeight())
                else Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    photo(1, Modifier.fillMaxWidth().weight(1f))
                    photo(2, Modifier.fillMaxWidth().weight(1f))
                }
            }
            else -> {
                val columns = if (photos.size == 4) 2 else 3
                photos.indices.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { photo(it, Modifier.weight(1f).aspectRatio(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    if (selected in photos.indices) OriginalPhotoViewer(photos, selected, vm) { selected = -1 }
}

@Composable
private fun photoOrientation(asset: Asset, vm: RecordsViewModel): Int {
    val original = remember(asset) { vm.file(asset.relativePath) }
    val orientation by produceState(1, asset) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { android.media.ExifInterface(original.path).getAttributeInt("Orientation", 1) }.getOrDefault(1)
        }
    }
    return orientation
}

// Stored thumbnails have no EXIF metadata. Apply the original orientation at display time.
private class ExifThumbnail(private val orientation: Int) : Transformation {
    override val cacheKey = "archive-exif-$orientation"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            2 -> matrix.setScale(-1f, 1f)
            3 -> matrix.setRotate(180f)
            4 -> matrix.setScale(1f, -1f)
            5 -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            6 -> matrix.setRotate(90f)
            7 -> { matrix.setRotate(90f); matrix.postScale(1f, -1f) }
            8 -> matrix.setRotate(270f)
        }
        return Bitmap.createBitmap(input, 0, 0, input.width, input.height, matrix, true)
    }
}

@Composable
fun OriginalPhotoViewer(photos: List<Asset>, initial: Int, vm: RecordsViewModel, close: () -> Unit) {
    val pager = rememberPagerState(initialPage = initial) { photos.size }
    var scale by remember(pager.currentPage) { mutableFloatStateOf(1f) }
    var pan by remember(pager.currentPage) { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = LocalTheme.current.bg) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close) { Icon(Icons.Outlined.Close, "关闭原图") }
                    Text("${pager.currentPage + 1}/${photos.size}")
                }
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = scale == 1f) { index ->
                    val active = index == pager.currentPage
                    var retry by remember(photos[index]) { mutableIntStateOf(0) }
                    Box(Modifier.fillMaxSize().clipToBounds()
                        .pointerInput(index, active) {
                            detectTapGestures(onDoubleTap = {
                                if (active) {
                                    scale = if (scale == 1f) 2.5f else 1f
                                    pan = Offset.Zero
                                }
                            })
                        }
                        .pointerInput(index, active) {
                            if (!active) return@pointerInput
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var displacement = Offset.Zero
                                var transforming = false
                                do {
                                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    displacement += event.calculatePan()
                                    transforming = transforming || event.changes.count { it.pressed } > 1 ||
                                        (scale > 1f && displacement.getDistance() > viewConfiguration.touchSlop)
                                    if (transforming) {
                                        scale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                                        val limit = Offset(size.width * (scale - 1f) / 2, size.height * (scale - 1f) / 2)
                                        val next = pan + event.calculatePan()
                                        pan = Offset(next.x.coerceIn(-limit.x, limit.x), next.y.coerceIn(-limit.y, limit.y))
                                        event.changes.forEach { it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }, contentAlignment = Alignment.Center) {
                        key(retry) {
                            SubcomposeAsyncImage(
                                vm.file(photos[index].relativePath), "原始照片 ${index + 1}",
                                Modifier.fillMaxSize().graphicsLayer {
                                    if (active) {
                                        scaleX = scale; scaleY = scale
                                        translationX = pan.x; translationY = pan.y
                                    }
                                },
                                contentScale = ContentScale.Fit,
                                error = {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        TextButton(onClick = { retry++ }) { Text("原图不可用 · 重试") }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
