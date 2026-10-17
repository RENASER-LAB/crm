---

description: "Tareas de implementación: Rediseño del panel del CRM"
---

# Tasks: Rediseño del panel del CRM

**Input**: Documentos de diseño de `/specs/Draft/004-rediseno-panel-crm/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/panel-api.yaml](contracts/panel-api.yaml),
[quickstart.md](quickstart.md)

**Tests**: se escriben **junto a cada pieza**, en la misma tarea: Vitest en la consola y JUnit con
MockMvc en el backend. La constitución no deja publicar si falla `./mvnw verify` o `ng test`.

**Organization**: se entrega por partes, de P1 a P3:
1. armazón y login;
2. Inicio;
3. bandeja y búsqueda;
4. el resto de pantallas, una tarea por pantalla.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: se puede hacer en paralelo: otro archivo y sin depender de una tarea pendiente.
- **[Story]**: la historia a la que pertenece, de US1 a US5.

## Rutas y reglas comunes

| Abreviatura | Ruta |
|---|---|
| `UI/` | `crm-ui/src/app/` |
| `J/` | `src/main/java/com/renaser/crm/renaser_crm/` |
| `T/` | `src/test/java/com/renaser/crm/renaser_crm/` |

**Reglas para todas las tareas**:
- **Contrato**: cada endpoint de `/api/admin/panel` se fusiona en `contracts/openapi-crm.yaml`, desde
  `contracts/panel-api.yaml`, **en la misma tarea en que se crea**.
- **Seguridad**: cada endpoint nuevo va con `@ConditionalOnProperty(renaser.gestion-eventos=true)`,
  como los demás de admin, y se queda bajo `/api/admin`.
- **Maestro**: la tarea que cambie un texto o un id que usen los flujos `e2e/maestro/00` a `05`
  actualiza ese flujo **en el mismo cambio**. Los textos que hoy se usan son:
  - «Eventos», en `00-humo.yaml`;
  - `/login?volver=` y el botón «Entrar», en `comun/entrar.yaml`;
  - «Plantillas de WhatsApp» y el id `Plantillas`, en `comun/crear-plantilla.yaml` y
    `comun/esperar-estado-plantilla.yaml`.
- **Datos**: ninguna pantalla muestra un número, un nombre ni un gráfico inventado. Sin datos se
  ve un estado vacío (FR-033), y lo que no existe aparece como «Próximamente».
- **Legibilidad 40+** (FR-031): letra de 16 px, nunca menos de 14 px; contraste de 7:1 en el texto
  secundario; controles de 44 px con el dedo y de 40 px con el ratón; foco visible.

---

## Phase 1: Setup

- [X] T001 Instalar `@angular/aria` y `@angular/cdk` en la línea 22.1, la de `@angular/core` 22.1.6, en `crm-ui/package.json` y `crm-ui/package-lock.json`. **Antes de instalar**, consultar con `npm view` la versión exacta (hoy, 22.1.8) y el tamaño de cada paquete, y **confirmarlos con el dueño**. Después, `npm run build` sin avisos de presupuesto y `ng test` en verde. **Hecho el 02/10**: instalados `@angular/cdk` y `@angular/aria` fijados en `22.1.8`, con el sí del dueño. La build sale sin avisos y pasan las 397 pruebas. Las 13 vulnerabilidades de `npm audit` ya estaban antes; las de `@angular/router` y `piscina` se arreglan subiendo Angular a 22.2, que queda como tarea aparte.

---

## Phase 2: Foundational

**Purpose**: el sistema de diseño que usan todas las historias.

**⚠️ CRITICAL**: ninguna historia empieza antes de terminar esta fase.

- [X] T002 Escribir los tokens nuevos en `crm-ui/src/styles.scss`, siguiendo R3:
  - lateral marino `#0f1b3d` con texto `#cbd5e1`;
  - acento por defecto `#1d4ed8`, con el blanco encima;
  - área de trabajo gris muy claro, y tarjetas blancas con radio de 14 px y sombra mínima;
  - texto secundario con 7:1 o más;
  - variantes en `:root[data-tema='oscuro']`, donde el lateral sigue marino.

  No tocar los tokens `--puerta-*`. Añadir una prueba, `UI/shared/ui/contraste.spec.ts`, que lea los pares de tokens y falle si alguno baja de 7:1 en el texto secundario o de 4,5:1 en el texto sobre el acento.

  **Hecho el 02/10**, con la paleta que aprobó el dueño en la entrevista:
  - `core/apariencia` marca `<html data-consola>` en las pantallas de la consola, y los roles nuevos solo se aplican bajo ese atributo. Así las públicas (`/pase`, `/entrada` y legales), el login y el escáner conservan sus colores, como pide FR-034. Comprobado en el navegador.
  - La escala `--c-*` no cambia, porque 56 sitios de las pantallas la usan directamente; cada pantalla se ajusta en su tarea de US5.
  - `--acento` tampoco cambia, porque `'tinta'` depende de él. Lo cambia T003.
  - `contraste.spec.ts` mide 11 parejas en claro y en oscuro, y comprueba que las públicas y los tokens de la puerta no cambian. Se verificó que falla si el gris del lateral baja a `#94a3b8` (6,58:1).
  - Pasan 421 pruebas y la build sale sin avisos.
