package com.eventcraft.booking;

import java.math.BigDecimal;
import java.time.Instant;

import com.eventcraft.event.Event;

public record BookingResponse(Long id, Long eventId, String eventCode, String eventName,
                              String venue, String category, Instant eventDateTime, int tickets,
                              BigDecimal totalPrice, Instant bookedAt, BookingStatus status) {
    static BookingResponse from(Booking booking) {
        Event event = booking.getEvent();
        return new BookingResponse(booking.getId(), event.getId(), event.getEventCode(), event.getName(),
                event.getVenue(), event.getCategory(), event.getDateTime(), booking.getTickets(),
                booking.getTotalPrice(), booking.getBookedAt(), booking.getStatus());
    }
}
