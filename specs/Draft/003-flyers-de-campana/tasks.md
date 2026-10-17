---

description: "Tareas de implementación: Flyers del evento desde la campaña"
---

# Tasks: Flyers del evento desde la campaña

**Input**: Documentos de diseño de `/specs/Draft/003-flyers-de-campana/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts), [quickstart.md](quickstart.md)

**Tests**: se escriben **junto a cada pieza**, en la misma tarea, porque la constitución no deja
publicar si falla `./mvnw verify`, `ng test` o `uv run pytest`.

**Organization**: por historia, de P1 a P3, para entregar por incrementos. **Con las historias 1 y 2
ya hay un flyer descargable.**

## Format: `[ID] [P?] [Story] Description`

- **[P]**: se puede hacer en paralelo (otro archivo, sin depender de una tarea pendiente)
- **[Story]**: la historia a la que pertenece (US1 a US7; US6 y US7 son la ampliación del 07/10)

## Rutas

Abreviaturas usadas en las tareas:

| Abreviatura | Ruta |
|---|---|
| `J/` | `src/main/java/com/renaser/crm/renaser_crm/` |
| `T/` | `src/test/java/com/renaser/crm/renaser_crm/` |
| `UI/` | `crm-ui/src/app/features/campanas/flyer/` |
| `AG/` | `agent-service/src/event_agent/` |

Los tres frentes —backend, consola y agente— se tocan solo a través de los contratos de
`contracts/`, así que pueden avanzar en paralelo.

---

## Orden acordado (entrevistas del 02/10 y 06/10)

**Ya no hay bloqueo de pantallas.** El sistema de diseño del rediseño del panel (`specs/004`) entró en `main` el 02/10 y esta rama se actualizó desde `main` ese mismo día (conflictos en `contracts/openapi-crm.yaml` y `crm-ui/angular.json`, resueltos quedándose con lo de las dos ramas). Las pantallas del flyer se hacen ya con el diseño nuevo.

Se trabaja **primero toda la lógica del backend del CRM y después las vistas** (pedido del dueño el 06/10, que sustituye al orden por bloques visibles del 02/10). Una tarea a la vez, con su entrevista:

| Paso | Tareas | Al cerrarlo |
|---|---|---|
| 1. Base | T005–T014 | El servidor lee el flyer de una campaña (`GET …/flyer`) |
| 2. Backend de generar, con el redactor falso en `dev` | T024–T028 | Se genera una versión, con revisión de fechas, horas, sedes y contactos, costo e idempotencia, sin depender del agente |
| 3. Backend de foto, días, ponente y descargas | T030–T033 | Todo el MVP del backend |
| 4. Backend de versiones y corrección a mano | T037, T038, T040 | Historial, valoración y versión a mano |
| 5. Backend del fondo con IA (apagado) | T042, T043 | |
| 6. Campaña archivada | T045 | Toda escritura da 409 |
| 7. Agente | T018–T023 (con revisión de Kuchao) | El redactor real detrás de `RedactorFlyerHttp` |
| 8. Vistas | T015–T017, T029, T034–T036, T039, T041, T044 | Las pantallas, ya sobre un backend completo |
| 8b. Ampliación del 07/10: cuatro diseños y chat | T055–T067, T069 | Cada «Generar» da cuatro versiones con su diseño, y el chat pide cambios al agente |
| 9. Cierre y salida a producción | T046–T054, T068 | T051 (respaldo antes de V20, V21 y V22) va siempre primero |

### Plan con estimaciones (06/10)

Tiempo de trabajo efectivo por tarea: entrevista, código, pruebas y revisión. No incluye esperas, como la revisión de Kuchao o una ventana de despliegue sin evento. Está calculado con el ritmo del 06/10, en que se cerraron T012 a T026. **Hechas al 07/10: 65 de 69**: T001–T047, T049, T050, T054–T069. La ampliación del 07/10 añadió T055–T068, y el tercer ejemplo del dueño, T069 (R20). **Pasos 1 a 7 cerrados: todo el backend del CRM y el agente están hechos.** **Paso 3 cerrado: el backend del MVP está completo.** **Historias 1 y 2 completas: ya hay un flyer descargable.** **Paso 8 cerrado: las cinco historias funcionan en la consola.**

| Paso | Tareas | Finalidad | Tiempo |
|---|---|---|---|
| 2. Generar (backend) | T027 | Orquestar la generación: comprobar datos, llamar al redactor, validar, guardar la versión, revisarla, registrar el costo y auditar. Idempotente | 2,5 h |
| | T028 | Rutas para generar, ver una versión y descartar hallazgos, con sus pruebas (201, 200, 409, 422, 503) | 2 h |
| | — | `/speckit-analyze`: comprobar que spec, plan y tareas siguen cuadrando. **Hecho el 06/10**: ningún hallazgo crítico. El C1 (una llamada que se agota sin informar uso no quedaba registrada) se corrigió en el código, y los de texto (I1–I9, U1, U2) en spec, research, data-model, plan y estas tareas | 0,5 h |
| 3. Foto, días y descargas | T030 | Subir la foto: tipo por los primeros bytes, 7 MB como máximo, almacén privado | 1,5 h |
| | T031 | Rutas de la foto y su encuadre (413, 415, 404) | 1,5 h |
| | T032 | Días anunciados y nombre del ponente | 1 h |
| | T033 | Registrar descargas: bloquea con hallazgos o días que no caben, guarda la huella | 1,5 h |
| 4. Mejores versiones | T037 | Poner una versión en uso y valorarla («sirve / no sirve») | 1,5 h |
| | T038 | Que el redactor no repita titulares y aprenda de los «no sirve» | 1 h |
| | T040 | Versión escrita o corregida a mano, con las mismas comprobaciones | 1,5 h |
| 5. Fondo con IA | T042 | Cliente del generador de imágenes y un falso para local; apagado por defecto | 2 h |
| | T043 | Rutas para pedir, ver y quitar el fondo, con su costo | 1,5 h |
| 6. Campaña archivada | T045 | Toda escritura da 409; ver y descargar sigue funcionando | 1 h |
| 7. Agente (revisión de Kuchao) | T018–T023 | El redactor real en agent-service: esquemas, voz y ángulos, guardas, grafo, ruta y pruebas | 8,5 h |
| | — | Segundo `/speckit-analyze`, tras los pasos 3 a 7. **Hecho el 07/10**: ningún hallazgo crítico. Se corrigieron en el código la descarga idempotente por `idPeticion` (K1) y el campo `terminado` de cada día (U4), ambos con entrevista, y un 4xx del agente, que ya no cuenta como uso (G4). Las tareas de vistas recogen ahora las decisiones del 06/10 (U1–U6). Se añadió T054 para SC-003 (G1) y se corrigieron `quickstart.md`, `plan.md`, `research.md` y las dependencias de estas tareas | 1 h |
| 8. Vistas | T015–T017 | Plantilla del flyer, cliente de la consola y primera pantalla | 5 h |
| | T029 | Generar desde la pantalla, con avisos, hallazgos y costo | 3 h |
| | T034–T036 | Exportar PNG con las fuentes incrustadas, subir la foto y completar el panel | 7,5 h |
| | T039, T041, T044 | Historial, editor a mano y fondo en pantalla | 5,5 h |
| 8b. Ampliación del 07/10 | T055 | V21 y las entidades | 1,5 h |
| | T056, T057 | Generar tres a la vez; rol, cupos y modalidad | 4,5 h |
| | T069 | El cuarto diseño en el backend: V22 y cuatro a la vez | 2,5 h |
| | T058, T059 | Playfair Display y los diseños dorado, claro y retrato en la plantilla | 7 h |
| | T060–T062 | La pantalla de las cuatro, los datos del dorado y el e2e | 6 h |
| | T063 | El grafo `corregir_flyer` (con revisión de Kuchao) | 4 h |
| | T064–T067 | El chat en Spring y en la consola, y su e2e | 8,5 h |
| 9. Cierre y producción | T046 | Accesibilidad para 40+ y flujo e2e del flyer | 3 h |
| | T047–T050 | Documentación, PATCH de la constitución, todas las pruebas y recorrido de `quickstart.md` | 3,5 h |
| | T054, T068 | Evaluar SC-003 y SC-012 con el modelo real (con permiso del dueño para usar la clave) | 2 h |
| | T051–T053 | Respaldo de la base, PR con Kuchao y comprobación tras desplegar | 1,5 h |

**Al 07/10, tras T046, quedan unas 37 h**: la ampliación (unas 30 h, T055–T067) y el cierre (unas 7 h, T047–T054 y T068). Antes de la ampliación quedaban unas 30 h: las vistas (unas 21 h), el cierre (unas 8 h) y T054 (1 h). El cálculo del 06/10 era este: **total pendiente: unas 57 h**, entre 8 y 9 jornadas de 6 a 7 horas útiles. Por bloques: backend del CRM unas 20 h, agente 8,5 h, vistas 21 h y cierre 8 h. Con el orden «backend primero», el flyer descargable llega al terminar las vistas, hacia la hora 50. Después sigue el rediseño del panel (`specs/004`): 38 tareas, unas 54 h.

**Mes 9**: «setiembre», la forma de Perú, que es la que ya dan es-PE en Java y en el navegador, las confirmaciones de WhatsApp y los flyers de UHGO. `DetectorFechas` reconoce las dos formas, así que la revisión no cambia.

## Phase 1: Setup

**Purpose**: lo que las tres partes necesitan antes de empezar.

- [X] T001 [P] Cargar las tipografías del flyer según la entrevista del 01/10. La plantilla usa `font-weight="600"` y `font-style="italic"`. **Geist** ya está en la consola (`@fontsource-variable/geist`, familia `'Geist Variable'`, pesos del 100 al 900). **Instrument Serif**: añadir `@fontsource/instrument-serif` ^5.3.0 (OFL-1.1, regular y cursiva real, con la licencia en el paquete) a `crm-ui/package.json`, y `400.css` y `400-italic.css` a los `styles` de `crm-ui/angular.json`. Comprobado: la build emite las cuatro variantes sin avisos, `ng test` pasa (397 pruebas) y el navegador carga la regular, la cursiva y Geist 600.
- [X] T002 [P] Configurar el flyer según la entrevista del 01/10, en `J/campanas/CampanasProperties.java` (record `Flyers`) y `src/main/resources/application.yaml`:
  - `renaser.campanas.flyers.fondos-ia: ${RENASER_FLYERS_FONDOS_IA:false}`;
  - `precios` por modelo. `Tarifa` lleva `pico`, `valle` y `horas-pico` en UTC, de lunes a viernes; `Precio` va en USD por millón de tokens de entrada, de entrada en caché y de salida. Se carga la tarifa oficial de `deepseek-flash`, consultada el 01/10/2026;
  - `spring.servlet.multipart.max-file-size: 8MB` y `max-request-size: 9MB`, antes 6MB. Las landings mantienen su tope de 5 MB.

  Un modelo sin tarifa deja el costo nulo, nunca 0, y una franja mal escrita impide arrancar. Prueba en `T/campanas/CampanasPropertiesTest.java`. La dirección, la clave y el modelo de la API de imágenes pasan a T042.
- [X] T003 [P] Fusionar `specs/Draft/003-flyers-de-campana/contracts/flyers-api.yaml` en `contracts/openapi-crm.yaml` y `contracts/agent-redactar-flyer.yaml` en `contracts/openapi-agent.yaml` (la constitución exige hacerlo en el mismo cambio). Validar con PyYAML que los dos se leen y que ninguna descripción quedó partida por una coma.

  **Hecho el 02/10**:
  - Se fusionaron 13 rutas y 11 esquemas en `contracts/openapi-crm.yaml`, y 1 ruta en `contracts/openapi-agent.yaml`, insertando el texto para no perder el formato ni los comentarios.
  - El parámetro `CampanaId` ya existía y era idéntico: se reutilizó, y se añadió `VersionId`.
  - Validado: sin claves duplicadas, sin referencias rotas y sin descripciones partidas por comas.
  - **Decisión del dueño: se regeneró el cliente de la consola** (`npm run api:gen`). Trae las 19 funciones del flyer y también las de campañas, eventos y variantes que el contrato tenía desde la 001; el único archivo existente que cambia, `intake-request.ts`, solo gana campos opcionales.
  - Pasan 397 pruebas de la consola, 169 del agente y `RespuestaAgenteTest`. La build sale sin avisos.

---

## Phase 2: Foundational

**Purpose**: la base que usan todas las historias: tablas, entidades, datos del evento, la lectura
del flyer y la maqueta en la consola.

**Orden**: la parte de backend de esta fase (T004–T014) va antes que cualquier historia. La de la
consola (T015–T017) se hace con el resto de vistas, en el paso 8 del «Orden acordado» (06/10).

- [X] T004 Crear `src/main/resources/db/migration/V20__flyers.sql`, solo aditiva y compatible con H2 en modo PostgreSQL (JSON en `text`), con las cuatro tablas de `data-model.md`. **`flyer_version`**: `id` uuid PK; `campana_id` FK a `campana(id)`; `numero` («Único con `campana_id`»); `angulo` («`ESPEJO`, `RECUPERA` o `CASO`»); `contenido` text; `foto_ideal`; `origen` («`IA` o `PERSONA`»); `version_base_id` nulo FK a `flyer_version(id)`; `sin_caso` boolean; `titular_sobra` integer nulo; `veredicto` («`SIRVE` o `NO_SIRVE`»); `motivo_valoracion` («Hasta 300 caracteres»); `valorado_en`; `id_peticion` («Único con `campana_id`»); `creado_en`. **`flyer`**: `campana_id` uuid PK FK a `campana(id)`; `version_en_uso_id` nulo FK a `flyer_version(id)`; `dias_anunciados` («Nulo significa todos los días de la campaña»); `nombre_ponente` («Hasta 60 caracteres»); `foto_clave`; `foto_tipo` («`image/png`, `image/jpeg` o `image/webp`»); `foto_bytes` («Como mucho 7 340 032 (7 MB)»); `foto_foco` («`IZQUIERDA`, `CENTRO` o `DERECHA`; por defecto `CENTRO`»); `fondo_clave`; `fondo_escena` («hasta 500 caracteres»); `ultima_descarga_huella`; `ultima_descarga_en`; `creado_en`; `actualizado_en`. **`flyer_hallazgo`**: `id`; `version_id` FK; `tipo`; `severidad`; `origen`; `campo`; `fragmento`; `esperado` nulo; `estado` («`ABIERTO` o `DESCARTADO`»); `motivo_descarte` («Obligatorio para descartar; hasta 500 caracteres»); `descartado_por`; `descartado_en`. **`uso_ia`**: `id`; `campana_id` FK; `version_id` nulo; `tipo` («`TEXTO_FLYER` o `FONDO_FLYER`»); `modelo`; `tokens_entrada`, `tokens_entrada_cache` y `tokens_salida` nulos; `costo` numeric(12,6) («Nulo si no se conoce. **Nunca 0 por defecto**»); `moneda` («`USD`»); `creado_en`. Índices por `campana_id` y por `version_id`. **No se despliega sin T051.**

  **Hecho el 02/10**:
  - Cuatro tablas, solo aditivas, con las reglas de `data-model.md` como `CHECK`, igual que V17: 25 `CHECK`, 7 claves ajenas y 3 únicas.
  - Además, una clave ajena compuesta impide poner en uso una versión de otra campaña, y la foto va entera o no va.
  - `PruebaDeIntegracion` vacía las tablas nuevas antes de `campana` y suelta antes `version_base_id`.
  - Prueba en `T/campanas/flyer/MigracionFlyersIT.java`, con 6 casos.
  - `./mvnw verify` en verde, con 516 pruebas unitarias y 253 de integración, incluidas las de PostgreSQL 16 real. V20 queda aplicada en la base local.
  - **Ojo:** esas pruebas de PostgreSQL vacían la base local de `dev` (la del puerto 5434), así que se perdieron los datos de prueba locales.
  - No se despliega sin T051.
- [X] T005 [P] Extraer de `J/scheduling/application/ParametrosPlantilla.java` `horaLegible()` («5:00 p. m.», «9:30 a. m.», sin depender del locale de la JVM) y `FECHA_LARGA` (`EEEE d 'de' MMMM` en es-PE: «sábado 26 de setiembre») a `J/shared/FormatoParaPersonas.java`, como `hora(LocalTime)` y `fecha(LocalDate)`, y añadir `fechas(List<LocalDate>)` («viernes 25 y sábado 26 de setiembre»). `ParametrosPlantilla` pasa a usarlo **sin cambiar su salida**. Prueba en `T/shared/FormatoParaPersonasTest.java`; las pruebas actuales de `ParametrosPlantilla` siguen en verde.

  **Hecho el 02/10** (entrevista: el mes 9 es «setiembre», y con varios días va cada uno con su nombre):
  - `J/shared/FormatoParaPersonas.java` tiene `hora()` («5:00 p. m.», armada a mano), `fecha()` («sábado 26 de setiembre», es-PE de CLDR, que no depende del locale de la máquina) y `fechas()`:
    - ordena las fechas, quita repetidos y nulos, y pone el mes una sola vez por mes: «viernes 25, sábado 26 y domingo 27 de setiembre», «martes 29, miércoles 30 de setiembre y jueves 1 de octubre»;
    - sin ninguna fecha lanza `IllegalArgumentException`: nunca inventa una.
  - `ParametrosPlantilla` usa `fecha()`, y `horaLegible()` delega en `hora()`.
  - Pruebas: 11 en `T/shared/FormatoParaPersonasTest.java`, incluida la comparación con el formato antiguo en los 366 días de 2028. `ParametrosPlantillaTest` (20) y `EstructuraModulithTest` en verde.
- [X] T006 [P] Añadir a `J/shared/audit/Acciones.java` las 11 acciones: `FLYER_GENERADO`, `FLYER_CORREGIDO`, `FLYER_VALORADO`, `FLYER_EN_USO`, `FLYER_DIAS`, `FLYER_FOTO`, `FLYER_FOTO_ENCUADRE`, `FLYER_FONDO`, `FLYER_FONDO_QUITADO`, `FLYER_HALLAZGO_DESCARTADO` y `FLYER_DESCARGADO`.

  **Hecho el 02/10**: las 11 constantes van en `J/shared/audit/Acciones.java`, en un bloque «Flyers de campaña», con una línea de explicación donde el nombre no basta (`FLYER_CORREGIDO` es una versión escrita o corregida a mano; `FLYER_FONDO`, el fondo pedido a la IA de imágenes).
- [X] T007 [P] Añadir `CONTACTO_EN_IMAGEN` a `Hallazgo.Tipo` en `J/campanas/dominio/Hallazgo.java`, sin tocar los tipos que ya existen.

  **Hecho el 02/10**:
  - `CONTACTO_EN_IMAGEN` va antes de `OTRO`. Se guarda como texto (`EnumType.STRING`), así que el orden no afecta a las filas que ya existen, y ni V17 ni V20 restringen `tipo`: no pide migración.
  - Siguiendo el paso 3 del README de campañas, su texto en la consola va en `TIPOS_HALLAZGO` de `crm-ui/src/app/core/campanas/campanas-api.ts`: «La imagen lleva un teléfono, un enlace o un QR».
  - El agente no lo conoce, porque lo detecta la revisión determinista de T025.
  - Prueba en `T/campanas/dominio/HallazgoTipoTest.java`: los tipos de antes siguen, y cada tipo tiene su texto en la consola.
- [X] T008 [P] Crear `J/campanas/flyer/dominio/Flyer.java` (la tabla `flyer`, con el enum `Foco {IZQUIERDA, CENTRO, DERECHA}`) y `J/campanas/flyer/dominio/FlyerRepository.java`. Depende de T004.

  **Hecho el 02/10** (entrevista: las cuatro entidades seguidas, con revisión al final):
  - `Flyer` usa como id el de la campaña (`@AttributeOverride` sobre `campana_id`).
  - Sus métodos validan antes que los `CHECK` de V20, para que el error diga qué falla: ponente hasta 60, foto PNG/JPEG/WebP de hasta 7 MB, escena hasta 500, al menos un día anunciado.
  - Cada cambio actualiza `actualizado_en`.
  - `dias_anunciados` pasa por `IdsJson`, un conversor JPA sin Jackson. `null` sigue significando «todos los días».
- [X] T009 [P] Crear `J/campanas/flyer/dominio/VersionFlyer.java` («Solo cambia de una versión su valoración; el contenido nunca»; enums `Angulo {ESPEJO, RECUPERA, CASO}`, `Origen {IA, PERSONA}` y `Veredicto {SIRVE, NO_SIRVE}`; id UUIDv7 con `J/shared/Uuid7.java`) y `J/campanas/flyer/dominio/VersionFlyerRepository.java`, con búsqueda por `(campanaId, idPeticion)` y el siguiente número de la campaña. Depende de T004.

  **Hecho el 02/10**:
  - Hay dos fábricas, `deIa(...)` y `aMano(...)`; solo la hecha a mano lleva versión base, como pide `ck_flyer_version_base`.
  - Las columnas del contenido van con `updatable = false`. La prueba de integración fuerza un cambio de `contenido` por reflexión y comprueba que la base no se entera.
  - `valorar()` es lo único que cambia una versión, con un motivo opcional de hasta 300 caracteres.
  - El repositorio busca por `(campanaId, idPeticion)` y por las «no sirve», y da el siguiente número.
- [X] T010 [P] Crear `J/campanas/flyer/dominio/HallazgoFlyer.java`, que reutiliza `Hallazgo.Tipo`, `Hallazgo.Severidad` y `Hallazgo.Origen`, con `descartar(motivo, actor)` («Obligatorio para descartar; hasta 500 caracteres»), y `J/campanas/flyer/dominio/HallazgoFlyerRepository.java`. Depende de T004 y T007.

  **Hecho el 02/10** (entrevista: **todos los tipos se pueden descartar, también `CONTACTO_EN_IMAGEN`**, por si el detector confunde una cifra con un teléfono; el motivo mide de 5 a 500 caracteres, como en las landings):
  - Los estados son `ABIERTO` y `DESCARTADO`, sin `RESUELTO`. Descartar exige motivo y quién lo hace.
  - `bloquea()` es abierto + bloqueante.
  - El repositorio lista primero los bloqueantes y tiene `bloqueada(versionId)`.
- [X] T011 [P] Crear `J/campanas/flyer/dominio/UsoIa.java` (tipo «`TEXTO_FLYER` o `FONDO_FLYER`», costo «Nulo si no se conoce», moneda «`USD`») y `J/campanas/flyer/dominio/UsoIaRepository.java`, con la suma conocida y el número de usos sin costo de una campaña. Depende de T004.

  **Hecho el 02/10**:
  - `UsoIa` es `@Immutable`, y su costo puede ser `null`, nunca negativo. Los tokens no son negativos, y la caché no supera a la entrada.
  - `costoConocido()` devuelve `null` si ningún uso tiene costo (sin `coalesce` a 0), y los usos sin costo se cuentan aparte. Así la consola nunca suma un 0 inventado.
  - Pruebas de T008–T011:
    - unitarias en `T/campanas/flyer/dominio/`: `FlyerTest`, `VersionFlyerTest`, `HallazgoFlyerTest`, `UsoIaTest` e `IdsJsonTest`, 15 casos;
    - de integración en `T/campanas/flyer/EntidadesFlyerIT.java`, 5 casos contra la V20 en H2.
- [X] T012 [P] Crear `J/campanas/flyer/aplicacion/ContenidoFlyer.java`: un record con los campos de FR-002 que valida cada límite y dice qué campo falla: antetítulo «2 o 3 palabras»; titular «45 caracteres»; titularAcento «45 caracteres»; bajada «100 caracteres»; pregunta «70 caracteres» (opcional); etiquetas «Hasta 4, de una palabra cada una» (opcionales); puntos «1 o 2, de hasta 46 caracteres cada uno»; acción «30 caracteres»; pie «60 caracteres» (opcional); notaMargen «De 3 a 5 palabras» (opcional). Prueba en `T/campanas/flyer/ContenidoFlyerTest.java`.

  **Hecho el 06/10** (entrevista: **las palabras se cuentan separadas por espacios**, como en la plantilla de UHGO: «auto-liderazgo» es 1 y «20 años» son 2; **los caracteres cuentan como se ven**: una tilde, una ñ o un emoji valen 1):
  - Está en `J/campanas/flyer/aplicacion/ContenidoFlyer.java`. Al construirlo se limpia: quita los espacios de los extremos, deja un solo espacio entre palabras, pasa a `null` los opcionales en blanco y quita los elementos vacíos de las listas. Las mayúsculas no se tocan, porque la plantilla ya las pone al pintar.
  - Comprueba todo a la vez. `ContenidoFlyer.Invalido`, que hereda de `DatoNoProcesableException` y por eso sale como 422, trae la lista entera de `Falla(campo, mensaje)`: `titular`, `puntos[1]`, `etiquetas[0]`…
  - Los máximos son los de FR-002 y los `maxLength` del contrato; el antetítulo admite además 40 caracteres.
  - Prueba en `T/campanas/flyer/ContenidoFlyerTest.java`, con 8 casos: límites, limpieza, grafemas (incluidos un emoji compuesto y una tilde combinada), palabras, etiquetas, puntos, todos los fallos a la vez y la ida y vuelta por JSON con los nombres del contrato, que al leerlo vuelve a comprobar.
- [X] T013 Crear `J/campanas/flyer/aplicacion/DatosDelFlyer.java`: a partir de `DiasDeCampana.de(campanaId)` y `dias_anunciados`, devuelve **como mucho 3 filas** (FECHA, HORA, SEDE) formateadas con `FormatoParaPersonas` en la zona horaria del evento. Con varios días, fecha compacta y sede una sola vez si es la misma; `diasNoCaben` si las sedes difieren o no caben; `faltan` (`FECHA`, `HORA_INICIO`, `SEDE`) si ningún día está completo; `campanaPasada`; y la huella con `HuellaEvento.de(DatosEvento)`. Prueba en `T/campanas/flyer/DatosDelFlyerTest.java` con un día, dos días con la misma sede, dos sedes, un día incompleto y una campaña pasada. Depende de T005.

  **Hecho el 06/10** (entrevista: la fila HORA lleva **solo el inicio**; con **sedes u horas de inicio distintas** los días no caben y se pide limitar; mientras no caben, la vista previa enseña todo y **no se puede descargar**):
  - En `J/campanas/flyer/aplicacion/DatosDelFlyer.java`, con el cálculo puro (`armar`) separado de la lectura (`de`).
  - Los días salen de `EventosDeCampanas.datos(campana)`, con la sede de cada día ya resuelta. Una campaña sin días propios es de todo el evento.
  - Los días anunciados que ya no son de la campaña no cuentan, y si no queda ninguno se vuelve a todos.
  - Los días no caben si hay sedes u horas distintas, si un día no tiene sede y otro sí, o si la fila no cabe. Para esto último se usa la misma cuenta que la plantilla de UHGO, con la letra mínima de 22 px en 928 px de ancho útil.
  - `faltan` solo se rellena si ningún día anunciado está completo (FR-004).
  - `campanaPasada` mira el fin de cada día en la zona del evento.
  - **La huella es el sha256 de las filas que se pintan y de los días anunciados**, no la de `HuellaEvento`, porque esa no incluye la sede propia de cada día y el aviso de «datos cambiados» no saltaría.
  - Prueba en `T/campanas/flyer/aplicacion/DatosDelFlyerTest.java`, con 10 casos. La ruta es esa y no `T/campanas/flyer/` porque prueba métodos del paquete.
  - Se actualizaron el caso límite de varios días en `spec.md`, T033 y el 409 de `…/flyer/descargas` en los dos contratos.
- [X] T014 Crear `J/campanas/flyer/aplicacion/ConsultaFlyer.java`, que arma `FlyerVista` según `contracts/flyers-api.yaml`, y `J/campanas/web/FlyerAdminController.java` con `GET /api/admin/campanas/{campanaId}/flyer`; los records de respuesta van dentro del controlador, como en `CampanasAdminController`. Prueba en `T/campanas/flyer/FlyerAdminIT.java` con 200 y 404. Depende de T008–T013.

  **Hecho el 06/10** (entrevista: **la marca es «RENASER», sin firma por ahora**; va en `renaser.campanas.flyers.marca` con `RENASER_FLYERS_MARCA` y `RENASER_FLYERS_FIRMA`, para cambiarla sin tocar código):
  - Las vistas van como records dentro de `ConsultaFlyer`, igual que `ConsultasCampanas.CampanaVista`. El controlador `J/campanas/web/FlyerAdminController.java` solo delega. Está bajo `/api/admin` y con el interruptor `gestion-eventos`.
  - Abrir el flyer no crea nada: sin fila en `flyer`, devuelve los valores por defecto.
  - El contenido de cada versión viaja tal como se guardó (`JsonNode`), sin volver a validarlo, para que una versión vieja se pueda abrir aunque cambie un límite.
  - `diasDeLaCampana` trae todos los días de la campaña («domingo 4 de octubre · Sede»). Para eso, `DatosDelFlyer.Datos` añade `diasCampana`.
  - `datosCambiados` compara con la huella de la última descarga.
  - El costo de la campaña y el de cada versión son `null` si no se conoce (`UsoIaRepository.costoDeVersion`).
  - `fondosDisponibles` es por ahora `renaser.campanas.flyers.fondos-ia`; T042 añadirá «y el servicio de imágenes está configurado».
  - Está listo `ConsultaFlyer.version(campanaId, versionId)` para `GET …/versiones/{id}` de T028.
  - Pruebas: `T/campanas/flyer/FlyerAdminIT.java`, con 4 casos: sin flyer, con flyer completo, archivada y 404. `GestionEventosApagadaIT` comprueba el 404 con el interruptor apagado.
  - Probado en local con una campaña de prueba («Prueba flyer (local)»).
- [X] T015 [P] Copiar `armarFlyer` de `RenaserUHGO/src/lib/flyer/plantilla.ts` a `UI/plantilla.ts` **sin cambiar la lógica**. Los colores pasan a un parámetro `Paleta`, definido en `UI/paleta.ts` con los de RENASER (fondo `#0a0a0a`, tinta `#f3f7f1`, tinta secundaria `#b1bcb5`, acento `#b5f78c`), y las familias pasan a `'Instrument Serif'` y `'Geist Variable'`, las cargadas en T001, con sus respaldos. La cabecera cita el origen: `RenaserUHGO/src/lib/flyer/plantilla.ts`, sin cambios desde el commit `892abe3`. Prueba en `UI/plantilla.spec.ts`: medidas de 1080 × 1350, 1080 × 1080 y 1080 × 1920; en historia, ningún texto en los 250 px de arriba ni en los de abajo; y el SVG sin teléfonos, sin `http` y sin QR.

  **Hecho el 07/10** (sin entrevista: la tarea ya fijaba la paleta, las fuentes y las pruebas). Entró en el commit `6c79f9c`, junto con los arreglos del segundo análisis:
  - `UI/plantilla.ts` es la copia de `RenaserUHGO/src/lib/flyer/plantilla.ts`, sin cambios desde `892abe3`, que sigue siendo el último commit que lo toca. Solo cambian dos cosas:
    - las cuatro constantes de color pasan al parámetro `paleta` de `armarFlyer`, el último, con `PALETA_RENASER` por defecto, y `riel` lo recibe;
    - las familias pasan a `'Instrument Serif'` y `'Geist Variable'` con sus respaldos.
  - Formateado con el Prettier de la consola.
  - `UI/paleta.ts` define `Paleta` y `PALETA_RENASER`: fondo `#0a0a0a`, tinta `#f3f7f1`, tinta secundaria `#b1bcb5` y acento `#b5f78c`.
  - **Comprobado que la lógica es la misma:** se compilaron la plantilla de UHGO y la copia con `typescript.transpileModule` y se ejecutaron con la paleta de UHGO. Las 36 combinaciones (3 formatos, 3 encuadres, con y sin foto, 2 contenidos) dan un SVG idéntico, salvo el nombre de las fuentes.
  - Los tipos se quedan como en UHGO (`ContenidoFlyer` con `titular_acento`, `nota_margen` y `datos`): el paso de la `VersionVista` del servidor a ese tipo es de T017.
  - Prueba en `UI/plantilla.spec.ts`, con 11 casos:
    - las medidas de los tres formatos y `DIMENSIONES`;
    - en historia, ningún `<text>` ni el botón dentro de los 250 px de arriba ni de abajo, con todo lleno, con foto y sin acento ni pregunta;
    - la paleta y las fuentes, y otra paleta;
    - ningún enlace, teléfono ni QR en el texto visible;
    - el escape de «<» y «&»;
    - la foto con el encuadre `xMaxYMid slice`;
    - la firma de la marca.
  - La consola pasa 608 pruebas.
