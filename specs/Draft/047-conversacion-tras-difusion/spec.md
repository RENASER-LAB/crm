# 047 · La conversación después de la difusión (bugs vistos en producción el 10/12/2026)

Estado: borrador · tipo bug · pedido de Ricardo: «revisa los mensajes que está teniendo el bot y arregla las diferencias».

## Qué se vio

Fuente: las 16 conversaciones que respondieron a la difusión de la masterclass del 10/12. Era un evento virtual y gratuito de 2 días, enviado por el número 930.

| # | Qué pasó | Personas |
|---|---|---|
| B1 | Al tocar «Unirme al grupo», el bot pide el nombre con formato («Escríbelo así: Me llamo Nombre Apellido»), aunque ya lo conoce por la lista o por el perfil. Quienes se quedaron ahí no recibieron el enlace. | 5 abandonaron |
| B2 | Si la persona escribe un solo nombre («Lali»), no lo acepta y repite la misma pregunta palabra por palabra. | 1 |
| B3 | Responde «Recibí tu solicitud. Está pendiente de la confirmación del CRM.»: un texto técnico. | 8 |
| B4 | El evento es virtual, pero le llegan entradas con QR («Muéstrala en la puerta»), una por día, y se reemiten («la anterior ya no es válida»). El aviso dice «Te llega la entrada de cada día la víspera». | 8 |
| B5 | Ante «¿Es presencial?» o «¿Dónde será?» responde «Lugar: Online (…). Fechas: 2026-12-10 de 19:00 a 21:00 en Online (…); 2026-12-11 …», con fechas ISO y el lugar repetido. | 2 |

## Comportamiento esperado

Textos cortos y con emoji (pedido de Ricardo).

- **B1.** Si el bot conoce el nombre (por la difusión o el perfil de WhatsApp), pregunta «¿Te inscribo como {nombre}? 🙌» con los botones «Sí» y «Otro nombre». «Sí» sigue la inscripción con ese nombre. Si no lo conoce, pregunta «¿Cómo te llamas? 🙌», sin pedir formato.
- **B2.** Acepta cualquier nombre razonable, de una o varias palabras, con o sin «Me llamo», «Soy» o «Mi nombre es». Nunca repite la misma pregunta textual. Si de verdad no entiende, la reformula una vez.
- **B3.** No dice «CRM» ni «pendiente de confirmación». Si la confirmación tarda, dice «Un momento ⏳ estoy reservando tu lugar». Si llega enseguida, no se manda texto intermedio.
- **B4.** En una campaña VIRTUAL:
  - no se programan ni envían entradas con QR, ni la plantilla `entrada_evento`, ni reemisiones;
  - el aviso de inscripción dice «¡Listo, {nombre}! ✅ Tu lugar quedó reservado. El enlace para entrar lo compartimos en el grupo 👇», seguido del enlace del grupo como hoy.

  En las campañas presenciales o mixtas, el QR sigue igual.
- **B5.** La respuesta de lugar y fechas se escribe en palabras y una sola vez:
  - virtual: «💻 Es virtual: el enlace se comparte en el grupo de WhatsApp. 📅 Jueves 10 y viernes 11 de diciembre, de 7:00 a 9:00 p. m. (hora Perú).»;
  - presencial: «📍 {sede, dirección}. 📅 …».

## Criterios de aceptación

- **AC-01.** Con una persona de una difusión, con nombre en la lista, que toca «Unirme al grupo», el bot pregunta «¿Te inscribo como Ana? 🙌» y, con «Sí», la inscribe sin pedir el nombre.
- **AC-02.** Si a «¿Cómo te llamas? 🙌» la persona responde «Lali», queda inscrita como Lali.
- **AC-03.** Ningún texto que llegue a la persona contiene «CRM».
- **AC-04.** Al inscribirse en una campaña VIRTUAL, no se envía ni se programa ninguna entrada con QR. En una PRESENCIAL sí, como hoy.
- **AC-05.** Al preguntar «¿Dónde será?» en una campaña virtual de 2 días, la respuesta no tiene fechas en formato ISO, no repite «Online» y dice «Es virtual».
- **AC-06.** Se prueba con un evento gratuito y uno de pago (regla del dueño).
