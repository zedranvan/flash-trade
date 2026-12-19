package com.demo;

import com.demo.common.BizException;
import com.demo.mapper.*;
import com.demo.model.*;
import com.demo.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TicketTransferAndEmailTest {

    @Test
    void transferTicketInvalidatesSourceIssuesFreshCodeAndEnqueuesOutbox() {
        TicketMapper ticketMapper = mock(TicketMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        OutboxService outboxService = mock(OutboxService.class);

        TicketTransferService service = new TicketTransferService(ticketMapper, userMapper);
        service.setOutboxService(outboxService);

        Ticket src = new Ticket(
            100L, 10L, 1L, 7L, "TKT-OLD11111", "UNUSED", null, OffsetDateTime.now(), null
        );
        User recipient = new User(
            2L, "bob", "hash", "Bob", "USER", OffsetDateTime.now(), "bob@example.com", null, null, true
        );
        AuthService.AuthUser sender = new AuthService.AuthUser(1L, "alice", "Alice", "USER");

        when(ticketMapper.findByIdForUpdate(100L)).thenReturn(src);
        when(userMapper.findByUsernameOrEmail("bob@example.com")).thenReturn(recipient);
        when(ticketMapper.markTransferred(100L)).thenReturn(1);
        when(ticketMapper.insertTicketReturningId(eq(10L), eq(2L), eq(7L), anyString())).thenReturn(101L);

        TicketTransferRequest req = new TicketTransferRequest();
        req.setRecipient("BOB@example.com");
        req.setNote("Enjoy the concert!");

        TicketTransferResult res = service.transferTicket(100L, req, sender);
        assertEquals(100L, res.getSourceTicketId());
        assertEquals(101L, res.getNewTicketId());
        assertNotEquals("TKT-OLD11111", res.getNewTicketCode());
        assertTrue(res.getNewTicketCode().startsWith("TKT-"));
        assertEquals("bob", res.getRecipientUsername());

        verify(ticketMapper).insertTransferRecord(eq(100L), eq(101L), eq(1L), eq(2L), eq("bob@example.com"), eq("Enjoy the concert!"));
        verify(outboxService).enqueue(eq("TICKET"), eq("101"), eq("TICKET_TRANSFERRED"), anyMap());
    }

    @Test
    void transferEnforcesOwnerStatusAndSelfTransferGuards() {
        TicketMapper ticketMapper = mock(TicketMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        TicketTransferService service = new TicketTransferService(ticketMapper, userMapper);

        AuthService.AuthUser alice = new AuthService.AuthUser(1L, "alice", "Alice", "USER");
        TicketTransferRequest req = new TicketTransferRequest();
        req.setRecipient("bob");

        // Foreign ticket -> 403
        when(ticketMapper.findByIdForUpdate(50L)).thenReturn(
            new Ticket(50L, 10L, 99L, 7L, "TKT-99", "UNUSED", null, OffsetDateTime.now(), null)
        );
        BizException ex403 = assertThrows(BizException.class, () -> service.transferTicket(50L, req, alice));
        assertEquals(403, ex403.getCode());

        // Already USED -> 409
        when(ticketMapper.findByIdForUpdate(51L)).thenReturn(
            new Ticket(51L, 10L, 1L, 7L, "TKT-51", "USED", "GATE-1", OffsetDateTime.now(), OffsetDateTime.now())
        );
        BizException ex409 = assertThrows(BizException.class, () -> service.transferTicket(51L, req, alice));
        assertEquals(409, ex409.getCode());

        // Self-transfer -> 400
        when(ticketMapper.findByIdForUpdate(52L)).thenReturn(
            new Ticket(52L, 10L, 1L, 7L, "TKT-52", "UNUSED", null, OffsetDateTime.now(), null)
        );
        when(userMapper.findByUsernameOrEmail("alice")).thenReturn(
            new User(1L, "alice", "hash", "Alice", "USER", OffsetDateTime.now())
        );
        TicketTransferRequest selfReq = new TicketTransferRequest();
        selfReq.setRecipient("alice");
        BizException ex400 = assertThrows(BizException.class, () -> service.transferTicket(52L, selfReq, alice));
        assertEquals(400, ex400.getCode());
    }

    @Test
    void refundIsBlockedWith409WhenOrderContainsTransferredTicket() {
        OrderMapper orderMapper = mock(OrderMapper.class);
        TicketMapper ticketMapper = mock(TicketMapper.class);
        RefundService refundService = new RefundService(
            orderMapper, ticketMapper, mock(EventMapper.class), mock(LedgerMapper.class),
            mock(PromoCodeService.class), mock(WaitlistService.class),
            mock(TicketCacheService.class), mock(OutboxService.class)
        );

        Order paidOrder = new Order(
            30L, 1L, 7L, 1, 2800, null, 0, "PAID", "idem-30", "STRIPE-pi_1",
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(10), OffsetDateTime.now()
        );
        when(orderMapper.findByIdForUpdate(30L)).thenReturn(paidOrder);
        when(ticketMapper.findByOrderIdForUpdate(30L)).thenReturn(List.of(
            new Ticket(88L, 30L, 1L, 7L, "TKT-OLD", "TRANSFERRED", null, OffsetDateTime.now(), null)
        ));

        BizException ex = assertThrows(BizException.class, () -> refundService.refundOrder(30L, "TRY_AFTER_TRANSFER"));
        assertEquals(409, ex.getCode());
    }

    @Test
    void emailServiceDryRunAndHtmlEscapingWorkSafely() {
        EmailNotificationService emailService = new EmailNotificationService(
            "https://api.resend.com/emails", "", "FlashTrade <onboarding@resend.dev>",
            "https://flash-trade-bwz3.onrender.com", new ObjectMapper()
        );
        assertFalse(emailService.isEnabled());
        assertFalse(emailService.sendHtmlEmail("alice@example.com", "Test", "<p>Hi</p>"));

        String html = emailService.buildTicketTransferredHtml("<script>alert(1)</script>", "TKT-NEW12345", 10L, "Hi <friend>");
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("TKT-NEW12345"));
    }
}
