# Pagar confirma la asistencia

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

> Nota (26/10/2026): el arreglo ya está hecho en la rama `fix/pago-confirma-asistencia`, porque Ricardo lo
> pidió en el chat. Esta spec lo documenta para revisarlo y hacer QA antes de fusionarlo.

## Objetivo
Quien paga un evento debe recibir lo mismo que quien confirma uno gratuito: los recordatorios, la ubicación
y la encuesta de después del evento. Hoy solo recibe la entrada con QR.

## Contexto
- Comportamiento actual:
  - `PagoHotmartService.entregar` emite la entrada de cada día, pero nunca llama a `AsistenteService.confirmar`.
  - La agenda programa los recordatorios, la ubicación y la encuesta **solo** al publicarse `AsistenteConfirmado`
    (`EventosDominioListener.alConfirmar` → `AgendaService.programarParaDias`).
  - Resultado: quien paga recibe el QR (`TicketEmitido` → `programarQr`), pero nada más. Solo le llegan los
    recordatorios si además toca «Confirmo» en la plantilla de confirmación.
- Pantallas o procesos afectados: ninguna pantalla. Afecta la agenda de envíos (`crm.envio_programado`) y el
  estado del asistente.
- Referencias existentes: `specs/Draft/009-pagos-hotmart`, `specs/Draft/012-flujos-por-campana` (estado
  `PAGO_CONFIRMADO`), `docs/P1-canal-y-agenda.md`, documento para gerencia «Pasarela de pagos para eventos».

## Alcance
- Incluye:
  - Al aprobarse un pago, el asistente pasa a `CONFIRMADO` con el motivo `PAGO_APROBADO` y el actor `HOTMART`.
  - Con eso se programan solos los recordatorios, la ubicación y la encuesta de cada día inscrito.
  - El reembolso, el contracargo o la cancelación (que ya cancelan al asistente) dejan sin enviar esos mensajes
    pendientes, por la regla que ya existe (`AsistenteEstadoCambiado` → `cancelarPendientes`).
- Queda fuera:
  - El flyer de bienvenida al pagar (va en la spec de la pasarela).
  - Los recordatorios por paso de los recorridos del bot (`recordatorio_en`): están diseñados en la spec 012,
    pero nadie los programa ni los envía. Es otro trabajo.
  - Una pasarela nueva (Izipay, Culqi, Niubiz). Cuando llegue, debe reutilizar este mismo camino.

## Comportamiento esperado
1. La persona se registra en un evento de pago: queda `REGISTRADO`, sin entrada (como hoy).
2. Llega el aviso de pago aprobado: el CRM emite la entrada de cada día (como hoy) y **además** confirma al
   asistente.
3. Al confirmarlo, la agenda programa, por cada día inscrito: los recordatorios (`recordatorios_min`), la
   ubicación junto al último recordatorio y la encuesta (`encuesta_post_min` después del fin del día).
4. Si la persona ya había confirmado (tocó «Confirmo» antes), no se publica otra confirmación ni se duplica nada.
5. Quien paga sin haberse registrado (sin consentimiento) también queda confirmado. La agenda le programa los
   mensajes, pero el gate no se los envía por WhatsApp porque no dio su consentimiento (constitución I).
6. Si el pago se reembolsa, el asistente pasa a `CANCELADO` y sus mensajes pendientes se cancelan.

## Referencia visual
No aplica.

## Criterios de aceptación
- AC-01: Dado un registro con `requierePago: true`, cuando Hotmart avisa `PURCHASE_APPROVED`, entonces el
  asistente queda `CONFIRMADO` y hay al menos dos envíos programados para ese día, además de la entrada.
- AC-02: Dado ese pago ya aprobado, cuando Hotmart repite el aviso o manda `PURCHASE_COMPLETE`, entonces se
  publica una sola `AsistenteConfirmado` y no se duplican envíos ni entradas.
- AC-03: Dado un pago aprobado, cuando llega `PURCHASE_REFUNDED`, entonces el asistente queda `CANCELADO`, sus
  entradas quedan invalidadas y no le queda ningún envío `PENDIENTE`.
- AC-04: Dado un asistente cancelado por reembolso, cuando vuelve a comprar y se aprueba, entonces vuelve a
  `CONFIRMADO` (transición `CANCELADO → CONFIRMADO`) y se reprograman sus mensajes.

## Casos límite y errores
- Datos vacíos o inválidos: sin evento o sin teléfono, la compra queda anotada sin asistente (como hoy); no se
  confirma a nadie.
- Usuario sin permisos: no aplica (webhook con token).
- Recarga, reintento o doble envío: el aviso repetido devuelve `REPETIDO`; `confirmar` solo publica si la
  transición se aplicó o si hubo una inscripción nueva.
- Otros casos relevantes:
  - Asistente en `BAJA`: `confirmar` rechaza la transición. Recibe la entrada, pero no mensajes (correcto).
  - Asistente que ya asistió (`ASISTIO`): la transición se rechaza y no se reprograma nada (correcto).

## Datos y compatibilidad
- Información que debe guardarse: nada nuevo. La transición queda en `auditoria` con el motivo `PAGO_APROBADO`.
- Comportamiento para registros existentes: quienes ya pagaron y siguen `REGISTRADO` no se corrigen solos.
  Si hay eventos de pago próximos, hay que revisarlos a mano en la consola (o con un script aparte, que
  necesita aprobación).
- Restricciones de compatibilidad: sin migración. El contrato con el bot no cambia; `pago_confirmado` se sigue
  leyendo de `compra_hotmart`.

## Verificación
- Actor/rol y datos de prueba necesarios: evento con un día futuro y un registro con `requierePago`.
- Pruebas automáticas: `PagoHotmartIT.pagarConfirmaYProgramaRecordatoriosUbicacionYEncuesta`; los demás casos de
  `PagoHotmartIT` (repetidos con una sola confirmación; el reembolso deja cero envíos pendientes). Necesitan
  Postgres (5434, o 15435 con `TEST_CRM_JDBC_URL`).
- Riesgos que QA debe explorar: que la plantilla de recordatorio exista y esté aprobada en Meta para el evento
  de pago; que el gate no escriba a quien pagó sin consentimiento.
- Resultado que quiero comprobar personalmente: pagar en un evento de prueba y ver en la ficha del asistente
  los recordatorios, la ubicación y la encuesta programados.

## Dependencias y dudas
- Requiere: nada nuevo.
- D1 **confirmada leyendo el código** (26/10/2026); todavía sin prueba que lo reproduzca. Hay tres caminos
  que emiten la entrada sin mirar si se pagó:
  - el botón «Confirmar» del bot: la operación `CONFIRMAR_PARTICIPACION` confirma y llama a `emitirSiFalta`
    (`OperacionesConversacion.java:157-161`);
  - `ELEGIR_DIAS` estando `REGISTRADO` (`OperacionesConversacion.java:170`);
  - el botón `CONFIRMO` de la plantilla (`InboundDespachador` → `AsistenteConfirmo` → `TicketEmisionListener`).
  La causa: el CRM **no guarda** si una inscripción es de pago. `requierePago` del intake no se guarda;
  `Asistente` no tiene la campaña y `Evento` no tiene si es de acceso libre o de pago. Se resuelve en la
  spec 018 (requisito R0).
- Duda D2: ¿hay eventos de pago en producción con gente que pagó y sigue `REGISTRADO`? Si los hay, decidir si
  se corrigen.
