-- Propósito por cuenta de redes (spec 016). Solo aditiva: no cambia la forma de nada que ya existe.
--
-- Copia local, en el portero, de «¿Qué hace esta cuenta?» que el CRM publica en su catálogo. Sin CHECK en `proposito`:
-- un tipo que esta versión no conozca se trata como NINGUNO (el bot no se llama) en lugar de romper la lectura del
-- catálogo. Una cuenta sin propósito elegido es NINGUNO, que es el valor por defecto.
ALTER TABLE portero_cuenta ADD COLUMN proposito text NOT NULL DEFAULT 'NINGUNO';
ALTER TABLE portero_cuenta ADD COLUMN proposito_valido boolean NOT NULL DEFAULT true;
ALTER TABLE portero_cuenta ADD COLUMN proposito_motivo text;
ALTER TABLE portero_cuenta ADD COLUMN proposito_campana_codigo text;
ALTER TABLE portero_cuenta ADD COLUMN proposito_texto text;
ALTER TABLE portero_cuenta ADD COLUMN proposito_boton text;
ALTER TABLE portero_cuenta ADD COLUMN proposito_guia text;
ALTER TABLE portero_cuenta ADD COLUMN proposito_preguntas jsonb NOT NULL DEFAULT '[]'::jsonb;

-- La campaña de una regla: CUENTA (la de cada cuenta donde actúa), EXPLICITA (la de `campana_codigo`) o NINGUNA.
-- Lo que ya existía conserva su comportamiento: con campaña es explícita, sin campaña es «ninguna».
ALTER TABLE portero_regla ADD COLUMN campana_modo text NOT NULL DEFAULT 'EXPLICITA'
 CHECK (campana_modo IN ('CUENTA','EXPLICITA','NINGUNA'));
UPDATE portero_regla SET campana_modo = 'NINGUNA' WHERE campana_codigo IS NULL;

-- La campaña EFECTIVA con que se atendió una interacción (la de la regla o la heredada de la cuenta). De aquí sale
-- «ya la recibió» (no repetir la misma campaña a la misma persona); las filas viejas caen en portero_regla.campana_codigo.
ALTER TABLE portero_interaccion ADD COLUMN campana_codigo text;
