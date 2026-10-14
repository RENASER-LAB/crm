# Novedades de postulantes de EX por WhatsApp

Estado: lista para implementar

## Objetivo

Que el bot de WhatsApp de RENASER reconozca a quienes postulan a una vacante de EX (la plataforma
de selección), les cuente cómo va su proceso cuando escriban y les pase los avisos de «te toca»
que le mande EX. Todo sin mezclarlos con los asistentes de eventos ni con las ventas.

El recorrido completo:

1. En el portal de EX, quien postula y está esperando pulsa «Escribir por WhatsApp». EX le
   anuncia al bot que **ese número va a escribir** para esa postulación (el anuncio vale 24 h) y
   le abre WhatsApp con un mensaje ya escrito.
2. Esa persona escribe **lo que sea** desde ese número. El bot ve que estaba anunciado, le pide a
   EX que lo vincule y le contesta con la novedad de su proceso. Cuenta solo el número: no hay
   códigos y da igual el texto.
3. Desde entonces, cada vez que escribe, el bot le cuenta las novedades de sus procesos activos.
4. Cuando le toca hacer algo (la prueba del puesto, un avance), EX le pasa el aviso al bot y el
   bot lo envía: como texto si la ventana de 24 h está abierta y como plantilla si no.
5. Si pide la baja, se le da de baja como hoy y el bot se lo comunica a EX.

Las respuestas a postulantes son textos fijos: no pasan por la IA, no van a atención humana y no
mandan nada al CRM de Java. Todo va detrás de un interruptor apagado por defecto. Apagado, el
bot funciona exactamente como hoy.

Es la mitad del CRM de una funcionalidad que toca dos proyectos. La mitad de EX está en el
repositorio de EX (`specs/novedades-por-whatsapp.md`) y la implementa su propio harness. Lo único
que comparten es el contrato, que esta spec trae copiado.

## Contexto

Rama `new-chatbot-harness` (049d75a, 13/10/2026), que sale de `new-chatbot` y no está en
producción. Rutas relativas a
`conversation-service/src/renaser_conversacion/` salvo que se diga otra cosa.

- **Quién atiende.** Depende de la fase del número (`deploy/chatbot-corte-retorno.md`). En
  LEGADO, SOMBRA, PREPARADO y RETORNO atiende Java; en NUEVO, Python es el único que recibe y
  envía. El 51928439930 está hoy en LEGADO, sin fecha para NUEVO.
- **Ingreso.** `Almacen.ingresar` (`infraestructura/postgres.py:78-271`) guarda cada mensaje una
  sola vez por cuenta y `wamid`, en una transacción. En esa misma transacción:
  - registra el enlace de campaña `(c:…)` en `atribucion_campana` y encola su atribución hacia
    Java (`postgres.py:183`);
  - registra las respuestas de Flows (`postgres.py:185`);
  - sube la `revision` de la conversación (`postgres.py:212-216`);
  - trata la baja (`postgres.py:218-237`).

  `interlocutor` es el `wa_id` de Meta, sin `+`.
- **La baja hoy.**
  - Python la reconoce con `es_baja` (`dominio/politica.py`, de `main`): el mensaje entero, sin
    tildes, signos ni emojis, es «BAJA» o una frase de su lista («stop», «no me escriban»…). Antes
    de integrar `main` solo aceptaba el texto exacto «BAJA».
  - Inserta en `supresion`, que es global e irreversible (trigger en `005`), y rechaza los envíos
    y seguimientos pendientes.
  - Si llega por audio, `propuesta_por_medios` pide escribirla (`infraestructura/medios.py:366`,
    515-517).
  - Java (`src/main/java/.../whatsapp/domain/TextoBaja.java`) normaliza mayúsculas, tildes y
    puntuación, y acepta «baja», «stop», «dar de baja», «darme de baja» y «no me escribas» como
    palabras sueltas en cualquier parte del texto.
- **El turno.**
  - `Cola.tomar` (`workers/cola.py:23-37`) solo toma conversaciones en atención AUTOMATICA, con
    la cuenta sin pausa y sin supresión.
  - El enlace `(c:…)` se quita del texto antes del turno (`cola.py:66-70`).
  - `Turnos.una_vez` (`workers/turnos.py:15-40`) prueba una cadena de pasos. Cada uno devuelve una
    `Propuesta` (`dominio/modelos.py:40-46`, `extra="forbid"`) o `None`, y el siguiente solo corre
    si el anterior devolvió `None`:
    1. audios y adjuntos (`propuesta_por_medios`, línea 22);
    2. quien llega desde redes (`captacion.atender`, líneas 23-26);
    3. botones e inscripción a eventos (`HerramientasNegocio.atender_turno`, líneas 27-28).
       `HerramientasNegocio` no existe sin CRM (`workers/main.py:36`). `opcion_elegida` solo mira
       mensajes `interactive` (`dominio/operaciones.py:56-59`). La inscripción escrita se detecta
       por frases genéricas (`operaciones.py:33-35`) o por el slug del evento como subcadena
       (`operaciones.py:445-456`);
    4. la IA (líneas 29-38).

    Con `main` integrado, entre redes y botones va el saludo y los botones del menú
    (`menu.atender`); medios convierte el audio o el sticker en el menú, y tras la IA el texto
    de cada acción lo pone `menu.por_accion`.
  - `Cola.completar` (`cola.py:85-249`) descarta el turno si la `revision` cambió mientras
    tanto. Si no, en una sola transacción:
    - crea el envío `RESPUESTA` y su autorización `SERVICIO` (`cola.py:168`);
    - inserta siempre una fila en `ejecucion_ia` (`cola.py:221-238`);
    - encola como `observacion.captada` hacia Java cualquier `Propuesta.datos`
      (`cola.py:102-153`);
    - actualiza la conversación (`cola.py:239-249`).

    `conversacion` tiene el trigger `exigir_revision` (`migrations/002`): cada UPDATE debe subir
    la revisión.
- **Envíos.**
  - Tabla `envio` (`migrations/001_base.sql:83-93`). `mensaje_id` es obligatorio, con FK a un
    `mensaje` saliente.
  - Los despacha `Despachador` (`workers/envios.py`), y los acuses de Meta actualizan la entrega
    (`postgres.py:239-270`).
  - El molde para crear un envío fuera del turno es `EnviosCRM.solicitar`
    (`dominio/envios_crm.py:70-241`):
    - bloqueos sujeto → cuenta → conversación;
    - mensaje saliente;
    - clave de idempotencia;
    - referencia a la autorización;
    - `valid_until`;
    - plantilla por ámbito, cuenta, nombre e idioma;
    - auditoría;
    - realinear la `expected_revision` de sus propios pendientes (líneas 169-177).
  - En desarrollo y pruebas se usa `MetaFake` (`infraestructura/meta.py`), salvo con
    `CONVERSATION_CHANNEL_MODE=meta`.
