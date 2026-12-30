package app.mctoolha.crp.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mctoolha.crp.ui.theme.YMarkerFill
import app.mctoolha.crp.ui.theme.YMarkerOnYellow
import app.mctoolha.crp.ui.theme.YMarkerYellow
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MIN_Y = -64
private const val MAX_Y = 320

/**
 * Vertical Y-level slider with yellow border, Surface reference line, translucent yellow range
 * fill between Surface and current Y, yellow numeric thumb, and quick Surface/Underground buttons.
 */
@Composable
fun YSliderControl(
    yLevel: Int,
    surfaceY: Int,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onYChange: (Int) -> Unit,
    onJumpSurface: () -> Unit,
    onJumpUnderground: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showYInputDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Collapsed / Header Y badge
        Surface(
            onClick = onToggleExpanded,
            shape = RoundedCornerShape(16.dp),
            color = if (expanded) MaterialTheme.colorScheme.surfaceContainerHigh else YMarkerYellow,
            contentColor = if (expanded) YMarkerYellow else YMarkerOnYellow,
            shadowElevation = 6.dp,
            modifier = Modifier
                .width(56.dp)
                .height(48.dp)
                .border(
                    width = 1.5.dp,
                    color = YMarkerYellow,
                    shape = RoundedCornerShape(16.dp)
                )
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = if (expanded) "Y ▴" else "Y ▾",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 11.sp
                )
                Text(
                    text = yLevel.toString(),
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 15.sp
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + slideInVertically { -it / 4 },
            exit = fadeOut() + slideOutVertically { -it / 4 }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Quick-jump Surface & Underground pills to the left of the track
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        onClick = onJumpSurface,
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shadowElevation = 4.dp
                    ) {
                        Text(
                            text = "Surface",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                    Surface(
                        onClick = onJumpUnderground,
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shadowElevation = 4.dp
                    ) {
                        Text(
                            text = "Underground",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }

                // Vertical Yellow-Framed Slider Track
                val trackHeightDp = 220.dp
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .height(trackHeightDp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.5.dp, YMarkerYellow, RoundedCornerShape(18.dp))
                        .pointerInput(yLevel) {
                            detectTapGestures { offset ->
                                val frac = (1f - (offset.y / size.height)).coerceIn(0f, 1f)
                                val yFracNow = ((yLevel - MIN_Y).toFloat() / (MAX_Y - MIN_Y)).coerceIn(0f, 1f)
                                val usablePx = size.height - 44.dp.toPx()
                                val thumbCenterY = (1f - yFracNow) * usablePx + 22.dp.toPx()
                                if (kotlin.math.abs(offset.y - thumbCenterY) <= 22.dp.toPx()) {
                                    showYInputDialog = true
                                } else {
                                    onYChange((MIN_Y + frac * (MAX_Y - MIN_Y)).roundToInt())
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { change, _ ->
                                change.consume()
                                val frac = (1f - (change.position.y / size.height)).coerceIn(0f, 1f)
                                val newY = (MIN_Y + frac * (MAX_Y - MIN_Y)).roundToInt()
                                onYChange(newY)
                            }
                        }
                ) {
                    val yFrac = ((yLevel - MIN_Y).toFloat() / (MAX_Y - MIN_Y)).coerceIn(0f, 1f)
                    val surfFrac = ((surfaceY - MIN_Y).toFloat() / (MAX_Y - MIN_Y)).coerceIn(0f, 1f)

                    Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 12.dp)) {
                        val cx = size.width / 2f
                        val h = size.height
                        val yPx = (1f - yFrac) * h
                        val surfPx = (1f - surfFrac) * h

                        // Center vertical rail
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.22f),
                            topLeft = Offset(cx - 3.dp.toPx(), 0f),
                            size = Size(6.dp.toPx(), h),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )

                        // Translucent yellow fill between Surface and current Y
                        val topFill = min(yPx, surfPx)
                        val botFill = max(yPx, surfPx)
                        if (botFill - topFill > 1f) {
                            drawRect(
                                color = YMarkerFill,
                                topLeft = Offset(6.dp.toPx(), topFill),
                                size = Size(size.width - 12.dp.toPx(), botFill - topFill)
                            )
                        }

                        // Horizontal Surface reference bar
                        drawRoundRect(
                            color = Color(0xFFD0D5DB),
                            topLeft = Offset(8.dp.toPx(), surfPx - 2.dp.toPx()),
                            size = Size(size.width - 16.dp.toPx(), 4.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }

                    // Solid yellow numeric thumb
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset {
                                val usablePx = (trackHeightDp - 44.dp).roundToPx()
                                val yOff = ((1f - yFrac) * usablePx).roundToInt()
                                IntOffset(0, yOff)
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                            .width(48.dp)
                            .height(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(YMarkerYellow)
                    ) {
                        Text(
                            text = yLevel.toString(),
                            color = YMarkerOnYellow,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }

    if (showYInputDialog) {
        var draft by remember(yLevel) { mutableStateOf(yLevel.toString()) }
        AlertDialog(
            onDismissRequest = { showYInputDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("Atur Layer Y", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Tinggi Y ($MIN_Y sampai $MAX_Y)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    shape = RoundedCornerShape(16.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        draft.toIntOrNull()?.let { onYChange(it.coerceIn(MIN_Y, MAX_Y)) }
                        showYInputDialog = false
                    },
                    shape = CircleShape
                ) {
                    Text("Terapkan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showYInputDialog = false }, shape = CircleShape) {
                    Text("Batal")
                }
            }
        )
    }
}
