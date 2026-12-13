package com.eventcraft.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Locale;

import jakarta.persistence.criteria.Predicate;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.StringUtils;

public record EventSearch(
        String name, String venue, String category, Instant startDate, Instant endDate,
        @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal minPrice,
        @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal maxPrice) {

    @AssertTrue
    public boolean isRangeValid() {
        return (startDate == null || endDate == null || !startDate.isAfter(endDate))
                && (minPrice == null || maxPrice == null || minPrice.compareTo(maxPrice) <= 0);
    }

    Specification<Event> upcoming(Instant now) {
        return (event, query, cb) -> {
            var filters = new ArrayList<Predicate>();
            filters.add(cb.greaterThan(event.get("dateTime"), now));
            // LOCATE treats %, _ and backslashes as literal characters.
            if (StringUtils.hasText(name)) {
                filters.add(cb.gt(cb.locate(cb.lower(event.get("name")), name.strip().toLowerCase(Locale.ROOT)), 0));
            }
            if (StringUtils.hasText(venue)) {
                filters.add(cb.gt(cb.locate(cb.lower(event.get("venue")), venue.strip().toLowerCase(Locale.ROOT)), 0));
            }
            if (StringUtils.hasText(category)) {
                filters.add(cb.equal(cb.lower(event.get("category")), category.strip().toLowerCase(Locale.ROOT)));
            }
            if (startDate != null) {
                filters.add(cb.greaterThanOrEqualTo(event.get("dateTime"), startDate));
            }
            if (endDate != null) {
                filters.add(cb.lessThanOrEqualTo(event.get("dateTime"), endDate));
            }
            if (minPrice != null) {
                filters.add(cb.greaterThanOrEqualTo(event.get("ticketPrice"), minPrice));
            }
            if (maxPrice != null) {
                filters.add(cb.lessThanOrEqualTo(event.get("ticketPrice"), maxPrice));
            }
            return cb.and(filters.toArray(Predicate[]::new));
        };
    }
}
