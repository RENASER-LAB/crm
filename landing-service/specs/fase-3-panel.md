# Fase 3 — Panel (frontend)

**Objetivo:** un panel **sencillo**, para que cualquiera del equipo genere las páginas de un
evento sin terminal y sin conocimientos técnicos. Se usa también desde el celular.

## Principios

- **Solo el paso 1 es obligatorio** (los datos del evento). Todo lo demás trae valores por
  defecto y se puede saltar con "Siguiente".
- **Lenguaje simple.** Nada de "slug", "pixel_id" ni "JSON" en pantalla. Lo técnico va en
  "Opciones avanzadas", cerrado por defecto.
- **Una cosa por pantalla,** con botones grandes y la acción principal siempre a la vista.
- **No se pierde nada:** el borrador se guarda solo mientras se escribe (`localStorage`) y se
  retoma al volver.
- **Duplicar evento:** la forma más rápida de hacer uno nuevo. Copia todo menos las fechas.
- **Los errores se explican al lado del campo,** en una frase, sin ventanas emergentes.

## 1. Pantallas

### 1.1 Mis eventos (inicio)

```
┌──────────────────────────────┐
│ Renaser · Eventos        ⚙   │
│ [ + Nuevo evento ]           │
│                              │
│ ┌──────────────────────────┐ │
│ │ Alquimia para Crear Riqu.│ │
│ │ Sáb 14 nov · Arequipa    │ │
│ │ ● Listo                  │ │
│ │ [Ver] [Descargar] [⋯]    │ │
│ └──────────────────────────┘ │
│ ┌──────────────────────────┐ │
│ │ Alto Rendimiento · Cusco │ │
│ │ ◌ Diseñando… 60%         │ │
│ └──────────────────────────┘ │
└──────────────────────────────┘
```

- Una tarjeta por evento, la más reciente arriba.
- Estado en palabras: *Borrador*, *Diseñando…*, *Listo* o *Algo falló*.
- El menú `⋯` tiene: Pedir cambios, Duplicar, Editar preguntas y Borrar (con confirmación).
- `⚙` abre "Marca" (§1.4).
- Sin eventos: un mensaje de bienvenida y el botón "Crear mi primer evento".

### 1.2 Nuevo evento: asistente de 4 pasos

Barra de progreso arriba ("Paso 2 de 4") y botones **Atrás / Siguiente** fijos abajo. Al final,
un resumen y **"Crear páginas"**.

**Paso 1 · El evento** (obligatorio)
- Nombre del evento ("Alquimia para Crear Riqueza").
- Fecha, hora de inicio, hora de registro (opcional), ciudad, lugar y dirección.
- "+ Agregar otra fecha o ciudad", para eventos con varias sesiones.
- Acceso, como 2 tarjetas:
  - **Gratis:** no pagan entrada; en el paso 2 se elige si se registran directo o pasan un
    filtro.
  - **De pago:** compran su entrada con el link de Niubiz y se activa la sección de entradas.
- Cupos, opcional.
- Quién lo dirige: chips con los ponentes de la marca (Kelin preseleccionada).

**Paso 2 · Las páginas**

```
¿Cómo se registra la gente?
┌─────────────┐ ┌─────────────┐
│  📝         │ │  📋         │
│ Formulario  │ │ Cuestionario│
│ corto en la │ │ en página   │
│ landing     │ │ aparte      │
└─────────────┘ └─────────────┘
☐ Hacer también una versión corta de la landing
```

- **Formulario corto** viene elegido por defecto.
- Con **Cuestionario** aparece el interruptor **"Usarlo como filtro: ustedes eligen quién
  entra"**, encendido por defecto. Apagado, el cuestionario es solo para conocerlos y el
  editor desactiva "Descarta".
