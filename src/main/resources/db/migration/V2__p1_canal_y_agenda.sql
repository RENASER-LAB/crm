-- =============================================================================
-- P1 - Canal WhatsApp y agenda.
--
-- Dueno: Persona 1. Tablas de contracts/README y docs/13-plan-integracion 2.8:
--   whatsapp_inbox - whatsapp_outbox - conversacion - mensaje
--   plantilla - ventana_servicio - numero_whatsapp - envio_programado
--
-- POR QUE V2 Y NO V1
--   El plan reserva V1__schema.sql para el esquema conjunto (hora 0, los cuatro) y
--   V2__p1_*.sql para P1. Al escribir esto V1 todavia no existe. Esta migracion es
--   AUTOCONTENIDA: se aplica con o sin V1. Si P2 escribe V1 mas tarde, NO debe incluir
--   estas ocho tablas.
--
-- SIN CLAVES FORANEAS HACIA TABLAS DE P2
--   asistente_id / dia_evento_id / evento_id son uuid planos, sin FK. Dos razones:
--   (1) P1 no es dueno de esas tablas y una FK seria una dependencia dura entre modulos
--       que Spring Modulith prohibe; (2) permite aplicar esta migracion antes que V1.
--   La integridad referencial la garantiza P2 en su lado.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- numero_whatsapp - el numero emisor y sus limites (docs/09-arquitectura-corregida 6.3)
-- -----------------------------------------------------------------------------
CREATE TABLE numero_whatsapp (
    id                  uuid PRIMARY KEY,
    phone_number_id     text        NOT NULL UNIQUE,
    display_number      text,
    quality_rating      text        NOT NULL DEFAULT 'VERDE',
    tier                integer     NOT NULL DEFAULT 250,
    destinatarios_hoy   integer     NOT NULL DEFAULT 0,
    dia_contador        date        NOT NULL DEFAULT CURRENT_DATE,
    creado_en           timestamptz NOT NULL DEFAULT now(),
    actualizado_en      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT numero_whatsapp_quality_chk CHECK (quality_rating IN ('VERDE','AMARILLO','ROJO')),
    CONSTRAINT numero_whatsapp_tier_chk    CHECK (tier IN (250, 1000, 2000, 10000, 100000))
);

-- -----------------------------------------------------------------------------
-- plantilla - estado de aprobacion en Meta. Nunca se asume APROBADA.
-- -----------------------------------------------------------------------------
CREATE TABLE plantilla (
    id                  uuid PRIMARY KEY,
    nombre              text        NOT NULL,
    idioma              text        NOT NULL DEFAULT 'es',
    categoria           text        NOT NULL DEFAULT 'UTILITY',
    estado_aprobacion   text        NOT NULL DEFAULT 'BORRADOR',
    motivo_rechazo      text,
    variables           integer     NOT NULL DEFAULT 0,
    creado_en           timestamptz NOT NULL DEFAULT now(),
    actualizado_en      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT plantilla_nombre_idioma_uk UNIQUE (nombre, idioma),
    CONSTRAINT plantilla_categoria_chk CHECK (categoria IN ('UTILITY','MARKETING','AUTHENTICATION')),
    CONSTRAINT plantilla_estado_chk     CHECK (estado_aprobacion IN ('BORRADOR','EN_REVISION','APROBADA','RECHAZADA'))
);

-- -----------------------------------------------------------------------------
-- conversacion - un hilo por telefono destinatario
-- -----------------------------------------------------------------------------
CREATE TABLE conversacion (
    id                      uuid PRIMARY KEY,
    telefono_normalizado    text        NOT NULL,
    numero_whatsapp_id      uuid        REFERENCES numero_whatsapp(id),
    asistente_id            uuid,       -- de P2; sin FK a proposito
    ultimo_entrante_en      timestamptz,
    ultimo_saliente_en      timestamptz,
    creado_en               timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT conversacion_telefono_uk UNIQUE (telefono_normalizado)
);

