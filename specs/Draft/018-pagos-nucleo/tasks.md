# Tareas: núcleo de pagos con simulador

Spec: [spec.md](spec.md) · Plan: [plan.md](plan.md) · Rama: `feat/018-pagos-nucleo` (sobre `fix/pago-confirma-asistencia`, PR #38)

Cada fase termina con sus pruebas en verde. Toda fase que toca el flujo de una persona se prueba con evento
**gratuito y de pago** (regla del proyecto: aceptación + e2e + varios casos).

## F1 · Dominio (Java puro, sin Spring)
- [ ] T01 `pagos.dominio.Dinero`: `BigDecimal` con escala 2 exacta (`RoundingMode.UNNECESSARY`), > 0, moneda ISO
- [ ] T02 `EstadoOrden` con transiciones cerradas; `ResultadoAviso`
- [ ] T03 `OrdenPago` (agregado): crear, aplicar aviso (monto, transición, tardío), vencer
- [ ] T04 `CodigoOrden` legible y sin caracteres ambiguos; `DatosFiscales` opcionales
- [ ] T05 `CuentaCobro` con vigencia; pruebas de unidad de todo F1

## F2 · Persistencia
- [ ] T06 Migración V45: `cuenta_cobro` (una activa), `orden_pago` (una PENDIENTE por asistente y campaña), `aviso_pago` (única por proveedor e id), `campana.modo_cobro`
- [ ] T07 Repositorios JDBC (`OrdenesPago`, `CuentasCobro`, `AvisosPago`) con bloqueo `FOR UPDATE`

## F3 · Puerto del proveedor y simulador
- [ ] T08 `ProveedorPago`, `SolicitudCobro`, `Instruccion`, `AvisoPago`, `EstadoCobro`, `FirmaInvalida`
- [ ] T09 `RegistroProveedores` (por código; desconocido = error claro)
- [ ] T10 `SimuladorPago` (HMAC-SHA256 con secreto de la cuenta) + `pagos.simulador.habilitado`
- [ ] T11 `ContratoProveedorPagoTest` (abstracta) + `SimuladorPagoContratoTest`

## F4 · Casos de uso y web
- [ ] T12 `SolicitarCobro` (idempotente por persona y campaña; reusa la pendiente vigente)
- [ ] T13 `RecibirAvisoPago` (guarda primero, descarta repetidos, monto distinto no paga, tardío sí)
- [ ] T14 `CambiarCuentaActiva` con historial
- [ ] T15 `POST /webhooks/pagos/{proveedor}/{cuentaId}`, `POST /api/integracion/v1/ordenes-pago`, `/api/admin/cobros`, simulador de prueba (404 si apagado)

## F5 · Efectos del pago
- [ ] T16 `PagoConfirmado`/`PagoAnulado` → entrada + confirmar / cancelar (como Hotmart)
- [ ] T17 `PagosConfirmadosCrm` suma las órdenes `PAGADA` (R0 y `pago_confirmado` del bot)

## F6 · Resiliencia
- [ ] T18 `ReconciliarPendientes` y `VencerOrdenes` (`@Scheduled` + ShedLock)

## F7 · Campaña, consola y bot
- [ ] T19 `campana.modo_cobro` en dominio, API y formulario («¿Cómo se cobra?»; con CRM el enlace no es obligatorio)
- [ ] T20 Ajustes → Cobros (cuenta activa e historial); etiqueta Gratuito / De pago / Mixto en el evento
- [ ] T21 Bot: `ENLACE_PAGO` con «Cobro del CRM» pide la instrucción de la persona; con «Enlace externo», como hoy

## F8 · Verificación
- [ ] T22 IT de aceptación AC-01…AC-16 (gratuito y de pago)
- [ ] T23 e2e bot↔CRM (`probar_integracion_crm.py`): inscribirse, recibir código, pagar con el simulador, entrada y recordatorios
- [ ] T24 e2e consola (Playwright): campaña con «Cobro del CRM», cuenta activa, persona pagada
- [ ] T25 Suites completas (CRM, bot, consola) y, si cambia el bot, escenarios con DeepSeek
