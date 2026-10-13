# Research: Flyers del evento desde la campaña

**Fase 0 de** [plan.md](plan.md) · **Fecha**: 2026-10-01

Cada decisión sale de leer el código que ya está en producción y el módulo de referencia de UHGO:

- **CRM**: `main` en `dc0c554`. El código no cambia desde `c235c5c`; los dos commits posteriores
  solo tocan documentación y pruebas.
- **UHGO**: `RenaserUHGO/src/lib/flyer`, sin cambios desde `892abe3` (18/09/2026). El repositorio
  está en `eafa7ca` (24/09/2026).

No queda ningún «NEEDS CLARIFICATION» abierto.

---

## R1. Dónde vive el código del flyer

**Decision**: en un subpaquete `campanas/flyer` del módulo **Campañas**, no en un módulo nuevo.

**Rationale**: el flyer pertenece a la campaña (relación 1:1) y necesita casi todo lo que el
módulo ya tiene: el almacén (`AlmacenLandings`), los datos del evento (`DatosEvento`), los días de
la campaña (`DiasDeCampana`), los detectores (`DetectorFechas`), los tipos de hallazgo
(`Hallazgo.Tipo`), el sha256 de las huellas (`HuellaEvento`) y su configuración (`CampanasProperties`). Dentro del
mismo módulo, `EstructuraModulithTest` lo permite. Desde fuera, habría que exponer media docena de
tipos internos.

**Alternatives considered**: un módulo `flyers` aparte. Se descarta porque obligaría a abrir la API
interna de campañas o a duplicar detectores, y el `package-info` de campañas dice que solo lee de
`attendee` y no escribe fuera de sus tablas: el flyer cumple esa misma regla.

## R2. La maqueta: la plantilla de UHGO, tal cual

**Decision**: copiar `armarFlyer` de `plantilla.ts` a
`crm-ui/src/app/features/campanas/flyer/plantilla.ts`. El único cambio es que los colores pasan de
constantes a una `Paleta`, con los valores de RENASER por defecto: fondo `#0a0a0a`, tinta
`#f3f7f1`, tinta secundaria `#b1bcb5` y acento `#b5f78c` (el verde de sus landings). Las
tipografías son las que pide la plantilla de UHGO: **Instrument Serif** para el titular y
**Geist** para el resto, las dos con licencia OFL. Las dos se cargan desde `angular.json`, una por
paquete (entrevista de T001, 01/10/2026):

- **Geist** ya está en la consola, con `@fontsource-variable/geist` y la familia `'Geist Variable'`.
- **Instrument Serif** llega con `@fontsource/instrument-serif`, regular y cursiva real.

La cabecera del archivo copiado cita el origen y el commit, para poder traer mejoras de UHGO a mano.

**Nota de paridad**, comprobada en la build de UHGO el 01/10: UHGO pide Geist pero no la carga. En
su pantalla el texto sans sale en Figtree, y su cursiva es la regular inclinada por el navegador.
El CRM carga las dos de verdad, como pide la plantilla.

**Rationale**: es una función pura de 396 líneas **sin un solo import**, probada en piezas reales.
Compone en SVG porque los modelos de imagen deforman las letras y no reproducen la cara real de la
ponente, que son las dos razones que la especificación adopta. Las tres medidas (1080 × 1350,
1080 × 1080 y 1080 × 1920) y el respeto de las franjas de la historia ya vienen resueltos en su
tabla de posiciones.

**Alternatives considered**:
- Componer en el servidor con Java. Se descarta: obliga a reescribir las 396 líneas y a rasterizar
  con fuentes en el servidor, una dependencia pesada para un resultado que el navegador ya da.
- Componer con un modelo de imagen. Lo prohíbe la especificación.
- Un paquete compartido entre UHGO y el CRM. Se descarta: son repositorios y stacks distintos
  (Next.js y Angular). Se acepta mantener dos copias, como recoge el supuesto de la especificación.

## R3. PNG en el navegador sin que cambie la letra

**Decision**: el mismo método que UHGO (`serializarConFuentes` en su `panel.tsx`):

1. esperar `document.fonts.load` para `'Instrument Serif'` (regular y cursiva) y
   `'Geist Variable'`, con un tope de 5 s;
2. incrustar en el SVG, como datos woff2 en base64, las reglas `@font-face` de **cada** familia que
   pide el SVG. Se leen de `document.styleSheets`, porque la build pone hash a los archivos;
3. incrustar la foto o el fondo también como datos (`data:image/...`);
4. convertir el SVG en imagen, dibujarlo en un `canvas` del tamaño exacto del formato y exportar el
   PNG con `toBlob`.

Si a los 5 s las fuentes no han cargado, o falta la regla de alguna familia, **no se descarga** y
se avisa.

