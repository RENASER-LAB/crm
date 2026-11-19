-- EX avisa por WhatsApp cuando el equipo le da más tiempo para la prueba del puesto a quien no la
-- completó (EX V89, tipo PRUEBA_MAS_TIEMPO). Solo amplía el CHECK de aviso_ex: los avisos existentes no
-- cambian. Fuera de la ventana sale con la plantilla de PRUEBA_DISPONIBLE (ver PLANTILLAS en postulantes.py).
ALTER TABLE aviso_ex DROP CONSTRAINT aviso_ex_tipo_check;
ALTER TABLE aviso_ex ADD CONSTRAINT aviso_ex_tipo_check
 CHECK(tipo IN ('PRUEBA_DISPONIBLE','POSTULACION_AVANZA','PRUEBA_MAS_TIEMPO'));
