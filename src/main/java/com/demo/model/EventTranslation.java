package com.demo.model;

/**
 * 活動動態多語言譯文實體
 */
public class EventTranslation {
    private Long id;
    private Long eventId;
    private String locale;
    private String title;
    private String performer;
    private String venueName;
    private String description;

    public EventTranslation() {}

    public EventTranslation(Long eventId, String locale, String title, String performer, String venueName, String description) {
        this.eventId = eventId;
        this.locale = locale;
        this.title = title;
        this.performer = performer;
        this.venueName = venueName;
        this.description = description;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getPerformer() { return performer; }
    public void setPerformer(String performer) { this.performer = performer; }
    public String getVenueName() { return venueName; }
    public void setVenueName(String venueName) { this.venueName = venueName; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
