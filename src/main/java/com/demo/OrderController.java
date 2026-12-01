package com.demo;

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
    public String createOrder(@RequestBody Order order)
    {
        return orderService.placeOrder(order.productId(), order.quantity());
    }

    @GetMapping("/orders/{id}")
    public Order getOrder(@PathVariable Long id)
    {
        return orderService.getOrder(id);
    }

    @PostMapping("/orders/{id}/cancel")
    public String cancelOrder(@PathVariable Long id)
    {
        return orderService.cancelOrder(id);
    }
}