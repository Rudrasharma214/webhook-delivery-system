package com.webhookdelivery.db.repository;

import com.webhookdelivery.db.entity.Event;
import com.webhookdelivery.db.enums.EventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/** Database access for events. */
public interface EventRepository extends JpaRepository<Event, UUID> {

    // Finds the event a previous request with the same Idempotency-Key created.
    Optional<Event> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    // Updates only the status column, without loading the event first.
    @Transactional
    @Modifying
    @Query("UPDATE Event e SET e.status = :status WHERE e.id = :id")
    void updateStatus(@Param("id") UUID id, @Param("status") EventStatus status);
}
