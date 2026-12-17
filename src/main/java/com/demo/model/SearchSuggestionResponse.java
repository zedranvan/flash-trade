package com.demo.model;

import java.util.List;

/**
 * 搜尋欄熱門推薦詞與即時聯想回應
 */
public class SearchSuggestionResponse {
    private List<String> hotKeywords;
    private List<String> matchedCities;
    private List<EventSuggestionItem> matchedEvents;

    public SearchSuggestionResponse() {}

    public SearchSuggestionResponse(
        List<String> hotKeywords,
        List<String> matchedCities,
        List<EventSuggestionItem> matchedEvents
    ) {
        this.hotKeywords = hotKeywords;
        this.matchedCities = matchedCities;
        this.matchedEvents = matchedEvents;
    }

    public List<String> getHotKeywords() { return hotKeywords; }
    public void setHotKeywords(List<String> hotKeywords) { this.hotKeywords = hotKeywords; }
    public List<String> getMatchedCities() { return matchedCities; }
    public void setMatchedCities(List<String> matchedCities) { this.matchedCities = matchedCities; }
    public List<EventSuggestionItem> getMatchedEvents() { return matchedEvents; }
    public void setMatchedEvents(List<EventSuggestionItem> matchedEvents) { this.matchedEvents = matchedEvents; }
}
