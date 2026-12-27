package dev.animeshvarma.aetherion.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

/** Renders a Hub plugin SVG logo with the tiny built-in parser, or a clean monogram fallback. */
@Composable
fun PluginLogo(
    logo: String,
    title: String,
    size: Dp,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer
) {
    val parsed = remember(logo) { PluginLogoSvg.parse(logo) }
    if (parsed != null) {
        Canvas(
            modifier = modifier
                .size(size)
                .semantics { contentDescription = "plugin-logo:$title" }
        ) {
            val scale = min(this.size.width / parsed.viewBoxWidth, this.size.height / parsed.viewBoxHeight)
            val offsetX = (this.size.width - parsed.viewBoxWidth * scale) / 2f
            val offsetY = (this.size.height - parsed.viewBoxHeight * scale) / 2f
            parsed.paths.forEach { element ->
                val path = Path()
                element.commands.forEach { command ->
                    when (command) {
                        is SvgPathCommand.MoveTo ->
                            path.moveTo(command.x * scale + offsetX, command.y * scale + offsetY)
                        is SvgPathCommand.LineTo ->
                            path.lineTo(command.x * scale + offsetX, command.y * scale + offsetY)
                        is SvgPathCommand.QuadTo ->
                            path.quadraticBezierTo(
                                command.cx * scale + offsetX,
                                command.cy * scale + offsetY,
                                command.x * scale + offsetX,
                                command.y * scale + offsetY
                            )
                        is SvgPathCommand.CubicTo ->
                            path.cubicTo(
                                command.c1x * scale + offsetX,
                                command.c1y * scale + offsetY,
                                command.c2x * scale + offsetX,
                                command.c2y * scale + offsetY,
                                command.x * scale + offsetX,
                                command.y * scale + offsetY
                            )
                        SvgPathCommand.Close -> path.close()
                    }
                }
                parseSvgColor(element.fill)?.let { color ->
                    drawPath(path = path, color = color, style = Fill)
                }
                parseSvgColor(element.stroke)?.let { color ->
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(
                            width = element.strokeWidth * scale,
                            cap = when (element.lineCap) {
                                SvgLineCap.ROUND -> StrokeCap.Round
                                SvgLineCap.SQUARE -> StrokeCap.Square
                                SvgLineCap.BUTT -> StrokeCap.Butt
                            },
                            join = when (element.lineJoin) {
                                SvgLineJoin.ROUND -> StrokeJoin.Round
                                SvgLineJoin.BEVEL -> StrokeJoin.Bevel
                                SvgLineJoin.MITER -> StrokeJoin.Miter
                            }
                        )
                    )
                }
            }
            parsed.circles.forEach { circle ->
                val centerX = circle.cx * scale + offsetX
                val centerY = circle.cy * scale + offsetY
                val radius = circle.r * scale
                parseSvgColor(circle.fill)?.let { color ->
                    drawCircle(color = color, radius = radius, center = androidx.compose.ui.geometry.Offset(centerX, centerY))
                }
                parseSvgColor(circle.stroke)?.let { color ->
                    drawCircle(
                        color = color,
                        radius = radius,
                        center = androidx.compose.ui.geometry.Offset(centerX, centerY),
                        style = Stroke(width = circle.strokeWidth * scale)
                    )
                }
            }
        }
    } else {
        Surface(
            modifier = modifier
                .size(size)
                .semantics { contentDescription = "plugin-monogram:$title" },
            shape = RoundedCornerShape(size * 0.28f),
            color = containerColor
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = title.trim().firstOrNull()?.uppercase() ?: "?",
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.42f).sp,
                    color = contentColor
                )
            }
        }
    }
}

private fun parseSvgColor(raw: String?): Color? {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty() || value.equals("none", ignoreCase = true)) return null
    return runCatching { Color(AndroidColor.parseColor(value)) }.getOrNull()
}
