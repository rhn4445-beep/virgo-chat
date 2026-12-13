package com.virgo.chat.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

private data class DrawStroke(
    val points: List<Offset>,
    val color: Color,
    val canvasSize: IntSize
)

private data class TextOverlay(
    val text: String,
    val color: Color,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
)

@Composable
fun PhotoEditorDialog(
    imageUri: Uri,
    onDismiss: () -> Unit,
    onSend: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rotationDeg by remember { mutableIntStateOf(0) }
    var cropMode by remember { mutableIntStateOf(0) } // 0=Original, 1=1:1, 2=4:5
    var drawEnabled by remember { mutableStateOf(false) }
    var selectedColor by remember { mutableStateOf(VirgoGold) }
    val strokes = remember { mutableStateListOf<DrawStroke>() }
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var overlayText by remember { mutableStateOf<TextOverlay?>(null) }
    var showTextDialog by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    val palette = remember {
        listOf(VirgoGold, Color.White, Color(0xFFEF4444), Color(0xFF3B82F6), Color(0xFF22C55E), Color.Black)
    }

    LaunchedEffect(imageUri) {
        baseBitmap = withContext(Dispatchers.IO) {
            runCatching {
                val exifRot = context.contentResolver.openInputStream(imageUri)?.use { exifIn ->
                    val exif = android.media.ExifInterface(exifIn)
                    when (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
                        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f
                context.contentResolver.openInputStream(imageUri)?.use { input ->
                    val raw = BitmapFactory.decodeStream(input) ?: return@use null
                    val oriented = if (exifRot != 0f) {
                        val m = Matrix().apply { postRotate(exifRot) }
                        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                    } else raw
                    val maxDim = 1600
                    if (oriented.width > maxDim || oriented.height > maxDim) {
                        val scale = min(maxDim.toFloat() / oriented.width, maxDim.toFloat() / oriented.height)
                        Bitmap.createScaledBitmap(oriented, (oriented.width * scale).roundToInt(), (oriented.height * scale).roundToInt(), true)
                    } else oriented
                }
            }.getOrNull()
        }
    }

    val processedBitmap = remember(baseBitmap, rotationDeg, cropMode) {
        val src = baseBitmap ?: return@remember null
        val rotated = if (rotationDeg % 360 != 0) {
            val m = Matrix().apply { postRotate(rotationDeg.toFloat()) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        } else src
        when (cropMode) {
            1 -> {
                val side = min(rotated.width, rotated.height)
                Bitmap.createBitmap(rotated, (rotated.width - side) / 2, (rotated.height - side) / 2, side, side)
            }
            2 -> {
                val targetRatio = 4f / 5f
                val w = rotated.width
                val h = rotated.height
                if (w.toFloat() / h > targetRatio) {
                    val newW = (h * targetRatio).roundToInt().coerceAtMost(w)
                    Bitmap.createBitmap(rotated, (w - newW) / 2, 0, newW, h)
                } else {
                    val newH = (w / targetRatio).roundToInt().coerceAtMost(h)
                    Bitmap.createBitmap(rotated, 0, (h - newH) / 2, w, newH)
                }
            }
            else -> rotated
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .systemBarsPadding()
        ) {
            // Top Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = { cropMode = (cropMode + 1) % 3 },
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(if (cropMode != 0) VirgoGold else Color.Black.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.Crop, contentDescription = "Crop", tint = if (cropMode != 0) Color.Black else Color.White)
                    }
                    IconButton(
                        onClick = { rotationDeg = (rotationDeg + 90) % 360 },
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.RotateRight, contentDescription = "Rotate", tint = Color.White)
                    }
                    IconButton(
                        onClick = { drawEnabled = !drawEnabled },
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(if (drawEnabled) VirgoGold else Color.Black.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.Draw, contentDescription = "Draw", tint = if (drawEnabled) Color.Black else Color.White)
                    }
                    if (strokes.isNotEmpty()) {
                        IconButton(
                            onClick = { strokes.removeAt(strokes.lastIndex) },
                            modifier = Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", tint = Color.White)
                        }
                    }
                    IconButton(
                        onClick = { showTextDialog = true },
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(if (overlayText != null) VirgoGold else Color.Black.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.TextFields, contentDescription = "Add Text", tint = if (overlayText != null) Color.Black else Color.White)
                    }
                }
            }

            // Center Preview + Drawing + Text Overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(vertical = 72.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = processedBitmap
                if (bmp == null) {
                    CircularProgressIndicator(color = VirgoGold)
                } else {
                    Box(
                        modifier = Modifier
                            .wrapContentSize()
                            .onSizeChanged { canvasSize = it }
                            .then(
                                if (drawEnabled) {
                                    Modifier.pointerInput(selectedColor, canvasSize) {
                                        detectDragGestures(
                                            onDragStart = { start -> activePoints = listOf(start) },
                                            onDragEnd = {
                                                if (activePoints.size > 1) {
                                                    strokes.add(DrawStroke(activePoints, selectedColor, canvasSize))
                                                }
                                                activePoints = emptyList()
                                            },
                                            onDragCancel = { activePoints = emptyList() }
                                        ) { change, _ ->
                                            change.consume()
                                            activePoints = activePoints + change.position
                                        }
                                    }
                                } else Modifier
                            )
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Photo preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
                        )
                        Canvas(modifier = Modifier.matchParentSize()) {
                            val strokeWidth = 10f
                            fun drawPts(pts: List<Offset>, c: Color) {
                                if (pts.size < 2) return
                                val path = Path().apply {
                                    moveTo(pts.first().x, pts.first().y)
                                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                                }
                                drawPath(path, color = c, style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                            strokes.forEach { drawPts(it.points, it.color) }
                            if (activePoints.size > 1) drawPts(activePoints, selectedColor)
                        }
                        overlayText?.let { ov ->
                            Text(
                                text = ov.text,
                                color = ov.color,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .offset { IntOffset(ov.offsetX.roundToInt(), ov.offsetY.roundToInt()) }
                                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .pointerInput(Unit) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            overlayText = overlayText?.let {
                                                it.copy(offsetX = it.offsetX + dragAmount.x, offsetY = it.offsetY + dragAmount.y)
                                            }
                                        }
                                    }
                            )
                        }
                    }
                }
            }

            // Bottom Palette + Send Button
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (drawEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        palette.forEach { c ->
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 6.dp)
                                    .size(if (selectedColor == c) 30.dp else 24.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(2.dp, if (selectedColor == c) Color.White else Color.Gray, CircleShape)
                                    .clickable { selectedColor = c }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when (cropMode) { 1 -> "Crop: 1:1"; 2 -> "Crop: 4:5"; else -> "Original" },
                        color = VirgoGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    FloatingActionButton(
                        onClick = {
                            val bmp = processedBitmap ?: return@FloatingActionButton
                            if (isSaving) return@FloatingActionButton
                            isSaving = true
                            scope.launch {
                                val outUri = withContext(Dispatchers.IO) {
                                    val mutable = bmp.copy(Bitmap.Config.ARGB_8888, true)
                                    val c = Canvas(mutable)
                                    if (canvasSize.width > 0 && canvasSize.height > 0) {
                                        val scaleX = mutable.width.toFloat() / canvasSize.width
                                        val scaleY = mutable.height.toFloat() / canvasSize.height
                                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                            style = Paint.Style.STROKE
                                            strokeCap = Paint.Cap.ROUND
                                            strokeJoin = Paint.Join.ROUND
                                            strokeWidth = 10f * scaleX
                                        }
                                        strokes.forEach { s ->
                                            if (s.points.size > 1) {
                                                paint.color = s.color.toArgb()
                                                val p = android.graphics.Path()
                                                p.moveTo(s.points.first().x * scaleX, s.points.first().y * scaleY)
                                                for (i in 1 until s.points.size) {
                                                    p.lineTo(s.points[i].x * scaleX, s.points[i].y * scaleY)
                                                }
                                                c.drawPath(p, paint)
                                            }
                                        }
                                        overlayText?.let { ov ->
                                            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                                color = ov.color.toArgb()
                                                textSize = 22f * context.resources.displayMetrics.density * scaleX
                                                isFakeBoldText = true
                                                textAlign = Paint.Align.CENTER
                                                setShadowLayer(6f, 0f, 2f, android.graphics.Color.BLACK)
                                            }
                                            val tx = mutable.width / 2f + ov.offsetX * scaleX
                                            val ty = mutable.height / 2f + ov.offsetY * scaleY
                                            c.drawText(ov.text, tx, ty, textPaint)
                                        }
                                    }
                                    val outFile = File(context.cacheDir, "edited_${System.currentTimeMillis()}.jpg")
                                    FileOutputStream(outFile).use { fos ->
                                        mutable.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                                    }
                                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                                }
                                isSaving = false
                                onSend(outUri)
                            }
                        },
                        containerColor = VirgoGold,
                        contentColor = Color.Black
                    ) {
                        if (isSaving) CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        else Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Photo")
                    }
                }
            }
        }
    }

    if (showTextDialog) {
        var textInput by remember { mutableStateOf(overlayText?.text ?: "") }
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { showTextDialog = false },
            title = { Text("Add Text to Photo", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    placeholder = { Text("Type caption or sticker text...", color = VirgoMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VirgoGold,
                        unfocusedBorderColor = VirgoBorder,
                        focusedTextColor = VirgoText,
                        unfocusedTextColor = VirgoText
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        overlayText = if (textInput.isBlank()) null else TextOverlay(textInput.trim(), selectedColor)
                        showTextDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = Color.Black)
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = {
                    overlayText = null
                    showTextDialog = false
                }) { Text("Clear", color = VirgoMuted) }
            }
        )
    }
}
