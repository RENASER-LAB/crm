# Research: Editor del flyer, simple y tipo Canva

**Fase 0 de** [plan.md](plan.md) · **Fecha**: 2026-10-09

Cada decisión sale de leer el código de la 003 tal como está en la rama `005-editor-flyer`
(`1f01064`, que incluye `main`). No queda ningún «NEEDS CLARIFICATION» abierto.

Lo que el código de hoy obliga a tener en cuenta:

- **El flyer es un texto SVG.** `armarFlyer` (`plantilla.ts:119`) elige el diseño y cada diseño
  (`armarEditorial`, `armarDorado`, `armarClaro`, `armarRetrato`) concatena `<text>`, `<rect>`,
  `<line>` y `<path>` sueltos. **Ningún bloque está agrupado ni tiene id o clase**: los únicos ids
  son los de `<defs>`, y `conIdsPropios` (`plantilla.ts:171`) les añade un sufijo por SVG.
- **Las posiciones se calculan, no se guardan.** `FORMATOS` (`svg-flyer.ts:112-159`) da las alturas
  de cada formato. Después, cada diseño prueba tamaños de letra de mayor a menor hasta que el texto
  cabe, y si no cabe quita bloques opcionales en un orden fijo. Por ejemplo, en el editorial
  (`plantilla.ts:291-300`) y en el dorado (`diseno-dorado.ts:258-285`).
- **El ancho del texto se estima.** `repartir` y `equilibrar` (`svg-flyer.ts:26-60`) multiplican el
  número de caracteres por un factor por letra. No hay `measureText` ni métricas.
- **La vista previa es el mismo texto.** Se pinta con `[innerHTML]` (`panel-flyer.ts:404-411`) y se
  recompone entero con cada cambio de una señal. `exportarPng` (`exportar-png.ts:57`) toma ese mismo
  texto, incrusta las letras que encuentra en los **atributos** `font-family` y lo pinta en un canvas.
- **Las pruebas de la 003 leen coordenadas absolutas.** Son unas 143 en la carpeta. Las de las
  franjas y los bordes (`plantilla.spec.ts:68-90`, `:175-211`) leen `x` e `y` de cada `<text>` y de
  los `rect[rx]` hijos directos del `<svg>`. El dorado cuenta exactamente tres `<g transform` (sus
  iconos, `:268`). Y el editorial tiene que salir idéntico byte a byte (`:323-329`).
- **En el backend** el contenido de `flyer_version` es inmutable por JPA (`@Column(updatable =
  false)`), no por la base. La idempotencia va por `idPeticion` y no hay ninguna concurrencia
  optimista en todo el proyecto. La auditoría acepta un `actor` en el cuerpo solo en el chat y en el
  descarte; el resto escribe «consola».

---

## R1. La maquetación: una fila por versión y formato, con solo lo cambiado

**Decision**: una tabla nueva, `flyer_maquetacion`, en la migración **V24**, solo aditiva. Tiene una
fila por versión y formato (`UNIQUE (version_id, formato)`), con los **ajustes respecto del diseño**
en JSON (`text`, como el resto de JSON del módulo, por H2). No se toca ninguna columna de
`flyer_version`.

- **Unidades**: píxeles del lienzo de cada formato (1080 de ancho, y 1350, 1080 o 1920 de alto). Son
  las mismas coordenadas que usa la plantilla, así que el PNG no tiene que convertir nada.
- **Cada bloque cambiado** guarda:
  - `x` e `y`: la esquina superior izquierda de su caja;
  - `escala`: de 0,2 a 5, la misma en los dos ejes;
  - en la foto, `ancho` y `alto` en vez de `escala`, porque la foto es un marco que puede cambiar
    de proporción;
  - `colores`: una lista de colores `#RRGGBB` por papel; el titular tiene dos, uno por mitad;
  - `letra`: `GEIST`, `INSTRUMENT_SERIF` o `PLAYFAIR`.

  Los campos que no se cambiaron se omiten y salen del diseño.
- **Fondo**: `fondo` es un color `#RRGGBB` o nulo, que deja el del diseño.
- **Ids de bloque estables**, iguales en los cuatro diseños: `antetitulo`, `titular`, `bajada`,
  `pregunta`, `etiquetas`, `puntos`, `boton`, `pie`, `nota`, `datos`, `marca`, `ponente`,
  `programa`, `tarjeta` y `foto`. Cada diseño declara los suyos. En el dorado, la tarjeta reúne el
  programa, el punto, la fecha, la sede, la modalidad y los cupos. Una clave que el diseño no tiene
  se ignora al pintar, así que se puede copiar la maquetación de una versión a otra sin miedo.
