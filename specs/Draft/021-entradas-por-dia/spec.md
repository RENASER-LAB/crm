# Entradas por día con «¿vienes?» y respuestas que faltan al bot

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

**Fecha:** 26/10/2026 · **Dueño:** Ricardo · **Depende de:** spec 020 (elegir el día en un evento diario)

## Objetivo

Que quien se inscribe a varios días reciba **la entrada de cada día la víspera, con la pregunta «¿vienes?»**, que
pueda pedir la entrada de cualquier día sin depender del equipo, y que el bot conteste lo que hoy no contesta:
precio o «es gratis», el evento nombrado a medias y cómo pagar un evento diario de pago sin enlace de campaña.

## Contexto (evaluación con DeepSeek real del 26/10/2026, 46 casos, 16 como se esperaba)

- Al inscribirse a más de 3 días el bot da botones solo para 3 entradas, dice «El equipo te ayudará con las
  entradas de los demás días» y **pasa la conversación al equipo** (`operaciones.py`, rama `INSCRIBIR`). Es falso:
  la agenda ya programa la entrada de cada día (`entrada_evento` a −`qr_min` del inicio del día).
- La confirmación existe solo para toda la inscripción (`confirmacion_registro`, botones `CONFIRMO`/`NO_PODRE`); no
  hay confirmación por día.
- «¿Cuánto cuesta?» nunca recibe el precio ni «es gratis» (A2, B6, D3, M4).
- Con varios eventos, «al de finanzas» o «al retiro» muestran el menú completo (C2, C3, M2, M3).
- Evento diario de pago, sin enlace de campaña: queda REGISTRADO sin código de pago y «alguien del equipo te
  escribirá» (D4-pago).

## Referentes

