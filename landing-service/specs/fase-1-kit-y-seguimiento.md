# Fase 1 — Sitio, kit, cuestionarios y Pixel

**Objetivo:** un proyecto Astro que convierte cada evento de `sitio/src/eventos/<evento>/` en una
carpeta de **HTML estático** lista para subir a cualquier hosting. Un kit fijo trae el Pixel, el
motor de cuestionarios y los datos del evento. Se valida con un evento de ejemplo hecho a mano
(landing, cuestionario y gracias) antes de meter IA.

## 1. Proyecto

- `sitio/`: Astro con salida estática, Tailwind 4 (`@tailwindcss/vite`), TypeScript, Node 22.
- Scripts de `package.json`:
  - `dev`;
  - `exportar -- <evento> [--base /ruta]`: deja `salida/<evento>/` (§7);
  - `ver -- <evento>`: sirve esa carpeta en local para revisarla.
- `.env.example` con las variables de §8.

## 2. Marca (`marca/marca.json`)

Datos aprobados que se reutilizan en todos los eventos. Se validan con zod.

```json
{
  "ponentes": [
    { "id": "kelin", "nombre": "Kelin Merma",
      "cargo": "Consultora empresarial · Arquitecta de empresarios y creadores",
      "bio": "Cofundadora de RENASER…", "fotos": ["marca/fotos/kelin/…"], "ia_autorizada": true }
  ],
  "cifras": [ { "valor": "+12", "etiqueta": "años de experiencia", "aprobada": true } ],
  "testimonios": [ { "nombre": "…", "texto": "…", "video_vimeo": null, "aprobado": true } ],
  "pixels": [ { "id": "1556298582507183", "nombre": "…", "por_defecto": true } ],
  "whatsapp": { "consultas": "51XXXXXXXXX", "mensaje": "Hola, quiero información de …" },
  "redes": { "instagram": "…", "tiktok": "…", "youtube": "…" },
  "dominios_propios": ["escuelarenaser.com"]
}
```

Solo se usan las cifras y los testimonios con `aprobada`/`aprobado: true`.

## 3. Un evento = una carpeta

```
src/eventos/<evento>/
  evento.json             datos (abajo); lo escribe el panel o el brief, nunca la IA
  tema.css                tokens de diseño del evento: colores, tipografías, radios, sombras, botones
  medios/                 fotos y videos optimizados
  landing/Landing.astro   la landing principal                    → /
  <variante>/Landing.astro  otras versiones, p. ej. "corta"       → /<variante>/
  registro/               cuestionario.json + Cabecera.astro      → /registro/
  gracias/Gracias.astro   opcional; si falta, usa la del kit      → /gracias/
```

Las rutas son relativas a la carpeta de salida del evento (§7).

`evento.json` (se valida con zod; si no valida, falla la exportación):

```json
{
  "evento": "alquimia-aqp-nov-2026",
  "campana": "Alquimia para Crear Riqueza",
  "seo": { "titulo": "…", "descripcion": "…", "imagen": "medios/og.jpg" },
  "sesiones": [
    { "id": "aqp", "ciudad": "Arequipa", "lugar": "Teatro Fénix", "direccion": "…",
      "fecha": "2026-11-14", "hora_registro": "17:30", "hora_inicio": "18:00", "hora_fin": "21:00",
      "mapa_url": null }
  ],
  "acceso": { "tipo": "gratuito", "cupos": 30 },
  "ponentes": ["kelin"],
  "planes": [
    { "id": "vip", "nombre": "Entrada VIP", "precio": 150, "moneda": "PEN", "incluye": ["…"],
      "link_pago": "https://pagolink.niubiz.com.pe/…", "destacado": true }
  ],
  "registro": { "modo": "cuestionario", "filtro": true },
  "gracias": { "titulo": null, "grupo_whatsapp": "https://chat.whatsapp.com/…",
               "video_vimeo": null, "redes": true },
  "seguimiento": { "pixel_id": "1556298582507183", "prefijo_eventos": "Alquimia_Larga" },
  "variantes": ["landing", "corta"]
}
```

