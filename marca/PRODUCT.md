# Product

<!-- impeccable:product-schema 1 -->
<!-- Contexto de producto para la skill de diseño (impeccable) y para el agente diseñador. Los
     encabezados van en inglés porque la skill los lee como esquema; el contenido, en español. -->

## Platform

web

## Users

- **Quien llega a la landing:** empresarios, líderes, emprendedores y creadores del Perú (sobre todo
  Arequipa y Cusco) que buscan crecer en su vida y en su negocio. Llegan desde anuncios de Meta, casi
  siempre en el celular y con poco tiempo. Deciden en la primera pantalla si siguen bajando.
- **El equipo de Renaser:** arma cada evento desde el panel, sin saber de código. Necesita páginas
  listas para publicar, sin retoques.

## Product Purpose

Las páginas de cada evento presencial de Renaser: la landing larga (carta de venta), una versión
corta que va directo al registro, el cuestionario por pasos y la página de gracias. Se entregan como
HTML estático. El éxito es que la persona correcta se registre: el Pixel de Meta mide `Lead` y
`CompleteRegistration`, y el cuestionario filtra quién entra cuando el evento lo pide.

## Positioning

Renaser (cofundadora: Kelin Merma, "Consultora empresarial · Arquitecta de empresarios y creadores")
acompaña a mirar la vida y el negocio como un solo sistema. No vende motivación ni terapia:
"RENASER vende VERDAD". Sus eventos son presenciales, con cupos y, a veces, con filtro.

## Operating Context

- El tráfico viene de anuncios de Meta: el diseño se juzga a 390 px de ancho.
- Después del registro, el destino principal es un grupo de WhatsApp (`chat.whatsapp.com`).
- Las entradas de pago van con link de Niubiz o con "Consultar por WhatsApp".
- Cuando el evento pasa, la página queda con "Este encuentro ya se realizó" y "Avísame de la
  próxima fecha".
- Las páginas viejas de la marca están en systeme.io (`escuelarenaser.com`); sus capturas están en
  `marca/referencias/`.

## Capabilities and Constraints

- Las fechas, horas, lugares, cupos, precios, ponentes, cifras y testimonios salen de `evento.json`
  y de `marca.json`, y se muestran solo con los componentes del kit (`contratos/KIT.md`). Nadie los
  escribe a mano ni los inventa.
- Peso al cargar: la landing como mucho 1,5 MB; el cuestionario y gracias, 500 KB.
- Solo se piden recursos a Meta, Google Fonts y Google Maps.
- Español del Perú, con tildes.

## Brand Commitments

- **Tono:** directo y confrontador, con frases cortas y una idea por línea. Cálido, sin promesas
  exageradas. Ejemplos de la marca: "Esto no es otra terapia. No es motivación.", "Este evento no es
  para ti si buscas fórmulas mágicas.", "Este formulario no es solo un registro, es un filtro."
- **Estructura que se repite:** problema, "es para ti si / no es para ti si", qué vas a vivir,
  quién lo dirige, comunidad en vivo, registro.
- **Ponente principal:** Kelin Merma.

## Evidence on Hand

- Fotos de Kelin Merma: `marca/fotos/kelin/` (autorizó fotos con IA).
- Cifras y testimonios: están en `marca.json`, pero hoy ninguno está aprobado, así que no se usan.
  No se inventan cifras, testimonios, logros ni premios.
- El texto de privacidad todavía es un borrador.

## Product Principles

1. **La verdad antes que la promesa:** se dice lo que el evento es y para quién no es.
2. **Primero el celular:** el nombre, la fecha, la ciudad y el botón de registro se ven sin bajar.
3. **Los datos son sagrados:** salen del kit, nunca del diseño.
4. **Un evento, una identidad:** cada evento tiene su propio mundo visual dentro de la marca.
5. **El registro es parte de la experiencia:** se siente parte de la landing y no distrae.

## Accessibility & Inclusion

Texto con contraste de 4,5:1 como mínimo, `alt` en todas las imágenes, un solo `h1` por página,
`lang="es"` y una versión quieta con `prefers-reduced-motion`.
