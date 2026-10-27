# Núcleo de pagos con proveedor intercambiable

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

**Fecha:** 26/10/2026 · **Dueño:** Ricardo · **Depende de:** spec 017 (pagar confirma la asistencia)

## Objetivo

Que el CRM cobre las entradas de los eventos de pago **sin depender de una pasarela concreta**. Hoy se construyen
el núcleo y un **simulador**. Cuando gerencia elija la pasarela (Niubiz, BCP Recaudación, Culqi o Izipay; ver el
documento «Pasarela de pagos para eventos»), recién entonces se escribe su **adaptador**, y el resto no cambia.

Para quién: quien se inscribe por el bot (paga con Yape o transferencia, sin abrir links) y el equipo (ve qué
se cobró, a quién y con qué cuenta, con todo el respaldo para la SUNAT).

## Contexto

- Comportamiento actual:
  - La **campaña** ya define si es `GRATIS` o `PAGO`, con un `precio` (`BigDecimal`), `moneda` y un `enlace_pago`
    obligatorio (Hotmart u otro): `campana-form.ts`, `Campana.java`, `CondicionesCampana`.
  - Un **evento** tiene varias campañas, y cada campaña tiene su propio precio, así que «por evento hay
    distintos pagos» ya se puede representar.
  - El único cobro conectado es Hotmart (`pagos/`, spec 009): un webhook marca la compra `APROBADA` y emite la
    entrada.
  - El bot manda el **mismo** enlace fijo a todos (acción `ENLACE_PAGO`, `recorridos.py:946`), así que el CRM no
    sabe quién pagó si no es por Hotmart.
  - Los recorridos (spec 012) solo leen el dato `pago_confirmado` (`ConsultasConversacion.pagoConfirmado()`).
  - El formulario de **evento** (`alta-evento.ts`) no dice si el evento es gratuito o de pago.
- Pantallas o procesos afectados: formulario de campaña, ficha y tablero del evento, consola (Ajustes → Cobros),
  bot (acción `ENLACE_PAGO`), webhooks.
- Referencias: specs 009, 012, 016 y 017; documento para gerencia https://claude.ai/artifact/2fZzNzvazJ8BJAPKz5JRKH

## Alcance

