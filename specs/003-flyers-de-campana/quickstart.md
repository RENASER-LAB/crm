# Quickstart: validar los flyers de punta a punta en local

**Fase 1 de** [plan.md](plan.md) · Contratos en [contracts/](contracts/) · Datos en
[data-model.md](data-model.md)

Cada sección prueba una historia de la [especificación](spec.md) con un resultado que se puede
comprobar. No hace falta la IA real: en local va el redactor falso y el almacén en disco, como exige
el principio VI. El generador de fondos falso solo está con `RENASER_FLYERS_FONDOS_IA=true`; sin
eso, el fondo está apagado, como en producción.

## Requisitos previos

- Estar en la rama `003-flyers-de-campana`.
- Arrancar el backend con el perfil `dev` y la consola con `npm --prefix crm-ui start`, después de
  `npm --prefix crm-ui install`, porque T001 añade `@fontsource/instrument-serif`.
- Para probar con la IA real: `agent-service` con `DEEPSEEK_API_KEY` y el backend con
  `RENASER_AGENTE_MODO=http`.
- Tener tres campañas, con fechas **futuras**, porque «todos los días» no anuncia los que ya
  terminaron:
  - **completa**: un día dentro de una o dos semanas, de 17:00 a 21:00, con sede;
  - **incompleta**: una con día pero sin sede;
  - **de varios días**: dos días con la misma sede y hora, y un tercero que ya pasó.
- Tener cuatro archivos: un JPEG de unos 3 MB, una foto pequeña (menos de 1080 px de lado
  corto), un PDF renombrado a `.jpg` y una imagen de más de 7 MB.

## 1. Generar con los datos de la campaña (historia 1)

| Paso | Resultado esperado |
|---|---|
| En la campaña completa, abrir «Flyer» y pulsar «Generar cuatro versiones» | Aparecen v1 a v4, con sus ángulos y diseños, y la v1 queda en uso. Los datos dicen la fecha del día con su nombre («sábado 17 de octubre»), «5:00 p. m.» y la sede, tal como están en la campaña |
| Repetir la misma petición, por ejemplo con un doble clic | Siguen siendo cuatro versiones y cuatro usos en el costo; el clic que llega mientras se genera da «ya se está generando» |
| Abrir «Flyer» en la campaña incompleta | No se puede generar y la pantalla dice «Para generar falta la sede en la campaña.». El agente no recibe ninguna petición |
| Generar en una campaña cuya información para el bot no tiene ningún caso | La versión de «El caso» sale con `sinCaso` y sin ningún testimonio ni cifra |
| Apagar el agente con `RENASER_AGENTE_MODO=http` y volver a generar | Aviso visible y la opción de escribir a mano. Nada falla en silencio |
| Mirar el costo de la campaña | Con el redactor falso, el uso sale como **desconocido**, nunca como 0 |

## 2. Foto y descarga (historia 2)

| Paso | Resultado esperado |
|---|---|
| Subir el JPEG de 3 MB | La foto aparece a sangre, bajo el velo |
| Cambiar el encuadre a la izquierda | El flyer se recompone sin volver a subir la foto: en la red no hay otro `PUT .../foto` |
| Subir el PDF renombrado | 415, con un mensaje que dice que es un PDF. La foto anterior no cambia |
| Subir una foto de menos de 1080 px de lado corto | Se sube, con un aviso de que puede verse borrosa |
| Subir la imagen de más de 7 MB | 413. La foto anterior no cambia |
| Descargar los tres formatos | `file` informa de PNG de 1080 × 1350, 1080 × 1080 y 1080 × 1920 |
| Repetir el registro de una descarga con el mismo `idPeticion`, por ejemplo reenviándolo desde las herramientas del navegador | 204, y en la auditoría sigue habiendo una sola `FLYER_DESCARGADO` para ese clic |
| Con la caché desactivada, bloquear las peticiones `*.woff2` en las herramientas del navegador, recargar y descargar | No se descarga, y se avisa de que la tipografía no cargó |

Que la historia deje libres los 250 px de arriba y de abajo lo comprueba la prueba de Vitest de la
plantilla, midiendo las cajas de texto. No hace falta medirlo a ojo.

## 3. Versiones y valoración (historia 3)

| Paso | Resultado esperado |
|---|---|
| Generar una vez | Cuatro versiones en el historial, con su ángulo, su diseño, su fecha y su costo |
| Marcar la v1 como «no sirve», con un motivo, y generar otra | La petición al agente lleva la v1 en `noSirve` y su titular en `anteriores` |
| Poner en uso la v2 y después la v1 | En cada momento hay una sola versión en uso, y ninguna se pierde |
| Marcar «no sirve» la versión en uso | Sale de uso y la campaña se queda sin versión en uso. «Poner en uso» queda desactivado en ella |

## 4. Corrección a mano (historia 4)

