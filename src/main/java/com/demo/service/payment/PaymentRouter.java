package com.demo.service.payment;

import com.demo.common.BizException;
import com.demo.model.PaymentChannelInfo;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * 支付渠道路由器（由 Spring 自動注入全部 PaymentProvider 插件）
 */
@Service
public class PaymentRouter {
    private final List<PaymentProvider> providers;

    public PaymentRouter(List<PaymentProvider> providers) {
        this.providers = providers;
    }

    public List<PaymentChannelInfo> listChannels() {
        return providers.stream().map(PaymentProvider::toChannelInfo).toList();
    }

    public PaymentProvider resolve(String rawChannel) {
        String code = (rawChannel == null || rawChannel.isBlank())
            ? "MOCK"
            : rawChannel.trim().toUpperCase(Locale.ROOT);
        PaymentProvider provider = providers.stream()
            .filter(p -> p.channelCode().equalsIgnoreCase(code))
            .findFirst()
            .orElseThrow(() -> new BizException(400, "不支援的支付渠道：" + code));
        if (!provider.isEnabled()) {
            throw new BizException(400, "支付渠道尚未配置完成：" + provider.displayName() + "（" + provider.statusHint() + "）");
        }
        return provider;
    }
}
