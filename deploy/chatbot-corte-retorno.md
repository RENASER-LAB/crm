# Corte y retorno de un número WhatsApp: LEGADO → SOMBRA → PREPARADO → NUEVO → RETORNO (T050)

Runbook para pasar **un número** del chatbot del CRM Java al servicio de conversaciones y, si hace
falta, volver atrás. **No se ha ejecutado contra un número real.** Se ensayó solo en local, con
canales falsos en los dos lados (gateway fake de Java y MetaFake de Python). La evidencia está en
`specs/Draft/002-chatbot-independiente/evidencia-migracion.md`.

Para repetir el ensayo:
`conversation-service/.venv/bin/python conversation-service/tools/ensayo_corte.py`. **Desde el 14 oct
ese ensayo ya no pasa tal cual:** en LEGADO, SOMBRA y RETORNO espera las respuestas del bot de Java
(inscripción por chat y su recordatorio), que se quitó (`docs/limpieza-bot-antiguo.md`).
Necesita el JAR (`./mvnw -o -DskipTests package`), PostgreSQL 15434 y PostgreSQL 15435 del
compose `deploy/conversation-compose.yaml`.

## Invariante: un solo emisor por número

En cada instante, para cada número, **solo uno** de los dos sistemas llama a Meta:

| Fase | Webhook de Meta apunta a | Quién llama a Meta | Qué hace el otro |
| --- | --- | --- | --- |
| LEGADO | CRM Java | Java (`MensajeriaSalienteImpl` → `WhatsAppGateway`) | Python no existe para el número |
| SOMBRA | CRM Java (y una copia al servicio, si se refleja) | Java | Python registra la solicitud reflejada (`X-Modo-Envio: SOMBRA`) y **nunca** la despacha: `RECHAZADO modo_sombra` |
| PREPARADO | CRM Java | Java | Se vigila `GET /health/ready` del servicio; no recibe envíos |
| NUEVO | Servicio de conversaciones | Python (worker de envíos) | Java **nunca** llama a Meta; entrega `POST /v1/envios` con clave estable |
| RETORNO | CRM Java (guarda; sin respuesta automática desde el 14 oct) | Java (agenda, plantillas, consola) | Python con fase ≠ NUEVO: su despachador rechaza todo (`otro_dueno`) |

La fase vive en dos sitios, y los dos deben cambiar juntos:
- **Java:** `renaser.conversacion.envios.numeros` (`phone_number_id`, `account_id`, `fase`). El
  número que sale es `renaser.meta.phone-number-id`. Sin `renaser.conversacion.envios.habilitado=true`
  todo es LEGADO.
- **Python:** `cuenta_canal.fase` de esa cuenta.

El despachador de Python revalida la fase **al despachar**: un envío admitido en NUEVO no sale
si la cuenta ya cambió de fase.

## Antes de empezar (todas las fases)

1. Configurar en Java: `renaser.conversacion.envios.base-url` (solo HTTPS en producción),
   `renaser.conversacion.envios.token`, `renaser.conversacion.envios.ambito` y
   `renaser.conversacion.envios.numeros` con la fase LEGADO.
2. Dar de alta la credencial de servicio del CRM en Python, con scope `channel:send` y la cuenta
   explícita: `Autenticacion.alta_servicio(ambito, ["channel:send"], [cuenta])`. La de lectura
   (`channel:read`) solo si se va a usar `GET /v1/envios/{id}`.
