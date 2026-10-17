# Feature Specification: TikTok en Redes sociales

Estado: borrador

**Feature Branch**: `007-redes-tiktok`

**Created**: 2026-10-12 · **Updated**: 2026-10-13 (decisiones del dueño y sesión en el navegador)

**Status**: Draft

**Input**: User description: «es posible también conectar tiktok?» y «quiero armar el plan para
integrar en CRM» (Andy, 12/10/2026), tras la revisión de la cuenta @centrorenaser_oficial hecha con
Claude en el navegador, solo leyendo. El 13/10, el dueño pide que la conexión sea por API, para que
los datos se actualicen solos, sin pasar la cuenta a Empresa.

La sección «Redes sociales» del CRM (specs/006) lee hoy de Meta las cuentas de Instagram de RENASER, y
la 008 le añade las páginas de Facebook. Esta spec le añade TikTok: conectar la cuenta de TikTok del
centro desde el CRM, ver cómo va y qué vídeos funcionan, con el mismo diseño y las mismas reglas.

## Clarifications

### Session 2026-10-12

Entrevista con el dueño.

- Q: ¿Con qué tipo de cuenta se conecta? → A: Con la que ya tiene el centro, mediante las lecturas de
  la Display API de TikTok. No se pasa a cuenta de Empresa. Por eso no hay alcance, tiempo de
  visionado ni audiencia: solo lo que dan esas lecturas.
- Q: ¿Qué dominio se usa para la vuelta del inicio de sesión y las páginas legales? → A: ~~Un
  subdominio de RENASER con HTTPS~~. **Sustituida el 13/10**: se usa el dominio actual del CRM (ver
  abajo).
- Q: ¿Dónde se ve? → A: ~~Con un selector Instagram / TikTok~~. **Precisada el 13/10**: dentro de
  «Redes sociales», en el mismo selector de cuenta, con un grupo «TikTok» (ver abajo). Las pestañas
  Resumen y Contenido valen para TikTok; Pipeline, Calendario y Generador siguen siendo comunes.
- Q: TikTok solo da las cifras de hoy. ¿Se guarda un histórico? → A: Sí, una foto diaria de la cuenta
  y de sus vídeos, para ver la evolución desde el día en que se conecte. Hacia atrás no hay datos.

### Session 2026-10-13

Decisiones del dueño y lo visto en TikTok for Developers con Claude en el navegador.

- Q: ¿Cómo se mantienen los datos al día? → A: Con una conexión por API: el CRM lee solo, sin que
  nadie copie cifras a mano. La cuenta **no** se pasa a Empresa.
- Q: ¿Qué cuenta es? → A: @centrorenaser_oficial: **cuenta personal** (no de Empresa), pública, unos
  67 500 seguidores. (El 12/10 se anotó como «de creador»: la decisión es la misma, no Empresa.)
- Q: ¿Qué app de TikTok se usa? → A: Una app nueva en TikTok for Developers, **en modo Sandbox**:
  «Renaser CRM Sandbox».
  - El portal ofrece Login Kit, Share Kit, Content Posting API, Webhooks y Data Portability API (esta
    última no se permite en Sandbox). **No hay un producto «Display API» aparte**: sus permisos se
    piden con Login Kit.
  - Se añade **solo Login Kit**, con **solo** estos permisos: `user.info.basic`,
    `user.info.profile`, `user.info.stats` y `video.list`.
  - La cuenta del centro se añade como **usuario de prueba** («target user») del Sandbox.
  - Ajustes de la app: categoría **Business**; plataforma **Web**; sitio web
    `https://crm.23-21-173-90.sslip.io`; descripción: «Herramienta interna de Renaser: ver en su CRM
    las estadísticas de su cuenta de TikTok. Solo lectura, no publica nada.»
- Q: ¿Qué páginas legales se dan a TikTok? → A: `https://crm.23-21-173-90.sslip.io/terminos` y
  `https://crm.23-21-173-90.sslip.io/privacidad`, públicas y ya en producción.
- Q: ¿Cuál es la dirección de vuelta (redirect URI)? → A: **Cerrada**:
  `https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback`.
  - TikTok pide una URI absoluta `https`, sin `?` ni `#` y de menos de 512 caracteres. No se encontró
    ninguna verificación de dominio ni de prefijo. El portal admite hasta 10 URIs.
  - Vive bajo `/api` pero **fuera de `/api/admin*`**, así que el `basic_auth` de Caddy no bloquea la
    vuelta desde TikTok.
  - Es **configurable** en el servidor, porque el dominio puede cambiar: se añade la URI nueva en el
    portal y se cambia la variable, sin tocar código.
