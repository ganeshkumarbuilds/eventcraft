package com.eventcraft.event;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record UpdateEventRequest(
        @NotBlank String eventCode,
        @NotBlank String name,
        @NotBlank String venue,
        @NotBlank String category,
        @NotNull Instant dateTime,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal ticketPrice) {}
