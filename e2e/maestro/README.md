# e2e de la consola con Maestro (web, beta)

Requisitos: `ng serve` en http://localhost:4300 (proxy `/api` → Spring con perfil `dev` en :8095,
WhatsApp y plantillas de Meta *fake*) y Maestro ≥ 2.11 (`~/.maestro/bin/maestro`).

```bash
cd e2e/maestro
~/.maestro/bin/maestro test --headless --test-output-dir capturas \
  --format junit --output reporte.xml .
```

Un solo flujo: `~/.maestro/bin/maestro test --headless --test-output-dir capturas 02-campana-con-fechas-y-sede.yaml`.
Las capturas (las de `takeScreenshot` y las de cada fallo) quedan en `capturas/<fecha>/<flujo>/`.

| Flujo | Qué prueba |
|---|---|
| 00-humo | entra con la clave y ve /eventos |
| 01-crear-evento-solo-nombre | alta en una pantalla (specs/011): evento con su primera campaña y su «Landing 1» en un paso; la ficha del evento sin «Opciones avanzadas», con «Lo de siempre» en llano |
| 02-campana-con-fechas-y-sede | «+ Nueva campaña» abre el alta con el evento elegido (sin pedir su nombre); «falta la fecha» y «fin antes del inicio» junto al campo; lugar, dirección y Maps; editar la hora |
| 03-flujo-de-mensajes | «Mensajes automáticos: los de siempre · Cambiar» abre el flujo: tres fases, «El evento» = «Fecha y hora de cada campaña» (sin «a las»), vista previa del recordatorio, «+ Recordatorio» y guardar |
| 04-plantillas | preset Recordatorio → «Enviada a Meta…» → Aprobada; con RECHAZAR → Rechazada con motivo; `{{1}}` al inicio → error del cliente |
| 05-plantilla-en-paso | elegir una plantilla aprobada en el paso Recordatorio, guardar y verla elegida al volver |
| 07-flyer | campaña con fecha y sede → flyer en la pantalla tipo Canva, apilada a 1024 × 625: sin versiones, «Escribir a mano» en la pestaña Texto; «Generar 4 nuevas con IA» avisa de las cuatro llamadas y «Generar las cuatro» las crea con el redactor falso (las cuatro en la tira, cada una con su diseño, y la v1 en uso); el desplegable «Formato» está arriba (no se cambia: Maestro web no elige opciones de un `<select>`); «Descargar» el vertical de la editorial, la dorada y la del retrato, abiertas desde la tira (con sus flechas, porque la v2 no cabe entera), sin aviso de error ni de tipografía; la v4 dice «No está en uso» con «Poner en uso»; la pestaña Foto con la zona de subida y el fondo con IA apagado (specs/003, T046 y T062; specs/005, T011) |
| 08-flyer-chat | campaña con fecha y sede → flyer: «Generar 4 nuevas con IA», y en la pestaña Chat («¿Qué quieres cambiar de la v1?») pedir un cambio con el corrector falso (nace la v5, el lienzo la abre y reemplaza a la v1 en uso), pedir una fecha y ver el «no se puede» sin versión nueva, y volver a entrar con «‹», abrir otra vez la pestaña Chat y ver la conversación guardada con «Abrir v5» (specs/003, T067; pestaña Chat de specs/005, T011) |
| 09-flyer-editor | campaña con fecha y sede → flyer: «Generar 4 nuevas con IA», elegir el titular tocando el flyer en un punto (la capa de edición es un `<svg>`), escribir «Desde la izquierda (px)» fuera del lienzo en la barra del bloque y ver el aviso, «Guardado» sin versión nueva, volver a entrar y ver el titular en su sitio con su aviso, y «Descargar» con el recordatorio «Sale tal como se ve» (specs/005, T030; en vertical, porque Maestro web no elige opciones de un `<select>`) |
| 10-redes-ficha | Redes sociales con los lectores falsos: en Contenido, «Más alcance» y «Más recientes» cambian el orden (y «Más espectadores» en la página), la fila de un reel abre su ficha, otra fila la cambia y «Cerrar» la quita; el selector pasa a «Página de prueba uno», la fila de su video abre la ficha de Facebook y la pestaña Resumen enseña las tarjetas y las gráficas de la página (specs/008, T049) |

`10-redes-ficha` (el número se le puso al fusionar la 008 con `main`, el 13/10) necesita el Spring con los lectores de Redes sociales
falsos: el perfil `dev` ya los fija (`renaser.redes.modo: fake`, como `RENASER_REDES_MODO=fake`).
Un solo flujo: `~/.maestro/bin/maestro test --headless --test-output-dir capturas 10-redes-ficha.yaml`.

## Datos

