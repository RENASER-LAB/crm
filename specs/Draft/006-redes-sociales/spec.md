# Feature Specification: Redes sociales en el CRM

Estado: borrador

**Feature Branch**: `006-redes-sociales`

**Created**: 2026-10-10

**Status**: Draft

**Input**: User description: «quiero agregar el siguiente proyecto en una vista adicional del
sistema, adaptalo segun el diseño que tambien manejamos y sin romper logica
/home/reanserlablinux/Documentos/Github/renaser-command-center» (Andy, 10/10/2026).

El proyecto de partida, el «Renaser Command Center», es un tablero aparte. Lee de Meta los datos de
las cuentas de Instagram de RENASER y tiene cinco pestañas:

- **Resumen** y **Contenido**, con datos reales;
- **Pipeline** y **Calendario**, guardados solo en el navegador;
- un **Generador** de guiones con plantillas.

Esta spec lo convierte en una sección del CRM, con su diseño y sus reglas.

## Clarifications

### Session 2026-10-10

Entrevista con el dueño.

- Q: ¿Cómo se trabaja? → A: Con una spec nueva, la 006, en su propia rama desde `main`. La 005 (el
  editor del flyer) se retoma después.
- Q: ¿Dónde viven la llamada a Meta y su clave? → A: En el servidor del CRM, que reescribe la lógica
  del tablero. La clave de Meta nunca llega al navegador.
- Q: ¿Qué pestañas entran? → A: Las cinco. Las ideas del pipeline se guardan en el CRM, compartidas
  por el equipo y con auditoría.
- Q: ¿Dónde va en el menú? → A: «Redes sociales», que hoy es «Próximamente», pasa a la sección
  Resultados, junto a KPIs y Métricas.
- Q: En el calendario, ¿de dónde sale el día de cada pieza? → A: De una fecha de publicación real
  que se guarda en cada idea. Hoy el tablero reparte las piezas por la semana sin fecha, y eso es un
  día inventado.
- Q: ¿Qué hace el Generador? → A: Lo mismo que hoy: arma el guion con plantillas fijas, sin IA y sin
  costo. Además, el guion se puede guardar como idea del pipeline.
- Q: ¿Se conecta el embudo con los datos del CRM? → A: Todavía no. El embudo llega hasta las
  conversaciones por mensaje directo; «Agendas» y «Ventas» siguen como pendientes.
- Q: ¿Una idea se puede asociar a un evento o campaña? → A: Sí, de forma opcional.

## Glosario

- **Cuenta**: una cuenta profesional de Instagram que la clave de Meta del equipo puede leer. Hoy son
  renaser.consulting, escuela_renaser y darrensupa_oficial.
- **Periodo**: los últimos 7, 14 o 30 días. Cada cifra se compara con el periodo anterior de la misma
  duración.
- **Alcance**: las cuentas distintas que vieron el contenido. **Visualizaciones**: las veces que se
  vio.
- **Interacción**: el porcentaje de las cuentas alcanzadas que interactuaron.
- **CTR de la bio**: los toques en el enlace de la bio divididos entre las visitas al perfil.
- **Publicación**: una pieza ya publicada en Instagram (reel, carrusel, post o video), con sus
  métricas.
- **Idea**: una pieza que se planea, con título, formato, objetivo, etapa, guion opcional, fecha de
  publicación opcional y evento o campaña opcional.
- **Etapa**: dónde está una idea: Idea, Guion, Grabado o Programado.
- **Copia guardada**: la última respuesta buena de Meta para una cuenta y un periodo. Se enseña si
  Meta falla.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Ver cómo va una cuenta de Instagram (Priority: P1)

Marketing abre «Redes sociales», elige una cuenta y un periodo, y ve en una pantalla:

- **diez indicadores** con su variación frente al periodo anterior: alcance, visualizaciones,
  interacción, interacciones, seguidores, visitas al perfil, clics al enlace, CTR de la bio,
  conversaciones por mensaje directo y guardados más compartidos;
- **la serie diaria**: los seguidores nuevos por día o, si la cuenta no tiene ese dato, el alcance;
- **el embudo**: del alcance a las conversaciones;
- **el reparto de las interacciones**;
- **el alcance por formato**;
- **el tiempo medio de visualización de los últimos reels**.

Todo sale de Meta. Lo que Meta no da se enseña como no disponible.

