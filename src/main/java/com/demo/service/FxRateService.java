package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.FxRateMapper;
import com.demo.model.FxRate;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 多幣種匯率服務：對接 Frankfurter 公開匯率 API + Redis 快取 + DB 兜底 + BigDecimal 精準換算
 */
@Service
public class FxRateService {
    private static final Logger log = LoggerFactory.getLogger(FxRateService.class);
    private static final String CACHE_KEY = "fx:rates:USD";
    private static final Duration CACHE_TTL = Duration.ofMinutes(30);
    private static final long L1_TTL_MS = 300_000L;
    private static final long REDIS_COOLDOWN_MS = 60_000L;
    private static final Set<String> ZERO_DECIMAL_CURRENCIES = Set.of("JPY", "KRW");

    private final FxRateMapper fxRateMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final String apiUrl;
    private final boolean autoSync;
    private final HttpClient httpClient;
    private volatile List<FxRate> l1Rates;
    private volatile long l1RatesExpiresAtMs;
    private volatile long redisOpenUntilMs;

    public FxRateService(
        FxRateMapper fxRateMapper,
        StringRedisTemplate redisTemplate,
        ObjectMapper objectMapper,
        @Value("${app.fx.api-url:https://api.frankfurter.dev/v2/rates?base=USD&quotes=CNY,HKD,JPY,EUR,SGD,GBP}") String apiUrl,
        @Value("${app.fx.auto-sync:false}") boolean autoSync
    ) {
        this.fxRateMapper = fxRateMapper;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.apiUrl = apiUrl;
        this.autoSync = autoSync;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .build();
    }

    public List<FxRate> listRates() {
        long now = System.currentTimeMillis();
        List<FxRate> cachedLocal = l1Rates;
        if (cachedLocal != null && now < l1RatesExpiresAtMs) {
            return cachedLocal;
        }
        if (now >= redisOpenUntilMs) {
            try {
                String cached = redisTemplate.opsForValue().get(CACHE_KEY);
                if (cached != null && !cached.isBlank()) {
                    List<FxRate> parsed = objectMapper.readValue(cached, new TypeReference<>() {});
                    l1Rates = parsed;
                    l1RatesExpiresAtMs = now + L1_TTL_MS;
                    return parsed;
                }
            } catch (Exception e) {
                redisOpenUntilMs = now + REDIS_COOLDOWN_MS;
                log.debug("[FX] Redis 讀取降級回查 DB: {}", e.getMessage());
            }
        }

        List<FxRate> rates = fxRateMapper.findAll();
        l1Rates = rates;
        l1RatesExpiresAtMs = now + L1_TTL_MS;
        if (now >= redisOpenUntilMs) {
            try {
                redisTemplate.opsForValue().set(CACHE_KEY, objectMapper.writeValueAsString(rates), CACHE_TTL);
            } catch (Exception e) {
                redisOpenUntilMs = now + REDIS_COOLDOWN_MS;
                log.debug("[FX] Redis 寫入失敗忽略: {}", e.getMessage());
            }
        }
        return rates;
    }

    public FxRate requireRate(String rawCurrency) {
        String code = (rawCurrency == null || rawCurrency.isBlank())
            ? "USD"
            : rawCurrency.trim().toUpperCase();
        if ("USD".equals(code)) {
            FxRate dbUsd = fxRateMapper.findByCurrency("USD");
            if (dbUsd != null) {
                return dbUsd;
            }
            return new FxRate("USD", "USD", BigDecimal.ONE, 100, "BASE", null, OffsetDateTime.now());
        }
        FxRate found = fxRateMapper.findByCurrency(code);
        if (found == null) {
            throw new BizException(400, "不支援的結算幣種：" + code);
        }
        return found;
    }

