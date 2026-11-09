# Landings de eventos Renaser — spec

Sistema para **generar** las páginas de los eventos presenciales de Renaser. Cada evento tiene un
diseño nuevo, conectado al Pixel de Meta y pensado para el tráfico de anuncios que llega desde
el celular. El resultado es una carpeta de **HTML estático** por evento, lista para subir a
cualquier hosting. Hoy esas páginas se arman a mano en systeme.io (ver
[../marca/referencias/](../marca/referencias/README.md)).

**Es un proyecto aparte de Uhgo.** Vive entero en este repositorio y no usa `piloto-marketing`
ni n8n.

**Por ahora, solo generación.** El despliegue, el servidor de registros y la Conversions API
quedan para después (ver "Fuera de alcance").

## Un evento, varias páginas con el mismo diseño

| Página | Archivo de salida | ¿Siempre? |
|---|---|---|
| Landing principal (larga) | `index.html` | sí |
| Otra versión, p. ej. corta (comparte datos y diseño) | `<variante>/index.html` | opcional |
| Cuestionario por pasos | `registro/index.html` | opcional |
| Gracias | `gracias/index.html` | sí |

**El registro puede ser de dos formas,** según el evento:
- **formulario corto** dentro de la landing;
- **cuestionario** en una página aparte, a la que lleva el botón de la landing.

El formulario corto y el cuestionario son el **mismo motor**: el formulario corto es un
cuestionario de un solo paso. El diseño se define una vez por evento (`tema.css`) y lo usan
todas sus páginas.

## Cómo funciona

```
Panel (formulario)                                              fase 3
  evento · sesiones · ponentes · indicaciones · secciones · planes
  registro (corto o cuestionario) · fotos · fotos IA · referencias
      ↓  brief.json + cuestionario.json
Agente diseñador (Codex de OpenAI + GPT-6.1 Sol)                fase 2
  1. Mira las referencias de la marca y los links (capturas con Playwright)
  2. Define el tema del evento y escribe la landing, la cabecera del cuestionario y la página
     de gracias, usando el kit
  3. Compila, se revisa con Playwright, mira sus capturas y corrige
      ↓
Proyecto Astro + kit fijo (Pixel, cuestionario, WhatsApp, datos)      fase 1
      ↓
salida/<evento>/  (HTML + CSS + JS + medios)  y  salida/<evento>.zip
```

## Fases

| Fase | Spec | Resultado |
|---|---|---|
| 1 | [fase-1-kit-y-seguimiento.md](fase-1-kit-y-seguimiento.md) | Proyecto Astro con el kit, el motor de cuestionarios y el Pixel; un evento de ejemplo hecho a mano; `npm run exportar` deja el HTML |
| 2 | [fase-2-agente-disenador.md](fase-2-agente-disenador.md) | `npm run generar -- brief.json` crea las páginas de un evento nuevo, pasan la revisión automática y quedan exportadas |
| 3 | [fase-3-panel.md](fase-3-panel.md) | Panel sencillo (frontend): asistente de 4 pasos, vista en marco de celular, pedir cambios, descargar el HTML, editar preguntas, fotos con IA y marca |

Cada fase se puede usar sola: la 1 ya exporta eventos armados a mano, y la 2 funciona desde la
terminal.

## Decisiones

- **La IA diseña libremente sobre un kit que no puede tocar.** Pixel, cuestionario, formularios,
  botones de pago y WhatsApp, y los datos del evento salen de componentes fijos. Cada evento se
  ve distinto y el Pixel nunca se rompe.
- **Astro solo para construir.** El agente escribe archivos `.astro` (casi HTML), y lo que se
  publica es HTML, CSS y un poco de JS, sin ningún framework.
- **Primero el celular.** Límites de peso y revisión con un viewport de 390 px.
- **La IA nunca inventa** fechas, precios, cifras ("+12 años"), testimonios ni nombres. Salen
  de `marca/marca.json` o del brief. Si falta el dato, la sección no sale.
- **Referencias:**
  - las de la marca (`marca/referencias/` y cualquier página de `escuelarenaser.com`) sirven
    de base de estilo y de tono, y se pueden retomar sus frases;
  - los links de terceros son solo inspiración: nunca se copian sus textos, logos ni imágenes.
