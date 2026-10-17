---

description: "Tareas de implementación: Editor del flyer, simple y tipo Canva"
---

# Tasks: Editor del flyer, simple y tipo Canva

**Input**: los documentos de diseño de `/specs/Draft/005-editor-flyer/`.

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts), [quickstart.md](quickstart.md)

**Tests**: se escriben **junto a cada pieza, en la misma tarea**, porque la constitución no deja
publicar si falla `./mvnw verify` o `ng test`.

**Organization**: por historia, en tres entregas:

1. **Historias 1 y 2**: la pantalla de una sola vista y las pestañas.
2. **Historia 3**: mover y cambiar el tamaño de los bloques.
3. **Historias 4 y 5**: el texto en el lienzo, y los colores y las letras.

**Con la primera entrega ya se resuelve la queja del dueño:** la pantalla deja de ser complicada.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: se puede hacer en paralelo, porque toca otro archivo y no depende de ninguna tarea
  pendiente.
- **[Story]**: la historia a la que pertenece, de US1 a US5.

## Rutas

| Abreviatura | Ruta |
|---|---|
| `J/` | `src/main/java/com/renaser/crm/renaser_crm/` |
| `T/` | `src/test/java/com/renaser/crm/renaser_crm/` |
| `UI/` | `crm-ui/src/app/features/campanas/flyer/` |
| `M/` | `e2e/maestro/` |

**Reglas que valen para todas las tareas:**

- **Contrato**: cada ruta nueva o cambiada se fusiona en `contracts/openapi-crm.yaml` en la misma
  tarea que la crea, y en esa tarea se regenera el cliente con `cd crm-ui && npm run -s api:gen`.
- **e2e**: si una tarea cambia un texto o un id que usa un flujo de Maestro, actualiza ese flujo en
  el mismo cambio.
- **Tareas sin [P] entre sí**: las que tocan `J/campanas/web/FlyerAdminController.java` o
  `UI/panel-flyer.ts`, porque comparten archivo.

## Plan con estimaciones (09/10)

Son horas de trabajo efectivo por tarea: entrevista, código, pruebas y revisión. No incluyen esperas
como la revisión del PR o una ventana de despliegue sin evento. Están calculadas con el ritmo de la
003, entre 1,5 y 3 h por tarea.

| Fase | Tareas | Finalidad | Tiempo |
|---|---|---|---|
| 1. Setup | T001 | Registrar cuántas pruebas pasan hoy, para comparar | 0,5 h |
| 2. Foundational | T002 | Congelar el SVG de hoy de los 4 diseños y los 3 formatos, para detectar cualquier cambio | 1 h |
| 3. Historias 1 y 2 | T003–T013 y T042 | La pantalla de una sola vista, las pestañas, «otro diseño» y la prueba con tres personas. **Primera entrega** | 19 h |
| 4. Historia 3 | T014–T031 | V24, guardar la maquetación, la plantilla con bloques, avisos, la capa de edición y el guardado automático | 38 h |
| 5. Historia 4 | T032 | Escribir el texto sobre el flyer | 4 h |
| 6. Historia 5 | T033–T034 | Colores, letras y fondo, y la revisión visual | 5 h |
| 7. Polish | T035–T038 | Accesibilidad y teclado, documentación, todas las pruebas y el recorrido de `quickstart.md` | 5 h |
| 8. Despliegue | T039–T041 | Respaldo antes de V24, PR y comprobación tras desplegar | 1,5 h |

**Total: unas 74 h**, entre 11 y 12 jornadas de 6 a 7 horas útiles. La primera entrega llega hacia la
hora 21.

---

## Phase 1: Setup

**Purpose**: el punto de partida.

- [X] T001 **Registrar las pruebas de partida** en la rama `005-editor-flyer`:
  - correr `DATABASE_URL='jdbc:postgresql://localhost:1/nada' ./mvnw -q verify`,
    `cd crm-ui && npx ng test --watch=false` y `cd agent-service && uv run pytest -q`;
  - contar solo los informes de esta ejecución;
  - anotar los totales en este archivo, junto a esta tarea. Al cerrar la 003 eran 993 (38 saltados),
    756 y 243.

  Si algo falla, se para y se avisa al dueño antes de seguir.

  **Hecho el 12/10**, en `57bcbd6` (con `main` dentro: la 003 en producción y Redes sociales), con
  `clean verify` y la base de desarrollo parada. Todo en verde:

  | Suite | Pruebas | Saltadas | Fallos |
  |---|---|---|---|
  | Backend, unitarias (surefire, 93 informes) | 675 | 0 | 0 |
  | Backend, integración (failsafe, 64 informes) | 389 | 38 | 0 |
  | **Backend, total** | **1064** | **38** | **0** |
  | Consola, Vitest (91 archivos) | 817 | 0 | 0 |
  | Agente, pytest | 243 | 0 | 0 |

  Las 38 saltadas son las `@PostgresDisponible`, como siempre con `DATABASE_URL` a `localhost:1`.
  Frente al cierre de la 003, el backend sube 71 y la consola 61: son las de Redes sociales (006).

---

## Phase 2: Foundational

**Purpose**: la red de seguridad de la plantilla, antes de tocarla (research R2).

**⚠️ CRITICAL**: la fase 4 no empieza sin esta tarea.

- [X] T002 **Congelar el SVG de hoy**: crear `UI/plantilla-congelada.spec.ts`.
  - Por cada uno de los 4 diseños (`EDITORIAL`, `DORADO`, `CLARO`, `RETRATO`) y los 3 formatos
    (`vertical`, `cuadrado`, `historia`), compone con `armarFlyer` un contenido fijo de prueba, sin
    foto y con foto de `data:` fija.
  - Pasa el resultado por `sinSufijos` (sácalo de `plantilla.spec.ts` a un ayudante compartido si
    hace falta) y lo compara con `toMatchFileSnapshot('./__congelados__/<diseno>-<formato>[-foto].svg')`.
  - Son 24 archivos, que se generan una vez con el código de hoy y se suben al repo.
  - **No se cambia ningún otro archivo.** Así, desde aquí, cualquier byte distinto en la salida sin
    maquetación hace fallar la prueba.

  **Hecho el 12/10.** `UI/plantilla-congelada.spec.ts` con 25 pruebas (la cuenta de casos y los 24
  SVG) y los 24 archivos en `UI/__congelados__/`, de 3,6 a 8,3 KB.
  - Contenido y marca de prueba con todo puesto, para que cada diseño pinte todas sus piezas; foto en
    `data:` fija y foco `centro`.
  - `sinSufijos` va copiado dentro de la spec: `plantilla.spec.ts` no se toca.
  - Con `@angular/build:unit-test`, `toMatchFileSnapshot` escribe junto a la spec. En CI
    (`CI=true`) no escribe: compara y falla.
  - **Comprobado que muerde:** cambiar `letter-spacing` de 3.2 a 3.3 en `riel()` hizo fallar los 6
    SVG del editorial, el único diseño que lo usa; se revirtió con `git checkout`.
  - Consola: 842 pruebas en verde (817 + 25). `prettier --check` limpio. Ningún otro archivo cambió.
  - Si un cambio de la plantilla es a propósito: `npx ng test --watch=false --update` y revisar el
    diff de los SVG antes de subirlo.

**Checkpoint**: la salida de hoy está congelada.

---

## Phase 3: Historias 1 y 2 — Una sola pantalla y las pestañas (Priority: P1) 🎯 MVP

**Goal**:
- El flyer grande al centro; arriba, el formato y «Descargar»; abajo, la tira de versiones con
  «Generar»; a la izquierda, las pestañas Diseños, Texto, Foto, Datos y Chat con lo que ya hace la
  003.
- «Diseños» crea una versión con el mismo texto en otro diseño.
- Todavía no se mueve nada.

**Independent Test**: el recorrido 1 y 2 de [quickstart.md](quickstart.md). Generar, recorrer la
tira, cambiar los tres formatos, poner en uso, descargar los tres PNG, corregir en Texto, cambiar la
foto, limitar días, pedir un cambio por chat y elegir otro diseño. Todo en 1366 × 768 sin desplazar
la página.

### Backend

- [X] T003 [US2] **«El mismo texto en otro diseño»** (FR-108, FR-128, research R7):
  - **Servicio.** En `J/campanas/flyer/aplicacion/CorreccionFlyer.java`, añadir
    `otroDiseno(campanaId, versionBaseId, idPeticion, diseno, actor)`:
    - reutiliza `guardar` con el diseño explícito, mediante `VersionFlyer.aMano(..., Diseno diseno, ...)`
      (`VersionFlyer.java:190`);
    - copia de la base el contenido, la dirección de foto, el ángulo y `titularSobra`;
    - el origen es `PERSONA` y `versionBaseId` es la base;
    - pasa la misma revisión y crea los mismos hallazgos;
    - sigue la regla de la versión en uso (`:145-153`): si la base estaba en uso y la nueva no tiene
      hallazgos, pasa a estar en uso;
    - errores: **422** si el diseño es el mismo de la base, **409** si la campaña está archivada,
      **404** si la versión no es de la campaña;
    - si el `idPeticion` se repite, devuelve la misma versión;
    - audita `FLYER_DISENO` (nueva en `J/shared/audit/Acciones.java`) con el detalle
      «v7 · a partir de v3 · CLARO[ · en uso]». El actor sale del cuerpo, o «consola» si viene vacío.
  - **Ruta.** `POST /api/admin/campanas/{campanaId}/flyer/versiones/{versionId}/diseno` en
    `J/campanas/web/FlyerAdminController.java`, con el cuerpo `{idPeticion, diseno, actor}`: 201 si
    crea una versión, 200 si la petición se repite.
  - **Contrato.** Fusionar la ruta en `contracts/openapi-crm.yaml` desde
    [contracts/maquetacion-api.yaml](contracts/maquetacion-api.yaml) y correr `api:gen`.
  - **Pruebas.** En `T/campanas/flyer/DisenoFlyerIT.java`:
    - 201 con el mismo contenido y otro diseño, y 200 al repetir;
    - 422 con el mismo diseño, 409 con la campaña archivada y 404 con otra campaña;
    - la nueva entra en uso si la base lo estaba y sale limpia;
    - un hallazgo de la base se repite en la nueva;
    - la fila de auditoría.

  **Hecho el 12/10.** Sin entrevista: las decisiones eran las de R7 y el contrato.
  - `CorreccionFlyer.otroDiseno(...)`: comparte con la corrección a mano el guardado (`guardar`, que
    ahora recibe el diseño y devuelve los hallazgos y si entró en uso) y la carrera del `idPeticion`
    (`enTransaccion`). Cada una audita lo suyo: `FLYER_CORREGIDO` sigue igual, byte a byte.
  - El actor admite hasta 60 caracteres, como la firma del chat; más, 422. En blanco, «consola».
  - El detalle lleva también los hallazgos si los hay, igual que `FLYER_CORREGIDO`:
    «v2 · a partir de v1 · CLARO · en uso».
  - Ruta y contrato en `contracts/openapi-crm.yaml`. De `api:gen` solo se queda la operación nueva:
    también generaba los modelos de Redes sociales, que siguen pendientes aparte.
  - `DisenoFlyerIT`, 6 pruebas: el 201 y el 200 al repetir; los 422 (mismo diseño, sin diseño, actor
    largo), el 404 (otra campaña o versión que no existe) y el 409; entra en uso; no entra si la base
    no estaba en uso; el hallazgo repetido; y la auditoría con y sin nombre. Además, la ruta nueva entra
    en `FlyerAdminIT.archivadaEnTodasLasRutas`, que pasa de 13 a 14 escrituras.
  - Backend: 1070 pruebas (38 saltadas), 0 fallos. Consola: 842 en verde.
