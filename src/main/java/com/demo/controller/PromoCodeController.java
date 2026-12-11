package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuditAction;
import com.demo.model.CreatePromoRequest;
import com.demo.model.PromoCode;
import com.demo.service.PromoCodeService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class PromoCodeController {
    private final PromoCodeService promoCodeService;

    public PromoCodeController(PromoCodeService promoCodeService) {
        this.promoCodeService = promoCodeService;
    }

    @GetMapping("/api/promos")
    public ApiResponse<List<PromoCode>> listPromos() {
        return ApiResponse.ok(promoCodeService.listAll());
    }

    @AuditAction(action = "CREATE_PROMO", targetType = "PROMO_CODE")
    @PostMapping("/api/admin/promos")
    public ApiResponse<PromoCode> createPromo(@RequestBody CreatePromoRequest req) {
        return ApiResponse.ok(promoCodeService.createPromo(req));
    }
}