3. Cargar en Python las plantillas aprobadas (`plantilla_autorizada`). Cada una lleva nombre,
   idioma, finalidad (TRAMITE para la agenda) y las mismas variables que usa la agenda: por
   ejemplo `recordatorio_evento` = 1..4 y `confirmacion_registro` = 1..3. Sin ellas, en NUEVO la
   agenda queda `RECHAZADO plantilla_no_aprobada`.
   Con los postulantes de EX encendidos (`CONVERSATION_EX_MODE=real`, spec 007), también:
   - `prueba_disponible_postulante`, idioma `es`, finalidad `POSTULACION`, variables 1..2;
   - `avance_postulacion`, idioma `es`, finalidad `POSTULACION`, variables 1..2;
   - `continuar_postulacion` (recordatorios a invitados de Drive, V97 de EX), idioma `es`, finalidad
     `POSTULACION`, variables 1..3. La sincronización la crea como `TRAMITE`: ver el `UPDATE` en
     `meta/plantillas/README.md`. No necesita variables de entorno nuevas.

   Sin ellas, los avisos de EX fuera de la ventana de 24 h quedan `RECHAZADO plantilla_no_aprobada`.
4. Respaldo de las dos bases (`respaldo.sh`, `respaldo-conversacion.sh`).

## 1. LEGADO → SOMBRA

1. Python: `UPDATE cuenta_canal SET fase='SOMBRA', revision=revision+1 WHERE id=<cuenta>`.
2. Java: poner `fase: SOMBRA` y reiniciar (o redesplegar).
3. El webhook sigue en Java. Para comparar decisiones con datos de ventana reales, reenviar
   también las entradas al webhook del servicio; Python, en SOMBRA, no responde.
4. **Comparar.** Cada envío real de Java deja en Python una fila `envio` con `RECHAZADO modo_sombra`
   y una auditoría `envio:crm:sombra`, con `decision_politica` evaluada como si el número ya
   fuera NUEVO. Consulta:
   ```sql
   SELECT datos->>'origen', datos->>'decision_politica', count(*)
   FROM auditoria WHERE accion='envio:crm:sombra' GROUP BY 1,2;
   ```
   Lo que Java mandó y Python habría rechazado (`ventana_cerrada`, `plantilla_no_aprobada`,
   `variables_plantilla_invalidas`, `sin_consentimiento_campana`…) se corrige **antes** de NUEVO.
   Contenidos que Java no puede traducir al contrato no llegan a Python; aparecen en el log de Java
   como `conversacion.sombra_no_reflejada motivo=…`:
   - `plantilla_con_imagen_no_admitida`: la entrada con QR de la agenda;
   - `lista_interactiva_no_admitida`: el menú con lista.
5. Un fallo del servicio en SOMBRA no afecta al envío real (probado en `EmisorUnicoIT`).

## 2. SOMBRA → PREPARADO

1. Python: `fase='PREPARADO'`. Java: `fase: PREPARADO`. Java sigue enviando por Meta y registra en
   el log `servicio_conversacion=no_listo` si `/health/ready` falla. Revisar que no aparezca.
2. Congelar lo que no se puede migrar a medias:
   - No lanzar campañas nuevas durante el corte (no se crean conversaciones a medio camino). (La
     pantalla `/bot` del bot de Spring ya no existe.)
   - Revisar la agenda de las próximas horas. No hay que vaciarla: la agenda sigue en Java
     también en NUEVO, solo cambia quién la entrega. Pero las plantillas con imagen (QR) **no**
     tienen traducción y fallarían en NUEVO. Mientras exista ese hueco del contrato, no pasar a
     NUEVO un número con entradas QR programadas en la ventana del corte, o dejarlas en un
     número que siga en LEGADO.
3. **Drenar el outbox legado:** `SELECT count(*) FROM crm.whatsapp_outbox WHERE estado='PENDIENTE'`
   tiene que dar 0 antes de seguir. Un PENDIENTE es un envío a Meta en curso o interrumpido; no
   se repite a ciegas: se concilia con el estado que mande Meta.

## 3. PREPARADO → NUEVO (cambio de dueño)

Orden estricto, para que no haya dos emisores ni una ventana sin ninguno:
1. Python: `fase='NUEVO'`.
2. Cambiar la suscripción del webhook en Meta (App → WhatsApp → Configuration) al servicio de
   conversaciones. Verificar el `GET` de verificación y un mensaje de prueba de un teléfono del
   equipo. **No** enviar nada a contactos reales para probar.