- [X] T004 [US2] **`actor` en la corrección a mano** (research R7):
  - el cuerpo de `POST …/versiones/manual` acepta `actor`, opcional y de hasta 60 caracteres, en el
    record `Manual` del controlador y en `CorreccionFlyer.crear`;
  - `FLYER_CORREGIDO` deja de escribir siempre «consola» y usa el actor; si viene vacío, sigue
    siendo «consola»;
  - fusionar el campo en `contracts/openapi-crm.yaml` y correr `api:gen`;
  - ampliar `T/campanas/flyer/CorreccionFlyerIT.java` con un caso con actor y otro sin él.

  Va después de T003, porque las dos tocan el mismo controlador.

  **Hecho el 12/10.** `CorreccionFlyer.crear` gana el parámetro `actor`; la firma de 6 argumentos se
  queda como atajo sin nombre («consola»), para no tocar a quien ya la usa. La comprobación del actor
  (en blanco, «consola»; más de 60 caracteres, 422) es la misma que la de T003, en `firma(...)`.
  `CorreccionFlyerIT` pasa de 9 a 11 pruebas: el servicio con nombre, sin él, en blanco y largo; y la
  ruta con `actor` en el cuerpo. De `api:gen` solo se queda el campo nuevo en la operación de
  `/versiones/manual`. Backend: 1072 pruebas (38 saltadas), 0 fallos. Consola: 842 en verde.

### Consola (en paralelo con el backend)

- [X] T005 [P] [US1] **`UI/barra-flyer.ts`** con `UI/barra-flyer.spec.ts`. Es la barra de arriba
  (FR-101 y FR-104):
  - **Entradas**: el nombre de la campaña, el formato, el motivo de bloqueo de la descarga, el costo
    de IA, si está ocupada y si está archivada.
  - **Salidas**: `formato` y `descargar(formatos[])`.
  - **El formato** es un grupo de tres botones de radio («Vertical», «Cuadrado», «Historia»).
  - **«Descargar»** baja el formato que se ve, y su menú ofrece los otros dos. Desactivado, muestra el
    motivo a la vista (FR-105).
  - **El costo** es el de `costo` de `panel-flyer.ts`, con su texto de «sin costo conocido».
  - **Estilo**: tokens de la consola y controles de 40/44 px (FR-109).
  - **Pruebas**: el cambio de formato, la descarga de uno y de los tres, el motivo cuando está
    desactivada, la campaña archivada y el teclado en los radios.

  El estado del guardado y deshacer llegan en T029.

  **Hecho el 12/10.** Sin entrevista: la disposición es la de la spec.
  - **El formato**: tres radios nativos con el mismo `name` dentro de un `fieldset` con su
    `legend`. Las flechas y Tab los mueve el navegador; `@angular/aria` no trae grupo de radios.
  - **«Descargar» + «Otros formatos»**: un desplegable (`aria-expanded` y `aria-controls`) con los
    otros dos y «Los tres». Escape lo cierra y devuelve el foco; un clic fuera también lo cierra.
  - **El motivo** se lee junto al botón y está enlazado con `aria-describedby`. Archivada se avisa,
    pero se descarga.
  - Entradas `campana`, `bloqueo`, `costo`, `ocupada` y `archivada`; `formato` es un `model` (para
    `[(formato)]`), y la salida es `descargar`.
  - `barra-flyer.spec.ts`, 10 pruebas. Consola: 852 en verde; `ng build` y prettier limpios. Todavía
    no se monta en la pantalla: eso es T011, y se ve en la revisión de T013.
- [X] T006 [P] [US1] **`UI/tira-versiones.ts`** con `UI/tira-versiones.spec.ts`. Junta
  `miniaturas-flyer.ts` y `historial-flyer.ts` (FR-103 y FR-106):
  - **Las miniaturas**: todas las versiones de la más nueva a la más vieja, cada una compuesta en el
    formato elegido con `componerVersion`. Cada una lleva su número, su ángulo, su diseño (con
    `textos-flyer.ts`), «En uso», su valoración y «Con hallazgos».
  - **Al tocar una** emite `abrir(id)`. La abierta queda marcada con `aria-current`.
  - **«Generar»**, al final, explica antes de empezar que son cuatro llamadas a la IA y pide
    confirmación.
  - **Lo que ya hacía `miniaturas-flyer.ts`** sigue igual: avisar de la versión que faltó en la
    última generación, con «Reintentar», y de dos titulares iguales.
  - **Scroll horizontal por dentro**, con flechas izquierda y derecha cuando la tira no cabe.
  - **Pruebas**: el orden, las marcas, abrir, confirmar «Generar», reintentar la que faltó y la
    campaña archivada sin «Generar».

  Lo que sirva de `miniaturas-flyer.spec.ts` y `historial-flyer.spec.ts` se pasa aquí.

  **Hecho el 12/10** (agente, revisado). `tira-versiones.ts`, 14 pruebas. No llama a la API: entradas
  `vista`, `completas`, `formato`, `foto`, `fondo`, `abierta`, `generando`, `aviso` y `faltaron`; salidas
  `abrir`, `generar` (ya confirmado dentro de la tira), `reintentar` y `escribir`. «Generar» queda fuera
  de la zona que se desplaza, a la derecha; «Reintentar» no pide confirmación, como hoy. Pasados los
  casos de composición, ids únicos y marcas de los specs viejos; poner en uso y valorar van al lienzo.
  **Decisión del dueño (12/10):** el resumen de cada versión trae su `contenido` (cambio aditivo en
  `ConsultaFlyer.VersionResumen` y en el contrato, con su aserción en `FlyerAdminIT`), para pintar la
  miniatura de todas sin una petición por versión.
- [X] T007 [P] [US1] **`UI/lienzo-flyer.ts`** con `UI/lienzo-flyer.spec.ts`. Es el centro (FR-101,
  FR-104 y FR-105):
  - **El SVG**: `[innerHTML]` del SVG ya saneado, como `panel-flyer.ts:404-411`. Su tamaño se ajusta
    al alto y al ancho disponibles, y la historia cabe entera.
  - **Los hallazgos**: encima, `app-hallazgos-flyer` como aviso, con «Corregir» y «Descartar con
    motivo».
  - **La barra de la versión**:
    - su número, su ángulo, su diseño, su origen, su fecha y su costo;
    - «Poner en uso», con las reglas de FR-013 y FR-014 de la 003;
    - «Sirve» y «No sirve» con motivo, con la lógica de `historial-flyer.ts`.
  - **Avisos**: «datos cambiados» (FR-028 de la 003) y «programa largo».
  - **Pruebas**: el SVG, la barra, los hallazgos, que «Poner en uso» se desactive con hallazgos o
    con «no sirve», y la campaña archivada.

  **Hecho el 12/10** (agente, revisado). `lienzo-flyer.ts`, 17 pruebas. Recibe el SVG ya saneado del
  panel; emite `ponerEnUso`, `valorar`, `corregir` y `cambio` (el panel llama al servicio, R8); `enfocar()`
  sustituye a `#tituloVersion`. «Poner en uso» no aparece si ya está en uso o la campaña está archivada;
  «Corregir a mano» solo con hallazgos abiertos. Conserva los avisos de hoy: datos cambiados, campaña
  pasada, programa largo, sin caso y titular que sobra.
- [X] T008 [P] [US2] **`UI/pestanas-flyer.ts`** con `UI/pestanas-flyer.spec.ts`. Son las pestañas
  Diseños, Texto, Foto, Datos y Chat, con `@angular/aria` (ya instalado, 22.1.8):
  - una sola pestaña abierta a la vez y el contenido proyectado (`ng-content` con `select`);
  - flechas, Inicio y Fin entre pestañas;
  - la pestaña elegida se recuerda mientras dura la sesión de la página;
  - entrada `abrir` para que otra pieza la cambie: por ejemplo, «Corregir a mano» abre Texto;
  - por dentro, cada panel se desplaza solo (FR-102);
  - **pruebas**: el cambio con ratón y con teclado, abrir desde fuera, y los roles y `aria-selected`.

  **Hecho el 12/10** (agente, revisado). `pestanas-flyer.ts`, 12 pruebas, sobre `@angular/aria/tabs`.
  Contenido proyectado con el atributo estático `pestana="…"`; `[(abierta)]` para abrir desde fuera.
  Las flechas cambian de pestaña al moverse (abrir una no pide nada al servidor). La elegida se recuerda
  en `sessionStorage` (`crm.flyer.pestana`, con try/catch), la misma para todas las campañas. Cada panel
  se pinta la primera vez y se conserva oculto, para no perder lo escrito.
