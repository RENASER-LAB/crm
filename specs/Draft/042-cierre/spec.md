# R19 a R23 · Cierre (Sprint 3 del Encargo Sales Machine)

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario puede habilitar la versión revisada
mediante `/harness ready <ruta-spec>` y la confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

Rama: `042-cierre` (creada desde `041-agente-ia`, que incluye todo el Sprint 1 y el Sprint 2).
Fuente: «Encargo de desarrollo: Sales Machine en el CRM RENASER» (R19 a R23). Los grupos G1 a G14 van en una spec aparte.

## Objetivo

Que cuando el bot o el agente no deban seguir solos, **una persona del equipo lo sepa a tiempo y sin leer toda la conversación**
(pase con resumen de 3 líneas y alertas por WhatsApp que escalan), que quien paga la VIP **reciba su acceso solo** y quien manda una
captura sea **validado por una persona con un botón**, y que las citas uno a uno **caigan en la agenda de Kelin**.

Reglas del Encargo que mandan (A-01 de la 037: lo que el Encargo no dice no se inventa; va a «Preguntas»):
- **El agente nunca valida pagos**: toda captura pasa a una persona; solo una persona la valida (FR-20, FR-24).
- **Quien pide no recibir mensajes no recibe nada**: ni leads ni responsables (FR-12).
- **Todo se configura desde el panel**: responsables, minutos, agenda, textos (FR-13, FR-32).
- **Nada en el número real en pruebas**: canal falso, bases 15434/15435; las alertas nacen **apagadas** (FR-14).

## Pruebas del Encargo (literales)

| ID | Requisito | Prueba de aceptación |
|---|---|---|
| R19 | Pase a humano con resumen de 3 líneas y motivo | El humano ve el resumen sin leer toda la conversación |
| R20 | Alerta por WhatsApp al responsable; a los 5 min sin atender, al siguiente; a los 15 min, a Kelin | Dejar un pase sin atender → llegan las 3 alertas en esos tiempos |
| R21 | Pagos VIP por pasarela con Yape, con cupos reales | Pagar la VIP en pruebas → el cupo baja en 1 y el lead recibe su acceso solo |
| R22 | Validación manual de capturas con un botón | Validar una captura → el lead recibe el grupo VIP y pasa a etapa Inscrito/VIP |
| R23 | Agenda de citas uno a uno con los horarios que Kelin define | Un asistente elige un horario y queda en la agenda de Kelin |

## Lo que ya existe (verificado en el código de esta rama) y lo que falta de verdad

Raíz del bot: `conversation-service/src/renaser_conversacion/` (en adelante `bot/`). Raíz del CRM: `src/main/java/com/renaser/crm/renaser_crm/` (`crm/`).

