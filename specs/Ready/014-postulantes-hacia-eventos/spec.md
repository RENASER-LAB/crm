# Postulantes: vacantes, etapas, resultados y eventos por WhatsApp

Estado: lista para implementar

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

## Objetivo

Que un postulante de EX ya vinculado tenga por WhatsApp un **menú propio, legible y fácil de
tocar** para conocer la vacante, entender su procedimiento y etapa, saber qué le toca hacer y
recibir el resultado de su postulación. También debe poder resolver dudas, hablar con una persona,
ir a los eventos de RENASER o dejar de recibir avisos. El bot debe entender lo que escribe con sus
palabras, responder sobre la postulación correcta y dejarle terminar lo que empiece en el resto
del bot.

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
   de lista** «Ver opciones»: 📋 Mi proceso · 💼 Sobre la vacante · 🧭 Etapas del proceso ·
   📅 Eventos de RENASER · ❓ Dudas del proceso · 🙋 Hablar con alguien · 🔕 Dejar de recibir.
2. Lo que escribe lo **entiende la IA** (DeepSeek, la misma del flujo general) dentro de un juego
   cerrado de acciones de postulante. Puede consultar el contexto autorizado de EX para seleccionar
   la información solicitada. El código compone el mensaje con hechos de EX y explicaciones
   aprobadas, sin inventar condiciones ni resultados.
3. El equipo escribe en la consola las **dudas frecuentes del proceso**, y el bot las contesta solo
   a postulantes.
4. **Pedir una persona** (por la lista o escribiéndolo) lo pasa al equipo: aparece en «Esperan a
   una persona» de la Bandeja.
5. Elegir **eventos** (o escribir MENÚ) lo lleva al flujo normal y **lo deja ahí** hasta que vuelva
   a su proceso. Así puede terminar una inscripción.
6. EX aporta información de la vacante, el procedimiento publicado, la etapa actual, la siguiente
   acción y el resultado. El bot responde a la pregunta concreta con mensajes breves, negritas,
   espacios y listas, en lugar de repetir siempre todas las novedades.
7. Si la postulación finalizó, fue descartada o se cerró la vacante, el bot lo explica con los
   hechos confirmados por EX y envía el aviso correspondiente cuando existe autorización.
   Cerrar la convocatoria no termina por sí solo una postulación que sigue activa.
   Sin procesos activos, ofrece además el menú general (eventos, inscripción, una persona).

Nada cambia para quien no es postulante, ni con la integración de EX apagada.

## Contexto

**Ampliación solicitada el 16/10/2026:** el dueño pide más información de cada vacante y de su
procedimiento/etapa, respuestas más naturales y legibles, y comunicación del fin del proceso y del
descarte. Esto incorpora al alcance los avisos finales, que el borrador anterior dejaba para otra
spec, y requiere ampliar la integración con EX. La estructura principal de este documento es
[la plantilla instalada por el harness](../../plantilla-spec.md).

**Separación confirmada el 17/10/2026:** las mejoras de vacantes, selección y resultados son solo
para postulantes de EX. Las reglas y respuestas del flujo de eventos se conservan, también cuando
un postulante lo elige. Un aviso o una espera de EX no cambia por sí solo la conversación de
eventos a postulación ni interrumpe una inscripción en curso.