3. Java: `fase: NUEVO` y reiniciar. Desde ese momento Java no llama a Meta para ese número:
   - agenda, recordatorio de inscripción y demás salen como `POST /v1/envios`, con
     `Idempotency-Key = request_id` derivado de la clave lógica (`agenda:<fila>:<hora planificada>`,
     `inscripcion-recordatorio:…`, `respuesta:<wamid>:<n>`);
   - respuestas `PENDIENTE` o caídas del servicio quedan `DIFERIDO` en Java (outbox `DIFERIDO`,
     motivo `delegado_<estado>:<envio_id>`), y la agenda reintenta **la misma** solicitud;
   - un 409 (misma clave y otro contenido) no se reenvía: queda `FALLIDO idempotencia_conflicto`.
4. La baja (`supresion_global`) sigue decidiéndose en Java antes de delegar, y además en Python.
5. En NUEVO se responde desde «Conversaciones» del CRM, pestaña «Bandeja» (spec 011): el CRM
   habla con el bot por `/api/bandeja` en nombre del operador `consola`. Los envíos `MANUAL` que no
   vengan de una toma de ese operador los sigue rechazando Python (`operador_no_responsable`).

## 4. NUEVO → RETORNO (vuelta atrás) sin pérdida ni duplicado

Se drena primero y se cambia de dueño después. Nunca al revés. Durante los pasos 1 y 2 el número
sigue en NUEVO en los dos lados, para que el worker del servicio pueda terminar lo admitido.
1. Pausar la creación de envíos nuevos que no sean imprescindibles (campañas). La agenda
   puede seguir: lo que delegue se drena en el paso 3.
2. **Drenar el servicio** con el worker de envíos todavía en marcha y la fase aún en NUEVO:
   ```sql
   SELECT estado, count(*) FROM envio WHERE cuenta_id=<cuenta>
     AND estado IN ('PENDIENTE','DESPACHANDO','INCIERTO') GROUP BY 1;
   ```
   - `PENDIENTE` / `DESPACHANDO`: esperar a que el worker los resuelva.
   - `INCIERTO`: **no** reenviar. Conciliar con los acuses de Meta (`acuse`) o en la consola, y
     marcar el resultado. Mientras haya un INCIERTO en una conversación, el despachador no saca
     otro envío a esa persona.
3. **Cerrar la agenda delegada en Java** antes de que Java vuelva a llamar a Meta. Ninguna fila
   puede quedar pendiente de un resultado del servicio:
   ```sql
   SELECT count(*) FROM crm.envio_programado WHERE estado='PENDIENTE' AND motivo LIKE 'delegado_%';
   ```
   Con Java aún en NUEVO, esas filas reintentan con la misma clave y reciben el resultado guardado
   (`ACEPTADO` con el id del proveedor). Pasan a ENVIADO sin otro envío; no esperar a `diferir-min`:
   `UPDATE crm.envio_programado SET send_at=now() WHERE …` y comprobar que el contador llega a 0.
   Si una fila no se resuelve (servicio caído), averiguar con `GET /v1/envios/{id}` (el `envio_id`
   está en el motivo) si salió. Si salió, cerrarla a mano como ENVIADO **antes** del paso 4.
4. Python: `fase='RETORNO'` (desde aquí el despachador ya no saca nada de ese número). Volver a apuntar el webhook de Meta a Java.
5. Java: `fase: RETORNO` (o LEGADO) y reiniciar. Java vuelve a llamar a Meta para la agenda, las
   plantillas y la consola. **No hay respuesta automática**: el bot de Spring se quitó
   (`docs/limpieza-bot-antiguo.md`); cada mensaje queda en `/conversaciones` para una persona.
6. Lo que una persona escribió al servicio entre los pasos 4 y 5 queda en su historial del bot. Si
   hace falta, se contesta desde la consola del CRM una vez en RETORNO.

## 5. Retiro de la bandeja aparte (spec 011)

