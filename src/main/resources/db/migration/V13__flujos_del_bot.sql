-- Flujos del bot por evento: respuestas de entrada, borradores, respuesta con IA y recorrido.
--
-- Un «flujo» no es una tabla nueva: son respuestas de bot_respuesta encadenadas por sus botones
-- (accion RESPUESTA). Aqui solo se marca cuales son la puerta de entrada de cada evento, cuales
-- son borradores sugeridos que nadie reviso todavia, y se guarda por donde entra la gente.
--
-- Todo aditivo y apagado por defecto: sin tocar nada en la consola, el bot contesta igual que antes.
-- (La rama aparcada flujo-personalizado-wip tendra que pasar a V14 o mas.)

-- Salen como opciones en la tarjeta del evento (Proximos eventos -> evento), en el orden de la lista.
ALTER TABLE bot_respuesta ADD COLUMN inicio boolean NOT NULL DEFAULT false;
-- Creada por «Crear flujos sugeridos»: nace apagada y la consola la marca «Borrador» hasta activarla.
ALTER TABLE bot_respuesta ADD COLUMN borrador boolean NOT NULL DEFAULT false;

-- Si nada coincide y el agente iba a pasar al equipo, antes intenta responder con IA usando solo
-- los datos del evento y sus respuestas configuradas. Apagado: se comporta como siempre.
ALTER TABLE evento ADD COLUMN respuesta_ia boolean NOT NULL DEFAULT false;

-- Por donde entra cada persona y si llega a «Inscribirme» (para /kpis). Sin FK a proposito: una
-- respuesta borrada conserva su historia. paso: FLUJO | INSCRIBIRME | IA_RESPONDIO | IA_NO_SUPO |
-- FLUJOS_OFRECIDOS.
CREATE TABLE bot_recorrido (
    id                   uuid PRIMARY KEY,
    telefono_normalizado text NOT NULL,
    evento_id            uuid,
    respuesta_id         uuid,
    paso                 text NOT NULL,
    creado_en            timestamp with time zone NOT NULL
);
CREATE INDEX ix_bot_recorrido_evento ON bot_recorrido (evento_id, creado_en);
CREATE INDEX ix_bot_recorrido_telefono ON bot_recorrido (telefono_normalizado, creado_en);

-- Mensajes seguidos que el bot no supo atender, por telefono. Al segundo se le ofrecen los flujos
-- del evento (siempre como respuesta). Cualquier cosa que si coincida lo vuelve a cero.
CREATE TABLE bot_sin_coincidencia (
    telefono_normalizado text PRIMARY KEY,
    seguidas             integer NOT NULL,
    actualizado_en       timestamp with time zone NOT NULL
);
