# Fase 2 — Agente diseñador

**Objetivo:** `npm run generar -- trabajo/<evento>/brief.json` crea las páginas de un evento
**nuevo** en `sitio/src/eventos/<evento>/`: tema, landing, variantes, cabecera del cuestionario
y gracias, todas con el mismo diseño. Deben pasar la revisión automática y quedar exportadas
como HTML en `salida/<evento>/` (fase 1, §7). Funciona desde la terminal, sin el panel.

## 1. El brief

`agente/` (Node 22, TypeScript). El esquema se valida con zod; es el mismo que usará el panel.

```json
{
  "evento": "alquimia-aqp-nov-2026",
  "campana": "Alquimia para Crear Riqueza",
  "sesiones": [ { "id": "aqp", "ciudad": "Arequipa", "lugar": "Teatro Fénix", "direccion": "…",
                  "fecha": "2026-11-14", "hora_registro": "17:30", "hora_inicio": "18:00",
                  "hora_fin": "21:00" } ],
  "acceso": { "tipo": "gratuito", "cupos": 30 },
  "ponentes": ["kelin"],
  "indicaciones": "Más sobrio que Alquimia de junio, que se sienta exclusivo…",
  "variantes": ["landing", "corta"],
  "secciones": ["portada", "problema", "para_quien", "metodo", "ponentes", "galeria", "video",
                "cifras", "testimonios", "planes", "ubicacion", "preguntas", "registro",
                "whatsapp_flotante", "cuenta_regresiva"],
  "planes": [],
  "registro": { "modo": "cuestionario", "filtro": true, "cuestionario": "marca/cuestionarios/alquimia-filtro.json" },
  "gracias": { "grupo_whatsapp": "https://chat.whatsapp.com/…", "video_vimeo": null },
  "medios": { "ponentes": { "kelin": ["…/k1.jpg"] }, "grupales": ["…/g1.jpg"],
              "videos": [], "videos_vimeo": [], "ia": [] },
  "referencias": ["https://www.escuelarenaser.com/alquimiayriqueza",
                  { "url": "https://elena-voss-portfolio-template-v3.21st.app/", "modo": "modelo" }],
  "seguimiento": { "pixel_id": null, "prefijo_eventos": "Alquimia_Nov" }
}
```

**Secciones:**
- `portada` y `registro` son obligatorias.
- `problema`: el dolor, con frases cortas.
- `para_quien`: "es para ti si… / no es para ti si…".
- `metodo`: qué vas a vivir o los pasos, por ejemplo Ver · Identificar · Transformar.
- Las demás: `ponentes`, `galeria`, `video`, `cifras`, `testimonios`, `planes`, `ubicacion`,
  `preguntas`, `whatsapp_flotante` y `cuenta_regresiva`.
- La variante `corta` usa por defecto `portada`, `para_quien`, `galeria` y `registro`.
  - Si el evento tiene cuestionario **con filtro**, su botón lleva al cuestionario: nadie se
    saltea el filtro.
  - Si no, muestra el formulario corto en línea.

**Reglas de validación** (si una sección pide datos que no hay, se quita y se avisa; no falla):

| Regla | Sin datos |
|---|---|
| `cifras` y `testimonios` solo con datos aprobados de `marca.json` | se quita la sección |
| `planes` exige al menos un plan con nombre, precio y link de pago o WhatsApp | se quita la sección |
| `galeria` exige al menos 3 fotos `grupales` o un video | se quita la sección |
| `ponentes` exige al menos 1 foto de cada ponente elegido | se quita la sección |
| `video` exige un video propio o de Vimeo | se quita la sección |
| Sesiones con fecha futura y horas `HH:MM` | error |
| `evento` en kebab-case y que no exista (salvo en "pedir cambios") | error |
| El cuestionario valida con el esquema de la fase 1 | error |

## 2. Recorrido de `generar`

1. **Validar** y escribir `evento.json` y `registro/cuestionario.json`. Esos archivos los
   escribe el código, no la IA.
2. **Medios** con `sharp`: quitar EXIF/GPS, máximo 2000 px y WebP o JPEG, con nombres neutros
   (`kelin-1.webp`, `grupal-3.webp`). Videos propios con `ffmpeg`: 720p, H.264, sin audio, menos
   de 8 MB y un póster.
