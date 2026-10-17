# Quickstart: validar el editor del flyer de punta a punta

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-09

Esta guía es para validar, no para implementar. Las rutas están en
[contracts/maquetacion-api.yaml](contracts/maquetacion-api.yaml) y los datos, en
[data-model.md](data-model.md).

## Antes de empezar

1. Ten levantado el entorno local de la 003 (ver su quickstart):
   - el backend con el perfil `dev`, con el redactor y el corrector falsos, y con
     `RENASER_FLYERS_FONDOS_IA=true` para el paso de la imagen: con el agente falso, la imagen con IA
     es un degradado de prueba y no se paga nada;
   - la consola en el puerto 4200 (`npm start`), o en el 4300 para los e2e de Maestro, que lo
     esperan ahí (`ng serve --port 4300`);
   - Postgres en el 5434.
2. **Haz un respaldo de la base local** antes de correr pruebas con `@PostgresDisponible`, porque
   las ITs la vacían. En producción, V24 y V25 solo se aplican después del respaldo (Constitución
   VI, T039).
3. Ten una campaña con al menos un día con fecha, hora y sede, y un flyer generado con «Generar 4
   nuevas con IA» → «Generar las cuatro»: cuatro versiones, la v1 en uso.

## Pruebas automáticas

Las tres tienen que pasar antes de publicar (Constitución, flujo de trabajo):

```bash
DATABASE_URL='jdbc:postgresql://localhost:1/nada' ./mvnw -q verify
```
```bash
cd crm-ui && npx ng test --watch=false
```
```bash
cd e2e/maestro && ~/.maestro/bin/maestro test --headless --test-output-dir capturas .
```

Al contar las pruebas de Maven, suma solo los informes de esta ejecución.

Lo que deben cubrir:

| Suite | Qué comprueba |
|---|---|
| `AjustesDeBloqueTest` | Los ids de bloque, los rangos, los colores, las letras, los 16 KB y que la misma maquetación da la misma huella |
| `FlyerMaquetacionIT` | Guardar, repetir el `idPeticion`, la misma huella sin rastro, el 409 por revisión, por dos primeros guardados a la vez y por campaña archivada, el 404 de otra campaña, los 422 de los límites, `FLYER_MAQUETACION` con los bloques cambiados, y que `flyer_version` no cambia |
| `DisenoFlyerIT` | La versión nueva con el mismo contenido en otro diseño, el 422 del mismo diseño, la versión en uso, los hallazgos y `FLYER_DISENO` |
| `DescargasFlyerIT` | La descarga marca `descargada_revision`, y `maquetacionCambiada` aparece tras un guardado posterior |
| `CorreccionFlyerIT` y `ChatFlyerIT` | La versión nueva de un cambio de texto nace con la maquetación de su base copiada en el servidor (FR-118) |
| `FotoFlyerIT`, `FondoFlyerIT`, `MigracionImagenFlyerIT` y `FlyerAdminIT` | La imagen elegida (V25, FR-130): subir una foto o generar un fondo la elige, quitar el fondo la vuelve nula, `PUT /imagen` y `FLYER_IMAGEN` |
| `maquetacion.spec.ts` | Los tipos, los ids de bloque, las letras (R10) y `estiloDe()` |
| `plantilla-congelada.spec.ts` | Sin maquetación, el SVG de los 4 diseños y los 3 formatos es idéntico al de la 003 |
| `maquetacion-plantilla.spec.ts` | Con maquetación, cada bloque va en su `<g data-bloque>` con su transformación, colores y letra; si cambian los días o el ponente, el bloque conserva su sitio (FR-119) |
| `exportar-png.spec.ts` | El PNG usa el mismo SVG que el lienzo con maquetación |
| `avisos-maquetacion.spec.ts` | Los seis avisos de research R6, cada uno con su caso límite |
| `lienzo-flyer.spec.ts` | Arrastrar con eventos de puntero, el imán, el teclado, deshacer y rehacer, y el guardado a los 1,5 s |
| `barra-flyer.spec.ts`, `tira-versiones.spec.ts` y `imagen-flyer.spec.ts` | El desplegable del formato y «Descargar» con su menú; la tira sin «sirve» ni «no sirve»; «El flyer usa:» |
| Flujos e2e 07 y 08 | Actualizados a la pantalla nueva. Uno nuevo, `09-flyer-editor.yaml`, mueve un bloque y descarga. Los tres se quedan en vertical: Maestro web no elige opciones de un `<select>`. Maestro abre a 1024 × 625, así que recorren la pantalla apilada, con la capa de edición |

## Recorrido a mano

Hazlo en 1366 × 768, en el tema claro y en el oscuro. El paso 10 se hace en 1024 × 625.

