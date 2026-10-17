# Feature Specification: Rediseño del panel del CRM

Estado: borrador

**Feature Branch**: `004-rediseno-panel-crm`

**Created**: 2026-10-02

**Status**: Draft (aclarada, pendiente de aprobación)

**Input**: Rediseño del panel de RENASER según dos capturas de referencia que pasó el dueño: el
inicio y la bandeja unificada de un panel tipo «ConnectHub Call Center CRM». Las decisiones salen
de la entrevista del 02/10/2026.

## Contexto

El panel funciona, pero se ve genérico y su menú sigue la estructura de los módulos, no el trabajo
real. Ese trabajo es preparar un evento, lanzar sus campañas con sus piezas (landing, flyer y bot),
atender a quien escribe, inscribirlo, recibirlo en la puerta y medir el resultado.

El rediseño cambia el **aspecto, la organización y dos pantallas clave**: Inicio y Conversaciones.
No cambia lo que el CRM hace por debajo.

### Referencia visual

Son las dos capturas de la entrevista. En resumen:

- **Armazón**:
  - un lateral oscuro azul marino, con el logo y el nombre de la marca arriba;
  - un menú con icono y texto. Los ítems con pendientes llevan contador, los que tienen submenú
    llevan flecha, y el activo se marca con una píldora azul rellena;
  - el bloque «Canales conectados» al pie del menú, y Ajustes debajo;
  - un área de trabajo gris muy claro con tarjetas blancas de esquinas redondeadas y sombra mínima;
  - el acento es **azul**.
- **Barra superior**: el botón de menú, un buscador ancho con su atajo de teclado, la campana de
  avisos con contador, un estado y el usuario.
- **Inicio**:
  - un saludo con la fecha y 4 tarjetas de indicadores, cada una con su variación semanal;
  - un donut de leads por canal, la curva de conversión y una tabla de rendimiento;
  - el embudo por etapas, y una columna lateral con la actividad reciente y los accesos rápidos.
- **Bandeja unificada**, en 3 columnas:
  - la lista con pestañas de filtro;
  - el chat, con burbujas, adjuntos y un compositor con atajos;
  - la ficha del contacto, con etiquetas, información del lead, actividad y acciones rápidas.

## Clarifications

### Session 2026-10-02 (entrevista)

- Q: ¿Qué tiene que lograr el rediseño? → A: Verse premium y de marca, ordenar el menú por el
  flujo de campaña y que Inicio sea útil. El uso en el celular no es un objetivo de esta entrega.
- Q: ¿Dirección visual? → A: La de las capturas que pasó el dueño.
- Q: ¿Color de acento? → A: Azul, como en las capturas.
- Q: ¿Módulos de las capturas que el CRM no tiene? → A: Se muestran como «Próximamente»,
  deshabilitados y sin datos de mentira.
- Q: ¿Zard UI y HeroUI? → A: No se usan tal cual. Hay que buscar componentes para la consola
  parecidos a los de esas páginas; la elección es parte del plan.
- Q: ¿Alcance? → A: Por partes, cada una entregable sola.
- Q: ¿Dónde se registra? → A: Especificación propia (004), antes de retomar la 003 de flyers.
- Q: Hay una sola persona usando la consola; ¿qué se hace con el estado «En línea», el rol, «Mías»,
  «Sin asignar», «Asignar» y el rendimiento por agente? → A: Se adaptan a la pareja persona y bot,
  como recoge FR-010. El rendimiento pasa a ser por campaña.
- Q: El bot solo se pausa para todos, no por conversación. ¿Qué pasa con «Tomar la conversación»? →
  A: Sale como «Próximamente». Las pestañas persona y bot filtran por quién respondió por última vez.
- Q: ¿Se quitan el escáner y el login? → A: No. Los dos siguen y funcionan igual (FR-034). El login
  toma el aspecto nuevo. El escáner toma el estilo nuevo en su marco, pero no en sus pantallas de
  resultado.

## Glosario

- **Armazón**: lo que rodea a todas las pantallas del panel: el lateral, la barra superior y el
  área de trabajo.
