# Postulantes: menú propio, dudas, una persona y eventos por WhatsApp

Estado: borrador

## Objetivo

Que un postulante de EX ya vinculado tenga por WhatsApp un **menú propio, legible y fácil de
tocar** para ver su proceso, resolver dudas, hablar con una persona, ir a los eventos de RENASER o
dejar de recibir avisos. El bot debe entender lo que escribe con sus palabras y dejarle terminar lo
que empiece en el resto del bot.

Hoy (spec 007), mientras un número tiene un vínculo activo, **todo texto libre** recibe sus
novedades de EX en texto plano:

- No puede pedir eventos ni una persona escribiendo: «quiero hablar con alguien» o «¿qué eventos
  hay?» recibe sus novedades.
- Si pulsa «📝 Inscribirme» de un menú anterior, el botón lo lleva a la inscripción, pero su
  siguiente texto (su nombre, «sí») vuelve a recibir novedades y no puede terminarla.
- Las novedades terminan con «Para otras dudas sobre tu proceso, responde al último correo que te
  enviamos.», aunque nadie le haya enviado ese correo.
- El paso no usa la IA y no tiene respuestas para las dudas del proceso.

Después de esta spec:

1. Las novedades llegan con formato (vacante en negrita, una tarjeta por proceso) y con un **menú
   de lista** «Ver opciones»: 📋 Mi proceso · 📅 Eventos de RENASER · ❓ Dudas del proceso ·
   🙋 Hablar con alguien · 🔕 Dejar de recibir.
2. Lo que escribe lo **entiende la IA** (DeepSeek, la misma del flujo general) dentro de un juego
   cerrado de acciones de postulante. El texto que se envía lo pone siempre el código.
3. El equipo escribe en la consola las **dudas frecuentes del proceso**, y el bot las contesta solo
   a postulantes.
4. **Pedir una persona** (por la lista o escribiéndolo) lo pasa al equipo: aparece en «Esperan a
   una persona» de la Bandeja.
5. Elegir **eventos** (o escribir MENÚ) lo lleva al flujo normal y **lo deja ahí** hasta que vuelva
   a su proceso. Así puede terminar una inscripción.
6. Sin procesos activos, el bot se lo dice con el menú general (eventos, inscripción, una persona).

Nada cambia para quien no es postulante, ni con la integración de EX apagada.

## Contexto

Código de partida en `main` (`4e6619e` o posterior), en `conversation-service/src/renaser_conversacion/`
salvo que se indique otra ruta:

- **`workers/turnos.py` (`Turnos.una_vez`):**
  - El orden es: medios → **postulantes** → grupos (respuesta) → recorridos por campaña (spec 012) →
    grupos (spec 013) → captación → menú (`menu.atender`) → herramientas → IA (`agentes/coordinador.py`).
  - Si el paso de postulantes contesta, no corren los siguientes. Hoy ese paso no llama a la IA.
- **`workers/postulantes.py` (`PasoPostulantes.atender`):**
  - Cede (`None`) con una entrada `interactive` o `button` (`postulantes.cede`) o con un enlace de
    campaña.
  - Con una espera vigente, vincula y contesta `bienvenida`.
  - Con un vínculo activo, pide `/novedades` a EX y contesta `novedades_texto` (con la lista vacía,
    `SIN_PROCESOS`).
  - Con un vínculo cerrado por `PROCESO_TERMINADO` hace menos de 30 días, contesta `SIN_PROCESOS`.
- **`dominio/postulantes.py`:**
  - textos `CIERRE_BIENVENIDA`, `OTRAS_DUDAS`, `SIN_PROCESOS` y `SIN_EX`, y `_linea` («Tu
    postulación a {vacante}: {texto}»);
  - `estado_turno`, `cede` y `EfectosVinculo`, los efectos que `Cola.completar` aplica en la
    transacción del turno.
- **`dominio/menu.py`:**
  - acciones del flujo general y sus textos (`PERSONA`, `bienvenida`, `_con_menu` con los tres
    botones `menu:eventos`, `menu:inscribir` y `menu:persona`);
  - `es_saludo` (`DISPARA` y `ACOMPANA`);
  - `PropuestaInteractiva`, para responder con botones o lista.
