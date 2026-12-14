package com.webhookdelivery.db.repository;

import com.webhookdelivery.db.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/** Database access for the outbox. */
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    // Locks the oldest unpublished rows; call inside a transaction.
    // SKIP LOCKED lets several app instances poll without publishing a row twice.
    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'NEW'
            ORDER BY created_at
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> findUnpublishedForUpdate(@Param("batchSize") int batchSize);
}