- [X] T003 Hacer del azul el acento por defecto en `UI/core/apariencia/apariencia.ts` y `crm-ui/src/styles.scss`, sin romper «Tinta»:
  - un acento nuevo `'azul'`, el primero de `ACENTOS` y el de `APARIENCIA_POR_DEFECTO`. Como `'tinta'`, **no escribe variables en línea**, porque su valor cambia con el tema: `#1d4ed8` en claro y `#2f5fe0` en oscuro;
  - en `styles.scss`, bajo `:root[data-consola]`, `--acento: var(--azul)` y `--sobre-acento: var(--sobre-azul)`;
  - `'tinta'` pasa a marcar `<html data-acento='tinta'>`, y el CSS le devuelve la tinta de siempre: `#18181b` en claro y `#ececef` en oscuro;
  - quien ya guardó `'tinta'` u otro color en `crm.apariencia` lo conserva. Solo cambia el acento de quien no eligió ninguno.

  Prueba en `UI/core/apariencia/apariencia.spec.ts` con los tres casos, y ampliar `UI/shared/ui/contraste.spec.ts` para que mida el acento por defecto en claro y en oscuro.

  **Hecho el 02/10.** El diseño final, más sencillo de lo previsto:
  - Solo se marca el azul, con `<html data-acento="azul">`. La tinta no lleva marca: es lo que el CSS pinta sin ella.
  - **Migración, decidida por el dueño**: hasta ahora se guardaba el objeto entero con cualquier cambio, así que un `'tinta'` guardado no era una elección. Lo guardado lleva ahora `version: 2`, y `migrar()` pasa a azul lo anterior que diga `'tinta'`. Lo hace **solo al leer del almacenamiento**.
  - Al probarlo con un clic real en Ajustes apareció un fallo: con la migración dentro de `sanear()`, que también usa `actualizar()`, **no se podía elegir «Tinta»**. Se movió la migración a la lectura y se añadió una prueba del store que lo reproduce.
  - Comprobado en el navegador: lo antiguo se ve en azul, «Tinta» elegida se guarda con versión 2 y se conserva al recargar.
  - Pasan 434 pruebas y la build sale sin avisos.
- [X] T004 [P] Crear `UI/shared/ui/avatar.ts`, con las iniciales dentro de un círculo, `UI/shared/ui/etiqueta.ts`, con los estados y las etiquetas con texto y no solo con color, y `UI/shared/ui/contador.ts`, que muestra «99+» por encima de 99. Cada uno con su `.spec.ts`.

  **Hecho el 02/10**, con las decisiones de la entrevista:
  - **Avatar** con un color por persona: 6 tonos (`--tono-N-*`, todos ≥7:1 en claro y en oscuro), elegidos por FNV-1a del nombre, sin importar tildes ni mayúsculas. Sin letras, muestra «?». Nunca baja de 14 px. Es decorativo, salvo con `describir`.
  - **Contador**: el rojo es solo para lo urgente, con un token propio `--urgente` (`#b42318`, 6,6:1 con blanco; el rojo de la captura daba 4,8). El azul es para avisos y el gris para las pestañas. Con 0 no se pinta, y para el lector de pantalla da el número exacto.
  - **Etiqueta** (no `chip`, que en la consola ya es el botón de filtro), con los tonos ok, info, aviso, mal, neutro y acento. Siempre lleva texto, y el icono es opcional.
  - `contraste.spec.ts` mide también estos colores, mezclando los fondos semitransparentes del oscuro.
  - Pasan 471 pruebas. Todavía no se usan en ninguna pantalla.
- [X] T005 [P] Crear `UI/shared/ui/tarjeta.ts`, con título, acción «Ver todo» opcional y estados de carga y de error propios; `UI/shared/ui/estado-vacio.ts`, que explica qué irá ahí; y `UI/shared/ui/proximamente.ts`, que se ve deshabilitado, no navega y avisa al pulsarlo. Cada uno con su `.spec.ts`.

  **Hecho el 02/10**:
  - **Tarjeta**: título (h2 o h3) ligado a la sección, acciones a la derecha, «Ver todo» opcional, y estados propios de carga (el `.esqueleto` de siempre, anunciado) y de error (avisa en su sitio, con «Reintentar»).
  - **Estado vacío**: dice qué irá ahí y cómo llenarlo, con una acción opcional y nunca con números.
  - **Próximamente**, con la decisión de la entrevista: no es un botón `disabled`, sino `aria-disabled`, así que se puede enfocar y pulsar. Al pulsarlo sale **un globo al lado**: «Llamadas todavía no está en el CRM.», en el overlay del CDK (para que no lo recorte el lateral), con `role="status"` y cierre solo a los 4 s, con Esc o al pulsar fuera. Sin fechas prometidas.
  - Se añadió `@angular/cdk/overlay-prebuilt.css` a los estilos de `crm-ui/angular.json`.
  - Pasan 484 pruebas. La colocación real del globo se comprueba en el navegador en T012, cuando entre en el lateral.
- [X] T006 [P] Crear `UI/shared/ui/pestanas.ts` sobre las pestañas de `@angular/aria`: navegables con el teclado y con un contador opcional por pestaña. Con su `.spec.ts`. Depende de T001.

  **Hecho el 02/10**:
  - Dos variantes de las capturas: `pildora`, para los filtros de la bandeja, con la activa rellena de acento; y `subrayado`, para las secciones de una ficha.
  - La selección es explícita (Enter o Espacio), para que recorrer las pestañas con las flechas no lance una petición por cada una.
  - El contenido entra una vez y se pinta en el panel elegido.
  - Aria exige `ngTabContent` en cada panel. Sin él, avisaba por consola con el elemento, y jsdom no lo podía imprimir: así se descubrió.
  - Se añadió un espacio invisible entre la etiqueta y el contador, para que el lector de pantalla no lea «Todas243».
  - Pasan 490 pruebas.
- [X] T007 [P] Añadir a `UI/shared/icono.ts` los iconos nuevos: buscar, campana, flecha, WhatsApp, Facebook, Instagram, TikTok, llamadas, tickets, redes sociales, equipo, base de conocimiento y descargar. Son glifos simples, no logotipos de marca. Ampliar su prueba.

  **Hecho el 02/10**:
  - 13 iconos nuevos: `buscar`, `campana`, `desplegar` (el chevrón del submenú), `descargar`, `llamadas`, `tickets`, `redes`, `equipo`, `conocimiento`, `whatsapp`, `facebook`, `instagram` y `tiktok`. `flecha` y `cerrar` ya existían.
  - **Decisión del dueño**: los canales llevan glifos propios de un trazo, con su color de marca.
  - Los colores van en tokens `--canal-X` (fondo claro) y `--canal-X-sobre-oscuro` (lateral marino y tema oscuro). Todos tienen 3:1 o más; el verde de WhatsApp es `#0f7a3d`, porque el oficial no llega a 2:1 sobre blanco.
  - Nuevos `UI/shared/canales.ts` (canal → etiqueta, icono y colores) y `UI/shared/icono.spec.ts`, que antes no existía.
  - Pasan todas las pruebas. El dueño revisa los glifos en una muestra generada desde el propio `icono.ts`.
