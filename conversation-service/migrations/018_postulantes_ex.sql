-- Postulantes de EX por WhatsApp (spec 007). Aditiva y sin Flyway: con CONVERSATION_EX_MODE=disabled
-- las tablas quedan vacías y ninguna conversación se marca.
--
-- Teléfonos en E.164 con «+», como los manda EX; para compararlos con interlocutor (el wa_id de Meta,
-- sin «+») se les quita el «+». postulacion_ref es una referencia opaca de EX.

-- Finalidad POSTULACION: autorización por número y postulación, y plantillas de los avisos de EX.
ALTER TABLE autorizacion_envio DROP CONSTRAINT autorizacion_envio_finalidad_check;
ALTER TABLE autorizacion_envio ADD CONSTRAINT autorizacion_envio_finalidad_check
 CHECK(finalidad IN ('SERVICIO','TRAMITE','CAMPANA','POSTULACION'));
ALTER TABLE plantilla_autorizada DROP CONSTRAINT plantilla_autorizada_finalidad_check;
ALTER TABLE plantilla_autorizada ADD CONSTRAINT plantilla_autorizada_finalidad_check
 CHECK(finalidad IN ('SERVICIO','TRAMITE','CAMPANA','POSTULACION'));

-- Desde que se vincula, la conversación es de un postulante: fuera de la bandeja por defecto (salvo
-- que espere a una persona) y fuera de las métricas. La marca no se quita sola.
ALTER TABLE conversacion ADD COLUMN postulante boolean NOT NULL DEFAULT false;

-- Número anunciado por EX: va a escribir para esa postulación antes de caduca_en (24 h).
CREATE TABLE espera_postulante (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 telefono text NOT NULL CHECK(telefono ~ '^\+[1-9][0-9]{7,14}$'),
 postulacion_ref text NOT NULL CHECK(length(postulacion_ref) BETWEEN 1 AND 64),
 caduca_en timestamptz NOT NULL,
 consentimiento_tipo text NOT NULL CHECK(consentimiento_tipo='WHATSAPP'),
 consentimiento_version text NOT NULL CHECK(length(consentimiento_version) BETWEEN 1 AND 32),
 consentimiento_texto text NOT NULL CHECK(length(consentimiento_texto) BETWEEN 1 AND 4000),
 consentimiento_aceptado_en timestamptz NOT NULL,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito),
 UNIQUE(ambito,telefono,postulacion_ref)
);
CREATE INDEX espera_postulante_telefono_idx ON espera_postulante(telefono);
CREATE INDEX espera_postulante_caducidad_idx ON espera_postulante(caduca_en);
CREATE TRIGGER revision_creciente BEFORE UPDATE ON espera_postulante
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();

-- Vínculo de un número con una postulación. Se consulta en cada turno por teléfono. Un borrado de
-- datos en EX deja el vínculo cerrado sin teléfono.
CREATE TABLE vinculo_postulante (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 conversacion_id uuid_v7 NOT NULL, autorizacion_id uuid_v7 NOT NULL,
 telefono text CHECK(telefono IS NULL OR telefono ~ '^\+[1-9][0-9]{7,14}$'),
 postulacion_ref text NOT NULL CHECK(length(postulacion_ref) BETWEEN 1 AND 64),
 estado text NOT NULL DEFAULT 'ACTIVO' CHECK(estado IN ('ACTIVO','CERRADO')),
 wamid text NOT NULL CHECK(length(wamid) BETWEEN 1 AND 256),
 vinculado_at timestamptz NOT NULL DEFAULT now(), cerrado_at timestamptz,
 motivo_cierre text CHECK(motivo_cierre IN
  ('DEJAR_DE_RECIBIR','CAMBIO_CELULAR','PROCESO_TERMINADO','BORRADO_DATOS','BAJA')),
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 CHECK((estado='ACTIVO')=(cerrado_at IS NULL AND motivo_cierre IS NULL)),
 CHECK(estado='CERRADO' OR telefono IS NOT NULL),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito),
 FOREIGN KEY(conversacion_id,cuenta_id,ambito) REFERENCES conversacion(id,cuenta_id,ambito),
 FOREIGN KEY(autorizacion_id,ambito) REFERENCES autorizacion_envio(id,ambito)
);
CREATE UNIQUE INDEX vinculo_postulante_activo_uk ON vinculo_postulante(ambito,telefono,postulacion_ref)
 WHERE estado='ACTIVO';
CREATE INDEX vinculo_postulante_telefono_idx ON vinculo_postulante(telefono);
CREATE INDEX vinculo_postulante_conversacion_idx ON vinculo_postulante(conversacion_id);
CREATE TRIGGER revision_creciente BEFORE UPDATE ON vinculo_postulante
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();

-- Aviso «te toca» de EX. aviso_id (el avisoId de EX) es la clave de idempotencia y huella la del
-- contenido recibido. ENCOLADO lleva su envío; OMITIDO, su motivo.
CREATE TABLE aviso_ex (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 aviso_id uuid_v7 NOT NULL, huella text NOT NULL CHECK(huella ~ '^[a-f0-9]{64}$'),
 telefono text CHECK(telefono IS NULL OR telefono ~ '^\+[1-9][0-9]{7,14}$'),
 postulacion_ref text NOT NULL CHECK(length(postulacion_ref) BETWEEN 1 AND 64),
 tipo text NOT NULL CHECK(tipo IN ('PRUEBA_DISPONIBLE','POSTULACION_AVANZA')),
 parametros jsonb NOT NULL CHECK(jsonb_typeof(parametros)='object'),
 estado text NOT NULL CHECK(estado IN ('ENCOLADO','OMITIDO')), motivo text,
 conversacion_id uuid_v7, envio_id uuid_v7 REFERENCES envio(id),
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 CHECK((estado='ENCOLADO')=(envio_id IS NOT NULL)),
 CHECK(estado='ENCOLADO' OR motivo IS NOT NULL),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito),
 UNIQUE(aviso_id)
);
CREATE INDEX aviso_ex_postulacion_idx ON aviso_ex(ambito,postulacion_ref,created_at);
CREATE INDEX aviso_ex_conversacion_idx ON aviso_ex(conversacion_id);
CREATE INDEX aviso_ex_telefono_idx ON aviso_ex(telefono);
CREATE TRIGGER revision_creciente BEFORE UPDATE ON aviso_ex
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