- Q: ¿Cómo es el inicio de sesión? → A: Código de autorización de OAuth. La vuelta comprueba un
  `state` de un solo uso, creado cuando alguien pulsa «Conectar TikTok» en la consola. La
  documentación de TikTok pide PKCE solo para apps de móvil y de escritorio, no para Web (research R2).
  El permiso de acceso dura unas 24 h y el de renovación unos 365 días; el CRM renueva solo y, si no
  puede, enseña «Reconectar TikTok».
- Q: ¿Qué se guarda de la conexión? → A: Los permisos de la cuenta, **cifrados**, solo en el
  servidor. Nunca se registran ni se devuelven en una respuesta.
- Q: ¿Qué cifras hay? → A: Por cuenta: seguidores, seguidos, «me gusta» totales y número de vídeos.
  Por vídeo: vistas, «me gusta», comentarios, compartidos, duración y fecha de publicación. **No
  hay** alcance, tiempo de visionado, fuentes de tráfico ni audiencia: la pantalla dice «No
  disponible» y nunca se inventa un número.
- Q: ¿Vivo o foto diaria? → A: Las dos. Las cifras de hoy se leen en vivo, con la caché de 10 minutos
  de Instagram (006/008). La foto diaria sigue, para ver la evolución.
- Q: ¿Y si TikTok no aprueba la app? → A: Se trabaja en Sandbox. Las reglas de TikTok dicen que las
  apps no deben ser de uso privado o personal, y salir del Sandbox exige una revisión. El riesgo queda
  escrito en research R11; no bloquea esta spec.
- Q: ¿Qué número de migración? → A: V27, **provisional**: `main` está en V23, la 005 usa V24 y V25 y
  la 008 usa V26 (V28 en su rama). Se renumera al fusionar.

### Revisión de la cuenta (12/10, solo lectura)

- @centrorenaser_oficial («Centro Renaser Oficial», Perú): pública, unos 67 500 seguidores, unos 811
  vídeos públicos; TikTok Studio sí genera estadísticas. **No es de Empresa.**

## Glosario

- **Cuenta de TikTok**: la cuenta de TikTok del centro que una persona del equipo autorizó desde el
  CRM. Al principio, @centrorenaser_oficial.
- **Conexión**: el permiso que la cuenta de TikTok le da al CRM para leer sus datos. Se consigue
  entrando con TikTok y aceptando; TikTok lo entrega como un permiso de corta duración que el CRM
  renueva solo, y que la cuenta puede retirar cuando quiera.
- **App de TikTok**: el registro del CRM en TikTok for Developers («Renaser CRM Sandbox»), con su
  clave de cliente y su secreto, los permisos pedidos y su modo (Sandbox o producción). La configura
  el dueño fuera del CRM.
- **Usuario de prueba**: una cuenta de TikTok que el dueño añade al Sandbox. Mientras la app esté en
  Sandbox, solo esas cuentas pueden conectarse.
- **Dirección de vuelta**: la URL del CRM a la que TikTok devuelve a la persona tras aceptar. Pública,
  porque llega desde TikTok, y protegida por el `state`.
- **Foto diaria**: lo que el CRM guarda una vez al día de la cuenta (seguidores, seguidos, «me gusta»
  totales, número de vídeos) y de cada vídeo reciente (vistas, «me gusta», comentarios, compartidos).
- **Vídeo**: una publicación pública de la cuenta en TikTok, con su título, su fecha, su duración, su
  portada, su enlace y sus contadores.
- **Periodo**: los últimos 7, 14 o 30 días, como en Instagram. La evolución sale de las fotos diarias.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Conectar la cuenta de TikTok del centro (Priority: P1)

Una persona del equipo abre «Redes sociales» y, en el selector de cuenta, ve el grupo «TikTok». Como
todavía no está conectada, al elegirlo ve «Conectar TikTok». Al pulsarlo va a TikTok, entra con la
cuenta del centro, ve qué datos pide el CRM (solo leer el perfil, sus cifras y sus vídeos) y acepta.
Vuelve al CRM, que dice «Conectada como @centrorenaser_oficial» y empieza a enseñar los datos.

**Why this priority**: sin conexión no hay nada que enseñar.

