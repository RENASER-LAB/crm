# Cupos por campaña con reserva temporal y lista de espera

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

**Fecha:** 27/10/2026 · **Dueño:** Ricardo · **Depende de:** spec 018 (núcleo de pagos), spec 022 (pasarela real; ver «Al juntar con la 022»)

## Objetivo

Que una campaña con cupos **no venda más lugares de los que tiene**, con la experiencia de un cine o una ticketera:
al elegir pagar se **separa un cupo por un tiempo**; si no paga a tiempo el cupo se suelta; si no queda ninguno, la persona
recibe una explicación amable y entra a una **lista de espera**. Lo principal es **prevenir** (no crear la orden, que el
link o el CIP venzan junto con la reserva) y solo en último caso **devolver** un pago que se escapó.

## Contexto

- `Campana.cupos` / `CondicionesCampana.cupos` (`null` = sin límite) se guarda desde la spec 011 pero **nadie lo aplica**:
  una campaña de 18 cupos con 20 personas pagando aceptaría los 20 pagos.
- La orden de pago (spec 018) vence a las 24 h y la entrada se emite al pagar, sin mirar el aforo.
- Un evento tiene varias campañas y **cada campaña pone sus cupos por su cuenta** (por ejemplo, una por día en un evento
  diario).

## Alcance

1. **Cupos por campaña.** Cada campaña con `cupos` cuenta lo suyo: `ocupados + reservados vigentes <= cupos`. `null` = sin
   límite y todo funciona exactamente como antes (la orden vale 24 h, no se escribe ninguna fila de cupo).
2. **Reserva temporal al elegir pagar.** Al pedir su instrucción de pago se separa un cupo:
   - **10 min** si paga con Yape o tarjeta (link);
   - **60 min** si paga con código CIP (PagoEfectivo: banca por internet o agente).

   Los dos tiempos se configuran **por campaña** (`campana.reserva_link_min`, `campana.reserva_cip_min`, 1 a 1440; `NULL` =
   el valor por defecto de `renaser.cupos.reserva-link: 10m` y `reserva-cip: 60m` en `application.yaml`). Se cambian con
   `PUT /api/campanas/{id}/cupos/reserva`.
3. **Sin cupo no hay orden.** Si no queda cupo libre no se crea la orden, no se le pide nada a la pasarela y la persona queda
   en la lista de espera. El bot se lo explica con amabilidad.
4. **La orden vence cuando vence la reserva**, y el link o el CIP de la pasarela reciben ese mismo `venceEn`, así que la
   pasarela rechaza un pago tardío. Con Yape, la spec 022 verifica además que la orden siga `PENDIENTE` y vigente antes de
   autorizar.
5. **Red de seguridad.** Si aun así llega un pago confirmado sin cupo (por ejemplo, por diferencia de reloj con la pasarela)
   la orden queda `REEMBOLSADA`, **no se emite entrada**, se **devuelve** con `ProveedorPago.devolver(orden, motivo)`, la
   persona recibe un mensaje de disculpas con el monto devuelto y queda **primera** en la lista de espera.
6. **Lista de espera.** Quien no alcanzó cupo espera en orden de llegada; pasa delante quien **ya había reservado o pagado
   antes** (se le venció el tiempo o se le devolvió el pago) y no pierde su lugar si vuelve a pedir. Cuando se suelta un cupo
   (reserva vencida, «No podré» o cancelación) se le ofrece **solo al primero**, y **solo si su ventana de 24 h de WhatsApp
   está abierta**. Si está cerrada no se manda nada: el cupo queda libre para quien llegue y, si esa persona escribe después,
   se le dice si hay cupo. Con pago se le reserva el cupo y se le manda su instrucción; si es gratuito se le inscribe y se le
   emite la entrada.
7. **Eventos gratuitos con cupos.** La inscripción ocupa el cupo al instante, sin reserva. Lleno, el mismo mensaje de «no hay
   aforo» y la lista de espera. Quien espera no tiene entrada (`PoliticaEntrada` consulta la lista).
