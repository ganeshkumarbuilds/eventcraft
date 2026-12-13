package com.eventcraft.event;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record AddSeatsRequest(
        @NotNull @Positive @Digits(integer = 10, fraction = 0) @Max(Integer.MAX_VALUE) BigDecimal seats) {}
