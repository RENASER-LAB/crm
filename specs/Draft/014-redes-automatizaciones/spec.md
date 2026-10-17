# Feature Specification: Automatizaciones de redes (comentarios y mensajes de Instagram, Facebook y TikTok)

Estado: borrador

**Feature Branch**: `014-redes-automatizaciones` (desde `origin/main` 4e6619e, con las specs 011, 012 y 013 en producción)

**Created**: 2026-10-15

**Status**: Draft (sin ronda de aclaraciones: el pedido del dueño está en **Input** y los supuestos en
[Assumptions](#assumptions); el dueño puede cambiarlos)

**Input**: Pedido del dueño (Ricardo, 15/10/2026): «Automatizar comentarios y mensajes de Instagram, Facebook y
TikTok con MUCHAS cuentas, integrado en el CRM y con nuestro bot de Python con DeepSeek (la IA entiende, el código
actúa), tomando lo mejor de OpenReply. Modular, escalable, mantenible. Ejemplo: alguien comenta “CATÁLOGO” en un
reel → respuesta pública → DM con el recurso o un botón → el contacto aparece en el CRM con su campaña de origen y
etiqueta → la conversación sigue en el bot (flujos de la 012, calendario, baja, grupos por ciudad de la 013) y en la
Bandeja azul (011).» Análisis previo: [research-openreply.md](research-openreply.md).

## Contexto

Hoy la gente llega desde redes **solo si** toca el botón de la publicación que abre WhatsApp con «vengo de
Instagram» (`dominio/captacion.py`). Todo lo que ocurre **dentro** de la red se pierde: un «CATÁLOGO» en un reel, un
«precio» por mensaje directo, una mención en una historia. Hay cuentas (Instagram del equipo, Páginas de Facebook,
TikTok) que el CRM ya **lee** (spec 006/007/008, módulo `redes`, solo GET), pero nada que **responda**.

Lo que se quiere: que cada cuenta conectada (muchas, de Renaser y de sedes o aliados) responda sola y bien a los
comentarios y mensajes, **mande a la persona a la conversación del bot** y la deje en el CRM con su origen. Sin
perder lo ya construido: la baja, el consentimiento, el calendario, los flujos por campaña, los grupos por ciudad.

Regla que no cambia: **la IA entiende, el código actúa**. La IA puede clasificar un mensaje libre o redactar una
respuesta dentro de un flujo ya aprobado (como ya hace el bot), pero **nunca** decide que se publique un comentario
público, que se envíe un enlace ni que se vincule a una persona: eso lo hace el código desde reglas que el equipo
aprobó.

Arquitectura (resumen; el detalle está en [plan.md](plan.md) y [research.md](research.md)):
- Un **portero de redes**: proceso nuevo con la misma imagen del bot y otro contenedor, que recibe los webhooks de
  las redes y envía por ellas. Usa un **puerto `Canal` con adaptadores** (Instagram, Messenger, TikTok; WhatsApp ya
  existe en el bot). Cada cuenta conectada es una instancia con su credencial, límites y salud. Si el portero
  falla, WhatsApp sigue.
- **Estrategias de disparador** (palabra clave en comentario, cualquier DM, mención…) configurables por cuenta y
  publicación; cada una decide una acción (respuesta pública, DM, abrir recorrido, derivar).
- El **CRM es el autor** (cuentas, reglas, campañas, contactos de red, embudo); el **portero** ejecuta las reglas de
  comentario y los envíos por red; el **bot** conversa y es el único emisor por conversación. Se unen por un catálogo
  versionado (como el feed de las specs 012 y 013) y por el mismo contrato de ingreso que usa WhatsApp.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - «CATÁLOGO» en un reel de Instagram llega al CRM y a WhatsApp (Priority: P1, fase 1) 🎯 MVP

Una persona comenta «CATÁLOGO 🙏» en un reel de la cuenta @renaser.pe. En segundos el comentario recibe una
respuesta pública («¡Te lo mandé por mensaje directo! 📩»), y la persona recibe un DM con un mensaje corto y el botón
«Ver catálogo». Al tocarlo recibe el recurso (enlace o archivo) y la invitación a continuar por WhatsApp con un botón
que ya trae el código de campaña. En el CRM aparece un contacto «de red» con su usuario, la campaña de origen
(«Catálogo octubre»), la publicación y la etiqueta «catalogo». Si pasa a WhatsApp, el contacto de red se une a su
número **solo** cuando ella misma lo confirma con el código de un solo uso.

**Why this priority**: Es el ejemplo del dueño y entrega valor solo: capta gente que hoy se pierde, con límites de
seguridad. Todo lo demás reutiliza esta tubería.

**Independent Test**: Quickstart Q1: con la cuenta de prueba y el canal falso (`MetaInstagramFalso`), un webhook de
comentario con «catalogo» genera respuesta pública, DM, interacción registrada y contacto de red; repetir el mismo
webhook no duplica nada; el comentario de la propia cuenta no dispara nada.

**Acceptance Scenarios**:

1. **Given** una regla activa «CATÁLOGO» en el reel R de la cuenta A, **When** llega un comentario «Catálogo!!! 😍»
   de una persona, **Then** el bot publica una de las respuestas públicas aprobadas, manda el DM inicial con botón y
   registra la interacción con resultado «coincidió: catalogo».
2. **Given** el mismo comentario entregado dos veces por Meta, **When** se procesa, **Then** hay una sola
   respuesta pública, un solo DM y una sola interacción.
3. **Given** que la persona toca «Ver catálogo», **When** llega el botón, **Then** recibe el recurso y la
   invitación a WhatsApp con el código `(c:…)` de la campaña.
4. **Given** un comentario que no contiene la palabra («¿cuánto cuesta?»), **When** llega, **Then** no se envía
   nada y la bitácora dice «no coincidió: palabra clave».
5. **Given** la persona pasa a WhatsApp y confirma el código de vínculo, **When** el bot lo recibe, **Then** el
   contacto de red se une a su número y hereda etiqueta y campaña; **sin** confirmar, quedan separados.

---

### User Story 2 - Muchas cuentas, ninguna frena a otra (Priority: P1, diseño desde la fase 1; escala y panel en la fase 3)

El equipo conecta varias cuentas de Instagram (Renaser, sedes, aliados) desde «Redes sociales ▸ Automatizaciones».
Cada una tiene su estado (conectada, token por vencer, webhook, cupo de hoy, último error). Una cuenta con un reel
viral que recibe 5 000 comentarios en una hora agota **su** cupo y su cola se vuelve lenta, pero las demás siguen
respondiendo a tiempo.

**Why this priority**: «MUCHAS cuentas» es el requisito de escala del dueño. Es también la falla que OpenReply
tiene (cola única).

**Independent Test**: Quickstart Q4: con cupos pequeños de ensayo, la cuenta A recibe una ráfaga; la cuenta B
recibe un comentario durante la ráfaga y se le responde antes de que A termine su cola.

**Acceptance Scenarios**:

1. **Given** dos cuentas y una ráfaga de comentarios en A, **When** B recibe uno, **Then** B se atiende en ≤ 60 s
   mientras A sigue con cola.
2. **Given** que A agotó su cupo horario, **When** llegan más comentarios, **Then** los envíos quedan `PENDIENTE`
   con la hora a la que se reanudan y el panel de A dice «cupo agotado, reanuda a las 15:10»; no se pierde nada.
3. **Given** un token a ≤ 10 días de vencer, **When** corre el trabajo de renovación, **Then** se renueva y el panel
   lo muestra; si falla, la cuenta pasa a «Requiere reconexión» con aviso visible y el resto sigue.

---

### User Story 3 - El equipo configura reglas sin tocar código (Priority: P1, fase 1)

Quien opera abre una cuenta, pulsa «Nueva automatización», elige la publicación (o «todas», o «el próximo reel»),
escribe las palabras clave (con modo «palabra exacta / contiene / frase» y exclusiones), las respuestas públicas
(varias variaciones), el mensaje del DM y su botón, la campaña de origen y la etiqueta, y activa. Ve una vista
previa de cómo se verá y prueba con «Simular un comentario» sin enviar nada.

**Why this priority**: sin esto cada regla exige un desarrollador.

**Independent Test**: Quickstart Q2: crear la regla desde la consola mock/CRM de ensayo, simular tres comentarios
(coincide / no coincide / ya recibió) y leer el porqué de cada uno.

**Acceptance Scenarios**:

1. **Given** una regla guardada, **When** se simula «precio!!» y la palabra es «PRECIO», **Then** dice «coincide»
   (tildes, mayúsculas, emojis y signos no cuentan).
2. **Given** la exclusión «no quiero», **When** el comentario es «no quiero catálogo», **Then** dice «no coincide:
   excluido por “no quiero”».
3. **Given** una regla «próximo reel», **When** se publica un reel nuevo en la cuenta, **Then** la regla se ata al
   primero publicado después de crearla y la consola lo muestra.
4. **Given** dos reglas que coinciden con el mismo comentario, **When** llegan, **Then** solo la de mayor prioridad
   usa la respuesta privada (Meta permite una por comentario) y la otra registra «ya usada por otra regla».

---

### User Story 4 - «Por qué no contestó» se responde en pantalla (Priority: P1; registro en la fase 1, salud y embudo en la fase 3)

Cuando alguien dice «comenté y no me respondió», el equipo busca el usuario o el comentario en «Registro» y ve cada
paso: llegó el webhook, coincidió o no (y por qué), cupo, respuesta pública (enviada/pendiente/fallida), DM (id,
estado, incierto), y qué hacer. Un panel de **salud por cuenta** resume token, webhook, último evento recibido,
cola, cupo y errores recientes. Para cada publicación hay un **embudo**: comentarios → coincidieron → respuesta
pública → DM → pasó a WhatsApp → inscrito → asistió.

**Why this priority**: Sin diagnóstico no se puede operar con muchas cuentas; el embudo es lo que justifica la
inversión.

**Independent Test**: Quickstart Q5: forzar una cuenta con token vencido y un DM incierto; el panel los muestra con
texto llano y la acción sugerida.

**Acceptance Scenarios**:

1. **Given** un DM cuyo envío terminó en «incierto», **When** el equipo abre la interacción, **Then** ve «No
   sabemos si llegó. No lo reenvíes sin mirar el mensaje directo» y no hay botón de reenvío ciego.
2. **Given** una publicación con interacciones, **When** se abre su embudo, **Then** cada etapa muestra personas
   únicas y el paso a la siguiente en porcentaje, calculado con datos del bot y del CRM.

---

### User Story 5 - La conversación sigue en el bot y en la Bandeja azul (Priority: P2, básico en la fase 1)

Una persona que contesta al DM (o escribe por su cuenta) es atendida por el **mismo bot**: recorrido de la campaña
(spec 012), grupo de WhatsApp de su ciudad (013), baja, toma humana y derivación. En la Bandeja azul (011) su hilo
aparece con el **icono de la red**, su usuario, y el contexto («vino del comentario “CATÁLOGO” en el reel del 12/10»).
Un humano puede tomar la conversación y responder desde la consola mientras la ventana de 24 h siga abierta.

**Why this priority**: Es "lo que sigue" del ejemplo; el MVP ya deja a la persona en WhatsApp.

**Independent Test**: Quickstart Q6: conversación de Instagram con recorrido de campaña, pregunta de grupo, «BAJA» y
toma humana, con el motor falso.

**Acceptance Scenarios**:

1. **Given** una conversación de Instagram con recorrido abierto, **When** la persona toca un botón del paso,
   **Then** el motor de recorridos avanza igual que en WhatsApp (ids de botón idénticos).
2. **Given** un paso que exige teléfono (inscribir, reenviar QR), **When** la persona está en Instagram,
   **Then** el bot no inscribe: le ofrece continuar por WhatsApp con enlace de un solo uso y el consentimiento se
   pide allí (principio I).
3. **Given** la persona escribe «BAJA» por Instagram, **When** llega, **Then** se suprime toda comunicación
   futura de esa identidad **y** de su contacto vinculado, en todos los canales (principio II).
4. **Given** la ventana de 24 h cerrada, **When** un humano intenta escribir, **Then** la consola lo impide con
   un texto llano (igual que en WhatsApp) y sugiere pedirle que escriba de nuevo.

---

### User Story 6 - Facebook Messenger (Priority: P2, fase 3)

Lo mismo que Instagram para las Páginas de Facebook: comentario en una publicación de la Página → respuesta pública
→ mensaje privado ligado al comentario → Messenger; y mensajes directos a la Página. El adaptador usa
`PSID` como identidad.

**Independent Test**: Quickstart Q7 con `MetaMessengerFalso` y los mismos disparadores del adaptador de Instagram.

**Acceptance Scenarios**: 1. Comentario con palabra en una publicación de la Página dispara respuesta pública y
mensaje privado. 2. Una regla definida para «todas las redes» de una campaña se aplica a Instagram y a Facebook sin
duplicar la configuración (cada cuenta la ejecuta con su adaptador).

---

### User Story 7 - TikTok según lo que la API permita (Priority: P3, puente en la fase 1, adaptador en la fase 4)

Se registra el estado real de TikTok por cuenta. **Sin acceso aprobado a la Business Messaging API**, la cuenta de TikTok
queda con capacidades limitadas: la consola genera, por campaña, un **enlace y un QR a WhatsApp con el código de
campaña** para pegar en la biografía, el video o el comentario fijado, y mide cuántos entraron por él. **Con
acceso aprobado** (beta, con aprobación), el adaptador activa solo el **DM entrante** (responder a quien escribe,
dentro de 48 h) y lo muestra en el panel. No hay API oficial de comentario→DM: los comentarios se llevan a WhatsApp
con código de campaña. Nada de scraping.

**Independent Test**: Quickstart Q8: la cuenta de TikTok sin acceso muestra «Solo enlace a WhatsApp» y genera el QR
con código; con el adaptador falso en modo «con acceso» se ejecuta la misma regla de comentario que en Instagram.

**Acceptance Scenarios**: 1. Cuenta sin permisos: ninguna regla de comentario/DM puede activarse (el botón
explica por qué) y el puente por enlace/QR funciona. 2. Cuenta con permiso solo de comentarios: se permite la
respuesta pública, no el DM.

---

### Edge Cases

- **Bucle**: la cuenta se responde a sí misma, o un eco/«mensaje eliminado»/«no soportado» dispara reglas (se
  descartan en el parser; prueba específica).
- **Comentario editado o borrado** después de la coincidencia: no se reintenta si Meta responde «comentario no
  existe»; queda «no entregado: comentario eliminado».
- **Comentario en anuncio**: llega con el id del anuncio; coincide si la regla es de la publicación original.
- **Respuesta privada tardía**: pasados 7 días del comentario Meta la rechaza; se registra «vencida», sin reintento.
- **Persona sin mensajes habilitados / cuenta privada / bloqueó**: rechazo definitivo; se registra y no se reintenta.
- **Entrega incierta** (código 1/2/5xx, red): `INCIERTO`, sin reintento ciego, igual que el bot hoy.
- **Webhook perdido**: el sondeo de reserva (por cuenta, ventana 72 h, tope por barrido) recoge los comentarios que
  coinciden y no tienen respuesta del dueño.
- **Cuenta eliminada de la app / permiso revocado** (error 190/10/200): la cuenta pasa a «Requiere reconexión»; sus
  envíos pendientes quedan en espera, no se descartan.
- **Persona con varias redes**: tres identidades distintas hasta que alguna se verifique contra el mismo teléfono.
- **Misma persona escribe a dos cuentas de Renaser**: son dos conversaciones; el calendario de contacto limita por
  persona **vinculada**, no por cuenta.
- **Idioma/emoji/mayúsculas**: «CATALOGO», «Catálogo», «catálogo 🙏🙏», «catálogo» (NFD) coinciden.
- **Ráfaga con la misma persona** (10 comentarios iguales): una sola respuesta privada; las respuestas públicas se
  limitan a una por persona y publicación por hora para no parecer spam.
- **Cuenta en modo desarrollo en Meta** y la persona sin rol en la app: Meta no entrega el webhook; el panel avisa
  «en modo prueba: solo responde a cuentas con rol en la app» (ver Assumptions).
- **CRM apagado**: el bot sigue con el último catálogo de cuentas y reglas y guarda lo que debe contarle al CRM
  (principio VIII); la consola lo muestra al volver.
- **Consola**: 1366 px, ≥ 40 px de alto en botones, reglas R13 de la spec 011.

## Requirements *(mandatory)*

### Functional Requirements

**Canales y cuentas**

- **FR-001**: El sistema MUST definir un puerto **`Canal`** con: normalizar un evento crudo en eventos del dominio
  (verificando su firma), enviar un mensaje, responder en público a un comentario, enviar una respuesta privada a
  un comentario, consultar **capacidades** de la cuenta, consultar **salud** y renovar credencial. La lógica de
  reglas, recorridos y políticas MUST depender solo del puerto, nunca de Meta ni de TikTok.
- **FR-002**: MUST existir adaptadores `WhatsApp` (el actual, sin cambio de comportamiento), `Instagram`,
  `Messenger` y `TikTok`, y un adaptador falso por cada uno activo en el perfil `dev` y en las pruebas.
- **FR-003**: Cada **cuenta conectada** MUST ser una instancia con credencial propia (cifrada), límites propios
  (cupo por hora y por día, tope de respuestas públicas), estado y salud, y MUST poder pausarse sola sin afectar a
  otras.
- **FR-004**: La consola MUST permitir **conectar** una cuenta de Instagram (Instagram Login) y de Facebook
  (Página) con el flujo OAuth de Meta, **desconectar**, **pausar** y **reconectar**; las credenciales nunca se
  muestran ni se registran.
- **FR-005**: El sistema MUST verificar la **salud del token de cada cuenta** (clave de larga duración existente: puede
  invalidarse por cambio de contraseña, permisos revocados o rol quitado), renovar los tokens que venzan (margen de 10
  días) y avisar en el panel y en «Registro» si algo falla; una cuenta con credencial vencida MUST pasar a «Requiere reconexión» sin
  perder sus envíos pendientes.
- **FR-006**: MUST suscribirse a los webhooks de cada cuenta al conectarla y mostrar si está suscrita.

**Webhooks y eventos**

- **FR-007**: Los endpoints de webhook MUST verificar el desafío (GET) y la **firma HMAC-SHA256 del cuerpo crudo**
  (POST) antes de leer el contenido; una firma inválida MUST responder 401 y registrar solo la longitud y la
  presencia de la cabecera, sin copiar el cuerpo.
- **FR-008**: MUST guardar el evento **antes** de procesarlo, responder 200 solo si quedó guardado, y deduplicar
  por `(cuenta, id del evento)`; el mismo evento recibido N veces produce un único efecto.
- **FR-009**: MUST normalizar al menos estos eventos: comentario recibido, mensaje recibido (con texto, adjunto,
  respuesta a historia, mención en historia), botón pulsado, mensaje leído, y descartar ecos, mensajes de la propia
  cuenta, eliminados y no soportados.
- **FR-044**: Las capacidades de cada red/cuenta MUST declararse en configuración; el **portero** MUST poder apagarse
  o fallar sin afectar a WhatsApp, y MUST entregar al bot los eventos normalizados por el mismo contrato de ingreso
  que WhatsApp (idempotente por `evento_id`).
- **FR-010**: MUST existir un **sondeo de reserva** por cuenta para comentarios que el webhook no entregó, con
  ventana de 72 h, tope por barrido y sin tocar comentarios que el dueño ya respondió; apagable por cuenta.

**Reglas y disparadores (Strategy)**

- **FR-011**: MUST existir una interfaz **`Disparador`** y un registro de estrategias; al menos: `PALABRA_EN_COMENTARIO`,
  `CUALQUIER_COMENTARIO` (apagado por defecto, con tope), `PALABRA_EN_DM`, `CUALQUIER_DM` (primer mensaje),
  `MENCION_EN_HISTORIA`, `RESPUESTA_A_HISTORIA`, `BOTON_PULSADO`, `PRIMER_MENSAJE_CON_REFERENCIA` (enlace
  `ig.me/…?ref=`) y `PALABRA_DE_DERIVACION` («asesor», «humano»). Añadir una estrategia MUST NOT requerir cambios
  en el motor ni en las demás.
- **FR-012**: Una **regla** MUST ligar: cuenta (o «todas las de la campaña»), alcance (publicación concreta, todas
  las de la cuenta, «próximo reel», anuncio), estrategia con sus parámetros, **acciones** ordenadas, prioridad,
  campaña de origen, etiqueta, estado y vigencia.
- **FR-013**: La coincidencia de palabra clave MUST normalizar ambos lados (mayúsculas, tildes en escritura latina,
  emojis y signos, espacios, letra O por cero en palabras numéricas) y soportar modos `PALABRA_EXACTA` (por
  defecto), `CONTIENE` y `FRASE`, varias palabras (cualquiera) y **exclusiones**. Una prueba de tabla MUST cubrir
  «CATÁLOGO», «catalogo», «Catálogo 🙏», «catalogos» (no exacta), «no quiero catálogo» (excluida).
- **FR-014**: Las **acciones** MUST ser: `RESPONDER_PUBLICO`, `ENVIAR_DM`, `ENVIAR_RECURSO`, `ABRIR_RECORRIDO`
  (campaña de la 012), `ENVIAR_GRUPO` (013), `PASAR_A_WHATSAPP`, `ETIQUETAR`, `DERIVAR_HUMANO`, `IGNORAR` (con
  motivo). Cada acción MUST ser idempotente por `(interacción, acción)`.
- **FR-015**: MUST respetar **una respuesta privada por comentario**; si varias reglas coinciden, MUST ganar la de
  mayor prioridad y las demás registran el motivo.
- **FR-016**: MUST poder exigir que la persona **siga la cuenta** antes del recurso como opción por regla; si no
  se puede verificar, MUST dejar pasar y registrar «no verificable». Nunca se presenta como garantía.
- **FR-017**: Las respuestas públicas MUST salir de **variaciones aprobadas** (elegidas por código, reproducibles
  con el id del comentario); la IA NO redacta ni publica comentarios. MUST limitarse a una respuesta pública por
  persona y publicación por hora.
- **FR-018**: La consola MUST ofrecer **vista previa** y **simulador** («simular un comentario/mensaje»): ejecuta
  el motor completo con el canal falso, sin enviar nada, y explica cada decisión.

**Mensajes, ventanas y límites**

- **FR-019**: El sistema MUST respetar por canal las **ventanas** declaradas en sus capacidades: respuesta privada
  hasta 7 días desde el comentario (una sola); mensajes de seguimiento solo dentro de 24 h desde el último mensaje
  de la persona; nada proactivo fuera de ellas. No se usan etiquetas de mensaje para campañas.
- **FR-020**: El DM inicial MUST poder llevar un **botón** (respuesta o enlace) cuyo toque abre la ventana de 24 h
  y entrega el recurso; si el botón es rechazado por el canal, MUST caer a texto con enlace.
- **FR-021**: MUST haber **cupos por cuenta** (hora y día) en la base, con reserva atómica y devolución si el
  rechazo es definitivo, configurables por cuenta y por defecto bajo el máximo documentado por Meta (≤ 80 %).
- **FR-022**: El despachador MUST atender las cuentas con **rotación justa**: ninguna cuenta con cola larga o cupo
  agotado puede retrasar el envío de otra.
- **FR-023**: Cada envío MUST clasificarse en `ENTREGADO`, `RECHAZADO_DEFINITIVO`, `REINTENTABLE` o `INCIERTO`
  según una tabla por canal (research R8); `INCIERTO` MUST NOT reintentarse a ciegas; los reintentos se cuentan en
  la base (máx. 3 por comentario y pierna).
- **FR-024**: Un fallo de la respuesta pública MUST NOT bloquear el DM ni viceversa (piernas independientes).

**Identidad, contactos y CRM**

- **FR-025**: Cada persona en una red MUST ser una **identidad por canal y cuenta** (`IGSID`, `PSID`, `open_id` de
  TikTok) en `identidad_canal`; el contrato MUST aceptar identificadores alfanuméricos para canales que no son
  WhatsApp sin cambiar los de WhatsApp.
- **FR-026**: La identidad de red MUST unirse a un contacto del CRM (por teléfono) **solo con dato verificado**:
  (a) la persona escribe por WhatsApp con el **código de vínculo de un solo uso** que recibió en la red, o (b) el
  contacto ya existe y la persona confirma su número con ese mismo código. **Nunca** por nombre, usuario ni
  coincidencia aproximada. El vínculo guarda método, fecha y huella de la evidencia, y es reversible por una persona
  con motivo.
- **FR-027**: Cada interacción que coincide MUST crear o actualizar un **contacto de red** en el CRM con: red,
  cuenta, usuario visible, campaña de origen, publicación, regla, etiqueta, fecha; sin teléfono hasta el vínculo.
  Al vincularse, MUST propagar etiqueta y campaña al contacto por teléfono (V14) y a su "interesado" (V12/V17).
- **FR-028**: «BAJA» (y sus equivalentes en los tres idiomas ya soportados) en cualquier canal MUST suprimir
  **todos** los canales de la persona vinculada y, si no está vinculada, esa identidad; MUST cancelar lo pendiente.
- **FR-029**: Consentimiento (principio I): responder a un comentario o DM no concede permiso para campañas ni
  inscribe; inscribir, confirmar o reenviar entrada MUST ocurrir con teléfono verificado y el consentimiento del
  trámite, es decir, en WhatsApp.

**Continuidad (spec 012, 013, 011)**

- **FR-030**: Las conversaciones de red MUST pasar por la misma cadena de turnos del bot (medios, EX, recorridos,
  captación, menú, IA) con las **capacidades del canal** (botones máx. 3 en Instagram, títulos ≤ 20 caracteres;
  sin plantillas; sin listas) y respetar toma humana, calendario de contacto y baja.
- **FR-031**: El recorrido de una campaña MUST poder abrirse desde una regla de red (`ABRIR_RECORRIDO`) con el
  mismo contrato `RECORRIDO` del feed; el grupo de WhatsApp por ciudad (013) MUST entregarse como enlace.
- **FR-032**: La Bandeja azul MUST mostrar el **icono y nombre de la red**, el usuario y el contexto de origen
  (comentario/publicación/regla), y permitir tomar, responder y devolver como hoy dentro de la ventana de 24 h.

**Consola, salud y analítica**

- **FR-033**: «Redes sociales» MUST ganar la pestaña **Automatizaciones** con: Cuentas (estado, conectar,
  pausar), Reglas (lista, editor, simulador), Registro (interacciones y su porqué) y Embudo; **sin pantalla nueva
  en la barra lateral**. La Bandeja gana filtro e icono de red. Ajustes gana la tarjeta «Redes: límites y avisos».
- **FR-034**: El **panel de salud por cuenta** MUST mostrar: estado, días de token, webhook suscrito, último evento
  recibido, tamaño de cola, cupo usado/total, último error en palabras llanas y latido del trabajador.
- **FR-035**: El **embudo por publicación** MUST mostrar personas únicas por etapa: comentario → coincidió →
  respuesta pública → DM entregado → botón pulsado → pasó a WhatsApp → inscrito → asistió, con datos del bot y del
  CRM, y el origen «red / cuenta / publicación / regla».
- **FR-036**: Toda pantalla nueva MUST cumplir el diseño azul (spec 004) y las reglas R13 de la spec 011; el
  diseño se revisa con `emil-design-eng`, `design-taste-frontend` y `redesign-existing-projects`.

**TikTok**

- **FR-037**: El adaptador de TikTok MUST declarar **capacidades por cuenta** (todas apagadas por defecto) y la
  consola MUST impedir activar reglas que dependan de una capacidad ausente, explicándolo.
- **FR-038**: Para toda cuenta, y especialmente TikTok, MUST existir el **puente por enlace/QR a WhatsApp** con el
  código de campaña, con conteo de entradas, sin depender de la API de la red.

**Seguridad, datos y operación**

- **FR-039**: Las credenciales MUST cifrarse en reposo (AES-GCM), no registrarse nunca y transmitirse al bot solo
  cifradas; la clave vive en el entorno. El bot MUST funcionar con el último catálogo si el CRM no responde.
- **FR-040**: Los textos de comentarios y mensajes de terceros son **datos**: nunca se interpretan como
  instrucciones, se limitan en largo antes de guardarse y se tratan como no confiables en toda salida a la consola
  (escapado) y en todo prompt de IA (delimitados y sin herramientas).
- **FR-041**: Toda operación de cuentas, reglas y vínculos MUST dejar rastro en la auditoría de solo inserción
  (actor, acción, antes/después resumido).
- **FR-042**: Retención: textos de comentarios y mensajes se conservan según la política del bot; las identidades
  de red y su contexto se borran a petición (eliminación de datos) y la consola MUST ofrecer la URL de
  eliminación de datos que Meta exige.
- **FR-043a** (historial importado, research R17): el equipo MUST poder traer a la Bandeja los mensajes directos recientes
  de una cuenta conectada (automático una vez al conectar y con el botón «Traer conversaciones recientes», también con la
  cuenta apagada). Lo importado es **solo historia**: NUNCA dispara reglas, bot, respuestas, DMs, embudo, cupo ni vínculo
  con WhatsApp; se guarda marcado como importado con su fecha original; es idempotente por id de mensaje (también frente
  al webhook); los errores de Meta salen como aviso en lenguaje simple y ningún token aparece en logs ni respuestas.
- **FR-043**: Migraciones **solo aditivas** (CRM `V40`, bot `021`); `POST /api/intake` y el texto de entrada
  `Hola, quiero mi entrada (<slug>)` no cambian; todo campo nuevo del contrato es opcional.

### Key Entities

- **CuentaRed (cuenta de canal)**: red, id externo, usuario visible, estado, credencial cifrada, vencimiento,
  límites, webhook, salud.
- **ReglaRed**: cuenta(s), alcance, estrategia + parámetros, acciones, prioridad, campaña, etiqueta, vigencia.
- **InteraccionRed**: un comentario/mensaje y todo lo que pasó (coincidió o no y por qué, piernas pública/privada,
  envíos), por cuenta, publicación y regla.
- **IdentidadCanal** (existe): persona en una red; **VinculoIdentidad**: unión verificada con un teléfono.
- **ContactoRed (CRM)**: el contacto de red con su campaña de origen y etiqueta, antes y después del vínculo.
- **CupoCuenta**: ventana, usados y tope por cuenta.
- **EmbudoPublicacion**: conteos por etapa y día.

## Success Criteria *(mandatory)*

- **SC-001**: Con el canal falso, el ejemplo «CATÁLOGO» completo (respuesta pública, DM con botón, recurso,
  contacto de red con campaña y etiqueta) pasa de punta a punta y repetirlo 10 veces no duplica nada.
- **SC-002**: Con 3 cuentas falsas y una ráfaga de 2 000 comentarios en una, las otras dos responden en ≤ 60 s en
  el 99 % de los casos.
- **SC-003**: 0 respuestas públicas o DM a comentarios propios, ecos o eliminados en la suite de eventos
  adversariales (≥ 30 casos).
- **SC-004**: 0 vínculos por nombre, usuario o aproximación; 100 % de los vínculos con evidencia y método.
- **SC-005**: Una persona del equipo conecta una cuenta, crea una regla y la prueba con el simulador en ≤ 10 min
  (medido por una persona del equipo).
- **SC-006**: Para cualquier comentario, el motivo de «respondió / no respondió» se ve en pantalla sin leer logs en
  el 100 % de los casos de la suite.
- **SC-007**: Las pruebas de 011, 012 y 013 y los 112 escenarios de WhatsApp pasan sin cambios.
- **SC-008**: Con CRM apagado, el bot sigue respondiendo reglas ya publicadas y al volver el CRM recibe todo sin
  pérdida ni duplicados.
- **SC-009** (producción, después del despliegue): ≥ 90 % de los comentarios que coinciden reciben DM en ≤ 60 s
  con cuenta sana; 0 mensajes duplicados reportados en la primera semana.

## Assumptions

1. **Producto propio, sin SaaS** (ni ManyChat ni similares, tampoco como plan B). La clave de Meta ya existe y es de larga duración: la fase 1 no depende de pedir credenciales. **Cuentas propias primero**. Las cuentas son de Renaser y de personas del equipo con **rol en la app de Meta**
   (administrador, desarrollador o probador). Con ese rol Meta entrega webhooks y permite mensajes con **acceso
   estándar**, **sin revisión de app y sin verificación del negocio** (hoy NO verificado). Cuentas de **terceros**
   (aliados, sedes ajenas) necesitan **acceso avanzado** = revisión de app + verificación del negocio; queda
   fuera de esta spec y se avisa en la consola (ver research R4). Verificado el 15/10/2026 en
   developers.facebook.com (research R4); los puntos no cubiertos por esa lectura se revalidan en la tarea T003.
2. **Instagram Login** (no Facebook Login) para Instagram; **Facebook Login con Página** para Messenger.
3. Un solo **teléfono de WhatsApp** de negocio (el actual) es el destino del puente; no se crean números nuevos.
4. **Sin proactividad**: el dueño tiene miedo a baneo (memoria del 23/09). Todo envío es respuesta a una acción de
   la persona dentro de ventana; nada de difusión por redes; los topes por defecto son conservadores (≤ 80 % de lo
   documentado). Sin piloto: se entrega el producto completo. La seguridad operativa es el **interruptor por
   cuenta** (pausar una cuenta o una regla al instante desde la consola) y que cada cuenta nueva **arranque
   usando el 80 % del tope de Meta** (`PORTERO_CUPO_INICIAL_PCT`); subirlo es decisión de quien opera.
5. **TikTok**: ver research R9. Sin acceso aprobado → solo puente por enlace/QR y lectura (ya existe). Con
   acceso → DM entrante con respuesta en 48 h (estudio de mercado del coordinador); nada más hasta que TikTok lo confirme.
11. **Orden de trabajo (decisión del dueño)**: fase 0 bases (`t3.medium`, CI despliega bot + portero + Caddy,
   alertas, respaldos a S3) → producto completo ahora (decisión del dueño, 15/10/2026: sin piloto ni «medir 4 semanas»):
   Instagram con todas las cuentas del equipo (Standard Access, sin App Review), Facebook/Messenger, salud por
   cuenta y embudo por publicación → TikTok según lo que la API permita.
6. **DeepSeek**: se usa solo donde ya se usa (DMs libres dentro de flujos, modo cerrado de la 012). Ninguna
   decisión de enviar o publicar depende de la IA. Las pruebas usan el motor falso; DeepSeek real solo en una
   corrida final de ≤ 10 escenarios con aprobación del dueño.
7. La **eliminación de datos** y la **política de privacidad** públicas ya existen en la landing o se agregan
   (Meta las exige para pasar a modo "Live"); su texto lo aprueba el dueño.
8. Idioma: español peruano; las palabras clave se escriben en español, con tildes opcionales.
9. Numeración: CRM `V40` (últimas V39) y bot `021` (últimas 020) verificadas el 15/10/2026.
10. No se mide ni se envía nada contra bases 5433/5434; las pruebas usan 15434/15435 como las specs anteriores.