| Req. | Ya existe (evidencia) | Falta de verdad |
|---|---|---|
| R19 | Estado `PENDIENTE_HUMANO` y su cola: `bot/workers/cola.py:482` (`Cola.completar` lo fija cuando `Propuesta.derivar`, `bot/dominio/modelos.py:52`); portero de redes `bot/dominio/redes.py:226-234`; toma, devolución y cierre `bot/api/conversaciones.py:122` y `bot/dominio/atencion.py:106` (`Atencion.comando`); Bandeja y su filtro `pending` `bot/dominio/bandeja.py:155`; consola `features/conversations/atencion.ts`. `pasar_a_humano` del agente con motivo de lista cerrada y `resumen` ≤ 500 que se descarta si es delicado `bot/dominio/agente_herramientas.py:243-258`; texto editable `pase_humano` (`bot/dominio/agente.py:66`). «✨ Resumir» bajo demanda: `agent-service` `/agent/conversacion/resumen` (`agent-service/src/event_agent/api/routes.py:275`) y `features/conversations/resumen-ia.ts`. | **No hay un registro del pase**: el motivo se pierde (solo vive en `agente_accion` del agente y en `motivo` del turno), no hay resumen para los pases del bot de botones, ni «desde cuándo espera», ni quién lo atendió. El humano no ve resumen al abrir. |
| R20 | Cola de envíos y política común (`bot/dominio/politica.py:96-160`); envío de plantillas con su estado `plantilla_autorizada` (`bot/workers/plantillas.py`); emisión de un envío por la política con reloj inyectable (`SeguimientoNoResponde.emitir`, `bot/dominio/seguimiento_recorrido.py:390`) y su bucle `una_vez` (`bot/workers/main.py:100-130`); un origen sin clase no pasa por el horario de contacto (`bot/dominio/calendario.py:71`); `devolver_sin_atender` ya devuelve al bot lo no atendido (`bot/workers/cola.py:166`, `settings.devolver_al_bot_min`). | **Todo el escalamiento**: responsables y su orden, minutos, el aviso por WhatsApp a una persona del equipo, el cuarto de «equipo» que no es un lead, la plantilla UTILITY, el worker de tiempos y su historial. |
| R21 | Pasarela Niubiz con Yape y CIP (`crm/pagos/aplicacion/PagoConYape.java`, `ElegirMetodoDePago`, `NiubizPasarela`), cupos y reserva (`crm/cupos/Cupos.java:85-201`: `reservar`, `confirmarPago`), orden `PAGADA` por webhook o respuesta síncrona (`RecibirAvisoPago.aplicar`, red de seguridad sin cupo), entrega de entrada y confirmación (`EntregaDePago.entregar`), aviso «¡Tu pago llegó!» (`bot/workers/pagos.py:173-198`) y menú de pago (`bot/dominio/pagos_metodos.py`). Oferta con cupos del agente (`ofrecer_vip`, 041). | **El acceso (grupo VIP) no sale solo al pagar**: hoy tras «llegó» solo sale la entrada; el grupo lo elige la persona o lo manda el agente si se lo piden (`agente_herramientas.py:194-208`). Falta además **la prueba literal** (E2E de pago VIP con Yape en sandbox que compruebe cupo −1 y acceso). |
| R22 | La captura se detecta y se contesta «estamos verificando» sin confirmar nada (`bot/dominio/pagos_metodos.py:716-749`, tabla `pago_captura` de `026_pago_metodos.sql`); el agente pasa toda imagen a humano antes del modelo (041, `registrar_captura`); el pago real se aplica con `RecibirAvisoPago.aplicar` (`crm/pagos/aplicacion/RecibirAvisoPago.java:97`), con cupo, entrega, auditoría y estado `PAGADA`; etapa por estado del asistente (`crm/api/EtapaOportunidad.java:83-89`). | **No existe ninguna validación manual ni lista de capturas**: la captura **no se guarda** (imagen «sin descargarse», `bot/infraestructura/medios.py:7`), no pasa a persona por el camino del bot de botones (`Propuesta` sin `derivar`, `pagos_metodos.py:748`), no hay botón «Validar», ni ruta, ni auditoría de quién validó. |
| R23 | Agendas, tramos, bloqueos, citas sin choques, avisos y reagendar (spec 040: `crm/citas/`, `V70__material_agenda_clientes.sql`, `bot/dominio/citas.py`); responsable y duración por agenda; Google Calendar opcional apagado por defecto (`crm/citas/README.md`); `agente_solo_tras_evento` (`FactsDeMarca.java:71-79`); consola `features/agendas/*` y `features/marcas/agendas-marca.ts`. **Casi todo R23 es configuración**: crear la agenda con Kelin como responsable, sus tramos y su número. | (a) Las **5 plantillas de aviso de la cita** no existen como archivos en `meta/plantillas/` (la agenda no se activa sin ellas aprobadas; el texto sugerido ya está en `crm/citas/aplicacion/PlantillasDeAgenda.java:119`). (b) Falta **probar con Google real** (hoy solo `CalendarioFalso`). (c) Falta la **prueba literal** extremo a extremo y su pantalla. No se crea ninguna tabla. |

## Decisiones de diseño (se explican en `plan.md`)

- **D-01 · Un pase es un hecho con su propio registro** (`pase_humano`), creado en **un solo punto** (el cierre del turno y el portero),
  no esparcido por cada módulo que decide derivar. Las alertas, el resumen y la consola leen de ahí.
- **D-02 · El resumen de 3 líneas lo arma el código, sin modelo**, para que un pase nunca espere a una IA. Si el agente trae su
  `resumen`, se parte a 3 líneas y reemplaza las dos últimas. «✨ Resumir» (IA) sigue siendo opcional y aparte.
- **D-03 · Las alertas son un worker de tiempos** que reutiliza la emisión por política (`SeguimientoNoResponde.emitir`), la cola de
  envíos y las plantillas aprobadas. Nada de un canal nuevo.
- **D-04 · Responsables y minutos viven en el CRM (panel)** y viajan al bot por la publicación de la marca, como hoy la voz y el
  cerebro (C1). El bot no guarda teléfonos de responsables fuera de las alertas ya enviadas.