Desde la spec 011 se atiende solo desde la consola del CRM. Al desplegarla, una sola vez y en este orden:

1. Nada que encender: el bot deja listos el operador `consola` y la credencial del CRM, y el CRM enciende la
   consola solo ([chatbot-una-base.md](chatbot-una-base.md#consola-del-equipo)); `/api/bandeja` va detrás de la
   clave del panel. Comprobar en «Conversaciones» que la Bandeja lista lo mismo que veía el equipo.
2. **FAQ heredadas**: contar y, si hay, pasarlas al CRM con `tools/importar_faq_bandeja.py`
   ([chatbot-una-base.md](chatbot-una-base.md#faq-heredadas-de-la-bandeja-aparte-una-vez)).
3. Pedir al equipo que deje de usar la bandeja aparte y que **devuelva al bot o resuelva** lo que tenga
   tomado. Lo que quede tomado por un operador personal la consola lo ve como «La tiene otra persona»
   (`responsable_ajeno`) y no puede contestarlo.
4. Lo que siga tomado por un operador personal se suelta por la base: queda esperando a una persona, que
   es como la ve la consola (y desde ahí, «Tomar» o «Devolver al bot»):
   ```sql
   UPDATE conversacion.conversacion c SET atencion = 'PENDIENTE_HUMANO', operador_id = NULL,
          revision = c.revision + 1
     FROM conversacion.operador o
    WHERE o.id = c.operador_id AND c.atencion = 'TOMADA' AND o.login <> 'consola'
   RETURNING c.id;
   ```
   Para devolverlas directamente al bot, después: `encender-chatbot.sh liberar` con
   `LIBERAR=<últimos dígitos>` de cada número.
5. Desplegar la versión sin la bandeja aparte: `sombra` copia el `Caddyfile.chatbot` sin su bloque y el
   `compose.yaml` sin su puerto. Cerrar ese puerto en el grupo de seguridad (queda solo el 8444 de las
   landings). `BANDEJA_DIST` y la carpeta `bandeja/` de la instancia ya no se usan y se pueden borrar.
6. Revocar los operadores personales (`tools/operadores.py revocar`, ver «Operadores del bot»).

Vuelta atrás: restaurar `Caddyfile.chatbot`/`compose.yaml` de `*.antes-chatbot-<hora>` vuelve a servir
la bandeja anterior mientras no se haya borrado la carpeta `bandeja/`; la consola sigue funcionando a la vez.

## Señales de alarma (detener el corte)

- En NUEVO aparecen filas `fake.`/`wamid` nuevas del gateway de Java para el número: un emisor
  olvidado. `EmisorUnicoIT` lo impide en el código; en operación, revisar el outbox.
- `conversacion_rechazo_400` o `conversacion_endpoint_ausente` en el log de Java: versión del
  servicio sin `/v1/envios` o cliente mal configurado.
- Auditorías `envio:crm:sombra` con decisiones distintas de `despacharia` para envíos que Java sí
  mandó: diferencia de política que hay que resolver antes de NUEVO.
- Cualquier `INCIERTO` sin conciliar antes de RETORNO.

## Límites conocidos (no tapados por este runbook)

- El contrato no tiene plantilla con imagen ni listas interactivas: la entrada QR de la agenda y
  el menú con lista no pueden salir en NUEVO.
- Java no cancela en el servicio un envío que ya delegó: cancelar una inscripción solo impide
  los envíos futuros. Lo ya admitido caduca por `valid_until`.
- El CRM envía por un solo `phone_number_id`.
- Los postulantes de EX (`CONVERSATION_EX_MODE=real`) se atribuyen al único número en NUEVO. Si no
  queda ninguno (tras un RETORNO) o hay más de uno, EX recibe `503 ex_cuenta_no_disponible`,
  reintentable, en `/v1/ex/*` y no se guarda nada
  ([contrato EX](../contracts/integracion-ex-v1.md)).
- Ensayo solo local, con canales falsos. No hay medición de un corte con tráfico real.
