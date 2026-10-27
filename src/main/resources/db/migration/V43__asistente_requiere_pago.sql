-- Sin pago no hay entrada (specs/018-pagos-nucleo, R0). No editar una vez aplicada.
--
-- Solo aditiva. La inscripción recuerda si vino de algo que se paga: la landing con requierePago, una campaña de
-- pago atribuida o un evento cuyas campañas son todas de pago. Con eso una sola regla (PoliticaEntrada) decide si
-- puede tener entrada. Lo que ya existe queda en false: nada cambia para los registros de antes.

ALTER TABLE asistente ADD COLUMN requiere_pago boolean NOT NULL DEFAULT false;
