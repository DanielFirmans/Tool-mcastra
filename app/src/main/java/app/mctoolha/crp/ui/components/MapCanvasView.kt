package app.mctoolha.crp.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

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

    Box(
        modifier = modifier
            .fillMaxSize()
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
            .pointerInput(ui.centerX, ui.centerZ, ui.blocksPerPixel, ui.structureMarkers, pins) {
                detectTapGestures { offset ->
                    val bx = (ui.centerX + (offset.x - canvasW / 2f) * ui.blocksPerPixel).roundToInt()
                    val bz = (ui.centerZ + (offset.y - canvasH / 2f) * ui.blocksPerPixel).roundToInt()

                    // Hit-test nearby pins first
                    val hitPin = pins.firstOrNull { pin ->
                        val sx = canvasW / 2f + (pin.x - ui.centerX) / ui.blocksPerPixel
                        val sy = canvasH / 2f + (pin.z - ui.centerZ) / ui.blocksPerPixel
                        hypot(sx - offset.x, sy - offset.y) < 38f
                    }
                    if (hitPin != null) {
                        onTapWorld(hitPin.x, hitPin.z, hitPin.name, hitPin.category)
                        return@detectTapGestures
                    }

                    // Hit-test nearby structure markers
                    val hitStruct = ui.structureMarkers.firstOrNull { m ->
                        val sx = canvasW / 2f + (m.x - ui.centerX) / ui.blocksPerPixel
                        val sy = canvasH / 2f + (m.z - ui.centerZ) / ui.blocksPerPixel
                        hypot(sx - offset.x, sy - offset.y) < 36f
                    }
                    if (hitStruct != null) {
                        onTapWorld(hitStruct.x, hitStruct.z, hitStruct.name, hitStruct.key)
                    } else {
                        onTapWorld(bx, bz, null, "point")
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Draw real cubiomes rendered bitmap aligned to world coordinates
            val bmp = ui.mapBitmap
            if (bmp != null) {
                val left = size.width / 2f + (ui.mapOriginX - ui.centerX) / ui.blocksPerPixel
                val top = size.height / 2f + (ui.mapOriginZ - ui.centerZ) / ui.blocksPerPixel
                val drawW = (ui.mapBitmapWidth * ui.mapRenderedBpp) / ui.blocksPerPixel
                val drawH = (ui.mapBitmapHeight * ui.mapRenderedBpp) / ui.blocksPerPixel
                drawImage(
                    image = bmp,
                    dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                    dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1)),
                    filterQuality = FilterQuality.None
                )
            } else {
                drawRect(Color(0xFF1A241E))
            }

            // World Spawn marker (Overworld)
            if (ui.dimension == McDimension.OVERWORLD) {
                val sx = size.width / 2f + (ui.worldSpawnX - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (ui.worldSpawnZ - ui.centerZ) / ui.blocksPerPixel
                if (sx in -40f..(size.width + 40f) && sy in -40f..(size.height + 40f)) {
                    drawCircle(Color.Black.copy(alpha = 0.55f), radius = 14f, center = Offset(sx, sy))
                    drawCircle(Color(0xFF34D399), radius = 10f, center = Offset(sx, sy))
                    drawCircle(Color.White, radius = 10f, center = Offset(sx, sy), style = Stroke(2.5f))
                }
            }

            // Structure markers (crisp 32x32 pixel sprites or dots when zoomed out)
            val useDots = ui.blocksPerPixel > 16f
            ui.structureMarkers.forEach { m ->
                val sx = size.width / 2f + (m.x - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (m.z - ui.centerZ) / ui.blocksPerPixel
                if (sx in -48f..(size.width + 48f) && sy in -48f..(size.height + 48f)) {
                    if (useDots) {
                        drawCircle(Color.Black.copy(alpha = 0.7f), radius = 7f, center = Offset(sx, sy))
                        drawCircle(primaryColor, radius = 5f, center = Offset(sx, sy))
                    } else {
                        val iconSize = 44
                        drawCircle(Color.Black.copy(alpha = 0.55f), radius = iconSize * 0.58f, center = Offset(sx, sy))
                        drawImage(
                            image = PixelSprites.get(m.key),
                            dstOffset = IntOffset((sx - iconSize / 2f).roundToInt(), (sy - iconSize / 2f).roundToInt()),
                            dstSize = IntSize(iconSize, iconSize),
                            filterQuality = FilterQuality.None
                        )
                    }
                }
            }

            // Offline Saved Pins
            pins.forEach { pin ->
                val sx = size.width / 2f + (pin.x - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (pin.z - ui.centerZ) / ui.blocksPerPixel
                if (sx in -48f..(size.width + 48f) && sy in -48f..(size.height + 48f)) {
                    drawCircle(Color(0xFFEF4444), radius = 13f, center = Offset(sx, sy))
                    drawCircle(Color.White, radius = 13f, center = Offset(sx, sy), style = Stroke(3f))
                }
            }

            // Selected Point cyan highlight box
            ui.selectedPoint?.let { sel ->
                val sx = size.width / 2f + (sel.x - ui.centerX) / ui.blocksPerPixel
                val sy = size.height / 2f + (sel.z - ui.centerZ) / ui.blocksPerPixel
                drawRect(
                    color = Color(0xFF38BDF8).copy(alpha = 0.35f),
                    topLeft = Offset(sx - 14f, sy - 14f),
                    size = Size(28f, 28f)
                )
                drawRect(
                    color = Color(0xFF7DD3FC),
                    topLeft = Offset(sx - 14f, sy - 14f),
                    size = Size(28f, 28f),
                    style = Stroke(3.5f)
                )
            }
        }
    }
}

/**
 * Interactive 3D voxel terrain & Fly Mode view driven by cubiomes heightmap + biome colors,
 * supporting Y-level underground cutaway slicing, drag-to-look, virtual joystick, and altitude buttons.
 */
@Composable
fun Interactive3DFlyView(
    ui: MapUiState,
    onDragCamera: (Float, Float) -> Unit,
    onMoveJoystick: (Float, Float) -> Unit,
    onAltitudeStep: (Int) -> Unit,
    onSpeedStep: (Int) -> Unit,
    onExitFly: () -> Unit,
    onTapBlock: (Int, Int, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var joyOffset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragCamera(dragAmount.x * 0.35f, dragAmount.y * 0.25f)
                }
            }
            .pointerInput(ui.centerX, ui.centerZ, ui.yLevel) {
                detectTapGestures {
                    val blockName = if (ui.yLevel < 55) "Stone" else "Grass Block"
                    onTapBlock(ui.centerX.roundToInt(), ui.centerZ.roundToInt(), blockName)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Sky & atmospheric distance fog
            val skyTop = when (ui.dimension) {
                McDimension.NETHER -> Color(0xFF2B0E0E)
                McDimension.THE_END -> Color(0xFF0E0B16)
                McDimension.OVERWORLD -> Color(0xFF7FA3C2)
            }
            val skyFog = when (ui.dimension) {
                McDimension.NETHER -> Color(0xFF5A1D1B)
                McDimension.THE_END -> Color(0xFF1F182E)
                McDimension.OVERWORLD -> Color(0xFFB7C9D4)
            }
            drawRect(brush = Brush.verticalGradient(listOf(skyTop, skyFog)))

            val terrain = ui.terrain3D ?: return@Canvas
            val n = terrain.gridSize
            val half = n / 2f
            val yawRad = Math.toRadians(ui.cameraYawDeg.toDouble())
            val cosY = cos(yawRad).toFloat()
            val sinY = sin(yawRad).toFloat()
            val pitchFactor = (ui.cameraPitchDeg / 90f).coerceIn(0.25f, 0.9f)
            val cellScreen = (size.width / (n * 0.72f)).coerceIn(8f, 32f)
            val cx = size.width / 2f
            val cy = size.height * 0.54f

            // Painter's algorithm back-to-front voxel column rendering
            data class Col(val gx: Int, val gz: Int, val depth: Float, val sx: Float, val sy: Float, val h: Int, val col: Int)
            val cols = ArrayList<Col>(n * n)
            for (gz in 0 until n) {
                for (gx in 0 until n) {
                    val rx = gx - half
                    val rz = gz - half
                    val rotX = rx * cosY - rz * sinY
                    val rotZ = rx * sinY + rz * cosY
                    val idx = gz * n + gx
                    val rawY = terrain.packedHeightAndColor[idx * 2]
                    val colArgb = terrain.packedHeightAndColor[idx * 2 + 1]
                    val clippedY = rawY.coerceAtMost(ui.yLevel)
                    val persp = 1f / (1f + (rotZ + half) * 0.025f)
                    val sx = cx + rotX * cellScreen * persp
                    val sy = cy + rotZ * cellScreen * pitchFactor * persp - (clippedY - 64) * 1.6f * persp
                    cols.add(Col(gx, gz, rotZ, sx, sy, clippedY, colArgb))
                }
            }
            cols.sortBy { it.depth }

            for (c in cols) {
                if (c.h <= -63 && ui.dimension == McDimension.THE_END) continue
                val fogT = ((c.depth + half) / (n * 1.15f)).coerceIn(0f, 0.72f)
                val baseColor = if (c.h < 56 && ui.dimension == McDimension.OVERWORLD && ui.yLevel < 58) {
                    Color(0xFF7D8287) // Stone underground cutaway
                } else {
                    Color(c.col)
                }
                val topColor = lerpColor(baseColor, skyFog, fogT)
                val sideColor = lerpColor(darken(baseColor, 0.68f), skyFog, fogT)
                val w = cellScreen * (1f / (1f + (c.depth + half) * 0.025f)) * 1.18f
                val h = (w * 0.65f).coerceAtLeast(6f)
                val colDepth = (w * 0.9f).coerceAtLeast(8f)

                // Front/side cliff face
                drawRect(
                    color = sideColor,
                    topLeft = Offset(c.sx - w / 2f, c.sy),
                    size = Size(w, colDepth)
                )
                // Top voxel diamond/square face
                val path = Path().apply {
                    moveTo(c.sx, c.sy - h * 0.5f)
                    lineTo(c.sx + w * 0.55f, c.sy)
                    lineTo(c.sx, c.sy + h * 0.5f)
                    lineTo(c.sx - w * 0.55f, c.sy)
                    close()
                }
                drawPath(path, color = topColor)
            }
        }

        // Virtual Joystick (Bottom-Left)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = 76.dp)
                .size(104.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f))
                .border(2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), CircleShape)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { joyOffset = Offset.Zero },
                        onDragCancel = { joyOffset = Offset.Zero }
                    ) { change, dragAmount ->
                        change.consume()
                        val next = joyOffset + dragAmount
                        val maxR = 36f
                        val len = hypot(next.x, next.y)
                        joyOffset = if (len > maxR) Offset(next.x / len * maxR, next.y / len * maxR) else next
                        onMoveJoystick(-joyOffset.y / maxR, joyOffset.x / maxR)
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(joyOffset.x.roundToInt(), joyOffset.y.roundToInt()) }
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }

        // Altitude Up / Down Buttons (Bottom-Right)
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 72.dp, bottom = 76.dp)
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

        // Bottom Fly Bar: Exit + Speed Control
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = 14.dp)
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
                        text = "${ui.flySpeed} blok/s",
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

private fun darken(c: Color, factor: Float): Color =
    Color(c.red * factor, c.green * factor, c.blue * factor, c.alpha)

private fun lerpColor(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f
)
