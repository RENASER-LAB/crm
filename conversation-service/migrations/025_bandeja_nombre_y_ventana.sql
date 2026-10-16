-- Bandeja de redes: la ventana de 24 h para responder a mano y el nombre de la persona.
--
-- Solo aditiva.
--
-- `conversacion.ultima_persona` es la fecha REAL del último mensaje de la persona, venga en vivo o importado de
-- Meta. Sirve solo para la ventana HUMANA (el equipo responde a mano desde la Bandeja). La ventana del BOT sigue
-- siendo `ultima_entrada`, que lo importado nunca toca: el bot no abre turnos ni escribe por un mensaje importado.
ALTER TABLE conversacion ADD COLUMN ultima_persona timestamptz;
UPDATE conversacion c SET ultima_persona=m.ultimo, revision=c.revision+1
FROM (SELECT conversacion_id, max(occurred_at) AS ultimo FROM mensaje
      WHERE direccion='ENTRANTE' AND procedencia='IMPORTADO' GROUP BY conversacion_id) m
WHERE m.conversacion_id=c.id;

-- Cuándo se pidió a Meta el perfil (nombre) de una persona, para no preguntar en cada mensaje. NO guarda el
-- nombre: ese vive solo en la identidad del bot (`identidad_canal.evidencia`), que sí se borra con la persona.
-- estado: OK (se obtuvo; se refresca al mes) | FALLO (Meta no lo dio; se reintenta al día siguiente).
CREATE TABLE portero_perfil (
 cuenta_id uuid_v7 NOT NULL REFERENCES portero_cuenta(id), persona_id text NOT NULL,
 estado text NOT NULL CHECK (estado IN ('OK','FALLO')), consultado_en timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (cuenta_id, persona_id)
);
