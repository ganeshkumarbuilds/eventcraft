package com.eventcraft.booking;

import java.security.Principal;
import java.util.List;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BookingController {
    private final BookingService service;

    public BookingController(BookingService service) {
        this.service = service;
    }

    @PostMapping("/api/events/{id}/book")
    @ResponseStatus(HttpStatus.CREATED)
    public BookingResponse book(@PathVariable long id, @Valid @RequestBody BookTicketsRequest request,
                                Principal principal) {
        return service.book(Long.parseLong(principal.getName()), id, request.tickets().intValueExact());
    }

    @GetMapping("/api/bookings/me")
    public List<BookingResponse> history(Principal principal) {
        return service.history(Long.parseLong(principal.getName()));
    }

    @PostMapping("/api/bookings/{id}/cancel")
    public BookingResponse cancel(@PathVariable long id, Principal principal) {
        return service.cancel(Long.parseLong(principal.getName()), id);
    }
}