**Independent Test**: con la app en Sandbox y la cuenta del centro como usuario de prueba, conectar,
ver el nombre de la cuenta, desconectar y volver a conectar. En desarrollo, lo mismo con el modo de
prueba, sin TikTok.

**Acceptance Scenarios**:

1. **Given** TikTok sin conectar, **When** la persona pulsa «Conectar TikTok» y acepta en TikTok,
   **Then** vuelve a «Redes sociales» con TikTok elegido y conectado, ve el nombre y la foto de la
   cuenta, y la auditoría guarda quién conectó y cuándo.
2. **Given** la persona cancela en TikTok o no acepta alguno de los cuatro permisos, **When** vuelve al
   CRM, **Then** ve un aviso claro de qué faltó y TikTok sigue sin conectar.
3. **Given** alguien abre la dirección de vuelta con un `state` que el CRM no creó, ya usado o
   caducado, **When** llega al CRM, **Then** no se conecta nada, se ve «El enlace de conexión no es
   válido o caducó; vuelve a pulsar Conectar TikTok» y nada se guarda.
4. **Given** TikTok conectado, **When** pulsa «Desconectar» y lo confirma, **Then** el CRM retira el
   permiso en TikTok, borra lo que guardaba para leer y lo audita; las fotos diarias ya guardadas se
   conservan.
5. **Given** la cuenta retiró el permiso desde TikTok, o la renovación falló o caducó, **When**
   alguien abre TikTok en el CRM, **Then** ve «Reconectar TikTok» y el botón para hacerlo, con la
   última foto guardada a la vista.

---

### User Story 2 - Ver cómo va la cuenta de TikTok (Priority: P1)

En la pestaña Resumen, con TikTok elegido, la persona ve los seguidores, los seguidos, los «me gusta»
totales y el número de vídeos de ahora mismo, y cuánto cambiaron en el periodo elegido, con una
gráfica de seguidores por día.

**Why this priority**: es la pregunta de cada semana: ¿crece la cuenta?

**Independent Test**: con varias fotos diarias guardadas, elegir 7, 14 y 30 días y comprobar las
cifras y la gráfica contra las fotos.

**Acceptance Scenarios**:

1. **Given** TikTok conectado y fotos de al menos dos días del periodo, **When** se abre Resumen,
   **Then** se ven las cuatro cifras de ahora, la diferencia con el primer día del periodo que tenga
   foto y la gráfica de seguidores por día.
2. **Given** menos de dos fotos en el periodo, **When** se abre Resumen, **Then** se ven las cifras
   de ahora y un texto «La evolución se verá a partir de mañana» (o desde qué día hay datos), sin
   inventar días.
3. **Given** TikTok no responde, **When** se abre Resumen, **Then** se ve la última foto guardada con
   su fecha y hora, marcada como copia, como en Instagram.
4. **Given** cualquier estado, **When** se abre Resumen, **Then** el alcance, el tiempo de visionado,
   las fuentes de tráfico y la audiencia salen como «No disponible», con la razón («TikTok no da este
   dato para cuentas que no son de Empresa»), nunca como 0.

---

### User Story 3 - Ver qué vídeos funcionan (Priority: P2)

En la pestaña Contenido, con TikTok elegido, la persona ve los vídeos recientes ordenados por vistas,
con su portada, su título, su fecha, su duración y sus vistas, «me gusta», comentarios y compartidos,
y abre el vídeo en TikTok.

**Why this priority**: dice qué temas repetir, pero se puede ver en TikTok mientras tanto.

**Independent Test**: con la cuenta conectada, comparar los vídeos y sus cifras con los de TikTok
Studio.

**Acceptance Scenarios**:

1. **Given** TikTok conectado, **When** se abre Contenido, **Then** se ven los vídeos recientes de
   más a menos vistas, con sus cuatro contadores, y los publicados dentro del periodo marcados.
2. **Given** un vídeo con foto diaria de días anteriores, **When** se ve su fila, **Then** también se
   ve cuántas vistas ganó en el periodo.
3. **Given** el título de un vídeo trae signos como `<` o `&`, **When** se pinta, **Then** se ve
   como texto, nunca como código.
4. **Given** la portada ya no carga (TikTok la da con caducidad), **When** se pinta la fila, **Then**
   se ve un marcador neutro, no una imagen rota.

---

### Edge Cases

