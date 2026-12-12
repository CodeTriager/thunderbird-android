package com.fsck.k9.ui.messagelist.accountfilter

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.fsck.k9.ui.messagelist.item.AccountTagSpan
import com.google.android.material.chip.ChipGroup
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the inbox header (account filter bar) and a few message rows to PNG files so the design can be reviewed
 * without a device. Set SCREENSHOT_DIR to choose the output folder.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "de-rDE-w390dp-h844dp-xxhdpi")
class AccountFilterBarScreenshotTest {

    private data class Acc(val name: String, val color: Int, val unread: Int)
    private data class Mail(val acc: Acc, val from: String, val subject: String, val preview: String, val time: String, val unread: Boolean)

    private val privat = Acc("Privat", 0xFF1A5FB4.toInt(), 2)
    private val firma = Acc("Firma", 0xFFB35400.toInt(), 1)
    private val team = Acc("Team", 0xFF0B7A6E.toInt(), 1)
    private val shopping = Acc("Shopping", 0xFF7A3FC2.toInt(), 1)
    private val accounts = listOf(privat, firma, team, shopping)
    private val arbeitColor = 0xFFC01C28.toInt()

    private val mails = listOf(
        Mail(firma, "Sandra Keller", "Protokoll Teammeeting KW 50", "Hallo zusammen, anbei das Protokoll …", "09:41", true),
        Mail(privat, "Mama", "Weihnachten bei uns?", "Wir wollten fragen, ob ihr am 24. …", "09:12", true),
        Mail(team, "Jira", "TEAM-482 wurde dir zugewiesen", "Bitte bis Freitag prüfen …", "08:58", true),
        Mail(shopping, "Paketdienst", "Deine Sendung kommt heute", "Zustellung zwischen 12 und 15 Uhr", "08:55", true),
        Mail(firma, "IT-Service", "Wartungsfenster am Samstag", "Zwischen 22 und 2 Uhr sind die Server …", "Gestern", false),
        Mail(privat, "Jonas Weber", "Fotos vom Wochenende", "Hier sind die Bilder vom Ausflug …", "Gestern", false),
    )

    @Test
    fun allSelected() = render(fileName = "inbox_all.png", selected = "all", showTags = true)

    @Test
    fun groupSelected() = render(fileName = "inbox_group_arbeit.png", selected = "arbeit", showTags = true)

    @Suppress("LongMethod")
    private fun render(fileName: String, selected: String, showTags: Boolean) {
        val context = ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Application>(),
            com.google.android.material.R.style.Theme_Material3_Light_NoActionBar,
        )
        val factory = AccountChipFactory(context)
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        root.addView(
            TextView(context).apply {
                text = if (selected == "all") "Gemeinsamer Posteingang" else "Arbeit"
                textSize = 22f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(0xFF1B1D22.toInt())
                setPadding(dp(64), dp(16), 0, dp(12))
            },
        )

        val chipGroup = ChipGroup(context).apply {
            isSingleLine = true
            chipSpacingHorizontal = dp(8)
        }
        chipGroup.addView(
            factory.create("Alle", accounts.sumOf { it.unread }, 0xFF3B3F48.toInt(), AccountChipFactory.Marker.NONE, selected == "all"),
        )
        chipGroup.addView(
            factory.create("Arbeit", firma.unread + team.unread, arbeitColor, AccountChipFactory.Marker.GROUP, selected == "arbeit"),
        )
        for (acc in accounts) {
            chipGroup.addView(factory.create(acc.name, acc.unread, acc.color, AccountChipFactory.Marker.DOT, false))
        }
        chipGroup.addView(factory.createAddChip("Gruppe"))
        root.addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                setPadding(dp(12), 0, dp(12), dp(8))
                addView(chipGroup)
            },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        root.addView(View(context).apply { setBackgroundColor(0xFFE3E6EC.toInt()) }, LinearLayout.LayoutParams(-1, dp(1)))

        val visible = if (selected == "arbeit") mails.filter { it.acc == firma || it.acc == team } else mails
        for (mail in visible) root.addView(messageRow(context, mail, showTags, ::dp))

        val width = dp(390)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)

        val bitmap = Bitmap.createBitmap(root.measuredWidth, root.measuredHeight, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))

        val dir = File(System.getenv("SCREENSHOT_DIR") ?: "build/screenshots").apply { mkdirs() }
        File(dir, fileName).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Mirrors the layout of message_list_item: subject + date on line 1, [account tag] sender – preview below. */
    private fun messageRow(context: android.content.Context, mail: Mail, showTag: Boolean, dp: (Int) -> Int): View {
        val density = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        row.addView(
            TextView(context).apply {
                text = mail.from.take(1)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF8A8F99.toInt())
                }
            },
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) },
        )
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val line1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        line1.addView(
            TextView(context).apply {
                text = mail.subject
                textSize = 16f
                isSingleLine = true
                setTextColor(0xFF1B1D22.toInt())
                if (mail.unread) setTypeface(typeface, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        line1.addView(
            TextView(context).apply {
                text = mail.time
                textSize = 14f
                setTextColor(0xFF5D6370.toInt())
            },
        )
        texts.addView(line1)

        val sb = SpannableStringBuilder()
        if (showTag) {
            sb.append(mail.acc.name)
            sb.setSpan(AccountTagSpan(mail.acc.color, density), 0, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val senderStart = sb.length
        sb.append(mail.from)
        if (mail.unread) sb.setSpan(StyleSpan(Typeface.BOLD), senderStart, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(0xFF1B1D22.toInt()), senderStart, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        val previewStart = sb.length
        sb.append(" – ").append(mail.preview)
        sb.setSpan(ForegroundColorSpan(0xFF5D6370.toInt()), previewStart, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        texts.addView(
            TextView(context).apply {
                setText(sb, TextView.BufferType.SPANNABLE)
                textSize = 14f
                maxLines = 2
                setPadding(0, dp(4), 0, 0)
            },
        )
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }
}