- Con **Cuestionario**, se elige el punto de partida:
  - *Como el de Alto Rendimiento*;
  - *Como el de Alquimia*;
  - *Que la IA lo arme*;
  - *Copiar el de otro evento*;
  - *Empezar de cero*: solo el paso "Tus datos" (nombre y WhatsApp), y el resto lo agrega la
    persona.
- Debajo se ve un **resumen de las preguntas** y el botón "Editar preguntas" (§1.5). No hace
  falta tocarlo.

**Paso 3 · Fotos y estilo**
- Tres zonas para arrastrar o tocar y elegir:
  - **Fotos de <ponente>**: las de la marca vienen ya puestas;
  - **Fotos del público / de eventos**;
  - **Videos**: archivo o link de Vimeo.
- **"✨ Crear más fotos con IA"** junto a las fotos del ponente (§3).
- "¿Alguna página que te guste?": pegar links, opcional. Cada link trae dos opciones:
  **"Solo inspiración"** (por defecto: se toma el estilo) o **"Que se parezca a esta"** (el
  molde: la página copia su forma con el contenido del evento). Solo uno puede ser el molde;
  elegir otro le pasa la marca. El resumen dice a cuál se parece. Nunca se copian textos ni
  imágenes de páginas ajenas.
- "¿Algo que quieras pedir?": texto libre, opcional, con chips de ejemplo que se agregan al
  tocarlos: *más sobrio*, *más energía*, *más premium*, *menos texto*, *colores claros*.

**Paso 4 · Secciones**
- Checklist con una línea que explica cada sección, **todas marcadas por defecto**:

| Sección | Línea que se muestra |
|---|---|
| Portada | Siempre va |
| El problema | El dolor que resuelve el evento |
| Para quién es | "Es para ti si… / No es para ti si…" |
| Qué vas a vivir | Los pasos o beneficios |
| Quién lo dirige | El ponente, con su foto |
| Galería | Fotos de eventos pasados |
| Video | El video principal |
| Cifras | "+12 años…", solo si están aprobadas |
| Testimonios | Solo si están aprobados |
| Entradas y precios | Abre el editor de planes |
| Ubicación | Con mapa |
| Preguntas frecuentes | |
| Botón de WhatsApp flotante | |
| Cuenta regresiva | |
| Registro | Siempre va |

- Las secciones que necesitan datos que no hay quedan grises, con el motivo: *"No hay
  testimonios aprobados. Agrégalos en Marca"*.
- **Entradas y precios:** filas simples con nombre, precio, qué incluye y link de pago de
  Niubiz. Botón "+ Otra entrada".
- **Después de registrarse:** el link del grupo de WhatsApp.
- **Opciones avanzadas** (cerradas): Pixel (viene el de la marca), prefijo de eventos (se
  sugiere solo) y la URL a la que se envían los registros.

**Resumen:** una tarjeta por paso con un "Cambiar" que lleva a ese paso. El botón grande
**"Crear páginas"** muestra el costo aproximado ("≈ 3 USD").

### 1.3 Creando y resultado

```
┌──────────────────────────────┐
│ Alquimia para Crear Riqueza  │
│ ✓ Revisando tus fotos        │
│ ✓ Mirando tus referencias    │
│ ◌ Diseñando la landing…      │
│ · Diseñando el cuestionario  │
│ · Revisando que todo funcione│
│ Puedes cerrar esta pantalla; │
│ te esperamos aquí.           │
└──────────────────────────────┘
```

Al terminar:
- **Pestañas por página** (Landing / Corta / Cuestionario / Gracias), cada una dentro de un
  **marco de celular** (iframe de 390 px) que se puede usar de verdad. Un interruptor cambia a
  la vista de escritorio.
- **Botones grandes:**
  - **Descargar HTML (.zip)**;
  - **Pedir cambios**: una caja de texto, chips para elegir a qué página aplica y "Enviar";
  - **Abrir en pantalla completa**.
- **Avisos de la revisión,** en palabras simples: *"Quitamos la sección Testimonios porque no
  había testimonios aprobados"*.
