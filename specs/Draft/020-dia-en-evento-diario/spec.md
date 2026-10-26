# Elegir el día al inscribirse en un evento diario

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

**Fecha:** 26/10/2026 · **Dueño:** Ricardo · **Depende de:** specs 018 y 019

## Objetivo

En un **evento diario** (por ejemplo 7 días seguidos) quien escribe «quiero ir el jueves» debe quedar inscrito en
**el jueves**, no en los siete días. Una sesión elegida es una inscripción de ese día, como hacen Eventbrite,
Meetup y Joinnus. Así los recordatorios, el QR y la entrada son solo de los días que la persona eligió.

## Contexto

- Comportamiento actual: con más de 2 días abiertos el bot ofrece un único botón «Acepto: todos». Quien pidió un
  día queda inscrito en todos y recibe recordatorios y QR de cada uno. Con 1 o 2 días hay botones por día.
- Procesos afectados: la oferta de inscripción del bot (`_ofrecer_inscripcion`), la validación del botón
  (`inscribir:{pid}` / `inscribir:{pid}:{dia}`) y la operación `ELEGIR_DIAS` del CRM (ya existe; no cambia).
- Referencias: spec 018 (pagos), spec 019 (bienvenida), `specs/001` (campañas con `campana_dia`).

## Alcance

- Incluye:
  1. **Detector de día** puro (texto + días abiertos + ahora, en America/Lima → día o nada), sin modelo. Reconoce
     días de semana (con y sin tilde), «hoy», «mañana», «pasado mañana», «el 30», «30/10», «30 de octubre»,
     «sábado 1».
  2. **Día nombrado:** con más de 2 días abiertos y un solo día coincidente, el consentimiento se muestra con los
     botones «Acepto: jue 30/10» y «Otro día» (este muestra la lista).
  3. **Sin día nombrado** (o ambiguo) y más de 2 días: **lista interactiva** (máx. 10 filas), una por día; elegir
     una fila es aceptar e inscribirse en ese día. La última fila, «Todos los días», es la opción explícita.
  4. **Sumar un día** después de inscribirse («también el viernes»): el bot ofrece un botón «Sumar vie 31/10» y,
     al pulsarlo, envía `ELEGIR_DIAS` con la unión de los días (sin perder los anteriores).
  5. Campaña restringida a días (`(c:…)`): la oferta muestra solo esos días **y el CRM inscribe solo en ellos**
     (hallazgo de la evaluación del 26/10: hoy se mostraban y se inscribían todos). «Todos» significa todos los de
     la campaña.
  6. **Cambiar de día** después de inscribirse («mejor el sábado», «solo el sábado»): el bot ofrece «Cambiar a sáb
     31/10» y deja únicamente ese día. Lo quitado deja de tener QR y recordatorios.
  7. La agenda sigue a los días en el CRM: al sumar un día estando confirmado se programan sus recordatorios y al
     quitar uno se cancelan los pendientes (evento `DiasDeAsistenteCambiados`).
- Queda fuera: paquetes o precios por día (se paga por evento o por campaña); quitar un día sin elegir otro (se cambia a otro día);
  cambios de precio.

## Comportamiento esperado

1. Con 1 o 2 días abiertos nada cambia (botones de hoy).
2. Con más de 2 días, el cuerpo muestra el consentimiento (≤ 1024 caracteres; si no cabe, deriva a una persona
   como hoy) y la aceptación es pulsar el botón o la fila. El modelo nunca elige la acción.
3. Si la persona nombró dos días o un día que no existe, se muestra la lista (no se adivina).
4. Con más de 9 días abiertos la lista muestra los primeros 9 y «Todos los días».
5. Pagar o confirmar sigue siendo por inscripción: sumar un día no genera otro cobro, y la bienvenida (019) sale
   una sola vez. Recordatorios, QR y entrada son solo de los días elegidos.

## Referencia visual

No aplica (mensajes interactivos de WhatsApp).

## Criterios de aceptación (todos con evento de pago y gratuito)

- AC-01: Dado un evento diario de 7 días abiertos, cuando la persona escribe «quiero ir el jueves», entonces ve el
  consentimiento con «Acepto: jue dd/mm» y «Otro día», y al aceptar queda inscrita solo en el jueves.