3. **Referencias** (`agente/referencias.ts`):
   - Cada link tiene un modo:
     - **inspiración** (un string suelto, o `{ url, modo: "inspiracion" }`): se toma el estilo;
     - **modelo** (`{ url, modo: "modelo" }`): es el **molde**, la página tiene que parecerse a
       esta. Hay como mucho un molde por evento; con más de uno el brief no valida.
   - Siempre se incluyen 3 capturas de `marca/referencias/` (las del mismo tipo de evento o las
     más recientes) como base de la marca.
   - Por cada link, Playwright:
     - abre la página y espera `networkidle` más 2,5 s;
     - captura **pantalla por pantalla** a 390×844 y a 1440×900: baja con la rueda de a 150 px y
       espera cada animación antes de capturar. Así las plantillas animadas (21st.dev, GSAP), que
       muestran su contenido al hacer scroll, no salen con bloques negros. Las pantallas se arman
       en mosaicos (5 por imagen en celular, 2×2 en escritorio);
     - genera una ficha: tipografías, colores, títulos h1–h3 en orden, campos, canvas/WebGL o
       video. Si el link es de `dominios_propios`, también el texto.
   - **Del molde,** además:
     - `ficha-molde.json`, sacada en escritorio: secciones en orden con su alto, tipo de
       composición (portada, columnas, texto + imagen, carrusel horizontal, lista, acordeón),
       fondo, columnas e imágenes; escala tipográfica de h1, h2, h3 y cuerpo; familias; colores
       de fondo dominantes por superficie y de texto; radios; tratamiento de fotos (filtros y
       `mix-blend-mode`); botones; y las fuentes que cargó la página;
     - las primeras 4 pantallas sueltas de cada modo, para el montaje de comparación.
   - **Fuentes del molde** (`agente/fuentes.ts`): si su familia está en Google Fonts, el código
     (no la IA, que no tiene red) baja el woff2 latino a `sitio/src/eventos/<id>/fuentes/` y le
     pasa al agente las líneas de `@font-face`. Si no está (fuente comercial), se avisa y se
     sugiere la más parecida que sí está. Queda en `trabajo/<id>/referencias/fuentes.json`.
   - Se guarda en `trabajo/<evento>/referencias/<n>/`. Timeout de 45 s por link; si falla, se
     sigue sin esa referencia (con molde, se avisa que no se pudo usar).
   - De las referencias de terceros no se descarga nada más que capturas, fichas y, del molde,
     sus fuentes desde Google Fonts.
4. **Sesión del agente** (§3).
5. **Informe** `trabajo/<evento>/informe.json`: estado, controles, rondas, tokens, costo,
   capturas y la ruta de la salida.
6. Si pasa la revisión: `npm run exportar -- <evento>` (con `PUBLIC_PIXEL_MODO=real`) e
   imprimir la ruta de `salida/<evento>/`, la del `.zip` y el comando `npm run ver` para
   mirarla.

## 3. Sesión del agente (`agente/disenar.ts`)

Opciones de `query()` de `@anthropic-ai/claude-agent-sdk`:

| Opción | Valor |
|---|---|
| `model` | `claude-opus-5-5` |
| `effort` | `medium` por defecto; se cambia con `ESFUERZO` en `.env` (`low` a `max`). Más alto razona más y cuesta más |
| `cwd` | `sitio/` |
| `additionalDirectories` | `trabajo/<evento>/` y `marca/` (solo lectura) |
| `allowedTools` | `Read`, `Write`, `Edit`, `Glob`, `Grep`, `Bash`, `Skill` |
| `disallowedTools` | `WebFetch`, `WebSearch` |
| `canUseTool` | `Write`/`Edit` solo dentro de `src/eventos/<evento>/`, salvo `evento.json` y `cuestionario.json`. `Bash` solo para `npm run exportar -- <evento>`, `npm run revisar -- <evento>` y `npm run capturar -- <evento>`. Todo lo demás se niega con un motivo. |
| `skills` | la skill de diseño en `.claude/skills/` (impeccable) |
| `settingSources` | `["project"]` |
| `systemPrompt` | preset `claude_code` + `append` con `agente/prompt-sistema.md`, `contratos/KIT.md` (sin las secciones de coordinación, panel y editor), `marca/PRODUCT.md` y `marca/DESIGN.md`, ya leídos |
| `env` | el del proceso más `IMPECCABLE_CONTEXT_DIR=marca/`, para que la skill encuentre `PRODUCT.md` y `DESIGN.md` |
| `maxTurns` | `MAX_TURNOS`, por defecto 40 |
| `maxBudgetUsd` | `PRESUPUESTO_USD`, por defecto 2,5 |

**Orden del trabajo:**
1. `tema.css`, la identidad del evento.
2. La landing principal.
3. Las variantes.
4. `registro/Cabecera.astro`: la pantalla de inicio y el marco del cuestionario.
5. Opcional: `gracias/Gracias.astro`.

Todo usa el mismo `tema.css`, así el cuestionario y la página de gracias se ven parte del mismo
evento.

