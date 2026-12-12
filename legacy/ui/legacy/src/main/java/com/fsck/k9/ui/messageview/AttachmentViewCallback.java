package com.fsck.k9.ui.messageview;


import com.fsck.k9.mailstore.AttachmentViewInfo;


public interface AttachmentViewCallback {
    void onViewAttachment(AttachmentViewInfo attachment);
    void onSaveAttachment(AttachmentViewInfo attachment);

    /** Opens the editor for PDF/image attachments (text, signature, marks). */
    default void onEditAttachments(java.util.List<AttachmentViewInfo> attachments) {
    }

    /** Workflows that apply to the shown email. */
    default java.util.List<com.fsck.k9.ui.workflow.Workflow> workflowsFor(
            com.fsck.k9.mailstore.MessageViewInfo messageViewInfo) {
        return java.util.Collections.emptyList();
    }

    /** Starts a workflow; {@code attachments} are all (non-inline) attachments of the email. */
    default void onStartWorkflow(String workflowId, java.util.List<AttachmentViewInfo> attachments) {
    }

    /** Whether any workflow exists (then emails can be processed with one by hand). */
    default boolean hasWorkflows() {
        return false;
    }

    /** Lets the user pick a workflow for the shown email. */
    default void onChooseWorkflow(java.util.List<AttachmentViewInfo> attachments) {
    }

    /** Called once the attachments are shown, e.g. to continue a workflow started from the task list. */
    default void onAttachmentsShown(java.util.List<AttachmentViewInfo> attachments) {
    }
}