| Campo | Valores |
|---|---|
| `acceso.tipo` | `gratuito` o `pagado` |
| `registro.modo` | `corto` (formulario de un paso dentro de la landing) o `cuestionario` (por pasos, en `/registro/`) |
| `registro.filtro` | solo con cuestionario. `true`: las respuestas con `descalifica` dejan fuera a la persona, y la portada dice "Libre acceso por postulación". `false`: es solo para conocerlos, entra todo el que lo llene y se ignora `descalifica` |
| `prefijo_eventos` | opcional; nombra los eventos personalizados del Pixel |

**Estado del evento:** se calcula en el navegador, en `America/Lima`, a partir de la última
sesión. Pasada su `hora_fin`, los botones de registro y el cuestionario se reemplazan por "Este
encuentro ya se realizó" y el botón **"Avísame de la próxima fecha"** (WhatsApp).

## 4. El kit (`src/kit/`)

Todos los componentes aceptan `class` y leen las variables de `tema.css`, para que el diseño
los vista sin tocar su lógica. Cada uno deja un atributo `data-kit` que la revisión comprueba.

| Componente | Qué hace |
|---|---|
| `Base.astro` | Layout de toda página: `lang="es"`, viewport, SEO/OG, carga `tema.css` e incluye `Seguimiento` y `Pie`. |
| `Pie.astro` | Pie de página **obligatorio** en todas las páginas: link a la política de privacidad (Ley 29733), WhatsApp de consultas, redes y "© Renaser". La IA lo puede vestir, pero no quitar. `data-kit="pie"`. |
| `Seguimiento.astro` | Pixel del evento (§5). Guarda `utm_*` y `fbclid`. Expone `window.rn.evento(...)`. |
| `Dato.astro` | Pinta los datos de una sesión: `fecha` en formato `largo` ("sábado 14 de noviembre") o `corto`, `hora_inicio`, `hora_registro`, `ciudad`, `lugar`, `direccion`, `cupos`. Con varias sesiones, `sesion="aqp"` o la lista completa. **Es la única forma de mostrar estos datos.** |
| `Cifras.astro`, `Testimonios.astro`, `Ponente.astro` | Pintan los datos aprobados de `marca.json`; el diseño se pasa por slots y clases. |
| `Precio.astro`, `BotonPlan.astro` | Precio del plan. El botón va a `link_pago` (Niubiz) o a WhatsApp, y manda `InitiateCheckout` con `value` y `currency`. |
| `Registro.astro` | Monta el motor del cuestionario (§6): en línea si el modo es `corto`, o como página en `/registro/`. `data-kit="registro"`. |
| `BotonRegistro.astro` | Lleva a `#registro` o a `registro/` según el modo. Cambia solo después del evento. `data-kit="cta"`. |
| `BotonWhatsApp.astro` | Número (`wa.me`) o grupo (`chat.whatsapp.com`). Manda `Contact`. Tiene variante flotante. |
| `VideoExterno.astro` | Vimeo/YouTube como fachada: póster y botón; el iframe se carga recién al tocar. |
| `VideoLigero.astro` | Video propio con `preload="none"` y póster; se carga solo al entrar en pantalla. |
| `CuentaRegresiva.astro` | Hasta la próxima sesión; se oculta al pasar. |
| `AgregarCalendario.astro` | Descarga un `.ics` de la sesión elegida (para la página de gracias). |
| `GraciasBase.astro` | La página de gracias por defecto: título, el siguiente paso (grupo de WhatsApp), un video opcional, `AgregarCalendario` y redes. La IA puede hacer una propia con los mismos componentes. |
| `marca.css` | Tokens por defecto. `tema.css` los redefine por evento. |

## 5. Pixel en el navegador

- Un Pixel por evento: `seguimiento.pixel_id`, o el `por_defecto` de `marca.json`.
- `PUBLIC_PIXEL_MODO` tiene dos valores:
  - `real`: código base de Meta.
  - `stub`: un `fbq` falso que guarda las llamadas en `window.__eventosPixel` y no sale a
    internet. Se usa en local y en la revisión.
- Si no hay cookie `_fbc` pero llegó un `fbclid`, se crea con el formato `fb.1.<ms>.<fbclid>`.

