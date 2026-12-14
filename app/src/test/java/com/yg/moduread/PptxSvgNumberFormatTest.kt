package com.yg.moduread

import com.yg.moduread.format.PptxSvgUtil
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class PptxSvgNumberFormatTest {
    @Test
    fun svgNumbersUseAsciiDecimalSeparatorRegardlessOfDeviceLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("72.00", PptxSvgUtil.fmt(72.0))
            assertEquals("334.50", PptxSvgUtil.fmt(334.5))
        } finally {
            Locale.setDefault(original)
        }
    }
}
