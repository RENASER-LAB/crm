CREATE DOMAIN uuid_v7 AS uuid CHECK (substring(VALUE::text, 15, 1) = '7');
CREATE TABLE cuenta_canal (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, proveedor text NOT NULL DEFAULT 'whatsapp',
 cuenta_externa text NOT NULL, fase text NOT NULL DEFAULT 'SOMBRA'
 CHECK (fase IN ('LEGADO','SOMBRA','PREPARADO','NUEVO','RETORNO')),
 bot_pausado boolean NOT NULL DEFAULT false, revision bigint NOT NULL DEFAULT 1 CHECK(revision>=0),
 created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(ambito,proveedor,cuenta_externa), UNIQUE(id,ambito)
);
CREATE TABLE identidad_canal (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 interlocutor text NOT NULL, crm_contact_id uuid, evidencia jsonb,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>=0), created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito),
 UNIQUE(ambito,cuenta_id,interlocutor), UNIQUE(id,cuenta_id,ambito)
);
CREATE TABLE operador (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, login text NOT NULL UNIQUE, password_hash text NOT NULL,
 scopes text[] NOT NULL, cuentas uuid[] NOT NULL, activo boolean NOT NULL DEFAULT true,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>=0), created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(id,ambito)
);
CREATE TABLE conversacion (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, identidad_id uuid_v7 NOT NULL,
 atencion text NOT NULL DEFAULT 'AUTOMATICA' CHECK(atencion IN ('AUTOMATICA','PENDIENTE_HUMANO','TOMADA','CERRADA')),
 operador_id uuid_v7, revision bigint NOT NULL DEFAULT 0 CHECK(revision>=0), secuencia bigint NOT NULL DEFAULT 0,
 ultima_entrada timestamptz, ultima_entrada_secuencia bigint NOT NULL DEFAULT 0,
 procesada_hasta bigint NOT NULL DEFAULT 0, lease_until timestamptz, worker_token uuid,
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(identidad_id,cuenta_id,ambito) REFERENCES identidad_canal(id,cuenta_id,ambito),
 FOREIGN KEY(operador_id,ambito) REFERENCES operador(id,ambito),
 UNIQUE(ambito,cuenta_id,identidad_id), UNIQUE(id,cuenta_id,ambito), UNIQUE(id,ambito)
);
CREATE TABLE mensaje (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 secuencia bigint NOT NULL CHECK(secuencia>0), direccion text NOT NULL CHECK(direccion IN ('ENTRANTE','SALIENTE')),
 provider_message_id text, tipo text NOT NULL, texto text NOT NULL DEFAULT '', contenido jsonb NOT NULL,
 payload_hash text NOT NULL, occurred_at timestamptz NOT NULL, revision bigint NOT NULL DEFAULT 1,
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(conversacion_id,cuenta_id,ambito) REFERENCES conversacion(id,cuenta_id,ambito),
 UNIQUE(conversacion_id,secuencia), UNIQUE(id,ambito)
);
CREATE UNIQUE INDEX mensaje_entrada_uk ON mensaje(cuenta_id,provider_message_id)
 WHERE direccion='ENTRANTE';
