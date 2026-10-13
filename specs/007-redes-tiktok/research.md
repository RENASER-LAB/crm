# Research: TikTok en Redes sociales

**Fase 0 de** [plan.md](plan.md) · **Fecha**: 2026-10-13

Cada decisión sale de leer tres cosas:

- **El CRM**: la rama `007-redes-tiktok`, que es `main` en `90bfa00` (la 006 y la 003 ya fusionadas,
  migraciones hasta V23) más la spec; y, solo para alinear, la rama `008-fichas-publicacion`
  (`../crm-008`), que todavía no está en `main`.
- **La documentación oficial de TikTok for Developers**, consultada el 13/10/2026. Las URL están en
  [Fuentes](#fuentes); cada afirmación sobre TikTok cita su número.
- **Lo que el dueño vio en el portal el 13/10** (spec, sesión del 13/10).

No queda ningún «NEEDS CLARIFICATION» en el diseño. Lo que **solo una llamada real puede decir**
(sobre todo, si el Sandbox devuelve los datos reales de la cuenta) está en
[R0](#r0-lo-que-se-confirma-con-una-llamada-real) y es la primera fase de [tasks.md](tasks.md).

Lo que el código de hoy obliga a tener en cuenta:

- **El módulo `redes`** (006) tiene un puerto, `LectorInstagram`, con un real y un falso, una caché
  de 10 minutos con la última copia buena (`CacheRedes` y la tabla `redes_copia`, cuyo CHECK solo
  admite `cuentas` y `resumen:%`) y tres rutas en `/api/admin/redes`. El controlador lleva
  `@ConditionalOnProperty(renaser.gestion-eventos=true)`.
- **La 008** (en su rama) añade `ClienteGraphMeta` y la regla ArchUnit `SoloLecturaMetaTest`: en
  `..redes..`, **solo `ClienteGraphMeta` puede tocar un cliente HTTP**, y solo con GET. TikTok hace
  POST por diseño (R1, R9). Al fusionar hay que ampliar esa regla (R1).
- **La 008** cambia el selector de `redes-page.ts` a dos grupos, «Instagram» y «Facebook», con valores
  `ig:{id}` y `fb:{id}` y la función `leerEleccion`. TikTok se suma como tercer grupo (R10).
- **Caddy** (`deploy/Caddyfile`) pone `basic_auth` solo en
  `/api/asistentes* /api/eventos/*/metricas /api/conversaciones* /api/admin*`. Lo demás de `/api`
  queda abierto, y los webhooks de WhatsApp viven en `/webhooks/…`, también abiertos.
- **No hay Spring Security** en el proyecto: la protección es Caddy. `SpaFallbackConfig` nunca sirve
  `index.html` para `api/`, `webhooks/`, `actuator/`, `dev/` ni `docs`.
- **El service worker de la consola** (`crm-ui/ngsw-config.json`) no declara `navigationUrls`, así que
  usa las de Angular por defecto: cualquier navegación sin extensión recibe `index.html` desde la
  caché. Eso incluye `/api/redes/tiktok/callback?...` (R2).
- **Las páginas legales** (`/privacidad`, `/terminos`, `/eliminacion-datos`) son rutas públicas de la
  consola y no nombran TikTok.
- **La auditoría** guarda un `actor` de texto; la consola manda su `staffUsuario` (el nombre puesto en
  Ajustes) y el servidor lo registra como `consola:<nombre>`.
- **`@EnableScheduling`** ya está activo (`shared/RenaserConfig`), y hay precedentes de
  `@Scheduled(cron = "${…}")` configurable (`RecordatorioInscripcion`).

**Las migraciones entre ramas**:

| Rama | Migraciones |
|---|---|
| `main` | Hasta V23 |
| La 005 (editor de flyers) | V24 y V25 |
| La 008 (fichas) | V26 al fusionar (V28 provisional en su rama) |
| `new-chatbot` | Sus V20–V26 (por coordinar) |
| **Esta, la 007** | **V27, provisional** (R12) |

---

## R0. Lo que se confirma con una llamada real

**Decision**: antes de escribir el código que interpreta una respuesta de TikTok, se hacen las
llamadas reales de [quickstart.md §1](quickstart.md#1-sondeo-con-la-app-en-sandbox) y se apuntan en
[«Resultados de las llamadas reales»](#resultados-de-las-llamadas-reales). **Nada de esa sección se
rellena sin haber hecho la llamada.**

| # | Qué se confirma | De qué depende |
|---|---|---|
| V1 | Que en el portal, con **solo Login Kit**, se pueden marcar los cuatro permisos, incluido `video.list` (la doc lo lista como de «Display API» [F6]) | FR-002; si `video.list` no aparece, Contenido no es posible y se avisa al dueño |
| V2 | Que @centrorenaser_oficial queda como usuario de prueba y aceptó los términos de desarrollador [F7] | Que pueda conectarse en Sandbox |
| V3 | Que la autorización web funciona **sin PKCE**, y qué trae la vuelta: `code`, `state`, `scopes` [F1] | R2 |
| V4 | El canje del código: `expires_in`, `refresh_expires_in`, `scope`, `token_type` y que viene `open_id` [F2] | R3 y data-model |
| V5 | **Si el Sandbox devuelve los datos reales**: `GET /v2/user/info/` con todos los campos de los cuatro permisos, y si las cifras coinciden con la app (unos 67 500 seguidores) [F3] | SC-006; si no son reales, R11 |
| V6 | `POST /v2/video/list/` con `max_count=20`: si salen vídeos reales, la forma de `cursor` y `has_more`, qué campos llegan (sobre todo `view_count`) y el orden [F4] | R9 |
| V7 | La renovación: si cambia el permiso de renovación y si su caducidad vuelve a 365 días o sigue contando desde la primera [F2] | R3 |
| V8 | El error con un permiso inválido: estado HTTP y `error.code` (`access_token_invalid`) [F9] | La traducción de fallos (R5) |
| V9 | Al final, retirar el permiso de prueba (`/v2/oauth/revoke/`) y que responde vacío [F2] | Desconectar (FR-006) |

**Cómo se respeta «solo lectura»**: el sondeo **no llama a nada que escriba en la cuenta**. Pero no
todo es GET, porque TikTok no lo permite:

- `GET /v2/user/info/` es la única lectura con GET [F3].
- `POST /v2/video/list/` y `POST /v2/video/query/` son **lecturas con POST**: TikTok lo diseñó así,
  con el cursor en el cuerpo [F4][F5].
- El canje, la renovación y la retirada del permiso son POST a `/v2/oauth/…` [F2]: no tocan la cuenta,
  solo el permiso del CRM.

Las claves (el secreto, el código y los permisos) se meten con `read -rs`, pasan a `curl` por la
entrada estándar y **nunca se imprimen**. Solo se apuntan nombres de campos, formas y números de la
cuenta, que son públicos en su perfil.

**Rationale**: la documentación no dice si el Sandbox devuelve los datos reales de un usuario de
prueba [F7], y todo el valor de la spec depende de eso (SC-006). Es el mismo método que la 008 (R0 de
su research), con las claves igual de protegidas.

**Alternatives considered**: **implementar con la documentación y probar al final.** Se descarta:
si el Sandbox no da datos reales, el plan cambia (R11), y es mejor saberlo antes de escribir el
traductor.

## R1. Dentro del módulo `redes`, con un cliente HTTP propio para TikTok

**Decision**: TikTok entra en el módulo `redes`, en sus mismas capas (`dominio`, `aplicacion`,
`infraestructura`, `web`), con el prefijo `Tiktok` en los nombres. Toda la mecánica HTTP vive en **una
sola clase, `ClienteTiktok`**, que solo conoce una lista cerrada de cinco destinos (`EndpointTiktok`):

| Destino | Método | Para qué |
|---|---|---|
| `/v2/oauth/token/` (canje) | POST | Canjear el código [F2] |
| `/v2/oauth/token/` (renovación) | POST | Renovar [F2] |
| `/v2/oauth/revoke/` | POST | Retirar el permiso al desconectar [F2] |
| `/v2/user/info/` | GET | Perfil y cifras [F3] |
| `/v2/video/list/` | POST | Vídeos recientes [F4] |

`/v2/video/query/` [F5] **no se usa** al principio: `video/list` ya trae los contadores de los vídeos
recientes. Queda como opción si un día se quiere seguir un vídeo viejo.

**Al fusionar con la 008**: su `SoloLecturaMetaTest` dice que en `..redes..` solo `ClienteGraphMeta`
toca un cliente HTTP. La regla se amplía a **dos clases permitidas**: `ClienteGraphMeta` (solo GET) y
`ClienteTiktok` (la lista cerrada de arriba). En esta rama, `SoloLecturaTiktokTest` comprueba con
ArchUnit que en `redes` solo `ClienteTiktok` (y `LectorInstagramMeta`, de la 006, hasta la fusión)
toca un cliente HTTP, y con `MockRestServiceServer` que `ClienteTiktok` no llama a nada fuera de la
lista.

**Rationale**: la 006 y la 008 ya separan la mecánica HTTP de la traducción. Un módulo nuevo
duplicaría la caché, el manejador de errores y la sección de la consola. La lista cerrada es la forma
de cumplir FR-017 cuando no se puede decir «solo GET».

**Alternatives considered**:
- **Módulo `tiktok` aparte**: más fronteras de Modulith que cruzar para lo mismo. Descartado.
- **Reutilizar `ClienteGraphMeta`**: es solo GET y habla el dialecto de Meta (errores, reintentos).
  Descartado.

## R2. El inicio de sesión: la vuelta pública, el `state` y sin PKCE

**Decision**:

1. La consola llama a `POST /api/admin/redes/tiktok/conexion` (detrás del `basic_auth`) con su
   `staffUsuario`. El servidor crea un `state` aleatorio (32 bytes, base64url), lo guarda **en
   memoria** con quién lo pidió y su hora, y responde la URL de TikTok
   `https://www.tiktok.com/v2/auth/authorize/` con `client_key`, `scope`, `redirect_uri`, `state` y
   `response_type=code` [F1].
2. La consola navega a esa URL (`location.assign`).
3. TikTok devuelve al navegador a la **dirección de vuelta**,
   `GET /api/redes/tiktok/callback?code=…&scopes=…&state=…` (o `error` y `error_description`) [F1].
4. `TiktokVueltaController` consume el `state` (de un solo uso, 10 minutos), canjea el código
   (`grant_type=authorization_code`, con el mismo `redirect_uri`) [F2], comprueba que estén los
   cuatro permisos, guarda la conexión, toma la foto del día si no la hay (R6) y audita.
5. Responde **302** a `/redes?red=tiktok&tiktok=<resultado>`, donde `resultado` es `conectada`,
   `cancelada`, `faltan-permisos`, `enlace-caducado`, `no-disponible` o `fallo`. Nunca pone el
   código ni un permiso en esa URL. Lleva `Cache-Control: no-store` y `Referrer-Policy: no-referrer`.

**La dirección de vuelta** es `renaser.redes.tiktok.redirect-uri`
(`RENASER_REDES_TIKTOK_REDIRECT_URI`), con valor inicial
`https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback`. TikTok pide que sea absoluta, empiece
por `https`, no lleve parámetros ni `#` y tenga menos de 512 caracteres; el portal admite hasta 10
[F1]. **No se encontró ninguna verificación de dominio para la dirección de vuelta** en la
documentación de Login Kit Web [F1]. Al arrancar, el servidor valida esas reglas y, si no se cumplen,
TikTok queda «No disponible todavía» con el motivo en el registro (sin secretos).

**Por qué es pública y por qué basta con eso**: el navegador llega desde TikTok con una navegación
normal, sin la cabecera `Authorization` que la consola añade en sus llamadas a `/api`. Bajo
`/api/admin*` el `basic_auth` la rechazaría. Por eso va en `/api/redes/tiktok/callback`, que **Caddy ya
deja pasar sin cambiar nada**. Lo que la protege es el `state`: solo vale uno que el CRM creó para una
persona con la clave del panel, una vez y durante 10 minutos [F1]. Sin él no se canjea nada.

**Sin PKCE**: la documentación del canje dice que `code_verifier` es «Required for mobile and desktop
app only» [F2], y la de escritorio dice que TikTok exige PKCE en apps de escritorio [F8]. La de Web no
lo pide [F1]. El secreto de la app vive en el servidor y el canje lo hace el servidor. V3 lo confirma;
si TikTok lo pidiera, se añade `code_challenge` (S256) en la URL y `code_verifier` en el canje, en la
misma clase.

**El `state` en memoria**: la aplicación corre en una sola instancia (el mismo argumento que
`CacheRedes`). Un reinicio en esos 10 minutos solo obliga a pulsar «Conectar» otra vez. Se guardan
como mucho 20 a la vez; los caducados se borran al crear uno nuevo.

**El service worker**: sin `navigationUrls`, el de Angular serviría `index.html` para la vuelta, el
router la mandaría a `/inicio` y el código se perdería. `crm-ui/ngsw-config.json` gana
`navigationUrls` con `"!/api/**"` y `"!/webhooks/**"` además de las de Angular por defecto.

**Alternatives considered**:
- **Vuelta bajo `/api/admin/...`** (lo que proponía el plan del 12/10, con una excepción en Caddy):
  obliga a cambiar el Caddyfile, que el despliegue no copia solo. Descartado.
- **Vuelta en una pantalla de la consola** (`/redes/tiktok/vuelta`) que reenvía el código al
  servidor: el código pasaría por el JavaScript de la página. Descartado.
- **`state` en la base**: sobrevive a un reinicio, pero añade una tabla para algo de 10 minutos.
  Descartado.
- **Subdominio de RENASER** (decisión del 12/10): sustituida el 13/10; no hace falta para la
  dirección de vuelta.

## R3. Los permisos de la cuenta: renovar, rotar, reconectar y retirar

**Decision**:

- **Duraciones**: el permiso de acceso vale 24 horas y el de renovación 365 días desde que se emite
  [F2]. Se guardan las caducidades que da TikTok (`expires_in`, `refresh_expires_in`), no las de la
  documentación.
- **Renovar a demanda**: antes de cada llamada, si el de acceso caduca en menos de 10 minutos, se
  renueva. Si una lectura responde `access_token_invalid` [F9], se renueva una vez y se repite.
- **Rotación**: TikTok puede devolver un permiso de renovación distinto y hay que usar el nuevo [F2].
  Se guarda siempre el que llegue, en la misma transacción que el de acceso.
- **Una sola renovación a la vez**: un candado en `ConexionesTiktok` (una instancia). La segunda
  lectura espera y usa el permiso ya renovado.
- **Reconectar**: si la renovación falla con un error de permiso (no por red ni por 5xx), o el de
  renovación caducó, la conexión pasa a `RECONECTAR`, se audita `TIKTOK_RECONECTAR` con el actor
  `sistema` y la consola enseña «Reconectar TikTok». Un fallo de red o un 5xx no cambia el estado: se
  enseña la copia (R7).
- **Aviso antes de caducar**: si al de renovación le quedan menos de 30 días, `GET …/estado` lo dice y
  la cabecera avisa con la fecha.
- **Desconectar**: `POST /v2/oauth/revoke/` con el de acceso [F2]; aunque TikTok falle, se borran los
  dos permisos de la base, la conexión pasa a `DESCONECTADA` y se audita `TIKTOK_DESCONECTADA`. Las
  fotos se conservan.

**Rationale**: FR-005 y SC-007 piden que se renueve sola durante meses; la rotación es la causa
típica de una desconexión silenciosa.

**Alternatives considered**: **renovar solo con la tarea diaria**: el permiso de acceso dura 24 h y la
lectura en vivo puede llegar justo después de caducar. Se renueva a demanda **y** en la tarea diaria.

## R4. Los permisos van cifrados con AES-256-GCM

**Decision**: `CifradoDeTokens` cifra con AES-256-GCM del JDK (`javax.crypto`), un IV aleatorio de 12
bytes por valor y la etiqueta de 128 bits. Se guarda como texto `v1:<base64(iv‖cifrado)>`. La clave
es `RENASER_REDES_TIKTOK_CLAVE_CIFRADO` (32 bytes en base64), que **el dueño genera en la propia
instancia** (`openssl rand -base64 32` directo al `.env`, sin imprimirla). Como dato adicional (AAD)
va el `open_id`, para que un valor no se pueda pegar en otra fila.

- Sin la clave de cifrado, o con una de longitud equivocada, TikTok queda «No disponible todavía».
- Si un valor no se puede descifrar (se cambió la clave), la conexión pasa a `RECONECTAR`.
- Ningún `toString()` de una clase con un permiso lo enseña (como `RedesProperties.Meta`).

**Rationale**: FR-003 pide cifrado y la constitución no deja añadir dependencias sin motivo. El JDK
basta. Texto en base64 en vez de `bytea` porque las pruebas corren la migración sobre H2.

**Alternatives considered**: **solo no registrarlos**: no cumple FR-003 si alguien lee una copia de la
base. **Jasypt o Spring Vault**: una dependencia nueva para una sola columna. Descartados.

## R5. Dos puertos, un real y un falso, y el modo por configuración

**Decision**:

- `AutorizacionTiktok`: la URL de autorización, canjear, renovar y retirar.
- `LectorTiktok`: el perfil con sus cifras y una página de vídeos.

Los dos los implementan `TiktokApi` (con `ClienteTiktok`) y `TiktokFalso`. `TiktokConfig` elige por
`renaser.redes.tiktok.modo`:

| Modo | Dónde | Qué hace |
|---|---|---|
| `fake` | `dev` y pruebas (lo ponen `application-dev.yaml` y el perfil de pruebas) | Cuenta ficticia `@renaser_demo`; «Conectar» vuelve en el acto a la dirección de vuelta con un código ficticio, sin salir del CRM |
| `tiktok` | producción | La API real. Si falta `client-key`, `client-secret`, `redirect-uri` o `clave-cifrado`, TikTok queda «No disponible todavía» y el resto arranca igual (FR-013) |
| `apagado` (por defecto) | producción mientras no se configure, y opcional | TikTok no aparece en el selector. Es el valor por defecto desde el 13/10: producción nunca enseña la cuenta ficticia por descuido |

Los fallos de TikTok se traducen a `FalloTiktok` (`SinApp`, `SinConexion`, `Reconectar`,
`NoDisponible`, `LimiteDeLlamadas`) y `ManejadorRedes` los responde como `application/problem+json`
con un `codigo` (contrato). El error de TikTok trae `error.code`, `message` y `log_id` [F9]; se registra
solo `code` y `log_id`.

**Reintentos**: un 429 (`rate_limit_exceeded`) o un 5xx se reintentan una vez tras 2 segundos. El
límite es de 600 peticiones por minuto en ventana deslizante en cada ruta [F10]; el CRM hace unas 3
por lectura.

**Rationale**: igual que `LectorInstagram` (006): se desarrolla y se prueba todo sin la app (FR-013;
constitución VI, «cada puerto externo tiene un falso en `dev`»).

## R6. La foto diaria

**Decision**: `FotoDiariaTiktok` corre con `@Scheduled(cron = "${renaser.redes.tiktok.foto-cron}",
zone = "America/Lima")`, por defecto `0 0 6-23 * * *` (cada hora de 06:00 a 23:00). En cada pasada:
si ya hay foto de hoy (día de Lima) o no hay conexión `ACTIVA`, no hace nada; si no, la toma. Así la
de las 06:00 es la normal y las demás son los reintentos (FR-007, SC-003).

- La foto de la cuenta: `user/info` con los campos de `user.info.stats`.
- La de los vídeos: los mismos 40 recientes que Contenido (R9).
- Todo en una transacción; repetirla el mismo día **sustituye** la fila (clave `open_id` + día).
- Al conectar, se toma en el acto si no hay foto de hoy.
- En pruebas, `foto-cron: "-"` (apagada) y se invoca el método directamente.

**Rationale**: TikTok solo da las cifras de ahora [F3][F4]; la evolución solo puede salir de fotos
propias. Una hora de la mañana deja el día anterior cerrado.

**Alternatives considered**: **una foto en cada lectura en vivo**: dependería de que alguien abra la
pantalla. Se descarta como fuente; la tarea es la que garantiza SC-003.

## R7. Caché de 10 minutos y la copia es la última foto

**Decision**: `CacheTiktok` repite el mecanismo de `CacheRedes` (un cálculo por clave, «Actualizar»
olvida, un fallo no se guarda). Las claves son `tiktok:perfil` y `tiktok:videos`. **Si TikTok falla,
la copia es la última foto guardada** (cuenta y vídeos), marcada `copia: true`, con su hora y el
motivo. No se usa `redes_copia` (su CHECK no admite otras claves) ni una tabla de JSON nueva.

**Rationale**: las fotos ya son una copia buena con fecha. Ahorra una tabla y cumple FR-010.

## R8. Cuentas que no se inventan

**Decision**: `ResumenesTiktok` arma Resumen y Contenido:

- **Cifras de ahora**: las de la lectura en vivo (o la copia).
- **Cambio en el periodo**: cifra de ahora menos la de la **primera foto dentro del periodo**, con la
  fecha de esa foto. Con menos de dos puntos (la foto y ahora, de días distintos), no hay cambio y se
  dice desde qué día hay datos.
- **Serie de seguidores**: un punto por día **con foto**; los días sin foto no aparecen y la gráfica
  deja el hueco.
- **Vistas ganadas por vídeo**: vistas de ahora menos las de su primera foto dentro del periodo. Sin
  foto en el periodo, el campo no viene.
- **Un campo que TikTok no da no viene en el JSON** (el backend omite los nulos, como en la 006); la
  consola lo pinta «—». Nunca 0.
- **«No disponible» fijo**: `noDisponibles` lista `ALCANCE`, `TIEMPO_DE_VISIONADO`,
  `FUENTES_DE_TRAFICO` y `AUDIENCIA`, porque ninguno de los campos de [F3][F4] los da. La consola los
  pinta como tarjetas «No disponible» con la razón (FR-015).

## R9. Qué vídeos: los 40 más recientes

**Decision**: dos páginas de `POST /v2/video/list/` con `max_count=20` (el máximo [F4]) y los campos
`id, create_time, cover_image_url, share_url, title, video_description, duration, view_count,
like_count, comment_count, share_count` [F11]. Son los vídeos **públicos**, de más nuevo a más viejo
[F4]. El tope es configurable (`renaser.redes.tiktok.videos-maximos`, 40 por defecto).

- **La portada caduca a las 6 horas** [F11]: no se guarda en la base; solo viaja en la lectura en vivo.
  En la copia no hay portada y la consola pone un marcador.
- **El título**: `title` si viene; si no, `video_description` (los dos de hasta 150 caracteres [F11]).
- **Un vídeo que deja de salir** (borrado o privado) no se enseña en Contenido; sus fotos quedan.

**Rationale**: con unos 811 vídeos, pedirlos todos cada día serían unas 41 llamadas para cifras que
casi no cambian. Los 40 últimos cubren de sobra un periodo de 30 días al ritmo de la cuenta.

## R10. La consola

**Decision**:

- **El selector** de `redes-page.ts` gana un tercer grupo, `<optgroup label="TikTok">`, con una sola
  opción: `@usuario · seguidores` si está conectada, «TikTok · sin conectar» si no, y no aparece con
  `modo=apagado`. Su valor es **`tt`**, y `leerEleccion` lo acepta además de `ig:{id}` y `fb:{id}`
  de la 008. En esta rama, sin la 008, se añade sobre el selector de la 006 y la fusión junta los
  tres grupos.
- **Con TikTok elegido**: si no está conectada o hay que reconectar, `conexion-tiktok.ts` ocupa
  Resumen y Contenido (botón «Conectar TikTok» o «Reconectar TikTok», el aviso de lo que faltó, y la
  última foto si la hay). Si está conectada, `resumen-tiktok.ts` y `contenido-tiktok.ts`.
- **«Desconectar»** va en la cabecera con TikTok elegido, con confirmación.
- **La vuelta**: al cargar con `?red=tiktok&tiktok=…`, la página elige TikTok, enseña el aviso y quita
  los parámetros de la URL (`replaceUrl`).
- **La gráfica**: `shared/graficos/linea.ts` aprende dos cosas, compatibles con lo de hoy: colocar los
  puntos por fecha (un día sin foto deja un hueco y corta la línea) y un eje que no empieza en cero
  cuando los valores están lejos de él (67 500 seguidores que cambian de 20 en 20 serían una línea
  plana).
- **Las portadas** con `referrerpolicy="no-referrer"` y un marcador si fallan, como las de Meta.

## R11. El Sandbox y la revisión de TikTok: el riesgo

**Lo que dice TikTok**:

- El Sandbox sirve para «try out integrations without having to submit your app for review»; hasta
  5 Sandboxes por app y hasta **10 cuentas** como usuarios de prueba, que tienen que iniciar sesión y
  aceptar los términos de desarrollador [F7].
- En Sandbox no hay Content Posting API para vídeos públicos ni Data Portability API [F7].
- **La documentación no dice si las llamadas en Sandbox devuelven los datos reales** del usuario de
  prueba [F7]: es V5 de R0.
- Para salir del Sandbox se importa su configuración a un borrador de producción y se envía a
  revisión [F7].
- Las guías de revisión dicen que las apps «must not be for private or personal use», que no se
  aprueban apps «still in development or testing», y piden un vídeo de demostración del flujo
  completo, un sitio web desarrollado con los enlaces a privacidad y términos visibles, y que el
  dominio coincida con el sitio dado [F12].

**El riesgo**: una herramienta interna para leer la cuenta propia puede leerse como «uso privado».
Si TikTok no la aprueba, la app se queda en Sandbox.

**Qué pasa con los datos según lo que diga V5**:

| Caso | Efecto |
|---|---|
| El Sandbox da datos reales | El CRM funciona en Sandbox con la cuenta del centro, sin revisión (SC-006). Riesgo residual: TikTok cambia las reglas del Sandbox; entonces la conexión pasa a «Reconectar TikTok» y las fotos guardadas quedan |
| El Sandbox da datos ficticios o vacíos | El CRM no puede enseñar la cuenta real sin pasar la revisión. La implementación sigue (todo funciona con el falso), pero el valor real depende de la aprobación. **Decisión del dueño**: pedir la revisión o parar la 007 |
| TikTok desactiva el Sandbox o retira el usuario de prueba | Las lecturas fallan → «Reconectar TikTok»; las fotos ya guardadas se ven como copia; nada se borra solo |

**Mitigación**: el CRM no cambia entre Sandbox y producción (FR-016): misma URL de autorización, mismos
permisos; solo cambian la clave de cliente y el secreto. El dueño puede pedir la revisión cuando
quiera, con la demo grabada sobre el CRM real.

## R12. La migración V27, provisional

**Decision**: `V27__redes_tiktok.sql` crea `redes_tiktok_conexion`, `redes_tiktok_video`,
`redes_tiktok_foto_cuenta` y `redes_tiktok_foto_video` ([data-model.md](data-model.md)). Solo
aditiva, sin tocar ninguna tabla existente, con tipos que también acepta H2.

**El número es provisional**: `main` está en V23; la 005 usa V24 y V25; la 008, V26 al fusionar.
**Hay una tarea explícita** para comprobar el número contra `main` justo antes del PR. Mientras la
rama viva, la migración no se aplica a una base de desarrollo compartida con otra rama (memoria del
proyecto: una V<n> aplicada antes de tiempo rompe el arranque al editarla).

## R13. Las páginas legales

**Decision**: `privacidad-page.ts` y `terminos-page.ts` (y `eliminacion-datos-page.ts`) añaden un
apartado TikTok: el CRM lee, de la cuenta de TikTok **del propio centro**, el perfil, sus cifras y sus
vídeos públicos, solo para que el equipo vea cómo va; no publica nada; guarda los permisos cifrados y
una foto diaria de las cifras; desconectar retira el permiso en TikTok y borra los permisos; y cómo
pedir que se borren las fotos. Las tres siguen siendo públicas y en el mismo dominio que la dirección
de vuelta (FR-012; requisito de revisión [F12]).

## R14. Quién conectó

**Decision**: `POST …/conexion` lleva `staffUsuario` (como `EliminacionAsistente` y `BotAdmin`). Se
guarda junto al `state` y, cuando la vuelta canjea el código, la auditoría registra
`consola:<staffUsuario>` con `TIKTOK_CONECTADA`, la entidad `TIKTOK_CONEXION` y el id de la conexión.
Desconectar también lleva `staffUsuario`. `TIKTOK_RECONECTAR` lleva el actor `sistema`.

---

## Fuentes

Consultadas el 13/10/2026.

| # | Página | Qué se tomó |
|---|---|---|
| F1 | [Login Kit for Web](https://developers.tiktok.com/doc/login-kit-web) | URL de autorización, parámetros, `state`, vuelta (`code`, `scopes`, `state`, `error`), reglas de la URI de vuelta |
| F2 | [Manage User Access Tokens (OAuth v2)](https://developers.tiktok.com/doc/oauth-user-access-token-management) | Canje, renovación, retirada, duraciones (24 h y 365 días), rotación del de renovación, `code_verifier` solo móvil y escritorio |
| F3 | [Get User Info](https://developers.tiktok.com/doc/tiktok-api-v2-get-user-info) | `GET /v2/user/info/`, campos y permiso de cada uno |
| F4 | [List Videos](https://developers.tiktok.com/doc/tiktok-api-v2-video-list) | `POST /v2/video/list/`, `max_count` hasta 20, solo públicos, por `create_time` descendente |
| F5 | [Query Videos](https://developers.tiktok.com/doc/tiktok-api-v2-video-query) | `POST /v2/video/query/`, hasta 20 ids |
| F6 | [Scopes reference](https://developers.tiktok.com/doc/tiktok-api-scopes) | `user.info.*` de Login Kit; `video.list` listado como Display API |
| F7 | [Sandbox](https://developers.tiktok.com/doc/add-a-sandbox) | 5 Sandboxes, 10 usuarios de prueba, aceptar términos, productos no disponibles, paso a producción |
| F8 | [Login Kit for Desktop](https://developers.tiktok.com/doc/login-kit-desktop) | PKCE obligatorio en escritorio |
| F9 | [Error handling (v2)](https://developers.tiktok.com/doc/tiktok-api-v2-error-handling) | `access_token_invalid`, `scope_not_authorized`, `rate_limit_exceeded`… y su estado HTTP |
| F10 | [Rate limits (v2)](https://developers.tiktok.com/doc/tiktok-api-v2-rate-limit) | 600 por minuto en ventana deslizante en `user/info`, `video/list` y `video/query`; 429 |
| F11 | [Video Object](https://developers.tiktok.com/doc/tiktok-api-v2-video-object) | Campos del vídeo; portada con caducidad de 6 horas |
| F12 | [App review guidelines](https://developers.tiktok.com/doc/app-review-guidelines) | «must not be for private or personal use», demo, sitio y páginas legales |
| F13 | [Display API overview](https://developers.tiktok.com/doc/display-api-overview) | Las tres rutas de la Display API; no menciona analíticas |

---

## Resultados de las llamadas reales

> Se rellena en la fase 1 de [tasks.md](tasks.md) (T001–T009). **Solo se apunta lo que se vio.**
> Nunca un secreto, un código, un permiso ni un `open_id`.

| # | Fecha | Resultado |
|---|---|---|
| V1 | | |
| V2 | | |
| V3 | | |
| V4 | | |
| V5 | | |
| V6 | | |
| V7 | | |
| V8 | | |
| V9 | | |