8. **Aviso cuando vence la reserva.** Se le avisa a la persona (su ventana está abierta porque acaba de pedir pagar; aun así
   se verifica antes de enviar y, si está cerrada, no se manda nada): «Se venció el tiempo para tu pago (N minutos) y liberamos
   tu cupo. Si todavía quieres ir, te genero un nuevo pago.» con el botón **«Generar otro»**. N es el tiempo configurado en la
   campaña.
9. **«Generar otro» o pedir un nuevo link o código.** Con cupo libre recibe una reserva nueva con su instrucción, como la primera
   vez. Sin cupo recibe un mensaje solidario que no culpa a nadie: «Lo sentimos mucho, [nombre], los cupos de [campaña] se
   acaban de llenar 😔. Te dejamos primero en la lista de espera: si se libera un lugar, te aviso por aquí. Gracias por tu
   interés en RENASER 🙌.» («primero» solo si ya había reservado antes; si no, «en la lista de espera»). Si el evento tiene
   otras campañas con cupo, se mencionan como alternativa. **El texto lo arma el bot** con los datos que manda el CRM (nombre,
   campaña, alternativas, si pasa primero); el modelo no inventa nada.
10. **Consola.** `GET /api/campanas/{id}/cupos` devuelve `cupos`, `ocupados`, `reservados`, `libres` y `enEspera`. **Queda
    pendiente** mostrarlo en la ficha de la campaña de Angular y el campo para editar los minutos de reserva (ver «Pendiente»).

## Decisiones y su porqué

- **D1. El cupo es una fila por persona y campaña que cambia de estado** (`RESERVADO → OCUPADO → LIBERADO`) en la tabla
  `crm.cupo` (V49, `UNIQUE (campana_id, asistente_id)`). Así «ya había reservado antes» sale solo de que la fila existe y no hay
  que sincronizar contadores que se desfasen.
- **D2. Una reserva vencida deja de contar en el instante de su vencimiento**, aunque su fila siga `RESERVADO`. El cupo queda
  libre al segundo exacto sin depender de que corra la tarea; la tarea solo cierra la fila y avisa.
- **D3. La orden y la reserva vencen juntas.** `orden.venceEn = reserva.venceEn` y ese mismo valor se le pasa a la pasarela. Si
  no fuera así, una orden viva con la reserva muerta permitiría un pago sin cupo.
- **D4. La red de seguridad devuelve en vez de aceptar.** Un pago que ya entró no se puede «no recibir»; se revierte
  (`PAGADA → REEMBOLSADA`), se devuelve y se disculpa. La devolución queda anotada en `crm.devolucion` en la misma
  transacción, así no se pierde si la pasarela no responde.
- **D5. Nada proactivo fuera de la ventana de 24 h** (hay miedo a un baneo de WhatsApp). Los tres mensajes que el CRM manda
  por iniciativa propia (reserva vencida, oferta a la lista, devolución) usan texto libre, con origen `A_PEDIDO` (responde a
  algo que la persona pidió), y los dos primeros verifican la ventana antes de enviar. El de devolución pasa por el gate: si la
  ventana se cerró, no sale.
- **D6. Quien ya perdió un cupo pasa delante** en la lista: el sistema le falló (o se le acabó el tiempo), y es lo justo y lo que
  hacen las ticketeras.
- **D7. El tiempo de reserva se elige por cómo paga** (link o CIP) y viaja en `medio_pago` del cobro (`LINK` por defecto).

## Flujo