- [X] T016 [P] Crear `UI/flyer.service.ts`, el cliente tipado de las 13 rutas de `contracts/flyers-api.yaml` (sobre las funciones generadas en `crm-ui/src/app/core/api`, que regeneró T003), con un `idPeticion` (UUID) nuevo en cada petición de escritura. Prueba en `UI/flyer.service.spec.ts`.

  **Hecho el 07/10** (sin entrevista: no había ninguna decisión del dueño):
  - `FlyerService` cubre las 13 rutas, que son 16 operaciones.
  - Las rutas JSON van por `Api.invoke`, con las funciones generadas de `core/api`, como `attendee-list`.
  - La foto y el fondo van por `HttpClient`, con `responseType: 'blob'` y `Accept: image/*`: el cliente generado obliga a elegir una variante por tipo (PNG, JPEG o WebP), y la imagen puede ser cualquiera de los tres. Del ETag se encarga el navegador.
  - `idPeticion`:
    - en las cuatro escrituras idempotentes (generar, escribir a mano, pedir un fondo y registrar una descarga), con `nuevaPeticion()` (`crypto.randomUUID()`) por defecto;
    - la pantalla puede pasar el suyo, uno por clic, y reutilizarlo si reintenta, para que el servidor no repita el trabajo ni el costo (FR-033).
  - Los errores llegan como `HttpErrorResponse`, para que cada pantalla diga lo suyo ante un 409, un 422 o un 503.
  - Prueba en `UI/flyer.service.spec.ts`, con 10 casos y `HttpTestingController`: método, URL y cuerpo de cada ruta, el `idPeticion` nuevo en cada clic y el mismo al reintentar, el multipart de la foto, las imágenes como `Blob` y el error tal cual. La consola pasa 618 pruebas.
- [X] T017 Añadir la ruta `campanas/:id/flyer` en `crm-ui/src/app/app.routes.ts`, igual que `variantes/:id`; crear `UI/panel-flyer.ts`, que carga `FlyerVista` y compone la versión en uso en vertical con `armarFlyer` y las filas `datos` del servidor, o muestra «Todavía no hay versiones»; y añadir el enlace «Flyer» en cada campaña de `crm-ui/src/app/features/campanas/campanas-evento.ts`. Depende de T015 y T016.

  **Hecho el 07/10** (entrevista: **la sede sale solo en su fila de datos**, no también bajo la marca; FR-029 ajustado):
  - La ruta `campanas/:id/flyer`, con `conSesion` y carga diferida, igual que `variantes/:id`.
  - `UI/panel-flyer.ts`:
    - carga a la vez `FlyerVista` y la campaña, para el nombre y el enlace de vuelta a las campañas del evento;
    - compone la versión en uso en vertical con `armarFlyer`;
    - si no hay versión en uso, dice «Todavía no hay versiones» o «Ninguna versión está en uso»;
    - avisa si la campaña está archivada y explica un 404.
  - El SVG se pinta en línea con `bypassSecurityTrustHtml` y no como `<img>`: dentro de una imagen, el SVG no alcanza las fuentes de la página. Es seguro porque la plantilla escapa todo el texto que mete.
  - Usa `campanas.css` y los estilos de cabecera de `variante-detalle`.
  - `UI/para-plantilla.ts` pasa la `VersionFlyer` y las filas del servidor a los tipos de la plantilla, que no se toca (`titularAcento` → `titular_acento`, `notaMargen` → `nota_margen`). La marca lleva el nombre, la firma y el ponente, con `lugar` nulo.
  - El enlace «Flyer» va en las acciones de cada campaña en `campanas-evento.ts`. En `campanas.css`, `.enlace` vale ahora también para `<a>`, para que se vea como «Editar» y «Archivar».
  - Pruebas:
    - `UI/panel-flyer.spec.ts`, con 7 casos:
      - la versión en uso compuesta (1080 × 1350, el titular, la fila de fecha, el ponente y la sede una sola vez);
      - sin versiones, y con versiones pero ninguna en uso;
      - archivada y 404;
      - el adaptador y la marca sin sede.
    - Un caso más en `campanas-evento.spec.ts`, el del enlace.
    - La consola pasa 626 pruebas.
  - Probado en el navegador con el entorno local: «Prueba flyer (local)» enseña su v3 en uso con Instrument Serif, el acento verde y la fila de datos, sin errores en la consola, y el enlace «Flyer» lleva a la pantalla.

**Checkpoint**: el servidor lee el flyer de una campaña (`GET …/flyer`, T014). Ya se puede seguir
con el backend de las historias. La pantalla que lo abre (T015–T017) llega en el paso 8.

---

## Phase 3: User Story 1 - Generar el flyer con los datos reales de la campaña (Priority: P1) 🎯 MVP

**Goal**: elegir un ángulo, generar el contenido con IA y verlo maquetado con las fechas, horas y
sede de la campaña, con los hallazgos bloqueando y el costo registrado.

**Independent Test**: en «Sistema de Alto Rendimiento · Sáb 26», generar con «El espejo» y
comprobar que los datos dicen «sábado 26 de setiembre», «5:00 p. m.» y la sede. Ver la sección 1
de [quickstart.md](quickstart.md).

### Agente (en paralelo con el backend)

- [X] T018 [P] [US1] Añadir a `AG/schemas.py` `RedactarFlyerRequest` y `RedactarFlyerResult` según `contracts/agent-redactar-flyer.yaml`, con el `max_length` de FR-002 en cada campo del contenido.
- [X] T019 [P] [US1] Crear `AG/agents/redactar_flyer/prompts.py` con la voz de FR-036 («una pieza, una idea»; sin urgencia falsa, promesas mágicas, frases grandilocuentes, signos de exclamación ni clichés; sin mencionar nunca la IA; sin inventar nunca fechas, precios, lugares, nombres, promociones, cifras, teléfonos, testimonios, beneficios ni certificaciones). Incluye los tres ángulos con las guías de la constante `ANGULOS` de `RenaserUHGO/src/lib/flyer/servidor.ts`, la dirección de foto de FR-037, castellano de Perú con tuteo y sin anglicismos que tengan palabra en español, y los bloques de titulares anteriores y de versiones «no sirve».
- [X] T020 [P] [US1] Crear `AG/agents/redactar_flyer/guards.py`: longitudes de FR-002; ningún «!»; ninguna mención a la inteligencia artificial; ningún teléfono, URL, correo, @usuario ni QR (FR-029, entrevista de T025); ninguna fecha, hora ni sede. Con «El caso» y sin caso en `evento.info`, marca `sinCaso` y no deja pasar ningún testimonio. Prueba en `agent-service/tests/test_redactar_flyer_guards.py`.

  **T018–T020 hechas el 06/10, en un solo commit** (entrevista: lo que no pasa las barreras **vuelve al modelo como pedido de corrección**, con **dos reintentos en total**, compartidos con el acortado del titular; si al final solo sobra titular, sale con `titularSobra`, y si queda otra falta, «no disponible»). Las tres son las piezas de entrada del grafo y no se prueban por separado. Necesitan la **revisión de Kuchao** en el PR, porque `agent-service` es del frente de chatbots.
  - T018, en `AG/schemas.py`:
    - `RedactarFlyerRequest` (`titularMaxPalabras` ≥ 2) y `RedactarFlyerResult` con `ContenidoFlyer` y los `max_length` de FR-002.
    - `UsoFlyer` y `no_disponible(motivo, uso)`: el uso va también sin texto, porque esas llamadas se pagaron (FR-031).
  - T019:
    - `AG/agents/redactar_flyer/prompts.py`: la voz de UHGO adaptada a RENASER y al castellano de Perú, los tres ángulos de `ANGULOS` y la prohibición de fechas, horas, sedes y contactos.
    - La información del evento, los días, los titulares anteriores y las «no sirve» van como datos entre etiquetas.
    - `render_correccion` arma el pedido de corrección.
    - `modelo.py` es el esquema de salida, con las descripciones del de UHGO: `foto_ideal` (FR-037) y `sin_caso`.
  - T020, en `AG/agents/redactar_flyer/guards.py`:
    - los límites de FR-002, los mismos que `ContenidoFlyer` en Spring;
    - ningún «¡» ni «!»;
    - «IA» o «AI» solo en mayúsculas y como palabra («familia» no cuenta), además de «inteligencia artificial» y ChatGPT;
    - ningún teléfono, enlace o dominio, correo, @usuario ni QR;
    - fechas y horas («sábado 10», «10 de octubre», «17:00», «5 pm»; «un martes cualquiera» sí vale, como en la guía de «Lo que recupera»);
    - las sedes de los días, sin importar tildes ni mayúsculas;
    - cifras que no estén en la información del evento, con `sin_datos_inventados` del asistente del equipo;
    - en «El caso», sin información o con `sin_caso`, ningún testimonio entre comillas ni «nos cuenta».
  - Los dos contratos del agente actualizados: barreras, reintentos compartidos y el uso también sin texto. Esto cierra también el hallazgo I5 en el contrato.
  - Prueba en `agent-service/tests/test_redactar_flyer_guards.py`, con 38 casos. Las 207 pruebas del agente pasan.
- [X] T021 [US1] Crear `AG/agents/redactar_flyer/__init__.py`, `redactor.py` y `graph.py`, siguiendo `AG/agents/redactar_mensaje/`: `with_structured_output(..., include_raw=True)`; acortado del titular contra `titularMaxPalabras` con **hasta dos intentos**, devolviendo `titularSobra` con las palabras de más; `uso` con el modelo sin el proveedor (`deepseek-flash`, la clave de su tarifa en el CRM) y los tokens del mensaje crudo: los de `usage_metadata`, y la entrada en caché de `prompt_cache_hit_tokens`, todos null si no vienen; y un redactor «no disponible» que devuelve el motivo. Depende de T018–T020.
- [X] T022 [US1] Registrar `POST /agent/redactar-flyer` en `AG/api/routes.py` y `armar_redactar_flyer` en `AG/api/app.py` (`app.state.redactar_flyer`), con `run_name` y `tags` para LangSmith. Nunca responde 500: con el tiempo agotado (45 s) o un fallo, responde 200 con `disponible=false`. Depende de T021.
- [X] T023 [US1] Probar la ruta y el grafo en `agent-service/tests/test_redactar_flyer.py` con un modelo falso: respuesta válida, acortado (dos intentos y `titularSobra`), salida que viola los guards, tiempo agotado con `disponible=false`, y `uso` presente (con y sin `tokensEntradaCache`) o null. Depende de T022.

  **T021–T023 hechas el 06/10, en un solo commit** (las decisiones eran las de T020). Necesitan la **revisión de Kuchao** en el PR.
  - T021:
    - `redactor.py`: `with_structured_output(FlyerModelo, include_raw=True)`. `tokens_de` lee `usage_metadata` del mensaje crudo, y la caché de `input_token_details.cache_read` o, si no está, de `prompt_cache_hit_tokens` de DeepSeek.
    - Los tokens de varias llamadas se suman. Si una no los informó, ese número queda null, porque una suma parcial se quedaría corta.
    - `RedactorFlyerApagado` lanza `RedactorApagado`: no hubo llamada ni uso.
  - T021, en `graph.py`, con hasta 1 + 2 llamadas:
    - Cada propuesta pasa las barreras. Lo que falla, y el titular que pasa del techo, vuelven como pedido de corrección con la propuesta anterior en la conversación.
    - Se queda la mejor propuesta sin fallas, la de menos palabras de más. Si la hay, sale con `titularSobra` si aún sobra; si no, «no disponible» con `barreras:<códigos>` y el uso sumado.
    - Una salida sin estructura cuenta como intento y sus tokens se suman. Un fallo del modelo da `modelo_no_disponible`, con el uso desconocido, porque pudo cobrarse; apagado da `modelo_apagado`, sin uso.
  - T022:
    - `POST /agent/redactar-flyer` en `routes.py`, con un presupuesto de 45 s (`AGENT_FLYER_BUDGET_S`; Spring espera 50) y nunca un 500: `tiempo_agotado` o `error` con `disponible=false`.
    - `run_name` y `tags` para LangSmith, solo con el ángulo y sin datos del evento.
    - `armar_redactor_flyer` y `armar_redactar_flyer` en `registry.py`: temperatura 0,7, y el modelo sin el proveedor (`deepseek-flash`) como clave de su tarifa.
    - `app.state.redactar_flyer` y la entrada en `langgraph.json` para Studio.
  - En el CRM, `RedactorFlyerHttp` ya no descarta el uso cuando el agente responde «no disponible»: los intentos pagados se registran con su costo (FR-031). Tiene un caso más en `RedactorFlyerTest`.
  - Pruebas:
    - `agent-service/tests/test_redactar_flyer.py`, con 13 casos: contrato (petición, respuesta, contenido y uso contra el YAML), válida, acortado, la mejor con `titularSobra`, falta corregida, falta que sigue, sin estructura, uso desconocido, «El caso» sin información, sin evento, tiempo agotado, caído o apagado, 422, y lectura de tokens.
    - Las 220 pruebas del agente pasan.
  - No se probó contra DeepSeek de verdad: las pruebas usan un modelo falso. Una prueba real cuesta muy poco, pero gasta la clave del equipo, y la decide el dueño.