- **`dominio/contratos.py`:** `ContenidoInteractivo` admite una lista. Sus límites:
  - `body` ≤ 1024 caracteres;
  - `button_text` ≤ 20;
  - hasta 10 filas `Fila`, cada una con `id` ≤ 200, `title` ≤ 24 y `description` ≤ 72.
- **`agentes/coordinador.py`:**
  - el modelo (DeepSeek `deepseek-flash`) elige una `accion` con `INSTRUCCIONES` (v3) y recibe
    historial, entradas y publicaciones;
  - `responder_medido` registra el consumo en `ejecucion_ia` y respeta el presupuesto mensual.
- **Límites del contrato con EX (`dominio/contrato_ex.py`):**
  - vacante ≤ 60 caracteres;
  - texto de una novedad ≤ 300;
  - hasta 8 novedades por respuesta;
  - nombre ≤ 60.
- **«Lo que el bot sabe en general» (spec 011):**
  - se guarda en `crm.conocimiento_faq` (pregunta, palabras, respuesta), se edita en Ajustes de la
    consola y viaja al bot como publicación `faq:<id>`;
  - CRM: `conocimiento/*`, `conversationclient/PublicacionesConversacion.faqs()` y
    `crm-ui` `features/ajustes` (faq-bot).
- **Últimas migraciones:** `conversation-service/migrations/020_grupos_whatsapp.sql` y Flyway
  `V39__grupos_whatsapp.sql`.
- **La baja escrita** se reconoce en el ingreso (`infraestructura/postgres.py`, `es_baja`), que
  también avisa a EX.

## Alcance

**Incluye:**

- El menú de postulante (lista) y el nuevo formato de bienvenida, novedades y «EX no responde».
- La IA para postulantes, con sus acciones, sus textos fijos y el respaldo por palabras clave.
- Las dudas frecuentes para postulantes:
  - CRM: columna, API, consola y publicación;
  - bot: las usa solo con postulantes.
- Pedir una persona desde la lista o escribiéndolo.
- La salida al flujo normal (eventos, MENÚ) y el **modo flujo normal** por conversación.
- «Sin procesos activos» con el menú general.
- Corregir el texto del «último correo», aquí y en `contracts/integracion-ex-v1.md`.
- Migraciones `021_postulante_flujo_normal.sql` (bot) y `V40__faq_publico.sql` (CRM), y los tests
  (unit, integración y E2E).

**Queda fuera:**

- **Avisar por iniciativa propia cuando a alguien lo descartan o se cierra la vacante.** Va en una
  spec aparte coordinada con EX, porque pide avisos nuevos en el contrato, que EX los envíe y dos
  plantillas de Meta más. Hasta entonces, si la persona escribe ve lo que EX diga en su novedad, y
  tras `PROCESO_TERMINADO`, «sin procesos activos».
- Las llamadas a EX, sus campos y sus códigos de error: no cambian. Las plantillas de aviso tampoco.
- Guardar datos de los postulantes con la IA: para ellos, `datos` va siempre vacío. Lo suyo lo tiene
  EX.
- La bandeja y las métricas: siguen tratando estas conversaciones como de postulante (marca
  `postulante`). Ver «Dudas».

## Comportamiento esperado

### Términos

- **Postulante vigente:** un número con un vínculo `ACTIVO`, o con uno cerrado por
  `PROCESO_TERMINADO` hace menos de 30 días.
- **Texto normalizado:** el texto del turno en minúsculas, sin tildes, signos ni emojis, con los
  espacios colapsados.
- **Modo flujo normal:** la conversación tiene `flujo_normal_desde` con valor (punto 27).
- **Respuesta de la lista:** una entrada `interactive` cuyo `list_reply.id` (o `button_reply.id`)
  empieza por `postulante:`.

### El menú de postulante

