-- Recordatorios de EX a los invitados de Drive que no postularon (contrato de EX
-- docs/CONTRATO-RECORDATORIOS-A-INVITADOS.md, su V97; aquí `contracts/integracion-ex-v1.md`).
-- Aditiva: con CONVERSATION_EX_MODE=disabled la tabla queda vacía.
--
-- recordatorio_id (el recordatorioId de EX) es la clave de idempotencia y huella la del contenido
-- recibido. ENCOLADO lleva su envío (la plantilla continuar_postulacion); OMITIDO, su motivo y, si la
-- política lo rechazó al encolar, también el envío RECHAZADO. resultado es lo último que se le contó a
-- EX de ese envío (ENTREGADO, LEIDO o RECHAZADO); informar_desde, cuándo toca el siguiente intento.
CREATE TABLE recordatorio_ex (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 recordatorio_id uuid NOT NULL, huella text NOT NULL CHECK(huella ~ '^[a-f0-9]{64}$'),
 telefono text CHECK(telefono IS NULL OR telefono ~ '^\+[1-9][0-9]{7,14}$'),
 vacante_id bigint NOT NULL CHECK(vacante_id>0),
 parametros jsonb NOT NULL CHECK(jsonb_typeof(parametros)='object'),
 estado text NOT NULL CHECK(estado IN ('ENCOLADO','OMITIDO')), motivo text,
 conversacion_id uuid_v7, envio_id uuid_v7 REFERENCES envio(id), autorizacion_id uuid_v7,
 resultado text CHECK(resultado IN ('ENTREGADO','LEIDO','RECHAZADO')),
 resultado_codigo text CHECK(resultado_codigo IS NULL OR length(resultado_codigo) BETWEEN 1 AND 100),
 informado_en timestamptz, informar_desde timestamptz,
 intentos integer NOT NULL DEFAULT 0 CHECK(intentos>=0), ultimo_error text,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 CHECK(estado='OMITIDO' OR envio_id IS NOT NULL),
 CHECK(estado='ENCOLADO' OR motivo IS NOT NULL),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito),
 UNIQUE(recordatorio_id)
);
CREATE INDEX recordatorio_ex_telefono_idx ON recordatorio_ex(telefono);
CREATE INDEX recordatorio_ex_conversacion_idx ON recordatorio_ex(conversacion_id);
CREATE INDEX recordatorio_ex_envio_idx ON recordatorio_ex(envio_id);
-- El worker que cuenta el resultado a EX solo mira los encolados que aún pueden cambiar.
CREATE INDEX recordatorio_ex_por_informar_idx ON recordatorio_ex(informar_desde)
 WHERE estado='ENCOLADO' AND resultado IS DISTINCT FROM 'RECHAZADO';
CREATE TRIGGER revision_creciente BEFORE UPDATE ON recordatorio_ex
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