- **D-05 · Validar un pago es aplicar un aviso de pago más**: la validación manual crea un `AvisoPago` de medio `MANUAL` y lo pasa
  por `RecibirAvisoPago.aplicar`. Cupos, entrega de entrada, auditoría y reembolsos son los de siempre. El token del bot **no** tiene
  el permiso de validar (el agente no puede, aunque se equivoque).
- **D-06 · El acceso VIP es consecuencia del hecho «pago confirmado»** (el CRM lo dice), llegue por Yape, tarjeta, CIP o validación
  manual: un solo camino en el worker de pagos.
- **D-07 · R23 no agrega código de negocio**: plantillas, configuración guiada, prueba con Google y E2E.

## Requisitos funcionales

### A · R19 · Pase a humano con resumen y motivo

- **FR-01 Registro del pase.** Cada vez que una conversación pasa a `PENDIENTE_HUMANO` se abre **un** pase con: origen (`AGENTE`,
  `BOT`, `PAGO`, `CITA`, `PORTERO`), **motivo** de lista cerrada (los del agente más `captura_pago`, `menu_pide_persona`, `reclamo`,
  `sin_dato`, `cita_sin_horarios`, `respaldo`, `regla_dm`), resumen, hora y estado (`ABIERTO`, `ATENDIDO`, `CERRADO`). Una
  conversación tiene a lo más **un pase abierto**: un segundo derivar mientras está abierto no crea otro (actualiza motivo y
  resumen, no reinicia el reloj).
- **FR-02 Resumen de 3 líneas.** Línea 1: quién y de qué (primer nombre, marca, evento y etapa). Línea 2: lo último que pidió (hasta
  140 caracteres, sin teléfono ni documento). Línea 3: por qué pasa y el siguiente paso sugerido. Cada línea ≤ 140 caracteres; el
  total ≤ 3 líneas **siempre** (prueba de propiedad).
- **FR-03 Con agente.** Si `pasar_a_humano` trae `resumen`, el código lo parte en frases y arma las líneas 2 y 3 con él; si el
  resumen es delicado o vacío (`es_delicado`), usa el del código. El pedido al modelo dice «3 líneas» (ajuste mínimo de prompt).
- **FR-04 Sin datos delicados.** Ningún dato de salud ni tema personal delicado, ni teléfono completo, ni DNI, ni datos de pago en
  el resumen (misma guarda que 041, FR-60).
- **FR-05 El humano lo ve sin leer todo.** Al abrir la conversación en la consola aparece arriba la **tarjeta del pase**: motivo
  (en español), las 3 líneas, «espera hace N min» y el estado de las alertas. En la lista, un chip con el motivo. Se ve también en
  conversaciones «Importadas» o de red (solo lectura).
- **FR-06 Ciclo del pase.** `TOMAR` marca `ATENDIDO` (quién y cuándo); `CERRAR` y `DEVOLVER` marcan `CERRADO`; que la persona vuelva
  a automático por `devolver_sin_atender` también cierra. Reabrir una conversación crea un pase nuevo.
- **FR-07 Compatibilidad.** El texto que ve la persona al pasar (`pase_humano`) no cambia; los pases existentes antes de la
  migración se muestran sin tarjeta (sin resumen). Con las alertas apagadas, nada sale por WhatsApp.

### B · R20 · Alertas por WhatsApp con escalamiento

- **FR-08 Responsables por marca y por número.** En el panel se define una lista **ordenada** de responsables (nombre, teléfono,
  rol `RESPONSABLE` o `JEFE`, activo), por marca y, opcionalmente, **por número de WhatsApp** (si el número tiene lista propia, esa
  manda sobre la de la marca). Un teléfono se guarda normalizado (E.164) y no se repite en la misma lista.
- **FR-09 Los tiempos.** Alerta 1 al abrir el pase, al **primer** responsable activo. Si a los **5 min** el pase sigue sin atender,
  alerta 2 al **siguiente**. A los **15 min**, alerta 3 al **jefe** (Kelin). Los minutos (5 y 15) y la **hora de contacto** de las
  alertas se editan en el panel (1 a 60; el del jefe mayor que el del siguiente). Los tiempos se cuentan desde que el pase se abrió.
- **FR-10 Qué es «sin atender».** Pase `ABIERTO`: nadie tomó la conversación. Tomar, cerrar o devolver cancela las alertas que
  faltan (las ya enviadas quedan en el historial).
