package com.bitacora.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bitacora.app.AppVm
import com.bitacora.app.MediaRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Avatar(bmp: ImageBitmap?, label: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(Panel2),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                label.trim().take(1).uppercase(),
                color = Txt,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun TextInputDialog(
    title: String,
    initial: String = "",
    hint: String = "",
    confirm: String = "Aceptar",
    onDismiss: () -> Unit,
    onOk: (String) -> Unit
) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Txt,
        textContentColor = TxtDim,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = v,
                onValueChange = { v = it },
                singleLine = true,
                placeholder = { Text(hint) }
            )
        },
        confirmButton = {
            TextButton(onClick = { if (v.isNotBlank()) onOk(v.trim()) }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onDismiss: () -> Unit,
    onOk: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Txt,
        textContentColor = TxtDim,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onOk) { Text(confirm, color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
fun BusyDialog(msg: String) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(shape = RoundedCornerShape(16.dp), color = Panel) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = Accent, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(16.dp))
                Text(msg, color = Txt, fontSize = 14.sp)
            }
        }
    }
}

/** Foto o cuadro de video, cargado en segundo plano. */
@Composable
fun MediaThumb(
    vm: AppVm,
    chatId: String,
    ref: MediaRef,
    video: Boolean,
    size: Int,
    modifier: Modifier,
    scale: ContentScale = ContentScale.Crop
) {
    val bmp by produceState<ImageBitmap?>(initialValue = null, ref, size) {
        value = withContext(Dispatchers.IO) { vm.thumb(chatId, ref, video, size) }
    }
    val b = bmp
    if (b != null) {
        Image(bitmap = b, contentDescription = null, modifier = modifier, contentScale = scale)
    } else {
        Box(modifier.background(Panel2))
    }
}

/** Archivo multimedia que no está: una caja con una X, para no romper la estética del chat. */
@Composable
fun MissingBox(modifier: Modifier) {
    Box(
        modifier
            .background(Color(0x38000000), RoundedCornerShape(8.dp))
            .drawBehind {
                val stroke = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f))
                drawRoundRect(color = TxtDim2, cornerRadius = CornerRadius(16f, 16f), style = stroke)
                val cx = size.width / 2
                val cy = size.height / 2
                val r = minOf(22f, size.height / 3)
                drawLine(TxtDim2, Offset(cx - r, cy - r), Offset(cx + r, cy + r), strokeWidth = 4f)
                drawLine(TxtDim2, Offset(cx - r, cy + r), Offset(cx + r, cy - r), strokeWidth = 4f)
            }
    )
}

fun timeAgo(ts: Long): String {
    if (ts <= 0L) return ""
    val min = (System.currentTimeMillis() - ts) / 60000L
    if (min < 1) return "ahora mismo"
    if (min < 60) return "hace $min min"
    val hr = min / 60
    if (hr < 24) return "hace $hr h"
    return "hace ${hr / 24} d"
}

@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = TxtDim2, fontSize = 14.sp, lineHeight = 21.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
