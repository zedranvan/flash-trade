package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.common.RateLimit;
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

    @RateLimit(maxRequests = 15, windowSeconds = 10)
    @PostMapping
    public ApiResponse<Order> placeOrder(@RequestBody PlaceOrderRequest req, HttpServletRequest request) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        Order order = (req.currency() == null || req.currency().isBlank())
            ? orderService.placeOrder(user.userId(), req.tierId(), req.quantity(), req.idempotencyKey(), req.promoCode())
            : orderService.placeOrder(user.userId(), req.tierId(), req.quantity(), req.idempotencyKey(), req.promoCode(), req.currency());
        return ApiResponse.ok(order);
    }

    @GetMapping("/{id}")
    public ApiResponse<Order> getOrder(@PathVariable Long id, HttpServletRequest request) {
        Order order = orderService.getOrder(id);
        AuthInterceptor.ensureOwnerOrAdmin(order.userId(), AuthInterceptor.currentUser(request), "無權查看他人訂單");
        return ApiResponse.ok(order);
    }

    @GetMapping
    public ApiResponse<List<Order>> listMyOrders(HttpServletRequest request) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(orderService.listUserOrders(user.userId()));
    }

    @PostMapping("/{id}/pay")
    public ApiResponse<Order> payOrder(
        @PathVariable Long id,
        @RequestBody PayOrderRequest req,
        HttpServletRequest request
    ) {
        Order order = orderService.getOrder(id);
        AuthInterceptor.ensureOwnerOrAdmin(order.userId(), AuthInterceptor.currentUser(request), "無權操作他人訂單");
        return ApiResponse.ok(orderService.payOrder(id, req.paymentNo()));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Order> cancelOrder(@PathVariable Long id, HttpServletRequest request) {
        Order order = orderService.getOrder(id);
        AuthInterceptor.ensureOwnerOrAdmin(order.userId(), AuthInterceptor.currentUser(request), "無權操作他人訂單");
        return ApiResponse.ok(orderService.cancelOrder(id));
    }
}
