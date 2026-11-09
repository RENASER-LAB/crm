# Despliegue en producción

> Escrito el 16/09/2026 para poner el CRM en línea el día del primer RENASER WEEK.
> Cubre la forma del despliegue, las variables, el orden de los pasos y lo que **no** funciona
> todavía.

## 1. La forma: un solo servicio

```
┌──────────────────────────────────────────┐        ┌──────────────┐
│  Web Service (Docker)                    │───────▶│  PostgreSQL  │
│                                          │        └──────────────┘
│  /api/**            REST del CRM         │
│  /webhooks/**       WhatsApp (P1)        │
│  /docs, /openapi.yaml                    │
│  /inscribirse/*.html  las dos landings   │
│  /entrada, /escaner, /asistentes … Angular│
└──────────────────────────────────────────┘
```

Todo bajo el mismo origen **a propósito**, no por comodidad:

- **No hay CORS en el backend.** No existe ningún `CorsConfig` en `src/`. Servir la landing desde
  otro dominio —Systeme.io, un Static Site aparte— haría que el navegador bloquease
  `POST /api/intake` y el registro no guardaría nada.
- **La cámara del escáner exige HTTPS.** Un solo servicio con certificado resuelve consola,
  escáner y entrada de una vez.
- **El enlace del correo** (`/entrada#<pase>`) queda en el mismo dominio que la API, así que no
  hay ninguna pieza que configurar por separado.

Quien sirve el front es Spring, desde `src/main/resources/static/`, donde el `Dockerfile` deja la
compilación de Angular. `api/SpaFallbackConfig` devuelve el `index.html` para las rutas del router
— sin eso, **abrir `/entrada` desde el correo da 404**.

## 2. Construir la imagen

```bash
docker build -t renaser-crm .
docker run -p 8080:8080 --env-file .env renaser-crm
```

El `Dockerfile` tiene tres etapas: Node compila las landings y Angular, un JDK 25 empaqueta el jar
con ese front dentro, y la imagen final es un JRE con el jar, `vault/` y `contracts/`. Los dos
directorios se copian porque la aplicación los lee **de disco**, no del classpath:
`VaultEventConfigSource` saca de `vault/eventos/<slug>.md` los horarios y los offsets, y
`DocumentacionController` sirve `contracts/openapi-crm.yaml` en `/openapi.yaml`.

## 2.bis. Si la landing se sube a Systeme.io

Es el caso de la campaña de Meta: la landing vive fuera y el CRM sólo recibe el registro.

### Lo que hay que configurar, o no se inscribe nadie

| Dónde | Qué | Si falta |
|---|---|---|
| Backend | `CORS_ORIGENES=https://<tu-dominio>.systeme.io` | El navegador **bloquea** el `POST`. El formulario parece funcionar y no se guarda nadie |
| `Landing page/config.json` | `apiBase: "https://<dominio-del-crm>"` | El `fetch` va al dominio de Systeme.io y responde 404 |
| `Landing page/config.json` | `baseEntrada: "https://<dominio-del-crm>"` | El botón «Abrir mi entrada» y el enlace del correo no llevan a ninguna parte |

El origen va **sin barra final** y con el esquema exacto: `https://renaser.systeme.io`, no
`renaser.systeme.io` ni `https://renaser.systeme.io/`. Un origen mal escrito se comporta igual que
no tenerlo.

Comprobación antes de lanzar la campaña:

```bash
curl -si -X OPTIONS https://<dominio-del-crm>/api/intake \
  -H "Origin: https://<tu-dominio>.systeme.io" \
  -H "Access-Control-Request-Method: POST" | grep -i access-control-allow-origin
```

Tiene que devolver tu origen. Si no devuelve nada, **no lances la campaña**.

### El HTML se sube tal cual; no se rehace en el editor

`npm run landing` deja en `Landing page/publicar/` dos HTML **completos y autosuficientes**, con el
consentimiento, la normalización del teléfono y el panel del QR ya dentro. Eso es lo que se sube.

**Si alguien reconstruye la página con el editor de Systeme.io, se rompe**, porque el guion se
engancha a piezas concretas:

- el **primer `<form>`** de la página — si Systeme.io mete antes otro formulario suyo (newsletter,
  búsqueda), el guion se cablea al equivocado;
- los campos `#fullname`, `#email`, `#phone` y `#session`;
- las etiquetas del `<select>` de sesión, de donde sale la fecha.

Un formulario nativo de Systeme.io no tiene nada de eso: no monta la casilla de consentimiento
—y sin ella el CRM responde `422`—, no normaliza el teléfono a E.164 —`400`— y no enseña el QR.

