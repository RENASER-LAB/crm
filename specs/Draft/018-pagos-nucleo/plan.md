# Plan técnico: núcleo de pagos con proveedor intercambiable

Spec: [spec.md](spec.md) · Fecha: 26/10/2026

## Idea central

Puertos y adaptadores (hexagonal) dentro del módulo `pagos` de Spring Modulith. El núcleo no conoce ninguna
pasarela; cada pasarela es una clase que implementa `ProveedorPago` y se registra sola. Cambiar o agregar
una pasarela = escribir esa clase, sus propiedades y pasar `ContratoProveedorPagoTest`. Nada más se toca.

```
                bot (ENLACE_PAGO)                 pasarela (aviso)
                       │                                 │
        POST /integracion/v1/ordenes-pago   POST /webhooks/pagos/{proveedor}/{cuentaId}
                       │                                 │
              ┌────────▼─────────┐              ┌────────▼─────────┐
              │ SolicitarCobro   │              │ RecibirAvisoPago │   ← casos de uso (aplicación)
              └────────┬─────────┘              └────────┬─────────┘
                       │      ┌──────────────────┐       │
                       ├─────►│ OrdenPago (dom.) │◄──────┤             ← reglas puras, sin Spring
                       │      └──────────────────┘       │
                       ▼                                 ▼
              «puerto» ProveedorPago  ◄── RegistroProveedores ──►  SimuladorPago | (NiubizPago) | (BcpPago)
                                                         │
                                            PagoConfirmado (evento de dominio)
                                                         │
                         attendee/ticketing escuchan → entrada + confirmar + recordatorios
```

## Paquetes (`com.renaser.crm.renaser_crm.pagos`)

| Paquete | Contenido | Depende de |
| --- | --- | --- |
| `pagos.dominio` | `Dinero`, `OrdenPago`, `EstadoOrden`, `CuentaCobro`, `CodigoOrden`, `DatosFiscales`, excepciones | Nada (Java puro) |
| `pagos.aplicacion` | Casos de uso: `SolicitarCobro`, `RecibirAvisoPago`, `ReconciliarPendientes`, `VencerOrdenes`, `CambiarCuentaActiva`; puertos de salida: `ProveedorPago`, `EmisorComprobantes`, `OrdenesPago`, `CuentasCobro`, `AvisosPago` | `dominio` |
| `pagos.proveedores` | `RegistroProveedores`, `SimuladorPago` (+ `SimuladorProperties`) | `aplicacion` |
| `pagos.infra` | Repositorios JPA/JDBC, `RelojSistema` | `aplicacion` |
| `pagos.web` | `WebhookPagosController`, `OrdenesPagoIntegracionController`, `CuentasCobroAdminController`, `SimuladorController` (solo con la propiedad activa) | `aplicacion` |
| `pagos` (raíz) | `PagoConfirmado`, `PagoAnulado` (eventos publicados), API pública del módulo | — |

Hotmart (`PagoHotmartService`) se queda donde está; migrarlo a un adaptador es un trabajo aparte.

## SOLID aplicado

- **S**: cada caso de uso es una clase con un método público. `OrdenPago` solo guarda reglas de estado;
  traducir un aviso es trabajo del adaptador, no de la orden.
- **O**: agregar una pasarela no modifica el núcleo. `RegistroProveedores` recibe `List<ProveedorPago>` por
  inyección y los indexa por `codigo()`.
- **L**: todo adaptador pasa la misma prueba de contrato (`ContratoProveedorPagoTest`, abstracta). Si la pasa,
  se puede usar en lugar de cualquier otro.
- **I**: `ProveedorPago` tiene solo lo que todos pueden hacer: `crearCobro`, `leerAviso`, `consultar`. Lo
  opcional va en interfaces aparte (`ProveedorConReembolso`, sin implementar todavía).
- **D**: los casos de uso dependen de puertos (`OrdenesPago`, `ProveedorPago`, `Reloj`), no de JPA ni de HTTP.
  Spring arma las piezas en `PagosConfig`.

## Modelo de dominio

```java
public record Dinero(BigDecimal monto, Currency moneda) {
  // escala 2 exacta: setScale(2, RoundingMode.UNNECESSARY) → si no entra, excepción, nunca redondeo silencioso
  // monto > 0; suma/igualdad solo con la misma moneda
}

public enum EstadoOrden { PENDIENTE, PAGADA, VENCIDA, ANULADA, REEMBOLSADA;
  // transiciones cerradas:
  // PENDIENTE → PAGADA | VENCIDA | ANULADA
  // VENCIDA   → PAGADA            (pago tardío: el dinero ya entró, se respeta)
  // PAGADA    → REEMBOLSADA
}

public final class OrdenPago {           // agregado
  UUID id; CodigoOrden codigo; UUID asistenteId, campanaId, eventoId, cuentaCobroId;
  String proveedor; Dinero importe; EstadoOrden estado; Instant creadaEn, venceEn, pagadaEn;
  String referenciaProveedor; String claveIdempotencia; DatosFiscales datosFiscales; // opcional
  Instruccion instruccion;              // lo último que devolvió el proveedor (QR/código), para no volver a pedirlo

  ResultadoAviso aplicar(AvisoPago aviso, Instant ahora) // valida importe, transición; devuelve qué pasó
  boolean vencer(Instant ahora)
}
```

