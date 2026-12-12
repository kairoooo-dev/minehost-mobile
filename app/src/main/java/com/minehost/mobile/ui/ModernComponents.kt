package com.minehost.mobile.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.minehost.mobile.core.model.ServerSoftware
import com.minehost.mobile.core.model.ServerStatus

/**
 * Rounded card with a soft gradient and a hairline border. Used for hero
 * surfaces where a flat Material card would look static.
 */
@Composable
fun GradientCard(
    modifier: Modifier = Modifier,
    colors: List<Color> = listOf(
        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
        MaterialTheme.colorScheme.secondary.copy(alpha = 0.07f),
        MaterialTheme.colorScheme.surface,
    ),
    shape: RoundedCornerShape = RoundedCornerShape(28.dp),
    borderColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.linearGradient(colors))
            .border(1.dp, borderColor, shape),
    ) {
        Column(modifier = Modifier.padding(18.dp), content = content)
    }
}

/** Small pulsing dot for live states. */
@Composable
fun PulseDot(color: Color, modifier: Modifier = Modifier, size: Int = 8) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse-alpha",
    )
    Box(
        modifier = modifier
            .size(size.dp)
            .alpha(alpha)
            .background(color, CircleShape),
    )
}

@Composable
fun ModernStatusPill(status: ServerStatus, modifier: Modifier = Modifier) {
    val color = statusColor(status)
    val live = status == ServerStatus.RUNNING || status == ServerStatus.STARTING ||
        status == ServerStatus.INSTALLING || status == ServerStatus.STOPPING
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.13f),
        contentColor = color,
        shape = RoundedCornerShape(50),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (live) {
                PulseDot(color = color, size = 7)
            } else {
                Box(modifier = Modifier.size(6.dp).background(color, CircleShape))
            }
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Squared software mark with a per-software gradient. */
@Composable
fun SoftwareMark(
    software: ServerSoftware,
    modifier: Modifier = Modifier,
    size: Int = 46,
    corner: Int = 15,
) {
    val accent = softwareAccent(software)
    val shape = RoundedCornerShape(corner.dp)
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.08f)),
                ),
            )
            .border(1.dp, accent.copy(alpha = 0.35f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = software.displayName.take(1).uppercase(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = accent,
        )
    }
}

@Composable
fun softwareAccent(software: ServerSoftware): Color = when (software) {
    ServerSoftware.PAPER -> MaterialTheme.colorScheme.primary
    ServerSoftware.PURPUR -> Color(0xFFB69CFF)
    ServerSoftware.FOLIA -> Color(0xFF7AD7F0)
    ServerSoftware.LEAF -> Color(0xFF9BE36F)
    ServerSoftware.PUFFERFISH -> Color(0xFFFFB067)
    ServerSoftware.SPIGOT -> Color(0xFFF3C969)
    ServerSoftware.VANILLA -> Color(0xFFA9B8AE)
    ServerSoftware.FABRIC -> Color(0xFFF3C969)
    ServerSoftware.FORGE -> Color(0xFF8FB4FF)
    ServerSoftware.NEOFORGE -> Color(0xFFFF9A8A)
}

/** Circular avatar built from a player or server initial. */
@Composable
fun InitialAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Int = 34,
    colors: List<Color> = listOf(
        MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f),
    ),
) {
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(colors)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.take(1).uppercase(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF04140B),
        )
    }
}

/** Compact labelled progress metric used on the dashboard. */
@Composable
fun MetricBar(
    label: String,
    value: String,
    fraction: Float,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    supporting: String? = null,
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0.015f, 1f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(tint.copy(alpha = 0.65f), tint),
                        ),
                    ),
            )
        }
        if (supporting != null) {
            Spacer(Modifier.height(5.dp))
            Text(
                supporting,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** Square icon + label action used in a row of quick actions. */
@Composable
fun QuickAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
            maxLines = 1,
        )
    }
}

@Composable
fun QrCode(
    text: String,
    modifier: Modifier = Modifier,
    sizeDp: Int = 224,
) {
    val density = LocalDensity.current
    val px = with(density) { sizeDp.dp.roundToPx() }.coerceAtLeast(128)
    val bitmap = remember(text, px) { runCatching { encodeQr(text, px) }.getOrNull() }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "QR code for $text",
            modifier = modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(14.dp)),
        )
    }
}

private fun encodeQr(text: String, size: Int): Bitmap {
    val hints = mapOf(EncodeHintType.MARGIN to 1)
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val offset = y * size
        for (x in 0 until size) {
            pixels[offset + x] = if (matrix.get(x, y)) {
                android.graphics.Color.BLACK
            } else {
                android.graphics.Color.WHITE
            }
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/**
 * Shows the join address as a scannable QR code plus copy/share actions.
 * The QR encodes a short "server address" string that Minecraft's own
 * add-server flow accepts when entered manually.
 */
@Composable
fun JoinShareDialog(
    serverName: String,
    javaAddress: String,
    bedroomAddress: String?,
    crossplay: Boolean,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
) {
    val context = LocalContext.current
    val message = buildString {
        append("Join ").append(serverName).append(" on Minecraft\n")
        append("Java: ").append(javaAddress)
        if (crossplay && bedroomAddress != null) {
            append("\nBedrock: ").append(bedroomAddress)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite players") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(20.dp),
                ) {
                    QrCode(
                        text = javaAddress,
                        modifier = Modifier.padding(10.dp),
                        sizeDp = 208,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    javaAddress,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Point a camera at the code, or enter this address in Minecraft → Play → Servers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (crossplay && bedroomAddress != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Bedrock: $bedroomAddress",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, message)
                            },
                            "Share server address",
                        ),
                    )
                },
            ) { Text("Share") }
        },
    )
}

/** Small inline pill for metadata such as "Bedrock" or "Java 21". */
@Composable
fun MetaPill(
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(
        modifier = modifier,
        color = tint.copy(alpha = 0.10f),
        contentColor = tint,
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Row that looks like a compact terminal chrome header. */
@Composable
fun TerminalDots(modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(Color(0xFFFF6B6B), Color(0xFFF3C969), Color(0xFF66E39A)).forEach { color ->
            Box(modifier = Modifier.size(8.dp).background(color.copy(alpha = 0.8f), CircleShape))
        }
    }
}

@Composable
fun hairlineBorder() = androidx.compose.foundation.BorderStroke(
    1.dp,
    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f),
)
