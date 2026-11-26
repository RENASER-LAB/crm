-- Cierre (spec 042, R20). Solo agrega: sin filas, ninguna marca tiene alertas y todo se comporta como antes.
-- Corre igual en H2 y Postgres (sin índices parciales).
-- Quién avisa y cuándo cuando un pase a humano queda sin atender. Nace apagada (FR-14).
CREATE TABLE escalamiento_regla (
  marca_id uuid PRIMARY KEY REFERENCES marca (id),
  activo boolean NOT NULL DEFAULT false,
  minutos_siguiente integer NOT NULL DEFAULT 5 CHECK (minutos_siguiente BETWEEN 1 AND 60),
  minutos_jefe integer NOT NULL DEFAULT 15 CHECK (minutos_jefe BETWEEN 2 AND 120),
  actualizada_en timestamp with time zone NOT NULL, actualizada_por text,
  CONSTRAINT ck_escalamiento_minutos CHECK (minutos_jefe > minutos_siguiente));
-- Lista ordenada de responsables (A-02): por marca (cuenta_id NULL) o por número de WhatsApp (cuenta_id).
CREATE TABLE escalamiento_responsable (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  cuenta_id uuid,
  orden smallint NOT NULL CHECK (orden BETWEEN 1 AND 20),
  nombre text NOT NULL, telefono text NOT NULL,                  -- E.164
  rol text NOT NULL CHECK (rol IN ('RESPONSABLE','JEFE')),
  silencio_desde text, silencio_hasta text,                      -- 'HH:MM' en la zona de la marca (A-04)
  activo boolean NOT NULL DEFAULT true,
  CONSTRAINT uq_escalamiento_orden UNIQUE (marca_id, cuenta_id, orden));