| Momento | Evento estándar | Personalizado (si hay prefijo) |
|---|---|---|
| Carga una landing | `PageView`, `ViewContent` | `<prefijo>_Info_View` |
| Carga el cuestionario | `PageView` | `<prefijo>_Formulario_Iniciado` |
| Completa el registro **calificado** | `Lead` y `CompleteRegistration`, cada uno con su `eventID` | `<prefijo>_Lead` |
| Completa el registro **no calificado** | — | `<prefijo>_No_Calificado` |
| Toca WhatsApp | `Contact` | — |
| Elige un plan | `InitiateCheckout` | — |

La página de gracias solo manda `PageView`, así no se duplica el `Lead`.

Los `eventID` se generan con `crypto.randomUUID()` y viajan en el envío (§6). Así, cuando exista
un servidor, la Conversions API podrá mandar los mismos eventos deduplicados.

## 6. Motor de cuestionarios

**`cuestionario.json`** (validado con zod; plantillas en `marca/cuestionarios/`):

```json
{
  "version": 1,
  "titulo": "Solicita tu acceso",
  "intro": { "etiqueta": "Registro oficial · Arequipa",
             "texto": "Este formulario no es solo un registro, es un filtro…" },
  "pasos": [
    { "titulo": "Tus datos", "preguntas": [
      { "id": "nombre", "tipo": "nombre", "etiqueta": "Nombre completo", "requerida": true },
      { "id": "email", "tipo": "email", "etiqueta": "Correo", "requerida": false },
      { "id": "telefono", "tipo": "whatsapp", "etiqueta": "Tu número de WhatsApp", "requerida": true },
      { "id": "sesion", "tipo": "sesion", "etiqueta": "Sesión" },
      { "id": "fuente", "tipo": "opcion_unica", "etiqueta": "¿Cómo te enteraste del evento?",
        "opciones": [ { "texto": "Por un anuncio" }, { "texto": "Me lo recomendó alguien" } ] }
    ]},
    { "titulo": "Compromiso", "preguntas": [
      { "id": "imagen", "tipo": "opcion_unica", "etiqueta": "¿Autorizas el uso de tu imagen?",
        "opciones": [ { "texto": "Sí, autorizo…" },
                      { "texto": "No autorizo, por lo tanto no asistiré.", "descalifica": true } ] },
      { "id": "inversion", "tipo": "opcion_unica", "etiqueta": "…",
        "opciones": [ { "texto": "Sí, quiero estar al 1000%…", "puntos": 3 },
                      { "texto": "Sí, pero depende…", "puntos": 1 } ] },
      { "id": "confirmacion", "tipo": "palabra_clave", "etiqueta": "Escribe CONTESTARÉ",
        "palabra": "CONTESTARÉ" }
    ]}
  ],
  "puntaje_minimo": null,
  "consentimiento_datos": true
}
```

**Tipos de pregunta:** `nombre`, `email`, `whatsapp` (+51 por defecto), `texto_corto`,
`texto_largo`, `opcion_unica`, `opcion_multiple`, `sesion` (sale solo si hay más de una),
`consentimiento` y `palabra_clave` (la palabra exacta, sin distinguir mayúsculas ni tildes).

**Reglas:**
- El paso 1 debe tener `nombre` y `whatsapp`.
- **Calificado** = ninguna respuesta con `descalifica` y puntaje ≥ `puntaje_minimo` (si hay). Se
  calcula en el navegador. Con `filtro: false` (y en el modo `corto`) todo registro completo
  califica.
- Barra "Paso N de M". Se puede volver atrás sin perder lo escrito. Validación por paso, con
  mensajes claros.
- El estado del cuestionario se guarda en `sessionStorage`: recargar no borra nada.
- El modo `corto` es un cuestionario de un paso: nombre, WhatsApp, sesión (si hay varias) y
  consentimiento.
- La casilla de política de privacidad (Ley 29733) es obligatoria y va en el último paso.
- Al terminar va a `gracias/`. Si no calificó, la página muestra un mensaje amable y no el grupo
  (`?r=nc`).
- Lleva un campo trampa (honeypot) oculto.