- Incluye:
  0. **R0, requisito previo: sin pago no hay entrada.** Verificado en el código el 26/10/2026.
     - Hoy la entrada se emite sin mirar el pago en tres caminos: el botón «Confirmar» del bot, elegir días
       estando `REGISTRADO` y el botón `CONFIRMO`.
     - Además, si un evento de pago tiene activada la inscripción por WhatsApp, inscribirse desde el **menú** del
       bot (fuera del recorrido) emite la entrada al instante (`OperacionesConversacion.inscribir`). Dentro de un
       recorrido de pago no pasa, porque el validador prohíbe `INSCRIBIR`.
     - Para cerrarlo:
       1. La inscripción guarda `requiere_pago` y `campana_id` (de la campaña atribuida, o del intake).
       2. Una sola regla, `PoliticaEntrada`, en `ticketing`: si la inscripción requiere pago y no tiene un pago
          confirmado, no se emite la entrada. Los demás caminos se quedan como están.
       3. Para los registros que ya existen, `requiere_pago` queda en false (como hoy).
     - Decisiones del 26/10/2026, ya construidas en la rama `fix/pago-confirma-asistencia`:
       - **La persona se guarda siempre.** Queda `REGISTRADO`, con su consentimiento y su campaña, como interesada:
         se le puede ofrecer otro evento, también uno gratuito. En la consola aparece con la etiqueta
         «Pago pendiente» (`AsistenteResumen.pagoPendiente`).
       - **El bot no contesta mal.**
         - Al inscribirse sin pagar, el CRM responde `APLICADA` con la razón `pago_pendiente`. El bot dice
           «Tu inscripción quedó registrada. Tu entrada se activa cuando se confirme tu pago…», no ofrece botones
           de QR y pasa la conversación al equipo.
         - Al pedir la entrada («Confirmar» o reenviar el QR) sin pago, el CRM responde `RECHAZADA` con
           `pago_pendiente`. El bot dice «Tu entrada se activa cuando se confirme tu pago. Si ya pagaste, envía
           tu comprobante…» y también pasa al equipo.
       - **La persona del equipo:**
         - reemitir la entrada desde la consola sin pago responde `409` con el mismo motivo;
         - el **check-in manual en la puerta** sigue permitido (con motivo y usuario auditados), para quien pagó
           en efectivo o cuyo aviso de pago se demoró. Es el único camino que no pasa por la regla.
       - Cuándo se exige pago:
         - la landing manda `requierePago`;
         - la campaña del código es de pago;
         - o, sin código, todas las campañas vigentes del evento son de pago.
         Un evento mixto sin código no exige pago, para no negarle la entrada a quien venía por la gratuita.
       - Quien compra por Hotmart queda marcado. Si después se reembolsa, la regla vuelve a negarle la entrada.
  1. **Orden de pago** por persona y campaña: monto en `BigDecimal` (2 decimales, sin redondeos silenciosos),
     moneda, código legible (por ejemplo `RN-7K4Q2`), vencimiento a las **24 horas** y estados con transiciones
     cerradas.
  2. **Cuenta de cobro de la empresa** con historial: una sola activa a la vez. Al cambiarla, las órdenes ya
     creadas siguen con la suya y las nuevas usan la nueva.
  3. **Puerto `ProveedorPago`**: la interfaz que implementa cada pasarela. Crea el cobro, verifica la firma de
     sus avisos, los traduce a un formato propio y consulta el estado de un cobro.
  4. **Simulador** como único proveedor implementado: genera un código o un QR de mentira y permite «pagar»
     desde un endpoint de prueba, que no existe en producción.
  5. **Webhook genérico** `POST /webhooks/pagos/{proveedor}/{cuentaId}`: guarda cada aviso tal como llega,
     no procesa dos veces el mismo y lo aplica en una transacción.
  6. **Confirmación del pago**: publica el evento `PagoConfirmado` y, a partir de él, emite la entrada y
     confirma a la persona (lo de la spec 017), sin que pagos llame directo a otros módulos.
  7. **Resiliencia**:
     - una tarea **reconciliadora** consulta al proveedor las órdenes pendientes, por si se pierde un aviso;
     - otra tarea **vence** las órdenes a las 24 horas;
     - las llamadas al proveedor tienen tiempo de espera y reintentos.
  8. **Bot**: si la campaña cobra con el CRM, la acción `ENLACE_PAGO` pide la instrucción de pago de **esa**
     persona (QR o código). Si no, manda el enlace fijo, como hoy.
  9. **Formulario de campaña**: con `PAGO`, una opción nueva **«¿Cómo se cobra?»**: «Enlace externo (Hotmart u
     otro)» o «Cobro del CRM». Con «Cobro del CRM», el enlace deja de ser obligatorio.
  10. **Formulario y tablero de evento**: muestran si el evento es gratuito, de pago o mixto, según sus
      campañas.
  11. **Datos para la boleta** guardados en cada pago (sin emitirla): monto, fecha, medio, número de operación
      y, si la persona lo pide, DNI o RUC con su razón social. Más un puerto `EmisorComprobantes` que todavía no
      hace nada.
  12. `pagoConfirmado()` también lee las órdenes del CRM, así que los recorridos no cambian.
- Queda fuera:
  - Cualquier adaptador real (Niubiz, BCP, Culqi, Izipay). Se escribe cuando se elija la pasarela, con su
    propia spec.
  - Mover Hotmart al puerto nuevo (se puede hacer después; hoy sigue igual).
  - Emitir boletas o facturas, y el resumen diario a la SUNAT (ver «Comprobantes» en Dependencias).
  - El cobro manual con bandeja de verificación. Se decidió solo el simulador; queda como opción si la
    pasarela se demora.
  - Reembolsos iniciados desde el CRM (se reciben como aviso del proveedor, pero no se piden desde aquí).
  - El flyer de bienvenida: sale con la plantilla que ya existe del evento cuando se confirma; diseñar uno
    nuevo es otra tarea.

## Comportamiento esperado

1. Quien crea la campaña elige «De pago», escribe el precio (por ejemplo `30.00`) y elige «Cobro del CRM».
2. Una persona se inscribe por el bot en esa campaña. Queda `REGISTRADO`, sin entrada.
3. El recorrido llega al paso de pago. El bot pide al CRM la instrucción de pago de esa persona.
4. El CRM busca una orden `PENDIENTE` de esa persona y campaña. Si ya existe y no venció, devuelve la misma; si
   no, crea una con la cuenta de cobro activa, el precio de la campaña y vencimiento en 24 horas.
5. El CRM le pide al proveedor de esa cuenta (hoy, el simulador) que cree el cobro y devuelve la instrucción:
   un QR (imagen) o un código, con el monto y la hora de vencimiento.
6. El bot la manda por WhatsApp, sin links.
7. La persona paga. El proveedor avisa al webhook. El CRM verifica la firma con el adaptador, guarda el aviso,
   descarta los repetidos y pasa la orden a `PAGADA` **solo si el monto y la moneda coinciden**.
8. Al quedar `PAGADA`, se publica `PagoConfirmado`. A partir de ahí: entrada emitida, persona `CONFIRMADA`,
   recordatorios programados y el bot ve `pago_confirmado = true`.
