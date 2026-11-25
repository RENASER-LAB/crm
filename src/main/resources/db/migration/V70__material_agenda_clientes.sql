-- Spec 040 (C6, C7, C8): biblioteca de material por marca, agendas de citas uno a uno y clientes por marca.
-- Solo se agregan tablas y una columna nula en marca: ningún dato ni restricción existente cambia. Corre igual en H2 y Postgres
-- (sin índices parciales ni NULLS NOT DISTINCT): uq_cita_horario admite varios NULL y por eso la cita que deja de estar
-- AGENDADA suelta su horario_clave.
-- C6
CREATE TABLE material (
  id uuid PRIMARY KEY,
  marca_id uuid NOT NULL REFERENCES marca (id),
  tipo text NOT NULL CHECK (tipo IN ('IMAGEN','VIDEO','AUDIO','PDF','ENLACE')),
  nombre text NOT NULL CHECK (char_length(nombre) BETWEEN 1 AND 120),
  descripcion text CHECK (descripcion IS NULL OR char_length(descripcion) <= 300),
  palabras text ARRAY NOT NULL CHECK (cardinality(palabras) <= 20),
  archivo_clave text, archivo_nombre text, archivo_mime text, archivo_bytes bigint, enlace_url text,
  activo boolean NOT NULL DEFAULT true,
  creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL,
  CONSTRAINT ck_material_forma CHECK (
    (tipo = 'ENLACE' AND enlace_url IS NOT NULL AND archivo_clave IS NULL)
    OR (tipo <> 'ENLACE' AND archivo_clave IS NOT NULL AND enlace_url IS NULL))
);
CREATE INDEX material_marca_idx ON material (marca_id, activo);
CREATE TABLE biblioteca_ajuste (            -- una fila por marca; sin fila = los techos de WhatsApp
  marca_id uuid PRIMARY KEY REFERENCES marca (id),
  max_imagen_mb integer NOT NULL CHECK (max_imagen_mb BETWEEN 1 AND 5),
  max_audio_mb  integer NOT NULL CHECK (max_audio_mb  BETWEEN 1 AND 16),
  max_video_mb  integer NOT NULL CHECK (max_video_mb  BETWEEN 1 AND 16),
  max_pdf_mb    integer NOT NULL CHECK (max_pdf_mb    BETWEEN 1 AND 100),
  texto_envio text CHECK (texto_envio IS NULL OR char_length(texto_envio) <= 200),   -- la línea antes de enviar (FR-09)
  actualizada_en timestamp with time zone NOT NULL);
-- C8
ALTER TABLE marca ADD COLUMN mensaje_cliente text CHECK (mensaje_cliente IS NULL OR char_length(mensaje_cliente) <= 600);
CREATE TABLE cliente_marca (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  telefono_normalizado text NOT NULL,
  programa text NOT NULL CHECK (char_length(programa) BETWEEN 1 AND 120),
  comprado_en date, nota text CHECK (nota IS NULL OR char_length(nota) <= 200),
  origen text NOT NULL CHECK (origen IN ('MANUAL','IMPORTACION','PAGO')),
  campana_id uuid,                           -- sin FK: la campaña cuyo pago lo marcó (origen PAGO)
  creado_por text NOT NULL,
  creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_cliente_marca UNIQUE (marca_id, telefono_normalizado, programa));
CREATE INDEX cliente_marca_telefono_idx ON cliente_marca (telefono_normalizado);
CREATE TABLE cliente_sync (                 -- bandeja de salida al bot; se reintenta hasta que el bot responde 2xx
  id uuid PRIMARY KEY, marca_id uuid NOT NULL, telefono_normalizado text NOT NULL, programa text NOT NULL,
  accion text NOT NULL CHECK (accion IN ('ALTA','BAJA')), comprado_en date,
  creada_en timestamp with time zone NOT NULL, intentos integer NOT NULL DEFAULT 0, enviada_en timestamp with time zone);
