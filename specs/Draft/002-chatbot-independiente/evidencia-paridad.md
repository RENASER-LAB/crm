# Paridad PAR-01..PAR-12 contra el recorrido nuevo (T049)

Fecha: 2026-10-02. Fila por fila de [parity-matrix.md](parity-matrix.md), siempre **contra el
camino nuevo** (servicio de conversación + adaptador CRM + routing por fase), en local, con
datos ficticios y canales falsos.

Criterio: una fila se acredita solo con una **ejecución** del recorrido nuevo que muestre el
comportamiento. Que existan pruebas no basta. Nada de esta tabla acredita WhatsApp real.

## Ejecuciones usadas

| Id | Qué | Dónde | Resultado |
| --- | --- | --- | --- |
| E1 | Python → HTTP → CRM Java (JAR) sobre PG 15435: webhook firmado, consentimiento, inscripción, QR, confirmación, días, cancelación | `conversation-service/tools/probar_integracion_crm.py` → `conversation-service/.e2e-artifacts/crm-http-01a0fe99-a2f7-7e38-ba81-52172e44dd64/resumen.json` | 13 casos APROBADO |
| E2 | Corte LEGADO→SOMBRA→PREPARADO→NUEVO→RETORNO con envíos reales de Java | `conversation-service/tools/ensayo_corte.py` → `conversation-service/.e2e-artifacts/corte-20261002T215405Z/resumen.json` ([evidencia-migracion.md](evidencia-migracion.md)) | Todas las verificaciones APROBADO |
| E3 | Suite Python del servicio (PG 15434, modelo y canal fake) | `TEST_DATABASE_URL=…15434… .venv/bin/pytest tests -q` | 315 aprobadas, 0 fallos |
| E4 | Suite Java completa (H2 + PG 15435) | `./mvnw -o -Dspring.test.context.cache.maxSize=6 verify` con `TEST_CRM_JDBC_URL` de 15435 | 511 unitarias + 291 de integración, 0 fallos, 0 omitidas |
| E5 | Rutas IA heredadas | `agent-service/.venv/bin/pytest` sobre los siete archivos de PAR-12, sin claves de proveedor | 101 aprobadas |

En E1 se actualizó el runner a la conducta vigente de T022: la inscripción ya no deriva a
humano y el worker se drena como en producción. Además, ahora se exige que la imagen QR llegue al
canal fake como bytes PNG.

## Ejecuciones del 2026-10-05 (cierre de huecos)

| Id | Qué | Dónde | Resultado |
| --- | --- | --- | --- |
| E6 | Corte con la agenda real de Java en NUEVO: recordatorio, **entrada_evento con QR** (cabecera de imagen en bytes → medio privado → MetaFake) y **encuesta_post_evento** | `tools/ensayo_corte.py` → `.e2e-artifacts/corte-20261005T145155Z/resumen.json` | Todas las verificaciones APROBADO; `NUEVO_agenda_qr_y_encuesta`: 1 entrada con medio privado, 1 PNG en el canal, 1 encuesta; gateway de Java = 0 |
| E7 | E1 ampliado con atribución de campaña: enlace `(c:…)` por webhook firmado → atribución HTTP → interesado; código desconocido; inscripción posterior atribuida | `tools/probar_integracion_crm.py` → `.e2e-artifacts/crm-http-01a10c93-8e5b-76d7-bd1b-ff949610de91/resumen.json` | 16 casos APROBADO (13 previos + 3) |
| E8 | Recorridos por webhook firmado: menú de 5 eventos en **lista** y elección por `list_reply`; pausa (no responde ni inscribe, ni con botón viejo) y reanudación; dos personas y dos eventos en el mismo lote; reinicio del proceso a mitad de la inscripción | `tests/integration/test_paridad_recorridos.py` | 4 aprobadas |
| E10 | E1 ampliado con Flows: encuesta respondida → `POST /flujos` → `crm.feedback`; token ajeno → `asistente_ajeno` sin efecto. Repetido tras la fusión final | `tools/probar_integracion_crm.py` → `.e2e-artifacts/crm-http-01a10cab-d12d-74e4-93ea-873a70cca24d/resumen.json`; corte repetido → `.e2e-artifacts/corte-20261005T152624Z/resumen.json` | 18 casos APROBADO; corte 7/7 verificaciones |
| E9 | Contrato de envíos: plantilla con cabecera de imagen (bytes→medio privado, reintento con QR redibujado = mismo resultado, sha alterado 422, SOMBRA sin copia, medio caducado rechaza sin canal), listas interactivas, ráfaga de agenda sin invalidarse | `tests/integration/test_api_envios.py`, `tests/contract/test_meta_cloud.py`, Java `SolicitudesEnvioIT` | Python 345/345; Java 511 + 299, 0 fallos (corrida final) |