    /**
     * 將美元分（USD cents）依匯率快照以 BigDecimal HALF_UP 換算為目標幣種最小貨幣單位（如 CNY 分、JPY 日圓整數）
     */
    public long convertFromUsdCents(long usdCents, FxRate rate) {
        if (usdCents <= 0) {
            return 0L;
        }
        if ("USD".equalsIgnoreCase(rate.currency())) {
            return usdCents;
        }
        int scale = (rate.minorUnitScale() == null || rate.minorUnitScale() <= 0) ? 100 : rate.minorUnitScale();
        BigDecimal usdMajor = BigDecimal.valueOf(usdCents).divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        BigDecimal targetMinor = usdMajor
            .multiply(rate.rateFromBase())
            .multiply(BigDecimal.valueOf(scale));
        return targetMinor.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    @Scheduled(
        fixedDelayString = "${app.fx.sync-interval-ms:3600000}",
        initialDelayString = "${app.fx.initial-delay-ms:60000}"
    )
    public void scheduledSync() {
        if (!autoSync) {
            return;
        }
        syncFromExternalApi();
    }

    public SyncResult syncFromExternalApi() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .timeout(Duration.ofSeconds(6))
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("HTTP " + response.statusCode());
            }
            ParsedRates parsed = parseFrankfurterPayload(response.body());
            if (parsed.rates().isEmpty()) {
                throw new IllegalStateException("外部匯率接口返回空列表");
            }

            fxRateMapper.upsertRate("USD", "USD", BigDecimal.ONE, 100, "FRANKFURTER", parsed.rateDate());
            int count = 0;
            for (Map.Entry<String, BigDecimal> entry : parsed.rates().entrySet()) {
                String quote = entry.getKey();
                BigDecimal val = entry.getValue();
                if (val == null || val.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                int minorScale = ZERO_DECIMAL_CURRENCIES.contains(quote) ? 1 : 100;
                fxRateMapper.upsertRate(quote, "USD", val, minorScale, "FRANKFURTER", parsed.rateDate());
                count++;
            }
            evictCache();
            log.info("[FX] 成功同步 {} 種外幣匯率 (date={})", count, parsed.rateDate());
            return new SyncResult(count, "FRANKFURTER", parsed.rateDate(), false, "已同步最新外部匯率");
        } catch (Exception ex) {
            log.warn("[FX] 外部匯率同步失敗，保留資料庫既有匯率兜底: {}", ex.getMessage());
            return new SyncResult(0, "DB_FALLBACK", null, true, "外部匯率暫不可用，繼續使用資料庫快取匯率：" + ex.getMessage());
        }
    }

    /**
     * 同時相容 Frankfurter v2 陣列格式 [{"base":"USD","quote":"EUR","rate":0.87,"date":"..."}]
     * 與 v1 物件格式 {"base":"USD","date":"...","rates":{"EUR":0.87}}
     */
    public ParsedRates parseFrankfurterPayload(String json) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        Map<String, BigDecimal> rates = new LinkedHashMap<>();
        String date = null;

        if (root.isArray()) {
            for (JsonNode item : root) {
                String quote = item.path("quote").asText("").trim().toUpperCase();
                JsonNode rateNode = item.get("rate");
                if (!quote.isEmpty() && rateNode != null && rateNode.isNumber()) {
                    rates.put(quote, rateNode.decimalValue());
                }
                if (date == null && item.hasNonNull("date")) {
                    date = item.get("date").asText();
                }
            }
        } else if (root.isObject() && root.has("rates") && root.get("rates").isObject()) {
            if (root.hasNonNull("date")) {
                date = root.get("date").asText();
            }
            var fields = root.get("rates").fields();
            while (fields.hasNext()) {
                var e = fields.next();
                if (e.getValue().isNumber()) {
                    rates.put(e.getKey().trim().toUpperCase(), e.getValue().decimalValue());
                }
            }
        }
        return new ParsedRates(date, rates);
    }

    private void evictCache() {
        l1Rates = null;
        l1RatesExpiresAtMs = 0L;
        if (System.currentTimeMillis() < redisOpenUntilMs) {
            return;
        }
        try {
            redisTemplate.delete(CACHE_KEY);
        } catch (Exception e) {
            redisOpenUntilMs = System.currentTimeMillis() + REDIS_COOLDOWN_MS;
            log.debug("[FX] 清除匯率快取失敗忽略: {}", e.getMessage());
        }
    }

    public record ParsedRates(String rateDate, Map<String, BigDecimal> rates) {}

    public record SyncResult(
        int updatedCount,
        String source,
        String rateDate,
        boolean fallbackUsed,
        String message
    ) {}
}