-- C7
CREATE TABLE agenda (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id), evento_id uuid,      -- sin FK: tabla de otro módulo
  nombre text NOT NULL CHECK (char_length(nombre) BETWEEN 1 AND 80),
  responsable text NOT NULL CHECK (char_length(responsable) BETWEEN 1 AND 80),
  duracion_min integer NOT NULL CHECK (duracion_min BETWEEN 5 AND 480),
  enlace_videollamada text CHECK (enlace_videollamada IS NULL OR char_length(enlace_videollamada) <= 500),
  cuenta_id uuid,                            -- número del bot (debe estar en cuenta_marca de la misma marca)
  zona text NOT NULL, anticipacion_horas integer NOT NULL CHECK (anticipacion_horas BETWEEN 0 AND 720),
  dias_adelante integer NOT NULL CHECK (dias_adelante BETWEEN 1 AND 90),
  aviso_largo_min integer NOT NULL, aviso_corto_min integer NOT NULL,                      -- 1440 y 60 por defecto de la aplicación
  texto_preparacion text CHECK (texto_preparacion IS NULL OR char_length(texto_preparacion) <= 1000),
  preparacion_min_antes integer,             -- NULL = justo después de confirmar
  frases text ARRAY NOT NULL CHECK (cardinality(frases) <= 20),
  plantillas text NOT NULL, textos text NOT NULL,   -- JSON con las cinco claves de FR-29 (lo valida Java)
  cobro_modo text NOT NULL DEFAULT 'SIN_COBRO' CHECK (cobro_modo IN ('SIN_COBRO','PAGAR_ANTES_DE_ELEGIR','RESERVAR_Y_PAGAR')),
  precio numeric(12, 2) CHECK (precio IS NULL OR precio > 0),   -- en soles; obligatorio si hay cobro (lo valida Java)
  cobro_campana_id uuid,                     -- la campaña de pago cuyo precio y medios se reutilizan; sin FK (otro módulo)
  google_calendario_id text,                 -- nulo = sin Google Calendar; el token del responsable va cifrado aparte
  google_refresco_cifrado text,
  google_conectado_en timestamp with time zone,
  activa boolean NOT NULL DEFAULT false, archivada_en timestamp with time zone,
  creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL);
CREATE TABLE agenda_tramo (id uuid PRIMARY KEY, agenda_id uuid NOT NULL REFERENCES agenda (id),
  dia_semana smallint NOT NULL CHECK (dia_semana BETWEEN 1 AND 7), desde time NOT NULL, hasta time NOT NULL,
  CONSTRAINT ck_tramo_orden CHECK (hasta > desde));
CREATE TABLE agenda_bloqueo (id uuid PRIMARY KEY, agenda_id uuid NOT NULL REFERENCES agenda (id),
  desde timestamp with time zone NOT NULL, hasta timestamp with time zone NOT NULL, motivo text,
  CONSTRAINT ck_bloqueo_orden CHECK (hasta > desde));
CREATE TABLE cita (
  id uuid PRIMARY KEY, agenda_id uuid NOT NULL REFERENCES agenda (id),
  telefono_normalizado text NOT NULL, nombre text,
  inicio timestamp with time zone NOT NULL, fin timestamp with time zone NOT NULL,
  estado text NOT NULL CHECK (estado IN ('AGENDADA','ASISTIO','NO_ASISTIO','CANCELADA','REAGENDADA')),
  origen text NOT NULL CHECK (origen IN ('BOT','PANEL')),
  reagendada_de uuid REFERENCES cita (id),
  clave_idempotencia text,                   -- Idempotency-Key de quien agendó; repetirla devuelve la misma cita
  google_evento_id text,
  horario_clave text,                        -- «<agenda>|<inicio epoch>» solo mientras está AGENDADA; NULL no choca
  creada_por text, creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_cita_horario UNIQUE (horario_clave),
  CONSTRAINT uq_cita_clave UNIQUE (clave_idempotencia));      -- dos pedidos a la vez: uno gana (FR-18)
CREATE INDEX cita_agenda_inicio_idx ON cita (agenda_id, inicio);
CREATE INDEX cita_persona_idx ON cita (telefono_normalizado);
CREATE TABLE cita_aviso (
  id uuid PRIMARY KEY, cita_id uuid NOT NULL REFERENCES cita (id),
  tipo text NOT NULL CHECK (tipo IN ('CONFIRMACION','PREPARACION','RECORDATORIO_LARGO','RECORDATORIO_CORTO','REAGENDAR')),
  enviar_en timestamp with time zone NOT NULL,
  estado text NOT NULL CHECK (estado IN ('PENDIENTE','ENVIADO','OMITIDO','CANCELADO')),
  motivo text, intentos integer NOT NULL DEFAULT 0, enviado_en timestamp with time zone,
  CONSTRAINT uq_cita_aviso UNIQUE (cita_id, tipo));
CREATE INDEX cita_aviso_pendiente_idx ON cita_aviso (estado, enviar_en);

-- «Al confirmarse el pago, marcar como cliente de la marca» (C8): nulo = el valor por defecto (activo en campañas de pago, apagado en
-- las gratuitas); solo actúa en pagos nuevos, nunca de forma retroactiva.
ALTER TABLE campana ADD COLUMN marcar_cliente_al_pagar boolean;
