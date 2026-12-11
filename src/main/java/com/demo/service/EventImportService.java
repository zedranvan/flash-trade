package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.ImportMapper;
import com.demo.model.EventSyncRequest;
import com.demo.model.ImportBatch;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.demo.model.ImportRowError;
import com.demo.model.PageResult;
import com.demo.model.RetryImportRowRequest;
import org.springframework.transaction.annotation.Transactional;
/**
 * 演出與票檔 CSV 流式匯入服務：逐行讀取防 OOM + 欄位校驗 + 雙重防重 +
 錯行隔離入表
 */
@Service
public class EventImportService
{
    private static final int MIN_COLUMNS = 12;
    private static final int MAX_COLUMNS = 14;

    private final ImportMapper importMapper;
    private final EventMapper eventMapper;
    private final TicketCacheService cacheService;

    public EventImportService(
        ImportMapper importMapper,
        EventMapper eventMapper,
        TicketCacheService cacheService
    )
    {
        this.importMapper = importMapper;
        this.eventMapper = eventMapper;
        this.cacheService = cacheService;
    }

    public ImportBatch importEventsCsv(String fileName, Long
                                       uploaderId, InputStream csvStream)
    {
        if (csvStream == null)
        {
            throw new BizException(400, "請上傳有效的 CSV 檔案");
        }
        String safeFileName = (fileName == null || fileName.isBlank())
                              ? "import.csv" : fileName.trim();
        Long batchId = importMapper.insertBatch(safeFileName,
                                                uploaderId == null ? 0L : uploaderId);

        int totalRows = 0;
        int successRows = 0;
        int duplicateRows = 0;
        int errorRows = 0;
        Set<String> seenInFile = new HashSet<>();

        try (BufferedReader reader = new BufferedReader(new
                    InputStreamReader(csvStream, StandardCharsets.UTF_8)))
        {
            String header = reader.readLine();
            if (header == null)
            {
                throw new BizException(400, "CSV 檔案為空");
            }
            // 去掉 Excel 常見的 UTF-8 BOM 隱藏字元
            header = stripBom(header);
            int headerCols = parseCsvFields(header).size();
            if (headerCols != MIN_COLUMNS && headerCols != MAX_COLUMNS)
            {
                throw new BizException(400, "CSV 表頭欄位數不正確，應為 12 或 14 欄");
            }

            String line;
            int lineNum = 1;
            while ((line = reader.readLine()) != null)
            {
                lineNum++;
                if (line.isBlank())
                {
                    continue;
                }
                totalRows++;
                try
                {
                    EventSyncRequest req = parseAndValidateRow(line);
                    EventSyncRequest.TierSyncItem tier =
                        req.tiers().get(0);
                    String dedupKey = req.externalId() + "::" +
                                      tier.tierCode();

                    // 1. 同檔案內去重 + 2. 資料庫已存在去重
                    int existingCount = eventMapper.countTierByExternalAndCode(
                        req.externalId(),
                        tier.tierCode()
                    );
                    if (!seenInFile.add(dedupKey) || existingCount > 0)
                    {
                        duplicateRows++;
                        continue;
                    }

                    Long eventId = eventMapper.upsertEvent(req);
                    eventMapper.upsertTier(eventId, tier);
                    successRows++;
                }
                catch (Exception ex)
                {
                    errorRows++;
                    String maybeExtId = extractFirstColumn(line);
                    String msg = ex.getMessage() == null ?
                                 "格式校驗失敗" : ex.getMessage();
                    if (msg.length() > 480)
                    {
                        msg = msg.substring(0, 480);
                    }
                    importMapper.insertError(batchId, lineNum,
                                             maybeExtId, line, msg);
                }
            }
        }
        catch (BizException e)
        {
            importMapper.finishBatch(batchId, totalRows, successRows,
                                     duplicateRows, errorRows, "FAILED");
            throw e;
        }
        catch (IOException e)
        {
            importMapper.finishBatch(batchId, totalRows, successRows,
                                     duplicateRows, errorRows, "FAILED");
            throw new BizException(400, "讀取 CSV 失敗：" +
                                   e.getMessage());
        }

        String finalStatus = errorRows > 0 ? "COMPLETED_WITH_ERRORS" :
                             "COMPLETED";
        importMapper.finishBatch(batchId, totalRows, successRows,
                                 duplicateRows, errorRows, finalStatus);
        if (successRows > 0)
        {
            cacheService.evictEventCaches(null);
        }
        return importMapper.findBatchById(batchId);
    }

