package dev.animeshvarma.aetherion.ui

/**
 * Tiny, dependency-free parser for the small static SVG subset used by Hub plugin logos:
 * `<svg viewBox>`, `<path d>` with absolute/relative M/L/H/V/C/Q/Z commands, and `<circle>`.
 * Anything outside the subset returns null so the UI falls back to the plugin monogram.
 */
data class SvgLogo(
    val viewBoxWidth: Float,
    val viewBoxHeight: Float,
    val paths: List<SvgPathElement>,
    val circles: List<SvgCircleElement>
)

enum class SvgLineCap { BUTT, ROUND, SQUARE }
enum class SvgLineJoin { MITER, ROUND, BEVEL }

sealed interface SvgPathCommand {
    data class MoveTo(val x: Float, val y: Float) : SvgPathCommand
    data class LineTo(val x: Float, val y: Float) : SvgPathCommand
    data class QuadTo(val cx: Float, val cy: Float, val x: Float, val y: Float) : SvgPathCommand
    data class CubicTo(
        val c1x: Float,
        val c1y: Float,
        val c2x: Float,
        val c2y: Float,
        val x: Float,
        val y: Float
    ) : SvgPathCommand
    data object Close : SvgPathCommand
}

data class SvgPathElement(
    val commands: List<SvgPathCommand>,
    val fill: String?,
    val stroke: String?,
    val strokeWidth: Float,
    val lineCap: SvgLineCap,
    val lineJoin: SvgLineJoin
)

data class SvgCircleElement(
    val cx: Float,
    val cy: Float,
    val r: Float,
    val fill: String?,
    val stroke: String?,
    val strokeWidth: Float
)

object PluginLogoSvg {
    private val ATTR_PATTERN = Regex("([A-Za-z_:][A-Za-z0-9_.:-]*)\\s*=\\s*[\"']([^\"']*)[\"']")
    private val TOKEN_PATTERN = Regex("[MmLlHhVvCcQqZz]|[-+]?(?:\\d*\\.\\d+|\\d+\\.?)(?:[eE][-+]?\\d+)?")
    private const val MAX_PATHS = 48
    private const val MAX_COMMANDS = 400
    private const val MAX_ATTR_VALUE = 4096

    fun parse(svg: String?): SvgLogo? {
        val source = svg?.trim().orEmpty()
        if (source.isEmpty() || source.length > 64_000) return null
        if (!source.startsWith("<svg") || !source.endsWith("</svg>")) return null
        val rootStart = source.indexOf('<')
        val rootEnd = source.indexOf('>', rootStart)
        if (rootEnd <= rootStart) return null
        val rootAttrs = parseAttrs(source.substring(rootStart + 1, rootEnd))
        val viewBox = parseViewBox(rootAttrs["viewbox"]) ?: return null
        if (viewBox[2] <= 0f || viewBox[3] <= 0f) return null
        val defaultFill = rootAttrs["fill"]
        val defaultStroke = rootAttrs["stroke"]
        val defaultWidth = rootAttrs["stroke-width"]?.toFloatOrNull()
        val defaultCap = parseCap(rootAttrs["stroke-linecap"])
        val defaultJoin = parseJoin(rootAttrs["stroke-linejoin"])

        val paths = mutableListOf<SvgPathElement>()
        val circles = mutableListOf<SvgCircleElement>()

        val pathRegex = Regex("<path\\b([^>]*?)/?>", RegexOption.IGNORE_CASE)
        for (match in pathRegex.findAll(source)) {
            if (paths.size >= MAX_PATHS) return null
            val attrs = parseAttrs(match.groupValues[1])
            val d = attrs["d"] ?: return null
            if (d.length > 16_000) return null
            val commands = parsePathData(d) ?: return null
            paths += SvgPathElement(
                commands = commands,
                fill = normalizePaint(attrs["fill"] ?: defaultFill),
                stroke = normalizePaint(attrs["stroke"] ?: defaultStroke),
                strokeWidth = (attrs["stroke-width"] ?: defaultWidth?.toString())
                    ?.toFloatOrNull()?.takeIf { it > 0f && it <= 64f } ?: 1f,
                lineCap = parseCap(attrs["stroke-linecap"]) ?: defaultCap ?: SvgLineCap.BUTT,
                lineJoin = parseJoin(attrs["stroke-linejoin"]) ?: defaultJoin ?: SvgLineJoin.MITER
            )
        }

        val circleRegex = Regex("<circle\\b([^>]*?)/?>", RegexOption.IGNORE_CASE)
        for (match in circleRegex.findAll(source)) {
            if (circles.size >= MAX_PATHS) return null
            val attrs = parseAttrs(match.groupValues[1])
            val cx = attrs["cx"]?.toFloatOrNull() ?: return null
            val cy = attrs["cy"]?.toFloatOrNull() ?: return null
            val r = attrs["r"]?.toFloatOrNull() ?: return null
            if (r <= 0f || r > 1024f) return null
            circles += SvgCircleElement(
                cx = cx,
                cy = cy,
                r = r,
                fill = normalizePaint(attrs["fill"] ?: defaultFill),
                stroke = normalizePaint(attrs["stroke"] ?: defaultStroke),
                strokeWidth = (attrs["stroke-width"] ?: defaultWidth?.toString())
                    ?.toFloatOrNull()?.takeIf { it > 0f && it <= 64f } ?: 1f
            )
        }

        if (paths.isEmpty() && circles.isEmpty()) return null
        return SvgLogo(
            viewBoxWidth = viewBox[2],
            viewBoxHeight = viewBox[3],
            paths = paths,
            circles = circles
        )
    }