- [X] T008 [P] Crear `UI/shared/numeros.ts`:
  - miles y decimales en formato es-PE, como en las capturas: «1,248» y «6.8%» (decisión del dueño en la entrevista de T008);
  - porcentaje con un decimal;
  - variación, que devuelve nulo si el valor anterior es nulo o 0, y nunca «∞» ni un 0 % falso;
  - «hace 2 min» en hora de Lima.

  Con su `UI/shared/numeros.spec.ts`.

  **Hecho el 02/10**:
  - `miles` («1,248»), `porcentaje` («6.8%», «25%»), `variacion` (nula si no hay con qué comparar) y `describirVariacion` (dirección para la flecha y texto; 0 se lee «Sin cambios»).
  - `haceCuanto` (hace un momento, hace N min, hace N h, ayer, hace N días o la fecha) cuenta los días en `America/Lima`, así que «ayer» es el ayer de Lima en cualquier máquina. En es-PE, septiembre se abrevia «set.».
  - Sin dato, «—», como `fechas.ts`.
  - La entrevista corrigió el formato de la especificación (de «1 248» a «1,248»).
  - Pasan 544 pruebas.

**Checkpoint**: el sistema de diseño está listo. Ya se pueden empezar las historias.

---

## Phase 3: User Story 1 - Trabajar dentro del armazón nuevo (Priority: P1) 🎯 MVP

**Goal**: el lateral, la barra superior, el login y el acceso al escáner con el aspecto nuevo, sin
romper ninguna pantalla.

**Independent Test**: abrir cada una de las 27 rutas. Todas aparecen dentro del armazón, con el ítem
correcto activo, los «Próximamente» no navegan y las pruebas siguen en verde. Es la sección 1 de
[quickstart.md](quickstart.md).

- [X] T009 [P] [US1] Crear `GET /api/admin/panel/canales`, con los estados `CONECTADO` (proveedor `meta` con `phone-number-id`), `PRUEBA` (proveedor `fake`), `SIN_CONECTAR` y `PROXIMAMENTE` (todo lo que no sea WhatsApp):
  - en `J/api/PanelAdminController.java`, con su vista en `J/api/dto/PanelCanales.java`;
  - leyendo `renaser.canal.proveedor` y `renaser.meta.phone-number-id` de la configuración, **sin importar nada de `whatsapp/`**;
  - con la ruta fusionada en `contracts/openapi-crm.yaml`.

  Prueba en `T/PanelAdminIT.java` con los dos proveedores y la respuesta con `gestion-eventos` apagado. `EstructuraModulithTest` en verde.

  **Hecho el 02/10**:
  - `PanelCanales.de(proveedor, phoneNumberId)` es pura: `meta` con número es `CONECTADO`, sin número `SIN_CONECTAR`, y `fake` es `PRUEBA`. El resto, `PROXIMAMENTE`.
  - El controlador lee la configuración con `@Value`, sin importar `whatsapp/`.
  - Los casos de `meta` se prueban en `T/api/PanelCanalesTest.java`, porque encender `meta` en un IT activaría la pasarela real. `PanelAdminIT` prueba el cableado con `fake`, y `GestionEventosApagadaIT` comprueba el 404 con el interruptor apagado.
  - La ruta se fusionó en `contracts/openapi-crm.yaml`. `EstructuraModulithTest` sigue en verde.
- [X] T010 [P] [US1] Crear `UI/core/panel/panel.service.ts`, el cliente de `/api/admin/panel`, por ahora con `canales()`. Las demás rutas se añaden en la tarea que crea cada endpoint. Con su `.spec.ts`.

  **Hecho el 02/10**: `PanelApi.canales()` con los tipos a mano (`EstadoCanal`, `PanelCanales`), sin regenerar el cliente en esta rama para no chocar con el de la 003. `etiquetaEstadoCanal()` da el texto de cada estado. 3 pruebas.
- [X] T011 [US1] Reordenar `UI/core/navegacion/navegacion.ts` en el orden de FR-003:
  1. Inicio y Conversaciones;
  2. Eventos, Bot y Plantillas;
  3. Personas: Contactos, Interesados, Asistentes y Oportunidades;
  4. Puerta: Escáner;
  5. Resultados: KPIs y Métricas;
  6. Próximamente: Llamadas, Tickets, Redes sociales, Gestión de equipo y Base de conocimiento;
  7. Ajustes, al pie.

  Se mantienen las etiquetas «Eventos» y «Plantillas». Actualizar su prueba.

  **Hecho el 02/10**: el grupo 2 se titula «Campaña» (entrevista). Los cinco «Próximamente» van en `PROXIMAMENTE`, sin ruta, fuera de `TODOS`, así que nunca se marcan activos ni entran en las migas. Las migas pasan a «Personas / Asistentes», «Campaña / Eventos», etc. 7 pruebas.
- [X] T012 [US1] Rehacer el lateral en `UI/app.html`, `UI/app.scss` y `UI/app.ts`:
  - la marca de Apariencia y los grupos;
  - el ítem activo como píldora azul, y el contador de la bandeja con las que necesitan a una persona, desde `GET /api/conversaciones?pendientes=true`, actualizado sin recargar;
  - los ítems «Próximamente», que no navegan;
  - el bloque «Canales conectados», que lee `canales()`;
  - plegado a iconos, guardado en `crm.apariencia.lateralColapsado`.

  Con su `UI/app.spec.ts`. Depende de T009 a T011.

  **Hecho el 02/10** (entrevista: subtítulo «CRM de eventos»; plegado, solo WhatsApp con su punto):
  - Lateral marino en los dos temas. La píldora activa usa `--azul` siempre, aunque el acento de Ajustes sea otro, porque la tinta no se vería sobre el marino. `--lateral-ancho` pasa a 16,5 rem.
  - El contador es `app-contador` urgente con el `AtencionPendiente` que ya sondeaba cada 30 s. No hacía falta otra llamada.
  - Los «Próximamente» son `app-proximamente` sin enlace. El componente acepta `--proximamente-gap`, `--proximamente-justificar` y `--proximamente-opacidad`, y ya no hereda el fondo ni el hundido de los botones globales.
  - «Canales conectados» lee `PanelApi.canales()` con un `resource`, solo con sesión y fuera de las pantallas completas. Si no llega respuesta, WhatsApp queda «Sin comprobar».
  - Nuevos tokens `--lateral-ok`, `--lateral-aviso` y `--lateral-mal`, con su prueba de 3:1 en `contraste.spec.ts`.
  - `app.spec.ts` es nuevo, con 8 pruebas. La suite completa: 564.
  - En local, la consola 4300 habla con el backend de esta rama (`backend-004` en `.claude/launch.json`).
