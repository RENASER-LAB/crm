# Research: Campañas con landing HTML por evento (v2, tras las clarificaciones del 30/09)

Cada decisión lleva su motivo y lo que se descartó. «Usuario» = la decidió Ricardo en
`/speckit-clarify`.

## R1. Jerarquía Evento → Campaña → Variante → Versión (usuario)

- **Decisión**: `campana` (con `evento_id` y un `dia_evento_id` opcional) → `campana_variante` →
  `campana_version`. RENASER WEEK = 1 evento con 4 días y 4 campañas, una por día.
- **Motivo**: la campaña es la unidad de marketing (qué día o qué público se promociona) y la
  variante es la unidad de diseño (qué landing se usa en qué anuncio). El código de atribución va
  en la variante porque es lo que se mide.
- **Descartado**: campaña = HTML (v1 del plan), porque no admite A/B dentro de la campaña, y un
  evento por día, que es como está hoy RENASER WEEK en la base y obliga a deduplicar entre eventos.

## R2. Almacenamiento del HTML (usuario)

- **Decisión**: S3 con AWS SDK v2 detrás del puerto `AlmacenLandings`. En dev y test se usa
  `AlmacenLandingsEnDisco`. Clave: `campanas/{campanaId}/{varianteId}/v{n}-{sha[0..12]}.html`,
  inmutable. Credenciales del rol de instancia, con permiso mínimo `s3:GetObject`/`s3:PutObject`
  sobre `campanas/*`.
- **Sin caché de servidor**: el CRM ya no sirve la landing (R4), así que S3 solo se lee al subir,
  al revisar, al ver la vista previa y al descargar.

## R3. Identificadores

- **UUIDv7** para todas las tablas nuevas, con el generador propio `shared/Uuid7.java` (ya escrito
  y con test). Ordenable por tiempo, así que el índice crece por el final.
- **Código de variante**: 8 caracteres de Crockford base32 (40 bits, `SecureRandom`), con `UNIQUE`
  y reintento. Viaja en el HTML final (`origen.campana`) y en el enlace de WhatsApp (`(c:<código>)`).
- **Código de campaña**: la campaña también lleva código, para su enlace de WhatsApp «general»
  (sin variante). Tanto la campaña como la variante comparten el mismo espacio de códigos
  (`UNIQUE` en las dos tablas y comprobación cruzada), para que `(c:xxxx)` sea inequívoco.

## R4. HTML final descargable, sin URL pública (usuario)

- **Decisión**: `GET /api/admin/variantes/{id}/html-final` devuelve la versión **aprobada** ya
  montada (`Content-Disposition: attachment; filename="<campaña>-<variante>-v<n>.html"`). No hay
  `/c/{codigo}` ni host de landings: eso lo hará la funcionalidad de despliegue.
- **Montaje** (`MontadorLanding`, port de `crm-ui/tools/construir-landing.mjs`):
  - `encauzar`: los enlaces a `chat.whatsapp.com` se reapuntan al formulario y se quitan las notas
    internas de Systeme.io;
  - `<meta viewport>` si falta;
  - `<style>` + **`<script>` con `registro.js` en línea** (el HTML final es autónomo: se puede
    subir a cualquier sitio sin depender de que el CRM sirva el guion);
  - `RenaserRegistro.iniciarRegistro({apiBase, baseEntrada, sesiones, consentimiento,
    prefijoPais, grupoWhatsapp, campana: {codigo, version}})`.
  - Se escribe con reemplazos de texto sobre el original, nunca reserializando.
- **Reproducible** (FR-016): la salida depende solo de (HTML de la versión, mapeo aprobado, config
  del CRM y hash de `registro.js`). Sin fechas ni azar dentro. El test compara dos descargas byte a
  byte.
- **`registro.js`**: `npm run landing:guion` compila `src/landing/registro.ts` a
  `crm-ui/public/landing/registro.js` y `registro.css`. El backend los lee del classpath
  (`static/landing/`, que es donde Angular los deja en el build) para incrustarlos.
- **`apiBase`** = `renaser.campanas.api-base` (en prod, `https://crm.23-21-173-90.sslip.io`, y
  `https://crm.renaser.pe` con DNS). El endpoint devuelto es `apiBase + /api/intake`.