**`prompt-sistema.md` debe fijar:**
- **Sin molde: diseño nuevo por evento.** La marca se reconoce en el tono, los fondos oscuros
  con un acento, los títulos grandes, las etiquetas espaciadas y las tarjetas suaves. Hay que
  **variar** el acento, las tipografías y la composición, y no repetir el último evento.
- **Con molde: que se parezca.** La regla anterior no aplica. Se replica la estructura y el orden
  de las secciones, la composición de cada bloque, la escala tipográfica, la tipografía, la
  estrategia de color, el tratamiento de fotos, los botones y el ritmo. Cambia solo el contenido:
  textos de Renaser, datos con el kit y fotos de los ponentes. El celular sigue primero: si el
  molde está pensado para escritorio, se adapta su lógica sin perder la forma. Lo aprendido a
  mano queda escrito (retrato a sangre con un degradado en `screen` sobre una foto de estudio
  oscura, o la foto en grises en `multiply`; el `mix-blend-mode` en el contenedor, no en la
  `<img>`; píldoras con `box-sizing: border-box`). El prompt de usuario trae una sección "Molde"
  con la ficha resumida y las fuentes ya descargadas.
- **Referencias:**
  - las de la marca y las de `dominios_propios` pueden retomar frases;
  - las de terceros son solo estilo, ritmo y estructura: nunca sus textos, logos ni imágenes,
    ni enlazar sus archivos.
- **Primero el celular:** se diseña a 390 px y después se amplía.
- **Datos y seguimiento solo con el kit:**
  - fechas, horas, lugares, cupos, precios, cifras, ponentes y testimonios con sus componentes;
  - registro, botones y seguimiento solo con el kit;
  - no tocar `src/kit/`.
- **Copia:** español, con el tono de Renaser: directo, que confronta con frases cortas y una
  idea por línea, cálido y sin promesas exageradas. No inventar testimonios, cifras, logros,
  precios ni nombres.
- **Secciones:** solo las del brief, en el orden que mejor venda. La portada lleva el nombre del
  evento, la fecha, la ciudad y el botón de registro visibles sin hacer scroll.
- **Efectos pesados** (WebGL, canvas): como mucho uno, solo en la portada de la landing
  principal, cargado después del resto y con una imagen fija en `prefers-reduced-motion` y en
  pantallas pequeñas. Nunca en el cuestionario.
- **Cuestionario:** que se sienta parte de la landing, pero sin distracciones. Una columna, los
  campos grandes y el botón "Siguiente" siempre a la vista.
- Las fotos de `ia` nunca van en la galería ni como "eventos pasados".
- **Cuándo termina:** cuando `npm run revisar` pasa **y** el agente miró las capturas de cada
  página en celular y escritorio y está conforme. Como mucho 1 ronda de mejora visual después
  del primer pase, mirando 3 capturas por ronda. `canUseTool` niega `npm run revisar` después de
  la cuarta vez (`MAX_REVISIONES`).

### Para gastar menos

Cada turno vuelve a leer toda la conversación (imágenes incluidas), así que lo que más pesa es la
cantidad de turnos y lo que se abre. Por eso:
- **Contexto ya resumido:** el KIT, la marca y la lista de controles de la revisión van en el
  prompt de sistema; el agente no abre `KIT.md` ni los componentes del kit.
- **Hoja de contactos:** `trabajo/<evento>/hoja-fotos.jpg` junta todas las fotos (del evento y de
  la marca) con el nombre que va en `<Imagen src>`. Se mira una vez en vez de abrir cada foto.
- **Evento parecido** (`agente/src/parecido.ts`): entre los eventos con brief y con la última
  revisión aprobada, el que comparte molde, secciones, modo de registro y variantes.
  - Con el **mismo molde**, su diseño se copia a la carpeta nueva (sin `evento.json`, cuestionario,
    fotos, `ajustes.json` ni páginas que el brief no trae) y el agente solo lo adapta.
  - Si no, el prompt lo muestra como ejemplo de uso del kit, en lugar del evento `ejemplo`.
- **Con molde**, las referencias de la marca no se pasan: `DESIGN.md` ya las resume.
- **Tope sin perder lo pagado:** si la sesión se corta por el tope de turnos o de presupuesto, por
  falta de saldo o porque Anthropic no responde, y el agente ya escribió algo, se corre la revisión
  igual. Si pasa, se entrega con un aviso; si no, falla con el motivo.

### Errores de Anthropic

`disenar()` traduce el error de la API (`SDKAssistantMessage.error`, o el texto si no viene) a un
mensaje simple y a `informe.causa`: `sin_saldo` (`billing_error`, "Credit balance is too low"),
`clave`, `saturado` o `tope`. El panel lo muestra como título ("Sin saldo en Anthropic.").
"Intentar de nuevo" en una creación que no terminó manda `retomar: true`: el brief no falla porque
el evento ya exista, y el agente sigue con lo que quedó escrito en vez de empezar de cero.

