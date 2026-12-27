package com.fsck.k9.activity.account.identity

import android.widget.CompoundButton
import android.widget.EditText
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.fsck.k9.message.html.HtmlConverter
import com.fsck.k9.ui.helper.DisplayHtmlUiFactory
import com.fsck.k9.view.MessageWebView
import com.fsck.k9.view.WebViewConfigProvider
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.thunderbird.core.android.webkit.WebViewConfig
import net.thunderbird.feature.mail.message.composer.signature.HtmlSignatureSanitizer
import net.thunderbird.feature.mail.message.composer.signature.configureForSignaturePreview

internal class LegacyIdentitySignatureWebViewConfigurator(
    private val webViewConfigProvider: WebViewConfigProvider,
    displayHtmlUiFactory: DisplayHtmlUiFactory,
    private val htmlSignatureSanitizer: HtmlSignatureSanitizer,
) {
    companion object {
        val PREVIEW_DEBOUNCE = 300.milliseconds
    }

    private val displayHtml = displayHtmlUiFactory.createForMessageCompose()
    private val signatureHtml = MutableStateFlow<String?>(value = null)
    private val signatureIsHtml = MutableStateFlow(value = false)

    fun buildWebConfig(): WebViewConfig = webViewConfigProvider.createForMessageCompose()

    fun buildSignatureHtmlPreviewText(signature: String?, isHtml: Boolean): String? {
        if (signature == null) return null

        val messageContent = if (isHtml) {
            htmlSignatureSanitizer.sanitize(html = signature)
        } else {
            HtmlConverter.textToHtmlFragment(signature)
        }
        return displayHtml.wrapMessageContent(messageContent)
    }

    @OptIn(FlowPreview::class)
    fun configureWebView(
        scope: CoroutineScope,
        lifecycle: Lifecycle,
        webview: MessageWebView,
        signatureEditText: EditText,
        signatureIsHtmlCheckBox: CompoundButton,
        webViewConfig: WebViewConfig = buildWebConfig(),
    ) {
        webview.configureForSignaturePreview(webViewConfig)
        signatureEditText.doAfterTextChanged { signature ->
            println("[signature] after text changed. from ${signatureHtml.value} to $signature")

            signatureHtml.update { signature?.toString() }
        }
        signatureIsHtml.update { signatureIsHtmlCheckBox.isChecked }
        signatureIsHtmlCheckBox.setOnCheckedChangeListener { _, isChecked ->
            signatureIsHtml.update { isChecked }
        }

        scope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                combine(signatureHtml, signatureIsHtml, ::Pair)
                    .debounce(PREVIEW_DEBOUNCE)
                    .collect { (signature, isHtml) ->
                        println("[signature] html update to $signature")
                        webview.displayHtmlContentWithInlineAttachments(
                            htmlText = buildSignatureHtmlPreviewText(signature, isHtml).orEmpty(),
                            attachmentResolver = null,
                            onPageFinishedListener = {},
                        )
                    }
            }
        }
    }
}
