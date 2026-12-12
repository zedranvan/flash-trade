package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuditAction;
import com.demo.common.AuthInterceptor;
import com.demo.model.Order;
import com.demo.service.AuthService;
import com.demo.service.OrderService;
import com.demo.service.RefundService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 已支付訂單退款與不可變資金帳本介面
 */
@RestController
public class RefundController {
    private final RefundService refundService;
    private final OrderService orderService;

    public RefundController(RefundService refundService, OrderService orderService) {
        this.refundService = refundService;
        this.orderService = orderService;
    }

    @PostMapping("/api/orders/{id}/refund")
    public ApiResponse<Order> refundOrder(
        @PathVariable Long id,
        @RequestBody(required = false) RefundRequest req,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        Order order = orderService.getOrder(id);
        AuthInterceptor.ensureOwnerOrAdmin(order.userId(), user, "無權退款他人訂單");
        String reason = req == null ? null : req.reason();
        return ApiResponse.ok(refundService.refundOrder(id, reason));
    }

    @AuditAction(action = "ADMIN_REFUND_ORDER", targetType = "ORDER")
    @PostMapping("/api/admin/orders/{id}/refund")
    public ApiResponse<Order> adminRefundOrder(
        @PathVariable Long id,
        @RequestBody(required = false) RefundRequest req
    ) {
        String reason = (req == null || req.reason() == null || req.reason().isBlank())
            ? "ADMIN_REFUND"
            : req.reason();
        return ApiResponse.ok(refundService.refundOrder(id, reason));
    }

    @GetMapping("/api/admin/ledger")
    public ApiResponse<RefundService.LedgerSnapshot> listLedger(
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "15") int size
    ) {
        return ApiResponse.ok(refundService.listLedger(page, size));
    }

    public record RefundRequest(String reason) {}
}
