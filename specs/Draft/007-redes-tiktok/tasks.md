---

description: "Tareas de implementación: TikTok en Redes sociales"
---

# Tasks: TikTok en Redes sociales

**Input**: los documentos de diseño de `/specs/Draft/007-redes-tiktok/`.

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts), [quickstart.md](quickstart.md)

**Tests**: se escriben **junto a cada pieza, en la misma tarea**, porque la constitución no deja
publicar si falla `./mvnw verify` o `ng test`.

**Organization**: primero lo que hace el dueño en el portal y el sondeo real; después lo común;
después una fase por historia (US1 conectar, US2 Resumen, US3 Contenido); al final el pulido, la
revisión visual y la fusión. Se trabaja **una tarea a la vez**: entrevista, implementación,
verificación y revisión.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: se puede hacer en paralelo, porque toca otro archivo y no depende de ninguna tarea
  pendiente.
- **[Story]**: la historia a la que pertenece, de US1 a US3.

## Rutas

| Abreviatura | Ruta |
|---|---|
| `J/` | `src/main/java/com/renaser/crm/renaser_crm/` |
| `T/` | `src/test/java/com/renaser/crm/renaser_crm/` |
| `UI/` | `crm-ui/src/app/` |
| `MIG/` | `src/main/resources/db/migration/` |

**Reglas que valen para todas las tareas:**

- **Contrato**: cada ruta nueva se fusiona en `contracts/openapi-crm.yaml` en la misma tarea, desde
  [contracts/redes-tiktok-api.yaml](contracts/redes-tiktok-api.yaml).
- **Ningún secreto** (clave de cliente, secreto de la app, código, permisos, clave de cifrado, el
  `open_id` real) va a un archivo del repositorio, a una prueba, a un registro, a una incidencia ni al
  chat. Las pruebas usan valores inventados: `CLIENTE-DE-PRUEBA`, `SECRETO-DE-PRUEBA-123`,
  `ACCESO-DE-PRUEBA-456`, `RENOVACION-DE-PRUEBA-789`, `CODIGO-DE-PRUEBA` y una clave de cifrado
  generada en la propia prueba.
- **Solo los cinco destinos** de `EndpointTiktok` (research R1). Toda prueba con un TikTok simulado
  comprueba el método y la URL de cada petición.
- **Ninguna cifra inventada**: lo que TikTok no da no viene en el JSON o sale «No disponible»; nunca 0.
- **Lo que no se toca**: `whatsapp/` (de Edson), `agent-service/`, `deploy/Caddyfile`,
  `deploy/actualizar-desde-ecr.sh` y lo de Instagram de la 006.
- **Git lo hace Andy**: ninguna tarea hace commits, ramas ni PR.
- **Antes de correr pruebas con `@PostgresDisponible`**, respaldar la base local: la vacían.
- **V27 no se aplica a una base compartida** con otra rama mientras la migración no esté cerrada.
- **Dónde van las pruebas**: `T/redes/` es la raíz; cada prueba va en el subpaquete de su clase
  (`aplicacion/`, `infraestructura/`), como las de la 006.
- **Tareas sin [P] entre sí**: las que tocan `J/redes/aplicacion/ConexionesTiktok.java`,
  `J/redes/web/TiktokAdminController.java`, `UI/features/redes/redes-page.ts` o
  `UI/core/redes/tiktok-api.ts`, porque comparten archivo.

## Resumen de fases

| Fase | Tareas | Finalidad |
|---|---|---|
| 1. El dueño en el portal y el sondeo real | T001–T009 | Terminar la app en Sandbox y confirmar con llamadas reales lo que la documentación no dice (V1–V9) |
| 2. Foundational | T010–T022 | Configuración, migración, cifrado, puertos, cliente HTTP cerrado, falso, errores y la API de la consola |
| 3. US1 Conectar la cuenta (P1) 🎯 MVP | T023–T034 | `state`, conexión, renovación, vuelta pública, selector y pantallas de conexión, páginas legales |
| 4. US2 Resumen (P1) | T035–T042 | Foto diaria, caché, cuentas del periodo, gráfica con huecos y la pestaña |
| 5. US3 Contenido (P2) | T043–T046 | Los vídeos por vistas con las vistas ganadas |
| 6. Polish | T047–T053 | Secretos, e2e, documentación, todas las pruebas y la revisión visual final |
| 7. Fusión y despliegue | T054–T058 | Número de la migración, fusión con la 008, respaldo, variables y validación real |

---

## Phase 1: El dueño en el portal y el sondeo real (bloquea la interpretación de respuestas)

