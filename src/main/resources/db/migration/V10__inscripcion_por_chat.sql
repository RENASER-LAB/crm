-- Sacar la entrada por WhatsApp: una inscripcion que va por pasos (nombre, consentimiento).
--
-- Es opcional por evento y nace apagada: un evento solo atiende su enlace de WhatsApp si
-- alguien lo activa en la consola.
ALTER TABLE evento ADD COLUMN inscripcion_whatsapp boolean NOT NULL DEFAULT false;

--
-- Mientras la persona no acepta no es asistente, asi que su avance no puede vivir en
-- asistente. Una fila por telefono: si vuelve a escribir con otro enlace, empieza de nuevo.
-- Al inscribirse la fila se borra; una a medias caduca a las 24 h (la ventana de WhatsApp).
CREATE TABLE inscripcion_chat (
    telefono_normalizado text PRIMARY KEY,
    evento_id            uuid NOT NULL REFERENCES evento (id),
    paso                 text NOT NULL,  -- NOMBRE | CONSENTIMIENTO
    nombre               text,
    actualizado_en       timestamp with time zone NOT NULL
);