- [X] T013 [US1] Crear la barra superior en `UI/app.html` y `UI/app.scss`:
  - el botón del menú;
  - un buscador que por ahora, con Enter, lleva a `/contactos?q=…` (la búsqueda global llega en la historia 4);
  - la campana, con la lista de conversaciones que necesitan a una persona y un enlace a cada una;
  - el usuario, con el avatar de iniciales y el nombre de `SettingsStore.staffUsuario`, sin estado «En línea» ni rol (FR-010).

  Ampliar `UI/app.spec.ts`.

  **Hecho el 02/10** (entrevista: el selector de evento se queda junto al buscador; «Salir» va al menú del usuario; las migas se mantienen; el «Solo iconos» del pie convive con el botón de la barra):
  - La campana y el menú del usuario usan `@angular/cdk/menu`, que ya venía en el paquete instalado. Sus estilos (`.desplegable`) van en `styles.scss` porque viven en el overlay.
  - La campana pide `GET /api/conversaciones?pendientes=true&size=10` al abrirse. El número sigue saliendo del sondeo de `AtencionPendiente`. Cada aviso enlaza a `/conversaciones?id=…`, y «Ver todas» a `?vista=pendientes`.
  - El buscador con Enter lleva a `/contactos?q=…`, y Ctrl+K o ⌘K lo enfocan. Las migas se esconden por debajo de 1200 px y el buscador por debajo de 600.
  - Sin nombre en Ajustes, el usuario sale como «Sin nombre», con la pista «Pon tu nombre en Ajustes».
  - Icono nuevo `menu`.
  - Maestro: `e2e/maestro/comun/entrar.yaml` ya no espera «Salir», sino el `id` `buscador`. No se pudo correr porque Maestro no está instalado en este equipo; queda para T017.
  - 9 pruebas más en `app.spec.ts`; la suite completa: 573.
- [X] T014 [US1] Adaptar `UI/shared/menu-movil.ts` a los grupos nuevos, con los «Próximamente» deshabilitados. Con su prueba.

  **Hecho el 02/10**:
  - La hoja «Más» ya leía `SECCIONES`, así que hereda los grupos nuevos. Le añadí «Próximamente» al final, con `app-proximamente` de 44 px (`--proximamente-alto`).
  - El globo viejo (`.alerta`) pasa a `app-contador` urgente.
  - Los títulos de grupo pasan de `--texto-ter` (4,5:1) a `--texto-sec` (7:1), como pide la regla 40+.
  - En la barra, por debajo de 480 px, queda solo el logo de la marca, para que quepan el selector, la campana y el avatar.
  - `menu-movil.spec.ts` es nuevo, con 6 pruebas.
- [X] T015 [P] [US1] Dar el aspecto nuevo al login en `UI/features/login/login-page.ts`: colores, logo y tipografía. **Misma lógica**: `core/auth/sesion.ts` no se toca, el parámetro `?volver=` y el botón «Entrar» se mantienen y `e2e/maestro/comun/entrar.yaml` sigue pasando. Con su prueba.

  **Hecho el 02/10** (entrevista: pantalla partida):
  - A la izquierda el marino del lateral con la marca de Apariencia y «CRM de eventos». A la derecha, el formulario con el título «Entrar al panel» y el botón azul. En el celular queda solo el formulario, con la marca arriba.
  - No cambian ni la lógica ni los textos y atributos que usa Maestro (`name="clave"`, «Clave del panel», «Entrar»). `core/auth/sesion.ts` está intacto.
  - `login-page.spec.ts` es nuevo, con 5 pruebas: la marca, la clave buena con `?volver=`, el `?volver=` externo, la clave mala y la sesión vencida.
- [X] T016 [P] [US1] Dar el estilo nuevo solo al acceso y al marco del escáner en `UI/features/checkin/scanner.ts`. Las pantallas de resultado verde, amarillo y rojo, los tokens `--puerta-*` y el funcionamiento sin conexión **no cambian**. Con una prueba que lo verifique.

  **Hecho el 02/10**:
  - Mientras se escanea, el fondo pasa de `#18181b` a `--lateral-fondo`. «← Consola» y «Registrar a mano» pasan a píldoras de 44 px.
  - Las esquinas del visor se redondean y siguen blancas, que es lo que más se ve en un pasillo oscuro. El barrido toma el azul claro.
  - Los tres veredictos, los chips de estado, la cola sin conexión y los `--puerta-*` no se tocan.
  - `scanner-marco.spec.ts` (5 pruebas) lee la fuente y falla si cambia un veredicto. No monta el componente, porque abriría la cámara y la cola.
- [ ] T017 [US1] Revisión visual del armazón contra la captura de referencia de la bandeja (su lateral y su barra superior): tema claro y oscuro, a 1366 y a 1920 px, en la vista previa. Recorrer las 27 rutas y la sección 1 de `specs/Draft/004-rediseno-panel-crm/quickstart.md`. Correr `npm --prefix crm-ui test`, `./mvnw verify` y Maestro `00`.

  **Revisado el 02/10 (queda abierta por dos puntos)**:
  - ✅ Barrido automático de las 19 rutas de la consola, a 1366 px en claro y a 1920 px en oscuro. Todas salen dentro del lateral y la barra, con el ítem activo y las migas correctos y sin desbordamiento horizontal. `/variantes/:id` no marca ítem porque no está en el menú, igual que antes.
  - ✅ Las 7 pantallas completas (login, escáner, pase, entrada y legales) quedan fuera del armazón.
  - ✅ Probado a mano: el globo de «Llamadas», el plegado recordado, «Canales conectados» con `fake` («En prueba»), la campana, el menú del usuario, Ctrl+K y el buscador, la hoja «Más» y el login en escritorio y celular.
  - ✅ `npm --prefix crm-ui test`: 589 pruebas en verde.
  - ✅ `./mvnw verify`: 760 pruebas, 0 fallos. Se corrió con `DATABASE_URL` apuntando a un puerto cerrado, para que los IT `@PostgresDisponible` se salten y no borren la base de desarrollo (38 saltadas).
  - ⏳ Maestro `00`: no está instalado en este equipo. `comun/entrar.yaml` ya espera el `id` `buscador`.
  - ⏳ La comparación final con las dos capturas de referencia la hace el dueño en http://localhost:4300.