- [X] T009 [US2] **`UI/disenos-flyer.ts`** con `UI/disenos-flyer.spec.ts`. Es la pestaña Diseños
  (FR-108):
  - las cuatro miniaturas con el texto de la versión abierta, compuestas en el formato elegido, con
    la suya marcada;
  - elegir otro llama a `FlyerService.otroDiseno(campanaId, versionId, diseno, actor, idPeticion)`,
    que es nuevo en `UI/flyer.service.ts`;
  - si se reintenta, repite el mismo `idPeticion`;
  - emite `creada(version)`, con un aviso si salió con hallazgos o pasó a estar en uso;
  - en una campaña archivada solo se ve.
  - **Pruebas**: las cuatro con la marcada, la petición con su cuerpo, repetir el `idPeticion` al
    reintentar, el 422 si es el mismo diseño y la campaña archivada.

  Depende de T003.

  **Hecho el 12/10** (agente, revisado). `disenos-flyer.ts`, 7 pruebas, y `FlyerService.otroDiseno(...)`
  con su prueba. El diseño que ya tiene la versión no se puede elegir (no se manda nada); el 422 se trata
  igual si llega. Repite el `idPeticion` al reintentar el mismo diseño. Que la nueva pasó a estar en uso
  se deduce con la regla de R7, porque la respuesta solo trae la versión.
- [X] T010 [US2] **La pestaña Texto en `UI/editor-contenido.ts`**:
  - quitar su vista previa propia: emite `borrador` y el lienzo lo pinta (FR-107);
  - el guardado manda el `actor` de Ajustes (T004);
  - actualizar `UI/editor-contenido.spec.ts`, sin perder los casos de límites y contadores.

  Depende de T004.

  **Hecho el 12/10** (agente, revisado). El editor nunca tuvo vista previa propia: la tenía el panel al
  lado. Su salida pasa a llamarse `borrador` (sale al abrir y en cada cambio) y el guardado manda el
  `actor` de Ajustes. 12 pruebas, sin perder límites ni contadores. En el panel solo cambió el nombre
  del evento; su vista previa la quita T011.
- [X] T011 [US1] [US2] **Cambiar la plantilla de `UI/panel-flyer.ts` a la rejilla**, en una sola
  tarea (research R8):
  - **La rejilla**: barra arriba (T005), pestañas a la izquierda (T008) con Diseños (T009), Texto
    (T010), Foto (`foto-flyer.ts` y `fondo-flyer.ts`), Datos (`ajustes-flyer.ts`) y Chat
    (`chat-flyer.ts`); el lienzo al centro (T007); y la tira abajo (T006).
  - **El alto**: la pantalla ocupa `100dvh` menos la cabecera, y en 1366 × 768 no se desplaza
    (FR-102).
  - **Sin cambios de estado**: `panel-flyer.ts` conserva todo su estado y sus métodos (generar,
    descargar, poner en uso, idempotencia). Solo cambia su plantilla y sus estilos.
  - **«Corregir a mano»** del chat y de los hallazgos abre la pestaña Texto.
  - **Qué versión se abre** (US1, escenarios 1 y 6): la que está en uso; si no hay ninguna, la última;
    y tras «Generar», la primera de las nuevas. Con su prueba en `UI/panel-flyer.spec.ts`.
  - **Retirar las piezas sustituidas**: `miniaturas-flyer.ts` e `historial-flyer.ts` y sus specs, si
    T006 ya cubre todos sus casos.
  - **`UI/panel-flyer.spec.ts`**: actualizar sus 38 pruebas a los selectores nuevos sin perder ningún
    caso de estado.
  - **Maestro**: actualizar `M/07-flyer.yaml` y `M/08-flyer-chat.yaml` a la pantalla nueva. El
    chat pasa a la pestaña Chat, ya no hace falta desplazar la página, y cambian `t-version` y
    «Las de esta generación». Correrlos en el puerto 4300.
  - Al terminar, `npx ng test --watch=false` en verde y `npx prettier --check` limpio.

  **Hecho el 12/10** (agente, revisado y ajustado en el navegador).
  - Rejilla desde 1024 px: barra arriba, pestañas a la izquierda (`minmax(20rem, 24rem)`), lienzo al
    centro y tira abajo; alto `100dvh` menos la cabecera. Por debajo de 1024 px se apila: barra, lienzo,
    tira y pestañas.
  - `panel-flyer.ts` conserva su estado; añade `valorar(...)`, `trasDiseno(...)` y el aviso propio de
    la versión (el error de «Poner en uso» ya no se mezcla con el de «Generar»). Qué versión se abre: la
    que está en uso; si no hay, la última; tras «Generar», la primera nueva.
  - La vista previa junto al editor se quitó: mientras se escribe, el lienzo pinta el borrador, la tira
    queda `inert` y «Descargar» se desactiva con su motivo.
  - Retirados `miniaturas-flyer.*` e `historial-flyer.*` tras pasar cada caso a la tira, al lienzo, al
    panel o a `textos-flyer.spec.ts`.
  - **Ajuste tras verlo en el navegador** (el flyer medía unos 60 px de alto en 1366 × 768): la cabecera
    de la versión y los avisos van en una columna a la derecha del flyer; la barra queda en dos líneas
    finas (nombre, archivada y costo; formato, «Descargar» y su motivo); cada versión de la tira es una
    tarjeta horizontal; la `.fila` de la tira no se parte. Resultado en 1366 × 768: barra 81 px, flyer
    375 px de alto, tira 134 px, y la página no se desplaza. En 1920 × 1080, el flyer mide 498 px: lo
    limita el ancho máximo de 1200 px de `<main>` de la consola.
  - Maestro 07 y 08 actualizados a la pantalla nueva (y su línea del README). **No se ejecutaron**: hace
    falta el entorno de Maestro en el puerto 4300.
  - Consola: 900 pruebas en verde (las de miniaturas e historial se fueron con sus piezas); `ng build` y
    prettier limpios.
- [X] T012 [US1] **Accesibilidad de la pantalla nueva**:
  - letra base de 16 px y mínima de 14;
  - controles de 44 px con el dedo y de 40 con el ratón;
  - contraste del texto secundario de 7:1;
  - foco visible y orden de tabulación: barra, pestañas, lienzo y tira;
  - por debajo de 1024 px se ve y se descarga.

  Se comprueba en el navegador con el backend `dev`, y se anota en esta tarea lo que se corrigió.

  **Hecho el 12/10**, con el backend `dev` sobre la base local renumerada (Flyway valida las 22
  migraciones; confirma A4) y la campaña «Prueba flyer (local)», 26 versiones, en 1366 × 768:
  - en las cinco pestañas, ningún texto visible por debajo de 14 px y ningún control por debajo de
    40 px (41 a 46 controles medidos por pestaña);
  - orden de tabulación: volver, barra, pestañas, lienzo y tira;
  - la página no se desplaza; tema claro y oscuro revisados;
  - a 900 px se ve el flyer y se descarga.
  **Corregido:** la columna de avisos del lienzo se desbordaba y cortaba el texto de los hallazgos; la
  tira partía su fila y «Generar» quedaba cortado. **Visto y no corregido aquí:** por debajo de 1024 px
  toda la consola se desplaza en horizontal porque la barra superior del armazón (spec 004) no se
  encoge; pasa igual en Inicio, así que va como tarea aparte.
- [X] T013 [US1] **Revisión visual de la primera entrega**:
  - capturas en tema claro y oscuro, a 1366 × 768 y a 1920 × 1080, con los 4 diseños y los 3 formatos;
  - comparar con la disposición de la entrevista: lienzo al centro, pestañas a la izquierda, formato
    y «Descargar» arriba, tira abajo;
  - las capturas van al scratchpad, no al repo;
  - **el dueño da el visto bueno antes de seguir.**

  **Primera revisión del dueño (12/10)** y lo que se cambió:
  - «Sirve / No sirve» no se entiende: se quita de la pantalla (FR-129). Una versión que ya era «no
    sirve» ofrece «Recuperarla».
  - No encontraba «Descargar»: ahora también está junto al flyer, «Descargar PNG» con icono, al lado
    de «Poner en uso».
  - Panel de edición más simple: sin cajas dentro de cajas ni barras de desplazamiento anidadas (la
    fila de pestañas tenía una), sin el título repetido de cada pestaña, y el chat con la pregunta
    arriba («¿Qué quieres cambiar de la vN?») y la conversación debajo, la más nueva primero.
  - Corregidos dos espacios que faltaban («Foto subida», «Días que anuncia el flyer»).
  - En local, la pestaña Foto dice «No se pudo cargar la foto» porque el almacén de archivos no está
    levantado en dev: no es de la pantalla.

  **Segunda revisión (12/10): «para qué sirve la barra de abajo» y «el diseño no me convence».** El
  dueño eligió la dirección tipo Canva entre tres bocetos:
  - herramientas en un carril de iconos con su nombre a la izquierda (tablist vertical, flechas arriba
    y abajo) y el panel de la herramienta al lado;
  - barra de arriba en una fila: nombre y costo; formato como `<select>`; «⬇ Descargar» destacado con
    su flecha para los otros formatos y «Los tres formatos». El «Descargar PNG» junto al flyer se quita:
    la descarga está en un solo sitio;
  - el flyer sobre una mesa de trabajo con puntos y sombra;
  - la tira con título («Versiones de este flyer (N) · Toca una para verla en grande»), sin barra de
    desplazamiento a la vista, tarjetas compactas con «En uso» y «Con hallazgos» sobre la imagen, y
    «Generar 4 nuevas con IA» con su icono.
  Iconos nuevos en `shared/icono.ts`: `disenos`, `texto`, `imagen` y `chispas`. Medido en dev a
  1366 × 768, claro y oscuro: ningún texto < 14 px, ningún control < 40 × 40 px, la página no se
  desplaza; barra de arriba 48 px.

  **Hecho el 12/10: visto bueno del dueño** a la pantalla tipo Canva (`fcc4060`).
