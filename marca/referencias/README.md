# Referencias de la cliente

Las páginas actuales de Renaser, todas hechas en systeme.io sobre `escuelarenaser.com`. Se
capturaron el 06/10/2026 a 390 px de ancho. Cada carpeta trae los mosaicos de la página
completa (`mosaico-*.jpg`) y una `ficha.json` con sus títulos, campos, botones, tipografías,
colores, eventos del Pixel y texto.

**Son de la marca:** el agente puede retomar su tono, su estructura y sus frases. Las fotos se
suben aparte, en su versión original; nunca se enlazan desde systeme.

| Evento | Landing larga | Landing corta / registro | Cuestionario | Gracias |
|---|---|---|---|---|
| Sistema de Alto Rendimiento | `sistemadealtorendimientorenaser` | `eventoaqp` (formulario corto) | `confirmacioncusco` (8 pasos) | — |
| Renaser Experience (julio) | `renaserexperiencejulioaqp` (formulario largo integrado) | `experiencejulioaqp` (entradas Niubiz + grupo de WhatsApp) | — | — |
| Alquimia para Crear Riqueza | `alquimiayriqueza` | `alquimiaaqp` (formulario con preguntas) | `alquimiaforms` (filtro) | `alquimiagracias` |
| Alquimia (entrada) | — | — | `tuentradaalquimia` (confirmar y descargar la entrada) | — |

## Lo que se repite

- **Por evento hay una landing larga** (carta de venta: problema, "para ti si / no es para ti
  si", método, ponente, galería, video, testimonios, cifras) **y otra corta** que va directo
  al registro.
- **Estilo:** fondo oscuro con un acento brillante, que cambia por evento: azul eléctrico
  (Alquimia, Experience), verde lima (Alto Rendimiento) o crema con dorado (Alquimia corta).
  - Títulos grandes y en negrita. Etiquetas pequeñas en mayúsculas espaciadas.
  - Tarjetas redondeadas con borde suave y botones con brillo.
  - Fotos de eventos en tarjetas con una etiqueta encima ("Comunidad en vivo").
- **Tono:** directo y confrontador, con frases cortas. Por ejemplo: "Esto no es otra terapia.
  No es motivación.", "RENASER vende VERDAD.", "Este evento no es para ti si…".
- **El cuestionario funciona como filtro:** "Este formulario no es solo un registro, es un
  filtro."
  - Va por pasos ("Paso 1 de 8"): datos → cómo te enteraste → situación → qué quiere
    multiplicar → qué probó antes → disposición a invertir → autorización de imagen →
    compromiso.
  - Algunas respuestas descartan ("No autorizo, por lo tanto no asistiré").
  - Hay una palabra de confirmación ("Escribe CONTESTARÉ").
- **Ponentes:** Kelin Merma ("Consultora empresarial · Arquitecta de empresarios y creadores",
  cofundadora) y Darren Supa ("El Alquimista").
- **Cobro:** entradas General y VIP con link de pago de Niubiz, y "Consultar por WhatsApp".
- **WhatsApp:** el destino principal después del registro es un **grupo**
  (`chat.whatsapp.com`), no un número.
- **Después del evento:** la página se queda con "Este encuentro ya se realizó" y el botón
  "Avísame de la próxima fecha".
- **Pixel:** hay dos en uso, `778440021931735` y `1556298582507183`.
  - Eventos estándar: `PageView`, `ViewContent` y, en la página de gracias, `Lead` y
    `CompleteRegistration`.
  - Eventos personalizados con prefijo por campaña: `Alquimia_Larga_Info_View`,
    `Alquimia_Larga_Formulario_Iniciado` y `Alquimia_Larga_Lead`.
- **Datos que no cuadran entre páginas:** "+12 años / +30000 personas" frente a "+11 años /
  +20,000 personas". Las cifras tienen que salir de un dato aprobado, nunca de la IA.
