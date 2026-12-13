package com.eventcraft.booking;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    @Query("select b from Booking b join fetch b.event where b.user.id = ?1 order by b.bookedAt desc, b.id desc")
    List<Booking> findAllByUser_Id(Long userId);

    @Query("select b.event.id from Booking b where b.id = ?1")
    Optional<Long> findEventId(Long bookingId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = ?1")
    Optional<Booking> findByIdForUpdate(Long bookingId);
}