1. **La lista.** Un `ContenidoInteractivo` con `button_text` «Ver opciones» y estas filas, en este
   orden:

   | `id` | `title` | `description` |
   |---|---|---|
   | `postulante:proceso` | 📋 Mi proceso | Cómo va tu postulación |
   | `postulante:eventos` | 📅 Eventos de RENASER | Talleres y eventos próximos |
   | `postulante:dudas` | ❓ Dudas del proceso | Preguntas frecuentes |
   | `postulante:persona` | 🙋 Hablar con alguien | Una persona del equipo te escribe |
   | `postulante:baja` | 🔕 Dejar de recibir | Ya no te enviaremos avisos por aquí |

   Los textos validan con `Fila` (título ≤ 24, descripción ≤ 72).
2. **Formato del cuerpo de las novedades** (WhatsApp interpreta `*negrita*`):

   ```
   *Tu proceso en RENASER* 💼

   📌 *{vacante}*
   {texto}

   📌 *{vacante 2}*
   {texto 2}

   Elige una opción en «Ver opciones» 👇
   ```

   Las novedades van en el orden de EX.
3. **Tope de 1024 caracteres.** Si el cuerpo no cabe, entran las novedades que quepan, en orden, y
   después la línea «Y {n} más: míralas en el portal, en «Mis procesos».», con «Y 1 más: mírala…» en
   singular. La primera novedad cabe siempre, porque con los límites del contrato un bloque no pasa
   de unos 370 caracteres.
4. **Dónde aparece la lista:**
   - **Novedades** (con al menos una): el cuerpo del punto 2. Reemplaza a `novedades_texto` y a
     `OTRAS_DUDAS`.
   - **Bienvenida al vincular:**

     ```
     ¡Hola, {nombre}! 👋 Ya estamos conectados.

     📌 *{vacante}*
     {texto}

     Te avisaremos por aquí cuando te toque hacer algo.

     Elige una opción en «Ver opciones» 👇
     ```

     Con el mismo tope del punto 3.
   - **EX no responde** (`SIN_EX`): «Ahora no podemos consultar tu proceso 😕. Inténtalo en unos
     minutos o revisa el portal, en «Mis procesos».», más la línea de elegir opción.
   - **No te entendí** (acción `OTRO`, punto 13): «No estoy seguro de haberte entendido 🤔. Elige una
     opción o escríbelo de otra forma.».
   - Los textos de rechazo que manda EX al vincular (`SIN_ANUNCIO`, `PROCESO_TERMINADO`,
     `BETA_APAGADA`) **no** llevan lista. Los avisos de EX tampoco.
5. **El texto del «último correo» desaparece.** `OTRAS_DUDAS` y la frase de `CIERRE_BIENVENIDA` sobre
   BAJA ya no se envían, porque la lista ofrece «Dudas», «Hablar con alguien» y «Dejar de recibir».
   `contracts/integracion-ex-v1.md` (la sección que describe los textos del bot) se actualiza al
   nuevo formato. Es solo descriptiva: no cambia ninguna llamada.
6. Todo mensaje con lista se registra como hoy (modelo `postulantes-v1`, o el de la IA si contestó la
   IA, punto 12). El texto plano que guarda `Propuesta.respuesta` es el mismo cuerpo.

### Qué hace cada opción de la lista

7. Una **respuesta de la lista** la atiende el paso de postulantes. No cede, aunque sea
   `interactive`, y no llama a la IA:
   - **`postulante:proceso`:** pide `/novedades` a EX y contesta como el punto 4 (vacía → punto 25;
     error → `SIN_EX`).
   - **`postulante:eventos`:** contesta **lo mismo que la opción «📅 Próximos eventos» del menú
     general**, reutilizando su función, y la conversación **entra** en modo flujo normal.
   - **`postulante:dudas`:** el punto 18.
   - **`postulante:persona`:** contesta `menu.PERSONA` («¡Claro! 🙋 Ya le aviso al equipo…») con
     `derivar=True` y motivo `postulante_pide_persona`. La conversación pasa a `PENDIENTE_HUMANO`
     como en el flujo general y no entra en modo flujo normal.
   - **`postulante:baja`:** se registra **igual que escribir BAJA**, en el mismo punto del ingreso
     donde hoy se reconoce `es_baja`: la misma supresión, el mismo aviso a EX y la misma
     confirmación.
