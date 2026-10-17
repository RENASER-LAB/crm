# Feature Specification: Pagos de eventos con Hotmart

Estado: borrador

**Feature Branch**: `009-pagos-hotmart`

**Created**: 2026-10-13

**Status**: Implementado, en revisión (PR)

**Input**: "Los eventos de pago se cobran con un link de Hotmart. Quien paga tiene que quedar en el CRM con su
entrada; primero se registra en la landing y después paga."

## Contexto

Las landings de los eventos (frente landing y videos, N4ND0) muestran botones de pago por entrada. Hoy el pago
ocurre afuera y el CRM no se entera: quien pagó no tiene entrada y quien se registró sin pagar sí la tiene.
Hotmart avisa cada compra con un webhook (versión 2.0.0) firmado con el *hottok* de la cuenta.

Flujo elegido: **registro y luego pago**. La landing registra a la persona con su consentimiento (como hoy), le
muestra el pago, y la entrada sale cuando Hotmart avisa que el pago se aprobó.

## User Scenarios & Testing

### User Story 1 - Quien se registró y paga recibe su entrada (Priority: P1)

Ana se registra en la landing de un evento de pago (acepta el consentimiento). La landing le muestra el botón
de Hotmart con sus datos ya escritos. Paga. Hotmart avisa al CRM y Ana recibe su QR por WhatsApp y por correo.

**Why this priority**: es el camino normal de un evento de pago; sin esto el CRM no sabe quién pagó.

**Independent Test**: `PagoHotmartIT.quienSeRegistroYPagaRecibeSuEntradaUnaSolaVez`.

**Acceptance Scenarios**:

1. **Given** un evento y un registro con `requierePago: true`, **When** llega el registro, **Then** responde
   201 sin tickets y no se programa el QR (la confirmación sí sale).
2. **Given** ese registro, **When** Hotmart avisa `PURCHASE_APPROVED` con `src` = slug del evento y el mismo
   teléfono (o el mismo correo), **Then** la compra queda `APROBADA`, asociada a Ana, y se le emite una entrada
   por día inscrito (QR por WhatsApp según el gate y por correo si dejó uno).
3. **Given** la compra ya aprobada, **When** Hotmart repite el aviso o manda `PURCHASE_COMPLETE`, **Then** no se
   emite otra entrada ni se crea otro asistente.

### User Story 2 - Quien paga sin registrarse igual puede entrar (Priority: P2)

Alguien recibe el link del checkout por otro lado y paga sin pasar por la landing.

**Independent Test**: `PagoHotmartIT.quienPagaSinRegistrarseQuedaInscritoSinConsentimiento`.

**Acceptance Scenarios**:

1. **Given** un pago aprobado de un teléfono que no está en el evento, **When** llega el aviso, **Then** se crea
   el asistente con los datos de Hotmart, inscrito en todos los días, **sin consentimiento** y sin plantilla de
   confirmación; se le emite la entrada (le llega por correo; el gate no le escribe por WhatsApp).
2. **Given** un pago sin teléfono y con un correo que no está inscrito, **Then** la compra queda guardada sin
   asistente y con una auditoría `COMPRA_HOTMART_SIN_ASISTENTE`, para revisarla a mano.

### User Story 3 - El reembolso quita la entrada (Priority: P2)

**Independent Test**: `PagoHotmartIT.elReembolsoCancelaYAnulaLaEntrada`.

**Acceptance Scenarios**:

1. **Given** una compra aprobada, **When** llega `PURCHASE_REFUNDED`, `PURCHASE_CHARGEBACK` o
   `PURCHASE_CANCELED` creado después, **Then** la compra cambia de estado, el asistente pasa a `CANCELADO` y sus
   entradas quedan invalidadas (salvo que tenga otra compra aprobada).
2. **Given** un aviso creado **antes** del último aplicado, **Then** se ignora (`IGNORADO`) y no cambia nada.

