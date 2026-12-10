-- Difusión con plantilla (spec 046). Aditiva: sin difusiones la tabla queda vacía.
--
-- difusion_envio: lo que el CRM le pidió enviar a una persona por un número (`POST /v1/difusion`): una plantilla
-- aprobada, con el permiso que la respalda (el Excel que aceptó o su inscripción a un evento; la evidencia vive en
-- la autorización de campaña). `id` es el `difusion_envio_id` del CRM y la clave de idempotencia: repetir la
-- petición devuelve lo ya decidido. `payload_hash` es la huella del cuerpo: la misma clave con otro cuerpo es un
-- conflicto. `resultado` es PLANTILLA (salió o quedó en cola), SUPRIMIDO (tiene la baja) o RECHAZADO; NULL
-- mientras no se decide. `reintentar_desde` es el siguiente momento en que el calendario de contacto sí deja
-- enviar; `solicitud_id` es el request_id del envío por la puerta común.
-- Idempotente: IF NOT EXISTS deja volver a aplicarla sin error.
CREATE TABLE IF NOT EXISTS difusion_envio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 interlocutor text NOT NULL CHECK(interlocutor ~ '^[0-9]{5,20}$'),
 payload_hash text NOT NULL,
 resultado text CHECK(resultado IN ('PLANTILLA','SUPRIMIDO','RECHAZADO')),
 motivo text, envio_id uuid_v7, solicitud_id uuid_v7, reintentar_desde timestamptz,
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(cuenta_id) REFERENCES cuenta_canal(id),
 UNIQUE(ambito,id)
);
CREATE INDEX IF NOT EXISTS difusion_envio_persona_idx ON difusion_envio(cuenta_id, interlocutor, created_at DESC);
