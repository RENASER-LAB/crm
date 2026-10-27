-- Postulantes: vacantes, etapas, resultados y eventos por WhatsApp (spec 014). Solo aditiva y sin
-- backfill: las conversaciones existentes quedan con flujo_normal_desde NULL (modo postulación, como
-- hasta ahora) y sin contexto. Con CONVERSATION_EX_MODE=disabled las tablas nuevas quedan vacías.

-- Modo flujo normal: el instante en que la conversación de un postulante pasó a eventos/menú. NULL es
-- el modo postulación. Se pone y se quita en la transacción del turno (Cola.completar).
ALTER TABLE conversacion ADD COLUMN flujo_normal_desde timestamptz NULL;

-- La selección de postulación, la pregunta pendiente, la continuación «Ver más» y la fuente (revisión y
-- fecha) del contexto de EX usado. Nunca la ficha ni datos de la persona: solo referencias opacas.
ALTER TABLE conversacion ADD COLUMN contexto_postulante jsonb NULL
 CHECK(contexto_postulante IS NULL OR jsonb_typeof(contexto_postulante)='object');

-- Lo que EX comunicó por eventos v2 de cada postulación: el resultado consultable (C-5, 30 días), el
-- cierre de la convocatoria (que no termina la postulación) y una cancelación por BAJA, dejar de
-- recibir, cambio de celular o borrado, que prevalece aunque llegue antes que el evento.
CREATE TABLE postulacion_ex (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 telefono text CHECK(telefono IS NULL OR telefono ~ '^\+[1-9][0-9]{7,14}$'),
 postulacion_ref text NOT NULL CHECK(length(postulacion_ref) BETWEEN 1 AND 64),
 vacante text CHECK(vacante IS NULL OR length(vacante) BETWEEN 1 AND 60),
 resultado_tipo text CHECK(resultado_tipo IN ('CONTRATADO','NO_CONTINUA','CERRADA')),
 resultado_fecha timestamptz, resultado_revision bigint CHECK(resultado_revision>0),
 resultado_explicacion text CHECK(resultado_explicacion IS NULL OR length(resultado_explicacion) BETWEEN 1 AND 300),
 resultado_correccion boolean NOT NULL DEFAULT false, consultable_hasta timestamptz,
 convocatoria_cerrada_en timestamptz, convocatoria_revision bigint CHECK(convocatoria_revision>0),
 cancelado_en timestamptz,
 cancelado_motivo text CHECK(cancelado_motivo IN ('BAJA','DEJAR_DE_RECIBIR','CAMBIO_CELULAR','BORRADO_DATOS')),
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 CHECK((resultado_tipo IS NULL)=(resultado_fecha IS NULL) AND (resultado_tipo IS NULL)=(resultado_revision IS NULL)
  AND (resultado_tipo IS NULL)=(consultable_hasta IS NULL)),
 CHECK((convocatoria_revision IS NULL)=(convocatoria_cerrada_en IS NULL)),
 CHECK((cancelado_en IS NULL)=(cancelado_motivo IS NULL)),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito),
 UNIQUE(ambito,postulacion_ref)
);
CREATE INDEX postulacion_ex_telefono_idx ON postulacion_ex(ambito,telefono);
CREATE TRIGGER revision_creciente BEFORE UPDATE ON postulacion_ex
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();

-- Cada evento final de EX (`POST /v1/ex/resultados`). evento_id es la clave de idempotencia y huella la
-- del contenido. ENCOLADO lleva su envío (y la autorización limitada a ese aviso, C-6); OMITIDO, su
-- motivo. Encolar no es entregar: la entrega es la del envío.
CREATE TABLE evento_resultado_ex (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 evento_id uuid_v7 NOT NULL UNIQUE, huella text NOT NULL CHECK(huella ~ '^[a-f0-9]{64}$'),
 tipo text NOT NULL CHECK(tipo IN ('RESULTADO','CONVOCATORIA_CERRADA')),
 telefono text CHECK(telefono IS NULL OR telefono ~ '^\+[1-9][0-9]{7,14}$'),
 postulacion_ref text NOT NULL CHECK(length(postulacion_ref) BETWEEN 1 AND 64),
 revision_ex bigint NOT NULL CHECK(revision_ex>0), ocurrido_en timestamptz NOT NULL,
 estado text NOT NULL CHECK(estado IN ('ENCOLADO','OMITIDO')), motivo text,
 conversacion_id uuid_v7, envio_id uuid_v7 REFERENCES envio(id), autorizacion_id uuid_v7,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 CHECK(estado='OMITIDO' OR (envio_id IS NOT NULL AND motivo IS NULL)),
 CHECK(estado='ENCOLADO' OR motivo IS NOT NULL),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito)
);
CREATE INDEX evento_resultado_ex_postulacion_idx ON evento_resultado_ex(ambito,postulacion_ref,created_at);
CREATE INDEX evento_resultado_ex_telefono_idx ON evento_resultado_ex(ambito,telefono);
CREATE INDEX evento_resultado_ex_conversacion_idx ON evento_resultado_ex(conversacion_id);
CREATE INDEX evento_resultado_ex_envio_idx ON evento_resultado_ex(envio_id);
CREATE TRIGGER revision_creciente BEFORE UPDATE ON evento_resultado_ex
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
