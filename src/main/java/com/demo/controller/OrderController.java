package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.model.Order;
import com.demo.service.OrderService;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@RestController
public class OrderController
{
    private final OrderService orderService;

    public OrderController(OrderService orderService)
    {
        this.orderService = orderService;
    }

    @PostMapping("/orders")
    public ApiResponse<String> createOrder(@RequestBody Order order)
    {
        return ApiResponse.ok(
            orderService.placeOrder(
            order.productId(),
            order.quantity(),
            order.idempotencyKey()
        ));
    }

    @GetMapping("/orders/{id}")
    public ApiResponse<Order> getOrder(@PathVariable Long id)
    {
        return ApiResponse.ok(
            orderService.getOrder(id)
        );
    }

    @PostMapping("/orders/{id}/pay")
    public ApiResponse<String> payOrder(@PathVariable Long id)
    {
        return ApiResponse.ok(orderService.payOrder(id));
    }

    @PostMapping("/orders/{id}/cancel")
    public ApiResponse<String> cancelOrder(@PathVariable Long id)
    {
        return ApiResponse.ok(
            orderService.cancelOrder(id)
        );
    }


}