- **La política** (`dominio/politica.py`, `rechazar`) se aplica a todo envío:
  - número en NUEVO;
  - la pausa, que solo bloquea el origen `RESPUESTA` (línea 13);
  - la baja;
  - la revisión (línea 17): un envío cuya `expected_revision` ya no es la de la conversación se
    rechaza;
  - la atención humana;
  - el tope de 30 por hora y conversación (`settings.py:29`);
  - una autorización vigente cuya finalidad corresponda al origen (mapa en `politica.py:35-41`).
    Una finalidad que no sea `SERVICIO` exige evidencia con `texto`, `version` y `origen`;
  - la plantilla aprobada, con la misma finalidad y las mismas variables;
  - la ventana de 24 h para el texto libre.

  Las finalidades son `SERVICIO`, `TRAMITE` y `CAMPANA`, con `CHECK` en `autorizacion_envio` y
  `plantilla_autorizada` (`migrations/005_autorizaciones_y_plantillas.sql`). `envio.origen` no
  tiene `CHECK`.

  El `Literal` de `dominio/contratos.py:185` y el mapa `FINALIDADES` de
  `envios_crm.py:24-30` **no** son la lista general de orígenes: son el contrato de
  `POST /v1/envios` de Java y del envío manual de la bandeja.
- **Plantillas.**
  - Se aprueban en Meta (`meta/plantillas/*.json`, catálogo en `contracts/templates.md`), todas
    con el pie «Responde BAJA para dejar de recibir estos mensajes.».
  - Además se cargan a mano en `plantilla_autorizada`, en el punto 3 de «Antes de empezar» de
    `deploy/chatbot-corte-retorno.md`.
  - No hay herramienta ni ruta para darlas de alta.
- **Cliente hacia Java.** `ClienteCRM` (`infraestructura/crm.py`):
  - `base_url` solo con el origen (`settings.py:86-93`);
  - `asyncio.timeout` y semáforo de 4;
  - sin reintentos dentro del cliente;
  - errores `ErrorDominio`: `crm_temporal` (reintentable), `crm_rechazo` y
    `crm_protocolo_invalido`;
  - pruebas con `httpx.MockTransport` (`tests/contract/test_cliente_crm.py`).

  Los envíos a Java que se reintentan van como trabajos en `trabajo_integracion`. Sus claves son
  `entidad_id`, `secuencia > 0` y la unicidad de `(ambito, origen, entity_type, entidad_id,
  secuencia)` (`migrations/004`). Los procesan `Sincronizacion` y las entregas `Atribuciones` y
  `Flujos` (`workers/atribuciones.py`, que exigen CRM), con la espera creciente de
  `workers/sincronizacion.py:106-115`. Se arrancan en `workers/main.py:35-39`.
- **Lo que hoy le llega a Java desde el bot:**
  - las observaciones de cualquier `Propuesta.datos`;
  - la atribución de los enlaces de campaña;
  - las respuestas de Flows;
  - en el flujo de eventos, la identidad, los registros y las operaciones.
- **El worker** (`workers/main.py:63-86`) es un bucle secuencial: una llamada lenta lo frena todo.
  Para los modelos ya hay un circuito (`circuito_fallos` y `circuito_abierto_s`, `settings.py:49-50`).
- **Configuración.** `Settings` (`settings.py`, prefijo `CONVERSATION_`).
  - Los modos de otras integraciones son literales: `channel_mode` fake|meta y `stt_mode`
    disabled|fake|openai.
  - Los secretos de desarrollo llevan el prefijo `solo-desarrollo-`, y se rechazan fuera de
    desarrollo (`settings.py:80-81` y `102-110`).
  - `lease_seconds` se valida contra cada tiempo de espera (`settings.py:59`, `98`).
  - En producción, el compose enumera las variables a mano (`deploy/conversation-prod.compose.yaml`,
    ancla `&entorno`), y el ejemplo está en `deploy/conversation.env.ejemplo`. El perfil `chatbot`
    de `deploy/compose.yaml` (ancla `&conversacion`) también las enumera, con su ejemplo en
    `deploy/env.ejemplo`.
- **Rutas.**
  - Las `/v1/` del servicio (`api/app.py:93-100`) se autentican con `principal()`
    (`api/acceso.py`), con credencial de servicio o sesión. No hay middleware global de
    autenticación ni de CSRF.
  - El manejador global de validación devuelve `422 peticion_invalida` (`api/app.py:81-91`).
  - El webhook comprueba su firma HMAC sobre el cuerpo crudo (`api/webhook.py:84-87`, código
    `firma_invalida`).
  - El Caddy (`deploy/conversation.Caddyfile:21-24`) enruta `/v1/*`, `/webhooks/*` y `/health/*`
    a la API sin reescribir el path.
- **Bandeja y métricas.**
  - `GET /v1/conversaciones` (`api/conversaciones.py:58-78`, SQL y cursor en
    `dominio/bandeja.py:71-118`) filtra por `state`, `search` y `pending`.
  - En la interfaz, el buscador, el estado y «Pendientes» están en
    `conversation-ui/src/app/app.html:77-91`. Los avisos y el título salen de esa misma lista
    (`app.ts:52-53`).
  - Las métricas las calcula `api/metricas.py` (`calcular`).
  - `conversacion` (`001_base.sql:22-32`) no tiene ninguna marca de tipo.
- **Migraciones** del servicio en `conversation-service/migrations/NNN_nombre.sql`, con su propio
  runner y checksum. La última es `016_flujo_respuesta.sql`, que `Almacen.listo()` exige por
  nombre (`postgres.py:66`). Para cambiar un `CHECK` automático se borra por su nombre
  (`014`, línea 5).
- **Retención.**
  - `retencion_historial_dias` no tiene valor por defecto, así que hoy no se purga nada.
  - La purga (`workers/retencion.py:31-85`) y el borrado por persona (`eliminar_sujeto`, línea
    124, que nada llama) borran a mano `conversacion`, `envio`, `autorizacion_envio` y sus
    dependientes.
- **Contrato.** `contracts/openapi-conversation.yaml` lo genera
  `conversation-service/tools/exportar_openapi.py` desde la app, con
  `Settings(environment="test")`. `tests/contract/test_openapi.py` comprueba que coincide con las
  rutas. `openapi-chatbot-integration.yaml` es solo para las rutas con credencial de servicio
  (`test_openapi.py:74-82`).
- **Pruebas.**
  - `conversation-service/tests/{unit,integration,contract,load}`. El fixture `almacen` crea un
    esquema aislado con las migraciones.
  - El E2E de `e2e/playwright` solo prueba el inicio de sesión de la bandeja, contra la copia
    sintética del harness. Esa copia trae el operador `operador-e2e` y la cuenta `renaser-demo`
    (externa `111`) en NUEVO.
- **Constitución** (`.specify/memory/constitution.md`):
  - toda operación que toque a un asistente, evento o campaña es idempotente y deja rastro en una
    auditoría de solo inserción (`auditar`, `dominio/atencion.py:52`);
  - español en dominio, mensajes y docs;
  - UUIDv7 (`dominio/modelos.py:11-12`);
  - errores `{code, message, correlation_id, retryable, details}`, con `code` en minúsculas;
  - Conventional Commits sin líneas de atribución.

## Alcance

**Incluye:**