> Si el equipo de marketing necesita editar textos o imágenes, se editan en el HTML original de
> `Landing page/`, se vuelve a correr `npm run landing` y se sube el resultado. Ese es el circuito.

### Las hojas de Google del guion de diseño se siguen llenando

Si el guion de diseño mandaba cada inscripción a hojas de Google (Apps Script,
`https://script.google.com/macros/s/…/exec`), la página final las sigue llenando: el registro del CRM
manda una copia a cada una con los campos de siempre (`nombre`, `apellido`, `nombre_completo`,
`email`, `correo`, `telefono`, `sesion`, `origen` con las UTM del anuncio y `hoja`), una sola vez por
visita y aunque el CRM falle. Las direcciones, la pestaña (`hoja`) y el texto fijo de `origen` se leen
del propio guion de diseño. Lo demás de ese guion queda callado: su registro directo al CRM y su salto
a WhatsApp los reemplaza el registro del CRM (entrada con QR y botón al bot).

### Qué se puede perder por el camino

Systeme.io puede reescribir o sanear el HTML que se le pega. Antes de dar la landing por buena,
en la página ya publicada:

1. Que aparezca la casilla de consentimiento (la monta el guion, no el HTML de diseño).
2. Que el `<select>` de sesión tenga los cuatro días.
3. Un registro de prueba de principio a fin, con un correo real.
4. Que ese registro salga en la consola y que su QR valide en el escáner.
5. Si la landing es una variante con medición (abajo): que la variante diga «Publicada en …» después de
   la primera visita.

### Variante de campaña: medición en Meta y en el CRM (spec 025)

Cuando la landing se sube como variante de una campaña del CRM, el CRM la mide en Meta y en el CRM
con las mismas etapas, y se pega **una sola vez**:

1. **Subir el HTML** en la página de la variante. El CRM detecta los Pixel que inicia, los eventos
   estándar que ya envía (`PageView`, `Lead`…), sus secciones y los enlaces de WhatsApp, de pago y de
   inscripción.
2. **Configurar «Medición en Meta y en el CRM»** y pulsar «Guardar la medición»:
   - el Pixel: si el HTML trae uno, queda fijo (para cambiarlo se cambia el diseño); si no, se elige
     de la lista de la cuenta de Meta del CRM o se escribe su número;
   - el prefijo de los eventos, único entre las landings que usan el mismo Pixel;
   - hasta 7 etapas. Cada una va a Meta como `Etapa_<prefijo>_<Nombre>` (hasta 50 caracteres) y al
     CRM con el mismo nombre.
3. **Aprobar** la versión.
4. **Descargar el HTML final** y pegarlo en el bloque «Código HTML» de Systeme.io. Lleva marcas en
   las secciones y los enlaces y un solo `<script src="https://<dominio-del-crm>/l/<código>/medicion.js?v=<n>" async>`.
   Las etapas no van dentro.

Después:

- **Los cambios en el CRM se aplican en la siguiente visita.** Etapas, prefijo o Pixel se leen del
  CRM en cada visita (`medicion.js` se guarda en caché 60 s como máximo): no hay que volver a pegar
  nada. Solo un diseño nuevo pide subir otra versión, aprobarla y pegarla otra vez.
- Si el HTML final se descargó **antes** de guardar la medición, no lleva el guion: se guarda, se
  descarga otra vez y se pega.
- Si la página ya inicia su Pixel (en el HTML o en el código de cabecera de Systeme.io), el guion lo
  usa y el CRM no envía eventos estándar: los del diseño quedan como estaban. Si el Pixel lo agrega
  el CRM, envía `PageView` y, cuando el CRM confirma la inscripción, `Lead`, una vez cada uno.
- `medicion.js` y las etapas (`POST /l/<código>/etapas`) no necesitan `CORS_ORIGENES`: son un
  `<script>` y un `sendBeacon` fuera de `/api/`. El formulario sí, como arriba.
- Comprobación: tras la primera visita, la variante dice «Publicada en <dominio y ruta>» y el Pixel
  activo en la página real, y avisa si no es el configurado. Si después de visitarla sigue «Todavía
  no hay visitas», Systeme.io recortó el código: revisar que el `<script src>` siga en la página. En Meta («Probar
  eventos» o Meta Pixel Helper) aparecen las etapas `Etapa_<prefijo>_…`.

**Para ver lo que registró Meta en producción** hacen falta dos cosas. Sin ellas, todo lo demás
funciona y los resultados de la campaña muestran el motivo en llano:

