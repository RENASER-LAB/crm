-- Interesados de la landing (spec 026). Solo aditiva: sin ofertas el bot se comporta como antes.
--
-- oferta_interes: lo que el CRM le pidió ofrecer a una persona por un número (`POST /v1/interes`): los eventos con
-- su código de campaña, nombre, día y precio, y qué hizo el bot (plantilla, mensaje normal, nada, baja o rechazo).
-- Es la memoria con la que se entiende la respuesta: `INTERES_SI:<id>` e `INTERES_NO:<id>` traen el id de la oferta.
-- `interes_mensaje_id` es el del CRM y es único por ámbito: repetir la petición devuelve lo ya decidido.
-- interes_respuesta: cada toque de la persona (Sí, Ahora no o la fila elegida de la lista). Una fila por mensaje
-- entrante y, a la vez, la cola del sobre `interes.respuesta` que el CRM aplica (misma evidencia que las atribuciones).
CREATE TABLE oferta_interes (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 conversacion_id uuid_v7, interlocutor text NOT NULL CHECK(interlocutor ~ '^[0-9]{5,20}$'),
 interes_mensaje_id uuid_v7 NOT NULL, payload_hash text NOT NULL,
 nombre text NOT NULL CHECK(char_length(nombre) BETWEEN 1 AND 120),
 eventos jsonb NOT NULL CHECK(jsonb_typeof(eventos)='array' AND jsonb_array_length(eventos) BETWEEN 1 AND 50),
 resultado text CHECK(resultado IN ('PLANTILLA','MENSAJE','OMITIDO_YA_CONVERSA','SUPRIMIDO','RECHAZADO')),
 motivo text, envio_id uuid_v7, solicitud_id uuid_v7,
 -- ENVIADA: salió o quedó en cola; SI y NO: lo que respondió la persona; NO_ENVIADA: nada salió.
 estado text NOT NULL DEFAULT 'PENDIENTE' CHECK(estado IN ('PENDIENTE','ENVIADA','NO_ENVIADA','SI','NO')),
 reintentar_desde timestamptz,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(cuenta_id) REFERENCES cuenta_canal(id),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito),
 UNIQUE(ambito,interes_mensaje_id)
);
CREATE INDEX oferta_interes_persona_idx ON oferta_interes(cuenta_id, interlocutor, created_at DESC);
CREATE INDEX oferta_interes_conversacion_idx ON oferta_interes(conversacion_id) WHERE conversacion_id IS NOT NULL;
CREATE TRIGGER revision_creciente BEFORE UPDATE ON oferta_interes
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();

CREATE TABLE interes_respuesta (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, oferta_id uuid_v7 NOT NULL REFERENCES oferta_interes(id),
 conversacion_id uuid_v7 NOT NULL, mensaje_id uuid_v7 NOT NULL, interes_mensaje_id uuid_v7 NOT NULL,
 respuesta text NOT NULL CHECK(respuesta IN ('SI','NO')), evento_id uuid,
 -- El `event_id` del sobre que viaja al CRM: la entidad del sobre es la oferta del CRM, no esta fila.
 event_id uuid_v7 NOT NULL UNIQUE,
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(mensaje_id,ambito) REFERENCES mensaje(id,ambito),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito), UNIQUE(mensaje_id)
);
CREATE INDEX interes_respuesta_oferta_idx ON interes_respuesta(oferta_id);
