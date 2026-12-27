package dev.animeshvarma.aetherion.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginLogoSvgTest {

    @Test
    fun parsesEuterpeHarpSvgSubset() {
        val svg = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="64" height="64">
              <path d="M19 12 L19 54" fill="none" stroke="#2f7d5a" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>
              <path d="M19 12 Q37 7 51 30" fill="none" stroke="#2f7d5a" stroke-width="3"/>
              <circle cx="19" cy="12" r="2" fill="#2f7d5a" stroke="none"/>
            </svg>
        """.trimIndent()
        val logo = PluginLogoSvg.parse(svg)
        assertNotNull(logo)
        assertEquals(64f, logo!!.viewBoxWidth)
        assertEquals(64f, logo.viewBoxHeight)
        assertEquals(2, logo.paths.size)
        assertEquals(1, logo.circles.size)
        val first = logo.paths.first()
        assertNull(first.fill)
        assertEquals("#2f7d5a", first.stroke)
        assertEquals(3f, first.strokeWidth)
        assertEquals(SvgLineCap.ROUND, first.lineCap)
        assertEquals(SvgLineJoin.ROUND, first.lineJoin)
        assertEquals(2, first.commands.size)
        assertTrue(first.commands[0] is SvgPathCommand.MoveTo)
        assertTrue(first.commands[1] is SvgPathCommand.LineTo)
        val second = logo.paths[1]
        assertTrue(second.commands.any { it is SvgPathCommand.QuadTo })
    }

    @Test
    fun rejectsTraversalGarbageOrUnsupportedShapes() {
        assertNull(PluginLogoSvg.parse(""))
        assertNull(PluginLogoSvg.parse("<svg viewBox=\"0 0 64 64\"></svg>"))
        assertNull(PluginLogoSvg.parse("<svg viewBox=\"0 0 64 64\"><path d=\"M0 0 A10 10 0 0 1 20 20\"/></svg>"))
        assertNull(PluginLogoSvg.parse("<svg viewBox=\"0 0 64 64\"><path d=\"M nope\"/></svg>"))
        assertNull(PluginLogoSvg.parse("<svg viewBox=\"0 0 64 64\"><path d=\"M0 0 S10 10 20 20\"/></svg>"))
        assertNull(PluginLogoSvg.parsePathData("M0 0 A10 10 0 0 0 20 20"))
        assertNull(PluginLogoSvg.parse("<div viewBox=\"0 0 64 64\"><path d=\"M0 0 L1 1\"/></div>"))
    }

    @Test
    fun pathParserHandlesRelativeAndCurveCommandsWithinLimits() {
        val commands = PluginLogoSvg.parsePathData("m2 2 l3 0 h2 v4 c1 1 2 2 3 3 q1 1 2 2 z")
        assertNotNull(commands)
        assertTrue(commands!!.any { it is SvgPathCommand.CubicTo })
        assertTrue(commands.any { it is SvgPathCommand.QuadTo })
        assertTrue(commands.any { it is SvgPathCommand.Close })
        assertFalse(commands.isEmpty())
    }
}
