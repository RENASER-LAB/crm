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
| 01-crear-evento-solo-nombre | evento con solo nombre; «Lo esencial» explica que fechas/sede van en cada campaña, sin campos de día ni sede |
| 02-campana-con-fechas-y-sede | campaña con 2 fechas, horario, sede, dirección y Maps; campo «Landing (HTML)» visible; error «fin antes del inicio»; editar la hora |
| 03-flujo-de-mensajes | tres fases, «El evento» = «Fecha y hora de cada campaña» (sin «a las»), vista previa del recordatorio, «+ Recordatorio» y guardar |
| 04-plantillas | preset Recordatorio → «Enviada a Meta…» → Aprobada; con RECHAZAR → Rechazada con motivo; `{{1}}` al inicio → error del cliente |
| 05-plantilla-en-paso | elegir una plantilla aprobada en el paso Recordatorio, guardar y verla elegida al volver |
| 07-flyer | campaña con fecha y sede → flyer: generar las cuatro versiones con el redactor falso (sus miniaturas con el diseño de cada una, y la v1 en uso), cambiar de formato, descargar el PNG de la editorial, la dorada y la del retrato sin aviso de error, el historial, la zona de la foto y el fondo apagado (specs/003, T046 y T062) |
| 08-flyer-chat | campaña con fecha y sede → flyer: generar, pedir un cambio por chat con el corrector falso (nace la v5, se abre y reemplaza a la v1 en uso), pedir una fecha y ver el «no se puede» sin versión nueva, y volver a entrar y ver la conversación guardada con «Abrir v5» (specs/003, T067) |
| redes-ficha | Redes sociales con los lectores falsos: en Contenido, «Más alcance» y «Más recientes» cambian el orden (y «Más espectadores» en la página), la fila de un reel abre su ficha, otra fila la cambia y «Cerrar» la quita; el selector pasa a «Página de prueba uno», la fila de su video abre la ficha de Facebook y la pestaña Resumen enseña las tarjetas y las gráficas de la página (specs/008, T049) |

`redes-ficha` no lleva número todavía: se le pone al fusionar la 008 con `main` (el siguiente libre
entonces) y se cambia aquí y en `config.yaml`. Necesita el Spring con los lectores de Redes sociales
falsos: el perfil `dev` ya los fija (`renaser.redes.modo: fake`, como `RENASER_REDES_MODO=fake`).
Un solo flujo: `~/.maestro/bin/maestro test --headless --test-output-dir capturas redes-ficha.yaml`.

## Datos

Cada corrida usa un sufijo de `Date.now()` (`comun/datos.js`): eventos «E2E … <sufijo>» y plantillas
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
- El texto de un nodo es su texto propio, con espacios: `"Al registrarse "`, `" Guardar "`. Las
  aserciones usan regex con `\\s*`.
- `inputText` escribe donde cayó el clic y `eraseText` solo borra hacia atrás; `pressKey` web solo
  admite Enter y Backspace. Para reemplazar un valor se toca el rótulo (cursor al final) y se borra.
- No puede elegir ficheros: la subida del HTML de la landing no se prueba, solo que el campo existe.
  Tampoco la foto del flyer (07): se comprueba la zona de subida.
- La ventana es de 1024 × 625: por debajo de 1366 px la ficha de Redes sociales va fija a la derecha,
  y `scrollUntilVisible` solo desplaza la página, no un panel con su propio desplazamiento. De la
  ficha solo se comprueba la cabecera.
- No lee dentro de un `<svg>` (`maestro-web.js` lo descarta): de las gráficas se comprueban los títulos.
- Las `<option>` dentro de un `<optgroup>` no se pueden tocar: `maestro-web.js` solo las enseña si su
  padre tiene el foco, y su padre es el `<optgroup>`, no el `<select>`. En el selector agrupado de Redes
  sociales `redes-ficha` toca el `<select>`, escribe el nombre de la opción (la búsqueda por teclado
  del navegador) y pulsa Enter. **Sin comprobar todavía** (13/10): lo dirá la primera corrida.
- Escape no se puede pulsar: los paneles que se cierran con Escape se cierran con su botón.
- 06-navegacion-movil no se escribió: `maestro test --screen-size` existe pero no se llegó a probar (el backend se paró antes).
