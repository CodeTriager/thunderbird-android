package com.fsck.k9.ui.messagelist.accountfilter

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.CompoundButtonCompat
import com.fsck.k9.ui.R
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.UUID
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.account.AccountId

/**
 * Dialog to create or edit an [AccountFilterGroup]: a name, a color and the accounts whose inboxes are combined.
 */
internal object AccountFilterGroupDialog {

    /** Colors offered for groups; chosen to stay readable with white text when the chip is selected. */
    private val GROUP_COLORS = intArrayOf(
        0xFFB35400.toInt(),
        0xFF1A5FB4.toInt(),
        0xFF0B7A6E.toInt(),
        0xFF7A3FC2.toInt(),
        0xFFC01C28.toInt(),
        0xFF2E7D32.toInt(),
        0xFF8F5B00.toInt(),
        0xFF3B3F48.toInt(),
    )

    @Suppress("LongMethod")
    fun show(
        context: Context,
        accounts: List<LegacyAccount>,
        existing: AccountFilterGroup?,
        accountLabel: (LegacyAccount) -> String,
        onSave: (AccountFilterGroup) -> Unit,
        onDelete: (AccountFilterGroup) -> Unit,
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val selectedAccounts = existing?.accountIds?.toMutableSet() ?: mutableSetOf()
        var selectedColor = existing?.color ?: GROUP_COLORS.first()
        val onSurfaceVariant = MaterialColors.getColor(
            context,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            Color.DKGRAY,
        )
        val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
        }

        val description = TextView(context).apply {
            setText(R.string.account_filter_group_dialog_description)
            setTextColor(onSurfaceVariant)
            textSize = 14f
        }
        content.addView(description)

        val nameLayout = TextInputLayout(context).apply {
            hint = context.getString(R.string.account_filter_group_name_hint)
        }
        val nameInput = TextInputEditText(nameLayout.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(existing?.name.orEmpty())
            setSingleLine()
        }
        nameLayout.addView(nameInput)
        content.addView(nameLayout, marginTop(dp(16)))

        content.addView(sectionLabel(context, R.string.account_filter_group_color, onSurfaceVariant), marginTop(dp(16)))

        val swatchRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val swatches = mutableListOf<View>()
        fun refreshSwatches() {
            swatches.forEachIndexed { index, view ->
                val color = GROUP_COLORS[index]
                view.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    if (color == selectedColor) setStroke(dp(3), onSurface)
                }
                view.isSelected = color == selectedColor
            }
        }
        for (color in GROUP_COLORS) {
            val swatch = View(context).apply {
                contentDescription = String.format("#%06X", color and 0xFFFFFF)
                setOnClickListener {
                    selectedColor = color
                    refreshSwatches()
                }
            }
            swatches += swatch
            swatchRow.addView(
                swatch,
                LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) },
            )
        }
        refreshSwatches()
        content.addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(swatchRow)
            },
            marginTop(dp(8)),
        )

        content.addView(
            sectionLabel(context, R.string.account_filter_group_accounts, onSurfaceVariant),
            marginTop(dp(16)),
        )
        val accountsError = TextView(context).apply {
            setText(R.string.account_filter_group_error_accounts)
            setTextColor(MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, Color.RED))
            textSize = 12f
            visibility = View.GONE
        }
        for (account in accounts) {
            val checkBox = CheckBox(context).apply {
                text = accountLabel(account)
                textSize = 16f
                isChecked = account.id in selectedAccounts
                minHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                CompoundButtonCompat.setButtonTintList(this, ColorStateList.valueOf(account.profile.color))
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedAccounts += account.id else selectedAccounts -= account.id
                    if (selectedAccounts.size >= MIN_ACCOUNTS) accountsError.visibility = View.GONE
                }
            }
            content.addView(checkBox)
        }
        content.addView(accountsError)

        val hideAccountsSwitch = MaterialSwitch(context).apply {
            id = R.id.account_filter_group_hide_accounts
            setText(R.string.account_filter_group_hide_accounts)
            textSize = 16f
            isChecked = existing?.hideAccounts ?: true
            minHeight = dp(48)
        }
        content.addView(hideAccountsSwitch, marginTop(dp(8)))

        val scroll = ScrollView(context).apply {
            addView(content)
        }
        val wrapper = FrameLayout(context).apply { addView(scroll) }

        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(
                if (existing == null) {
                    R.string.account_filter_group_dialog_title_new
                } else {
                    R.string.account_filter_group_dialog_title_edit
                },
            )
            .setView(wrapper)
            .setPositiveButton(R.string.account_filter_group_save, null)
            .setNegativeButton(android.R.string.cancel, null)

        if (existing != null) {
            builder.setNeutralButton(R.string.account_filter_group_delete) { _, _ -> onDelete(existing) }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            // Validate before closing: keep the dialog open while the input is incomplete.
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text?.toString()?.trim().orEmpty()
                var valid = true
                if (name.isEmpty()) {
                    nameLayout.error = context.getString(R.string.account_filter_group_error_name)
                    valid = false
                } else {
                    nameLayout.error = null
                }
                if (selectedAccounts.size < MIN_ACCOUNTS) {
                    accountsError.visibility = View.VISIBLE
                    valid = false
                }
                if (valid) {
                    onSave(
                        AccountFilterGroup(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            name = name,
                            color = selectedColor,
                            accountIds = selectedAccounts.toSet<AccountId>(),
                            hideAccounts = hideAccountsSwitch.isChecked,
                        ),
                    )
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun sectionLabel(context: Context, textRes: Int, color: Int) = TextView(context).apply {
        setText(textRes)
        setTextColor(color)
        textSize = 13f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun marginTop(top: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = top }

    private const val MIN_ACCOUNTS = 2
}
