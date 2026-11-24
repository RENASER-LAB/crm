# R5–R9 · Seguimiento a quien no responde (Sprint 1 del Encargo)

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

## Objetivo

Cumplir R5, R6, R7, R8 y R9 del «Encargo de desarrollo: Sales Machine en el CRM RENASER» (@Jadik, 22/11/2026), tal
como los pide Kelin. Un lead que no responde recibe un seguimiento fijo. El seguimiento se detiene si responde,
paga o pide no recibir mensajes. Nunca se duplica un mensaje. Siempre se respetan la ventana de 24 h, el horario y
los topes.

Lo pidió Ricardo el 24/11/2026: «procedemos, pero que esté como lo desea la licenciada».

## Reglas del Encargo que aplican (no se cambian)

- Nada se prueba en el número real ni con leads reales.
- Los textos de los flujos se editan desde el panel, no en el código.
- Quien pide no recibir mensajes no recibe ninguno más, nunca.
- Lo ambiguo se pregunta a Kelin por escrito antes de programarlo (sección «Preguntas para Kelin»).
- Un cambio por requisito, con su ID en el título.

## Definiciones del Encargo que usa esta spec

- **Responder:** que el lead envíe cualquier mensaje (texto, audio, imagen o botón).
- **Sin respuesta:** el lead no envió ningún mensaje desde el último mensaje que le enviamos.
- **Ventana de 24 h:** las 24 horas que siguen al último mensaje del lead. Dentro se puede enviar texto libre; fuera,
  solo plantillas aprobadas por Meta.

## Lo que ya existe y se reutiliza

- **Recorridos por campaña** (spec 012), editables en Evento → Campañas → «Conversación del bot». Cada paso ya tiene
  un campo `recordatorio` (de 2 a 72 h, con plantilla) que el CRM valida y el bot recibe, pero que nadie envía ni se
  ve en el editor.
- **Política de envío del bot:** ventana de 24 h, plantilla aprobada, baja, horario y topes (`calendario_contacto`).
  Ya cumple R7 y R8.
- **Envíos con clave única y cola con reintentos.** Ya cumple R9 para los envíos actuales.

## Requisitos

| ID | Requisito (Encargo) | Prueba de aceptación (Encargo, literal) |
|---|---|---|
| R5 | Seguimiento a quien no responde: mensajes a los 15 min, 3 h y 20 h; plantilla el día 2 y el día 4 | Lead de prueba que no responde recibe exactamente esos 5 mensajes en esos tiempos, ni uno más |
| R6 | El seguimiento se detiene si el lead responde, paga o pide no recibir mensajes | El lead responde después del primer mensaje → no recibe el de las 3 h |
| R7 | Fuera de la ventana de 24 h solo se envían plantillas aprobadas | Lead sin responder por 25 h → el sistema envía plantilla, nunca texto libre |
| R8 | Respeta el horario de contacto y los topes de Ajustes | Un mensaje programado a las 11 p. m. sale al día siguiente en el horario configurado |
| R9 | Nunca se envía el mismo paso dos veces | Reiniciar el servidor a mitad de un flujo → ningún mensaje se duplica |

## Comportamiento propuesto (se confirma con las respuestas de Kelin)

1. **Configuración por campaña:** en «Conversación del bot» aparece una sección «Seguimiento si no responde» con 5
   pasos editables: 15 min, 3 h y 20 h como texto con 2 o 3 variantes, y día 2 y día 4 como plantilla aprobada. Viene
   llena con los textos que dé Kelin y se puede apagar por campaña.
2. **Cuándo empieza:** con el último mensaje que el bot le envió al lead en esa campaña. Se programa cada paso contando
   desde ahí.
3. **Cuándo se detiene (R6):** al primer mensaje del lead (cualquier tipo), al confirmarse un pago de esa campaña o
   al pedir la baja. Lo pendiente se cancela y no se envía.
4. **Fuera de 24 h (R7):** un paso de texto cuyo momento cae fuera de la ventana no sale. Sale la plantilla
   equivalente si está configurada; si no, se salta. Nunca sale texto libre.
5. **Horario y topes (R8):** cada envío pasa por el calendario de contacto. Uno que cae a las 11 p. m. se reprograma
   al inicio del horario del día siguiente.
