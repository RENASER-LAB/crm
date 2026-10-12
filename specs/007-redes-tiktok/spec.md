# Feature Specification: TikTok en Redes sociales

**Feature Branch**: `007-redes-tiktok`

**Created**: 2026-10-12

**Status**: Draft

**Input**: User description: «es posible también conectar tiktok?» y «quiero armar el plan para
integrar en CRM» (Andy, 12/10/2026), tras la revisión de la cuenta @centrorenaser_oficial hecha con
Claude en el navegador, solo leyendo.

La sección «Redes sociales» del CRM (specs/006) lee hoy de Meta las cuentas de Instagram de RENASER.
Esta spec le añade TikTok: conectar la cuenta de TikTok del centro desde el CRM, ver cómo va y qué
vídeos funcionan, con el mismo diseño y las mismas reglas.

## Clarifications

### Session 2026-10-12

Entrevista con el dueño.

- Q: ¿Con qué tipo de cuenta se conecta? → A: Con la de creador que ya tiene el centro, mediante la
  Display API de TikTok. No se pasa a cuenta de Empresa, para no perder la monetización de creador.
  Por eso no hay alcance, tiempo de visionado ni audiencia: solo lo que da la Display API.
- Q: ¿Qué dominio se usa para la vuelta del inicio de sesión y las páginas legales? → A: Un subdominio
  de RENASER con HTTPS, apuntando a la instancia del CRM. El actual (`crm.<ip>.sslip.io`) no es un
  dominio de RENASER y TikTok pide verificarlo.
- Q: ¿Dónde se ve? → A: Dentro de «Redes sociales», con un selector Instagram / TikTok y las mismas
  pestañas Resumen y Contenido. El Pipeline, el Calendario y el Generador siguen siendo comunes.
- Q: TikTok solo da las cifras de hoy. ¿Se guarda un histórico? → A: Sí, una foto diaria de la cuenta
  y de sus vídeos, para ver la evolución desde el día en que se conecte. Hacia atrás no hay datos.

### Revisión de la cuenta (12/10, solo lectura)

- @centrorenaser_oficial («Centro Renaser Oficial», Perú): pública, unos 67 500 seguidores, unos 811
  vídeos públicos; TikTok Studio sí genera estadísticas. **No es de Empresa** (es de creador).
- No se pudo ver si ya hay una app en TikTok for Developers: hace falta que el dueño inicie sesión.

## Glosario

- **Cuenta de TikTok**: la cuenta de TikTok del centro que una persona del equipo autorizó desde el
  CRM. Al principio, @centrorenaser_oficial.
- **Conexión**: el permiso que la cuenta de TikTok le da al CRM para leer sus datos. Se consigue
  entrando con TikTok y aceptando; TikTok lo entrega como un permiso de corta duración que el CRM
  renueva solo, y que la cuenta puede retirar cuando quiera.
- **App de TikTok**: el registro del CRM en TikTok for Developers, con su clave de cliente y su secreto,
  los permisos pedidos y la revisión de TikTok. Lo crea el dueño fuera del CRM.
- **Foto diaria**: lo que el CRM guarda una vez al día de la cuenta (seguidores, «me gusta» totales,
  número de vídeos) y de cada vídeo reciente (vistas, «me gusta», comentarios, compartidos).
- **Vídeo**: una publicación de la cuenta en TikTok, con su título, su fecha, su portada, su enlace y
  sus contadores.
- **Periodo**: los últimos 7, 14 o 30 días, como en Instagram. La evolución sale de las fotos diarias.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Conectar la cuenta de TikTok del centro (Priority: P1)

Una persona del equipo abre «Redes sociales», elige TikTok y, como todavía no está conectada, ve
«Conectar TikTok». Al pulsarlo va a TikTok, entra con la cuenta del centro, ve qué datos pide el CRM
(solo leer el perfil, sus cifras y sus vídeos) y acepta. Vuelve al CRM, que dice «Conectada como
@centrorenaser_oficial» y empieza a enseñar los datos.

**Why this priority**: sin conexión no hay nada que enseñar, y es lo que TikTok revisa para aprobar
la app.

**Independent Test**: con una app en modo de pruebas (Sandbox) y la cuenta del centro, conectar,
ver el nombre de la cuenta, desconectar y volver a conectar.

**Acceptance Scenarios**:

