package com.demo.model;

/**
 * 前端展示的 OAuth 2.0 登入渠道狀態
 */
public class OAuthProviderInfo {
    private String provider;
    private String displayName;
    private boolean enabled;
    private String authorizeUrl;

    public OAuthProviderInfo() {}

    public OAuthProviderInfo(String provider, String displayName, boolean enabled, String authorizeUrl) {
        this.provider = provider;
        this.displayName = displayName;
        this.enabled = enabled;
        this.authorizeUrl = authorizeUrl;
    }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getAuthorizeUrl() { return authorizeUrl; }
    public void setAuthorizeUrl(String authorizeUrl) { this.authorizeUrl = authorizeUrl; }
}