```
Persona elige pagar ──► SolicitarCobro.para(persona, campaña, medio)
   │  ¿ya tiene orden PENDIENTE vigente?  sí ──► la misma instrucción (idempotente)
   │  ¿hay cuenta de cobro?               no ──► SIN_CUENTA
   │  Cupos.reservar  (bloquea la campaña)
   │     ├─ hay cupo ──► RESERVADO hasta ahora+10/60 min ──► orden con venceEn = fin de la reserva ──► pasarela
   │     └─ no hay   ──► lista de espera ──► SIN_CUPO ──► el bot explica el «no hay aforo»

Pasa el tiempo ──► TareaDeCupos (cada 30 s) ──► Cupos.liberarVencida (bloquea la campaña)
   ├─ cupo LIBERADO ──► ReservaVencida ──► (misma transacción) la orden pasa a VENCIDA
   ├─ AFTER_COMMIT ──► aviso «Se venció…» con «Generar otro»   (solo con la ventana abierta)
   └─ AFTER_COMMIT ──► CupoLiberado ──► oferta al primero de la lista (solo con la ventana abierta)

Llega un aviso de pago ──► RecibirAvisoPago.aplicar (bloquea la campaña, luego la orden)
   ├─ Cupos.confirmarPago ok ──► RESERVADO/LIBERADO ──► OCUPADO ──► entrega la entrada
   └─ SIN_CUPO ──► orden REEMBOLSADA + devolución PENDIENTE + primera en espera
                   AFTER_COMMIT ──► proveedor.devolver ──► mensaje de disculpas
                   (la tarea reintenta cada minuto lo que no salió)
```

## Concurrencia: por qué no hace falta un broker

Es un monolito con **una sola base de datos**, y la base es el árbitro:

- **No vender dos veces el mismo cupo.** Reservar, ocupar y confirmar un pago empiezan con `SELECT id FROM crm.campana WHERE id = ?
  FOR UPDATE`, cuentan (`OCUPADO` + `RESERVADO` con `vence_en > ahora`) y escriben **en la misma transacción**. Dos personas que
  piden el último cupo a la vez hacen fila en el candado: la segunda, al entrar, ya cuenta la reserva de la primera. Es el
  mismo patrón que `CoordinacionCRM` y las órdenes (`paraActualizar`). Probado con 20 hilos reales contra PostgreSQL.
- **Sin interbloqueos.** Orden de candados en todo el código: **primero la campaña, después la orden** (`RecibirAvisoPago`,
  `TareasDePago.vencer`, `Cobros`). Dos transacciones nunca se esperan en círculo.
- **Lo asíncrono** (soltar reservas vencidas, avisar a la lista, devolver) va con lo que el repo ya usa: eventos de Spring
  (`@TransactionalEventListener` `AFTER_COMMIT`, así nada sale sobre una transacción que podría deshacerse) y tareas
  `@Scheduled` **idempotentes** (cada reserva se cierra en su transacción con la campaña bloqueada; una segunda pasada ya no la
  encuentra `RESERVADO`; con varias instancias gana la que bloquea primero). El estado que no puede perderse (la devolución
  pendiente) vive en una tabla, no en un mensaje en vuelo.
- **Por qué un broker (RabbitMQ, Kafka) no aporta**: nada se reparte entre servicios, el volumen son decenas de eventos y lo que
  protege la consistencia es el candado de la base, que un broker no sustituye. Agregarlo sumaría un servicio que operar, otra
  forma de fallar y el problema de «exactamente una vez» que la tabla `devolucion` y las tareas idempotentes ya resuelven.

## Criterios de aceptación (todos con evento de pago y gratuito)

1. **20 personas a la vez, 18 cupos:** exactamente 18 reservas y 18 órdenes; las otras 2 reciben «no hay aforo» y quedan en
   lista de espera (`CuposConcurrenciaIT`, 20 hilos con PostgreSQL; e2e caso 1). Lo mismo en un evento gratuito.
2. **Una reserva vence sin pago:** el cupo se suelta, la orden queda `VENCIDA`, la persona recibe el aviso con «Generar otro» y el
   primero de la lista (con la ventana abierta) recibe la oferta (`CuposYReservaIT`; e2e caso 2).
3. **Pago tarde con el cupo ya tomado por otro:** la pasarela simulada rechaza el link o el CIP vencido (`409 RECHAZADO_VENCIDO`),
   no se acepta el pago y, si la persona pide de nuevo, recibe la explicación de aforo y queda primera en la lista (caso 3).
4. **Red de seguridad:** un pago confirmado sin cupo se devuelve con `devolver`, sale el mensaje de devolución, no se emite
   entrada y la persona queda primera en la lista (caso 4).