UHGO tiene aquí un fallo, comprobado en su `panel.tsx` el 01/10: solo incrusta la primera familia
de cada texto, que es «Geist», y no la tiene cargada. Por eso en su PNG el texto sans sale con la
letra del sistema, distinta de la vista previa.

**Rationale**: un SVG usado como imagen no puede cargar recursos externos. Sin incrustar las
fuentes, el navegador cae en Georgia o Arial, el titular cambia de ancho y la pieza descargada ya
no es la de la vista previa, que es exactamente el problema que UHGO documentó. Las imágenes como
datos evitan además un `canvas` «contaminado», que bloquearía la exportación.

**Alternatives considered**: rasterizar en el servidor, descartado en R2. Y descargar con la letra
de respaldo, como hace UHGO: se descarta porque la especificación pide que la descarga sea idéntica
a la vista previa.

## R4. Los datos del evento salen ya formateados del servidor

**Decision**: el backend entrega las filas de datos listas para pintar, a partir de
`DiasDeCampana` y `dia_evento`. Son como mucho tres: fecha, hora y sede. El formato se extrae de
`ParametrosPlantilla` (`horaLegible()` y `FECHA_LARGA`) a un formateador compartido en `shared`
(`FormatoParaPersonas`): «sábado 26 de setiembre», «5:00 p. m.», en la zona horaria del evento.

En una campaña de varios días, la fecha va compacta («viernes 25 y sábado 26 de setiembre») y la
sede aparece una vez si es la misma. Si las sedes difieren o los días no caben, la respuesta trae
`diasNoCaben` y la consola propone limitar los días anunciados.

**Rationale**: así hay un solo formato para todo lo que lee la gente (`docs/20`, 2.6), y la consola
nunca decide una fecha (principio V). Hoy ya conviven dos formatos: el bot dice «17:00» y el QR
«5:00 p. m.».

**Alternatives considered**: formatear en Angular. Se descarta porque crearía un tercer
formateador. `InscripcionPorWhatsApp` todavía usa `h:mm a`, que depende del idioma de la JVM; no
se arregla aquí, pero el formateador compartido queda listo para que lo use.

## R5. El redactor, en agent-service

**Decision**: un grafo nuevo `redactar_flyer` en `agent-service/src/event_agent/agents/`, con la
misma forma que `redactar_mensaje` (`prompts.py`, `redactor.py`, `guards.py`, `graph.py`), y la
ruta `POST /agent/redactar-flyer`.

- **Salida estructurada** con `with_structured_output(..., include_raw=True)` y un modelo
  Pydantic con `max_length` por campo: los límites de FR-002.
- **Voz** de UHGO (FR-036) y **tres ángulos** con las guías de su constante `ANGULOS`.
- **Entrada**: los datos de la campaña, la información del evento que el equipo mantiene para el
  bot (`evento_info`, «Lo que el bot sabe»), los titulares anteriores de la campaña y las
  versiones marcadas «no sirve» con su motivo.
- **Guards**: longitudes, ningún «!», ninguna mención a la inteligencia artificial, ningún
  teléfono, enlace, correo, @usuario ni QR (FR-029), ninguna fecha, hora o lugar, porque esos
  los pone el sistema, ninguna cifra que no esté en la información del evento y, en «El caso» sin
  caso verificable, ningún testimonio. Lo que falla vuelve al modelo como pedido de corrección
  (entrevista de T020).
- **Acortado del titular**: si titular y acento superan el techo de palabras, el grafo pide hasta
  dos reescrituras, compartidas con las correcciones de los guards (dos reintentos en total), y devuelve la mejor con `titularSobra` (palabras de más) para el aviso, como
  `ajustarTitular` de UHGO. El techo es el del formato cuadrado, el más estrecho, para que el
  titular quepa en los tres: **8 palabras** para el titular entero, las de la maqueta con foto de
  UHGO (entrevista de T027). Spring lo manda como `titularMaxPalabras`.

En Spring, un puerto `RedactorFlyer` en `campanas/flyer/aplicacion`, como `RevisorIa`, para que
quien genera no dependa de cómo se llega al agente. En la infraestructura, `RedactorFlyerHttp` (45 s
de presupuesto en el agente y 50 s de espera en el CRM; cualquier fallo cuenta como «no
disponible», igual que `RevisorIaHttp`) y `RedactorFlyerFalso`. Se elige con `renaser.agente.modo`
(`fake` en local, `http` en producción), igual que el revisor (entrevista de T024).

**Rationale**: el mismo servicio, modelo (DeepSeek) y trazas (LangSmith) que el resto, como manda
la constitución. Los guards siguen el patrón de `redactar_mensaje`.

