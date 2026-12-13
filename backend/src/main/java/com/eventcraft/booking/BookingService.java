package com.eventcraft.booking;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;

import com.eventcraft.event.Event;
import com.eventcraft.event.EventRepository;
import com.eventcraft.user.User;
import com.eventcraft.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class BookingService {
    private static final BigDecimal MAX_TOTAL = new BigDecimal("99999999999999999.99");

    private final BookingRepository bookings;
    private final EventRepository events;
    private final UserRepository users;
    private final Clock clock;

    public BookingService(BookingRepository bookings, EventRepository events, UserRepository users, Clock clock) {
        this.bookings = bookings;
        this.events = events;
        this.users = users;
        this.clock = clock;
    }

    public BookingResponse book(long userId, long eventId, int tickets) {
        Event event = lockedEvent(eventId);
        requireUpcoming(event);
        if (tickets > event.getSeatsAvailable()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Not enough seats available.");
        }
        BigDecimal total = event.getTicketPrice().multiply(BigDecimal.valueOf(tickets));
        if (total.compareTo(MAX_TOTAL) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Booking total exceeds the supported limit.");
        }
        User user = users.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account unavailable."));
        event.reserveSeats(tickets);
        Booking booking = new Booking(user, event, tickets, total, BookingStatus.CONFIRMED);
        return BookingResponse.from(bookings.save(booking));
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> history(long userId) {
        return bookings.findAllByUser_Id(userId).stream().map(BookingResponse::from).toList();
    }

    public BookingResponse cancel(long userId, long bookingId) {
        // Read only the foreign key so no stale Booking enters the persistence context before locking.
        long eventId = bookings.findEventId(bookingId).orElseThrow(BookingService::missingBooking);
        Event event = lockedEvent(eventId);
        Booking booking = bookings.findByIdForUpdate(bookingId).orElseThrow(BookingService::missingBooking);
        if (booking.getUser().getId() != userId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the booking owner can cancel.");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Booking already cancelled.");
        }
        requireUpcoming(event);
        if (booking.getTickets() > Integer.MAX_VALUE - event.getSeatsAvailable()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Restoring seats would exceed capacity.");
        }
        booking.cancel();
        event.addSeats(booking.getTickets());
        return BookingResponse.from(booking);
    }

    private Event lockedEvent(long id) {
        return events.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
    }

    private void requireUpcoming(Event event) {
        if (!event.getDateTime().isAfter(clock.instant())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Event has already started.");
        }
    }

    private static ResponseStatusException missingBooking() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found.");
    }
}