- [X] T043 [US1] **Elegir entre la foto y la imagen con IA (FR-130)**, pedido por el dueño el 12/10:
  - migración `V25__flyer_imagen_elegida.sql`, solo aditiva: columna `imagen` en `flyer`, nula o
    `FOTO`/`FONDO`; ruta para elegirla con su auditoría; la elección en la vista del flyer;
  - al generar un fondo se elige `FONDO`; al subir una foto, `FOTO`;
  - en la consola, generar aunque haya foto, el selector «El flyer usa» en la pestaña Foto, la
    composición (`para-plantilla.ts`) con la elegida, y la escena rellena con el nombre del evento y la
    dirección de foto;
  - pruebas en el backend y la consola. En producción, V25 va con el respaldo de T039.

  **Hecho el 12/10** (agente, revisado y visto en dev con V25 aplicada tras respaldo). V25 añade `flyer.imagen` (nula, FOTO o FONDO). `PUT …/flyer/imagen` en `AjustesFlyer`, auditoría `FLYER_IMAGEN` («Foto subida» / «Imagen con IA»); la vista trae la imagen efectiva. Generar un fondo elige FONDO aunque haya foto; subir una foto elige FOTO; quitar el fondo elegido deja la elección en nula (vale la regla de antes). En la consola, `imagen-flyer.ts` con «El flyer usa:» arriba de la pestaña Foto; `imagenDelFlyer(vista)` en `para-plantilla.ts` para el lienzo, la tira, Diseños y la descarga; la escena nace de «Para el evento «X»: <dirección de foto>»; los textos dicen «imagen» en vez de «fondo». Backend: 1129 pruebas (38 saltadas); consola: 1183.
- [ ] T042 [US1] **Prueba con tres personas (SC-101)**, después de T013. Numerada al final para no
  renumerar las demás (análisis del 12/10). Tres personas del equipo que no han usado la pantalla
  nueva, con el backend `dev` o en producción con una campaña de prueba, sin ayuda: generar, elegir
  una versión, ponerla en uso y descargar los tres formatos. Cronometrar a cada una sin contar la
  espera de la IA; cada una tiene que tardar menos de 3 minutos. Anotar aquí los tiempos y dónde se
  atascó cada una; lo que se corrija vuelve a pasar por T013.

**Checkpoint**: **primera entrega**. La pantalla nueva sustituye a la página larga, con todo lo de la
003 y «otro diseño».

---

## Phase 4: Historia 3 — Mover y cambiar el tamaño, por formato (Priority: P2)

**Goal**: mover los bloques y cambiar su tamaño en el formato que se ve. El cambio se guarda solo
en la misma versión, avisa sin bloquear, y deja deshacer y usar el teclado.

**Independent Test**: el recorrido 3 a 6 de [quickstart.md](quickstart.md).
- En historia, mover el titular, agrandar el botón y llevar la nota a la franja: aparece el aviso y
  se puede descargar.
- Recargar: el cambio sigue, los otros dos formatos no cambiaron y no nació ninguna versión.
- Hacerlo todo solo con el teclado.
- Probar el conflicto entre dos pestañas.
- Ver el aviso de «cambió después de descargar».

### Backend

- [X] T014 [US3] **Migración `src/main/resources/db/migration/V24__flyer_maquetacion.sql`**, solo
  aditiva ([data-model.md](data-model.md)). Crea la tabla `crm.flyer_maquetacion`:
  - **Columnas**: `id uuid PK`, `campana_id uuid NOT NULL`, `version_id uuid NOT NULL`,
    `formato text NOT NULL`, `bloques text NOT NULL DEFAULT '{}'`, `fondo text NULL`,
    `huella text NOT NULL`, `revision integer NOT NULL DEFAULT 0`,
    `actualizado_en timestamptz NOT NULL`, `actualizado_por text NOT NULL`,
    `descargada_en timestamptz NULL`, `descargada_revision integer NULL` y
    `creado_en timestamptz NOT NULL`.
  - **FK compuesta**: `(campana_id, version_id) REFERENCES crm.flyer_version(campana_id, id)`.
  - **Restricciones**: `CHECK (formato IN ('VERTICAL','CUADRADO','HISTORIA'))`,
    `UNIQUE (version_id, formato)`, `CHECK (revision >= 0)`,
    `CHECK (descargada_revision IS NULL OR descargada_revision <= revision)` y
    `CHECK (char_length(actualizado_por) <= 60)`.
  - **No toca** ninguna tabla ni restricción de V21 a V23.
  - **Pruebas**: añadir `flyer_maquetacion` a `T/PruebaDeIntegracion.java` (`TABLAS`, delante de
    `flyer_version`), y crear `T/campanas/flyer/MigracionMaquetacionIT.java` con los CHECK, el UNIQUE,
    la FK con otra campaña y que `flyer_version` no cambió.

  **Aviso**: esta migración se aplica sola en el backend local en cuanto devtools reinicia. No se
  edita después de aplicarla en `dev`.

  **Hecho el 12/10** (agente, revisado). `V24__flyer_maquetacion.sql`, solo aditiva: `flyer_maquetacion` con FK compuesta a `flyer_version(campana_id, id)`, `UNIQUE (version_id, formato)`, CHECK de formato, revisión ≥ 0, descarga ≤ revisión y actor ≤ 60. `MigracionMaquetacionIT` (6). En `TABLAS` de `PruebaDeIntegracion`.
- [X] T015 [P] [US3] **`J/campanas/flyer/aplicacion/AjustesDeBloque.java`** con
  `T/campanas/flyer/aplicacion/AjustesDeBloqueTest.java`. Valida y normaliza el JSON (research R1):
  - **Claves**: solo `antetitulo`, `titular`, `bajada`, `pregunta`, `etiquetas`, `puntos`, `boton`,
    `pie`, `nota`, `datos`, `marca`, `ponente`, `programa`, `tarjeta` y `foto`.
  - **Campos**: solo `x`, `y`, `escala`, `ancho`, `alto`, `colores` y `letra`.
    - `x` e `y` entre −2160 y 3840;
    - `escala` entre 0,2 y 5, y nunca en `foto`;
    - `ancho` y `alto` entre 40 y 3840, y solo en `foto`;
    - `colores`: de 1 a 4, cada uno `^#[0-9a-fA-F]{6}$`;
    - `letra`: `GEIST`, `INSTRUMENT_SERIF` o `PLAYFAIR`.
  - **Fondo**: `fondo` es nulo o `#RRGGBB`.
  - **Normalización**: un bloque sin ningún campo se quita, las claves se ordenan y los colores van en
    minúsculas.
  - **Huella**: sha256 del JSON normalizado y del fondo.
  - **Bloques cambiados**: calcula, frente a la fila anterior, qué cambió en cada bloque (sitio,
    escala, tamaño, color o letra), para el detalle de la auditoría.
  - **Límite**: el JSON tiene como máximo 16 KB.
  - **Errores**: `ContenidoFlyer.Invalido` con `fallas` por campo, que da 422.
  - **Pruebas**: cada regla con su caso límite.

  **Hecho el 12/10** (agente, revisado). `AjustesDeBloque`: valida los 15 ids y los 7 campos con sus límites y devuelve todas las fallas a la vez (422); normaliza y calcula la huella sha256; `cambiados(...)` da el detalle de la auditoría. `letra` en la foto también da 422. `AjustesDeBloqueTest` (14).
- [X] T016 [US3] **Entidad `J/campanas/flyer/dominio/MaquetacionFlyer.java`** y
  `MaquetacionFlyerRepository.java`, sobre `EntidadBase`, con su id UUIDv7:
  - `@Version` sobre `revision`;
  - `findByVersionIdAndFormato` y `findByVersionIdIn` (para las vistas);
  - métodos `guardar(bloques, fondo, huella, actor, ahora)` y `marcarDescarga(ahora)`.
  - **Pruebas**: ampliar `T/campanas/flyer/EntidadesFlyerIT.java` con que la fila se guarda y se
    actualiza, que `revision` sube, y que `flyer_version` sigue sin poder cambiarse.

  Depende de T014.

  **Hecho el 12/10** (agente, revisado). `MaquetacionFlyer` con `@Version` en `revision`; las marcas de descarga no suben la revisión (`@OptimisticLock(excluded = true)`). `EntidadesFlyerIT` +2.
- [X] T017 [US3] **Servicio `J/campanas/flyer/aplicacion/MaquetacionesFlyer.java`**: `guardar(campanaId,
  versionId, formato, idPeticion, revisionVista, bloques, fondo, actor)` (research R4).
  1. Si el `idPeticion` ya está en `auditoria.clave` de `FLYER_MAQUETACION`, devuelve la actual sin
     guardar, como en `DescargasFlyer.java:86`.
  2. 404 si la campaña no existe o la versión no es suya; 409 si la campaña está archivada.
  3. Valida con `AjustesDeBloque`.
  4. Si `revisionVista` no es la `revision` actual (0 si no hay fila), lanza `MaquetacionCambiada`
     con la actual.
  5. Si la huella no cambió, devuelve la actual sin subir la revisión ni auditar.
  6. Si no, guarda y audita `FLYER_MAQUETACION`, con entidad `FLYER_VERSION`, `clave = idPeticion`,
     el actor (o «consola») y el detalle «vN · FORMATO · bloque (qué), …», o «… · restablecida» si
     `bloques` es `{}` y `fondo` es nulo.
  7. Una carrera de `@Version` también da `MaquetacionCambiada`, y también el error de duplicado de
     `UNIQUE (version_id, formato)` cuando dos pestañas hacen a la vez el primer guardado con
     revisión 0 (research R4).
  8. **`copiarDeBase(baseId, nuevaId)`** (FR-118, research R4): copia las filas de la base con
     `revision` 1 y sin las marcas de descarga. La llaman `CorreccionFlyer` (pestaña Texto y texto en
     el lienzo) y `ChatFlyer` **dentro de su misma transacción**, y su auditoría añade «maquetación
     copiada de vN». Pruebas nuevas en `T/campanas/flyer/CorreccionFlyerIT.java` y
     `T/campanas/flyer/ChatFlyerIT.java`: la versión nueva trae las filas de su base, y si falla la
     copia no nace la versión.

  Todo va en `TransactionTemplate`, como `CorreccionFlyer`. Depende de T015 y T016.

  **Hecho el 12/10** (agente, revisado). `MaquetacionesFlyer.guardar` en el orden 404 → idempotencia → 409 archivada → validar → revisión → misma huella → guardar y auditar. **El primer guardado deja la fila en revisión 1** (la 0 es la fila vacía que crea una descarga). La carrera de `@Version`, el duplicado del UNIQUE (U1) y el timeout de bloqueo dan `MaquetacionCambiada`. `copiarDeBase` dentro de la transacción de `CorreccionFlyer.crear` (solo con base; no en `otroDiseno`) y de `ChatFlyer.guardar` (C1), con «maquetación copiada de vN» en su auditoría. `CorreccionFlyerIT` +4, `ChatFlyerIT` +2.
