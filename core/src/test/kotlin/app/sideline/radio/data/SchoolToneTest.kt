package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import org.junit.Assert.assertEquals
import org.junit.Test

/** A school color as washes and pictures tone it, after kit.js's tone(). */
class SchoolToneTest {

    private val neutral = ArgbColor(0xFF96969C.toInt())

    @Test
    fun `navy is lifted until it reads as blue`() {
        assertEquals(ArgbColor(0xFF005EB8.toInt()), schoolTone(ArgbColor(0xFF00274C.toInt())))
    }

    @Test
    fun `a color already bright keeps its hue`() {
        assertEquals(ArgbColor(0xFFFF0000.toInt()), schoolTone(ArgbColor(0xFFFF0000.toInt())))
    }

    @Test
    fun `no color, a grey and a black school read as the neutral grey`() {
        assertEquals(neutral, schoolTone(null))
        assertEquals(neutral, schoolTone(ArgbColor(0xFF808080.toInt())))
        assertEquals(neutral, schoolTone(ArgbColor(0xFF000000.toInt())))
    }
}
