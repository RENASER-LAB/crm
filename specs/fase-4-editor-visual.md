# Fase 4 · Editor visual

Después de generar, el equipo abre la página en el panel y la corrige a mano: hace clic en un texto y lo
reescribe, cambia tamaños, colores, encuadres y fotos, oculta o mueve secciones. Cada ajuste se hace por
separado para celular y escritorio. No gasta API: nada de esto pasa por el agente.

## 1. Qué se puede cambiar

| Elemento | Qué se cambia | Dónde se guarda |
|---|---|---|
| Textos de la página | Escribirlos sobre la página | Código del evento (`sitio/src/eventos/<id>/`) |
| Textos escritos directo en la plantilla | Además, negrita (Ctrl+B o botón **Negrita**) y saltos de línea (Shift+Enter) | Código del evento (`<strong>` y `<br />`) |
| Cualquier texto | Tamaño, peso, cursiva, interlineado, espaciado de letras, alineación, mayúsculas, color, ancho máximo | `ajustes.json` |
| Imágenes | Ancho, alto, encuadre (`object-position`), cubrir/contener, redondeo, opacidad | `ajustes.json` |
| Imágenes | Cambiar por otra foto del evento o de la marca, o por una que se sube | Código del evento (el `src` de `<Imagen>`) |
| Botones | Color de fondo y de texto, tamaño de letra, redondeo | `ajustes.json` |
| Secciones (`[data-seccion]`) | Fondo, espacio arriba y abajo, ocultar, subir o bajar | `ajustes.json` |
| Tema | Las variables de color de `:root` (`--rn-*` y las del evento) | `ajustes.json` → `tema` |
| Nombre del evento (`campana`) | Escribirlo sobre la página, con confirmación: cambia en todas las páginas, la pestaña, el SEO, el calendario y WhatsApp (la URL no) | `evento.json` (`campana` y, donde estaba, `seo`) y `trabajo/<id>/brief.json` |

**Bloqueado, con el motivo a la vista:**
- Fecha, hora, lugar, cupos y precios (`[data-kit-dato]`, `[data-kit="sesiones"]`, `[data-kit="plan"]`,
  `[data-kit="cuenta-regresiva"]`): salen de `evento.json`. El editor dice "Este dato sale del formulario
  del evento" y lleva al formulario.
- Cifras, testimonios y ponente (`[data-kit="cifras"|"testimonios"|"ponente"]`): salen de `marca.json`
  ("Se cambia en Marca").
- El texto del formulario de registro (`[data-kit="registro"]`): se cambia en el editor de preguntas.
  Tampoco se puede ocultar nada dentro del formulario.
- El pie (`[data-kit="pie"]`): ni texto ni ocultarlo. Sí colores.
- Textos que no están en el código del evento (vienen de datos o del kit): el guardado lo dice y no
  cambia nada.

Los colores, tamaños y encuadres sí se pueden ajustar en todo, salvo lo dicho del formulario y del pie.

## 2. Cómo se usa

1. En la ficha del evento, **Editar diseño** abre `#/editar/<evento>`.
2. Barra de arriba: Volver · página (Landing, Corta, Cuestionario, Gracias: las que existan) ·
   **Celular | Escritorio** · Deshacer · Rehacer · Historial · **Guardar**.
3. Al centro, la página en un iframe: 390 px de ancho en Celular y 1280 px en Escritorio (escalado para
   que entre). Pasar el mouse marca el elemento; un clic lo selecciona y no sigue el enlace; doble clic en
   un texto lo deja editable ahí mismo (Enter o clic afuera confirma, Esc cancela). Si el texto está
   escrito directo en la plantilla, se edita el elemento entero y acepta negrita (Ctrl+B o el botón
   **Negrita** del panel, que no le quita el foco) y saltos de línea (Shift+Enter); pegar pega solo texto.
   Si viene de una lista o de un dato, se escribe sin formato y el panel lo dice.
4. A la derecha, el panel del elemento: ruta de contenedores (para subir al padre), controles según el
   tipo (texto, imagen, botón, sección) y **Quitar ajustes**. Sin nada seleccionado: Tema y lista de
   Secciones (ocultar, subir, bajar).
5. Los cambios se ven en vivo. Los ajustes de tamaño y color valen para el dispositivo elegido; un
   interruptor "En los dos" los guarda para celular y escritorio a la vez.
6. **Guardar** aplica todo y vuelve a exportar (unos 20 s). Si un texto aparece varias veces en el
   evento, pregunta "Aparece N veces. ¿Cambiar en todas?". Si la compilación falla, se deshace solo y
   avisa.
7. **Historial**: cada guardado deja una copia ("Antes de la edición de las 15:32"). La primera es la
   versión del agente. Restaurar también vuelve a exportar.
