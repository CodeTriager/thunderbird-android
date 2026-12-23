package com.fsck.k9.ui.workflow

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.k9mail.core.ui.compose.testing.ComposeTest
import app.k9mail.legacy.mailstore.MessageDetailsAccessor
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.mailstore.MessageMapper
import app.k9mail.legacy.message.controller.MessageReference
import app.k9mail.legacy.message.extractors.PreviewResult
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.fsck.k9.activity.MessageCompose
import com.fsck.k9.mail.Address
import com.fsck.k9.ui.attachmentedit.AttachmentEditViewModel
import com.fsck.k9.ui.attachmentedit.DocumentTemplate
import com.fsck.k9.ui.attachmentedit.EditDispatchers
import com.fsck.k9.ui.attachmentedit.EditableAttachment
import com.fsck.k9.ui.attachmentedit.ElementContent
import com.fsck.k9.ui.attachmentedit.FinishScreen
import com.fsck.k9.ui.attachmentedit.SourceKind
import com.fsck.k9.ui.attachmentedit.TemplateField
import com.fsck.k9.ui.attachmentedit.TextBox
import com.fsck.k9.ui.attachmentedit.TextSource
import com.fsck.k9.ui.attachmentedit.WorkflowFinish
import java.io.File
import java.util.GregorianCalendar
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.message.LegacyMessageIdFactory
import org.junit.After
import org.junit.Before
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "de-rDE-w390dp-h844dp-xxhdpi")
internal class WorkflowTest : ComposeTest() {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val outputDir: File get() = File(System.getenv("SCREENSHOT_DIR") ?: "build/screenshots").apply { mkdirs() }

    private val application = Workflow(
        id = "wf-aufnahme",
        name = "Aufnahmeantrag",
        senders = listOf("jugend@", "@brk-jugend.de"),
        subjectKeywords = listOf("Aufnahmeantrag", "Mitgliedsantrag"),
        attachmentKeywords = listOf("antrag"),
        outputs = listOf(
            WorkflowOutput(
                id = "reply",
                mode = SendMode.REPLY,
                body = "Hallo {vorname},\n\nanbei der unterschriebene Antrag ({anhaenge}).\n\nViele Grüße",
            ),
            WorkflowOutput(
                id = "office",
                mode = SendMode.NEW,
                to = listOf("geschaeftsstelle@example.org"),
                subject = "Aufnahmeantrag {name} vom {datum}",
                body = "Hallo,\n\nanbei der Aufnahmeantrag von {name}.",
            ),
        ),
    )

    @Before
    fun runOnTestThread() {
        EditDispatchers.io = Dispatchers.Unconfined
        EditDispatchers.render = Dispatchers.Unconfined
    }

    @After
    fun restoreDispatchers() {
        EditDispatchers.io = Dispatchers.IO
        EditDispatchers.render = Dispatchers.Default
    }

    // region Logic

    @Test
    fun matcher_needsSenderAndSubject() {
        val mail = MailFacts("Lisa Jugend", "jugend@brk-kv.de", "Aufnahmeantrag Max Muster", listOf("Antrag_Max.pdf"))
        assertThat(WorkflowMatcher.matches(application, mail)).isTrue()

        assertThat(WorkflowMatcher.matches(application, mail.copy(senderEmail = "info@example.org", senderName = "Info")))
            .isFalse()
        assertThat(WorkflowMatcher.matches(application, mail.copy(subject = "Einladung Sommerfest"))).isFalse()
        assertThat(WorkflowMatcher.matches(application, mail.copy(attachmentNames = listOf("Flyer.pdf")))).isFalse()
        // In the task list the attachment names are not known yet: having attachments is enough.
        assertThat(
            WorkflowMatcher.matches(application, mail.copy(attachmentNames = null, hasAttachments = true)),
        ).isTrue()
        // Umlauts and case do not matter.
        val umlaut = application.copy(subjectKeywords = listOf("Anträge"))
        assertThat(WorkflowMatcher.matches(umlaut, mail.copy(subject = "ANTRAEGE für März"))).isTrue()
        // A workflow without sender and subject is never suggested.
        assertThat(WorkflowMatcher.matches(Workflow(name = "Leer"), mail)).isFalse()
    }

