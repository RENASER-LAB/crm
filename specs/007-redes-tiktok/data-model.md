# Data Model: TikTok en Redes sociales

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-13

Una migración aditiva, **`V33__redes_tiktok.sql` (número provisional, research R12)**, con cuatro
tablas nuevas. No cambia ninguna tabla existente. Tipos que también acepta H2 (las pruebas corren la
migración sobre H2): `text`, `bigint`, `integer`, `date`, `timestamp with time zone`, `uuid`.

Lo que se confirme en el sondeo (research R0, V4–V6) puede corregir nombres de campos de TikTok, pero
no la forma de las tablas.

## 1. `redes_tiktok_conexion`

La conexión con una cuenta de TikTok. Como mucho una no desconectada.

| Columna | Tipo | Nulo | Regla |
|---|---|---|---|
| `id` | uuid | no | PK. UUIDv7 (`Uuid7.nuevo(reloj)`) |
| `open_id` | text | no | El `open_id` de TikTok [F2]. Identifica la cuenta en esta app |
| `usuario` | text | sí | `username` (`user.info.profile`) |
| `nombre` | text | sí | `display_name` (`user.info.basic`) |
| `permisos` | text | no | Los concedidos, separados por comas, tal como los da el canje (`scope`) |
| `acceso_cifrado` | text | sí | `v1:<base64>` (research R4). Nulo cuando está desconectada |
| `acceso_vence_en` | timestamp with time zone | sí | Ahora + `expires_in` |
| `renovacion_cifrada` | text | sí | `v1:<base64>`. Nulo cuando está desconectada |
| `renovacion_vence_en` | timestamp with time zone | sí | Ahora + `refresh_expires_in` |
| `estado` | text | no | `ACTIVA`, `RECONECTAR` o `DESCONECTADA` (CHECK) |
| `motivo` | text | sí | Por qué está en `RECONECTAR` (texto para la persona; nunca un permiso) |
| `conectada_por` | text | no | `consola:<staffUsuario>` |
| `conectada_en` | timestamp with time zone | no | |
| `renovada_en` | timestamp with time zone | sí | La última renovación buena |
| `desconectada_por` | text | sí | |
| `desconectada_en` | timestamp with time zone | sí | |

**Restricciones**:

- `ck_redes_tiktok_conexion_estado CHECK (estado IN ('ACTIVA','RECONECTAR','DESCONECTADA'))`.
- `ck_redes_tiktok_conexion_permisos_borrados CHECK (estado <> 'DESCONECTADA' OR (acceso_cifrado IS
  NULL AND renovacion_cifrada IS NULL))`: desconectar borra los permisos (FR-006).
- **Una sola no desconectada**: índice único parcial `ON redes_tiktok_conexion ((1)) WHERE estado <>
  'DESCONECTADA'` en PostgreSQL. H2 no tiene índices parciales: la migración usa en su lugar una
  columna `vigente boolean` (`true` si no está desconectada, nula si lo está) con `UNIQUE (vigente)`,
  que funciona igual en los dos motores (varios nulos no chocan). Se decide en la tarea de la
  migración, con su prueba en H2 y, si Postgres está disponible, con `@PostgresDisponible`.

**Transiciones**:

```text
(ninguna) --conectar--> ACTIVA
ACTIVA --renovación rechazada / renovación caducada / no se puede descifrar--> RECONECTAR
RECONECTAR --conectar de nuevo (misma cuenta)--> ACTIVA (misma fila, permisos nuevos)
ACTIVA | RECONECTAR --desconectar--> DESCONECTADA (permisos a nulo)
ACTIVA | RECONECTAR --conectar con otra cuenta--> la anterior DESCONECTADA; fila nueva ACTIVA
```

Conectar con la **misma** cuenta (`open_id` igual) reutiliza la fila no desconectada; con otra, la
anterior pasa a `DESCONECTADA` (sin llamar a `revoke`, porque es otra cuenta y su permiso caducará) y
se crea una nueva.

**Nunca sale de aquí**: `acceso_cifrado` y `renovacion_cifrada` no se mapean a ningún DTO y el
`toString()` de la entidad no los incluye (SC-004).

## 2. `redes_tiktok_video`

Lo que se sabe de cada vídeo que alguna vez salió en la lectura. Una fila por cuenta y vídeo.

| Columna | Tipo | Nulo | Regla |
|---|---|---|---|
| `open_id` | text | no | PK (con `video_id`) |
| `video_id` | text | no | PK. `id` del vídeo [F11] |
| `publicado_en` | timestamp with time zone | sí | `create_time` (epoch UTC en segundos) |
| `titulo` | text | sí | `title` o, si falta, `video_description`. Hasta 150 caracteres [F11] |
| `duracion_s` | integer | sí | `duration` |
| `enlace` | text | sí | `share_url` |
| `visto_en` | timestamp with time zone | no | La última vez que salió en una lectura |