-- -----------------------------------------------------------------------------
-- ventana_servicio - 24 h desde el ultimo entrante (72 h si abre por CTWA)
-- -----------------------------------------------------------------------------
CREATE TABLE ventana_servicio (
    id                  uuid PRIMARY KEY,
    conversacion_id     uuid        NOT NULL REFERENCES conversacion(id) ON DELETE CASCADE,
    abierta_hasta       timestamptz NOT NULL,
    tipo_apertura       text        NOT NULL DEFAULT 'SERVICIO',
    actualizado_en      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ventana_servicio_conversacion_uk UNIQUE (conversacion_id),
    CONSTRAINT ventana_servicio_tipo_chk CHECK (tipo_apertura IN ('SERVICIO','FEP_72H'))
);

-- -----------------------------------------------------------------------------
-- whatsapp_inbox - recepcion durable. Se guarda ANTES de procesar nada.
--   provider_message_id UNIQUE es la garantia de idempotencia del contrato:
--   Meta reenvia webhooks y el mismo id dos veces debe producir un solo efecto.
-- -----------------------------------------------------------------------------
CREATE TABLE whatsapp_inbox (
    id                      uuid PRIMARY KEY,
    provider_message_id     text        NOT NULL,
    tipo_entrada            text        NOT NULL,   -- MENSAJE | ESTADO
    telefono_normalizado    text,
    payload                 jsonb       NOT NULL,   -- retencion en docs/P1-implementacion.md
    estado                  text        NOT NULL DEFAULT 'RECIBIDO',
    intentos                integer     NOT NULL DEFAULT 0,
    error                   text,
    recibido_en             timestamptz NOT NULL DEFAULT now(),
    reclamado_en            timestamptz,
    procesado_en            timestamptz,
    CONSTRAINT whatsapp_inbox_provider_message_id_uk UNIQUE (provider_message_id),
    CONSTRAINT whatsapp_inbox_tipo_chk   CHECK (tipo_entrada IN ('MENSAJE','ESTADO')),
    CONSTRAINT whatsapp_inbox_estado_chk CHECK (estado IN ('RECIBIDO','PROCESANDO','PROCESADO','ERROR'))
);

-- El worker solo mira lo pendiente: indice parcial, no uno sobre toda la tabla.
CREATE INDEX whatsapp_inbox_pendiente_ix
    ON whatsapp_inbox (recibido_en)
    WHERE estado IN ('RECIBIDO','PROCESANDO');

-- -----------------------------------------------------------------------------
-- mensaje - trazabilidad de conversacion (entrante y saliente)
-- -----------------------------------------------------------------------------
CREATE TABLE mensaje (
    id                      uuid PRIMARY KEY,
    conversacion_id         uuid        NOT NULL REFERENCES conversacion(id) ON DELETE CASCADE,
    direccion               text        NOT NULL,   -- ENTRANTE | SALIENTE
    tipo                    text        NOT NULL,   -- TEXTO | BOTON | FLOW | PLANTILLA | IMAGEN | UBICACION
    provider_message_id     text,
    texto                   text,
    boton_id                text,
    flow_id                 text,
    datos                   jsonb,
    creado_en               timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT mensaje_direccion_chk CHECK (direccion IN ('ENTRANTE','SALIENTE'))
);

CREATE INDEX mensaje_conversacion_ix ON mensaje (conversacion_id, creado_en DESC);
CREATE UNIQUE INDEX mensaje_provider_message_id_uk
    ON mensaje (provider_message_id) WHERE provider_message_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- whatsapp_outbox - todo intento de salida queda trazable, haya salido o no.