    @Test
    fun placeholders_areFilled() {
        val context = WorkflowContext(
            senderName = "Lisa Jugend",
            senderEmail = "jugend@brk-kv.de",
            subject = "Aufnahmeantrag Max",
            attachmentNames = listOf("Antrag (bearbeitet).pdf"),
            today = GregorianCalendar(2026, 11, 12).time,
        )
        assertThat(context.fill("Hallo {vorname}, {Name} <{email}> – {betreff}, {datum}: {anhaenge} {unbekannt}"))
            .isEqualTo(
                "Hallo Lisa, Lisa Jugend <jugend@brk-kv.de> – Aufnahmeantrag Max, 12.12.2026: " +
                    "Antrag (bearbeitet).pdf {unbekannt}",
            )
    }

    @Test
    fun store_tracksPreparedEmails() {
        val store = WorkflowStore(app)
        store.save(application)
        assertThat(store.all().map { it.name }).containsExactly("Aufnahmeantrag")

        store.markPrepared("msg-1", application.id, "reply", listOf("reply", "office"))
        assertThat(store.doneFor("msg-1", application.id)?.finished).isEqualTo(false)
        store.markPrepared("msg-1", application.id, "office", listOf("reply", "office"))
        assertThat(store.doneFor("msg-1", application.id)?.finished).isEqualTo(true)

        store.reopen("msg-1", application.id)
        assertThat(store.doneFor("msg-1", application.id)).isNull()

        store.markDone("msg-2", application.id, dismissed = true)
        assertThat(store.doneFor("msg-2", application.id)?.dismissed).isEqualTo(true)

        store.delete(application.id)
        assertThat(store.all()).isEmpty()
        assertThat(store.done()).isEmpty()
    }

    @Test
    fun composeIntent_carriesPresets() {
        val run = WorkflowRun(application.id, reference(), "Lisa Jugend", "jugend@brk-kv.de", "Aufnahmeantrag Max")
        val file = WorkflowFile(Uri.parse("content://test/antrag.pdf"), "application/pdf", "Antrag (bearbeitet).pdf")

        val reply = WorkflowLauncher.composeIntent(app, run, application.outputs[0], listOf(file))
        assertThat(reply.action).isEqualTo(MessageCompose.ACTION_REPLY)
        assertThat(reply.getStringExtra(MessageCompose.EXTRA_MESSAGE_REFERENCE)).isEqualTo(run.messageReference)
        assertThat(reply.getStringExtra(MessageCompose.EXTRA_PRESET_SUBJECT)).isNull()
        assertThat(reply.getStringExtra(MessageCompose.EXTRA_PRESET_BODY)).isEqualTo(
            "Hallo Lisa,\n\nanbei der unterschriebene Antrag (Antrag (bearbeitet).pdf).\n\nViele Grüße",
        )

        val office = WorkflowLauncher.composeIntent(app, run, application.outputs[1], listOf(file))
        assertThat(office.action).isEqualTo(MessageCompose.ACTION_COMPOSE)
        assertThat(office.getStringExtra(MessageCompose.EXTRA_ACCOUNT)).isEqualTo(ACCOUNT_UUID)
        assertThat(office.getStringArrayListExtra(MessageCompose.EXTRA_PRESET_TO)!!.toList())
            .containsExactly("geschaeftsstelle@example.org")
        assertThat(office.getStringExtra(MessageCompose.EXTRA_PRESET_SUBJECT)!!.startsWith("Aufnahmeantrag Lisa Jugend vom "))
            .isTrue()
    }