- **El tamaño de letra es la escala.** «Cambiar el tamaño de letra» (FR-115) y «agrandar desde las
  esquinas» (FR-110) son la misma operación sobre un bloque de texto. Así el texto nunca se vuelve a
  partir en líneas distintas de las del diseño, que es lo que garantiza que el lienzo y el PNG sean
  idénticos (R2).

**Rationale**:
- La fila es mutable y está en otra tabla, así que FR-012 enmendado (FR-124) se cumple sin tocar la
  inmutabilidad de `flyer_version`.
- Guardar solo lo cambiado mantiene vivo el diseño: si mañana se mejora la maqueta del dorado, lo que
  nadie movió mejora también.
- «Restablecer» (FR-114) es borrar la clave del bloque, o vaciar `bloques` y `fondo` en el formato
  entero.

**Alternatives considered**:
- **Columnas JSON en `flyer_version`.** Se descarta: rompería la regla de que esa tabla no se
  actualiza, y cada guardado tocaría la fila de la versión.
- **Guardar la caja completa de todos los bloques al primer cambio.** Se descarta: congelaría el
  diseño, y la maquetación de una versión copiada a otra con otro texto quedaría mal a la primera.
- **Desplazamientos (`dx`, `dy`) respecto del diseño.** Se descarta: cuando el texto cambia
  (FR-118), la caja de partida es otra y el bloque saltaría de sitio. La posición absoluta se queda
  donde la persona la dejó.
- **Ancho y alto libres en los bloques de texto**, que volverían a partir las líneas. Se descarta
  para esta spec: la partición de hoy es una estimación por caracteres. Si cambiara al redimensionar,
  la caja dibujada y el texto pintado podrían no coincidir, y los bucles de ajuste de cada diseño
  tendrían que rehacerse por bloque.

## R2. La plantilla acepta la maquetación sin cambiar lo de hoy

**Decision**: `armarFlyer` recibe un parámetro opcional `maquetacion`.

- **Sin él, el SVG sale idéntico byte a byte al de hoy.** Así siguen valiendo las 143 pruebas de la
  003: las coordenadas absolutas, las franjas, el conteo de `<g transform` del dorado y la igualdad
  del editorial.
- **Con él, aunque venga vacío**, cada diseño:
  1. **agrupa cada bloque** en `<g data-bloque="titular" …>`. Se usa `data-bloque` y no `id`, porque
     `conIdsPropios` añade un sufijo a todos los ids y `sinSufijos` (`plantilla.spec.ts:161`) no
     admite ids con dígitos.
  2. **calcula la caja de partida de cada bloque** (`x0`, `y0`, ancho y alto) con las mismas
     variables con las que ya lo coloca: la `x`, la `y` de cada línea, el tamaño de letra, el número
     de líneas y el ancho estimado por `anchoDe` (`svg-flyer.ts:96-103`).
  3. si el bloque está movido, le pone
     `transform="translate(x y) scale(escala) translate(-x0 -y0)"`; en la foto cambia el marco
     (`x`, `y`, `width`, `height` de su `<image>` y su recorte) y mantiene el encuadre de la 003
     dentro.
  4. **pinta los colores y la letra cambiados** en los atributos `fill` y `font-family` de los
     elementos del bloque, a través de un ayudante `estiloDe(maq, 'titular')` que devuelve el valor
     cambiado o el del diseño. Un oro con degradado cambiado pasa a ser un color liso.
  5. devuelve, además del SVG, la **lista de bloques** con su caja de partida, su caja final, si su
     texto se cortó con «…» (`repartir` ya lo sabe) y los bloques opcionales que el diseño quitó
     porque no cabían.
- **El lienzo y el PNG usan exactamente el mismo texto SVG.** Así se cumple FR-122 y SC-103 sin
  ninguna conversión.

**Rationale**:
- Los bucles de ajuste de cada diseño siguen decidiendo el tamaño de letra y las líneas, como hoy.
  La maquetación solo coloca y pinta encima, así que el resultado no se puede separar de lo que ya
  está probado.