| Paso | Resultado esperado |
|---|---|
| Cambiar la bajada y guardar | Nace una versión de origen `PERSONA`; la anterior no cambia |
| Corregir una errata en la versión en uso | La corrección queda en uso en su lugar |
| Guardar sin cambiar nada | 422 «no cambia nada» y ninguna versión nueva |
| Escribir un titular de 46 caracteres | 422, con el campo `titular` marcado |
| Escribir en el pie el día siguiente al de la campaña, con su nombre y número («domingo 18») | Hallazgo `FECHA_FUERA_DEL_EVENTO`. Ponerla en uso o descargarla da 409 |
| Descartar el hallazgo sin motivo | 422 |
| Descartarlo con un motivo | La versión se desbloquea, y la auditoría registra `FLYER_HALLAZGO_DESCARTADO` con el actor y el motivo |
| Escribir «Escríbenos al 987 654 321» en el pie | Hallazgo `CONTACTO_EN_IMAGEN` |

## 5. Fondo sintético (historia 5)

| Paso | Resultado esperado |
|---|---|
| Con `RENASER_FLYERS_FONDOS_IA=false`, abrir el flyer | La opción de fondo dice que no está disponible; todo lo demás funciona |
| Con `RENASER_FLYERS_FONDOS_IA=true` y el generador falso, pedir un fondo | Aparece el degradado bajo el velo y se registra un uso `FONDO_FLYER` con costo nulo |
| Pedir otro fondo mientras se genera el primero | 409 «ya se está generando»; se paga una sola imagen |
| Subir una foto con el fondo puesto | Se ve la foto: la foto real tiene prioridad |
| Quitar el fondo sin foto | El flyer vuelve a texto completo |

## 6. Datos que cambian, varios días y campaña archivada

| Paso | Resultado esperado |
|---|---|
| Descargar, cambiar la hora del día a 18:00 y volver a abrir el flyer | Aviso de datos cambiados, y los datos ya dicen «6:00 p. m.» |
| Abrir el flyer de una campaña de dos días con sedes distintas | `diasNoCaben` y la propuesta de limitar los días |
| Abrir el flyer de la campaña de varios días | Los datos anuncian solo los dos días que vienen; el selector marca el pasado como terminado y deja elegirlo a mano |
| Con una versión que nombra uno de los días, limitar el flyer al otro | La versión gana un hallazgo nuevo; al volver a todos los días, se cierra solo, firmado por `sistema` |
| Poner como ponente «Ana 987 654 321» | 422: el nombre se pinta en la imagen y no puede llevar contactos |
| Limitar a un solo día | Los datos muestran solo ese día y su sede |
| Archivar la campaña | Todo queda de solo lectura, salvo descargar |

## 7. Cuatro versiones con su diseño (historia 6, ampliación del 07/10)

| Paso | Resultado esperado |
|---|---|
| En una campaña con un día completo y sin versiones, pulsar «Generar cuatro versiones» | Nacen v1 «El espejo» en editorial, v2 «Lo que recupera» en dorado, v3 «El caso» en claro y v4 «El espejo» en retrato; la primera sin hallazgos entra en uso; cuatro usos `TEXTO_FLYER` |
| Mirar la fila de miniaturas y tocar la dorada | Se abre grande, sin red, con la tarjeta de datos y el botón relleno |
| Tocar la del retrato, con foto y sin ella | Con foto, la foto en color en su columna a la izquierda y el panel negro a la derecha; sin foto, el panel a todo el ancho. El programa en su tarjeta y el botón en oro |
| Escribir el rol «Arquitecta de empresarios y creadores», 30 cupos y modalidad presencial | La tarjeta dorada los muestra; borrar los cupos quita su fila; la fecha, la hora y la sede siguen |
| Poner como rol «Ana 987 654 321» | 422: el rol se pinta en la imagen y no puede llevar contactos |
| Repetir la misma petición (mismo `idPeticion`) | 200 con las mismas cuatro; ningún uso nuevo |
| Apagar el agente con `RENASER_AGENTE_MODO=http` y generar | Fallan las cuatro: aviso visible y «Escribir a mano». Que falle solo una (se guardan las otras tres, el aviso dice cuál faltó y «Reintentar el que faltó» llama solo por ella) lo prueba `GeneracionFlyerIT`, con el redactor simulado |
| Descargar los tres formatos de la versión dorada y de la del retrato | PNG de 1080 × 1350, 1080 × 1080 y 1080 × 1920 con Playfair Display incrustada, idénticos a la vista previa |
| Abrir una versión de antes de la ampliación | Se ve en el diseño editorial |

## 8. Chat con el agente (historia 7, ampliación del 07/10)

| Paso | Resultado esperado |
|---|---|
| Sobre la versión en uso, escribir «haz el titular más corto» | Responde el agente y nace una versión nueva con el mismo ángulo y diseño, marcada «chat»; si sale sin hallazgos, queda en uso |
| Escribir «pon la fecha del domingo 27» | El agente explica que las fechas las pone la campaña y no crea versión (`NO_PERMITIDO`) |
| Escribir «¿qué te parece?» | Responde sin crear versión (`RESPUESTA`) |
| Recargar el flyer | La conversación sigue, con cada mensaje, su hora y «Abrir vN» en los que crearon una |
| Con el agente apagado, enviar un mensaje | Aviso visible, el texto se queda en el campo y se ofrece corregir a mano |
| Archivar la campaña | El chat se lee, pero no se escribe |

## Comandos

```bash
./mvnw verify
```

```bash
npm --prefix crm-ui test
```

```bash
cd agent-service && uv run pytest
```

```bash
file ~/Descargas/flyer-*.png
```