No se guarda `cover_image_url`: caduca a las 6 horas [F11].

## 3. `redes_tiktok_foto_cuenta`

La foto diaria de la cuenta. PK (`open_id`, `dia`): repetirla el mismo día la sustituye (FR-007).

| Columna | Tipo | Nulo | Regla |
|---|---|---|---|
| `open_id` | text | no | PK |
| `dia` | date | no | PK. Día de Lima (`America/Lima`) |
| `seguidores` | bigint | sí | `follower_count`. Nulo si TikTok no lo dio: nunca 0 inventado |
| `seguidos` | bigint | sí | `following_count` |
| `me_gusta` | bigint | sí | `likes_count` |
| `videos` | bigint | sí | `video_count` |
| `usuario` | text | sí | `username` ese día, para enseñar la copia sin conexión |
| `nombre` | text | sí | `display_name` ese día |
| `tomada_en` | timestamp with time zone | no | |

## 4. `redes_tiktok_foto_video`

La foto diaria de cada vídeo de la lectura. PK (`open_id`, `video_id`, `dia`).

| Columna | Tipo | Nulo | Regla |
|---|---|---|---|
| `open_id` | text | no | PK; FK a `redes_tiktok_video` (`open_id`, `video_id`) |
| `video_id` | text | no | PK |
| `dia` | date | no | PK. Día de Lima |
| `vistas` | bigint | sí | `view_count` |
| `me_gusta` | bigint | sí | `like_count` |
| `comentarios` | bigint | sí | `comment_count` |
| `compartidos` | bigint | sí | `share_count` |
| `tomada_en` | timestamp with time zone | no | |

Índice: (`open_id`, `dia`) para leer la foto de un día.

**Volumen**: 1 cuenta × 365 días + 40 vídeos × 365 días ≈ 15 000 filas al año.

**Las fotos no llevan FK a la conexión**: van por `open_id`, para que sobrevivan a desconectar y a
cambiar de cuenta (spec, casos borde).

## 5. Lo que no va a la base

| Dato | Dónde vive | Por qué |
|---|---|---|
| `state` del inicio de sesión | Memoria, 10 minutos, un solo uso, máximo 20 | research R2 |
| Lectura en vivo (perfil y vídeos) | `CacheTiktok`, 10 minutos | research R7 |
| `cover_image_url`, `avatar_url` | Solo en la respuesta en vivo | Caducan [F11] |
| Clave de cliente, secreto, clave de cifrado | Variables de entorno `RENASER_REDES_TIKTOK_*` | FR-003 |

## 6. Tipos de la aplicación (sin persistencia)

- `PerfilTiktok(openId, usuario, nombre, foto, seguidores, seguidos, meGusta, videos)`: los
  `Long` pueden ser nulos.
- `VideoTiktok(id, publicadoEn, titulo, duracionS, enlace, portada, vistas, meGusta, comentarios,
  compartidos)`.
- `PaginaVideos(videos, cursor, hayMas)`.
- `TokensTiktok(openId, permisos, acceso, accesoVenceEn, renovacion, renovacionVenceEn)`: su
  `toString()` enmascara los dos permisos.
- `EstadoVuelta(staffUsuario, creadoEn)`: lo guardado con cada `state`.

## 7. Configuración: `renaser.redes.tiktok.*` (`TiktokProperties`)

| Propiedad | Variable | Por defecto | Notas |
|---|---|---|---|
| `modo` | `RENASER_REDES_TIKTOK_MODO` | `apagado` | `fake`, `tiktok` o `apagado` (R5). `fake` solo en `application-dev.yaml` y en el perfil de pruebas: producción nunca enseña la cuenta ficticia por descuido (decisión del 13/10) |
| `client-key` | `RENASER_REDES_TIKTOK_CLIENT_KEY` | vacía | Va en la URL de autorización (OAuth lo exige); no se registra |
| `client-secret` | `RENASER_REDES_TIKTOK_CLIENT_SECRET` | vacía | Secreto. Nunca en un registro ni en una respuesta |
| `redirect-uri` | `RENASER_REDES_TIKTOK_REDIRECT_URI` | `https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback` | `https`, sin `?` ni `#`, < 512 caracteres; se valida al arrancar |
| `clave-cifrado` | `RENASER_REDES_TIKTOK_CLAVE_CIFRADO` | vacía | 32 bytes en base64 (R4) |
| `foto-cron` | `RENASER_REDES_TIKTOK_FOTO_CRON` | `0 0 6-23 * * *` | Zona `America/Lima`. `-` la apaga (pruebas) |
| `videos-maximos` | — | `40` | R9 |
| `connect-timeout-ms` / `read-timeout-ms` | — | `3000` / `10000` | Como Meta |

`TiktokProperties.toString()` enmascara `client-secret` y `clave-cifrado`.