**Checkpoint**: primera entrega: el panel entero con el armazón nuevo.

---

## Phase 4: User Story 2 - Empezar el día en un Inicio útil (Priority: P1)

**Goal**: Inicio como el tablero de la referencia, con datos reales.

**Independent Test**: con datos de una semana, cada número coincide con su pantalla de detalle y,
con la base vacía, no aparece ningún número inventado. Es la sección 2 de
[quickstart.md](quickstart.md).

### Backend (en paralelo con los gráficos de la consola)

Estas cinco tareas comparten `J/api/PanelAdminController.java`, `J/api/PanelLector.java` y
`T/PanelAdminIT.java`, así que van en orden. `PanelLector` usa SQL de solo lectura con `JdbcClient`,
como `KpisLector`. Cada tarea fusiona su ruta en `contracts/openapi-crm.yaml` y añade su método en
`UI/core/panel/panel.service.ts`.

- [X] T018 [US2] Crear `GET /api/admin/panel/indicadores?periodo=SEMANA|MES`, con `SEMANA` por defecto: los últimos 7 días en hora de Lima, y el periodo anterior de la misma duración:
  - `LEADS_NUEVOS`: el primer contacto de cada teléfono dentro del periodo, el más temprano entre `interesado.primer_contacto`, `asistente.creado_en` y `conversacion.creado_en`;
  - `NECESITAN_PERSONA`: con `anterior` nulo;
  - `INSCRITOS`;
  - `ASISTENCIA_ULTIMO_EVENTO`: los escaneados distintos frente a `total` registrados, con `anterior` nulo y `eventoId` y `evento` nulos si todavía no hubo ninguno.

  Reglas de data-model.md: `variacion` va como «Porcentaje con un decimal. **Nulo** si `anterior` es nulo o 0». Vista en `J/api/dto/PanelIndicadores.java`. Casos en `T/PanelAdminIT.java`: la semana anterior en 0, la base vacía y el corte de medianoche en Lima.

  **Hecho el 02/10** (entrevista: ventana móvil de 7 o 30 días; «lead nuevo» es el primer contacto del teléfono; la asistencia es la del último evento que ya empezó; se trabaja por bloques visibles, T018 → T027, T019 → T023…):
  - `PanelPeriodo` (`SEMANA` y `MES`) calcula los dos rangos en días de Lima. `PanelLector` usa el mismo estilo que `KpisLector` (`EntityManager` con SQL nativo, no `JdbcClient`) para que todo el paquete lea igual.
  - Para que las cifras cuadren, cada una se cuenta como en su pantalla de detalle:
    - los inscritos, como en KPIs (por fecha de alta, sin filtrar por estado);
    - la asistencia, como en Métricas (escaneados distintos frente a todos los registrados);
    - «necesitan a una persona», con `ConversacionConsultaService`, el mismo criterio de la bandeja y la campana.
  - Lo nulo no viaja (`non_null`): la consola trata la ausencia como nulo.
  - Pruebas: `T/api/PanelPeriodoTest.java` (4) y 4 casos más en `T/PanelAdminIT.java`:
    - la base vacía;
    - la semana, con el corte a las 00:05 y a las 23:55 de Lima;
    - el mes;
    - un periodo desconocido (400).

    `GestionEventosApagadaIT` comprueba también el 404 con el interruptor apagado.
- [ ] T019 [US2] Crear `GET /api/admin/panel/origenes?periodo=` con `LANDING`, `CTWA`, `WHATSAPP` e `IMPORTACION`:
  - para los inscritos, el origen sale de `consentimiento.canal_origen`;
  - para los leads sin inscripción, el origen es `WHATSAPP`, con un `desglose` por `interesado.origen` (`MENU`, `INSCRIPCION_A_MEDIAS` o `CONSULTA`);
  - «Solo aparecen los orígenes que tienen al menos un lead en el periodo».

  Vista en `J/api/dto/PanelOrigenes.java`. Prueba en `T/PanelAdminIT.java`.
- [ ] T020 [US2] Crear `GET /api/admin/panel/conversion?periodo=`: «uno por día del periodo, sin huecos», con la `tasa` **nula si `leads` vale 0**, más la tasa del periodo y su variación. Vista en `J/api/dto/PanelConversion.java`. Prueba en `T/PanelAdminIT.java`.
- [ ] T021 [US2] Crear `GET /api/admin/panel/campanas?periodo=`: los registros de cada campaña con la lógica de `EmbudoCampanas`, más los leads de `interesado.campana_id` y las conversaciones de `bot_recorrido.campana_id` con el paso `CAMPANA_ENTRADA`. La `conversion` es **nula si `leads` vale 0**, y las filas van ordenadas por inscritos, de mayor a menor. Vista en `J/api/dto/PanelCampanas.java`. Prueba en `T/PanelAdminIT.java`.
- [ ] T022 [US2] Crear `GET /api/admin/panel/actividad?limite=`, con un tope de 20 por defecto y 50 como máximo. Los tipos son `MENSAJE_ENTRANTE`, `LEAD_NUEVO`, `INSCRIPCION` y `ESCANEO`, y `detalle` lleva como mucho 120 caracteres. Cada ítem trae un `enlace` de la consola y van del más reciente al más antiguo. Solo lectura, sin tocar `auditoria`. Vista en `J/api/dto/PanelActividad.java`. Prueba en `T/PanelAdminIT.java`.

### Consola