8. Una respuesta de la lista llega también **desde un menú anterior** del historial: vale igual,
   esté o no la conversación en modo flujo normal (punto 23). Si el número ya no es postulante
   vigente, la fila se trata como texto libre en el flujo normal: la IA general la entiende por su
   título.

### Lo que escribe un postulante

9. Para un postulante vigente **sin espera vigente** y **fuera del modo flujo normal**, un texto
   libre se resuelve en este orden:
   1. **Baja escrita:** el ingreso la registra como hoy, y nada de esto corre.
   2. **Texto de salida** (punto 20): sale al flujo normal, sin IA.
   3. **Saludo simple** (`menu.es_saludo` sin palabra de salida: «hola», «buenas tardes»): acción
      `PROCESO`, sin IA.
   4. **El resto:** la IA de postulantes (punto 10).
10. **La IA de postulantes:**
    - Es una llamada al mismo modelo que el flujo general, por `Coordinador.responder_medido`, con
      instrucciones propias `INSTRUCCIONES_POSTULANTES`.
    - Lleva su propia versión (`postulantes-ia-v1`), registrada en `ejecucion_ia.config_version`, y
      gasta del mismo presupuesto mensual.
    - El modelo recibe el historial reciente (los mismos 12 mensajes), las entradas y **solo las
      publicaciones FAQ para postulantes** (punto 16).
    - **No recibe nada de EX:** ni vacantes ni novedades ni nombre.
11. **Acciones** de la IA de postulantes:
    - **`PROCESO`:** pregunta por su postulación, su proceso, su prueba, su resultado o «cómo voy».
    - **`DUDA`:** pregunta algo que una FAQ para postulantes responde. Sus IDs van en `fuentes`.
    - **`EVENTOS`:** quiere eventos, talleres, inscribirse o el menú de RENASER.
    - **`PERSONA`:** pide expresamente hablar con una persona, un asesor, alguien del equipo o una
      llamada.
    - **`BAJA`:** quiere dejar de recibir mensajes, pero no escribió BAJA tal cual.
    - **`CORTESIA`:** agradece, confirma, se despide o manda solo emojis.
    - **`OTRO`:** nada de lo anterior, o una duda sin FAQ que la responda.

    El validador fuerza `datos` vacío. Un `DUDA` con `fuentes` que no están entre las FAQ recibidas
    pasa a `OTRO`.
12. **Qué contesta cada acción.** El texto lo pone el código y queda registrado con el modelo de la
    IA:
    - **`PROCESO`:** como `postulante:proceso` (punto 7).
    - **`DUDA`:** la `respuesta` aprobada de esa FAQ, tal cual, como RESPONDER del flujo general.
      Si la respuesta más «\n\nElige una opción en «Ver opciones» 👇» cabe en 1024 caracteres, va con
      la lista; si no, en texto.
    - **`EVENTOS`:** como `postulante:eventos` (punto 7). Entra en modo flujo normal.
    - **`PERSONA`:** como `postulante:persona` (punto 7).
    - **`BAJA`:** «Para dejar de recibir avisos de tu proceso por aquí, escribe BAJA o elige «🔕 Dejar
      de recibir» en «Ver opciones».», con la lista.
    - **`CORTESIA`:** «¡Con gusto! 😊 Si necesitas algo más, escríbeme.», en texto.
    - **`OTRO`:** «No te entendí» con la lista (punto 4).
13. **Respaldo sin IA:** con `CONVERSATION_MODEL_MODE=disabled`, el presupuesto agotado, un error o
    un timeout del modelo, la acción se decide por palabras del texto normalizado:
    - `persona`, `asesor`, `asesora`, `alguien`, `humano`, `humana`, `operador`, `operadora`,
      `llamada`, `llamar` o «hablar con» → `PERSONA`;
    - un texto de salida → `EVENTOS`;
    - cualquier otro → `PROCESO`.

    El turno se registra con el motivo `ia_no_disponible`.
14. **Costo:** cada texto libre de un postulante que llega a la IA cuesta como uno del flujo general
    (~0,005 USD). Las respuestas de la lista y los saludos simples no llaman al modelo.

### Dudas frecuentes del proceso