    @Test
    fun taskFinder_findsMatchingEmailsInTheInbox() {
        val store = WorkflowStore(app)
        store.save(application)
        val accountId = AccountIdFactory.of(ACCOUNT_UUID)
        val account = mock<LegacyAccount> {
            on { id } doReturn accountId
            on { inboxFolderId } doReturn INBOX
            on { name } doReturn "Verein"
            on { email } doReturn "vorstand@example.org"
        }
        val accountManager = mock<LegacyAccountManager> { on { findAll() } doReturn listOf(account) }
        val now = 1_800_000_000_000L
        val messages = listOf(
            message("1", "jugend@brk-kv.de", "Lisa Jugend", "Aufnahmeantrag Max Muster", now - 1000),
            message("2", "jugend@brk-kv.de", "Lisa Jugend", "Einladung Zeltlager", now - 2000),
            message("3", "info@example.org", "Info", "Aufnahmeantrag", now - 3000),
            message("4", "jugend@brk-kv.de", "Lisa Jugend", "Mitgliedsantrag Erika", now - 4000),
        )
        val repository = mock<MessageListRepository> {
            on { getMessages(any(), any(), any(), any(), any<MessageMapper<Any>>()) } doAnswer { invocation ->
                val mapper = invocation.getArgument<MessageMapper<Any>>(4)
                messages.map { mapper.map(it) }
            }
        }
        val finder = WorkflowTaskFinder(accountManager, repository, store)

        val tasks = finder.find(now = now)
        assertThat(tasks.map { it.subject }).containsExactly("Aufnahmeantrag Max Muster", "Mitgliedsantrag Erika")
        assertThat(tasks.all { it.isOpen }).isTrue()
        assertThat(tasks.first().accountName).isEqualTo("Verein")

        store.markDone(tasks.first().messageReference, application.id)
        assertThat(finder.find(now = now).filter { it.isOpen }.map { it.subject }).containsExactly("Mitgliedsantrag Erika")
    }

    @Test
    fun taskFinder_queriesFoldersByTheirDatabaseId() {
        val store = WorkflowStore(app)
        store.save(application)
        val assigned = reference(uid = "42")
        store.assign(WorkflowAssignment(assigned, application.id, "Lisa", "lisa@example.org", "Beitritt", 0L))
        val account = mock<LegacyAccount> {
            on { id } doReturn AccountIdFactory.of(ACCOUNT_UUID)
            on { inboxFolderId } doReturn INBOX
            on { name } doReturn "Verein"
            on { email } doReturn "vorstand@example.org"
        }
        val accountManager = mock<LegacyAccountManager> { on { findAll() } doReturn listOf(account) }
        val queries = mutableListOf<List<String>>()
        val repository = mock<MessageListRepository> {
            on { getMessages(any(), any(), any(), any(), any<MessageMapper<Any>>()) } doAnswer { invocation ->
                queries += invocation.getArgument<Array<String>>(2).toList()
                emptyList()
            }
        }

        WorkflowTaskFinder(accountManager, repository, store).find(now = WorkflowTaskFinder.DEFAULT_DAYS * DAY_MILLIS)

        assertThat(queries).containsExactly(
            listOf(INBOX_DATABASE_ID.toString(), "0"),
            listOf("42", INBOX_DATABASE_ID.toString()),
        )
    }