- [ ] T023 [P] [US2] Crear `UI/shared/graficos/donut.ts` en SVG, con el total al centro, la leyenda con cantidad y porcentaje y una tabla accesible detrás. Si hay un solo valor, se muestra como texto; si no hay datos, como estado vacío. Con su `.spec.ts`.
- [ ] T024 [P] [US2] Crear `UI/shared/graficos/linea.ts` en SVG, por días, con hueco donde la tasa es nula y con una tabla accesible. Con su `.spec.ts`.
- [ ] T025 [P] [US2] Crear `UI/shared/graficos/barras-embudo.ts`, con barras por etapa, cantidad, porcentaje y un enlace por etapa. Con su `.spec.ts`.
- [ ] T026 [P] [US2] Hacer que `UI/features/contactos/contactos-page.ts` lea `?etapa=` (y `?q=`, que usa la barra superior de T013) de la dirección y aplique ese filtro. Con su prueba.
- [X] T027 [US2] Rehacer la parte de arriba de Inicio, en `UI/features/inicio/inicio-page.ts` e `inicio-datos.ts`:
  - el saludo según la hora de Lima, con el nombre de `staffUsuario` y la fecha;
  - las 4 tarjetas de indicadores, con la variación con flecha y texto, y sin porcentaje si es nula;
  - el bloque «Lo que necesita tu atención», visible sin desplazarse a 1366 × 768 (FR-013).

  Cada bloque carga y falla por su lado. Con su prueba. Depende de T018.

  **Hecho el 02/10** (entrevista: cada tarjeta lleva a su detalle; sin evento empezado, la asistencia muestra «—» y «Aún no empezó ningún evento»):
  - El saludo va en un banner azul suave: «Buenas tardes,» y el nombre de Ajustes en grande, o solo el saludo si no hay nombre. A la derecha, «Hoy» y la fecha. El 👋 va en un `::after` decorativo.
  - Las 4 tarjetas llevan icono y etiqueta arriba, la cifra grande, la variación con flecha («Sube / Baja», verde o rojo) y una línea de comparación. Sin con qué comparar, dicen «Los 7 días anteriores: N», sin porcentaje.
  - A dónde lleva cada una:
    - Leads → Interesados;
    - Necesitan a una persona → `/conversaciones?vista=pendientes`;
    - Inscritos → `/kpis?dias=7`. KPIs acepta ahora `?dias=7|30|90` para enseñar el mismo rango;
    - Asistencia → Métricas, eligiendo antes su evento en el selector de arriba, que es como Métricas sabe cuál mostrar.
  - «Lo que necesita tu atención» pasa a tres tarjetas: conversaciones esperando, interesados calientes y el próximo evento. A 1366 × 768, el nombre del próximo evento queda a 547 px, sin desplazarse (FR-013).
  - Las columnas usan consultas de contenedor, no de ventana.
  - La lógica de las tarjetas está en `tarjetasIndicadores()` (`inicio-datos.ts`), probada aparte.
  - Pruebas: 4 casos de tarjetas, 2 de la página, y `kpis-page.spec.ts` amplía con `?dias=`. La suite: 597.
- [ ] T028 [US2] Añadir a Inicio:
  - el donut de orígenes (T019 y T023);
  - la conversión (T020 y T024);
  - el rendimiento por campaña (T021);
  - el embudo, con los conteos de `GET /api/admin/contactos` y un enlace a `/contactos?etapa=…` (T025 y T026);
  - el selector «Esta semana / Este mes».

  Con su prueba. Depende de T027.
- [ ] T029 [US2] Añadir a Inicio:
  - la actividad reciente (T022), donde «Ver todo» abre un panel con las 50 últimas, sobre el overlay de CDK;
  - los accesos rápidos de FR-018: crear un evento, ver las conversaciones pendientes, crear una plantilla, abrir el escáner y ver los resultados, con «Crear contacto» como «Próximamente».

  Con su prueba. Depende de T028.
- [ ] T030 [US2] Revisión visual de Inicio contra la captura de referencia de Inicio: tema claro y oscuro, a 1366 y a 1920 px, con la base vacía y con datos. Comprobar que cada cifra cuadra con su detalle, según la sección 2 de `specs/Draft/004-rediseno-panel-crm/quickstart.md`. `ng test` y `./mvnw verify` en verde.

**Checkpoint**: segunda entrega: el armazón e Inicio.

---

## Phase 5: User Story 3 - Atender desde la bandeja unificada (Priority: P2)

**Goal**: Conversaciones en tres columnas, sin perder nada de lo que ya hace.

> **Reemplazadas por la spec 011** (14/10/2026): T031–T036 no se hacen aquí. «Conversaciones» se rehízo en
> `specs/Draft/011-consola-unica-facil/` (pestañas Bandeja e Historial, toma, respuesta, plantillas y avisos en la
> consola, con la bandeja aparte retirada).

**Independent Test**: atender una conversación completa sin salir de la bandeja. Es la sección 3
de [quickstart.md](quickstart.md).

- [ ] T031 [US3] Pasar `UI/features/conversations/conversation-list.ts` a tres columnas: lista, chat y ficha. Por debajo de 1280 px la ficha se pliega en un panel a pedido, y por debajo de 1024 px se ve una columna cada vez, con «Volver». Con su prueba.
- [ ] T032 [US3] Rehacer la lista con las pestañas de `UI/shared/ui/pestanas.ts`, cada una con su contador desde `conteos` de `GET /api/conversaciones`:
  - Todas;
  - No leídas (`sinLeer`);
  - Necesitan a una persona (`pendientes`);
  - Las atiendo yo (`ultimo=EQUIPO`);
  - Las lleva el bot (`ultimo=BOT`).

  Cada fila lleva avatar, nombre, canal, último mensaje, hace cuánto y no leídos. Con su prueba.
- [ ] T033 [US3] Rehacer el chat y el compositor en `UI/features/conversations/conversation-list.ts` y `UI/features/conversations/responder.ts`:
  - los mensajes agrupados por día, con la hora y el estado de entrega;
  - los adjuntos como tarjeta con nombre, tamaño y descarga, si el mensaje trae esos datos. Si no, se muestra lo que hay hoy, sin inventar el tamaño;
  - los atajos que existen: plantilla aprobada, respuestas rápidas de `respuestas-rapidas.ts` y nota;
  - «Crear ticket», «Crear lead» y «Tomar la conversación» como «Próximamente»;
  - la regla de las 24 horas, explicada cuando bloquea.

  Ampliar `responder.spec.ts`.