15. **CRM:**
    - **Columna:** `crm.conocimiento_faq.publico text NOT NULL DEFAULT 'GENERAL'`, con
      `CHECK (publico IN ('GENERAL','POSTULANTES'))` (Flyway `V40__faq_publico.sql`). Las
      existentes quedan `GENERAL`.
    - **API:** `/api/admin/conocimiento/faq` acepta y devuelve `publico`, por defecto `GENERAL`,
      con las mismas reglas de idempotencia y revisión. Va al contrato `contracts/openapi-crm.yaml` y
      al cliente generado.
    - **Consola:** en Ajustes («Lo que el bot sabe en general»), cada pregunta tiene «Para quién»:
      «Todos» o «Postulantes de EX». La lista marca con una etiqueta las de postulantes y tiene un
      filtro «Postulantes».
16. **Publicación:**
    - `PublicacionesConversacion.faqs()` añade `"publico": "POSTULANTES"` al contenido de `faq:<id>`
      cuando corresponde. Con `GENERAL` no se añade nada: el contenido de las existentes no cambia y
      no se republican.
    - Cambiar «Para quién» sube la revisión y republica.
17. **Bot:**
    - La IA **general** (`para_el_modelo`) deja fuera las publicaciones con `publico =
      POSTULANTES`.
    - La IA de postulantes recibe **solo** esas.
    - Sin ninguna, la acción `DUDA` no puede elegirse y el modelo usa `OTRO`.
18. **`postulante:dudas`:**

    ```
    ❓ *Dudas frecuentes*

    Puedes preguntarme, por ejemplo:
    • {pregunta 1}
    • {pregunta 2}

    Escríbeme tu duda 👇
    ```

    - Lleva hasta 5 preguntas de las FAQ para postulantes, en orden de alta, con la lista. Con el tope
      de 1024, entran las que quepan.
    - Sin ninguna: «Escríbeme tu duda y te ayudo 👇. Si prefieres, elige «🙋 Hablar con alguien» en
      «Ver opciones».», con la lista.

### Ir a los eventos (salida al flujo normal)

19. Se sale al flujo normal con:
    - `postulante:eventos`;
    - la acción `EVENTOS`;
    - un texto de salida;
    - un botón o una respuesta interactiva **que no es de la lista** (los botones del menú general,
      como «📝 Inscribirme»);
    - un enlace de campaña (`atribucion_campana`);
    - «sin procesos activos» (punto 25).
20. **Texto de salida:** el texto normalizado cumple todo esto:
    - mide como mucho 60 caracteres;
    - contiene alguna de `menu`, `inicio`, `eventos` o `evento`;
    - el resto de sus palabras están en `menu.DISPARA`, en `menu.ACOMPANA` o en
      `{ver, los, sus, proximos, el, la, de, renaser}`.

    Ejemplos que sí: «MENÚ», «menu», «Hola, menú por favor», «eventos», «quiero ver los eventos»,
    «inicio». Ejemplos que no: «hola», «¿Cómo va mi postulación a Asistente de Eventos?».
21. **Qué contesta la salida:**
    - Con «menú» o «inicio», la bienvenida general con sus tres botones (`menu.bienvenida`).
    - Con «eventos»/«evento», `postulante:eventos` o `EVENTOS`, lo mismo que «📅 Próximos eventos».
    - Con un botón general o una campaña, el paso no contesta y el turno sigue como hoy.

    En todos los casos la conversación **entra** en modo flujo normal.
22. Entrar en el modo se aplica **en la misma transacción que completa el turno**, como
    `EfectosVinculo`, también cuando contesta otro paso. Si `Cola.completar` descarta el turno porque
    entró otro mensaje, no queda nada registrado. A un número que no es postulante vigente no se le
    lee ni se le escribe el modo.

### En el flujo normal

