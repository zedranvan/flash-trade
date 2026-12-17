package com.demo.model;

/**
 * 搜尋聯想單條活動摘要
 */
public class EventSuggestionItem {
    private Long id;
    private String title;
    private String city;
    private String venueName;
    private String eventType;
    private String imageUrl;

    public EventSuggestionItem() {}

    public EventSuggestionItem(Long id, String title, String city, String venueName, String eventType, String imageUrl) {
        this.id = id;
        this.title = title;
        this.city = city;
        this.venueName = venueName;
        this.eventType = eventType;
        this.imageUrl = imageUrl;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getVenueName() { return venueName; }
    public void setVenueName(String venueName) { this.venueName = venueName; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
}
