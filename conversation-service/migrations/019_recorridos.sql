-- Recorridos por campaña y calendario de contacto (spec 012). Solo aditiva.
--
-- recorrido_version: copia local e inmutable de cada versión que el CRM publica por el feed
-- (tipo RECORRIDO). El bot atiende con ella aunque el CRM no esté, y una conversación en curso
-- termina con la versión con la que empezó.
-- recorrido: la persona dentro del recorrido de una campaña (uno abierto por conversación).
-- recorrido_evento: historial de solo inserción y, a la vez, cola del sobre `recorrido.cambio`.
-- calendario_contacto / calendario_decision: política de envío proactivo por persona (la usa F2).

CREATE TABLE recorrido_version (
 campana_id uuid NOT NULL, version int NOT NULL CHECK(version>0), ambito text NOT NULL,
 codigo text NOT NULL, tipo text NOT NULL CHECK(tipo IN ('GRATUITO','PAGADO')),
 huella text NOT NULL, definicion jsonb NOT NULL, vigente boolean NOT NULL DEFAULT false,
 recibida_en timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(campana_id, version)
);
CREATE INDEX recorrido_version_codigo_idx ON recorrido_version(ambito, codigo) WHERE vigente;
-- Una sola vigente por campaña: la última que entregó el feed.
CREATE UNIQUE INDEX recorrido_version_vigente_uk ON recorrido_version(campana_id) WHERE vigente;

-- La definición no se edita nunca; lo único que cambia con el tiempo es la marca `vigente`.
CREATE FUNCTION recorrido_version_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN
   IF OLD.vigente OR EXISTS(SELECT 1 FROM recorrido r WHERE r.campana_id=OLD.campana_id
                            AND r.version=OLD.version AND r.abierto) THEN
     RAISE EXCEPTION 'Una versión vigente o en uso no se borra';
   END IF;
   RETURN OLD;
 END IF;
 IF NEW.definicion IS DISTINCT FROM OLD.definicion OR NEW.huella<>OLD.huella OR NEW.codigo<>OLD.codigo
    OR NEW.tipo<>OLD.tipo OR NEW.campana_id<>OLD.campana_id OR NEW.version<>OLD.version
    OR NEW.ambito<>OLD.ambito THEN
   RAISE EXCEPTION 'La definición de una versión de recorrido es inmutable';
 END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER recorrido_version_inmutable BEFORE UPDATE OR DELETE ON recorrido_version
 FOR EACH ROW EXECUTE FUNCTION recorrido_version_inmutable();

CREATE TABLE recorrido (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, conversacion_id uuid_v7 NOT NULL,
 campana_id uuid NOT NULL, version int NOT NULL,
 paso text NOT NULL,
 estado_canonico text NOT NULL CHECK(estado_canonico IN
  ('INTERES','INSCRIPCION','CONFIRMACION','CHECKIN','EXPERIENCIA','SIGUIENTE_PASO',
   'CONDICIONES','CHECKOUT','PAGO_CONFIRMADO','PREPARACION')),
 abierto boolean NOT NULL DEFAULT true,
 motivo_cierre text CHECK(motivo_cierre IN
  ('CAMBIO_DE_CAMPANA','TERMINADO','BAJA','CAMPANA_RETIRADA','VENCIDO')),
 datos jsonb NOT NULL DEFAULT '{}'::jsonb,
 recordatorio_en timestamptz,
 -- Qué turno (secuencia de la última entrada) produjo el estado actual y qué hizo: un turno que se
 -- reintenta no repite la transición, vuelve a armar la misma respuesta.
 turno_secuencia bigint NOT NULL DEFAULT 0, ultima_accion text,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0),
 created_at timestamptz NOT NULL DEFAULT now(), actualizado_en timestamptz NOT NULL DEFAULT now(),
 CHECK((abierto AND motivo_cierre IS NULL) OR (NOT abierto AND motivo_cierre IS NOT NULL)),
 -- Al borrar la conversación (retención/eliminación) se borra su recorrido, sin tocar esos flujos.
 FOREIGN KEY(conversacion_id, ambito) REFERENCES conversacion(id, ambito) ON DELETE CASCADE,
 FOREIGN KEY(campana_id, version) REFERENCES recorrido_version(campana_id, version),
 UNIQUE(conversacion_id, campana_id)
);
-- Un solo recorrido abierto por conversación.
CREATE UNIQUE INDEX recorrido_abierto_uk ON recorrido(conversacion_id) WHERE abierto;
CREATE INDEX recorrido_campana_estado_idx ON recorrido(campana_id, estado_canonico) WHERE abierto;
CREATE TRIGGER recorrido_revision BEFORE UPDATE ON recorrido
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();

CREATE TABLE recorrido_evento (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL,
 recorrido_id uuid_v7 NOT NULL REFERENCES recorrido(id) ON DELETE CASCADE,
 -- Orden por recorrido: el sobre `recorrido.cambio` viaja con esta secuencia como versión de entidad.
 secuencia int NOT NULL CHECK(secuencia>0),
 tipo text NOT NULL CHECK(tipo IN ('ABIERTO','REABIERTO','PASO','ESTADO','CERRADO','ACCION')),
 de text, a text,
 mensaje_id uuid_v7,  -- la entrada que lo causó (sin FK: la retención borra mensajes antes)
 accion text, hecho_crm_ref text,
 created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(recorrido_id, secuencia)
);
CREATE FUNCTION recorrido_evento_solo_insercion() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'recorrido_evento es de solo inserción'; END;
$$;
CREATE TRIGGER recorrido_evento_inmutable BEFORE UPDATE ON recorrido_evento
 FOR EACH ROW EXECUTE FUNCTION recorrido_evento_solo_insercion();

-- Calendario de contacto por cuenta (valores por defecto; Ajustes los cambia).
CREATE TABLE calendario_contacto (
 cuenta_id uuid_v7 PRIMARY KEY REFERENCES cuenta_canal(id) ON DELETE CASCADE,
 zona text NOT NULL DEFAULT 'America/Lima',
 hora_inicio time NOT NULL DEFAULT '08:00', hora_fin time NOT NULL DEFAULT '20:00',
 tope_comercial_dia int NOT NULL DEFAULT 1 CHECK(tope_comercial_dia>=0),
 tope_comercial_semana int NOT NULL DEFAULT 3 CHECK(tope_comercial_semana>=0),
 tope_transaccional_dia int NOT NULL DEFAULT 3 CHECK(tope_transaccional_dia>=0),
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0),
 actualizado_por text, actualizado_en timestamptz NOT NULL DEFAULT now(),
 CHECK(hora_inicio<hora_fin)
);

CREATE TABLE calendario_decision (
 id uuid_v7 PRIMARY KEY, cuenta_id uuid_v7 NOT NULL REFERENCES cuenta_canal(id) ON DELETE CASCADE,
 interlocutor text NOT NULL, envio_id uuid, recorrido_id uuid, campana_id uuid,
 clase text NOT NULL CHECK(clase IN ('TRANSACCIONAL','COMERCIAL')),
 decision text NOT NULL CHECK(decision IN ('PERMITIDO','REPROGRAMADO','SUPRIMIDO')),
 motivo text, retry_after timestamptz,
 en timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX calendario_decision_persona_idx ON calendario_decision(cuenta_id, interlocutor, en);
CREATE FUNCTION calendario_decision_solo_insercion() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'calendario_decision es de solo inserción'; END;
$$;
CREATE TRIGGER calendario_decision_inmutable BEFORE UPDATE ON calendario_decision
 FOR EACH ROW EXECUTE FUNCTION calendario_decision_solo_insercion();