    internal fun parsePathData(d: String): List<SvgPathCommand>? {
        if (Regex("[^MmLlHhVvCcQqZz0-9+.,\\-\\s]").containsMatchIn(d)) return null
        val tokens = TOKEN_PATTERN.findAll(d).map { it.value }.toList()
        if (tokens.isEmpty()) return null
        val out = mutableListOf<SvgPathCommand>()
        var index = 0
        var command: Char? = null
        var curX = 0f
        var curY = 0f
        var startX = 0f
        var startY = 0f

        fun nextNumber(): Float? {
            if (index >= tokens.size) return null
            val token = tokens[index]
            if (token.length == 1 && token[0].isLetter()) return null
            val value = token.toFloatOrNull() ?: return null
            index++
            return value
        }

        fun emit(cmd: SvgPathCommand) {
            if (out.size >= MAX_COMMANDS) return
            out += cmd
        }

        while (index < tokens.size) {
            val token = tokens[index]
            if (token.length == 1 && token[0].isLetter()) {
                command = token[0]
                index++
                if (command == 'Z' || command == 'z') {
                    emit(SvgPathCommand.Close)
                    curX = startX
                    curY = startY
                    command = null
                    continue
                }
            } else if (command == null) {
                return null
            }
            val cmd = command ?: return null
            if (cmd !in "MmLlHhVvCcQq") return null
            if (out.size >= MAX_COMMANDS) return null
            when (cmd) {
                'M' -> {
                    val x = nextNumber() ?: return null
                    val y = nextNumber() ?: return null
                    curX = x; curY = y; startX = x; startY = y
                    emit(SvgPathCommand.MoveTo(x, y))
                    command = 'L'
                }
                'm' -> {
                    val dx = nextNumber() ?: return null
                    val dy = nextNumber() ?: return null
                    curX += dx; curY += dy; startX = curX; startY = curY
                    emit(SvgPathCommand.MoveTo(curX, curY))
                    command = 'l'
                }
                'L' -> {
                    val x = nextNumber() ?: return null
                    val y = nextNumber() ?: return null
                    curX = x; curY = y
                    emit(SvgPathCommand.LineTo(x, y))
                }
                'l' -> {
                    val dx = nextNumber() ?: return null
                    val dy = nextNumber() ?: return null
                    curX += dx; curY += dy
                    emit(SvgPathCommand.LineTo(curX, curY))
                }
                'H' -> {
                    val x = nextNumber() ?: return null
                    curX = x
                    emit(SvgPathCommand.LineTo(x, curY))
                }
                'h' -> {
                    val dx = nextNumber() ?: return null
                    curX += dx
                    emit(SvgPathCommand.LineTo(curX, curY))
                }
                'V' -> {
                    val y = nextNumber() ?: return null
                    curY = y
                    emit(SvgPathCommand.LineTo(curX, y))
                }
                'v' -> {
                    val dy = nextNumber() ?: return null
                    curY += dy
                    emit(SvgPathCommand.LineTo(curX, curY))
                }
                'C' -> {
                    val c1x = nextNumber() ?: return null
                    val c1y = nextNumber() ?: return null
                    val c2x = nextNumber() ?: return null
                    val c2y = nextNumber() ?: return null
                    val x = nextNumber() ?: return null
                    val y = nextNumber() ?: return null
                    curX = x; curY = y
                    emit(SvgPathCommand.CubicTo(c1x, c1y, c2x, c2y, x, y))
                }
                'c' -> {
                    val c1x = nextNumber() ?: return null
                    val c1y = nextNumber() ?: return null
                    val c2x = nextNumber() ?: return null
                    val c2y = nextNumber() ?: return null
                    val dx = nextNumber() ?: return null
                    val dy = nextNumber() ?: return null
                    val ax = curX + c1x; val ay = curY + c1y
                    val bx = curX + c2x; val by = curY + c2y
                    curX += dx; curY += dy
                    emit(SvgPathCommand.CubicTo(ax, ay, bx, by, curX, curY))
                }
                'Q' -> {
                    val cx = nextNumber() ?: return null
                    val cy = nextNumber() ?: return null
                    val x = nextNumber() ?: return null
                    val y = nextNumber() ?: return null
                    curX = x; curY = y
                    emit(SvgPathCommand.QuadTo(cx, cy, x, y))
                }
                'q' -> {
                    val dcx = nextNumber() ?: return null
                    val dcy = nextNumber() ?: return null
                    val dx = nextNumber() ?: return null
                    val dy = nextNumber() ?: return null
                    val cx = curX + dcx; val cy = curY + dcy
                    curX += dx; curY += dy
                    emit(SvgPathCommand.QuadTo(cx, cy, curX, curY))
                }
            }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun parseAttrs(raw: String): Map<String, String> {
        val attrs = LinkedHashMap<String, String>()
        for (match in ATTR_PATTERN.findAll(raw)) {
            if (match.groupValues[2].length > MAX_ATTR_VALUE) continue
            attrs.putIfAbsent(match.groupValues[1].lowercase(), match.groupValues[2])
        }
        return attrs
    }

    private fun parseViewBox(raw: String?): List<Float>? {
        val parts = raw?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { it.toFloatOrNull() }
            ?: return null
        if (parts.size != 4) return null
        if (parts[0] != 0f || parts[1] != 0f) return null
        return parts
    }

    private fun normalizePaint(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.equals("none", ignoreCase = true)) return null
        if (value.startsWith("#")) {
            val hex = value.drop(1)
            if (hex.length == 3 || hex.length == 6 || hex.length == 8) {
                if (hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                    return value
                }
            }
        }
        return null
    }

    private fun parseCap(raw: String?): SvgLineCap? = when (raw?.trim()?.lowercase()) {
        "round" -> SvgLineCap.ROUND
        "square" -> SvgLineCap.SQUARE
        "butt" -> SvgLineCap.BUTT
        else -> null
    }

    private fun parseJoin(raw: String?): SvgLineJoin? = when (raw?.trim()?.lowercase()) {
        "round" -> SvgLineJoin.ROUND
        "bevel" -> SvgLineJoin.BEVEL
        "miter" -> SvgLineJoin.MITER
        else -> null
    }
}
