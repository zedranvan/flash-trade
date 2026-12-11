package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuditAction;
import com.demo.model.FxRate;
import com.demo.service.FxRateService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class FxRateController {
    private final FxRateService fxRateService;

    public FxRateController(FxRateService fxRateService) {
        this.fxRateService = fxRateService;
    }

    @GetMapping("/api/fx/rates")
    public ApiResponse<List<FxRate>> listRates() {
        return ApiResponse.ok(fxRateService.listRates());
    }

    @AuditAction(action = "SYNC_FX_RATES", targetType = "FX")
    @PostMapping("/api/admin/fx/sync")
    public ApiResponse<FxRateService.SyncResult> syncRates() {
        return ApiResponse.ok(fxRateService.syncFromExternalApi());
    }
}
