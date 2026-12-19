package com.demo.model;

/**
 * 基於邊緣 IP 節點 / 瀏覽器語系的自動語言與幣種建議
 */
public class LocaleDetectResponse {
    private String countryCode;
    private String locale;
    private String suggestedCurrency;
    private String source;

    public LocaleDetectResponse() {}

    public LocaleDetectResponse(String countryCode, String locale, String suggestedCurrency, String source) {
        this.countryCode = countryCode;
        this.locale = locale;
        this.suggestedCurrency = suggestedCurrency;
        this.source = source;
    }

    public String getCountryCode() { return countryCode; }
    public void setCountryCode(String countryCode) { this.countryCode = countryCode; }
    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }
    public String getSuggestedCurrency() { return suggestedCurrency; }
    public void setSuggestedCurrency(String suggestedCurrency) { this.suggestedCurrency = suggestedCurrency; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
}
