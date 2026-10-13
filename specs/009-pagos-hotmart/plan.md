# Implementation Plan: Pagos de eventos con Hotmart

**Branch**: `009-pagos-hotmart` | **Date**: 2026-10-13 | **Spec**: [spec.md](spec.md)

## Summary

Módulo nuevo `pagos` con el webhook de Hotmart (`/webhooks/hotmart`), la tabla de compras y la entrega o
anulación de la entrada. `POST /api/intake` gana el campo opcional `requierePago` para que un evento de pago no
emita la entrada al registrarse.

## Technical Context

- Java 25, Spring Boot 4.1.1, Jackson 3 (`tools.jackson`), Flyway, H2 en las pruebas.
- Hotmart webhook 2.0.0: `id`, `creation_date` (ms), `event`, `data.{product, buyer, purchase}`; token en la
  cabecera `X-HOTMART-HOTTOK`. Eventos de compra: `PURCHASE_APPROVED`, `PURCHASE_COMPLETE`, `PURCHASE_CANCELED`,
  `PURCHASE_REFUNDED`, `PURCHASE_CHARGEBACK`, `PURCHASE_PROTEST`, `PURCHASE_BILLET_PRINTED`, `PURCHASE_DELAYED`,
  `PURCHASE_EXPIRED`.
- La landing pone en el link del checkout `src` = slug del evento y `sck` = página y campaña; Hotmart los
  devuelve en `purchase.origin`. También rellena nombre, correo y teléfono del registro (`name`, `email`,
  `phonenumber`), así el pago se encuentra por teléfono o correo.

## Constitution Check

| Principio | Cómo se cumple |
|---|---|
| I. Consentimiento | Pagar no lo concede: quien pagó sin registrarse queda **sin** consentimiento, el gate no le escribe. Quien se registró conserva el de la landing. |
| II. Baja irreversible | No se toca: a un asistente en `BAJA` la entrada se le emite sin anunciar (`TicketService`). |
| III. QR sin datos | Se usa `TicketService` tal cual. |
| V. Autoridad CRM | La compra solo da o quita la entrada del CRM; no inventa condiciones. |
| VI. No romper producción | `requierePago` es opcional y tiene test de contrato (`IntakeIT`). V34 es solo aditiva. Apagado por defecto (`HOTMART_HOTTOK` vacío → 503). |
| VII. Ejecución verificable | Token verificado en tiempo constante, aviso idempotente, todo auditado. |
| Stack | UUIDv7 en `compra_hotmart`, contrato en `contracts/openapi-crm.yaml`, todo en español. |

**Tensión a revisar:** la constitución I dice que una inscripción conserva el consentimiento exigido por su
flujo. Para quien paga sin registrarse, el trámite es la compra en Hotmart (con sus términos), así que se
inscribe **sin** consentimiento de mensajes y solo recibe la entrada (transaccional) por correo. Si el equipo
prefiere no inscribirlo, basta con no llamar a `alta()` y dejar la compra con `COMPRA_HOTMART_SIN_ASISTENTE`.

## Project Structure

```
src/main/java/com/renaser/crm/renaser_crm/pagos/
  HotmartWebhookController.java   POST /webhooks/hotmart (token, tamaño, JSON)
  PagoHotmartService.java         aplica cada aviso (idempotente, auditado)
  AvisoHotmart.java               lo que se usa del cuerpo de Hotmart
  EstadoCompra.java               aviso → estado
  CompraHotmart(.java|Repository) compra_hotmart
  AvisoRecibido(.java|Repository) hotmart_aviso
  ProductoHotmart(.java|Repository) hotmart_producto
  HotmartProperties.java          renaser.hotmart.hottok
src/main/resources/db/migration/V34__pagos_hotmart.sql
api/dto/IntakeRequest.java, api/IntakeController.java   requierePago
attendee/AsistenteRepository.java                       findByEventoIdAndEmailIgnoreCase
shared/audit/Acciones.java                              4 acciones nuevas
deploy/compose.yaml, deploy/env.ejemplo                 HOTMART_HOTTOK
```

Dependencias del módulo: `attendee`, `ticketing`, `correo`, `shared`. Nadie depende de `pagos`
(`EstructuraModulithTest` lo verifica).

## Activar en producción

1. Respaldo de la base (V34 corre al arrancar).
2. En la instancia: `HOTMART_HOTTOK=<hottok>` en el `.env` y la línea en el `compose.yaml` (el despliegue
   automático solo cambia la imagen).
3. En Hotmart → Herramientas → Webhook: URL `https://crm.23-21-173-90.sslip.io/webhooks/hotmart`, versión 2.0.0,
   eventos de compra. Copiar el hottok de "Autenticación".
4. Probar con el botón de prueba de Hotmart: tiene que responder `200 IGNORADO` o `PROCESADO`.