## 4. Revisión automática (`npm run revisar -- <evento>`)

Script en `sitio/`. Revisa **todas las páginas** del evento:
- Exporta el evento con el Pixel en `stub` y lo sirve en local.
- `PUBLIC_REGISTRO_URL` apunta a un receptor falso que levanta el propio script y que guarda lo
  que recibe.
- Corre Playwright sobre esa salida.
- Escribe `trabajo/<evento>/revision.json` y guarda capturas en `trabajo/<evento>/capturas/`
  (móvil y escritorio).
- Sale con código 1 si un control bloqueante falla.

| Control | Bloquea |
|---|---|
| El build pasa | sí |
| Cada página usa `Base`, con un solo `data-kit="seguimiento"` y `data-kit="pie"` (con el link a la política de privacidad); la landing tiene `data-kit="cta"` | sí |
| Fecha, hora, ciudad y lugar presentes vía `data-kit-dato` | sí |
| Pixel `stub`: en la landing `PageView` + `ViewContent` (+ personalizados); en el cuestionario `PageView` + `Formulario_Iniciado` | sí |
| Cuestionario calificado, de punta a punta: paso 1 → envío con `completo: false` → completar → envío con `completo: true`, `calificado: true` y sus `event_ids` → `Lead` y `CompleteRegistration` con esos mismos `eventID` → gracias. Los cuerpos cumplen el contrato | sí |
| Cuestionario no calificado: sin `Lead` y con el mensaje amable | sí |
| Modo `corto` (si hay variante): enviar desde la landing → gracias | sí |
| Con el reloj de Playwright después del evento: aparece "Avísame de la próxima fecha" | sí |
| 390 px: sin scroll horizontal y el `cta` visible en la primera pantalla | sí |
| Peso de la carga inicial por página (comprimido, sin video bajo demanda): landing ≤ 1,5 MB, cuestionario y gracias ≤ 500 KB; JS ≤ 250 KB | sí |
| Ninguna petición a dominios fuera de la lista: el propio sitio, `connect.facebook.net`, `www.facebook.com`, Google Fonts y Google Maps; Vimeo y YouTube solo al tocar | sí |
| Sin errores en consola ni recursos con 4xx/5xx; la salida también funciona con `--base /prueba/` | sí |
| `<img>` con `alt`, un solo `h1`, `lang="es"` | sí |
| Sin textos de relleno: `Lorem`, `TODO`, `undefined`, `{{`, `NaN` | sí |
| Contraste (axe-core, solo serios) | aviso |
| Secciones del brief presentes (`data-seccion`) | aviso |
| Parecido con el último evento (paleta y tipografías iguales); no corre si hay molde | aviso |
| **Parecido con el molde** (si hay molde): familia tipográfica principal, cuántos de los 3 colores dominantes del molde aparecen y cantidad de secciones. Además arma `capturas/comparacion-movil.jpg` y `comparacion-escritorio.jpg` (arriba las primeras 4 pantallas del molde, abajo las de la landing), que el agente mira en cada ronda | aviso |

`npm run capturar -- <evento>` solo saca capturas.

## 5. Pedir cambios

`npm run generar -- trabajo/<evento>/brief.json --cambios "texto" [--pagina landing|corta|registro|gracias]`
abre una sesión nueva sobre la misma carpeta, con el informe anterior, las capturas y el pedido.
Antes de cambiar nada, copia la versión anterior en `trabajo/<evento>/versiones/<n>/`. Pasa por
la misma revisión.

## Criterios de aceptación

- [ ] Con `agente/ejemplos/brief.json` (landing + corta + cuestionario) salen todas las páginas
      y pasan `revisar` sin intervención.
- [ ] El cuestionario y la página de gracias usan el mismo `tema.css` que la landing, y se nota
      a simple vista en las capturas.
- [ ] Dos generaciones con el mismo brief dan diseños claramente distintos, y ambos se
      reconocen como Renaser.
- [ ] Con la referencia ZEN, el resultado toma algo de su estilo, sin sus textos, imágenes ni el
      Spline, y pasa el control de peso.
- [ ] Sin referencias externas también sale completo, usando la base de la marca.
- [ ] Sin cifras aprobadas, la sección de cifras no sale, aunque esté marcada.
- [ ] `canUseTool` niega editar `src/kit/`, `evento.json` o correr otros comandos (probado con
      una prueba unitaria).
- [ ] El informe registra los tokens y el costo, y la sesión respeta `maxBudgetUsd`.
