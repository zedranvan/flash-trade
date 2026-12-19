package com.demo.model;

/**
 * 電子票轉贈成功結果（含舊票作廢與新票碼簽發資訊）
 */
public class TicketTransferResult {
    private Long sourceTicketId;
    private String sourceTicketCode;
    private Long newTicketId;
    private String newTicketCode;
    private String recipientUsername;
    private String recipientDisplayName;
    private String recipientEmail;
    private String status;

    public Long getSourceTicketId() { return sourceTicketId; }
    public void setSourceTicketId(Long sourceTicketId) { this.sourceTicketId = sourceTicketId; }
    public String getSourceTicketCode() { return sourceTicketCode; }
    public void setSourceTicketCode(String sourceTicketCode) { this.sourceTicketCode = sourceTicketCode; }
    public Long getNewTicketId() { return newTicketId; }
    public void setNewTicketId(Long newTicketId) { this.newTicketId = newTicketId; }
    public String getNewTicketCode() { return newTicketCode; }
    public void setNewTicketCode(String newTicketCode) { this.newTicketCode = newTicketCode; }
    public String getRecipientUsername() { return recipientUsername; }
    public void setRecipientUsername(String recipientUsername) { this.recipientUsername = recipientUsername; }
    public String getRecipientDisplayName() { return recipientDisplayName; }
    public void setRecipientDisplayName(String recipientDisplayName) { this.recipientDisplayName = recipientDisplayName; }
    public String getRecipientEmail() { return recipientEmail; }
    public void setRecipientEmail(String recipientEmail) { this.recipientEmail = recipientEmail; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
