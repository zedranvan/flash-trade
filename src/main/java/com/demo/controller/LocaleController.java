package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.model.LocaleDetectResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.Set;

/**
 * 基於邊緣節點 Geo-IP（Cloudflare CF-IPCountry / 代理國家標頭）與 Accept-Language 的自動語系與幣種偵測
 */
@RestController
@RequestMapping("/api/locale")
public class LocaleController {
    private static final Set<String> EURO_COUNTRIES = Set.of(
        "DE", "FR", "ES", "IT", "NL", "BE", "AT", "PT", "IE", "FI", "GR", "LU", "EU"
    );

    @GetMapping("/detect")
    public ApiResponse<LocaleDetectResponse> detect(
        HttpServletRequest request,
        @RequestHeader(value = "Accept-Language", required = false) String acceptLanguage
    ) {
        String country = firstHeader(request, "CF-IPCountry", "X-Vercel-IP-Country", "X-Country-Code");
        boolean browserPrefersZh = acceptLanguage != null && acceptLanguage.toLowerCase(Locale.ROOT).startsWith("zh");

        if (country != null && !country.isBlank() && !"XX".equalsIgnoreCase(country) && !"T1".equalsIgnoreCase(country)) {
            String cc = country.trim().toUpperCase(Locale.ROOT);
            return ApiResponse.ok(resolveByCountry(cc, browserPrefersZh));
        }

        if (browserPrefersZh) {
            return ApiResponse.ok(new LocaleDetectResponse("CN", "zh", "CNY", "ACCEPT_LANGUAGE"));
        }
        return ApiResponse.ok(new LocaleDetectResponse("US", "en", "USD", "DEFAULT"));
    }

    public static LocaleDetectResponse resolveByCountry(String cc, boolean browserPrefersZh) {
        return switch (cc) {
            case "CN" -> new LocaleDetectResponse(cc, "zh", "CNY", "GEO_IP");
            case "HK", "MO" -> new LocaleDetectResponse(cc, "zh", "HKD", "GEO_IP");
            case "TW" -> new LocaleDetectResponse(cc, "zh", "HKD", "GEO_IP");
            case "SG" -> new LocaleDetectResponse(cc, browserPrefersZh ? "zh" : "en", "SGD", "GEO_IP");
            case "JP" -> new LocaleDetectResponse(cc, browserPrefersZh ? "zh" : "en", "JPY", "GEO_IP");
            case "GB", "UK" -> new LocaleDetectResponse(cc, "en", "GBP", "GEO_IP");
            default -> {
                if (EURO_COUNTRIES.contains(cc)) {
                    yield new LocaleDetectResponse(cc, "en", "EUR", "GEO_IP");
                }
                yield new LocaleDetectResponse(cc, browserPrefersZh ? "zh" : "en", "USD", "GEO_IP");
            }
        };
    }

    private static String firstHeader(HttpServletRequest request, String... names) {
        for (String name : names) {
            String v = request.getHeader(name);
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }
}
