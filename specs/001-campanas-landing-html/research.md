# Research: Campañas con landing HTML por evento

Cada decisión con su motivo y lo que se descartó. Las marcadas «usuario» las tomó Ricardo el
30/09/2026.

## R1. Relación campaña ↔ evento (usuario)

- **Decisión**: una campaña pertenece a un solo evento, y un evento tiene N campañas.
- **Motivo**: A/B y anuncios distintos sobre el mismo evento. El mapeo del selector se hace
  contra los `dia_evento` de ese evento.
- **Descartado**: una campaña para N eventos (RENASER WEEK), que habría obligado a mapear contra
  varios eventos y a deduplicar entre ellos. Queda fuera por ahora.

## R2. Dónde vive el HTML (usuario)

- **Decisión**: S3 con AWS SDK v2 (`software.amazon.awssdk:s3`) detrás del puerto
  `AlmacenLandings`. En el perfil `dev` y en los tests se usa `AlmacenLandingsEnDisco`.
- **Clave del objeto**: `campanas/{campanaId}/v{numero}-{sha256[0..12]}.html`. Nunca se
  sobrescribe: cada versión es un objeto nuevo.
- **Credenciales**: el rol de instancia de la EC2 (el mismo mecanismo que ECR y SSM), sin claves
  en el `.env`. La política mínima es `s3:GetObject` y `s3:PutObject` sobre
  `arn:aws:s3:::<bucket>/campanas/*`.
- **Caché**: el HTML ya montado de cada versión publicada queda en memoria (LRU por sha, 64 MB).
  Si S3 falla, la URL pública sigue sirviendo mientras la versión siga en caché, y en frío
  devuelve 503 con una página neutra.
- **Descartado**: `bytea` en Postgres (la opción que yo recomendaba). La eligió el usuario y el
  coste se asume: una pieza más que respaldar y permisos IAM nuevos.

## R3. Identificadores

- **Decisión**: UUIDv7 para `campana`, `campana_version`, `campana_revision`, `campana_hallazgo`
  y `campana_atribucion`. El generador es propio, `shared/Uuid7.java` (48 bits de milisegundos,
  versión 7, variante RFC 9562 y aleatorio de `SecureRandom`): son ~20 líneas y no hace falta una
  dependencia.
- **Motivo**: ordenables por tiempo, así que el índice B-tree crece por el final (no se fragmenta
  como con v4) y ordenar por id equivale a ordenar por fecha de creación. Las tablas anteriores
  siguen con v4, que convive sin problema en una columna `uuid`.
- **Código público**: 8 caracteres en Crockford base32 (`[0-9a-hjkmnp-tv-z]`, 40 bits de
  `SecureRandom`), con índice `UNIQUE` y reintento si choca. No se usa el UUID en la URL porque
  el v7 filtra la hora de creación y es feo en un anuncio. Tampoco un slug legible, que se puede
  adivinar.

## R4. Seguridad del HTML subido

- **Riesgo**: el HTML trae scripts de diseño. Servido en el mismo origen de la consola, podría
  leer la clave del panel que guarda la sesión y llamar a `/api/admin*` con ella.
- **Decisión**:
  1. **Otro origen para lo público**. Caddy añade un segundo host, `{$DOMINIO_LANDINGS}`
     (`eventos.23-21-173-90.sslip.io` hoy y `eventos.renaser.pe` cuando haya DNS), que solo deja
     pasar `/c/*`, `/landing/*`, `/api/intake`, `/entrada*` y `/api/eventos*`. Todo lo demás da
     404. El formulario hace el POST a su mismo origen, así que no hace falta CORS.
  2. **Vista previa** en `<iframe sandbox="allow-scripts allow-forms">` **sin**
     `allow-same-origin` y con `srcdoc`. El documento tiene origen opaco y no puede leer ni el
     `localStorage` ni las cookies de la consola.
  3. El endpoint admin que devuelve el HTML responde con `text/plain` y
     `Content-Disposition: attachment`. Abierto directamente, nunca se renderiza en el origen de
     la consola.
  4. En modo vista previa, `registro.js` no hace el POST: muestra «Vista previa: el registro
     está desactivado».
- **Descartado**: sanear el HTML (quitarle los scripts), porque rompe las animaciones `reveal`
  de diseño que ya se vieron en `construir-landing.mjs`.

## R5. Montaje de la landing publicada

