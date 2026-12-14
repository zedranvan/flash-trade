package com.demo.model;

public class PaymentChannelInfo {
    private String channelCode;
    private String displayName;
    private boolean enabled;
    private String hint;

    public PaymentChannelInfo() {}

    public PaymentChannelInfo(String channelCode, String displayName, boolean enabled, String hint) {
        this.channelCode = channelCode;
        this.displayName = displayName;
        this.enabled = enabled;
        this.hint = hint;
    }

    public String getChannelCode() { return channelCode; }
    public void setChannelCode(String channelCode) { this.channelCode = channelCode; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getHint() { return hint; }
    public void setHint(String hint) { this.hint = hint; }
}
