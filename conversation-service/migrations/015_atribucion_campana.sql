-- Atribución de campaña (PAR-06): el enlace `(c:<código>)` con el que la persona escribió.
-- Una fila por mensaje entrante que lo trae; el CRM decide si el código existe y a qué campaña,
-- variante y evento corresponde (trabajo_integracion `atribucion.campana`). Aquí solo se conserva
-- la evidencia: qué código, en qué mensaje y de qué conversación.
CREATE TABLE atribucion_campana (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, conversacion_id uuid_v7 NOT NULL, mensaje_id uuid_v7 NOT NULL,
 codigo text NOT NULL CHECK(codigo ~ '^[0-9a-hjkmnp-tv-z]{8}$'),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(mensaje_id,ambito) REFERENCES mensaje(id,ambito),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito), UNIQUE(mensaje_id)
);
CREATE INDEX atribucion_campana_conversacion_idx ON atribucion_campana(conversacion_id);
