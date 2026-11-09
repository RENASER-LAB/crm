# Contrato del kit

Es el acuerdo entre el sitio (`sitio/`), el motor de cuestionarios (`sitio/src/kit/registro/`),
el agente (`agente/`) y el panel (`panel/`). Si algo de aquí cambia, cambia en todos los lados.
Los esquemas están en `contratos/src/` (zod). La spec funcional está en `specs/`.

## Compilación: un evento por vez

- `EVENTO=<id>` elige el evento. El build lee `sitio/src/eventos/<id>/` y deja **solo ese
  evento** en `dist/`. Después `npm run exportar` lo copia a `salida/<id>/` y arma
  `salida/<id>.zip`.
- `npm run exportar -- <id> [--base /ruta/] [--pixel real|stub] [--registro-url URL] [--crm-url URL]`
  - `--base` es el `base` de Astro (por defecto `/`).
  - `--pixel` va a `PUBLIC_PIXEL_MODO` (por defecto `stub`).
  - `--registro-url` va a `PUBLIC_REGISTRO_URL`. Por defecto usa `evento.seguimiento.registro_url`;
    si es `null`, queda en modo demo.
  - `--crm-url` va a `PUBLIC_CRM_URL` (por defecto `RN_CRM_URL` del entorno; vacía = sin CRM). Con eso y
    `evento.seguimiento.crm_evento`, el registro de quien califica también va a `<CRM>/api/intake`. La
    revisión siempre la apunta a su CRM falso.
- `npm run ver -- <id> [--puerto 4321]` sirve `salida/<id>/` en local, respetando `--base`.
  Imprime la URL.
- `npm run revisar -- <id>` y `npm run capturar -- <id>` viven en `agente/src/revisar/`.
- Los scripts deben funcionar cuando se los llama desde `sitio/` con `cwd` en `sitio/`.

## Rutas (relativas a la carpeta de salida)

| Ruta | Archivo del evento | Componente del kit si falta |
|---|---|---|
| `/` | `landing/Landing.astro` | — (obligatorio) |
| `/<variante>/` | `<variante>/Landing.astro` | — (obligatorio si está en `variantes`) |
| `/registro/` | `registro/Cabecera.astro` + `registro/cuestionario.json` | `kit/registro/CabeceraBase.astro` |
| `/gracias/` | `gracias/Gracias.astro` | `kit/GraciasBase.astro` |
| `/privacidad/` | — | `kit/Privacidad.astro`, con `marca.privacidad.texto`; si `marca.privacidad.url` existe, el `Pie` enlaza ahí y esta ruta no se genera |

`registro/` solo existe con `registro.modo === "cuestionario"`. Los archivos de rutas están en
`sitio/src/pages/`: `index.astro`, `[variante]/index.astro`, `registro/[...r].astro`,
`gracias/index.astro` y `privacidad/[...p].astro`. Las dos con rest params son así para que puedan
no generarse. El `.zip` trae adentro una carpeta `<id>/`, y la exportación deja también
`salida/<id>.json` con las opciones usadas.

## Contexto de la página: `Astro.locals.rn`

La ruta lo llena antes de renderizar. Los componentes del kit lo leen; la IA nunca lo arma.

```ts
Astro.locals.rn = {
  evento: Evento,                 // evento.json validado
  marca: Marca,                   // marca/marca.json validado
  cuestionario: Cuestionario,     // el del evento, o cuestionarioCorto() si el modo es corto
  pagina: 'landing' | string /* variante */ | 'registro' | 'gracias' | 'privacidad',
  base: string,                   // import.meta.env.BASE_URL, termina en "/"
  medio: (nombre: string) => ImageMetadata | string,  // archivos de src/eventos/<id>/medios/
}
```

Las páginas del evento son componentes `.astro` **sin props**: todo lo leen del contexto o del kit.

## Componentes del kit (`sitio/src/kit/`)

Todos aceptan `class` y usan las variables de `tema.css` (§Tema). Entre paréntesis va el atributo
que la revisión busca.