- TikTok tarda o falla: se enseña la última foto guardada con su hora; nunca una pantalla en blanco.
- Se cambia la cuenta conectada por otra: la conexión nueva sustituye a la anterior; las fotos
  guardadas siguen asociadas a la cuenta de la que salieron.
- El día en que el CRM no pudo hacer la foto (caído o sin permiso): ese día falta en la gráfica, no se
  rellena.
- Un vídeo borrado o que pasa a privado deja de salir en Contenido; sus fotos anteriores se
  conservan.
- TikTok limita el número de llamadas: el CRM guarda en memoria lo leído 10 minutos, como en
  Instagram, y la foto diaria se hace una sola vez al día.
- TikTok cambia el permiso de renovación al renovar: el CRM guarda siempre el último que recibió.
- Dos lecturas a la vez necesitan renovar: se renueva una sola vez.
- Sin la app de TikTok configurada en el servidor: TikTok sale como «No disponible todavía» y nada
  más de Redes sociales cambia.
- La app está en Sandbox: solo se conectan las cuentas añadidas como usuario de prueba. Si otra cuenta
  lo intenta, TikTok no la deja y el CRM enseña el aviso de TikTok.
- El dueño retira la cuenta del Sandbox o TikTok desactiva la app: las lecturas fallan, se pasa a
  «Reconectar TikTok» y las fotos guardadas siguen a la vista.
- El permiso de renovación está a menos de 30 días de caducar: la cabecera avisa con la fecha, para
  reconectar antes.
- La consola es una PWA: la vuelta desde TikTok tiene que llegar al servidor, no la puede servir el
  service worker desde su caché.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: La sección «Redes sociales» MUST enseñar TikTok en el **mismo selector de cuenta** que
  Instagram y Facebook, en un grupo «TikTok», con las pestañas Resumen y Contenido. Pipeline,
  Calendario y Generador MUST seguir igual y ser comunes.
- **FR-002**: La conexión MUST hacerse con el inicio de sesión de TikTok (Login Kit) desde el CRM y
  pedir solo permisos de lectura: `user.info.basic`, `user.info.profile`, `user.info.stats` y
  `video.list`. El CRM MUST NOT pedir permisos para publicar, para mensajes ni para la portabilidad de
  datos.
- **FR-003**: El servidor del CRM MUST ser el único que habla con TikTok. El secreto de la app y los
  permisos de la cuenta MUST NOT llegar al navegador, a una respuesta ni a los registros. Los permisos
  de la cuenta MUST guardarse cifrados en la base.
- **FR-004**: La dirección de vuelta MUST ser configurable en el servidor; su valor inicial es
  `https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback`. MUST ser pública (fuera del
  `basic_auth`), MUST aceptar solo un `state` creado por el CRM, de un solo uso y con 10 minutos de
  vida, y MUST devolver a la persona a la consola sin poner ningún permiso ni código en la URL.
- **FR-005**: El CRM MUST renovar el permiso de la cuenta antes de que caduque, sin intervención, y
  guardar el permiso de renovación que TikTok devuelva. Si no puede, MUST enseñar «Reconectar TikTok».
- **FR-006**: Conectar, desconectar y pasar a «Reconectar» MUST quedar en la auditoría con quién y
  cuándo. Desconectar MUST retirar el permiso en TikTok y borrar los permisos guardados.
- **FR-007**: Una vez al día, desde una hora fija de Lima, el CRM MUST guardar la foto diaria de la
  cuenta (seguidores, seguidos, «me gusta» totales, número de vídeos) y de los vídeos recientes
  (vistas, «me gusta», comentarios, compartidos). Una sola foto por cuenta y día: repetirla la
  sustituye. Si falla, MUST reintentarlo más tarde el mismo día. Al conectar, MUST tomar la del día si
  no la hay.
- **FR-008**: Resumen MUST enseñar las cifras de ahora y su cambio en el periodo (7, 14 o 30 días), y
  la gráfica de seguidores por día, solo con los días que tienen foto. Sin datos MUST decirlo, sin
  inventar.
- **FR-009**: Contenido MUST enseñar los vídeos recientes por vistas, con portada, título, fecha,
  duración, los cuatro contadores, las vistas ganadas en el periodo si hay fotos, y el enlace a TikTok.
- **FR-010**: Lo leído de TikTok MUST guardarse en memoria 10 minutos y, si TikTok falla, MUST
  enseñarse la última foto guardada con su hora, marcada como copia, como en Instagram (FR-013 de la
  006). «Actualizar» MUST pedirlo de nuevo.
