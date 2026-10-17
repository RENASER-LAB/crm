# Tasks: Pagos de eventos con Hotmart

**Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

- [x] T001 V34: `compra_hotmart`, `hotmart_aviso`, `hotmart_producto` (aditiva, compatible con H2).
- [x] T002 `AvisoHotmart.desde(JsonNode)`: lee id, aviso, fecha, transacción, producto, oferta, precio, comprador y origen.
- [x] T003 `EstadoCompra.deAviso`: los 9 avisos de compra; el resto se ignora.
- [x] T004 `HotmartWebhookController`: 503 apagado, 401 token, 400 cuerpo, 413 tamaño, 200 con el resultado.
- [x] T005 `PagoHotmartService`: deduplicar por id, una fila por transacción, ignorar avisos viejos.
- [x] T006 Pago aprobado: evento por `src` o producto; persona por teléfono o correo; entradas y correo.
- [x] T007 Pago sin registro: asistente sin consentimiento, sin confirmación, con su entrada.
- [x] T008 Reembolso/contracargo/cancelación: `CANCELADO` e invalidar entradas, salvo otra compra aprobada.
- [x] T009 `requierePago` en `IntakeRequest` y en `IntakeController` (sin tickets ni correo) + test de contrato.
- [x] T010 Contrato `contracts/openapi-crm.yaml`: `/webhooks/hotmart` y `requierePago`.
- [x] T011 Configuración: `renaser.hotmart.hottok`, `HOTMART_HOTTOK` en `deploy/compose.yaml` y `deploy/env.ejemplo`.
- [x] T012 Pruebas: `HotmartWebhookControllerTest` (5), `PagoHotmartIT` (5), `IntakeIT` (+1), `EstructuraModulithTest`.
- [ ] T013 Activar en producción (plan §Activar en producción) — después de fusionar, fuera del día de un evento.
