-- Historial importado de redes (spec 014): los DMs recientes de una cuenta conectada, solo para verlos.
--
-- Solo aditiva. `mensaje.procedencia` distingue lo que llegó en vivo (webhook) de lo que se trajo de Meta
-- después con la Conversations API. Lo importado NUNCA abre un turno del bot ni cuenta como evento nuevo:
-- ninguna consulta de turnos, recorridos ni atribución lo lee (todas piden procedencia = 'VIVO').
ALTER TABLE mensaje ADD COLUMN procedencia text NOT NULL DEFAULT 'VIVO'
 CHECK (procedencia IN ('VIVO','IMPORTADO'));

-- Estado de la última importación por cuenta del portero (para el aviso de la consola y para no repetirla).
-- historial_estado: NULL = pendiente (se importa sola una vez), OK, ERROR.
ALTER TABLE portero_cuenta ADD COLUMN historial_estado text CHECK (historial_estado IN ('OK','ERROR'));
ALTER TABLE portero_cuenta ADD COLUMN historial_en timestamptz;
ALTER TABLE portero_cuenta ADD COLUMN historial_intentos integer NOT NULL DEFAULT 0;
ALTER TABLE portero_cuenta ADD COLUMN historial_resumen jsonb;