5. **Pago dentro del tiempo:** `PAGADA`, se emite la entrada y el cupo pasa de reservado a ocupado (caso 5).
6. **Evento gratuito con cupos lleno:** «no hay aforo» y lista de espera; al cancelar alguien, el primero recibe la oferta, queda
   inscrito y recibe su entrada si su ventana está abierta; con la ventana cerrada no se manda nada y el cupo queda libre (caso 6).
7. **Campaña sin cupos (`null`):** nada cambia: sin filas de cupo y orden de 24 h (caso 7).
8. **Dos campañas del mismo evento con cupos distintos:** cada una cuenta los suyos (caso 8).
9. **«Generar otro»:** con cupo libre, reserva nueva con su instrucción; sin cupo, mensaje solidario con las alternativas que
   tengan lugar; si ya había reservado antes queda primera; si ya estaba en la lista, conserva su lugar.
10. `./mvnw -o -B verify` en H2 (sin `TEST_CRM_JDBC_URL`), la suite del bot, `ruff` y la e2e `probar_integracion_crm.py` pasan.

## Verificación

- `CuposYReservaIT` (H2, reloj que se mueve, simulador de pagos, mensajes capturados): casos 2 a 8 y «Generar otro».
- `CuposConcurrenciaIT` (solo con `TEST_CRM_JDBC_URL`, 15435): caso 1 con hilos de verdad, de pago y gratuito.
- `conversation-service/tests/unit/test_sin_aforo.py`: los textos del bot.
- `conversation-service/tools/probar_integracion_crm.py` (`probar_cupos`): casos 1 a 8 por HTTP entre el bot y el CRM.

## Al juntar con la 022 (Niubiz)

- `ProveedorPago.devolver(OrdenPago orden, String motivo)` está definido en el puerto como método por defecto que lanza
  `UnsupportedOperationException`, e implementado solo en el `SimuladorPago`. **Niubiz no lo implementa todavía**: la API de
  anulación solo cubre órdenes pendientes y la spec 022 deja los reembolsos fuera de alcance; hace falta la API de devolución o
  anulación de una transacción ya liquidada (o un proceso manual avisado al equipo). Mientras tanto la devolución queda
  `PENDIENTE` y se reintenta sin perderse (visible en `crm.devolucion`).
- **Vencimiento del CIP / link en Niubiz:** `NiubizPasarela.crearCobro` ya manda `venceEn` de la orden como vencimiento del
  link; con la reserva de 10 min el link vence a los 10 min. Verificar en el sandbox que Niubiz rechaza el pago pasada esa hora
  (la doc no lo detalla) y definir el CIP de PagoEfectivo con `medio_pago=CIP` (60 min), que hoy el bot no ofrece como opción.
- Si la 022 define `devolver` con otra firma, ajustar el puerto y `Devoluciones` (único llamador).
- El orden de candados (campaña, luego orden) debe respetarse en el código nuevo de la 022 que toque órdenes y cupos.

## Supuestos

- La campaña de una persona se resuelve como en `Cobros` (su atribución o la única que cobra) y, en un evento gratuito, por su
  atribución o la única con cupos (si hay varias sin atribución, la primera con lugar).
- El bot todavía no pregunta «¿Yape/tarjeta o CIP?»; `POST /cobros` acepta `medio_pago` y por defecto es `LINK` (10 min).
- El mensaje de devolución se manda como texto libre; si la ventana ya se cerró, el gate lo rechaza y no se reintenta (nada
  proactivo).
- Al cancelar o dar de baja a alguien (por cualquier camino) se liberan sus cupos y se le saca de las listas.
- Un pago que llega con la reserva vencida **pero con el cupo todavía libre** se acepta (vuelve a tomar el cupo): el dinero ya
  entró y a nadie se le quitó nada.

## Pendiente

- **Consola Angular:** mostrar «ocupados / reservados / libres / en espera» en la campaña y editar los minutos de reserva. El
  endpoint existe; falta la pantalla.
- Opción «¿Yape/tarjeta o CIP?» en el bot para usar `medio_pago=CIP`.
- Que el equipo vea y atienda la lista de espera desde la consola (hoy solo se atiende sola, por cupo liberado).