- Las letras siguen en atributos `font-family`, que es donde `svgAutonomo` las busca para
  incrustarlas (`exportar-png.ts:74`). Si pasaran a clases CSS, el PNG saldría sin letras.

**Alternatives considered**:
- **Reescribir los cuatro diseños como un modelo de cajas** (bloques con posición y tamaño) y un
  único pintor. Se descarta: es reescribir la 003 entera y sus pruebas, para el mismo resultado
  visual.
- **Mover los bloques con CSS sobre el SVG del lienzo.** Se descarta: el PNG no lo vería, y SC-103
  exige que sean idénticos.
- **Medir las cajas con `getBBox()`.** Se descarta como fuente de verdad: Vitest corre sobre jsdom,
  que no la implementa, y el SVG tendría que estar en la página para medirlo. La caja estimada es
  determinista y se prueba sin navegador. Es la misma con la que la plantilla ya decide si algo
  cabe.

## R3. Arrastrar, redimensionar, guías, teclado y deshacer

**Decision**: eventos de puntero propios sobre una **capa de edición**, un segundo `<svg>` con el
mismo `viewBox`, puesto encima del flyer. **No hace falta ninguna dependencia nueva**:
`@angular/cdk` 22.1.8 ya está en `crm-ui/package.json` y solo se usa su `LiveAnnouncer`.

- **La capa de edición** dibuja, para cada bloque, un rectángulo transparente que se puede enfocar
  (`role="button"`, `tabindex="0"`, `aria-label` con el nombre del bloque). En el bloque elegido
  dibuja su marco y cuatro asas. El flyer de debajo nunca lleva estos elementos, así que no llegan
  al PNG.
- **Coordenadas**: se pasa del puntero al lienzo con `getScreenCTM().inverse()` del `<svg>` de la
  capa.
- **Rendimiento (SC-106)**: mientras se arrastra no se recompone el SVG. Se cambia solo el atributo
  `transform` del `<g data-bloque>` que ya está en el DOM, dentro de `requestAnimationFrame`. Al
  soltar, el cambio pasa a la señal de la maquetación y el SVG se recompone una vez.
- **Guías e imán (FR-111)**: los bordes y centros del lienzo y de las cajas de los otros bloques. Si
  el borde o el centro del bloque queda a menos de 8 px del lienzo, se pega y se dibuja la guía. Con
  Alt pulsado no se pega. Nunca impide soltar.
- **Teclado (FR-110, SC-105)**: Tab recorre los bloques en orden de lectura.
  - Las flechas mueven 5 px y Mayús+flechas, 40 px.
  - Alt+↑ y Alt+↓ agrandan o achican un 5 %.
  - Supr no hace nada, porque no se borran bloques (FR-117).
  - Cada paso se anuncia con `LiveAnnouncer`: «Titular: 120 desde la izquierda, 340 desde arriba,
    tamaño 110 %» (redacción de T035; antes decía «x 120, y 340»).
  - La barra del bloque tiene campos numéricos para la posición, la escala y el tamaño de la foto.
- **Deshacer y rehacer (FR-114)**: una pila de fotos de la maquetación por versión y formato, en
  memoria y de hasta 50 pasos. Un paso es un arrastre completo, un cambio de color o un
  restablecimiento. Se usa con Ctrl+Z y Ctrl+Mayús+Z o Ctrl+Y, y con los botones de la barra. La
  pila no se guarda: al recargar empieza vacía.
- **El tamaño mínimo para editar** es 1024 px de ancho (R8). Por debajo, la capa de edición no se
  monta. Entre 1024 y 1280 px la pantalla está apilada (R9) y la capa va sobre el flyer apilado: mide
  lo que mide el flyer y las asas siguen midiendo 44 px de pantalla.

**Rationale**:
- `@angular/cdk/drag-drop` mueve elementos HTML con `transform` CSS. No sabe del `viewBox`
  escalado, no redimensiona y no conoce el SVG.
- Los eventos de puntero con captura (`setPointerCapture`) cubren ratón, lápiz y dedo con un solo
  código.

**Alternatives considered**:
- **Una librería de lienzo** (Konva, Fabric). Se descarta: dibujaría en un canvas distinto del SVG y
  rompería la igualdad entre el lienzo y el PNG. Además, sería una dependencia nueva.