**Alternatives considered**: llamar a DeepSeek desde Spring. Se descarta porque rompe la división
entre CRM y agente, y duplicaría los guards.

**Coordinación**: con el reparto nuevo, `agent-service` es del frente de chatbots (Kuchao). El
grafo es independiente y no toca el bot, pero el PR tiene que pasar por su revisión.

## R6. Los hallazgos del flyer

**Decision**: detección **determinista**, con los tipos que ya existen en `Hallazgo.Tipo`
(`FECHA_FUERA_DEL_EVENTO`, `DIA_SEMANA_INCORRECTO`, `MES_INCORRECTO`, `ANIO_INCORRECTO`,
`HORA_DISTINTA` y `SEDE_DISTINTA`), más uno nuevo, `CONTACTO_EN_IMAGEN`, para teléfonos, enlaces o
códigos QR en el texto.

- **Fechas**: `DetectorFechas.diasMencionados(texto, evento)`, que ya acepta texto suelto, contra
  los días anunciados.
- **Horas**: las horas mencionadas, contra el inicio y el fin de esos días.
- **Sedes**: el texto, contra las sedes que el CRM ya conoce en `dia_evento`. Cualquier sede
  conocida que aparezca y no sea de esta campaña es un hallazgo.

Todos son `BLOQUEANTE`. El descarte exige un motivo y queda auditado, como hace
`DescarteDeHallazgos`.

**Rationale**: los guards impiden que el redactor escriba fechas o lugares, así que los hallazgos
vendrán sobre todo de correcciones a mano. Una capa determinista basta, tarda milisegundos y no
depende del agente. Cumple el principio VII: lo detectado bloquea hasta que una persona lo corrige
o lo descarta con un motivo.

**Alternatives considered**: pasar el texto por `revisar-landing`. Se descarta: está pensado para
HTML, añade hasta 45 s y una dependencia para diez campos de texto.

**Límite conocido**: una sede que el CRM no conoce no se puede detectar.

## R7. Fotos y fondos: almacén y validación

**Decision**: reutilizar `AlmacenLandings` (S3 en producción, disco en `dev`) con claves
`campanas/<campanaId>/flyer/foto-<sha>.<ext>`, junto a las landings (entrevista de T030, 06/10).
El rol de la EC2 solo puede leer y escribir en `campanas/*` del bucket (`docs/16`), así que con
`flyers/` la subida fallaría en producción. Así no hay que tocar AWS, y el bucket tiene el acceso
público bloqueado. El fondo sintético va en la misma carpeta, como `fondo-<idPeticion>.<ext>`:
la clave lleva el `idPeticion` y eso lo hace idempotente (T043).

- La clave sale del sha256 del contenido: subir la misma foto otra vez no cambia nada (FR-033).
- Reemplazar la foto no borra la anterior: el almacén nunca borra ni reescribe, y el rol no tiene
  permiso para borrar.
- El almacén guarda cada objeto con su `Content-Type`: `guardar(clave, bytes, tipo)`. El de dos
  argumentos sigue guardando HTML.

- El tipo se decide por los primeros bytes, como `tipoPorFirma` de UHGO: PNG `89 50 4E 47`,
  JPEG `FF D8 FF` y WebP `RIFF....WEBP`.
- El máximo es 7 MB en la aplicación. Spring limitaba las subidas a 6 MB y se subió a
  `max-file-size: 8MB` y `max-request-size: 9MB`, para dejar margen al multipart. Un archivo de
  más de 8 MB lo corta Spring con un 413 (T031).
- La consola obtiene los bytes por `GET /api/admin/campanas/{id}/flyer/foto`, detrás del
  `basic_auth`, y nunca por una URL pública.

**Rationale**: el almacén ya guarda bytes (`guardar(String, byte[])`) y el bucket es privado.
Servir la imagen desde el propio CRM evita las URL firmadas y el `canvas` contaminado de R3.

**Alternatives considered**: URL firmadas de S3. Se descartan porque caducan, vienen de otro origen
(lo que bloquearía el PNG) y son un enlace que se puede compartir.

## R8. El fondo sintético

**Decision**: un puerto `GeneradorFondos` con `GeneradorFondosOpenAi` (la API de imágenes de
OpenAI por HTTP directo, sin SDK, como el resto de integraciones) y `GeneradorFondosFalso`, que en
`dev` devuelve un degradado oscuro. Va **apagado por defecto**
(`renaser.campanas.flyers.fondos-ia=false`, variable `RENASER_FLYERS_FONDOS_IA`), en el record
`Flyers` de `CampanasProperties`, que ya usa el prefijo `renaser.campanas`. La escena se envía siempre
con la instrucción «sin texto, sin logos y sin personas reconocibles». Si la API no informa el
uso, el costo se registra como nulo; si lo informa, se calcula con su tarifa (ver abajo).