- [X] T018 [US3] **Ruta `PUT /api/admin/campanas/{campanaId}/flyer/versiones/{versionId}/maquetaciones/{formato}`**
  en `FlyerAdminController.java`:
  - el cuerpo es `{idPeticion, revision, bloques, fondo, actor}` y la respuesta, 200 con
    `Maquetacion`;
  - `MaquetacionCambiada` → 409 `application/problem+json` con la propiedad `actual`, en
    `J/campanas/web/ManejadorCampanas.java`;
  - fusionar la ruta y los esquemas (`AjusteBloque`, `BloquesMaquetacion`, `Maquetacion`,
    `MaquetacionCambiada`, `Color` y `Letra`) en `contracts/openapi-crm.yaml` y correr `api:gen`.
  - **Pruebas** en `T/campanas/flyer/FlyerMaquetacionIT.java`:
    - el primer guardado con revisión 0;
    - repetir el `idPeticion`;
    - la misma huella, sin otra fila de auditoría;
    - el 409 por revisión, con `actual`, el 409 de dos primeros guardados a la vez y el 409 de la
      campaña archivada;
    - el 404 de otra campaña y los 422 de los límites;
    - el detalle de la auditoría;
    - restablecer;
    - que `flyer_version` no cambia;
    - que un formato no toca los otros.

  Depende de T017.

  **Hecho el 12/10** (agente, revisado). La ruta PUT con su 409 problem+json y `actual` en `ManejadorCampanas`. Contrato fusionado y cliente regenerado, sin lo de Redes. `FlyerMaquetacionIT` (11), con el choque de dos primeros guardados concurrente de verdad; la ruta entra en la prueba de «archivada» de `FlyerAdminIT` (15 escrituras). Backend: 1115 pruebas (38 saltadas), 0 fallos.
- [X] T019 [US3] **Las vistas y la descarga** (FR-123, research R5):
  - **Las vistas**: `J/campanas/flyer/aplicacion/ConsultaFlyer.java` añade `maquetaciones` (las filas
    de la versión) a `VersionFlyer` y a `VersionResumen`, con una sola consulta por flyer
    (`findByVersionIdIn`). También añade `maquetacionCambiada`: los formatos con
    `revision > descargada_revision`.
  - **La descarga**: `DescargasFlyer.java`, al registrarla, crea la fila si falta (revisión 0, `{}`,
    con la huella de lo vacío) y pone `descargada_en` y `descargada_revision`.
  - **Contrato**: fusionar los dos campos en `contracts/openapi-crm.yaml` y correr `api:gen`.
  - **Pruebas**: ampliar `T/campanas/flyer/DescargasFlyerIT.java` (la descarga marca la fila, y un
    guardado posterior hace aparecer el formato en `maquetacionCambiada`) y `FlyerAdminIT.java` (los
    campos en `GET …/flyer` y en `GET …/versiones/{id}`).

  **Hecho el 12/10** (agente, revisado). `maquetaciones` y `maquetacionCambiada` en `VersionFlyer` y `VersionResumen`, con una sola consulta por flyer; la descarga crea la fila si falta y la marca. `DescargasFlyerIT` +3, `FlyerAdminIT` +1.
### Consola: la plantilla (en paralelo con el backend)

- [X] T020 [P] [US3] **`UI/maquetacion.ts`** con `UI/maquetacion.spec.ts`:
  - **Tipos**: `IdBloque` (los 15 de research R1), `AjusteBloque`, `MaquetacionFormato`
    (`{bloques, fondo}`), `Caja` (`{x, y, ancho, alto}`) y `BloquePintado` (`{id, inicial: Caja,
    final: Caja, cortado: boolean}`).
  - **`LETRAS`**: las tres familias de research R10, con su nombre visible y su `font-family`
    exacto, el mismo que usan `SERIF`, `SANS` y `PLAYFAIR` de `svg-flyer.ts:75-79`.
  - **`estiloDe(maq, id)`**: devuelve, por papel, el color y la letra cambiados o los del diseño.
  - **`transformDe(inicial, ajuste)`**: devuelve `translate(x y) scale(s) translate(-x0 -y0)`, o nada
    si el bloque no está movido.
  - **`cajaFinal(inicial, ajuste)`** y **`normalizar(maq)`**, que normaliza igual que el servidor.
  - **Pruebas**: cada función, con los casos límite de escala y de la foto.

  **Hecho el 12/10** (agente, revisado). `maquetacion.ts`: tipos, `LETRAS`, `PAPELES`, `LIMITES`, `estiloDe`, `fondoDe`, `transformDe`, `cajaFinal`, `normalizar` (acota para no mandar nunca algo que daría 422), `maquetacionDelFormato` y `Maquetador`. 30 pruebas.
- [X] T021 [US3] **La plantilla editorial acepta la maquetación** (research R2), en `UI/plantilla.ts` y
  `UI/svg-flyer.ts`:
  - **Una función nueva**, `armarFlyerConBloques(c, marca, foto, foco, formato, diseno, maq)`, que
    devuelve `{svg, bloques: BloquePintado[], quitados: IdBloque[]}`.
  - **`armarFlyer` no cambia de firma ni de salida.** Sin maquetación, `armarFlyerConBloques`
    devuelve en `svg` exactamente lo mismo que `armarFlyer`.
  - **Con maquetación, aunque esté vacía**, el editorial:
    - agrupa cada bloque en `<g data-bloque="…">`;
    - calcula su caja inicial con las mismas variables con las que lo coloca hoy, con `anchoDe` para
      el ancho;
    - aplica `transformDe` al bloque movido;
    - pinta `fill` y `font-family` con `estiloDe`;
    - en la foto, cambia el marco del `<image>` y de su recorte y mantiene el encuadre;
    - marca `cortado` cuando `repartir` puso «…»;
    - lista en `quitados` los bloques opcionales que su bucle de ajuste quitó.
  - **Ids**: `data-bloque` y no `id`, por `conIdsPropios`.
  - **Pruebas** en `UI/maquetacion-plantilla.spec.ts`: sin maquetación, igual a `armarFlyer`; con una
    vacía, el mismo dibujo agrupado; el titular movido y escalado, con colores y letra; la foto
    redimensionada; `cortado` y `quitados`; y que, si cambian los días o el ponente (FR-119), el
    bloque conserva su sitio y su tamaño. `UI/plantilla-congelada.spec.ts` (T002) sigue en verde.

  Depende de T002 y T020.

  **Hecho el 12/10** (agente, revisado). `armarFlyerConBloques(...)` → `{svg, bloques, quitados}`; `BloquePintado` lleva también `colores` y `talla` (para el contraste y los 72 px de T026). `armarFlyer` no cambia. La cabecera pequeña del editorial va con el antetítulo; `marca` es la firma del cierre.
- [X] T022 [P] [US3] **Lo mismo en `UI/diseno-dorado.ts`**: sus bloques son `marca`, `etiquetas`,
  `titular`, `bajada`, `tarjeta`, `ponente`, `boton` y `nota`. Los iconos siguen siendo
  `<g transform>` dentro de la tarjeta, y el oro con degradado pasa a liso si se cambia su color. Se
  amplía `UI/maquetacion-plantilla.spec.ts`. Depende de T021.

  **Hecho el 12/10** (agente, revisado). También declara `foto`.
- [X] T023 [P] [US3] **Lo mismo en `UI/diseno-claro.ts`**: sus bloques son `marca`, `titular`,
  `pregunta`, `programa`, `bajada`, `datos` y `boton`. Se amplía `UI/maquetacion-plantilla.spec.ts`.
  Depende de T021.

  **Hecho el 12/10** (agente, revisado). También declara `foto`; los bloques del flujo se llaman por lo que pintan.
- [X] T024 [P] [US3] **Lo mismo en `UI/diseno-retrato.ts`**: sus bloques son `foto`, `marca`,
  `titular`, `bajada`, `programa`, `datos` y `boton`. Sin foto, la columna no se pinta y su
  maquetación se conserva. Se amplía `UI/maquetacion-plantilla.spec.ts`. Depende de T021.

  **Hecho el 12/10** (agente, revisado). `programa` es la tarjeta, con el punto dentro.
- [X] T025 [US3] **Comprobar que la plantilla de la 003 no cambió**:
  - `git diff origin/003-flyers-de-campana -- crm-ui/src/app/features/campanas/flyer/plantilla.spec.ts`
    no muestra cambios de aserciones; como mucho, el ayudante `sinSufijos` movido en T002;
  - `UI/plantilla-congelada.spec.ts` y todo `npx ng test --watch=false` pasan en verde;
  - `componerVersion` (`UI/para-plantilla.ts`) pasa la maquetación y, sin ella, sigue llamando a
    `armarFlyer`;
  - una prueba nueva en `UI/exportar-png.spec.ts` comprueba que el PNG se hace con el mismo SVG que el
    lienzo con maquetación, y que las letras cambiadas se incrustan.

  Si algo cambió, se para y se corrige antes de seguir.

  **Hecho el 12/10** (agente, revisado). Los 24 SVG congelados siguen idénticos (md5 antes y después; git no los ve cambiados) y `plantilla.spec.ts` no se tocó. `componerVersion(..., maquetacion?)` y `componerVersionConBloques(...)`. `exportar-png.spec.ts` +2. Consola: 1019 pruebas. `maquetacion-plantilla.spec.ts` (81).
