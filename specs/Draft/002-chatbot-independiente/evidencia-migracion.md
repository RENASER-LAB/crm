# Ensayo de corte y retorno de un número (T050)

Fecha: 2026-10-02. **Solo local, canales falsos en los dos lados.** No se usó ningún número real
ni Meta, y no se envió ningún mensaje. No acredita un corte en producción.

- Runbook: [`deploy/chatbot-corte-retorno.md`](../../../deploy/chatbot-corte-retorno.md).
- Runner: `conversation-service/tools/ensayo_corte.py`.
- Última ejecución aprobada:
  `conversation-service/.e2e-artifacts/corte-20261002T215405Z/resumen.json`. Junto a él están los
  logs de Java de cada fase (`java-<fase>.log`).

## Montaje

| Pieza | Cómo |
| --- | --- |
| CRM Java | JAR local reiniciado en cada fase con `renaser.conversacion.envios.numeros=[{phone_number_id, account_id, fase}]`. PostgreSQL de ensayo 15435. Perfil propio `ensayo`: ni `dev` ni `demo`, fuentes P2 reales como en producción. Canal `fake` y agente `fake`. |
| Servicio de conversación | API real (`crear_app` servida con uvicorn en un hilo, HTTP en loopback) sobre un schema efímero de 15434, que se borra al terminar. Credencial de servicio `channel:send` para la cuenta del ensayo. |
| Worker de envíos de Python | `Despachador` con `MetaFake`, ejecutado por el runner entre pasos (no es el proceso `workers/main.py`). |
| Webhooks | Java: firmados con HMAC al `/webhooks/whatsapp` de Java. Python: firmados al `/webhooks/whatsapp` del servicio (en SOMBRA como reflejo; en NUEVO como dueño). |

Envíos que se disparan en cada fase, todos por el código real de Java:
1. Respuesta del bot: «(slug)» por webhook → la inscripción por chat contesta (texto, origen INSCRIPCION).
2. Recordatorio de inscripción a medias: el pendiente anterior, pasados 5 s (`recordatorio-tras=PT5S`).
3. Agenda: inscripción por la API de operaciones, más una fila de `recordatorio_evento` del
   inscrito que se fija vencida por SQL para no esperar a dos horas del evento. La envía el
   `EnvioEjecutor` real con su contexto P2 y su configuración.

En PREPARADO se deja un pendiente de inscripción con `tras=PT1H`, que se recuerda ya en NUEVO:
es el drenaje del legado hacia el nuevo dueño. En NUEVO el webhook ya es del servicio y Java no
recibe entradas.

## Resultado (corte-20261002T215405Z)

| Fase | Gateway de Java | Python: ACEPTADO por MetaFake | Otros datos | Resultado |
| --- | --- | --- | --- | --- |
| LEGADO | 3 (respuesta, recordatorio de inscripción, recordatorio de agenda) | 0 | — | APROBADO |
| SOMBRA | 3 | 0 | 3 reflejadas `RECHAZADO modo_sombra`; MetaFake despachó 0. Decisiones comparadas: AGENDA → `despacharia`, INSCRIPCION ×2 → `despacharia` | APROBADO |
| PREPARADO | 2 (respuesta, recordatorio de agenda) | 0 | Pendiente de inscripción guardado para NUEVO | APROBADO |
| NUEVO | **0** | 2 (recordatorio de agenda, recordatorio de inscripción drenado) | Claves duplicadas 0. Tras el drenaje: la fila de agenda pasa a ENVIADO con el id `fake-…` de Python sin otro despacho (`despachos_extra_tras_drenaje=0`). Antes de RETORNO: 0 en vuelo en Python y 0 filas `delegado_%` en Java | APROBADO |
| RETORNO | 3 | 0 | — | APROBADO |
| Global | — | MetaFake total = 2 = envíos ACEPTADO de NUEVO | Ningún envío lógico salió por los dos emisores | APROBADO |

## Lo que encontró el ensayo

1. **Cliente Java contra uvicorn: 400.** El `HttpClient` del JDK pide `Upgrade: h2c` sobre
   `http://`, y uvicorn responde 400. En la primera ejecución eso dejaba SOMBRA sin reflejo y
   NUEVO con `FALLIDO conversacion_rechazo_400`. Corregido: `ConversationClient` fuerza HTTP/1.1.
   Las ITs con el servidor fake del JDK no lo detectaban.
2. **La hora lógica de la agenda cambiaba al diferir.** El primer diseño usaba `send_at` para la
   clave y las fechas. Diferir lo mueve, así que el reintento tendría otro cuerpo y daría 409.
   Corregido con V23 (`envio_programado.momento_logico`): diferir no lo cambia y mover el día sí.
   La clave es `agenda:<fila>:<momento_logico>`.
3. **La comparación de SOMBRA era inútil.** Con la cuenta en SOMBRA, la política de Python
   siempre devolvía `otro_dueno`. Corregido en `dominio/envios_crm.py`: en modo SOMBRA la
   decisión se evalúa como si el número fuera NUEVO. Lo cubre
   `test_sombra_con_cuenta_en_sombra_compara_como_nuevo`. Sin la cabecera de sombra, la cuenta
   en SOMBRA sigue sin aceptar envíos reales.
4. **Outbox de Java en NUEVO.** Un envío delegado que queda pendiente ahora deja el outbox en
   `DIFERIDO` con motivo `delegado_<estado>:<envio_id>`, en lugar de PENDIENTE indefinido.
   Verificado en la ejecución final: 2 filas `DIFERIDO delegado_pendiente:…`, una por cada
   envío que el servicio admitió como PENDIENTE.

Las ejecuciones anteriores del mismo día siguen en `.e2e-artifacts/corte-20261002T21*`. Las
primeras fallaron por los defectos 1–3; las posteriores aprobaron, pero todavía sin el defecto 4
corregido.

## Lo que no acredita

- **Producción:** ni el cambio de suscripción del webhook en Meta ni tráfico real. Los canales
  son fake.
- **QR y menú en NUEVO:** la entrada QR de la agenda (plantilla con imagen) y los menús con lista
  no tienen traducción en el contrato, y en NUEVO fallan visibles (`no_traducible:…`). No se
  incluyeron en el recorrido.
- **Respuestas del bot nuevo:** en NUEVO no se ejecutó el worker de turnos de Python. Este ensayo
  solo mide los emisores de Java.
- **Cambio de fase en caliente:** la fase de Java es configuración. Cada cambio reinicia el proceso.
