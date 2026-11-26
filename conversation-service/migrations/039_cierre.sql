-- Cierre (spec 042, R19 a R23). Solo agrega: sin filas nuevas, el bot se comporta como antes.
--
--   conversacion.equipo        los responsables del equipo no son leads: no entran a turnos ni a la Bandeja.
--   pase_humano                un registro por cada vez que una conversación espera a una persona (R19).
--   alerta_pase                las alertas por WhatsApp de un pase, una por nivel (R20).
--   pago_captura_revision      la captura de pago que una persona del equipo valida o rechaza (R22).
ALTER TABLE conversacion ADD COLUMN equipo boolean NOT NULL DEFAULT false;

CREATE TABLE pase_humano (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 origen text NOT NULL CHECK (origen IN ('AGENTE','BOT','PAGO','CITA','PORTERO')),
 motivo text NOT NULL CHECK (char_length(motivo) BETWEEN 1 AND 60),
 resumen text NOT NULL CHECK (char_length(resumen) <= 450),
 estado text NOT NULL DEFAULT 'ABIERTO' CHECK (estado IN ('ABIERTO','ATENDIDO','CERRADO')),
 abierto_en timestamptz NOT NULL DEFAULT now(), resuelto_en timestamptz, resuelto_por text,
 FOREIGN KEY (conversacion_id, cuenta_id, ambito) REFERENCES conversacion (id, cuenta_id, ambito));
CREATE UNIQUE INDEX pase_abierto_uk ON pase_humano (conversacion_id) WHERE estado = 'ABIERTO';
CREATE INDEX pase_abierto_hora_idx ON pase_humano (abierto_en) WHERE estado = 'ABIERTO';

CREATE TABLE alerta_pase (
 id uuid_v7 PRIMARY KEY, pase_id uuid_v7 NOT NULL REFERENCES pase_humano (id) ON DELETE CASCADE,
 nivel smallint NOT NULL CHECK (nivel BETWEEN 1 AND 3),
 responsable_nombre text NOT NULL, destino text,
 estado text NOT NULL CHECK (estado IN ('PROGRAMADA','ENVIADA','OMITIDA','FALLIDA')),
 motivo text, envio_id uuid_v7, programada_para timestamptz NOT NULL, enviada_en timestamptz,
 UNIQUE (pase_id, nivel));

CREATE TABLE pago_captura_revision (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 mensaje_id uuid_v7 NOT NULL, registro_id uuid, campana_id uuid, medio_id uuid_v7,
 estado text NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','VALIDADA','RECHAZADA','SIN_CUPO')),
 creada_en timestamptz NOT NULL DEFAULT now(), resuelta_en timestamptz, resuelta_por text, nota text,
 UNIQUE (mensaje_id));
CREATE INDEX captura_pendiente_idx ON pago_captura_revision (cuenta_id, creada_en) WHERE estado = 'PENDIENTE';
