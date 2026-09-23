-- Las horas de dia_evento vuelven a ser hora de pared.
--
-- Con hibernate.jdbc.time_zone=UTC, la app (JVM en America/Lima, UTC-5 sin horario
-- de verano) guardaba 19:00 como 00:00 y lo deshacia al leer. Desde esta version
-- DiaEvento manda la hora tal cual, asi que lo ya guardado por la app se devuelve a
-- su hora real restando esas 5 horas.
--
-- OJO: un dia cargado a mano por SQL con su hora real (renaser-prueba-mensajeria en
-- produccion) ya estaba bien en la base y esta resta lo corre. Es un evento de
-- prueba ya pasado; se corrige a mano despues de migrar si hiciera falta.

UPDATE dia_evento
SET inicio = inicio - INTERVAL '5' HOUR,
    fin    = fin    - INTERVAL '5' HOUR;
