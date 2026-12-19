package com.demo.model;

/**
 * 場館可視化選座單個座位模型
 */
public class EventSeat {
    private Long id;
    private Long eventId;
    private Long tierId;
    private String sectionName;
    private String rowLabel;
    private Integer seatNumber;
    private String seatLabel;
    private String status; // AVAILABLE / LOCKED / SOLD
    private Long lockedOrderId;
    private Long lockedByUserId;

    public EventSeat() {}

    public EventSeat(
        Long id,
        Long eventId,
        Long tierId,
        String sectionName,
        String rowLabel,
        Integer seatNumber,
        String seatLabel,
        String status,
        Long lockedOrderId,
        Long lockedByUserId
    ) {
        this.id = id;
        this.eventId = eventId;
        this.tierId = tierId;
        this.sectionName = sectionName;
        this.rowLabel = rowLabel;
        this.seatNumber = seatNumber;
        this.seatLabel = seatLabel;
        this.status = status;
        this.lockedOrderId = lockedOrderId;
        this.lockedByUserId = lockedByUserId;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public Long getTierId() { return tierId; }
    public void setTierId(Long tierId) { this.tierId = tierId; }
    public String getSectionName() { return sectionName; }
    public void setSectionName(String sectionName) { this.sectionName = sectionName; }
    public String getRowLabel() { return rowLabel; }
    public void setRowLabel(String rowLabel) { this.rowLabel = rowLabel; }
    public Integer getSeatNumber() { return seatNumber; }
    public void setSeatNumber(Integer seatNumber) { this.seatNumber = seatNumber; }
    public String getSeatLabel() { return seatLabel; }
    public void setSeatLabel(String seatLabel) { this.seatLabel = seatLabel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getLockedOrderId() { return lockedOrderId; }
    public void setLockedOrderId(Long lockedOrderId) { this.lockedOrderId = lockedOrderId; }
    public Long getLockedByUserId() { return lockedByUserId; }
    public void setLockedByUserId(Long lockedByUserId) { this.lockedByUserId = lockedByUserId; }
}