9. Si no paga en 24 horas, la orden pasa a `VENCIDA`. Si vuelve a pedir pagar, se crea una orden nueva.
10. Si el aviso se pierde, la tarea reconciliadora consulta al proveedor y aplica el resultado igual que el
    webhook.
11. Si se cambia la cuenta de cobro, las órdenes pendientes terminan con la cuenta anterior y las nuevas usan
    la nueva.

## Referencia visual

- Formulario de campaña: el selector «¿Cómo se cobra?» aparece solo con «De pago». Sigue el estilo de los
  campos de condiciones que ya existen (`campana-form.ts`). Sin maqueta nueva.
- Ajustes → Cobros: una tabla de cuentas de cobro (proveedor, alias, desde, hasta, activa) y el botón
  «Cambiar cuenta activa». Reutiliza los componentes de Ajustes.
- Tablero del evento: una etiqueta «Gratuito», «De pago» o «Mixto» junto al nombre.
- Escritorio y móvil: igual que el resto de la consola.

## Criterios de aceptación

- AC-01: Dada una campaña de pago con «Cobro del CRM» a S/30.00, cuando el bot pide la instrucción de pago de
  Ana, entonces existe una orden `PENDIENTE` de S/30.00 PEN, que vence en 24 horas, con la cuenta activa y un
  código único.
- AC-02: Dada esa orden pendiente, cuando el bot vuelve a pedirla, entonces recibe la misma orden y la misma
  instrucción, sin crear otra.
- AC-03: Dado un aviso del simulador con firma válida por S/30.00, cuando llega al webhook, entonces la orden
  queda `PAGADA`, se publica una sola vez `PagoConfirmado`, Ana queda `CONFIRMADA` con su entrada, y el bot ve
  `pago_confirmado = true`.
- AC-04: Dado el mismo aviso repetido, cuando vuelve a llegar, entonces responde 200 y no cambia nada.
- AC-05: Dado un aviso con firma inválida, cuando llega, entonces responde 401 y no guarda nada.
- AC-06: Dado un aviso por S/29.00 para una orden de S/30.00, cuando llega, entonces la orden **no** se paga,
  queda marcada `MONTO_DISTINTO` en auditoría y aparece para revisión.
- AC-07: Dada una orden pendiente sin aviso, cuando la tarea reconciliadora consulta y el proveedor dice
  «pagado», entonces la orden queda `PAGADA` igual que en AC-03.
- AC-08: Dada una orden creada hace más de 24 horas, cuando corre la tarea de vencimiento, entonces queda
  `VENCIDA`. Un aviso de pago que llega después la deja `PAGADA` igual (se respeta el dinero recibido) y queda
  anotado como tardío.
- AC-09: Dada la cuenta A activa con una orden pendiente, cuando se activa la cuenta B, entonces la orden
  pendiente sigue con A, la siguiente usa B y A queda con su fecha de fin.
- AC-10: Dada una campaña con «Enlace externo», cuando el bot llega al paso de pago, entonces manda el enlace
  fijo, como hoy.
- AC-11: Dado el formulario de campaña con «De pago» y «Cobro del CRM», cuando se guarda sin enlace, entonces
  se acepta. Con «Enlace externo» y sin enlace, el error de hoy se mantiene.
- AC-12: Dado un evento con una campaña gratuita y otra de pago, cuando se abre su tablero, entonces muestra
  «Mixto».
- AC-13: Dado un aviso de reembolso de una orden `PAGADA`, cuando llega, entonces la orden queda `REEMBOLSADA`,
  la persona `CANCELADA`, la entrada invalidada y los mensajes pendientes cancelados.
- AC-14: Dado `pagos.simulador.habilitado=false` (producción), cuando alguien llama al endpoint para simular
  un pago, entonces responde 404.

- AC-15 (R0): Dada Ana inscrita en una campaña de pago sin pagar, cuando toca «Confirmar» en el bot, elige
  días o toca `CONFIRMO`, entonces no se emite ninguna entrada y el bot le recuerda cómo pagar.
- AC-16 (R0): Dado un evento con una campaña de pago y la inscripción por WhatsApp activada, cuando alguien se
  inscribe desde el menú atribuido a esa campaña, entonces queda `REGISTRADO` con `requiere_pago` y sin entrada.

## Casos límite y errores

- Datos vacíos o inválidos:
  - Una campaña de pago sin precio o con precio ≤ 0 no se puede guardar.
  - Más de 2 decimales se rechaza; nunca se redondea en silencio.
- Sin cuenta de cobro activa: el bot recibe «cobro no disponible» y le dice a la persona que alguien del equipo
  le escribirá. El caso pasa a la bandeja.
