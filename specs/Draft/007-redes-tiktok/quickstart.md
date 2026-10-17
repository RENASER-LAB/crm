# Quickstart: validar TikTok en Redes sociales de punta a punta

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-13

Esta guía es para validar, no para implementar. Las rutas están en
[contracts/redes-tiktok-api.yaml](contracts/redes-tiktok-api.yaml) y los datos, en
[data-model.md](data-model.md).

## Antes de empezar

1. **Respalda la base local** antes de correr las pruebas con `@PostgresDisponible`: usan la misma
   base de desarrollo (`localhost:5434`) y la vacían. En producción, la migración solo se aplica
   después de un respaldo (constitución VI).
2. **No apliques V27 a una base que compartes con otra rama** mientras la migración no esté cerrada
   (research R12).
3. **Arranca el backend con el perfil `dev`**: `renaser.redes.tiktok.modo` es `fake` y la cuenta es
   la ficticia `@renaser_demo`.
4. **Arranca la consola** con `ng serve` (Maestro espera el puerto 4300, `e2e/maestro/README.md`).
5. **Los secretos** (clave de cliente, secreto de la app, código, permisos, clave de cifrado) solo
   existen en la terminal de quien hace la prueba o en el `.env` del servidor. **Nunca** van a un
   archivo del repositorio, a una prueba, a un registro, a una incidencia ni al chat.

## 1. Sondeo con la app en Sandbox

Es la fase 1 de [tasks.md](tasks.md) (T001–T009) y confirma V1–V9 de
[research R0](research.md#r0-lo-que-se-confirma-con-una-llamada-real). Lo hace el dueño (o Andy con
él) **en su terminal y su navegador**. Nada escribe en la cuenta de TikTok: `user/info` es GET;
`video/list` es una lectura que TikTok hace por POST; canjear, renovar y retirar son POST a
`/v2/oauth/…`, que solo tocan el permiso del CRM.

### 1.1 En el portal (sin terminal)

