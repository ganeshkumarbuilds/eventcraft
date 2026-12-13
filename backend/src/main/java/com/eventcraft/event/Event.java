package com.eventcraft.event;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "events")
public class Event {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_code", nullable = false, unique = true)
    private String eventCode;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String venue;

    @Column(nullable = false)
    private String category;

    @Column(name = "date_time", nullable = false)
    private Instant dateTime;

    @Column(name = "ticket_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal ticketPrice;

    @Column(name = "seats_available", nullable = false)
    private Integer seatsAvailable;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Event() {
    }

    public Event(String eventCode, String name, String venue, String category, Instant dateTime,
                 BigDecimal ticketPrice, Integer seatsAvailable) {
        updateMetadata(eventCode, name, venue, category, dateTime, ticketPrice);
        this.seatsAvailable = seatsAvailable;
    }

    void updateMetadata(String eventCode, String name, String venue, String category,
                        Instant dateTime, BigDecimal ticketPrice) {
        this.eventCode = eventCode.strip().toUpperCase(Locale.ROOT);
        this.name = name.strip();
        this.venue = venue.strip();
        this.category = category.strip();
        this.dateTime = dateTime.truncatedTo(ChronoUnit.MICROS);
        this.ticketPrice = ticketPrice.setScale(2, RoundingMode.UNNECESSARY);
    }

    public void reserveSeats(int quantity) {
        if (quantity < 1 || quantity > seatsAvailable) {
            throw new IllegalArgumentException("Invalid reservation quantity.");
        }
        seatsAvailable -= quantity;
    }

    public void addSeats(int quantity) {
        if (quantity < 1) {
            throw new IllegalArgumentException("Seat addition must be positive.");
        }
        seatsAvailable = Math.addExact(seatsAvailable, quantity);
    }

    public void changeVenue(String venue) {
        this.venue = venue;
    }

    public void changeTicketPrice(BigDecimal ticketPrice) {
        this.ticketPrice = ticketPrice;
    }

    @PrePersist
    private void initializeTimestamps() {
        if (createdAt == null) {
            createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        }
        if (updatedAt == null) {
            updatedAt = createdAt;
        }
    }

    @PreUpdate
    private void refreshUpdatedAt() {
        updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public String getEventCode() {
        return eventCode;
    }

    public String getName() {
        return name;
    }

    public String getVenue() {
        return venue;
    }

    public String getCategory() {
        return category;
    }

    public Instant getDateTime() {
        return dateTime;
    }

    public BigDecimal getTicketPrice() {
        return ticketPrice;
    }

    public Integer getSeatsAvailable() {
        return seatsAvailable;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