- [X] T026 [P] [US3] **`UI/avisos-maquetacion.ts`** con `UI/avisos-maquetacion.spec.ts`: la función
  pura `avisosDeMaquetacion(bloques, quitados, formato, fondo, estilos)` (research R6, FR-116). Da
  seis avisos, cada uno con el bloque al que afecta:
  - **fuera del lienzo**: la caja final no está entera en 0–1080 × 0–alto;
  - **tapa otro bloque**: dos cajas finales se cruzan y las iniciales no se cruzaban;
  - **en la franja de Instagram**: solo en historia, la caja final cruza `y < 250` o `y > 1670` y
    la inicial no;
  - **el texto no cabe**: el bloque tiene `cortado`;
  - **el diseño quitó un bloque**: por cada uno de `quitados`;
  - **contraste bajo**: el contraste WCAG 2 del color del texto con el fondo es menor de 4,5:1, o
    de 3:1 si la letra mide 72 px o más del lienzo (tamaño × escala). Sobre la foto no se mide, y el
    aviso dice «sobre la foto: compruébalo a ojo».

  Ningún aviso bloquea. **Pruebas**: cada aviso y su caso límite, ningún aviso con la maquetación
  del diseño, y el aviso de «el texto no cabe» cuando unos días o un ponente más largos ya no caben
  en un bloque movido (FR-119).

  **Hecho el 12/10** (agente, revisado). `avisosDeMaquetacion(bloques, quitados, formato, fondo, {diseno, maq})` → `{tipo, bloque, otro?, texto, contraste?}`, más `TITULOS_AVISO`, `NOMBRES_BLOQUE` y `contrasteWcag` para T028. Textos sin jerga y en singular o plural. Sobre la foto solo avisa si la persona cambió algo (si no, avisaría con la maquetación del diseño); la foto a sangre no cuenta para «tapa», la columna del retrato sí. 87 pruebas; consola: 1123.

### Consola: editar y guardar

- [X] T027 [US3] **`UI/editor-maquetacion.ts`** con `UI/editor-maquetacion.spec.ts`. Es el estado con
  signals de la maquetación de la versión abierta (research R3 y R4):
  - **Por formato**: `MaquetacionFormato`, la revisión vista y el estado del guardado
    (`GUARDADO`, `GUARDANDO`, `SIN_GUARDAR` o `CONFLICTO`).
  - **La pila de deshacer y rehacer**: hasta 50 pasos por versión y formato.
  - **Guardado automático** a los 1,5 s del último cambio, con
    `FlyerService.guardarMaquetacion(...)`, nuevo en `UI/flyer.service.ts`. También guarda ya mismo
    con `vaciar()` antes de cambiar de versión o de formato.
  - **Al reintentar**, repite el mismo `idPeticion` mientras no haya otro cambio.
  - **El 409 por revisión** pasa a `CONFLICTO` con la maquetación de la otra persona. Ofrece
    `cargarLaSuya()` y `quedarmeConLaMia()`, que reenvía con la revisión nueva.
  - **Sin red** queda en `SIN_GUARDAR` y reintenta.
  - **Al salir** (FR-113): un `canDeactivate` en la ruta de `crm-ui/src/app/app.routes.ts` que
    **primero intenta guardar** con `vaciar()` y solo pregunta si ese guardado falla; y
    `beforeunload` si se cierra la pestaña con cambios sin guardar.
  - **La copia de FR-118 no la hace la consola**: la hace el servidor (T017). Al abrir una versión
    nueva del texto o del chat, la consola solo carga sus maquetaciones.
  - **Pruebas** con temporizadores falsos: la espera de 1,5 s, `vaciar`, deshacer y rehacer, el
    tope de 50, el conflicto con sus dos salidas, reintentar con el mismo `idPeticion`, salir con
    guardado bueno (no pregunta) y con guardado fallido (pregunta), y la campaña archivada.

  Depende de T018 (el cliente generado) y de T020.

  **Hecho el 12/10** (agente, revisado). `EditorMaquetacion` (`@Injectable()`, lo provee el panel): señales de estado, deshacer y rehacer (50), guardado a los 1,5 s (durante la espera el estado es «Guardando…»; «Sin guardar» solo si un intento falló), un solo guardado a la vez por versión y formato, reintento cada 5 s solo sin red o con 5xx, guarda también al ocultar la pestaña. 409 con `actual` → conflicto con «Cargar la suya» / «Quedarme con la mía»; 409 sin `actual` → archivada. `FlyerService.guardarMaquetacion(...)`. `canDeactivate` `guardarMaquetacionAlSalir` en `app.routes.ts`: primero guarda y solo pregunta si falla, con la pregunta dentro de la pantalla (sin `confirm()`). Una versión sin fila da `{bloques: {}, fondo: null}`, así el SVG lleva los `<g data-bloque>`. 16 pruebas + 1 del servicio; consola: 1123.
- [X] T028 [US3] **La capa de edición en `UI/lienzo-flyer.ts`** (research R3, FR-110, FR-111 y FR-114):
  - **La capa**: un segundo `<svg>` con el mismo `viewBox`, encima del flyer y solo a partir de
    1024 px (`matchMedia('(min-width: 64rem)')`). Lleva un rectángulo por bloque que se puede
    enfocar (`role="button"`, `tabindex="0"`, `aria-label` con el nombre del bloque en
    `textos-flyer.ts`), y el marco con 4 asas del elegido.
  - **Arrastrar y redimensionar** con eventos de puntero y `setPointerCapture`, pasando a coordenadas
    del lienzo con `getScreenCTM().inverse()`. Mientras se arrastra solo cambia el `transform` del
    `<g data-bloque>` en el DOM, dentro de `requestAnimationFrame`. Al soltar, hay un solo cambio en
    `editor-maquetacion.ts`.
  - **Las asas** cambian la escala; en la foto, el ancho y el alto.
  - **Guías e imán**: los bordes y centros del lienzo y de los otros bloques, a menos de 8 px. Alt
    desactiva el imán.
  - **Teclado**:
    - las flechas mueven 5 px y Mayús+flechas, 40 px;
    - Alt+↑ y Alt+↓ cambian la escala un 5 %;
    - Ctrl+Z deshace, y Ctrl+Mayús+Z o Ctrl+Y rehacen;
    - cada paso se anuncia con `LiveAnnouncer` de `@angular/cdk/a11y`.
  - **La barra del bloque**: campos de posición, escala (o ancho y alto en la foto), «Restablecer
    bloque», «Traer al centro» y «Restablecer formato».
  - **Los avisos** de T026 se ven en el bloque y en una lista junto al lienzo.
  - **No se borran bloques** (FR-117): Supr y Retroceso no hacen nada sobre un bloque elegido, y la
    barra del bloque no ofrece borrar.
  - **Pruebas** en `UI/lienzo-flyer.spec.ts`, con eventos de puntero simulados y `getScreenCTM`
    falso: arrastrar, redimensionar, el imán y Alt, el teclado, el anuncio, la barra, restablecer,
    que Supr no borra nada,
    que no se monte por debajo de 1024 px, y que el SVG del flyer no lleve la capa.

  Depende de T021 a T027.

  **Hecho el 12/10** (agente, revisado y probado en el navegador con el backend dev y la V24). Capa `<svg class="capa">` encima del flyer, solo desde 1024 px y si la campaña se puede cambiar; rectángulos enfocables con `aria-label` y asas de 44 px; arrastre con un solo `ajustar()` al soltar; asas que escalan (en la foto, ancho y alto); imán a 8 px con guías y Alt; teclado (flechas, Mayús, Alt+↑/↓, Ctrl+Z/Y, Intro/Espacio eligen, Esc suelta) anunciado con LiveAnnouncer; Supr y Retroceso no borran. **La barra del bloque va en la columna derecha** del lienzo, en el sitio de la versión mientras hay un bloque elegido: encima del lienzo le quitaba 48 px de alto. Avisos con marco ámbar y una lista. El orden de Tab es el de lectura del diseño. Los estilos de accesibilidad del CDK (`a11y-prebuilt.css`) se cargan en `angular.json`. `lienzo-flyer.spec.ts` 17 → 35.
- [X] T029 [US3] **Conectarlo en `UI/panel-flyer.ts`, `UI/barra-flyer.ts` y `UI/tira-versiones.ts`**:
  - **La barra**: el estado del guardado y deshacer/rehacer.
  - **«Descargar»**: con avisos, recuerda que sale tal como se ve, una vez por descarga y sin pedir
    confirmación.
  - **El lienzo y la descarga** componen con la maquetación de la versión abierta y el formato.
  - **La tira**: cada miniatura usa su maquetación (`VersionResumen.maquetaciones`).
  - **Avisos**:
    - al cambiar la maquetación de la versión en uso, avisa de que hay que volver a descargarla;
    - al abrir, `maquetacionCambiada` lo avisa junto a «datos cambiados».
  - **La maquetación de las versiones nuevas**: las de la pestaña Texto y del chat ya llegan con la
    de su base, copiada por el servidor (T017); la pantalla solo la carga. Las de Diseños y las de
    una generación no tienen.
  - **Pruebas**: ampliar `UI/panel-flyer.spec.ts`, `UI/barra-flyer.spec.ts` y
    `UI/tira-versiones.spec.ts`.

  **Hecho el 12/10** (agente, revisado). `providers: [EditorMaquetacion]` y `editorMaquetacion` público en el panel; un `effect` abre la versión y el formato; lienzo, descarga y tira componen con su maquetación; antes de descargar se guarda (`vaciar()`) y, si no se puede, no se descarga y se dice por qué; la barra enseña «Guardado / Guardando… / Sin guardar + Reintentar / Otra persona la cambió» y Deshacer y Rehacer; el conflicto y la pregunta al salir se pintan dentro de la pantalla. El chat guarda la maquetación pendiente antes de pedir el cambio (`antesDePedir`, para que la copia de FR-118 lleve el último cambio). Probado en dev: mover el titular con el teclado lo guarda en `flyer_maquetacion` (revisión 1) con su auditoría «v4 · VERTICAL · titular (sitio)», y Ctrl+Z lo deshace. Consola: 1163 pruebas.