1. **Una sola pantalla (historia 1).**
   - Abre el flyer de la campaña. Se ve, sin desplazar la página: arriba, el nombre de la campaña,
     el desplegable «Formato» y «Descargar»; a la izquierda, el carril Diseños, Texto, Foto, Datos y
     Chat; al centro, el lienzo con la v1 y, a su derecha, la columna de la versión con «Poner en
     uso», los hallazgos y los avisos; abajo, la tira con «Generar 4 nuevas con IA».
   - No hay «Sirve» ni «No sirve» en ningún sitio (FR-129). Si una versión quedó «no sirve» de
     antes, el lienzo ofrece «Recuperarla».
   - Toca la v3 en la tira y elige historia y luego cuadrado en «Formato»: cada cambio tarda menos
     de 2 s.
   - «Descargar» baja el formato que se ve. Con la flecha de al lado, elige «Los tres formatos».
     Cada PNG mide exactamente lo de su formato y es igual al lienzo.
2. **Las herramientas (historia 2).**
   - Corrige el titular en Texto y pulsa «Guardar como versión nueva»: nace una versión.
   - Sube una foto en Foto, limita los días en Datos y pide un cambio en Chat. Cada cambio se ve en
     el lienzo al momento.
   - En Diseños, elige el claro: nace una versión con el mismo texto en ese diseño.
   - En Foto, genera la imagen con IA aunque haya foto: la descripción ya viene con el nombre del
     evento y la dirección de foto, y el flyer pasa a usarla. En «El flyer usa:», vuelve a «Foto
     subida» y otra vez a «Imagen con IA»: el lienzo, las miniaturas y la descarga cambian sin
     llamar a nadie, y las dos imágenes siguen ahí (FR-130).
3. **Mover y cambiar el tamaño (historia 3).**
   - En historia (desplegable «Formato»), arrastra el titular, agranda el botón desde una esquina y
     lleva la nota a la franja de abajo. Con un bloque elegido, la columna derecha muestra la barra
     del bloque, donde también se escribe su posición y su escala.
   - Aparece el aviso de la franja, y «Descargar» sigue activo: al descargar recuerda que «sale tal
     como se ve», sin pedir confirmación.
   - Espera «Guardado» y recarga: todo sigue donde estaba, y el vertical y el cuadrado no cambiaron.
   - En la tira no nació ninguna versión.
4. **Con el teclado.** Tab hasta el botón, flechas, Mayús+flechas, Alt+↑, Ctrl+Z y Ctrl+Mayús+Z.
   Todo se puede hacer sin ratón, y el lector de pantalla anuncia la posición.
5. **Dos personas a la vez.**
   - Abre la misma versión en dos pestañas y mueve un bloque en cada una.
   - La segunda en guardar ve, debajo de la barra, quién «guardó otra maquetación de este formato»,
     con «Cargar la suya» y «Quedarme con la mía».
6. **Cambió después de descargar.** Descarga la historia, mueve un bloque y vuelve a abrir el flyer:
   la columna derecha avisa de que la maquetación de la historia cambió desde la última descarga.
7. **El texto sobre el flyer y los colores (historias 4 y 5).**
   - Toca dos veces el titular, escríbelo y pulsa Intro: nace una versión con la misma maquetación.
   - Elige el titular y, en «Colores y letra» de la barra del bloque, ponlo en gris claro sobre el
     claro: aparece el aviso de contraste, y se puede descargar. Sin bloque elegido, cambia el color
     del fondo.
8. **Campaña archivada.** Se ve y se descarga con su maquetación, pero no se mueve nada.
9. **La auditoría.** Están `FLYER_MAQUETACION` (uno por guardado, ninguno repetido),
   `FLYER_DISENO` y `FLYER_IMAGEN` («Foto subida» o «Imagen con IA»), con quién y cuándo; y el
   `FLYER_CORREGIDO` de la corrección termina en «maquetación copiada de vN» si su base tenía.
10. **La pantalla apilada (FR-101, decisión del dueño del 12/10).** En 1024 × 625 (o en cualquier
    ventana de menos de 1280 × 640 px):
    - la página se desplaza; arriba la barra y debajo el flyer, grande, con la columna de la versión
      debajo de él, luego la tira y al final las herramientas;
    - la capa de edición está: elige el titular y arrástralo, y tira de una esquina. El flyer no se
      mueve al elegirlo (la barra del bloque aparece debajo), el bloque no salta al empezar a
      arrastrar y las asas miden lo mismo que en 1366 × 768;
    - por debajo de 1024 px de ancho no hay capa: se ve, se cambia de versión y se descarga.
