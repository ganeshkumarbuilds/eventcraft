package com.eventcraft.event;

import java.time.Clock;
import java.util.List;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class EventService {
    private final EventRepository events;
    private final Clock clock;

    public EventService(EventRepository events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    public EventResponse create(CreateEventRequest request) {
        Event event = new Event(request.eventCode(), request.name(), request.venue(), request.category(),
                request.dateTime(), request.ticketPrice(), request.seatsAvailable().intValueExact());
        return EventResponse.from(events.saveAndFlush(event));
    }

    @Transactional(readOnly = true)
    public List<EventResponse> search(EventSearch criteria) {
        return events.findAll(criteria.upcoming(clock.instant()), Sort.by("dateTime", "id"))
                .stream().map(EventResponse::from).toList();
    }

    public EventResponse update(long id, UpdateEventRequest request) {
        Event event = lockedEvent(id);
        event.updateMetadata(request.eventCode(), request.name(), request.venue(), request.category(),
                request.dateTime(), request.ticketPrice());
        events.flush();
        return EventResponse.from(event);
    }

    public void delete(long id) {
        events.delete(lockedEvent(id));
        events.flush();
    }

    public EventResponse addSeats(long id, int seats) {
        Event event = lockedEvent(id);
        if (seats < 1 || seats > Integer.MAX_VALUE - event.getSeatsAvailable()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid seat addition.");
        }
        event.addSeats(seats);
        return EventResponse.from(event);
    }

    private Event lockedEvent(long id) {
        return events.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
    }
}
