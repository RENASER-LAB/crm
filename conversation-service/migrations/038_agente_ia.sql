-- Agente con IA (spec 041, R10 a R18). Solo aditiva: nada de lo que existe cambia; el agente nace apagado en cada número.
--
--   cuenta_canal.agente_ia            interruptor por número (apagado por defecto).
--   cuenta_canal.agente_espera_s      segundos sin mensajes nuevos antes de responder (3 a 15; 8 por defecto).
--   cuenta_canal.agente_tope_dia      respuestas del agente por conversación y por día (1 a 100; 20 por defecto).
--   cuenta_canal.agente_instrucciones complemento por número (hasta 3000 caracteres).
--   envio.no_antes_de                 hora de salida: las burbujas salen de a una, con su pausa. NULL = ahora, como hasta hoy.
ALTER TABLE cuenta_canal ADD COLUMN agente_ia boolean NOT NULL DEFAULT false;
ALTER TABLE cuenta_canal ADD COLUMN agente_espera_s integer NOT NULL DEFAULT 8
 CHECK (agente_espera_s BETWEEN 3 AND 15);
ALTER TABLE cuenta_canal ADD COLUMN agente_tope_dia integer NOT NULL DEFAULT 20
 CHECK (agente_tope_dia BETWEEN 1 AND 100);
ALTER TABLE cuenta_canal ADD COLUMN agente_instrucciones text
 CHECK (agente_instrucciones IS NULL OR char_length(agente_instrucciones) <= 3000);

ALTER TABLE envio ADD COLUMN no_antes_de timestamptz;
CREATE INDEX envio_pendiente_hora_idx ON envio (estado, no_antes_de) WHERE estado = 'PENDIENTE';

-- Lo que el agente hizo (una fila por acción propuesta: ejecutada, rechazada o pendiente de confirmación).
CREATE TABLE agente_accion (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 turno bigint NOT NULL,
 orden smallint NOT NULL CHECK (orden BETWEEN 1 AND 10),
 herramienta text NOT NULL CHECK (herramienta IN ('inscribir','ofrecer_vip','enviar_datos_pago','registrar_captura',
   'enviar_grupo','calificar','cambiar_etapa','pasar_a_humano','agendar_cita','detener_mensajes','desconocida')),
 parametros jsonb NOT NULL DEFAULT '{}'::jsonb,
 estado text NOT NULL CHECK (estado IN ('EJECUTADA','RECHAZADA','PENDIENTE')),
 motivo text, resultado jsonb,
 config_version text,
 idempotency_key text NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY (conversacion_id, cuenta_id, ambito) REFERENCES conversacion (id, cuenta_id, ambito),
 UNIQUE (ambito, idempotency_key));
CREATE INDEX agente_accion_conversacion_idx ON agente_accion (conversacion_id, created_at);

-- Una oferta de VIP por persona y evento: se reserva con una fila.
CREATE TABLE agente_vip_ofrecido (
 ambito text NOT NULL, interlocutor text NOT NULL, evento_ref text NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (ambito, interlocutor, evento_ref));

-- Medición de cada turno del agente: p50/p95, respaldo y saturación salen de aquí.
CREATE TABLE agente_medicion (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 turno bigint NOT NULL,
 resultado text NOT NULL CHECK (resultado IN ('MODELO','RESPALDO','DESCARTADO')),
 proveedor text CHECK (proveedor IS NULL OR proveedor IN ('SUSCRIPCION','CLAVE_API','FALSO')),
 motivo text,
 ms_espera_cola integer, ms_modelo integer, ms_total integer,
 tokens_entrada integer, tokens_salida integer, burbujas smallint, acciones smallint,
 created_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX agente_medicion_hora_idx ON agente_medicion (cuenta_id, created_at);
