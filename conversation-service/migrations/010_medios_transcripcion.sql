-- Medios entrantes: estado durable, lease/fencing, límites y caducidad.
-- Nunca se guarda una URL: solo el media_id del canal y una clave privada generada por el servicio.
CREATE FUNCTION uuid_v7_nuevo() RETURNS uuid LANGUAGE sql VOLATILE AS $$
 SELECT encode(set_bit(set_bit(overlay(uuid_send(gen_random_uuid()) PLACING
   substring(int8send(floor(extract(epoch FROM clock_timestamp())*1000)::bigint) FROM 3)
   FROM 1 FOR 6), 52, 1), 53, 1), 'hex')::uuid;
$$;
ALTER TABLE medio ALTER COLUMN clave_privada DROP NOT NULL;
ALTER TABLE medio ALTER COLUMN bytes DROP NOT NULL;
ALTER TABLE medio ADD COLUMN conversacion_id uuid_v7;
ALTER TABLE medio ADD COLUMN estado text NOT NULL DEFAULT 'PENDIENTE'
 CHECK(estado IN ('PENDIENTE','PROCESANDO','TRANSCRITO','ACLARACION','DERIVADO','RECHAZADO'));
ALTER TABLE medio ADD COLUMN motivo text;
ALTER TABLE medio ADD COLUMN mime text CHECK(mime IS NULL OR length(mime)<=100);
ALTER TABLE medio ADD COLUMN formato text CHECK(formato IN ('ogg_opus','mp3','wav'));
ALTER TABLE medio ADD COLUMN sha256 text CHECK(sha256 ~ '^[a-f0-9]{64}$');
ALTER TABLE medio ADD COLUMN confianza numeric CHECK(confianza>=0 AND confianza<=1);
ALTER TABLE medio ADD COLUMN transcriptor text;
-- NULL significa costo desconocido; nunca se sustituye por cero.
ALTER TABLE medio ADD COLUMN costo numeric CHECK(costo>=0);
ALTER TABLE medio ADD COLUMN intentos integer NOT NULL DEFAULT 0 CHECK(intentos>=0);
ALTER TABLE medio ADD COLUMN next_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE medio ADD COLUMN worker_token uuid;
ALTER TABLE medio ADD COLUMN lease_until timestamptz;
ALTER TABLE medio ADD COLUMN procesado_at timestamptz;
ALTER TABLE medio ADD COLUMN eliminado_at timestamptz;
ALTER TABLE medio ADD CONSTRAINT medio_mensaje_uk UNIQUE(mensaje_id);
ALTER TABLE medio ADD CONSTRAINT medio_conversacion_fk
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito);
ALTER TABLE medio ADD CONSTRAINT medio_id_canal CHECK(media_id ~ '^[A-Za-z0-9_-]{0,128}$');
ALTER TABLE medio ADD CONSTRAINT medio_clave_privada CHECK(clave_privada IS NULL OR clave_privada ~ '^[a-f0-9]{32}$');
ALTER TABLE medio ADD CONSTRAINT medio_audio_aceptado CHECK(
 estado NOT IN ('TRANSCRITO','ACLARACION') OR eliminado_at IS NOT NULL OR
 (formato IS NOT NULL AND bytes<=10485760 AND duracion<=60 AND clave_privada IS NOT NULL));
CREATE INDEX medio_pendiente_idx ON medio(next_at) WHERE estado='PENDIENTE';
CREATE INDEX medio_conversacion_idx ON medio(conversacion_id,estado);
CREATE INDEX medio_caducidad_idx ON medio(expires_at) WHERE eliminado_at IS NULL;

-- El registro del medio se confirma en la misma transacción que el mensaje entrante (G2).
-- Audio queda PENDIENTE; imagen, documento, sticker y video se reconocen y derivan sin descargarse.
CREATE FUNCTION registrar_medio_entrante() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
 datos jsonb;
 canal_id text;
 nuevo_estado text;
 nuevo_motivo text;
BEGIN
 IF NEW.direccion<>'ENTRANTE' OR NEW.tipo NOT IN ('audio','image','document','sticker','video') THEN
   RETURN NEW;
 END IF;
 datos := CASE WHEN jsonb_typeof(NEW.contenido->NEW.tipo)='object' THEN NEW.contenido->NEW.tipo
          ELSE '{}'::jsonb END;
 canal_id := coalesce(datos->>'id','');
 IF canal_id !~ '^[A-Za-z0-9_-]{1,128}$' THEN
   canal_id := '';
 END IF;
 IF NEW.tipo<>'audio' THEN
   nuevo_estado := 'DERIVADO'; nuevo_motivo := 'adjunto_no_procesable';
 ELSIF canal_id='' THEN
   nuevo_estado := 'RECHAZADO'; nuevo_motivo := 'media_id_invalido';
 ELSE
   nuevo_estado := 'PENDIENTE'; nuevo_motivo := NULL;
 END IF;
 INSERT INTO medio(id,ambito,mensaje_id,conversacion_id,media_id,tipo,mime,estado,motivo,
                   expires_at,procesado_at)
 VALUES(uuid_v7_nuevo(),NEW.ambito,NEW.id,NEW.conversacion_id,canal_id,NEW.tipo,
        left(datos->>'mime_type',100),nuevo_estado,nuevo_motivo,now()+interval '30 days',
        CASE WHEN nuevo_estado='PENDIENTE' THEN NULL ELSE now() END);
 RETURN NEW;
END;
$$;
CREATE TRIGGER mensaje_registra_medio AFTER INSERT ON mensaje
 FOR EACH ROW EXECUTE FUNCTION registrar_medio_entrante();