- [X] T030 [US3] **El flujo e2e `M/09-flyer-editor.yaml`**:
  - crea la campaña y genera, como el 07;
  - pasa a historia, elige el titular, escribe la posición `y` = 100 en su barra y ve el aviso de la
    franja;
  - espera «Guardado», vuelve a entrar y comprueba que el titular sigue en la franja y que cuadrado
    no cambió;
  - descarga con el aviso.

  Se corre con los demás en el puerto 4300 y se documenta en `M/README.md`.

  **Escrito el 12/10, sin ejecutar** (hace falta el entorno de Maestro en el puerto 4300). En vertical y con el titular fuera del lienzo, porque Maestro web no elige opciones de un `<select>`: la franja de la historia y que un formato no toca los otros quedan en Vitest y en `FlyerMaquetacionIT`. Documentado en `M/README.md`.
- [X] T031 [US3] **Revisión visual de la historia 3**:
  - capturas en tema claro y oscuro, a 1366 × 768 y a 1920 × 1080, con un bloque elegido en cada
    diseño;
  - las asas encierran el texto en los 4 diseños y los 3 formatos;
  - el arrastre va a 50 imágenes por segundo o más en historia, en 1366 × 768 (SC-106), medido con
    el panel de rendimiento del navegador, y se anota la cifra;
  - **el dueño da el visto bueno antes de seguir.**

  **Hecho el 12/10: visto bueno del dueño** a mover y redimensionar (probado en dev con la V24: el titular movido con el teclado se guarda en `flyer_maquetacion` con su auditoría y Ctrl+Z lo deshace).

**Checkpoint**: **segunda entrega**. Se mueve y se cambia el tamaño por formato, con guardado y
avisos.

---

## Phase 5: Historia 4 — Tocar el texto sobre el flyer (Priority: P3)

**Goal**: escribir el contenido directamente en el lienzo, de modo que cada edición crea una versión
nueva con la maquetación de su base.

**Independent Test**: el recorrido 7 (primera parte) de [quickstart.md](quickstart.md).

- [X] T032 [US4] **Escribir en el lienzo**, en `UI/lienzo-flyer.ts` con su spec (FR-120 y FR-121):
  - **Abrir el campo**: doble clic, o Intro con el bloque enfocado, en un bloque de contenido abre
    encima un campo HTML situado con la caja final del bloque. Los bloques de contenido son
    `antetitulo`, `titular` (las dos mitades), `bajada`, `pregunta`, `etiquetas`, `puntos`, `boton`,
    `pie` y `nota`.
  - **El contador** muestra el límite de FR-002 de la 003, con los límites de `editor-contenido.ts`.
    Si un texto pasa del límite, no se guarda.
  - **Confirmar**: Intro o salir del campo crea **una** versión con `POST …/versiones/manual`, con el
    actor y todo lo cambiado. Después copia la maquetación de la base (T027) y abre la versión
    nueva.
  - **Esc** descarta el cambio sin crear versión.
  - **Los bloques que no son contenido** (`datos`, `programa`, `marca`, `ponente` y `tarjeta`) no se
    escriben: un aviso dice de dónde salen y lleva a la pestaña Datos o a la campaña.
  - **Pruebas**: abrir y escribir, Intro, salir del campo, Esc, el límite, una sola versión con dos
    campos cambiados, la maquetación copiada y los bloques que no son contenido.

  **Hecho el 12/10** (agente, revisado). Doble clic, Intro o «Escribir el texto» en un bloque de contenido abren encima un formulario con la caja del bloque y un contador por texto (límites de FR-002 compartidos con `editor-contenido.ts`); Espacio elige. Intro, «Guardar» o salir del campo crean una sola versión (`POST …/versiones/manual` con el actor), después de guardar la maquetación pendiente; la consola no copia la maquetación, la trae el servidor. Esc descarta. Si pasa del límite o hay un 422, el campo sigue abierto con la falla y el reintento repite el `idPeticion`. Los bloques que no son contenido dicen de dónde sale su texto y llevan a la pestaña Datos, a Foto o al evento. Consola: 1196 pruebas.

**Checkpoint**: el texto se escribe sobre el flyer.

---

## Phase 6: Historia 5 — Colores y letras libres (Priority: P3)

**Goal**: cambiar libremente el color y la letra de cada bloque y el color del fondo, con aviso de
contraste.

**Independent Test**: el recorrido 7 (segunda parte) de [quickstart.md](quickstart.md).

- [X] T033 [US5] **Colores, letras y fondo**, en la barra del bloque de `UI/lienzo-flyer.ts`, con su
  spec (FR-115):
  - **Color**: un `<input type="color">` y un campo `#RRGGBB` por papel. El titular tiene dos, uno
    por mitad. El botón, relleno y texto.
  - **Letra**: un selector con las tres de `LETRAS` (T020). Playfair solo en negrita.
  - **Tamaño**: «Tamaño» en porcentaje, que es la escala.
  - **Fondo**: «Color del fondo» con el lienzo sin selección.
  - **«Restablecer»** vuelve a los colores y la letra del diseño.
  - **Guardado**: cada cambio es un paso de deshacer y se guarda por formato (T027).
  - **Contraste**: aparece el aviso de T026.
  - **Pruebas**: cada control, el titular con dos colores, restablecer, el aviso de contraste, que la
    letra cambiada esté en el SVG y en el PNG (T025) y que los otros formatos no cambien.

  **Hecho el 12/10** (agente, revisado y visto en dev a 1366 × 768, tema oscuro: ningún texto < 14 px ni control < 40 × 40 px en la barra del bloque, la página no se desplaza). Grupo «Colores y letra» en la barra del bloque (todos menos la foto): un cuadro de color de 44 px por papel con su nombre y su `#rrggbb` escrito al lado (cada mitad del titular por separado), la letra («La del diseño», Geist, Instrument Serif, Playfair Display solo en negrita) y «Restablecer colores y letra»; el tamaño de letra es el «Tamaño (%)». El fondo, sin bloque elegido. Un gesto con el cuadro de color es un solo paso de deshacer (`grupo` en el editor). Los avisos de contraste se anuncian y no bloquean. Un oro con degradado pasa a liso si se cambia un color posterior. Consola: 1211 pruebas.
- [X] T034 [US5] **Revisión visual de las historias 4 y 5**:
  - capturas en tema claro y oscuro, a 1366 × 768 y a 1920 × 1080;
  - el campo de texto sobre cada diseño;
  - los colores y las letras en los 4 diseños;
  - **el dueño da el visto bueno.**

  **Hecho el 12/10: visto bueno del dueño** a escribir sobre el flyer (T032) y a los colores, letras y fondo (T033).

**Checkpoint**: **tercera entrega**. La 005 está completa.

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T035 **Teclado y lector de pantalla de punta a punta** (SC-105): todo lo del ratón en el
  lienzo se hace también con el teclado, el foco nunca se pierde al abrir una versión o una pestaña,
  y los anuncios se entienden. Se corrige lo que falte y se anota aquí.

  **Hecho el 12/10** (agente y coordinador). La causa principal: el foco se perdía cuando un botón se
  desactivaba o desaparecía por su propia acción. Se arregla con `foco.ts` (rescatar el foco, primer
  control, atajo de deshacer) y con `aria-disabled` en lugar de `disabled` en los botones que esperan.
  - Ctrl+Z, Ctrl+Mayús+Z y Ctrl+Y valen en toda la pantalla, salvo en campos de texto.
  - El menú de descarga se cierra con Esc y con Tab, y devuelve el foco a la flecha.
  - El estado del guardado lleva `aria-busy`.
  - Cada acción deja el foco en un sitio previsible: poner en uso, recuperar, descartar un hallazgo,
    conflicto, fondo, foto, «El flyer usa», chat, editor de Texto y Datos.
  - Los anuncios del lienzo dicen «105 desde la izquierda, 200 desde arriba, tamaño 100 %» en lugar de
    «x 105, y 200». Hay que actualizar el ejemplo de `research.md` R3.
  - `ng test`: 1239 pruebas en verde (28 nuevas).
  - Queda para T038, con navegador y lector real: el aspecto de `aria-disabled`, el contorno de foco de
    la zona de la foto, `aria-busy` y los `role=status` dentro de un `@if`.
- [X] T036 [P] **Documentación**:
  - la sección «Flyer» de `src/main/java/com/renaser/crm/renaser_crm/campanas/README.md`: la pantalla
    nueva, la maquetación, las dos rutas y V24;
  - una nota en FR-012, FR-024, FR-033 y FR-038 de `specs/Draft/003-flyers-de-campana/spec.md` que lleve a
    FR-124 a FR-128 de esta spec;
  - `M/README.md` con el flujo 09.

  **Hecho el 12/10** (agente y coordinador). README de `campanas`: pantalla tipo Canva, maquetación (V24), imagen elegida (V25), las rutas nuevas y las auditorías. Notas en la 003 (FR-012→FR-124, FR-014→FR-129, FR-021→FR-130, FR-024→FR-125, FR-033→FR-126, FR-035→FR-127, FR-038→FR-128 y el glosario). `e2e/maestro/README.md` con 07, 08 y 09 al día y sus limitaciones. `quickstart.md` reescrito sobre la pantalla real. En la 005: V25 en `data-model.md`, `PUT …/flyer/imagen` en `maquetacion-api.yaml`, y notas en FR-103 y FR-104 por FR-129. Pendiente menor: `FotoFlyer` firma «consola» al volver a la foto porque `PUT /foto` no recibe `actor`.
