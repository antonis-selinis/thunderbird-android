package com.fsck.k9.activity.account.identity

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import com.fsck.k9.ui.helper.DisplayHtmlUiFactory
import com.fsck.k9.view.WebViewConfigProvider
import net.thunderbird.core.common.mail.html.HtmlSettings
import net.thunderbird.feature.mail.message.composer.html.MessageComposerHtmlSettingsProvider
import net.thunderbird.feature.mail.message.composer.signature.HtmlSignatureSanitizer
import net.thunderbird.feature.mail.message.reader.api.css.CssClassNameProvider
import net.thunderbird.feature.mail.message.reader.api.html.MessageReaderHtmlSettingsProvider
import org.junit.Test
import org.mockito.kotlin.mock

class LegacyIdentitySignatureWebViewConfiguratorTest {

    @Test
    fun `buildSignatureHtmlPreviewText() should keep line breaks of plain text signature`() {
        // Arrange
        val testSubject = createTestSubject()

        // Act
        val result = testSubject.buildSignatureHtmlPreviewText("Best Regards,\n\nYour Name", isHtml = false)

        // Assert
        assertThat(result).isNotNull().contains("""<div dir="auto">Best Regards,<br><br>Your Name</div>""")
    }

    @Test
    fun `buildSignatureHtmlPreviewText() should display markup in plain text signature as text`() {
        // Arrange
        val testSubject = createTestSubject()

        // Act
        val result = testSubject.buildSignatureHtmlPreviewText("<b>Your Name</b>", isHtml = false)

        // Assert
        assertThat(result).isNotNull().contains("""<div dir="auto">&lt;b&gt;Your Name&lt;/b&gt;</div>""")
    }

    @Test
    fun `buildSignatureHtmlPreviewText() should sanitize HTML signature`() {
        // Arrange
        val testSubject = createTestSubject(
            htmlSignatureSanitizer = { html -> html.replace("<script></script>", "") },
        )

        // Act
        val result = testSubject.buildSignatureHtmlPreviewText("<b>Your\nName</b><script></script>", isHtml = true)

        // Assert
        assertThat(result).isNotNull().all {
            contains("<b>Your\nName</b>")
            doesNotContain("<script>")
        }
    }

    @Test
    fun `buildSignatureHtmlPreviewText() without signature should return null`() {
        // Arrange
        val testSubject = createTestSubject()

        // Act
        val result = testSubject.buildSignatureHtmlPreviewText(signature = null, isHtml = false)

        // Assert
        assertThat(result).isNull()
    }

    private fun createTestSubject(
        htmlSignatureSanitizer: HtmlSignatureSanitizer = HtmlSignatureSanitizer { it },
    ) = LegacyIdentitySignatureWebViewConfigurator(
        webViewConfigProvider = mock<WebViewConfigProvider>(),
        displayHtmlUiFactory = DisplayHtmlUiFactory(
            cssClassNameProvider = FakeCssClassNameProvider(),
            cssStyleProviders = emptyList(),
            messageReaderHtmlSettingsProvider = FakeHtmlSettingsProvider(),
            messageComposerHtmlSettingsProvider = FakeHtmlSettingsProvider(),
        ),
        htmlSignatureSanitizer = htmlSignatureSanitizer,
    )

    private class FakeHtmlSettingsProvider : MessageReaderHtmlSettingsProvider, MessageComposerHtmlSettingsProvider {
        override fun create() = HtmlSettings(useDarkMode = false, useFixedWidthFont = false)
    }

    private class FakeCssClassNameProvider(
        override val defaultNamespaceClassName: String = "mock defaultNamespaceClassName",
        override val rootClassName: String = "mock rootClassName",
        override val mainContentClassName: String = "mock mainContentClassName",
        override val plainTextMessagePreClassName: String = "mock plainTextMessagePreClassName",
        override val signatureClassName: String = "mock signatureClassName",
    ) : CssClassNameProvider
}