**Why this priority**: es lo que el equipo usa hoy en el tablero aparte. Llevarlo al CRM evita tener
que arrancar otro programa y otra clave en cada máquina.

**Independent Test**: con la clave de Meta configurada en el servidor, abrir «Redes sociales»,
cambiar entre las tres cuentas y los tres periodos, y comprobar que cada cifra coincide con la
que da Meta para esa cuenta y ese periodo.

**Acceptance Scenarios**:

1. **Given** la clave de Meta configurada, **When** la persona abre «Redes sociales», **Then** ve la
   cuenta que vio la última vez (o renaser.consulting la primera vez) con el periodo de 30 días, su
   foto, su nombre, sus seguidores y sus publicaciones.
2. **Given** una cuenta y un periodo, **When** la pantalla carga, **Then** cada indicador muestra su
   valor y su variación frente al periodo anterior, en porcentaje o en puntos (pp) según el tipo.
   «= periodo ant.» indica que no cambió, y «nuevo», que antes era cero.
3. **Given** una cuenta con menos de 100 seguidores, **When** la pantalla carga, **Then** el
   indicador de seguidores dice que el crecimiento está disponible desde los 100 seguidores, y la
   serie diaria muestra el alcance.
4. **Given** que Meta no responde para la bandeja de mensajes, **When** la pantalla carga, **Then**
   el indicador de conversaciones dice «No disponible» y explica por qué, y en el embudo ese paso
   sale «n/d».
5. **Given** que más del 60 % del alcance del periodo vino de anuncios, **When** se ve el alcance
   por formato, **Then** la pantalla lo dice y da el alcance orgánico.
6. **Given** que la persona pulsa «Actualizar», **When** termina, **Then** los datos son los de Meta
   en ese momento, sin esperar a que caduque la copia.

---

### User Story 2 - Ver qué publicaciones funcionan (Priority: P1)

En la pestaña Contenido, la persona ve las últimas 25 publicaciones de la cuenta, ordenadas por
alcance. Cada una lleva su formato, su fecha, su alcance, sus visualizaciones, sus guardados, sus
compartidos, sus interacciones y, si es un reel, su tiempo medio de visualización. Una marca señala
las que se publicaron dentro del periodo, y cada una abre su publicación en Instagram.

**Why this priority**: es la otra mitad del tablero de hoy, y la base del generador.

**Independent Test**: abrir Contenido en una cuenta con publicaciones, comprobar el orden por
alcance, la marca del periodo y que el enlace abre la publicación correcta.

**Acceptance Scenarios**:

1. **Given** una cuenta con publicaciones, **When** se abre Contenido, **Then** se ven hasta 25,
   ordenadas de mayor a menor alcance, y las que no tienen métricas van al final con «—».
2. **Given** una publicación dentro del periodo, **When** se ve en la tabla, **Then** lleva la marca
   del periodo.
3. **Given** una publicación, **When** la persona la toca, **Then** se abre en Instagram en otra
   pestaña.

---

### User Story 3 - Planear las piezas en un pipeline del equipo (Priority: P2)

La persona apunta una idea de contenido con su título, su formato (reel, carrusel, historia o
anuncio) y su objetivo (agenda, DM con palabra clave, registro, venta o perfil). Si quiere, la asocia
a un evento o una campaña del CRM. La idea avanza por las etapas Idea, Guion, Grabado y Programado,
puede volver atrás, se edita y se puede quitar. El pipeline es el mismo para todo el equipo, en
cualquier máquina, y cada cambio queda en la auditoría.

**Why this priority**: hoy cada persona tiene su propio pipeline en su navegador, y se pierde al
cambiar de equipo o borrar los datos.

**Independent Test**: crear una idea en un navegador, verla en otro, avanzarla hasta Programado,
asociarla a una campaña, editarla, quitarla y ver cada paso en la auditoría.

**Acceptance Scenarios**:

1. **Given** el pipeline, **When** la persona agrega una idea con título, formato y objetivo,
   **Then** aparece en la columna Idea para todo el equipo.
2. **Given** una idea, **When** la persona la avanza o la retrocede, **Then** cambia de columna, y
   cada columna dice cuántas tiene.
3. **Given** una idea, **When** la persona la asocia a un evento o una campaña, **Then** la tarjeta lo
   muestra, y el pipeline se puede filtrar por evento.
4. **Given** una idea, **When** la persona la quita, **Then** deja de verse en el pipeline y en el
   calendario, y la auditoría guarda quién la quitó y cuándo.
