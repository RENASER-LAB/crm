---
name: Renaser · eventos presenciales
description: El piso visual de la marca. Cada evento define su propio mundo en tema.css encima de esto.
colors:
  fondo: "#060b18"
  superficie: "#0e1830"
  borde: "#22345a"
  texto: "#f2f6ff"
  texto-suave: "#a9b6d3"
  acento: "#4fb3ff"
  acento-texto: "#03132b"
  whatsapp: "#25d366"
  error: "#ff7a7a"
  exito: "#41d18e"
typography:
  titulos:
    fontFamily: "ui-sans-serif, system-ui, sans-serif"
    fontSize: "clamp(2.4rem, 9vw, 5rem)"
    fontWeight: 800
    lineHeight: 1
  etiqueta:
    fontFamily: "ui-sans-serif, system-ui, sans-serif"
    fontSize: "0.75rem"
    fontWeight: 700
    letterSpacing: "0.2em"
  texto:
    fontFamily: "ui-sans-serif, system-ui, sans-serif"
    fontSize: "1rem"
    fontWeight: 400
    lineHeight: 1.5
rounded:
  tarjeta: "16px"
  boton: "999px"
spacing:
  ancho: "1120px"
  boton-alto: "48px"
components:
  boton-registro:
    backgroundColor: "{colors.acento}"
    textColor: "{colors.acento-texto}"
    rounded: "{rounded.boton}"
    height: "{spacing.boton-alto}"
  tarjeta:
    backgroundColor: "{colors.superficie}"
    rounded: "{rounded.tarjeta}"
---

<!-- Sistema visual para la skill de diseño (impeccable) y el agente diseñador. Los tokens son los
     valores por defecto del kit (sitio/src/kit/marca.css); cada evento los redefine en su tema.css. -->

## Overview

Renaser no tiene un solo look: tiene un piso que se reconoce en todos sus eventos y un mundo visual
nuevo para cada uno. El piso es oscuro, con un solo acento brillante, títulos grandes y etiquetas
pequeñas en mayúsculas espaciadas. Encima, cada evento elige su acento, sus tipografías y su
composición, y no repite el del evento anterior. Si el equipo eligió un molde ("Que se parezca a
esta"), el molde manda sobre este archivo, salvo en el tono y en los datos.

Eventos anteriores, para no repetirlos: Alquimia y Experience (azul eléctrico), Alto Rendimiento
(verde lima en systeme; índigo con el molde de 2026), Crea tu reino (negro casi puro con degradado
naranja a rojo).

## Colors

- **Fondo oscuro casi siempre:** casi negro o azul noche, con una superficie un poco más clara para
  las tarjetas y un borde suave. La única excepción de la marca fue la Alquimia corta (crema con
  dorado).
- **Un solo acento brillante por evento** (azul eléctrico, lima, índigo, naranja): va en
  el botón de registro, en las etiquetas y en uno o dos detalles. No compite con un segundo acento.
- El texto secundario se tiñe del fondo, nunca gris plano.
- Verde de WhatsApp solo para los botones de WhatsApp.
- Todo color sale de las variables `--rn-*` del tema; el kit no usa colores literales.

## Typography

- **Títulos grandes y en negrita** (o en el peso que pida el molde), con interlineado apretado y
  `text-wrap: balance`. El nombre del evento es lo más grande de la primera pantalla.
- **Etiquetas pequeñas en MAYÚSCULAS**, espaciadas entre 0,12 y 0,25 em, encima de cada título de
  sección ("EVENTO PRESENCIAL · AREQUIPA").
- Texto corrido de 16 px como mínimo en el celular, con 65 a 75 caracteres por línea en escritorio.
- Una o dos familias por evento. Si son de Google Fonts, van alojadas en `fuentes/` del evento o
  con `@import` al inicio de `tema.css`.

## Layout

- Primero el celular a 390 px; el escritorio empieza en 900 px. El ancho máximo es `--rn-ancho`.
- **Primera pantalla del celular:** el nombre del evento, la fecha, la ciudad y el botón de registro,
  sin bajar.
- Frases cortas, una idea por línea, con aire entre las secciones. Las listas "es para ti si / no es
  para ti si" van en bloques separados.

## Elevation & Depth

Profundidad suave: el botón de registro brilla con su propio acento (`--rn-sombra-boton`) y las
tarjetas se separan del fondo con un borde fino, más que con sombras grandes.

## Shapes

Tarjetas redondeadas (`--rn-radio`, alrededor de 16 px) y botones píldora (`--rn-radio-boton`). Un
molde puede cambiar los dos.

## Components

### Buttons

`BotonRegistro` es el llamado principal: fondo del acento, texto en mayúsculas, alto de 48 px como
mínimo y su brillo. Se repite en la portada, a mitad de la página y en el cierre. Los botones
secundarios van con borde y sin relleno.

### Cards / Containers

Tarjetas de superficie con borde suave para el método, las entradas y las fotos de la comunidad. Las
fotos de eventos llevan una etiqueta encima ("Comunidad en vivo").

### Inputs / Fields

El cuestionario es del kit: una columna, campos grandes y el botón "Siguiente" siempre a la vista. El
evento solo cambia sus colores y su cabecera.

## Do's and Don'ts

### Do:

- Variar el acento, las tipografías y la composición en cada evento.
- Dejar que el tono confrontador se lea en grande: una frase por línea.
- Usar las fotos reales de los ponentes y del público.

### Don't:

- Escribir a mano fechas, precios, cifras o testimonios: salen del kit.
- Usar fotos hechas con IA en la galería o como "eventos pasados".
- Poner más de un efecto pesado (WebGL, canvas, video de fondo), ni fuera de la portada.
- Usar un fondo claro como base de la landing sin que el evento o el molde lo pidan.