- AC-02: Dado el mismo evento, cuando no nombra día, entonces recibe una lista con un día por fila y «Todos los
  días»; elegir «sáb» la inscribe solo en el sábado.
- AC-03: Dada la lista, cuando elige «Todos los días», entonces queda inscrita en los 7 días.
- AC-04: Dados «mañana», «hoy», «pasado mañana», «el 30», «30/10» y «sábado 1», cuando coinciden con exactamente un
  día abierto, entonces se propone ese día; si no existe o hay dos días nombrados, se muestra la lista.
- AC-05: Dada una inscripción de un día, cuando escribe «también el viernes», entonces se le ofrece «Sumar vie
  dd/mm» y, al pulsarlo, queda inscrita en jueves y viernes.
- AC-06: Dado un evento de pago, cuando suma un día tras pagar, entonces no hay un segundo cobro y solo recibe
  recordatorios y QR de los días elegidos.
- AC-07: Dada una persona que llega por el enlace `(c:…)` de una campaña limitada a un día, entonces se le ofrece
  solo ese día y queda inscrita solo en él (CRM incluido); con varias, la lista solo trae esos.
- AC-08: Dado un evento de 1 o 2 días, entonces la oferta es la de hoy.
- AC-09: Dado un consentimiento que no cabe en 1024 caracteres, entonces deriva a una persona, igual que hoy.
- AC-10: Dada la bienvenida de la spec 019, cuando suma un día, entonces no se envía de nuevo.
- AC-11: Dada una inscripción, cuando escribe «mejor solo el sábado», entonces se le ofrece «Cambiar a sáb dd/mm» y,
  al pulsarlo, queda solo en el sábado, sin entrada ni recordatorios de los otros días y sin otro cobro.
- AC-12: Dada una persona confirmada, cuando suma un día, entonces el CRM programa los recordatorios de ese día.
- AC-13: Dado «quiero ir el jueves», luego el bot pide el nombre y la persona lo da, entonces la oferta propone el
  jueves. Se leen los textos de la persona desde la última oferta o resultado de inscripción, de las últimas
  24 h; entre dos días distintos vale el más reciente y, si es dudoso, sale la lista.
- AC-14: Dado un menú de varios eventos, cuando la persona había dicho un día y elige un evento que lo tiene
  abierto, entonces se propone ese día directo.
- AC-15: Dada una campaña limitada a días, entonces sumar o cambiar de día solo admite los de esa campaña.

## Casos límite y errores

- «mañana» como parte del día («por la mañana») no cuenta como fecha.
- Un día de semana que se repite entre los días abiertos (evento de 14 días) es ambiguo: lista.
- Un día que ya cerró su registro no se ofrece.
- Doble envío del botón: la idempotencia de la operación existente lo cubre.

## Datos y compatibilidad

- No se guarda nada nuevo; los ids de botón existentes (`inscribir:{pid}`, `inscribir:{pid}:{dia}`,
  `dias:{registro}:{ids}`) se reutilizan. Se agrega `evento:{pid}:lista` para «Otro día».
- Las inscripciones existentes no cambian.

## Verificación

- Datos de prueba: evento diario de 7 días, de pago y gratuito.
- E2E repetible: `conversation-service/tools/probar_integracion_crm.py` (bot↔CRM por HTTP).
- Resultado que quiero comprobar personalmente: pedir «el jueves» en un evento diario y ver un solo día.

## Decisiones

- 26/10/2026 (Ricardo): una sesión elegida = una inscripción de ese día; el atajo de día nombrado y la lista para
  el resto. Se paga por evento o por campaña; no hay paquete.
- 26/10/2026: el detector no usa el modelo; el texto de la persona solo propone, el botón o fila es la aceptación.
- 26/10/2026 (Ricardo), tras la evaluación con DeepSeek (casos D2 y D5): si la persona llega por el enlace de una
  campaña limitada a días y **nombra otro día abierto** del evento, **gana lo que dice la persona**: se inscribe ese
  día y la campaña sigue siendo su origen (métricas y cobro). Sin día nombrado, la oferta sigue limitada a los días
  de la campaña. Se implementa en la spec 021; descartadas «avisar y que elija» y «solo los días de la campaña».

## Dependencias y dudas

- Requiere: specs 018 y 019.
- Sin dudas abiertas.
