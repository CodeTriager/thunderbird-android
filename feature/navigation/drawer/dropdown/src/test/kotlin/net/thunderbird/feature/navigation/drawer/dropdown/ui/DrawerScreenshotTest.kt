package net.thunderbird.feature.navigation.drawer.dropdown.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import app.k9mail.core.ui.compose.testing.ComposeTest
import app.k9mail.core.ui.compose.testing.setContentWithTheme
import java.io.File
import kotlin.test.Test
import kotlinx.collections.immutable.persistentListOf
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.avatar.Avatar
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.folder.api.Folder
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfig
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayTreeFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayAccount
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the drawer to a PNG so the layout can be reviewed without a device.
 * Set SCREENSHOT_DIR to choose the output folder.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-rDE-w360dp-h780dp-xxhdpi")
internal class DrawerScreenshotTest : ComposeTest() {

    @Test
    fun drawer() {
        val privat = account("1", "Privat", "max.muster@gmx.de", 0xFF1A5FB4, 2)
        val arbeit = account("2", "Arbeit", "m.muster@firma.de", 0xFFB35400, 1)
        val verein = account("3", "Verein", "vorstand@tsv-beispiel.de", 0xFF0B7A6E, 0)
        val shop = account("4", "Shopping", "max.shop@web.de", 0xFF7A3FC2, 1)

        val folders = listOf(
            Triple(1L, FolderType.INBOX, 2),
            Triple(2L, FolderType.SENT, 0),
            Triple(3L, FolderType.DRAFTS, 1),
            Triple(4L, FolderType.TRASH, 0),
        ).map { (id, type, unread) ->
            val displayFolder = MailDisplayFolder(
                accountId = privat.id,
                folder = Folder(
                    id = LegacyFolderIdFactory.of(privat.id.value, id),
                    name = type.name,
                    type = type,
                    isLocalOnly = false,
                ),
                isInTopGroup = true,
                unreadMessageCount = unread,
                starredMessageCount = 0,
                pathDelimiter = "/",
            )
            DisplayTreeFolder(
                displayFolder = displayFolder,
                displayName = type.name,
                totalUnreadCount = unread,
                totalStarredCount = 0,
                children = persistentListOf(),
            )
        }

        val state = DrawerContract.State(
            config = DrawerConfig(showUnifiedFolders = true, showStarredCount = false, expandAllFolder = false),
            accounts = persistentListOf(
                UnifiedDisplayAccount(unreadMessageCount = 4, starredMessageCount = 0, hasError = false),
                privat,
                arbeit,
                verein,
                shop,
            ),
            selectedAccountId = privat.id,
            rootFolder = DisplayTreeFolder(
                displayFolder = null,
                displayName = null,
                totalUnreadCount = 3,
                totalStarredCount = 0,
                children = persistentListOf(*folders.toTypedArray()),
            ),
            selectedFolder = folders.first().displayFolder,
            selectedFolderId = folders.first().displayFolder?.folderId,
        )

        setContentWithTheme {
            DrawerContent(state = state, onEvent = {}, onTasksClick = {}, taskCount = 2)
        }

        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File(System.getenv("SCREENSHOT_DIR") ?: "build/screenshots").apply { mkdirs() }
        File(dir, "drawer.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun account(id: String, name: String, email: String, color: Long, unread: Int): MailDisplayAccount {
        val accountId = AccountIdFactory.of("00000000-0000-0000-0000-00000000000$id")
        return MailDisplayAccount(
            id = accountId,
            name = name,
            email = email,
            color = Color(color).toArgb(),
            avatar = Avatar.Monogram(accountId = accountId, value = name.take(1)),
            hasAutoExpandFolder = true,
            unreadMessageCount = unread,
            starredMessageCount = 0,
            hasError = false,
        )
    }
}