5. **Given** dos clics seguidos en «Agregar idea» con la misma petición, **When** llegan al servidor,
   **Then** se crea una sola idea.

---

### User Story 4 - Ver las piezas en el calendario (Priority: P2)

Cada idea puede llevar una fecha y una hora de publicación. El calendario muestra la semana, o el
mes, con cada pieza en su día y con el color de su formato. Las ideas en Programado que no tienen
fecha salen aparte, en «Sin fecha», para que se les ponga una.

**Why this priority**: sin fecha real, el calendario de hoy reparte las piezas en días que nadie
eligió.

**Independent Test**: poner fecha a tres ideas en días distintos, verlas en su día en la vista de
semana y en la de mes, y ver una idea programada sin fecha en «Sin fecha».

**Acceptance Scenarios**:

1. **Given** ideas con fecha, **When** se abre el calendario, **Then** cada una sale en su día, con
   su hora si la tiene, en la zona horaria de Lima.
2. **Given** una idea en Programado sin fecha, **When** se abre el calendario, **Then** sale en «Sin
   fecha» con la opción de ponérsela.
3. **Given** la vista de semana, **When** la persona pasa a la semana siguiente o a la vista de mes,
   **Then** el calendario cambia sin perder las piezas.

---

### User Story 5 - Armar un guion a partir de lo que funcionó (Priority: P3)

En el Generador, la persona elige una de las cinco publicaciones con más alcance, o un tema libre,
junto con un formato, un objetivo y un tono (suave, directo o polémico). El generador arma el guion
con plantillas fijas: gancho, diagnóstico, reencuadre, prueba y llamada a la acción. En carrusel y en
historia sigue su propia estructura. El guion se puede guardar como idea del pipeline, en la etapa
Guion.

**Why this priority**: ya existe y ayuda, pero lo demás es más urgente.

**Independent Test**: elegir la publicación con más alcance, formato reel y objetivo agenda,
generar, comparar con las plantillas y guardarlo como idea.

**Acceptance Scenarios**:

1. **Given** una cuenta con publicaciones, **When** se abre el Generador, **Then** propone como base
   la publicación con más alcance, y su texto como tema.
2. **Given** un tema, un formato, un objetivo y un tono, **When** la persona pulsa «Generar guion»,
   **Then** ve el guion por partes, armado con las plantillas, y un aviso de que es un borrador para
   revisar.
3. **Given** un guion, **When** la persona pulsa «Guardar como idea», **Then** nace una idea en la
   etapa Guion con ese título, ese formato, ese objetivo y el guion.

### Edge Cases

- **Sin clave de Meta en el servidor**: la sección lo dice y no se cae. El pipeline, el calendario y
  el generador con tema libre siguen funcionando.
- **La clave venció o no es válida**: aviso visible, y se muestra la copia guardada si hay una. Si
  la clave es temporal, se avisa de cuándo vence.
- **Meta falla o limita el uso**: se reintenta dos veces con espera. Si sigue fallando, se muestra la
  copia guardada con su fecha y el motivo. Si no hay copia, se muestra el error sin datos inventados.
- **Una cuenta deja de estar entre las que lee la clave**: no se puede elegir, y si era la guardada,
  se abre la primera disponible.
- **Una publicación antigua sin métricas**: sale con «—» en lo que falta.
- **Ninguna interacción o ningún alcance en el periodo**: los gráficos lo dicen en vez de dibujarse
  vacíos.
- **Una idea asociada a una campaña que se archiva**: conserva la asociación, y la tarjeta dice que
  la campaña está archivada.
- **Dos personas mueven la misma idea a la vez**: gana el último cambio, y los dos quedan en la
  auditoría.
- **El texto de una publicación lleva HTML o caracteres raros**: se muestra como texto, nunca como
  código.

## Requirements *(mandatory)*

### Functional Requirements

**Sección y acceso**

- **FR-001**: La consola MUST tener la sección «Redes sociales» en el grupo Resultados del menú, en
  lugar del ítem «Próximamente» de hoy, con su propia ruta.
- **FR-002**: La sección MUST tener cinco pestañas: Resumen, Contenido, Pipeline, Calendario y
  Generador. La última pestaña abierta se recuerda en ese navegador.
- **FR-003**: A la sección MUST acceder el mismo equipo que hoy usa la consola con la clave del
  panel. No hay roles nuevos.
