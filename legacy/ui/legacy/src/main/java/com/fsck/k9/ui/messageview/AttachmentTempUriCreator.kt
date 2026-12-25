package com.fsck.k9.ui.messageview

import android.content.Context
import android.net.Uri
import androidx.annotation.WorkerThread
import com.fsck.k9.provider.AttachmentTempFileProvider
import java.io.IOException

/**
 * Creates a content URI for a temporary copy of an attachment, so it can be shared with other apps.
 */
internal fun interface AttachmentTempUriCreator {
    @WorkerThread
    @Throws(IOException::class)
    fun create(context: Context, contentUri: Uri, displayName: String?): Uri
}

internal val DefaultAttachmentTempUriCreator = AttachmentTempUriCreator { context, contentUri, displayName ->
    AttachmentTempFileProvider.createTempUriForContentUri(context, contentUri, displayName)
}
