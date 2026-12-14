package com.demo.service;

import com.demo.common.BizException;
import com.demo.model.AuthResponse;
import com.demo.model.OAuthCallbackResult;
import com.demo.model.OAuthProviderInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 零外部 SDK 依賴的標準 OAuth 2.0 Authorization Code 服務（支援 Google 與 GitHub）
 * 使用 HMAC-SHA256 簽名無狀態 state 參數（10 分鐘有效）防禦 CSRF 攻擊
 */
@Service
public class OAuth2Service {
    private static final long STATE_TTL_SECONDS = 600;

    private final AuthService authService;
    private final ObjectMapper objectMapper;
    private final byte[] stateSecret;
    private final String publicBaseUrl;
    private final String googleClientId;
    private final String googleClientSecret;
    private final String githubClientId;
    private final String githubClientSecret;
    private final HttpClient httpClient;

    public OAuth2Service(
        AuthService authService,
        ObjectMapper objectMapper,
        @Value("${app.auth.secret}") String authSecret,
        @Value("${app.public-base-url:https://flash-trade-bwz3.onrender.com}") String publicBaseUrl,
        @Value("${app.oauth.google.client-id:}") String googleClientId,
        @Value("${app.oauth.google.client-secret:}") String googleClientSecret,
        @Value("${app.oauth.github.client-id:}") String githubClientId,
        @Value("${app.oauth.github.client-secret:}") String githubClientSecret
    ) {
        this.authService = authService;
        this.objectMapper = objectMapper;
        this.stateSecret = (authSecret + ":oauth-state").getBytes(StandardCharsets.UTF_8);
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim().replaceAll("/+$", "");
        this.googleClientId = googleClientId == null ? "" : googleClientId.trim();
        this.googleClientSecret = googleClientSecret == null ? "" : googleClientSecret.trim();
        this.githubClientId = githubClientId == null ? "" : githubClientId.trim();
        this.githubClientSecret = githubClientSecret == null ? "" : githubClientSecret.trim();
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    }

    public List<OAuthProviderInfo> listProviders() {
        return List.of(
            new OAuthProviderInfo(
                "GOOGLE",
                "Google",
                isGoogleEnabled(),
                "/api/auth/oauth/google/authorize"
            ),
            new OAuthProviderInfo(
                "GITHUB",
                "GitHub",
                isGithubEnabled(),
                "/api/auth/oauth/github/authorize"
            )
        );
    }

    public boolean isGoogleEnabled() {
        return !googleClientId.isBlank() && !googleClientSecret.isBlank();
    }

    public boolean isGithubEnabled() {
        return !githubClientId.isBlank() && !githubClientSecret.isBlank();
    }

    public String buildAuthorizeUrl(String rawProvider, String redirectPath) {
        String provider = normalizeProvider(rawProvider);
        String safeRedirect = sanitizeRedirectPath(redirectPath);
        String state = signState(provider, safeRedirect);
        String callbackUrl = publicBaseUrl + "/api/auth/oauth/" + provider.toLowerCase(Locale.ROOT) + "/callback";

        if ("GOOGLE".equals(provider)) {
            if (!isGoogleEnabled()) {
                throw new BizException(400, "Google OAuth 尚未配置 GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET");
            }
            return "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + urlEncode(googleClientId)
                + "&redirect_uri=" + urlEncode(callbackUrl)
                + "&response_type=code"
                + "&scope=" + urlEncode("openid email profile")
                + "&state=" + urlEncode(state)
                + "&prompt=select_account";
        }
        if (!isGithubEnabled()) {
            throw new BizException(400, "GitHub OAuth 尚未配置 GITHUB_CLIENT_ID / GITHUB_CLIENT_SECRET");
        }
        return "https://github.com/login/oauth/authorize"
            + "?client_id=" + urlEncode(githubClientId)
            + "&redirect_uri=" + urlEncode(callbackUrl)
            + "&scope=" + urlEncode("read:user user:email")
            + "&state=" + urlEncode(state);
    }

    public OAuthCallbackResult handleCallback(String rawProvider, String code, String state) {
        String provider = normalizeProvider(rawProvider);
        if (code == null || code.isBlank()) {
            throw new BizException(400, "授權碼缺失，請重試登入");
        }
        String redirectPath = verifyAndExtractRedirect(provider, state);
        String callbackUrl = publicBaseUrl + "/api/auth/oauth/" + provider.toLowerCase(Locale.ROOT) + "/callback";

        if ("GOOGLE".equals(provider)) {
            return exchangeGoogle(code, callbackUrl, redirectPath);
        }
        return exchangeGithub(code, callbackUrl, redirectPath);
    }

    public String signState(String provider, String redirectPath) {
        long exp = Instant.now().getEpochSecond() + STATE_TTL_SECONDS;
        try {
            String payloadJson = objectMapper.writeValueAsString(Map.of(
                "provider", provider,
                "redirect", redirectPath,
                "exp", exp
            ));
            String payloadB64 = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
            return payloadB64 + "." + hmacSha256(payloadB64);
        } catch (Exception e) {
            throw new IllegalStateException("簽發 OAuth state 失敗", e);
        }
    }