- **FR-004**: La sección MUST seguir el sistema de diseño de la consola (tema claro y oscuro, acento
  de Ajustes) y sus reglas de legibilidad para personas de 40+: letra base de 16 px y mínima de 14,
  contraste del texto secundario de 7:1, y controles de 44 px con el dedo y de 40 px con el ratón.

**Datos de Instagram**

- **FR-005**: El servidor del CRM MUST ser el único que habla con Meta, y la clave de Meta MUST
  vivir solo en su configuración. Ninguna respuesta, ningún mensaje de error y ningún registro MUST
  contener la clave.
- **FR-006**: El CRM MUST solo leer de Meta. Nunca publica, responde, comenta ni cambia nada en las
  cuentas.
- **FR-007**: La persona MUST poder elegir entre las cuentas de Instagram que la clave puede leer.
  Cada una se muestra con su usuario y sus seguidores. La cuenta y el periodo elegidos se recuerdan
  en ese navegador.
- **FR-008**: La persona MUST poder elegir un periodo de 7, 14 o 30 días. Cada cifra MUST
  compararse con el periodo anterior de la misma duración.
- **FR-009**: El Resumen MUST mostrar los diez indicadores de la historia 1, con los mismos cálculos
  del tablero de hoy:
  - interacción = cuentas que interactuaron ÷ alcance;
  - CTR de la bio = clics al enlace ÷ visitas al perfil;
  - seguidores = nuevos menos los que se fueron, si Meta lo da.
- **FR-010**: El Resumen MUST mostrar:
  - la serie diaria (seguidores nuevos o, si no los hay, alcance), con su pico o su total;
  - el embudo: alcance → visitas al perfil → clics al enlace → conversaciones por DM, con el paso de
    uno a otro en porcentaje. «Agendas» y «Ventas» van marcadas como pendientes;
  - el reparto de las interacciones (me gusta, comentarios, guardados, compartidos, respuestas y
    reposts);
  - el alcance por formato, con el aviso de anuncios de más del 60 %;
  - el tiempo medio de visualización de los últimos 8 reels, con el mejor destacado.
- **FR-011**: Contenido MUST mostrar las últimas 25 publicaciones de la historia 2.
- **FR-012**: Ningún número MUST inventarse. Lo que Meta no entrega MUST mostrarse como «—»,
  «n/d» o «No disponible», con el motivo cuando se conoce. Ningún dato que no venga de Meta, ni de
  Agendas, ni de Ventas, ni de facturación, se rellena.
- **FR-013**: El servidor MUST guardar los datos de cada cuenta y periodo durante 10 minutos, y
  «Actualizar» MUST pedirlos de nuevo a Meta. La última respuesta buena MUST guardarse, para
  mostrarla con su fecha y el motivo del fallo si Meta falla.
- **FR-014**: La pantalla MUST avisar si la clave de Meta falta, no es válida o es temporal, en este
  último caso con la fecha en que vence.
- **FR-015**: Los números y las fechas MUST mostrarse con el formato de Perú, en la zona horaria de
  Lima. Todo texto que venga de Meta MUST mostrarse como texto.

**Pipeline y calendario**

- **FR-016**: El equipo MUST poder crear, editar y quitar ideas.
  - **Título**: obligatorio, de 1 a 200 caracteres.
  - **Formato**: Reel, Carrusel, Historia o Anuncio.
  - **Objetivo**: Agenda, DM con palabra clave, Registro, Venta o Perfil.
  - **Etapa**: Idea, Guion, Grabado o Programado.
  - **Opcionales**: el guion (hasta 4000 caracteres), la fecha y hora de publicación, y el evento o
    la campaña.
- **FR-017**: Una idea MUST poder avanzar y retroceder de etapa. Cada columna del pipeline MUST
  decir cuántas ideas tiene.
- **FR-018**: El pipeline MUST guardarse en el CRM y ser el mismo para todo el equipo. Crear una idea
  MUST ser idempotente: la misma petición repetida no crea dos.
- **FR-019**: Quitar una idea MUST ocultarla del pipeline y del calendario sin borrarla.
- **FR-020**: Cada operación sobre una idea (crear, editar, cambiar de etapa, asociar y quitar) MUST
  dejar rastro en la auditoría con quién, cuándo y qué cambió.
