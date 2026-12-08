package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.OneTimeCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OneTimeCodeTest {
    @Test fun aCodeAloneIsItsDigits() {
        assertEquals("123456", OneTimeCode.parse("123456"))
        assertEquals("4821", OneTimeCode.parse("4821"))
        assertEquals("12345678", OneTimeCode.parse("12345678"))
        assertEquals("123456", OneTimeCode.parse("  123456\n"))
    }

    @Test fun oneSpaceOrDashInTheMiddleIsDropped() {
        assertEquals("123456", OneTimeCode.parse("123 456"))
        assertEquals("123456", OneTimeCode.parse("123-456"))
        assertEquals("12345678", OneTimeCode.parse("1234 5678"))
    }

    @Test fun anythingElseIsNotACode() {
        for (s in listOf(
            null, "", "   ", "123", "123456789", "12 34", "1 2 3 4 5 6", "123  456", "123 456 789", "12-34-56",
            "G-123456", "123456 is your code", "code 123456", "123456.", "12345a", "hunter2", "a1b2c3", "123,456", "12.3456",
            "123456\n789012", "١٢٣٤٥٦", "+911234567890",
        )) assertNull("not a code: $s", OneTimeCode.parse(s))
    }
}