- **Próximamente**: un ítem visible pero deshabilitado, con esa etiqueta, que anuncia algo que el
  CRM todavía no hace. No abre ninguna pantalla y no muestra ningún número.
- **Lead**: un contacto que todavía no se ha inscrito a nada.
- **Origen**: por dónde llegó un contacto. Para quien se inscribió es la landing, un anuncio que
  abre WhatsApp, WhatsApp directo o una importación. Para un lead que todavía no se inscribió es
  WhatsApp, y se distingue por cómo llegó: por el menú del bot, con una inscripción a medias o con
  una consulta.
- **Etapa**: la posición de una oportunidad en el embudo. Hoy son: nuevo, interesado, inscrito,
  confirmado, asistió y perdido. «Perdido» tiene un motivo: baja, cancelado, no vino o a mano.
  «Tibio» no es una etapa, sino una temperatura del lead.
- **Necesita a una persona**: una conversación que el bot no puede seguir y espera respuesta
  humana. Es el aviso de atención que ya existe.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Trabajar dentro del armazón nuevo (Priority: P1)

La persona de marketing entra al panel y lo ve con la identidad nueva. El menú lateral está ordenado
como su día de trabajo: Inicio y la bandeja; después los eventos y sus campañas; las personas
(contactos, leads, inscritos y oportunidades); la puerta; y los resultados. Los contadores le dicen
dónde hay algo pendiente.

Todas las pantallas que ya existen siguen funcionando, aunque su contenido todavía no esté
rediseñado.

**Why this priority**: es la base de todo lo demás y ya cambia la percepción del producto. Sin el
armazón y los componentes base, Inicio y la bandeja no se pueden construir con el estilo nuevo.

**Independent Test**: abrir cada ruta de la consola y comprobar estas cuatro cosas:

1. que aparece dentro del armazón nuevo;
2. que el ítem correcto del menú se marca activo;
3. que los ítems «Próximamente» no abren nada;
4. que todas las pruebas automáticas existentes siguen pasando.

**Acceptance Scenarios**:

1. **Given** la persona está en cualquier pantalla de la consola, **When** mira el lateral,
   **Then** ve los grupos del flujo de campaña, con el ítem de la pantalla actual marcado como
   activo.
2. **Given** hay 3 conversaciones que necesitan a una persona, **When** mira el menú, **Then** el
   ítem de la bandeja muestra «3». Al atender una, el contador baja sin recargar la página.
3. **Given** la persona pulsa un ítem «Próximamente», como Llamadas, **When** lo hace, **Then** no
   cambia de pantalla. Recibe un aviso de que esa función todavía no existe.
4. **Given** el bloque «Canales conectados», **When** la persona lo mira, **Then** ve WhatsApp con
   su estado real y el resto de canales como «Próximamente».
5. **Given** la persona pliega el lateral, **When** vuelve otro día al panel, **Then** el lateral
   sigue plegado, solo con iconos, y cada icono dice su nombre al pasar el puntero.
6. **Given** la persona eligió el tema oscuro o cambió el acento en Ajustes → Apariencia, **When**
   abre el panel rediseñado, **Then** su elección se respeta en todo el armazón y el texto sigue
   cumpliendo el contraste mínimo.
7. **Given** la persona no ha iniciado sesión, **When** abre cualquier pantalla de la consola,
   **Then** llega al login con el aspecto nuevo. Solo entra con sus credenciales, igual que hoy.
8. **Given** la persona abre el Escáner desde el grupo «Puerta», **When** escanea una entrada,
   **Then** ve el mismo resultado a pantalla completa que hoy (verde, amarillo o rojo), y el escáner
   funciona exactamente igual, también sin conexión.

---

### User Story 2 - Empezar el día en un Inicio útil (Priority: P1)

Al entrar, la persona ve un saludo con su nombre y la fecha. Debajo están los cuatro números que le
importan, con su variación frente a la semana anterior, y lo que necesita su atención hoy: las
conversaciones que esperan a una persona, los leads calientes y el próximo evento.