- **FR-021**: El pipeline MUST poder filtrarse por evento.
- **FR-022**: El calendario MUST mostrar las ideas con fecha en su día, en vista de semana y de mes,
  en la zona horaria de Lima. Las ideas en Programado sin fecha van en «Sin fecha». El calendario
  MUST NOT ponerles un día que nadie eligió.
- **FR-023**: Una idea del pipeline MUST NOT publicarse ni programarse en Meta. El calendario es para
  planear.

**Generador**

- **FR-024**: El Generador MUST armar el guion con las mismas plantillas del tablero de hoy, por
  formato, objetivo y tono, sin IA y sin costo, y MUST decir que es un borrador para revisar.
- **FR-025**: El Generador MUST proponer como base las cinco publicaciones con más alcance de la
  cuenta y periodo elegidos, o un tema libre. Sin datos de Meta, solo el tema libre.
- **FR-026**: Un guion MUST poder guardarse como idea en la etapa Guion, con su título, su formato,
  su objetivo y el guion.

### Key Entities

- **Cuenta de Instagram**: el usuario, el nombre, la página de Facebook a la que pertenece, los
  seguidores, las publicaciones y la foto. Se lee de Meta y no se guarda.
- **Resumen de una cuenta**: los totales del periodo y del anterior, la serie diaria, el crecimiento
  de seguidores, el alcance por formato, las publicaciones y las conversaciones. Se guarda la última
  copia buena por cuenta y periodo.
- **Idea de contenido**: el título, el formato, el objetivo, la etapa, el guion, la fecha de
  publicación, el evento o la campaña, si está quitada, y quién la creó y la cambió por última vez.
- **Evento y campaña** (ya existen): a lo que se puede asociar una idea.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: El 100 % de las cifras de Resumen y Contenido coinciden con las que da Meta para esa
  cuenta y periodo en ese momento, o están marcadas como no disponibles. Ninguna se inventa.
- **SC-002**: La clave de Meta no aparece en ninguna respuesta de la API del CRM, en ningún mensaje
  de error ni en los registros del servidor, comprobado con una prueba que la busca.
- **SC-003**: Con los datos ya guardados, cambiar de cuenta o de periodo muestra el resultado en
  menos de 2 segundos. Sin ellos, en menos de 30 segundos.
- **SC-004**: Cuando Meta falla, el 100 % de las veces se muestra la copia guardada con su fecha si
  la hay, o un error claro si no, nunca una pantalla vacía sin explicación.
- **SC-005**: Una idea creada en un navegador se ve en otro sin recargar a mano más de una vez, y
  el 100 % de los cambios de ideas están en la auditoría.
- **SC-006**: El 100 % de las ideas con fecha salen en su día del calendario, y ninguna sin fecha
  sale en un día.
- **SC-007**: Una persona del equipo que ya usaba el tablero aparte encuentra en el CRM todo lo que
  usaba, sin ayuda, y deja de abrir el tablero aparte.
- **SC-008**: La pantalla cumple las reglas de 40+ de la consola en tema claro y oscuro, a 1366 ×
  768 y a 1920 × 1080.

## Assumptions

- **La clave de Meta** es la del usuario del sistema de la app «Renaser Command Center», que no
  vence. Es distinta de la de WhatsApp, así que su configuración lleva nombres propios para no
  chocar con las variables `META_*` que ya usa WhatsApp. Ponerla en producción lo hace el dueño, y
  nunca se escribe en el repositorio ni en el chat.
- **Los permisos de Meta** son los que la clave ya tiene: leer las páginas, las cuentas de Instagram
  y sus estadísticas, y contar las conversaciones.
- **Los límites de Meta** se aceptan:
  - el crecimiento de seguidores y el público solo existen con 100 seguidores o más;
  - no hay curva de retención por tramo, solo el tiempo medio por reel;
  - en bandejas de mensajes muy grandes, Meta puede no responder.
- **El tablero aparte** deja de hacer falta, pero no se borra: queda en su carpeta como referencia.
  Las ideas que cada persona tenga en su navegador no se migran solas.
- **El formato y el objetivo** de una idea son las listas del tablero de hoy. Cambiarlas es otra
  decisión.
- **Fuera del alcance**: conectar Agendas, Ventas y facturación al embudo; publicar o programar en
  Meta; otras redes (Facebook, TikTok), que siguen como «Próximamente» en los canales; y el
  portafolio HTML de la carpeta del tablero.
- **Un solo usuario de consola hoy**: quién hizo cada cambio sale del nombre que la persona pone en
  Ajustes, como en el chat del flyer.