- **CORS**: el HTML final vivirá en otro dominio. Hasta que exista, se prueba sirviéndolo desde
  otro origen en local. El dominio real se añade a los orígenes permitidos del CRM al desplegar
  (queda en el quickstart y en docs/16). Se detalla en R9 con lo que diga el mapa de `CorsConfig`.

## R5. Seguridad de la vista previa

- `<iframe sandbox="allow-scripts allow-forms" srcdoc>` **sin** `allow-same-origin`: origen opaco,
  sin acceso al `localStorage` ni a la clave del panel.
- El endpoint admin del HTML de vista previa responde en `text/plain` con
  `Content-Disposition: attachment`: nunca se renderiza en el origen de la consola.
- En la vista previa, `registro.js` va en modo `vista-previa`: no hace el POST y lo avisa.

## R6. Revisión: capa determinista más agente (se reutiliza lo ya escrito)

- **Ya escrito y probado**: `LectorLanding` (jsoup, texto visible por bloques, `select#session`,
  campos), `DetectorFechas` (día de la semana contra fecha, fecha fuera del evento, año, con
  sugerencia que conserva la forma) y el agente `revisar_landing` (132 tests en verde,
  guardarraíl literal, 45 s de presupuesto, nunca 500).
- **Detectores nuevos, deterministas**:
  - `DetectorFormulario`: faltan `form`, `fullname`, `email`, `phone` → BLOQUEANTE (US3 esc. 4).
    Si falta `session` y la campaña no tiene día, también bloquea.
  - `DetectorDiaDeCampana`: si la campaña tiene día y el HTML no lo menciona nunca → BLOQUEANTE
    `DIA_DE_CAMPANA_AUSENTE`. Si el selector ofrece otros días del evento → AVISO
    `OFRECE_OTROS_DIAS` (clarificación 3).
- **Ejecución**: la revisión nace `EN_CURSO` en la misma transacción de la subida. Un
  `@TransactionalEventListener(AFTER_COMMIT)` la ejecuta en un ejecutor aparte, o en línea si
  `renaser.campanas.revision-async=false` (en tests). La lectura del almacén y la llamada a la IA
  van fuera de transacción. Una revisión que se queda colgada (por ejemplo, por un reinicio) se
  relanza a mano.
- **Desactualizada**: `huella_evento` = sha256 de (sede, dirección, zona, días con id, fecha,
  inicio, fin), calculada al leer.

## R7. Atribución

- `origen.campana` (código) y `origen.campana_version` son opcionales en `POST /api/intake`.
  `IntakeService` llama al puerto `shared/ports/AtribucionSink` dentro de la misma transacción.
- Resolución del código: primero variante y, si no, campaña (el enlace general). Un código
  desconocido se ignora con un WARN y nunca rompe el registro.
- `UNIQUE (asistente_id, variante_id)`. `primera = true` si el asistente no tenía otra atribución.
  `desde_archivada = true` si la variante o la campaña estaban archivadas (US4 esc. 4).
- La inscripción por chat (R8) usa el mismo puerto con el origen que detectó el bot.

## R8. Bot: ruta por campaña, enlace `(c:código)`, origen y próximos eventos

**Cómo funciona hoy** (mapa del 30/09):
- `PuenteAgente.alRecibirMensaje` decide en este orden: pausa → `InscripcionPorWhatsApp` (texto con
  `(slug)`) → `MenuDelBot.atender` (botones `bot:…`, saludo → menú, respuesta configurada: primero
  la del evento de la persona, luego las generales) → agente → `RescateDelBot`.
- El evento «de la persona» sale **solo** de su teléfono (`porTelefono`: el asistente con el día
  próximo más cercano). Un número desconocido no tiene evento y solo le llegan respuestas generales.
- `bot_recorrido` e `interesado` se escriben, pero nunca se leen para decidir.
- Nada en el camino del bot conoce las campañas.