**Entrevista de T042 (06/10)**: GPT Image 1 Mini (`gpt-image-1-mini`), el más barato de la lista
oficial de OpenAI, con 8 USD por millón de tokens de imagen generada frente a 30 de GPT Image 2.
Una sola imagen vertical de 1024 × 1536 que se recorta para los tres formatos, como la foto.
Calidad media. El modelo, la calidad, el tamaño, la dirección y el tiempo de espera son
configurables (`renaser.campanas.flyers.fondos.*`), y la clave va solo por variable de entorno
(`RENASER_FLYERS_FONDOS_API_KEY`). Si la API informa el uso, el costo se calcula con la tarifa
oficial en `precios` (`gpt-image-1-mini`: 2,00 / 0,20 / 8,00 USD por millón, consultada el
06/10/2026). Si no lo informa, queda nulo. El puerto vive en `aplicacion`, como `RedactorFlyer`.
Con `renaser.agente.modo=fake` se usa un degradado de prueba.

**Rationale**: DeepSeek no genera imágenes. Es P3 y opcional (FR-022), y el texto de la escena no
lleva datos personales.

**Alternatives considered**: otros proveedores de imágenes. No hacen falta ahora; el puerto deja
cambiar de proveedor sin tocar el resto.

## R9. El registro de costo de la IA

**Decision**: una tabla nueva, `uso_ia`, con el tipo (texto o imagen), la campaña, el modelo, los
tokens de entrada y de salida, y un costo que puede ser nulo, en USD.

El agente devuelve `uso {modelo, tokensEntrada, tokensEntradaCache, tokensSalida}`:

- el modelo sin el proveedor (`deepseek-flash`);
- los tokens, leídos del mensaje crudo. `include_raw=True` ya lo trae, pero hoy nadie lo lee;
- la entrada servida de la caché, que sale de `prompt_cache_hit_tokens` de DeepSeek.

Spring calcula el costo con la tarifa del modelo en `renaser.campanas.flyers.precios`, en USD por
millón de tokens. Elige el precio de hora pico o el de valle según la hora del uso, como factura
DeepSeek (entrevista de T002, 01/10/2026).

Los valores salen de la página oficial de DeepSeek, consultada ese día y confirmados en la
entrevista. Para `deepseek-flash`, fuera de pico y en pico: entrada con caché 0,003 y 0,006; sin
caché, 0,15 y 0,30; y salida, 0,60 y 1,20. La hora pico va de lunes a viernes, de 01:00 a 04:00 y
de 06:00 a 10:00 UTC.

Sin tarifa o sin tokens, el costo es **nulo**, nunca cero. Si el agente no informa la entrada en
caché, toda la entrada se cobra sin caché, y el costo queda como techo.

**Rationale**:
- Las tarifas viven en la configuración, no en el código, porque cambian.
- Un costo desconocido registrado como cero es peor que un hueco, que es la regla de UHGO
  (`consumo_ia`).
- UHGO no calcula el costo: lo guarda solo cuando se lo da su pasarela de IA, y por el camino
  directo lo deja nulo. Aquí no hay pasarela, así que con esa regla el costo sería siempre
  desconocido.
- Los feriados de China, que DeepSeek cobra como valle, aquí no se conocen. Esos días el costo sale
  algo por encima, nunca por debajo.

**Alternatives considered**:
- Pedirle el costo al proveedor: DeepSeek no lo devuelve por llamada.
- Cobrar siempre la hora pico: es más simple, pero en horario de oficina en Lima marca el doble de
  lo real.

## R10. Idempotencia y versiones

**Decision**: la consola manda un `idPeticion` (UUID) al generar o al corregir. Una restricción
única sobre `(campana_id, id_peticion)` hace que repetir la petición devuelva la misma versión,
sin volver a llamar a la IA ni registrar otro costo. Las versiones son inmutables y se numeran
dentro de la campaña. `flyer.version_en_uso_id` garantiza una sola versión en uso.

Lo mismo, con su propio `idPeticion`, al pedir un fondo (en la clave del almacén, T043) y al
registrar una descarga (en la clave de la auditoría, análisis del 07/10). Las demás escrituras son
idempotentes por su naturaleza: el mismo cambio otra vez no hace nada ni deja otro rastro.

**Rationale**: FR-033 y la regla transversal de la constitución, que exige que toda operación
sobre una campaña sea idempotente.

**Alternatives considered**: un candado por campaña. Se descarta porque dos pestañas pueden generar
a la vez y las dos versiones valen (caso borde de la especificación).