### Backend

- [X] T024 [P] [US1] Crear en `J/campanas/flyer/infraestructura/` el puerto `RedactorFlyer.java`; `RedactorFlyerHttp.java`, que hace `POST {apiBase}/agent/redactar-flyer` con 45 s y trata cualquier fallo como «no disponible», igual que `J/campanas/infraestructura/RevisorIaHttp.java`; `RedactorFlyerFalso.java` para el perfil `dev`, con un contenido fijo válido y `uso` null; y `FlyersConfig.java`.

  **Hecho el 06/10** (entrevista: en local, el falso devuelve **un texto fijo y válido por ángulo, con el uso en `null`**, así que el costo sale «desconocido»; «la IA no responde» se prueba **con el agente real apagado**, `RENASER_AGENTE_MODO=http`, sin casos especiales en el código):
  - **Dos cambios de ubicación respecto al texto de la tarea:**
    - el puerto `RedactorFlyer` vive en `J/campanas/flyer/aplicacion/`, como `RevisorIa` en `campanas/revision`, para que `GeneracionFlyer` no dependa de la infraestructura;
    - el falso se elige con `renaser.agente.modo=fake` (el de siempre en local), no con el perfil `dev`, igual que `RevisorIaFalso`.
  - El texto llega como `Borrador`, sin comprobar. Quien lo recibe lo pasa por `comprobado()`, que crea un `ContenidoFlyer`: el agente tiene guardas, pero el servidor no se fía.
  - `RedactorFlyerHttp` sigue el contrato `RedactarFlyerRequest`. Cualquier fallo (500, respuesta vacía o rota, tiempo agotado) es `noDisponible` y nunca una excepción. Si el agente dice «no disponible», se conserva su motivo.
  - **Añadido con C1 del análisis (06/10):** `Resultado.llegoAlAgente` dice si la petición llegó al agente, para registrar su uso aunque falle. Sin conexión (`ConnectException`, host desconocido o sin ruta) devuelve `Resultado.sinLlamada`, porque no hubo llamada ni gasto.
  - El CRM espera `renaser.campanas.flyers.redaccion-timeout-ms`, 50 s por defecto: algo más que los 45 s del agente, para recibir su motivo en vez de cortar antes.
  - El falso no lee la información del evento, así que «El caso» sale siempre con `sinCaso` y no afirma ningún caso.
  - Prueba en `T/campanas/flyer/infraestructura/RedactorFlyerTest.java`, con 5 casos y `MockRestServiceServer`, como los otros clientes del agente. El quinto, sin conexión, llegó con C1.
- [X] T025 [P] [US1] Crear `J/campanas/flyer/aplicacion/RevisionFlyer.java`, que revisa todo el contenido: las fechas con `DetectorFechas.diasMencionados(texto, evento)` contra los días anunciados (`FECHA_FUERA_DEL_EVENTO`, `DIA_SEMANA_INCORRECTO`, `MES_INCORRECTO`, `ANIO_INCORRECTO`); las horas contra el inicio y el fin (`HORA_DISTINTA`); las sedes de `dia_evento` que aparecen y no son de la campaña (`SEDE_DISTINTA`); y los teléfonos, URLs o «QR» (`CONTACTO_EN_IMAGEN`). Todos son `BLOQUEANTE` y `DETERMINISTA`, con `campo`, `fragmento` y `esperado`. Prueba en `T/campanas/flyer/RevisionFlyerTest.java`. Depende de T007 y T013.

  **Hecho el 06/10** (entrevista: **se marca solo lo que no cuadra**, y una fecha u hora correcta repetida en el texto no bloquea; **las sedes se comparan con todas las registradas en el CRM**, de este y de otros eventos; **los correos y los @usuarios también cuentan como contacto**, lo que amplía FR-029 en `spec.md`):
  - **Fechas**: `DetectorFechas.detectar`, el de las landings, campo por campo y solo contra los días anunciados. Todo sale bloqueante, también lo que en las landings es un aviso.
  - **Horas**: «5:00 p. m.», «7 pm» o «18:30» que no son el inicio ni el fin de un día anunciado. Sin «a. m.» ni «p. m.», «5:00» vale si cuadra de mañana o de tarde. Una duración («2 horas») no es una hora.
  - **Sedes**: las de `dia_evento` y `evento`. Se ignoran las de menos de 5 letras («Sede») y las contenidas en una anunciada («Auditorio» en «Auditorio Central»).
  - **Contactos**: teléfonos de 7 dígitos o más, enlaces y dominios, correos, @usuarios y «QR». «Escríbenos por WhatsApp», sin el número, sí puede ir.
  - Devuelve `Encontrado(tipo, campo, fragmento, esperado)`. El campo usa los mismos nombres que `ContenidoFlyer.Falla`, y `GeneracionFlyer` (T027) lo guardará como `HallazgoFlyer` bloqueante y determinista.
  - Prueba en `T/campanas/flyer/aplicacion/RevisionFlyerTest.java`, con 7 casos. La consulta de sedes se prueba de punta a punta en `FlyerAdminIT` con T028.
- [X] T026 [P] [US1] Crear `J/campanas/flyer/aplicacion/CostoIa.java`, que registra `uso_ia` y calcula el costo con la tarifa del modelo (`CampanasProperties.Flyers.tarifa`) y el precio vigente a la hora del uso (`Tarifa.vigente`, de T002). La entrada en caché se cobra a su precio y el resto como entrada; sin `tokensEntradaCache`, toda la entrada se cobra sin caché y el costo queda como techo. Sin tarifa o sin tokens, el costo es null, **nunca 0**. Prueba en `T/campanas/flyer/CostoIaTest.java`, con un uso en hora pico, uno en valle, uno con caché y uno de un modelo sin tarifa. Depende de T002 y T011.

  **Hecho el 06/10** (entrevista: **si falta la entrada o la salida, el costo es desconocido**, porque un costo parcial parecería el real y quedaría por debajo):
  - `CostoIa.registrarTexto` siempre deja una fila (FR-031). Si el redactor no informó el modelo, se guarda como `desconocido`.
  - Los tokens negativos cuentan como no informados. Una caché mayor que toda la entrada se ignora con un aviso en el log, en vez de romper la generación.
  - `calcular()` usa `Tarifa.vigente` (pico o valle a esa hora) y redondea a 6 decimales, como la columna. La caché se cobra a su precio, o al de entrada si la tarifa no tiene uno.
  - Prueba en `T/campanas/flyer/aplicacion/CostoIaTest.java`, con 6 casos y la tarifa oficial de `deepseek-flash`: pico, valle, sábado, sin caché informada, sin precio de caché, desconocido y cero tokens. El guardado se prueba de punta a punta en `FlyerAdminIT` con T028.
- [X] T027 [US1] Crear `J/campanas/flyer/aplicacion/GeneracionFlyer.java`:
  - comprueba FR-004 **antes** de llamar al agente: si faltan datos, 422 y ninguna llamada;
  - es idempotente por `(campana_id, id_peticion)`: repetida, devuelve la misma versión sin otra llamada ni otro costo;
  - arma la petición con el evento, `evento_info`, los días como contexto, la marca, el ponente y el `titularMaxPalabras` del formato cuadrado;
  - valida con `ContenidoFlyer`, guarda la versión (origen `IA`, número siguiente), pasa `RevisionFlyer`, registra `CostoIa` y audita `FLYER_GENERADO`;
  - responde 409 si la campaña está archivada, y 503 con el motivo si el agente no está disponible.

  Depende de T024–T026.

  **Hecho el 06/10** (entrevista: **techo de 8 palabras para el titular entero**, como la maqueta con foto de UHGO; **un texto de la IA que no cumple los límites es «no disponible» y su costo queda registrado**; **la primera versión entra en uso sola si no tiene hallazgos**):
  - En `J/campanas/flyer/aplicacion/GeneracionFlyer.java`. El orden es este:
    1. la idempotencia;
    2. el 409 si la campaña está archivada;
    3. FR-004 (422 con `FaltanDatosException` y ninguna llamada);
    4. el redactor, fuera de toda transacción porque puede tardar 45 s;
    5. `ContenidoFlyer`;
    6. una sola transacción para la versión, los hallazgos de `RevisionFlyer`, el costo, la versión en uso y la auditoría.
  - Si la petición llegó al agente y no hubo texto (no disponible, tiempo agotado, error a medias), el uso se registra igual, con su costo si lo informó y desconocido si no (hallazgo C1 del análisis del 06/10, FR-031). Solo no se registra si ni siquiera se pudo conectar. Para el 503, `RedactorNoDisponibleException` lleva el motivo.
  - Si dos peticiones con el mismo `idPeticion` llegan a la vez, la segunda devuelve la de la primera. Si dos generaciones distintas se cruzan en el número de versión, 409 «vuelve a intentarlo».
  - La petición al redactor lleva el nombre del evento, las entradas de `evento_info`, los días anunciados con su sede, la marca, el ponente y `TITULAR_MAX_PALABRAS = 8`. Los anteriores y las «no sirve» llegan en T038.
  - Se audita `FLYER_GENERADO` con el actor `consola`, como el resto de campañas.
  - Prueba en `T/campanas/flyer/GeneracionFlyerIT.java`, con 9 casos y el redactor simulado (`@MockitoBean`): genera, idempotente, con hallazgos, la segunda no entra en uso, faltan datos, archivada, no disponible (un uso con costo desconocido), sin conexión (ningún uso) y texto fuera de límites.
- [X] T028 [US1] Añadir a `J/campanas/web/FlyerAdminController.java` `POST .../flyer/versiones`, `GET .../flyer/versiones/{versionId}` y `POST .../flyer/hallazgos/{hallazgoId}/descarte` (motivo obligatorio; audita `FLYER_HALLAZGO_DESCARTADO` con el actor y el motivo). Casos en `T/campanas/flyer/FlyerAdminIT.java`: 201, 200 por repetición, 409 con la campaña archivada, 422 si faltan datos, 503 con el agente caído, y descarte con 422 sin motivo y 200 con motivo. Depende de T027.

  **Hecho el 06/10** (entrevista: el descarte **se firma con el nombre de Ajustes** (`actor`, opcional) **o «consola»**; **si la primera versión deja de estar bloqueada al descartar, entra en uso sola** mientras no haya otra elegida):
  - Las rutas están en `FlyerAdminController`. Las respuestas:
    - generar: 201 si es nueva, 200 si la petición se repite;
    - ver una versión: 404 si es de otra campaña;
    - descartar: 409 si la campaña está archivada o el hallazgo ya estaba descartado.
  - El descarte, en `DescarteHallazgoFlyer`, da 422 si el motivo no mide de 5 a 500 y audita `FLYER_HALLAZGO_DESCARTADO` con quien firma y el motivo.
  - `ManejadorCampanas` convierte `FaltanDatosException` en 422 con `faltan` y `RedactorNoDisponibleException` en 503 con `motivo`, como el contrato.
  - En los dos contratos, el descarte pasa a un motivo de 5 a 500 caracteres (antes de 3, por lo acordado en T010) y gana `actor`.
  - Pruebas: 5 casos más en `T/campanas/flyer/FlyerAdminIT.java`, que ahora usa el redactor falso real detrás de un `@MockitoBean`:
    - generar 201/200, con la versión en uso;
    - 409, 422 y 503;
    - versión ajena;
    - descartar con 422, 200 firmado, entrada en uso y 409;
    - sin nombre y archivada.
  - Probado en local: generar en «Prueba flyer (local)» da 201, repetirlo da 200, y la v1 queda en uso.

### Consola

- [X] T029 [US1] Completar `UI/panel-flyer.ts`:
  - elegir ángulo y «Generar», con un `idPeticion` por clic y el botón deshabilitado mientras espera;
  - vista previa vertical;
  - avisos de 422 («Falta: sede»), de `sinCaso` y de `titularSobra`; el 503 con un aviso visible y el botón «Escribir a mano» (T041), sea cual sea su `motivo` (`tiempo_agotado`, `modelo_apagado`, `barreras:…`); y el 409 «Otra versión se generó a la vez; vuelve a intentarlo» (análisis del 07/10);
  - hallazgos con `crm-ui/src/app/features/campanas/hallazgos.ts` y su descarte con motivo;
  - el resumen de costo, con `conocido` y `usosSinCosto`, que nunca muestra «0» si el costo es desconocido.

  Prueba en `UI/panel-flyer.spec.ts`. Depende de T017 y T028.

  **Hecho el 07/10** (entrevista: **tras generar se enseña la versión nueva**, con su estado y un botón «Poner en uso» si no tiene hallazgos ni es «no sirve»):
  - Generar:
    - el ángulo se elige entre las tres tarjetas, con la guía de cada una;
    - «Generar» lleva un `idPeticion` por clic y se desactiva mientras espera («Generando… puede tardar un minuto»);
    - si a la campaña le falta un dato (`faltan`), se dice antes de llamar a nadie y el botón no se activa.
  - Avisos, en `UI/textos-flyer.ts`:
    - el 422, con lo que falta, y el 409, con el detalle del servidor;
    - el 503, con el motivo en palabras (`tiempo_agotado`, `modelo_apagado`, `barreras:…`) y la salida de escribirlo a mano. El botón «Escribir a mano» lo conecta T041;
    - `sinCaso` y `titularSobra`.
  - Hallazgos: en `UI/hallazgos-flyer.ts` y **no con `hallazgos.ts`**, que es el de las landings y lleva dentro «Relanzar revisión» y «Arreglar» de una variante. Comparte sus etiquetas (`tipoLegible`).
    - Cada hallazgo dice el campo en palabras («el pie», «el punto 2») y el fragmento.
    - Se descarta con un motivo de 5 a 500 caracteres, con su contador, firmado con el `staffUsuario` de Ajustes o, si no hay, «consola».
    - Tras descartar se recarga la vista, porque la v1 puede entrar en uso sola.
  - «Poner en uso»: ante un 409 recarga la versión, que puede traer hallazgos nuevos de la revisión con los días de hoy.
  - El costo de la campaña, con `costoLegible`:
    - «Costo de IA: US$ 0.0085, más 1 uso con costo desconocido»;
    - «menos de US$ 0.0001»;
    - «Costo de IA desconocido (2 usos…)»;
    - «Todavía no hay usos de IA».

    Nunca «0» si no se sabe.
  - Campaña archivada: no se enseña «Generar».
  - Pruebas:
    - `UI/panel-flyer.spec.ts`, con 11 casos: la versión en uso, el costo, generar y poner en uso, el 503, lo que falta, el hallazgo y su descarte firmado, archivada, sin versiones, 404, y el adaptador.
    - `UI/textos-flyer.spec.ts`, con 6 casos.
    - La consola pasa 636 pruebas.
  - Probado en el navegador con el entorno local y el redactor falso: generar con «Lo que recupera» dio la v4 «No está en uso», y «Poner en uso» la dejó en uso. La v3, escrita a mano, enseña «Al titular le sobran 2 palabras», y el costo sale como desconocido. Ningún error en la consola.

**Checkpoint**: la historia 1 funciona sola. Se genera un flyer con los datos reales y se ve en la
consola.

---

## Phase 4: User Story 2 - Poner la foto de la marca y descargar los tres formatos (Priority: P1)

**Goal**: subir la foto real, encuadrarla y descargar el PNG en los tres formatos, idéntico a la
vista previa.

**Independent Test**: subir un JPEG de 3 MB, encuadrarlo a la izquierda y descargar los tres
formatos con las medidas exactas. Ver la sección 2 de [quickstart.md](quickstart.md).

### Backend

- [X] T030 [P] [US2] Crear `J/campanas/flyer/aplicacion/FotoFlyer.java`:
  - decide el tipo por los primeros bytes: PNG `89 50 4E 47`, JPEG `FF D8 FF` y WebP `RIFF....WEBP`;
  - acepta «Como mucho 7 340 032 (7 MB)»;
  - guarda en `AlmacenLandings` con la clave `campanas/<campanaId>/flyer/foto-<sha>.<ext>` (entrevista de T030) y actualiza los campos `foto_*`;
  - cambia el foco entre «`IZQUIERDA`, `CENTRO` o `DERECHA`»;
  - audita `FLYER_FOTO` y `FLYER_FOTO_ENCUADRE`.

  Prueba en `T/campanas/flyer/FotoFlyerTest.java` con un PDF renombrado, una imagen de 7 MB más 1 byte y los tres tipos válidos.

  **Hecho el 06/10** (entrevista: la foto va **bajo `campanas/<campaña>/flyer/`**, donde el rol de la EC2 ya puede escribir, sin tocar AWS; **reemplazarla no borra la anterior**; si es pequeña **lo avisa la consola**, en T035, y el servidor no mira sus medidas):
  - `subir`, `enfocar` y `leer` están en `FotoFlyer`. Primero se guarda en el almacén y después en la base: si el almacén falla, la base no cambia (502) y la foto anterior sigue.
  - La clave lleva los 16 primeros caracteres del sha256 del contenido, no un UUID: subir la misma foto otra vez no cambia nada ni deja otra auditoría (FR-033). Con el mismo encuadre pasa igual.
  - Una foto nueva vuelve al encuadre centrado, porque el anterior era para otra foto. Encuadrar sin foto da 409.
  - Los rechazos reutilizan `ArchivoRechazadoException`, que `ManejadorCampanas` ya convierte en 413 o 415, y dicen por qué en palabras de quien sube la foto: el peso redondeado hacia arriba («7.1 MB», con el punto decimal de es-PE), «Es un PDF…» o «Es una foto HEIC, el formato de las fotos del iPhone…». En los demás casos dice que se mira lo que hay dentro del archivo, no su nombre.
  - `AlmacenLandings` tiene ahora `guardar(clave, bytes, tipo)`, para que S3 guarde la foto con su `Content-Type`. El de dos argumentos sigue guardando HTML.
  - No se quitan los metadatos EXIF (la ubicación de un celular, por ejemplo): el original nunca sale del CRM, y el PNG que se descarga lo redibuja el navegador sin metadatos.
  - Pruebas: `T/campanas/flyer/aplicacion/FotoFlyerTest.java`, con 6 casos de firma, motivo, clave y peso, y `T/campanas/flyer/FotoFlyerIT.java`, con 11 sobre el almacén en disco: subir, la misma foto, reemplazar, 7 MB y 1 byte, justo 7 MB, PDF, vacío, encuadre, sin foto, archivada y 404.
- [X] T031 [US2] Añadir a `J/campanas/web/FlyerAdminController.java` `PUT` y `GET .../flyer/foto` (el GET con `Cache-Control: private` y sin URL pública) y `PUT .../flyer/foto/foco`. Casos en `T/campanas/flyer/FlyerAdminIT.java`: 413, 415, la foto anterior intacta tras un rechazo, y 404 en el GET sin foto. Depende de T030.

  **Hecho el 06/10** (sin entrevista: no había ninguna decisión del dueño):
  - `PUT …/foto` (multipart, campo `archivo`) y `PUT …/foto/foco` devuelven la `FlyerVista` entera, como pide el contrato.
  - El GET va con `Cache-Control: private, no-cache` y un ETag que sale de la clave, y por tanto del contenido, en vez del `max-age=300` del contrato: el navegador pregunta cada vez y recibe un 304 sin bytes si la foto es la misma, o la nueva en cuanto se reemplaza. También lleva `X-Content-Type-Options: nosniff`.
  - Un archivo de más de 8 MB lo corta Spring (`spring.servlet.multipart`) antes de llegar al controlador. Sin manejador caía en la página de error por defecto, así que `ManejadorDeErrores` lo convierte en un 413 limpio. Tiene que ir ahí y no en `ManejadorCampanas`: el error llega antes de saber a qué controlador iba, y un manejador limitado a un paquete no lo ve.
  - Contratos actualizados (`contracts/openapi-crm.yaml` y `flyers-api.yaml`): el ETag y el 304 del GET, y el 400, 404, 409 y 422 del encuadre.
  - Pruebas: 5 casos nuevos en `FlyerAdminIT`, que suma 14. Son subir y servir con ETag y 304 (también tras reemplazarla), 413 y 415 con la foto anterior intacta, sin foto (404 y 409), el encuadre (400 y 422) y la campaña archivada.
  - Probado en local con `curl` contra Tomcat, porque MockMvc no aplica el límite de 8 MB ni parsea el multipart de un `PUT`: una PNG, el 304, un PDF renombrado (415), 7 MB y 1 byte (413), 9 MB (413 de Spring) y el encuadre.
