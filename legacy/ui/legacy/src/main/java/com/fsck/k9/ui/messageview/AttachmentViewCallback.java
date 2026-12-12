package com.fsck.k9.ui.messageview;


import com.fsck.k9.mailstore.AttachmentViewInfo;


public interface AttachmentViewCallback {
    void onViewAttachment(AttachmentViewInfo attachment);
    void onSaveAttachment(AttachmentViewInfo attachment);

    /** Opens the editor for PDF/image attachments (text, signature, marks). */
    default void onEditAttachments(java.util.List<AttachmentViewInfo> attachments) {
    }
}