## R11. El aviso de datos cambiados

**Decision**: al descargar, la consola registra `POST .../flyer/descargas` con la versión, el
formato y la huella de los datos, que calcula `DatosDelFlyer`: el sha256 de las filas que se
pintan y de los días anunciados. Al abrir el flyer, el backend compara la huella vigente con la de
la última descarga y devuelve `datosCambiados`.

**Rationale**: la huella cubre justo lo que sale en la imagen, y la descarga queda además en la
auditoría. Antes de registrar, la versión se revisa de nuevo con los días de ese momento
(entrevista de T033), y la descarga se rechaza (409) si aparece algo. No se usa `HuellaEvento.de(DatosEvento)`, la de la revisión de campañas, porque no
incluye la sede propia de cada día: si cambiara, el aviso no saltaría (entrevista de T013).

## R12. La pantalla en la consola

**Decision**: una pestaña «Flyer» en la campaña, junto a las que ya existen, con componentes en
`crm-ui/src/app/features/campanas/flyer/`: el panel (ángulos, vista previa, formatos y descarga),
el historial (versiones, valoración y versión en uso), el editor del contenido, y la foto con su
encuadre y el fondo. Reutiliza `hallazgos.ts` y sigue las reglas de accesibilidad que la consola
adoptó el 01/10: letra de 16 px, mínimo 14 px, contraste 7:1 y controles de 44 px.

**Rationale**: la misma navegación que las campañas de la 001 y la 002.

## R13. Desajustes de documentación encontrados

- La constitución dice **Java 21**, pero el `pom.xml` usa **Java 25** (y el plan de la 001 también
  decía 21). No es una violación: la constitución está desactualizada. Se propone un PATCH.
- La constitución reparte los paquetes entre P1 y P4, pero el reparto del equipo cambió el 01/10
  (CRM y flyers, Andy; chatbots, Kuchao; ManyChat, Edson; landing y videos, N4ND0). Se propone
  actualizarlo en la misma enmienda.

---

## Ampliación del 07/10: cuatro diseños y chat con el agente

Decisiones de las historias 6 y 7, con las entrevistas del 07/10 (ver la sesión de ese día en
[spec.md](spec.md)). Se tomaron sobre el código de la rama en `8cc92d0`.

## R14. Los diseños en la plantilla

**Decision**: `armarFlyer` recibe un `diseno` (`'editorial' | 'dorado' | 'claro' | 'retrato'`, por
defecto `'editorial'`), igual que hoy recibe el formato. El retrato, el cuarto, llegó con el tercer
ejemplo del dueño y se describe en R20. Todos usan la misma tabla de posiciones de
cada formato, así que las medidas y las franjas libres de la historia (FR-024, SC-005) no cambian.

- **Editorial**: la plantilla de hoy, sin tocar (R2). Es la de las versiones anteriores a la
  ampliación.
- **Dorado**, el ejemplo del dueño. Paleta de fondo azul noche casi negro, tinta marfil y acento
  dorado, y estos elementos:
  - el titular en **Playfair Display** negrita, con la segunda mitad en dorado;
  - una línea dorada corta bajo el titular, y la bajada debajo;
  - una **tarjeta** con borde dorado fino y una fila por dato, cada una con su icono dibujado en
    SVG, sin imágenes externas:
    1. el **nombre del programa** (el del evento en el CRM) como título de la tarjeta, con el
       primer punto debajo;
    2. la fecha y la hora;
    3. la sede y la modalidad;
    4. los cupos.

    Una fila sin dato no sale (FR-039). La fecha, la hora y la sede salen siempre (FR-029).
  - las etiquetas arriba a la derecha, en columna;
  - el nombre de quien da la sesión, con su rol debajo de una línea dorada;
  - el botón relleno en dorado, con su flecha;
  - la nota de margen como frase al pie, entre dos líneas.
- **Claro**, el segundo ejemplo del dueño (07/10). Paleta de fondo crema, tinta marrón muy oscura y
  acento terracota, y estos elementos:
  - la marca arriba a la izquierda, con una línea corta debajo;
  - el titular en **Playfair Display** negrita, en marrón, con la segunda mitad en terracota;
  - una línea terracota corta y, debajo, la pregunta, o la bajada si no hay pregunta;
  - el **bloque del programa**: el nombre del evento en serif negrita, con su segunda mitad, si la
    tiene, en terracota; una línea corta; y la bajada, o el primer punto si la bajada ya salió
    arriba;
  - **dos líneas de datos** en versalitas terracota: la fecha y la hora, y la sede, la modalidad,
    los cupos y el nombre de quien da la sesión. Lo que esté vacío no sale;
  - el botón relleno en terracota, con letras crema y su flecha.

  La foto va a sangre con un velo claro a la izquierda, para que el texto lea, como en el ejemplo.
