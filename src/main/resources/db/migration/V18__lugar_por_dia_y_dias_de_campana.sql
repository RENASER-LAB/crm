-- El evento pasa a ser solo un nombre: cada campaña trae sus fechas, su horario y su sede.
-- (specs/002-campanas-con-fechas-y-sede)
--
-- Solo aditiva. Un día sin sede ni dirección propias sigue usando las del evento: nada de lo que
-- ya existe cambia de comportamiento. Corre también sobre H2 en los tests (sin sintaxis exclusiva
-- de Postgres).

-- Lugar propio del día (todo nullable). Si sede o dirección vienen, mandan sobre las del evento.
ALTER TABLE dia_evento ADD COLUMN sede text;
ALTER TABLE dia_evento ADD COLUMN direccion text;
ALTER TABLE dia_evento ADD COLUMN maps_url text;
ALTER TABLE dia_evento ADD COLUMN lat double precision;
ALTER TABLE dia_evento ADD COLUMN lng double precision;

-- Las fechas de una campaña. campana.dia_evento_id se queda: es la primera de estas y la siguen
-- usando el mapeo de variantes y la revisión.
CREATE TABLE campana_dia (
    campana_id    uuid NOT NULL REFERENCES campana (id),
    dia_evento_id uuid NOT NULL REFERENCES dia_evento (id),
    PRIMARY KEY (campana_id, dia_evento_id)
);
CREATE INDEX ix_campana_dia_dia ON campana_dia (dia_evento_id);

INSERT INTO campana_dia (campana_id, dia_evento_id)
SELECT id, dia_evento_id FROM campana WHERE dia_evento_id IS NOT NULL;
