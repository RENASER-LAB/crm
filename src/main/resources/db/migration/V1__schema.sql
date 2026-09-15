-- =====================================================================
-- V1__schema.sql — esquema base del CRM de eventos.
--
-- ESTE ARCHIVO NO SE EDITA NUNCA MÁS. Una vez aplicado, Flyway valida su
-- checksum; cualquier cambio rompe el arranque de todos.
--   · P1 añade sus migraciones como  V2__p1_<que_hace>.sql
--   · P2 añade las suyas como        V3__p2_<que_hace>.sql
--
-- Portabilidad: el mismo archivo corre en Postgres 16 (producción/dev) y en
-- H2 en modo PostgreSQL (tests). Por eso: sin jsonb (los payloads JSON van en
-- `text`), sin gen_random_uuid() (los UUID los genera Java), sin índices
-- parciales con WHERE y sin tipos propietarios.
--
-- El esquema destino es `crm`; lo fija Flyway (spring.flyway.default-schema),
-- por eso las tablas van sin calificar.
--
-- Dueños (docs/13-plan-integracion.md §2.8):
--   P2: evento, dia_evento, asistente, inscripcion_dia, consentimiento,
--       supresion_global, ticket_checkin, escaneo, auditoria
--   P1: conversacion, mensaje, whatsapp_inbox, whatsapp_outbox,
--       envio_programado, plantilla, ventana_servicio, numero_whatsapp, shedlock
-- =====================================================================


-- ---------------------------------------------------------------------
-- P2 · Evento y días
-- ---------------------------------------------------------------------
create table evento (
    id                  uuid primary key,
    slug                text not null,
    nombre              text not null,
    sede                text,
    lat                 double precision,
    lng                 double precision,
    cierre_registro_min integer not null default 15,
    tope_mensajes_dia   integer not null default 4,
    zona_horaria        text not null default 'America/Lima',
    creado_en           timestamp with time zone not null,
    constraint uq_evento_slug unique (slug)
);

create table dia_evento (
    id        uuid primary key,
    evento_id uuid not null,
    fecha     date not null,
    inicio    time not null,
    fin       time not null,
    constraint fk_dia_evento_evento foreign key (evento_id) references evento (id),
    constraint uq_dia_evento_fecha unique (evento_id, fecha)
);

create index ix_dia_evento_evento on dia_evento (evento_id);


-- ---------------------------------------------------------------------
-- P2 · Asistente e inscripciones
-- estado: REGISTRADO | CONFIRMADO | ASISTIO | RESPONDIO | CANCELADO | NO_SHOW | BAJA
-- ---------------------------------------------------------------------
create table asistente (
    id                   uuid primary key,
    evento_id            uuid not null,
    nombre               text not null,
    telefono_normalizado text not null,
    email                text,
    estado               text not null,
    ultimo_contacto      timestamp with time zone,
    creado_en            timestamp with time zone not null,
    actualizado_en       timestamp with time zone not null,
    constraint fk_asistente_evento foreign key (evento_id) references evento (id),
    constraint uq_asistente_telefono_evento unique (telefono_normalizado, evento_id)
);

create index ix_asistente_evento on asistente (evento_id);
create index ix_asistente_estado on asistente (estado);
create index ix_asistente_telefono on asistente (telefono_normalizado);

create table inscripcion_dia (
    id            uuid primary key,
    asistente_id  uuid not null,
    dia_evento_id uuid not null,
    creado_en     timestamp with time zone not null,
    constraint fk_inscripcion_asistente foreign key (asistente_id) references asistente (id),
    constraint fk_inscripcion_dia foreign key (dia_evento_id) references dia_evento (id),
    constraint uq_inscripcion_asistente_dia unique (asistente_id, dia_evento_id)
);

create index ix_inscripcion_asistente on inscripcion_dia (asistente_id);
create index ix_inscripcion_dia on inscripcion_dia (dia_evento_id);


-- ---------------------------------------------------------------------
-- P2 · Consentimiento y supresión
-- Sin consentimiento aceptado no existe el asistente: ambos se escriben en la
-- misma transacción (intake/).
-- ---------------------------------------------------------------------
create table consentimiento (
    id             uuid primary key,
    asistente_id   uuid not null,
    aceptado       boolean not null,
    texto_version  text not null,
    texto_aceptado text not null,
    ip             text,
    canal_origen   text not null,  -- LANDING | CTWA | IMPORTACION
    otorgado_en    timestamp with time zone not null,
    revocado_en    timestamp with time zone,
    constraint fk_consentimiento_asistente foreign key (asistente_id) references asistente (id)
);