23. Mientras la conversación está en modo flujo normal, el paso **no contesta** y todos los mensajes
    siguen el flujo normal (menú, inscripción, IA general, pedir una persona del flujo general).
    Hay estas excepciones:
    - **Espera vigente** (EX volvió a anunciar el número): vincula y contesta la bienvenida (punto
      4). La conversación **sale** del modo.
    - **Texto de vuelta:** el texto normalizado contiene `postulacion` o `postulaciones` («¿Cómo va
      mi postulación?»). La conversación **sale** del modo y se resuelve como en el punto 9.
    - **Respuesta de la lista** (de un menú anterior): **sale** del modo y se atiende (punto 7). Con
      `postulante:eventos` vuelve a entrar.
    - **Texto de salida otra vez:** sigue en el modo y contesta el flujo normal.
24. **Aviso de EX.** Cuando `PostulantesEX.avisar` encola un envío para esa conversación (texto o
    plantilla), la conversación **sale** del modo en la misma transacción. Un aviso que se omite
    (tope diario, pausa, sin autorización) no lo cambia.

### Sin procesos activos

25. Cuando el paso iba a contestar `SIN_PROCESOS`, contesta en su lugar
    `menu._con_menu(SIN_PROCESOS, motivo)`: el mismo texto con los tres botones del menú general
    («📅 Próximos eventos · 📝 Inscribirme · 🙋 Una persona»). Pasa en dos casos:
    - EX devuelve la lista de novedades vacía;
    - el proceso terminó hace menos de 30 días.

    El mensaje se registra como hoy (`postulantes-v1`, `SIN_PROVEEDOR`) y la conversación **entra**
    en modo flujo normal. Pasados los 30 días tras `PROCESO_TERMINADO`, el paso deja de actuar, como
    hoy.
26. Como el modo queda puesto, el siguiente mensaje ya no recibe «sin procesos activos» y sigue el
    flujo normal. Si vuelve a mencionar su postulación, recibe otra vez el aviso con el menú.

### Datos

27. **Columna nueva** `conversacion.flujo_normal_desde timestamptz NULL` (bot):
    - **`NULL`:** modo postulación. Es lo de hoy y el valor de todas las conversaciones existentes.
    - **Con valor:** el instante en que entró en el flujo normal.
    - **Se pone** en los casos del punto 19.
    - **Se pone a `NULL`** en los casos de los puntos 23 (espera, vuelta y lista) y 24.
    - Si el borrado por persona o la retención eliminan la conversación, la columna se va con ella.
28. **`estado_turno`** devuelve también `flujo_normal` (bool) en la misma lectura, sin consultas
    adicionales para los números que no son postulantes.

### Lo que no cambia

29. Con `CONVERSATION_EX_MODE=disabled`, el paso no existe y nada de esto actúa. La columna
    `publico` y su campo en la consola sí existen, pero sin postulantes no se usan.
30. La baja escrita y su aviso a EX funcionan igual, también en el modo flujo normal.
31. Siguen igual:
    - el orden de `Turnos.una_vez`;
    - los medios (audio y sticker → `menu.medio_sin_texto`);
    - la pausa, la atención humana y la supresión.

    El paso sigue sin correr con la conversación en pausa, suprimida o atendida por una persona.
    Cuando el equipo la devuelve al bot, vuelve el modo que tenía.
32. La IA general y sus acciones no cambian, salvo que deja fuera las FAQ para postulantes.

## Criterios de aceptación

- **AC-01:** Dado un vinculado con dos novedades, cuando escribe «hola», entonces recibe el cuerpo del
  punto 2 (vacantes en negrita) con la lista «Ver opciones» de cinco filas, y no se llama al modelo.
- **AC-02:** Dadas 8 novedades de 360 caracteres, la respuesta no pasa de 1024 caracteres, incluye
  las que caben en orden y termina con «Y {n} más: míralas en el portal…».
- **AC-03:** Ninguna respuesta del paso contiene «último correo».
- **AC-04:** Dado un vinculado, cuando elige «🙋 Hablar con alguien», o escribe «quiero hablar con una
  persona» (con la IA) o «me pasas con un asesor» (sin IA), entonces recibe `menu.PERSONA`, la
  conversación queda `PENDIENTE_HUMANO` y aparece en «Esperan a una persona» de la Bandeja.
- **AC-05:** Dado un vinculado, cuando elige «📅 Eventos de RENASER» o escribe «¿qué talleres
  tienen?», entonces recibe lo mismo que «📅 Próximos eventos» y la conversación entra en modo flujo
  normal.
