-- Spec 040 (C7): una cita de una agenda con cobro queda anotada como pendiente de pago hasta que una persona del equipo lo coordine.
-- No bloquea la cita; solo se ve en la lista de citas de la consola.
ALTER TABLE cita ADD COLUMN pago_pendiente boolean NOT NULL DEFAULT false;