CREATE TABLE inbox (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, provider_message_id text NOT NULL,
 payload_hash text NOT NULL, mensaje_id uuid_v7 NOT NULL, revision bigint NOT NULL DEFAULT 1,
 created_at timestamptz NOT NULL DEFAULT now(), FOREIGN KEY(mensaje_id,ambito) REFERENCES mensaje(id,ambito),
 UNIQUE(cuenta_id,provider_message_id)
);
CREATE TABLE observacion (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, conversacion_id uuid_v7 NOT NULL, mensaje_id uuid_v7 NOT NULL,
 sujeto text NOT NULL CHECK(sujeto='interlocutor'), campo text NOT NULL,
 valor text NOT NULL, evidencia text NOT NULL CHECK(length(evidencia)>0), confianza numeric NOT NULL
 CHECK(confianza>=0 AND confianza<=1), version_base_crm bigint,
 revision bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(mensaje_id,ambito) REFERENCES mensaje(id,ambito),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito), UNIQUE(mensaje_id,campo)
);
CREATE TABLE publicacion (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, fuente text NOT NULL, entidad_externa text NOT NULL,
 revision bigint NOT NULL CHECK(revision>0), contenido jsonb NOT NULL, published_at timestamptz NOT NULL,
 valid_until timestamptz, retirada boolean NOT NULL DEFAULT false, approved_by text NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(ambito,fuente,entidad_externa,revision)
);
CREATE TABLE solicitud_negocio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, operation_id uuid_v7 NOT NULL,
 conversacion_id uuid_v7 NOT NULL, tipo text NOT NULL, datos jsonb NOT NULL, autorizacion jsonb NOT NULL,
 estado text NOT NULL DEFAULT 'PENDIENTE'
 CHECK(estado IN ('PENDIENTE','APLICADA','RECHAZADA','CONFLICTO','EXPIRADA')),
 expires_at timestamptz NOT NULL, payload_hash text NOT NULL, resultado jsonb,
 revision bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito), UNIQUE(ambito,operation_id)
);
CREATE TABLE trabajo_integracion (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, event_id uuid_v7 NOT NULL, origen text NOT NULL,
 entidad_id uuid_v7 NOT NULL, secuencia bigint NOT NULL, tipo text NOT NULL, payload jsonb NOT NULL,
 payload_hash text NOT NULL, estado text NOT NULL DEFAULT 'PENDIENTE'
 CHECK(estado IN ('PENDIENTE','PROCESANDO','APLICADO','RECHAZADO','CONFLICTO','INTERVENCION')),
 intentos integer NOT NULL DEFAULT 0, next_at timestamptz NOT NULL DEFAULT now(),
 lease_until timestamptz, worker_token uuid, resultado jsonb, revision bigint NOT NULL DEFAULT 1,
 created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(ambito,event_id)
);
CREATE TABLE envio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 conversacion_id uuid_v7 NOT NULL, mensaje_id uuid_v7 NOT NULL, idempotency_key text NOT NULL,
 payload_hash text NOT NULL, origen text NOT NULL, contenido jsonb NOT NULL, autorizacion jsonb NOT NULL,
 expected_revision bigint NOT NULL, valid_until timestamptz NOT NULL, derivacion boolean NOT NULL DEFAULT false,
 estado text NOT NULL DEFAULT 'PENDIENTE' CHECK(estado IN ('PENDIENTE','DESPACHANDO','ACEPTADO','RECHAZADO','INCIERTO')),
 delivery text, motivo text, provider_id text, worker_token uuid, lease_until timestamptz,
 revision bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(conversacion_id,cuenta_id,ambito) REFERENCES conversacion(id,cuenta_id,ambito),
 FOREIGN KEY(mensaje_id,ambito) REFERENCES mensaje(id,ambito), UNIQUE(ambito,idempotency_key), UNIQUE(cuenta_id,provider_id)
);
CREATE TABLE acuse (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, provider_id text NOT NULL,
 estado text NOT NULL CHECK(estado IN ('sent','delivered','read','failed')),
 occurred_at timestamptz NOT NULL, payload jsonb NOT NULL, revision bigint NOT NULL DEFAULT 1,
 created_at timestamptz NOT NULL DEFAULT now(), FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito),
 UNIQUE(cuenta_id,provider_id,estado,occurred_at)
);
CREATE TABLE supresion (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, interlocutor text NOT NULL, motivo text NOT NULL,
 procedencia text NOT NULL, revision bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(ambito,interlocutor)
);
CREATE TABLE tarea_seguimiento (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, conversacion_id uuid_v7 NOT NULL, contacto_crm uuid,
 source_operation_id uuid_v7 NOT NULL, responsable uuid_v7, vencimiento timestamptz NOT NULL,
 estado text NOT NULL CHECK(estado IN ('PENDIENTE','ASIGNADA','RESUELTA','CANCELADA')),
 evidencia jsonb NOT NULL, revision bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito),
 FOREIGN KEY(responsable,ambito) REFERENCES operador(id,ambito), UNIQUE(ambito,source_operation_id)
);
CREATE TABLE sesion (
 token_hash text PRIMARY KEY, ambito text NOT NULL, operador_id uuid_v7 NOT NULL,
 csrf_hash text NOT NULL, expires_at timestamptz NOT NULL, revocada boolean NOT NULL DEFAULT false,
 created_at timestamptz NOT NULL DEFAULT now(), FOREIGN KEY(operador_id,ambito) REFERENCES operador(id,ambito)
);
CREATE TABLE credencial_servicio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, token_hash text NOT NULL UNIQUE, scopes text[] NOT NULL,
 cuentas uuid[] NOT NULL, expires_at timestamptz NOT NULL, revocada boolean NOT NULL DEFAULT false,
 revision bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE intento_login (
 clave text PRIMARY KEY, contador integer NOT NULL, reset_at timestamptz NOT NULL
);
CREATE TABLE ejecucion_ia (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, conversacion_id uuid_v7 NOT NULL, turno bigint NOT NULL,
 modelo text NOT NULL, config_version text NOT NULL, fuentes jsonb NOT NULL,
 tokens bigint, costo numeric, motivo text, revision bigint NOT NULL DEFAULT 1,
 created_at timestamptz NOT NULL DEFAULT now(), FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito)
);
CREATE TABLE medio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, mensaje_id uuid_v7 NOT NULL, media_id text NOT NULL,
 tipo text NOT NULL, bytes bigint NOT NULL CHECK(bytes>=0), duracion numeric,
 clave_privada text NOT NULL, expires_at timestamptz NOT NULL, transcripcion text,
 revision bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(mensaje_id,ambito) REFERENCES mensaje(id,ambito)
);
CREATE TABLE tombstone (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, sujeto text NOT NULL,
 revision bigint NOT NULL CHECK(revision>0), sistemas_pendientes jsonb NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(ambito,sujeto)
);
CREATE TABLE auditoria (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, actor text NOT NULL, accion text NOT NULL,
 entidad text NOT NULL, datos jsonb NOT NULL, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE FUNCTION impedir_edicion_auditoria() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'La auditoría es de solo inserción'; END;
$$;
CREATE TRIGGER auditoria_solo_insercion BEFORE UPDATE OR DELETE ON auditoria
 FOR EACH ROW EXECUTE FUNCTION impedir_edicion_auditoria();
CREATE INDEX conversacion_turnos_idx ON conversacion(lease_until,ultima_entrada_secuencia)
 WHERE atencion='AUTOMATICA';
CREATE INDEX envio_pendiente_idx ON envio(created_at) WHERE estado='PENDIENTE';
CREATE INDEX integracion_pendiente_idx ON trabajo_integracion(next_at) WHERE estado='PENDIENTE';
CREATE INDEX mensaje_historial_idx ON mensaje(conversacion_id,secuencia DESC);
