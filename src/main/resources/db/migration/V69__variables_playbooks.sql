-- Spec 039 (C5, C4): el enlace de la sesión virtual vive en el día (como la sede) y una campaña puede ser
-- el modelo de un playbook de fábrica. Solo se agregan columnas y una restricción: ningún dato existente cambia.

ALTER TABLE dia_evento ADD COLUMN enlace_virtual text;

ALTER TABLE campana ADD COLUMN playbook text;

ALTER TABLE campana ADD CONSTRAINT ck_campana_playbook CHECK (playbook IS NULL OR playbook IN
    ('EVENTO_GRATUITO', 'EVENTO_PAGADO', 'MASTERCLASS_VIRTUAL', 'RETIRO', 'CITA_UNO_A_UNO', 'VENTA_PRODUCTO',
     'FIDELIZACION', 'REACTIVACION'));

-- Un modelo por tipo; los nulos (todas las campañas reales) se repiten sin problema.
ALTER TABLE campana ADD CONSTRAINT uq_campana_playbook UNIQUE (playbook);