- todo lo de `conversation-service` para atender a los postulantes:
  - el interruptor `CONVERSATION_EX_MODE` (`disabled`, `fake`, `real`) y su configuración;
  - las tres rutas que llama EX (`/v1/ex/esperas`, `/v1/ex/avisos` y `/v1/ex/revocaciones`), con
    firma HMAC;
  - el cliente hacia EX (vincular, consultar novedades y dar de baja), con firma HMAC, circuito y
    un EX simulado;
  - los números anunciados, los vínculos y los avisos, en la migración 018 (la 017 es
    `017_productor_observacion.sql`, que trae `main`);
  - el paso de postulantes en el turno;
  - el origen y la finalidad `POSTULACION` en la política;
  - el aviso de las bajas a EX;
- el filtro «Postulantes» de la bandeja (`conversation-ui`) y la exclusión de las métricas;
- las dos plantillas de utilidad en `meta/plantillas/` y `contracts/templates.md`, y su carga en
  `deploy/chatbot-corte-retorno.md`;
- las variables nuevas en `deploy/conversation-prod.compose.yaml` y
  `deploy/conversation.env.ejemplo`, y también en el perfil `chatbot` de `deploy/compose.yaml` y
  en `deploy/env.ejemplo`, apagadas por defecto;
- el contrato:
  - las rutas del bot en `contracts/openapi-conversation.yaml`;
  - las dos direcciones descritas en un documento nuevo, `contracts/integracion-ex-v1.md`;
- un E2E de la bandeja con una conversación de postulante;
- dos arreglos de fallos previos: la descripción del `409` entre comillas en
  `contracts/openapi-crm.yaml` (ya viene de `main`) y `tests/integration/test_eliminacion.py` sin
  `session_replication_role`.

**Queda fuera:**

- El bot de Java (`src/`) y Flyway: no se tocan. Tampoco la rama `new-chatbot`.
- Cambiar qué se reconoce como baja: sigue siendo lo que reconoce el ingreso (`es_baja`, de `main`).
- `POST /v1/envios`, su `Literal` de orígenes y su mapa `FINALIDADES`: Java no puede pedir avisos
  `POSTULACION`.
- Pasar el número a NUEVO (spec 002), el error 131042 de Meta, la aprobación de las plantillas en
  Meta y el dominio del servicio.
- Que el bot escriba primero: solo avisa a números con un vínculo activo, que por definición le
  escribieron antes.
- La IA para postulantes, y que el equipo les conteste desde la bandeja.
- Recordatorios, cierres y rechazos por WhatsApp: EX solo manda los «te toca».
- Avisar a EX de si un aviso se entregó.
- Un tope diario de destinatarios en Python.
- La parte de EX: el celular en la cuenta, el portal, los textos de las novedades y su cola de
  avisos.

## Comportamiento esperado

### El interruptor

1. **`CONVERSATION_EX_MODE`** (`ex_mode` en `Settings`):
   - `disabled` (por defecto): el paso de postulantes no hace nada, las rutas `/v1/ex/*`
     responden `404` y no arranca nada nuevo en el worker;
   - `fake`: un EX simulado dentro del servicio, para desarrollo, pruebas y QA (punto 33);
   - `real`: llama a EX en `CONVERSATION_EX_BASE_URL`.

   Las rutas `/v1/ex/*` se registran siempre, para que estén en el contrato. Con `disabled`
   responden `404` en tiempo de ejecución.
2. **Validación de la configuración**, con el patrón de `settings.py`:
   - `ex_base_url` lleva solo el origen, como `crm_base_url`; el cliente añade
     `/api/v1/integraciones/whatsapp`;
   - los secretos tienen valores de desarrollo con el prefijo `solo-desarrollo-`
     (`solo-desarrollo-ex-entrada` y `solo-desarrollo-ex-salida`);
   - con `real` se exige una URL `https` y se rechazan los secretos de desarrollo; como en
     producción se rechaza `fake`, ahí vale para todo modo distinto de `disabled`;
   - en producción, si `ex_base_url` tiene valor, tiene que ser `https` aunque el modo sea
     `disabled`;
   - con `disabled` no se validan los secretos: las rutas `/v1/ex/*` responden `404`;
   - en producción se rechaza `fake`;
   - `lease_seconds` debe ser mayor que `ex_timeout_s + 2`.

### Los números anunciados

3. **`POST /v1/ex/esperas`** guarda que un número va a escribir para una postulación, con su
   caducidad y el consentimiento que dio en el portal. Si se repite para el mismo número y
   postulación, renueva la caducidad y el consentimiento.
4. Un número puede estar anunciado para varias postulaciones.
5. El bot **solo consulta a EX por números anunciados o ya vinculados**, nunca por los demás
   (clientes de eventos, ventas o cualquiera).
6. Las esperas caducadas no cuentan, y el mantenimiento del worker las borra.

### El paso de postulantes

7. **Dónde va.** Es un paso nuevo de `Turnos.una_vez`, **después de audios y adjuntos y antes de
   todo lo demás** (tras `propuesta_por_medios` y su ajuste de audio y sticker, antes de
   `captacion.atender` y del menú), con la etiqueta de modelo `postulantes-v1`.
   - Va después de medios porque esa es la parte que contesta «escribe BAJA» a quien la pide por
     audio, y sigue haciéndolo.
   - Va antes de redes, menú, inscripción e IA porque el slug de un evento se busca como subcadena del
     texto, y el título de una vacante podría contenerlo.
8. **Cuándo actúa:**
   - **Con una espera vigente** (aunque ya tenga otros vínculos): llama a `POST /vinculos`
     (punto 9).
   - **Si no, con un vínculo activo:** llama a `POST /novedades` y contesta las novedades
     (punto 16), o «sin procesos activos» (punto 17) si la lista viene vacía.
   - **Si no, con un vínculo cerrado por `PROCESO_TERMINADO` hace menos de 30 días:** contesta
     «sin procesos activos» (punto 17) sin llamar a EX.
   - **En cualquier otro caso:** no hace nada y el turno sigue como hoy.
9. **Al vincular**, el paso llama a `POST /vinculos` con el teléfono, y con el `wamid`, el texto
   (que puede venir vacío) y la hora del primer mensaje del turno.
   - **`200`:** contesta la bienvenida (punto 15). Los efectos se aplican con la respuesta:
     - un vínculo activo por cada `postulacionRef` devuelta que no lo tuviera ya;
     - su autorización `POSTULACION` (punto 23);
     - el borrado de las esperas de ese número;
     - la marca `postulante` de la conversación.
   - **`404 SIN_ANUNCIO`, `409 PROCESO_TERMINADO` o `409 BETA_APAGADA`:** borra las esperas de
     ese número y contesta el `texto` que manda EX.
   - **EX no responde, falla o el circuito está abierto:** contesta «no podemos consultar»
     (punto 18) y conserva la espera, para que el siguiente mensaje vuelva a intentar vincular.