En [TikTok for Developers](https://developers.tiktok.com/apps), app «Renaser CRM Sandbox», Sandbox:

| Ajuste | Valor |
|---|---|
| Productos | **Solo Login Kit** |
| Permisos | `user.info.basic`, `user.info.profile`, `user.info.stats`, `video.list` y ninguno más |
| Plataforma | Web |
| Redirect URI (Login Kit → Web) | `https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback` |
| Categoría | Business |
| Sitio web | `https://crm.23-21-173-90.sslip.io` |
| Términos | `https://crm.23-21-173-90.sslip.io/terminos` |
| Privacidad | `https://crm.23-21-173-90.sslip.io/privacidad` |
| Descripción | «Herramienta interna de Renaser: ver en su CRM las estadísticas de su cuenta de TikTok. Solo lectura, no publica nada.» |
| Usuario de prueba | @centrorenaser_oficial (inicia sesión y acepta los términos de desarrollador) |

Se apunta en research V1 y V2: si `video.list` se pudo marcar con Login Kit y si el usuario de prueba
quedó aceptado. **No** se apuntan la clave de cliente ni el secreto.

### 1.2 Meter los secretos sin que queden escritos

```bash
read -rs TT_CLIENT_KEY      # pegar la clave de cliente y Enter (no se ve)
read -rs TT_CLIENT_SECRET   # pegar el secreto y Enter
export TT_CLIENT_KEY TT_CLIENT_SECRET
TT_REDIRECT='https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback'
TT_STATE=$(openssl rand -hex 16)
```

Cada llamada pasa los secretos a `curl` **por la entrada estándar** (`curl -K -`, con `printf`, que
es interno del shell): no salen en la lista de procesos ni en el historial.

### 1.3 Autorizar (V3)

```bash
TT_URL="https://www.tiktok.com/v2/auth/authorize/?client_key=${TT_CLIENT_KEY}&scope=user.info.basic,user.info.profile,user.info.stats,video.list&response_type=code&redirect_uri=$(jq -rn --arg u "$TT_REDIRECT" '$u|@uri')&state=${TT_STATE}"
firefox --private-window "$TT_URL"   # o: chromium --incognito "$TT_URL"
```

- **Ventana privada**: sin ella, el service worker de la consola podría servir `index.html` en la
  vuelta y la URL con el código se perdería. Además no queda en el historial.
- Entrar con @centrorenaser_oficial y aceptar. La vuelta cae en producción, donde la ruta **aún no
  existe**: se verá un error 404, y eso es lo esperado.
- Copiar la URL completa de la barra de direcciones y meterla sin que se vea:

```bash
read -rs TT_VUELTA; export TT_VUELTA TT_STATE
python3 - <<'PY'
import os, urllib.parse as u
q = u.parse_qs(u.urlparse(os.environ["TT_VUELTA"]).query)
print("state coincide:", q.get("state", [""])[0] == os.environ["TT_STATE"])
print("scopes:", q.get("scopes", ["(no viene)"])[0])
print("viene code:", "code" in q, "| error:", q.get("error", ["-"])[0])
PY
TT_CODE=$(python3 -c 'import os,urllib.parse as u;print(u.parse_qs(u.urlparse(os.environ["TT_VUELTA"]).query)["code"][0])')
unset TT_VUELTA TT_URL
```

### 1.4 Canjear el código (V4)

```bash
TT_RESP=$(printf 'url = "https://open.tiktokapis.com/v2/oauth/token/"\nrequest = "POST"\nheader = "Content-Type: application/x-www-form-urlencoded"\ndata-urlencode = "client_key=%s"\ndata-urlencode = "client_secret=%s"\ndata-urlencode = "code=%s"\ndata-urlencode = "grant_type=authorization_code"\ndata-urlencode = "redirect_uri=%s"\n' \
  "$TT_CLIENT_KEY" "$TT_CLIENT_SECRET" "$TT_CODE" "$TT_REDIRECT" | curl -sS -K -)
jq '{expires_in, refresh_expires_in, scope, token_type, viene_open_id: (.open_id != null), error, error_description}' <<<"$TT_RESP"
TT_ACCESS=$(jq -r '.access_token // empty' <<<"$TT_RESP"); TT_REFRESH=$(jq -r '.refresh_token // empty' <<<"$TT_RESP")
unset TT_RESP TT_CODE
```

Hay que hacerlo enseguida: el código caduca pronto.

### 1.5 Leer el perfil (V5, la pregunta clave: ¿datos reales en Sandbox?)

```bash
printf 'header = "Authorization: Bearer %s"\n' "$TT_ACCESS" | curl -sS -K - \
  'https://open.tiktokapis.com/v2/user/info/?fields=open_id,union_id,avatar_url,display_name,username,bio_description,is_verified,profile_deep_link,follower_count,following_count,likes_count,video_count' \
  | jq '.data.user |= (if . then del(.open_id, .union_id) | .avatar_url |= (if . then "(viene)" else . end) else . end)'
```

Comparar `follower_count`, `likes_count` y `video_count` con la app de TikTok (unos 67 500
seguidores, unos 811 vídeos). Apuntar si son **reales**, ficticios o cero.

### 1.6 Leer los vídeos (V6)

```bash
printf 'header = "Authorization: Bearer %s"\nheader = "Content-Type: application/json"\n' "$TT_ACCESS" | curl -sS -K - -X POST \
  'https://open.tiktokapis.com/v2/video/list/?fields=id,create_time,cover_image_url,share_url,title,video_description,duration,view_count,like_count,comment_count,share_count' \
  -d '{"max_count":20}' \
  | jq '{error: .error.code, videos: (.data.videos | length), has_more: .data.has_more, cursor: .data.cursor, primero: (.data.videos[0] | del(.cover_image_url)), campos: (.data.videos[0] | keys)}'
```

Repetir con `-d '{"max_count":20,"cursor":<cursor de arriba>}'` para ver la segunda página. Apuntar
si salen vídeos reales, el orden y qué campos faltan.

### 1.7 Renovar (V7) y un permiso inválido (V8)

```bash
TT_RESP=$(printf 'url = "https://open.tiktokapis.com/v2/oauth/token/"\nrequest = "POST"\nheader = "Content-Type: application/x-www-form-urlencoded"\ndata-urlencode = "client_key=%s"\ndata-urlencode = "client_secret=%s"\ndata-urlencode = "grant_type=refresh_token"\ndata-urlencode = "refresh_token=%s"\n' \
  "$TT_CLIENT_KEY" "$TT_CLIENT_SECRET" "$TT_REFRESH" | curl -sS -K -)
TT_NUEVO=$(jq -r '.refresh_token // empty' <<<"$TT_RESP")
[ "$TT_NUEVO" = "$TT_REFRESH" ] && echo "renovación: el mismo" || echo "renovación: cambió"
jq '{expires_in, refresh_expires_in, scope, error}' <<<"$TT_RESP"
TT_ACCESS=$(jq -r '.access_token // empty' <<<"$TT_RESP"); TT_REFRESH=$TT_NUEVO; unset TT_RESP TT_NUEVO

curl -sS -w '\nHTTP %{http_code}\n' -H 'Authorization: Bearer no-vale' \
  'https://open.tiktokapis.com/v2/user/info/?fields=open_id' | jq -R 'fromjson? // .'
```

### 1.8 Retirar el permiso de prueba y limpiar (V9)

```bash
printf 'url = "https://open.tiktokapis.com/v2/oauth/revoke/"\nrequest = "POST"\nheader = "Content-Type: application/x-www-form-urlencoded"\ndata-urlencode = "client_key=%s"\ndata-urlencode = "client_secret=%s"\ndata-urlencode = "token=%s"\n' \
  "$TT_CLIENT_KEY" "$TT_CLIENT_SECRET" "$TT_ACCESS" | curl -sS -K - -w '\nHTTP %{http_code}\n'
unset TT_CLIENT_KEY TT_CLIENT_SECRET TT_ACCESS TT_REFRESH TT_STATE TT_REDIRECT
```

**Lo que se apunta** va a la tabla «Resultados de las llamadas reales» de
[research.md](research.md#resultados-de-las-llamadas-reales): nombres de campos, la forma del JSON,
duraciones, los códigos de error y si las cifras son reales. **Nunca** un secreto, un código, un
permiso ni el `open_id`.

## 2. Pruebas automáticas

Las tres tienen que pasar antes de publicar:

```bash
DATABASE_URL='jdbc:postgresql://localhost:1/nada' ./mvnw -q verify
```
```bash
cd crm-ui && npx ng test --watch=false
```
```bash
cd e2e/maestro && maestro test --config config.yaml .
```

Al contar las pruebas de Maven, suma solo los informes de esta ejecución.

| Suite | Qué comprueba |
|---|---|
| `TiktokPropertiesTest` | Valores por defecto, validación de la dirección de vuelta, `toString()` sin secretos |
| `MigracionTiktokIT` | V27 en H2: tablas, CHECK de estado y de permisos borrados, una sola conexión vigente |
| `CifradoDeTokensTest` | Ida y vuelta, IV distinto cada vez, AAD, clave equivocada → fallo controlado |
| `ClienteTiktokTest` | Solo los cinco destinos; secretos en el cuerpo o la cabecera, nunca en la URL; errores de TikTok; 429 y 5xx con un reintento; nada secreto en los registros |
| `SoloLecturaTiktokTest` | ArchUnit: en `redes`, solo `ClienteTiktok` (y `LectorInstagramMeta` de la 006) tocan un cliente HTTP |
| `TiktokFalsoTest`, `TiktokConfigTest` | El falso y la elección de modo; sin app → «No disponible todavía» |
| `EstadosDeVueltaTest` | `state` de un solo uso, 10 minutos, máximo 20 |
| `ConexionesTiktokIT` | Conectar, misma cuenta / otra cuenta, renovar con rotación, una sola renovación a la vez, `RECONECTAR`, desconectar, auditoría |
| `TiktokVueltaIT` | La vuelta pública: `state` válido, inválido, usado y caducado; cancelada; faltan permisos; 302 sin código; `no-store` |
| `TiktokConexionIT` | `GET …/estado`, `POST` y `DELETE …/conexion` |
| `FotoDiariaTiktokIT` | Una foto por día y sustitución, reintento, sin conexión no hace nada, foto al conectar |
| `ResumenesTiktokTest`, `CacheTiktokTest` | Cambios, huecos, vistas ganadas, «No disponible», copia desde la última foto |
| `TiktokResumenIT`, `TiktokVideosIT` | Las dos rutas de lectura, con copia y sin ella |
| `SinSecretosTiktokIT` | SC-004: ningún permiso, secreto ni código en respuestas ni registros |
| `*.spec.ts` de `features/redes` y `core/redes` | Selector con el grupo TikTok, conexión, Resumen, Contenido, texto plano, gráfica con huecos |
| `11-redes-tiktok.yaml` (Maestro) | Con el falso: conectar, ver Resumen y Contenido, desconectar |

## 3. A mano, con el falso (`dev`)

1. **Conectar** (historia 1): `/redes`, elegir «TikTok · sin conectar», pulsar «Conectar TikTok». Sin
   salir del CRM vuelve con «Conectada como @renaser_demo». En la auditoría, `TIKTOK_CONECTADA` con
   `consola:<tu nombre>`.
2. **Enlace caducado**: abrir `/api/redes/tiktok/callback?code=x&state=inventado` → vuelve a
   `/redes` con «El enlace de conexión no es válido o caducó».
3. **Resumen** (historia 2): con una sola foto, las cuatro cifras y «La evolución se verá a partir de
   mañana»; alcance, tiempo de visionado, fuentes de tráfico y audiencia en «No disponible».
4. **Contenido** (historia 3): los vídeos por vistas; un título ficticio con `<b>&</b>` se ve como
   texto.
5. **Desconectar**: con confirmación; vuelve a «sin conectar» y las fotos siguen en la base.
6. **Sin app**: con `RENASER_REDES_TIKTOK_MODO=tiktok` y sin las variables, la opción dice «No
   disponible todavía» e Instagram sigue igual.
7. **Revisión visual**: escritorio y 375 px, claro y oscuro, teclado, letra de 14 px como mínimo y
   controles de 40/44 px.

## 4. En producción, con la app en Sandbox

Después de desplegar (con respaldo) y de que el dueño ponga las variables `RENASER_REDES_TIKTOK_*` en
el `.env` de la instancia:

1. `GET /api/admin/redes/tiktok/estado` → `modo: tiktok`, `app: LISTA`.
2. Conectar con @centrorenaser_oficial (SC-001: en menos de 2 minutos).
3. Comparar las cifras de ahora con TikTok Studio el mismo día (SC-005, SC-006).
4. Al día siguiente, comprobar que existe la foto de las 06:00 (SC-003).
5. Volver a mirar `estado` pasados unos días: `renovada_en` cambia sola (SC-007).