8. **Ajustes sin aplicar**: al cargar cada página, el editor comprueba que el selector de cada ajuste
   guardado de esa página encuentre exactamente un elemento (y que su página exista). Los que no, salen
   en la barra ("2 ajustes ya no encuentran su elemento") y arriba del panel, con el motivo y botones
   **Quitar** y **Quitar todos**. Pasa cuando la página cambió después del ajuste, por ejemplo con un
   pedido de cambios a la IA.

## 3. Cómo funciona por dentro

### Sitio (`sitio/`)
- **Marcas de origen.** Un plugin de Vite (`sitio/plugins/anotar-fuente.mjs`) agrega a cada elemento
  HTML de los `.astro` de `src/eventos/<EVENTO>/` el atributo `data-rn-src="<ruta relativa a la carpeta
  del evento>:<línea>:<columna>"`. No toca componentes, `style`, `script`, `slot` ni `Fragment`.
- **Fotos.** `<Imagen>` del kit agrega `data-rn-medio="<src tal cual>"` al `<img>`.
- **Ajustes.** `Base.astro` lee `@evento/ajustes.json` si existe, lo valida con `Ajustes` de
  `@rn/contratos` (si no valida, el build se detiene con un mensaje en español) y pone
  `<style id="rn-ajustes">ajustesCss(ajustes, pagina)</style>` al final del `<head>`.
- **Salida limpia.** `exportar` quita `data-rn-src` y `data-rn-medio` de los HTML de `salida/<id>/` y
  del zip. `sitio/dist/<id>/` los conserva: de ahí lee el editor.

### Contrato (`contratos/src/ajustes.ts`)
`Ajustes = { version: 1, tema: { "--var": valor }, reglas: Ajuste[] }`,
`Ajuste = { id, pagina, dispositivo: todos|celular|escritorio, selector, etiqueta?, propiedades }`.
Solo las propiedades de `PROPIEDADES`; los valores no aceptan `url(`, `;`, llaves ni comentarios.
`ajustesCss()` arma el CSS: tema en `:root:root`, reglas con `!important`, celular hasta 899.98 px y
escritorio desde 900 px. `panel/public/js/ajustes-css.js` es la copia en JS para la vista en vivo; una
prueba compara las dos.

### Selectores
El editor genera el selector en el navegador: parte del ancestro más cercano con `data-seccion`,
`data-kit` o `id`, baja con etiqueta + clases propias (nunca `astro-*` ni `data-astro-cid-*`) y usa
`:nth-of-type()` solo si hace falta. Antes de guardarlo comprueba que en esa página encuentre
exactamente ese elemento. Los ajustes son por página; los textos y las fotos cambian en el código, así
que valen en todas las páginas que comparten la sección.

### Panel (`panel/`)
- `GET /api/eventos/:evento/editor` → `{ paginas: [{ id, nombre, ruta }], ajustes, medios: { evento: [nombres], marca: [rutas "marca/fotos/…"] }, ediciones: [{ id, en, etiqueta }], ocupado, formato: [pistas] }`.
  `formato` son los `data-rn-src` de los elementos que aceptan negrita y saltos de línea.
  Si falta `sitio/dist/<id>/`, exporta antes de responder.
- `GET /editor-vista/:evento/*` → los HTML de `sitio/dist/<id>/` (con marcas), sin el script del Pixel
  (`data-kit="seguimiento"`) para que el editor no mande eventos a Meta. Deja la cookie `rn_vista=<id>`
  para que los recursos `/_astro/…` salgan de la salida, como en `/vista/`.
- `GET /api/eventos/:evento/medios/:archivo` → miniatura de una foto del evento (para el selector).
- `POST /api/eventos/:evento/medios` (multipart, solo imágenes, máx. 25 MB) → la guarda en
  `src/eventos/<id>/medios/` con un nombre seguro y devuelve el nombre.
- `POST /api/eventos/:evento/editor/guardar` con
  `{ textos: [{ antes, despues, pista?, todas?, dato?, html? }], imagenes: [{ antes, despues, pista?, todas? }], ajustes }`
  (`html` necesita `pista`; ver "Negrita y saltos de línea"):
  1. 409 si el evento tiene un trabajo en curso.
  2. Calcula todos los cambios en memoria. Si alguno falla, responde 422 con un error por cambio y no
     escribe nada. Si un texto o una foto aparece más de una vez y no viene `todas`, responde 409 con
     `{ ambiguos: [{ indice, tipo, ocurrencias }] }`.
  3. Copia el código del evento (sin `medios/` ni `fuentes/`) en `trabajo/<id>/ediciones/<n>/`.
  4. Escribe los archivos, `ajustes.json` y vuelve a exportar (con la URL de registros del panel y Pixel
     real, como la cola). Si la exportación falla, restaura la copia, vuelve a exportar y responde 422
     con el motivo.
- `POST /api/eventos/:evento/editor/restaurar` `{ edicion }`: guarda una copia de lo actual, restaura y
  exporta.