--   NUNCA se guarda el token. HTTP 200 del proveedor => ACEPTADO, no DELIVERED:
--   sent/delivered/read/failed llegan despues por webhook.
-- -----------------------------------------------------------------------------
CREATE TABLE whatsapp_outbox (
    id                      uuid PRIMARY KEY,
    conversacion_id         uuid        REFERENCES conversacion(id) ON DELETE SET NULL,
    asistente_id            uuid,       -- de P2; sin FK a proposito
    telefono_normalizado    text        NOT NULL,
    tipo                    text        NOT NULL,   -- PLANTILLA | TEXTO | IMAGEN | UBICACION
    plantilla               text,
    origen                  text        NOT NULL,   -- AGENDA | AGENTE | FALLBACK | CONSOLA
    estado                  text        NOT NULL,
    provider_message_id     text,
    motivo                  text,       -- decision del gate o error resumido del proveedor
    creado_en               timestamptz NOT NULL DEFAULT now(),
    enviado_en              timestamptz,
    actualizado_en          timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT whatsapp_outbox_tipo_chk   CHECK (tipo IN ('PLANTILLA','TEXTO','IMAGEN','UBICACION')),
    CONSTRAINT whatsapp_outbox_origen_chk CHECK (origen IN ('AGENDA','AGENTE','FALLBACK','CONSOLA')),
    CONSTRAINT whatsapp_outbox_estado_chk CHECK (estado IN
        ('PENDIENTE','ACEPTADO','SENT','DELIVERED','READ','FAILED','RECHAZADO','SUPRIMIDO','DIFERIDO'))
);

CREATE UNIQUE INDEX whatsapp_outbox_provider_message_id_uk
    ON whatsapp_outbox (provider_message_id) WHERE provider_message_id IS NOT NULL;
CREATE INDEX whatsapp_outbox_asistente_ix ON whatsapp_outbox (asistente_id, creado_en DESC);

-- -----------------------------------------------------------------------------
-- envio_programado - LA AGENDA. Fuente de verdad del scheduling: nunca memoria Java.
--
-- CLAVE UNICA - desvio documentado del contrato 2.8
--   El contrato fija (asistente_id, dia_evento_id, plantilla) UNIQUE, pero
--   contracts/templates.md declara recordatorio_evento "reutilizable -2 h / -1 h":
--   dos filas del mismo dia con el mismo nombre de plantilla. La clave del contrato
--   las colisiona y el segundo recordatorio nunca se programaria.
--   Minimo desvio: se anade offset_min como discriminador.
--
--   NULLS NOT DISTINCT (PostgreSQL 15+, el compose usa 16) es imprescindible:
--   confirmacion_registro no tiene dia y, con la semantica normal, NULL <> NULL dejaria
--   la idempotencia sin proteccion.
-- -----------------------------------------------------------------------------
CREATE TABLE envio_programado (
    id                  uuid PRIMARY KEY,
    asistente_id        uuid        NOT NULL,   -- de P2; sin FK a proposito
    dia_evento_id       uuid,                   -- NULL en confirmacion_registro
    evento_id           uuid,
    plantilla           text        NOT NULL,   -- nombre exacto de contracts/templates.md
    offset_min          integer     NOT NULL DEFAULT 0,
    send_at             timestamptz NOT NULL,
    estado              text        NOT NULL DEFAULT 'PENDIENTE',
    intentos            integer     NOT NULL DEFAULT 0,
    motivo              text,
    outbox_id           uuid        REFERENCES whatsapp_outbox(id) ON DELETE SET NULL,
    ticket_id           uuid,                   -- de P2, solo para qr_acceso
    tarde               boolean     NOT NULL DEFAULT false,
    creado_en           timestamptz NOT NULL DEFAULT now(),
    reclamado_en        timestamptz,
    reclamado_por       text,
    resuelto_en         timestamptz,
    CONSTRAINT envio_programado_uk
        UNIQUE NULLS NOT DISTINCT (asistente_id, dia_evento_id, plantilla, offset_min),
    CONSTRAINT envio_programado_estado_chk CHECK (estado IN
        ('PENDIENTE','PROCESANDO','ENVIADO','SUPRIMIDO','RECHAZADO','CANCELADO','DIFERIDO','FALLIDO'))
);

-- El worker pregunta siempre por lo mismo: pendiente y vencido.
CREATE INDEX envio_programado_pendiente_ix
    ON envio_programado (send_at)
    WHERE estado IN ('PENDIENTE','DIFERIDO');

-- La cancelacion en cascada busca por persona.
CREATE INDEX envio_programado_asistente_ix ON envio_programado (asistente_id, estado);

-- Reaper de filas reclamadas por un worker que murio.
CREATE INDEX envio_programado_reclamado_ix
    ON envio_programado (reclamado_en)
    WHERE estado = 'PROCESANDO';