- `RENASER_META_ANUNCIOS_TOKEN` (§3), el token del usuario del sistema «Renaser Lab Backend» (app
  «Renaser Command Center», con `ads_read`). Sin él, «Falta conectar la cuenta de Meta del CRM» y
  el Pixel se escribe a mano en vez de elegirlo de la lista.
- Los Pixel de las landings asignados a ese usuario del sistema (Configuración del negocio →
  Orígenes de datos → Píxeles). Si falta uno, «La cuenta de Meta del CRM no tiene acceso al
  Pixel …».

El CRM lee Meta cada 30 minutos y con «Actualizar ahora». Los datos de Meta empiezan en la primera
lectura menos 7 días y casi siempre son algo menores que los del CRM: bloqueadores de anuncios,
iPhone y la demora con la que Meta procesa los datos.

## 3. Variables de entorno

Las que **no pueden faltar** en producción:

| Variable | Qué pasa si falta |
|---|---|
| `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | no arranca |
| `TICKET_PRIVATE_KEY`, `TICKET_PUBLIC_KEY` | **no arranca**: sólo se generan solas en `dev` y `test` |
| `PORT` | lo inyecta la plataforma; sin él escucha en 8080 y el servicio no recibe tráfico |

Las del correo, en `.env.example` con más detalle:

```
CORREO_HABILITADO=true
CORREO_REMITENTE=<la misma cuenta que autentica>
CORREO_BASE_ENTRADA=https://<dominio-del-servicio>
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=<cuenta>
MAIL_PASSWORD=<contraseña de aplicación, no la normal>
```

> **Gmail:** hace falta verificación en 2 pasos y una *contraseña de aplicación*; la contraseña
> normal la rechaza el servidor. El límite ronda los 500 destinatarios diarios, así que para un
> aforo grande conviene un proveedor transaccional.

Las de Meta para medir las landings (spec 025, §2.bis). Son opcionales: sin el token, el CRM
arranca y todo funciona salvo lo que registró Meta y la lista de Pixel del selector.

| Variable | Por defecto | Qué hace |
|---|---|---|
| `RENASER_META_ANUNCIOS_TOKEN` | vacío | Token del usuario del sistema «Renaser Lab Backend» con `ads_read`. Solo en el servidor: nunca llega al navegador ni sale en una respuesta |
| `RENASER_META_ANUNCIOS_CUENTAS` | vacío = las que ve el token | Cuentas publicitarias (`act_…`, separadas por comas) de donde sale la lista de Pixel |
| `RENASER_META_ANUNCIOS_CRON` | `0 */30 * * * *` | Cuándo lee Meta el trabajo programado; `-` lo apaga y queda solo «Actualizar ahora». Aunque se cambie, la consola sigue diciendo «Se lee sola cada 30 minutos» y anuncia la próxima lectura en la media hora siguiente |
| `RENASER_META_ANUNCIOS_GRAPH_VERSION` | la de `RENASER_REDES_META_GRAPH_VERSION` (`v26.0`) | Versión de la Graph API |
| `RENASER_META_ANUNCIOS_BASE_URL` | `https://graph.facebook.com` | Solo para pruebas |

Si el CRM corre en más de una instancia, la lectura programada la hace una sola (ShedLock, tabla
`crm.shedlock`).

### La zona horaria del contenedor decide cuándo caducan los QR

**Esto se detectó probando la imagen y habría dejado gente en la puerta.**

Las horas de cada día se guardan como `LocalTime`, y `hibernate.jdbc.time_zone: UTC` las convierte
al escribirlas. Una JVM en `America/Lima` escribe las 18:00 y lee las 18:00 — consistente consigo
misma. Una JVM en **UTC** lee esa misma fila como las **23:00**.

Como el `exp` del ticket es el fin del día del evento, el desfase se traslada entero al QR:

| JVM del contenedor | Lee el día como | `exp` del QR |
|---|---|---|
| UTC (lo que dan Render, Railway, Heroku por defecto) | 23:00 – 02:00 | **2026-09-16 02:00** ← de madrugada |
| `America/Lima` | 18:00 – 21:00 | 2026-09-16 21:00 ✔ |

Con la primera, un escaneo a las 18:30 devuelve `VENCIDO`. Verificado, no es teórico.

El `Dockerfile` fija `TZ=America/Lima` y `-Duser.timezone=America/Lima` por eso. **Si se despliega
sin esa variable, o si se cambia `ZONA_HORARIA` sin cambiarla también, los QR caducan antes de
tiempo.** Las dos van juntas siempre.

Comprobación rápida tras cada despliegue, antes de abrir el registro:

```bash
curl -s https://<dominio>/api/eventos | grep -o '"inicio":"[^"]*"' | head -1
```