- [X] T032 [US2] Crear `J/campanas/flyer/aplicacion/AjustesFlyer.java` y añadir a `J/campanas/web/FlyerAdminController.java` `PUT .../flyer/dias` (los ids tienen que ser días de la campaña; null vuelve a todos; audita `FLYER_DIAS`) y `PUT .../flyer/ponente` («Hasta 60 caracteres»). Casos en `T/campanas/flyer/FlyerAdminIT.java`, con 422 para un día ajeno. Depende de T031.

  **Hecho el 06/10** (entrevista: al cambiar los días **se vuelven a revisar todas las versiones**; con «todos los días» **se quitan los que ya terminaron**):
  - Días:
    - Solo días de la campaña. Una lista vacía o un día ajeno dan 422, y `null` vuelve a todos.
    - Los repetidos se quitan, y repetir los mismos días no cambia nada ni deja otra auditoría (FR-033).
  - La revisión de nuevo pasa `RevisionFlyer` a cada versión con los días nuevos:
    - Lo nuevo se guarda como hallazgo abierto.
    - Los hallazgos deterministas que dejan de aplicar se cierran solos, firmados por `sistema` con el motivo «Ya no aplica: cambiaron los días anunciados».
    - Los que descartó una persona se respetan; los que cerró el sistema pueden volver a abrirse.
    - Si la v1 queda libre y no hay ninguna en uso, entra en uso sola (FR-013). La versión en uso que queda con hallazgos sigue en uso, pero bloqueada.
    - `FLYER_DIAS` resume en el detalle cuántos hallazgos se abrieron y cuántos se cerraron.
  - En `DatosDelFlyer`, «todos» son los días que aún no terminaron, y si terminaron todos, todos con `campanaPasada`. Los elegidos a mano se respetan tal cual.
  - Ponente:
    - Hasta 60 caracteres; en blanco se quita.
    - Se rechaza (422) si lleva teléfono, enlace, correo, @usuario o QR: se pinta en la imagen y sería una forma de saltarse FR-029. Para eso `RevisionFlyer.contactos` pasa a ser visible en el paquete.
    - Se audita con una acción nueva, `FLYER_PONENTE`.
  - Límite conocido: la revisión de nuevo se hace al cambiar los días en el flyer, no cuando pasa un día ni cuando se editan los días de la campaña fuera del flyer. La propuesta para T033 es revisar la versión al descargarla, para cubrir esos casos.
  - Spec (FR-010, FR-027, FR-029), data-model y los dos contratos actualizados.
  - Pruebas:
    - `T/campanas/flyer/AjustesFlyerIT.java`, con 7 casos: limitar, inválidos, revisar de nuevo (aparece, se cierra solo y vuelve), lo descartado por una persona, ponente, ponente inválido y archivada.
    - 2 casos de rutas en `FlyerAdminIT`, que suma 16.
    - `diasPasados` en `DatosDelFlyerTest`.
- [X] T033 [US2] Crear `J/campanas/flyer/aplicacion/DescargasFlyer.java` y añadir `POST .../flyer/descargas` a `J/campanas/web/FlyerAdminController.java`: 409 si la versión tiene hallazgos abiertos **o si los días anunciados no caben** (`diasNoCaben`, entrevista de T013); guarda `ultima_descarga_huella` y `ultima_descarga_en`; audita `FLYER_DESCARGADO`. En `ConsultaFlyer`, `datosCambiados` compara la huella vigente con la de la última descarga. Casos en `T/campanas/flyer/FlyerAdminIT.java`. Depende de T032.

  **Hecho el 06/10** (entrevista: **revisar la versión al descargarla** con los días de ese momento, lo que cubre el límite anotado en T032):
  - La consola llama a `POST …/flyer/descargas` antes de componer el PNG y solo descarga con el 204.
  - El orden:
    1. 404 si la versión no es de la campaña.
    2. Revisar de nuevo la versión, en su propia transacción, para que los hallazgos nuevos queden guardados aunque la descarga se rechace.
    3. 409 si quedan hallazgos abiertos (el mensaje dice cuántos son nuevos) o si los días no caben.
    4. La huella y la hora en el flyer, y `FLYER_DESCARGADO` con la versión, el formato y, si toca, «campaña pasada».
  - La revisión de nuevo de T032 se movió a un componente compartido, `RevisionDeNuevo`, que usan `AjustesFlyer` y `DescargasFlyer`. `AjustesFlyer` revisa ahora de la v1 hacia adelante.
  - Se puede descargar cualquier versión sin hallazgos, no solo la que está en uso (la spec la ofrece «por defecto»). También una campaña pasada o archivada, según los casos borde.
  - Los hallazgos de la IA no los cierra la revisión determinista: solo se cierran los deterministas que el texto ya no produce.
  - Los dos contratos y FR-010 actualizados; research R11 también.
  - Pruebas:
    - `T/campanas/flyer/DescargasFlyerIT.java`, con 7 casos: registra, datos cambiados (aviso que se va al descargar otra vez), hallazgo abierto, revisar al descargar con el día movido fuera del flyer, días que no caben, otra versión con campaña archivada y pasada, y 404.
    - 1 caso de rutas en `FlyerAdminIT`, que suma 17: 204, 400, 404 y 409.

### Consola (en paralelo con el backend)

- [X] T034 [P] [US2] Crear `UI/exportar-png.ts`, como `serializarConFuentes` de UHGO:
  - espera `document.fonts.load` de `'Instrument Serif'` (regular y cursiva) y `'Geist Variable'` con un tope de 5 s; si no cargan, **no descarga** y avisa;
  - incrusta como woff2 en base64 las reglas `@font-face` de **cada** familia que pide el SVG, leídas de `document.styleSheets` porque la build pone hash a los archivos. Si falta la de alguna, no descarga: UHGO solo incrusta la primera de cada lista y por eso su PNG sale con la letra del sistema;
  - incrusta la foto o, si no hay, el fondo, como `data:`: obtenidos de `GET .../flyer/foto` o de `GET .../flyer/fondo`, los dos con ETag (análisis del 07/10);
  - pasa el SVG a `Image`, lo dibuja en un `canvas` del tamaño exacto y exporta con `toBlob('image/png')`.

  Prueba en `UI/exportar-png.spec.ts`, con las medidas del canvas y el rechazo cuando las fuentes no cargan.

  **Hecho el 07/10** (sin entrevista: no había ninguna decisión del dueño):
  - `exportarPng(svg)` hace, en este orden:
    1. espera las tres letras (`FUENTES`) con `document.fonts.load` y un tope de 5 s; si no llegan, lanza `SinLetras` y no descarga;
    2. `svgAutonomo` incrusta **todas** las reglas `@font-face` de cada familia que pide el SVG (las 9 de la consola) como `data:font/woff2`, y las imágenes que no sean `data:`. Si una familia no tiene regla o no se puede leer, `SinLetras`;
    3. dibuja en un lienzo del tamaño del propio SVG y exporta con `toBlob('image/png')`.
  - El SVG va al `Image` como `data:…;charset=utf-8,` con `encodeURIComponent` y no en base64: con una foto de 7 MB dentro, convertirlo byte a byte desbordaría la pila.
  - `blobADataUri` pasa la foto o el fondo (`FlyerService.foto()` y `.fondo()`) a `data:`, para que la pieza no dependa de nada externo.
  - El acceso al navegador va en un `Entorno` inyectable; `entornoNavegador()` es el real.
  - Prueba en `UI/exportar-png.spec.ts`, con 9 casos y un `Entorno` falso:
    - las medidas del lienzo en los tres formatos;
    - las tres letras y el tope de 5 s;
    - sin letras no descarga;
    - una regla que falta o no se lee;
    - las 5 reglas incrustadas sin las de otras familias, con la URL resuelta contra la hoja;
    - la imagen incrustada;
    - `blobADataUri`.

    La consola pasa 645 pruebas.
  - Comprobado en Chrome, en la consola local, con el código de `entornoNavegador`:
    - las hojas se leen y hay 9 reglas `@font-face` de «Instrument Serif» y «Geist Variable»;
    - `./media/…` se resuelve contra la hoja y responde 200 `font/woff2`;
    - las tres letras cargan;
    - un SVG en `data:` dibujado en el lienzo da un `image/png` sin bloquear el lienzo.

    La descarga de punta a punta se prueba en T036, al conectar el botón.
- [X] T035 [P] [US2] Crear `UI/foto-flyer.ts`: subir la foto (PNG, JPEG o WebP, con un mensaje claro ante 413 y 415) y cambiar el encuadre sin volver a subirla. Al cargar la foto mira sus medidas y, si el lado corto mide menos de 1080 px, avisa de que en el flyer puede verse borrosa, sin impedir nada (entrevista de T030). Prueba en `UI/foto-flyer.spec.ts`.

  **Hecho el 07/10** (sin entrevista: el aviso de foto pequeña ya se decidió en T030):
  - `FotoFlyer` (`app-foto-flyer`), con las entradas `campanaId`, `foto` y `archivada`, y las salidas `cambio` (la `FlyerVista` tras subir o encuadrar) e `imagen` (la foto en `data:`, para que la pantalla la componga en T036 sin pedirla otra vez).
  - Subir:
    - zona para soltar o elegir el archivo (`accept` PNG, JPEG y WebP), como la de las variantes;
    - más de 7 MB o un archivo vacío se dicen **antes** de subir, para no gastar la subida;
    - los rechazos del servidor salen en claro (`errorDeSubidaFoto`): el 415 trae su propio motivo (PDF o HEIC), el 413 y el 502.
  - Encuadre: «Izquierda», «Centro» y «Derecha», con `aria-pressed` y 44 px de alto. No vuelve a subir ni a pedir la foto: solo se pide de nuevo si cambian su tipo o su peso, o tras una subida.
  - Mide la foto con `MEDIR_IMAGEN` (por defecto un `Image`; inyectable para las pruebas) y, si el lado corto no llega a 1080 px, avisa de que puede verse borrosa, sin impedir nada (entrevista de T030).
  - Campaña archivada: se ve la foto, pero sin subir ni encuadrar.
  - Prueba en `UI/foto-flyer.spec.ts`, con 11 casos:
    - sin foto y con foto;
    - la foto pequeña y más de 7 MB;
    - subir, y el rechazo con su motivo;
    - el encuadre y la campaña archivada;
    - los textos.

    La consola pasa 656 pruebas. La prueba en el navegador va con T036, al meter el componente en la pantalla.
- [X] T036 [US2] Completar `UI/panel-flyer.ts`:
  - selector de formato (vertical, cuadrado e historia), sin red y sin IA;
  - «Descargar PNG» en cada formato, en este orden (entrevista de T033 y análisis del 07/10):
    1. un `idPeticion` nuevo por clic;
    2. `POST .../flyer/descargas`;
    3. solo con el 204, `exportar-png.ts`.

    Con un 409, no se descarga, y se recarga la versión para enseñar sus hallazgos, también los nuevos de la revisión con los días de hoy, o el selector de días si no caben;
  - avisos de `datosCambiados` y `campanaPasada`;
  - selector de días anunciados cuando `diasNoCaben`, que marca los días con `terminado` (ya pasaron: «todos los días» no los anuncia, pero se pueden elegir a mano). Al cambiarlos, las versiones se vuelven a revisar: hay que recargar los hallazgos;
  - campo del ponente y la foto de `foto-flyer.ts`.

  Actualizar `UI/panel-flyer.spec.ts`. Depende de T033–T035.

  **Hecho el 07/10** (entrevista: **un botón «Descargar PNG» para el formato elegido, más «Descargar los tres»**):
  - Formato: «Vertical», «Cuadrado» e «Historia», con sus medidas y `aria-pressed`. Recomponen la vista previa sin red y sin IA.
  - Descarga, en `UI/descarga.ts` y `descargar()`. Por cada formato:
    1. compone el SVG y exporta el PNG (`exportar-png.ts`);
    2. `POST .../flyer/descargas` con un `idPeticion` nuevo;
    3. solo con el 204 entrega el archivo, `flyer-<campaña>-v<n>-<formato>.png`;
    4. al terminar, recarga el flyer: el aviso de datos cambiados se va con la huella nueva.

    **Cambio de orden sobre el texto de la tarea:** se exporta **antes** de registrar. Si las letras no cargan (`SinLetras`), el servidor no cuenta una descarga que no ocurrió. El archivo sigue sin llegar a la persona hasta el 204, así que la decisión de T033 se mantiene.
  - Con un 409 no se entrega nada: sale el motivo, y se recargan el flyer y la versión, con los hallazgos nuevos de la revisión. Sin letras, se avisa y no se registra nada.
  - La descarga se bloquea, con su motivo, cuando la versión tiene hallazgos abiertos o los días no caben.
  - Avisos de `datosCambiados` y de `campanaPasada`.
  - Sección «Foto, días y ponente»:
    - la foto de `foto-flyer.ts` entra en la vista previa y en el PNG, con su encuadre;
    - los días y el ponente van en `UI/ajustes-flyer.ts` (`app-ajustes-flyer`).
  - Días anunciados:
    - el selector está siempre a mano (FR-027) y se abre solo cuando `diasNoCaben`;
    - ofrece «Todos los días que no han pasado» o «Solo estos días», y marca «(ya pasó)» los que tienen `terminado`;
    - al guardar se recarga la versión, porque el servidor las revisó de nuevo.
  - Ponente: hasta 60 caracteres; en blanco se quita.
  - Pruebas:
    - `UI/ajustes-flyer.spec.ts`, con 5 casos;
    - 8 casos nuevos en `UI/panel-flyer.spec.ts`, que suma 19: formatos, una descarga, las tres, el 409, sin letras, días que no caben, avisos y la foto en la vista previa.

    La consola pasa 669 pruebas.
  - Comprobado en el navegador, en la consola local, con la campaña de prueba (v4 en uso y la foto de 64 px). El guardado se interceptó para no bajar archivos:
    - el cambio de formato;
    - «Descargar PNG» da un PNG cuadrado de 1080 × 1080, con Instrument Serif, Geist y la foto, y el registro responde 204;
    - «Descargar los tres» da los tres PNG con sus medidas y tres 204;
    - limitar los días y volver a todos (200);
    - el ponente sale bajo la marca y se quita (200).

    Después la campaña de prueba quedó como estaba. No se pudo ver en vivo cómo se va el aviso de datos cambiados, porque esa campaña no lo tenía: lo cubre la prueba.

**Checkpoint**: historias 1 y 2 completas. **Ya hay un flyer descargable**: es el primer incremento
entregable.

---

## Phase 5: User Story 3 - Probar ángulos y quedarse con la mejor versión (Priority: P2)

**Goal**: el historial de versiones, su valoración y la elección de la versión en uso; la
siguiente generación aprende de lo marcado «no sirve».

**Independent Test**: tres versiones con los tres ángulos; valorar dos; poner en uso la v2 y
volver a la v1. Ver la sección 3 de [quickstart.md](quickstart.md).

- [X] T037 [US3] Crear `J/campanas/flyer/aplicacion/VersionesFlyer.java` y añadir a `J/campanas/web/FlyerAdminController.java` `PUT .../flyer/en-uso` (409 si la versión tiene hallazgos abiertos; una sola en uso; audita `FLYER_EN_USO`) y `PUT .../flyer/versiones/{versionId}/valoracion` (veredicto «`SIRVE` o `NO_SIRVE`», motivo «Hasta 300 caracteres»; audita `FLYER_VALORADO`). Casos en `T/campanas/flyer/FlyerAdminIT.java`.

  **Hecho el 06/10** (entrevista: **una versión «no sirve» no entra en uso**, y **marcar «no sirve» la que está en uso la saca de uso**):
  - Poner en uso:
    - 409 si está marcada «no sirve», si tiene hallazgos abiertos o si la campaña está archivada.
    - Antes de decidir se revisa con los días de ese momento, como al descargar. Esto aplica la decisión de T033: lo que aparezca queda guardado aunque la respuesta sea 409.
    - La auditoría dice cuál estaba antes («v1 (antes v2)»), y repetirla no deja otro rastro.
  - Valorar:
    - Se puede cambiar de opinión. El motivo se limpia y, en blanco, queda nulo; repetir lo mismo no deja otro rastro.
    - Sin veredicto o con un motivo de más de 300 caracteres da 422; un veredicto que no existe, 400.
    - Marcar «no sirve» la versión en uso llama a `Flyer.quitarDeUso` y lo anota en la auditoría («sale de uso»).
  - La entrada en uso automática de la v1 (FR-013) respeta ahora «no sirve», tanto en `DescarteHallazgoFlyer` como en `RevisionDeNuevo`. En `RevisionDeNuevo` solo salta si esa revisión cerró el último hallazgo de la v1, que es lo que dice FR-013 («en cuanto no tiene hallazgos abiertos»). Así un cambio de días no vuelve a meter en uso la v1 después de que alguien sacara la versión en uso.
  - Spec (FR-014), data-model (estados) y los dos contratos actualizados.
  - Pruebas:
    - `T/campanas/flyer/VersionesFlyerIT.java`, con 9 casos.
    - 1 caso de rutas en `FlyerAdminIT`, que suma 18.
- [X] T038 [US3] En `J/campanas/flyer/aplicacion/GeneracionFlyer.java`, pasar al redactor los titulares anteriores de la campaña (`anteriores`) y las versiones `NO_SIRVE` con su motivo (`noSirve`), como pide FR-009. Prueba en `T/campanas/flyer/GeneracionFlyerTest.java`, con el redactor falso capturando la petición.

  **Hecho el 06/10** (sin entrevista: no había ninguna decisión del dueño):
  - Van todas las versiones de la campaña, también las escritas a mano, de la más nueva a la más antigua. Las «no sirve» van en `noSirve` con su motivo, que puede ser nulo; las demás, en `anteriores`.
  - Un titular repetido (titular y acento iguales) va una sola vez; manda la versión más nueva.
  - Sin tope: cada titular son unos 15 tokens, y un tope rompería FR-009.
  - El titular se lee del JSON guardado con `readTree`, sin volver a validar el contenido entero, para que una versión antigua nunca impida generar.
  - La prueba está en `T/campanas/flyer/GeneracionFlyerIT.java` (`anterioresYNoSirve`, que suma 10 casos) y no en un `GeneracionFlyerTest` aparte: el redactor simulado ya captura la petición ahí.
  - Probado en local: con el redactor falso se generó la v2 de «Prueba flyer (local)» leyendo el contenido guardado de la v1.
- [X] T039 [US3] Crear `UI/historial-flyer.ts`, con cada versión (número, ángulo, origen, titular, valoración, en uso y bloqueada), la valoración con motivo, el botón para ponerla en uso y la opción de abrir cualquier versión; integrarlo en `UI/panel-flyer.ts`. Reglas de la entrevista de T037:
  - «Poner en uso» va desactivado en las versiones «no sirve», con el motivo a la vista;
  - antes de marcar «no sirve» la versión en uso, la consola avisa de que sale de uso;
  - un 409 al poner en uso puede traer hallazgos nuevos de la revisión con los días de hoy: se recargan.

  Prueba en `UI/historial-flyer.spec.ts`. Depende de T037.

  **Hecho el 07/10**. Entrevista:
  - **el costo y el motivo van en el resumen de cada versión**, para que la lista los muestre con una sola llamada;
  - **«Sirve» guarda al momento, y «No sirve» pide en la misma fila un motivo opcional**, que es lo que aprende el redactor.
  - **Backend.** `VersionResumen`, en `J/campanas/flyer/aplicacion/ConsultaFlyer.java`:
    - **arreglo:** el contrato ya prometía `enUso` y `creadoEn`, pero el servidor no los mandaba;
    - **campos nuevos:** `motivoValoracion` y `costo`, añadidos a `flyers-api.yaml` y `contracts/openapi-crm.yaml`. Solo suman campos al contrato;
    - **el costo:** sale de una sola consulta agrupada por versión (`UsoIaRepository.costosPorVersion`), con la misma regla que `costoDeVersion`. Sin costo conocido, es `null` y nunca 0;
    - **prueba:** el caso `conFlyer` de `T/campanas/flyer/FlyerAdminIT.java` comprueba los cuatro campos.
  - **`HistorialFlyer` (`app-historial-flyer`).** Cada versión, la más nueva primero, con:
    - número, ángulo y titular;
    - origen («IA» o «A mano»), fecha y costo: «sin IA», «costo desconocido» o el monto (`costoDeVersionLegible`);
    - «En uso», «Con hallazgos» y «Sirve» o «No sirve», con su motivo.

    La versión que se ve arriba lleva `aria-current`.
  - **Acciones de cada fila:**
    - «Abrir»;
    - «Poner en uso», desactivado en las «no sirve» y en las que tienen hallazgos, con el motivo en `aria-describedby`;
    - «Sirve» y «No sirve». En una ya «no sirve», el motivo se puede corregir.

    Antes de marcar «no sirve» la versión en uso, la fila avisa de que sale de uso, y el botón dice «Marcar «no sirve» y sacarla de uso». No usa `confirm()`, como el resto de la consola. Con la campaña archivada solo se abre.
  - **Pantalla (`UI/panel-flyer.ts`):**
    - abrir una versión trae solo esa versión, sin IA (SC-007), y lleva el foco a su título;
    - poner en uso desde el historial la enseña arriba;
    - tras valorar se recarga el flyer, porque «no sirve» saca de uso;
    - un 409 al poner en uso recarga y abre la versión, para ver sus hallazgos nuevos;
    - la tarjeta de una versión «no sirve» lo dice, con su motivo;
    - sin versión en uso, la pantalla remite al historial.
  - **Pruebas:**
    - `UI/historial-flyer.spec.ts`, con 9 casos;
    - 4 casos nuevos en `UI/panel-flyer.spec.ts`, que suma 23: abrir, poner en uso, «no sirve» en la versión en uso y el 409;
    - 1 caso nuevo en `UI/textos-flyer.spec.ts`.

    El `boton()` de `panel-flyer.spec.ts` ya no busca dentro del historial, porque este tiene su propio «Poner en uso».

    La consola pasa 683 pruebas, y `./mvnw verify` pasa 949, con 0 fallos y las 38 de Postgres saltadas. *(Corregido el 07/10, con T055: aquí ponía 1039 porque el recuento sumaba también 90 pruebas de informes viejos que quedaban en `target/surefire-reports`.)*
  - **Comprobado en el navegador**, en la consola local, con la campaña de prueba:
    - el historial de sus 4 versiones;
    - abrir la v1, en menos de 1 s y con el foco en su título;
    - ponerla en uso;
    - marcarla «no sirve» con motivo, que la saca de uso y desactiva «Poner en uso» con su motivo;
    - volver a «sirve» y poner otra vez en uso la v4.

    La campaña de prueba quedó como estaba. El 409 no se probó en vivo, porque ninguna versión tenía hallazgos: lo cubre la prueba.

**Checkpoint**: la historia 3 funciona sobre la 1, sin romperla.

---

## Phase 6: User Story 4 - Corregir el texto a mano (Priority: P2)

**Goal**: corregir cualquier campo o escribir el contenido entero, como versión nueva, con las
mismas comprobaciones que el texto de la IA. Es la salida cuando la IA no responde (FR-016).

**Independent Test**: cambiar la bajada y comprobar que nace una versión nueva y la anterior no
cambia. Ver la sección 4 de [quickstart.md](quickstart.md).

