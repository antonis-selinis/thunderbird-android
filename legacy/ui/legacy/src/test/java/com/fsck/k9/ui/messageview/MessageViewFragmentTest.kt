package com.fsck.k9.ui.messageview

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.view.Window
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.core.net.toUri
import app.k9mail.legacy.message.controller.MessageReference
import app.k9mail.legacy.message.controller.MessagingListener
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import com.eygraber.uri.Uri as KmpUri
import com.eygraber.uri.toAndroidUri
import com.fsck.k9.FakeLegacyAccount
import com.fsck.k9.activity.MessageLoaderHelper
import com.fsck.k9.activity.MessageLoaderHelper.MessageLoaderCallbacks
import com.fsck.k9.activity.MessageLoaderHelperFactory
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.helper.MessageHelper
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Part
import com.fsck.k9.mailstore.AttachmentViewInfo
import com.fsck.k9.mailstore.LocalBodyPart
import com.fsck.k9.mailstore.LocalMessage
import com.fsck.k9.provider.RawMessageProvider
import com.fsck.k9.ui.R
import com.fsck.k9.ui.helper.RelativeDateTimeFormatter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.components.core.outcome.Outcome
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.android.common.contact.ContactRepository
import net.thunderbird.core.android.testing.RobolectricTest
import net.thunderbird.core.common.appConfig.PlatformConfigProvider
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.core.preference.GeneralSettings
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.core.preference.display.visualSettings.DisplayVisualSettings
import net.thunderbird.core.preference.display.visualSettings.DisplayVisualSettingsPreferenceManager
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListPreferencesManager
import net.thunderbird.core.ui.animation.manager.AnimationManager
import net.thunderbird.core.ui.theme.api.FeatureThemeProvider
import net.thunderbird.core.ui.theme.manager.ThemeManager
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager
import net.thunderbird.feature.mail.message.export.DefaultMessageFileNameSuggester
import net.thunderbird.feature.mail.message.export.MessageExportResult
import net.thunderbird.feature.mail.message.export.MessageExporter
import net.thunderbird.feature.mail.message.export.MessageFileNameSuggester
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions
import net.thunderbird.feature.mail.message.reader.api.strategy.ReplyActionStrategy
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderViewContract
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.fakes.RoboMenuItem

class MessageViewFragmentTest : RobolectricTest() {
    private val account = FakeLegacyAccount.create()
    private val messageReference = MessageReference(
        accountId = account.id,
        folderId = LegacyFolderIdFactory.of(account.id.value, 1L),
        uid = "uid-1",
    )
    private val attachmentPart = LocalBodyPart(account.id, null, 1L, 42L)
    private val attachment = AttachmentViewInfo(
        mimeType = "application/pdf",
        displayName = "document.pdf",
        size = 42L,
        internalUri = "content://internal/attachment".toUri(),
        inlineAttachment = false,
        part = attachmentPart,
        isContentAvailable = false,
    )
    private val documentUri = "content://document/path".toUri()

    private val messageExporter = FakeMessageExporter()
    private val attachmentLoadingController = FakeAttachmentLoadingController()
    private lateinit var messageLoaderCallbacks: MessageLoaderCallbacks

    @Before
    fun setUp() {
        startKoin {
            modules(createTestModule())
        }
        Robolectric.setupContentProvider(RawMessageProvider::class.java)
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `selecting a document for EML export should export the message to it`() {
        // Arrange
        val activity = createActivityWithLoadedMessage()

        // Act
        activity.clickExportEml()
        activity.finishDocumentPicker(documentUri)

        // Assert
        assertThat(messageExporter.destinationUris).containsExactly(documentUri)
        assertThat(attachmentLoadingController.loadedParts).isEmpty()
    }

    @Test
    fun `saving an attachment after canceling EML export should save the attachment`() {
        // Arrange
        val activity = createActivityWithLoadedMessage()
        activity.clickExportEml()
        activity.cancelDocumentPicker()

        // Act
        activity.testSubject.onSaveAttachment(attachment)
        activity.finishDocumentPicker(documentUri)

        // Assert
        assertThat(messageExporter.destinationUris).isEmpty()
        assertThat(attachmentLoadingController.loadedParts).containsExactly(attachmentPart)
    }

    private fun createActivityWithLoadedMessage(): TestActivity {
        val activity = Robolectric.buildActivity(TestActivity::class.java).setup().get()
        val testSubject = MessageViewFragment.newInstance(messageReference, showAccountIndicator = false)
        activity.supportFragmentManager.beginTransaction()
            .add(android.R.id.content, testSubject)
            .commitNow()
        testSubject.setMenuVisibility(true)
        messageLoaderCallbacks.onMessageDataLoadFinished(createMessage())
        return activity
    }

    private fun createMessage(): LocalMessage = mock {
        on { from } doReturn emptyArray()
        on { getRecipients(any()) } doReturn emptyArray()
        on { subject } doReturn "Subject"
    }

    private val TestActivity.testSubject: MessageViewFragment
        get() = supportFragmentManager.findFragmentById(android.R.id.content) as MessageViewFragment

    private fun TestActivity.clickExportEml() {
        onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, RoboMenuItem(R.id.export_eml))
    }

