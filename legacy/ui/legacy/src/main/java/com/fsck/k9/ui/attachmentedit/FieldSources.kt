package com.fsck.k9.ui.attachmentedit

import java.util.Calendar
import java.util.Locale

/**
 * Reads dates in the notations people and forms use ("17.9.26", "17.09.2026", "2026-09-17", "17. September 2026")
 * and writes them as dd.MM.yyyy.
 */
object DateParser {
    private const val CENTURY = 2000
    private const val MAX_TWO_DIGIT_FUTURE = 30

    private val MONTHS = listOf(
        listOf("januar", "jan", "jänner", "jaenner"),
        listOf("februar", "feb"),
        listOf("märz", "maerz", "mrz", "mär", "marz"),
        listOf("april", "apr"),
        listOf("mai"),
        listOf("juni", "jun"),
        listOf("juli", "jul"),
        listOf("august", "aug"),
        listOf("september", "sept", "sep"),
        listOf("oktober", "okt"),
        listOf("november", "nov"),
        listOf("dezember", "dez"),
    )

    private val NUMERIC = Regex("""(?<!\d)(\d{1,2})\s?[./-]\s?(\d{1,2})\s?[./-]\s?(\d{4}|\d{2})(?!\d)""")
    private val ISO = Regex("""(?<!\d)(\d{4})-(\d{1,2})-(\d{1,2})(?!\d)""")
    private val WRITTEN = Regex(
        """(?<!\d)(\d{1,2})\.?\s*(""" + MONTHS.flatten().sortedByDescending { it.length }.joinToString("|") +
            """)\.?\s*(\d{4}|\d{2})(?!\d)""",
        RegexOption.IGNORE_CASE,
    )

    /** A date found in [text]: where it is and how it is written as dd.MM.yyyy. */
    data class Found(val range: IntRange, val formatted: String)

    /** All dates in [text], in order. Typical OCR confusions (O for 0, l for 1) are tolerated. */
    fun findAll(text: String): List<Found> {
        val cleaned = fixOcrDigits(text)
        val results = mutableListOf<Found>()
        for (match in NUMERIC.findAll(cleaned)) {
            val (d, m, y) = match.destructured
            format(d.toInt(), m.toInt(), y)?.let { results += Found(match.range, it) }
        }
        for (match in ISO.findAll(cleaned)) {
            val (y, m, d) = match.destructured
            format(d.toInt(), m.toInt(), y)?.let { results += Found(match.range, it) }
        }
        for (match in WRITTEN.findAll(cleaned)) {
            val (d, name, y) = match.destructured
            val month = MONTHS.indexOfFirst { name.lowercase(Locale.GERMAN) in it } + 1
            format(d.toInt(), month, y)?.let { results += Found(match.range, it) }
        }
        return results.distinctBy { it.range.first }.sortedBy { it.range.first }
    }

    fun parse(text: String): String? = findAll(text).firstOrNull()?.formatted

    /**
     * What the user typed in the confirmation dialog: any notation [parse] understands, or digits only
     * ("170926" or "17092026").
     */
    fun parseInput(input: String): String? {
        parse(input)?.let { return it }
        val digits = input.filter(Char::isDigit)
        return when (digits.length) {
            6 -> format(digits.substring(0, 2).toInt(), digits.substring(2, 4).toInt(), digits.substring(4))
            8 -> format(digits.substring(0, 2).toInt(), digits.substring(2, 4).toInt(), digits.substring(4))
            else -> null
        }
    }

    private fun format(day: Int, month: Int, year: String): String? {
        val fullYear = when (year.length) {
            2 -> {
                val twoDigits = year.toInt()
                val current = Calendar.getInstance().get(Calendar.YEAR) % 100
                if (twoDigits <= current + MAX_TWO_DIGIT_FUTURE) CENTURY + twoDigits else CENTURY - 100 + twoDigits
            }
            4 -> year.toInt()
            else -> return null
        }
        if (month !in 1..12 || day !in 1..daysIn(month, fullYear)) return null
        return String.format(Locale.ROOT, "%02d.%02d.%04d", day, month, fullYear)
    }

