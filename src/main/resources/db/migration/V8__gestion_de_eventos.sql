-- Gestion de eventos desde el CRM.
--
-- Hasta ahora un evento se definia en dos sitios que se podian desincronizar: la
-- nota vault/eventos/<slug>.md (horarios de mensajes, plantillas) y esta tabla, que
-- se cargaba a mano por SQL porque no habia pantalla. Un evento en la tabla sin nota
-- aceptaba registros y no mandaba ni un WhatsApp.
--
-- A partir de aqui el CRM puede ser la fuente de verdad. config_en_crm dice quien
-- manda para cada evento:
--   false  eventos de antes: manda la nota del vault, como siempre.
--   true   creado o editado en el CRM: mandan estas columnas.
-- Asi los eventos existentes no cambian de comportamiento el dia del despliegue.

ALTER TABLE evento ADD COLUMN descripcion text;
ALTER TABLE evento ADD COLUMN direccion text;
ALTER TABLE evento ADD COLUMN maps_url text;
-- Visible en /pase y /api/eventos. Los existentes ya eran publicos.
ALTER TABLE evento ADD COLUMN publicado boolean NOT NULL DEFAULT true;
ALTER TABLE evento ADD COLUMN config_en_crm boolean NOT NULL DEFAULT false;
-- Minutos antes del inicio, separados por comas ("1440,120"). NULL = valor por defecto.
ALTER TABLE evento ADD COLUMN recordatorios_min text;
ALTER TABLE evento ADD COLUMN qr_min integer;
ALTER TABLE evento ADD COLUMN encuesta_post_min integer;

-- Lo que el bot puede contar de este evento: referencias para llegar, que llevar,
-- a que hora abren puertas. Sustituye a vault/faq/<slug>/ para los eventos del CRM.
CREATE TABLE evento_info (
    id        uuid PRIMARY KEY,
    evento_id uuid NOT NULL REFERENCES evento (id),
    tipo      text NOT NULL,
    texto     text NOT NULL,
    orden     integer NOT NULL DEFAULT 0
);
CREATE INDEX ix_evento_info_evento ON evento_info (evento_id);