Hallazgo corregido por E6: varios envíos del CRM encolados seguidos a la misma persona se
invalidaban entre sí (`revision_obsoleta`); solo salía el último. Ahora un envío del CRM avanza los
del CRM ya en cola, como hace la bandeja; una entrada nueva de la persona sigue invalidándolos.

## Filas

| ID | Estado | Evidencia en el recorrido nuevo | Qué falta |
| --- | --- | --- | --- |
| PAR-01 Webhook, firma, dedup | **ACREDITADO (local)** | E3 `test_webhook.py`; E1/E2/E6/E7/E8 entran por el webhook firmado. | Webhook real de Meta |
| PAR-02 Registro, nombre, consentimiento, cierre | **ACREDITADO (local)** | E1: consentimiento → INSCRIBIR → REGISTRADO con 100 recuperaciones. E8: reinicio del proceso a mitad, una sola inscripción y un solo acuse. Cierre por hora: `_dias_abiertos` con `cierre_registro_min` publicado (`test_inscripcion_automatica.py`). | WhatsApp real |
| PAR-03 QR e invalidación | **ACREDITADO (local)** | E1: «Reenviar QR» invalida el anterior y entrega el PNG privado. E6: la **entrada con QR de la agenda** sale en NUEVO por el servicio como plantilla con cabecera de imagen, sin URL. E9: integridad del PNG y caducidad del medio. | WhatsApp real |
| PAR-04 Confirmar, cancelar, días, feedback | **ACREDITADO (local)** | E1: confirmación, días y cancelación con versión y acuse. E6: la encuesta sale en NUEVO por el servicio. E10: la respuesta del Flow (`nfm_reply`) por webhook firmado queda en `crm.feedback`; un `flow_token` de otra persona se rechaza sin efecto. | WhatsApp real |
| PAR-05 Menú, ubicación, horario, respuestas | **ACREDITADO (local) con una diferencia** | E9: el menú de lista de Java ya se traduce (antes `lista_interactiva_no_admitida`). E8: el bot nuevo muestra más de 3 eventos en lista y atiende la fila elegida. Horario y sede respondidos con DeepSeek real desde lo publicado (casos C001–C008, C077, C082 de [evidencia-calidad.md](evidencia-calidad.md)). | El bot nuevo da sede, dirección y enlace de Maps, no el pin de mapa |
| PAR-06 Campaña, variante, evento, día | **ACREDITADO (local)** | E7: `(c:…)` por webhook firmado → atribución → interesado TIBIO con campaña/variante; código desconocido sin efecto; inscripción posterior atribuida. | Variante archivada y `renaser.campanas.bot=false` no ejecutados en el recorrido nuevo |
| PAR-07 Agenda, QR, encuesta, reprogramación | **ACREDITADO (local)** | E2/E6: recordatorio, entrada con QR y encuesta solo por el servicio en NUEVO, sin duplicar tras el drenaje. Reprogramación = ELEGIR_DIAS (E1). | WhatsApp real |
| PAR-08 Inscripción abandonada | **ACREDITADO (local)** | E2: recordatorio una vez por fase y drenaje PREPARADO→NUEVO. | WhatsApp real |
| PAR-09 Baja, consentimiento, ventana, plantillas, topes | **ACREDITADO (local)** | E4 `EmisorUnicoIT`; E3 `test_politica`, `test_api_envios`; E2 SOMBRA. | WhatsApp real |
| PAR-10 Responder desde consola, historial, pendientes | **ACREDITADO con diferencia de diseño** | Bandeja nueva: Maestro 3/3 con verificación en PostgreSQL ([evidencia-atencion.md](evidencia-atencion.md)). | En NUEVO la consola antigua no envía manuales: se responde desde la bandeja nueva |
| PAR-11 Pausa y separación persona/evento | **ACREDITADO (local)** | E8: con la cuenta pausada el mensaje se guarda pero no hay respuesta ni operación, ni con un botón viejo; al reanudar responde. Dos personas y dos eventos en el mismo lote quedan separados (oferta y nombre de cada una). | WhatsApp real |
| PAR-12 Otros consumidores IA | **PRESERVADO** | E5: rutas `/agent/*` sin cambios. | — |

## Resumen

- Acreditadas en local: PAR-01 a PAR-11 (PAR-05 sin pin de mapa; PAR-10 por la bandeja nueva).
  PAR-12 preservada.
- Los huecos de contrato del 2 oct (plantilla con imagen, listas, atribución de campaña) quedaron cerrados.
- Ninguna fila acredita WhatsApp real: todo usa el gateway fake de Java y MetaFake de Python.