- **Versiones:** "Ver versión anterior", para comparar después de pedir cambios.
- **Si algo falla:** qué pasó en una frase y "Intentar de nuevo".

### 1.4 Marca (`⚙`)

Se configura una vez y se reutiliza en todos los eventos:
- **Ponentes:** nombre, cargo, bio, fotos y la casilla "Autoriza crear fotos suyas con IA".
- **Cifras y testimonios,** cada uno con su casilla "Aprobado".
- **Contacto:** WhatsApp de consultas, redes y Pixel por defecto.

### 1.5 Editar preguntas

- **Lista de pasos y, dentro, sus preguntas,** cada una en una tarjeta: el texto, el tipo y los
  botones subir, bajar, editar y borrar.
- **"+ Agregar pregunta",** con los tipos en palabras simples: *Nombre*, *Correo*, *WhatsApp*,
  *Texto corto*, *Texto largo*, *Elegir una*, *Elegir varias*, *Elegir fecha/sesión*, *Casilla de
  autorización* y *Palabra de confirmación*.
- **En cada opción,** el interruptor **"Esta respuesta descarta a la persona"**. Los puntos y el
  puntaje mínimo van en "Opciones avanzadas".
- La **palabra de confirmación** se puede editar (por defecto, "CONTESTARÉ").
- **Vista previa en vivo** al costado, o abajo en el celular, con el diseño del evento. Se
  actualiza mientras se escribe y se puede responder para probarla.
- **Reglas que el editor cuida solo:** el paso 1 siempre tiene nombre y WhatsApp, y la casilla de
  privacidad va en el último paso.
- **Guardar** vuelve a exportar el cuestionario sin rediseñar nada.

## 2. Diseño del panel

- **Prototipo de referencia:** `specs/prototipo/panel.html`, clicable y con datos de ejemplo.
  Fija el recorrido, los textos y el estilo. La implementación lo sigue, pero conectada al
  servidor real.
- HTML, CSS y JS **sin framework** (`panel/public/`), servido por el mismo servidor.
- **Antes de escribir código,** pasar por la skill de diseño (frontend-design o impeccable):
  tokens, tipografía y un detalle distintivo.
- **Base:** fondo oscuro con un acento, como la marca, pero sobrio. El panel es una herramienta;
  las protagonistas son las páginas.
- **Primero el celular.** Campos y botones de al menos 44 px de alto, y teclados adecuados
  (`type="tel"`, `type="date"`).
- **Accesible:** foco visible, etiquetas reales en cada campo y contraste AA.

## 3. Fotos con IA

En el paso 3, el botón **"✨ Crear más fotos con IA"** junto a las fotos de cada ponente.

- **Solo se activa** si el ponente tiene "Autoriza crear fotos suyas con IA" en Marca, hay al
  menos 2 fotos reales suyas y se marca la casilla "<nombre> aprobó estas fotos".
- **El pedido:** chips de qué cambiar (*ropa*, *pose*, *fondo*, *encuadre*) y un texto
  opcional. `POST /api/fotos-ia` llama a OpenAI `POST /v1/images/edits` con el modelo
  `gpt-image-2.5-sunburst`:
  - **Referencias:** hasta 4 fotos **reales**; nunca una foto hecha con IA.
  - **Cantidad:** 4 fotos por tanda, de a una.
  - **Prompt:** empieza por la guarda de identidad: misma persona, misma cara, facciones, piel,
    pelo, edad y cuerpo; sin embellecer, adelgazar ni rejuvenecer. Después va lo que cambia.
    Sola, sin texto ni logos.
  - **Encuadres:** de cintura o de rodillas para arriba; nunca cuerpo entero.
- Aparecen con **Usar / Descartar**. Solo las elegidas se suman a las fotos del ponente. Las
  descartadas se borran.
- **No se crean fotos de público, grupos ni eventos.** El panel no ofrece esa opción.
- El costo de cada tanda queda en `trabajo/<evento>/fotos-ia.json`.