- **El nombre del programa** sale de `evento.nombre`, tal como está en el CRM, y `FlyerVista` lo
  devuelve como `programa`. Se reparte en líneas: hasta tres en el claro y dos en la tarjeta del
  dorado. Si aun así no cabe, la plantilla lo corta con «…» y la pantalla avisa de que el nombre
  del evento es largo para ese diseño. Avisa, pero no impide descargar. Entra en la huella de
  `DatosDelFlyer` (R16).

La paleta de cada diseño vive en `paleta.ts` (`PALETAS`) y se elige con el diseño.

**Letra**: Playfair Display 700, con licencia OFL, desde `@fontsource/playfair-display`, que es una
dependencia nueva aprobada por el dueño el 07/10. Se carga en `angular.json` como las otras, y
`exportar-png.ts` la añade a `FUENTES`: el PNG no se descarga sin ella (R3).

**Rationale**: compone en SVG como hasta ahora, sin red ni IA al cambiar de diseño o de formato
(SC-007), y el PNG sigue siendo idéntico a la vista previa (SC-004).

**Alternatives considered**:
- Un diseño libre por campaña: queda fuera de la spec.
- La serif actual en el dorado: el dueño eligió la negrita.

## R15. Las versiones a la vez

**Decision**: una ruta nueva, `POST .../flyer/generaciones` con `{ idPeticion }`, reemplaza a
`POST .../flyer/versiones`, que pedía un solo ángulo. La 003 no está desplegada, así que el
contrato se puede cambiar sin compatibilidad. Desde el tercer ejemplo del dueño son **cuatro
piezas**, cada una un par de ángulo y diseño (R20); lo de abajo vale para las cuatro.

- `GeneracionFlyer` lanza las cuatro llamadas a `RedactorFlyer` **a la vez**, con hilos virtuales:
  «El espejo», «Lo que recupera», «El caso» y otra vez «El espejo», para el retrato. Cada una es
  una `Peticion` de hoy. Así tarda como una sola, y el agente no cambia.
- **Idempotencia sin tocar la restricción `(campana_id, id_peticion)`**: cada pieza guarda un
  `idPeticion` derivado del de la petición, con `UUID.nameUUIDFromBytes(idPeticion + ":" +
  angulo + ":" + diseno)`. Lleva el diseño porque dos piezas comparten «El espejo». Repetir la
  petición devuelve las versiones que ya existen y solo vuelve a llamar por las piezas que faltaron.
- **Respuesta**:
  - 201 con `{ versiones: [...], fallidas: [{ angulo, diseno, motivo }] }`;
  - 200 si todo ya existía;
  - 503 solo si fallaron todas, con el motivo de la primera.

  Cada llamada que llegó a la IA registra su uso, dé texto o no (FR-031).
- **En curso**: mientras se generan las de una campaña, otra petición da 409 «ya se está
  generando» y no llama a la IA, con un mapa en memoria como el de `FondoFlyer` (T043). La
  idempotencia por `idPeticion` cubre la repetición cuando la primera ya terminó; el mapa cubre el
  doble clic que llega mientras la primera sigue en curso, que si no se pagaría dos veces.
- **En uso (FR-013)**: si no hay ninguna, entra la primera sin hallazgos en el orden de las
  piezas: espejo, recupera, caso y espejo del retrato.
- **Diseño** (FR-038): espejo va en editorial, recupera en dorado, caso en claro y la segunda de
  espejo en retrato (R20). Se guarda en la
  versión. Las versiones a mano (T040) también lo guardan, en `CorreccionFlyer`: una corrección
  conserva el de su base, y una escrita desde cero toma el de su ángulo.
- **Titulares repetidos (FR-009)**: tras generarlas, se comparan sus titulares normalizados (sin
  mayúsculas, tildes ni signos). Si dos coinciden, la respuesta lo dice en `titularRepetido` y la
  consola lo avisa.

**Rationale**: el dueño prefirió la espera de una sola llamada a que las tres se vean entre sí
(entrevista del 07/10). Derivar el `idPeticion` evita una migración que cambie la restricción.

**Alternatives considered**:
- Una tras otra: cumple mejor FR-009, pero tarda el triple.
- Una sola llamada que escriba las tres: cambia el agente y su presupuesto de 45 s.

## R16. Los datos del diseño dorado

**Decision**: tres columnas nuevas en `flyer`: `rol_ponente` (hasta 60 caracteres), `cupos`
(entero mayor que 0) y `modalidad` (`PRESENCIAL` o `VIRTUAL`). Se escriben con
`PUT .../flyer/detalles`, junto al ponente en la consola.