**Decisiones**:
1. **Puerto `OrigenDelContacto`** (`shared/ports`), implementado en `campanas`:
   `resolver(telefono, texto) → Optional<Origen(eventoId, campanaId, varianteId, fuente)>`.
   `fuente` es `CODIGO`, `ATRIBUCION`, `REGISTRO`, `INTERESADO` o `RECORRIDO` y se busca en ese
   orden (FR-026). La lectura es de solo lectura y barata: 4 consultas indexadas por teléfono, y
   corta en la primera que encuentra.
2. **Enganche en `PuenteAgente`**: un paso nuevo, `EntradaPorCampana`, **entre**
   `InscripcionPorWhatsApp` y `MenuDelBot`. Solo actúa si el texto trae `(c:<código>)`:
   - anota el interesado con campaña y variante y el recorrido `CAMPANA_ENTRADA`;
   - manda las entradas de la ruta de la campaña (`bot_respuesta` con `campana_id` e `inicio`);
   - si la ruta no está activa, manda la tarjeta del evento (o la del día).

   El `(slug)` sigue yendo antes y no cambia (constitución VI): el patrón de slug
   `\(([a-z0-9]+(?:-[a-z0-9]+)*)\)` no admite `:`, así que `(c:xxxx)` nunca se confunde con él.
3. **`MenuDelBot` consulta el origen** cuando no hay código:
   - `respuestaPara` busca primero las respuestas de la campaña de origen, luego las del evento
     y luego las generales;
   - un saludo de alguien con campaña y ruta activa recibe las entradas de la ruta en lugar del
     menú general;
   - un saludo sin ningún rastro recibe **próximos eventos** (acción `PROXIMOS_EVENTOS`, que ya
     existe; `DominioProximosEventosSource.proximos` ya filtra lo publicado y lo que no ha pasado:
     FR-027).
4. **Ruta = `bot_respuesta` con `campana_id`**. La respuesta de campaña lleva también el
   `evento_id` de su campaña, para que los botones `INSCRIBIRME`, `UBICACION` y `HORARIO` sigan
   funcionando sin cambios (`MenuDelBot.idDe`). **Todas** las consultas actuales por evento
   (`deEvento`, `entradasDeEvento`) pasan a filtrar `campana_id IS NULL`, para que una ruta de
   campaña nunca se cuele en la ruta del evento. Hay un test de regresión específico.
5. **Ruta apagada por defecto**: `campana.ruta_activa = false`. Mientras esté apagada, la campaña
   usa la ruta del evento (FR-022). La consola ofrece «Copiar la ruta del evento» (duplica las
   respuestas del evento con `campana_id`, como borradores) para no empezar de cero.
6. **Inscripción por chat con origen**: `inscripcion_chat` gana `campana_id`, `variante_id` y
   `dia_evento_id`. Al terminar, `SolicitudIntake` lleva el código y los días (el de la campaña, si
   lo tiene), y la atribución se hace por el mismo `AtribucionSink` que el intake de la landing
   (FR-028). Sigue sujeta a `evento.inscripcion_whatsapp`: si está apagada, se manda el enlace como
   hoy. La consola avisa en la campaña si su evento la tiene apagada.
7. **Enlace de WhatsApp**: lo arma la consola con `whatsapp.ts` (el número del bot ya vive ahí):
   `wa.me/<bot>?text=<saludo editable> (c:<código>)`. El saludo se guarda en `campana.saludo_wa`
   y `campana_variante.saludo_wa`.
8. **Interruptor**: `renaser.campanas.bot` (apagado por defecto, como `renaser.gestion-eventos`).
   Con él apagado, `OrigenDelContacto` no se consulta y el bot se comporta exactamente como hoy.
   Se enciende después de probar con dos números del equipo.
9. **Sin nada proactivo** (FR-023): todo ocurre dentro de `alRecibirMensaje`, es decir, cuando la
   persona ya escribió.

## R9. CORS

- `CorsConfig` lee `renaser.cors.origenes` (lista separada por comas; vacía = CORS apagado) y
  cubre `/api/**`. El HTML final vivirá en otro dominio: al desplegarlo, **ese** dominio se añade
  a `CORS_ORIGENES` (`deploy/env.ejemplo`, `deploy/compose.yaml`). Nunca `*`.
- En el quickstart, la prueba de punta a punta sirve el HTML final desde `http://localhost:5500`
  y añade ese origen en el perfil dev.