- [X] T040 [US4] Añadir `POST .../flyer/versiones/manual` a `J/campanas/web/FlyerAdminController.java`, con su lógica en `J/campanas/flyer/aplicacion/CorreccionFlyer.java`: origen `PERSONA`; `versionBaseId` opcional; límites de `ContenidoFlyer` comprobados en el servidor (422 con el campo); `RevisionFlyer`; idempotencia por `idPeticion`; audita `FLYER_CORREGIDO`. Casos en `T/campanas/flyer/FlyerAdminIT.java`, incluido «domingo 27» en el pie, que tiene que dar un hallazgo `FECHA_FUERA_DEL_EVENTO` y un 409 al ponerla en uso o al descargarla.

  **Hecho el 06/10** (entrevista: **la corrección de la versión en uso la reemplaza en uso** si sale sin hallazgos):
  - `CorreccionFlyer.crear` hace, en este orden:
    1. la idempotencia por `idPeticion`;
    2. el 404 de la campaña o de una base ajena y el 409 si está archivada;
    3. los límites de `ContenidoFlyer`;
    4. una sola transacción para la versión `PERSONA`, los hallazgos de `RevisionFlyer`, la entrada en uso y la auditoría.
  - El 422 de un contenido inválido lleva ahora la propiedad `fallas` con cada campo y su motivo. Lo añade `ManejadorCampanas`, que vale también para la generación.
  - En la petición, `contenido` llega como `RedactorFlyer.Borrador` (sin comprobar) y no como `ContenidoFlyer`: si Jackson llamara al constructor, un fallo de límites saldría como 400 sin la lista de campos.
  - Decisiones técnicas:
    - Una corrección idéntica a su base (mismo contenido, ángulo y dirección de foto) da 422 «no cambia nada».
    - Sin `fotoIdeal`, se queda la de la base.
    - Un titular de más de 8 palabras se guarda con `titularSobra`: a mano no se acorta, pero se avisa como con la IA (FR-008).
    - `VersionFlyer.aMano` tiene una variante con la dirección de foto y `titularSobra`.
  - En uso: la v1 entra sola si no tiene hallazgos (FR-013), y la corrección de la versión en uso la reemplaza si sale sin hallazgos. Si sale con hallazgos, la base sigue en uso.
  - Auditoría `FLYER_CORREGIDO`, por ejemplo «v2 · a partir de v1 · ESPEJO · en uso» o «v1 · desde cero · RECUPERA · en uso».
  - Spec (FR-015), data-model y los dos contratos actualizados.
  - Pruebas:
    - `T/campanas/flyer/CorreccionFlyerIT.java`, con 8 casos.
    - 2 casos de rutas en `FlyerAdminIT`, que suma 20. Incluyen la fecha que la campaña no tiene en el pie: da `FECHA_FUERA_DEL_EVENTO`, y 409 al ponerla en uso y al descargarla.
- [X] T041 [US4] Crear `UI/editor-contenido.ts`: un campo por cada uno de FR-002, con su límite y un contador a la vista; guardar crea una versión nueva. Se abre desde una versión, para corregirla, o vacío desde el aviso 503 («Escribir a mano», FR-016). Lo decidido en T040:
  - el 422 trae `fallas` con el campo y el motivo, y cada uno se marca en su campo;
  - el 422 «no cambia nada» se avisa sin guardar;
  - la dirección de foto (`fotoIdeal`) también se edita;
  - un titular de más de 8 palabras se guarda con el aviso de `titularSobra`;
  - si se corrige la versión en uso y sale sin hallazgos, la consola dice que la corrección pasó a estar en uso.

  Prueba en `UI/editor-contenido.spec.ts`. Depende de T040.

  **Hecho el 07/10**. Entrevista:
  - **vista previa en vivo** mientras se escribe;
  - **«Escribir a mano» siempre junto a «Generar»**, además de en el aviso de cuando la IA no responde;
  - **pasar un límite no impide guardar**: el contador se pone en rojo y lo dice, y el servidor tiene la última palabra con su 422.
  - **`EditorContenido` (`app-editor-contenido`):**
    - el ángulo y un campo por cada uno de FR-002, en su orden, con la dirección de foto;
    - cada campo con su ayuda y su contador: caracteres, o palabras en el antetítulo y la nota al margen;
    - los dos puntos y las cuatro etiquetas en su grupo.
  - **Cómo cuenta:** igual que `ContenidoFlyer`. Los caracteres son tal como se ven (`Intl.Segmenter`: una tilde o un emoji cuentan uno) y se cuentan sobre el texto limpio; las palabras van separadas por espacios.
  - **Avisos mientras se escribe**, sin bloquear nada (`avisosDelBorrador`):
    - pasar un límite de caracteres o de palabras;
    - una etiqueta de más de una palabra;
    - el titular completo de más de 8 palabras, justo debajo del titular: se guarda con `titularSobra`.
  - **Guardar** manda los opcionales vacíos como `null`, sin las casillas en blanco.
    - **Un 422 con `fallas`:** marca cada una en su campo, aunque el punto se haya escrito en la segunda casilla, dice cuántas hay y lleva el foco al primer campo marcado. Al tocar un campo, su falla se borra.
    - **El 422 «no cambia nada»:** se avisa sin guardar.
    - **El `idPeticion`:** se reutiliza al reintentar sin cambios y se renueva con cada cambio.
  - **Cancelar:** sin cambios sale; con cambios pide confirmar en la misma fila, sin `confirm()`.
  - **Accesibilidad:**
    - cada campo tiene un `<label for>` con solo su nombre, y el contador, la ayuda y el mensaje van en `aria-describedby`. Así el nombre del campo no repite la ayuda;
    - los campos miden 44 px.
  - **Pantalla (`UI/panel-flyer.ts`):**
    - «Corregir a mano» en cada versión, y «Escribir a mano» junto a «Generar» y en el aviso 503 (FR-016);
    - con el editor abierto, la tarjeta de la versión se cambia por el editor, con los formatos y la vista previa del borrador al lado (debajo en pantallas estrechas);
    - «Generar» y el historial quedan en pausa (`inert`);
    - al guardar se enseña la versión nueva y se recarga el flyer. Si se corrigió la versión en uso, dice «La corrección pasó a estar en uso en lugar de la vN», o que la anterior sigue en uso hasta que la nueva quede sin hallazgos;
    - la campaña archivada no ofrece ni corregir ni escribir.
  - **Avisos:** `Aviso` tiene ahora el tono `ok`.
  - **Pruebas:**
    - `UI/editor-contenido.spec.ts`, con 10 casos;
    - 4 casos nuevos en `UI/panel-flyer.spec.ts`, que suma 27, y el del 503 ahora abre el editor desde su aviso.

    La consola pasa 697 pruebas. No hubo cambios en el backend.
  - **Comprobado en el navegador**, en la consola local, con la campaña de prueba:
    - corregir la v4: el editor parte de ella, con el foco en su título, y «Generar» y el historial en pausa;
    - un titular de 51 caracteres: el contador en rojo, el aviso de las palabras de más y la vista previa al momento;
    - el 422 del servidor marca el titular y le da el foco;
    - volver al texto de la v4 da el 422 «no cambia nada»;
    - guardar un cambio en la bajada crea la v5, que pasa a estar en uso en lugar de la v4, y la pantalla lo dice;
    - «Escribir a mano» desde cero, con la vista previa vacía sin errores.

    Después la v4 volvió a estar en uso. La v5 se queda en el historial, porque las versiones no se borran.

**Checkpoint**: con la IA caída, el flyer se puede escribir, revisar y descargar igual.

---

## Phase 7: User Story 5 - Fondo sintético cuando aún no hay foto (Priority: P3)

**Goal**: pedir un fondo sin rostros, quitarlo, y que la foto real tenga siempre prioridad.
Apagado por defecto.

**Independent Test**: con `RENASER_FLYERS_FONDOS_IA=true` y el generador falso, pedir un fondo,
ver su costo registrado y quitarlo. Ver la sección 5 de [quickstart.md](quickstart.md).

- [X] T042 [P] [US5] Crear en `J/campanas/flyer/infraestructura/` el puerto `GeneradorFondos.java`; `GeneradorFondosOpenAi.java`, con HTTP directo por RestClient y sin SDK, que añade siempre «sin texto, sin logos y sin personas reconocibles» y deja el costo en null si no viene; y `GeneradorFondosFalso.java` para el perfil `dev`, que devuelve un PNG con un degradado oscuro. Solo está activo con `renaser.campanas.flyers.fondos-ia=true`. Su dirección, su clave (solo por variable de entorno) y su modelo se añaden aquí a `CampanasProperties.Flyers`, como se decidió en la entrevista de T002.

  **Hecho el 06/10** (entrevista: **GPT Image 1 Mini**, **una sola imagen vertical de 1024 × 1536** para los tres formatos, **calidad media**; los precios, de la página oficial de OpenAI consultada ese día):
  - El puerto `GeneradorFondos` vive en `J/campanas/flyer/aplicacion/`, como `RedactorFlyer`, y no en la infraestructura. Nunca lanza: devuelve `Resultado` con `llegoAlServicio`, para registrar el uso aunque falle (FR-031, como C1).
  - Implementaciones en `infraestructura/`:
    - `GeneradorFondosApagado`, con `fondos-ia=false`, lo de siempre;
    - `GeneradorFondosFalso`, con `fondos-ia=true` y `renaser.agente.modo=fake` (no el perfil `dev`, como el redactor): un PNG de 1024 × 1536 con degradado oscuro;
    - `GeneradorFondosOpenAi`, con `fondos-ia=true` y modo `http`: `POST /images/generations` con `model`, `size`, `quality` y `n=1`. A la escena se le añade siempre «sin texto, sin letras, sin logos y sin personas reconocibles», en castellano y en inglés.
  - El uso se lee de `usage` (tokens de entrada, caché y salida) si viene. Sin clave no se llama y `disponible()` es falso, lo que alimentará `fondosDisponibles` (T043).
  - La clave nunca se registra: el `toString` de `Fondos` la oculta, y ante un error solo se anota la clase y el código HTTP, nunca el cuerpo, que a veces la repite en parte.
  - Configuración nueva, `CampanasProperties.Fondos` (`renaser.campanas.flyers.fondos.*`):
    - `url`, `api-key` (solo `RENASER_FLYERS_FONDOS_API_KEY`), `modelo`, `calidad`, `tamano` y `timeout-ms` (120 s);
    - la tarifa de `gpt-image-1-mini` en `precios`: 2,00 / 0,20 / 8,00 USD por millón, sin hora pico.
  - Para encenderlo en producción hacen falta `RENASER_FLYERS_FONDOS_IA=true` y la clave. Eso lo decide y lo pone el dueño.
  - Pruebas:
    - `T/campanas/flyer/infraestructura/GeneradorFondosTest.java`, con 6 casos: la petición y la respuesta de OpenAI, sin clave, fallos, la clave oculta, falso y apagado, y la elección del bean.
    - Un caso más en `CampanasPropertiesTest`, con los valores de `application.yaml`.
- [X] T043 [US5] Crear `J/campanas/flyer/aplicacion/FondoFlyer.java` y añadir `POST`, `DELETE` y `GET .../flyer/fondo` a `J/campanas/web/FlyerAdminController.java`: idempotente por `idPeticion`; escena de 10 a 500 caracteres («hasta 500 caracteres»); 503 si está apagado o falla; registra `uso_ia` con `FONDO_FLYER`; audita `FLYER_FONDO` y `FLYER_FONDO_QUITADO`. En `ConsultaFlyer`, `fondosDisponibles`. Casos en `T/campanas/flyer/FlyerAdminIT.java`. Depende de T042.

  **Hecho el 06/10** (sin entrevista: las decisiones eran de T042):
  - `pedir`:
    1. una escena de 10 a 500 caracteres (422);
    2. el 404 de la campaña y el 409 si está archivada;
    3. la idempotencia;
    4. 503 si `GeneradorFondos.disponible()` es falso, sin llamar;
    5. la llamada;
    6. el tipo por los primeros bytes (`FotoFlyer.tipoPorFirma`);
    7. el almacén;
    8. una transacción para el flyer, el costo y `FLYER_FONDO`, con la escena en el detalle.
  - Idempotencia sin migración nueva: la clave lleva el `idPeticion` (`campanas/<campaña>/flyer/fondo-<idPeticion>.<ext>`). Mientras se genera un fondo para una campaña, otra petición da 409: un doble clic no paga dos imágenes. El CRM corre en una sola instancia, así que basta un mapa en memoria.
  - Costo:
    - `CostoIa.registrarFondo` deja una fila `FONDO_FLYER` por cada llamada que llegó al servicio, también si falla o devuelve algo que no es una imagen. Si no se informó el uso, el costo queda desconocido.
    - Sin conexión no se registra nada.
    - Con la tarifa de `gpt-image-1-mini`, 50 tokens de entrada y 1056 de salida son 0,008548 USD.
  - `quitar` no borra del almacén y, sin fondo, no hace nada. `leer` sirve los bytes con `private, no-cache` y ETag, como la foto.
  - `ConsultaFlyer.fondosDisponibles` sale ahora de `GeneradorFondos.disponible()`: es falso si está apagado o le falta la clave (FR-022).
  - 503 con `motivo` (`NoDisponible`) en `ManejadorCampanas`, con `FondoNoDisponibleException`.
  - Los dos contratos y el data-model actualizados.
  - Pruebas:
    - `T/campanas/flyer/FondoFlyerIT.java`, con 9 casos y el generador simulado: pedir, idempotente, en curso, apagado, falla, sin conexión o sin imagen, escena, quitar y archivada.
    - 1 caso de rutas en `FlyerAdminIT`, que suma 21, con el fondo apagado como en producción.
- [X] T044 [US5] Añadir a `UI/foto-flyer.ts` la sección del fondo: la descripción viene rellenada con `fotoIdeal`, hay un aviso cuando `fondosDisponibles` es falso y se puede quitar el fondo. Lo decidido en T043:
  - la descripción, de 10 a 500 caracteres, con su contador;
  - un `idPeticion` por clic, y el botón desactivado mientras se genera, que puede tardar;
  - el 409 «ya se está generando» y el 503 con su `motivo`, con un aviso visible;
  - la imagen se lee de `GET .../flyer/fondo`.

  En `UI/panel-flyer.ts`, la foto tiene prioridad sobre el fondo. Actualizar las pruebas de los dos. Depende de T043.

  **Hecho el 07/10**. Entrevista:
  - **con foto no se puede pedir fondo**: la foto siempre manda (FR-021) y hoy no hay forma de quitarla, así que un fondo nunca se vería. Si quedó uno de antes, se puede quitar;
  - **pedirlo se confirma en la misma fila**, porque es una llamada de pago. La confirmación dice que tiene costo y que queda en el costo de IA de la campaña, sin dar un monto que no se conoce de antemano.
  - **Cambio sobre el texto de la tarea:** la sección va en su propio componente, `UI/fondo-flyer.ts` (`app-fondo-flyer`), y no dentro de `foto-flyer.ts`, que ya tenía 340 líneas. Es lo mismo que se hizo con `ajustes-flyer.ts` y `descarga.ts`. En la pantalla va bajo la foto, en la sección «Foto, fondo, días y ponente».
  - **La descripción:**
    - viene de la dirección de foto (`fotoIdeal`) de la versión que se ve, hasta que se toca;
    - tiene un contador de 10 a 500 caracteres. Fuera de rango avisa sin impedir pedir, como el editor (T041), y el servidor responde 422 antes de llamar, sin costo.
  - **Pedir el fondo:**
    - «Generar el fondo» o «Generar otro fondo», y después «Sí, generar el fondo»;
    - mientras tanto, el botón queda desactivado y dice «puede tardar un minuto»;
    - el `idPeticion` se reutiliza si se reintenta la misma escena tras un fallo, y es nuevo en cualquier otro caso.
  - **Avisos:**
    - el 503 trae su `motivo`: «No se pudo generar el fondo: … El resto del flyer funciona igual.» (`avisoDeFondo`);
    - el 409 «ya se está generando» y el 422 salen con su detalle;
    - sin conexión, se dice.
  - **Sin el servicio configurado** (`fondosDisponibles` falso), lo dice y no ofrece generar (FR-022).
  - **La imagen** se lee de `GET .../flyer/fondo`, pasa a `data:` y sale por `imagen`. Con foto ni se pide.
  - **Quitar el fondo:** `DELETE` y se recarga el flyer, que vuelve a texto completo.
  - **Campaña archivada:** el fondo se ve, pero no se pide ni se quita.
  - **`UI/panel-flyer.ts`:** compone con la foto si la hay; si no, con el fondo, centrado (no tiene encuadre); y si no hay ninguno, a texto completo.
  - **Pruebas:**
    - `UI/fondo-flyer.spec.ts`, con 9 casos;
    - 2 casos nuevos en `UI/panel-flyer.spec.ts`, que suma 29: sin foto entra el fondo, centrado; con foto manda la foto y el fondo ni se pide.

    La consola pasa 708 pruebas. No hubo cambios en el backend.
  - **Comprobado en el navegador**, en la consola local, con el generador falso (sin llamadas ni costo):
    1. Con foto, la sección solo lo explica.
    2. Se quitaron un momento los datos de la foto en la base local, con un respaldo antes.
    3. La descripción vino de la v4.
    4. Pedir el fondo mostró la confirmación y, al confirmar, respondió 201. El fondo apareció en la miniatura y en la vista previa, centrado.
    5. La línea de costo sumó un uso con costo desconocido: el generador falso no informa uso.
    6. Quitarlo devolvió el flyer a texto completo.

    Al terminar, la foto quedó igual que en el respaldo, y `launch.json` y el backend volvieron a su estado, con el fondo apagado. Quedan en la base local el uso de IA de esa prueba y su imagen en el almacén, que quitar el fondo no borra por diseño (T043).

**Checkpoint**: las cinco historias funcionan cada una por su lado.

---

## Phase 7.1: User Story 6 - Cuatro versiones, cada una con su diseño (Priority: P2)

**Goal**: cada «Generar» crea cuatro versiones a la vez, cada una con su ángulo y su diseño
(editorial, dorado, claro y retrato), y la pantalla las enseña en miniatura para elegir. Ampliación
del 07/10: ver la sesión de ese día en [spec.md](spec.md) y R14–R16 y R18–R20 en
[research.md](research.md). Eran tres hasta el tercer ejemplo del dueño, que añadió el retrato y
T069 (R20).

**Independent Test**: en una campaña con un día completo y sin versiones, pulsar «Generar cuatro
versiones» y comprobar las cuatro con sus ángulos y diseños, la primera sin hallazgos en uso y
cuatro usos registrados. Ver la sección 7 de [quickstart.md](quickstart.md).

- [X] T055 [US6] Migración `src/main/resources/db/migration/V21__flyers_disenos_y_chat.sql`, **solo aditiva** (R19), que no cambia ninguna restricción de V20:
  - en `flyer_version`: `diseno text NOT NULL DEFAULT 'EDITORIAL'`, con CHECK `EDITORIAL`, `DORADO` o `CLARO`, y `desde_chat boolean NOT NULL DEFAULT false`;
  - en `flyer`: `rol_ponente` («Hasta 60 caracteres»), `cupos` («Mayor que 0») y `modalidad` (`PRESENCIAL` o `VIRTUAL`), nulas;
  - la tabla `flyer_mensaje` del [modelo de datos](data-model.md).

  Las entidades: `VersionFlyer` gana `Diseno` y `desdeChat`; `Flyer`, el rol, los cupos y la modalidad; y `MensajeFlyer`, con su repositorio, en `J/campanas/flyer/dominio/`. Prueba de la migración sobre H2 y de cada entidad. Depende de T045.

  **Hecho el 07/10** (sin entrevista: las columnas, los límites y la tabla estaban fijados en el plan y en el modelo de datos):
  - `src/main/resources/db/migration/V21__flyers_disenos_y_chat.sql`, solo aditiva. Cada regla nueva va en su propio `ADD CONSTRAINT`, con nombre, y no dentro de `ADD COLUMN`, que no tenía precedente en las migraciones y podía no pasar en H2. No toca ninguna restricción de V20.
  - **Cambio sobre el modelo de datos:** `flyer_mensaje` tiene además `en_respuesta_a`, de modo que la respuesta del agente apunta al mensaje de la persona al que contesta, con una sola respuesta por mensaje. Lo pide T065, para devolver la misma pareja al repetir un envío. También ordena la conversación: la pareja se guarda con la misma hora, y con el reloj fijo de las pruebas el UUIDv7 no la ordenaba. `MensajeFlyerRepository.conversacion` pone cada respuesta detrás de su pregunta. Las reglas de la tabla:
    - la persona firma, lleva `idPeticion` y escribe de 1 a 500 caracteres;
    - el agente lleva su tipo y su `en_respuesta_a`, y responde hasta 1000;
    - solo un `CAMBIO` lleva versión creada.
  - `VersionFlyer`:
    - `Diseno`, con `deAngulo`: espejo en editorial, recupera en dorado y caso en claro;
    - `desdeChat`;
    - la fábrica `delChat`, de la IA y sin versión base, y variantes de `deIa` y `aMano` con el diseño.

    Las fábricas de siempre siguen guardando el diseño editorial: los servicios pasan a las variantes en T056.
  - `Flyer.cambiarDetalles`: el rol limpio y de hasta 60 caracteres, los cupos desde 1 y la modalidad. En blanco o `null`, el dato se quita.
  - `MensajeFlyer` (`dePersona` y `delAgente`) mide los caracteres como `char_length`: un emoji cuenta uno.
  - `PruebaDeIntegracion` limpia también `flyer_mensaje`, borrando antes las respuestas del agente.
  - Pruebas:
    - `VersionFlyerTest` (5), `FlyerTest` (6) y `MensajeFlyerTest` (2);
    - `T/campanas/flyer/MigracionDisenosYChatIT.java` (5): los valores por defecto, los CHECK, los mensajes, y que la regla de V20 sigue rechazando una versión de la IA con base;
    - 2 casos más en `EntidadesFlyerIT`, que suma 7.

    `./mvnw verify` pasa 961, con 0 fallos y las 38 de Postgres saltadas.