- El rol pasa por la misma comprobación de contacto que el nombre del ponente (FR-029).
- `FlyerVista` los devuelve, y la plantilla dorada los pinta.
- Cambiarlos no revisa las versiones: no son fechas, horas ni sedes.
- Como salen en la imagen, entran en la huella de `DatosDelFlyer` y disparan el aviso de datos
  cambiados (R11). Entran también el nombre del ponente, que hoy no está en la huella aunque también
  sale en la imagen, y el nombre del programa (R14).

## R17. El chat con el agente

**Decision**:

- **En agent-service**: un grafo nuevo, `corregir_flyer`, con la ruta `POST /agent/corregir-flyer`
  ([contrato](contracts/agent-corregir-flyer.yaml)).
  - Recibe el contenido y la dirección de foto de la base, su ángulo, la instrucción, los datos de
    la campaña, `evento.info`, la marca y el techo del titular.
  - Una sola salida estructurada decide el `tipo`: `CAMBIO`, `RESPUESTA` o `NO_PERMITIDO`, con la
    `respuesta` para la persona y, si es un cambio, el contenido nuevo.
  - El contenido pasa por **las mismas guardas** que `redactar_flyer` (se importan, no se copian)
    y por el mismo bucle de hasta dos reintentos. Presupuesto de 45 s.
  - Necesita la **revisión de Kuchao**, como R5.
- **En Spring**: un puerto `CorrectorFlyer`, con `CorrectorFlyerHttp` y `CorrectorFlyerFalso`,
  elegidos con `renaser.agente.modo` como el redactor. Lo usa `ChatFlyer`, que:
  1. si ya hay un mensaje con ese `idPeticion`, devuelve lo guardado sin llamar a nadie;
  2. llama al agente;
  3. si es un cambio, comprueba el contenido (`ContenidoFlyer`) y lo revisa (`RevisionFlyer`), como
     `CorreccionFlyer`;
  4. en **una sola transacción**, guarda:
     - el mensaje de la persona;
     - la versión, si hubo cambio, con origen `IA`, `desde_chat = true`, el ángulo y el diseño de la
       base, el `idPeticion` del mensaje y sin `version_base_id`, porque `ck_flyer_version_base`
       solo lo permite en versiones de persona: la base queda en el mensaje;
     - la respuesta del agente, con la versión que creó;
     - el uso `TEXTO_FLYER` y la auditoría `FLYER_CHAT`;
  5. si la base estaba en uso y la nueva sale sin hallazgos, la pone en uso (FR-040, como T040).
- **Sin agente (503)**: no se guarda nada, y la consola conserva el texto escrito para reintentar
  o corregir a mano (FR-042).
- **Rutas**: `GET .../flyer/chat` (la conversación) y `POST .../flyer/chat`, con
  `{ idPeticion, versionId, mensaje }` y un mensaje de hasta 500 caracteres. El POST responde
  `{ mensajes: [persona, agente], version }`, donde `version` es nula si no hubo cambio.

**Rationale**: el chat es una corrección hecha por la IA. Reutiliza el camino de `CorreccionFlyer`
y las guardas del redactor, así que FR-040 no abre una puerta nueva a fechas o contactos.

**Alternatives considered**:
- Reutilizar `/agent/redactar-flyer` con una instrucción: ese grafo escribe desde cero y no sabe
  decir «no se puede».
- Que el agente proponga y la persona aplique: el dueño eligió que se aplique al pedirlo.

## R18. La pantalla

**Decision**:

- **«Generar»**: ya no tiene ángulos. Un botón, «Generar cuatro versiones», y debajo las cuatro
  parejas: «El espejo · editorial», «Lo que recupera · dorado», «El caso · claro» y «El espejo ·
  retrato».
- **Al terminar**: una **fila de cuatro miniaturas**, compuestas con la plantilla en pequeño y sin
  red, con su ángulo, su diseño y su estado (en uso o con hallazgos). Al tocar una se abre grande,
  como «Abrir» en el historial. El aviso dice qué ángulo faltó, o si dos titulares salieron iguales.
  Si faltó alguno, ofrece «Reintentar el que faltó», que repite la petición con el mismo
  `idPeticion` y solo llama por ese ángulo, y «Escribir a mano».
- **El historial** muestra el diseño de cada versión, y «chat» en las que salieron de él.
- **Chat** (`chat-flyer.ts`): una tarjeta «Pedir cambios al agente» bajo la versión abierta.
  - Dice sobre qué versión se pide («Sobre la v4 · Lo que recupera»).
  - La conversación tiene cada mensaje con su hora, y en las respuestas que crearon una versión,
    «Abrir vN».
  - El campo admite hasta 500 caracteres, y el botón se desactiva mientras el agente trabaja.
  - En una campaña archivada solo se lee.
  - Con un 503, el texto se queda en el campo con el aviso, y se ofrece «Corregir a mano».
