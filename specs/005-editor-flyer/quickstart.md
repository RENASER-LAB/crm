# Quickstart: validar el editor del flyer de punta a punta

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-09

Esta guía es para validar, no para implementar. Las rutas están en
[contracts/maquetacion-api.yaml](contracts/maquetacion-api.yaml) y los datos, en
[data-model.md](data-model.md).

## Antes de empezar

1. Ten levantado el entorno local de la 003 (ver su quickstart):
   - el backend con el perfil `dev`, con el redactor y el corrector falsos;
   - la consola en el puerto 4200;
   - Postgres en el 5434.
2. **Haz un respaldo de la base local** antes de correr pruebas con `@PostgresDisponible`, porque
   las ITs la vacían. En producción, V24 solo se aplica después del respaldo (Constitución VI).
3. Ten una campaña con al menos un día con fecha, hora y sede, y un flyer generado: cuatro
   versiones, la v1 en uso.

## Pruebas automáticas

Las tres tienen que pasar antes de publicar (Constitución, flujo de trabajo):

```bash
DATABASE_URL='jdbc:postgresql://localhost:1/nada' ./mvnw -q verify
```
```bash
cd crm-ui && npx ng test --watch=false
```
```bash
cd e2e/maestro && maestro test --config config.yaml .
```

Al contar las pruebas de Maven, suma solo los informes de esta ejecución.

Lo que deben cubrir:

| Suite | Qué comprueba |
|---|---|
| `FlyerMaquetacionIT` | Guardar, repetir el `idPeticion`, la misma huella sin rastro, el 409 por revisión, por dos primeros guardados a la vez y por campaña archivada, el 404 de otra campaña, los 422 de los límites, `FLYER_MAQUETACION` con los bloques cambiados, y que `flyer_version` no cambia |
| `DisenoFlyerIT` | La versión nueva con el mismo contenido en otro diseño, el 422 del mismo diseño, la versión en uso, los hallazgos y `FLYER_DISENO` |
| `DescargasFlyerIT` | La descarga marca `descargada_revision`, y `maquetacionCambiada` aparece tras un guardado posterior |
| `maquetacion.spec.ts` | Los tipos, los ids de bloque, las letras (R10) y `estiloDe()` |
| `plantilla-congelada.spec.ts` | Sin maquetación, el SVG de los 4 diseños y los 3 formatos es idéntico al de la 003 |
| `maquetacion-plantilla.spec.ts` | Con maquetación, cada bloque va en su `<g data-bloque>` con su transformación, colores y letra; si cambian los días o el ponente, el bloque conserva su sitio (FR-119) |
| `exportar-png.spec.ts` | El PNG usa el mismo SVG que el lienzo con maquetación |
| `avisos-maquetacion.spec.ts` | Los seis avisos de research R6, cada uno con su caso límite |
| `lienzo-flyer.spec.ts` | Arrastrar con eventos de puntero, el imán, el teclado, deshacer y rehacer, y el guardado a los 1,5 s |
| Flujos e2e 07 y 08 | Actualizados a la pantalla nueva. Uno nuevo, `09-flyer-editor.yaml`, mueve un bloque y descarga |

## Recorrido a mano

Hazlo en 1366 × 768, en el tema claro y en el oscuro.

1. **Una sola pantalla (historia 1).**
   - Abre el flyer de la campaña. Se ve el lienzo con la v1, la barra de arriba, las pestañas y la
     tira, sin desplazar la página.
   - Toca la v3 en la tira y cambia a historia y a cuadrado: cada cambio tarda menos de 2 s.
   - Descarga los tres formatos. Cada PNG mide exactamente lo de su formato y es igual al lienzo.
2. **Las pestañas (historia 2).**
   - Corrige el titular en Texto: nace una versión.
   - Sube una foto en Foto, limita los días en Datos y pide un cambio en Chat. Cada cambio se ve en
     el lienzo al momento.
   - En Diseños, elige el claro: nace una versión con el mismo texto en ese diseño.
3. **Mover y cambiar el tamaño (historia 3).**
   - En historia, arrastra el titular, agranda el botón desde una esquina y lleva la nota a la franja
     de abajo.
   - Aparece el aviso de la franja, y «Descargar» sigue activo.
   - Espera «Guardado» y recarga: todo sigue donde estaba, y el vertical y el cuadrado no cambiaron.
   - En la tira no nació ninguna versión.
4. **Con el teclado.** Tab hasta el botón, flechas, Mayús+flechas, Alt+↑, Ctrl+Z y Ctrl+Mayús+Z.
   Todo se puede hacer sin ratón, y el lector de pantalla anuncia la posición.
5. **Dos personas a la vez.**
   - Abre la misma versión en dos pestañas y mueve un bloque en cada una.
   - La segunda en guardar ve «otra persona guardó», con «Cargar la suya» y «Quedarme con la mía».
6. **Cambió después de descargar.** Descarga la historia, mueve un bloque y vuelve a abrir el flyer:
   avisa de que la maquetación de la historia cambió después de descargarla.
7. **El texto sobre el flyer y los colores (historias 4 y 5).**
   - Toca dos veces el titular, escríbelo y pulsa Intro: nace una versión con la misma maquetación.
   - Pon el titular en gris claro sobre el claro: aparece el aviso de contraste, y se puede
     descargar.
8. **Campaña archivada.** Se ve y se descarga con su maquetación, pero no se mueve nada.
9. **La auditoría.** Están `FLYER_MAQUETACION` (uno por guardado, ninguno repetido) y
   `FLYER_DISENO`, con quién y cuándo.
