package com.qingyou.swpu.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyou.swpu.BuildConfig
import com.qingyou.swpu.ui.glass.GlassDialog

/** The release workflow publishes the same offline notes and checks their version. */
@Composable
fun WhatsNewDialog(visible: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val entries = remember(context) {
        context.assets.open("whats_new.md").bufferedReader().useLines { lines ->
            lines.filter { it.startsWith("- ") }.map { line ->
                val text = line.removePrefix("- ")
                buildAnnotatedString {
                    val end = text.indexOf("**", 2)
                    if (text.startsWith("**") && end >= 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            append(text.substring(2, end))
                        }
                        append(text.substring(end + 2))
                    } else {
                        append(text)
                    }
                }
            }.toList()
        }
    }
    GlassDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = "轻柚 v${BuildConfig.VERSION_NAME} 更新一览",
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                entries.forEach { entry ->
                    Text(
                        text = entry,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                    )
                }
            }
        },
        confirmText = "知道了",
        onConfirm = onDismiss,
    )
}