- **AC-06:** Dado un vinculado que entró en el modo y pulsa «📝 Inscribirme» con eventos abiertos,
  cuando responde con texto lo que pide la inscripción, entonces ninguno de esos textos recibe
  novedades y la inscripción se completa.
- **AC-07:** Dada una FAQ para postulantes «¿Cuánto tarda el proceso?», cuando un vinculado escribe
  «en cuánto tiempo me responden», entonces recibe la respuesta aprobada tal cual. Una persona que no
  es postulante y pregunta lo mismo no recibe esa respuesta de la IA general.
- **AC-08:** Dado un vinculado, cuando elige «❓ Dudas del proceso», entonces recibe hasta 5 preguntas
  de ejemplo de las FAQ para postulantes, o el texto sin FAQ si no hay ninguna, con la lista.
- **AC-09:** Dado un vinculado, cuando elige «🔕 Dejar de recibir», entonces queda la misma baja que al
  escribir BAJA, con su aviso a EX.
- **AC-10:** Dado el modelo apagado o sin presupuesto, cuando un vinculado escribe «hablar con
  alguien», entonces recibe `PERSONA`. Con «¿cómo voy?» recibe sus novedades. El turno queda con el
  motivo `ia_no_disponible`.
- **AC-11:** Dado un vinculado en el modo, cuando escribe «¿Cómo va mi postulación?» o elige
  «📋 Mi proceso» de un menú anterior, entonces recibe sus novedades y sale del modo.
- **AC-12:** Dado un vinculado en el modo, cuando EX manda un aviso que se envía, entonces sale del
  modo. Si el aviso se omite, sigue en el modo.
- **AC-13:** Dado un número en el modo con una espera vigente nueva, cuando escribe, entonces se
  vincula, recibe la bienvenida con la lista y sale del modo.
- **AC-14:** Dado un vinculado al que EX devuelve las novedades vacías, o con el proceso terminado
  hace menos de 30 días, entonces recibe «No tienes procesos activos…» con los tres botones del
  menú general y entra en el modo.
- **AC-15:** Dado un número que no es postulante vigente, entonces «MENÚ», los botones, las campañas
  y la IA general se comportan como hoy, y no se escribe `flujo_normal_desde`.
- **AC-16:** Dado que entra otro mensaje y `Cola.completar` descarta el turno, entonces no queda el
  modo registrado por ese turno.
- **AC-17:** En la consola, una pregunta marcada «Postulantes de EX» se guarda con `publico =
  POSTULANTES`, se ve con su etiqueta y llega al bot con `"publico": "POSTULANTES"`. Las existentes
  siguen `GENERAL` y no se republican.
- **AC-18:** Con `CONVERSATION_EX_MODE=disabled`, el bot se comporta como hoy.
- **AC-19:** Las migraciones 021 (bot) y V40 (CRM) son aditivas. Con las conversaciones existentes
  (`NULL`), los postulantes siguen en modo postulación.

## Casos límite y errores

- **El título de una vacante contiene «eventos».** Un texto largo con ese título no es texto de
  salida (punto 20). Lo decide la IA, y sin IA recibe novedades.
- **Un evento cuyo nombre contiene «postulación».** En el modo, un texto con esa palabra devuelve a
  modo postulación. Es aceptable; para volver al flujo normal, basta con elegir eventos o escribir
  MENÚ.
- **Un aviso de EX a mitad de una inscripción.** Saca del modo. La persona puede elegir eventos y
  seguir. El aviso de EX tiene prioridad.
- **Varias entradas en un turno.** Gana, en orden: baja, respuesta de la lista, espera vigente, texto
  de vuelta, salida y, por último, la IA, que ve todas las entradas.
- **EX caído:**
  - En el modo no se llama a EX.
  - Fuera del modo, `PROCESO` contesta `SIN_EX` con la lista. Así puede pedir una persona o ir a
    eventos aunque EX no responda.
- **La IA devuelve `PROCESO` y EX tarda:** el turno respeta el timeout de EX de la spec 007 y
  contesta `SIN_EX`.