- **Fotos con IA:** solo retratos de un ponente con su consentimiento, aprobados foto por foto.
  Nunca fotos de público ni de "eventos pasados" inventados.
- **El cuestionario es un filtro.** Las respuestas pueden descalificar o sumar puntos. Solo los
  registros completos y calificados disparan `Lead`, para que los anuncios optimicen por
  calidad.
- **Los registros se envían a una URL configurable** (`PUBLIC_REGISTRO_URL`), con un contrato
  documentado. Sin URL, el formulario funciona en modo demo.

## Stack

| Pieza | Herramienta |
|---|---|
| Páginas | Astro (salida estática) + Tailwind 4, Node 22 |
| Agente | `@openai/codex-sdk` (Codex), modelo `gpt-6.1-sol`, esfuerzo `medium` (`MODELO`, `ESFUERZO`) |
| Cuestionario con IA | OpenAI Responses API, `gpt-6.1-sol`, salida estructurada |
| Revisión y referencias | Playwright (Chromium) |
| Medición | Pixel de Meta en el navegador (un Pixel por evento) |
| Pagos | Links de pago de Niubiz por plan (los mismos que ya usan) |
| Fotos IA | OpenAI `gpt-image-2.5-sunburst` |

## Estructura del repositorio

```
specs/                       estas specs
marca/
  marca.json                 ponentes, cifras aprobadas, testimonios, redes, Pixels, grupos de WhatsApp
  referencias/               capturas y fichas de las páginas actuales de la cliente
  cuestionarios/             plantillas sacadas de sus formularios actuales
sitio/                       proyecto Astro (fase 1)
  src/kit/                   componentes fijos
  src/eventos/<evento>/      evento.json, tema.css, medios/, páginas (landing, variantes,
                             cuestionario, gracias)
agente/                      agente diseñador y revisión (fase 2), servidor y panel (fase 3)
.claude/skills/              la skill de diseño que carga el agente
trabajo/<evento>/            brief, capturas e informes de cada generación (no se versiona)
salida/<evento>/             el HTML final de cada evento, más su .zip (no se versiona)
```

## Datos que faltan (no bloquean el inicio)

| Dato | Lo necesita | Mientras tanto |
|---|---|---|
| Qué Pixel usar por defecto (`778440021931735` o `1556298582507183`) | Fase 1 | Pixel en modo `stub` |
| Cifras aprobadas: años, personas impactadas, empresarios (hoy no coinciden entre páginas) | Sección cifras | La sección no sale |
| Bio y fotos de Darren Supa, y si autoriza fotos con IA | Ponentes | Solo Kelin |
| Testimonios aprobados (texto o video de Vimeo) | Testimonios | La sección no sale |
| Links de los grupos de WhatsApp y el número de consultas | Fase 1 | Botón oculto |
| Texto de la política de privacidad (Ley 29733) | Fase 1 | Texto base marcado como borrador |
| A dónde se envían los registros (`PUBLIC_REGISTRO_URL`) | Usar las páginas de verdad | Modo demo |
| Clave de OpenAI | Fase 2 (diseño), fase 3 (cuestionario y fotos IA) | Sin diseño ni IA |

## Costos estimados

- GPT-6.1 Sol (2 USD por millón de tokens de entrada, 0,10 en caché, 10 de salida): la mitad que Opus 5.5,
  así que se espera entre 1 y 2,5 USD por evento (landing, cuestionario y gracias), según las vueltas. Es una
  estimación: se mide con `costo_usd` del informe desde el primero. Tope: `MAX_PASOS` (el presupuesto solo avisa).
- Fotos IA: unos 0,33 USD por tanda de 4.

## Fuera de alcance por ahora

- **Despliegue y hosting** (vistas previas en línea, publicar y despublicar).
- **El servidor de registros:** guardar en una base, la tabla de registros del panel y el
  CSV.
- **Conversions API de Meta.** Los `eventID` ya viajan en el envío, así que se podrá sumar sin
  cambiar las páginas.
- La página de entrada descargable (como `tuentradaalquimia`).
- `Purchase` desde Niubiz.
- Enviar los registros a Google Sheets o a un CRM.
- El MCP de 21st (en pausa), Higgsfield para video y varias marcas.