**Spec complementaria de EX del 17/10/2026:**
[Contexto de vacantes y resultados por WhatsApp](../../../../Backend-EX/specs/contexto-y-resultados-por-whatsapp.md)
define la consulta segura de datos y los eventos que requiere esta mejora. EX conserva separados
el estado de la convocatoria y el resultado de cada postulación. Esa spec solo cambia su backend;
la presentación del chat y el pequeño ajuste de preguntas frecuentes del CRM pertenecen a esta.
El contrato entre ambos lados es único y está en esta spec, sección
[«Contrato EX v2»](#contrato-ex-v2); la spec de EX remite a él.

**Decisiones del 17/10/2026:** el contrato v2 se escribe en esta spec; «Ver cómo ingresar» es un
botón de respuesta rápida; las plantillas de avisos finales fuera de ventana quedan para otra spec;
no hay maqueta: la referencia visual son los textos de esta spec y los componentes existentes.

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
  - Hoy una novedad contiene solo `vacante`, `titulo` y `texto`. No hay ficha de la vacante,
    procedimiento ni etapa estructurada; `titulo` se usa en el registro.
  - Los avisos actuales solo admiten `PRUEBA_DISPONIBLE` y `POSTULACION_AVANZA`.
    `PROCESO_TERMINADO` cierra el vínculo, sin distinguir un descarte de un cierre de vacante.
    Esta spec define el comportamiento ampliado; todavía no modifica ese contrato vigente.
- **«Lo que el bot sabe en general» (spec 011):**
  - se guarda en `crm.conocimiento_faq` (pregunta, palabras, respuesta), se edita en Ajustes de la
    consola y viaja al bot como publicación `faq:<id>`;
  - CRM: `conocimiento/*`, `conversationclient/PublicacionesConversacion.faqs()` y
    `crm-ui` `features/ajustes` (faq-bot).
- **Numeración de migraciones:** `021_portero_redes.sql` y `V40__redes_automatizaciones.sql`
  ya existen. Los números 021 y V40 que reservaba este borrador no están disponibles; las nuevas
  migraciones deben tomar los siguientes números libres al implementar.
- **La baja escrita** se reconoce en el ingreso (`infraestructura/postgres.py`, `es_baja`), que
  también avisa a EX.

## Alcance

**Incluye:**

- El menú de postulante (lista) y el nuevo formato de bienvenida, novedades y «EX no responde».
- La IA para postulantes, con selección de información autorizada de EX, mensajes compuestos
  con textos aprobados y respaldo sin modelo.
- La ficha publicada de la vacante: descripción, funciones, requisitos, ubicación, modalidad,
  horario, condiciones y beneficios, únicamente en los campos que EX publique para postulantes.
- El procedimiento y sus etapas públicas, la etapa actual y la siguiente acción pendiente,
  con instrucciones, enlaces y plazos cuando EX los proporcione.
- La selección de postulación cuando la persona tenga varias, sin mezclar información.
- La consulta y los avisos de resultado (contratación, no continúa, postulación cerrada) y de
  convocatoria cerrada, conservando la diferencia entre ellos. Los avisos salen como texto dentro
  de la ventana de 24 h; fuera de ella quedan omitidos con su motivo (ver «Queda fuera»).
- Las dudas frecuentes para postulantes:
  - CRM: columna, API, consola y publicación;
  - bot: las usa solo con postulantes.
- Pedir una persona desde la lista o escribiéndolo.
- La salida al flujo normal (eventos, MENÚ) y el **modo flujo normal** por conversación.
- «Sin procesos activos» con el menú general.
- Corregir el texto del «último correo», aquí y en `contracts/integracion-ex-v1.md`.
- El lado del bot del contrato EX v2: cliente de `/api/v2/integraciones/whatsapp/contexto`,
  receptor `POST /v1/ex/resultados`, su EX simulado y el interruptor `CONVERSATION_EX_VERSION`.
  El lado de EX lo implementa su spec complementaria.
- Las migraciones aditivas del bot y CRM, y los tests (unit, integración y E2E).

**Queda fuera:**

- Decidir quién avanza, descartar, contratar o cambiar etapas desde el chatbot. EX conserva esas
  decisiones y sus datos.
- Mostrar notas internas del reclutador, puntuaciones privadas, comparaciones con otras personas
  o motivos de descarte que EX no haya autorizado para comunicar al postulante.
- Inventar salarios, fechas de respuesta, entrevistas, ofertas o razones del resultado.
- Buscar otras vacantes, postular o editar una postulación desde WhatsApp; el alcance informativo
  se limita a los procesos vinculados a ese número y sus resultados consultables.
- Guardar datos de los postulantes con la IA: para ellos, `datos` va siempre vacío. Lo suyo lo tiene
  EX.
- La bandeja y las métricas: siguen tratando estas conversaciones como de postulante (marca
  `postulante`): ocultas por defecto mientras las atiende el bot (se ven en «Postulantes» o cuando
  esperan a una persona) y fuera de las métricas, aunque usen el flujo normal.
- **Trabajo pendiente para otra spec:** crear, tramitar y registrar las plantillas de WhatsApp de
  los avisos finales para enviarlos fuera de la ventana de 24 h. Hasta entonces, un aviso final
  fuera de ventana queda `OMITIDO` con motivo `sin_plantilla`, sin texto libre.
- Implementar el lado de EX del contrato v2 (spec complementaria en `Backend-EX`).

## Comportamiento esperado

### Términos

- **Postulante vigente:** un número con un vínculo `ACTIVO`, con un resultado consultable, o con
  un vínculo legado cerrado por `PROCESO_TERMINADO` hace menos de 30 días.
- **Resultado consultable:** un resultado terminal confirmado por EX y asociado a una postulación
  propia, conservado durante el plazo definido para esta consulta (por defecto, los mismos
  30 días). Consultarlo no reactiva el proceso ni una autorización de envío revocada.
- **Contexto autorizado de EX:** ficha publicada, procedimiento público y situación de la
  postulación propia, con sus referencias, revisión y fecha de actualización. No incluye datos
  internos de selección. Los puntos 33–38 definen su uso.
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
   | `postulante:vacante` | 💼 Sobre la vacante | Funciones, requisitos y condiciones |
   | `postulante:etapas` | 🧭 Etapas del proceso | Qué sigue y qué te toca hacer |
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
   - **Formato de los avisos de EX** (`PRUEBA_DISPONIBLE`, `POSTULACION_AVANZA`): su `texto` lo
     compone EX y su nuevo formato (negritas, saltos de línea y el enlace a «Mis procesos») lo
     define la spec de EX. El bot lo envía tal cual dentro de la ventana, sin quitar `*` ni saltos
     de línea. Las plantillas de fuera de ventana no cambian.
5. **El texto del «último correo» desaparece.** `OTRAS_DUDAS` y la frase de `CIERRE_BIENVENIDA` sobre
   BAJA ya no se envían, porque la lista ofrece «Dudas», «Hablar con alguien» y «Dejar de recibir».
   `contracts/integracion-ex-v1.md` (la sección que describe los textos del bot) se actualiza al
   nuevo formato. Es solo descriptiva: no cambia ninguna llamada.
6. Todo mensaje con lista se registra como hoy (modelo `postulantes-v1`, o el de la IA si contestó la
   IA, punto 12). El texto plano que guarda `Propuesta.respuesta` es el mismo cuerpo.

### Qué hace cada opción de la lista

7. Una **respuesta de la lista** la atiende el paso de postulantes. No cede, aunque sea
   `interactive`, y no llama a la IA:
   - **`postulante:proceso`:** con `CONVERSATION_EX_VERSION=1` pide `/novedades` a EX; con `2`,
     el listado de `/contexto` (C-3). Contesta como el punto 4 (vacía → punto 25; error →
     `SIN_EX`). Con v2 muestra por postulación su situación, y la etapa y siguiente acción de la
     seleccionada; si hay un resultado consultable, lo explica antes del aviso de procesos activos.
   - **`postulante:vacante`:** selecciona la postulación (punto 34) y presenta su información
     publicada (punto 36).
   - **`postulante:etapas`:** selecciona la postulación y explica el procedimiento, su etapa y
     próximos pasos (punto 37).
   - **`postulante:eventos`:** contesta **lo mismo que la opción «📅 Próximos eventos» del menú
     general**, reutilizando su función, y la conversación **entra** en modo flujo normal.
   - **`postulante:dudas`:** el punto 18.
   - **`postulante:persona`:** contesta `menu.PERSONA` («¡Claro! 🙋 Ya le aviso al equipo…») con
     `derivar=True` y motivo `postulante_pide_persona`. La conversación pasa a `PENDIENTE_HUMANO`
     como en el flujo general y no entra en modo flujo normal.
   - **`postulante:baja`:** se registra **igual que escribir BAJA**, en el mismo punto del ingreso
     donde hoy se reconoce `es_baja`: la misma supresión, el mismo aviso a EX y la misma
     confirmación.
   - **`postulante:sel:<postulacionRef>`:** fila de la lista de selección (punto 34). Vuelve a
     consultar `/contexto` con esa referencia y responde la pregunta pendiente. Si EX contesta
     `SIN_ACCESO`, borra la selección y responde «Esa postulación ya no está disponible por aquí.»
     con la lista, sin mostrar datos.
   - **`postulante:mas`:** continúa la respuesta pendiente («Ver más», punto 35) de la
     postulación seleccionada. Sin continuación vigente, actúa como `postulante:proceso`.
   - **`postulante:ingresar`:** el botón «Ver cómo ingresar» (punto 37) de la postulación
     seleccionada. Contesta, en texto, con el enlace que se abre con un toque:

     ```
     *Cómo ingresar a tu prueba* 🔐

     👉 {accion.enlace}

     {accion.ingreso}

     Abrir el enlace no inicia la prueba: empieza solo cuando tú la comiences en el portal.
     ```

     El enlace lleva a «Mis procesos» del portal; si la persona no tiene sesión abierta, el
     portal le pide su correo y contraseña de siempre. No inicia la prueba ni avisa a EX de nada:
     es una consulta más de `/contexto`.

   **Botones de respuesta rápida.** Las respuestas informativas pueden llevar, en lugar de la
   lista, hasta 3 botones (`button_reply`, título ≤ 20) que envían la petición con un toque:
   «Ver cómo ingresar» (`postulante:ingresar`), «Ver más» (`postulante:mas`), «Ver etapas»
   (`postulante:etapas`), «Mi proceso» (`postulante:proceso`) y «Hablar con alguien»
   (`postulante:persona`). Se atienden igual que las filas de la lista. «Ver cómo ingresar» solo
   aparece con una acción `HABILITADA` o `EN_CURSO`; «Ver más», solo con continuación pendiente.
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
    - El modelo recibe el historial reciente (los mismos 12 mensajes), las entradas y las
      publicaciones FAQ para postulantes (punto 16).
    - Para responder sobre una vacante, etapa o resultado, puede recibir el contexto autorizado
      de EX de las postulaciones propias. El servicio consulta EX mediante el contrato ampliado;
      la IA no tiene acceso libre a su base ni a postulaciones ajenas.
    - Las referencias y campos seleccionados se validan contra esa consulta. Lo que la persona
      escribió o un mensaje antiguo no confirma la etapa, el resultado ni la vigencia actual.
    - Si una pregunta combina temas («¿qué horario tiene la vacante y en qué etapa voy?»), se
      seleccionan ambos y se responde cada uno en su propio bloque, sobre la misma postulación.
11. **Acciones** de la IA de postulantes:
    - **`PROCESO`:** consulta general de sus novedades, como «¿cómo voy?». Las preguntas concretas
      sobre condiciones, significado de etapas o resultado se resuelven con las acciones siguientes.
    - **`DUDA`:** pregunta algo que una FAQ para postulantes responde. Sus IDs van en `fuentes`.
    - **`VACANTE`:** pregunta por funciones, requisitos, condiciones u otro dato publicado de
      su vacante. Selecciona los campos solicitados y la postulación de origen.
    - **`ETAPA`:** pregunta qué significa una etapa, cómo es el procedimiento, qué sigue o qué
      debe hacer. Selecciona los hechos de EX y las explicaciones aprobadas correspondientes.
    - **`RESULTADO`:** pregunta si terminó, si continúa o si fue descartado. Usa exclusivamente
      el resultado confirmado por EX; no lo deduce de la ausencia de novedades.
    - **`ACLARAR`:** necesita identificar a cuál postulación se refiere (punto 34).
    - **`EVENTOS`:** quiere eventos, talleres, inscribirse o el menú de RENASER.
    - **`PERSONA`:** pide expresamente hablar con una persona, un asesor, alguien del equipo o una
      llamada.
    - **`BAJA`:** quiere dejar de recibir mensajes, pero no escribió BAJA tal cual.
    - **`CORTESIA`:** agradece, confirma, se despide o manda solo emojis.
    - **`OTRO`:** nada de lo anterior. Una pregunta identificada con un dato ausente se responde
      como dato no disponible (punto 35), sin tratarla como un mensaje incomprensible.

    El validador fuerza `datos` vacío. Un `DUDA` con `fuentes` que no están entre las FAQ recibidas
    pasa a `OTRO`. Las acciones informativas solo pueden seleccionar postulaciones y campos de
    EX recibidos para ese número; no cambian datos del postulante.
12. **Qué contesta cada acción.** El texto lo pone el código y queda registrado con el modelo de la
    IA:
    - **`PROCESO`:** como `postulante:proceso` (punto 7).
    - **`DUDA`:** la `respuesta` aprobada de esa FAQ, tal cual, como RESPONDER del flujo general.
      Si la respuesta más «\n\nElige una opción en «Ver opciones» 👇» cabe en 1024 caracteres, va con
      la lista; si no, en texto.
    - **`VACANTE`, `ETAPA` y `RESULTADO`:** el código compone una respuesta a lo preguntado con
      los campos de EX seleccionados y textos aprobados, según los puntos 35–38. No sustituye la
      respuesta por la lista completa de novedades.
    - **`ACLARAR`:** pregunta «¿Sobre cuál de tus postulaciones quieres saber?» y ofrece las
      opciones propias, según el punto 34.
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
    - una selección informativa de la lista, o su continuación pendiente, se resuelve con EX y
      textos aprobados sin necesitar el modelo;
    - cualquier otro → `PROCESO`.

    El turno se registra con el motivo `ia_no_disponible`.
14. **Consumo:** las llamadas usan el mismo modelo, medición y presupuesto del flujo general.
    Las respuestas de la lista y los saludos simples no llaman al modelo. El contexto ampliado
    debe incluir solo los datos necesarios; su consumo real se mide, sin asumir el costo anterior
    por turno como una tarifa garantizada.

### Dudas frecuentes del proceso

15. **CRM:**
    - **Columna:** `crm.conocimiento_faq.publico text NOT NULL DEFAULT 'GENERAL'`, con
      `CHECK (publico IN ('GENERAL','POSTULANTES'))` (migración Flyway aditiva). Las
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
    - Sin ninguna, la acción `DUDA` no puede elegirse. Las acciones que consultan hechos de EX
      siguen disponibles cuando existe el contexto ampliado.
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
    Solo una petición explícita de la persona devuelve la conversación a postulación:
    - **Texto de vuelta:** pide consultar su postulación o vacante de EX («¿Cómo va mi
      postulación?», «¿qué sueldo ofrece mi vacante?», «¿me descartaron de la postulación?»).
      La conversación **sale** del modo y se resuelve como en el punto 9; si hay una espera
      vigente, se atiende primero la vinculación necesaria para esa consulta explícita.
      La mera aparición de «postulación», «etapa» o «resultado» en un mensaje o título de evento
      no basta: se respeta el contexto del trámite de eventos en curso.
    - **Respuesta de la lista** (de un menú anterior): **sale** del modo y se atiende (punto 7). Con
      `postulante:eventos` vuelve a entrar.
    - **Texto de salida otra vez:** sigue en el modo y contesta el flujo normal.
    Una espera nueva de EX se conserva con su caducidad, sin consumir como vinculación el nombre,
    consentimiento u otra respuesta de la inscripción al evento y sin enviar una bienvenida de
    postulación en medio de ese trámite.
24. **Aviso de EX.** Un aviso, avance o resultado de EX se registra y despacha conforme a sus
    reglas, sin cambiar `flujo_normal_desde` ni reiniciar el trámite de eventos. Si la persona
    estaba inscribiéndose, su siguiente respuesta sigue en ese trámite. Un aviso enviado, omitido
    o recibido mientras se procesa el turno no activa por sí solo el modo postulación.

### Sin procesos activos

25. Cuando el paso iba a contestar `SIN_PROCESOS`, contesta en su lugar
    `menu._con_menu(SIN_PROCESOS, motivo)`: el mismo texto con los tres botones del menú general
    («📅 Próximos eventos · 📝 Inscribirme · 🙋 Una persona»). Pasa en dos casos:
    - EX devuelve la lista de novedades vacía;
    - el proceso terminó hace menos de 30 días.

    Si existe un resultado consultable, antes del menú explica ese resultado, la vacante a la
    que corresponde y su fecha, según el punto 38. Una lista vacía o un cierre legado sin motivo
    público no permiten afirmar que fue descartado.

    El mensaje se registra como hoy (`postulantes-v1`, `SIN_PROVEEDOR`) y la conversación **entra**
    en modo flujo normal. Pasados los 30 días tras `PROCESO_TERMINADO`, el paso deja de actuar, como
    hoy.
26. Como el modo queda puesto, el siguiente mensaje ya no recibe «sin procesos activos» y sigue el
    flujo normal. Si vuelve a mencionar su postulación, recibe otra vez el aviso con el menú.

### Datos

27. **Modo persistente** `conversacion.flujo_normal_desde timestamptz NULL` (bot):
    - **`NULL`:** modo postulación. Es lo de hoy y el valor de todas las conversaciones existentes.
    - **Con valor:** el instante en que entró en el flujo normal.
    - **Se pone** en los casos del punto 19.
    - **Se pone a `NULL`** cuando la persona vuelve explícitamente a postulación mediante el
      texto o la lista del punto 23. Un aviso o una espera de EX no lo cambia.
    - Si el borrado por persona o la retención eliminan la conversación, la columna se va con ella.
28. **`estado_turno`** devuelve también `flujo_normal` (bool) en la misma lectura, sin consultas
    adicionales para los números que no son postulantes.
    La selección pendiente, su pregunta y la continuación «Ver más» se guardan como contexto de
    esa conversación y se completan o descartan junto con el turno, como el cambio de modo.
    Un turno invalidado por un mensaje nuevo no deja una selección o resultado de respuesta parcial.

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
    Las FAQ existentes siguen siendo generales. El conocimiento y las instrucciones de vacantes,
    etapas y resultados no se incorporan al contexto de la IA de eventos. El catálogo de eventos,
    los recorridos por campaña, la inscripción y la entrega de entradas conservan sus reglas.

### Información de EX para responder

33. **Fuente y datos necesarios.** EX conserva la autoridad de vacantes, postulaciones, etapas y
    resultados. La integración ampliada (contrato v2, sección «Contrato EX v2») proporciona,
    para cada postulación vinculada:

    | Información | Contenido que el bot puede utilizar |
    |---|---|
    | Identificación | Referencia de la postulación y de la vacante, título y datos públicos que permitan distinguirla |
    | Ficha publicada | Descripción, funciones, requisitos, ubicación, modalidad, horario y remuneración publicables; tipo de contrato y beneficios solo si existe una fuente pública |
    | Procedimiento | Etapas públicas de ese proceso, su orden y una explicación aprobada de cada una |
    | Situación actual | Etapa actual, estado independiente de la convocatoria y sus fechas de actualización |
    | Siguiente acción | Qué debe hacer el postulante, instrucciones, enlace y fecha límite, cuando existan |
    | Resultado | Estado confirmado, fecha y explicación autorizada para comunicar al postulante |
    | Vigencia | Fuente, revisión y fecha de actualización de los datos |

    No todos los campos de una ficha tienen que estar publicados. EX debe distinguir un campo
    ausente de «no aplica» o «aún no se ha definido»; el bot conserva esa diferencia al contestar.
    Una remuneración oculta no se entrega al modelo ni se revela desde una consulta anterior.
    Pedir un dato sin fuente pública no exige crear campos o pantallas en EX para completarlo.
    Los nombres de etapas y los plazos son los de ese proceso en EX, no una secuencia universal
    inventada por el bot. Si una FAQ general contradice un hecho vigente de la postulación, se usa
    el hecho de EX y se registra la contradicción para revisión.

34. **Elegir la postulación correcta.**
    - Con una sola postulación consultable, la utiliza y nombra la vacante en la respuesta.
    - Con varias, usa la referencia seleccionada por la persona o una mención inequívoca de la
      vacante en su pregunta. Si queda ambigüedad, pregunta cuál antes de dar datos específicos.
    - La lista muestra solo postulaciones propias, con título y un dato público que las distinga
      cuando los títulos coincidan. Las opciones usan referencias validadas por el servicio, sin
      aceptar una referencia ajena escrita en el chat.
    - La pregunta pendiente se conserva: tras elegir una vacante, responde lo que había preguntado,
      sin obligar a escribirlo otra vez. «¿Y el horario?» mantiene esa postulación como contexto
      hasta que elija otra o salga al flujo normal.
    - La selección se valida de nuevo al consultar; caduca al salir al flujo normal, al perder
      acceso a esa postulación o al borrar la conversación. Elegir otra postulación reemplaza la
      selección anterior sin mezclar etapa, condiciones ni resultado.
    - La lista de selección usa filas `postulante:sel:<postulacionRef>` con el título de la
      vacante (recortado a 24) y `distintivo` como descripción. EX pagina de 9 en 9 (C-3), de modo
      que la décima fila es «Ver más» (`postulante:mas`) cuando hay `cursor`.

35. **Responder con claridad.**
    - Primero contesta la pregunta; después ofrece una acción útil («Ver etapas», «Mi proceso» o
      «Hablar con alguien»). No repite el menú completo ni todas las novedades en cada respuesta.
    - Utiliza español sencillo, frases cortas, el nombre de la vacante en negrita y bloques
      separados. Los emojis sirven como señal puntual, sin decorar cada frase.
    - Para una pregunta concreta muestra solo los campos necesarios. «Más información» ofrece un
      resumen de la ficha y permite pedir un tema, como requisitos, horario o beneficios.
    - El código compone las respuestas con los hechos seleccionados y explicaciones aprobadas.
      La IA identifica la intención y los temas; no crea condiciones, fechas ni resultados.
    - Un dato ausente se explica directamente: por ejemplo, «El sueldo de esta vacante aún no
      está publicado. Puedes consultar al equipo». No responde «No te entendí» si entendió la
      pregunta pero falta la información.
    - Una respuesta con lista respeta los 1024 caracteres del cuerpo y los límites de sus filas.
      Si la ficha es larga, ofrece «Ver más» para continuar, sin cortar una condición ni omitir
      una fecha límite; nunca envía automáticamente una cadena de mensajes con toda la ficha.
    - No presenta Markdown de tablas, JSON, nombres de campos, códigos internos ni un bloque de
      texto de EX sin adaptar su presentación al chat. Sí conserva el sentido de los hechos.

36. **Información de la vacante.** «Cuéntame más», «¿cuáles son los requisitos?», «¿dónde es?» o
    «¿qué horario tiene?» usan la ficha de la postulación elegida. Una consulta específica obtiene
    ese dato, y una general recibe una presentación breve con funciones, requisitos y condiciones
    publicadas. No sustituye «no publicado» por una condición de otra vacante ni de una FAQ general.

37. **Procedimiento, etapa y siguiente paso.**
    - «¿En qué etapa voy?» muestra la etapa actual confirmada, qué significa y qué le toca hacer
      ahora. Si EX dice que no hay una acción pendiente, lo expresa sin inventar una tarea.
    - «¿Cómo es el proceso?» explica las etapas públicas de esa vacante y señala la actual.
      Presenta el orden como procedimiento previsto, sin prometer que la persona avanzará.
    - «¿Qué sigue?» distingue la siguiente etapa prevista de la siguiente acción confirmada para
      esa persona. Una entrevista solo se presenta como asignada si EX la confirma.
    - «¿Cuánto demora?» solo usa plazos publicados y los presenta como estimados si así vienen de
      EX. Sin plazo disponible, lo dice y ofrece consultar al equipo.
    - Para una prueba pendiente, muestra instrucciones, enlace y fecha límite proporcionados por
      EX, con su zona horaria. Si ya terminó o venció, no invita a realizarla como si siguiera abierta.
    - **Plazos de la prueba.** «¿Hasta cuándo tengo para empezarla?», «¿hasta qué día puedo
      hacerla?» o «¿cuánto tiempo tengo para terminarla?» (acción `ETAPA`, tema plazos) se
      contestan con los campos de `accion` (C-3), distinguiendo dos cosas:
      - **Para empezar:** `empezarAntesDe` («Puedes empezarla hasta el *20 de octubre a las 23:59*
        (hora de Lima).»).
      - **Para terminar:** con modalidad `CRONOMETRADA`, `duracionMinutos` desde que la empiece
        («Cuando la empieces tendrás *90 minutos*; el reloj no se detiene al cerrar la página.»);
        con `PLAZO_ABIERTO`, `plazoDias`. Ya empezada (`EN_CURSO`), `entregarAntesDe` («Tienes hasta
        hoy a las *11:45* (hora de Lima) para entregarla.»).
      - Un campo ausente se dice («Esta prueba no tiene una fecha límite publicada para
        empezarla.»), sin calcular ni inventar plazos. Vencida, dice cuándo venció y que ya no
        está disponible. El bot no hace cuentas regresivas: muestra fechas y horas de EX.
    - Con una acción `HABILITADA` o `EN_CURSO`, la respuesta lleva el botón «Ver cómo ingresar»
      (punto 7). Al tocarlo, la persona envía esa petición sin escribirla y recibe cómo entrar a
      «Mis procesos» con sus credenciales habituales. Consultarlo no inicia intentos ni relojes.
    - Ejemplo ilustrativo, válido solo si EX confirma estos hechos:

      ```
      *Tu postulación a Asistente administrativo* 💼

      Estás en *Evaluación de respuestas*.
      El equipo está revisando la prueba que completaste.

      *¿Qué te toca hacer?*
      Por ahora no tienes una acción pendiente.
      ```

38. **Resultado y avisos de cierre.**
    - EX debe distinguir postulación activa, contratación, persona que no continúa y postulación
      cerrada sin decisión final, además del estado independiente de la convocatoria. Un cierre
      no implica por sí solo descarte ni contratación. Solo se comunica el resultado que EX
      confirmó para esa postulación.
    - Cerrar la convocatoria no termina las postulaciones en marcha ni revoca sus vínculos. Si
      la postulación sigue activa, el bot lo explica y conserva su etapa y acción pendiente. No
      confunde cerrar una convocatoria con eliminar una vacante o borrar datos personales.
    - Si la persona pregunta después de finalizar, se nombra la vacante, el resultado y su fecha,
      en lugar de responder únicamente «No tienes procesos activos». Con otras postulaciones
      activas, las sigue pudiendo consultar.
    - Un descarte se comunica con respeto y sin atribuir causas no publicadas: «Gracias por tu
      interés en *{vacante}*. En esta ocasión tu postulación no continuará en el proceso».
      Un cierre de vacante se comunica como cierre de esa vacante, sin llamarlo rechazo personal.
      Si EX ofrece una explicación pública, se añade; las notas internas nunca se incluyen.
    - EX debe emitir eventos de resultado que permitan avisar por iniciativa del sistema. Cada
      evento identifica postulación, resultado, fecha y revisión, con una clave única. Repetirlo no
      genera otro aviso; eventos antiguos no reemplazan un resultado más reciente. Si EX corrige
      el resultado, la consulta refleja la corrección y el aviso identifica que es una actualización.
    - El registro del resultado y el pendiente de aviso se guardan de forma durable. Estado del
      proceso, autorización de mensajes y entrega del aviso son conceptos separados: el cierre no
      debe perder el aviso por una carrera con una revocación. El contrato ampliado debe definir
      esa secuencia y la vigencia de la autorización para el aviso final, sin reactivar permisos
      ya revocados. El contrato v2 (C-5 a C-7) fija una autorización limitada al evento
      final, de hasta 24 horas desde el hecho, separada de la consulta del resultado durante
      30 días. Una cancelación prevalece aunque llegue antes que el evento; el resultado y su
      pendiente válido se reciben de forma atómica, sin depender del orden de dos llamadas.
      Un `PROCESO_TERMINADO` del contrato legado sigue siendo solo un cierre y no
      autoriza a inventar un resultado ni a enviar un nuevo mensaje.
    - Antes de enviar se revalidan la autorización aplicable, BAJA, borrado y reglas del canal.
      Una solicitud de BAJA o borrado cancela también los avisos finales pendientes. Las pausas,
      atención humana y topes conservan las reglas del origen de envío de la spec 007; no se crea
      un segundo despachador.
    - Con la ventana de 24 h abierta y al menos 1 h de margen (como los avisos v1), sale como
      texto con los mensajes de C-8. Fuera de ella haría falta una plantilla aprobada, que queda
      para otra spec: el aviso queda `OMITIDO` con motivo `sin_plantilla`, sin sustituirlo por
      texto libre. Un evento aceptado o un mensaje encolado no se presenta como entregado.
    - Los avisos finales no incluyen promociones de eventos. Si la persona vuelve a escribir,
      puede consultar el resultado, pedir una persona o elegir el menú general.

## Referencia visual

Se conservan las pantallas y componentes existentes del CRM. No se solicita un rediseño de la
consola. Se añade el selector «Para quién» de las FAQ y se revisa cómo aparece el nuevo contenido
en la Bandeja; los mensajes de WhatsApp usan negritas, separaciones, listas y acciones nativas.

- **Referencia de contenido:** el ejemplo del punto 37 y los textos de los puntos 2–5 y 38. Los
  bloques de WhatsApp son mensajes, no tarjetas HTML ni tablas Markdown.
- **Diseño existente:** componentes de Ajustes/FAQ y Bandeja de `crm-ui`. Mantener su tipografía,
  espaciado, controles y comportamiento adaptable.
- **Estados a revisar:** ficha corta y larga, dato ausente, varias postulaciones, selección
  pendiente, etapa con/sin acción, descarte, cierre de vacante y EX no disponible.
- **Escritorio y móvil:** comprobar la consola a 1366 × 768 y 390 × 844. No debe haber contenido
  recortado ni desbordamiento horizontal.
- **Referencia aprobada del chat (17/10/2026):** el
  [Simulador de avisos de postulantes](https://claude.ai/artifact/52W9nUWoRK3nzfMBhSdpSe), que
  compara hoy y la propuesta por etapa, tipo de aviso y pregunta. Su copia aprobada está en
  [`referencia/simulador-postulantes.html`](referencia/simulador-postulantes.html) (se abre en un
  navegador; el enlace web es privado). QA compara contra él la
  jerarquía, el formato, los botones y la lista. Sus datos (Ana Pérez, «Asistente Contable»,
  ficha, eventos, enlace) son de ejemplo; si un texto del simulador difiere de esta spec, manda
  la spec. Para la consola, la referencia son los componentes actuales de `crm-ui`. QA guarda sus
  capturas como evidencia.
- **WhatsApp móvil:** cómo se ven listas y botones en un teléfono real se comprueba en la revisión
  personal, no en QA (Playwright no puede acreditarlo).
- **Fidelidad requerida:** jerarquía vacante → respuesta → siguiente acción; resultado explícito;
  selector y etiqueta «Postulantes de EX». Puede adaptarse el salto de línea al ancho disponible.

## Criterios de aceptación

- **AC-01:** Dado un vinculado con dos novedades, cuando escribe «hola», entonces recibe el cuerpo del
  punto 2 (vacantes en negrita) con la lista «Ver opciones» de siete filas, y no se llama al modelo.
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
- **AC-12:** Dado un postulante inscribiéndose a un evento, cuando EX manda un aviso de avance o
  resultado (se envíe o se omita), conserva el modo y el trámite de eventos. Su siguiente nombre,
  elección o consentimiento se procesa como antes del aviso y puede completar la inscripción.
- **AC-13:** Dado un número en modo flujo normal y una nueva espera de EX, una respuesta al trámite
  de eventos no lo vincula ni envía la bienvenida de postulación. Solo al pedir explícitamente su
  postulación se atiende la espera vigente y se cambia de modo.
- **AC-14:** Dado un vinculado al que EX devuelve las novedades vacías, o con el proceso terminado
  hace menos de 30 días, entonces recibe «No tienes procesos activos…» con los tres botones del
  menú general y entra en el modo.
- **AC-15:** Dado un número que no es postulante vigente, entonces «MENÚ», los botones, las campañas
  y la IA general se comportan como hoy, y no se escribe `flujo_normal_desde` ni se consulta EX.
  Las consultas de eventos, inscripción y entrega de entradas conservan sus reglas y no reciben
  FAQ ni información de vacantes. Un título de evento con «postulación» no activa el paso de EX.
- **AC-16:** Dado que entra otro mensaje y `Cola.completar` descarta el turno, entonces no queda el
  modo registrado por ese turno.
- **AC-17:** En la consola, una pregunta marcada «Postulantes de EX» se guarda con `publico =
  POSTULANTES`, se ve con su etiqueta y llega al bot con `"publico": "POSTULANTES"`. Las existentes
  siguen `GENERAL` y no se republican.
- **AC-18:** Con `CONVERSATION_EX_MODE=disabled`, el bot se comporta como hoy.
- **AC-19:** Las nuevas migraciones de bot y CRM son aditivas y usan números libres. Con las conversaciones existentes
  (`NULL`), los postulantes siguen en modo postulación.
- **AC-20:** Dada una vacante con funciones, requisitos y horario publicados, cuando pregunta
  «¿qué horario tiene?», recibe ese horario y el nombre de la vacante, sin una lista genérica de
  novedades. Con «cuéntame más» recibe el resumen y opciones para ampliar.
- **AC-21:** Dado un sueldo no publicado, cuando pregunta cuánto pagan, el bot dice que ese dato no
  está publicado y ofrece consultar al equipo; no usa una cifra de otra vacante ni «No te entendí».
- **AC-22:** Dadas dos postulaciones, cuando pregunta «¿en qué etapa voy?» sin un contexto elegido,
  el bot le pide seleccionar una y, al elegirla, responde esa pregunta sin pedir que la repita.
  Una pregunta posterior «¿y el horario?» conserva la selección; salir al menú general la elimina.
- **AC-23:** Dadas dos vacantes con el mismo título, las opciones permiten distinguirlas con un
  dato público de EX. Una referencia ajena o una opción antigua sin acceso no muestra información.
- **AC-24:** Dada una etapa confirmada con explicación y siguiente acción, cuando pregunta cómo va,
  recibe los tres datos de su postulación. Una entrevista prevista en el procedimiento no aparece
  como entrevista ya asignada.
- **AC-25:** Dado un procedimiento publicado, cuando pregunta «¿cómo es el proceso?», recibe sus
  etapas en orden y la etapa actual. Sin un plazo publicado, no se promete fecha de respuesta.
- **AC-26:** Dada una prueba con instrucciones y vencimiento de EX, cuando pregunta qué debe hacer,
  recibe esa acción, el enlace y la fecha con zona horaria. Una prueba vencida no se presenta abierta.
- **AC-27:** Dada una postulación descartada y otra activa, cuando consulta la primera, recibe su
  resultado y fecha sin perder acceso a la segunda ni recibir únicamente «sin procesos activos».
- **AC-28:** Dados un descarte, una contratación, una postulación cerrada y un cierre de
  convocatoria, cada uno se comunica según los hechos de EX. Una convocatoria cerrada con la
  postulación aún activa conserva esa etapa y acción pendiente; no se inventan motivos ni se
  equipara ese cierre con un rechazo o con el fin de la postulación.
- **AC-29:** Dado un evento final autorizado, cuando EX lo entrega dos veces, solo existe un
  pendiente de aviso; un evento anterior no sobrescribe un resultado posterior. Una corrección
  posterior de EX se refleja como actualización, sin presentar el resultado anterior como vigente.
- **AC-30:** Dado un aviso final pendiente, cuando se cierra el proceso y se reintenta el trabajo,
  el resultado y el pendiente se conservan según el contrato ampliado. Una BAJA o borrado antes
  del despacho impide el envío; ninguna autorización revocada se reactiva para enviarlo.
- **AC-31:** Dado un aviso final fuera de ventana, no se envía texto libre: queda `OMITIDO` con
  motivo `sin_plantilla`. Dentro de ventana sale el texto de C-8. Encolar o aceptar el aviso no lo
  marca como entregado.
- **AC-32:** Dado EX caído o una instalación que solo ofrece el contrato legado, el bot mantiene
  las opciones y novedades disponibles, explica que no puede confirmar la información adicional
  y permite pedir una persona. No convierte una lista vacía en un descarte.
- **AC-33:** Dada una FAQ que contradice un dato vigente de EX o contiene información de otra
  vacante, la respuesta utiliza solo el hecho de la postulación elegida. No se muestran notas internas.
- **AC-34:** Dada la consola a 1366 × 768 y 390 × 844, los nuevos mensajes y las FAQ se muestran
  legibles con los componentes existentes, sin desbordamiento; el selector y etiqueta de público
  son visibles. Las listas de WhatsApp respetan todos sus límites y paginan más de 10 opciones.
- **AC-35:** Dada una ficha larga, «Ver más» permite continuar sin perder la postulación elegida,
  sin cortar condiciones y sin enviar mensajes extra antes de que la persona lo solicite.
- **AC-36:** Dada la pregunta «¿qué horario tiene mi vacante y qué me toca hacer ahora?», la
  respuesta contesta ambos temas en bloques separados con datos de la misma postulación.
- **AC-37:** Dada una prueba `HABILITADA`, la respuesta sobre qué debe hacer lleva el botón «Ver
  cómo ingresar»; al tocarlo recibe, sin escribir nada, el enlace a «Mis procesos» (que se abre con
  un toque) y `accion.ingreso`, y EX no registra un inicio de intento. Con la prueba `VENCIDA` o
  `COMPLETADA`, el botón no aparece. Un `enlace` con parámetros, fragmento, credenciales o fuera
  de `https` no se muestra nunca (AC-40).
- **AC-38:** Con `CONVERSATION_EX_VERSION=1`, el bot no llama a `/api/v2/…`, `POST
  /v1/ex/resultados` responde `404 ruta_no_disponible` y las opciones de vacante y etapas explican
  que esa información no está disponible y ofrecen el portal o una persona (AC-32).
- **AC-39:** Dado un evento `CONVOCATORIA_CERRADA` para una postulación activa, el vínculo sigue
  `ACTIVO`, la consulta conserva etapa y acción, y el aviso (si sale) dice que la postulación sigue
  en curso. Uno posterior a un resultado `CONTRATADO` no genera aviso.
- **AC-40:** Dada una respuesta de `/contexto` que incumple C-3 (campo de más, límite, remuneración
  con importes en `NO_PUBLICADO`), el bot la trata como `ex_protocolo_invalido` y no muestra
  ninguno de sus datos.
- **AC-41:** Dada una prueba `HABILITADA` con `empezarAntesDe` y modalidad `CRONOMETRADA` de 90
  minutos, cuando pregunta «¿hasta cuándo tengo para hacer la prueba?», recibe la fecha y hora
  límite para empezarla (hora de Lima) y los 90 minutos para terminarla. Con la prueba `EN_CURSO`
  recibe `entregarAntesDe`. Sin `empezarAntesDe`, dice que no hay fecha límite publicada.
- **AC-42:** Dado un aviso de EX con `*negritas*`, saltos de línea y un enlace, el bot lo envía
  dentro de la ventana con el texto idéntico al recibido.

## Casos límite y errores

- **El título de una vacante contiene «eventos».** Un texto largo con ese título no es texto de
  salida (punto 20). Lo decide la IA, y sin IA recibe novedades.
- **Un evento cuyo nombre contiene «postulación», «etapa» o «resultado».** La palabra por sí sola
  no cambia el modo ni desvía el trámite. Se mantiene el contexto del evento; volver a EX exige
  una petición explícita sobre la postulación o una opción de su lista.
- **Varias postulaciones o títulos iguales:** se pide elegir; la pregunta y la selección se
  conservan hasta resolver la consulta, sin usar datos de una vacante para responder por otra.
  Una opción antigua que ya no está autorizada se rechaza sin revelar su contenido.
- **Dato no publicado, vacío o no aplicable:** se explica su disponibilidad real y se ofrece
  consultar al equipo. No se trata como un error de comprensión.
- **Etapa o resultado cambiado durante la conversación:** prevalece la revisión más reciente de
  EX, con su fecha. Una consulta anterior o una declaración del usuario no revierte el resultado.
- **Resultado legado sin motivo:** se informa que no hay procesos activos o que no se dispone del
  detalle; no se interpreta como descarte, cierre de vacante ni contratación.
- **Aviso repetido, fuera de orden o corregido:** se deduplica por evento y postulación, se
  conserva la revisión vigente y se comunica una corrección como tal. No reaparece una tarea de
  prueba o entrevista que ya no corresponde al resultado vigente.
- **Cierre y revocación simultáneos:** el resultado se conserva para consulta dentro de su plazo,
  pero el envío final solo sale con la autorización definida en el contrato ampliado. BAJA,
  borrado o revocación efectiva de permisos no se sortean para entregar el aviso.
- **Un aviso o una espera de EX a mitad de una inscripción.** No cambia el modo ni el trámite;
  la persona puede responder al evento sin volver a elegir eventos ni recibir novedades como
  respuesta a su nombre. El aviso conserva sus reglas de envío, separadas del contexto del turno.
- **Varias entradas en un turno.** BAJA conserva siempre su prioridad. En modo flujo normal solo
  una opción de postulante o una petición explícita de vuelta cambia de contexto; una espera o
  aviso no lo hace. Fuera de ese modo se conserva el orden: respuesta de la lista, espera vigente,
  texto de vuelta, salida y, por último, la IA, que ve todas las entradas.
- **EX caído:**
  - En el modo no se llama a EX.
  - Fuera del modo, `PROCESO` contesta `SIN_EX` con la lista. Así puede pedir una persona o ir a
    eventos aunque EX no responda.
  - Una consulta específica de vacante/etapa/resultado informa que no puede confirmarse ahora.
    Si se muestra una última respuesta conocida, se etiqueta con su fecha como dato anterior;
    nunca como confirmación vigente. Un resultado ya registrado puede mostrarse con su fecha,
    aclarando que no se pudieron consultar actualizaciones.
- **EX todavía ofrece solo v1:** continúa la consulta de novedades. Las opciones informativas
  explican la limitación y ofrecen el portal o una persona; no simulan el contexto ampliado.
- **La IA devuelve `PROCESO` y EX tarda:** el turno respeta el timeout de EX de la spec 007 y
  contesta `SIN_EX`.
- **Una respuesta de la lista de otra persona** (un reenvío no puede producir un `list_reply`): no
  aplica; WhatsApp solo manda la elección de quien tocó.
- **Lista en un número que ya no es postulante:** punto 8.

## Datos y compatibilidad

- **Migración aditiva de conversación** (siguiente número libre, posterior al 021 actual):
  `ALTER TABLE conversacion ADD COLUMN flujo_normal_desde timestamptz NULL;`
  - Es aditiva y sin backfill.
  - `postgres.py` (`listo()`) comprobará la migración asignada al implementar.
- **Migración aditiva de FAQ** (siguiente número Flyway libre, posterior al V40 actual):
  `ALTER TABLE crm.conocimiento_faq ADD COLUMN publico text NOT NULL DEFAULT 'GENERAL' CHECK (publico IN ('GENERAL','POSTULANTES'));`
- **Información que debe guardarse:** la selección de postulación y pregunta pendiente; la fuente,
  revisión y fecha del contexto usado; el resultado consultable por postulación; y cada evento
  final, su pendiente de envío y su estado de entrega. El diseño concretará la persistencia y las
  migraciones necesarias sin editar migraciones ya publicadas.
- **Retención y borrado:** por defecto el resultado final se consulta durante 30 días, como el
  cierre de la spec 007. No se conservan fichas completas ni datos personales adicionales sin
  necesidad. BAJA, dejar de recibir, cambio de celular o borrado invalidan el acceso por el
  vínculo anterior. El borrado elimina el contexto y referencias personales según el flujo existente;
  un resultado conservado nunca reactiva un vínculo ni permiso de envío.
- **Contratos:**
  - `contracts/openapi-crm.yaml` (campo `publico` en los esquemas de FAQ) y el cliente regenerado;
  - el contrato ampliado con EX debe definir la consulta de ficha, procedimiento, etapa, acción y
    resultados, y los eventos finales, sus revisiones y secuencia de cierre/autorización;
  - `POST /v1/ex/resultados` se añade a `contracts/openapi-conversation.yaml`;
  - el contrato EX v2 es la sección siguiente. Al implementar se publica tal cual como
    `contracts/integracion-ex-v2.md` (y EX lo copia a su `docs/`). `contracts/integracion-ex-v1.md`
    sigue describiendo v1, que no cambia salvo los textos del punto 5.
- **Compatibilidad:** los consumidores actuales y sus campos mantienen su comportamiento. v2 usa
  rutas nuevas y no añade tipos a `/v1/ex/avisos`. EX no envía eventos v2 hasta que el bot tenga
  `CONVERSATION_EX_VERSION=2`.
- **Configuración:** `CONVERSATION_EX_VERSION` (`1` por defecto, o `2`), además de la
  configuración de EX existente (modo, URL, secretos, timeout, circuito). Con `1` el bot se
  comporta como v1 (AC-38). En producción solo se pone `2` cuando EX tenga desplegado su lado.
- **Despliegue:**
  - el CRM se despliega solo al fusionar;
  - el bot, con `encender-chatbot.sh actualizar`, con `CONVERSATION_EX_VERSION=1`;
  - primero el CRM, después el bot, que entiende la publicación con o sin `publico`. La
    activación de v2 sigue C-10. Esta spec no inicia ese despliegue.

### Contrato EX v2

Contrato único entre EX y el bot para la ampliación. Hereda de v1, sin cambios, las reglas
comunes: `telefono` E.164, firma `X-Renaser-Marca`/`X-Renaser-Firma` sobre `marca.ruta.cuerpo`,
un secreto por dirección, ±5 min, cuerpos ≤ 64 KiB, formatos de error (`{code,…}` del bot,
`{codigo, texto}` de EX), reintentos, timeout `CONVERSATION_EX_TIMEOUT_S`, circuito, fechas ISO 8601
con zona y lectura de respuestas que tolera campos nuevos pero rechaza las que incumplen límites.

- **C-1. Identidad.** `postulacionRef` es la misma referencia opaca de v1 (`pw_` + 32 hex, una
  por vínculo). EX valida en cada llamada número, vínculo, organización y vigencia. Una referencia
  o cursor que no pertenece a ese número responde igual que uno inexistente.
- **C-2. Postulaciones consultables.** Las de vínculo `ACTIVO` y las finalizadas con un vínculo
  activo al terminar, durante 30 días desde el hecho (`consultableHasta`). BAJA, dejar de
  recibir, cambio de celular o borrado retiran el acceso del vínculo anterior.
- **C-3. Consulta (bot → EX):** `POST /api/v2/integraciones/whatsapp/contexto`, firmada con la
  ruta completa. Cuerpo `{telefono, postulacionRef?, cursor?}`; `postulacionRef` y `cursor` no
  se combinan (`400 VALIDACION`).
  - **Sin referencia (listado):** `200 {postulaciones: [Resumen], cursor, consultadoEn}`, hasta
    9 por página, más recientes primero; `cursor` opaco (≤ 200) o `null`. Lista vacía = sin
    procesos consultables. `Resumen = {postulacionRef, vacante: {titulo, distintivo}, situacion:
    ACTIVA|FINAL, resultado: null|CONTRATADO|NO_CONTINUA|CERRADA, convocatoria: PUBLICADA|CERRADA,
    actualizadaEn}`.
  - **Con referencia (detalle):** `200 Contexto`:

    | Campo | Contenido y límites |
    |---|---|
    | `postulacionRef`, `consultadoEn`, `actualizadoEn` | La fecha real del último cambio y la de esta consulta, separadas |
    | `revisionContexto` | Entero creciente por postulación |
    | `vacante` | `{ref (opaca ≤ 64), titulo ≤ 60, empresa ≤ 60 \| null, distintivo ≤ 72 \| null, convocatoria: {estado: PUBLICADA\|CERRADA, cerradaEn \| null, revision}}` |
    | `vacante.ficha` | Objeto con `descripcion`, `proposito`, `responsabilidades`, `requisitos`, `ubicacion`, `modalidad`, `horario`, `remuneracion`, `tipoContrato`, `beneficios`; cada uno es un `Campo` |
    | `Campo` | `{estado: PUBLICADO\|NO_PUBLICADO\|NO_APLICA\|POR_DEFINIR, texto ≤ 600 \| null}`; `texto` solo con `PUBLICADO` |
    | `procedimiento` | Hasta 8 `{codigo: PERFIL_INTEGRAL\|PRUEBA_PUESTO\|SIMULACION\|VALIDACION\|DECISION, nombre ≤ 60, explicacion ≤ 300, orden, estado: HECHA\|ACTUAL\|PREVISTA}`, solo las etapas que aplican a esa vacante |
    | `situacion` | `{estado: ACTIVA\|FINAL, etapaCodigo \| null, momento: POR_HABILITAR\|TURNO_CANDIDATO\|CALIFICANDO\|POR_CONFIRMAR \| null, titulo ≤ 80, texto ≤ 300, actualizadaEn}`; `titulo`/`texto` son los de `TextosDelMomento` |
    | `accion` | `null` (no hay tarea) o `{tipo: EVALUACION_INICIAL\|PRUEBA_PUESTO\|CUESTIONARIO_TECNICO\|SIMULACION\|VALIDACION\|OTRA, estado: HABILITADA\|EN_CURSO\|COMPLETADA\|VENCIDA, instrucciones ≤ 600, ingreso ≤ 600, enlace (https ≤ 300; obligatorio con `HABILITADA`/`EN_CURSO`, si no `null`), modalidad: CRONOMETRADA\|PLAZO_ABIERTO \| null, duracionMinutos \| null, plazoDias \| null, empezarAntesDe \| null, iniciadaEn \| null, entregarAntesDe \| null, zonaHoraria: "America/Lima"}`. `empezarAntesDe`: último momento para iniciarla; `entregarAntesDe`: límite de entrega del intento ya iniciado (o de la acción sin intento, como una evaluación inicial); en `VENCIDA`, el límite que venció |
    | `resultado` | `null` o `{tipo: CONTRATADO\|NO_CONTINUA\|CERRADA, fecha, revision, explicacion ≤ 300 \| null, esCorreccion, consultableHasta}` |

  - Reglas de contenido: `remuneracion` usa el texto público de EX (`FIJA`/`RANGO`); con `OCULTA`
    es `NO_PUBLICADO` y no viaja ningún importe. `tipoContrato` y `beneficios` van `NO_PUBLICADO`
    mientras EX no tenga una fuente pública. `resultado.explicacion` va `null` mientras EX no
    registre una causa pública (el `motivo_cierre` actual es interno y no viaja). `enlace` es la
    URL pública fija de «Mis procesos» del portal de EX, igual para todas las personas: `https`,
    sin usuario/contraseña, sin parámetros (`?`), sin fragmento (`#`), sin tokens ni
    identificadores de persona o postulación. No concede acceso por sí sola: el portal pide
    iniciar sesión. El bot rechaza como fuera de contrato un `enlace` que no cumpla esto
    (AC-40). Nada de notas, puntuaciones,
    preguntas, respuestas ni datos de otras personas.
  - Errores: `404 {codigo: "SIN_ACCESO", texto}` para referencia o cursor inexistente, ajeno o sin
    acceso; `400 VALIDACION`; `401 FIRMA_INVALIDA`; `5xx` reintentable. El bot trata `5xx`,
    timeout y circuito abierto como `SIN_EX`, y una respuesta fuera de contrato como
    `ex_protocolo_invalido` (AC-40). La consulta es de solo lectura: no cambia estados, intentos,
    relojes ni consentimiento.
- **C-4. Eventos (EX → bot):** `POST /v1/ex/resultados`, firmada con `CONVERSATION_EX_SECRETO_ENTRADA`.
  Cuerpo:
  `{eventoId (UUIDv7), tipo: RESULTADO|CONVOCATORIA_CERRADA, telefono, postulacionRef, nombre ≤ 60,
  vacante ≤ 60, ocurridoEn, resultado?, convocatoria?, aviso: {autorizado, caducaEn}, cierraVinculo}`.
  - `RESULTADO` lleva `resultado` (como en C-3) y `cierraVinculo: true`.
  - `CONVOCATORIA_CERRADA` lleva `convocatoria: {cerradaEn, revision}` y `cierraVinculo: false`.
  - Respuesta `202 {eventoId}`; repetido igual, `202`; mismo `eventoId` con otro contenido,
    `409 evento_distinto`; versión 1, `404 ruta_no_disponible`; sin exactamente una cuenta NUEVO,
    `503 ex_cuenta_no_disponible`. Mismos códigos y orden de comprobación que `/v1/ex/avisos`.
- **C-5. Recepción atómica en el bot.** En una transacción: registra el hecho deduplicado por
  `eventoId`; guarda o actualiza el resultado consultable solo si su `revision` es mayor que la
  guardada (la de convocatoria se compara aparte); si `cierraVinculo`, cierra el vínculo con
  motivo `PROCESO_TERMINADO`; y crea **un** aviso pendiente solo si `aviso.autorizado`,
  `caducaEn` no ha pasado, no hay BAJA ni supresión del número, y no hay una revocación de esa
  postulación por `DEJAR_DE_RECIBIR`, `CAMBIO_CELULAR` o `BORRADO_DATOS` (llegue antes o después).
  Un evento con revisión menor queda registrado sin aviso (`revision_anterior`). Un
  `CONVOCATORIA_CERRADA` posterior a un resultado final no crea aviso (`resultado_final_vigente`).
- **C-6. Autorización final.** EX pone `aviso.autorizado: true` solo si el vínculo estaba
  `ACTIVO` y autorizado al confirmarse el hecho; `caducaEn` ≤ `ocurridoEn` + 24 h. Vale para ese
  evento y sus reintentos; no reactiva avisos de avance ni un consentimiento revocado. Una
  corrección (`esCorreccion: true`) necesita su propia autorización vigente.
- **C-7. Orden con v1.** Con v2 activa, EX no envía `/v1/ex/revocaciones` `PROCESO_TERMINADO` para
  postulaciones cerradas por un `RESULTADO`. Si llega igual (reintento antiguo), el bot cierra lo
  que falte y **no** cancela el aviso final pendiente. Las revocaciones con otros motivos sí lo
  cancelan, también si ya estaba encolado y aún no salió.
- **C-8. Despacho y textos.** Lo despacha la cola de envíos existente, con sus topes, pausa y
  atención humana. Al despachar revalida BAJA, supresión, revocación y `caducaEn` (vencida →
  `OMITIDO autorizacion_caducada`). Dentro de ventana sale como texto, sin lista ni promociones;
  fuera, `OMITIDO sin_plantilla`. Textos (con «*Actualización:* » delante si `esCorreccion`; y
  `explicacion`, si existe, en un párrafo aparte):
  - `CONTRATADO`: «Tu postulación a *{vacante}* terminó con tu contratación 🎉. Revisa el portal,
    en «Mis procesos», para ver los siguientes pasos.»
  - `NO_CONTINUA`: «Gracias por tu interés en *{vacante}*. En esta ocasión tu postulación no
    continuará en el proceso.»
  - `CERRADA`: «Tu postulación a *{vacante}* se cerró el {fecha}. Si tienes dudas, escríbenos por
    aquí.»
  - `CONVOCATORIA_CERRADA`: «La convocatoria de *{vacante}* cerró el {fecha}. Tu postulación sigue
    en curso: te avisaremos por aquí cuando te toque hacer algo.»
  Fechas en formato «17 de octubre», hora de Lima.
- **C-9. EX simulado (`CONVERSATION_EX_MODE=fake`, versión 2).** `/contexto` responde sin red desde
  un fichero JSON indicado por `CONVERSATION_EX_FAKE_CONTEXTO` (por `postulacionRef`), o con un
  contexto por defecto por vínculo activo: «Vacante de prueba», horario y requisitos publicados,
  remuneración y beneficios `NO_PUBLICADO`, tres etapas y una `PRUEBA_PUESTO` `HABILITADA`
  `CRONOMETRADA` de 90 minutos con `empezarAntesDe` dentro de 2 días. El repositorio incluye fixtures para: dos postulaciones con el mismo título,
  prueba vencida, prueba `EN_CURSO` con `entregarAntesDe`, prueba sin `empezarAntesDe`, `NO_CONTINUA`, `CERRADA`, `CONTRATADO`, convocatoria cerrada con postulación
  activa y más de 9 postulaciones. `/v1/ex/resultados` se prueba firmando con el secreto de
  desarrollo, como `/v1/ex/avisos`.
- **C-10. Activación.** Orden: bot con `CONVERSATION_EX_VERSION=2` → EX con su productor v2
  habilitado. Al activar no se envían avisos de hechos anteriores. Volver a `1` deja de llamar a
  v2 y rechaza eventos nuevos; los pendientes caducan sin enviarse.

## Verificación

- **Actor y datos:** un postulante vinculado con una vacante, otro con varias (incluyendo títulos
  iguales), resultados distintos por postulación, un número no vinculado y un operador en la
  consola. Usar EX y modelo simulados con fichas completas/incompletas, etapas, acciones y
  resultados ficticios. Ningún aviso de prueba sale a números reales.
- **Unit:**
  - el cuerpo con formato y el tope de 1024, con 1, 3 y 8 novedades y con textos al máximo;
  - las filas validan con `Fila`;
  - la detección del texto de salida y del texto de vuelta, con los ejemplos del punto 20;
  - el validador de la IA de postulantes (`datos` vacío; `DUDA` con fuentes ajenas pasa a `OTRO`);
  - el respaldo por palabras (punto 13);
  - los textos fijos de cada acción y que ninguno contiene «último correo»;
  - selección de postulación, referencias y campos permitidos, y datos ausentes;
  - renderizado de ficha/etapa/resultado, respuestas con varios temas y continuación «Ver más»;
  - límites de listas, paginación y protección de fechas/instrucciones al componer mensajes.
- **Integración** (EX simulado y modelo falso):
  - cada fila de la lista;
  - cada acción de la IA;
  - persona → `PENDIENTE_HUMANO`;
  - baja por la lista igual que la escrita;
  - FAQ para postulantes solo en su IA;
  - entrar y salir del modo por cada caso;
  - el turno descartado no deja el modo;
  - los números que no son postulantes no cambian;
  - aviso/resultado y espera de EX en medio de una inscripción: el siguiente texto completa el
    trámite del evento sin cambios de modo ni vinculación involuntaria;
  - regresión del menú, campañas, FAQ generales, inscripción y entrada para no postulantes, con
    integración de EX activa y apagada, incluyendo títulos de evento con «postulación»;
  - el modelo apagado usa el respaldo;
  - la ficha y etapa de una postulación nunca toman datos de otra;
  - una respuesta a la selección pendiente retoma la pregunta y sobrevive a un reinicio;
  - consulta de resultado con/sin procesos activos, revisión más reciente y ausencia de motivos;
  - evento final repetido, antiguo y corregido, y reinicio con aviso pendiente;
  - cierre/revocación concurrente, BAJA/borrado antes del despacho y fuera de ventana
    (`sin_plantilla`);
  - EX sin ampliación (`CONVERSATION_EX_VERSION=1`), EX caído, contexto antiguo y recuperación;
  - respuestas de `/contexto` fuera de contrato y `SIN_ACCESO`.
- **Contrato con EX:** en este trabajo, pruebas de contrato del bot contra los ejemplos de C-3 y
  C-4 (fixtures de C-9) y firma de las rutas nuevas. La prueba conjunta con el EX real se hace al
  activar (C-10), cuando su spec esté implementada; no bloquea esta entrega.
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
  - elige «🙋 Hablar con alguien» y la conversación aparece en «Esperan a una persona»;
  - pregunta funciones/requisitos/horario y obtiene los campos de su vacante;
  - pregunta etapa y siguiente paso con una y varias postulaciones;
  - consulta descarte o cierre, recibe el aviso final simulado una sola vez y puede seguir
    consultando otra postulación activa;
  - el caso de una prueba vencida y el de un dato no publicado.
  - durante la inscripción a un evento, inyectar un aviso y una espera de EX simulados, responder
    el siguiente paso y completar la inscripción sin volver a seleccionar eventos.

  Estos recorridos deben quedar repetibles con Playwright en headless, como exige el harness.
- **QA visual:**
  - en la Bandeja (vista «Postulantes»), el historial muestra la lista, la inscripción, la vuelta a
    las novedades y la derivación;
  - en Ajustes, una FAQ «Postulantes de EX» con su etiqueta;
  - en Chrome visible, explorar a 1366 × 768 y 390 × 844 las conversaciones largas, selección,
    dato ausente, etapa y resultado. Comparar con los textos de esta spec y los componentes
    existentes, y guardar capturas como evidencia.
- **Resultado para revisión personal:** desde un número de prueba en WhatsApp móvil (EX simulado),
  preguntar «cuéntame más de mi vacante», «¿en qué etapa voy?» y «¿qué tengo que hacer?»; tocar
  «Ver cómo ingresar»; elegir entre dos postulaciones y ver un descarte y un cierre simulados.
  Comprobar que listas y botones se ven bien, que cada respuesta identifica la vacante, contesta
  lo preguntado, se lee con claridad y no promete datos que EX no confirmó.
- **Medidas de éxito:** todos los escenarios AC-01–AC-42 deben pasar; ninguna mezcla de
  postulaciones ni afirmación sin fuente en esos escenarios; un solo pendiente por evento final
  repetido y cero avisos enviados tras BAJA/borrado en las pruebas correspondientes.

## Dependencias y dudas

- **Base:** `main` con las specs 011 (consola única), 012 (recorridos por campaña) y 013 (grupos de WhatsApp)
  fusionadas (`4e6619e` o posterior). Los botones de recorridos y grupos no empiezan por `postulante:`, así que
  cuentan como «botón general» (punto 19).
- **EX:** su lado del contrato v2 lo implementa la
  [spec complementaria de su backend](../../../../Backend-EX/specs/contexto-y-resultados-por-whatsapp.md),
  en otro trabajo y otra sesión del harness en `Backend-EX`. Este trabajo no depende de que esté
  terminado: se implementa y prueba con el EX simulado de C-9 y se despliega con
  `CONVERSATION_EX_VERSION=1`. Activar v2 en producción requiere las dos entregas (C-10).
- **Plantillas de avisos finales:** trabajo pendiente para otra spec (ver «Queda fuera»).
- **Decisiones adoptadas:** EX es la fuente de vacante/etapa/resultado; la IA selecciona hechos y
  explicaciones aprobadas; se pregunta ante varias postulaciones ambiguas; los datos ausentes se
  reconocen; los resultados no se infieren. Consulta de resultado 30 días, autorización del aviso
  final 24 h y reglas de supresión de la spec 007. El contrato v2 queda cerrado en esta spec; un
  cambio posterior se hace aquí y en la spec de EX a la vez.
- **Sin dudas abiertas** para implementar.
