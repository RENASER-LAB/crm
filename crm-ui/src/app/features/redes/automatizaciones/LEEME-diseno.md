# Decisiones de diseño: Redes ▸ Automatizaciones (spec 014, T035)

Pasada hecha con `emil-design-eng`, `design-taste-frontend` y `redesign-existing-projects` sobre `redes-page.ts` y
la Bandeja. Marco: **no se rehace la identidad** (azul de la spec 004, componentes `shared/ui`, reglas R13 de la
spec 011). Se mejora dentro de ella. Quien usa esto es una persona de 40 años sin perfil técnico, en una laptop de
1366 px, varias veces al día.

## 1. Qué se anima (frecuencia, Emil)

| Gesto | Frecuencia | Decisión |
|---|---|---|
| Cambiar de sub-sección (Cuentas, Reglas, Registro…), elegir filtro, abrir una fila del Registro | decenas al día | **Sin animación.** Cambia al instante. |
| Encender/apagar una cuenta | varias al día | El interruptor se mueve 120 ms (`transform`) y el texto cambia al instante a «Encendiendo…»/«Apagando…». Sin confirmación: se deshace con el mismo toque. |
| Botones y filas pulsables | siempre | Heredan `:active scale(.97)` del `styles.scss`. No se redefine. |
| Abrir el editor de la regla | ocasional | El panel lateral entra con `opacity` + `translateX(8px)`, 200 ms `--ease-out`; nunca desde `scale(0)`. |
| Resultado del simulador | ocasional | Las líneas aparecen con `opacity`, 150 ms. Sin escalonado: son 3 a 5 líneas. |
| Guardado / error | ocasional | Aviso en línea con `opacity`, 150 ms. Nunca `alert()` ni `confirm()`. |
| Barras del embudo | raro | Ya traen su transición de `width` en `app-grafico-barras`; no se añade nada. |

Siempre: solo `transform` y `opacity`, nunca `transition: all`, `prefers-reduced-motion` conserva opacidad y quita
desplazamientos, hover solo con `(hover: hover) and (pointer: fine)`.

## 2. Contra los patrones genéricos (taste / redesign)

- **Nada de tres tarjetas iguales en fila** para las cuentas: es una lista de filas anchas (usuario, estado,
  interruptor) porque se compara y se actúa, no se admira.
- **Un solo acento (el azul de la 004).** Los estados usan los tonos que ya existen (`ok`, `aviso`, `mal`, `info`) y
  **siempre con texto**: «Funciona», «Apagada», «Pide volver a conectarla», nunca solo color ni solo un punto.
- **Sin modales para editar**: el editor de reglas es un panel lateral en la misma página; los avisos van en línea.
- **Cada pantalla tiene su estado vacío con una acción** («Todavía no hay reglas. Crea la primera») y su estado de
  carga con palabras («Cargando reglas…»), no un círculo girando.
- **Errores en llano**, sin «Oops» ni signos de exclamación; qué pasó y qué hacer.
- Cifras con `tabular-nums`; títulos en una sola línea con «…» y el texto completo en `title`.
- Se evita lo de moda que aquí estorbaría: cristal, brillos, degradados, tarjetas dentro de tarjetas.

## 3. Palabras (lenguaje llano)

| En el sistema | En pantalla |
|---|---|
| Cuenta `ACTIVA` | «Funciona» |
| `PAUSADA` | «Apagada» |
| `LIMITADA` | «Descansando» (llegó a su tope por hora; dice a qué hora sigue) |
| `REQUIERE_RECONEXION` | «Pide volver a conectarla» |
| `PALABRA_EXACTA` / `CONTIENE` / `FRASE` | «La palabra sola» / «Que la contenga» / «La frase completa» |
| DM, webhook, token | «mensaje privado», «aviso de Instagram», «permiso» |
| `INCIERTA` | «No sabemos si salió» |

## 4. Reglas de interacción aplicadas (R13)

Botones y campos ≥ 40 px (44 px en táctil, lo pone `styles.scss`), filas ≥ 48 px, texto ≥ 15 px, sin
desplazamiento lateral a 1366 px, foco visible, confirmaciones en línea solo para lo que no se deshace (desconectar
una cuenta, borrar una regla).

## 5. Bandeja

El chip de red va **dentro de la fila existente**, junto al estado: icono de la red + «Instagram · @usuario». Es
parte de la fila, no una columna nueva. «Vino de» es una nota en el encabezado del hilo (comentario, publicación y
regla), no una tarjeta flotante. El filtro «Red» es un `select` más en el encabezado de la lista, no un chip por red.
Con la ventana de 24 h cerrada en Instagram/Messenger no hay plantillas: se explica en llano y no se ofrece el
campo de escribir.

## 6. Pasada final contra lo construido (T054)

Revisada con capturas reales a 1366 px (carpeta `scratchpad/e2e-redes`). Ajustes aplicados:

- Las sub-secciones (Cuentas, Reglas, Registro, Salud, Embudo, Enlace y QR) eran otra fila de pestañas dentro de las
  pestañas de Redes: las dos filas se pisaban (texto de la activa invisible). Pasaron a **botones de filtro** como los
  de la Bandeja, con `aria-pressed`.
- Nombres de clase propios que chocaban con los tonos de `app-etiqueta` (`.aviso`): renombrados a `.mensaje`; antes la
  etiqueta «Descansando» salía el doble de grande.
- `.sr-only` es local de cada componente (el global no llega a los hijos): el filtro «Red» ya no muestra su rótulo duplicado.
- El editor de reglas no se desborda en el panel lateral (`min-width: 0`, campos al 100 %).
- En la Bandeja, una conversación de red sin nombre ya no se titula «+77»: dice «Persona de Instagram» y «Sin teléfono
  todavía».
- Estados de salud y de cuenta siempre con texto; ningún dato ausente se pinta como cero («—»).
- Sin animación en lo que se usa decenas de veces al día; la única entrada animada es el panel de la regla (opacidad +
  8 px, 200 ms, y solo opacidad con movimiento reducido).
