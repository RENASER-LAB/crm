-- Grupos, clases y testimonios (spec 044, G2, G6 a G8). Solo agrega: sin filas, el bot se comporta como antes.
-- Nace apagado (CONVERSATION_PUBLICADOR_MODO, CONVERSATION_TESTIMONIOS_MODO).

-- D-05 · para qué fue cada envío: así el bot sabe a qué responde la persona (no se adivina por el texto)
ALTER TABLE envio ADD COLUMN proposito text
 CHECK (proposito IS NULL OR proposito IN ('LECCION','PEDIDO_RESUMEN','PEDIDO_PERMISO','PEDIDO_VIDEO','PUBLICACION_GRUPO'));
ALTER TABLE envio ADD COLUMN proposito_ref text CHECK (proposito_ref IS NULL OR char_length(proposito_ref) <= 64);
CREATE INDEX envio_proposito_idx ON envio (conversacion_id, created_at DESC) WHERE proposito IS NOT NULL;

-- G2 · cada nivel del publicador, una sola vez por (publicación, nivel). El texto de la publicación NO se guarda aquí.
CREATE TABLE aviso_publicacion_grupo (
 id uuid_v7 PRIMARY KEY, publicacion_id uuid NOT NULL,
 nivel smallint NOT NULL CHECK (nivel BETWEEN 1 AND 3),             -- 1 entrega, 2 recordatorio, 3 aviso al jefe
 estado text NOT NULL CHECK (estado IN ('PROGRAMADA','ENVIADA','OMITIDA','FALLIDA')),
 motivo text, destino text,                                         -- teléfono solo para no repetir destinatario
 envio_id uuid_v7, programada_para timestamptz NOT NULL, enviada_en timestamptz,
 UNIQUE (publicacion_id, nivel));
CREATE INDEX aviso_publicacion_pendiente_idx ON aviso_publicacion_grupo (programada_para) WHERE estado = 'PROGRAMADA';

-- G2 · el estado que el bot debe informar al CRM (entrega recuperable, como atribucion_campana)
CREATE TABLE estado_publicacion_envio (
 id uuid_v7 PRIMARY KEY, publicacion_id uuid NOT NULL,
 estado text NOT NULL CHECK (estado IN ('ENTREGADA','PUBLICADA','RECORDADA','AVISADA_JEFE','FALLIDA')),
 ocurrio_en timestamptz NOT NULL, entrega text NOT NULL DEFAULT 'PENDIENTE' CHECK (entrega IN ('PENDIENTE','ENVIADA','RECHAZADA')),
 intentos smallint NOT NULL DEFAULT 0, siguiente_en timestamptz NOT NULL DEFAULT now(),
 UNIQUE (publicacion_id, estado));

-- G6/G7 · el diálogo resumen → permiso → video de una persona. Un pedido abierto por (persona, referencia).
CREATE TABLE testimonio_pedido (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 campana_id uuid, referencia text NOT NULL CHECK (char_length(referencia) <= 64),   -- 'leccion:3', 'evento:<dia>'
 estado text NOT NULL DEFAULT 'RESUMEN_PEDIDO'
  CHECK (estado IN ('RESUMEN_PEDIDO','RESUMEN_RECIBIDO','PERMISO_PEDIDO','CON_PERMISO','VIDEO_PEDIDO','VIDEO_RECIBIDO','SIN_PERMISO','REVOCADO','VENCIDO')),
 permiso text CHECK (permiso IS NULL OR permiso IN ('CON_NOMBRE','ANONIMO','SIN_PERMISO')),
 permiso_evidencia jsonb,           -- {texto, hora, version_pregunta, via: 'boton'|'texto'}
 resumen text CHECK (resumen IS NULL OR char_length(resumen) <= 4000), resumen_via text CHECK (resumen_via IS NULL OR resumen_via IN ('TEXTO','AUDIO')),
 crm_id uuid,                        -- el id del testimonio en el CRM, cuando ya recibió el resumen
 abierto_en timestamptz NOT NULL DEFAULT now(), actualizado_en timestamptz NOT NULL DEFAULT now(),
 revision bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
 FOREIGN KEY (conversacion_id, cuenta_id, ambito) REFERENCES conversacion (id, cuenta_id, ambito),
 UNIQUE (conversacion_id, referencia));
CREATE INDEX testimonio_pedido_abierto_idx ON testimonio_pedido (conversacion_id) WHERE estado NOT IN ('SIN_PERMISO','REVOCADO','VENCIDO','VIDEO_RECIBIDO');

-- FR-21 · avisar al CRM que la persona escribió, para que entregue su lección pendiente; una vez por mensaje
CREATE TABLE leccion_aviso (
 mensaje_id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, interlocutor text NOT NULL,
 entrega text NOT NULL DEFAULT 'PENDIENTE' CHECK (entrega IN ('PENDIENTE','ENVIADA','RECHAZADA')),
 intentos smallint NOT NULL DEFAULT 0, siguiente_en timestamptz NOT NULL DEFAULT now(),
 creada_en timestamptz NOT NULL DEFAULT now());
CREATE INDEX leccion_aviso_pendiente_idx ON leccion_aviso (siguiente_en) WHERE entrega = 'PENDIENTE';

-- G7/G8 · bandeja de salida al CRM del testimonio (permiso, resumen y video ya subido); se reintenta hasta 2xx
CREATE TABLE testimonio_entrega (
 id uuid_v7 PRIMARY KEY, pedido_id uuid_v7 NOT NULL REFERENCES testimonio_pedido (id),
 tipo text NOT NULL CHECK (tipo IN ('RESUMEN','PERMISO','VIDEO','REVOCACION')), carga jsonb NOT NULL,
 entrega text NOT NULL DEFAULT 'PENDIENTE' CHECK (entrega IN ('PENDIENTE','ENVIADA','RECHAZADA')),
 intentos smallint NOT NULL DEFAULT 0, siguiente_en timestamptz NOT NULL DEFAULT now(),
 creada_en timestamptz NOT NULL DEFAULT now(),
 UNIQUE (pedido_id, tipo));
