package com.demo.model;

/**
 * OAuth 2.0 回調完成後的登入憑證與原始跳轉目標
 */
public class OAuthCallbackResult {
    private AuthResponse authResponse;
    private String redirectPath;

    public OAuthCallbackResult() {}

    public OAuthCallbackResult(AuthResponse authResponse, String redirectPath) {
        this.authResponse = authResponse;
        this.redirectPath = redirectPath;
    }

    public AuthResponse getAuthResponse() { return authResponse; }
    public void setAuthResponse(AuthResponse authResponse) { this.authResponse = authResponse; }
    public String getRedirectPath() { return redirectPath; }
    public void setRedirectPath(String redirectPath) { this.redirectPath = redirectPath; }
}
