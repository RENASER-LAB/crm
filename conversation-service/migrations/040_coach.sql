-- Coach y A/B (spec 043, R24 y R25). Solo agrega: sin filas, el bot se comporta como antes. Nace apagado (CONVERSATION_COACH_MODO).
-- R24 · la calificación de cada ciclo cerrado de una conversación (FR-01 a FR-04, FR-07)
CREATE TABLE scorecard (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 hasta_secuencia bigint NOT NULL,                                -- el ciclo: última secuencia vista al calificar
 estado text NOT NULL CHECK (estado IN ('RECLAMADA','CALIFICADA','OMITIDA')),
 motivo text,                                                    -- por qué OMITIDA: apagado, tema_delicado, sin_respuesta…
 puntaje_total smallint CHECK (puntaje_total BETWEEN 0 AND 100),
 puntaje_por_criterio jsonb NOT NULL DEFAULT '{}'::jsonb,        -- {"intencion":8,"veracidad":null,…}  (null = no evaluado)
 evaluados smallint NOT NULL DEFAULT 0 CHECK (evaluados BETWEEN 0 AND 10),
 vetos jsonb NOT NULL DEFAULT '[]'::jsonb,
 momento_clave text CHECK (momento_clave IS NULL OR char_length(momento_clave) <= 300),
 mejoras jsonb NOT NULL DEFAULT '[]'::jsonb,                     -- de 0 a 3 frases
 version_rubrica text NOT NULL,
 proveedor text CHECK (proveedor IS NULL OR proveedor IN ('SUSCRIPCION','CLAVE_API','FALSO','REGLAS')),
 ganadora boolean NOT NULL DEFAULT false,                        -- >= 90 y sin veto: se PROPONE al informe (nunca entra sola)
 created_at timestamptz NOT NULL DEFAULT now(), calificada_en timestamptz,
 FOREIGN KEY (conversacion_id, cuenta_id, ambito) REFERENCES conversacion (id, cuenta_id, ambito),
 UNIQUE (conversacion_id, hasta_secuencia));
CREATE INDEX scorecard_cuenta_hora_idx ON scorecard (cuenta_id, calificada_en);
CREATE INDEX scorecard_estado_idx ON scorecard (estado, created_at);

-- R25 · cada envío de un paso A/B: qué variante salió, a quién y cuándo; se entrega al CRM con reintento (FR-12)
CREATE TABLE experimento_envio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 experimento text NOT NULL,                                      -- clave: sha256(campaña|flujo|paso|textos)[:16]
 variante smallint NOT NULL CHECK (variante IN (0, 1)),
 interlocutor text NOT NULL,                                     -- teléfono E.164 (no sale en el panel)
 envio_id uuid_v7,                                               -- el envío de la cola que lo llevó
 enviado_en timestamptz NOT NULL,
 campana_id uuid, flujo text, paso text,                         -- dónde nació el experimento (para el panel del CRM)
 textos jsonb NOT NULL DEFAULT '[]'::jsonb,                      -- las dos variantes, en orden
 entregado_en timestamptz,                                       -- cuando el CRM lo aceptó
 intentos smallint NOT NULL DEFAULT 0, reintentar_en timestamptz,
 rechazo text,                                                   -- el CRM lo rechazó de forma definitiva: no se reintenta
 UNIQUE (ambito, experimento, interlocutor));                    -- una persona, una variante por experimento
CREATE INDEX experimento_envio_pendiente_idx ON experimento_envio (enviado_en)
 WHERE entregado_en IS NULL AND rechazo IS NULL;