10. **Todo en la transacción del turno.**
    - El paso no escribe nada por su cuenta: devuelve la `Propuesta` y, aparte, los efectos del
      punto 9, que `Cola.completar` aplica en su misma transacción (junto a su UPDATE de
      `cola.py:239-249`) a través de un argumento nuevo, no dentro de `Propuesta`.
    - Si `completar` descarta el turno porque entró otro mensaje, no queda nada a medias. El
      turno siguiente vuelve a llamar a `/vinculos`, que es idempotente en EX y devuelve las
      mismas postulaciones.
11. **Cuándo cede el paso**, aunque haya una espera o un vínculo, para que el turno siga como
    siempre. Pasa si alguna entrada del turno:
    - es un mensaje `interactive`, una respuesta rápida de plantilla (`button`) o una respuesta
      de Flow;
    - tiene un enlace de campaña registrado en `atribucion_campana` para su `mensaje_id`.

    La inscripción escrita a mano («quiero inscribirme», el slug de un evento) **no** hace ceder
    el paso, porque el mensaje ya escrito lleva el título de la vacante y podría contener un
    slug. No se consulta al CRM de Java para decidirlo.
12. **Siempre que el paso contesta:**
    - la respuesta es un texto fijo armado con lo que devuelve EX, sin la IA;
    - sale como un `RESPUESTA` normal, con su autorización `SERVICIO`, y respeta la pausa;
    - `ejecucion_ia` se registra con el proveedor `SIN_PROVEEDOR` y costo cero;
    - la `Propuesta` no lleva `datos` ni `derivar`, así que no se encola nada para Java y la
      conversación no pasa a atención humana;
    - no corren los pasos siguientes del turno.
13. Como va dentro del turno, el paso no corre para conversaciones en pausa, suprimidas o en
    atención humana (`Cola.tomar`), igual que los demás pasos.
14. **El circuito.** Tras `circuito_fallos` errores reintentables seguidos al llamar a EX, el
    cliente deja de llamar durante `circuito_abierto_s` y el paso contesta directamente el punto
    18. Así, con EX caído, el worker no espera 3 s en cada turno.

### Qué contesta el bot

Los textos de cada proceso (`vacante` y `texto`) los da EX, con las mismas palabras del portal.
El bot solo los ordena.

15. **Bienvenida**, al vincular, con una línea por cada novedad, en el orden de EX:

    ```
    ¡Hola, {nombre}! Ya estamos conectados.
    Tu postulación a {vacante}: {texto}
    Escríbenos cuando quieras para saber cómo va. Y cuando te toque hacer algo, te lo diremos por aquí. Si quieres dejar de recibir estos mensajes, escribe BAJA.
    ```

16. **Novedades**, en cada mensaje posterior:

    ```
    Tu postulación a {vacante}: {texto}
    Para otras dudas sobre tu proceso, responde al último correo que te enviamos.
    ```

17. **Sin procesos activos:** «No tienes procesos activos con avisos por WhatsApp. Puedes ver
    todo en el portal, en «Mis procesos».».
18. **EX no responde:** «Ahora no podemos consultar tu proceso. Inténtalo en unos minutos o
    revisa el portal.».

Con los límites del contrato, la respuesta más larga no llega a los 4096 caracteres de
`Propuesta.respuesta`. Una respuesta de EX que los incumple se trata como
`ex_protocolo_invalido` y se contesta el punto 18.

Ejemplo de bienvenida:

```
¡Hola, Ana! Ya estamos conectados.
Tu postulación a Asistente Contable: Estamos calificando tus respuestas. Suele tardar poco.
Escríbenos cuando quieras para saber cómo va. Y cuando te toque hacer algo, te lo diremos por aquí. Si quieres dejar de recibir estos mensajes, escribe BAJA.
```

### Los avisos de EX

19. **`POST /v1/ex/avisos`** recibe un aviso. Su `avisoId` (UUIDv7) es la clave de idempotencia:
    - si es nuevo, lo guarda con la huella de su contenido y responde `202 {avisoId}`;
    - si se repite con el mismo contenido, responde `202 {avisoId}` y no hace nada más;
    - si se repite con otro contenido, responde `409 aviso_distinto`.
20. **Si queda omitido.** El aviso queda `OMITIDO`, con su motivo, y no sale nada, cuando:
    - no hay un vínculo activo para ese número y esa postulación;
    - el número está dado de baja;
    - se pasa del tope diario (punto 24).
21. **Si sale.** Se crea su envío en la misma transacción, con el molde de `EnviosCRM.solicitar`:
    - **Bloqueos:** sujeto → cuenta → conversación (la del vínculo).
    - **Mensaje:** un `mensaje` saliente.
    - **Envío:** origen `POSTULACION`, `idempotency_key = 'ex:' + avisoId` y la referencia
      `{id, revision}` a la autorización `POSTULACION` del vínculo.
    - **Contenido:**
      - si la ventana de 24 h está abierta y le queda al menos 1 h: texto, con el `texto` de EX y
        `valid_until` al cierre de la ventana;
      - si no: la plantilla de su `tipo` (punto 26), buscada por ámbito, cuenta, nombre e idioma
        `es`, con las variables `1` = `nombre` y `2` = `vacante`, y `valid_until` 24 h después.
    - **Revisión:** como el mensaje saliente sube la revisión de la conversación, se adelanta la
      `expected_revision` de todos los envíos `PENDIENTE` de esa conversación (no solo los
      `RESPUESTA`), para no dejarlos obsoletos. El turno que estuviera en curso se descarta y se
      repite, como con cualquier mensaje nuevo.
    - **Despacho:** lo hace el `Despachador` de siempre, sin un worker propio, y la entrega sale
      de los acuses de Meta.
22. **Tipos:** `PRUEBA_DISPONIBLE` y `POSTULACION_AVANZA`. Cualquier otro: `400 validacion`.

### La política para `POSTULACION`

23. **Un origen y una finalidad nuevos, `POSTULACION`.**
    - Se añaden solo al mapa origen → finalidad de `politica.py:35-41` y a los `CHECK` de
      finalidad. **No** se tocan el `Literal` de `contratos.py:185` ni `FINALIDADES` de
      `envios_crm.py`.
    - Su autorización se crea al vincular: una por número y postulación, con finalidad
      `POSTULACION`, vigente 365 días. Su evidencia es el consentimiento de la espera: `texto`,
      `version`, `aceptadoEn`, `origen: "EX"` y `postulacionRef`.
    - Se revoca al cerrarse el vínculo.
24. **Reglas propias:**
    - **Los envíos obsoletos no le aplican.** La regla de la revisión (`politica.py:17`) no se
      comprueba para `POSTULACION`: que el postulante escriba antes de que salga un aviso no lo
      anula.
    - **La pausa no le aplica.** La pausa ya solo bloquea `RESPUESTA`, así que los avisos salen
      con el bot en pausa, como la agenda.
    - **Tope diario.** Como mucho 5 avisos encolados por postulación y día, en hora de Lima. Se
      comprueba al recibir el aviso: del sexto en adelante quedan `OMITIDO`.
25. **Siguen valiendo:**
    - el número en NUEVO;
    - la baja;
    - la atención humana;
    - el tope de 30 por hora y conversación;
    - la autorización vigente;
    - la plantilla aprobada, con su finalidad y sus variables;
    - la ventana de 24 h para el texto.

### Las plantillas