| Componente | Props | Qué pinta |
|---|---|---|
| `Base.astro` | `titulo?`, `descripcion?` | `<html lang="es">`, head (SEO/OG desde `evento.seo`), `tema.css` del evento, `Seguimiento`, `<slot/>` y `Pie`. **Toda página lo usa**. |
| `Seguimiento.astro` | — | Pixel y `window.rn` (§Seguimiento). `<script data-kit="seguimiento">`. |
| `Pie.astro` | — | Política de privacidad, WhatsApp de consultas, redes y "© Renaser" (`data-kit="pie"`). |
| `Dato.astro` | `campo`, `formato?: 'largo'\|'corto'`, `sesion?` | `<span data-kit-dato="{campo}">`. Campos: `fecha`, `hora_inicio`, `hora_registro`, `hora_fin`, `ciudad`, `lugar`, `direccion`, `cupos`. Sin `sesion` usa la próxima. |
| `Sesiones.astro` | `claseItem?` | La lista de todas las sesiones (para eventos con varias fechas). |
| `Precio.astro` | `plan` | `<span data-kit-dato="precio">` con la moneda ("S/ 150"). |
| `BotonPlan.astro` | `plan`, slot | Va a `link_pago` (checkout de Hotmart o Niubiz) o a WhatsApp con el plan en el mensaje. Manda `InitiateCheckout` con `value` y `currency` (`data-kit="plan"`). Al link de Hotmart le suma `src` (el evento del CRM o el id del evento), `sck` (página y campaña), las UTM, el `fbclid` y los datos del registro (`name`, `email`, `phonenumber`) al tocarlo. **Evento de pago, fuera de gracias:** lleva al registro (`data-rn-registro`) y recuerda la entrada; el pago se hace en gracias. |
| `Pago.astro` | `titulo?` | En un evento de pago, el paso que sigue al registro: cada entrada con link de pago y su `BotonPlan` (`data-kit="pago"`). Va en gracias; `GraciasBase` ya lo trae. Fuera de un evento de pago no pinta nada. |
| `BotonRegistro.astro` | `textoPasado?`, slot | Va a `#registro` (modo corto) o a `{base}registro/` (`data-kit="cta"`). Después del evento muestra "Avísame de la próxima fecha". |
| `BotonWhatsApp.astro` | `tipo?: 'consultas'\|'grupo'`, `flotante?`, `mensaje?`, slot | `wa.me` o el grupo. Manda `Contact` (`data-kit="whatsapp"`). Si no hay número o grupo, no pinta nada. |
| `Cifras.astro` | hijo función `{(c) => …}`, o `claseItem?` | Solo las cifras aprobadas. Si no hay, no pinta nada. |
| `Testimonios.astro` | ídem (`claseItem?`) | Solo los aprobados. |
| `Ponente.astro` | `id?`, `foto?`, `nivel?: 2\|3`, `claseFoto?`, slot | Nombre, cargo, bio y foto (`data-kit="ponente"`). Sin `id`, el primer ponente del evento. `foto=""` la oculta (para poner la foto aparte con `Imagen`). Clases: `rn-ponente`, `__foto`, `__texto`, `__nombre`, `__cargo`, `__bio`. |
| `Imagen.astro` | `src`, `alt`, `widths?`, `sizes?`, `loading?`, `fetchpriority?` | `<Image>` de `astro:assets`, optimizada. `alt` obligatorio. |
| `VideoExterno.astro` | `url` (Vimeo/YouTube), `poster?`, `titulo?` | Fachada: el iframe se carga recién al tocar. |
| `VideoLigero.astro` | `src`, `poster`, `controles?`, `titulo?` | `<video muted playsinline preload="none">` que se carga al entrar en pantalla. |
| `CuentaRegresiva.astro` | — | Hasta la próxima sesión; se oculta al pasar. |
| `AgregarCalendario.astro` | `sesion?` | Descarga un `.ics`. |
| `registro/Registro.astro` | — | El motor (`data-kit="registro"`). Tiene tres modos:<br>• **corto:** formulario de un paso en línea, con `id="registro"`. Va en landings con modo `corto`, y en variantes de eventos con cuestionario sin filtro.<br>• **enlace:** botón a `registro/`, sin `id`. Va en landings de eventos con cuestionario y filtro.<br>• **pasos:** el cuestionario completo, en `/registro/`.<br>Las casillas (opciones y privacidad) quedan centradas con la primera línea de su texto a cualquier ancho: el evento no les cambia el tamaño, el margen ni el interlineado (`.rn-op input`, `.rn-op > span`); la letra se cambia en `.rn-reg` o en la etiqueta. |
| `registro/CabeceraBase.astro` | — | Cabecera por defecto del cuestionario: etiqueta, título e intro. |
| `GraciasBase.astro` | — | Gracias por defecto: título, grupo de WhatsApp, video opcional, `AgregarCalendario` y redes. Con `?r=nc`, el mensaje amable para quien no calificó. |

**Secciones:** cada sección de una landing lleva `data-seccion="<id>"`, con los ids de
`SECCIONES` en `contratos/src/brief.ts`. Cada página tiene **un solo `<h1>`**.