- [X] T056 [US6] Generar tres a la vez (R15): `POST .../flyer/generaciones` en `J/campanas/web/FlyerAdminController.java`, que **reemplaza** a `POST .../flyer/versiones`, con su lógica en `J/campanas/flyer/aplicacion/GeneracionFlyer.java`:
  - las tres llamadas a `RedactorFlyer` a la vez, con hilos virtuales: ESPEJO en EDITORIAL, RECUPERA en DORADO y CASO en CLARO;
  - un `idPeticion` por ángulo, derivado con `UUID.nameUUIDFromBytes(idPeticion + ":" + angulo)`, para que repetir devuelva lo que ya existe y solo vuelva a llamar por lo que faltó;
  - la respuesta `Generacion`: las versiones, las fallidas con su motivo y `titularRepetido`, con titulares normalizados sin mayúsculas, tildes ni signos (FR-009). 201, o 200 si no hay nada nuevo, y 503 solo si fallaron las tres;
  - un uso por cada llamada que llegó a la IA (FR-031) y un `FLYER_GENERADO` por versión;
  - si no hay ninguna en uso, entra la primera sin hallazgos en el orden espejo, recupera y caso (FR-013);
  - un control «en curso» por campaña, como el de `FondoFlyer`: mientras se generan las tres, otra petición da 409 «ya se está generando» y no llama a la IA (análisis del 07/10, U1);
  - `CorreccionFlyer` (T040) guarda el diseño: el de su base, o el de su ángulo si se escribe desde cero (FR-038, análisis del 07/10, C1), con casos en `T/campanas/flyer/CorreccionFlyerIT.java`.

  `ConsultaFlyer` añade `diseno` y `desdeChat` a la versión y a su resumen. La ruta y sus esquemas se fusionan en `contracts/openapi-crm.yaml` en el mismo cambio. Casos en `T/campanas/flyer/GeneracionFlyerIT.java` y `T/campanas/flyer/FlyerAdminIT.java`: las tres, una que falla y su reintento con el mismo `idPeticion`, las tres que fallan, repetir, en curso, titular repetido, faltan datos y archivada. Depende de T055.

  **Hecho el 07/10** (sin entrevista: las decisiones eran de R15 y del análisis del 07/10):
  - **`GeneracionFlyer.generar(campaña, idPeticion)`:**
    1. busca lo que ya existe con el `idPeticion` de cada ángulo (`peticionDe`, con `UUID.nameUUIDFromBytes`);
    2. comprueba la campaña (404), si está archivada (409) y si le faltan datos (422);
    3. aplica el control «en curso» por campaña, un mapa en memoria como en `FondoFlyer`, que da 409;
    4. llama al redactor por los ángulos que faltan, a la vez, con `Executors.newVirtualThreadPerTaskExecutor()`;
    5. guarda las que salieron en una sola transacción, en el orden espejo, recupera y caso.

    Cada versión lleva su diseño (`Diseno.deAngulo`), su revisión, su costo y su `FLYER_GENERADO`, con el diseño en el detalle. Si la campaña no tenía versiones ni ninguna en uso, entra la primera sin hallazgos.
  - **Fallos:**
    - la llamada que llegó a la IA y no dio texto, o dio uno fuera de límites, registra su uso igual y sale en `fallidas` con su motivo;
    - si fallan las tres y no había ninguna de antes, 503 con el motivo de la primera;
    - una carrera por el número de versión da 409.
  - **`titularRepetido`:** compara el titular entero, en minúsculas, sin tildes ni signos.
  - **Ruta:** `POST .../flyer/generaciones` (`FlyerAdminController.GeneracionVista`) reemplaza a `POST .../flyer/versiones`, que ahora da 4xx.
  - **`ConsultaFlyer`** devuelve `diseno` y `desdeChat` en la versión y en el resumen.
  - **El contrato** (la ruta, `Diseno` y `Generacion`) está fusionado en `contracts/openapi-crm.yaml`.
  - **C1:** `CorreccionFlyer` guarda el diseño de su base o, desde cero, el de su ángulo, y lo anota en la auditoría.
  - **Lo que T056 adelanta de T060**, para que la consola no se rompa entre tareas:
    - `npm run -s api:gen`;
    - `FlyerService.generar(campaña, idPeticion)` devuelve la `Generacion`;
    - la sección «Generar el flyer» ya no elige ángulo: enseña las tres parejas ángulo · diseño y el botón «Generar tres versiones»;
    - al terminar abre la versión en uso si es una de las nuevas, o la primera;
    - `avisoDeFallidas` dice cuáles no salieron, con «Escribir a mano»;
    - `e2e/maestro/07-flyer.yaml` usa ya el botón y el título nuevos.

    Las miniaturas, «Reintentar el que faltó» y el dibujo con cada diseño siguen en T059 y T060.
  - **Pruebas:**
    - `GeneracionFlyerIT` (13): las tres con su diseño y contexto, repetir, una que falla y su reintento, las tres que fallan, en curso (con dos hilos y un cerrojo), hallazgos y orden de entrada en uso, segunda tanda, titular repetido, faltan datos, archivada, sin conexión, texto fuera de límites y FR-009;
    - `FlyerAdminIT`: las tres por la ruta, la ruta vieja que ya no existe, y el diseño en la vista;
    - `CorreccionFlyerIT` (9): el diseño;
    - en la consola, `flyer.service.spec.ts`, `panel-flyer.spec.ts` (con las que faltaron) y `textos-flyer.spec.ts`.

    `./mvnw verify` pasa 965, con 0 fallos y las 38 de Postgres saltadas; la consola pasa 710.
  - **Comprobado en el navegador**, con la campaña de prueba local: «Generar tres versiones» creó v6 «El espejo» editorial, v7 «Lo que recupera» dorada y v8 «El caso» clara. La v4 siguió en uso, porque no era la primera tanda, y la pantalla abrió la v6. Por ahora las tres se ven en editorial: el dibujo de cada diseño llega con T059.
  - **Incidente local:** la base de desarrollo tenía aplicado un borrador de V21, sin `en_respuesta_a`. VS Code compiló el archivo al guardarlo y el backend se reinició solo. Después el backend no arrancaba por el checksum. Se comprobó que no había datos en lo que añadió, se deshizo en una transacción y se aplicó la V21 definitiva. No se perdió nada.
- [X] T057 [US6] Datos del dorado (FR-039, R16): `PUT .../flyer/detalles` con `rolPonente` («Hasta 60 caracteres», sin datos de contacto, la misma comprobación que el ponente), `cupos` («Mayor que 0») y `modalidad`. Null quita el dato. La lógica va en `J/campanas/flyer/aplicacion/AjustesFlyer.java`, y audita `FLYER_DETALLES`. `FlyerVista` los devuelve, y también `programa`: el nombre del evento en el CRM, que pintan el dorado y el claro (entrevista del 07/10, R14). La huella de `DatosDelFlyer` incluye ahora el ponente, el programa y estos tres datos, para el aviso de datos cambiados. Contrato fusionado en el mismo cambio. Casos en `T/campanas/flyer/FlyerAdminIT.java`: guardar, quitar, contacto en el rol (422), cupos 0 (422), archivada (409) y aviso de datos cambiados. Depende de T055.

  **Hecho el 07/10** (sin entrevista: los límites venían del modelo de datos, y el programa, de la entrevista del 07/10):
  - **`AjustesFlyer.cambiarDetalles`:**
    - el rol limpio, de hasta 60 caracteres y sin datos de contacto (`RevisionFlyer.contactos`, como el ponente);
    - los cupos desde 1, y la modalidad;
    - `null`, o un rol en blanco, quita el dato;
    - repetir lo mismo no deja rastro;
    - audita `FLYER_DETALLES` con «rol · 30 cupos · PRESENCIAL» o «quitados».
  - **La ruta:** `PUT .../flyer/detalles`, con el registro `Detalles` en el controlador, que devuelve la vista. Contrato fusionado: la ruta, `Modalidad` y los campos de la vista.
  - **La vista** (`FlyerVista`) gana `programa`, que es `evento.nombre`, y `rolPonente`, `cupos` y `modalidad`. `DatosDelFlyer.Datos` lleva ahora el programa.
  - **La huella:** `DatosDelFlyer.huellaDeLaImagen(datos, flyer)` suma a la de las filas y los días el programa, el ponente, el rol, los cupos y la modalidad. La guarda `DescargasFlyer` y la compara `ConsultaFlyer` para el aviso de datos cambiados (FR-028 ampliado). Las descargas anteriores guardaron la huella vieja, así que su flyer avisará una vez de datos cambiados: solo pasa en las bases locales, porque la 003 no está desplegada.
  - **Pruebas:**
    - `DatosDelFlyerTest` (12), con la huella de la imagen;
    - 2 casos nuevos en `FlyerAdminIT`, que suma 24: los detalles con sus 422 y el programa, y el aviso de datos cambiados por los cupos y el ponente. `/detalles` entra en la lista de escrituras de una campaña archivada (409).

    `./mvnw verify` pasa 968, con 0 fallos y las 38 de Postgres saltadas; la consola pasa 710.
  - **Comprobado contra el servidor local:**
    - guardar los tres datos (200), con el programa «Evento dirige-tu-vida», el nombre del evento local;
    - el rol con un teléfono (422);
    - quitarlos (200). La campaña de prueba quedó sin ellos.

    El flyer pinta el nombre del evento tal como está en el CRM: un evento con nombre de trabajo hay que renombrarlo antes de usar el dorado o el claro.
- [X] T058 [P] [US6] La letra del dorado (R14): **confirmar con el dueño la versión exacta y el tamaño antes de instalar** `@fontsource/playfair-display` (solo el peso 700), cargarla en `crm-ui/angular.json` como las otras y añadirla a `FUENTES` en `UI/exportar-png.ts`, para que el PNG no salga sin ella. Prueba en `UI/exportar-png.spec.ts`.

  **Hecho el 07/10.** El dueño aprobó `@fontsource/playfair-display` 5.3.0, con licencia OFL-1.1 y de la misma línea que Geist e Instrument Serif. Se carga solo el peso 700.
  - **Lo que pesa:** el paquete ocupa 1,5 MB en `node_modules`, pero la consola solo carga `700.css` (1,8 KB). Para el español el navegador baja el archivo latino (23 KB), y el latin-ext (13 KB) solo si aparece una letra que lo necesite. El lockfile solo añade este paquete.
  - **En el código:**
    - `700.css` en los estilos de `crm-ui/angular.json`;
    - `"700 16px 'Playfair Display'"` en `FUENTES`, así que la descarga la espera, con el mismo tope de 5 s.

    `svgAutonomo` ya incrustaba solo las familias que pide el SVG, así que el editorial no la lleva dentro.
  - **Pruebas:** `exportar-png.spec.ts` (10). La espera de las cuatro letras, y un caso nuevo: un SVG con Playfair la lleva dentro con sus dos subconjuntos, y sin su regla no descarga. Además el editorial no la incrusta. La consola pasa 711, y `ng build` copia los archivos del 700.
  - **Comprobado en el navegador** (servidor de la consola reiniciado por el cambio de `angular.json`):
    - `document.fonts.load` deja la Playfair Display 700 cargada, con sus 4 reglas;
    - el PNG de la campaña de prueba se descargó con su 204 y sin el aviso de letras.
- [X] T069 [US6] El cuarto diseño en el backend (R20). Va antes de T059:
  - la migración `src/main/resources/db/migration/V22__flyer_diseno_retrato.sql` amplía el CHECK `ck_flyer_version_diseno` de V21 con `RETRATO`: lo quita y lo vuelve a crear con un valor más, sin tocar datos, columnas ni otras restricciones;
  - `VersionFlyer.Diseno` gana `RETRATO`;
  - `GeneracionFlyer.ORDEN` pasa a ser la lista de cuatro piezas, cada una con su ángulo y su diseño: espejo·editorial, recupera·dorado, caso·claro y espejo·retrato. El `idPeticion` de cada pieza se deriva con el ángulo y el diseño, y `Fallida` gana `diseno`;
  - el contrato fusionado (`Diseno` con `RETRATO` y `fallidas[].diseno`) y el cliente regenerado;
  - en la consola: «Generar cuatro versiones», las cuatro parejas, `nombreDeDiseno('RETRATO')` y el aviso de la que faltó con su diseño. El flujo `e2e/maestro/07-flyer.yaml` usa el botón nuevo.

  Pruebas:
  - `MigracionDisenosYChatIT`: acepta `RETRATO`;
  - `GeneracionFlyerIT`: cuatro versiones y cuatro usos, la idempotencia y la que falta con su diseño;
  - `FlyerAdminIT`, `textos-flyer.spec.ts` y `panel-flyer.spec.ts`.

  Depende de T056.

  **Hecho el 07/10.** La entrevista de ese día, con el tercer ejemplo del dueño, decidió lo siguiente:
  - el retrato es un cuarto diseño, no reemplaza al editorial;
  - la foto va en color;
  - salen cuatro versiones al generar, la cuarta de «El espejo»;
  - el diseño se llama «retrato».

  La spec, R20, el modelo de datos, el plan, `quickstart.md` y los contratos se actualizaron en el mismo cambio.
  - **V22:** quita el CHECK `ck_flyer_version_diseno` y lo vuelve a crear con `RETRATO`. El backend local la aplicó al crear el archivo, que se escribió completo de una vez.
  - **`GeneracionFlyer`:**
    - `ORDEN` es ahora la lista de cuatro `Pieza`, cada una con su ángulo y su diseño;
    - el `idPeticion` de cada pieza se deriva con `idPeticion:ángulo:diseño`;
    - `Fallida` gana `diseno`;
    - la entrada en uso sigue el orden de las piezas.

    `Diseno.deAngulo` sigue para lo escrito a mano desde cero, así que «El espejo» va en editorial.
  - **El redactor falso** alterna dos textos de «El espejo», «Resuelves lo de todos» y «Cuidas de todos». Si no, en local las dos versiones saldrían con el mismo titular y el aviso de FR-009 saltaría en cada generación. El agente real usa temperatura 0,7, así que sus dos textos varían solos.
  - **La consola:**
    - «Generar cuatro versiones», con las cuatro parejas a la vista (`PIEZAS` sustituye a `DISENO_DE_ANGULO`);
    - `nombreDeDiseno('RETRATO')` dice «retrato»;
    - el aviso de lo que faltó nombra el diseño («El espejo · retrato»).

    El cliente se regeneró y el flujo e2e 07 usa el botón nuevo.
  - **Pruebas:**
    - `GeneracionFlyerIT` (14): cuatro versiones y cuatro usos, el reintento de la que faltó, que toma el número siguiente, y un caso nuevo, «fallan las dos de El espejo», con su diseño;
    - `FlyerAdminIT` (24);
    - `MigracionDisenosYChatIT`, que acepta `RETRATO`;
    - `RedactorFlyerTest` (8), que comprueba que el falso da dos titulares distintos;
    - `textos-flyer.spec.ts` y `panel-flyer.spec.ts`.

    `./mvnw verify` pasa 970, con 0 fallos y las 38 de Postgres saltadas; la consola pasa 711.
  - **Comprobado en el navegador**, con la campaña de prueba local:
    - la pantalla enseña las cuatro parejas;
    - «Generar cuatro versiones» dio 201 con v9 editorial, v10 dorada, v11 clara y v12 retrato;
    - sin fallidas ni titular repetido, y las dos de «El espejo» con textos distintos.

    Hasta T059 todas se ven en editorial.
- [X] T059 [US6] Los diseños en `UI/plantilla.ts` (FR-038, R14, R20): `armarFlyer` recibe el `diseno` (`editorial` por defecto, igual que hoy), y `UI/paleta.ts` gana `PALETAS`.
  - **Dorado**: como el primer ejemplo del dueño. Titular en Playfair Display con la segunda mitad en dorado; una línea dorada y la bajada; una tarjeta con iconos SVG y una fila por dato (el nombre del programa con el primer punto, la fecha y la hora, la sede y la modalidad, y los cupos); las etiquetas arriba a la derecha; el nombre y el rol de quien da la sesión; el botón relleno con su flecha; y la nota de margen al pie, entre dos líneas.
  - **Claro**: como el segundo ejemplo del dueño (07/10), en crema y terracota. Lleva, en orden:
    - la marca arriba a la izquierda;
    - el titular en Playfair marrón, con la segunda mitad en terracota;
    - la pregunta, o la bajada;
    - el bloque del programa, con la bajada o el primer punto debajo;
    - dos líneas de datos en versalitas terracota: fecha y hora; sede, modalidad, cupos y ponente;
    - el botón relleno en terracota;
    - y un velo claro sobre la foto.
  - **Retrato**: como el tercer ejemplo del dueño (07/10, R20):
    - la foto en color en una columna a la izquierda, con su encuadre;
    - a la derecha, un panel casi negro con la marca arriba, centrada, y una línea corta verde azulada;
    - el titular en Playfair marfil, con la segunda mitad en oro;
    - una línea verde azulada y la bajada;
    - el programa en una tarjeta con borde verde azulado, con el primer punto debajo;
    - la línea de datos en versalitas, como en el claro;
    - y el botón relleno en oro.

    Sin foto, el panel ocupa todo el ancho.
  - **El programa**: hasta tres líneas en el claro y el retrato, y dos en el dorado; si no cabe, se corta con «…» y la pantalla avisa (R14).

  `UI/para-plantilla.ts` pasa el rol, los cupos y la modalidad. Pruebas en `UI/plantilla.spec.ts`, por cada diseño y formato:
  - las medidas y las franjas libres de la historia;
  - ningún contacto en la imagen;
  - las filas vacías del dorado, del claro y del retrato no salen, y la fecha, la hora y la sede siempre;
  - el programa largo se corta con «…»;
  - el editorial no cambia.

  Comprobado en el navegador en los tres formatos, con y sin foto, contra los tres ejemplos del dueño. Depende de T058 y T069.

  **Hecho el 07/10.** Sin entrevista: los tres dibujos siguen R14 y R20 y los tres ejemplos del dueño. Los ejemplos se compararon a ojo y no se guardaron en el repositorio.
  - **Archivos:**
    - `armarFlyer` recibe el `diseno` como sexto parámetro y reparte a `armarEditorial`, que es la maqueta de UHGO sin tocar, y a `armarDorado`, `armarClaro` y `armarRetrato`, en `UI/diseno-dorado.ts`, `UI/diseno-claro.ts` y `UI/diseno-retrato.ts`;
    - las piezas comunes pasaron a `UI/svg-flyer.ts`: escapar, repartir, la tabla de formatos, el botón relleno y los iconos de trazo;
    - `PALETAS` lleva los colores medidos en cada ejemplo.
  - **Medidas:** los anchos de Playfair y Geist se midieron en el navegador. Las horas no se parten («9:00 a. / m.»), y las líneas de datos se cortan entre dato y dato.
  - **Cómo compone cada diseño:** de mayor a menor talla, como el editorial, y suelta primero lo menos importante: el punto, la bajada o la pregunta. El titular llega a cinco líneas, como en los ejemplos, y el aire que sobra se reparte.
  - **Lo que pinta cada diseño:** los elementos de R14 y R20, y ninguno más. El dorado lleva además la marca arriba a la izquierda, porque FR-029 la pide en todos. Ninguno de los tres pinta el antetítulo ni el pie, y el claro y el retrato tampoco las etiquetas, como en los ejemplos.
  - **El programa:**
    - en el dorado, hasta dos líneas;
    - en el claro y el retrato, hasta tres, en dos mitades por palabras, con la segunda en terracota o en oro;
    - si no cabe, se corta con «…» y la pantalla avisa, sin impedir la descarga (`programaRecortado`).
  - **Identificadores propios:** cada SVG lleva sus propios `id`. Con varias piezas en la página, un degradado repetido dejaba de pintarse si la primera estaba oculta, y eso le afectará a las miniaturas de T060.
  - **En la consola:** `UI/para-plantilla.ts` pasa el programa, el rol, los cupos y la modalidad. El panel ya compone la versión que se ve con su diseño; mientras se edita, con el de la base. Lo demás de la pantalla queda para T060.
  - **Pruebas:**
    - `plantilla.spec.ts` (33), por diseño, formato y con o sin foto: las medidas, las franjas de la historia, que nada se salga, ningún contacto, las filas vacías que no salen con la fecha, la hora y la sede siempre, las horas sin partir, el programa cortado, los `id` propios y que el editorial no cambia;
    - `panel-flyer.spec.ts`: compone en dorado con sus datos y avisa del programa largo.

    El editorial se comparó además con el del último commit en 108 combinaciones, y sale idéntico. La consola pasa 736 y `ng build` no cambia el tamaño inicial.
  - **Comprobado en el navegador**, con una página de muestras temporal (ya borrada) y con las v10 a v12 de la campaña de prueba local:
    - los cuatro diseños en los tres formatos, con foto y sin ella, frente a los tres ejemplos;
    - el PNG del retrato se descargó con su 204 y sin aviso de letras.

    La campaña de prueba quedó sin ponente ni detalles, como estaba. La foto de la campaña de prueba es un degradado: con una foto real se verá en T062.
