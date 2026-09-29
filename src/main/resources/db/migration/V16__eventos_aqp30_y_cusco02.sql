-- Los dos eventos de la campana del 26-28/09 que llegaron sin configurar el CRM: la gente se
-- inscribia en la hoja de calculo y el CRM no los conocia. Se crean SIN publicar y sin inscripcion
-- por WhatsApp: los atiende otro numero y aun no hay direccion. Todo se completa desde /eventos.
--
-- Datos de la hoja (pestana «Registros AQP 30 + CUS 2»):
--   Arequipa · Miercoles 30/09 · 18:00      Cusco · Viernes 02/10 · 18:00
-- Fin a las 23:59, como el Sabado 26: el QR vale hasta esa hora.
--
-- Horas de pared (desde V7 dia_evento guarda la hora tal cual, sin pasar por UTC).
-- Mensajeria: los mismos valores por defecto que pone la consola al crear un evento.
--
-- WHERE NOT EXISTS y no un INSERT a secas: si alguien ya los creo a mano desde /eventos, esta
-- migracion no puede fallar (una migracion fallida no deja arrancar el CRM). Sin ON CONFLICT ni
-- gen_random_uuid() para que corra igual en H2, donde van las pruebas.

INSERT INTO evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia, zona_horaria, creado_en,
                    publicado, config_en_crm, recordatorios_min, qr_min, encuesta_post_min,
                    inscripcion_whatsapp, respuesta_ia)
SELECT CAST('1c7dd582-187e-4196-a2e7-2d32b312366e' AS uuid), 'renaser-alto-rendimiento-aqp-30',
       'Sistema de Alto Rendimiento · Mié 30', 'Arequipa', -180, 8, 'America/Lima', CURRENT_TIMESTAMP,
       false, true, '1440,120', 1440, 120, false, false
WHERE NOT EXISTS (SELECT 1 FROM evento WHERE slug = 'renaser-alto-rendimiento-aqp-30');

INSERT INTO evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia, zona_horaria, creado_en,
                    publicado, config_en_crm, recordatorios_min, qr_min, encuesta_post_min,
                    inscripcion_whatsapp, respuesta_ia)
SELECT CAST('f2c1d47e-2d2c-4d47-8b6a-1bf4ddef7a48' AS uuid), 'renaser-alto-rendimiento-cusco-02',
       'Sistema de Alto Rendimiento · Vie 2', 'Cusco', -180, 8, 'America/Lima', CURRENT_TIMESTAMP,
       false, true, '1440,120', 1440, 120, false, false
WHERE NOT EXISTS (SELECT 1 FROM evento WHERE slug = 'renaser-alto-rendimiento-cusco-02');

-- El dia va con el evento que tenga ese slug, sea el de arriba o uno creado antes a mano.
INSERT INTO dia_evento (id, evento_id, fecha, inicio, fin)
SELECT CAST('ae6ea904-f5ea-4f84-8a28-bc7e5fbeb199' AS uuid), e.id, DATE '2026-09-30', TIME '18:00:00', TIME '23:59:00'
FROM evento e
WHERE e.slug = 'renaser-alto-rendimiento-aqp-30'
  AND NOT EXISTS (SELECT 1 FROM dia_evento d WHERE d.evento_id = e.id AND d.fecha = DATE '2026-09-30');

INSERT INTO dia_evento (id, evento_id, fecha, inicio, fin)
SELECT CAST('16d3ae34-500c-47d5-8b57-21b566badab8' AS uuid), e.id, DATE '2026-10-02', TIME '18:00:00', TIME '23:59:00'
FROM evento e
WHERE e.slug = 'renaser-alto-rendimiento-cusco-02'
  AND NOT EXISTS (SELECT 1 FROM dia_evento d WHERE d.evento_id = e.id AND d.fecha = DATE '2026-10-02');