    private fun TestActivity.finishDocumentPicker(uri: Uri) {
        val request = shadowOf(this).nextStartedActivityForResult
        shadowOf(this).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(uri))
    }

    private fun TestActivity.cancelDocumentPicker() {
        val request = shadowOf(this).nextStartedActivityForResult
        shadowOf(this).receiveResult(request.intent, Activity.RESULT_CANCELED, null)
    }

    private fun createTestModule() = module {
        single<MessageExporter> { messageExporter }
        single<MessageFileNameSuggester> { DefaultMessageFileNameSuggester() }
        single<AttachmentLoadingController> { attachmentLoadingController }
        single<FeatureFlagProvider> { FeatureFlagProvider { FeatureFlagResult.Enabled } }
        single<GeneralSettingsManager> { FakeGeneralSettingsManager() }
        single<FeatureThemeProvider> { FakeFeatureThemeProvider() }
        single<Logger> { TestLogger() }
        single<ReplyActionStrategy<LegacyAccount, Message>> {
            ReplyActionStrategy { _, _ -> ReplyActions(defaultAction = null) }
        }
        single<LegacyAccountManager> {
            mock { on { findById(account.id) } doReturn account }
        }
        single<ThemeManager> {
            mock { on { messageViewThemeResourceId } doReturn R.style.Theme_Legacy_Test }
        }
        single<OutboxFolderManager> {
            mock {
                on { getOutboxFolderIdSync(any()) } doReturn LegacyFolderIdFactory.of(account.id.value, 2L)
            }
        }
        single<MessageLoaderHelperFactory> {
            mock {
                on { createForMessageView(any(), any(), any(), any()) } doAnswer { invocation ->
                    messageLoaderCallbacks = invocation.getArgument(3)
                    mock<MessageLoaderHelper>()
                }
            }
        }
        single<DisplayVisualSettingsPreferenceManager> {
            mock { on { getConfig() } doReturn DisplayVisualSettings() }
        }
        single<MessageListPreferencesManager> { mock(defaultAnswer = RETURNS_DEEP_STUBS) }
        single<MessagingController> { mock() }
        single<MessageHelper> { mock() }
        single<ContactRepository> { mock() }
        single<AnimationManager> { mock() }
        single<MessageViewRecipientFormatter> { mock() }
        single<RelativeDateTimeFormatter> { mock() }
        viewModel<MessageReaderViewContract.ViewModel<Part>> { mock() }
    }

    class TestActivity : AppCompatActivity(), MessageViewFragment.MessageViewFragmentListener {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Legacy_Test)
            super.onCreate(savedInstanceState)
        }

        override fun onForward(messageReference: MessageReference, decryptionResultForReply: Parcelable?) = Unit
        override fun onForwardAsAttachment(
            messageReference: MessageReference,
            decryptionResultForReply: Parcelable?,
        ) = Unit

        override fun onEditAsNewMessage(messageReference: MessageReference) = Unit
        override fun onReplyAll(messageReference: MessageReference, decryptionResultForReply: Parcelable?) = Unit
        override fun onReply(messageReference: MessageReference, decryptionResultForReply: Parcelable?) = Unit
        override fun setProgress(enable: Boolean) = Unit
        override fun performNavigationAfterMessageRemoval() = Unit
        override fun performNavigationAfterMarkAsUnread() = Unit
    }

    private class FakeMessageExporter : MessageExporter {
        val destinationUris = mutableListOf<Uri>()

        override suspend fun export(
            sourceUri: KmpUri,
            destinationUri: KmpUri,
        ): MessageExportResult {
            destinationUris += destinationUri.toAndroidUri()
            return Outcome.Success(Unit)
        }
    }

    private class FakeAttachmentLoadingController : AttachmentLoadingController {
        val loadedParts = mutableListOf<Part?>()

        override fun loadAttachment(part: Part?, listener: MessagingListener) {
            loadedParts += part
        }
    }

    private class FakeFeatureThemeProvider : FeatureThemeProvider {
        @Composable
        override fun WithTheme(content: @Composable () -> Unit) = Unit

        @Composable
        override fun WithTheme(darkTheme: Boolean, content: @Composable () -> Unit) = Unit
    }

    private class FakeGeneralSettingsManager : GeneralSettingsManager {
        private val settings = GeneralSettings(
            platformConfigProvider = object : PlatformConfigProvider {
                override val isDebug: Boolean = true
            },
        )

        override fun getSettings(): GeneralSettings = getConfig()
        override fun getSettingsFlow(): Flow<GeneralSettings> = getConfigFlow()
        override fun getConfig(): GeneralSettings = settings
        override fun getConfigFlow(): Flow<GeneralSettings> = flowOf(settings)
        override fun save(config: GeneralSettings) = Unit
    }
}