- [X] T060 [US6] La pantalla de las cuatro (R18):
  - `FlyerService.generar` pasa a `POST .../flyer/generaciones` (`npm run -s api:gen`);
  - en `UI/panel-flyer.ts`, «Generar cuatro versiones» sin elegir ángulo, con las cuatro parejas ángulo · diseño a la vista (T069);
  - los avisos de la que faltó y del titular repetido. Si faltó alguna, «Reintentar el que faltó», que repite la petición con el mismo `idPeticion`, y «Escribir a mano» (análisis del 07/10, U2);
  - la vista previa y el PNG compuestos con el diseño de cada versión;
  - la fila de cuatro miniaturas en `UI/miniaturas-flyer.ts`, sin red, con ángulo, diseño y estado, que se abren grandes al tocarlas;
  - el historial (`UI/historial-flyer.ts`) muestra el diseño y «chat»;
  - el editor (T041) compone con el diseño de su ángulo, si es desde cero, o con el de su base.

  Pruebas en `UI/panel-flyer.spec.ts`, `UI/miniaturas-flyer.spec.ts` y `UI/historial-flyer.spec.ts`. Depende de T056 y T059.

  **Hecho el 07/10.** Sin entrevista: todo venía de R18. `FlyerService.generar` y la ruta `generaciones` ya estaban desde T056.
  - **La tanda:** el panel guarda la última generación de la visita, con su `idPeticion` y sus versiones. No sobrevive a recargar la página: para eso está el historial.
  - **El aviso** (`avisoDeTanda`) dice qué faltó, con su ángulo y su diseño, y si dos titulares salieron iguales (FR-009).
  - **Reintentar:** si faltó alguna, el aviso ofrece «Reintentar la que faltó» (o «las que faltaron») y «Escribir a mano». Reintentar repite la petición con el mismo `idPeticion`, así que el servidor solo llama por las que faltaron, y abre la nueva.
  - **`UI/miniaturas-flyer.ts`:**
    - las versiones de la tanda, compuestas en vertical con su diseño, sin red (`componerVersion`, en `para-plantilla.ts`);
    - cada una con su número, ángulo y diseño, y su estado sacado del resumen del flyer: en uso, con hallazgos o «no sirve»;
    - tocarla la abre grande, como «Abrir» en el historial, y la abierta se marca;
    - de dos en dos en el teléfono y de cuatro en fila desde 720 px.
  - **El historial** muestra el diseño («v3 · Lo que recupera · dorado») e «IA · chat» en las que salieron del chat. Sus etiquetas de estado («En uso», «Con hallazgos», «Sirve», «No sirve») no tenían estilo y ahora llevan los tonos de la consola.
  - **El editor** avisa del ángulo elegido (`anguloElegido`). Desde cero, la vista previa va en el diseño de ese ángulo (`disenoDeAngulo`, como `Diseno.deAngulo` en el servidor); corrigiendo, en el de la base.
  - **Pruebas:**
    - `miniaturas-flyer.spec.ts` (3);
    - en `panel-flyer.spec.ts`: el reintento con el mismo `idPeticion`, las miniaturas y el clic que abre, el titular repetido y la vista previa del editor por ángulo;
    - `historial-flyer.spec.ts` (el diseño y «chat»), `editor-contenido.spec.ts` (el ángulo elegido) y `textos-flyer.spec.ts`.

    La prueba de la foto en el panel esperaba dos vueltas al `FileReader` y a veces fallaba con la suite entera; ahora espera cuatro, como la del fondo. La consola pasa 745, dos veces seguidas.
  - **Comprobado en el navegador**, con la campaña de prueba local:
    - «Generar cuatro versiones» enseñó las miniaturas de v13 a v16, con la abierta marcada;
    - tocar la del retrato la abrió grande;
    - el historial muestra el diseño de cada versión;
    - a 375 px, de dos en dos y sin desplazamiento horizontal.

    Una segunda generación dejó v17 a v20 en la base local.
- [X] T061 [US6] Rol, cupos y modalidad en `UI/ajustes-flyer.ts` (FR-039), junto al ponente, con `FlyerService.detalles`: los límites a la vista, «Guardar» y el 422 del contacto en el rol. Prueba en `UI/ajustes-flyer.spec.ts`. Depende de T057 y T060.

  **Hecho el 07/10.** Sin entrevista: los límites venían de T057.
  - **`FlyerService.detalles`** manda los tres juntos a `PUT .../flyer/detalles`.
  - **El formulario**, en `AjustesFlyer`, va bajo el ponente, en la sección «Foto, fondo, días y ponente». Una nota explica que los datos son para el dorado, el claro y el retrato, que vacíos no salen y que la IA nunca los escribe.
    - **El rol**, con su contador «n / 60».
    - **Los cupos**, como número: si no es un entero desde 1, se marca y no deja guardar.
    - **La modalidad**: «Sin indicar», «Presencial» o «Virtual».
    - **«Guardar los datos»** solo se activa si algo cambió. Vacío, cada dato se manda como `null` y se quita. El 422 del rol con un contacto se dice con el motivo del servidor.
    - **Con la campaña archivada**, todo queda desactivado.
  - **Pruebas:**
    - `ajustes-flyer.spec.ts` (8): parten de lo guardado y se guardan juntos, vaciarlos los quita, los cupos inválidos no se guardan, el 422 y la archivada;
    - `flyer.service.spec.ts`, con la llamada.

    La consola pasa 748.
  - **Comprobado en el navegador**, con la campaña de prueba local:
    - guardar «Coach de alto rendimiento», 30 cupos y presencial dio 200, y la v18 dorada pintó «30 CUPOS» y «PRESENCIAL»;
    - un rol con teléfono mostró el motivo del 422;
    - vaciarlos los quitó, y la campaña quedó sin datos.
- [X] T062 [US6] El flujo `e2e/maestro/07-flyer.yaml` pasa a las cuatro versiones: generar, comprobar las cuatro miniaturas, abrir la dorada y la del retrato y descargarlas. Revisión para 40+ de las piezas nuevas a 390 y a 1280 px, en los temas claro y oscuro, como en T046. Depende de T060 y T061.

  **Hecho el 07/10.** **Historia 6 completa.**
  - **El flujo 07:**
    - genera las cuatro y espera a «Las de esta generación». Las miniaturas empujan el título de la versión fuera de la vista, y Maestro solo da por visible lo que está en pantalla;
    - comprueba las cuatro miniaturas con su diseño y la v1 en uso, y que no salta el aviso de titular repetido;
    - descarga la editorial en sus formatos;
    - abre desde su miniatura la dorada y la del retrato, descarga cada una y comprueba que no hay aviso de error ni de letras.

    El README de e2e lo dice.
  - **Corrida**, con la consola en el puerto 4300 contra el backend de siempre (entrada temporal en `launch.json`, ya retirada): pasan 00, 01, 02, 03, 04 y el 07, que tarda 1 min 54 s. El 05 falla igual que en T046 («Cambios guardados.» no aparece); es previo y ajeno al flyer.
  - **Revisión para 40+** de lo nuevo (miniaturas, aviso de la tanda, «Reintentar», historial con diseño, formulario de rol, cupos y modalidad), a 390 y 1280 px y en los temas claro y oscuro:
    - todo el texto mide 14 px o más;
    - el texto secundario pasa 7:1: 9,63:1 en oscuro y 7,58:1 en claro;
    - los controles miden 44 px a 390 px y 40 px a 1280 px, como el resto de la consola;
    - no hay desborde horizontal; las miniaturas van de dos en dos a 390 px y de cuatro en fila a 1280 px.

    Las etiquetas de estado usan los tonos globales: en claro, «En uso» da 5,65:1, «Con hallazgos» 6,06:1 y «No sirve» 6,37:1. Como en T046, cumplen el AA y no se tocan, porque son de toda la consola.
  - **En la base local**, cada corrida del 07 crea su evento y su campaña: las dos completas quedaron con tres descargas registradas cada una. La campaña de prueba quedó con v21 a v24.

**Checkpoint**: cada «Generar» da tres flyers distintos, y la historia 1 sigue funcionando.

---

## Phase 7.2: User Story 7 - Pedir cambios al agente por chat (Priority: P2)

**Goal**: un chat junto al flyer para pedir cambios de texto. Cada cambio aplicado es una versión
nueva, con las comprobaciones de siempre, y la conversación queda guardada. Ampliación del 07/10:
R17 y R18 en [research.md](research.md).

**Independent Test**: sobre una versión, pedir «el titular más corto» y comprobar la versión nueva
con el mismo ángulo y diseño, la anterior intacta y la conversación y el costo registrados. Ver la
sección 8 de [quickstart.md](quickstart.md).

- [X] T063 [P] [US7] El grafo `corregir_flyer` en `AG/agents/corregir_flyer/` (`prompts.py`, `corrector.py`, `graph.py`) y la ruta `POST /agent/corregir-flyer` en `AG/api/routes.py`, según [el contrato](contracts/agent-corregir-flyer.yaml), con el esquema en `AG/schemas.py`:
  - una salida estructurada con `tipo` (`CAMBIO`, `RESPUESTA` o `NO_PERMITIDO`), la `respuesta` para la persona y, si es un cambio, el contenido;
  - las guardas de `redactar_flyer`, **importadas y no copiadas**, con el mismo bucle de hasta dos reintentos y el techo del titular;
  - presupuesto de 45 s; nunca devuelve 500.

  Pruebas en `agent-service/tests/test_corregir_flyer.py`: cada tipo, una fecha o un contacto pedidos dan `NO_PERMITIDO`, las guardas, el titular largo y el agotado. El contrato se fusiona en `contracts/openapi-agent.yaml`, y se añade la entrada en `agent-service/docs/bitacora.md`. **Revisión de Kuchao.** Depende del contrato.

  **Hecho el 07/10.** Sin entrevista: las decisiones eran las de R17 y el contrato. Necesita la **revisión de Kuchao** en el PR (T052), como T021–T023.
  - **El paquete:** `agents/corregir_flyer/` con `prompts.py` (el `SYSTEM` de `redactar_flyer` más las reglas del chat), `corrector.py` (la salida estructurada `CorreccionModelo`) y `graph.py`.
  - **Dónde se conecta:** `registry.py`, `api/app.py`, `langgraph.json` y la ruta en `api/routes.py`. Los esquemas `CorregirFlyerRequest`, `CorregirFlyerResult` y `TipoCorreccion` van en `schemas.py`.
  - **Las barreras de `redactar_flyer`, importadas:** la comprobación de contactos, fechas, horas y sedes pasó a la función pública `guards.contacto_fecha_o_sede`, sin cambiar su comportamiento (sus 51 tests siguen igual).
  - **Sin llamar al modelo:** lo que pide la persona con un contacto, una fecha, una hora o la sede es `NO_PERMITIDO` desde el principio.
  - **Tras los reintentos,** si solo quedan faltas de ese tipo, la persona pidió eso: `NO_PERMITIDO` con explicación fija y el uso. Con otra falta, `disponible=false` y `barreras:<códigos>`.
  - **Un `CAMBIO` que no cambia nada** vuelve al modelo.
  - **El contrato** está fusionado en `contracts/openapi-agent.yaml`. La prueba de espejo compara los esquemas con el contrato general y con el fragmento de la spec.
  - **La bitácora** tiene su entrada del 07/10.
  - **Pruebas:** `tests/test_corregir_flyer.py` (23), con un modelo falso. La suite de agent-service pasa 243. No se probó contra DeepSeek: eso es T068.
- [X] T064 [US7] El puerto `CorrectorFlyer` en `J/campanas/flyer/aplicacion/` (nunca lanza: devuelve `noDisponible` con un motivo, como `RedactorFlyer`), con `CorrectorFlyerHttp` (45 s en el agente, 50 s en el CRM) y `CorrectorFlyerFalso` en `J/campanas/flyer/infraestructura/`, elegidos con `renaser.agente.modo`. El falso responde de forma determinista: un cambio, una respuesta o un `NO_PERMITIDO`, según palabras clave del mensaje, para las pruebas y el e2e. Prueba del cliente HTTP con `MockRestServiceServer`. Depende del contrato.

  **Hecho el 07/10.** Sin entrevista: venía del contrato.
  - **El puerto** `CorrectorFlyer` reutiliza los tipos de `RedactorFlyer`: el evento, los días, la marca, el borrador sin comprobar y el uso. Su `Resultado` lleva el `Tipo` (`CAMBIO`, `RESPUESTA` o `NO_PERMITIDO`), la `respuesta` y, solo con `CAMBIO`, el borrador. Sus `noDisponible` y `sinLlamada` son como los del redactor.
  - **`CorrectorFlyerHttp`:** el cuerpo con los nombres del contrato. Un `CAMBIO` sin texto o un tipo desconocido es «no disponible», con el uso que traiga. Sin conexión o con un 4xx, la petición no llegó ni gastó.
  - **`CorrectorFlyerFalso`**, determinista, sobre el texto sin tildes y con límites de palabra («ahora» no es «hora», ni «control» es «rol»):
    - si nombra fechas, horas, sedes, contactos, el diseño, la foto, el rol, los cupos o la modalidad, `NO_PERMITIDO`;
    - si es una pregunta, `RESPUESTA`;
    - si no, `CAMBIO`: alterna el titular entre dos frases fijas y deja lo demás igual.

    El uso va nulo, así que el costo sale «desconocido».
  - **`FlyersConfig`** elige uno u otro con `renaser.agente.modo`. El tiempo es el del redactor: 45 s en el agente y 50 s aquí (`redaccion-timeout-ms`).
  - **Pruebas:** `CorrectorFlyerTest` (14), con `MockRestServiceServer` para el cliente y el falso aparte. `./mvnw verify` pasa 984, con 0 fallos y las 38 de Postgres saltadas. El backend local arranca con los dos beans.
- [X] T065 [US7] `GET` y `POST .../flyer/chat` (FR-040 a FR-042, R17), con la lógica en `J/campanas/flyer/aplicacion/ChatFlyer.java`:
  1. si ya hay un mensaje con ese `idPeticion`, devuelve lo guardado sin llamar a nadie. El mensaje tiene «De 1 a 500 caracteres» y su actor;
  2. llama a `CorrectorFlyer` con la versión que se ve;
  3. si hay un `CAMBIO`, lo comprueba con `ContenidoFlyer` y lo revisa con `RevisionFlyer`;
  4. en **una sola transacción** (análisis del 07/10, I2), guarda:
     - el mensaje de la persona;
     - la versión, si hubo cambio, con origen `IA`, `desde_chat`, el ángulo y el diseño de la base, el `idPeticion` del mensaje (U3) y sin `version_base_id`;
     - la respuesta del agente, con la versión creada;
     - el uso `TEXTO_FLYER` y la auditoría `FLYER_CHAT`;
  5. si la base estaba en uso y la nueva sale sin hallazgos, la pone en uso.

  Sin agente: 503 y no se guarda nada. Archivada: 409. Contrato fusionado en el mismo cambio. Casos en `T/campanas/flyer/ChatFlyerIT.java` y `T/campanas/flyer/FlyerAdminIT.java`: cambio, cambio sobre la versión en uso, `NO_PERMITIDO`, `RESPUESTA`, cambio con una fecha que da hallazgo, repetir, 503, 422 y archivada. Depende de T055 y T064.

  **Hecho el 07/10.** Sin entrevista: todo venía de R17.
  - **`ChatFlyer.enviar`, en orden:**
    1. con un `idPeticion` repetido, devuelve la pareja guardada sin llamar a nadie;
    2. comprueba el mensaje con las reglas de `MensajeFlyer` (422) y firma con el actor, o «consola»;
    3. con la campaña archivada, 409; con una versión ajena, 404;
    4. llama a `CorrectorFlyer` fuera de cualquier transacción, con la versión que se ve, sus días, `evento.info`, la marca y el techo del titular;
    5. un `CAMBIO` se comprueba con `ContenidoFlyer`;
    6. en una sola transacción guarda el mensaje de la persona y, si hubo cambio, la versión `delChat` (origen IA, `desde_chat`, el ángulo y el diseño de la base, el `idPeticion` del mensaje y sin `version_base_id`) con su revisión. Después, la respuesta del agente con la versión creada, el uso `TEXTO_FLYER` y la auditoría `FLYER_CHAT`, sobre la campaña y con «sobre vN · TIPO · vM · en uso»;
    7. si la base estaba en uso y la nueva salió sin hallazgos, la reemplaza.
  - **Sin respuesta del agente** (o con un `CAMBIO` que no cumple FR-002), 503 y no se guarda ningún mensaje ni versión. Si la llamada llegó al agente, su uso sí se registra, con costo desconocido si no lo informó: FR-031 pide registrar cada mensaje del chat que llegó a la IA. R17 habla de no guardar los mensajes.
  - **Si el mismo envío llega dos veces a la vez**, gana el primero.
  - **Las rutas:** `GET .../flyer/chat` (la conversación) y `POST .../flyer/chat` (201 o 200, con `mensajes`, `version` y `enUso`). `ConsultaFlyer.mensajes` añade los números de la versión base y de la creada.
  - **`Acciones.FLYER_CHAT`** es nueva. El contrato está fusionado (la ruta y `MensajeFlyer`) y el cliente de la consola, regenerado.
  - **Pruebas:**
    - `ChatFlyerIT` (7), con el corrector simulado: cambio, cambio sobre la versión en uso, cambio con una fecha que da hallazgo y no reemplaza, `NO_PERMITIDO` y `RESPUESTA`, repetir, 503 (con y sin llamada, y un cambio que no cumple) y 422, 404 y archivada sin llamar;
    - `FlyerAdminIT` (26), con el falso: las rutas y la conversación en orden, los errores y el chat entre las 13 escrituras que dan 409 en una campaña archivada.

    `./mvnw verify` pasa 993, con 0 fallos y las 38 de Postgres saltadas.
  - **Comprobado contra el servidor local**, con el falso, sobre la v24 de la campaña de prueba:
    - el cambio dio 201 con la v25 en retrato, desde el chat y sin tocar la v4 en uso;
    - repetir dio 200;
    - «Pon la fecha» dio `NO_PERMITIDO` sin versión;
    - el mensaje vacío dio 422;
    - la conversación quedó con sus 4 mensajes en orden.
- [X] T066 [US7] `UI/chat-flyer.ts` (`app-chat-flyer`), integrado en `UI/panel-flyer.ts` bajo la versión abierta (R18):
  - «Sobre la vN · ángulo», la conversación con su hora y «Abrir vN» en las respuestas que crearon una;
  - el campo de hasta 500 caracteres con su contador, y el botón desactivado mientras el agente trabaja;
  - con un 503, el texto se queda con el aviso y «Corregir a mano»;
  - en una campaña archivada solo se lee;
  - tras un cambio, la pantalla abre la versión nueva y recarga el flyer.

  `FlyerService` gana `chat` y `pedirCambio`. Pruebas en `UI/chat-flyer.spec.ts` y `UI/panel-flyer.spec.ts`. Revisión para 40+ a 390 y a 1280 px. Depende de T065.

  **Hecho el 07/10.** Sin entrevista: venía de R18.
  - **`FlyerService`** gana `chat` y `pedirCambio`. El contrato daba contenido solo al 201 del `POST .../chat`, y el cliente generado devolvía `void`. Ahora el 201 y el 200 comparten el esquema `RespuestaChat`, en los dos contratos, y el cliente está regenerado.
  - **`ChatFlyer`** (`app-chat-flyer`) va bajo la tarjeta de la versión abierta:
    - dice «Sobre la vN · ángulo» y avisa de que las fechas, la sede, la foto y el diseño no se piden ahí;
    - la conversación de la campaña lleva en cada mensaje quién lo escribió (el nombre de Ajustes, o «consola»), su hora, la versión sobre la que se pidió y «Abrir vN» si creó una;
    - el campo admite hasta 500 caracteres, con su contador, que se pone en rojo al pasarse. El botón dice «El agente está trabajando…» y queda desactivado mientras tanto;
    - reintentar el mismo texto repite el `idPeticion`, y escribir otro pide uno nuevo;
    - con un 503 (`avisoDeChat`), el texto se queda escrito, con el motivo y «Corregir a mano»;
    - con la campaña archivada solo se lee.
  - **Tras un cambio**, el panel abre la versión nueva, recarga el flyer y, si reemplazó a la que estaba en uso, lo dice («La v5 pasó a estar en uso en lugar de la v1.»). «Corregir a mano» abre el editor sobre la versión abierta.
  - **Pruebas:**
    - `chat-flyer.spec.ts` (6);
    - 2 casos nuevos en `panel-flyer.spec.ts`: el cambio que abre y avisa, y «Corregir a mano». Las pruebas del panel atienden con una lista vacía la conversación que carga el chat al aparecer;
    - `flyer.service.spec.ts`, con las dos llamadas.

    La consola pasa 756. De paso se formateó `ajustes-flyer.spec.ts`, que quedó sin Prettier en T061.
  - **Comprobado en el navegador**, con la campaña de prueba local y el falso:
    - sobre la v24, «Hazlo más directo» creó y abrió la v26, y el chat pasó a decir «Sobre la v26»;
    - «Pon la fecha del evento» dio el «no se puede» sin versión.

    Faltaba el espacio entre el nombre y la hora («consola· 7 oct.»), porque Angular quita el que va entre etiquetas. Quedó arreglado.
  - **Revisión para 40+**, a 390 y 1280 px y en los temas claro y oscuro:
    - el texto mide 14 px o más y el contraste pasa de 7:1 (el más bajo, la hora en claro, 7,24:1);
    - los botones miden 44 px a 390 px y 40 px a 1280 px;
    - no hay desborde.
- [X] T067 [US7] Flujo e2e `e2e/maestro/08-flyer-chat.yaml`, con el corrector falso: pedir un cambio y ver la versión nueva, pedir una fecha y ver el «no se puede», y recargar y ver la conversación. Añadirlo a `config.yaml` y al README. Depende de T066.

  **Hecho el 07/10.** **Historia 7 completa.** La ampliación del 07/10 queda cerrada salvo T068, que necesita la clave del equipo.
  - **El flujo 08**, con el corrector falso:
    1. crea un evento y una campaña con fecha y sede, y genera las cuatro versiones;
    2. en el chat bajo la v1 en uso, pide «Haz el titular más corto»: nace la v5, se abre, reemplaza a la v1 en uso con su aviso, y el chat pasa a «Sobre la v5»;
    3. pide «Pon la fecha del evento» y ve el «no se puede», sin «Abrir v6»;
    4. vuelve a las campañas, entra otra vez al flyer y ve la conversación guardada, con «Abrir v5».
  - **Ajustes de Maestro**, apuntados en el propio flujo:
    - los textos largos se comprueban con `(?s)\\s*…`, porque llevan saltos de línea;
    - tras el cambio, la pantalla sube al título de la versión nueva, y la respuesta se busca bajando;
    - para volver se busca el «‹» subiendo rápido y con 60 s de margen. En la suite completa, subir buscando el título «Flyer» no llegaba en 20 s.
  - **Dónde queda:** en `config.yaml` y en el README.
  - **Corridas**, con la consola en el puerto 4300 (entrada temporal en `launch.json`, ya retirada):
    - el 08 pasa solo, dos veces;
    - el 07 y el 08 pasan seguidos (2 min y 1 min 50 s);
    - en la suite completa pasan 00 a 04 y el 07. El 05 falla igual que en T046, por algo previo y ajeno al flyer. El 08 falló ahí solo por la subida lenta, ya corregida, y pasó en la corrida del 07 y el 08 seguidos.

**Checkpoint**: las siete historias funcionan, cada una por su lado.

---

## Phase 8: Polish & Cross-Cutting Concerns

