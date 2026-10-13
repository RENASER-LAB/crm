-- Detalle de auditoría inmutable: su única revisión es la de creación.
ALTER TABLE auditoria ADD COLUMN revision bigint NOT NULL DEFAULT 1 CHECK(revision=1);