- **FR-11 Sin duplicados ni saltos.** Cada alerta se envía **una sola vez** (`(pase, nivel)` único), aunque el worker se reinicie o
  corran dos. Si no hay segundo responsable, la alerta 2 queda `OMITIDA(sin_siguiente)` y el reloj de 15 min sigue. Si el jefe ya
  recibió una alerta por ser el primero o el segundo, la 3 se omite (`ya_avisado`).
- **FR-12 Bajas.** Un responsable que escribió `BAJA` (o está en `supresion`) no recibe alertas: queda `OMITIDA(baja)` y la cadena
  sigue con el siguiente. Un responsable no se «vincula» como lead ni se le contesta el bot.
- **FR-13 Plantilla UTILITY.** Fuera de la ventana de 24 h la alerta es una **plantilla aprobada** (`alerta_pase_humano` para la
  primera y `alerta_pase_sin_atender` para la 2 y la 3, ver `plan.md` §6). Sin plantilla aprobada en el número: `OMITIDA(plantilla_no_aprobada)`
  y se ve en el panel; **no** se manda texto libre fuera de la ventana. El texto lleva primer nombre, marca, motivo y minutos de
  espera; **no** lleva teléfono del lead ni el resumen completo (se lee en el panel, con enlace).
- **FR-14 Apagado por defecto y modo de prueba.** Las alertas nacen **apagadas** por marca (`activo=false`) y globalmente
  (`CONVERSATION_ALERTAS_MODO=apagado|falso|real`). En `falso` se registran como enviadas por el canal falso. Nunca se encienden en
  el número real sin Ricardo.
- **FR-15 Los responsables no son leads.** La conversación de un responsable se marca `equipo`: no la toma el bot ni el agente, no
  aparece en la Bandeja ni en métricas de leads, y su mensaje entrante no abre un pase.
- **FR-16 Historial y visibilidad.** Cada alerta guarda nivel, responsable (nombre, no teléfono en pantalla), hora, estado
  (`PROGRAMADA`, `ENVIADA`, `OMITIDA`, `FALLIDA`) y motivo. Se ve en la tarjeta del pase. Un fallo del canal reintenta como el despachador de siempre y, agotado, queda `FALLIDA` sin frenar la cadena.
- **FR-17 Prueba R20.** Con reloj controlado y canal falso: pase sin atender → alerta 1 en t0, alerta 2 a los 5 min, alerta 3 a los
  15 min, a los tres destinatarios correctos; tomar a los 3 min cancela la 2 y la 3.

### C · R21 · Pagos VIP con Yape, con cupos reales, y acceso solo

- **FR-18 Se reutiliza el cobro.** No se crea otro camino de cobro: Yape por la pasarela (spec 022), cupos y reserva (023) y
  `agente_vip_ofrecido` (041) ya existen. Solo se ajusta lo que impida la prueba literal.
- **FR-19 Acceso VIP automático.** Cuando el CRM confirma el pago (`pago_confirmado`, por cualquier camino) el bot manda **una vez**
  el acceso: el enlace del **grupo de la campaña** (el que el CRM le puso; el código lo elige, nunca el modelo). Respeta ventana de
  24 h (fuera de ella sale la plantilla de entrada de siempre y el enlace queda para la siguiente respuesta, sin texto libre), baja y atención humana. No se repite
  si ya se le mandó (`SelectorTurno.ya_enviado`).
- **FR-20 El agente no cobra ni valida.** Mantener las reglas de 041: `enviar_grupo` VIP solo con pago validado; esto es **otro**
  camino (el del worker de pagos, por un hecho del CRM) y no depende del modelo.
- **FR-21 Cupo real.** Pagar baja el cupo en 1 (`campana.cupos` libres −1 en `Cupos.Resumen`) y un pago que llega sin cupo se
  devuelve (red de seguridad existente); el lead sin cupo recibe el aviso de lista de espera de siempre, **sin** acceso.
- **FR-22 Prueba R21.** Sandbox de la pasarela (`SimuladorPago`/Yape de prueba): la persona elige Yape, paga, el cupo libre pasa de N a N−1, recibe «llegó», su entrada y el grupo.
- **FR-23 Evento gratuito.** Sin entrada de pago no hay oferta VIP, ni cobro, ni validación; el grupo del evento gratuito sigue
  saliendo como hoy (spec 013/019), y el acceso automático de FR-19 **no** interviene.