Después vienen de dónde llegan los leads, cómo convierte el embudo, la actividad reciente y unos
accesos rápidos a lo que más hace.

**Why this priority**: es la pantalla que se abre cada mañana y la que mejor vende el rediseño.
Junto con el armazón, es la primera entrega visible.

**Independent Test**: con datos reales de una semana, comprobar que cada número de Inicio coincide
con su pantalla de detalle, por ejemplo el total de leads con Interesados y el embudo con
Oportunidades, y que ningún bloque muestra datos inventados.

**Acceptance Scenarios**:

1. **Given** son las 9:00 en Lima, **When** la persona abre Inicio, **Then** ve «Buenos días» con
   su nombre y la fecha de hoy.
2. **Given** esta semana entraron 40 leads y la anterior 32, **When** mira la tarjeta de leads,
   **Then** ve 40 y una subida del 25 % en verde.
3. **Given** la semana anterior no hubo ningún lead, **When** mira esa tarjeta, **Then** ve el
   valor de esta semana sin porcentaje de variación. Nunca ve «∞» ni un 0 % falso.
4. **Given** los leads de la semana llegaron 30 por la landing y 10 por WhatsApp, **When** mira
   «Leads por origen», **Then** el donut muestra esos dos orígenes con su cantidad y su porcentaje,
   y el total en el centro. No muestra ningún origen que el CRM no tenga.
5. **Given** la persona cambia el periodo de un gráfico a «Este mes», **When** lo hace, **Then**
   el gráfico y sus porcentajes se recalculan para ese periodo.
6. **Given** el embudo, **When** la persona pulsa una etapa, **Then** llega a Contactos
   filtrada por esa etapa.
7. **Given** la actividad reciente, **When** la persona pulsa «Ver todo», **Then** llega a la
   lista completa de esa actividad.
8. **Given** el CRM todavía no tiene datos, como el primer día, **When** la persona abre Inicio,
   **Then** cada bloque explica qué mostrará y cómo llenarlo, sin ceros que parezcan resultados.

---

### User Story 3 - Atender desde la bandeja unificada (Priority: P2)

La persona abre Conversaciones y ve tres columnas:

- la lista, con pestañas que cuentan cuántas hay de cada tipo;
- la conversación elegida, con sus mensajes, adjuntos y un compositor con atajos;
- la ficha del contacto: sus datos, etiquetas, origen, etapa, actividad y acciones rápidas.

Puede atender y clasificar sin salir de la pantalla.

**Why this priority**: es donde más tiempo pasa quien atiende. Pero depende del armazón, y la
consola ya permite atender, así que es una mejora, no algo que falte.

**Independent Test**: atender una conversación de principio a fin desde la bandeja. Eso es leerla,
responder dentro de la ventana de 24 horas, poner una etiqueta, dejar una nota y ver la actividad,
todo sin cambiar de pantalla y con el mismo resultado que en la consola actual.

**Acceptance Scenarios**:

1. **Given** la bandeja abierta, **When** la persona pulsa la pestaña «No leídas», **Then** la
   lista se filtra y la pestaña muestra cuántas son.
2. **Given** una conversación de WhatsApp, **When** la persona la abre, **Then** ve el nombre, el
   canal, los mensajes agrupados por día, con hora y estado de entrega, y la ficha a la derecha.
3. **Given** la conversación está fuera de la ventana de 24 horas, **When** la persona intenta
   escribir, **Then** el compositor le explica por qué no puede responder con texto libre y le
   ofrece enviar una plantilla aprobada. Es la regla que ya existe.
4. **Given** la ficha del contacto, **When** la persona añade la etiqueta «VIP», **Then** la
   etiqueta aparece en la ficha y en el contacto, y queda registrada.
5. **Given** un mensaje con un PDF adjunto, **When** la persona lo mira, **Then** lo ve como una
   tarjeta con el nombre y el tamaño, y lo puede descargar.
6. **Given** un atajo del compositor que el CRM no tiene, como «Crear ticket», **When** la persona
   lo ve, **Then** aparece como «Próximamente» y no hace nada.

