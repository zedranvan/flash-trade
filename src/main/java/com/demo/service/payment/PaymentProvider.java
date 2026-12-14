package com.demo.service.payment;

import com.demo.model.Order;
import com.demo.model.PaymentChannelInfo;
import com.demo.model.PaymentSessionResult;

/**
 * 支付中台統一插件介面（對標 alf.io PaymentProvider）
 * 新增任何支付渠道（支付寶、微信、Stripe）只需實作此介面，核心交易邏輯一行不改。
 */
public interface PaymentProvider {
    String channelCode();

    String displayName();

    boolean isEnabled();

    String statusHint();

    PaymentSessionResult createPaymentSession(Order order, String subject, String returnUrl, String notifyUrl);

    default PaymentChannelInfo toChannelInfo() {
        return new PaymentChannelInfo(channelCode(), displayName(), isEnabled(), statusHint());
    }
}
