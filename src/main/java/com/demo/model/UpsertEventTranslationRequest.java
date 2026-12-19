package com.demo.model;

/**
 * 新增或更新活動多語言譯文請求
 */
public class UpsertEventTranslationRequest {
    private String title;
    private String performer;
    private String venueName;
    private String description;

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getPerformer() { return performer; }
    public void setPerformer(String performer) { this.performer = performer; }
    public String getVenueName() { return venueName; }
    public void setVenueName(String venueName) { this.venueName = venueName; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