- **Una respuesta de la lista de otra persona** (un reenvío no puede producir un `list_reply`): no
  aplica; WhatsApp solo manda la elección de quien tocó.
- **Lista en un número que ya no es postulante:** punto 8.

## Datos y compatibilidad

- **`conversation-service/migrations/021_postulante_flujo_normal.sql`:**
  `ALTER TABLE conversacion ADD COLUMN flujo_normal_desde timestamptz NULL;`
  - Es aditiva y sin backfill.
  - `postgres.py` (`listo()`) pide la 021.
- **`src/main/resources/db/migration/V40__faq_publico.sql`:**
  `ALTER TABLE crm.conocimiento_faq ADD COLUMN publico text NOT NULL DEFAULT 'GENERAL' CHECK (publico IN ('GENERAL','POSTULANTES'));`
- **Contratos:**
  - `contracts/openapi-crm.yaml` (campo `publico` en los esquemas de FAQ) y el cliente regenerado;
  - `contracts/integracion-ex-v1.md` (descripción de los textos del bot).
- **Sin variables nuevas.**
- **Despliegue:**
  - el CRM se despliega solo al fusionar;
  - el bot, con `encender-chatbot.sh actualizar`.
  - Orden: primero el CRM (V40), después el bot, que entiende la publicación con o sin `publico`.

## Verificación

- **Unit:**
  - el cuerpo con formato y el tope de 1024, con 1, 3 y 8 novedades y con textos al máximo;
  - las filas validan con `Fila`;
  - la detección del texto de salida y del texto de vuelta, con los ejemplos del punto 20;
  - el validador de la IA de postulantes (`datos` vacío; `DUDA` con fuentes ajenas pasa a `OTRO`);
  - el respaldo por palabras (punto 13);
  - los textos fijos de cada acción y que ninguno contiene «último correo».
- **Integración** (EX simulado y modelo falso):
  - cada fila de la lista;
  - cada acción de la IA;
  - persona → `PENDIENTE_HUMANO`;
  - baja por la lista igual que la escrita;
  - FAQ para postulantes solo en su IA;
  - entrar y salir del modo por cada caso;
  - el turno descartado no deja el modo;
  - los números que no son postulantes no cambian;
  - el modelo apagado usa el respaldo.
- **CRM:**
  - IT de la API de FAQ con `publico`;
  - `PublicacionesConversacion` añade el campo solo para `POSTULANTES` y no republica las
    existentes;
  - prueba de la consola de Ajustes.
- **E2E** (`e2e/playwright/tests/postulantes-recorrido.spec.ts` o un archivo nuevo):
  - un vinculado recibe la lista;
  - elige eventos;
  - pulsa «📝 Inscribirme» y completa la inscripción con texto;
  - escribe «mi postulación» y recibe novedades;
  - elige «🙋 Hablar con alguien» y la conversación aparece en «Esperan a una persona».
- **QA visual:**
  - en la Bandeja (vista «Postulantes»), el historial muestra la lista, la inscripción, la vuelta a
    las novedades y la derivación;
  - en Ajustes, una FAQ «Postulantes de EX» con su etiqueta.

## Dependencias y dudas

- **Base:** `main` con las specs 011 (consola única), 012 (recorridos por campaña) y 013 (grupos de WhatsApp)
  fusionadas (`4e6619e` o posterior). Los botones de recorridos y grupos no empiezan por `postulante:`, así que
  cuentan como «botón general» (punto 19).
- **Avisar al equipo de EX:** su copia de la descripción de los textos del bot
  (`specs/novedades-por-whatsapp.md` en su repositorio) debe actualizarse. Las llamadas no cambian.
- **Avisos de descarte o cierre de vacante:** spec aparte con EX. Esa spec define los tipos de aviso
  nuevos, sus plantillas y el texto. Hay que cuidar cómo se dice un «no continúas».
- **Duda para revisar:** las conversaciones con la marca `postulante` siguen ocultas por defecto en
  la Bandeja mientras las atiende el bot (se ven en «Postulantes» o cuando esperan a una persona) y
  fuera de las métricas, aunque usen el flujo normal (por ejemplo, una inscripción a un evento). Esta
  spec no lo cambia.