    EventSyncRequest parseAndValidateRow(String rawLine)
    {
        List<String> cols = parseCsvFields(rawLine);
        if (cols.size() != MIN_COLUMNS && cols.size() != MAX_COLUMNS)
        {
            throw new IllegalArgumentException("欄位數量錯誤：預期 12 或 14 欄，實際 " + cols.size() + " 欄");
        }
        String externalId = requireNonBlank(cols.get(0), "externalId不能為空");
        if (externalId.length() > 64)
        {
            throw new IllegalArgumentException("externalId 長度不能超過 64");
        }
        String title = requireNonBlank(cols.get(1), "title 不能為空");
        String eventType = defaultIfBlank(cols.get(2), "concert");
        String performer = defaultIfBlank(cols.get(3), "VariousArtists");
        String venueName = defaultIfBlank(cols.get(4), "TBA");
        String city = defaultIfBlank(cols.get(5), "Guangzhou, CN");
        OffsetDateTime eventTime = parseIsoTime(cols.get(6));
        String tierCode = requireNonBlank(cols.get(7), "tierCode不能為空").toUpperCase();
        String tierName = defaultIfBlank(cols.get(8), tierCode);
        int priceCents = parseIntMin(cols.get(9), 0, "priceCents 必須為>= 0 的整數");
        int stock = parseIntMin(cols.get(10), 0, "stock 必須為 >= 0的整數");
        int limitPerUser = parseIntMin(cols.get(11), 1, "limitPerUser必須為 >= 1 的整數");
        String imageUrl = cols.size() == MAX_COLUMNS ? defaultIfBlank(cols.get(12), "") : "";
        String description = cols.size() == MAX_COLUMNS ? defaultIfBlank(cols.get(13), "") : "";

        return new EventSyncRequest(
                   externalId,
                   title,
                   eventType,
                   performer,
                   venueName,
                   city,
                   eventTime,
                   "",
                   "#10b981",
                   imageUrl,
                   description,
                   List.of(new EventSyncRequest.TierSyncItem(tierCode,
                           tierName, priceCents, stock, limitPerUser))
               );
    }