---

### User Story 4 - Encontrar a cualquiera desde cualquier pantalla (Priority: P2)

Desde la barra superior, o con el atajo de teclado, la persona busca por nombre, teléfono o correo,
y salta directo al contacto o a su conversación.

**Why this priority**: ahorra pasos todos los días, pero el panel funciona sin ella.

**Independent Test**: buscar un contacto conocido por su nombre, por su teléfono sin prefijo y por
su correo, desde tres pantallas distintas, y llegar a su ficha en todos los casos.

**Acceptance Scenarios**:

1. **Given** cualquier pantalla de la consola, **When** la persona pulsa el atajo, **Then** el foco
   va al buscador.
2. **Given** la persona escribe «987 654», **When** aparecen los resultados, **Then** encuentra al
   contacto cuyo teléfono contiene esos dígitos, con su nombre y su origen.
3. **Given** no hay ningún resultado, **When** la persona termina de escribir, **Then** el
   buscador dice que no encontró a nadie con ese dato.

---

### User Story 5 - El resto de pantallas con el estilo nuevo (Priority: P3)

Una por una, las demás pantallas de la consola pasan al estilo nuevo: Eventos y sus campañas,
Contactos, Interesados, Asistentes, Oportunidades, Bot, Plantillas, KPIs, Métricas y Ajustes. Cada
una usa los mismos componentes que Inicio y la bandeja.

**Why this priority**: completa la coherencia visual. Cada pantalla se puede entregar sola y ninguna
bloquea a las otras.

**Independent Test**: por cada pantalla rediseñada, comprobar que hace exactamente lo mismo que
antes, que sus pruebas pasan y que usa solo los componentes del sistema nuevo.

**Acceptance Scenarios**:

1. **Given** una pantalla ya rediseñada, **When** la persona hace en ella su tarea habitual, como
   crear un evento, **Then** el resultado es el mismo que con la pantalla anterior.
2. **Given** una pantalla aún sin rediseñar, **When** la persona la abre, **Then** se ve correcta
   dentro del armazón nuevo, aunque conserve su estilo anterior.

---

### Edge Cases

- **Un solo canal**: hoy solo existe WhatsApp. Los bloques por canal no pueden quedar raros con un
  único valor; si un gráfico de un solo valor no aporta, se muestra el dato como texto.
- **Variación sin base**: si la semana anterior vale 0, no se muestra porcentaje. Si las dos valen
  0, se muestra «Sin datos esta semana».
- **Números grandes**: un contador de más de 99 se muestra como «99+». Los valores grandes usan
  formato de Perú (es-PE), como en las capturas: «1,248» y «6.8%».
- **Nombres largos**: un nombre, un evento o una campaña largos se cortan con «…» y se leen
  completos al pasar el puntero o al abrirlos. Nunca rompen la tarjeta.
- **Sin foto**: ningún contacto tiene foto, así que el avatar es un círculo con sus iniciales.
- **Pantallas medianas**:
  - entre 1024 y 1280 px de ancho, la bandeja de 3 columnas pliega la ficha en un panel que se abre
    a pedido;
  - por debajo de 1024 px, muestra una columna cada vez, con un botón para volver atrás.
- **El servidor no responde**: cada bloque de Inicio falla por separado y avisa en su sitio, sin
  dejar en blanco todo el Inicio.
- **El atajo del buscador** choca con el del navegador: dentro de la consola gana el del panel, sin
  impedir el resto de atajos del navegador.
- **Tema oscuro**: el lateral sigue siendo oscuro, el área de trabajo pasa a oscuro y las tarjetas
  mantienen el contraste mínimo.
- **El color no es la única pista**: una variación sube o baja con una flecha, no solo con verde o
  rojo, y un estado lleva siempre texto, no solo un punto de color.
- **Cambio de día**: si la persona deja Inicio abierto después de medianoche, el saludo y «hoy» se
  actualizan cuando vuelve a la pestaña.

## Requirements *(mandatory)*

### Functional Requirements

**Sistema de diseño y armazón**

