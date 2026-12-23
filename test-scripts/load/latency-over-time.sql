-- Delivery time of the latest load-test run in 10-second slices, to see if slowness is only at the start.
SELECT to_timestamp(floor(extract(epoch FROM e.created_at) / 10) * 10)::time(0) AS slice_start,
       count(*) AS events,
       round((percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM d.delivered_at - e.created_at)))::numeric, 2)
           AS p50_seconds,
       round((percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM d.delivered_at - e.created_at)))::numeric, 2)
           AS p95_seconds,
       round(max(extract(epoch FROM d.delivered_at - e.created_at))::numeric, 2) AS max_seconds
FROM events e
JOIN delivery_logs d ON d.event_id = e.id AND d.status = 'SUCCESS'
WHERE e.tenant_id IN (
    SELECT id FROM tenants
    WHERE code LIKE 'LOAD\_%'
      AND split_part(code, '_', 2) = (SELECT split_part(code, '_', 2) FROM tenants
                                      WHERE code LIKE 'LOAD\_%' ORDER BY created_at DESC LIMIT 1))
GROUP BY 1
ORDER BY 1;
