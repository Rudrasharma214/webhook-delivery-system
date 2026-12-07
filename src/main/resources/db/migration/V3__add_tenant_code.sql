-- Tenant code: globally unique, human-chosen identifier sent as the X-Tenant-ID header.
ALTER TABLE tenants ADD COLUMN code TEXT;

-- Existing tenants get a generated code so the column can be made NOT NULL.
UPDATE tenants SET code = 'tenant-' || substr(id::text, 1, 8) WHERE code IS NULL;

ALTER TABLE tenants ALTER COLUMN code SET NOT NULL;
ALTER TABLE tenants ADD CONSTRAINT uq_tenants_code UNIQUE (code);