- [ ] T034 [US3] Crear la ficha en `UI/features/conversations/ficha-contacto.ts`, a partir de `GET /api/admin/contactos/{clave}` con el `contactoId` de la conversación:
  - datos de contacto, origen, primer contacto y etapa de cada evento;
  - etiquetas, que se añaden con `POST …/etiquetas` y se quitan con `DELETE`;
  - notas, con `POST …/notas`;
  - la actividad, de `linea`;
  - las acciones rápidas que existan.

  Con su `.spec.ts`.
- [ ] T035 [US3] Comprobar en la bandeja nueva que se conserva todo lo de FR-028: buscar, filtrar por evento, el resumen de IA (`resumen-ia.ts`), el interruptor general del bot y responder. Ampliar las pruebas existentes de `UI/features/conversations/`. Actualizar `e2e/maestro/03-flujo-de-mensajes.yaml` si cambió algún texto o id que use.
- [ ] T036 [US3] Revisión visual de la bandeja contra su captura de referencia: tema claro y oscuro, a 1920, 1366, 1100 y 900 px. Sección 3 de `specs/Draft/004-rediseno-panel-crm/quickstart.md`.

---

## Phase 6: User Story 4 - Encontrar a cualquiera desde cualquier pantalla (Priority: P2)

**Goal**: la búsqueda global por nombre, teléfono o correo, con un atajo de teclado.

**Independent Test**: encontrar al mismo contacto por su nombre, por «987 654» y por su correo,
desde tres pantallas. Es la sección 4 de [quickstart.md](quickstart.md).

- [ ] T037 [P] [US4] Crear `GET /api/admin/panel/buscar?q=` en `J/api/PanelAdminController.java` y `J/api/PanelLector.java`:
  - **400** si `q` tiene menos de 2 caracteres, o menos de 3 dígitos si se busca un teléfono;
  - como mucho 10 resultados;
  - «si el texto contiene dígitos, se comparan solo esos dígitos con el teléfono»;
  - busca también por **correo**, por nombre de asistente e interesado y por `asistente.email`;
  - indica en `coincide` si fue por `NOMBRE`, `TELEFONO` o `EMAIL`, y devuelve la `clave` de la ficha y el `conversacionId` si existe.

  Vista en `J/api/dto/PanelBusqueda.java`, ruta fusionada en `contracts/openapi-crm.yaml` y método en `UI/core/panel/panel.service.ts`. Casos en `T/PanelAdminIT.java`: con prefijo, con espacios, por correo y demasiado corto.
- [ ] T038 [P] [US4] Crear `UI/shared/ui/buscador-global.ts` sobre el combobox de `@angular/aria` y el overlay de `@angular/cdk`:
  - resultados con nombre, teléfono, origen y por qué coincidió;
  - con Enter lleva a `/contactos/{clave}`, o a la conversación si existe;
  - sin resultados dice que no encontró a nadie con ese dato;
  - se abre con el atajo de teclado, que dentro de la consola gana al del navegador sin bloquear el resto.

  Con su `.spec.ts`.
- [ ] T039 [US4] Sustituir en la barra superior de `UI/app.html` el buscador provisional de T013 por `buscador-global`, y comprobar la sección 4 de `specs/Draft/004-rediseno-panel-crm/quickstart.md`. Depende de T037 y T038.

**Checkpoint**: tercera entrega: la bandeja y la búsqueda.

---

## Phase 7: User Story 5 - El resto de pantallas con el estilo nuevo (Priority: P3)

> **T040 y T041 los reemplaza la spec 011** (14/10/2026): eventos y campañas se rehicieron en
> `specs/Draft/011-consola-unica-facil/` (alta en una pantalla, lista para publicar, borradores con IA).

**Goal**: las demás pantallas, una a una, con los componentes del sistema nuevo y sin cambiar lo que
hacen.

**Independent Test**: en cada pantalla, la tarea habitual da el mismo resultado que antes, sus
pruebas pasan y solo usa componentes de `UI/shared/ui`.

Cada tarea de esta fase termina con una revisión visual en tema claro y oscuro, a 1366 y a 1920
px, y con `ng test` en verde.

- [ ] T040 [P] [US5] Eventos: `UI/features/eventos/eventos-list.ts`, `evento-editor.ts`, `evento-tablero.ts` y `flujo-mensajes.ts`. Mantener los textos y los ids de `e2e/maestro/01-crear-evento-solo-nombre.yaml`, `02-campana-con-fechas-y-sede.yaml` y `03-flujo-de-mensajes.yaml`, o actualizarlos en el mismo cambio.
- [ ] T041 [P] [US5] Campañas: `UI/features/campanas/campanas-evento.ts`, `campana-form.ts`, `variante-detalle.ts`, `embudo-campana.ts`, `aprobar.ts`, `hallazgos.ts`, `vista-previa.ts`, `guia-variante.ts` y `enlace-whatsapp.ts`. Quitar `UI/features/campanas/campanas.css` cuando quede sin uso. Mantener `e2e/maestro/02-campana-con-fechas-y-sede.yaml`.
- [ ] T042 [P] [US5] Contactos: `UI/features/contactos/contactos-page.ts` y `contacto-ficha.ts`.
- [ ] T043 [P] [US5] Interesados: `UI/features/interesados/interesados-page.ts`.
- [ ] T044 [P] [US5] Asistentes: `UI/features/attendees/attendee-list.ts` y `attendee-detail.ts`.
- [ ] T045 [P] [US5] Oportunidades: `UI/features/oportunidades/oportunidades-page.ts`.
- [ ] T046 [P] [US5] Bot: `UI/features/bot/bot-page.ts`, `flujos-evento.ts`, `interruptor-bot.ts`, `redactar-ia.ts` y `vista-whatsapp.ts`.
- [ ] T047 [P] [US5] Plantillas: `UI/features/plantillas/plantillas-page.ts` y `plantilla-editor.ts`. Mantener «Plantillas de WhatsApp», el id `Plantillas` y los textos de `e2e/maestro/04-plantillas.yaml` y `05-plantilla-en-paso.yaml`.
- [ ] T048 [P] [US5] KPIs: `UI/features/kpis/kpis-page.ts`.
- [ ] T049 [P] [US5] Métricas: `UI/features/metrics/metrics-panel.ts`.
- [ ] T050 [P] [US5] Ajustes: `UI/features/settings/settings-page.ts` y `apariencia-ajustes.ts`. El selector de acento muestra el azul como opción por defecto y conserva `'tinta'`.

