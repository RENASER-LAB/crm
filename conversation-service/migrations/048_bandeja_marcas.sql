-- Conversaciones como WhatsApp (spec 052): lo que la lista necesita de cada chat y no cambia lo que hace el bot.
--
-- Va en una tabla aparte y no en `conversacion` porque marcar un chat como leído, archivarlo o fijarlo no debe
-- subir `conversacion.revision`: esa revisión invalida los envíos que están saliendo.
--
-- Solo aditiva. Todo es común al equipo. Las filas las mantiene la base al entrar cada mensaje, así que ningún
-- camino que escriba en `mensaje` (webhook, portero, bot, consola, CRM) tiene que acordarse de hacerlo.
CREATE TABLE conversacion_bandeja (
 conversacion_id uuid_v7 PRIMARY KEY REFERENCES conversacion(id) ON DELETE CASCADE,
 ultimo_mensaje_id uuid_v7,
 ultimo_en timestamptz,
 no_leidos integer NOT NULL DEFAULT 0 CHECK (no_leidos >= 0),
 marcada_no_leida boolean NOT NULL DEFAULT false,
 archivada_en timestamptz,
 fijada_en timestamptz,
 -- Quién hizo el último cambio a mano. Hoy siempre es la credencial de la consola; es la base para usuarios propios.
 actualizada_por text,
 updated_at timestamptz NOT NULL DEFAULT now()
);

-- Lo que ya existe empieza leído y sin archivar.
INSERT INTO conversacion_bandeja(conversacion_id, ultimo_mensaje_id, ultimo_en)
SELECT c.id, u.id, u.occurred_at
FROM conversacion c
JOIN LATERAL (SELECT m.id, m.occurred_at FROM mensaje m WHERE m.conversacion_id = c.id
              ORDER BY m.occurred_at DESC, m.secuencia DESC LIMIT 1) u ON true;

-- Un mensaje nuevo: sube el chat, cuenta lo que falta leer y saca del archivo a quien vuelve a escribir.
-- Lo importado de Meta es historia: solo pone la fecha si es lo más reciente. Una reacción no cuenta como no leída.
-- Lo que sale da el chat por leído (alguien o el bot ya contestó), salvo mientras espera a una persona: el «te paso
-- con alguien» del bot no es una respuesta. El eco del celular del dueño sí lo es.
CREATE FUNCTION bandeja_al_llegar_mensaje() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE
 vivo boolean := NEW.procedencia = 'VIVO';
 por_leer boolean := vivo AND NEW.direccion = 'ENTRANTE' AND NEW.tipo <> 'reaction';
 contesta boolean := vivo AND NEW.direccion = 'SALIENTE' AND (
   coalesce(NEW.contenido->>'eco', '') = 'true'
   OR NOT EXISTS (SELECT 1 FROM conversacion c WHERE c.id = NEW.conversacion_id AND c.atencion = 'PENDIENTE_HUMANO'));
BEGIN
 INSERT INTO conversacion_bandeja AS b (conversacion_id, ultimo_mensaje_id, ultimo_en, no_leidos)
 VALUES (NEW.conversacion_id, NEW.id, NEW.occurred_at, CASE WHEN por_leer THEN 1 ELSE 0 END)
 ON CONFLICT (conversacion_id) DO UPDATE SET
  ultimo_mensaje_id = CASE WHEN vivo OR b.ultimo_en IS NULL OR NEW.occurred_at >= b.ultimo_en
                           THEN NEW.id ELSE b.ultimo_mensaje_id END,
  ultimo_en = greatest(b.ultimo_en, NEW.occurred_at),
  no_leidos = CASE WHEN contesta THEN 0 WHEN por_leer THEN b.no_leidos + 1 ELSE b.no_leidos END,
  marcada_no_leida = b.marcada_no_leida AND NOT contesta,
  archivada_en = CASE WHEN por_leer THEN NULL ELSE b.archivada_en END,
  updated_at = now();
 RETURN NULL;
END;
$$;
CREATE TRIGGER bandeja_mensaje AFTER INSERT ON mensaje
 FOR EACH ROW EXECUTE FUNCTION bandeja_al_llegar_mensaje();

-- El bot pasó el chat a una persona: queda sin leer y fuera del archivo hasta que alguien lo abra. Con responsable
-- es la propia consola esperando a que termine un envío: no hay nada que avisar.
CREATE FUNCTION bandeja_al_esperar_persona() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 INSERT INTO conversacion_bandeja AS b (conversacion_id, no_leidos) VALUES (NEW.id, 1)
 ON CONFLICT (conversacion_id) DO UPDATE SET no_leidos = greatest(b.no_leidos, 1), archivada_en = NULL,
  updated_at = now();
 RETURN NULL;
END;
$$;
CREATE TRIGGER bandeja_espera AFTER UPDATE OF atencion ON conversacion
 FOR EACH ROW WHEN (NEW.atencion = 'PENDIENTE_HUMANO' AND OLD.atencion <> 'PENDIENTE_HUMANO'
                    AND NEW.operador_id IS NULL)
 EXECUTE FUNCTION bandeja_al_esperar_persona();
