package de.nyxnord.kraftlog.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatTest {

    @Test
    fun `whole kilograms render without a decimal tail`() {
        assertEquals("70", Format.weight(70f))
        assertEquals("0", Format.weight(0f))
    }

    @Test
    fun `fractional weights keep their decimals`() {
        assertEquals("62.5", Format.weight(62.5f))
    }

    @Test
    fun `decimal input turns a comma into a dot`() {
        assertEquals("62.5", Format.decimalInput("62,5"))
    }

    @Test
    fun `decimal input keeps only the first separator and drops other characters`() {
        assertEquals("1.25", Format.decimalInput("1.2,5"))
        assertEquals("80", Format.decimalInput("80 kg"))
    }

    @Test
    fun `digits input drops everything else`() {
        assertEquals("12", Format.digitsInput("1-2a"))
    }

    @Test
    fun `pace is minutes and seconds per kilometre`() {
        assertEquals("5:30", Format.pace(10f, 3300))
    }

    @Test
    fun `pace needs a distance and a duration`() {
        assertNull(Format.pace(0f, 3300))
        assertNull(Format.pace(null, 3300))
        assertNull(Format.pace(5f, 0))
    }

    @Test
    fun `clock shows hours only when reached`() {
        assertEquals("1:05", Format.clock(65))
        assertEquals("1:01:05", Format.clock(3665))
    }

    @Test
    fun `duration shows minutes, then hours and minutes`() {
        assertEquals("45m", Format.duration(45 * 60_000L))
        assertEquals("1h 5m", Format.duration(65 * 60_000L))
    }

    @Test
    fun `enum labels are sentence case without underscores`() {
        assertEquals("Full body", Format.enumLabel("FULL_BODY"))
    }
}