- **Recomponer el SVG en cada movimiento.** Se descarta: el texto completo se vuelve a armar y a
  pintar con `innerHTML`, y eso se nota al arrastrar en el formato historia.

## R4. Guardado automático, concurrencia y auditoría

**Decision**: la ruta `PUT /api/admin/campanas/{campanaId}/flyer/versiones/{versionId}/maquetaciones/{formato}`.

- **El cuerpo** lleva `idPeticion`, `revision`, `bloques`, `fondo` y `actor`. `revision` es la que la
  consola vio: `0` si la fila todavía no existe. Ver [el contrato](contracts/maquetacion-api.yaml).
- **Cuándo guarda la consola**: a los **1,5 s** del último cambio, y siempre antes de cambiar de
  versión, de formato o de pestaña del navegador. Al salir de la pantalla intenta guardar primero,
  y solo pregunta si ese guardado falla (`canDeactivate`); al cerrar la pestaña con cambios sin
  guardar avisa el navegador (`beforeunload`). El estado se ve en la barra: «Guardado»,
  «Guardando…» o «Sin guardar» (FR-113).
- **Concurrencia optimista**, nueva en el proyecto: una columna `revision` que sube de uno en uno,
  con `@Version` de JPA para la carrera entre dos peticiones.
  - Si la `revision` que llega no es la actual, la ruta responde **409** con la maquetación vigente
    y quién la guardó, y no guarda nada.
  - La consola ofrece entonces «Cargar la suya» o «Quedarme con la mía». Lo segundo vuelve a enviar
    con la revisión nueva y pisa la otra, como dice el caso borde de la spec.
  - **Dos primeros guardados a la vez** (dos pestañas, las dos con revisión 0): el segundo choca con
    `UNIQUE (version_id, formato)`. Ese error de duplicado se responde igual que el choque de
    revisiones: 409 con la maquetación vigente.
- **La copia de FR-118 la hace el servidor**, en la misma transacción que crea la versión nueva
  (`CorreccionFlyer` para la pestaña Texto y el texto en el lienzo, y `ChatFlyer` para el chat): copia
  las filas de la base, con `revision` 1 y sin las marcas de descarga. La auditoría de la corrección o
  del chat lo dice («maquetación copiada de vN»); no hay otra fila `FLYER_MAQUETACION`. Así una versión
  nueva nunca queda sin maquetación por una pestaña cerrada o un fallo de red.
- **Idempotencia**: el `idPeticion` va en `auditoria.clave`, como hace `DescargasFlyer.java:86`.
  - Si se repite un `idPeticion` ya guardado, la ruta devuelve la maquetación actual sin volver a
    guardar ni a auditar.
  - Si el contenido es el mismo que ya hay (misma huella sha256 de `bloques` y `fondo`
    normalizados), responde 200 sin subir la revisión ni dejar rastro. Así se cumple FR-126: un
    guardado repetido no duplica el rastro.
- **Auditoría**: una acción nueva, `FLYER_MAQUETACION`, por guardado.
  - Entidad `FLYER_VERSION`, el actor del cuerpo, o «consola» si viene vacío.
  - El detalle, legible como los demás: «v3 · HISTORIA · titular (sitio, escala), boton (color)» o
    «v3 · HISTORIA · restablecida».
  - La lista de bloques cambiados la calcula el servidor comparando con la fila anterior.
- **Reglas del servidor**:
  - una campaña archivada da 409 (FR-127) y una versión de otra campaña, 404;
  - responde 422 si el JSON pasa de 16 KB, si un bloque no está en la lista de R1, si una escala
    está fuera de 0,2–5, si una coordenada está fuera de −2160 a 3840 (libre, pero acotada), o si un
    color no es `#RRGGBB`.

**Rationale**:
- Guardar solo tras un rato sin cambios deja un rastro por gesto, no por píxel. La spec pide que
  guardar «no interrumpa a quien edita» (SC-106).
- La revisión entera es lo más simple que detecta que otra persona guardó en medio. El proyecto no
  tenía nada que reutilizar.

**Alternatives considered**:
- **`If-Match` con ETag.** Se descarta: el resto de la API de la consola lleva todo en el cuerpo y
  el cliente generado por ng-openapi-gen no maneja cabeceras de petición con comodidad. La revisión
  en el cuerpo hace lo mismo.
