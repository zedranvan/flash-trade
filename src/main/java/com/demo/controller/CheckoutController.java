package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.model.CheckoutOrderRequest;
import com.demo.model.OrderCheckoutDetail;
import com.demo.service.AuthService;
import com.demo.service.CheckoutService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/checkout")
public class CheckoutController {
    private final CheckoutService checkoutService;

    public CheckoutController(CheckoutService checkoutService) {
        this.checkoutService = checkoutService;
    }

    @PostMapping("/orders")
    public ApiResponse<OrderCheckoutDetail> createOrder(
            @RequestBody CheckoutOrderRequest req,
            HttpServletRequest request
    ) {
        AuthService.AuthUser user =
                AuthInterceptor.currentUser(request);
        return
                ApiResponse.ok(checkoutService.createMultiTierOrder(user.userId
                        (), req));
    }

    @GetMapping("/orders/{id}")
    public ApiResponse<OrderCheckoutDetail> getDetail(@PathVariable
                                                      Long id, HttpServletRequest request) {
        OrderCheckoutDetail detail =
                checkoutService.getOrderDetail(id);
        AuthInterceptor.ensureOwnerOrAdmin(detail.getOrder().userId(),
                AuthInterceptor.currentUser(request), "無權查看他人結帳單");
        return ApiResponse.ok(detail);
    }

    @PatchMapping("/orders/{id}/buyer")
    public ApiResponse<OrderCheckoutDetail> updateBuyer(
            @PathVariable Long id,
            @RequestBody CheckoutOrderRequest req,
            HttpServletRequest request
    ) {
        OrderCheckoutDetail detail =
                checkoutService.getOrderDetail(id);
        AuthInterceptor.ensureOwnerOrAdmin(detail.getOrder().userId(),
                AuthInterceptor.currentUser(request), "無權修改他人結帳單");
        return ApiResponse.ok(checkoutService.updateBuyer(id,
                req.getBuyerName(), req.getBuyerEmail()));
    }
}