    @Test
    fun advisor_learnsFromAssignedEmails() {
        val workflow = application.copy(attachmentKeywords = emptyList())
        fun assignment(email: String, subject: String, ref: String = email + subject) =
            WorkflowAssignment(ref, workflow.id, "Lisa", email, subject, 0L)

        // Recognized emails need no suggestion.
        assertThat(WorkflowAdvisor.triggerSuggestions(workflow, listOf(assignment("jugend@brk-kv.de", "Aufnahmeantrag Paul"))))
            .isEmpty()

        // Another sender and subject: both are suggested.
        val single = WorkflowAdvisor.triggerSuggestions(workflow, listOf(assignment("lisa@jrk-bayern.de", "Neuer Beitritt Paul")))
        assertThat(single).containsExactly(
            WorkflowSuggestion.AddSender(workflow.id, "lisa@jrk-bayern.de", 1),
            WorkflowSuggestion.AddSubjectWord(workflow.id, "Beitritt", 1),
        )

        // Several addresses of one domain become "@domain"; the shared subject word wins.
        val several = WorkflowAdvisor.triggerSuggestions(
            workflow,
            listOf(
                assignment("lisa@jrk-bayern.de", "AW: Beitrittserklärung Paul"),
                assignment("tom@jrk-bayern.de", "Beitrittserklärung Mia"),
            ),
        )
        assertThat(several).containsExactly(
            WorkflowSuggestion.AddSender(workflow.id, "@jrk-bayern.de", 2),
            WorkflowSuggestion.AddSubjectWord(workflow.id, "Beitrittserklärung", 2),
        )
        // Free mail domains are never generalized.
        val freeMail = WorkflowAdvisor.triggerSuggestions(
            workflow,
            listOf(assignment("a@gmx.de", "Aufnahmeantrag"), assignment("b@gmx.de", "Aufnahmeantrag")),
        )
        assertThat(freeMail.filterIsInstance<WorkflowSuggestion.AddSender>().map { it.sender })
            .containsExactly("a@gmx.de", "b@gmx.de")

        val applied = WorkflowAdvisor.apply(workflow, several.first())
        assertThat(applied.senders).containsExactly("jugend@", "@brk-jugend.de", "@jrk-bayern.de")
        assertThat(WorkflowMatcher.matches(applied, MailFacts("", "tom@jrk-bayern.de", "Aufnahmeantrag Mia"))).isTrue()
    }

    @Test
    fun taskFinder_includesAssignedEmailsAndSuggestsSimilarOnes() {
        val store = WorkflowStore(app)
        store.save(application)
        val accountId = AccountIdFactory.of(ACCOUNT_UUID)
        val account = mock<LegacyAccount> {
            on { id } doReturn accountId
            on { inboxFolderId } doReturn INBOX
            on { name } doReturn "Verein"
            on { email } doReturn "vorstand@example.org"
        }
        val accountManager = mock<LegacyAccountManager> { on { findAll() } doReturn listOf(account) }
        val now = 1_800_000_000_000L
        val messages = listOf(
            message("1", "lisa@jrk-bayern.de", "Lisa", "Beitritt Paul", now - 1000),
            message("2", "lisa@jrk-bayern.de", "Lisa", "Beitritt Mia", now - 2000),
            message("3", "info@example.org", "Info", "Newsletter", now - 3000),
        )
        val repository = mock<MessageListRepository> {
            on { getMessages(any(), any(), any(), any(), any<MessageMapper<Any>>()) } doAnswer { invocation ->
                val mapper = invocation.getArgument<MessageMapper<Any>>(4)
                messages.map { mapper.map(it) }
            }
        }
        val paul = MessageReference(accountId, INBOX, "1").toIdentityString()
        store.assign(WorkflowAssignment(paul, application.id, "Lisa", "lisa@jrk-bayern.de", "Beitritt Paul", now))

        val overview = WorkflowTaskFinder(accountManager, repository, store).scan(now = now, hasTemplates = false)

        assertThat(overview.tasks.map { it.subject to it.assigned }).containsExactly("Beitritt Paul" to true)
        val similar = overview.suggestions.filterIsInstance<WorkflowSuggestion.SimilarMail>()
        assertThat(similar.map { it.mail.subject }).containsExactly("Beitritt Mia")
        assertThat(overview.suggestions.filterIsInstance<WorkflowSuggestion.AddSender>().map { it.sender })
            .containsExactly("lisa@jrk-bayern.de")

        store.dismissSuggestion(similar.single().key)
        val again = WorkflowTaskFinder(accountManager, repository, store).scan(now = now, hasTemplates = false)
        assertThat(again.suggestions.filterIsInstance<WorkflowSuggestion.SimilarMail>()).isEmpty()
    }