### Cambiar un texto en el código
Se busca `antes` en los archivos de texto de la carpeta del evento, salvo `evento.json`, `ajustes.json`,
`registro/`, `medios/` y `fuentes/`. La búsqueda ignora diferencias de espacios y de entidades
(`&amp;`, `&nbsp;`, `\'`). Con una sola ocurrencia se cambia esa. Con varias:
- si `pista` (el `data-rn-src` del elemento) apunta a un archivo del evento que la tiene una sola vez,
  se cambia esa;
- si no, hace falta `todas: true`.

Sin ninguna, si el texto es el nombre del evento o un pedazo de palabras completas que aparece una
sola vez ("reino" en "Crea tu reino"), responde 409 con `datos: [{ indice, campo: "campana", antes, despues }]`.
Con `dato: "campana"` en ese cambio, se escribe en `evento.json` y en el brief. Cada copia guarda el
nombre y el SEO de ese momento, y restaurar los devuelve. Si no es el nombre: 422 "Este texto no está en
el código del evento: sale de los datos o del kit".

El texto nuevo se escapa según dónde cae:
- en el HTML de la plantilla, `{ } < >` como entidades;
- dentro de un string de JS (frontmatter o expresión), la comilla que lo encierra y `\`;
- en un atributo, `"` como `&quot;`.

No se aceptan saltos de línea ni textos vacíos (máx. 2000 caracteres).

### Negrita y saltos de línea
Solo en elementos HTML cuyo contenido está escrito directo en la plantilla `.astro`: texto y `<strong>`,
`<b>`, `<em>`, `<i>` o `<br>` sin atributos, sin expresiones `{…}` ni componentes. El servidor los
encuentra con el parser y da sus pistas en `formato`. El editor los edita enteros y manda
`{ antes, despues, pista, html }`:
- `antes` y `despues` son el texto sin formato (un salto cuenta como espacio);
- `html` es el contenido nuevo: texto con `&amp;`, `&lt;`, `&gt;`, más `<strong>`, `<em>` y `<br>`.

El servidor:
1. ubica el elemento por la pista (línea:columna);
2. comprueba que su texto en el código siga siendo `antes`;
3. sanea `html`: `<b>` pasa a `<strong>`, `<i>` a `<em>`; cualquier otra etiqueta, atributo o etiqueta
   mal cerrada es un error;
4. reemplaza todo el contenido del elemento: el texto escapado como plantilla y `<br />`.

Errores (422):
- el elemento no acepta formato (viene de una lista o de un dato): "La negrita y los saltos de línea solo
  se pueden usar en textos escritos directo en la página…";
- formato no permitido;
- el código cambió desde que se abrió el editor;
- texto vacío.

### Cambiar una foto
`antes` es el `data-rn-medio` del `<img>`. Se buscan los strings literales iguales a `antes` en el
código del evento, con la misma regla de ocurrencias. `despues` tiene que existir en `medios/` del evento
o en `marca/fotos/`.

## 4. El agente y los ajustes
- El agente nunca escribe `ajustes.json` (`permisos.ts` lo niega).
- El prompt le dice que, si existe, son correcciones a mano del equipo que se aplican encima: en un
  pedido de cambios no las deshace ni las contradice.
- La revisión automática (`agente/src/revisar/`) tiene el control no bloqueante **Ajustes manuales**
  (solo si hay `ajustes.json` con reglas). Abre cada página y cuenta los ajustes cuyo selector no
  encuentra exactamente un elemento, o cuya página ya no existe. Si hay alguno, va al informe y a
  `informe.avisos` ("Ajustes manuales: 2 de 5 ajustes manuales ya no encuentran su elemento: landing:
  Foto de la portada…"), así el panel lo muestra después de un pedido de cambios.

## 5. Pruebas
- **Contratos:** validación y `ajustesCss` (hechas).
- **Sitio:** el plugin marca los elementos con línea y columna correctas, también con tildes. Un evento
  con `ajustes.json` pinta el `<style id="rn-ajustes">`. `exportar` deja la salida sin marcas.
- **Panel:**
  - cambio de texto en plantilla, en un string del frontmatter y en un atributo;
  - ambigüedad (409) y `todas`;
  - texto que no existe (422);
  - foto;
  - copia y restauración, incluida la restauración automática cuando falla la exportación (simulada);
  - vista sin Pixel;
  - la copia JS de `ajustesCss` coincide con la de contratos;
  - negrita y saltos de línea: pistas con formato, saneado, reemplazo con tildes y entidades, rechazos
    (lista, expresión, etiqueta no permitida, código cambiado, vacío), el texto plano sigue igual y la
    ruta exige la pista.
- **Agente:** `ajustesSinAplicar` contra el sitio de prueba (0, varios, selector roto, página borrada) y
  el control en la revisión completa.
- **E2E (Playwright):** abrir el editor del evento de ejemplo, cambiar un título y su tamaño en celular,
  guardar y ver el cambio en `salida/`.
