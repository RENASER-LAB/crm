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

## Filas

| ID | Estado | Evidencia en el recorrido nuevo | Qué falta |
| --- | --- | --- | --- |
| PAR-01 Webhook, firma, dedup | **ACREDITADO (local)** | E3 `tests/contract/test_webhook.py`: firma obligatoria antes de aceptar, lote duplicado, 1 MiB, sin ACK si falla el commit, duplicado dentro del lote. E1 y E2 entran por el webhook firmado del servicio. | Webhook real de Meta |
| PAR-02 Registro, nombre, consentimiento, cierre | **PARCIAL** | E1: webhook → consentimiento presentado → INSCRIBIR por HTTP en el CRM → REGISTRADO, con 100 recuperaciones sin duplicar. E4 `ConversacionOperacionesIT`: caducada, consentimiento ajeno, días de otro evento → rechazo. | No se ejecutó «reinicio a mitad» del recorrido nuevo ni el cierre de registro por hora |
| PAR-03 QR e invalidación | **PARCIAL** | E1: «Reenviar QR» confirma REGISTRADO, invalida el token anterior, y la imagen QR privada llega al canal fake como PNG (`/operaciones/{id}/entradas`). E4 `ConversacionOperacionesIT`: un QR reemplazado no se entrega (409), no-store. | **No acreditado** el QR que manda la agenda (`entrada_evento`, plantilla con cabecera de imagen): el contrato `SolicitudEnvio` no tiene ese tipo y en NUEVO falla visible (`no_traducible:plantilla_con_imagen_no_admitida`) |
| PAR-04 Confirmar, cancelar, días, feedback | **PARCIAL** | E1: botones reales de confirmación, días y cancelación, con versión comercial creciente y acuse. | Feedback/encuesta no ejecutado en el recorrido nuevo |
| PAR-05 Menú, ubicación, horario, respuestas | **NO ACREDITADO** | Solo a nivel de traducción (E4 `SolicitudesEnvioIT` par05: ids de botón y pin como segunda solicitud). En NUEVO el menú heredado de Java no atiende: el webhook es del servicio. | El contrato no tiene listas interactivas (`lista_interactiva_no_admitida`). Falta un recorrido de menú/ubicación/horario del bot nuevo |
| PAR-06 Campaña, variante, evento, día | **NO ACREDITADO** | El feed `/publicaciones` publica entradas CAMPANA (E4 `PublicacionesConversacionIT`), pero eso es catálogo, no paridad. | El servicio no atiende el enlace `(c:…)` ni conserva la atribución de campaña. No se ejecutó |
| PAR-07 Agenda, QR, encuesta, reprogramación | **PARCIAL** | E2: el recordatorio de agenda (`recordatorio_evento`) se envía en LEGADO/SOMBRA/PREPARADO/RETORNO por Java, y en NUEVO **solo** por el servicio (gateway de Java = 0). Clave estable: el reintento tras el diferido recibe el resultado guardado sin otro envío. | QR de agenda (hueco del contrato, ver PAR-03); encuesta y reprogramación no ejecutadas en el recorrido nuevo |
| PAR-08 Inscripción abandonada | **ACREDITADO (local)** | E2: el recordatorio de inscripción a medias sale una vez por fase. Un pendiente creado en PREPARADO se recuerda en NUEVO por el servicio (drenaje), sin duplicado y con la ventana del nuevo dueño. | WhatsApp real |
| PAR-09 Baja, consentimiento, ventana, plantillas, topes | **ACREDITADO (local)** | E4 `EmisorUnicoIT` (NUEVO): una baja da SUPRIMIDO en Java sin llamar al servicio. E3 `test_politica`, `test_api_envios`: baja, ventana cerrada, plantilla no aprobada o con variables distintas, tope y caducidad rechazan para todo origen. E2 SOMBRA: decisiones comparadas `despacharia` = lo que Java envió. | WhatsApp real |
| PAR-10 Responder desde consola, historial, pendientes | **PARCIAL** | Por diseño, en NUEVO el servicio rechaza `MANUAL` desde el CRM: se responde desde la bandeja nueva. La bandeja pasó Maestro 3/3 (respuesta manual, historial, pendientes, ventana cerrada) con verificación en PostgreSQL: [evidencia-atencion.md](evidencia-atencion.md). | Responder desde la consola antigua en NUEVO no existe a propósito |
| PAR-11 Pausa y separación persona/evento | **NO ACREDITADO** | Solo pruebas de política (`cuenta_pausada`) e invariantes (E3), no un recorrido. | Recorrido de pausa con webhook en el servicio, y varios eventos por persona |
| PAR-12 Otros consumidores IA | **PRESERVADO** | E5: las rutas `/agent/*` no se tocaron en esta feature; 101 pruebas de los archivos de la matriz aprobadas sin proveedor externo. | — (no es paridad del recorrido nuevo, sino no-regresión) |

## Resumen

- Acreditadas en local: PAR-01, PAR-08 y PAR-09. PAR-12 preservada.
- Parciales: PAR-02, PAR-03, PAR-04 y PAR-07.
- No acreditadas: PAR-05, PAR-06 y PAR-11. PAR-10 pasó a parcial tras el Maestro de la bandeja.
- Huecos de contrato que bloquean paridad: plantilla con imagen (QR de agenda), listas
  interactivas y atribución de campaña.
- Ninguna fila acredita WhatsApp real: todo usa el gateway fake de Java y MetaFake de Python.