**`src` de `Imagen`:** el nombre del archivo en `medios/` del evento (`kelin-1.webp`) o la ruta de
una foto de la marca tal como está en `marca.json` (`marca/fotos/kelin/27.png`).

### Uso en una página del evento

```astro
---
// src/eventos/<id>/landing/Landing.astro (desde secciones/ las rutas son las mismas)
import { contexto } from '../../../lib/contexto';
import Base from '../../../kit/Base.astro';
import Dato from '../../../kit/Dato.astro';
import BotonRegistro from '../../../kit/BotonRegistro.astro';
import Imagen from '../../../kit/Imagen.astro';
import Ponente from '../../../kit/Ponente.astro';
import Precio from '../../../kit/Precio.astro';
import BotonPlan from '../../../kit/BotonPlan.astro';
import Registro from '../../../kit/registro/Registro.astro';
import Portada from '../secciones/Portada.astro';
const { evento } = contexto(Astro);   // lo mismo que Astro.locals.rn
---
<Base>
  <main>
    <Portada />
    <section data-seccion="ponentes"><Ponente nivel={2} /></section>
    <section data-seccion="planes">
      {evento.planes.map(p => (<article><h3>{p.nombre}</h3><Precio plan={p.id} /><BotonPlan plan={p.id}>Quiero esta</BotonPlan></article>))}
    </section>
    <section data-seccion="registro">
      <p>Nos vemos el <Dato campo="fecha" /> en <Dato campo="lugar" />, <Dato campo="ciudad" />.</p>
      <Registro />
    </section>
  </main>
</Base>
```

En `Portada`: `<h1>{evento.campana}</h1>`, `<Dato campo="fecha" />`, `<Dato campo="ciudad" />`,
`<BotonRegistro>Reservar mi lugar</BotonRegistro>` e `<Imagen src="marca/fotos/kelin/1.png"
alt="…" loading="eager" fetchpriority="high" />`.

## Tema (`src/eventos/<id>/tema.css`)

Define estas variables en `:root`; `kit/marca.css` trae valores por defecto para todas:

```
--rn-fondo --rn-superficie --rn-borde --rn-texto --rn-texto-suave --rn-acento --rn-acento-texto
--rn-fuente-titulos --rn-fuente-texto --rn-radio --rn-radio-boton --rn-sombra-boton
--rn-whatsapp --rn-ancho --rn-error --rn-exito
```

Los estilos del kit van en `@layer rn-kit`, por debajo de Tailwind, así el diseño del evento
los puede pisar. Una página de gracias propia marca sus dos mensajes con `data-rn-gracias="ok"` y
`data-rn-gracias="nc"`.

Si el tema usa Google Fonts, las importa con `@import` al inicio. El kit no usa colores
literales: todo sale de estas variables.

## Seguimiento

- `PUBLIC_PIXEL_MODO = 'real' | 'stub'`.
  - `real`: código base de Meta con el Pixel del evento (`seguimiento.pixel_id` o el por defecto de
    la marca).
  - `stub`: `window.fbq` falso que hace `window.__eventosPixel.push({ tipo: 'track' | 'trackCustom', nombre, datos, opciones })`.
- `window.rn`:
  - `evento(nombre, datos?, eventID?)`: estándar o personalizado. Los personalizados llevan el
    prefijo si existe, con el formato `<prefijo>_<Nombre>`.
  - `personalizado(nombre, datos?)`: personalizado con el prefijo. En `stub` se registra como
    `trackCustom`.
  - `utm()`, `fbp()`, `fbc()`, `pasado()`.
  - `linkPago(url)`: el link de Hotmart con `src`, `sck`, las UTM y el `fbclid` (`sitio/src/lib/link-pago.ts`); los demás links quedan igual.
- **Al cargar:**
  - **landing o variante:** `PageView`, `ViewContent {content_name: campana, content_category: 'evento'}`
    y `<prefijo>_Info_View`;
  - **registro:** `PageView` y `<prefijo>_Formulario_Iniciado`;
  - **gracias y privacidad:** solo `PageView`.
- **Completo y calificado:** `Lead` y `CompleteRegistration`, cada uno con su `eventID`, más
  `<prefijo>_Lead`.