- **FR-001**: El panel MUST usar un único sistema de diseño en todas las pantallas rediseñadas:
  colores, tipografía, espacios, radios, sombras y componentes base (botones, tarjetas, chips,
  pestañas, tablas, campos, avisos, avatares y estados vacíos), según la referencia visual.
- **FR-002**: El acento por defecto MUST ser el azul de la referencia. Ajustes → Apariencia MUST
  poder seguir cambiándolo, y todo el panel MUST seguir siendo legible con cualquier acento
  permitido.
- **FR-003**: El lateral MUST agrupar el menú en este orden:
  1. Inicio y Conversaciones;
  2. Eventos, con sus campañas, el Bot y las Plantillas;
  3. Personas: Contactos, Interesados, Asistentes y Oportunidades;
  4. Puerta: el Escáner;
  5. Resultados: KPIs y Métricas;
  6. Próximamente;
  7. Ajustes, al pie.
- **FR-004**: Los módulos de la referencia que el CRM no tiene MUST aparecer como «Próximamente»:
  Llamadas, Tickets, Redes sociales, Gestión de equipo y Base de conocimiento. MUST estar
  deshabilitados y no abrir ninguna pantalla ni mostrar ningún número.
- **FR-005**: El bloque «Canales conectados» MUST mostrar WhatsApp con su estado real, «Conectado»
  o «Sin conectar», y Facebook, Instagram, TikTok y Llamadas como «Próximamente».
- **FR-006**: Los ítems del menú con pendientes MUST mostrar un contador real que se actualiza sin
  recargar. Como mínimo, Conversaciones cuenta las que necesitan a una persona.
- **FR-007**: El lateral MUST poder plegarse a solo iconos y MUST recordar esa elección en el
  navegador.
- **FR-008**: La barra superior MUST contener el botón del menú, el buscador global, la campana de
  avisos con contador y el usuario.
- **FR-009**: La campana MUST listar lo que necesita atención (como mínimo, las conversaciones que
  esperan a una persona) y llevar a cada caso.
- **FR-010**: Los elementos de la referencia que suponen un equipo MUST adaptarse a la pareja
  **persona y bot**, porque hoy hay una sola persona usando la consola:
  - «Mías» pasa a «Las atiendo yo» y «Sin asignar» a «Las lleva el bot»;
  - «Las atiendo yo» son las conversaciones cuya última respuesta salió del equipo desde la consola,
    y «Las lleva el bot» las que respondió el bot por última vez;
  - «Asignar» pasa a «Tomar la conversación», que aparece como «Próximamente». Hoy el bot solo se
    puede pausar para todos, con el interruptor general que ya existe;
  - «Asignado a» pasa a «La atiende», con «el bot» o «una persona»;
  - la tabla de rendimiento por agente pasa a rendimiento por campaña;
  - el selector de estado «En línea» y el rol del usuario no se muestran.

**Inicio**

- **FR-011**: Inicio MUST saludar según la hora de Lima («Buenos días», «Buenas tardes» o «Buenas
  noches»), con el nombre configurado del usuario y la fecha de hoy.
- **FR-012**: Inicio MUST mostrar 4 indicadores, cada uno con su valor de los últimos 7 días y su
  variación frente a los 7 días anteriores: leads nuevos, conversaciones que necesitan a una
  persona, inscritos y asistencia del último evento.
- **FR-013**: Inicio MUST mantener el bloque «Lo que necesita tu atención», con las conversaciones
  que esperan, los leads calientes y el próximo evento, en un lugar visible sin desplazarse en una
  pantalla de 1366 × 768.
- **FR-014**: Inicio MUST mostrar «Leads por origen», con los orígenes reales, la cantidad, el
  porcentaje y el total del periodo.
- **FR-015**: Inicio MUST mostrar la tasa de conversión del periodo y su evolución por día. La tasa
  es el porcentaje de leads del periodo que se inscribieron a algún evento.
- **FR-016**: Inicio MUST mostrar el embudo con las etapas reales de las oportunidades, con la
  cantidad y el porcentaje de cada una, y cada etapa MUST llevar a Contactos filtrada por esa etapa.