    public String verifyAndExtractRedirect(String expectedProvider, String state) {
        if (state == null || !state.contains(".")) {
            throw new BizException(400, "無效的 OAuth state 參數");
        }
        String[] parts = state.split("\\.", 2);
        String expectedSig = hmacSha256(parts[0]);
        if (!MessageDigest.isEqual(
            expectedSig.getBytes(StandardCharsets.UTF_8),
            parts[1].getBytes(StandardCharsets.UTF_8)
        )) {
            throw new BizException(400, "OAuth state 簽名驗證失敗");
        }
        try {
            byte[] jsonBytes = Base64.getUrlDecoder().decode(parts[0]);
            JsonNode node = objectMapper.readTree(jsonBytes);
            long exp = node.path("exp").asLong(0);
            if (Instant.now().getEpochSecond() > exp) {
                throw new BizException(400, "OAuth 登入狀態已過期，請重試");
            }
            String provider = node.path("provider").asText("");
            if (!expectedProvider.equalsIgnoreCase(provider)) {
                throw new BizException(400, "OAuth provider 不符");
            }
            return sanitizeRedirectPath(node.path("redirect").asText("/"));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(400, "無法解析 OAuth state");
        }
    }

    private OAuthCallbackResult exchangeGoogle(String code, String callbackUrl, String redirectPath) {
        try {
            String form = "code=" + urlEncode(code)
                + "&client_id=" + urlEncode(googleClientId)
                + "&client_secret=" + urlEncode(googleClientSecret)
                + "&redirect_uri=" + urlEncode(callbackUrl)
                + "&grant_type=authorization_code";

            HttpRequest tokenReq = HttpRequest.newBuilder()
                .uri(URI.create("https://oauth2.googleapis.com/token"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> tokenResp = httpClient.send(tokenReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode tokenJson = objectMapper.readTree(tokenResp.body());
            String accessToken = tokenJson.path("access_token").asText("");
            if (tokenResp.statusCode() >= 300 || accessToken.isBlank()) {
                throw new BizException(502, "Google 授權換取 Token 失敗");
            }

            HttpRequest profileReq = HttpRequest.newBuilder()
                .uri(URI.create("https://www.googleapis.com/oauth2/v3/userinfo"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();
            HttpResponse<String> profileResp = httpClient.send(profileReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode profile = objectMapper.readTree(profileResp.body());
            String sub = profile.path("sub").asText("");
            if (sub.isBlank()) {
                throw new BizException(502, "無法取得 Google 用戶識別碼");
            }
            String email = profile.path("email").asText(null);
            String name = profile.path("name").asText(email != null ? email : "Google User");
            String picture = profile.path("picture").asText(null);

            AuthResponse auth = authService.loginOrRegisterOAuth("GOOGLE", sub, email, name, picture);
            return new OAuthCallbackResult(auth, redirectPath);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(502, "Google OAuth 登入失敗：" + e.getMessage());
        }
    }

    private OAuthCallbackResult exchangeGithub(String code, String callbackUrl, String redirectPath) {
        try {
            String form = "code=" + urlEncode(code)
                + "&client_id=" + urlEncode(githubClientId)
                + "&client_secret=" + urlEncode(githubClientSecret)
                + "&redirect_uri=" + urlEncode(callbackUrl);

            HttpRequest tokenReq = HttpRequest.newBuilder()
                .uri(URI.create("https://github.com/login/oauth/access_token"))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> tokenResp = httpClient.send(tokenReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode tokenJson = objectMapper.readTree(tokenResp.body());
            String accessToken = tokenJson.path("access_token").asText("");
            if (tokenResp.statusCode() >= 300 || accessToken.isBlank()) {
                throw new BizException(502, "GitHub 授權換取 Token 失敗");
            }

            HttpRequest profileReq = HttpRequest.newBuilder()
                .uri(URI.create("https://api.github.com/user"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/vnd.github+json")
                .GET()
                .build();
            HttpResponse<String> profileResp = httpClient.send(profileReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode profile = objectMapper.readTree(profileResp.body());
            String uid = profile.path("id").asText("");
            if (uid.isBlank()) {
                throw new BizException(502, "無法取得 GitHub 用戶識別碼");
            }
            String email = profile.path("email").asText("");
            if (email.isBlank()) {
                email = fetchGithubPrimaryEmail(accessToken);
            }
            String name = profile.path("name").asText("");
            if (name.isBlank()) {
                name = profile.path("login").asText("GitHub User");
            }
            String avatar = profile.path("avatar_url").asText(null);

            AuthResponse auth = authService.loginOrRegisterOAuth("GITHUB", uid, email, name, avatar);
            return new OAuthCallbackResult(auth, redirectPath);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(502, "GitHub OAuth 登入失敗：" + e.getMessage());
        }
    }

    private String fetchGithubPrimaryEmail(String accessToken) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://api.github.com/user/emails"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/vnd.github+json")
                .GET()
                .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode arr = objectMapper.readTree(resp.body());
            if (arr.isArray()) {
                for (JsonNode item : arr) {
                    if (item.path("primary").asBoolean(false) && item.path("verified").asBoolean(false)) {
                        return item.path("email").asText(null);
                    }
                }
                if (!arr.isEmpty()) {
                    return arr.get(0).path("email").asText(null);
                }
            }
        } catch (Exception ignored) {
            // Optional email fetch
        }
        return null;
    }

    private String normalizeProvider(String raw) {
        if (raw == null) {
            throw new BizException(400, "不支援的 OAuth 平台");
        }
        String p = raw.trim().toUpperCase(Locale.ROOT);
        if (!"GOOGLE".equals(p) && !"GITHUB".equals(p)) {
            throw new BizException(400, "不支援的 OAuth 平台：" + raw);
        }
        return p;
    }

    private String sanitizeRedirectPath(String path) {
        if (path == null || path.isBlank() || !path.startsWith("/") || path.startsWith("//")) {
            return "/";
        }
        return path;
    }

    private String hmacSha256(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(stateSecret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("OAuth state HMAC 計算失敗", e);
        }
    }

    private static String urlEncode(String val) {
        return URLEncoder.encode(val, StandardCharsets.UTF_8);
    }
}
