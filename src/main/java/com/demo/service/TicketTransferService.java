package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.TicketMapper;
import com.demo.mapper.UserMapper;
import com.demo.model.Ticket;
import com.demo.model.TicketTransferRequest;
import com.demo.model.TicketTransferResult;
import com.demo.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 電子票安全轉贈服務：
 * - FOR UPDATE 鎖定原票（與閘機核銷、訂單退票形成嚴格併發互斥）
 * - 原票置為 TRANSFERRED 永久失效，同時向收票人簽發全新二維碼票碼，徹底杜絕截圖一票多用
 * - 同事務寫入 ticket_transfers 審計紀錄與 Outbox 郵件通知事件
 */
@Service
public class TicketTransferService {
    private final TicketMapper ticketMapper;
    private final UserMapper userMapper;
    private OutboxService outboxService;

    public TicketTransferService(TicketMapper ticketMapper, UserMapper userMapper) {
        this.ticketMapper = ticketMapper;
        this.userMapper = userMapper;
    }

    @Autowired(required = false)
    public void setOutboxService(OutboxService outboxService) {
        this.outboxService = outboxService;
    }

    @Transactional
    public TicketTransferResult transferTicket(Long ticketId, TicketTransferRequest req, AuthService.AuthUser sender) {
        if (req == null || req.getRecipient() == null || req.getRecipient().isBlank()) {
            throw new BizException(400, "請輸入好友的註冊電子郵箱或用戶名");
        }
        String identifier = req.getRecipient().trim().toLowerCase(Locale.ROOT);
        String note = (req.getNote() == null || req.getNote().isBlank()) ? null : req.getNote().trim();
        if (note != null && note.length() > 240) {
            throw new BizException(400, "附言不可超過 240 個字元");
        }

        Ticket source = ticketMapper.findByIdForUpdate(ticketId);
        if (source == null) {
            throw new BizException(404, "電子票不存在");
        }
        if (!source.userId().equals(sender.userId())) {
            throw new BizException(403, "無權轉贈他人的電子票");
        }
        if (!"UNUSED".equals(source.status())) {
            throw new BizException(409, "僅未使用的有效電子票可轉贈，當前狀態：" + source.status());
        }

        User recipient = userMapper.findByUsernameOrEmail(identifier);
        if (recipient == null) {
            recipient = userMapper.findByUsername(identifier);
        }
        if (recipient == null) {
            throw new BizException(404, "找不到收票人帳號，請確認對方已註冊的電子郵箱或用戶名");
        }
        if (recipient.id().equals(sender.userId())) {
            throw new BizException(400, "不能將電子票轉贈給自己");
        }

        int marked = ticketMapper.markTransferred(source.id());
        if (marked == 0) {
            throw new BizException(409, "電子票狀態已變更，轉贈失敗");
        }

        String newCode = "TKT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        Long newTicketId = ticketMapper.insertTicketReturningId(
            source.orderId(),
            recipient.id(),
            source.tierId(),
            newCode
        );

        ticketMapper.insertTransferRecord(
            source.id(),
            newTicketId,
            sender.userId(),
            recipient.id(),
            identifier,
            note
        );

        if (outboxService != null) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("orderId", source.orderId());
            payload.put("sourceTicketId", source.id());
            payload.put("newTicketId", newTicketId);
            payload.put("newTicketCode", newCode);
            payload.put("senderName", sender.displayName() != null ? sender.displayName() : sender.username());
            payload.put("recipientUserId", recipient.id());
            payload.put("recipientEmail", recipient.email() == null ? "" : recipient.email());
            payload.put("note", note == null ? "" : note);
            outboxService.enqueue("TICKET", String.valueOf(newTicketId), "TICKET_TRANSFERRED", payload);
        }

        TicketTransferResult res = new TicketTransferResult();
        res.setSourceTicketId(source.id());
        res.setSourceTicketCode(source.ticketCode());
        res.setNewTicketId(newTicketId);
        res.setNewTicketCode(newCode);
        res.setRecipientUsername(recipient.username());
        res.setRecipientDisplayName(recipient.displayName());
        res.setRecipientEmail(recipient.email());
        res.setStatus("TRANSFERRED");
        return res;
    }
}