`ResultadoAviso` es un enum (`PAGADA`, `YA_ESTABA`, `MONTO_DISTINTO`, `TARDIO_PAGADA`, `REEMBOLSADA`,
`TRANSICION_INVALIDA`). El caso de uso decide qué publicar según ese resultado: sin `if` repartidos.

## Puerto del proveedor

```java
public interface ProveedorPago {
  String codigo();                                     // "SIMULADOR", "NIUBIZ", …
  Instruccion crearCobro(SolicitudCobro solicitud);    // id orden, código, importe, vence, cuenta → QR/código/enlace
  AvisoPago leerAviso(AvisoCrudo crudo, CuentaCobro cuenta) throws FirmaInvalida; // verifica firma y normaliza
  EstadoCobro consultar(String referenciaProveedor, CuentaCobro cuenta);           // para la reconciliación
}
```

- `Instruccion`: `tipo` (`QR_IMAGEN`, `CODIGO`, `ENLACE`), `valor`, `imagenPng` (opcional), `venceEn` y
  `textoParaPersona`.
- `AvisoPago`: `idAviso`, `referenciaProveedor` o `codigoOrden`, `tipo` (`PAGADO`, `REEMBOLSADO`, `ANULADO`),
  `importe`, `medio`, `numeroOperacion` y `ocurridoEn`.
- Las credenciales salen de `CuentaCobro.referenciaCredenciales`, que es el nombre de un secreto (variable de
  entorno o SSM), y las resuelve un `ResolutorSecretos`. Nunca van en la base.

## Resiliencia

| Riesgo | Medida |
| --- | --- |
| Aviso perdido | `ReconciliarPendientes` (ShedLock, cada 5 min): consulta las órdenes `PENDIENTE` de más de 2 min y menos de 48 h |
| Aviso repetido | Clave única `(proveedor, id_aviso)` en `aviso_pago`. Se guarda primero y se procesa después; si se repite, responde 200 sin hacer nada |
| Avisos simultáneos | `SELECT … FOR UPDATE` sobre la orden dentro de la transacción |
| Doble pedido del bot | `clave_idempotencia` = hash(sujeto, campaña) + índice único parcial de una sola `PENDIENTE` por asistente y campaña |
| Pasarela lenta o caída | `RestClient` con espera de conexión de 3 s y de lectura de 5 s, 2 reintentos con espera creciente solo en operaciones idempotentes; si falla, la orden queda sin instrucción y el bot reintenta |
| Efectos después del pago | `PagoConfirmado` se publica dentro de la transacción y lo escuchan `@TransactionalEventListener(AFTER_COMMIT)` con `REQUIRES_NEW` (patrón del proyecto, memoria «Bot AFTER_COMMIT»). La entrada y la confirmación son idempotentes |
| Monto manipulado | El importe del aviso se compara con el de la orden con `Dinero.equals`. Si no coincide, no se paga y se audita |
| Montos con decimales | Solo `BigDecimal` con `numeric(12,2)`; nunca `double` |
| Secretos | Solo el nombre del secreto en la base; la firma del webhook se compara en tiempo constante (como en Hotmart) |

## Cambios fuera del módulo

- `attendee`/`ticketing`: un listener de `PagoConfirmado` que emite la entrada y llama a `confirmar(...,
  "PAGO_APROBADO")` (lo mismo que hace la spec 017 para Hotmart). Un listener de `PagoAnulado` que cancela.
- `ConsultasConversacion.pagoConfirmado()`: une `compra_hotmart` y `orden_pago`. Es un puerto de lectura
  `EstadoPagoAsistente` que el módulo `pagos` expone, para no consultar sus tablas desde afuera.
- `campanas`: `modo_cobro` en `Campana` y `CondicionesCampana`; la validación del enlace depende del modo.
- `crm-ui`: `campana-form.ts` (el selector y la validación), la etiqueta en el tablero del evento y la pantalla
  Ajustes → Cobros.
- `conversation-service`: la acción `ENLACE_PAGO` pide la instrucción si `modo_cobro = CRM` (cliente HTTP con
  espera corta). El contrato va en `contracts/`.

## Orden de trabajo (para tasks.md)

1. Dominio + pruebas de unidad (`Dinero`, `OrdenPago`, `EstadoOrden`).
2. Migración V43 (o la siguiente libre) + repositorios.
3. Puerto + registro + simulador + `ContratoProveedorPagoTest`.
4. Casos de uso + webhook + controlador de integración + pruebas de integración AC-01 a AC-09.
5. Eventos y listeners + `EstadoPagoAsistente` + AC-13.
6. Tareas programadas (reconciliar y vencer).
7. Campañas (`modo_cobro`) + consola (formulario, tablero, Ajustes → Cobros).
8. Bot (`ENLACE_PAGO`) + contrato + pruebas.
9. Prueba de punta a punta en ensayo con el simulador.

## Riesgos

- El agujero de la duda D1 (spec 017) hay que cerrarlo antes de activar «Cobro del CRM» en producción.
- El simulador nunca se habilita en producción: `pagos.simulador.habilitado=false` por defecto, y el arranque
  falla si está activo con el perfil `prod`.
