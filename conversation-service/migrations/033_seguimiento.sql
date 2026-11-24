-- Seguimiento a quien no responde (spec 036, R5–R9). Solo aditiva.
--
-- Cada fila es un paso del seguimiento de un recorrido, colgado del último mensaje SALIENTE (la ancla) que lo
-- disparó. La clave única (recorrido, ancla, paso) es lo que impide enviar dos veces el mismo paso (R9): un
-- reinicio o dos workers a la vez solo pueden insertar o tomar cada paso una vez.
--   PENDIENTE  espera su hora (`programado_en`); un rechazo del calendario la mueve a `retry_after`.
--   ENVIADO    se marcó y se encoló su envío (`envio_id`) en la misma transacción, antes de pedirlo al canal.
--   CANCELADO  la persona respondió, pagó, se inscribió, pidió la baja o hubo una ancla nueva (`motivo`).
--   OMITIDO    no se podía enviar sin romper una regla: texto fuera de las 24 h, sin plantilla, sin dato…
CREATE TABLE seguimiento_envio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL,
 recorrido_id uuid_v7 NOT NULL REFERENCES recorrido(id) ON DELETE CASCADE,
 -- Sin FK: la retención borra mensajes antes que el recorrido.
 ancla_mensaje_id uuid_v7 NOT NULL,
 paso smallint NOT NULL CHECK(paso BETWEEN 0 AND 4),
 programado_en timestamptz NOT NULL,
 estado text NOT NULL DEFAULT 'PENDIENTE' CHECK(estado IN ('PENDIENTE','ENVIADO','CANCELADO','OMITIDO')),
 motivo text,
 envio_id uuid_v7 REFERENCES envio(id),
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0),
 created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(recorrido_id, ancla_mensaje_id, paso),
 CHECK(estado<>'ENVIADO' OR envio_id IS NOT NULL)
);
CREATE INDEX seguimiento_envio_vencimiento_idx ON seguimiento_envio(estado, programado_en);
CREATE TRIGGER seguimiento_envio_revision BEFORE UPDATE ON seguimiento_envio
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
