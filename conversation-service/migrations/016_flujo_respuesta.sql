-- Respuestas de WhatsApp Flows (PAR-04): encuesta de feedback y elección de días. Una fila por
-- mensaje `nfm_reply` válido; el CRM valida el flow_token contra el teléfono y aplica el efecto
-- (trabajo_integracion `flujo.respondido`). Los datos ya vienen acotados por FlujoCRM.
CREATE TABLE flujo_respuesta (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, conversacion_id uuid_v7 NOT NULL, mensaje_id uuid_v7 NOT NULL,
 flow_token text NOT NULL CHECK(length(flow_token) BETWEEN 3 AND 101),
 datos jsonb NOT NULL CHECK(jsonb_typeof(datos)='object' AND octet_length(datos::text)<=65536),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(mensaje_id,ambito) REFERENCES mensaje(id,ambito),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito), UNIQUE(mensaje_id)
);
CREATE INDEX flujo_respuesta_conversacion_idx ON flujo_respuesta(conversacion_id);