**Envío:** si `PUBLIC_REGISTRO_URL` está definida, el motor hace `POST` con JSON a esa URL:
- al terminar el paso 1 (`completo: false`), para poder escribirle a quien abandona;
- al terminar todo el cuestionario (`completo: true`).

El cuerpo es `{ registro_id, evento, pagina, version_cuestionario, paso, completo, calificado,
puntaje, respuestas, utm_*, fbclid, fbp, fbc, event_ids }`. Ese contrato queda documentado en
`sitio/src/kit/CONTRATO-REGISTRO.md` para el servidor que se haga después.
- Si la URL no responde, el motor reintenta una vez y deja seguir igual, con el registro
  guardado en `localStorage` como pendiente.
- **Sin `PUBLIC_REGISTRO_URL`** es el modo demo: no envía nada, avisa en la consola y va a la
  página de gracias.

**Plantillas iniciales:** a partir de los formularios actuales, con todas sus preguntas
(Playwright paso por paso):
- `marca/cuestionarios/alto-rendimiento.json`, de `confirmacioncusco` (8 pasos);
- `marca/cuestionarios/alquimia-filtro.json`, de `alquimiaforms`.

## 7. Salida

`npm run exportar -- <evento>` compila solo ese evento y deja una carpeta autocontenida:

```
salida/<evento>/
  index.html            landing principal
  corta/index.html      variantes
  registro/index.html   cuestionario (si el modo es cuestionario)
  gracias/index.html
  _astro/               CSS y JS compilados
  medios/               imágenes optimizadas (WebP, varios tamaños) y videos
salida/<evento>.zip     la misma carpeta comprimida
```

- Por defecto funciona servida desde la raíz de un dominio o subdominio. Con `--base /ruta`
  funciona bajo una ruta (p. ej. `escuelarenaser.com/alquimia/`).
- Para mirarla en local se usa `npm run ver -- <evento>`, no el doble clic: las rutas no
  funcionan con `file://`.

## 8. Variables

| Variable | Nota |
|---|---|
| `PUBLIC_PIXEL_MODO` | `stub` por defecto; `real` para el HTML que se va a subir |
| `PUBLIC_REGISTRO_URL` | opcional; sin ella, el formulario funciona en modo demo |

## 9. Evento de ejemplo

`src/eventos/ejemplo/`, hecho a mano, con el tema "azul eléctrico" de Alquimia como punto de
partida:
- landing larga: portada, problema, para quién es, método, ponente, galería, video, cifras,
  planes, ubicación y registro;
- variante `corta` con registro en modo `corto`;
- cuestionario `alquimia-filtro`;
- gracias con el grupo de WhatsApp.

Es la prueba de la fase y el ejemplo del uso del kit para el agente.

## Criterios de aceptación

- [ ] `npm run exportar` falla si un `evento.json`, un `cuestionario.json` o `marca.json` no
      valida.
- [ ] `npm run exportar -- ejemplo` deja `salida/ejemplo/` y el `.zip`. Servida con
      `npm run ver` (y con `--base /ejemplo/` desde una subruta), todas las páginas abren y no
      hay recursos rotos.
- [ ] En 390 px ninguna página tiene scroll horizontal y el botón de registro se ve en la
      primera pantalla.
- [ ] El cuestionario de ejemplo:
  - [ ] avanza y retrocede sin perder lo escrito;
  - [ ] valida cada paso;
  - [ ] envía el paso 1 y el final a `PUBLIC_REGISTRO_URL` con el contrato documentado;
  - [ ] al terminar, va a gracias.
- [ ] Una respuesta que descalifica no manda `Lead` y la página de gracias muestra el mensaje
      amable.
- [ ] Sin `PUBLIC_REGISTRO_URL` el formulario funciona en modo demo.
- [ ] Con `PUBLIC_PIXEL_MODO=real`, Meta Pixel Helper muestra `PageView`, `ViewContent`, los
      personalizados y, al completar, `Lead` y `CompleteRegistration` sin errores.
- [ ] Con la fecha simulada después del evento, la landing muestra "Avísame de la próxima
      fecha".
- [ ] Las dos plantillas de cuestionario tienen todas las preguntas de los formularios
      actuales.