- **Rol, cupos y modalidad**: en la sección «Foto, fondo, días y ponente», junto al ponente.
- **El editor** (T041): desde cero, el diseño es el de su ángulo; corrigiendo, el de la base.

## R19. Migración V21

**Decision**: V21, **solo aditiva**:

- en `flyer_version`:
  - `diseno text NOT NULL DEFAULT 'EDITORIAL'`, con CHECK `EDITORIAL`, `DORADO` o `CLARO`. Las
    versiones que ya existen quedan editoriales;
  - `desde_chat boolean NOT NULL DEFAULT false`;
- en `flyer`: `rol_ponente`, `cupos` y `modalidad`, nulas y con sus CHECK;
- la tabla nueva `flyer_mensaje` ([modelo de datos](data-model.md)).

No cambia ninguna restricción de V20. Va en el mismo despliegue que V20, después del respaldo
(T051).

## R20. El cuarto diseño: retrato

El dueño pasó un tercer ejemplo el 07/10, después de cerrar T058 (ver la sesión de ese día en
[spec.md](spec.md)).

**Decision**: es un cuarto diseño, `RETRATO` («retrato» en la pantalla), que se suma a los tres de
R14. Cada generación crea **cuatro versiones**: la cuarta es otra de «El espejo», en el retrato.

- **El dibujo**, como el ejemplo:
  - la foto **en color** en una columna a la izquierda, a toda la altura, con el encuadre elegido
    (izquierda, centro o derecha). En el ejemplo va en blanco y negro; el dueño la quiere en color;
  - a la derecha, un panel casi negro con la marca arriba, centrada, y una línea corta verde
    azulada debajo;
  - el titular en Playfair Display negrita, en marfil, con la segunda mitad en oro;
  - una línea corta verde azulada y la bajada;
  - el **programa** en una tarjeta con borde fino verde azulado: el nombre del evento centrado, con
    su segunda mitad, si la tiene, en oro; y debajo el primer punto;
  - una línea de datos en versalitas, como la del claro: la fecha y la hora; la sede, la modalidad,
    los cupos y el nombre de quien da la sesión. Lo vacío no sale, y la fecha, la hora y la sede
    salen siempre (FR-029);
  - el botón relleno en oro, con letras oscuras y su flecha.

  Sin foto, el panel ocupa todo el ancho. Pinta los mismos datos de FR-039 que el claro: la
  modalidad y los cupos. El programa se reparte como en el claro, hasta tres líneas, con «…» y el
  aviso si no cabe (R14).
- **El ángulo**: «El espejo», porque el ejemplo entra por el problema que la persona reconoce en sí
  misma. El agente no cambia: es la misma `Peticion` que la del editorial, en otra llamada.
- **El orden** de los números, del diseño y de la entrada en uso (FR-013) es editorial, dorado,
  claro y retrato. `GeneracionFlyer.ORDEN` pasa a ser la lista de esas cuatro piezas.
- **Lo que falló** se dice con su ángulo y su diseño: `Fallida` gana `diseno`, porque «El espejo»
  solo ya no dice cuál.
- **Titulares repetidos (FR-009)**: las dos de «El espejo» reciben la misma petición a la vez, así
  que pueden parecerse. Si salen con el mismo titular, avisa `titularRepetido`, como entre
  cualesquiera dos.
- **Escrita a mano desde cero** (T041): toma el diseño de su ángulo, así que «El espejo» sigue en
  el editorial. Una corrección conserva el de su base, también el retrato.
- **Migración V22**: amplía el CHECK `ck_flyer_version_diseno` de V21 con `RETRATO`. Lo quita y lo
  vuelve a crear con un valor más. Ninguna fila deja de cumplirlo, y no toca datos, columnas ni
  otras restricciones. Va en el mismo despliegue que V20 y V21, después del respaldo (T051).

**Rationale**: el dueño eligió sumar el diseño a reemplazar el editorial, y crear las cuatro al
generar a elegir el diseño al ver cada versión (entrevista del 07/10). Es una llamada más a la IA
por clic, sin tocar el agente ni su revisión.

**Alternatives considered**:
- Que reemplace al editorial: tres versiones y sin migración, pero el dueño quiso conservarlo.
- Elegir el diseño al ver cada versión, como el formato: sin IA ni migración, pero el diseño deja
  de ser de la versión.
- Un cuarto ángulo: cambia agent-service y necesita la revisión de Kuchao.
- Rehacer V21 con el valor nuevo: V21 ya está aplicada en las bases locales y subida a la rama.