- **Completo y no calificado:** solo `<prefijo>_No_Calificado`.
- **Botones:** `Contact` (WhatsApp) e `InitiateCheckout` (plan).
- **Etapas del embudo** (`contratos/src/embudo.ts`, `sitio/src/lib/embudo.ts`): hasta 7 por evento, las de
  `marca.embudo` o las de `seguimiento.embudo`. Cada una va al Pixel una vez por sesión como
  `trackCustom('Etapa_<prefijo>_<Nombre>', {etapa, orden, de})` (`Etapa_Sistema_Alto_Vio_Precios`, hasta 50 caracteres).
  Disparadores: `entro`, `seccion:<id>` (la sección estuvo un segundo en el medio de la pantalla), `bajo:25|50|75|100`,
  `clic:registro|whatsapp|pago`, `formulario` (lo primero que escribe), `paso:<n>`, `registro` y `califico`.
  Salen del kit y de `data-seccion`: por eso cada sección lleva su `data-seccion` aunque el diseño cambie.
  Publicada en el CRM (base `/l/<código>/v<n>/` y `crm_campana`), cada etapa también va con `sendBeacon` a
  `POST /l/<código>/etapas` (id de visita al azar de la pestaña, la etapa y las UTM; nada de la persona): es el
  «Recorrido en la landing» de la consola. En vista previa no va.
  Se editan en el panel: Marca → «Etapas del recorrido» (las de todos los eventos) y Datos del evento → «Etapas del
  recorrido» (las de la marca o propias). El panel lee las secciones de la landing armada (`salida/<evento>/`) y
  avisa de las etapas que no se contarían (`faltaParaDisparar`, lo mismo que el control `embudo` de la revisión).
- **Antes del primer paint**, `Base` pone `data-rn-estado="activo"|"pasado"` en `<html>`. Los
  elementos con `data-rn-si="activo"` o `data-rn-si="pasado"` se muestran según ese estado.

## CRM y pagos

- **Registro al CRM:** con `PUBLIC_CRM_URL` y `seguimiento.crm_evento` (slug del evento en el CRM), quien
  califica también va a `POST <CRM>/api/intake` con el contrato del CRM: nombre, `+51…`, correo, el día de
  la sesión elegida (vacío si hay una sola), el consentimiento de la casilla (texto y versión) y las UTM.
  Si el CRM responde 4xx no se reintenta; si la red falla, queda en `rn-pendientes-crm`. El CRM tiene que
  aceptar el origen de la landing (`CORS_ORIGENES`).
- **Evento de pago** (`acceso.tipo = pagado` y alguna entrada con `link_pago`): primero el registro, después
  el pago. Los `BotonPlan` de la landing llevan al registro; el registro avisa `requierePago: true` al CRM
  (que no emite la entrada todavía) y deja nombre, correo y WhatsApp en `rn-comprador` (sessionStorage);
  gracias muestra `<Pago />`. El webhook de Hotmart del CRM emite la entrada cuando el pago se aprueba.

## Publicar en el CRM (specs/010 del CRM)

- `seguimiento.crm_campana` (`codigo`, `whatsapp`, `saludo`): la variante de campaña del CRM. El registro manda
  `origen.campana` = código y siempre la fecha de la sesión; los `wa.me` (`urlConsultas` en `lib/formato.ts`) van al
  número del bot con el saludo y `(c:<código>)`.
- **Publicar** (panel → «Publicar esta versión en el CRM»): `exportar --base /l/<código>/v<n>/ --crm-url <CRM público>
  --dist sitio/dist/<id>--crm --salida <tmp>` y el zip a `POST /api/admin/variantes/{id}/sitios` con `numero=n`. Se
  aprueba en la consola; aprobada, `/l/<código>/` lleva a esa versión.
- **Vista previa** (`?rn_vista=1` o un marco aislado, `window.origin === 'null'`): Pixel falso y sin envíos
  (`window.rn.vista()`).

## Envío de registros

El cuerpo es `EnvioRegistro` (`contratos/src/registro.ts`) y va por `POST` a
`PUBLIC_REGISTRO_URL`:
- al terminar el paso 1, con `completo: false`;
- al terminar todo, con `completo: true`.

Sin URL es el modo demo: no envía nada y deja un aviso en la consola. Si la URL falla, reintenta
una vez, guarda el envío en `localStorage` (`rn-pendientes`) y deja seguir. El detalle está en
`sitio/src/kit/CONTRATO-REGISTRO.md`.
- La casilla de privacidad viaja como `acepta_privacidad: true`.
- El campo trampa se llama `sitio_web`; si viene lleno, no se envía nada.
- Los textos de un cuestionario pueden llevar marcadores (`{ciudad}`, `{fecha}`,
  `{hora_inicio}`, `{hora_registro}`, `{lugar}`, `{campana}`). El motor los reemplaza con los
  datos de `evento.json`, así las plantillas nunca traen fechas fijas.