    @Test
    fun bottomBar() {
        composeTestRule.setContent {
            ThunderbirdBoltTheme(darkTheme = false) {
                androidx.compose.foundation.layout.Column(
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Bottom,
                    modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                ) {
                    MailWorkflowBottomBar(selected = BottomTab.MAILS, openTasks = 2, onMails = {}, onWorkflows = {})
                }
            }
        }
        save("workflow_0_bottom_bar.png")
    }

    // endregion

    // region Screens

    @Test
    fun screens() {
        val viewModel = WorkflowViewModel(app)
        val office = application.outputs[1]
        viewModel.workflows = listOf(
            application,
            Workflow(
                id = "wf-rechnung",
                name = "Rechnung freigeben",
                subjectKeywords = listOf("Rechnung"),
                outputs = listOf(WorkflowOutput(mode = SendMode.FORWARD, to = listOf("kasse@example.org"))),
            ),
        )
        viewModel.tasks = listOf(
            task("Aufnahmeantrag Max Muster", 0, prepared = emptyList()),
            task("Mitgliedsantrag Erika Beispiel", 1, prepared = listOf("reply")),
            task("Aufnahmeantrag Tom", 9, prepared = listOf("reply", office.id), done = true),
        )
        viewModel.suggestions = listOf(
            WorkflowSuggestion.AddSender(application.id, "@jugendrotkreuz.de", 2),
            WorkflowSuggestion.SimilarMail(
                application.id,
                MailCandidate(reference("77"), "Lisa Jugend", "lisa@jugendrotkreuz.de", "Neuer Antrag Paul", 0L, true),
            ),
            WorkflowSuggestion.MissingText("wf-rechnung", "x"),
        )
        viewModel.templates = listOf(
            DocumentTemplate(
                id = "t1",
                name = "BRK Aufnahmeantrag",
                createdAt = GregorianCalendar(2026, 10, 8).timeInMillis,
                fingerprint = listOf("aufnahmeantrag"),
                pageAspects = listOf(0.707f, 0.707f),
                fields = listOf(
                    field(ElementContent.Signature(emptyList(), 0)),
                    field(ElementContent.Text("12.12.2026", 0, isDate = true)),
                    field(
                        ElementContent.Text(
                            "__.__.____",
                            0,
                            isDate = true,
                            source = TextSource(0, TextBox(0.1f, 0.1f, 0.2f, 0.12f), SourceKind.DATE),
                        ),
                    ),
                    field(ElementContent.CheckMark(0)),
                ),
            ),
        )
        val actions = object : WorkflowActions {
            override fun close() = Unit
            override fun startTask(task: WorkflowTask) = Unit
            override fun openMail(messageReference: String) = Unit
            override fun showMails() = Unit
            override fun createWorkflow() = Unit
            override fun confirmDeleteWorkflow(workflow: Workflow) = Unit
            override fun renameTemplate(template: DocumentTemplate) = Unit
            override fun confirmDeleteTemplate(template: DocumentTemplate) = Unit
        }
        var dark by androidx.compose.runtime.mutableStateOf(false)
        composeTestRule.setContent {
            ThunderbirdBoltTheme(darkTheme = dark) {
                net.thunderbird.components.ui.bolt.atom.Surface { WorkflowHome(viewModel, actions) }
            }
        }
        save("workflow_1_tasks.png")

        viewModel.showDone = true
        dark = true
        composeTestRule.waitForIdle()
        save("workflow_1b_tasks_dark.png")
        dark = false
        viewModel.showDone = false

        viewModel.tab = WorkflowViewModel.Tab.WORKFLOWS
        composeTestRule.waitForIdle()
        save("workflow_2_list.png")
        dark = true
        composeTestRule.waitForIdle()
        save("workflow_2b_list_dark.png")
        dark = false

        viewModel.edit(application)
        composeTestRule.waitForIdle()
        save("workflow_3_editor.png")
        viewModel.cancelEditing()

        viewModel.tab = WorkflowViewModel.Tab.TEMPLATES
        composeTestRule.waitForIdle()
        save("workflow_4_templates.png")
    }

