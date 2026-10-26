-- Recordatorios también para quien no confirmó (decisión del 26/10/2026). No editar una vez aplicada.
--
-- Solo aditiva. Con el interruptor encendido, quien tiene entrada recibe recordatorios, ubicación y encuesta
-- aunque nunca toque «Confirmo»; nunca lo que ya venció. Más mensajes es más riesgo de reportes en WhatsApp:
-- los eventos que ya existen quedan APAGADOS para que nadie reciba mensajes nuevos de golpe; los que se crean
-- desde ahora nacen encendidos (GestionEventos.crear) y el equipo lo apaga por evento en la consola.

ALTER TABLE evento ADD COLUMN recordar_sin_confirmar boolean NOT NULL DEFAULT false;