## Medios

- Los archivos de cada evento van en `src/eventos/<id>/medios/`: `.jpg`, `.png` y `.webp` como
  imágenes optimizadas, y `.mp4` como URL.
- Los de la marca van en `marca/fotos/<ponente>/`.
- `Imagen` y `rn.medio()` resuelven primero el evento y después la marca.

## Editor visual (fase 4)

- **`data-rn-src="<archivo>:<línea>:<columna>"`:** el plugin `sitio/plugins/anotar-fuente.mjs` lo
  agrega a cada elemento HTML de los `.astro` del evento. La ruta es relativa a
  `src/eventos/<id>/` y la columna se cuenta en unidades de string de JS.
- **`data-rn-medio="<src>"`:** lo pone `Imagen` en el `<img>`, con el `src` tal cual se escribió.
- **Dónde quedan las marcas:** las dos solo están en `sitio/dist/<id>/`, que es de donde lee el
  editor. `exportar` las quita de `salida/` y del zip.
- **`src/eventos/<id>/ajustes.json`:** ajustes a mano (`Ajustes` en `contratos/src/ajustes.ts`):
  - `tema` son variables de `:root` para todas las páginas;
  - `reglas` son CSS por página y por dispositivo (celular hasta 899.98 px, escritorio desde 900 px).
  - Solo lo escribe el panel. El agente no puede tocarlo.
  - Si no valida, el build se detiene.
  - Cada regla se engancha a la estructura de la página. Si un cambio la deja sin su elemento, el editor
    y el control "Ajustes manuales" de la revisión avisan.
- **Negrita y saltos de línea:** el editor los guarda como `<strong>` y `<br />`, solo dentro de
  elementos cuyo texto está escrito directo en la plantilla (sin `{…}` ni componentes). Un texto que
  sale de una lista en el frontmatter se edita sin formato.
- **`<style id="rn-ajustes">`:** `Base` pinta ahí `ajustesCss(ajustes, pagina)`, al final del
  `<head>`. Va sin capa y con `!important`, para quedar encima del tema y de las secciones.

## Quién toca qué (trabajo en paralelo)

| Carpeta | Dueño |
|---|---|
| `contratos/` | coordinación (cambios con aviso) |
| `sitio/` salvo lo de abajo | kit |
| `sitio/src/kit/registro/`, `sitio/src/kit/CONTRATO-REGISTRO.md`, `marca/cuestionarios/` | motor de cuestionarios |
| `sitio/src/eventos/ejemplo/`, `marca/marca.json` | evento de ejemplo |
| `agente/`, `.claude/skills/` | agente |
| `panel/` | panel |

## Referencias y molde

- `brief.referencias` acepta un link suelto (inspiración) o `{ url, modo: "inspiracion" | "modelo" }`.
  Se normaliza a objetos; como mucho uno es `modelo` (el molde, "Que se parezca a esta").
- El agente deja en `trabajo/<id>/referencias/`:
  - `<n>/mosaico-{movil,escritorio}-N.jpg`, capturadas pantalla por pantalla;
  - `<n>/ficha.json`;
  - si es el molde, también `<n>/ficha-molde.json` y `<n>/pantalla-{movil,escritorio}-0N.jpg`;
  - `referencias.json` (la lista, con `modo`) y `fuentes.json` (las fuentes del molde).
- Las fuentes del molde que están en Google Fonts se descargan a `sitio/src/eventos/<id>/fuentes/`
  antes de la sesión; el `@font-face` lo pega el agente en `tema.css`.
- Con molde, la revisión arma `trabajo/<id>/capturas/comparacion-{movil,escritorio}.jpg` y agrega
  el aviso `molde` ("Parecido con el molde"); el aviso `parecido` ("Distinto del último evento")
  no corre.

## Campos del formulario (para la revisión)

- Cada campo del motor lleva `name="<id de la pregunta>"`.
- Las opciones (`radio` o `checkbox`) llevan `value` con el texto de la opción.
- La casilla de privacidad lleva `name="acepta_privacidad"`.

La revisión automática del agente se apoya en esto.

## Modos de generación del panel

| `RN_GENERADOR` | Qué hace | Script |
|---|---|---|
| sin definir | Agente real: llama a GPT-6.1 Sol (Codex) y gasta | `npm start` |
| `agente-simulado` | Recorrido real del agente (medios, referencias, revisión y exportación), sin el modelo | `npm run sin-modelo` |
| `simulado` | Simulador interno del panel, sin el sitio | `npm run simulado` |

Nadie hace commits: los hace la coordinación.
