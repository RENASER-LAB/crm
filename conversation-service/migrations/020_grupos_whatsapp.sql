-- Grupos de WhatsApp por zona (spec 013). Solo aditiva.
--
-- El catálogo de grupos NO se guarda aquí: llega por el feed (publicación `grupos:catalogo`, tabla `publicacion`) y
-- la ciudad de la persona ya vive en `observacion` (campo `ciudad`; una nueva es otra fila con su fecha, así que el
-- historial de mudanzas se conserva). Estas dos tablas guardan solo lo que el bot decidió con cada persona.

-- Qué enlace de grupo se le mandó a quién. Solo inserción. Sirve para no repetirlo sin que lo pida.
CREATE TABLE grupo_whatsapp_envio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, interlocutor text NOT NULL,
 conversacion_id uuid_v7 NOT NULL, campana_id uuid,
 grupo_ref text NOT NULL,   -- id del grupo en el CRM, o «general» (el de la configuración)
 enlace text NOT NULL,
 motivo text NOT NULL CHECK(motivo IN ('CIUDAD','FUERA_DEL_PERU','CAMPANA','EVENTO','GENERAL')),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito)
);
CREATE INDEX grupo_whatsapp_envio_persona_idx ON grupo_whatsapp_envio(ambito, interlocutor, enlace);

-- Lo que la persona eligió cuando la campaña era de otra ciudad que la suya. Se respeta para esa campaña y no cambia
-- la ciudad guardada de la persona.
CREATE TABLE grupo_whatsapp_eleccion (
 ambito text NOT NULL, interlocutor text NOT NULL, campana_id uuid NOT NULL,
 grupo_ref text NOT NULL, created_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(ambito, interlocutor, campana_id)
);