    @Test
    fun finishScreen_showsWorkflowEmails() {
        val file = File(app.cacheDir, "Antrag_Max.png")
        val bitmap = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText("Aufnahmeantrag", 110f, 180f, Paint().apply { textSize = 52f })
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val viewModel = AttachmentEditViewModel(app).apply {
            initialize(listOf(EditableAttachment(Uri.fromFile(file), file.name, "image/png")), startIndex = 0)
        }
        composeTestRule.waitUntil(10_000) { viewModel.documents[0] is AttachmentEditViewModel.DocumentState.Ready }
        viewModel.addElement(0, 0.3f, 0.8f, 0.3f, 0.03f, ElementContent.Text("Max Muster", 0xFF1B1D22.toInt()))
        viewModel.next()

        val finish = WorkflowFinish(
            name = application.name,
            outputs = application.outputs.map { it to workflowOutputLabel(app, it, "Lisa Jugend") },
            prepared = setOf("reply"),
            onPrepare = {},
            onDone = {},
        )
        composeTestRule.setContent {
            ThunderbirdBoltTheme(darkTheme = false) {
                FinishScreen(viewModel, canReply = true, onReply = {}, onForward = {}, onSave = {}, workflow = finish)
            }
        }
        composeTestRule.waitForIdle()
        save("workflow_5_finish.png")
    }

    // endregion

    private fun task(subject: String, daysAgo: Int, prepared: List<String>, done: Boolean = false) = WorkflowTask(
        workflow = application,
        messageReference = reference(subject.hashCode().toString()),
        accountName = "Verein",
        senderName = "Lisa Jugend",
        senderEmail = "jugend@brk-kv.de",
        subject = subject,
        date = GregorianCalendar(2026, 11, 12 - daysAgo, 9, 30).timeInMillis,
        preparedOutputs = prepared,
        done = if (done) WorkflowDone("x", application.id, 0L, prepared) else null,
    )

    private fun field(content: ElementContent) = TemplateField(0, 0.1f, 0.1f, 0.2f, 0.03f, content, null)

    private fun reference(uid: String = "42") = MessageReference(AccountIdFactory.of(ACCOUNT_UUID), INBOX, uid)
        .toIdentityString()

    private fun message(uid: String, email: String, name: String, subject: String, date: Long) =
        object : MessageDetailsAccessor {
            override val id = LegacyMessageIdFactory.of(AccountIdFactory.of(ACCOUNT_UUID).value, uid.toLong())
            override val messageServerId = uid
            override val folderId = INBOX
            override val fromAddresses = listOf(Address(email, name))
            override val toAddresses = emptyList<Address>()
            override val ccAddresses = emptyList<Address>()
            override val messageDate = date
            override val internalDate = date
            override val subject: String? = subject
            override val preview: PreviewResult = PreviewResult.text("")
            override val isRead = false
            override val isStarred = false
            override val isAnswered = false
            override val isForwarded = false
            override val hasAttachments = true
            override val threadRoot = 0L
            override val threadCount = 1
        }

    private fun save(name: String) {
        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        assertThat(bitmap).isNotNull()
        File(outputDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val ACCOUNT_UUID = "a1b2c3d4-0000-4000-8000-000000000001"
        const val INBOX_DATABASE_ID = 7L
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
        val INBOX = LegacyFolderIdFactory.of(AccountIdFactory.of(ACCOUNT_UUID).value, INBOX_DATABASE_ID)
    }
}