Tiene que decir lo mismo que `vault/eventos/renaser-week.md`. Si no coincide, no se abre el
registro.

### Las claves del ticket se fijan una vez y no se tocan

Se generan con:

```bash
java -e 'var p=java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();'
```

o con el fragmento de `Ed25519TicketSigner`. **Cambiarlas invalida todos los QR ya repartidos**,
sin excepción y sin aviso: el escáner los da por firmados por otro. Se fijan antes de emitir el
primer ticket real y se guardan donde no se pierdan.

## 4. Orden de los pasos, y el punto de no retorno

1. Base de datos vacía. Flyway crea el esquema al arrancar.
2. `TICKET_PRIVATE_KEY` y `TICKET_PUBLIC_KEY` fijadas en el entorno.
3. Crear el evento — ver §5.
4. Prueba completa: registro real, correo recibido, escaneo **con un móvil de verdad**.
5. **Recién ahora se publica la landing.**

A partir del paso 5 no se puede reiniciar la base ni cambiar las claves: hacerlo deja sin entrada
a quien ya se registró. Todo lo que haya que rehacer, se rehace antes.

## 5. Crear el evento en producción

**No hay `POST /api/eventos`.** Los únicos caminos son:

- **El sembrador**, con `RENASER_SEED_ENABLED=true` y `RENASER_SEED_SLUG=renaser-week`. Lee
  `vault/eventos/renaser-week.md` y crea el evento con sus días. Ojo: **también inserta tres
  asistentes de ejemplo** (Ana Quispe, Bruno Salas, Carla Mamani), que hay que borrar después.
- **SQL directo** contra `crm.evento` y `crm.dia_evento`.

Sea cual sea, los valores salen de `vault/eventos/renaser-week.md`, y esa nota **avisa por escrito
de que sus horas y su sede son inventadas**. Antes de abrir el registro hacen falta los datos
reales, porque:

- `fin` de cada día **fija cuándo caduca el QR** (`exp` del token).
- `cierre_registro_min` decide cuándo el formulario deja de aceptar inscripciones.

### Registrar en la puerta

La regla del intake es `ahora < inicio − cierre_registro_min`. Con el valor por defecto de `60`,
el registro del día cierra **una hora antes de empezar**: quien llegue sin inscribirse recibe
`REGISTRO_CERRADO`.

Para poder inscribir en la puerta, el valor va en negativo:

```yaml
cierre_registro_min: -180   # abierto hasta 3 h después del inicio
```

Está verificado en `CierreRegistroNegativoTest`: el signo sobrevive al frontmatter y la ventana se
extiende hacia dentro del evento.

## 6. Lo que todavía no funciona

**WhatsApp no manda nada.** No es que falten credenciales: el puerto `MessagingContextSource` no
tiene implementación real —sólo el stand-in en memoria de `devsupport`, que no se carga fuera de
`dev`/`demo`/`test`—. Cada registro deja en el log `schedule.sin_contexto` y no programa ningún
envío.

En cadena:

- **No hay recordatorios, ni ubicación, ni encuesta**: toda la agenda arranca en
  `AsistenteConfirmado`, que sólo nace cuando alguien pulsa *Confirmo* en WhatsApp.
- **Nadie pasa de `REGISTRADO` a `CONFIRMADO`.**
- **El job de `NO_SHOW` no marca a nadie**, porque sólo mira a los que están `CONFIRMADO`.

Lo que sí separa a quien vino de quien no es **el escaneo**: quien pasa por la puerta queda
`ASISTIO`. Después del evento, `GET /api/asistentes?eventoId=…&estado=ASISTIO` y el mismo con
`estado=REGISTRADO` dan las dos listas.

**Tampoco hay un botón de «empezó / terminó el evento».** Los únicos endpoints que escriben son
`/api/intake`, `/api/asistentes/{id}/reenviar-qr`, `/api/checkin/scan`, `/scan/lote` y
`/checkin/manual`.

## 7. Plan gratuito: no

Los servicios gratuitos de Render se duermen con la inactividad y arrancar una JVM tarda cerca de
un minuto. En la puerta eso es una cola parada. Las bases gratuitas además caducan. Para el día
del evento, plan de pago.

**La red de seguridad, que sí es buena:** el escáner valida **sin red**. Verifica la firma Ed25519
en el propio dispositivo contra la clave pública que cachea en IndexedDB, y encola los escaneos
hasta que vuelva la conexión. Aunque el servidor se caiga en mitad del evento, la puerta sigue
funcionando — *siempre que ese móvil haya abierto el escáner con red al menos una vez*.

Por eso la prueba en modo avión, en el local y con el móvil que se va a usar, no es opcional.
