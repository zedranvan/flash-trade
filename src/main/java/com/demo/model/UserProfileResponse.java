package com.demo.model;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 個人中心用戶完整檔案回應
 */
public class UserProfileResponse {
    private Long userId;
    private String username;
    private String displayName;
    private String email;
    private String avatarUrl;
    private String bio;
    private String role;
    private boolean emailVerified;
    private boolean hasPassword;
    private List<String> linkedProviders;
    private OffsetDateTime createdAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public boolean isEmailVerified() { return emailVerified; }
    public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }
    public boolean isHasPassword() { return hasPassword; }
    public void setHasPassword(boolean hasPassword) { this.hasPassword = hasPassword; }
    public List<String> getLinkedProviders() { return linkedProviders; }
    public void setLinkedProviders(List<String> linkedProviders) { this.linkedProviders = linkedProviders; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
