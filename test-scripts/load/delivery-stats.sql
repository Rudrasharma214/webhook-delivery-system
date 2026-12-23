-- Backlog of the whole outbox, and delivery speed of the latest load-test run.
SELECT status AS outbox_status, count(*) FROM outbox_events GROUP BY status;

SELECT count(*) AS accepted,
       count(d.id) AS delivered,
       round((count(d.id) / NULLIF(EXTRACT(EPOCH FROM max(d.delivered_at) - min(d.delivered_at)), 0))::numeric, 1)
           AS delivered_per_second,
       round((percentile_cont(0.5) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM d.delivered_at - e.created_at)))::numeric, 2)
           AS p50_seconds,
       round((percentile_cont(0.95) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM d.delivered_at - e.created_at)))::numeric, 2)
           AS p95_seconds
FROM events e
LEFT JOIN delivery_logs d ON d.event_id = e.id AND d.status = 'SUCCESS'
WHERE e.tenant_id IN (
    SELECT id FROM tenants
    WHERE code LIKE 'LOAD\_%'
      AND split_part(code, '_', 2) = (SELECT split_part(code, '_', 2) FROM tenants
                                      WHERE code LIKE 'LOAD\_%' ORDER BY created_at DESC LIMIT 1));
