package com.fsck.k9.ui.attachmentedit

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class DateParserTest {
    @Test
    fun `reads common notations`() {
        assertThat(DateParser.parse("17.9.26")).isEqualTo("17.09.2026")
        assertThat(DateParser.parse("17.09.2026")).isEqualTo("17.09.2026")
        assertThat(DateParser.parse("Berlin, 08.11.2026")).isEqualTo("08.11.2026")
        assertThat(DateParser.parse("17/9/2026")).isEqualTo("17.09.2026")
        assertThat(DateParser.parse("2026-09-17")).isEqualTo("17.09.2026")
        assertThat(DateParser.parse("17. September 2026")).isEqualTo("17.09.2026")
        assertThat(DateParser.parse("3. Okt. 26")).isEqualTo("03.10.2026")
    }

    @Test
    fun `tolerates typical OCR confusions`() {
        assertThat(DateParser.parse("O8.11.2O26")).isEqualTo("08.11.2026")
        assertThat(DateParser.parse("l7.09.2026")).isEqualTo("17.09.2026")
    }

    @Test
    fun `rejects impossible dates and other numbers`() {
        assertThat(DateParser.parse("31.02.2026")).isNull()
        assertThat(DateParser.parse("§ 7.2.3 BRK-Satzung")).isNull()
        assertThat(DateParser.parse("17.9.8")).isNull()
    }

    @Test
    fun `typed input may be digits only`() {
        assertThat(DateParser.parseInput("170926")).isEqualTo("17.09.2026")
        assertThat(DateParser.parseInput("17092026")).isEqualTo("17.09.2026")
        assertThat(DateParser.parseInput("17 9 26")).isNull()
        assertThat(DateParser.parseInput("17.9.26")).isEqualTo("17.09.2026")
    }
}