---

## Phase 8: Polish & Cross-Cutting Concerns

- [ ] T051 [P] Auditoría de accesibilidad en todas las pantallas rediseñadas: ningún texto por debajo de 14 px, 7:1 en el texto secundario, foco visible, navegación con teclado por el menú, las pestañas y el buscador, y nada que dependa solo del color. Corregir en el archivo de cada pantalla y anotar el resultado en `specs/Draft/004-rediseno-panel-crm/quickstart.md`.
- [ ] T052 [P] Documentar el sistema de diseño (tokens, componentes de `shared/ui` y `shared/graficos`, reglas de 40+ y «Próximamente») en una sección nueva de `crm-ui/README.md`.
- [ ] T053 [P] Anotar como pendiente la deuda del contrato (R6) en `docs/PENDIENTES-campanas-fechas-plantillas.md`: `/api/conversaciones*`, `/api/admin/kpis`, `/api/admin/contactos*`, `/api/admin/interesados`, `/api/admin/oportunidades*` y `/api/admin/bot/*` funcionan pero no están en `contracts/openapi-crm.yaml`.
- [ ] T054 Correr `npm --prefix crm-ui test`, `./mvnw verify` y los flujos de Maestro `00` a `05`, y que todo pase.
- [ ] T055 Recorrer `specs/Draft/004-rediseno-panel-crm/quickstart.md` de punta a punta, con la base vacía y con datos, y anotar los resultados.
- [ ] T056 Abrir el PR de `004-rediseno-panel-crm` hacia `main`. No se fusiona el día de un evento, porque `main` se despliega solo. Sin migraciones, no hace falta respaldo previo de la base.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (1)**: no depende de nada. T001 espera el sí del dueño a la versión y al tamaño.
- **Foundational (2)**: depende de T001 y **bloquea todas las historias**.
- **US1 (3)**: depende de la fase 2.
- **US2 (4)**: depende de US1, porque Inicio vive dentro del armazón.
- **US3 (5)** y **US4 (6)**: dependen de US1. Son independientes de US2 y entre sí.
- **US5 (7)**: depende de la fase 2 y de US1. Cada pantalla es independiente.
- **Polish (8)**: va al final de las historias que se entreguen.

### User Story Dependencies

```text
T001 ─► Fase 2 ─► US1 ─┬─► US2 (Inicio)
                       ├─► US3 (bandeja) ─┐
                       ├─► US4 (búsqueda) ┴─► 3.ª entrega
                       └─► US5 (11 pantallas, cada una sola)
```

### Within Each User Story

- La prueba va en la misma tarea que la pieza, y la tarea se cierra en verde.
- Primero el endpoint, con su contrato, y después la consola que lo usa. Los gráficos (T023 a
  T025) no dependen del backend.
- Las tareas que comparten `PanelAdminController.java`, `PanelLector.java`, `PanelAdminIT.java` o
  `inicio-page.ts` van en orden: no llevan [P] entre sí.

### Parallel Opportunities

- **Fase 2**: T004, T005, T006, T007 y T008 a la vez (T006, después de T001).
- **US1**: el backend (T009) y la consola (T010, T015 y T016) a la vez.
- **US2**: los cinco endpoints (T018 a T022, en orden entre sí) en paralelo con los gráficos y
  Contactos (T023 a T026).
- **US4**: el endpoint (T037) y el buscador (T038) a la vez.
- **US5**: las 11 pantallas (T040 a T050) a la vez.

---

## Parallel Example: User Story 2

```bash
# Backend y consola por su lado:
Task: "T018 GET /api/admin/panel/indicadores en J/api/PanelAdminController.java"
Task: "T023 Donut SVG en UI/shared/graficos/donut.ts"
Task: "T024 Línea SVG en UI/shared/graficos/linea.ts"
Task: "T025 Barras del embudo en UI/shared/graficos/barras-embudo.ts"
Task: "T026 ?etapa= en UI/features/contactos/contactos-page.ts"
```

## Parallel Example: User Story 5

```bash
Task: "T040 Eventos con el estilo nuevo"
Task: "T042 Contactos con el estilo nuevo"
Task: "T047 Plantillas con el estilo nuevo"
```

---

## Implementation Strategy

### Primera entrega (MVP): fases 1 a 3

T001 a T017: el sistema de diseño, el armazón nuevo, el login y el acceso al escáner. Ya cambia la
cara de todo el panel sin tocar ninguna pantalla. **Parar y validar** con la sección 1 de la guía.

### Entregas siguientes

1. **US2 (T018 a T030)**: Inicio. Es la pantalla que más se ve.
2. **US3 y US4 (T031 a T039)**: la bandeja y la búsqueda.
3. **US5 (T040 a T050)**: una pantalla por entrega, sin bloquear las demás.

Cada entrega se valida con su sección de [quickstart.md](quickstart.md) y su revisión visual
contra las capturas.

### Una tarea a la vez

Se sigue el método SDD acordado:
1. entrevista sobre las decisiones de la tarea;
2. implementación con su prueba;
3. verificación;
4. revisión del dueño;
5. la tarea se marca `[X]`.

Así lo piden la constitución y `docs/07-speckit.md`.

---

## Notes

- Una tarea marcada [P] toca otro archivo y no depende de nada pendiente.
- Los commits siguen Conventional Commits y van **sin líneas de atribución**.
- Nada de esto se despliega el día de un evento.
- La 003 de flyers se retoma después de esta especificación, y su pantalla se hará con el sistema de
  diseño nuevo.