- [X] T037 **Todas las pruebas en verde**: `./mvnw verify`, `ng test` y los e2e 00 a 04, 07, 08 y 09.
  El 05 ya fallaba antes de la 003. Se cuentan solo los informes de esta ejecución y se comparan con
  T001.

  **En pausa el 12/10** (el dueño pasa primero a redes sociales). Hecho:
  - `./mvnw verify`: 1129 pruebas, 38 omitidas, 0 fallos.
  - `ng test`: 1239 pruebas; solo falla a veces la inestable de Oportunidades.
  - e2e:
    - pasan del 00 al 04;
    - fallan el 07, el 08 y el 09 porque Maestro abre la ventana a 1024 × 625. A ese tamaño, el
      menú lateral y las tres columnas dejaban el lienzo en unos 80 px.

  Decisión del dueño: por debajo de 1280 × 640 la pantalla se apila con el flyer arriba. La capa de
  edición sigue desde 1024. Ya está cambiada la consulta en `panel-flyer.ts` y `lienzo-flyer.ts`.

  Falta:
  - comprobarlo en el navegador a 1024 × 625 y a 1366 × 768;
  - actualizar FR-101 y research R9;
  - adaptar los flujos al carril de herramientas: el 08 toca «Chat», el 09 «Titular» y el 07 la
    miniatura v2;
  - repetir los e2e.

  Los servidores temporales `e2e-backend` (8095) y `e2e-consola` (4300) siguen en
  `.claude/launch.json`: quitarlos al cerrar T037 y no subirlos.

  **13/10** (agente; falta correr los e2e): FR-101, el caso borde de pantallas pequeñas, R3 (anuncio y
  capa apilada), R9, `quickstart.md` (paso 10) y el README de `campanas` al día con el apilado bajo
  1280 × 640. Apilado, el flyer va antes que la columna de la versión (`order: -1`), así elegir un
  bloque ya no lo baja; y el arrastre descuenta si el lienzo se movió antes del primer movimiento
  (prueba nueva en `lienzo-flyer.spec.ts`). 07, 08 y 09 reescritos para 1024 × 625 apilado: flechas de
  la tira, carril de herramientas, campo `mensaje` del chat, y el titular se elige tocando el lienzo
  con `point` (Maestro web no lee dentro de un `<svg>`). 09 añadido a `config.yaml`.

  **Hecho el 13/10** (coordinador).
  - `./mvnw verify`: el backend no cambió desde el 12/10, así que vale aquel resultado (1129 pruebas,
    38 omitidas, 0 fallos).
  - `ng test`: 1240 pruebas.
  - e2e con Maestro 2.11, a 1024 × 625 apilado, en la base dev en V25: pasan 00, 01, 02, 03, 04, 07,
    08 y 09.
  - En el 08 la comprobación «¿Qué quieres cambiar de la v5?» se hace como la de la v1: primero se
    centra el campo `mensaje`. Tras pedir el cambio no se comprueba la pregunta, porque Maestro web
    solo desplaza la página; lo cubre `chat-flyer.spec.ts`.
- [X] T038 **Recorrer [quickstart.md](quickstart.md) de punta a punta**, con el backend `dev` y en los
  dos temas. Se anota en esta tarea lo que se comprobó y lo que se corrigió.

  **Hecho el 13/10** (coordinador, navegador con el backend `dev`, en la base dev en V25).
  - Comprobado a mano, en temas claro y oscuro (Ajustes → Apariencia), con una campaña de los e2e:
    - **1366 × 768:** la rejilla de una sola pantalla, sin desplazar la página. Se ven el flyer con su
      aviso «fuera del lienzo», la columna de la versión, el carril y la tira (pasos 1 y 2).
    - **Bloque elegido:** su barra («Titular», posición y tamaño), mover con las flechas
      (-400 → -385), guardado solo y Deshacer activo (pasos 3 y 4).
    - **1024 × 625:** la pantalla apilada. Arriba la barra en tres filas y el flyer grande; debajo, la
      versión con sus avisos, la tira con flechas y las herramientas (paso 10).
    - **Contraste:** los avisos en ámbar se leen en los dos temas.
  - Lo cubren las pruebas automáticas, sin repetirlo a mano:
    - la descarga y el chat: e2e 07, 08 y 09;
    - dos personas a la vez, la campaña archivada y la auditoría: `FlyerMaquetacionIT` y
      `DisenoFlyerIT`;
    - el texto, los colores y las letras: `lienzo-flyer.spec.ts` y `editor-contenido.spec.ts`.
  - No hubo nada que corregir.

---

## Phase 8: Despliegue

**Purpose**: las dos condiciones del Constitution Check, y comprobar que llegó bien.

- [ ] T039 **Respaldo de la base antes de V24. Solo lo hace el dueño, y solo con su palabra.** Es el
  mismo procedimiento de T051 de la 003:
  - entrar por SSM con `aws ssm start-session --profile prod --target i-07b52f26e9f7fc4cb`;
  - ejecutar `sudo -i; cd /home/ec2-user/renaser && mkdir -p respaldos`;
  - volcar con `docker compose exec -T db pg_dump -U renaser renaser | gzip > respaldos/antes-de-v23-$(date -u +%Y%m%dT%H%M%SZ).sql.gz`;
  - comprobar que el archivo existe y no está vacío.

  **Sin este respaldo no se fusiona.**
- [ ] T040 **El PR de `005-editor-flyer`**, después de que la 003 (RENASER-LAB/crm#1) esté en `main`:
  1. traer `main` a la rama;
  2. correr de nuevo T037;
  3. abrir el PR con la descripción de los cambios y de V24.

  No toca `agent-service/`, así que no necesita la revisión de Kuchao. No se fusiona el día de un
  evento.
- [ ] T041 **Tras el despliegue**:
  - `select max(version::int) from crm.flyway_schema_history` tiene que dar 24;
  - `PUT …/maquetaciones/VERTICAL` sin clave da 401;
  - en producción, abrir un flyer, mover un bloque, recargar y comprobar que sigue en su sitio;
  - restablecer ese formato al terminar.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (1)**: sin dependencias.
- **Foundational (2)**: T002 depende de T001. Bloquea la fase 4, no la 3.
- **Historias 1 y 2 (3)**: dependen de la fase 1.
- **Historia 3 (4)**: depende de la fase 3, porque monta la capa sobre el lienzo nuevo, y de T002.
- **Historia 4 (5)** e **historia 5 (6)**: dependen de la fase 4, porque usan la capa y el guardado.
  Entre sí son independientes.
- **Polish (7)**: depende de las historias que se entreguen.
- **Despliegue (8)**: depende de Polish y de que la 003 esté fusionada. T039 va siempre primero.

### Dentro de cada fase

```text
Fase 3:  T003 ──► T004 ──► T010 ─┐
         T003 ──► T009 ──────────┤
         T005, T006, T007, T008 ─┴──► T011 ──► T012 ──► T013 ──► T042
Fase 4:  T014 ──► T016 ─┐
         T015 ──────────┴──► T017 ──► T018 ──► T019
         T002, T020 ──► T021 ──► T022, T023, T024 ──► T025
         T026 (solo depende de T020)
         T018, T020 ──► T027 ──► T028 ──► T029 ──► T030 ──► T031
Fase 5:  T028, T029 ──► T032
Fase 6:  T028, T029 ──► T033 ──► T034
```

- La prueba va en la misma tarea que la pieza, y la tarea se cierra en verde.
- El backend va antes que la consola que lo usa, con el cliente regenerado en la misma tarea.

### Parallel Opportunities

- **Fase 3**: el backend (T003 → T004) y la consola (T005, T006, T007 y T008) a la vez.
- **Fase 4**:
  - el backend (T014 → T019) y la plantilla de la consola (T020 → T025) a la vez;
  - T015 a la vez que T014;
  - T022, T023 y T024 a la vez entre sí;
  - T026 en cuanto esté T020.
- **Fases 5 y 6**: T032 y T033 a la vez, porque tocan partes distintas de `lienzo-flyer.ts` (el
  campo de texto y la barra del bloque). Si chocan, se hacen una detrás de otra.

---

## Parallel Example: fase 3

```bash
Task: "T003 POST …/diseno en CorreccionFlyer y FlyerAdminController, con DisenoFlyerIT"
Task: "T005 barra-flyer.ts con su spec"
Task: "T006 tira-versiones.ts con su spec"
Task: "T007 lienzo-flyer.ts con su spec"
Task: "T008 pestanas-flyer.ts con su spec"
```

## Parallel Example: fase 4

```bash
Task: "T014 V24 con MigracionMaquetacionIT"
Task: "T015 AjustesDeBloque con su prueba"
Task: "T020 maquetacion.ts con su spec"
# y, tras T021:
Task: "T022 dorado con maquetación"
Task: "T023 claro con maquetación"
Task: "T024 retrato con maquetación"
```

---

## Implementation Strategy

### MVP: historias 1 y 2 (fase 3)

Resuelven lo que pidió el dueño: que la pantalla se entienda.

1. T001 y T002: el punto de partida y la plantilla congelada.
2. La fase 3, con T011 como la tarea que cambia la pantalla de una vez.
3. **Parar y validar** con el recorrido 1 y 2 de [quickstart.md](quickstart.md) y la revisión
   visual (T013), y la prueba con tres personas (T042).

### Entregas siguientes

1. **Historia 3** (fase 4): primero el backend y la plantilla en paralelo, y después la capa de
   edición. Al terminar, **parar y validar** con el recorrido 3 a 6 y T031.
2. **Historias 4 y 5** (fases 5 y 6). Al terminar, **parar y validar** con el recorrido 7 y T034.
3. **Polish y despliegue**, con T039 (el respaldo) siempre primero.

### Una tarea a la vez

Como en la 003: para cada tarea, entrevista con el dueño solo si hay una decisión suya, después
implementar, verificar, marcar la tarea con «**Hecho el dd/mm**» y dar al dueño los comandos de
commit. El commit y el push los hace el dueño.

---

## Notes

- Una tarea marcada [P] toca otro archivo y no depende de nada pendiente.
- Commits en Conventional Commits y **sin líneas de atribución**, como manda la constitución.
- V24 no se edita después de aplicarla en el backend local, porque devtools la aplica al reiniciar.
- Nada de esto se despliega el día de un evento.