- **FR-017**: Inicio MUST mostrar la actividad reciente: mensajes entrantes, leads nuevos,
  inscripciones y escaneos en la puerta. Cada ítem lleva su icono, su texto, hace cuánto pasó y un
  enlace, y el bloque lleva un «Ver todo».
- **FR-018**: Inicio MUST ofrecer accesos rápidos a acciones que existen: crear un evento, ver
  las conversaciones pendientes, crear una plantilla, abrir el escáner y ver los resultados. «Crear
  contacto» va como «Próximamente», porque hoy los contactos solo entran por la landing, por
  WhatsApp o por importación.
- **FR-019**: Inicio MUST mostrar una tabla de rendimiento por campaña activa, con sus leads,
  inscritos, conversaciones y conversión del periodo, en lugar de la tabla por agente de la
  referencia (FR-010).
- **FR-020**: Los gráficos con periodo MUST permitir elegir entre esta semana y este mes.
- **FR-021**: Todos los números de Inicio MUST coincidir con los de su pantalla de detalle para el
  mismo periodo.

**Bandeja unificada**

- **FR-022**: Conversaciones MUST mostrarse en tres columnas: lista, chat y ficha del contacto.
  Debajo de 1280 px, la ficha se pliega; debajo de 1024 px, se ve una columna cada vez.
- **FR-023**: La lista MUST tener pestañas con contador: Todas, No leídas, Necesitan a una
  persona, Las atiendo yo y Las lleva el bot. Cada conversación MUST mostrar avatar, nombre, canal, último mensaje, hace cuánto y
  cuántos mensajes sin leer tiene.
- **FR-024**: El chat MUST mostrar los mensajes agrupados por día, con hora y estado de entrega, y
  los adjuntos como tarjeta con nombre, tamaño y descarga.
- **FR-025**: El compositor MUST ofrecer como atajos lo que ya existe: enviar una plantilla
  aprobada, las respuestas rápidas (que ya guarda cada navegador) y dejar una nota. «Crear ticket»
  y «Crear lead» van como «Próximamente».
- **FR-026**: El compositor MUST respetar la regla de la ventana de 24 horas que ya existe y
  explicarla cuando bloquea el texto libre.
- **FR-027**: La ficha MUST mostrar los datos del contacto, sus etiquetas (con la opción de
  añadirlas), su origen, su etapa, cuándo se creó, su actividad y acciones rápidas que existan.
- **FR-028**: La bandeja MUST conservar todo lo que la consola actual ya permite en Conversaciones:
  buscar, filtrar por evento, ver el resumen de IA, pausar el bot y responder.

**Búsqueda global**

- **FR-029**: El buscador MUST encontrar contactos por nombre, por teléfono (con o sin prefijo y
  con o sin espacios) y por correo, y llevar a su ficha o a su conversación.
- **FR-030**: El buscador MUST abrirse con un atajo de teclado desde cualquier pantalla de la
  consola.

**Calidad y alcance**

- **FR-031**: El panel MUST mantener las reglas de legibilidad para personas de 40+:
  - letra base de 16 px y nunca menos de 14 px;
  - contraste de 7:1 para el texto secundario;
  - controles de 44 px con el dedo y de 40 px con el ratón;
  - foco visible con el teclado.
- **FR-032**: El tema oscuro MUST seguir funcionando en todo lo rediseñado.
- **FR-033**: Ninguna pantalla MUST mostrar números, nombres, fotos ni gráficos que no salgan de
  datos reales del CRM. Sin datos, se muestra un estado vacío que explica qué irá ahí.
- **FR-034**: El escáner de la puerta y el login MUST seguir existiendo y funcionando exactamente
  igual. No se elimina ninguno de los dos:
  - el escáner sigue en el menú, en el grupo «Puerta», y abre a pantalla completa como hoy. Su
    acceso y su marco toman el estilo nuevo, pero sus pantallas de resultado (verde, amarillo y
    rojo a pantalla completa) no cambian, porque están pensadas para leerse en un pasillo oscuro
    con el brillo bajo;
  - el login sigue siendo la entrada obligatoria a la consola, con la misma seguridad, y toma el
    aspecto nuevo: colores, logo y tipografía del rediseño.

  Las pantallas públicas (/pase, /entrada y legales) siguen igual.
