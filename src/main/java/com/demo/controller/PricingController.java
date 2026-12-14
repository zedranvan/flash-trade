package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.model.PricingCalculateRequest;
import com.demo.model.PricingQuote;
import com.demo.service.PricingService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pricing")
public class PricingController {
    private final PricingService pricingService;

    public PricingController(PricingService pricingService) {
        this.pricingService = pricingService;
    }

    @PostMapping("/calculate")
    public ApiResponse<PricingQuote> calculate(@RequestBody PricingCalculateRequest req) {
        return ApiResponse.ok(pricingService.previewQuote(req.getItems(), req.getPromoCode(), req.getCurrency()));
    }
}
