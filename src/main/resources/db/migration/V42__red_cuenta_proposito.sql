-- Propósito por cuenta de redes (specs/016-proposito-por-cuenta, data-model.md). No editar una vez aplicada.
--
-- Solo aditiva. Cada cuenta de red responde «¿Qué hace esta cuenta?»; sin fila equivale a NINGUNO (el portero no
-- llama al bot). Las cuentas que ya existen quedan así a propósito: nada contesta mensajes directos hasta que el dueño
-- elija. La campaña de una regla gana un modo: CUENTA (la de cada cuenta), EXPLICITA (una elegida) o NINGUNA.
-- Tipos que también acepta H2: las listas van como «text» con el JSON dentro.

CREATE TABLE red_cuenta_proposito (
    cuenta_id       uuid PRIMARY KEY REFERENCES red_cuenta (id),
    -- NINGUNO | EVENTO | GENERICO | SOLO_ENLACE | HUMANO
    tipo            text NOT NULL CHECK (tipo IN ('NINGUNO', 'EVENTO', 'GENERICO', 'SOLO_ENLACE', 'HUMANO')),
    -- EVENTO: obligatoria. SOLO_ENLACE: opcional (el enlace lleva su código). Una campaña con FK no se puede borrar.
    campana_id      uuid REFERENCES campana (id),
    -- SOLO_ENLACE: texto fijo y título del botón (si faltan, los de siempre).
    texto           text CHECK (texto IS NULL OR char_length(texto) <= 500),
    boton           text CHECK (boton IS NULL OR char_length(boton) <= 20),
    -- GENERICO: qué hace y qué NO hace la cuenta (se entrega tal cual: cabe en un mensaje de red) y sus preguntas
    -- frecuentes ([{pregunta, respuesta}]).
    guia            text CHECK (guia IS NULL OR char_length(guia) <= 1000),
    preguntas       text NOT NULL DEFAULT '[]',
    actualizado_por text NOT NULL,
    updated_at      timestamp with time zone NOT NULL
);

ALTER TABLE red_regla ADD COLUMN campana_modo text NOT NULL DEFAULT 'EXPLICITA'
    CHECK (campana_modo IN ('CUENTA', 'EXPLICITA', 'NINGUNA'));
-- Lo que ya existía conserva su comportamiento: con campaña es explícita, sin campaña es «ninguna».
UPDATE red_regla SET campana_modo = 'NINGUNA' WHERE campana_id IS NULL;