26. Dos plantillas de utilidad, idioma `es`, sin las palabras «código», «acceso», «verificación»
    ni «PIN», y con el pie «Responde BAJA para dejar de recibir estos mensajes.»:
    - `prueba_disponible_postulante`: «Hola, {{1}}. Tu prueba del puesto para {{2}} ya está
      disponible. Entra en el portal y abre «Mis procesos».»;
    - `avance_postulacion`: «Hola, {{1}}. Tu postulación a {{2}} avanzó y te toca el siguiente
      paso. Entra en el portal y abre «Mis procesos».».

    `{{1}}` es el nombre de pila y `{{2}}` el título de la vacante. Cada plantilla lleva:
    - su JSON en `meta/plantillas/`;
    - su fila en `contracts/templates.md`;
    - su línea en el punto 3 de «Antes de empezar» de `deploy/chatbot-corte-retorno.md`, con
      finalidad `POSTULACION` y variables `1..2`.

    No se cargan por migración, porque su estado depende de Meta. En las pruebas se cargan como
    fixture.

### Fuera de eventos y ventas

27. Desde que se vincula, la conversación de un postulante lleva la marca `postulante`:
    - **En la bandeja,** la lista no la muestra por defecto, salvo que esté esperando a una
      persona (`PENDIENTE_HUMANO` o `TOMADA`), para que nadie quede sin atender. Un filtro nuevo
      «Postulantes» muestra solo esas conversaciones:
      - en la API es el parámetro `postulantes` de `GET /v1/conversaciones`, con `excluir` por
        defecto y `solo` para el filtro, y también entra en el contexto del cursor
        (`bandeja.py:72-81`);
      - en la interfaz es una casilla junto a «Pendientes».
    - **En las métricas,** sus mensajes y envíos no cuentan en ninguna consulta de `calcular`
      (`api/metricas.py:44-46`, `69-70`, `83-87`, `98` y `102-109`).
    - **Hacia Java,** el paso de postulantes no envía nunca nada (punto 12).
28. La marca no se quita sola. Si esa persona usa luego un botón o un enlace de un evento (punto
    11), esa parte funciona como siempre, Java incluido.

### La baja

29. **Como el ingreso.** La baja se reconoce como hoy en el ingreso (`es_baja`, de `main`): el
    mensaje entero es «BAJA» o una de sus frases, sin importar mayúsculas, tildes ni signos. Esta
    spec no cambia esa lista. La supresión es la de siempre: global e irreversible.
30. **Si el número tiene o tuvo un vínculo,** en la misma transacción del ingreso y solo la
    primera vez que se suprime:
    - se cierran sus vínculos activos (motivo `BAJA`);
    - se revocan sus autorizaciones `POSTULACION`;
    - se borran sus esperas;
    - se encola un trabajo en `trabajo_integracion` con `entity_type = 'baja_ex'`, un
      `entidad_id` nuevo, `secuencia = 1` y un sobre válido (`correlation_id`, `envelope_hash`).
31. **`BajasEX`** procesa ese trabajo. Es una clase propia: no hereda de `EntregaCRM`, que exige
    CRM.
    - Llama a `POST /bajas` de EX.
    - Reutiliza la espera creciente y los estados terminales de `Sincronizacion`
      (`sincronizacion.py:106-115`) y reintenta hasta que EX responde `2xx`.
    - Un `4xx` definitivo deja el trabajo en `CONFLICTO` si es `409` y en `INTERVENCION` si es otro.
    - Se arranca en `workers/main.py`, junto a las entregas, cuando el modo no es `disabled`,
      haya CRM o no.

### Las revocaciones de EX

32. **`POST /v1/ex/revocaciones`** cierra el vínculo de esa postulación, revoca su autorización y
    borra la espera, si la había. Responde `204` aunque no hubiera nada que cerrar. Motivos:
    `DEJAR_DE_RECIBIR`, `CAMBIO_CELULAR`, `PROCESO_TERMINADO` y `BORRADO_DATOS`.

    Con `BORRADO_DATOS`, además, el vínculo cerrado y los avisos de esa postulación pierden el
    teléfono. Los mensajes siguen la retención configurada del servicio, porque la conversación
    puede ser también de eventos. La supresión y los trabajos `baja_ex` conservan el número, como
    hoy la supresión.

### El EX simulado

33. Con `CONVERSATION_EX_MODE=fake`, el cliente hacia EX responde desde el propio servicio, sin
    red:
    - `POST /vinculos`:
      - con una espera vigente para ese número: `200` con `nombre` «Postulante de prueba» y, por
        cada espera vigente, la `postulacionRef` y la novedad `{vacante: "Vacante de prueba",
        titulo: "Estamos calificando tus respuestas", texto: "Estamos calificando tus
        respuestas. Suele tardar poco."}`;
      - sin espera vigente: `404 SIN_ANUNCIO`;
    - `POST /novedades`: una novedad como la anterior por cada vínculo activo;
    - `POST /bajas`: `204`, y queda en el registro.

    Las rutas `/v1/ex/*` funcionan igual que en `real`, con el secreto de desarrollo, para que una
    prueba o el QA puedan hacer de EX.

### El cliente hacia EX

34. **`infraestructura/ex.py`**, con el molde de `ClienteCRM`:
    - solo HTTPS en `real`;
    - `CONVERSATION_EX_TIMEOUT_S`, con 3 s por defecto y 10 como máximo;
    - semáforo y `asyncio.timeout`;
    - peticiones firmadas;
    - el circuito del punto 14;
    - errores `ex_temporal`, reintentable (tiempo agotado, error de red, `401`, `429` o `5xx`),
      `ex_rechazo` y `ex_protocolo_invalido`;
    - las respuestas esperadas (`200`, `204` y los `404` y `409` de `/vinculos`) se interpretan,
      no se lanzan como error;
    - pruebas con `httpx.MockTransport`.

### Auditoría

35. Dejan rastro en `auditoria`, con `auditar` (solo inserción): cada llamada aceptada de EX
    (espera, aviso y su destino, revocación), cada vínculo creado o cerrado, cada aviso omitido
    con su motivo y cada baja comunicada a EX.

## El contrato con EX

Es el mismo que el de `specs/novedades-por-whatsapp.md` de EX: si uno cambia, cambian los dos. Se
describe también en `contracts/integracion-ex-v1.md`.

### Reglas comunes

- **`telefono`** va siempre en E.164 con `+` (`+51987654321`), y así se guarda en las tablas
  nuevas. Para compararlo con `interlocutor` (el `wa_id`, sin `+`) se le quita el `+`.
- **`postulacionRef`** es una referencia opaca de EX, de hasta 64 caracteres. El bot no le da
  ningún sentido.
- **Límites:**
  - `nombre`: hasta 60 caracteres;
  - `vacante`: hasta 60;
  - `titulo`: hasta 80;
  - `novedades[].texto`: hasta 300;
  - el `texto` de un aviso o de un error: hasta 1000;
  - como mucho 8 novedades por respuesta.

  El `texto` de `/vinculos` puede venir vacío (un Flow o un adjunto).
