-- Elegir cómo pagar (spec 022). Solo aditiva.
--
-- `pago_eleccion`: la persona vio el menú de métodos de pago y todavía no eligió. Sirve para recordárselo UNA sola vez,
-- dentro de la ventana de 24 h (`recordada_en`), y para no insistir cuando ya eligió o pagó.
CREATE TABLE pago_eleccion (
 conversacion_id uuid_v7 PRIMARY KEY REFERENCES conversacion(id) ON DELETE CASCADE,
 registro_id uuid NOT NULL, campana_id uuid,
 -- Los botones que se le mostraron y el importe, para repetirlos en el recordatorio.
 contenido jsonb,
 -- PAGADO: el CRM confirmó el pago y ya se le avisó (una sola vez, llegue como llegue la confirmación).
 estado text NOT NULL DEFAULT 'ELEGIR' CHECK (estado IN ('ELEGIR','ELEGIDO','PAGADO')),
 creada_en timestamptz NOT NULL DEFAULT now(), recordada_en timestamptz
);

-- `pago_yape_espera`: se le pidió a la persona su celular de Yape y el código de 6 dígitos de su app.
-- `secreto` (celular|código) existe SOLO entre que llega el mensaje y el turno que lo usa: el ingreso oculta el mensaje
-- en `mensaje` y en `inbox` (nunca queda en el historial ni llega a la IA) y deja el valor aquí; el turno lo toma y lo
-- vacía antes de llamar al CRM, y el worker vacía cualquiera que haya quedado de más de unos minutos. No se guarda más.
CREATE TABLE pago_yape_espera (
 conversacion_id uuid_v7 PRIMARY KEY REFERENCES conversacion(id) ON DELETE CASCADE,
 registro_id uuid NOT NULL, campana_id uuid,
 creada_en timestamptz NOT NULL DEFAULT now(), expira_en timestamptz NOT NULL,
 secreto text, secreto_en timestamptz
);

-- `pago_captura`: la persona mandó una imagen (captura, voucher) con un pago pendiente y el bot le dijo que se está
-- verificando. Las siguientes capturas no generan más mensajes hasta pasados unos minutos. Una imagen nunca confirma un pago.
CREATE TABLE pago_captura (
 conversacion_id uuid_v7 PRIMARY KEY REFERENCES conversacion(id) ON DELETE CASCADE,
 respondida_en timestamptz NOT NULL DEFAULT now()
);