- [X] T045 [P] Campaña archivada (FR-035): casos en `T/campanas/flyer/FlyerAdminIT.java` que comprueban 409 en todas las rutas de escritura y que la lectura y `POST .../flyer/descargas` siguen funcionando.

  **Hecho el 06/10** (sin entrevista: FR-035 ya lo decide):
  - Un solo caso en `FlyerAdminIT` (`archivadaEnTodasLasRutas`, que suma 22). Prepara una campaña con versión en uso, una versión con hallazgo y foto, la archiva y recorre las 11 rutas de escritura: generar, a mano, valorar, en uso, descartar, días, ponente, foto, encuadre, pedir fondo y quitar fondo.
  - Todas dan 409, y el mensaje de cada fallo nombra la ruta.
  - Leer el flyer, ver una versión, ver la foto y registrar una descarga (204) siguen funcionando.
  - No hizo falta cambiar código: cada servicio ya comprobaba el archivado antes de cualquier otra cosa, salvo los 422 de forma (falta el idPeticion, escena corta), que van antes porque no dependen de la campaña.
- [X] T046 [P] Accesibilidad para 40+ en las pantallas del flyer (letra de 16 px, mínimo 14 px, contraste 7:1 y controles de 44 px), revisada a 390 y a 1280 px, y el flujo e2e `e2e/maestro/07-flyer.yaml`: generar con el redactor falso, subir la foto y descargar.

  **Hecho el 07/10**. Entrevista:
  - **Maestro no estaba instalado:** se descargó la CLI 2.11.0 (`maestro.zip`, 315 MB, de las versiones oficiales de github.com/mobile-dev-inc/maestro) y se descomprimió en `~/.maestro`, sin script de instalación. Al correr, Selenium descargó `chromedriver` 154 (11,9 MB, de Chrome for Testing) a `~/.cache/selenium`. Las dos descargas, con permiso del dueño.
  - **El e2e no sube la foto:** Maestro web no puede elegir un fichero, así que comprueba la zona de subida, como el 02 con la landing.
  - **Revisión de accesibilidad:** con un script en el navegador, sobre todo el panel salvo la imagen del flyer:
    - la letra de cada texto, con 14 px como mínimo;
    - el contraste contra el fondo real, con la opacidad de los antepasados;
    - el alto de cada control: 44 px con dedo o hasta 640 px de ancho, y 40 px con ratón.

    Se revisó a 390 y a 1280 px, en los temas claro y oscuro, y también con el editor, el «No sirve» del historial y los días abiertos.
  - **Dos fallos corregidos:**
    - los `<small>` sin tamaño propio heredaban el `smaller` del navegador y salían a 13,3 px. Ahora `small { font-size: var(--fs-xs) }` en `campanas.css`, la hoja que comparten las pantallas de campañas, así que sube también las demás de campañas;
    - el «‹» para volver medía 24 px de alto; ahora tiene un área de 44 × 44 en `UI/panel-flyer.ts`.
  - **Contraste:**
    - el texto secundario pasa 7:1 en todos los casos;
    - por debajo de 7:1 quedan solo los tokens globales con fondo de color: el botón principal (5,48:1 en oscuro y 6,70:1 en claro), las cajas de aviso (6,37:1) y la etiqueta «En uso» (5,65:1). Cumplen el AA de WCAG (4,5:1) y la regla de la consola, que pide 7:1 al texto secundario sobre la superficie. No se tocan, porque son de toda la consola.
  - **Sin desborde** horizontal a 390 px. A 1280 px el editor y la vista previa quedan lado a lado.
  - **`e2e/maestro/07-flyer.yaml`:**
    - crea un evento y una campaña con fecha y sede, y entra a su flyer;
    - genera con el redactor falso, y la v1 entra en uso;
    - cambia de formato y descarga el PNG, esperando a que acabe y sin aviso de error;
    - comprueba el historial, la zona de la foto y el aviso de fondo apagado.

    Añadido a `config.yaml` y al README.
  - **Arreglo en `e2e/maestro/comun/entrar.yaml`:** el toque opcional `.*Entrar.*` caía en el título «Entrar al panel», y ningún flujo pasaba del login. Ahora casa solo con el texto del botón.
  - **Corrida de la suite**, con la consola en el puerto 4300 contra el backend de siempre (un momento en `launch.json`, que quedó como estaba):
    - pasan 00, 01, 02, 03, 04 y el 07 nuevo (1 min 6 s);
    - **falla el 05** («Plantilla en un paso del flujo»): tras «Guardar» no aparece «Cambios guardados.». Falla igual corrido solo, y esta rama no tocó eventos ni plantillas: es un fallo previo, ajeno al flyer, y queda propuesto aparte.

    En la base local, el flyer de la campaña del 07 quedó con la descarga registrada.
  - **Pruebas:** la consola pasa 708.
- [X] T047 [P] Documentación: una sección «Flyer» en `J/campanas/README.md`, con los tres diseños y el chat de la ampliación, y la entrada de esta sesión en `agent-service/docs/bitacora.md`, que la constitución exige al cerrar cada sesión de agent-service. *(La entrada de la bitácora ya se añadió con T021–T023, el 06/10: falta el README.)*

  **Hecho el 07/10.**
  - **La sección «Flyer» de `J/campanas/README.md`:**
    - qué es y dónde vive, con sus tablas V20 a V22;
    - las versiones y quién las pone en uso, y la generación de cuatro a la vez;
    - los cuatro diseños, la revisión, el chat y el costo;
    - los tres puertos con su real y su falso, y los interruptores `renaser.campanas.flyers.*`.

    La introducción la enlaza, y «Qué NO hace» gana dos puntos: el flyer no se publica, y la IA no escribe los datos.
  - **La bitácora de agent-service** ya tiene sus entradas del 06/10 (el redactor, T021–T023) y del 07/10 (el chat, T063).
- [X] T048 [P] Enmienda PATCH de `.specify/memory/constitution.md`, en un PR aparte: Java 25 en vez de 21, y el reparto del equipo del 01/10 (R13).

  **Hecho el 12/10.** Fusionada en `main` con el PR #2 (constitución 1.0.1). No despliega: solo cambia un `.md`.
- [X] T049 Correr `./mvnw verify`, `npm --prefix crm-ui test` y `cd agent-service && uv run pytest`: los tres en verde.

  **Hecho el 07/10**, sobre `e0c0dd3` más la documentación de T047. Los tres en verde:
  - `./mvnw verify`: 993 pruebas, 0 fallos y 38 saltadas, contadas solo de los informes de esta corrida;
  - `npm --prefix crm-ui test`: 756;
  - `uv run pytest` en agent-service: 243.

  Las 38 saltadas son las pruebas con `@PostgresDisponible`. En local se corren con `DATABASE_URL` apuntando a nada, porque usan la base de desarrollo (localhost:5434) y la borran. El CI tampoco las corre: no levanta Postgres. Para correrlas hay que respaldar la base local antes, o levantar otra.
- [X] T050 Recorrer `specs/Draft/003-flyers-de-campana/quickstart.md` de punta a punta, con las secciones 7 y 8 de la ampliación, y anotar los resultados.

  **Hecho el 07/10**, en local, con el redactor, el corrector y el generador de fondos falsos.
  - **Montaje:**
    - un evento «Quickstart 003» con sus campañas creadas por la API: la completa (sábado 17, de 17:00 a 21:00, Auditorio Umacollo), la incompleta (sin sede), la de varios días (jueves 15 y viernes 16 en el Hotel Libertador, y un domingo 4 ya pasado) y otra de dos días con sedes distintas;
    - las imágenes, generadas en el navegador: un JPEG de 2,9 MB, uno de 800 × 600, uno de 8,9 MB y un PDF con nombre `.jpg`. Se subieron por el campo de la pantalla.
  - **Lo que da lo esperado:**
    - **Sección 1:**
      - v1 a v4 con su ángulo y su diseño, la v1 en uso, y los datos «sábado 17 de octubre», «5:00 p. m.» y la sede;
      - la petición repetida da 200 con las mismas cuatro, sin usos nuevos;
      - la incompleta da 422 «le falta: sede»;
      - «El caso» sale con `sinCaso` (el evento no tiene información) y el costo, «desconocido (4 usos…)».
    - **Sección 2:**
      - la grande se sube (200) y la PDF da 415 con su aviso;
      - la enorme la frena la pantalla, y el servidor solo da 413; la foto anterior no cambia;
      - la pequeña sube con el aviso de que puede verse borrosa;
      - encuadrar solo manda `PUT .../foto/foco`;
      - los tres PNG miden 1080 × 1350, 1080 × 1080 y 1080 × 1920;
      - repetir el registro con el mismo `idPeticion` da dos 204 y una sola auditoría.
    - **Sección 3:**
      - marcar «no sirve» la que está en uso la saca de uso;
      - poner en uso una «no sirve» da 409, y su botón del historial sale desactivado;
      - hay siempre una sola en uso y no se pierde ninguna.
    - **Sección 4:**
      - la corrección nace como `PERSONA` y la errata en la versión en uso la reemplaza;
      - sin cambios da 422, y con 46 caracteres, 422 con el campo `titular`;
      - «domingo 18» deja `FECHA_FUERA_DEL_EVENTO`, y ponerla en uso o descargarla da 409;
      - descartar sin motivo da 422, y con motivo desbloquea y audita el actor y el motivo;
      - el teléfono da `CONTACTO_EN_IMAGEN`.
    - **Sección 5:**
      - dos fondos a la vez dan 201 y 409, con un solo uso `FONDO_FLYER` de costo nulo;
      - el fondo se ve, la foto subida encima manda, y quitar el fondo sin foto deja el texto.
    - **Sección 6:**
      - a las 18:00 salen el aviso de datos cambiados y «6:00 p. m.»;
      - con dos sedes, `diasNoCaben`;
      - la de varios días anuncia jueves y viernes y marca el domingo como terminado;
      - limitar al otro día abre un hallazgo en la versión que nombra el «jueves 15», y volver a todos lo cierra firmado por «sistema»;
      - el ponente con teléfono da 422, y un solo día muestra solo ese día;
      - archivada, desaparece «Generar», el chat solo se lee, y generar y chatear dan 409, mientras una versión sin hallazgos se sigue descargando (204).
    - **Sección 7:**
      - la dorada y la del retrato llevan la foto, Playfair y los datos del dorado, y salen en sus tres medidas sin aviso de letras;
      - el rol con teléfono da 422, y sin cupos su fila no sale.
    - **Sección 8:**
      - sobre la v14 en uso, el cambio crea la v17 del chat, con el ángulo y el diseño de la base, en uso en su lugar;
      - la fecha da `NO_PERMITIDO` y la pregunta, `RESPUESTA`;
      - la conversación guarda las tres parejas.
    - **Con el agente apagado** (el backend apuntando a un puerto sin nada):
      - generar avisa «no se pudo conectar con la IA» con «Escribir a mano»;
      - en el chat, el pedido se queda escrito con «Corregir a mano», sin mensajes ni usos nuevos.
  - **Lo que no se pudo hacer en el navegador del panel, y qué lo cubre:**
    - el clic que llega mientras se genera, porque el falso responde al instante: `GeneracionFlyerIT.enCurso`;
    - que la generación siguiente lleve la «no sirve» en la petición, porque el falso no la lee: `GeneracionFlyerIT.anterioresYNoSirve`;
    - bloquear los `.woff2`: el test «sin letras no descarga» de `exportar-png.spec.ts`;
    - `file` sobre `~/Descargas`, porque este navegador no guarda ahí: las medidas se leyeron de los PNG en la página.
  - **Corrección de la guía:** el aviso de la campaña incompleta dice «Para generar falta la sede en la campaña.», no «Falta: sede».

    Las entradas temporales de `launch.json` (el agente apagado y el fondo encendido) ya están retiradas, y el backend corre otra vez normal. Los datos «Quickstart 003» quedan en la base local.
- [X] T054 [P] Evaluar **SC-003** con el modelo real, **con permiso del dueño para usar la clave del equipo** (G1 del análisis del 07/10):
  - 20 generaciones con «El caso» en `agent-service/evals/`: la mitad sobre campañas con un caso verificable en `evento.info` y la otra mitad sin ninguno;
  - se cuentan los testimonios y las cifras que no estén en la información, el criterio pide 0, y cuántas pasan a la primera, tras corregir y como «no disponible»;
  - los resultados se anotan en `agent-service/docs/bitacora.md`. Cuesta unos céntimos de DeepSeek.

  **Hecho el 07/10**, con permiso del dueño, mediante `agent-service/evals/flyer.py caso`. **SC-003 se cumple:** ninguna cifra ni testimonio fuera de la información.
  - Salieron 17 de 20: 5 a la primera y 12 tras corregir.
  - Las 3 sin texto: una por respuestas sin la salida estructurada y dos por tiempo agotado.
  - `sinCaso` va bien marcado en las 17.

  El detalle y lo que se vio, en la bitácora del 07/10 (tarde).

- [X] T068 [P] Evaluar **SC-012** con el modelo real, **con permiso del dueño para usar la clave del equipo**: 20 cambios pedidos por chat sobre versiones reales. Anotar cuántos conservan el ángulo y el diseño y cumplen FR-002 y FR-029 (tiene que ser el 100 %), y cuántos aplican lo pedido según quien lo pidió (al menos 8 de cada 10). Depende de T063 y T065.

  **Hecho el 07/10**, con permiso del dueño, mediante `agent-service/evals/flyer.py chat`.
  - **Resultado:** 18 cambios y 2 respuestas razonables. Los 18 cumplen FR-002 y FR-029, y a ojo conservan el ángulo; el diseño lo copia el CRM.
  - **«Aplica lo pedido»**, con el juicio provisional del agente: 14 de 18 (78 %), con 2 a medias y 2 no. **Queda por debajo del 80 % hasta que lo juzgue el dueño**, como pide SC-012.
  - **Problemas:** la respuesta a veces dice más de lo que cambió, y los pedidos de tono se quedan cortos. Su backlog está en la bitácora del 07/10 (tarde).
  - **Juicio del dueño (12/10):** sale así. Acepta el 78 % aunque quede por debajo del 80 % de SC-012, porque los fallos son de tono y no de contenido: los 18 cumplen FR-002 y FR-029. Las dos mejoras pasan al backlog de `corregir_flyer`: que la respuesta cuente solo los campos que cambiaron de verdad y que los pedidos de tono puedan tocar más de una frase.

---

## Phase 9: Despliegue

**Purpose**: las dos condiciones del Constitution Check, y comprobar que llegó bien.

- [X] T051 **Respaldo de la base antes de V20, V21 y V22**, la primera tarea de despliegue y condición del Constitution Check. Es el procedimiento de `docs/PENDIENTES-campanas-fechas-plantillas.md`. Entrar por SSM, porque el SSH no responde: `aws ssm start-session --profile prod --target i-07b52f26e9f7fc4cb`. Después: `sudo -i; cd /home/ec2-user/renaser && mkdir -p respaldos` y `docker compose exec -T db pg_dump -U renaser renaser | gzip > respaldos/antes-de-v20-$(date -u +%Y%m%dT%H%M%SZ).sql.gz`. Comprobar que el archivo existe y no está vacío. `deploy/respaldo.sh` no sirve todavía, porque necesita `CUBO_RESPALDO` y el cron a S3 sigue pendiente (punto 0.2 de `docs/20-plan-mejora-crm-y-landings.md`). **Sin este respaldo no se fusiona.**

  **Hecho el 12/10** por el dueño, por SSM: `respaldos/antes-de-v21-v23-flyers-20261012T144642Z.sql.gz` (256 927 bytes). Producción estaba en Flyway 20 (Redes sociales); las del flyer son ahora V21, V22 y V23.
- [X] T052 Abrir el PR de `003-flyers-de-campana` con la revisión de Kuchao para todo lo que toca `agent-service/`, la otra condición del Constitution Check. No fusionar el día de un evento: el despliegue a `main` es automático.

  **Hecho el 12/10.** PR #1 revisado por Kuchao (`ricardoIsmael`), que lo fusionó él mismo en `main` (squash, 17e9496) a las 14:44 UTC. La aprobación se dio fuera de GitHub: el PR no tiene ninguna revisión registrada. Sin evento esa semana. El respaldo de T051 (14:46) es anterior a la actualización de la instancia (14:48), así que vale.
- [X] T053 Tras el despliegue:
  - `select max(version::int) from crm.flyway_schema_history` tiene que dar 23: V20 es la de Redes sociales (006), que entró antes en main, y las del flyer pasaron a V21, V22 y V23 (10/10);
  - `RENASER_FLYERS_FONDOS_IA` sigue en `false` y `RENASER_FLYERS_FONDOS_API_KEY` sigue sin poner, mientras el dueño no decida otra cosa;
  - `GET /api/admin/campanas/{id}/flyer` sin clave da 401;
  - el agente desplegado responde `POST /agent/redactar-flyer`: el flujo `desplegar.yml` lo actualiza en el mismo despliegue (análisis del 07/10).


  **Hecho el 12/10.** Despliegue `desplegar` 38265076832 correcto; comprobado por SSM y desde fuera, solo leyendo:
  - Flyway: V20 (redes), V21, V22 y V23, las cuatro con éxito;
  - `RENASER_AGENTE_MODO=http`; `RENASER_FLYERS_FONDOS_IA` sin poner (vale `false` por defecto) y ninguna `RENASER_FLYERS_FONDOS_API_KEY`;
  - sin clave, `GET /api/admin/campanas/{id}/flyer` da 401; `/actuator/health` da 200 con la base `UP`;
  - el agente desplegado (`renaser-agent:17e9496c2776`, sano) publica `/agent/redactar-flyer` y `/agent/corregir-flyer`.
---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (1)**: sin dependencias.
- **Foundational (2)**: depende de Setup. Su parte de backend (T004–T014) va antes que cualquier historia; la de la consola (T015–T017) va con las vistas, en el paso 8 del «Orden acordado» (análisis del 07/10).
- **US1 (3)**: depende de la fase 2.
- **US2 (4)**: depende de la fase 2. Para descargar necesita una versión, que le da la US1 (o la US4).
- **US3 (5)** y **US4 (6)**: dependen de la US1.
- **US5 (7)**: depende de la US2, porque usa su pantalla de foto.
- **US6 (7.1)**: depende de la US1 (cambia su generación) y de las vistas del paso 8. T055 va primero, porque la US7 también lo necesita.
- **US7 (7.2)**: depende de T055, de la US4 (reutiliza el camino de `CorreccionFlyer`) y de la US3 (abre versiones del historial). El agente (T063) solo depende de su contrato.
- **Polish (8)**: depende de las historias que se vayan a entregar.
- **Despliegue (9)**: depende de Polish. T051 va siempre primero.

### User Story Dependencies

```text
Fase 2 ──► US1 ──┬──► US2 ──► US5
                 ├──► US3 ──┐
                 ├──► US4 ──┴──► US7 (chat; necesita T055)
                 └──► US6 (tres diseños; T055 primero)
```

### Within Each User Story

- La prueba va en la misma tarea que la pieza, y se cierra en verde.
- Entidades antes que servicios, servicios antes que rutas, y rutas antes que la consola.
- El agente solo depende del contrato, así que avanza en paralelo con el backend.

### Parallel Opportunities

- **Setup**: T001, T002 y T003, los tres a la vez.
- **Foundational**: tras T004, T008–T011 a la vez; T005, T006, T007, T012, T015 y T016 desde el principio.
- **US1**: el agente (T018–T023) y el backend (T024–T026) a la vez; la consola (T029) espera a T028. *(Al 07/10, el backend y el agente están hechos.)*
- **US2**: el backend (T030–T033) y la consola (T034 y T035) a la vez. *(Al 07/10, el backend está hecho.)*
- **Paso 8 (vistas)**: T015 y T016 a la vez; después T017, y desde ahí T029, T034 y T035 en paralelo.
- **Entre historias**: con la US1 terminada, la US3 y la US4 pueden ir en paralelo.
- **Ampliación**: tras T055, T056, T057 y T058 a la vez, y el agente (T063) desde el principio. Después T069 → T059 → T060 → T061 → T062 para la US6, y T064 → T065 → T066 → T067 para la US7.

Las tareas que tocan `FlyerAdminController.java` no llevan [P] entre sí: es el mismo archivo.

---

## Parallel Example: User Story 1

```bash
# El agente, el backend y la consola, cada uno por su lado:
Task: "T018 RedactarFlyerRequest y RedactarFlyerResult en AG/schemas.py"
Task: "T019 prompts.py con la voz y los tres ángulos"
Task: "T020 guards.py con su prueba"
Task: "T024 RedactorFlyer, Http y Falso en J/campanas/flyer/infraestructura/"
Task: "T025 RevisionFlyer con su prueba"
Task: "T026 CostoIa con su prueba"
```

## Parallel Example: User Story 2

```bash
Task: "T030 FotoFlyer con su prueba"
Task: "T034 exportar-png.ts con su prueba"
Task: "T035 foto-flyer.ts con su prueba"
```

---

## Implementation Strategy

### MVP: historias 1 y 2

El MVP sigue siendo generar y descargar (US1 y US2), pero desde el 06/10 se construye en el
«Orden acordado» del principio: **primero todo el backend y después las vistas**.

1. Pasos 1 a 3: la base y el backend de US1 y US2. Cada tarea se prueba con sus pruebas de
   integración y, en local, con `curl` sobre la campaña de prueba.
2. Pasos 4 a 7: el backend de US3, US4 y US5, la campaña archivada y el agente real.
3. Paso 8: las vistas. Con las de US1 y US2 (T015–T017, T029, T034–T036), **parar y validar** con
   las secciones 1 y 2 de [quickstart.md](quickstart.md).
4. Paso 8b, la ampliación del 07/10: la US6 (cuatro versiones con su diseño) y la US7 (chat). Al
   cerrarla, **parar y validar** con las secciones 7 y 8 de [quickstart.md](quickstart.md).
5. Paso 9: el cierre y la salida a producción, con T051 (el respaldo antes de V20, V21 y V22) siempre
   primero.

### Incremental Delivery

1. El backend, por pasos (1 a 7): cada paso cierra con sus pruebas en verde y probado en local.
2. Las vistas (paso 8): US1 y US2 primero, que son el primer flyer descargable; después US3, US4 y
   US5. El fondo sigue apagado en producción hasta que se decida encenderlo.

Cada incremento se valida con su sección de la guía antes de seguir.

### Una tarea a la vez

La constitución y `docs/07` piden **implementar tarea a tarea, revisando cada una**, y no dejar que
`/speckit-implement` corra todo de una vez.

---

## Notes

- Una tarea marcada [P] toca otro archivo y no depende de nada pendiente.
- Commits en Conventional Commits y **sin líneas de atribución**, como manda la constitución.
- Cada historia se puede probar por su cuenta; los checkpoints son el sitio para parar a validar.
- Nada de esto se despliega el día de un evento.