- **Firma**, igual en las dos direcciones y en todas las llamadas:
  - las dos cabeceras son obligatorias;
  - cabecera `X-Renaser-Marca`: la hora en segundos Unix, de 1 a 12 dígitos;
  - cabecera `X-Renaser-Firma`: HMAC-SHA256 en hexadecimal (64 caracteres, en mayúsculas o
    minúsculas) de `marca + "." + ruta + "." + cuerpo`. `ruta` es el path completo, sin host ni query: `/v1/ex/avisos` en un sentido y
    `/api/v1/integraciones/whatsapp/vinculos` en el otro. `cuerpo` son los bytes exactos;
  - se compara en tiempo constante, y se rechaza una marca que se aleje más de 5 minutos de la
    hora del servidor;
  - hay un secreto por dirección: `CONVERSATION_EX_SECRETO_ENTRADA` firma lo que EX manda al bot,
    y `CONVERSATION_EX_SECRETO_SALIDA` lo que el bot manda a EX.
- **Las rutas `/v1/ex/*` no usan `principal()`.** Leen el cuerpo crudo (hasta 64 KiB), comprueban
  la firma y solo después lo validan (`model_validate_json`). Así, una petición sin firma válida
  nunca llega a la validación. El esquema se declara en `openapi_extra`, para que salga en el
  contrato.
- **Errores del bot**, con su formato de siempre y, con la integración encendida, en este orden:
  con un cuerpo de más de 64 KiB (65 536 bytes), firmado o no, `413 cuerpo_excesivo`, definitivo
  y comprobado antes que la firma; sin firma válida, `401 firma_invalida`; con un cuerpo que no
  vale, `400 validacion`. Los errores de EX llevan `{codigo, texto}`.
- **Reintentos:** un `5xx`, un `429`, un `401` (puede ser un cambio de secreto a medias), un tiempo
  agotado o un error de red son reintentables. Cualquier otro `4xx` es definitivo y se registra.

### EX llama al bot (`/v1/ex/…`)

| Ruta | Cuerpo | Respuesta |
|---|---|---|
| `POST /v1/ex/esperas` | `{telefono, postulacionRef, caducaEn, consentimiento: {tipo, version, texto, aceptadoEn}}` | `204`. Repetida, renueva la caducidad y el consentimiento. |
| `POST /v1/ex/avisos` | `{avisoId, telefono, postulacionRef, tipo, nombre, vacante, texto}` | `202 {avisoId}`. Repetida igual: `202 {avisoId}`. Repetida distinta: `409 aviso_distinto`. |
| `POST /v1/ex/revocaciones` | `{telefono, postulacionRef, motivo}` | `204`, aunque no hubiera nada que cerrar. |

- `caducaEn` y `aceptadoEn`: fecha y hora ISO 8601 con zona. EX pone la caducidad 24 h después.
- `consentimiento.tipo`: `WHATSAPP`. `version`: la del texto aceptado (por ejemplo, `1.0`).
  `texto`: el texto exacto que vio.
- `tipo` del aviso: `PRUEBA_DISPONIBLE` o `POSTULACION_AVANZA`. `nombre`: el nombre de pila.
  `vacante`: el título. `texto`: el mensaje completo para la ventana abierta.
- `motivo`: `DEJAR_DE_RECIBIR`, `CAMBIO_CELULAR`, `PROCESO_TERMINADO` o `BORRADO_DATOS`.

### El bot llama a EX (`/api/v1/integraciones/whatsapp/…`)

| Ruta | Cuerpo | Respuesta |
|---|---|---|
| `POST /vinculos` | `{telefono, wamid, texto, recibidoEn}` | `200 {postulaciones: [{postulacionRef}], nombre, novedades: [{vacante, titulo, texto}]}`. Si no, `404 {codigo: "SIN_ANUNCIO", texto}`, `409 {codigo: "PROCESO_TERMINADO", texto}` o `409 {codigo: "BETA_APAGADA", texto}`. |
| `POST /novedades` | `{telefono}` | `200 {novedades: [{vacante, titulo, texto}]}`, con la lista vacía si no hay procesos activos vinculados. |
| `POST /bajas` | `{telefono}` | `204`, también si no había nada que desvincular. |

- **`/vinculos` es idempotente.**
  - `postulaciones` son todas las postulaciones activas vinculadas a ese número después de la
    llamada, también las que ya lo estaban. El bot crea los vínculos que le falten.
  - `novedades` son las de todos esos procesos.
  - Repetida, devuelve lo mismo.
- El `texto` de los errores de `/vinculos` es lo que el bot contesta, tal cual.
- `novedades[].texto` ya trae las palabras del portal. `titulo` es el nombre corto del momento, y
  el bot solo lo usa en el registro.
- `/novedades` es `POST` para que el teléfono no vaya en la URL ni quede en los registros de
  acceso.

## Criterios de aceptación

- **AC-01:** Dado `CONVERSATION_EX_MODE=disabled`, entonces:
  - las rutas `/v1/ex/*` responden `404` y no se llama a EX;
  - el bot se comporta exactamente como hoy.
- **AC-02:** Dado el entorno de producción, entonces el servicio no arranca cuando:
  - el modo es `fake`;
  - o el modo es `real` con una URL que no es `https` o con los secretos de desarrollo.
- **AC-03:** Dada una llamada a `/v1/ex/*` sin firma, con la firma de otra ruta o de otro cuerpo,
  o con una marca de hace más de 5 minutos, entonces responde `401 firma_invalida` y no guarda
  nada, aunque el cuerpo no sea válido.
- **AC-04:** Dado un número anunciado, cuando escribe cualquier texto, entonces:
  - el bot vincula y contesta la bienvenida;
  - no pasa por la IA, no encola nada para el CRM de Java, no muestra el menú de inscripción y
    no pasa la conversación a atención humana;
  - la conversación queda marcada como de postulante.
- **AC-05:** Dado un número ni anunciado ni vinculado, cuando escribe, entonces el bot no consulta
  a EX y se comporta como hoy.
- **AC-06:** Dado un número vinculado, cuando escribe cualquier texto, entonces recibe las
  novedades de sus procesos activos y el texto para otras dudas.
- **AC-07:** Dado un número vinculado a la postulación A que se anuncia para B, cuando escribe,
  entonces queda vinculado también a B y la bienvenida trae una línea por cada una.
- **AC-08:** Dado un anuncio caducado, cuando escribe ese número, entonces no se llama a EX y el
  turno sigue como hoy.
- **AC-09:** Dado que EX responde `404 SIN_ANUNCIO`, `409 PROCESO_TERMINADO` o
  `409 BETA_APAGADA`, entonces el bot contesta el `texto` de EX y no crea ningún vínculo.
- **AC-10:** Dado que EX no responde en 3 s, entonces:
  - el bot contesta «Ahora no podemos consultar tu proceso…» y conserva la espera;
  - el siguiente mensaje vuelve a intentar vincular;
  - tras `circuito_fallos` fallos seguidos, deja de llamar a EX durante `circuito_abierto_s`.
- **AC-11:** Dado que entra otro mensaje mientras el paso espera a EX, entonces no queda ningún
  vínculo a medias y el turno siguiente contesta la bienvenida una sola vez.