create index ix_consentimiento_asistente on consentimiento (asistente_id);

-- La supresión es por TELÉFONO, no por asistente: sobrevive a un registro nuevo.
create table supresion_global (
    id                   uuid primary key,
    telefono_normalizado text not null,
    motivo               text,
    origen               text,
    creado_en            timestamp with time zone not null,
    constraint uq_supresion_telefono unique (telefono_normalizado)
);


-- ---------------------------------------------------------------------
-- P2 · Tickets de check-in y escaneos
-- Un ticket por (asistente, día). Al reemitir, el anterior queda invalidado.
-- ---------------------------------------------------------------------
create table ticket_checkin (
    id            uuid primary key,
    asistente_id  uuid not null,
    dia_evento_id uuid not null,
    token         text not null,
    emitido_en    timestamp with time zone not null,
    expira_en     timestamp with time zone not null,
    invalidado_en timestamp with time zone,
    constraint fk_ticket_asistente foreign key (asistente_id) references asistente (id),
    constraint fk_ticket_dia foreign key (dia_evento_id) references dia_evento (id)
);

create index ix_ticket_asistente_dia on ticket_checkin (asistente_id, dia_evento_id);

-- escaneo.ticket_id UNIQUE es lo que decide el segundo escaneo: no hay
-- comprobación previa, se inserta y la base dice si ya estaba.
create table escaneo (
    id            uuid primary key,
    ticket_id     uuid not null,
    asistente_id  uuid not null,
    dia_evento_id uuid not null,
    escaneado_en  timestamp with time zone not null,
    registrado_en timestamp with time zone not null,
    dispositivo_id text,
    modo          text not null,  -- QR | MANUAL
    motivo        text,
    staff_usuario text,
    constraint fk_escaneo_ticket foreign key (ticket_id) references ticket_checkin (id),
    constraint fk_escaneo_asistente foreign key (asistente_id) references asistente (id),
    constraint fk_escaneo_dia foreign key (dia_evento_id) references dia_evento (id),
    constraint uq_escaneo_ticket unique (ticket_id)
);

create index ix_escaneo_dia on escaneo (dia_evento_id);
create index ix_escaneo_asistente on escaneo (asistente_id);


-- ---------------------------------------------------------------------
-- P2 · Auditoría (todos escriben vía el servicio de P2)
-- Todo cambio de estado y todo rechazo del PolicyGate deja fila aquí.
-- ---------------------------------------------------------------------
create table auditoria (
    id          uuid primary key,
    ocurrido_en timestamp with time zone not null,
    actor       text not null,
    accion      text not null,
    entidad     text,
    entidad_id  uuid,
    clave       text,           -- clave de negocio para contar (ej. el teléfono del envío)
    motivo      text,
    detalle     text            -- JSON serializado como texto (sin jsonb: H2)
);

create index ix_auditoria_entidad on auditoria (entidad, entidad_id);
create index ix_auditoria_ocurrido on auditoria (ocurrido_en);
create index ix_auditoria_accion on auditoria (accion, clave, ocurrido_en);


-- ---------------------------------------------------------------------
-- P1 · Conversaciones y mensajes
-- Creadas aquí para que P1 no necesite migración en la hora 0.
-- ---------------------------------------------------------------------
create table conversacion (
    id                   uuid primary key,
    telefono_normalizado text not null,
    asistente_id         uuid,
    estado               text,
    ventana_expira_en    timestamp with time zone,
    ultimo_entrante_en   timestamp with time zone,
    creado_en            timestamp with time zone not null,
    actualizado_en       timestamp with time zone not null,
    constraint uq_conversacion_telefono unique (telefono_normalizado)
);