- **Un botón «Guardar».** Se descarta: el dueño eligió el guardado tipo Canva (supuesto de la spec).
  El texto sí se confirma, porque crea una versión.
- **Guardar en cada cambio.** Se descarta: un arrastre con teclado son decenas de pasos, y serían
  decenas de filas de auditoría.

## R5. «Cambió después de descargar» por versión y formato (FR-123)

**Decision**: `flyer_maquetacion` lleva también `descargada_en` y `descargada_revision`.

- Al registrar una descarga (`POST /descargas`, que ya recibe la versión y el formato), el servidor
  crea la fila si no existía, con revisión 0 y sin ajustes. Después pone `descargada_en` y
  `descargada_revision` con la revisión vigente.
- `VersionFlyer` gana `maquetacionCambiada`: la lista de formatos en los que `revision` es mayor que
  `descargada_revision`. La pantalla lo avisa al abrir, junto al aviso de datos cambiados de la 003.
- Al cambiar la maquetación de la versión en uso, la pantalla también lo avisa en el momento
  (historia 3, escenario 9).

**Rationale**: la huella de la 003 (`flyer.ultima_descarga_huella`) es una sola por campaña y no
incluye ni la versión ni el formato, así que no puede decir qué maquetación cambió. Guardarlo en la
fila de la maquetación no toca ninguna tabla de la 003.

**Alternatives considered**:
- **Sacar la versión y el formato del detalle de texto de la auditoría.** Se descarta: es texto
  legible para personas, no un dato.
- **Una tabla de descargas aparte.** Se descarta: solo hace falta la última descarga de cada
  versión y formato.

## R6. Los avisos de maquetación, en la consola y sin bloquear (FR-116)

**Decision**: una función pura, `avisosDeMaquetacion(bloques, formato, fondo)`, sobre la lista que
devuelve la plantilla (R2). La pantalla los muestra en el bloque, en el lienzo y junto a
«Descargar», pero **nunca desactiva «Descargar» por ellos**. Hay seis avisos:

| Aviso | Cuándo |
|---|---|
| **Fuera del lienzo** | La caja final no está entera dentro de 0–1080 × 0–alto |
| **Tapa otro bloque** | Las cajas finales de dos bloques se cruzan, y **en el diseño no se cruzaban**. La foto de fondo del editorial y del dorado ya está debajo de todo, y no avisa |
| **En la franja de Instagram** | Solo en historia: la caja cruza `y < 250` o `y > 1670`, y en el diseño no la cruzaba (FR-024 y FR-125) |
| **El texto no cabe** | La plantilla tuvo que cortarlo con «…» |
| **El diseño quitó un bloque** | Un bloque opcional se quitó porque no cabía. El aviso dice cuál, para que se pueda corregir el texto |
| **Contraste bajo** | Contraste WCAG 2 del color del texto con el fondo por debajo de 4,5:1, o de 3:1 si el texto mide 72 px o más del lienzo (unos 24 px en un teléfono, el «texto grande» de WCAG). Si el bloque está sobre la foto, no se mide: el aviso dice «sobre la foto: compruébalo a ojo» |

**Rationale**:
- Cuentan los cruces nuevos, no los del diseño: el diseño ya está revisado, y la persona solo
  necesita saber qué rompió ella.
- La función es pura y trabaja sobre cajas, así que se prueba en Vitest sin navegador.

**Principio VII de la constitución**: no entra en conflicto, por cuatro motivos.

1. **Ningún agente produce estos avisos.** Los calcula la pantalla con reglas fijas, y el principio
   habla de lo que «un agente detecta».
2. **Los hallazgos de la 003 siguen bloqueando igual.** Son las fechas, horas, sedes y datos de
   contacto del texto (FR-010 y FR-011), y la maquetación no puede crearlos ni cerrarlos: no cambia
   el texto (FR-117).
3. **La decisión es de una persona.** El dueño eligió «libre, con avisos» en la entrevista del
   07/10, que es justo lo que pide el principio.
4. **No choca con el principio V.** Mover un dato fuera del lienzo puede ocultarlo, pero nunca
   enseña una fecha que la campaña no respalde. El aviso «fuera del lienzo» lo señala.

**Alternatives considered**:
- **Calcular los avisos en el servidor.** Se descarta: necesitaría las cajas de la plantilla, que
  solo existen en el navegador. Además, el aviso tiene que salir mientras se arrastra.