- **FR-011**: Los textos que vienen de TikTok MUST pintarse como texto, nunca como HTML.
- **FR-012**: Las páginas públicas de privacidad y de términos
  (`https://crm.23-21-173-90.sslip.io/privacidad` y `/terminos`) MUST explicar qué datos de TikTok lee
  el CRM, para qué, cuánto se guardan y cómo se borran.
- **FR-013**: Sin la app de TikTok configurada en el servidor, TikTok MUST salir como «No disponible
  todavía» y el resto de Redes sociales MUST funcionar igual. En desarrollo y en las pruebas MUST
  haber un modo de prueba con datos ficticios, como el `fake` de Instagram.
- **FR-014**: La pantalla MUST seguir el sistema de diseño de la consola y las reglas 40+ (letra
  mínima de 14 px, controles de 40/44 px, contraste, teclado), como la 006.
- **FR-015**: Lo que TikTok no da para esta cuenta (alcance, tiempo de visionado, fuentes de tráfico,
  audiencia) MUST salir como «No disponible» con su razón. Un dato que falta en una respuesta MUST
  NOT pasar a ser 0.
- **FR-016**: El CRM MUST funcionar con la app en Sandbox y con la cuenta del centro como usuario de
  prueba. Pasar la app a producción MUST NOT exigir cambios de código, solo de configuración.
- **FR-017**: Las llamadas a TikTok MUST ser solo de lectura y de la propia conexión: canjear el
  código, renovar, retirar el permiso, leer el perfil y leer los vídeos. Ninguna otra.

### Key Entities

- **Conexión de TikTok**: la cuenta conectada (su identificador, su usuario y su nombre), los
  permisos concedidos, los permisos de acceso y de renovación cifrados con su caducidad, su estado
  (activa, reconectar, desconectada), quién conectó y cuándo. Como mucho una no desconectada.
- **Foto diaria de la cuenta**: cuenta, día (de Lima), seguidores, seguidos, «me gusta» totales,
  número de vídeos y la hora en que se tomó.
- **Vídeo conocido**: cuenta, vídeo, fecha de publicación, título, duración y enlace.
- **Foto diaria de un vídeo**: cuenta, vídeo, día, vistas, «me gusta», comentarios y compartidos.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Una persona del equipo conecta la cuenta de TikTok en menos de 2 minutos sin ayuda.
- **SC-002**: Con TikTok conectado, Resumen y Contenido enseñan sus datos en menos de 5 segundos, o
  la copia guardada si TikTok no responde.
- **SC-003**: En 30 días con TikTok conectado, hay foto diaria al menos 29 días.
- **SC-004**: Ningún secreto ni permiso de TikTok aparece en el navegador, en las respuestas de la API
  ni en los registros (comprobado con pruebas).
- **SC-005**: Las cifras de ahora coinciden con las de TikTok Studio el mismo día.
- **SC-006**: Con la app en Sandbox, la cuenta del centro se conecta y el CRM enseña sus datos reales.
- **SC-007**: Durante 30 días seguidos, la conexión se renueva sola, sin pulsar «Reconectar TikTok».

## Assumptions

- Las lecturas de la Display API (`/v2/user/info/`, `/v2/video/list/`, `/v2/video/query/`) dan, para
  una cuenta que no es de Empresa: seguidores, seguidos, «me gusta» totales y número de vídeos; y por
  vídeo público, vistas, «me gusta», comentarios, compartidos, duración y fecha. No dan alcance,
  tiempo de visionado, fuentes de tráfico, audiencia ni ningún histórico por día.
- El dueño termina la app en TikTok for Developers (Login Kit, los cuatro permisos, la dirección de
  vuelta, el usuario de prueba). El CRM no automatiza ese registro.
- Que el Sandbox devuelva los datos reales de la cuenta de prueba se confirma con una llamada real
  (research R0) antes de escribir el código que interpreta las respuestas.
- La app sigue en Sandbox mientras TikTok no la apruebe; la revisión es un riesgo (research R11), no
  un requisito de esta spec.
- Al principio se conecta una sola cuenta (@centrorenaser_oficial). El diseño no impide añadir más.
- Si un día se pasa la cuenta a Empresa, las métricas de la Business API serían otra spec.
- El Pipeline, el Calendario y el Generador de la 006 no cambian, ni lo de Instagram y Facebook.