create table mensaje (
    id                  uuid primary key,
    conversacion_id     uuid not null,
    direccion           text not null,  -- ENTRANTE | SALIENTE
    tipo                text,           -- TEXTO | BOTON | FLOW | PLANTILLA | IMAGEN | UBICACION
    texto               text,
    boton_id            text,
    flow_id             text,
    flow_datos          text,           -- JSON como texto
    plantilla           text,
    provider_message_id text,
    estado              text,           -- ENCOLADO | ENVIADO | ENTREGADO | LEIDO | FALLIDO
    creado_en           timestamp with time zone not null,
    constraint fk_mensaje_conversacion foreign key (conversacion_id) references conversacion (id)
);

create index ix_mensaje_conversacion on mensaje (conversacion_id);
create index ix_mensaje_provider on mensaje (provider_message_id);


-- ---------------------------------------------------------------------
-- P1 · Inbox / outbox del canal
-- ---------------------------------------------------------------------
create table whatsapp_inbox (
    id                  uuid primary key,
    provider_message_id text not null,
    payload             text not null,  -- JSON crudo del webhook
    recibido_en         timestamp with time zone not null,
    procesado_en        timestamp with time zone,
    error               text,
    constraint uq_inbox_provider_message unique (provider_message_id)
);

create index ix_inbox_procesado on whatsapp_inbox (procesado_en);

create table whatsapp_outbox (
    id                   uuid primary key,
    telefono_normalizado text not null,
    plantilla            text,
    texto                text,
    params               text,          -- JSON como texto
    tipo                 text not null, -- PLANTILLA | TEXTO | IMAGEN | UBICACION
    estado               text not null, -- PENDIENTE | ENVIADO | FALLIDO | SUPRIMIDO
    intentos             integer not null default 0,
    provider_message_id  text,
    error                text,
    creado_en            timestamp with time zone not null,
    enviado_en           timestamp with time zone
);

create index ix_outbox_estado on whatsapp_outbox (estado);


-- ---------------------------------------------------------------------
-- P1 · Programación de envíos
-- UNIQUE (asistente_id, dia_evento_id, plantilla): un envío de cada tipo por
-- persona y día, aunque el worker corra dos veces.
-- ---------------------------------------------------------------------
create table envio_programado (
    id                  uuid primary key,
    asistente_id        uuid not null,
    dia_evento_id       uuid not null,
    plantilla           text not null,
    enviar_en           timestamp with time zone not null,
    estado              text not null,  -- PENDIENTE | ENVIADO | CANCELADO | SUPRIMIDO | FALLIDO
    intentos            integer not null default 0,
    motivo              text,
    provider_message_id text,
    creado_en           timestamp with time zone not null,
    enviado_en          timestamp with time zone,
    constraint fk_envio_asistente foreign key (asistente_id) references asistente (id),
    constraint fk_envio_dia foreign key (dia_evento_id) references dia_evento (id),
    constraint uq_envio_asistente_dia_plantilla unique (asistente_id, dia_evento_id, plantilla)
);

create index ix_envio_pendiente on envio_programado (estado, enviar_en);
create index ix_envio_asistente on envio_programado (asistente_id);


-- ---------------------------------------------------------------------
-- P1 · Metadatos del canal
-- ---------------------------------------------------------------------
create table plantilla (
    nombre         text primary key,
    categoria      text,            -- UTILITY | MARKETING | AUTHENTICATION
    idioma         text,
    estado         text not null,   -- APROBADA | PENDIENTE | RECHAZADA
    variables      integer,
    actualizado_en timestamp with time zone not null
);

create table ventana_servicio (
    id              uuid primary key,
    conversacion_id uuid not null,
    abierta_en      timestamp with time zone not null,
    expira_en       timestamp with time zone not null,
    constraint fk_ventana_conversacion foreign key (conversacion_id) references conversacion (id)
);

create index ix_ventana_conversacion on ventana_servicio (conversacion_id);

create table numero_whatsapp (
    id               uuid primary key,
    phone_number_id  text not null,
    display          text,
    tier             text,
    limite_diario    integer,
    activo           boolean not null default true,
    creado_en        timestamp with time zone not null,
    constraint uq_numero_phone_number_id unique (phone_number_id)
);


-- ---------------------------------------------------------------------
-- P1 · ShedLock (bloqueo del worker entre instancias)
-- ---------------------------------------------------------------------
create table shedlock (
    name       varchar(64) primary key,
    lock_until timestamp with time zone not null,
    locked_at  timestamp with time zone not null,
    locked_by  varchar(255) not null
);