### D · R22 · Validación manual de capturas con un botón

- **FR-24 La captura siempre pasa a una persona.** Una imagen o documento de alguien con pago pendiente abre un **pase de pago**
  (motivo `captura_pago`), por el bot de botones y por el agente (hoy el de botones no deriva). Se contesta una sola vez
  (`pago_captura`) con el texto editable `captura_recibida`; nunca se confirma nada por la imagen.
- **FR-25 La captura se guarda para que la vea quien valida.** Solo las capturas de personas con pago pendiente se descargan por
  `media_id` y se guardan **privadas** (≤ 5 MiB, imagen o PDF, sin OCR), con retención de 30 días (editable en Ajustes) y borrado al
  validar o rechazar. Si el almacén privado no está configurado, la captura queda registrada **sin imagen** y la persona la ve en la
  app de WhatsApp (ver Q-A3).
- **FR-26 Lista «Pagos por validar».** Pantalla de la consola con las capturas pendientes por marca: persona (primer nombre),
  evento, monto de la orden, antigüedad, vista previa de la imagen y la orden pendiente. Entrada de menú propia con contador.
- **FR-27 El botón «Validar pago».** Pide confirmación con el monto («¿Confirmas que S/ X llegó?»). Al confirmar: el CRM aplica el
  pago como `MANUAL` (FR-28), el pase se cierra, la captura queda `VALIDADA` con quién y cuándo, y la persona recibe «¡Tu pago llegó!»
  + su entrada + el grupo VIP (FR-19). También «Rechazar» (con motivo corto) → mensaje editable `captura_rechazada` y el pase sigue a la
  persona. Un doble clic o un reintento no valida dos veces (`Idempotency-Key`).
- **FR-28 Misma ruta que un pago real.** La validación crea el aviso `MANUAL` y llama a `RecibirAvisoPago.aplicar` de la orden
  pendiente de esa persona y campaña; si no hay orden pendiente la crea con `SolicitarCobro` al precio de la campaña. Cupos,
  `EntregaDePago`, auditoría (`PAGO_VALIDADO_MANUAL`, quién y la captura) y reembolso son los de siempre. Sin cupo: se devuelve y se
  le dice a quien valida «no hay cupo».
- **FR-29 Quién puede.** Solo un usuario con el permiso `pagos:validar` (consola). El token del bot y el agente **no** lo tienen
  (prueba negativa: el bot recibe 403).
- **FR-30 Etapa.** Tras validar, la persona queda en la etapa que el CRM calcula para quien pagó (ver Q-A1: hoy `Confirmado`; el
  Encargo dice «Inscrito/VIP») y la ficha muestra la insignia «VIP».
- **FR-31 Prueba R22.** Persona con orden pendiente manda una captura → pase `captura_pago` → aparece en «Pagos por validar» →
  «Validar» → orden `PAGADA` (medio `MANUAL`), cupo −1, recibe el grupo VIP y su entrada, la etapa cambia; en **gratuito** la captura (si llega) pasa a una
  persona pero **no hay nada que validar**.

### E · R23 · Agenda de Kelin

- **FR-32 Es configuración.** Kelin (o quien él indique) crea desde el panel **una agenda** con él como responsable: duración,
  tramos semanales, bloqueos, número del bot y zona. No se escribe ningún horario ni nombre en el código.
- **FR-33 Plantillas de aviso.** Se agregan en `meta/plantillas/` las **cinco** plantillas de aviso de la cita (texto sugerido de
  `PlantillasDeAgenda`), creables por API; la agenda se activa cuando están aprobadas en el número (regla de 040, sin cambios).
- **FR-34 Google de Kelin (opcional).** Con las variables del servidor puestas, Kelin conecta su Google desde la agenda; la
  disponibilidad descuenta lo ocupado y la cita aparece en su calendario. Se prueba **una vez** contra Google real con permiso de
  Ricardo; las pruebas automáticas usan `CalendarioFalso`.
- **FR-35 Elegir horario.** Un asistente (con evento asistido si `agente_solo_tras_evento`) pide cita por chat o por el agente,
  elige un horario con el botón y **queda** en la agenda de Kelin: cita `AGENDADA`, sin choques, etapa «Cita», confirmación y
  recordatorios. Un pase de pago o sin horarios sigue yendo a una persona (040).
- **FR-36 Prueba R23.** Con la agenda de Kelin de ensayo: el asistente elige el horario y la cita aparece en la lista de la agenda
  (y en el calendario fake); el mismo horario no se puede tomar dos veces; evento gratuito y de pago.

