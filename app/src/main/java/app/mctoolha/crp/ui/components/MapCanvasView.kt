package app.mctoolha.crp.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mctoolha.crp.data.PinEntity
import app.mctoolha.crp.model.McDimension
import app.mctoolha.crp.ui.icons.PixelSprites
import app.mctoolha.crp.viewmodel.MapUiState
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun Interactive2DMapCanvas(
    ui: MapUiState,
    pins: List<PinEntity>,
    onSizeChanged: (Int, Int) -> Unit,
    onPan: (Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onTapWorld: (Int, Int, String?, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    var canvasW by remember { mutableStateOf(1) }
    var canvasH by remember { mutableStateOf(1) }

    val labelStrokePaint = remember {
        Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeJoin = Paint.Join.ROUND
            color = android.graphics.Color.argb(220, 12, 16, 20)
            textSize = 31f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val labelFillPaint = remember {
        Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.WHITE
            textSize = 31f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    val hideSmallStructures = ui.blocksPerPixel > 6.5f
    val hideUndergroundSurface = ui.dimension == McDimension.OVERWORLD && ui.yLevel >= 52
    fun isMarkerVisible(m: app.mctoolha.crp.model.MapStructureMarker): Boolean {
        val isUnderground = (m.key == "trial" || m.key == "geode" || m.key == "mineshaft")
        val isDense = isUnderground || m.key == "ruin"
        if (hideSmallStructures && isDense) return false
        if (hideUndergroundSurface && isUnderground) {
            val sel = ui.selectedPoint
            val focused = sel != null && sel.x == m.x && sel.z == m.z
            if (!focused) return false
        }
        return true
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged {
                canvasW = it.width.coerceAtLeast(1)
                canvasH = it.height.coerceAtLeast(1)
                onSizeChanged(canvasW, canvasH)
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (pan != Offset.Zero) onPan(pan.x, pan.y)
                    if (zoom != 1f) onZoom(zoom)
                }
            }
            .pointerInput(ui.centerX, ui.centerZ, ui.blocksPerPixel, ui.structureMarkers, ui.lootMarkers, ui.lootContainers, ui.showLootOverlay, pins, ui.yLevel, ui.dimension, ui.selectedPoint) {
                detectTapGestures { offset ->
                    val bx = (ui.centerX + (offset.x - canvasW / 2f) * ui.blocksPerPixel).roundToInt()
                    val bz = (ui.centerZ + (offset.y - canvasH / 2f) * ui.blocksPerPixel).roundToInt()

                    val hitPin = pins.firstOrNull { pin ->
                        val sx = canvasW / 2f + (pin.x - ui.centerX) / ui.blocksPerPixel
                        val sy = canvasH / 2f + (pin.z - ui.centerZ) / ui.blocksPerPixel
                        hypot(sx - offset.x, sy - offset.y) < 42f
                    }
                    if (hitPin != null) {
                        onTapWorld(hitPin.x, hitPin.z, hitPin.name, hitPin.category)
                        return@detectTapGestures
                    }

                    val hitStruct = ui.structureMarkers.firstOrNull { m ->
                        if (!isMarkerVisible(m)) return@firstOrNull false
                        val sx = canvasW / 2f + (m.x - ui.centerX) / ui.blocksPerPixel
                        val sy = canvasH / 2f + (m.z - ui.centerZ) / ui.blocksPerPixel
                        hypot(sx - offset.x, sy - offset.y) < 40f
                    }
                    if (hitStruct != null) {
                        onTapWorld(hitStruct.x, hitStruct.z, hitStruct.name, hitStruct.key)
                        return@detectTapGestures
                    }

                    if (ui.showLootOverlay && !hideSmallStructures) {
                        val enabledKeys = ui.lootContainers.filter { it.enabled }.map { it.key }.toSet()
                        val hitLoot = ui.lootMarkers.firstOrNull { lm ->
                            if (lm.key !in enabledKeys) return@firstOrNull false
                            val sx = canvasW / 2f + (lm.x - ui.centerX) / ui.blocksPerPixel
                            val sy = canvasH / 2f + (lm.z - ui.centerZ) / ui.blocksPerPixel
                            hypot(sx - offset.x, sy - offset.y) < 30f
                        }
                        if (hitLoot != null) {
                            val label = ui.lootContainers.firstOrNull { it.key == hitLoot.key }?.name ?: hitLoot.key
                            onTapWorld(hitLoot.x, hitLoot.z, "$label (×${hitLoot.count})", hitLoot.key)
                            return@detectTapGestures
                        }
                    }

                    onTapWorld(bx, bz, null, "point")
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().clipToBounds()) {
            val bgColor = when (ui.dimension) {
                McDimension.NETHER -> Color(0xFF3B1A19)
                McDimension.THE_END -> Color(0xFF1A1626)
                McDimension.OVERWORLD -> Color(0xFF2B4C78) // Soft deep ocean fallback (never pure black flash)
            }
            drawRect(bgColor)

            // Draw every cached 128x128 tile aligned to exact world coordinates
            val tilePx = 128
            for (tile in ui.visibleTiles) {
                val tileWorld = tilePx * tile.key.bpp
                val worldLeft = tile.key.tx * tileWorld
                val worldTop = tile.key.tz * tileWorld
                val sx = size.width / 2f + (worldLeft - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (worldTop - ui.centerZ) / ui.blocksPerPixel
                val sw = tileWorld / ui.blocksPerPixel
                drawImage(
                    image = tile.bitmap,
                    dstOffset = IntOffset(sx.roundToInt(), sy.roundToInt()),
                    dstSize = IntSize(sw.roundToInt().coerceAtLeast(1) + 1, sw.roundToInt().coerceAtLeast(1) + 1),
                    filterQuality = FilterQuality.None
                )
            }

            // World Spawn marker (Overworld)
            if (ui.dimension == McDimension.OVERWORLD) {
                val sx = size.width / 2f + (ui.worldSpawnX - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (ui.worldSpawnZ - ui.centerZ) / ui.blocksPerPixel
                if (sx in -40f..(size.width + 40f) && sy in -40f..(size.height + 40f)) {
                    drawCircle(Color.Black.copy(alpha = 0.6f), radius = 15f, center = Offset(sx, sy))
                    drawCircle(Color(0xFF34D399), radius = 10f, center = Offset(sx, sy))
                    drawCircle(Color.White, radius = 10f, center = Offset(sx, sy), style = Stroke(3f))
                }
            }

            // Collision boxes reserved for markers & pins so biome labels never overlap icons
            val useDots = ui.blocksPerPixel > 12f
            val nc = drawContext.canvas.nativeCanvas
            val placedRects = mutableListOf<android.graphics.RectF>()
            val visibleMarkers = ui.structureMarkers.filter { isMarkerVisible(it) }
            val markerRadius = if (useDots) 12f else 32f
            for (m in visibleMarkers) {
                val sx = size.width / 2f + (m.x - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (m.z - ui.centerZ) / ui.blocksPerPixel
                if (sx in -48f..(size.width + 48f) && sy in -48f..(size.height + 48f)) {
                    placedRects.add(android.graphics.RectF(sx - markerRadius, sy - markerRadius, sx + markerRadius, sy + markerRadius))
                }
            }
            for (pin in pins) {
                val sx = size.width / 2f + (pin.x - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (pin.z - ui.centerZ) / ui.blocksPerPixel
                if (sx in -48f..(size.width + 48f) && sy in -48f..(size.height + 48f)) {
                    placedRects.add(android.graphics.RectF(sx - 20f, sy - 20f, sx + 20f, sy + 20f))
                }
            }
            if (ui.showLootOverlay && !hideSmallStructures) {
                val enabledKeys = ui.lootContainers.filter { it.enabled }.map { it.key }.toSet()
                for (lm in ui.lootMarkers) {
                    if (lm.key !in enabledKeys) continue
                    val sx = size.width / 2f + (lm.x - ui.centerX) / ui.blocksPerPixel
                    val sy = size.height / 2f + (lm.z - ui.centerZ) / ui.blocksPerPixel
                    if (sx in -32f..(size.width + 32f) && sy in -32f..(size.height + 32f)) {
                        placedRects.add(android.graphics.RectF(sx - 18f, sy - 18f, sx + 18f, sy + 18f))
                    }
                }
            }

            // Crisp Biome Labels with dark outline + bounding-box collision check (zero overlap)
            val padX = 18f
            val padY = 10f
            for (lbl in ui.biomeLabels) {
                val sx = size.width / 2f + (lbl.worldX - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (lbl.worldZ - ui.centerZ) / ui.blocksPerPixel
                val halfTextW = labelFillPaint.measureText(lbl.name) * 0.5f
                if (sx - halfTextW < 16f || sx + halfTextW > size.width - 70f || sy < 44f || sy > size.height - 64f) continue
                val rect = android.graphics.RectF(
                    sx - halfTextW - padX,
                    sy - 26f - padY,
                    sx + halfTextW + padX,
                    sy + 8f + padY
                )
                val overlaps = placedRects.any { android.graphics.RectF.intersects(it, rect) }
                if (!overlaps) {
                    placedRects.add(rect)
                    nc.drawText(lbl.name, sx, sy, labelStrokePaint)
                    nc.drawText(lbl.name, sx, sy, labelFillPaint)
                }
            }

            // Structure markers with zoom & surface-Y culling
            for (m in visibleMarkers) {
                val sx = size.width / 2f + (m.x - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (m.z - ui.centerZ) / ui.blocksPerPixel
                if (sx in -48f..(size.width + 48f) && sy in -48f..(size.height + 48f)) {
                    if (useDots) {
                        drawCircle(Color.Black.copy(alpha = 0.75f), radius = 8f, center = Offset(sx, sy))
                        drawCircle(primaryColor, radius = 5.5f, center = Offset(sx, sy))
                    } else {
                        val iconSize = 54
                        drawCircle(Color.White, radius = iconSize * 0.56f, center = Offset(sx, sy))
                        drawCircle(Color(0xFF161A1E), radius = iconSize * 0.51f, center = Offset(sx, sy))
                        drawImage(
                            image = PixelSprites.get(m.key),
                            dstOffset = IntOffset((sx - iconSize * 0.42f).roundToInt(), (sy - iconSize * 0.42f).roundToInt()),
                            dstSize = IntSize((iconSize * 0.84f).roundToInt(), (iconSize * 0.84f).roundToInt()),
                            filterQuality = FilterQuality.None
                        )
                    }
                }
            }

            // Offline Loot Container Markers (deterministic seeded positions from cubiomes structures)
            if (ui.showLootOverlay && !hideSmallStructures) {
                val enabledKeys = ui.lootContainers.filter { it.enabled }.map { it.key }.toSet()
                for (lm in ui.lootMarkers) {
                    if (lm.key !in enabledKeys) continue
                    val sx = size.width / 2f + (lm.x - ui.centerX) / ui.blocksPerPixel
                    val sy = size.height / 2f + (lm.z - ui.centerZ) / ui.blocksPerPixel
                    if (sx in -32f..(size.width + 32f) && sy in -32f..(size.height + 32f)) {
                        val sz = 28
                        drawCircle(Color(0xFFF59E0B), radius = sz * 0.54f, center = Offset(sx, sy))
                        drawCircle(Color(0xFF1F160A), radius = sz * 0.46f, center = Offset(sx, sy))
                        drawImage(
                            image = PixelSprites.get(lm.key),
                            dstOffset = IntOffset((sx - sz * 0.38f).roundToInt(), (sy - sz * 0.38f).roundToInt()),
                            dstSize = IntSize((sz * 0.76f).roundToInt(), (sz * 0.76f).roundToInt()),
                            filterQuality = FilterQuality.None
                        )
                    }
                }
            }

            // Offline Saved Pins
            for (pin in pins) {
                val sx = size.width / 2f + (pin.x - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (pin.z - ui.centerZ) / ui.blocksPerPixel
                if (sx in -48f..(size.width + 48f) && sy in -48f..(size.height + 48f)) {
                    drawCircle(Color(0xFFEF4444), radius = 14f, center = Offset(sx, sy))
                    drawCircle(Color.White, radius = 14f, center = Offset(sx, sy), style = Stroke(3.5f))
                }
            }

            // Crisp white corner-bracket reticle [ ] on selected point
            ui.selectedPoint?.let { sel ->
                val sx = size.width / 2f + (sel.x - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (sel.z - ui.centerZ) / ui.blocksPerPixel
                val r = 20f
                val arm = 8f
                val dark = Color.Black.copy(alpha = 0.7f)
                val white = Color.White
                fun corner(cx: Float, cy: Float, dx: Float, dy: Float) {
                    drawLine(dark, Offset(cx, cy), Offset(cx + dx * arm, cy), strokeWidth = 7f)
                    drawLine(dark, Offset(cx, cy), Offset(cx, cy + dy * arm), strokeWidth = 7f)
                    drawLine(white, Offset(cx, cy), Offset(cx + dx * arm, cy), strokeWidth = 3.5f)
                    drawLine(white, Offset(cx, cy), Offset(cx, cy + dy * arm), strokeWidth = 3.5f)
                }
                corner(sx - r, sy - r, 1f, 1f)
                corner(sx + r, sy - r, -1f, 1f)
                corner(sx - r, sy + r, 1f, -1f)
                corner(sx + r, sy + r, -1f, -1f)
            }
        }
    }
}

/**
 * Continuous Fly Mode overlay controls rendered on top of the OpenGL ES 3.0 voxel view.
 * Uses withFrameNanos so holding the virtual joystick down moves smoothly every single frame.
 */
@Composable
fun FlyOverlayControls(
    flySpeed: Int,
    hasSelection: Boolean,
    onMoveFrame: (Float, Float, Float) -> Unit,
    onAltitudeStep: (Int) -> Unit,
    onSpeedStep: (Int) -> Unit,
    onExitFly: () -> Unit,
    modifier: Modifier = Modifier
) {
    var joyOffset by remember { mutableStateOf(Offset.Zero) }
    val maxR = with(LocalDensity.current) { 32.dp.toPx() }

    // Continuous movement loop while joystick is displaced
    LaunchedEffect(joyOffset != Offset.Zero) {
        if (joyOffset == Offset.Zero) return@LaunchedEffect
        var lastNs = 0L
        while (joyOffset != Offset.Zero) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    val fwd = -joyOffset.y / maxR
                    val str = joyOffset.x / maxR
                    onMoveFrame(fwd, str, dt)
                }
                lastNs = ns
            }
        }
    }

    val barBottomPad = if (hasSelection) 124.dp else 46.dp
    val bottomPad = if (hasSelection) 184.dp else 108.dp

    Box(modifier = modifier.fillMaxSize()) {
        // Virtual Joystick (Bottom-Left)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = bottomPad)
                .size(108.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.62f))
                .border(2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), CircleShape)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { joyOffset = Offset.Zero },
                        onDragCancel = { joyOffset = Offset.Zero }
                    ) { change, dragAmount ->
                        change.consume()
                        val next = joyOffset + dragAmount
                        val len = hypot(next.x, next.y)
                        joyOffset = if (len > maxR) Offset(next.x / len * maxR, next.y / len * maxR) else next
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(joyOffset.x.roundToInt(), joyOffset.y.roundToInt()) }
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }

        // Altitude Up / Down Buttons (Bottom-Right)
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 74.dp, bottom = bottomPad)
        ) {
            Surface(
                onClick = { onAltitudeStep(4) },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Naik")
                }
            }
            Surface(
                onClick = { onAltitudeStep(-4) },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Turun")
                }
            }
        }

        // Exit + Speed Control Bar (sits cleanly above Selection Action Bar when a block is selected)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = barBottomPad)
        ) {
            Surface(
                onClick = onExitFly,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 6.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Exit Fly", modifier = Modifier.size(18.dp))
                    Text("Exit", style = MaterialTheme.typography.labelLarge)
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    IconButton(onClick = { onSpeedStep(-4) }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Kurangi kecepatan")
                    }
                    Text(
                        text = "$flySpeed blok/s",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    IconButton(onClick = { onSpeedStep(4) }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Add, contentDescription = "Tambah kecepatan")
                    }
                }
            }
        }
    }
}
