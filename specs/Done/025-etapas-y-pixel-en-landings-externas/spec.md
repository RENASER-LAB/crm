# Etapas y Pixel de Meta en landings publicadas fuera del CRM
Estado: TERMINADO

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

## Objetivo

La cliente publica sus landings en Systeme.io: pega su propio HTML en un bloque «Código HTML». Hoy esas
landings no miden nada en el CRM. Solo las landings del generador, servidas en `/l/<código>/`, mandan sus
etapas («Entró», «Vio precios», «Se registró»…) al Pixel de Meta y al CRM al mismo tiempo.

Marketing quiere ver lo mismo esté donde esté la landing:

- hasta dónde llega la gente, en el CRM y en Meta, con las mismas etapas y los mismos nombres de evento;
- qué Pixel usa de verdad la landing;
- y, junto a lo que midió el CRM, lo que registró Meta.

Todo se configura en el CRM: el HTML se pega una vez en Systeme.io y los cambios de etapas se aplican solos.

## Contexto

- Comportamiento actual:
  - **Subir un HTML a una variante** (specs/Draft/001):
    - El CRM revisa las fechas, conecta el formulario a `/api/intake` y, al aprobar, entrega el HTML final
      en `GET /api/admin/variantes/{id}/html-final` (`Aprobacion`, `MontadorLanding`, `crm-ui/src/landing/registro.ts`).
    - El CRM no sirve ese HTML: `LandingPublicaController` solo sirve los sitios del generador.
  - **Si el HTML trae un Pixel:**
    - Se conserva byte a byte; `MontadorLanding` solo reemplaza cuatro puntos.
    - `registro.js` solo corta los envíos a Apps Script, y todo envío en la vista previa.
    - El CRM no detecta ni muestra qué Pixel es.
  - **Etapas:**
    - Solo existen en el kit del generador (`landing-service/contratos/src/embudo.ts`, `sitio/src/lib/embudo.ts`).
    - Van al Pixel como `Etapa_<prefijo>_<Nombre>` y al CRM por `POST /l/<código>/etapas`.
    - `RecorridoLanding.registrar` rechaza con 404 toda versión que no sea un sitio del generador.
    - Se editan en el panel del generador (`:8444`), no en la consola del CRM.
  - **Consola:**
    - Muestra el «Recorrido en la landing» en `embudo-campana.ts`, con conteos del CRM.
    - No lee nada de Meta.
  - **Pixel de la marca** (`marca.json` del generador en producción): `1556298582507183` «Pixel de Alquimia y
    Experience» y `778440021931735` «Pixel de Alto Rendimiento», sin uno por defecto.
  - **Token de Meta:**
    - El CRM en producción solo tiene `WHATSAPP_TOKEN` y `RENASER_REDES_META_TOKEN`.
    - El 13/10/2026 se generó un token del usuario del sistema «Renaser Lab Backend» (app «Renaser Command
      Center», sin vencimiento, con `ads_read`, `ads_management` y `business_management`, y la cuenta
      `act_1486541799973971`). Quedó en Marketing-N8N, no en el CRM.
- Pantallas o procesos afectados:
  - Página de la variante: subir, aprobar y descargar.
  - Resultados de la campaña: «Recorrido en la landing».
  - Endpoints públicos `/l/<código>/…`.
  - Un trabajo programado nuevo.