### F · Reglas, compatibilidad y consola

- **FR-37 Todo apagado y aditivo.** Migraciones solo aditivas; con las alertas apagadas y sin lista de responsables, los turnos, pagos,
  grupos, agenda, agente y Bandeja producen lo mismo que antes (los únicos cambios visibles son: el pase de captura ahora deriva y se
  muestra la tarjeta del pase).
- **FR-38 Textos editables.** `captura_rechazada`, `acceso_vip` (texto que acompaña al enlace) y los de las alertas viven en el panel o en
  la plantilla; sin texto propio, uno neutro sin nombre de marca.
- **FR-39 Auditoría.** Se audita: pase abierto/atendido/cerrado, alerta enviada u omitida, responsable agregado/cambiado/quitado,
  captura validada o rechazada (quién y cuándo).
- **FR-40 Privacidad.** El teléfono del responsable no sale por la API a la consola completa (se muestra enmascarado salvo en su
  formulario); el teléfono del lead nunca va en una alerta; la captura solo la sirve una ruta autenticada con permiso.
- **FR-41 Registro en Renaser OS.** Cada entrega y funcionalidad con horario y estado, un estado por vez (regla del dueño).

## Casos de la entrega (evento gratuito y de pago)

Cada caso de `plan.md` §9 corre en **evento gratuito** y de **pago**. Gratuito: pase con resumen, alertas, cita; **no** hay cobro,
validación ni acceso VIP automático. De pago: además pago con Yape y cupo −1, acceso VIP solo, captura que pasa a persona, validación y rechazo.

## Criterios de aceptación

- **AC-01** R19 a R23 pasan sus pruebas literales en el escenario `cierre` (gratuito y de pago).
- **AC-02** Con las alertas apagadas y sin lista de responsables todo es idéntico a hoy (pruebas existentes sin editarse, salvo las
  de captura, que se ajustan a «ahora deriva»).
- **AC-03** La prueba de pantalla `e2e/playwright/tests/cierre.spec.ts` en verde (I-002): tarjeta del pase, alertas, «Pagos por
  validar» con «Validar», responsables y agenda.
- **AC-04** `scripts/verificar.sh` en 0; migraciones V73 y 039 solo aditivas; ningún nombre de marca, teléfono, precio ni enlace en el código.
- **AC-05** El token del bot no puede validar un pago (403) y el agente no tiene herramienta para hacerlo.
- **AC-06** Ninguna alerta ni mensaje sale a un número real durante las pruebas.

## Fuera de alcance

- Grupos G1 a G14 (spec aparte). Coach, scorecard, A/B e informe semanal (Sprint 4).
- Conciliación automática de capturas con OCR o banco; reconocimiento de la imagen por IA.
- Alertas por correo, SMS o llamada; un panel de turnos o guardias por horario.
- Pasarela distinta de Niubiz; cambiar el flujo de cobro de 022/023.
- Cobro de la cita (queda en una persona, como en 040).
- Encender nada en producción (lo hace Ricardo).

## Riesgos

| Riesgo | Respuesta |
|---|---|
| Meta rechaza o tarda en aprobar las plantillas de alerta (categoría o palabras como «código») | Textos sin `código`, `acceso`, `verificación` (README de `meta/plantillas`); se crean por API y se **editan**, no se borran; mientras no estén aprobadas las alertas quedan `OMITIDA` y el panel lo dice. |
| Un responsable nuevo no escribió nunca al número | Siempre plantilla; fuera de la ventana es lo único permitido. |
| El responsable contesta a la plantilla y el bot le responde como a un lead | La conversación `equipo` no entra a turnos (FR-15); se prueba. |
| `devolver_al_bot_min` cierra el pase antes de los 15 min | Se documenta: el cierre cancela las alertas; Ricardo decide el valor (Q-A5). |
| Guardar capturas de pago es dato personal | Retención de 30 días, privadas, borrado al resolver, solo con permiso; el aviso de privacidad (Ley 29733) lo revisa quien lleve el tema (Q-A3). |
| Validar mal un pago (monto o persona) | Confirmación con el monto, auditoría, y reembolso por la ruta existente. |
| Dos personas validan la misma captura | `Idempotency-Key` y estado de la captura: la segunda recibe «ya validada». |
| Número de migración ocupado | Se renumera al integrar (`git fetch -q origin && git ls-tree --name-only origin/main …`). |