1. **Given** TikTok sin conectar, **When** la persona pulsa «Conectar TikTok» y acepta en TikTok,
   **Then** vuelve a «Redes sociales» con TikTok conectado, ve el nombre y la foto de la cuenta, y la
   auditoría guarda quién conectó y cuándo.
2. **Given** la persona cancela en TikTok o no acepta algún permiso, **When** vuelve al CRM, **Then**
   ve un aviso claro de qué faltó y TikTok sigue sin conectar.
3. **Given** TikTok conectado, **When** pulsa «Desconectar» y lo confirma, **Then** el CRM retira el
   permiso en TikTok, borra lo que guardaba para leer y lo audita; las fotos diarias ya guardadas se
   conservan.
4. **Given** la cuenta retiró el permiso desde TikTok o el permiso caducó sin poder renovarse,
   **When** alguien abre TikTok en el CRM, **Then** ve «Hay que volver a conectar TikTok» y el botón
   para hacerlo, con la última foto guardada a la vista.

---

### User Story 2 - Ver cómo va la cuenta de TikTok (Priority: P1)

En la pestaña Resumen, con TikTok elegido, la persona ve los seguidores, los «me gusta» totales y el
número de vídeos de hoy, y cuánto cambiaron en el periodo elegido, con una gráfica de seguidores por
día.

**Why this priority**: es la pregunta de cada semana: ¿crece la cuenta?

**Independent Test**: con varias fotos diarias guardadas, elegir 7, 14 y 30 días y comprobar las
cifras y la gráfica contra las fotos.

**Acceptance Scenarios**:

1. **Given** TikTok conectado y fotos de al menos dos días del periodo, **When** se abre Resumen,
   **Then** se ven las tres cifras de hoy, la diferencia con el primer día del periodo que tenga foto
   y la gráfica de seguidores por día.
2. **Given** menos de dos fotos en el periodo, **When** se abre Resumen, **Then** se ven las cifras
   de hoy y un texto «La evolución se verá a partir de mañana» (o desde qué día hay datos), sin
   inventar días.
3. **Given** TikTok no responde, **When** se abre Resumen, **Then** se ve la última foto guardada con
   la hora, marcada como copia, como en Instagram.

---

### User Story 3 - Ver qué vídeos funcionan (Priority: P2)

En la pestaña Contenido, con TikTok elegido, la persona ve los vídeos recientes ordenados por vistas,
con su portada, su título, su fecha y sus vistas, «me gusta», comentarios y compartidos, y abre el
vídeo en TikTok.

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

---

### Edge Cases

- TikTok tarda o falla: se enseña la última foto guardada con su hora; nunca una pantalla en blanco.
- Se cambia la cuenta conectada por otra: la conexión nueva sustituye a la anterior; las fotos
  guardadas siguen asociadas a la cuenta de la que salieron.
- El día en que el CRM no pudo hacer la foto (caído o sin permiso): ese día falta en la gráfica, no se
  rellena.
- Un vídeo borrado o que pasa a privado deja de salir en Contenido; sus fotos anteriores se
  conservan.
- TikTok limita el número de llamadas: el CRM guarda en memoria lo leído unos minutos, como en
  Instagram, y la foto diaria se hace una sola vez al día.
- Sin la app de TikTok configurada en el servidor: TikTok sale como «No disponible todavía» y nada
  más de Redes sociales cambia.
- La campaña de pruebas (Sandbox) solo deja conectar cuentas añadidas como de prueba en TikTok: hasta
  que TikTok apruebe la app, solo se conecta la del centro.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: La sección «Redes sociales» MUST tener un selector Instagram / TikTok, con las pestañas
  Resumen y Contenido para cada red. Pipeline, Calendario y Generador MUST seguir igual y ser comunes.
- **FR-002**: La conexión MUST hacerse con el inicio de sesión de TikTok (Login Kit) desde el CRM y
  pedir solo permisos de lectura: `user.info.basic`, `user.info.profile`, `user.info.stats` y
  `video.list`. El CRM MUST NOT pedir permisos para publicar ni para enviar mensajes.
- **FR-003**: El servidor del CRM MUST ser el único que habla con TikTok. La clave de cliente, el
  secreto y los permisos de la cuenta MUST NOT llegar al navegador ni a los registros, y se MUST
  guardar cifrados en la base.
- **FR-004**: La dirección de vuelta del inicio de sesión MUST estar en un subdominio de RENASER con
  HTTPS. La vuelta MUST comprobar un valor de estado de un solo uso para evitar que otro sitio la
  provoque.