- **Decisión**: portar a Java (`MontadorLanding`) lo que hoy hace
  `crm-ui/tools/construir-landing.mjs`: `encauzar` (reapuntar al formulario los enlaces a
  `chat.whatsapp.com` y quitar las notas de Systeme.io) y la inyección antes de `</body>`. El
  montador escribe `<link>` y `<script src="/landing/registro.js">`, añade
  `RenaserRegistro.iniciarRegistro({...})` con las sesiones sacadas del mapeo confirmado, el
  código de campaña y la versión, y mete `<meta name="viewport">` si falta.
- **El guion**: `registro.ts` se compila, además, a `crm-ui/public/landing/registro.js` y
  `registro.css` (`npm run landing:guion`). Angular lo copia al build y Spring lo sirve como
  estático. Es el ítem 1.1 de `docs/20`. `npm run landing` sigue funcionando para las landings
  que ya están fuera.
- **Lectura del HTML**: jsoup (`org.jsoup:jsoup`) **solo para leer**: texto visible, `<select>`,
  campos del formulario. La salida se escribe con reemplazos de texto sobre el original, nunca
  con `doc.outerHtml()`, para no reformatear el HTML de diseño.

## R6. Revisión: capa determinista más agente

- **Decisión**: dos capas.
  1. **`DetectorFechas`** (Java, sin red). Con regex sobre el texto visible encuentra
     `<día semana> <n>` («Jueves 17», «SÁB. 19», «sábado 19 de septiembre»), `<n> de <mes>`,
     `dd/mm` y años. Contra los días del evento comprueba el día de la semana (bloqueante),
     fechas fuera del evento (bloqueante si están en el `<select>`, aviso en el resto) y el año
     (bloqueante). Cumple FR-010 aunque el agente esté caído.
  2. **Agente `revisar_landing`** en agent-service (LangGraph + DeepSeek, trazado en LangSmith).
     Recibe el texto visible en fragmentos (sin base64: de 900 KB baja a ~15 KB), los datos del
     evento y las opciones del `<select>`. Devuelve hallazgos de hora, sede, mes escrito y
     fechas ambiguas, y el mapeo de opción a `diaEventoId` con su confianza.
     **Guardarraíl**: se descarta todo hallazgo cuyo `fragmento` no sea subcadena literal del
     texto enviado, para que el modelo no pueda inventarse un error.
- **Ejecución**: asíncrona. Tras el commit de la versión (`@TransactionalEventListener` +
  `@Async`) se lanza la revisión, con un presupuesto de 45 s (no los 5 s del bot, porque nadie
  espera en un chat). Si el agente falla, la revisión queda `NO_DISPONIBLE` con solo los
  hallazgos deterministas, y publicar exige `confirmoRevisionManual: true` (constitución VII).
- **Revisión desactualizada**: cada revisión guarda `huella_evento`, el sha256 de
  (fechas, inicios, fines, sede, zona). Si la huella actual no coincide, la revisión se trata
  como `DESACTUALIZADA`. Se calcula al leer: no hace falta un listener en la edición de eventos.

## R7. Atribución y bot

- **Intake**: `origen.campana` y `origen.campana_version` opcionales en `POST /api/intake`.
  `IntakeService` llama al puerto nuevo `shared/ports/AtribucionSink` en la misma transacción.
  El módulo `campanas` lo implementa. `intake` no depende de `campanas`, así que Modulith no ve
  ciclos.
- **Regla**: la fila de `campana_atribucion` es única por (asistente, campaña). `primera = true`
  va en la primera campaña de ese asistente y las demás quedan como toques.
- **Bot**: el texto contrato no cambia. Cuando `InscripcionPorWhatsApp` o la entrega de la
  entrada resuelven al asistente (teléfono + evento), consultan
  `AtribucionSink.campanaDe(asistenteId)` y dejan en la auditoría
  `CAMPANA_TOQUE_WHATSAPP {campana, codigo}`. La ficha 360 y la conversación leen la campaña de
  ahí.
- **Visitas**: `GET /c/{codigo}` hace un upsert en `campana_visita (campana_id, dia)`, que suma 1
  y no guarda IP ni UA. Las precargas de Meta y los bots inflan un poco la cifra: es aceptable
  para un embudo relativo.

## R8. Escalabilidad y modularidad

- Módulo nuevo `campanas` con subpaquetes `dominio`, `aplicacion`, `revision`,
  `infraestructura` (S3, disco, cliente del agente) y `web`. Depende de `attendee` (lectura de
  eventos y días) y de `shared`. `api` no lo toca: sus controladores viven en `campanas/web`.
- Añadir otro detector (por ejemplo, de precios) es implementar
  `DetectorIncongruencias` y registrarlo como bean: `RevisorLanding` recorre la lista.
- Cambiar S3 por otro almacén es implementar `AlmacenLandings`.
