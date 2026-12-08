package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.model.Order;
import com.demo.model.PayOrderRequest;
import com.demo.model.PlaceOrderRequest;
import com.demo.service.OrderService;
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
    public ApiResponse<Order> placeOrder(@RequestBody PlaceOrderRequest req) {
        Order order = orderService.placeOrder(req.userId(), req.tierId(), req.quantity(), req.idempotencyKey());
        return ApiResponse.ok(order);
    }

    @GetMapping("/{id}")
    public ApiResponse<Order> getOrder(@PathVariable Long id) {
        return ApiResponse.ok(orderService.getOrder(id));
    }

    @GetMapping
    public ApiResponse<List<Order>> listUserOrders(@RequestParam Long userId) {
        return ApiResponse.ok(orderService.listUserOrders(userId));
    }

    @PostMapping("/{id}/pay")
    public ApiResponse<Order> payOrder(@PathVariable Long id, @RequestBody PayOrderRequest req) {
        return ApiResponse.ok(orderService.payOrder(id, req.paymentNo()));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Order> cancelOrder(@PathVariable Long id) {
        return ApiResponse.ok(orderService.cancelOrder(id));
    }
}