## Preguntas para aclarar

Cada duda es de negocio y **no está en el Encargo**. Va primero la opción recomendada. Nada se decide por Kelin ni por Ricardo.

- **Q-A1 · Etapa tras validar un pago.** El Encargo dice «pasa a etapa Inscrito/VIP». Hoy, al pagar, el CRM confirma al asistente
  (`EntregaDePago.entregar` → `confirmar`, la entrada y los recordatorios dependen de eso) y la etapa calculada es **Confirmado**, que es más
  avanzada que Inscrito/VIP (`EtapaOportunidad.derivar`).
  1. **(Recomendada)** Dejarlo: pagar = Confirmado (incluye estar inscrito) y la ficha muestra la insignia «VIP». Porque no se toca la
     entrada ni los recordatorios, que funcionan y están en producción.
  2. Mostrar «Inscrito/VIP» hasta que la persona toque «Confirmo» y recién ahí «Confirmado». Cumple la palabra del Encargo, pero cambia cuándo se
     confirma al asistente y puede retrasar recordatorios.
  3. Agregar una etapa nueva «VIP» entre Inscrito y Confirmado. Es lo más claro para el equipo pero cambia el tablero, los filtros y los KPI.
- **Q-A2 · Quién es el «siguiente» y quién es «Kelin».** El Encargo dice «al responsable», «al siguiente» y «a Kelin». No dice cuántas
  personas hay ni si el jefe también es la primera de la lista.
  1. **(Recomendada)** Lista ordenada por marca (y por número si hace falta) con un rol `JEFE` marcado (Kelin). Alerta 1 = primero, 2 = segundo,
     3 = el `JEFE`. Porque cubre equipos de 1 a N personas sin código y Kelin se cambia desde el panel.
  2. Dos puestos fijos: «responsable» y «Kelin». Más simple, pero no deja un segundo suplente.
  3. Una lista por número de WhatsApp únicamente (sin lista por marca). Más corta de configurar para quien tiene un solo número, pero se repite si hay varios.
- **Q-A3 · Guardar la imagen de la captura.** Hoy el bot **no descarga** imágenes. Para validar «con un botón» alguien debe ver la captura.
  1. **(Recomendada)** Guardarla privada 30 días solo si la persona tiene un pago pendiente y borrarla al resolver. Porque quien valida
     compara monto y nombre sin salir del panel.
  2. No guardarla: la persona del equipo la mira en la app de WhatsApp Business (coexistencia) y en el panel solo aprueba. Cero dato
     guardado, pero se valida «a ciegas» en el panel y no sirve en números por YCloud sin la app.
  3. Guardarla hasta 90 días como evidencia contable. Mejor para auditoría, peor para privacidad.
- **Q-A4 · Qué recibe quien sube a VIP.** El Encargo dice «recibe el grupo VIP».
  1. **(Recomendada)** El enlace del grupo que el CRM puso a la **campaña VIP**, más su entrada, en el mismo aviso de pago. Porque el grupo por campaña ya existe y lo elige el código.
  2. Un grupo VIP único por marca, aparte del grupo de la campaña. Requiere un campo nuevo «grupo VIP» por marca.
  3. Dos grupos: el general del evento y el VIP. Más contacto con el lead, y más mensajes.
- **Q-A5 · Cuándo vence un pase sin atender.** `devolver_al_bot_min` devuelve al bot lo no atendido; si es menor que 15 min las alertas 2 y 3 nunca salen.
  1. **(Recomendada)** Mientras el pase tenga alertas pendientes no se devuelve al bot; después se aplica el valor de hoy. Porque el Encargo pide que a los 15 min llegue Kelin.
  2. Dejar el valor actual y avisar en el panel si choca con los minutos de las alertas.
  3. Sin devolución automática de pases: solo una persona los cierra.
- **Q-A6 · Horario de las alertas.** Un pase a las 2 a. m.
  1. **(Recomendada)** Alertas a toda hora (son para el equipo, no marketing), con opción en el panel de «silenciar de 22:00 a 07:00» por responsable. Porque el Encargo no pone horario y un pase de pago no debe esperar a la mañana.
  2. Solo en horario de oficina; el resto se acumula y avisa al abrir. Menos molestias, rompe «a los 5 y 15 min».
  3. A toda hora sin opción de silencio. Más simple, pero invasiva.
