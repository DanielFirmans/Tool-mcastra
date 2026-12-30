package app.mctoolha.crp.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OutlinedFlag
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.mctoolha.crp.gl.Voxel3DGLView
import app.mctoolha.crp.model.McDimension
import app.mctoolha.crp.ui.components.FeatureBottomSheetHost
import app.mctoolha.crp.ui.components.FlyOverlayControls
import app.mctoolha.crp.ui.components.Interactive2DMapCanvas
import app.mctoolha.crp.ui.components.YSliderControl
import app.mctoolha.crp.viewmodel.ActiveSheet
import app.mctoolha.crp.viewmodel.MapViewModel
import kotlin.math.roundToInt

@Composable
fun MainScreen(vm: MapViewModel) {
    val ui by vm.ui.collectAsState()
    val prefs by vm.preferences.collectAsState()
    val pins by vm.currentPins.collectAsState()
    val context = LocalContext.current
    val rootView = LocalView.current

    var fpsValue by remember { mutableIntStateOf(0) }
    LaunchedEffect(prefs.showFpsCounter) {
        if (!prefs.showFpsCounter) {
            fpsValue = 0
            return@LaunchedEffect
        }
        var frames = 0
        var windowStart = 0L
        while (true) {
            withFrameNanos { ns ->
                if (windowStart == 0L) windowStart = ns
                frames++
                val elapsed = ns - windowStart
                if (elapsed >= 500_000_000L) {
                    fpsValue = ((frames * 1_000_000_000L) / elapsed).toInt().coerceIn(0, 240)
                    frames = 0
                    windowStart = ns
                }
            }
        }
    }

    // Hierarchical Back gesture: Sheet -> Fly -> Orbit 3D -> System
    BackHandler(enabled = ui.activeSheet != ActiveSheet.NONE || ui.isFlyMode || ui.is3DMode) {
        when {
            ui.activeSheet != ActiveSheet.NONE -> vm.closeSheet()
            ui.isFlyMode -> vm.setFlyMode(false)
            ui.is3DMode -> vm.exit3DTo2D()
        }
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        vm.showToast("Disalin: $text")
    }

    fun shareCurrentLocation() {
        val sel = ui.selectedPoint
        val x = sel?.x ?: ui.centerX.roundToInt()
        val y = sel?.y ?: ui.yLevel
        val z = sel?.z ?: ui.centerZ.roundToInt()
        val msg = "Astra Tool — Seed: ${ui.seedRaw} (${if (ui.isBedrock) "Bedrock" else "Java"} ${ui.versionLabel})\n" +
            "Dimensi: ${ui.dimension.label}\nKoordinat: /tp $x $y $z"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, msg)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan Seed & Koordinat"))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Dimension Chips + Share Button (guaranteed above map via zIndex + clipToBounds below)
        AnimatedVisibility(visible = !ui.isFullscreen, modifier = Modifier.zIndex(10f)) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                    ) {
                        McDimension.entries.forEach { dim ->
                            val selected = ui.dimension == dim
                            Surface(
                                onClick = { vm.setDimension(dim) },
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            ) {
                                Text(
                                    text = dim.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    IconButton(onClick = { shareCurrentLocation() }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Share, contentDescription = "Bagikan")
                    }
                }
            }
        }

        // MAIN MAP / HARDWARE OPENGL ES 3.0 VIEWPORT — clipped strictly inside bounds!
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
        ) {
            if (ui.is3DMode || ui.isFlyMode) {
                Voxel3DGLView(
                    terrain = ui.terrain3D,
                    farTerrain = ui.farTerrain3D,
                    caveVolume = ui.caveVolume,
                    markers = ui.structureMarkers,
                    lootMarkers = ui.lootMarkers,
                    showLootOverlay = ui.showLootOverlay,
                    dimension = ui.dimension,
                    worldX = ui.centerX,
                    worldZ = ui.centerZ,
                    yLevel = ui.yLevel,
                    surfaceApproxY = ui.surfaceApproxY,
                    flyCameraY = ui.flyCameraY,
                    yawDeg = ui.cameraYawDeg,
                    pitchDeg = ui.cameraPitchDeg,
                    distance = ui.cameraDistance3D,
                    isFlyMode = ui.isFlyMode,
                    shaderQuality = prefs.shaderQuality,
                    timeOfDay = prefs.timeOfDay,
                    weather = prefs.weather,
                    showClouds = prefs.showClouds,
                    selectedX = ui.selectedPoint?.x,
                    selectedY = ui.selectedPoint?.y,
                    selectedZ = ui.selectedPoint?.z,
                    selectedTitle = ui.selectedPoint?.title,
                    onSizeChanged = { w, h -> vm.updateViewportSize(w, h) },
                    onPan3D = { dx, dy -> vm.pan3D(dx, dy) },
                    onRotate3D = { dyaw, dpitch -> vm.rotateCamera3D(dyaw, dpitch) },
                    onPinchZoom3D = { factor -> vm.zoomBy(factor) },
                    onTapBlock = { bx, by, bz, name -> vm.selectBlock3D(bx, by, bz, name) }
                )
            } else {
                Interactive2DMapCanvas(
                    ui = ui,
                    pins = pins,
                    onSizeChanged = { w, h -> vm.updateViewportSize(w, h) },
                    onPan = { dx, dy -> vm.panByPixels(dx, dy) },
                    onZoom = { factor -> vm.zoomBy(factor) },
                    onTapWorld = { bx, bz, title, cat -> vm.selectWorldPoint(bx, bz, title, cat) }
                )
            }

            // Fly Mode Continuous Joystick + Altitude + Speed Bar
            if (ui.isFlyMode) {
                FlyOverlayControls(
                    flySpeed = ui.flySpeed,
                    hasSelection = ui.selectedPoint != null,
                    onMoveFrame = { fwd, str, dt -> vm.moveFlyContinuous(fwd, str, dt) },
                    onAltitudeStep = { d -> vm.adjustFlyAltitude(d.toFloat()) },
                    onSpeedStep = { d -> vm.adjustFlySpeed(d) },
                    onExitFly = { vm.setFlyMode(false) }
                )
            }

            // Top-Left floating status pills (Y Banner, Live FPS, Quick 3D Toggle, Return to 2D)
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 12.dp)
            ) {
                if (prefs.showFpsCounter) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.68f),
                        contentColor = Color(0xFF4ADE80)
                    ) {
                        Text(
                            text = "$fpsValue FPS",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Quick 3D Auto-Enter ON/OFF pill (requested so user can stay in 2D while zooming deep)
                if (!ui.isFlyMode) {
                    Surface(
                        onClick = {
                            val next = !prefs.show3dWhenZoomed
                            vm.updateDisplay(show3dWhenZoomed = next)
                            if (!next && ui.is3DMode) vm.exit3DTo2D()
                            vm.showToast(if (next) "Auto 3D saat zoom: AKTIF" else "Auto 3D saat zoom: MATI (2D bebas)")
                        },
                        shape = CircleShape,
                        color = if (prefs.show3dWhenZoomed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (prefs.show3dWhenZoomed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        shadowElevation = 6.dp
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Icon(Icons.Rounded.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (prefs.show3dWhenZoomed) "3D ON" else "3D OFF",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (ui.yLevel != ui.surfaceApproxY) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shadowElevation = 6.dp
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                        ) {
                            Text(
                                text = "You're at Y ${ui.yLevel}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelLarge
                            )
                            Surface(
                                onClick = { vm.jumpToSurface() },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Text(
                                    text = "Jump to Surface",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                if (ui.is3DMode && !ui.isFlyMode) {
                    Surface(
                        onClick = { vm.exit3DTo2D() },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shadowElevation = 6.dp
                    ) {
                        Text(
                            text = "← Peta 2D",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // Find Nearest Stepper (Previous / Next through 10 nearest)
            if (ui.findResults.size > 1 && !ui.isFlyMode && !ui.is3DMode) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (ui.yLevel != ui.surfaceApproxY) 56.dp else 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.stepFindResult(-1) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Sebelumnya")
                        }
                        Text(
                            "${ui.findResultIndex + 1}/${ui.findResults.size}",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelLarge
                        )
                        IconButton(onClick = { vm.stepFindResult(1) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "Berikutnya")
                        }
                    }
                }
            }

            // RIGHT CONTROL STACK: Y-Slider + Vertical Buttons (Compass N, Camera, +, -, Reset, Fullscreen)
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(end = 10.dp, top = 12.dp, bottom = 12.dp)
            ) {
                YSliderControl(
                    yLevel = ui.yLevel,
                    surfaceY = ui.surfaceApproxY,
                    expanded = ui.ySliderExpanded,
                    onToggleExpanded = { vm.toggleYSlider() },
                    onYChange = { vm.setYLevel(it) },
                    onJumpSurface = { vm.jumpToSurface() },
                    onJumpUnderground = { vm.jumpToUnderground() }
                )

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shadowElevation = 6.dp,
                    modifier = Modifier.border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(20.dp)
                    )
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp)
                    ) {
                        IconButton(onClick = { vm.resetNorth() }, modifier = Modifier.size(44.dp)) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.rotate(-ui.cameraYawDeg)
                            ) {
                                Canvas(modifier = Modifier.size(22.dp)) {
                                    val tri = Path().apply {
                                        moveTo(size.width / 2f, 0f)
                                        lineTo(size.width * 0.25f, size.height * 0.42f)
                                        lineTo(size.width * 0.75f, size.height * 0.42f)
                                        close()
                                    }
                                    drawPath(tri, color = Color(0xFFEF4444))
                                }
                                Text(
                                    text = "N",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { vm.saveScreenshot(context, rootView) },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = "Screenshot", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { vm.zoomBy(1.38f) }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Rounded.Add, contentDescription = "Zoom In", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { vm.zoomBy(0.72f) }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Zoom Out", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { vm.resetView() }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reset", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { vm.toggleFullscreen() }, modifier = Modifier.size(44.dp)) {
                            Icon(
                                if (ui.isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = "Fullscreen",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // BOTTOM-LEFT STACK: "3D in ... blocks" indicator + Fly Pill + Selection Action Bar + Scale Bar
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 64.dp, bottom = 10.dp)
            ) {
                // "3D in ... blocks" progress pill (2D mode when approaching 200-block threshold)
                if (!ui.is3DMode && !ui.isFlyMode && prefs.show3dWhenZoomed && ui.blocksUntil3D in 1..600) {
                    val progress = (1f - (ui.blocksUntil3D / 600f)).coerceIn(0.06f, 1f)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shadowElevation = 6.dp,
                        modifier = Modifier.width(172.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "3D in ${ui.blocksUntil3D} blocks",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progress)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    }
                }

                // Centered Fly Pill (in 2D or Orbit 3D mode)
                if (!ui.isFlyMode) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Surface(
                            onClick = { vm.setFlyMode(true) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shadowElevation = 6.dp
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                            ) {
                                Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("Fly", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                // Selection Action Bar — ALWAYS AVAILABLE in 2D, 3D, AND Fly Mode!
                ui.selectedPoint?.let { sel ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shadowElevation = 8.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sel.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "X ${sel.x} · Y ${sel.y} · Z ${sel.z}",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            IconButton(
                                onClick = { copyToClipboard("Koordinat", "${sel.x} ${sel.y} ${sel.z}") },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin Koordinat", modifier = Modifier.size(18.dp))
                            }
                            Surface(
                                onClick = { copyToClipboard("TP", "/tp ${sel.x} ${sel.y} ${sel.z}") },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest
                            ) {
                                Text(
                                    text = "/tp",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                            IconButton(
                                onClick = { vm.toggleSelectedPin() },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = if (sel.isPinned) Icons.Rounded.Flag else Icons.Rounded.OutlinedFlag,
                                    contentDescription = if (sel.isPinned) "Unpin" else "Pin",
                                    tint = if (sel.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = { vm.clearSelection() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                // Real-time Coordinate & Proportional Scale Bar (always shown in bottom-left)
                val density = LocalDensity.current.density
                val (scaleBlocks, scaleWidthDp) = if (ui.is3DMode || ui.isFlyMode) {
                    val approx = ((if (ui.isFlyMode) 16f else ui.cameraDistance3D * 0.16f)).coerceIn(2f, 32f)
                    val nice3d = listOf(2, 4, 8, 16, 32).lastOrNull { it <= approx } ?: 2
                    val barW = ((nice3d / approx) * 44f).coerceIn(24f, 68f)
                    nice3d to barW
                } else {
                    val targetBlocks = ui.blocksPerPixel * (60f * density)
                    val niceSteps = listOf(10, 20, 25, 50, 100, 200, 250, 500, 1000, 2000, 5000)
                    val chosen = niceSteps.lastOrNull { it <= targetBlocks * 1.25f } ?: niceSteps.first()
                    val px = chosen / ui.blocksPerPixel.coerceAtLeast(0.01f)
                    chosen to (px / density).coerceIn(24f, 96f)
                }
                val scaleLabel = "$scaleBlocks blocks"
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    contentColor = Color.White
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (ui.isFlyMode) {
                                "X ${ui.centerX.roundToInt()} · Fly Y ${ui.flyCameraY.roundToInt()} (Cut ${ui.yLevel}) · Z ${ui.centerZ.roundToInt()}"
                            } else {
                                "X ${ui.centerX.roundToInt()} · Y ${ui.yLevel} · Z ${ui.centerZ.roundToInt()}"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                        Box(
                            modifier = Modifier
                                .width(scaleWidthDp.dp)
                                .height(6.dp)
                                .border(1.dp, Color.White.copy(alpha = 0.85f))
                        )
                        Text(text = scaleLabel, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }

            // Toast Notification Banner
            androidx.compose.animation.AnimatedVisibility(
                visible = ui.toastMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 60.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 6.dp
                ) {
                    Text(
                        text = ui.toastMessage.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // BOTTOM CHROME: Expandable Seed Bar + 8-Item Material 3 Toolbar (hidden in fullscreen)
        AnimatedVisibility(visible = !ui.isFullscreen, modifier = Modifier.zIndex(10f)) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { vm.setActiveSheet(ActiveSheet.SEED) },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Seed ${ui.seedRaw}",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${if (ui.isBedrock) "Bedrock" else "Java"} ${ui.versionLabel} • ${if (ui.largeBiomes) "Large Biomes" else "Default"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Ubah Seed")
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        ToolbarButton("Biomes", Icons.Rounded.GridView, ui.activeSheet == ActiveSheet.BIOMES) { vm.setActiveSheet(ActiveSheet.BIOMES) }
                        ToolbarButton("Structures", Icons.Rounded.LocationCity, ui.activeSheet == ActiveSheet.STRUCTURES) { vm.setActiveSheet(ActiveSheet.STRUCTURES) }
                        ToolbarButton("Loot", Icons.Rounded.Inventory2, ui.activeSheet == ActiveSheet.LOOT) { vm.setActiveSheet(ActiveSheet.LOOT) }
                        ToolbarButton("Find", Icons.Rounded.Search, ui.activeSheet == ActiveSheet.FIND) { vm.setActiveSheet(ActiveSheet.FIND) }
                        ToolbarButton("Pins", Icons.Rounded.Flag, ui.activeSheet == ActiveSheet.PINS) { vm.setActiveSheet(ActiveSheet.PINS) }
                        ToolbarButton("Display", Icons.Rounded.Layers, ui.activeSheet == ActiveSheet.DISPLAY) { vm.setActiveSheet(ActiveSheet.DISPLAY) }
                        ToolbarButton("Go to", Icons.Rounded.MyLocation, ui.activeSheet == ActiveSheet.GOTO) { vm.setActiveSheet(ActiveSheet.GOTO) }
                        ToolbarButton("Slime Base", Icons.Rounded.Tune, ui.activeSheet == ActiveSheet.SLIME) { vm.setActiveSheet(ActiveSheet.SLIME) }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }

    FeatureBottomSheetHost(ui = ui, prefs = prefs, pins = pins, vm = vm)
}

@Composable
private fun ToolbarButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .height(44.dp)
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(2.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
