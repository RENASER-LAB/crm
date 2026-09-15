-- =============================================================================
-- P1 · Canal y agenda — ajustes sobre las tablas que V1 ya creó.
--
-- V1 NO SE TOCA. Esta migración solo ALTERa: añade lo que la implementación del
-- canal y del worker necesitan, y que el molde de la hora 0 no podía prever.
-- Acordado entre P1 y P2 el 15/09/2026.
--
-- COMPATIBLE CON H2 (modo PostgreSQL), porque la suite de pruebas corre ahí.
-- Por eso NO se usa `UNIQUE NULLS NOT DISTINCT` ni índices parciales, que son
-- exclusivos de PostgreSQL 15+.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- envio_programado — la agenda. Fuente de verdad del scheduling.
--
-- CLAVE ÚNICA: se añade offset_min a la de V1.
--   contracts/templates.md declara recordatorio_evento "reutilizable −2 h / −1 h":
--   dos filas del mismo día con el mismo nombre de plantilla. Con la clave de V1
--   el segundo recordatorio chocaba con el primero y NUNCA se programaba.
--
-- DÍA "NO APLICA": confirmacion_registro no pertenece a ningún día. dia_evento_id
--   sigue siendo NOT NULL y esas filas llevan el UUID cero. Se prefirió a dejarlo
--   nullable porque con NULL la restricción única no protege nada (NULL <> NULL) y
--   la alternativa —NULLS NOT DISTINCT— no existe en H2.
--
-- SIN CLAVES FORÁNEAS a asistente ni a dia_evento: son tablas de P2 y una FK es una
--   dependencia dura entre módulos que Spring Modulith prohíbe. El UUID cero tampoco
--   sería una fila real de dia_evento.
--
-- provider_message_id SE MANTIENE: ContactoLookup de P2 resuelve el asistente por él.
-- -----------------------------------------------------------------------------
ALTER TABLE envio_programado DROP CONSTRAINT IF EXISTS fk_envio_asistente;
ALTER TABLE envio_programado DROP CONSTRAINT IF EXISTS fk_envio_dia;
ALTER TABLE envio_programado DROP CONSTRAINT IF EXISTS uq_envio_asistente_dia_plantilla;

ALTER TABLE envio_programado RENAME COLUMN enviar_en TO send_at;

ALTER TABLE envio_programado ADD COLUMN IF NOT EXISTS offset_min    integer NOT NULL DEFAULT 0;
ALTER TABLE envio_programado ADD COLUMN IF NOT EXISTS evento_id     uuid;
ALTER TABLE envio_programado ADD COLUMN IF NOT EXISTS outbox_id     uuid;
ALTER TABLE envio_programado ADD COLUMN IF NOT EXISTS ticket_id     uuid;
-- La hora calculada ya había pasado al programar: se mandó igual, y queda auditado.
ALTER TABLE envio_programado ADD COLUMN IF NOT EXISTS tarde         boolean NOT NULL DEFAULT false;
-- Reclamo del worker: permite devolver a PENDIENTE lo que dejó colgado un proceso muerto.
ALTER TABLE envio_programado ADD COLUMN IF NOT EXISTS reclamado_en  timestamp with time zone;
ALTER TABLE envio_programado ADD COLUMN IF NOT EXISTS reclamado_por text;
ALTER TABLE envio_programado ADD COLUMN IF NOT EXISTS resuelto_en   timestamp with time zone;

ALTER TABLE envio_programado
    ADD CONSTRAINT uq_envio_asistente_dia_plantilla_offset
    UNIQUE (asistente_id, dia_evento_id, plantilla, offset_min);

-- -----------------------------------------------------------------------------
-- conversacion — dos columnas que el canal necesita y V1 no tenía.
-- -----------------------------------------------------------------------------
ALTER TABLE conversacion ADD COLUMN IF NOT EXISTS ultimo_saliente_en timestamp with time zone;
ALTER TABLE conversacion ADD COLUMN IF NOT EXISTS numero_whatsapp_id uuid;

-- -----------------------------------------------------------------------------
-- whatsapp_inbox — recepción durable.
--   provider_message_id UNIQUE ya viene de V1: es la idempotencia del contrato.
--   Falta el ciclo de vida RECIBIDO → PROCESANDO → PROCESADO, que es lo que hace
--   durable la recepción: sin estado no se puede reclamar ni reintentar nada.
-- -----------------------------------------------------------------------------
ALTER TABLE whatsapp_inbox ADD COLUMN IF NOT EXISTS tipo_entrada         text;
ALTER TABLE whatsapp_inbox ADD COLUMN IF NOT EXISTS telefono_normalizado text;
ALTER TABLE whatsapp_inbox ADD COLUMN IF NOT EXISTS estado               text NOT NULL DEFAULT 'RECIBIDO';
ALTER TABLE whatsapp_inbox ADD COLUMN IF NOT EXISTS intentos             integer NOT NULL DEFAULT 0;
ALTER TABLE whatsapp_inbox ADD COLUMN IF NOT EXISTS reclamado_en         timestamp with time zone;

CREATE INDEX IF NOT EXISTS ix_inbox_estado ON whatsapp_inbox (estado, recibido_en);

-- -----------------------------------------------------------------------------
-- whatsapp_outbox — todo intento de salida, haya salido o no.
--   origen y motivo son lo que permite responder, meses después, por qué una
--   persona no recibió un mensaje.
-- -----------------------------------------------------------------------------
ALTER TABLE whatsapp_outbox ADD COLUMN IF NOT EXISTS conversacion_id uuid;
ALTER TABLE whatsapp_outbox ADD COLUMN IF NOT EXISTS asistente_id    uuid;
ALTER TABLE whatsapp_outbox ADD COLUMN IF NOT EXISTS origen          text;
ALTER TABLE whatsapp_outbox ADD COLUMN IF NOT EXISTS motivo          text;
ALTER TABLE whatsapp_outbox ADD COLUMN IF NOT EXISTS actualizado_en  timestamp with time zone;

-- Un id de proveedor identifica un mensaje y solo uno. Los NULL no chocan entre sí
-- ni en PostgreSQL ni en H2, así que las filas que nunca salieron conviven.
CREATE UNIQUE INDEX IF NOT EXISTS uq_outbox_provider_message
    ON whatsapp_outbox (provider_message_id);

CREATE INDEX IF NOT EXISTS ix_outbox_asistente ON whatsapp_outbox (asistente_id, creado_en);

-- -----------------------------------------------------------------------------
-- ventana_servicio — una fila por conversación: la ventana es un estado, no un log.
--   Sin esta restricción, cada entrante iría creando filas y "¿está abierta?" pasaría
--   a depender de cuál se lea.
-- -----------------------------------------------------------------------------
ALTER TABLE ventana_servicio ADD COLUMN IF NOT EXISTS tipo_apertura text NOT NULL DEFAULT 'SERVICIO';
ALTER TABLE ventana_servicio ADD COLUMN IF NOT EXISTS actualizado_en timestamp with time zone;
ALTER TABLE ventana_servicio
    ADD CONSTRAINT uq_ventana_conversacion UNIQUE (conversacion_id);