- **FR-005**: El CRM MUST renovar el permiso de la cuenta antes de que caduque, sin intervención. Si
  no puede, MUST decir «Hay que volver a conectar TikTok».
- **FR-006**: Conectar y desconectar MUST quedar en la auditoría con quién y cuándo. Desconectar MUST
  retirar el permiso en TikTok y borrar lo guardado para leer.
- **FR-007**: Una vez al día, a una hora fija de Lima, el CRM MUST guardar la foto diaria de la cuenta
  (seguidores, «me gusta» totales, número de vídeos) y de los vídeos recientes (vistas, «me gusta»,
  comentarios, compartidos). Una sola foto por cuenta y día: repetirla la sustituye.
- **FR-008**: Resumen MUST enseñar las cifras de hoy y su cambio en el periodo (7, 14 o 30 días), y la
  gráfica de seguidores por día, solo con los días que tienen foto. Sin datos MUST decirlo, sin
  inventar.
- **FR-009**: Contenido MUST enseñar los vídeos recientes por vistas, con portada, título, fecha,
  los cuatro contadores, las vistas ganadas en el periodo si hay fotos, y el enlace a TikTok.
- **FR-010**: Lo leído de TikTok MUST guardarse en memoria unos minutos y, si TikTok falla, MUST
  enseñarse la última copia buena con su hora, como en Instagram (FR-013 de la 006).
- **FR-011**: Los textos que vienen de TikTok MUST pintarse como texto, nunca como HTML.
- **FR-012**: Las páginas públicas de privacidad y de términos MUST explicar qué datos de TikTok lee
  el CRM, para qué y cómo se borran, y estar en el mismo dominio que la vuelta.
- **FR-013**: Sin la app de TikTok configurada en el servidor, TikTok MUST salir como «No disponible
  todavía» y el resto de Redes sociales MUST funcionar igual. En desarrollo MUST haber un modo de
  prueba con datos ficticios, como el `fake` de Instagram.
- **FR-014**: La pantalla MUST seguir el sistema de diseño de la consola y las reglas 40+ (letra
  mínima de 14 px, controles de 40/44 px, contraste, teclado), como la 006.

### Key Entities

- **Conexión de TikTok**: la cuenta conectada (su identificador y su nombre), los permisos cifrados,
  cuándo caducan, quién conectó y cuándo. Como mucho una activa.
- **Foto diaria de la cuenta**: cuenta, día (de Lima), seguidores, «me gusta» totales, número de
  vídeos y la hora en que se tomó.
- **Foto diaria de un vídeo**: cuenta, vídeo, día, vistas, «me gusta», comentarios y compartidos.
- **Copia guardada**: la última respuesta buena de TikTok, como la de Instagram.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Una persona del equipo conecta la cuenta de TikTok en menos de 2 minutos sin ayuda.
- **SC-002**: Con TikTok conectado, Resumen y Contenido enseñan sus datos en menos de 5 segundos, o
  la copia guardada si TikTok no responde.
- **SC-003**: En 30 días con TikTok conectado, hay foto diaria al menos 29 días.
- **SC-004**: Ninguna clave, secreto ni permiso de TikTok aparece en el navegador, en las respuestas
  de la API ni en los registros (comprobado con pruebas).
- **SC-005**: Las cifras de hoy coinciden con las de TikTok Studio el mismo día.
- **SC-006**: TikTok aprueba la app con los cuatro permisos de FR-002.

## Assumptions

- La Display API de TikTok da, para una cuenta de creador: seguidores, cuentas seguidas, «me gusta»
  totales y número de vídeos; y por vídeo, vistas, «me gusta», comentarios y compartidos. No da
  alcance, tiempo de visionado ni audiencia, ni ningún histórico por día.
- El dueño crea la app en TikTok for Developers (acepta los términos, pide los permisos, prueba en
  Sandbox y la envía a revisión). El CRM no automatiza ese registro.
- RENASER tiene acceso al DNS de su dominio para crear el subdominio del CRM. Caddy saca el
  certificado HTTPS solo.
- Al principio se conecta una sola cuenta (@centrorenaser_oficial). El diseño no impide añadir más.
- Si un día se pasa la cuenta a Empresa, las métricas de la Business API serían otra spec.
- El Pipeline, el Calendario y el Generador de la 006 no cambian.