- **Q-A7 · Capturas rechazadas.** Qué ocurre cuando la captura no sirve.
  1. **(Recomendada)** Mensaje editable pidiendo otra o los datos del pago, el pase sigue abierto para una persona, la orden no cambia.
  2. Cerrar el pase y dejar que la persona vuelva a pagar por el menú.
  3. Anular la orden pendiente y liberar el cupo al instante. Libera cupos más rápido, pero castiga un error de captura.
- **Q-A8 · Quién valida.** El Encargo dice «un botón» sin decir quién.
  1. **(Recomendada)** Cualquier usuario de la consola con el permiso `pagos:validar` (Ricardo lo da), con su nombre en la auditoría.
  2. Solo Ricardo y Kelin.
  3. Cualquiera de la consola, sin permiso aparte.
- **Q-A9 · La agenda de Kelin.** Para configurarla faltan datos que solo Kelin tiene.
  1. **(Recomendada)** Kelin pasa: días y horas, duración de la cita, zona, número de WhatsApp desde el que se agenda y enlace de la videollamada;
     se cargan en el panel. Sin ellos no se activa la agenda.
  2. Cargar horarios de ejemplo y que Kelin los corrija en el panel antes de usarla.
  3. Conectar solo su Google y usar lo libre de su calendario como horario (requiere credenciales de Google y es más difícil de probar).
- **Q-A10 · Google de Kelin.** ¿Su calendario real entra en R23?
  1. **(Recomendada)** Sí, como segunda fase: primero la agenda propia (prueba literal) y luego conectar Google con una prueba única autorizada por Ricardo.
  2. No: la agenda propia basta (la «agenda de Kelin» es la del CRM).
  3. Sí desde el inicio, bloqueando la entrega hasta tener credenciales.
- **Q-A11 · Plantillas de alerta y su texto.** Quién las aprueba en Meta y en qué número.
  1. **(Recomendada)** Se crean por API desde `meta/plantillas/` (nombres de `plan.md` §6) en el número que atiende a la marca; Ricardo las envía a revisión.
  2. Que Kelin las cree a mano en el Administrador de WhatsApp (riesgo de idioma/variante regional, ver README de plantillas).
  3. Usar una sola plantilla para las tres alertas (menos para aprobar, pero un texto menos preciso).

## Aclaraciones de Ricardo (26/11/2026, nodo aclarar)

- **A-01 (Q-A1):** al validar el pago VIP, el lead queda en **Confirmado**, con la insignia «VIP» en la ficha. No se tocan la entrada ni los recordatorios.
- **A-02 (Q-A2):** las alertas usan una **lista ordenada de responsables** por marca (y por número si hace falta), con un rol **JEFE** (Kelin). La alerta 1 va al primero, la 2 al segundo y la 3 al JEFE. Se configura en el panel.
- **A-03 (Q-A3):** la imagen de la captura se guarda **privada 30 días**, solo si hay un pago pendiente, y se borra al resolver.
- **A-04 (Q-A6):** las alertas salen **a toda hora**. Cada responsable puede silenciarlas de 22:00 a 07:00.
- **A-05 (Q-A4):** quien paga la VIP recibe el **grupo de la campaña VIP**, junto con su entrada, en el mismo aviso de pago.
- **A-06 (Q-A5):** mientras un pase tenga alertas pendientes, **no vuelve al bot**. Después se aplica el valor de hoy.
- **A-07 (Q-A7, en palabras de Ricardo):** primero se **confirma el pago con la pasarela**, usando el identificador único de la orden de esa persona (cada persona tiene un código distinto). Si la pasarela no lo confirma, **la orden se anula y el cupo se libera**. Hay que reutilizar lo que ya existe en pagos y cupos (OrdenesPago, RecibirAvisoPago, vencimiento de reserva y liberación de cupo); nada se reescribe.
- **A-08 (Q-A8, en palabras de Ricardo):** hasta que la pasarela esté activa, **cualquier usuario de la consola** puede validar a mano, con su nombre en la auditoría. «Reutilizar es una regla»: si ya hay una ruta de validación o confirmación de pago, se usa esa, y no se crea un permiso nuevo.
- **A-09 a A-11 (Q-A9, Q-A10 y Q-A11, opción recomendada por indicación de Ricardo):**
  - La agenda se carga con los datos que pase Kelin y no se activa sin ellos.
  - Su Google Calendar va como segunda fase, con una prueba única que Ricardo autoriza.
  - Las plantillas se crean por API desde `meta/plantillas/` y Ricardo las envía a revisión.