- Referencias existentes:
  - [docs/14-despliegue.md §2.bis](../../../docs/14-despliegue.md) (landing en Systeme.io).
  - [specs/Draft/001](../../Draft/001-campanas-landing-html/spec.md) y [specs/Draft/010](../../Draft/010-generador-landings/spec.md).
  - [KIT.md «Etapas del embudo»](../../../landing-service/contratos/KIT.md).
  - [Meta: estadísticas del Pixel](https://developers.facebook.com/documentation/ads-commerce/marketing-api/reference/ads-pixel/stats).

## Alcance

- Incluye:
  - Detectar, al subir un HTML, los Pixel que inicia y los eventos estándar que envía.
  - Configurar en la variante el Pixel, el prefijo y hasta 7 etapas.
  - Que el HTML final cargue esa configuración desde el CRM en cada visita y mande las etapas al Pixel y al CRM.
  - Saber dónde está publicada la landing y qué Pixel está activo en la página real.
  - Leer de Meta, cada 30 minutos y con un botón «Actualizar ahora», cuántas veces llegó cada etapa.
  - Mostrarlo junto al recorrido del CRM.
  - Hacer la misma comparación con Meta en las landings del generador. Al publicar, el generador le informa
    al CRM su Pixel, su prefijo y sus etapas.
- Queda fuera:
  - La API de conversiones: eventos enviados desde el servidor y la asistencia reportada a Meta.
  - Importar páginas hechas con los bloques nativos de Systeme.io.
  - Recibir las inscripciones de formularios nativos de Systeme.io (webhook).
  - Las etapas de cuestionario (`paso:<n>`, `califico`) en las landings subidas. En las del generador
    siguen como hoy y también se comparan con Meta.
  - Editar en el CRM las etapas de una landing del generador: se siguen editando en su panel.
  - Eventos estándar por página (PageView o Lead de una sola landing): Meta no los separa por evento y URL a la vez.
  - El consentimiento de cookies.

## Comportamiento esperado

### Al subir el HTML

1. Marketing sube el HTML a una variante, como hoy. El CRM busca en él:
   - los Pixel que inicia: `fbq('init', '<id>')` y la imagen `facebook.com/tr?id=<id>`;
   - los eventos estándar que envía (`PageView`, `Lead`…);
   - las secciones de la página: cada `<section>` y cada bloque con `id`, con el nombre de su primer título;
   - los enlaces a WhatsApp (`wa.me`, `api.whatsapp.com`, `chat.whatsapp.com`);
   - los enlaces de pago (el enlace de pago de la campaña y los de Hotmart);
   - los enlaces que llevan al formulario de inscripción.
2. La variante muestra, en lenguaje llano:
   - «Esta landing usa el Pixel de Alto Rendimiento (778440021931735)». El nombre sale de Meta si el CRM lo ve.
   - Si no trae Pixel: «Esta landing no tiene Pixel: elige uno para que el CRM lo agregue».
   - Si inicia un Pixel que la cuenta de Meta del CRM no ve, lo avisa sin bloquear.

### Configurar la medición en la variante

3. Una sección nueva, «Medición en Meta y en el CRM», permite:
   - **Pixel:** si el HTML trae uno, queda fijo y se muestra; para cambiarlo, se cambia el diseño. Si no trae,
     se elige de la lista de Pixel que ve la cuenta de Meta del CRM, o se escribe su número (10 a 20 dígitos).
   - **Prefijo de los eventos:** se propone uno a partir del evento, por ejemplo `Mujeres_Imperios`, y se puede
     cambiar. Tiene que ser único entre las variantes que usan el mismo Pixel.
   - **Etapas:** hasta 7. Por defecto, las de la marca que apliquen: Entró, Vio ponentes, Vio precios, Empezó
     formulario, Se registró, Tocó pagar.
     - Cada etapa es un nombre y un disparador: `entro`, `seccion:<id>` (de las detectadas),
       `bajo:25|50|75|100`, `clic:registro|whatsapp|pago`, `formulario` o `registro`.
     - Se muestra el nombre que tendrá en Meta: `Etapa_<prefijo>_<Nombre>`, de hasta 50 caracteres, con las
       mismas reglas que `claveEtapa` del kit.
4. Un disparador que la landing no puede cumplir se marca y no se guarda. Ejemplos: una sección que no existe,
   o `clic:pago` sin enlace de pago.
5. Al cambiar el nombre de una etapa que ya tiene datos, el CRM avisa: «Meta la contará como una etapa nueva;
   lo anterior queda con el nombre viejo».

### El HTML final

6. El HTML final se monta como hoy (`MontadorLanding`, solo reemplazos de texto y reproducible). Añade tres cosas:
   - un atributo `data-seccion="<id>"` en cada sección detectada;
   - una marca en los enlaces de WhatsApp, de pago y de registro;
   - **un solo** `<script src="https://<CRM>/l/<código>/medicion.js?v=<n>" async>`.
   No pone las etapas dentro del HTML.
7. `GET /l/<código>/medicion.js` es público.
   - Devuelve el guion con la configuración vigente de la variante: Pixel, prefijo, etapas y versión.
   - Se cachea poco tiempo, como máximo 60 s.
   - Es un `<script>`, así que no necesita CORS.
   - Si la variante no existe o está archivada, devuelve un guion vacío que no hace nada.
8. En cada visita, el guion:
   - **Pixel:** si la página ya tiene `fbq` (lo inició el HTML o el código de cabecera de Systeme.io), lo usa y
     no lo carga otra vez. Si no lo tiene y la variante tiene Pixel, lo carga, lo inicia y manda `PageView`.
   - **Etapas:** manda cada una una vez por visita, como el kit:
     - al Pixel, como `trackCustom` `Etapa_<prefijo>_<Nombre>`;
     - al CRM, por `navigator.sendBeacon` a `POST /l/<código>/etapas`, con `v`, la visita, el evento, el nombre,
       el orden, el disparador y las UTM.
   - **Se registró:** se dispara cuando `registro.js` recibe del CRM la confirmación de la inscripción. Si el
     CRM agregó el Pixel, manda además `Lead`, una vez. Si el Pixel venía en el HTML, el CRM no envía eventos
     estándar: los que ya enviaba el diseño quedan como estaban, para no contar doble.
   - **Con la etapa «entró»,** informa al CRM dónde está publicada la página (dominio y ruta, sin query) y qué
     Pixel están activos en ella, si el navegador lo permite. Si no puede leerlos, usa los detectados en el HTML.
   - **Vista previa:** con `?rn_vista=1`, o en la vista previa de la consola, no manda nada, ni al Pixel ni al CRM.
9. `POST /l/<código>/etapas` acepta también las versiones subidas como HTML, además de los sitios del generador.
   - La etapa debe estar entre las configuradas de la variante; si no, responde 400.
   - Repetidas, de más o fuera de orden: se ignoran como hoy.
   - Nunca guarda datos de la persona.
10. La variante muestra «Publicada en renaser.systeme.io/…» con la fecha de la última visita, y el Pixel activo
    en la página real. Si este difiere del configurado, lo avisa.
11. Cambiar las etapas, el prefijo o el Pixel en el CRM se aplica en la próxima visita, en uno o dos minutos,
    sin volver a pegar nada en Systeme.io. Solo un diseño nuevo pide subir una versión, aprobarla y pegarla otra vez.

### Lo que registró Meta

12. Cada 30 minutos, un trabajo programado (con ShedLock) lee de Meta:
    - qué Pixel hay que leer: los configurados o activos en las variantes con medición;
    - de cada uno, `GET /{pixel}/stats?aggregation=event`, por hora, desde la última lectura;
    - en la primera lectura, los 7 días que Meta permite.
    Guarda los conteos por Pixel, evento y hora. Si Meta corrige una hora reciente, actualiza su conteo.
13. En «Recorrido en la landing», cada etapa tiene dos barras con su cifra: «En el CRM» y «En Meta». Debajo va
    «Meta recibió N %». Arriba de la lista aparece una franja con:
    - «Meta actualizado hace 12 min», la frecuencia y desde cuándo hay datos;
    - el botón **«Actualizar ahora»**, que reemplaza al enlace «Actualizar» de hoy. Recarga lo del CRM y lee en
      ese momento los Pixel de la campaña. Se desactiva 60 s después de usarlo y muestra «Actualizando…»
      mientras lee.
14. Los datos de Meta empiezan en la primera lectura menos 7 días, y la pantalla lo dice: «Meta: desde el 13/10».
    El CRM explica que las cifras no coinciden del todo: los bloqueadores, los iPhone y la demora de Meta hacen
    que Meta reciba menos.
15. El token vive en la configuración del servidor, en `RENASER_META_ANUNCIOS_TOKEN` (usuario del sistema
    «Renaser Lab Backend», con `ads_read`), y nunca llega al navegador. Con ese token se lee la lista de Pixel
    de las cuentas publicitarias para el selector del punto 3.

### Landings del generador

16. Al publicar una versión en el CRM (`POST /api/admin/variantes/{id}/sitios`), el panel del generador manda
    también:
    - el Pixel que usa la landing (`seguimiento.pixel_id`, o el de la marca por defecto);
    - si se compiló con el Pixel real o de prueba (`PUBLIC_PIXEL_MODO`);
    - el prefijo (`seguimiento.prefijo_eventos`);
    - las etapas resueltas: nombre, disparador, orden y nombre del evento en Meta.
    El CRM lo guarda con esa versión.
17. La sección «Medición en Meta y en el CRM» de una landing del generador:
    - muestra el Pixel, el prefijo y las etapas sin dejar editarlos: «Estas etapas se cambian en el generador de
      landings», con un enlace a su panel;
    - no muestra «Dónde está publicada», porque la sirve el CRM en `/l/<código>/`.
18. Con eso, «Lo que registró Meta» funciona igual que con las landings subidas: el mismo trabajo cada 30
    minutos, el mismo botón y las mismas columnas.
    - Si la versión se compiló con el Pixel de prueba, la pantalla dice «Esta landing no envía datos a Meta:
      se publicó en modo de prueba».
    - Las versiones publicadas antes de esta spec no tienen Pixel guardado. La pantalla dice «Vuelve a publicarla
      desde el generador para compararla con Meta».

### Errores

19. Si Meta no responde o rechaza la lectura, la pantalla:
    - muestra los últimos datos con su hora;
    - explica el motivo en llano: «Falta conectar la cuenta de Meta», «La cuenta de Meta del CRM no tiene acceso
      a este Pixel» o «Meta no respondió; se reintenta en la próxima lectura»;
    - nunca muestra el token ni la respuesta cruda.

## Referencia visual

- **Maqueta:** [«Medición de landings externas»](https://claude.ai/artifact/DBizQha1WGuf2W6Rr3nnYj), un lienzo con
  cuatro tableros. Usa datos de ejemplo.
  - «Landing · Medición en Meta y en el CRM»: interactiva. Se editan las etapas y el prefijo, y se guarda.
  - «Campañas · Recorrido y resultados»: interactiva. «Actualizar ahora» lee y espera 60 s.
  - «Resultados en celular».
  - «Estados y errores»: incluye los tres casos de las landings del generador.
  Los tableros replican la consola actual, tomada de `styles.scss`, `app.scss`, `campanas.css` y los
  componentes de Campañas:
  - el lateral marino con su menú y el ítem activo en azul;
  - la barra superior blanca;
  - la paleta `data-consola` con el acento azul `#1d4ed8` y Geist;
  - las tarjetas sin sombra, los pasos de la guía y las cajas de aviso.
  Lo nuevo lleva la marca «Nuevo».
- **Versión de referencia:** versión 9 del lienzo, del 20/10/2026, pendiente de que el usuario la apruebe.
- **Copia local:** el código de los tableros está en [referencia/](referencia) (`canvas.json` y `*.dc.html`).
- Los textos de esta spec prevalecen sobre la maqueta. Debe respetarse lo siguiente:
  - la disposición de las secciones;
  - los textos de los avisos;
  - las dos cifras por etapa;
  - la línea de actualización con el botón.
  Pueden adaptarse los espaciados y la forma exacta de las barras.

- **Página de la variante** (`variante-detalle.ts`): una sección nueva, «Medición en Meta y en el CRM», entre el
  Paso 3 y el Paso 4. La guía de 4 pasos no cambia. Usa el mismo estilo de tarjeta y lleva la marca «Nuevo».
  Contiene:
  - el Pixel, detectado o elegido;
  - «Dónde está publicada»;
  - el prefijo;
  - una lista editable de etapas: nombre, «Cuándo cuenta», «Quitar» y el nombre en Meta en texto pequeño;
  - «Guardar la medición».
  Además, «Registro vinculado» del Paso 3 suma una fila «Medición».
- **Resultados** (`embudo-campana.ts`, dentro de «Recorrido en la landing y resultados» de la página Campañas):
  - la lista actual, con dos barras por etapa (azul: CRM; azul claro: Meta) y su leyenda;
  - la franja de Meta con «Actualizar ahora».
  «Resultados» sigue igual.
- **Estados:**
  - sin medición configurada;
  - sin visitas;
  - sin token de Meta;
  - sin acceso al Pixel;
  - actualizando;
  - error de Meta;
  - nombres de etapa largos, de hasta 40 caracteres.
- **Tamaños:** 1440×900 y 390×844. En celular, las dos columnas de cifras van debajo del nombre de la etapa.
- **Lenguaje llano:** las pantallas cumplen `lenguaje-llano.spec.ts`. Nada de «variante», «HTML», «endpoint» ni
  «JSON»; el archivo «.html» sí puede nombrarse.

## Criterios de aceptación

- AC-01: Dado un HTML con `fbq('init', '778440021931735')`, cuando se sube a una variante, entonces la variante
  muestra «Esta landing usa el Pixel» con ese número, y con su nombre si Meta lo ve, y el Pixel queda fijo en la
  configuración.
- AC-02: Dado un HTML sin Pixel, cuando se sube, entonces la variante pide elegir uno, y el selector lista los
  Pixel que ve la cuenta de Meta del CRM.
- AC-03: Dado un HTML con secciones y enlaces a `wa.me`, cuando se configura la medición, entonces los
  disparadores ofrecen esas secciones y `clic:whatsapp`, y rechazan `seccion:<id>` inexistente y `clic:pago`
  sin enlace de pago, con un mensaje en llano.
- AC-04: Dadas 7 etapas, cuando se intenta agregar una octava, entonces no se permite. Una etapa cuyo nombre
  en Meta supere 50 caracteres no se guarda.
- AC-05: Dada una variante aprobada con medición, cuando se descarga el HTML final, entonces contiene un solo
  `<script src=".../l/<código>/medicion.js?v=<n>">` y los `data-seccion`, y el resto del HTML queda byte a byte.
  Dos descargas dan el mismo sha.
- AC-06: Dado el HTML final servido desde otro origen que simula Systeme.io, cuando una visita entra, baja al
  50 % y toca WhatsApp, entonces el CRM guarda esas etapas, cada una una vez por visita, y el Pixel recibe
  `trackCustom` con los mismos nombres `Etapa_<prefijo>_<Nombre>`.
- AC-07: Dada una página que ya inicia su Pixel, cuando carga el guion, entonces no se inicia un segundo Pixel,
  no se envía un `PageView` de más y el CRM no manda eventos estándar.
- AC-08: Dada una página sin Pixel y una variante con Pixel elegido, cuando una visita se inscribe y el CRM lo
  confirma, entonces se envían `PageView` una vez, `Lead` una vez y la etapa «Se registró».
- AC-09: Dada la vista previa de la consola o `?rn_vista=1`, cuando se recorre la landing, entonces no llega
  nada al CRM ni al Pixel.
- AC-10: Dada una landing ya pegada, cuando se cambia en el CRM el nombre o el disparador de una etapa,
  entonces la siguiente visita, pasados como máximo 2 minutos, usa la etapa nueva sin cambiar el HTML. Si la
  etapa ya tenía datos, el CRM avisó del cambio de nombre en Meta.
- AC-11: Dada una visita, cuando llega la etapa «entró», entonces la variante muestra «Publicada en <dominio y
  ruta>» y el Pixel activo. Si este difiere del configurado, muestra un aviso.
- AC-12: Dado un `POST /l/<código>/etapas` con una etapa que no está configurada, o de una versión que no
  existe, entonces responde 400 o 404 y no guarda nada.
- AC-13: Dado el trabajo programado y una Graph API simulada, cuando pasan 30 minutos, entonces se guardan los
  conteos por Pixel, evento y hora. Una hora releída con otro conteo se actualiza, no se duplica.
- AC-14: Dados datos de Meta y del CRM, cuando se abren los resultados de la campaña, entonces cada etapa
  muestra «En el CRM», «En Meta» y la diferencia, con «Meta actualizado hace N min» y «Meta: desde <fecha>».
- AC-15: Dado «Actualizar ahora», cuando se pulsa, entonces lee en ese momento los Pixel de la campaña, muestra
  «Actualizando…» y se desactiva 60 s. Un segundo clic en ese tiempo no hace otra lectura.
- AC-16: Sin token, sin acceso al Pixel o con Meta caído, cuando se abren los resultados, entonces se ven los
  últimos datos con su hora y el motivo en llano, y nunca el token ni la respuesta de Meta.
- AC-17: Dado el navegador, cuando se inspeccionan `medicion.js`, la página y las respuestas de la consola,
  entonces no aparece el token de Meta.
- AC-18: Dadas las pantallas nuevas en 1440×900 y 390×844, entonces cumplen la «Referencia visual» y
  `lenguaje-llano.spec.ts`.
- AC-19: Dado el generador, cuando publica una versión con el Pixel real `778440021931735`, el prefijo
  `Crea_Reino` y sus etapas, entonces el CRM los guarda con esa versión. La landing muestra la medición sin
  dejar editarla, con el enlace al generador.
- AC-20: Dada esa landing con visitas y una Graph API simulada, cuando se abren los resultados, entonces sus
  etapas muestran «En el CRM» y «En Meta», igual que una landing subida, y «Actualizar ahora» también lee su Pixel.
- AC-21: Dada una versión del generador publicada en modo de prueba, o publicada antes de esta spec, cuando se
  abren los resultados, entonces no se lee nada de Meta para ella y se muestra «se publicó en modo de prueba»
  o «Vuelve a publicarla desde el generador», según el caso.

## Casos límite y errores

- **Datos vacíos o inválidos:**
  - Un HTML sin secciones solo ofrece `entro`, `bajo:*`, `formulario`, `registro` y los clics que existan.
  - Un número de Pixel con letras o fuera de 10 a 20 dígitos se rechaza.
  - Un prefijo repetido para el mismo Pixel se rechaza.
- **Usuario sin permisos:** igual que hoy en Campañas. La configuración y «Actualizar ahora» son de la consola
  autenticada. Los endpoints `/l/…` son públicos y solo exponen el Pixel, el prefijo y las etapas, que de todos
  modos son públicos en la página.
- **Recarga, reintento o doble envío:**
  - Una etapa repetida en la misma visita se ignora (restricción de la tabla, como hoy).
  - Dos lecturas de Meta a la vez para el mismo Pixel: la segunda espera o se descarta (ShedLock o cerrojo).
- **Varios Pixel en la página:** `trackCustom` llega a todos, como hace Meta. La variante los lista todos.
- **Bloqueadores:** si bloquean el Pixel, igual llega la etapa al CRM; si bloquean el beacon, igual llega a
  Meta. La página nunca se rompe por la medición.
- **CRM caído:** la página carga igual y no se miden etapas; la inscripción ya dependía del CRM.
- **Systeme.io sanea el HTML del bloque:** si quita el `<script src>`, la variante no recibe «entró» y lo
  indica: «Todavía no hay visitas: revisa que el código esté pegado completo».
- **Más de 100 eventos en un Pixel:** Meta solo devuelve los 100 principales por hora. Si falta una etapa
  configurada, se muestra «Meta no la informó».
- **Variante archivada:** `medicion.js` queda vacío y las etapas se rechazan con 404.

## Datos y compatibilidad

- Información que debe guardarse (migración `V43`, o el siguiente número libre):
  - **Por versión:**
    - si es subida: los Pixel y los eventos estándar detectados, y las secciones y los enlaces detectados;
    - si es del generador: el Pixel, el modo (real o de prueba), el prefijo y las etapas que informó al publicar.
  - **Por variante:**
    - la medición: Pixel, si viene del HTML o lo eligió el CRM, prefijo y etapas con orden;
    - dónde está publicada: dominio y ruta, Pixel activo y última visita.
  - **Conteos de Meta:** por Pixel, evento y hora, con la fecha de lectura (clave única: Pixel + evento + hora).
  - **Estado de lectura por Pixel:** última lectura, resultado y motivo, sin la respuesta cruda.
  - `crm.campana_etapa` se reutiliza tal cual para las versiones subidas.
- Comportamiento para registros existentes:
  - Las variantes subidas antes no tienen medición hasta configurarla y volver a descargar el HTML final.
    Hoy no hay ninguna aprobada en producción.
  - Las landings del generador siguen igual.
- Restricciones de compatibilidad:
  - `claveEtapa` y el nombre `Etapa_<prefijo>_<Nombre>` deben ser idénticos a `landing-service/contratos/src/embudo.ts`.
    Una prueba de contrato compara los mismos ejemplos en Java y en TypeScript.
  - El HTML final sigue siendo reproducible.
  - Graph API: la versión configurable que ya usa el CRM.
  - Configuración nueva: `RENASER_META_ANUNCIOS_TOKEN`. Sin ella, todo funciona salvo el bloque de Meta y la
    lista de Pixel con nombre.

## Verificación

- Actor/rol y datos de prueba necesarios:
  - Una persona de marketing con acceso a Campañas.
  - Un evento con campaña y variante.
  - Tres HTML de prueba: uno con Pixel, otro sin Pixel y otro con secciones, enlace `wa.me` y enlace de pago.
  - Una Graph API simulada que devuelve conteos por hora y errores 190 y 10.
- Recorridos que deben quedar como E2E repetibles en headless:
  1. Subir un HTML con Pixel, verlo detectado, configurar las etapas y descargar el HTML final.
  2. Servir el HTML final desde otro origen local que simula Systeme.io. Visitar, bajar, tocar WhatsApp e
     inscribirse. El CRM cuenta las etapas y los eventos al Pixel se capturan con un `fbq` falso.
  3. Cambiar una etapa en el CRM y comprobar que la siguiente visita usa la nueva sin tocar el HTML.
  4. Leer Meta simulado, ver «En el CRM» frente a «En Meta» y usar «Actualizar ahora».
  5. Recorrer la vista previa y comprobar que no se registra nada.
  6. Publicar desde el panel del generador una landing con el Pixel real. Recorrerla en `/l/<código>/` y ver
     sus etapas «En el CRM» y «En Meta» con Meta simulado. Probar también una publicada en modo de prueba.
- Riesgos que QA debe explorar con Chrome visible:
  - el doble `PageView` o `Lead` con un Pixel ya presente;
  - un bloqueador de anuncios activo;
  - la página en celular;
  - los textos en lenguaje llano;
  - que el token no aparezca en ninguna respuesta.
- Comparación visual de QA: la sección «Medición en Meta y en el CRM» y «Recorrido en la landing» en
  1440×900 y 390×844, en los estados de la «Referencia visual».
- Resultado que quiero comprobar personalmente:
  - Pego el HTML final en el bloque «Código HTML» de una landing real en Systeme.io y la recorro.
  - En Meta («Probar eventos» o Meta Pixel Helper) veo las etapas `Etapa_<prefijo>_…`.
  - En el CRM veo las mismas etapas, la página «Publicada en…» y, tras «Actualizar ahora», los conteos de Meta.

## Dependencias y dudas

- Requiere, solo para producción (no bloquea la implementación, que usa la Graph API simulada y un `fbq` falso;
  mientras falte, los resultados muestran el aviso de AC-16):
  - El token del usuario del sistema «Renaser Lab Backend» en la configuración del CRM en producción
    (`RENASER_META_ANUNCIOS_TOKEN`), verificado antes con el script de solo lectura que propone esta conversación.
  - Que los dos Pixel estén asignados a ese usuario del sistema (Configuración del negocio → Orígenes de datos →
    Píxeles).
  - Un despliegue del CRM y del generador, que al publicar manda el Pixel, el modo, el prefijo y las etapas
    (`landing-service/panel`, con sus pruebas en `panel/test/crm.test.ts`).
- Decisiones tomadas:
  - El 21/10/2026 el usuario aprobó la maqueta (versión 9) tal cual como referencia visual.
- Decisiones pendientes: ninguna.