- El proveedor no responde (tiempo de espera): la orden queda `PENDIENTE` sin instrucción. El bot pide disculpas
  y reintenta en el siguiente mensaje; no se crea otra orden.
- Recarga, reintento o doble envío: el bot manda una clave de idempotencia por sujeto y campaña. El webhook
  descarta los avisos repetidos por `(proveedor, id del aviso)`.
- Dos avisos a la vez para la misma orden: se bloquea la fila de la orden (`SELECT … FOR UPDATE`) y gana el
  primero.
- Persona en `BAJA`: se cobra si paga (el dinero entra), pero no recibe mensajes (constitución I).
- Moneda distinta de la de la orden: igual que un monto distinto (AC-06).

## Datos y compatibilidad

- Información que debe guardarse (migración **V43**, o la siguiente libre al implementar):
  - `cuenta_cobro`: proveedor, alias, referencia a las credenciales (el **nombre** del secreto, nunca su valor),
    datos de abono solo informativos, `activa`, `vigente_desde` y `vigente_hasta`. Un índice único parcial
    garantiza que haya una sola activa.
  - `orden_pago`:
    - `monto numeric(12,2)` y `moneda char(3)`;
    - estado, código único y vencimiento;
    - `asistente_id`, `campana_id`, `evento_id` y `cuenta_cobro_id`;
    - referencia del proveedor, clave de idempotencia y datos fiscales opcionales;
    - `pagada_en`, el medio de pago y el número de operación.
  - `aviso_pago`: proveedor, id del aviso, cuerpo crudo (`jsonb`), firma válida (sí o no), resultado y fecha.
    Clave única `(proveedor, id_aviso)`.
  - `campana.modo_cobro`: `ENLACE_EXTERNO` (el valor por defecto para lo que ya existe) o `CRM`.
- Comportamiento para registros existentes: todas las campañas de pago quedan con `ENLACE_EXTERNO`. Hotmart
  sigue igual.
- Restricciones de compatibilidad:
  - El contrato con el bot sigue igual para `pago_confirmado`.
  - Para la instrucción de pago se agrega una operación nueva, versionada en `contracts/`.

## Verificación

- Pruebas de unidad, sin Spring:
  - las transiciones de `OrdenPago` y las reglas de `Dinero`: escala, negativos y monedas distintas;
  - el registro de proveedores;
  - la verificación de firma del simulador.
- Pruebas de integración, con Postgres:
  - AC-01 a AC-09 y AC-13 por la API y el webhook, con el simulador;
  - una prueba de contrato del puerto, `ContratoProveedorPagoTest`, que **todo adaptador futuro debe pasar**,
    para que conectar la pasarela real sea escribir una clase y pasar esa prueba.
- Pruebas del bot: la acción `ENLACE_PAGO` con «Cobro del CRM» manda la instrucción de la persona y con
  «Enlace externo» manda el enlace fijo (`test_recorridos_*`).
- Pruebas de la consola: el formulario de campaña (AC-11) y la etiqueta del tablero (AC-12).
- Pruebas de punta a punta, en ensayo: inscribirse por el bot, recibir el código, pagar con el simulador y
  recibir la entrada y la confirmación.
- Resultado que quiero comprobar personalmente: el recorrido completo con el simulador, y cambiar la cuenta de
  cobro sin que se rompan las órdenes pendientes.

## Dependencias y dudas

- Requiere: spec 017 fusionada (pagar confirma la asistencia).
- **Comprobantes (futuro, depende del RUC):** si la cuenta de cobro es de la empresa con RUC, cada entrada
  necesita una boleta electrónica, o una factura si quien paga da su RUC.
  - Son XML firmados (formato UBL) que se mandan a la SUNAT directamente o por un OSE o PSE, como Nubefact.
  - Las boletas pueden ir en un **resumen diario** con todas las del día.
  - Cuando lleguen muchos pagos a la vez, cada pago confirmado deja un pedido de comprobante en una cola, y un
    trabajo los emite en orden y con reintentos. Ningún pago espera a la SUNAT.
  - Esta spec solo guarda los datos y deja el puerto `EmisorComprobantes`. Los plazos exactos de envío deben
    confirmarse con el contador y el emisor elegido.
- Duda abierta D1 (de la spec 017): ¿el botón «Confirmo» de un evento de pago emite la entrada sin pago? Hay
  que cerrarlo antes de activar «Cobro del CRM».
- Supuesto S1: un precio por campaña (como hoy). Si después se quieren varias entradas por campaña (General,
  VIP), se agrega una tabla de tarifas sin cambiar la orden.
- Supuesto S2: la moneda es PEN. El modelo acepta otras, pero la consola solo ofrece PEN.