- **Bloquear la descarga con las franjas**, como la 003. Se descarta: el dueño eligió no bloquear.

## R7. «El mismo texto en otro diseño» (FR-108 y FR-128)

**Decision**: la ruta `POST /api/admin/campanas/{campanaId}/flyer/versiones/{versionId}/diseno`,
con `idPeticion`, `diseno` y `actor`.

- Reutiliza `CorreccionFlyer.guardar` (`CorreccionFlyer.java:127`) con un diseño explícito.
  `VersionFlyer.aMano(..., Diseno diseno, ...)` ya existe (`VersionFlyer.java:190`).
- Copia de la base el contenido, la dirección de foto, el ángulo y `titularSobra`. El origen es
  `PERSONA` y la base, la versión abierta, que cumple `ck_flyer_version_base` de V21.
- Pasa la misma revisión y crea los mismos hallazgos.
- Sigue la regla de la versión en uso de la corrección a mano (`:145-153`): si la base estaba en uso
  y la nueva no tiene hallazgos, pasa a estar en uso.
- **La versión nueva no lleva maquetación**: usa la del diseño elegido (FR-118). Las claves de los
  bloques valen para todos los diseños, pero el sitio de cada uno es otro.
- **Errores**:
  - 422 si el diseño es el mismo de la base: es la regla «nada cambió» de la corrección a mano,
    adaptada al diseño;
  - 409 si la campaña está archivada;
  - repetir el `idPeticion` devuelve la misma versión con 200, y una versión nueva responde 201,
    como `/versiones/manual`.
- **Auditoría**: la acción nueva `FLYER_DISENO`, con el detalle «v7 · a partir de v3 · CLARO».

**Actor en la auditoría**: `/versiones/manual` y la ruta nueva aceptan un `actor` opcional en el
cuerpo, como el chat. Es un cambio aditivo al contrato, para que FR-126 y los guardados de texto
desde el lienzo digan quién fue.

**Alternatives considered**:
- **Usar `/versiones/manual` con un campo `diseno`.** Se descarta: esa ruta exige que el contenido
  cambie, y su cuerpo obliga a mandar todo el contenido de vuelta. Una ruta propia, con solo el
  diseño, es más difícil de usar mal.
- **Un diseño cualquiera por ángulo.** Se acepta: FR-038 de la 003 fija qué diseño lleva cada ángulo
  al generar, pero una persona puede pedir cualquiera. El diseño queda guardado en la versión.

## R8. La pantalla nueva sobre las piezas de la 003

**Decision**: `panel-flyer.ts` (884 líneas) sigue siendo el componente de la ruta y conserva su
estado: la versión abierta, el formato, la vista, la generación y la descarga. Su plantilla se
cambia por una rejilla de cuatro zonas con piezas nuevas, y las piezas de la 003 se reutilizan
dentro de las pestañas:

| Zona | Pieza | De dónde sale |
|---|---|---|
| Barra de arriba | `barra-flyer.ts` (nueva) | Nombre de la campaña, selector de formato, estado del guardado, deshacer y rehacer, «Descargar» con sus tres formatos y el costo de IA (FR-104). Sale de la sección de descarga de `panel-flyer.ts` |
| Izquierda | `pestanas-flyer.ts` (nueva) | Pestañas con `@angular/aria` (ya instalado, 22.1.8) |
| | Diseños | `disenos-flyer.ts` (nueva): cuatro miniaturas con el texto abierto (R7) |
| | Texto | `editor-contenido.ts`, sin su vista previa propia: la vista previa es el lienzo |
| | Foto | `foto-flyer.ts` y `fondo-flyer.ts` |
| | Datos | `ajustes-flyer.ts` |
| | Chat | `chat-flyer.ts` |
| Centro | `lienzo-flyer.ts` (nuevo) | El SVG, con su tamaño ajustado al alto disponible. Encima, `hallazgos-flyer.ts` como aviso, la barra de la versión (en uso, valorar, origen) y, desde la historia 3, la capa de edición |
| Abajo | `tira-versiones.ts` (nueva) | Junta `miniaturas-flyer.ts` y `historial-flyer.ts`: todas las versiones con su miniatura en el formato elegido, sus marcas y «Generar» (FR-103 y FR-106) |

**Entrega por partes**, una por historia:

1. **Historias 1 y 2: la pantalla y las pestañas, sin edición libre.** Se construyen las piezas
   nuevas con sus pruebas, y la plantilla de `panel-flyer.ts` se cambia de una vez, en una sola
   tarea. En esa misma tarea se actualizan `panel-flyer.spec.ts` y los flujos e2e 07 y 08, que
   buscan textos y ids de la página larga (`t-version`, «Las de esta generación», «Pedir cambios al
   agente»). Las pruebas de las piezas que se reutilizan no cambian.
2. **Historia 3: mover y cambiar el tamaño.** Llegan V24, la ruta de la maquetación, la plantilla
   con la maquetación (R2), la capa de edición (R3) y los avisos (R6).
3. **Historias 4 y 5: el texto en el lienzo, y los colores y las letras.**

**Rationale**:
- Conservar `panel-flyer.ts` como dueño del estado evita reescribir la lógica que ya está probada,
  como generar, descargar, poner en uso y la idempotencia.
- Cambiar la plantilla en una sola tarea evita una pantalla a medias, con la mitad nueva y la mitad
  vieja.

**Alternatives considered**:
- **Un componente de ruta nuevo y borrar `panel-flyer.ts`.** Se descarta: habría que mover 38
  pruebas de estado que no cambian.
- **Mantener la página larga detrás de un interruptor.** Se descarta: son dos pantallas que
  mantener para un solo usuario.

## R9. Legibilidad 40+ y el ancho para editar

**Decision**:
- **Las herramientas usan los tokens de la consola**: letra base de 16 px y mínima de 14, controles
  de 44 px con el dedo y de 40 px con el ratón (`--e-*`, `--r-*`), tema oscuro y acento de Ajustes.
- **El contenido del flyer no los sigue**: es una imagen de 1080 px que se ve reducida.
- **Desde 1280 × 640 px** (`@media (min-width: 80rem) and (min-height: 40rem)`, en
  `panel-flyer.ts` y `lienzo-flyer.ts`), **la pantalla ocupa el alto disponible** (`100dvh` menos
  la cabecera del panel) con la rejilla de FR-101. El lienzo ajusta su alto y su ancho para que todo
  quepa sin desplazar en 1366 × 768 (FR-102 y SC-102). Solo se desplazan por dentro una pestaña, la
  columna de la versión y la tira.
- **Por debajo de 1280 × 640 px la pantalla se apila** y la página se desplaza: la barra, el flyer
  arriba y grande (su marco toma el 70 % del alto de la ventana, hasta 32rem), la columna de la
  versión debajo del flyer, la tira y las pestañas. **Decisión del dueño del 12/10**: la rejilla
  empezaba en 1024 px, y en 1024 × 625 (el tamaño con que abre Maestro web), con el menú lateral de
  la consola, las tres columnas dejaban el lienzo en unos 80 px. Con la columna debajo del flyer,
  elegir un bloque no mueve el lienzo mientras se arrastra (T037).
- **La capa de edición sigue desde 1024 px** (`matchMedia('(min-width: 64rem)')`, en una señal),
  también sobre el flyer apilado. Por debajo de 1024 px no se monta: el flyer se ve, se cambia de
  versión y de formato y se descarga (caso borde de la spec).

**Alternatives considered**:
- **Un modo móvil con edición.** Se descarta: queda fuera del alcance de la spec.
- **La rejilla desde 1024 px** (lo primero que se hizo). Se descarta el 12/10: con el menú lateral,
  el lienzo quedaba en unos 80 px entre 1024 y 1280 px.

## R10. Las letras que se pueden elegir

**Decision**: tres familias, las que la consola ya carga desde `angular.json:34-38`:

- **Geist**: 400, 500 y 600, como hoy en el flyer.
- **Instrument Serif**: 400 y cursiva.
- **Playfair Display**: solo en negrita 700, porque es el único peso que se carga.

La lista vive en una constante con su nombre visible y su `font-family`. `FUENTES`
(`exportar-png.ts:49`) ya las espera antes de exportar.

**Rationale**:
- Es lo que dijo el dueño: «las letras que ya carga la consola».
- Geist Mono también se carga, pero es la letra del código de la consola, no de un flyer, así que no
  se ofrece.

**Alternatives considered**: **cargar más pesos de Playfair o letras nuevas.** Se descarta: subir
letras queda fuera, y otro peso es otra dependencia que aprobar.