**Purpose**: research R0. T001 y T002 los hace **el dueño en el navegador**; T003–T008, el dueño (o
Andy con él) **en su terminal**, como dice [quickstart.md §1](quickstart.md#1-sondeo-con-la-app-en-sandbox).
Los secretos entran con `read -rs` y pasan a `curl` por la entrada estándar (`curl -K -`); **nunca se
imprimen ni se pegan en el chat**. Cada resultado se apunta en la tabla «Resultados de las llamadas
reales» de `specs/Draft/007-redes-tiktok/research.md`, **solo con lo que se vio**.

**Sobre «solo lectura»**: `GET /v2/user/info/` es la única lectura con GET. `POST /v2/video/list/` es
una lectura que TikTok hace por POST, y canjear, renovar y retirar son POST a `/v2/oauth/…`, que solo
tocan el permiso del CRM. **Nada escribe en la cuenta.**

**⚠️ CRITICAL**: T017 (el traductor real) no empieza hasta que T009 esté cerrada. Las demás tareas de
la fase 2 sí pueden avanzar antes.

- [ ] T001 **El dueño termina la app en el portal** (V1): en «Renaser CRM Sandbox», dejar **solo
  Login Kit** con **solo** `user.info.basic`, `user.info.profile`, `user.info.stats` y `video.list`;
  plataforma Web; Redirect URI `https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback`;
  categoría Business; sitio `https://crm.23-21-173-90.sslip.io`; términos y privacidad
  (`/terminos`, `/privacidad`); y la descripción de la spec (sesión del 13/10). Apuntar en
  `specs/Draft/007-redes-tiktok/research.md` (V1) si `video.list` se pudo marcar con Login Kit y si el portal
  pidió algo más para la URI (verificación, prefijo). **Sin** la clave de cliente ni el secreto.
- [ ] T002 **El dueño añade el usuario de prueba** (V2): @centrorenaser_oficial como «target user» del
  Sandbox; esa cuenta inicia sesión y acepta los términos de desarrollador. Apuntar en
  `specs/Draft/007-redes-tiktok/research.md` (V2) que quedó aceptada y cuántos usuarios admite el Sandbox.
- [ ] T003 **Autorizar en una ventana privada** (V3, quickstart §1.2–1.3): meter la clave de cliente y
  el secreto con `read -rs`, abrir la URL de autorización, aceptar con la cuenta del centro y meter la
  URL de vuelta (que dará 404 en producción, como se espera) con `read -rs`. Apuntar en
  `specs/Draft/007-redes-tiktok/research.md` (V3): si funcionó sin PKCE, si el `state` coincide y qué
  `scopes` trajo.
- [ ] T004 **Canjear el código** (V4, quickstart §1.4): apuntar en
  `specs/Draft/007-redes-tiktok/research.md` `expires_in`, `refresh_expires_in`, `scope`, `token_type` y si
  vino `open_id` (no su valor).
- [ ] T005 **Leer el perfil: ¿datos reales en Sandbox?** (V5, quickstart §1.5): `GET /v2/user/info/`
  con todos los campos de los cuatro permisos. Apuntar en `specs/Draft/007-redes-tiktok/research.md` qué
  campos llegan y si `follower_count`, `likes_count` y `video_count` coinciden con la app (unos 67 500
  seguidores y unos 811 vídeos), son ficticios o cero.
- [ ] T006 **Leer los vídeos** (V6, quickstart §1.6): dos páginas de `POST /v2/video/list/` con
  `max_count=20`. Apuntar en `specs/Draft/007-redes-tiktok/research.md` si son los vídeos reales, el orden,
  la forma de `cursor` y `has_more`, y qué campos faltan (sobre todo `view_count`).
- [ ] T007 **Renovar y un permiso inválido** (V7 y V8, quickstart §1.7): apuntar en
  `specs/Draft/007-redes-tiktok/research.md` si el permiso de renovación cambió, los nuevos `expires_in` y
  `refresh_expires_in`, y el estado HTTP y `error.code` con un permiso inválido.
- [ ] T008 **Retirar el permiso de prueba y limpiar** (V9, quickstart §1.8): apuntar en
  `specs/Draft/007-redes-tiktok/research.md` la respuesta de `/v2/oauth/revoke/` y hacer `unset` de todas
  las variables `TT_*`.
- [ ] T009 **Cerrar el sondeo**: con la tabla completa, corregir lo que no coincida en
  `specs/Draft/007-redes-tiktok/data-model.md`, `contracts/redes-tiktok-api.yaml` y `research.md` (R2, R3,
  R8, R9, R11). **Puerta con el dueño**: si V5 o V6 dicen que el Sandbox no da datos reales, el dueño
  decide entre pedir la revisión de TikTok o parar la 007 (research R11); si V1 dice que `video.list`
  no está, la historia 3 se quita del alcance.

**Checkpoint**: se sabe qué devuelve TikTok de verdad en Sandbox.

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: lo común a las tres historias. **⚠️ Ninguna historia empieza sin esta fase.**

- [X] T010 `TiktokProperties` en `J/redes/TiktokProperties.java` (`@ConfigurationProperties`
  `renaser.redes.tiktok`, data-model §7): `modo` (`apagado` por defecto desde el 13/10, `tiktok`, `fake`),
  `client-key`, `client-secret`, `redirect-uri` (por defecto
  `https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback`), `clave-cifrado`, `foto-cron`
  (`0 0 6-23 * * *`), `videos-maximos` (40) y los dos tiempos de espera; `appLista()` exige los
  cuatro valores y una dirección de vuelta «absoluta, `https`, sin `?` ni `#`, de menos de 512
  caracteres»; `toString()` enmascara `client-secret` y `clave-cifrado`. Añadir el bloque a
  `src/main/resources/application.yaml` (variables `RENASER_REDES_TIKTOK_*`),
  `src/main/resources/application-dev.yaml` (`modo: fake`) y
  `src/test/resources/application-test.yaml` (`modo: fake`, `foto-cron: "-"`). Prueba
  `T/redes/TiktokPropertiesTest.java`.
  **Hecho el 13/10**: el modo por defecto es `apagado` (decisión del coordinador del 13/10; `fake` solo en dev y pruebas); un modo mal escrito cuenta como `apagado`; los vacíos de compose valen como ausentes; `appLista()` también exige que la clave de cifrado sean 32 bytes; `queFalta()` y `rutaDeVuelta()` para T019 y T028.
- [X] T011 Migración `MIG/V27__redes_tiktok.sql` (**número provisional**, cabecera que lo diga) con
  las cuatro tablas de data-model §1–§4: `ck_redes_tiktok_conexion_estado` («`ACTIVA`, `RECONECTAR` o
  `DESCONECTADA`»), `ck_redes_tiktok_conexion_permisos_borrados` y la regla «como mucho una no
  desconectada» con la forma que funcione en H2 y en PostgreSQL (data-model §1). Prueba
  `T/redes/MigracionTiktokIT.java` (H2): las tablas, los dos CHECK y que una segunda conexión vigente
  falla.
  **Hecho el 13/10**: «una sola no desconectada» con `vigente` + `UNIQUE (vigente)` y un CHECK que la ata al estado (con `vigente IS NOT NULL` explícito, porque un CHECK que da NULL pasa). Las cuatro tablas, añadidas a `PruebaDeIntegracion.TABLAS`. Sin prueba `@PostgresDisponible` (vaciaría la base local).
- [X] T012 [P] Entidades y repositorios en `J/redes/dominio/`: `TiktokConexion` (sin los permisos
  cifrados en `toString()`), `TiktokVideo`, `TiktokFotoCuenta` y `TiktokFotoVideo` con sus
  repositorios (la conexión vigente, la foto de un día, la primera foto desde una fecha, la serie de
  un periodo). Ampliar `T/redes/MigracionTiktokIT.java` con un guardado y una lectura de cada una.
  **Hecho el 13/10**: claves compuestas con `@IdClass`; las transiciones de data-model §1 en `TiktokConexion`; `toString()` sin permisos ni `open_id`. `MigracionTiktokIT` comprueba además que en la fila los permisos solo están cifrados.
- [X] T013 [P] `CifradoDeTokens` en `J/redes/aplicacion/CifradoDeTokens.java` (research R4):
  AES-256-GCM, IV de 12 bytes aleatorio, etiqueta de 128 bits, AAD = `open_id`, formato
  `v1:<base64>`; clave de 32 bytes en base64 o error de configuración. Prueba
  `T/redes/CifradoDeTokensTest.java`: ida y vuelta, IV distinto, otra AAD u otra clave fallan con una
  excepción propia sin el valor.
  **Hecho el 13/10**: prueba en `T/redes/aplicacion/`; `CifradoDeTokens.temporal()` para el modo fake sin clave.
- [X] T014 [P] Puertos y tipos en `J/redes/aplicacion/`: `AutorizacionTiktok` (URL, canjear,
  renovar, retirar), `LectorTiktok` (perfil, página de vídeos), `TiposTiktok` (`PerfilTiktok`,
  `VideoTiktok`, `PaginaVideos`, `TokensTiktok` con `toString()` enmascarado; data-model §6) y
  `FalloTiktok` (`SinApp`, `SinConexion`, `Reconectar`, `NoDisponible`, `LimiteDeLlamadas`).
  **Hecho el 13/10**: `FalloTiktok` lleva aparte `codigoTiktok` y `logId` (registrables, nunca en la respuesta); `access_token_invalid` es `Reconectar` y quien llama renueva una vez. `EstadoVuelta` queda para T023. Prueba `T/redes/aplicacion/TiposTiktokTest.java`.
- [X] T015 `EndpointTiktok` y `ClienteTiktok` en `J/redes/infraestructura/` (research R1): los cinco
  destinos y solo ellos; formularios `application/x-www-form-urlencoded` para `/v2/oauth/*`, el
  permiso en `Authorization: Bearer` (nunca en la URL), lectura del sobre `error.code` /
  `error.log_id`, un reintento a los 2 s con 429 o 5xx, y registros con solo `code` y `log_id`.
  Prueba `T/redes/ClienteTiktokTest.java` con `MockRestServiceServer` y `OutputCaptureExtension`:
  método y URL de cada destino, el secreto solo en el cuerpo, el permiso solo en la cabecera, los
  errores de TikTok, el reintento y ningún secreto en los registros.
  **Hecho el 13/10**: errores de `/v2/oauth/*` planos y de las lecturas en sobre (`code = ok` es éxito), según la documentación hasta el sondeo (V8); 401 o `access_token_invalid`, `scope_not_authorized`, `scope_permission_missed`, `invalid_grant` → `Reconectar`; códigos y `log_id` con forma rara salen como `(otro)`. El canje del código **no se reintenta** (el código es de un solo uso; decisión del 13/10); la renovación y las lecturas, una vez con 429 o 5xx. Prueba en `T/redes/infraestructura/`.
- [X] T016 [P] `T/redes/SoloLecturaTiktokTest.java` (ArchUnit): en `..redes..`, solo `ClienteTiktok`
  (y `LectorInstagramMeta` de la 006, hasta fusionar con la 008) tocan un cliente HTTP.
  **Hecho el 13/10**: permite también `RedesConfig` (arma el `RestClient` de Instagram en la 006); además, `ClienteTiktok` solo hace GET y POST.
- [ ] T017 `TiktokApi` en `J/redes/infraestructura/TiktokApi.java` (**después de T009**): los dos
  puertos sobre `ClienteTiktok`, con la URL de autorización (`client_key`, los cuatro `scope`,
  `redirect_uri`, `state`, `response_type=code`), canje y renovación (caducidades de `expires_in` y
  `refresh_expires_in`), retirada, y la traducción de `user/info` y `video/list` a los tipos con lo
  visto en el sondeo; `title` o, si falta, `video_description`; un campo ausente queda nulo, nunca 0.
  Prueba `T/redes/TiktokApiTest.java` con respuestas copiadas de la forma apuntada en research
  (cifras cambiadas).
- [X] T018 [P] `TiktokFalso` en `J/redes/infraestructura/TiktokFalso.java`: la cuenta ficticia
  `@renaser_demo`, unos 45 vídeos ficticios (uno con el título `<b>&</b>`), un `state` que vuelve en
  el acto a la dirección de vuelta con `CODIGO-DE-PRUEBA`, y canje, renovación y retirada en memoria.
  Prueba `T/redes/TiktokFalsoTest.java`.
  **Hecho el 13/10**: la URL de autorización es la ruta de vuelta sin dominio (sirve tras `ng serve`); un vídeo cada dos días con ids y títulos fijos por fecha, enlaces a `tiktok.example`, imágenes `data:` SVG; `simular(Fallo)` para las pruebas. Prueba en `T/redes/infraestructura/`.
- [ ] T019 `TiktokConfig` en `J/redes/infraestructura/TiktokConfig.java` (research R5): `fake` →
  `TiktokFalso`; `tiktok` con la app lista → `TiktokApi` con su `RestClient` y tiempos de espera;
  `tiktok` sin la app o `apagado` → una implementación que lanza `FalloTiktok.SinApp`; el registro
  dice el modo y qué falta, nunca un valor. Prueba `T/redes/TiktokConfigTest.java`
  (`ApplicationContextRunner`).
  **A medias el 13/10**: hecho `fake` → `TiktokFalso`, `apagado` y `tiktok` sin la app → `TiktokSinApp`, el registro sin valores, el bean de `CifradoDeTokens` y `ClienteTiktok.paraTiktok` con sus tiempos de espera. Falta `tiktok` con la app → `TiktokApi`, que llega con T017: hasta entonces también `TiktokSinApp` y el registro lo dice.
- [X] T020 [P] Acciones nuevas en `J/shared/audit/Acciones.java`: `TIKTOK_CONECTADA`,
  `TIKTOK_DESCONECTADA` y `TIKTOK_RECONECTAR`.
  **Hecho el 13/10**.
- [X] T021 `FalloTiktok` en `J/redes/web/ManejadorRedes.java`: `application/problem+json` con
  `codigo` `SIN_APP` (503), `SIN_CONEXION` y `RECONECTAR` (409), `TIKTOK_NO_DISPONIBLE` y
  `LIMITE_DE_LLAMADAS` (502), sin secretos en `detail`. Se prueba en `T/redes/TiktokConexionIT.java`
  y `T/redes/TiktokResumenIT.java`, como `FalloMeta` en `T/redes/RedesAdminIT.java`.
  **Hecho el 13/10**: el manejador, probado solo en `T/redes/web/ManejadorRedesTiktokTest.java`; las pruebas de punta a punta llegan con T027 y T039.
- [X] T022 [P] `UI/core/redes/tiktok-api.ts` con los tipos del contrato (`EstadoTiktok`,
  `CuentaTiktok`, `Cifras`, `ResumenTiktok`, `VideoTiktok`, `VideosTiktok`) y los métodos `estado`,
  `iniciarConexion(staffUsuario)`, `desconectar(staffUsuario)`, `resumen(dias, actualizar)` y
  `videos(dias, actualizar)`, más `avisoDeErrorTiktok` con los textos de cada `codigo`. Prueba
  `UI/core/redes/tiktok-api.spec.ts` (`HttpTestingController`).
  **Hecho el 13/10**: `TiktokApi` con `firstValueFrom`; `avisoDeErrorTiktok` distingue `SIN_RED` (no se llegó al CRM) del `SIN_CONEXION` de TikTok; el token `IR_A_URL` lleva a TikTok (las pruebas lo cambian), y `fechaDeDia` en `UI/core/redes/formato.ts` escribe los días sin hora sin moverlos a la víspera.

**Checkpoint**: la base está lista; las historias pueden empezar.

---

## Phase 3: User Story 1 - Conectar la cuenta de TikTok del centro (Priority: P1) 🎯 MVP

**Goal**: conectar, ver con qué cuenta, desconectar y reconectar, desde el selector de «Redes
sociales».

**Independent Test**: en `dev`, elegir «TikTok · sin conectar», pulsar «Conectar TikTok», volver
«Conectada como @renaser_demo», desconectar y volver a conectar; un `state` inventado da «El enlace de
conexión no es válido o caducó». En producción, lo mismo con la app en Sandbox.

- [X] T023 [US1] `EstadosDeVuelta` en `J/redes/aplicacion/EstadosDeVuelta.java` (research R2): crea
  un `state` de 32 bytes en base64url con `staffUsuario` y su hora; consumirlo lo borra; «10 minutos»
  de vida; «como mucho 20» a la vez, borrando los caducados. Prueba
  `T/redes/EstadosDeVueltaTest.java` con un reloj fijo.
  **Hecho el 13/10**: un `@Component` en memoria; al crear borra los caducados y, si aun así hay 20, el más viejo; consumir lo borra siempre, valga o no. Prueba en `T/redes/aplicacion/EstadosDeVueltaTest.java`.
- [X] T024 [US1] `ConexionesTiktok.conectar(...)` en `J/redes/aplicacion/ConexionesTiktok.java`
  (data-model §1, transiciones; research R3, R14): consume el `state`, canjea, exige los cuatro
  permisos, cifra y guarda; misma cuenta → misma fila `ACTIVA`; otra cuenta → la anterior
  `DESCONECTADA` y una nueva; audita `TIKTOK_CONECTADA` con `consola:<staffUsuario>`; devuelve el
  resultado (`conectada`, `cancelada`, `faltan-permisos`, `enlace-caducado`, `no-disponible`,
  `fallo`). Prueba `T/redes/ConexionesTiktokIT.java` (H2, con el falso y con un `AutorizacionTiktok`
  simulado).
  **Hecho el 13/10**, con `ConexionesTiktok.iniciar(staffUsuario)` (crea el `state` y da la URL). El canje va una sola vez, sin reintento; `error=access_denied` es `cancelada` y otro `error`, `fallo`; los cuatro permisos se exigen en `scopes` y en el canje; el nombre de la cuenta se lee al conectar (si falla, lo pone la foto). Con otra cuenta también se audita `TIKTOK_DESCONECTADA` de la anterior. Nunca se registran el código, el `state` ni el `open_id`. Prueba `T/redes/ConexionesTiktokIT.java`, con `T/redes/TiktokDePrueba.java` (el falso más contadores y fallos a mano).
- [X] T025 [US1] `ConexionesTiktok.permisoVigente()` en `J/redes/aplicacion/ConexionesTiktok.java`
  (research R3): renueva si caduca en menos de 10 minutos o tras un `access_token_invalid`; guarda
  siempre el permiso de renovación nuevo; una sola renovación a la vez (candado); renovación rechazada,
  caducada o indescifrable → `RECONECTAR` con su motivo y `TIKTOK_RECONECTAR` con el actor `sistema`;
  un fallo de red o 5xx no cambia el estado. Ampliar `T/redes/ConexionesTiktokIT.java` (rotación, dos
  hilos, cada caso de `RECONECTAR`).
  **Hecho el 13/10**: además `activa()`, `conPermiso(lectura)` (renueva una vez con `access_token_invalid` o un rechazo sin código), `leerPerfil()` y `leerVideos()` (40 en páginas de 20). Otro fallo de permiso en una lectura (p. ej. `scope_not_authorized`) también pasa a `RECONECTAR`. Si TikTok no devuelve permiso de renovación, se queda el anterior. `TIKTOK_RECONECTAR` solo se audita al salir de `ACTIVA`.
- [X] T026 [US1] `ConexionesTiktok.desconectar(staffUsuario)` en
  `J/redes/aplicacion/ConexionesTiktok.java`: retira en TikTok; aunque falle, permisos a nulo,
  `DESCONECTADA`, `TIKTOK_DESCONECTADA`; idempotente; las fotos se conservan. Ampliar
  `T/redes/ConexionesTiktokIT.java`.
  **Hecho el 13/10**: un permiso indescifrable tampoco impide desconectar.
- [X] T027 [US1] `TiktokAdminController` en `J/redes/web/TiktokAdminController.java`
  (`@ConditionalOnProperty(renaser.gestion-eventos=true)`, como `RedesAdminController`):
  `GET /api/admin/redes/tiktok/estado` (con `renovacionVenceEn` solo si quedan «menos de 30 días»),
  `POST /api/admin/redes/tiktok/conexion` (`staffUsuario` «minLength 1, maxLength 120») y
  `DELETE /api/admin/redes/tiktok/conexion`. Fusionar las tres en `contracts/openapi-crm.yaml`.
  Prueba `T/redes/TiktokConexionIT.java` (MockMvc).
  **Hecho el 13/10**: `app: FALTA` también con modo `apagado`; `conectadaPor` sin el prefijo `consola:`; la cuenta del estado lleva los seguidores de la última foto. Fusionadas en `contracts/openapi-crm.yaml` con los esquemas `*Tiktok` (`CifrasTiktok`, `PuntoSerieTiktok` y `PeriodoTiktok` llevan el sufijo porque `PuntoSerie` ya existe). Nuevo `AutorizacionTiktok.disponible()` (falso en `TiktokSinApp`). Pruebas `T/redes/TiktokConexionIT.java` y `T/redes/TiktokSinAppIT.java` (modo `apagado`: 503 `SIN_APP`).
- [X] T028 [US1] `TiktokVueltaController` en `J/redes/web/TiktokVueltaController.java`:
  `GET /api/redes/tiktok/callback` (**pública**, fuera de `/api/admin`; la ruta sale de
  `redirect-uri`; mismo `@ConditionalOnProperty(renaser.gestion-eventos=true)`), que llama a `ConexionesTiktok.conectar`, toma la foto del día si no la hay (se
  conecta en T036) y responde **302** a `/redes?red=tiktok&tiktok=<resultado>` con
  `Cache-Control: no-store` y `Referrer-Policy: no-referrer`; nunca registra `code`. Fusionar en
  `contracts/openapi-crm.yaml`. Prueba `T/redes/TiktokVueltaIT.java`: `state` válido, inventado, usado
  y caducado; `error=access_denied`; faltan permisos; el `Location` sin código; nada en los
  registros.
  **Hecho el 13/10**: la ruta sale de `redirect-uri` con `TiktokProperties.rutaDe(...)` en el `@GetMapping`; nunca la raíz (una dirección sin ruta cuenta como «falta» y se atiende la de por defecto). Cualquier excepción inesperada es `fallo`: siempre 302. Prueba `T/redes/TiktokVueltaIT.java`, que además comprueba que el `basic_auth` de `deploy/Caddyfile` no cubre la vuelta.
- [X] T029 [P] [US1] `crm-ui/ngsw-config.json`: `navigationUrls` con las de Angular por defecto más
  `"!/api/**"` y `"!/webhooks/**"` (research R2). Comprobar con `npx ng build` que el `ngsw.json`
  generado las tiene.
  **Hecho el 13/10**: las cuatro de Angular por defecto más `!/api/**` y `!/webhooks/**`; el `ngsw.json` de `npx ng build` las trae. Prueba `UI/ngsw-config.spec.ts`.
- [X] T030 [US1] El grupo «TikTok» en `UI/features/redes/redes-page.ts` (research R10): pide
  `estado()`; con `modo` distinto de `apagado`, añade `<optgroup label="TikTok">` con una opción de
  valor `tt` («@usuario · seguidores» o «TikTok · sin conectar» / «No disponible todavía»);
  `leerEleccion` acepta `tt`; recordarlo en `crm.redes.cuenta`. Si TikTok falla, Instagram sigue
  igual. Prueba en `UI/features/redes/redes-page.spec.ts`.
  **Hecho el 13/10**: la opción dice «@usuario · N seg.», «TikTok · sin conectar», «TikTok · no disponible todavía» o «@usuario · hay que reconectar»; se mantiene el `[selected]` de cada opción. Si el estado de TikTok falla, no hay grupo y se abre Instagram; si falla Meta, TikTok guardado se abre igual.
- [X] T031 [US1] `UI/features/redes/conexion-tiktok.ts`: «Conectar TikTok» (pide
  `iniciarConexion` con el `staffUsuario` de Ajustes y navega a la URL), «Reconectar TikTok» con el
  motivo, «No disponible todavía» sin app, qué pide el CRM (los cuatro permisos en palabras) y la
  última foto si la hay; botones de 44 px y foco visible. Prueba
  `UI/features/redes/conexion-tiktok.spec.ts`.
  **Hecho el 13/10**: sin nombre en Ajustes no hay botón (lo dice, con enlace a Ajustes); en modo fake avisa de que es la cuenta ficticia; los permisos que faltaron, en palabras.
- [X] T032 [US1] La vuelta y «Desconectar» en `UI/features/redes/redes-page.ts`: con
  `?red=tiktok&tiktok=<resultado>` elige TikTok, enseña el aviso de cada resultado y limpia la URL
  (`replaceUrl`); «Desconectar» en la cabecera con confirmación. Ampliar
  `UI/features/redes/redes-page.spec.ts`.
  **Hecho el 13/10**: un aviso por resultado (verde con `conectada`, rojo con `enlace-caducado` y `fallo`) y la vuelta abre Resumen. «Desconectar» confirma en la misma pantalla, como pausar el bot: el foco va a «Cancelar», Escape cancela, y pide el nombre de Ajustes.
- [X] T033 [P] [US1] Las páginas legales (research R13): apartado TikTok en
  `UI/features/legal/privacidad-page.ts`, `UI/features/legal/terminos-page.ts` y
  `UI/features/legal/eliminacion-datos-page.ts`, ampliando `UI/features/legal/legal.spec.ts` (el
  texto existe y las páginas siguen siendo públicas).
  **Hecho el 13/10**: apartado TikTok en las tres y la fecha de arriba al 13/10; TikTok también en «Quién más los ve». Dicen que las fotos se conservan al desconectar hasta que se pida borrarlas (plan, pregunta 3, pendiente del dueño).
- [X] T034 [P] [US1] `deploy/compose.yaml` y `deploy/env.ejemplo`: las variables
  `RENASER_REDES_TIKTOK_MODO` (por defecto `apagado`: producción nunca enseña la cuenta ficticia por descuido), `…_CLIENT_KEY`, `…_CLIENT_SECRET`,
  `…_REDIRECT_URI`, `…_CLAVE_CIFRADO` y `…_FOTO_CRON`, **vacías**, con un comentario de cómo generar la
  clave de cifrado en la instancia sin imprimirla.
  **Hecho el 13/10**: en `compose.yaml`, `MODO` con `apagado` por defecto y las demás vacías; en `env.ejemplo`, cómo generar la clave en la instancia con `openssl rand` directo al `.env`. `deploy/actualizar-desde-ecr.sh` no se tocó.

**Checkpoint**: la historia 1 funciona sola con el falso.

---

## Phase 4: User Story 2 - Ver cómo va la cuenta de TikTok (Priority: P1)

**Goal**: las cuatro cifras de ahora, su cambio en el periodo y la gráfica de seguidores por día.

**Independent Test**: con fotos de varios días insertadas, elegir 7, 14 y 30 días y comprobar las
cifras y la gráfica contra las fotos; con una sola, «La evolución se verá a partir de mañana».

- [X] T035 [US2] `FotoDiariaTiktok.tomar()` en `J/redes/aplicacion/FotoDiariaTiktok.java` (research
  R6): con la conexión `ACTIVA`, lee el perfil y los «40» vídeos, sustituye la foto de hoy (día de
  Lima) de la cuenta y de cada vídeo y actualiza `redes_tiktok_video`, en una transacción; un campo
  nulo se guarda nulo. Prueba `T/redes/FotoDiariaTiktokIT.java`.
  **Hecho el 13/10**: también pone al día el nombre de la cuenta en la conexión.
- [X] T036 [US2] El `@Scheduled(cron = "${renaser.redes.tiktok.foto-cron}", zone = "America/Lima")`
  en `J/redes/aplicacion/FotoDiariaTiktok.java`: no hace nada si ya hay foto de hoy o no hay
  conexión `ACTIVA`; renueva antes si hace falta; y la foto al conectar desde
  `J/redes/web/TiktokVueltaController.java`. Ampliar `T/redes/FotoDiariaTiktokIT.java` (reintento tras
  un fallo, sin conexión, al conectar).
  **Hecho el 13/10**: cada hora de 06:00 a 23:00 de Lima, solo si falta la de hoy (decisión del dueño). El `cron` pasa por `FotoDiariaTiktok.cron(...)` en una expresión SpEL, porque compose manda la variable vacía y Spring no arranca con un `cron` vacío. `tomarSiFalta()` nunca lanza.
- [X] T037 [US2] `CacheTiktok` en `J/redes/aplicacion/CacheTiktok.java` (research R7): 10 minutos por
  clave, un solo cálculo a la vez, `actualizar` olvida, un fallo no se guarda, y con `FalloTiktok` la
  copia sale de la última foto con `copia: true`, su hora y su motivo. Prueba
  `T/redes/CacheTiktokTest.java`.
  **Hecho el 13/10**: las claves llevan el id de la conexión y antes se comprueba que sigue `ACTIVA`; la copia sale de la última foto de la conexión vigente o, sin ninguna, de la última que se conectó (las fotos se conservan al desconectar); `SinApp` nunca tiene copia. Prueba en `T/redes/aplicacion/CacheTiktokTest.java`.
- [X] T038 [US2] `ResumenesTiktok.resumen(dias)` en `J/redes/aplicacion/ResumenesTiktok.java`
  (research R8): cifras de ahora; cambio contra la primera foto del periodo con su fecha, ausente con
  menos de dos puntos; `datosDesde`; serie solo con los días con foto; `noDisponibles` con
  `ALCANCE`, `TIEMPO_DE_VISIONADO`, `FUENTES_DE_TRAFICO` y `AUDIENCIA`; `dias` en «7, 14 o 30». Prueba
  `T/redes/ResumenesTiktokTest.java`.
  **Hecho el 13/10**: el periodo va de hoy − `dias` a hoy (días de Lima); el cambio exige una foto de un día anterior al de «ahora» (en la copia, el de la foto). Los tipos de respuesta, en `J/redes/aplicacion/RespuestasTiktok.java`. Prueba en `T/redes/aplicacion/ResumenesTiktokTest.java`.
- [X] T039 [US2] `GET /api/admin/redes/tiktok/resumen` en `J/redes/web/TiktokAdminController.java`,
  con `dias` y `actualizar`. Fusionar en `contracts/openapi-crm.yaml`. Prueba
  `T/redes/TiktokResumenIT.java`: en vivo, con copia, sin conexión y sin fotos (409), sin app (503).
  **Hecho el 13/10**: sin app (503), en `T/redes/TiktokSinAppIT.java`.
- [X] T040 [P] [US2] `UI/shared/graficos/linea.ts`: puntos colocados por fecha (un día sin punto deja
  hueco y corta la línea) y un eje que no empieza en cero cuando los valores están lejos de él, sin
  cambiar cómo se ve hoy la serie de Instagram. Ampliar `UI/shared/graficos/linea.spec.ts`.
  **Hecho el 13/10**: dos entradas, `porFecha` y `ejeAjustado`, apagadas por defecto, así que Instagram y Facebook se ven igual. Un día sin vecinos se dibuja como punto; el texto alternativo dice cuántos días tienen dato y dónde empieza el eje.
- [X] T041 [US2] `UI/features/redes/resumen-tiktok.ts` y `resumen-tiktok-datos.ts`: las cuatro
  cifras con su cambio y la fecha desde la que se mide, la gráfica de seguidores, «La evolución se
  verá a partir de mañana» (o desde qué día), y cuatro tarjetas «No disponible» con la razón; un
  campo ausente se pinta «—». Prueba `UI/features/redes/resumen-tiktok.spec.ts`.
  **Hecho el 13/10**: el cambio va en unidades («85 desde el 07/10»), no en porcentaje (20 sobre 67 500 sería un «0 %»); con menos de dos fotos en el periodo, la nota en lugar de la gráfica.
- [X] T042 [US2] Resumen con TikTok elegido en `UI/features/redes/redes-page.ts`: pide `resumen` con
  el periodo, «Actualizar» con `actualizar=true`, el aviso de copia con su hora y el aviso de que la
  conexión vence (`renovacionVenceEn`). Ampliar `UI/features/redes/redes-page.spec.ts`.
  **Hecho el 13/10**: el aviso de que vence lleva «Reconectar ahora»; con `RECONECTAR` se ven a la vez «Reconectar TikTok» y la última foto. Si una lectura responde `SIN_CONEXION`, `RECONECTAR` o `SIN_APP`, se relee el estado en vez de pintar un error.

**Checkpoint**: las historias 1 y 2 funcionan solas.

---

## Phase 5: User Story 3 - Ver qué vídeos funcionan (Priority: P2)

**Goal**: los vídeos recientes por vistas, con las vistas ganadas en el periodo y el enlace a TikTok.

**Independent Test**: con el falso y fotos de vídeos insertadas, comprobar el orden, los contadores,
las vistas ganadas y la marca de «publicado en el periodo»; el título `<b>&</b>` se ve como texto.

- [X] T043 [US3] `ResumenesTiktok.videos(dias)` en `J/redes/aplicacion/ResumenesTiktok.java`
  (research R8, R9): los de la lectura (o de la última foto, sin portada), de más a menos vistas;
  `vistasGanadas` contra la primera foto del vídeo en el periodo, ausente si no la hay; `enPeriodo`
  por `publicadoEn`. Ampliar `T/redes/ResumenesTiktokTest.java`.
  **Hecho el 13/10**: los que no tienen vistas van al final; las vistas ganadas exigen una foto del vídeo de un día anterior al de «ahora».
- [X] T044 [US3] `GET /api/admin/redes/tiktok/videos` en `J/redes/web/TiktokAdminController.java`.
  Fusionar en `contracts/openapi-crm.yaml`. Prueba `T/redes/TiktokVideosIT.java`.
  **Hecho el 13/10**.
- [X] T045 [US3] `UI/features/redes/contenido-tiktok.ts`: tabla (y tarjetas en móvil) con portada
  (`referrerpolicy="no-referrer"` y marcador si falla), título como texto, fecha de Lima, duración,
  los cuatro contadores, las vistas ganadas, la marca del periodo y el enlace a TikTok
  (`rel="noopener noreferrer"`). Prueba `UI/features/redes/contenido-tiktok.spec.ts` (incluido el
  título con `<b>&</b>`).
  **Hecho el 13/10**: del más nuevo al más antiguo, con «Más recientes» / «Más vistas» como Instagram y Facebook (decisión del 13/10), recordado en `crm.redes.orden.tiktok`; tabla desde 46 rem y una tarjeta por vídeo por debajo.
- [X] T046 [US3] Contenido con TikTok elegido en `UI/features/redes/redes-page.ts`, con el periodo,
  «Actualizar» y el aviso de copia. Ampliar `UI/features/redes/redes-page.spec.ts`.
  **Hecho el 13/10**: el periodo vuelve a pedir los vídeos, y cada pestaña pide lo suyo al abrirse si lo que hay es de otro periodo.

**Checkpoint**: las tres historias funcionan solas.

---

## Phase 6: Polish & Cross-Cutting Concerns

- [ ] T047 `T/redes/SinSecretosTiktokIT.java` (SC-004): recorre conectar, renovar, leer, la vuelta
  con error y desconectar con valores inventados, y comprueba que ningún permiso, secreto ni código
  aparece en las respuestas, en el `Location` ni en los registros.
- [ ] T048 [P] Flujo `e2e/maestro/11-redes-tiktok.yaml` con el falso: elegir TikTok, conectar, ver
  Resumen (con «No disponible») y Contenido, desconectar. Añadirlo a la tabla de
  `e2e/maestro/README.md`.
- [ ] T049 [P] Documentación: `J/redes/package-info.java` (TikTok, su puerto y su ruta pública) y,
  si hace falta, la nota de las variables en `deploy/env.ejemplo`.
- [ ] T050 Todas las pruebas, con la base local respaldada: `./mvnw verify`,
  `cd crm-ui && npx ng test --watch=false` y Maestro (quickstart §2). Contar solo los informes de
  esta ejecución.
- [ ] T051 Recorrido a mano con el falso (quickstart §3, pasos 1–6).
- [ ] T052 **Revisión visual final** con capturas: «Redes sociales» con TikTok en escritorio y a 375
  px, claro y oscuro: selector con los grupos, conexión, Resumen (cifras, gráfica con hueco, «No
  disponible»), Contenido, avisos de copia y de reconectar; teclado y foco; letra de 14 px como
  mínimo y controles de 40/44 px (FR-014). Corregir lo que salga en las tareas de cada pantalla.
- [ ] T053 Revisión de la rama con Andy: el diff completo contra la spec, el plan y la constitución;
  sin secretos ni valores reales en el repositorio.

---

## Phase 7: Fusión y despliegue (lo hace o lo aprueba el dueño)

- [X] T054 **Renumerar la migración** justo antes del PR: comprobar el último número en `main` y en la
  005, la 008 y `new-chatbot`, y renombrar `MIG/V27__redes_tiktok.sql` si hace falta (y su cabecera).

  **Hecho el 13/10** (coordinador). `main` trajo la 005 (V24 y V25), la 008 (V26) y new-chatbot (V27–V32,
  PR #7), así que la de TikTok pasa a `V33__redes_tiktok.sql`. Al día la cabecera, `MigracionTiktokIT`, las
  entidades y los documentos de la spec.
  - Desde new-chatbot, las reglas de Caddy del CRM viven en `deploy/crm.caddy`. `TiktokVueltaIT.publicaEnCaddy`
    las lee de ahí, y la vuelta sigue siendo pública (el `@bot` del chatbot solo toma `/v1/*` y `/health/*`).
  - `verify` con `main` dentro: 911 pruebas unitarias y 604 de integración (38 saltadas), 0 fallos.
    `ng test`: 1468.
- [X] T055 **Fusionar con la 008** si entra antes: ampliar su `T/redes/SoloLecturaMetaTest.java` para
  permitir `ClienteTiktok` con su lista cerrada (research R1), y juntar en
  `UI/features/redes/redes-page.ts` los grupos «Instagram», «Facebook» y «TikTok» (`ig:`, `fb:` y
  `tt`). Volver a pasar T050.

  **Hecho el 13/10** (coordinador). La 008 entró en esta rama con el merge `8a4f011`.
  - Conflictos resueltos en `ManejadorRedes` (los dos manejadores) y en `PruebaDeIntegracion` (las
    tablas de las dos ramas).
  - Las dos reglas de ArchUnit dejan pasar al cliente de la otra red: `SoloLecturaMetaTest` permite
    `ClienteTiktok` y `SoloLecturaTiktokTest` permite `ClienteGraphMeta`, en lugar de `LectorInstagramMeta`
    y `RedesConfig`.
  - `verify`: 869 pruebas unitarias y 440 de integración (38 saltadas), 0 fallos. `ng test`: 981.
- [ ] T056 **Respaldo de la base de producción** (`deploy/respaldo.sh`) antes de desplegar. No
  desplegar el día de un evento.
- [ ] T057 **El dueño pone las variables en la instancia**: `RENASER_REDES_TIKTOK_MODO=tiktok`, la
  clave de cliente, el secreto, la dirección de vuelta y la clave de cifrado generada allí mismo
  (`openssl rand -base64 32` directo al `.env`, sin imprimirla); y redespliega.
- [ ] T058 **Validación real** (quickstart §4): `estado` con `app: LISTA`; conectar
  @centrorenaser_oficial (SC-001); comparar con TikTok Studio (SC-005, SC-006); al día siguiente, la
  foto de las 06:00 (SC-003); pasados unos días, la renovación sola (SC-007). Apuntar el resultado en
  `specs/Draft/007-redes-tiktok/research.md`.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Fase 1**: empieza ya. T001 → T002 → T003 → … → T009, en orden (cada llamada usa lo anterior).
- **Fase 2**: puede empezar en paralelo a la fase 1, **salvo T017**, que espera a T009.
- **Fase 3 (US1)**: después de la fase 2.
- **Fase 4 (US2)**: después de T024–T028 (necesita una conexión). T040 puede ir antes.
- **Fase 5 (US3)**: después de T035 y T037 (usa las fotos y la caché); independiente de T041–T042.
- **Fase 6**: con las historias que se quieran entregar terminadas.
- **Fase 7**: al final, con el dueño.

### Dentro de cada historia

- Backend antes que la consola de esa historia; cada tarea lleva su prueba.
- Las tareas que tocan `ConexionesTiktok.java`, `TiktokAdminController.java`, `redes-page.ts` o
  `tiktok-api.ts` van en orden, nunca a la vez.

### Parallel Opportunities

- Fase 2: T012, T013, T014, T016, T018, T020 y T022 a la vez.
- Fase 3: T029, T033 y T034 mientras se hace el backend de la conexión.
- Fase 4: T040 (la gráfica) en paralelo a T035–T039.
- Fase 6: T048 y T049 a la vez.

### Parallel Example: Fase 2

```text
T012 Entidades y repositorios en J/redes/dominio/
T013 CifradoDeTokens en J/redes/aplicacion/CifradoDeTokens.java
T014 Puertos y tipos en J/redes/aplicacion/
T018 TiktokFalso en J/redes/infraestructura/TiktokFalso.java
T022 UI/core/redes/tiktok-api.ts
```

## Implementation Strategy

### MVP primero (historia 1)

1. Fase 1 (el dueño y el sondeo) y fase 2.
2. Fase 3: conectar con el falso y, tras desplegar, con la app en Sandbox.
3. **Parar y validar**: la cuenta del centro conectada y su nombre a la vista.

### Entrega incremental

1. US1 → conectar (MVP).
2. US2 → Resumen y la foto diaria (desde ese día empieza la evolución, así que conviene desplegarla
   pronto).
3. US3 → Contenido.
4. Pulido, revisión visual y fusión.
