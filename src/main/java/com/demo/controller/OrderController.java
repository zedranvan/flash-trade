package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.common.BizException;
import com.demo.model.Order;
import com.demo.model.PayOrderRequest;
import com.demo.model.PlaceOrderRequest;
import com.demo.service.AuthService;
import com.demo.service.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ApiResponse<Order> placeOrder(@RequestBody PlaceOrderRequest req, HttpServletRequest request) {
        AuthService.AuthUser user = currentUser(request);
        Order order = orderService.placeOrder(user.userId(), req.tierId(), req.quantity(), req.idempotencyKey(), req.promoCode());
        return ApiResponse.ok(order);
    }

    @GetMapping("/{id}")
    public ApiResponse<Order> getOrder(@PathVariable Long id, HttpServletRequest request) {
        Order order = orderService.getOrder(id);
        ensureOwnerOrAdmin(order, currentUser(request));
        return ApiResponse.ok(order);
    }

    @GetMapping
    public ApiResponse<List<Order>> listMyOrders(HttpServletRequest request) {
        AuthService.AuthUser user = currentUser(request);
        return ApiResponse.ok(orderService.listUserOrders(user.userId()));
    }

    @PostMapping("/{id}/pay")
    public ApiResponse<Order> payOrder(
        @PathVariable Long id,
        @RequestBody PayOrderRequest req,
        HttpServletRequest request
    ) {
        Order order = orderService.getOrder(id);
        ensureOwnerOrAdmin(order, currentUser(request));
        return ApiResponse.ok(orderService.payOrder(id, req.paymentNo()));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Order> cancelOrder(@PathVariable Long id, HttpServletRequest request) {
        Order order = orderService.getOrder(id);
        ensureOwnerOrAdmin(order, currentUser(request));
        return ApiResponse.ok(orderService.cancelOrder(id));
    }

    private AuthService.AuthUser currentUser(HttpServletRequest request) {
        return (AuthService.AuthUser) request.getAttribute(AuthInterceptor.ATTR_AUTH_USER);
    }

    private void ensureOwnerOrAdmin(Order order, AuthService.AuthUser user) {
        if (!"ADMIN".equals(user.role()) && !order.userId().equals(user.userId())) {
            throw new BizException(403, "無權操作他人訂單");
        }
    }
}
