# 049 · Ver en el chat la plantilla que se mandó

Estado: borrador · pedido de Ricardo del 12/12/2026: «me gustaría que en el chat se pueda ver la plantilla que mandamos».

## Contexto

- Hoy el chat de la consola solo dice «Plantilla: Recordatorio evento». Quien atiende no sabe qué leyó la persona.
- El mensaje guardado en el bot trae el nombre de la plantilla, su idioma y los datos con que salió (`variables`).
- El CRM guarda el texto y los botones de cada plantilla (`plantilla_whatsapp`, V19 y V62). En producción, todas las que ya se
  mandaron tienen su texto guardado.

## Alcance

- **Incluye:** en el chat de la bandeja, el texto completo con los datos de la persona, los botones y el nombre de la plantilla.
  Vale también para los mensajes que ya se mandaron.
- **Queda fuera:** cambios en el bot o en la base, la imagen de la cabecera y la pestaña «Historial».

## Requisitos

- **FR-001.** `GET /api/bandeja/conversaciones/{id}/mensajes` agrega a cada mensaje de plantilla
  `plantilla: { texto, botones, cabecera }`. El resto de la respuesta del bot pasa igual.
- **FR-002.** Cada `{{clave}}` se cambia por su dato. Si falta el dato, la marca se queda como está: no se inventa nada.
- **FR-003.** El texto es el de la cuenta de WhatsApp de esa conversación. Si la cuenta no se conoce, solo se usa cuando el mismo
  nombre e idioma tiene un único texto.
- **FR-004.** Si no hay texto guardado, o falla su lectura, el chat sigue funcionando y dice «Plantilla: <nombre>», como hoy.
- **FR-005.** La consola muestra el nombre de la plantilla como etiqueta, el texto con sus saltos de línea y los botones debajo.

## Límite conocido

Se muestra el texto que la plantilla tiene guardado hoy. Si alguien la edita en Meta después de mandarla, se verá el texto nuevo.

## Criterios de aceptación

- **AC-01.** Un recordatorio (evento de pago o gratuito) se lee completo, con el nombre y los datos de la persona.
- **AC-02.** Una invitación muestra sus botones.
- **AC-03.** Una plantilla sin texto guardado muestra su nombre y el chat no se rompe.
- **AC-04.** Dos números con la misma plantilla y textos distintos muestran cada uno el suyo.