- **FR-035**: Cada parte (armazón, Inicio, bandeja, búsqueda y cada pantalla restante) MUST poder
  entregarse sola sin romper las demás. Todas las pruebas automáticas existentes MUST seguir
  pasando en cada entrega.

### Key Entities *(include if feature involves data)*

Ninguna entidad nueva. El rediseño muestra datos que el CRM ya tiene:

- **Contacto**: nombre, teléfono, correo, origen, etiquetas, notas y fecha de creación.
- **Conversación**: canal, mensajes, no leídos, si necesita a una persona y la ventana de 24 horas.
- **Oportunidad**: etapa y evento.
- **Evento, campaña e inscripción**: para el próximo evento, los inscritos y la asistencia.
- **Actividad**: mensajes, leads, inscripciones y escaneos, con su fecha.
- **Apariencia**: el acento, el tema y el nombre de la marca, guardados por navegador.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Desde Inicio, la persona llega a la conversación más antigua que espera a una persona
  en 2 clics o menos.
- **SC-002**: Cualquier contacto se encuentra desde cualquier pantalla en menos de 10 segundos, por
  nombre, teléfono o correo.
- **SC-003**: El 100 % de los números de Inicio coincide con su pantalla de detalle para el mismo
  periodo, en una revisión con datos reales.
- **SC-004**: Ninguna pantalla rediseñada muestra datos inventados ni ceros que parezcan
  resultados. Se revisa pantalla por pantalla con la base vacía y con datos.
- **SC-005**: Todas las pruebas automáticas que existían antes del rediseño siguen pasando en cada
  entrega.
- **SC-006**: Todo el texto rediseñado cumple el contraste mínimo y ninguno baja de 14 px, en tema
  claro y oscuro.
- **SC-007**: Atender una conversación completa (leer, responder, etiquetar y dejar una nota) se
  hace sin salir de la bandeja.
- **SC-008**: El dueño, al comparar Inicio y la bandeja con las capturas de referencia, considera
  que el panel alcanza la dirección visual pedida.
- **SC-009**: Inicio muestra su contenido completo en menos de 2 segundos con la conexión habitual
  de la oficina.

## Assumptions

- **Usuarios**: los usan la persona de marketing y la gerencia, que tienen 40+ años y trabajan en un
  ordenador de escritorio o portátil (1366 px de ancho o más). El celular queda fuera de los
  objetivos de esta entrega, aunque nada se rompe en él.
- **Canales**: WhatsApp es el único canal real. Los «canales» de la referencia se traducen a los
  **orígenes** que ya registra el CRM.
- **Avatares**: el CRM no guarda fotos de contactos; los avatares son iniciales.
- **Indicadores**: los 4 de FR-012 sustituyen a los de la referencia (leads, conversaciones
  abiertas, llamadas activas y tickets abiertos) por sus equivalentes reales en el CRM.
- **Semana**: los periodos de «esta semana» son los últimos 7 días en la zona horaria de Lima.
- **Nombre del usuario**: el saludo usa el nombre configurado en Ajustes. Si no hay ninguno, saluda
  sin nombre.
- **Componentes**: la librería o el conjunto de componentes se elige en el plan, comparando
  opciones para la consola parecidas a Zard UI y HeroUI. Una dependencia nueva la aprueba el dueño.
- **Identidad**: el nombre y el logo de la marca salen de Ajustes → Apariencia, como hoy. El panel no
  muestra «ConnectHub».
- **Orden**: la 003 de flyers se retoma después de esta especificación, y su pantalla ya se hará con
  el sistema de diseño nuevo.
- **Fuera de alcance**: llamadas, tickets, redes sociales, gestión de equipo, base de conocimiento,
  más canales, varios usuarios y permisos, y cambios en cómo funciona el bot o el envío de
  mensajes.
