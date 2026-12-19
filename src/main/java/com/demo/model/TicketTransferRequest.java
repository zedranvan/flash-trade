package com.demo.model;

/**
 * 電子票轉贈請求（支援填入好友的電子郵箱或用戶名）
 */
public class TicketTransferRequest {
    private String recipient;
    private String note;

    public String getRecipient() { return recipient; }
    public void setRecipient(String recipient) { this.recipient = recipient; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
}
