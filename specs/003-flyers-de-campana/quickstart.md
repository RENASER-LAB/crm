# Quickstart: validar los flyers de punta a punta en local

**Fase 1 de** [plan.md](plan.md) · Contratos en [contracts/](contracts/) · Datos en
[data-model.md](data-model.md)

Cada sección prueba una historia de la [especificación](spec.md) con un resultado que se puede
comprobar. No hace falta la IA real: el perfil `dev` trae un redactor falso, un generador de fondos
falso y el almacén en disco, como exige el principio VI.

## Requisitos previos

- Estar en la rama `003-flyers-de-campana`.
- Arrancar el backend con el perfil `dev` y la consola con `npm --prefix crm-ui start`, después de
  `npm --prefix crm-ui install`, porque T001 añade `@fontsource/instrument-serif`.
- Para probar con la IA real: `agent-service` con `DEEPSEEK_API_KEY` y el backend con
  `RENASER_AGENTE_MODO=http`.
- Tener dos campañas:
  - **completa**: «Sistema de Alto Rendimiento · Sáb 26», un día, el 26/09 de 17:00 a 21:00, con
    sede;
  - **incompleta**: una con día pero sin sede.
- Tener tres archivos: un JPEG de unos 3 MB, un PDF renombrado a `.jpg` y una imagen de más de
  7 MB.

## 1. Generar con los datos de la campaña (historia 1)

| Paso | Resultado esperado |
|---|---|
| En la campaña completa, abrir «Flyer», elegir «El espejo» y pulsar «Generar» | Aparece la v1. Los datos dicen «sábado 26 de septiembre», «5:00 p. m.» y la sede, tal como están en la campaña |
| Repetir la misma petición, por ejemplo con un doble clic | Sigue habiendo una sola v1 y un solo uso en el costo |
| Abrir «Flyer» en la campaña incompleta | No se puede generar y la pantalla dice «Falta: sede». El agente no recibe ninguna petición |
| Generar con «El caso» en una campaña cuya información para el bot no tiene ningún caso | La versión sale con `sinCaso` y sin ningún testimonio ni cifra |
| Apagar el agente con `RENASER_AGENTE_MODO=http` y volver a generar | Aviso visible y la opción de escribir a mano. Nada falla en silencio |
| Mirar el costo de la campaña | Con el redactor falso, el uso sale como **desconocido**, nunca como 0 |

## 2. Foto y descarga (historia 2)

| Paso | Resultado esperado |
|---|---|
| Subir el JPEG de 3 MB | La foto aparece a sangre, bajo el velo |
| Cambiar el encuadre a la izquierda | El flyer se recompone sin volver a subir la foto: en la red no hay otro `PUT .../foto` |
| Subir el PDF renombrado | 415, con un mensaje que lo explica. La foto anterior no cambia |
| Subir la imagen de más de 7 MB | 413. La foto anterior no cambia |
| Descargar los tres formatos | `file` informa de PNG de 1080 × 1350, 1080 × 1080 y 1080 × 1920 |
| Con la caché desactivada, bloquear las peticiones `*.woff2` en las herramientas del navegador, recargar y descargar | No se descarga, y se avisa de que la tipografía no cargó |

Que la historia deje libres los 250 px de arriba y de abajo lo comprueba la prueba de Vitest de la
plantilla, midiendo las cajas de texto. No hace falta medirlo a ojo.

## 3. Versiones y valoración (historia 3)

| Paso | Resultado esperado |
|---|---|
| Generar una versión con cada ángulo | Tres versiones en el historial, con ángulo, fecha y costo |
| Marcar la v1 como «no sirve», con un motivo, y generar otra | La petición al agente lleva la v1 en `noSirve` y su titular en `anteriores` |
| Poner en uso la v2 y después la v1 | En cada momento hay una sola versión en uso, y ninguna se pierde |

## 4. Corrección a mano (historia 4)

| Paso | Resultado esperado |
|---|---|
| Cambiar la bajada y guardar | Nace una versión de origen `PERSONA`; la anterior no cambia |
| Escribir «domingo 27» en el pie | Hallazgo `FECHA_FUERA_DEL_EVENTO`. Ponerla en uso o descargarla da 409 |
| Descartar el hallazgo sin motivo | 422 |
| Descartarlo con un motivo | La versión se desbloquea, y la auditoría registra `FLYER_HALLAZGO_DESCARTADO` con el actor y el motivo |
| Escribir «Escríbenos al 987 654 321» en el pie | Hallazgo `CONTACTO_EN_IMAGEN` |

## 5. Fondo sintético (historia 5)

| Paso | Resultado esperado |
|---|---|
| Con `RENASER_FLYERS_FONDOS_IA=false`, abrir el flyer | La opción de fondo dice que no está disponible; todo lo demás funciona |
| Con `RENASER_FLYERS_FONDOS_IA=true` y el generador falso, pedir un fondo | Aparece el degradado bajo el velo y se registra un uso `FONDO_FLYER` con costo nulo |
| Subir una foto con el fondo puesto | Se ve la foto: la foto real tiene prioridad |
| Quitar el fondo sin foto | El flyer vuelve a texto completo |

## 6. Datos que cambian, varios días y campaña archivada

| Paso | Resultado esperado |
|---|---|
| Descargar, cambiar la hora del día a 18:00 y volver a abrir el flyer | Aviso de datos cambiados, y los datos ya dicen «6:00 p. m.» |
| Abrir el flyer de una campaña de dos días con sedes distintas | `diasNoCaben` y la propuesta de limitar los días |
| Limitar a un solo día | Los datos muestran solo ese día y su sede |
| Archivar la campaña | Todo queda de solo lectura, salvo descargar |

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