    static List<String> parseCsvFields(String line)
    {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++)
        {
            char ch = line.charAt(i);
            if (ch == '"')
            {
                if (inQuotes && i + 1 < line.length() && line.charAt(i
                        + 1) == '"')
                {
                    current.append('"');
                    i++;
                }
                else
                {
                    inQuotes = !inQuotes;
                }
            }
            else if (ch == ',' && !inQuotes)
            {
                fields.add(current.toString().trim());
                current.setLength(0);
            }
            else
            {
                current.append(ch);
            }
        }
        fields.add(current.toString().trim());
        return fields;
    }

    private String stripBom(String text)
    {
        return (!text.isEmpty() && text.charAt(0) == '\uFEFF') ?
               text.substring(1) : text;
    }

    private String extractFirstColumn(String line)
    {
        List<String> cols = parseCsvFields(line);
        if (cols.isEmpty() || cols.get(0).isBlank())
        {
            return null;
        }
        String first = cols.get(0);
        return first.length() > 64 ? first.substring(0, 64) : first;
    }

    private String requireNonBlank(String val, String msg)
    {
        if (val == null || val.isBlank())
        {
            throw new IllegalArgumentException(msg);
        }
        return val.trim();
    }

    private String defaultIfBlank(String val, String fallback)
    {
        return (val == null || val.isBlank()) ? fallback : val.trim();
    }

    private OffsetDateTime parseIsoTime(String raw)
    {
        try
        {
            return OffsetDateTime.parse(requireNonBlank(raw, "eventTime不能為空"));
        }
        catch (Exception e)
        {
            throw new IllegalArgumentException("eventTime時間格式錯誤（需為 ISO-8601，如 2026-12-20T20:00:00Z）");
        }
    }

    private int parseIntMin(String raw, int min, String errMsg)
    {
        try
        {
            int val = Integer.parseInt(requireNonBlank(raw, errMsg));
            if (val < min)
            {
                throw new IllegalArgumentException(errMsg);
            }
            return val;
        }
        catch (NumberFormatException e)
        {
            throw new IllegalArgumentException(errMsg);
        }
    }

    public PageResult<ImportBatch> listBatches(int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int offset = (safePage - 1) * safeSize;
        List<ImportBatch> items =
                importMapper.findBatchesPage(safeSize, offset);
        long total = importMapper.countBatches();
        return new PageResult<>(items, total, safePage, safeSize);
    }

    public List<ImportRowError> listErrors(
            Long batchId,
            String status
    ) {
        if (importMapper.findBatchById(batchId) == null) {
            throw new BizException(404, "匯入批次不存在");
        }
        String st = (status == null || status.isBlank())
                ? null
                : status.trim().toUpperCase();
        return importMapper.findErrorsByBatch(batchId, st);
    }

    @Transactional
    public ImportRowError retryErrorRow(
            Long errorId,
            RetryImportRowRequest req
    ) {
        ImportRowError err = importMapper.findErrorById(errorId);
        if (err == null) {
            throw new BizException(404, "錯誤紀錄不存在");
        }
        if (!"PENDING".equals(err.status())) {
            throw new BizException(409,
                    "該錯誤行已修復，請勿重複操作");
        }
        if (req == null) {
            throw new BizException(400, "請提供修復後的資料");
        }

        EventSyncRequest validReq = buildValidatedRetryReq(req);
        EventSyncRequest.TierSyncItem tier = validReq.tiers().get(0);

        int exists = eventMapper.countTierByExternalAndCode(
                validReq.externalId(),
                tier.tierCode()
        );
        if (exists > 0) {
            throw new BizException(409,
                    "目標票檔已存在，請勿重複匯入");
        }

        int resolved = importMapper.markErrorResolved(errorId);
        if (resolved == 0) {
            throw new BizException(409, "該錯誤行已被併發修復");
        }

        Long eventId = eventMapper.upsertEvent(validReq);
        eventMapper.upsertTier(eventId, tier);
        importMapper.markBatchRowRecovered(err.batchId());
        cacheService.evictEventCachesAfterCommit(eventId);
        return importMapper.findErrorById(errorId);
    }

    private EventSyncRequest buildValidatedRetryReq(
            RetryImportRowRequest req
    ) {
        String extId = requireRetryText(
                req.externalId(),
                "externalId 不能為空"
        );
        if (extId.length() > 64) {
            throw new BizException(400, "externalId 長度不能超過 64");
        }
        String title = requireRetryText(req.title(), "title 不能為空");
        if (req.eventTime() == null) {
            throw new BizException(400, "eventTime 不能為空");
        }
        String tierCode = requireRetryText(
                req.tierCode(),
                "tierCode 不能為空"
        ).toUpperCase();
        if (req.priceCents() == null || req.priceCents() < 0) {
            throw new BizException(400, "priceCents 必須為 >= 0");
        }
        if (req.stock() == null || req.stock() < 0) {
            throw new BizException(400, "stock 必須為 >= 0");
        }
        if (req.limitPerUser() == null || req.limitPerUser() < 1) {
            throw new BizException(400, "limitPerUser 必須為 >= 1");
        }

        return new EventSyncRequest(
                extId,
                title,
                defaultIfBlank(req.eventType(), "concert"),
                defaultIfBlank(req.performer(), "Various Artists"),
                defaultIfBlank(req.venueName(), "TBA"),
                defaultIfBlank(req.city(), "Guangzhou, CN"),
                req.eventTime(),
                "",
                "#10b981",
                defaultIfBlank(req.imageUrl(), ""),
                defaultIfBlank(req.description(), ""),
                List.of(new EventSyncRequest.TierSyncItem(
                        tierCode,
                        defaultIfBlank(req.tierName(), tierCode),
                        req.priceCents(),
                        req.stock(),
                        req.limitPerUser()
                ))
        );
    }

    private String requireRetryText(String val, String msg) {
        if (val == null || val.isBlank()) {
            throw new BizException(400, msg);
        }
        return val.trim();
    }
}