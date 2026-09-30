# Contrato de texto: enlace de WhatsApp de campaña

Hay dos contratos de texto en el primer mensaje. Uno ya existe y no cambia; el otro es nuevo.

| | Existente (no se toca) | Nuevo |
|---|---|---|
| Ejemplo | `Hola, quiero mi entrada (renaser-riqueza-16)` | `Hola, quiero info de Riqueza (c:7k2m9qxa)` |
| Patrón | `\(([a-z0-9]+(?:-[a-z0-9]+)*)\)` | `\(c:([0-9a-hjkmnp-tv-z]{8})\)`, sin distinguir mayúsculas |
| Quién lo atiende | `InscripcionPorWhatsApp` (si `evento.inscripcion_whatsapp`) | `EntradaPorCampana`, **después** del anterior y **antes** de `MenuDelBot` |
| Efecto | entrega + `CONFIRMADO` o mini formulario | entra en la ruta de la campaña (o en la tarjeta del evento o del día si la ruta está apagada) y anota el origen |

Reglas:

- El saludo es libre y editable (`saludo_wa`). Solo el sufijo `(c:<código>)` es contrato.
- El `:` garantiza que el patrón de slug nunca capture un código, y un slug nunca contiene `c:`.
- Un código de variante archivada sigue funcionando (nunca se pierde un contacto) y se anota como
  «desde archivada».
- Un código desconocido se trata como un mensaje sin código (FR-026).
- Con `renaser.campanas.bot=false`, el texto nuevo cae en el flujo de siempre (menú o respuesta
  general).

Tests de contrato que tienen que existir: `ContratoTextoBotTest`, con los dos textos, un texto con
ambos sufijos (gana el slug, que va primero), el código en mayúsculas y un código desconocido.