Cada corrida usa un sufijo de `Date.now()` (`comun/datos.js`): eventos «E2E … <sufijo>» (cada uno nace con su
primera campaña en el alta, `comun/crear-evento.yaml`, sin «Preparar con IA») y plantillas
`recordatorio_del_evento_{e2e,rechazo,paso}_<sufijo>`. No se borra nada. Las fechas de campaña son a
+60/+61 días. Maestro no comparte variables entre flujos: 02, 03 y 05 crean su propio evento y 05 su
propia plantilla.

## Sesión

Todas las rutas piden la clave (`/login`). En el perfil dev el Spring no comprueba el basic_auth
(lo hace Caddy en prod), así que vale cualquier clave: `comun/entrar.yaml` escribe `dev` (o `-e CLAVE=…`).

## Limitaciones de Maestro web encontradas (2.11)

- **inputText** escribe en el elemento que localiza con un XPath hecho desde el foco
  (`createXPathFromElement` en maestro-web.js). Ese XPath usa solo `@class` de cada antepasado, sin
  posición: dos filas `<li class="fecha">` o dos `<label class="campo hora">` comparten XPath y el
  texto cae siempre en el primero. Por eso 02 escribe la fecha 2 cuando su fila es la única con la
  clase `con-error`, y prueba «fin antes del inicio» cambiando «Empieza» (no «Termina»).
  Los «Ejemplos» del editor de plantillas tienen el mismo problema: se usan los del preset.
- `<input type="date">`: se teclea **mmddaaaa** aunque Chrome lo pinte dd/mm/aaaa.
- Solo ve lo que está dentro del viewport: hace falta `scrollUntilVisible` (con `centerElement`
  para que la barra fija no tape el elemento al tocarlo).
- Abre la ventana a **1024 × 625**. El flyer (07, 08 y 09) se ve ahí apilado (specs/005 FR-101, por
  debajo de 1280 × 640): barra, flyer, columna de la versión (`t-version`), tira y herramientas, de
  arriba abajo. Cada paso se desplaza hacia arriba o hacia abajo hasta lo que toca. `scrollUntilVisible`
  y `swipe` solo desplazan la página, no un contenedor: la tira de versiones se mueve con sus flechas
  («Ver las versiones de la derecha» / «… de la izquierda»).
- No lee nada dentro de un `<svg>` (`maestro-web.js` salta `svg`, `g` y `path`, y `css:` solo
  encuentra lo que está en ese árbol): los bloques de la capa de edición del flyer no se tocan por su
  nombre. El 09 toca el flyer (`id: "Flyer: .*"`, el `aria-label` del lienzo) con `point` relativo
  al elemento.
- El texto de un `<textarea>` o `<input>` vacío es su `placeholder`; su id, el `name` si no tiene
  `id` ni `aria-label` (el campo del chat es `id: "mensaje"`).
- El texto de un nodo es su texto propio, con espacios: `"Al registrarse "`, `" Guardar "`. Las
  aserciones usan regex con `\\s*`.
- `inputText` escribe donde cayó el clic y `eraseText` solo borra hacia atrás; `pressKey` web solo
  admite Enter y Backspace. Para reemplazar un valor se toca el rótulo (cursor al final) y se borra.
- No puede elegir ficheros: la subida del HTML de la landing no se prueba, solo que el campo existe.
  Tampoco la foto del flyer (07): se comprueba la zona de subida. Por lo mismo, «El flyer usa:»
  (foto subida o imagen con IA, specs/005 T043) no tiene flujo: lo cubren `imagen-flyer.spec.ts`,
  `FotoFlyerIT` y `FondoFlyerIT`.
- No elige opciones de un `<select>` nativo: el formato del flyer (07 y 09) se queda en vertical, y
  el cambio de formato lo prueban los specs de Vitest.
- La ventana es de 1024 × 625: por debajo de 1366 px la ficha de Redes sociales va fija a la derecha,
  y `scrollUntilVisible` solo desplaza la página, no un panel con su propio desplazamiento. De la
  ficha solo se comprueba la cabecera.
- No lee dentro de un `<svg>` (`maestro-web.js` lo descarta): de las gráficas se comprueban los títulos.
- Las `<option>` dentro de un `<optgroup>` no se pueden tocar: `maestro-web.js` solo las enseña si su
  padre tiene el foco, y su padre es el `<optgroup>`, no el `<select>`. En el selector agrupado de Redes
  sociales `10-redes-ficha` toca el `<select>`, escribe el nombre de la opción (la búsqueda por teclado
  del navegador) y pulsa Enter. Comprobado el 13/10: funciona.
- Escape no se puede pulsar: los paneles que se cierran con Escape se cierran con su botón.
- 06-navegacion-movil no se escribió: `maestro test --screen-size` existe pero no se llegó a probar (el backend se paró antes).