## 4. Servidor (`panel/servidor.ts`)

- Node 22 con Fastify, en `http://localhost:8790`. Sirve el panel, la API y las páginas
  generadas en `/vista/<evento>/` (desde `salida/<evento>/`).
- **Solo local** en esta fase, sin login.
- Corre los trabajos de `generar` (fase 2) **de a uno**, en una cola en memoria. El estado se
  guarda en `trabajo/<evento>/estado.json`; si el servidor se reinicia, lo que estaba en curso
  queda `interrumpido` y la tarjeta ofrece "Intentar de nuevo".
- El panel arma el **nombre técnico del evento** (kebab-case, a partir del nombre y la fecha).
  La persona nunca lo escribe.

| Método y ruta | Qué hace |
|---|---|
| `GET /api/eventos` | Lista para "Mis eventos" |
| `POST /api/eventos` | Recibe el brief y el cuestionario (multipart con las fotos), valida con los esquemas de las fases 1 y 2 y encola. Devuelve `{ evento, trabajo_id }` |
| `GET /api/trabajos/:id` | Etapa (`validando`, `medios`, `referencias`, `disenando`, `revisando`, `exportando`, `listo`, `fallo`, `interrumpido`), el mensaje en palabras simples, capturas y avisos |
| `POST /api/eventos/:evento/cambios` | `{ texto, pagina? }` → encola "pedir cambios" |
| `POST /api/eventos/:evento/duplicar` | Copia el brief sin las fechas y devuelve el borrador |
| `PUT /api/eventos/:evento/cuestionario` | Guarda las preguntas y vuelve a exportar, sin el agente |
| `POST /api/cuestionarios/proponer` | "Que la IA lo arme": OpenAI Responses API, `gpt-6.1-sol` (`MODELO`) con esfuerzo `medium` (`ESFUERZO`) y salida estructurada (`text.format` `json_schema` estricto, con el esquema de la fase 1, validada con zod). Recibe el evento y las plantillas como ejemplo. El borrador siempre pasa por el editor. Nunca pregunta por salud, religión ni datos de pago |
| `POST /api/fotos-ia` | Ver §3 |
| `GET /api/eventos/:evento/descargar` | El `.zip` de `salida/<evento>/` |
| `DELETE /api/eventos/:evento` | Borra el evento y su salida |
| `GET/PUT /api/marca` | Lee y edita `marca.json` |

**Variables:** `OPENAI_API_KEY` (diseño, cuestionario y fotos), `MODELO`, `ESFUERZO`, `PRESUPUESTO_USD`, `MAX_PASOS`, `PUERTO` (8790).

## Criterios de aceptación

- [ ] Una persona que nunca vio el panel crea un evento completo desde el celular en menos de 5
      minutos, **llenando solo el paso 1** y tocando "Siguiente" en el resto.
- [ ] En ninguna pantalla aparecen términos técnicos fuera de "Opciones avanzadas".
- [ ] Cerrar el navegador a mitad del asistente y volver retoma el borrador.
- [ ] "Duplicar" crea un borrador con todo menos las fechas.
- [ ] El resultado se ve dentro del marco de celular y funciona: se puede llenar el
      cuestionario.
- [ ] "Descargar HTML" baja un `.zip` que, subido a cualquier hosting, funciona igual.
- [ ] Una sección sin datos aparece gris con su motivo, y no se puede marcar.
- [ ] El editor de preguntas no deja guardar un cuestionario inválido y explica por qué.
- [ ] "Que la IA lo arme" devuelve preguntas editables antes de usarlas.
- [ ] Sin la autorización del ponente, el botón de fotos IA no se activa; "Descartar" borra la
      foto.
- [ ] "Pedir cambios" genera una versión nueva, y se puede ver la anterior.
- [ ] El panel pasa axe-core sin errores serios y se usa con el teclado.