    private fun daysIn(month: Int, year: Int): Int = when (month) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /** Same length as the input, so match ranges still point into the original text. */
    private fun fixOcrDigits(text: String): String {
        val chars = text.toCharArray()
        for (i in chars.indices) {
            val before = chars.getOrNull(i - 1)
            val after = text.getOrNull(i + 1)
            val nearDigit = before?.isDigit() == true || after?.isDigit() == true
            if (!nearDigit) continue
            chars[i] = when (chars[i]) {
                'O', 'o', 'D' -> '0'
                'l', 'I', '|' -> '1'
                else -> chars[i]
            }
        }
        return String(chars)
    }
}

/** Finds and reads the value for a field from the document text. */
object FieldSources {
    private const val NEAR_TAP = 0.03f
    private const val LOW_CONFIDENCE = 70f

    /** The text the user tapped: the phrase under the finger (for dates only the date part of it). */
    fun pickAt(text: DocumentText, page: Int, x: Float, y: Float, kind: SourceKind): TextBox? {
        val words = text.lines.filter { it.page == page }.flatMap { it.words }
        val hit = words.firstOrNull { x in it.box.left..it.box.right && y in it.box.top..it.box.bottom }
            ?: words.minByOrNull { distance(it.box, x, y) }?.takeIf { distance(it.box, x, y) < NEAR_TAP }
            ?: return null
        val line = text.lines.first { hit in it.words }
        val segment = TemplateMatcher.segmentOf(line.words, hit)
        if (kind == SourceKind.DATE) {
            val joined = buildString { segment.forEachIndexed { i, w -> if (i > 0) append(' '); append(w.text) } }
            val found = DateParser.findAll(joined)
            if (found.isNotEmpty()) {
                var offset = 0
                val ranges = segment.map { w -> (offset until offset + w.text.length).also { offset += w.text.length + 1 } }
                val hitIndex = segment.indexOf(hit)
                val best = found.minBy { f -> kotlin.math.abs(f.range.first - ranges[hitIndex].first) }
                val inDate = segment.filterIndexed { i, _ -> ranges[i].first <= best.range.last && ranges[i].last >= best.range.first }
                if (inDate.isNotEmpty()) return inDate.map { it.box }.reduce(TextBox::union)
            }
        }
        return segment.map { it.box }.reduce(TextBox::union)
    }

    /** Result of reading a source: the value (if it could be read) and whether the user should check it. */
    data class Reading(val value: String?, val raw: String, val needsConfirm: Boolean)

    fun read(text: DocumentText, page: Int, box: TextBox, kind: SourceKind): Reading {
        val words = wordsIn(text, page, box)
        val raw = words.joinToString(" ") { it.text }
        val uncertain = words.isEmpty() || words.any { it.confidence < LOW_CONFIDENCE }
        return when (kind) {
            SourceKind.DATE -> {
                val date = DateParser.parse(raw)
                Reading(date, raw, needsConfirm = date == null || uncertain)
            }
            SourceKind.TEXT -> Reading(raw.ifBlank { null }, raw, needsConfirm = raw.isBlank() || uncertain)
        }
    }

    /** Words mostly inside the box (the box is widened a little: handwriting and OCR boxes are not exact). */
    fun wordsIn(text: DocumentText, page: Int, box: TextBox): List<TextWord> {
        val padX = box.width * 0.15f
        val padY = box.height * 0.35f
        val area = TextBox(box.left - padX, box.top - padY, box.right + padX, box.bottom + padY)
        return text.lines.filter { it.page == page }.flatMap { it.words }.filter { word ->
            val cx = (word.box.left + word.box.right) / 2
            val cy = (word.box.top + word.box.bottom) / 2
            cx in area.left..area.right && cy in area.top..area.bottom
        }.sortedWith(compareBy({ (it.box.top * 50).toInt() }, { it.box.left }))
    }

    private fun distance(box: TextBox, x: Float, y: Float): Float {
        val dx = maxOf(0f, box.left - x, x - box.right)
        val dy = maxOf(0f, box.top - y, y - box.bottom)
        return dx + dy
    }
}