6. **Sin duplicados (R9):** cada paso se marca como hecho, con clave única por persona, campaña y paso, antes de
   enviarse. Un reinicio retoma desde el último paso hecho.
7. **Panel:** en la conversación se ve en qué paso del seguimiento va el lead y por qué se detuvo.

## Preguntas para Kelin (por escrito, antes de programar)

- **P1.** Textos de los 5 mensajes. El Encargo dice que salen del documento «Sales Machine RENASER», que no tenemos.
  ¿Nos lo pasas? Si no, ¿usamos los del ejemplo de la arquitectura?
  - 15 min: «{nombre}, ¿te llegaron bien los detalles? 😊» o «{nombre}, ¿pudiste ver la info del sábado?»
  - 3 h: «Te guardé tu lugar para el sábado. ¿Te lo confirmo?»
  - Día 2 y día 4: plantillas `recordatorio_evento` y `ultimo_aviso_evento`.
- **P2.** El ejemplo de la arquitectura pone una **nota de voz tuya** a las 20 h (`kelin_invitacion.ogg`), pero R5
  dice «mensaje». ¿A las 20 h va tu audio o un texto? Si va audio, ¿nos lo grabas?
- **P3.** ¿A qué leads aplica? ¿A todos los que escriben por una campaña y no se inscriben, o también a los inscritos
  que no confirman?
- **P4.** «Paga» en R6: ¿cualquier pago de esa campaña, o también basta con que se inscriba gratis?
- **P5.** La plantilla `ultimo_aviso_evento` no existe todavía en Meta. ¿Apruebas este texto para mandarla?
  «Hola {{1}}, este es el último aviso de *{{2}}* ({{3}}). ¿Te guardamos tu lugar?»
- **P6.** Para probar «exactamente esos 5 mensajes en esos tiempos» sin esperar 4 días: ¿aceptas que en el entorno de
  pruebas los tiempos se aceleren (por ejemplo, 1 minuto = 1 día) y se grabe el video con eso?

## Criterios de aceptación

Son las 5 pruebas de la tabla, en el entorno de pruebas (bases de ensayo y canal falso, nunca el número real), más:

- **AC-06** Evento gratuito y evento de pago (regla del dueño).
- **AC-07** Un video de máximo 2 minutos por requisito con su prueba pasando (forma de entrega del Encargo).
- **AC-08** El texto de un paso se cambia en el panel y el siguiente envío usa el nuevo, sin tocar código.

## Fuera de alcance

- R4 completo (motor genérico con disparadores, esperas y condiciones). Aquí solo se construye el seguimiento, sobre
  los recorridos que ya existen.
- Las variantes A/B con medición (R25).

## Aclaraciones

- **A-01** (Ricardo, 24/11/2026) No se toca la configuración que el equipo ya cargó en las campañas (el nombre
  «Valeria», los textos, los botones y el grupo). El seguimiento se suma; no reemplaza nada.
- **A-02** (provisional, hasta que responda Kelin) Textos iniciales: los del ejemplo de la arquitectura (P1). Se
  editan en el panel. El seguimiento viene **apagado** en cada campaña y lo enciende una persona cuando Kelin
  confirma sus textos. Nada sale a un cliente con un texto que ella no vio.
- **A-03** (confirmado por Ricardo el 24/11/2026; antes provisional, P3) Aplica a quien está en el recorrido de la campaña y todavía no se inscribió (estados
  INTERES, INSCRIPCION, CONDICIONES o CHECKOUT). Es la lectura más prudente: menos mensajes.
- **A-04** (confirmado por Ricardo el 24/11/2026; antes provisional, P4) Se detiene con cualquier mensaje del lead, con la baja, con un pago confirmado **y
  también** cuando se inscribe gratis (pasa a CONFIRMACION). La misma lectura prudente.
- **A-05** (provisional, P2) A las 20 h va texto. La nota de voz queda como opción cuando Kelin la grabe.
- **A-06** (Ricardo, 24/11/2026) Manda el Encargo. R6 literal: se detiene si el lead **responde, paga o pide no
  recibir mensajes**. Inscribirse por el bot exige responder (tocar botones), así que también lo detiene. El
  seguimiento es del flujo de entrada: a los inscritos los atiende su propio flujo («inscritos hasta el evento» de la
  arquitectura), no este.