- Plataformas de eventos y proveedores de WhatsApp para eventos: en eventos de varios días, **una entrada con QR por
  día, enviada aparte**, con recordatorio y confirmación de asistencia ([ChatDaddy](https://chatdaddy.tech/blog/whatsapp-for-events),
  [Interakt](https://www.interakt.shop/whatsapp-business-api/event-registration/)).
- Recordatorios con botones de confirmar son plantillas *utility* de Meta y requieren opt-in documentado
  ([Meta: categorías de plantillas](https://developers.facebook.com/documentation/business-messaging/whatsapp/templates/template-categorization)).
- Bots con IA: la IA conversa; las acciones con efecto pasan por reglas deterministas y botones, nunca por el
  modelo ([guardrails deterministas](https://dev.to/aws/ai-agent-guardrails-rules-that-llms-cannot-bypass-596d),
  [tool calling 2026](https://ai-tldr.dev/learn/llm-apis/function-calling/tool-calling-best-practices/)). Se mantiene
  el principio del bot: el modelo nunca elige una acción comercial.

## Alcance

1. **Entrada la víspera con «¿vienes?»** (decisión D1): para cada día inscrito, la víspera sale la entrada con QR y
   los botones «Confirmo» y «No podré» de **ese día**.
   - «Confirmo» marca la asistencia de ese día (sin tocar los demás).
   - «No podré» libera ese día: se quita de la inscripción, se cancelan sus recordatorios, ubicación y encuesta
     pendientes, y el bot ofrece otro día si hay. No cancela los otros días ni la inscripción.
   - Plantilla nueva `entrada_dia` (utility, cabecera IMAGE con el QR, botones `CONFIRMO_DIA` / `NO_PODRE_DIA`) a
     aprobar en Meta. Mientras no esté aprobada sale `qr_acceso` como hoy, sin botones.
2. **Pedir la entrada de cualquier día** cuando quiera: con más de 3 días, una **lista** (hasta 10 filas) en lugar de
   3 botones; nunca «el equipo te ayudará» ni derivación por esto. El mensaje al inscribirse dice la verdad: «Te llega
   la entrada de cada día la víspera; si la quieres antes, pídela aquí».
3. **Sin consentimiento** (decisión D2): la oferta de inscripción tiene también «Inscribirme sin recibir mensajes».
   Con esa opción se inscribe y **en ese mismo momento** recibe todas sus entradas (dentro de la ventana de 24 h), con
   el aviso «No te enviaremos recordatorios. Si cambias de opinión, escríbenos ACEPTO». No se programa nada proactivo
   para esa persona. Escribir ACEPTO después registra el consentimiento y programa lo que falte de los días que no
   pasaron. **Excepción (decisión D4):** si esa persona paga, igual se le envía la entrada de cada día vigente al
   confirmarse el pago —solo la entrada—, con el origen `ENTREGA_PAGADA` y una excepción explícita en el filtro de salida.
4. **Precio o gratis**: a «¿cuánto cuesta?» el bot responde con el precio publicado de la campaña o del evento, o
   «es gratis», con datos del CRM (no inventados por el modelo).
5. **Evento nombrado a medias** con varios eventos: si el texto nombra uno sin ambigüedad (`eventos_nombrados`), va
   directo a ese evento; si es ambiguo, menú solo con los que coinciden. Lo mismo con un **día**: si el texto nombra
   un día («quiero ir el jueves») que solo UNO de los eventos tiene abierto, va a ese evento con ese día; si varios lo
   tienen, el menú trae solo esos. Nombrar el evento manda sobre nombrar un día.
6. **Evento diario de pago sin enlace de campaña**: si el cobro se resuelve sin ambigüedad (una sola campaña activa
   de pago que cobra con el CRM, o todas con el mismo precio y modo), se entrega el código de pago como con enlace;
   si no, el bot pregunta por cuál oferta (lista) en vez de dejarla esperando al equipo.

7. **Enlace de campaña de un día y la persona nombra otro día** (decisión del dueño, 26/10): gana la persona. Con el
   enlace (c:…) de una campaña limitada a días, si nombra otro día abierto del evento se le propone e inscribe ese día; la
   atribución sigue siendo esa campaña (métricas y precio). Lo mismo al sumar o cambiar de día: se acepta un día abierto
   fuera de los de la campaña. Si no nombra ningún día, la oferta sigue limitada a los días de la campaña.

Queda fuera: paquetes (no existen todavía), cambiar el precio por día.

## Criterios de aceptación (todos con evento de pago y gratuito)

- AC-01: Inscrita a 3 días, la víspera de cada uno recibe la entrada de ese día con «¿vienes?»; los otros días no
  reciben nada esa víspera.
- AC-02: «No podré» en el jueves quita el jueves, cancela sus pendientes y deja intactos los demás días.
- AC-03: «Confirmo» en el jueves marca ese día; el recordatorio lejano de ese día se suprime como con la
  confirmación general.
- AC-04: Con 7 días inscritos, «quiero mi entrada del sábado» o la lista dan la entrada del sábado sin pasar al
  equipo.
- AC-05: Sin consentimiento recibe todas sus entradas en el momento y el aviso; ningún envío proactivo queda
  programado. ACEPTO después programa lo pendiente de los días futuros.
- AC-05b: Quien está «sin mensajes» y paga recibe, una sola vez, la entrada de cada día que no ha pasado y que tiene ticket
  vigente, y nada más (ni recordatorios, ni ubicación, ni encuesta, ni bienvenida); un aviso de pago repetido no la duplica,
  el texto del bot le dice «Apenas se confirme tu pago te llega tu entrada por aquí» y quien aceptó mensajes y paga queda
  como siempre (sin envíos `ENTREGA_PAGADA`).
- AC-06: «¿Cuánto cuesta?» responde S/ 30.00 en un evento de pago y «es gratis» en uno gratuito.
- AC-07: Con 5 eventos, «al de finanzas» va al evento de finanzas.
- AC-08: Evento diario de pago sin enlace, con una sola campaña de pago: recibe su código de pago.
- AC-09: Ninguno de los casos A–D de la evaluación queda esperando al equipo salvo que la persona lo pida.
- AC-10: Con varios eventos, «quiero ir el jueves» cuando solo uno tiene ese día abierto va a ese evento con ese día; si
  varios lo tienen, el menú trae solo esos.
- AC-11: Con el enlace de una campaña de un día, quien pide otro día abierto queda inscrita en ese día (la campaña sigue
  siendo la suya); quien ya está inscrita y escribe «cámbiame al sábado» recibe «Cambiar a sáb dd/mm», sin derivar.

## Verificación

- Pruebas unitarias del bot y del CRM por cada regla; IT del CRM de la confirmación por día.
- e2e HTTP bot ↔ CRM con los casos AC-01…AC-08.
- `tools/evaluar_flujo_completo.py --real` (≤ 50 escenarios) antes y después, y el simulador actualizado.

## Decisiones (26/10/2026)

- **D1:** entrada de cada día la víspera con «¿vienes?» (Confirmo / No podré por día), elegido por el dueño entre
  «todas al inscribirse», «preguntarle» y esta.
- **D2:** sin consentimiento, todas las entradas en el momento con aviso y la palabra ACEPTO para sumarse después;
  descartados «no inscribirla» y «pedirlo después» (riesgo de baneo).
- Pago por evento o por campaña, sin paquete (decisión del 26/10, spec 020).
- **D4 (26/10):** si alguien está «sin recibir mensajes» y paga, igual se le entrega la entrada. Es la entrega de lo que
  compró, no un mensaje de marketing: `PolicyGateImpl` abre una excepción estrecha (origen `ENTREGA_PAGADA`; solo la
  plantilla de la entrada del evento, nunca `entrada_dia` con «¿vienes?»; solo con el pago confirmado y solo para días que
  no han pasado). Cualquier otro mensaje sigue bloqueado sin consentimiento y la baja gana siempre. Sale al confirmarse el
  pago; el horario de contacto del bot (8:00 a 20:00) la difiere de noche. Revierte el «escríbenos» que tenía el bot para
  este caso. No aplica a quien aceptó mensajes ni a los eventos gratuitos.
- **D3 (26/10):** con el enlace de una campaña de un día, si la persona nombra otro día gana la persona (AC-11).
- Implementación: el título de «Sin recibir mensajes» es ese (WhatsApp corta los botones a 20 caracteres y las filas a
  24); con 2 o más días la oferta va en lista para que quepan los días, «Todos los días» y esa opción. Cuando varias
  campañas de un evento cobran con el CRM por lo mismo (precio y moneda) se cobra por cualquiera; con ofertas distintas la
  persona elige en una lista.