### User Story 4 - Compras sin evento identificable (Priority: P3)

**Independent Test**: `PagoHotmartIT.sinSrcUsaElProductoYSinEventoQuedaAnotada`.

1. **Given** una compra sin `src`, **When** su producto está en `hotmart_producto`, **Then** se asocia a ese evento.
2. **Given** una compra sin `src` y con un producto sin evento, **Then** se guarda sin evento y con
   `COMPRA_HOTMART_SIN_EVENTO`.

### Edge Cases

- Token incorrecto o ausente → `401`, nada se escribe. Sin `HOTMART_HOTTOK` → `503` (apagado).
- Aviso que no es de compra (por ejemplo `PURCHASE_OUT_OF_SHOPPING_CART`) o sin transacción → `IGNORADO`.
- Asistente en `BAJA`: la entrada se emite (tiene que poder entrar) pero no se anuncia (`TicketService`).
- `PURCHASE_PROTEST` (disputa) no quita la entrada: se espera el resultado (`REEMBOLSADA` o nada).
- Teléfono de Hotmart con código de país aparte (`checkout_phone_code`) → se une y se normaliza a E.164.

## Requirements

- **FR-001**: `POST /webhooks/hotmart` valida `X-HOTMART-HOTTOK` en tiempo constante contra `HOTMART_HOTTOK`.
- **FR-002**: Cada aviso se procesa una sola vez (por su `id`) y cada compra es una fila (por su `transaction`).
- **FR-003**: Un aviso más viejo que el último aplicado a la compra no cambia su estado.
- **FR-004**: El evento sale de `purchase.origin.src` (slug) o, si falta, de `hotmart_producto`.
- **FR-005**: La persona se busca por teléfono en el evento y, si no, por correo (solo si es una única persona).
- **FR-006**: Pago aprobado → entrada por día inscrito (`emitirSiFalta`), correo con la entrada si hay correo.
- **FR-007**: Pagar no concede consentimiento (constitución I): quien pagó sin registrarse queda sin
  consentimiento.
- **FR-008**: Reembolso, contracargo o cancelación de una compra aprobada → `CANCELADO` e invalidar entradas.
- **FR-009**: `POST /api/intake` acepta `requierePago` (opcional, constitución VI): en `true` no emite tickets ni
  manda la entrada por correo.
- **FR-010**: Se guarda solo lo necesario del comprador (nombre, correo, teléfono); ni documento ni dirección.
- **FR-011**: Todo cambio deja auditoría (`COMPRA_HOTMART`, `COMPRA_HOTMART_SIN_EVENTO`,
  `COMPRA_HOTMART_SIN_ASISTENTE`, `AVISO_HOTMART_IGNORADO`, `ASISTENTE_REGISTRADO` con origen `HOTMART`).

### Key Entities

- **CompraHotmart** (`compra_hotmart`): transacción, estado, último aviso y su fecha, evento, asistente, producto,
  oferta, monto, moneda, datos del comprador, `src`, `sck`.
- **AvisoRecibido** (`hotmart_aviso`): id del aviso ya procesado.
- **ProductoHotmart** (`hotmart_producto`): producto de Hotmart → evento.

## Success Criteria

- **SC-001**: Un pago aprobado de alguien registrado deja exactamente una entrada por día, aunque Hotmart repita.
- **SC-002**: Ningún asistente creado por una compra tiene consentimiento.
- **SC-003**: Un reembolso deja al asistente `CANCELADO` y sin entradas vigentes.
- **SC-004**: `./mvnw verify` pasa.

## Pendiente (fuera de este cambio)

- Pantalla en la consola para ver las compras y asociar productos a eventos (hoy, por SQL).
- La plantilla `confirmacion_registro` no distingue un evento de pago: si hace falta un texto que diga "falta tu
  pago", es otra plantilla aprobada por Meta.
- Activación en producción: `HOTMART_HOTTOK` en el `.env` de la instancia y la URL del webhook en Hotmart.
