package com.eventcraft.event;

import java.math.BigDecimal;
import java.time.Instant;

public record EventResponse(Long id, String eventCode, String name, String venue, String category,
                            Instant dateTime, BigDecimal ticketPrice, int seatsAvailable) {
    static EventResponse from(Event event) {
        return new EventResponse(event.getId(), event.getEventCode(), event.getName(), event.getVenue(),
                event.getCategory(), event.getDateTime(), event.getTicketPrice(), event.getSeatsAvailable());
    }
}