- **AC-12:** Dado un aviso de EX para un vínculo activo:
  - con la ventana abierta y al menos 1 h de margen, sale el `texto` como texto libre;
  - con menos margen o con la ventana cerrada, sale la plantilla de su tipo con nombre y vacante.
- **AC-13:** Dado el mismo `avisoId` con el mismo contenido, entonces responde `202` y el aviso
  no sale dos veces. Con otro contenido, responde `409 aviso_distinto`.
- **AC-14:** Dado un aviso para un número sin vínculo activo o dado de baja, entonces no sale y
  queda `OMITIDO`, con su motivo.
- **AC-15:** Dado un aviso encolado:
  - cuando el postulante escribe antes de que salga, el aviso sale igual;
  - las respuestas pendientes de esa conversación no quedan obsoletas por el aviso.
- **AC-16:** Dado el bot en pausa, cuando llega un aviso de EX, entonces sale igual, y las
  respuestas del paso de postulantes siguen pausadas.
- **AC-17:** Dado un mensaje que el ingreso reconoce como baja (`es_baja`: «BAJA» en mayúsculas o
  minúsculas, «stop», «no me escriban más»…), entonces el número se suprime como siempre. Dado
  «dar de baja», «quiero la baja» u otro texto que solo contiene «baja», entonces no se suprime.
- **AC-18:** Dado un número con vínculo que pide la baja, entonces:
  - se cierran sus vínculos y se revocan sus autorizaciones `POSTULACION`;
  - `BajasEX` llama a `POST /bajas` de EX y, si EX no responde, reintenta hasta lograrlo;
  - una segunda baja del mismo número no encola otro trabajo ni rompe el ingreso.
- **AC-19:** Dado un número con un vínculo activo:
  - cuando escribe texto, aunque contenga el slug de un evento, contesta con sus novedades;
  - cuando pulsa un botón, responde a una plantilla o a un Flow, o trae un enlace de campaña,
    sigue el flujo de siempre.
- **AC-20:** Dados cinco avisos de una postulación en el mismo día, cuando llega el sexto,
  entonces queda `OMITIDO`.
- **AC-21:** Dada una revocación de EX, entonces:
  - el vínculo se cierra y la autorización deja de valer;
  - los avisos posteriores quedan `OMITIDO`;
  - responde `204` también si no había vínculo;
  - con `BORRADO_DATOS`, el vínculo y los avisos de esa postulación pierden el teléfono.
- **AC-22:** Dado un número cuyo vínculo se cerró por `PROCESO_TERMINADO` hace menos de 30 días,
  cuando escribe, entonces el bot contesta «No tienes procesos activos con avisos por
  WhatsApp…». Pasados los 30 días, el turno sigue como hoy.
- **AC-23:** Dada una conversación de postulante en atención automática, entonces:
  - no sale en la bandeja por defecto, pero sí con el filtro «Postulantes», también al paginar;
  - sus mensajes no cuentan en las métricas.

  Si espera a una persona, sale también sin el filtro.
- **AC-24:** Dado el modo `fake`, entonces el recorrido completo funciona sin EX real y con el
  proveedor falso de Meta: anunciar, escribir, recibir la bienvenida, recibir un aviso y dar de
  baja.
- **AC-25:** Dado el contrato, entonces:
  - `contracts/openapi-conversation.yaml` incluye las tres rutas `/v1/ex/*`, también con el modo
    apagado;
  - `tests/contract/test_openapi.py` pasa;
  - las rutas no aparecen en `openapi-chatbot-integration.yaml`.
- **AC-26:** Dada la purga de retención o el borrado de una persona, cuando su conversación
  tiene vínculos o avisos, entonces se borran sin errores de clave foránea.

## Casos límite y errores

- **Escribe desde otro número:** el bot no lo reconoce y lo atiende como hoy.
- **Doble envío del mismo mensaje:** el ingreso es idempotente por cuenta y `wamid`, y
  `POST /vinculos` de EX también.
- **Dos cuentas de EX con el mismo celular:** ese número recibe las novedades de todas las
  postulaciones vinculadas.
- **Número dado de baja con una espera:** el turno no corre para él, así que no se consulta a EX.
  EX ya sabe de la baja por `POST /bajas`.
- **Conversación de postulante en atención humana** (si alguien la toma desde la bandeja): el
  turno no corre y los avisos se rechazan por `atencion_humana`, como la agenda. La bandeja la
  muestra sin filtro.
- **Aviso que llega antes que el vínculo:** queda `OMITIDO`. EX no debería mandarlo.
- **EX caído al dar de baja:** el trabajo `baja_ex` reintenta. La supresión en el servicio ya
  rige.
- **EX caído en un turno:** el bot contesta el punto 18, y el circuito evita frenar el worker. Los
  avisos esperan en la cola de EX.
- **Baja por audio:** como hoy, medios pide escribirla antes de que llegue el paso de postulantes.
- **Audio de un postulante sin transcripción configurada:** como a cualquiera, no pasa a una
  persona. El ajuste de audio de medios (`menu.medio_sin_texto`) contesta «Recibí tu nota de voz
  🎧, pero por ahora no puedo escucharla. ¿Me escribes tu consulta?» con los botones «📅 Próximos
  eventos», «📝 Inscribirme» y «🙋 Una persona».
  - La conversación sigue en atención automática.
  - El paso de postulantes no corre en ese turno, así que la espera se conserva y el siguiente
    mensaje escrito vincula.
  - Una imagen o un documento sí quedan pendientes para una persona, como a cualquiera.
- **Error 131042 o plantilla no aprobada:** los avisos fuera de la ventana se rechazan en la
  política o en Meta y quedan auditados, como cualquier otro envío.
- **Número en LEGADO:** el servicio no recibe ni envía nada. EX mantiene la beta apagada hasta que
  el número esté en NUEVO.
- **Sin un único número en NUEVO:** las llamadas de EX se asignan a ese número; si no hay
  exactamente uno, `/v1/ex/*` responde `503 ex_cuenta_no_disponible`, reintentable, sin guardar nada.
- **Cambio de secreto:** se cambia a la vez en los dos lados. Mientras tanto las llamadas fallan
  con `401`, y los dos lados reintentan.

## Datos y compatibilidad

