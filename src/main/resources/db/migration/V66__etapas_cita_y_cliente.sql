-- Etapas «Cita» y «Cliente» del pipeline (spec 037, R1). No editar una vez aplicada.
--
-- Las dos las marca una persona del equipo, igual que «Perdido»: se guardan en la misma tabla
-- (oportunidad_etapa, V14), una fila por teléfono y evento, así que marcar una reemplaza a la otra.
-- «Volver» sigue siendo borrar la fila: la etapa calculada manda otra vez. Solo se amplía el CHECK;
-- portable a H2 (soltar y volver a crear la restricción por nombre).

ALTER TABLE oportunidad_etapa DROP CONSTRAINT ck_oportunidad_etapa;
ALTER TABLE oportunidad_etapa
    ADD CONSTRAINT ck_oportunidad_etapa CHECK (etapa IN ('PERDIDO', 'CITA', 'CLIENTE'));
