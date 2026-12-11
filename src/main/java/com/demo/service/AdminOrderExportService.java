package com.demo.service;

import com.demo.mapper.OrderMapper;
import com.demo.model.Order;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 基於主鍵游標分批拉取的訂單流式 CSV 導出服務：
 * 1. 寫入 UTF-8 BOM 確保 Excel 打開中文表頭不亂碼；
 * 2. 以 WHERE id > lastId ORDER BY id ASC 分批輸出，避免全量載入觸發 OOM；
 * 3. 對 CSV 欄位進行 RFC-4180 轉義與公式注入防護。
 */
@Service
public class AdminOrderExportService {
    private static final int BATCH_SIZE = 1000;

    private final OrderMapper orderMapper;

    public AdminOrderExportService(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    public void writeOrdersCsv(String status, OutputStream out) throws IOException {
        String cleanStatus = (status == null || status.isBlank()) ? null : status.trim();
        out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});

        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writer.write("訂單ID,用戶ID,票檔ID,張數,實付金額(分),優惠金額(分),狀態,冪等鍵,支付流水號,建立時間,支付時間,結算幣種,下單匯率,外幣結算額");
        writer.newLine();

        long lastId = 0L;
        while (true) {
            List<Order> batch = orderMapper.findOrdersCursorAfterId(cleanStatus, lastId, BATCH_SIZE);
            if (batch == null || batch.isEmpty()) {
                break;
            }
            for (Order o : batch) {
                writer.write(formatRow(o));
                writer.newLine();
                if (o.id() != null && o.id() > lastId) {
                    lastId = o.id();
                }
            }
            writer.flush();
            if (batch.size() < BATCH_SIZE) {
                break;
            }
        }
        writer.flush();
    }

    private String formatRow(Order o) {
        return String.join(",",
            csvCell(o.id()),
            csvCell(o.userId()),
            csvCell(o.tierId()),
            csvCell(o.quantity()),
            csvCell(o.totalCents()),
            csvCell(o.discountCents()),
            csvCell(o.status()),
            csvCell(o.idempotencyKey()),
            csvCell(o.paymentNo()),
            csvCell(o.createdAt()),
            csvCell(o.paidAt()),
            csvCell(o.currency()),
            csvCell(o.fxRate()),
            csvCell(o.payAmountMinor())
        );
    }

    static String csvCell(Object raw) {
        if (raw == null) {
            return "";
        }
        String text = String.valueOf(raw);
        if (!text.isEmpty()) {
            char first = text.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@') {
                text = "'" + text;
            }
        }
        boolean needsQuotes = text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r");
        if (!needsQuotes) {
            return text;
        }
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