- **Migración `018_postulantes_ex.sql`.** Es aditiva y no lleva nada de Flyway. `Almacen.listo()`
  pasa a exigirla. Va después de `017_productor_observacion.sql` (de `main`, solo añade
  `observacion.productor`) y no toca nada de ella.
  - **Convenciones de las tablas nuevas:**
    - `id uuid_v7`, `ambito` y `cuenta_id`;
    - FKs compuestas con `ambito` a `cuenta_canal`, `conversacion` y `autorizacion_envio`, como
      en `001`;
    - `revision` con el trigger `exigir_revision`;
    - `CHECK` de E.164 en los teléfonos (`^\+[1-9][0-9]{7,14}$`, nulo permitido donde se indica).
  - **`espera_postulante`:** teléfono, `postulacionRef`, caducidad, consentimiento (tipo,
    versión, texto y fecha) y fechas. Única por ámbito, teléfono y `postulacionRef`, con índice
    por teléfono.
  - **`vinculo_postulante`:**
    - teléfono (nulo tras un borrado), `postulacionRef`, conversación y autorización;
    - estado, `ACTIVO` o `CERRADO`;
    - `wamid` del primer mensaje;
    - fechas de vínculo y de cierre;
    - motivo del cierre: los cuatro de las revocaciones y `BAJA`.

    Lleva un índice único parcial por ámbito, teléfono y `postulacionRef` `WHERE
    estado='ACTIVO'`, y un índice por teléfono, porque se consulta en cada turno.
  - **`aviso_ex`:** `avisoId` único, huella del contenido, teléfono (nulo tras un borrado),
    `postulacionRef`, tipo, parámetros, estado (`ENCOLADO` u `OMITIDO`), motivo y envío creado.
    Lleva un índice por `postulacionRef` y fecha, para el tope diario.
  - **`POSTULACION`** en los `CHECK` de finalidad: se borran
    `autorizacion_envio_finalidad_check` y `plantilla_autorizada_finalidad_check` y se vuelven a
    crear con la finalidad nueva.
  - **`conversacion.postulante`:** `boolean NOT NULL DEFAULT false`.
- **Retención:** las tablas nuevas se añaden a la purga y al borrado por persona de
  `workers/retencion.py`, antes de las tablas de las que dependen.
- **Configuración**, en `Settings`, `deploy/conversation-prod.compose.yaml` (ancla `&entorno`),
  `deploy/conversation.env.ejemplo`, el perfil `chatbot` de `deploy/compose.yaml` (ancla
  `&conversacion`) y `deploy/env.ejemplo`, apagada por defecto:
  - `CONVERSATION_EX_MODE`: `disabled` por defecto;
  - `CONVERSATION_EX_BASE_URL`: solo el origen;
  - `CONVERSATION_EX_SECRETO_ENTRADA` y `CONVERSATION_EX_SECRETO_SALIDA`;
  - `CONVERSATION_EX_TIMEOUT_S`: 3 por defecto.
- **Rutas:** van bajo `/v1/`, que es lo que enruta el Caddy, sin cambiarlo.
- **Datos existentes:** ninguno cambia. Con el interruptor apagado, las tablas nuevas quedan
  vacías y ninguna conversación se marca.

## Verificación

- **Actor y datos:** el servicio con `CONVERSATION_EX_MODE=fake` y el proveedor falso de Meta, en
  la cuenta `renaser-demo` (externa `111`, en NUEVO) de la copia sintética. Las llamadas de EX se
  firman con `solo-desarrollo-ex-entrada`, y los mensajes entrantes por el webhook, con el secreto
  de Meta de desarrollo (`solo-desarrollo-firma`). Se usa un número distinto en cada corrida.
- **Pruebas del servicio** (`uv run pytest`), con EX simulado mediante `httpx.MockTransport`:
  - la firma en las dos direcciones (válida, de otra ruta, de otro cuerpo, con la marca vieja) y
    que la firma se comprueba antes que la validación;
  - las tres rutas `/v1/ex/*` y la idempotencia de los avisos;
  - el paso de postulantes:
    - anunciado, vinculado, anunciado y vinculado a la vez, ni una cosa ni otra, y espera
      caducada;
    - EX caído, el circuito y las tres respuestas de error de EX;
    - un turno descartado a mitad de vincular;
    - los casos en que cede y el slug dentro del texto;
    - el cierre por proceso terminado;
  - el envío de los avisos:
    - ventana y margen, plantilla, pausa y tope de 5;
    - que la revisión no anula el aviso y que las respuestas pendientes no quedan obsoletas;
    - la atención humana;
  - la baja de un número vinculado, la segunda baja y `BajasEX` con reintentos;
  - que el paso de postulantes no encola observaciones ni llama al cliente del CRM de Java;
  - la migración 018 sobre la base aislada, `Almacen.listo()` y la retención con las tablas
    nuevas;
  - `test_openapi.py` con el contrato regenerado (`tools/exportar_openapi.py`).
- **E2E repetible en headless**, un archivo nuevo en `e2e/playwright/tests/`:
  - la prueba crea su propia conversación de postulante: manda a la API una espera firmada
    (`/v1/ex/esperas`) y un mensaje entrante firmado (`/webhooks/…`), y espera a que el worker la
    vincule;
  - después comprueba que la bandeja no la muestra por defecto y sí con «Postulantes», y que las
    métricas no la cuentan;
  - variables: `E2E_BASE_URL`, `E2E_API_URL` (la API del trabajo), `E2E_USUARIO` y `E2E_CLAVE`.
    Si no están, la prueba falla diciendo cuál falta, como `bandeja.spec.ts`.
- **QA con navegador:** la bandeja con y sin el filtro «Postulantes», en escritorio y en móvil.
- **Fuera del harness:** la comprobación de punta a punta de la spec de EX, cuando el número esté
  en NUEVO, con los dos números del equipo y EX en `real`.

## Dependencias y dudas

- **Configuración del harness** (hecha el 13/10/2026, fuera del trabajo): `harness/config.json`
  pone `CONVERSATION_EX_MODE=fake` en los servicios `api` y `worker`, y `E2E_API_URL`,
  `E2E_USUARIO` y `E2E_CLAVE` en el `env` de `e2e`. El trabajo no la cambia.
- **Para llegar a candidatos reales** (no para construirla ni probarla):
  - que el 51928439930 pase a NUEVO (spec 002);
  - resolver el error 131042 de Meta y que aprueben las dos plantillas;
  - un dominio estable para el servicio, que es al que llama EX;
  - la parte de EX desplegada, con su beta encendida.
- **Decisiones tomadas** (12 y 13/10/2026):
  - solo vacantes de RENASER mientras dure la beta;
  - el bot reconoce solo por el número, sin códigos;
  - el anuncio dura 24 h;
  - solo los «te toca» van por WhatsApp;
  - la baja es la que reconoce el ingreso, global e irreversible, y además avisa a EX (al
    integrar `main` el 13/10/2026 pasó de solo «BAJA» a `es_baja`);
  - texto fijo para otras dudas;
  - EX no recibe aviso de entrega;
  - los avisos salen aunque el bot esté en pausa;
  - con vínculo activo gana la postulación, salvo botones, plantillas, Flows o campaña; la
    inscripción escrita no hace ceder el paso;
  - firma HMAC en las dos direcciones;
  - se construye sobre `new-chatbot-harness`, sin tocar `new-chatbot`, con el interruptor
    apagado; el 13/10/2026 la rama del trabajo se actualizó con `origin/main` por decisión del
    usuario;
  - la spec va en formato harness, sin `plan.md` ni `tasks.md`.
- **Propuestas de esta spec** (cámbialas si no te sirven):
  - **«Sin procesos activos» durante 30 días.** Tras cerrarse un vínculo por proceso terminado, el
    bot contesta «No tienes procesos activos…» en vez de atender al número como a cualquiera.
  - **La autorización `POSTULACION` dura 365 días.**
- **Decisiones pendientes:** ninguna.
