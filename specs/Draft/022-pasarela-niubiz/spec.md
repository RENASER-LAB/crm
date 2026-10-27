# Pasarela de pago real: Niubiz con Pago Link Integrado

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

**Fecha:** 27/10/2026 · **Dueño:** Ricardo · **Depende de:** spec 018 (núcleo de pagos, puerto `ProveedorPago`)

## Objetivo

Que el CRM cobre las entradas de S/ 30 a S/ 80 con **Niubiz** sin cambiar nada del núcleo de pagos: el bot manda un
enlace de pago por WhatsApp, la persona paga, Niubiz confirma, y el CRM marca la orden `PAGADA`, emite la entrada y
programa los mensajes. Regla R0 intacta: **sin pago confirmado por Niubiz no hay entrada**, y una captura de pantalla
nunca confirma nada.

## Contexto

- La spec 018 dejó un puerto (`ProveedorPago`: `crearCobro`, `leerAviso`, `consultar`), un simulador solo para dev y
  pruebas, avisos idempotentes (`aviso_pago`), reconciliación cada 5 min y varias cuentas de cobro con historial.
- El dueño eligió Niubiz (27/10/2026). Falta la afiliación; por eso la pasarela se entrega **apagada** y probada contra un
  Niubiz falso que habla HTTP con las rutas de la documentación.
- La documentación de Niubiz tiene huecos (ver «Lo que la documentación no dice»). El diseño no depende de ellos: la
  firma del callback es una capa extra, no la única defensa.

## Referentes (documentación oficial, consultada el 27/10/2026)

Portal: [desarrolladores.niubiz.com.pe](https://desarrolladores.niubiz.com.pe/) (índice máquina-legible en `/llms.txt`).

- Producto: [Pago Link Integrado](https://desarrolladores.niubiz.com.pe/docs/pago-link-integrado) (exige tener ya una
  solución Niubiz: Pago Web, Pago App, Pago Programado o Telepago).
- Seguridad: [API de Seguridad](https://desarrolladores.niubiz.com.pe/docs/api-de-seguridad-6) · `GET /api.security/v1/security`,
  Basic `usuario:clave`, responde `201` con el token en texto plano.
- Crear: [API de Creación de Orden Única](https://desarrolladores.niubiz.com.pe/docs/api-de-creación-de-orden-única) ·
  `POST /api.ordermgmt/api/v1/order/create/{merchantId}`.
- Consultar: [Consulta por External ID](https://desarrolladores.niubiz.com.pe/docs/api-de-consulta-por-external-id) ·
  `GET /api.ordermgmt/api/v1/order/query/{merchantId}/external/{externalId}`.
- Aviso: [API Callback de Pago Link](https://desarrolladores.niubiz.com.pe/docs/api-callback-de-pago-link).
- Anulación (no se usa): [Anulación de Orden](https://desarrolladores.niubiz.com.pe/docs/api-de-anulación-de-orden) · solo
  órdenes pendientes.
- Pruebas: [Data para pruebas](https://desarrolladores.niubiz.com.pe/docs/data-para-pruebas-4) y
  [Certificación y pase a producción](https://desarrolladores.niubiz.com.pe/docs/certificación-y-pase-a-producción-5).

## Decisión del producto: Pago Link Integrado (D1)

Se cobra con **Pago Link Integrado** (API de órdenes que devuelve un enlace de pago), no con el Botón de pago (Pago Web)
ni con Yape/QR:

| Opción | Por qué se descarta o se elige |
|---|---|
| Botón de pago / formulario desacoplado (Pago Web) | Necesita una página propia con el checkout de Niubiz; el flujo es WhatsApp, sin web de pago. |
| Yape / QR de Niubiz | Es un método de pago dentro del checkout de Pago Web, no una forma de cobrar sin página propia. |
| **Pago Link Integrado** | La API devuelve `link`: se manda por WhatsApp, Niubiz aloja el checkout (cero datos de tarjeta en nuestros sistemas, alcance PCI mínimo), una orden = una venta, con `externalId` único, vencimiento propio y callback. Encaja con el puerto: `Instruccion.Tipo.ENLACE`. |

Consecuencia: el medio es la tarjeta (y los medios que Niubiz tenga habilitados en el enlace del comercio). Si Ricardo
quiere Yape además, se confirma con Niubiz que su landing de Pago Link lo ofrezca; no cambia el código.

## Flujo

1. **Cobro.** `SolicitarCobro` crea la orden del CRM (24 h) y llama a `NiubizPasarela.crearCobro`:
   token (en caché) → `POST create/{merchantId}` con `externalId` = código de la orden (`RN-XXXXXX`), `orderType: SINGLEPAY`,
   `description: "Entrada RENASER RN-XXXXXX"`, `amount` (dos decimales) y `expirationDate` = `venceEn` de la orden en GMT
   (`2026-10-27T15:00:00-0000`). Niubiz admite hasta 30 días: 24 h cabe. La referencia del proveedor es el mismo `externalId`.
2. **Instrucción.** El bot manda: «Para pagar S/ 30.00 entra a este enlace: … Vence el dd/MM a las HH:mm.» El monto va
   siempre en soles: la API de órdenes no recibe moneda, la fija el código de comercio (los de pruebas y el nuestro son en soles).
3. **Aviso.** Niubiz llama a `POST /webhooks/pagos/niubiz/{cuentaId}` (el endpoint genérico de la 018, uno por cuenta).
4. **Verificación en dos capas** (`leerAviso`): (a) cabecera `NBZ-Signature` = HMAC-SHA256 del cuerpo crudo con la clave
   secreta, en hex o base64 (supuesto, ver abajo); (b) **siempre** se consulta la orden en Niubiz por `externalId` y solo
   se acepta si está `COMPLETED` y su importe coincide con el del aviso. El importe del aviso al núcleo sale de la consulta.
5. **Núcleo.** `idAviso = orderId + ":COMPLETED"`: el callback repetido y la reconciliación producen el mismo id y no se
   aplican dos veces. Un importe distinto al de la orden deja la orden `PENDIENTE` y la audita (`PAGO_MONTO_DISTINTO`), como ya
   hace la 018.
6. **Reconciliación.** `TareasDePago` (cada 5 min) llama a `consultar`: misma consulta por `externalId`; `COMPLETED` → aviso
   de pago; `PENDING`, `EXPIRED` o `CANCELED` → nada.
7. **Expiración.** El callback `EXPIRED` es auténtico pero no cambia nada (la orden la vence nuestro plazo): se responde
   `200` con resultado `IGNORADO` y no se guarda. Por eso el puerto ganó `SinEfecto`.

## Idempotencia y resiliencia

- Crear dos veces la misma orden no duplica el cobro: Niubiz exige `externalId` único. Si la creación responde que ya existe
  (o falla), se consulta por `externalId` y, si la orden sigue `PENDING` con enlace, se reutiliza ese enlace.
- Tiempos: conexión 3 s, lectura 10 s. Red caída, tiempo agotado o `5xx` se repiten `reintentos` (2) veces con espera
  creciente (300 ms, 600 ms). Un `401` renueva el token una sola vez. Un `4xx` de negocio no se repite.
- Si Niubiz no responde, `SolicitarCobro` ya contesta `PROVEEDOR_NO_RESPONDE` y el bot reintenta con la misma orden del CRM
  (sin crear otra en Niubiz porque el `externalId` es el mismo).
- El token se guarda en memoria 45 min (la doc no dice su vigencia; el de su ejemplo dura 1 h) y nunca en la base ni en logs.

## Seguridad

- **Secretos fuera de la base y del repo.** La cuenta de cobro guarda solo el *nombre* `NIUBIZ_PRINCIPAL_CLAVE`; de su
  prefijo salen `NIUBIZ_PRINCIPAL_USUARIO` y `NIUBIZ_PRINCIPAL_MERCHANT_ID` (y, solo si Niubiz firma con otra clave,
  `NIUBIZ_PRINCIPAL_CLAVE_FIRMA`). Se resuelven del entorno con `ResolutorSecretos`. Otra cuenta Niubiz = otro prefijo.
- **Un callback no es prueba de pago.** Aunque la firma sea válida, se confirma con Niubiz host a host. Si Niubiz no responde
  al confirmar, se rechaza con `401` para que reintente; la reconciliación lo vería igual.
- **Fail-closed.** `exigir-firma` es `true` por defecto: un aviso sin `NBZ-Signature` válida se rechaza.
- **Prod.** Con el perfil `prod`, la aplicación no arranca con Niubiz en `SANDBOX`. El simulador sigue sin arrancar en prod.
- Cuerpo máximo 64 KB, verificación sobre los bytes crudos, comparación de firma en tiempo constante.

## Configuración

```yaml
renaser.pagos.niubiz:
  habilitado: false          # RENASER_PAGOS_NIUBIZ; apagada por defecto
  ambiente: SANDBOX          # RENASER_PAGOS_NIUBIZ_AMBIENTE (PRODUCCION cuando Niubiz certifique)
  url-seguridad: ""          # opcional; por ambiente: apisandbox.vnforappstest.com / apiprod.vnforapps.com
  url-ordenes: ""            # opcional; por ambiente: apitestenv.vnforapps.com / apiprod.vnforapps.com
  exigir-firma: true         # RENASER_PAGOS_NIUBIZ_EXIGIR_FIRMA
  timeout-conexion: 3s
  timeout-lectura: 10s
  reintentos: 2
  espera-reintento: 300ms
  vigencia-token: 45m
```

Variables en `deploy/compose.yaml` y `deploy/env.ejemplo`: `NIUBIZ_PRINCIPAL_USUARIO`, `NIUBIZ_PRINCIPAL_CLAVE`,
`NIUBIZ_PRINCIPAL_MERCHANT_ID`, `NIUBIZ_PRINCIPAL_CLAVE_FIRMA`. La pasarela se elige **por cuenta de cobro**
(`cuenta_cobro.proveedor = NIUBIZ`); mientras `habilitado` sea `false` no existe el adaptador y una cuenta Niubiz no se puede
activar (la 018 ya lo valida).

## Lo que falta del dueño

1. **Afiliación a Niubiz** con RUC de la empresa y la cuenta bancaria donde se abona; contratar una solución base
   (Pago Web o equivalente) y pedir que activen **Pago Link Integrado** en el comercio.
2. **Credenciales de producción:** código de comercio de 9 dígitos **en soles**, usuario y clave de la API (en su panel:
   access key y secret key), y los de integración (sandbox) para ensayar.
3. **Registrar la URL del aviso** con su ejecutivo o en el panel: `https://DOMINIO/webhooks/pagos/niubiz/<id de la cuenta de
   cobro>` (el `id` lo muestra la consola de pagos al activar la cuenta). Dominio real hoy: `crm.23-21-173-90.sslip.io`.
   Preguntarles el método y los reintentos del callback, y si firman con `NBZ-Signature` y cómo.
4. **Certificación y pase a producción** (caso exitoso y caso fallido; 3 fechas tentativas, lun-vie 9:00-18:00; hasta
   5 días hábiles). Niubiz pide además **términos y condiciones** visibles antes del pago: el bot debe enviar el enlace
   con el texto de aceptación (pendiente de redactar con Ricardo).
5. Poner las cuatro variables en la instancia, `RENASER_PAGOS_NIUBIZ=true` y `AMBIENTE=PRODUCCION`, y activar la cuenta
   desde la consola.

## Lo que la documentación no dice (supuestos a confirmar con Niubiz)

- **Cómo se firma `NBZ-Signature`.** La doc dice «hash del request con la secret key, SHA-256» y la marca opcional.
  Se asume HMAC-SHA256 del cuerpo con la clave, en hex o base64. Si no coincide, con `exigir-firma=true` los callbacks
  se rechazan y la reconciliación (5 min) cobra igual; se corrige el algoritmo o se pone `exigir-firma=false`, que sigue
  protegido por la confirmación contra la consulta.
- **Método HTTP y reintentos del callback** (no los indica) y **cómo registrar la URL** (no hay pantalla documentada).
- **Duración del token** (inferida de 1 h por un ejemplo).
- **Moneda de la orden:** la API de creación no la recibe; la consulta la devuelve en `currencyId` solo en el ejemplo.
- **Respuesta al repetir un `externalId`:** se asume `200` con `status: FAILED` o un `4xx`; en ambos casos se consulta y se reutiliza.
- **Hosts del sandbox:** la doc usa `apisandbox.vnforappstest.com` para seguridad y `apitestenv.vnforapps.com` para
  órdenes; son distintos y por eso hay dos URL configurables. La doc del callback tiene un typo (`genericoallback`).
- **Credenciales públicas de prueba:** existen (comercios `456879852` soles automático, `456879856` soles manual,
  usuario `integraciones@niubiz.com.pe`); la clave está en «Data para pruebas».
- **Prefijo/forma del enlace** (`link`, máx. 58 caracteres) y si ofrece Yape: no se documenta.

## Alcance

1. `NiubizPasarela` + `NiubizApi` + `NiubizProperties` detrás de `ProveedorPago`.
2. `ProveedorPago.SinEfecto` y resultado `IGNORADO` en el webhook.
3. `AvisosPagoJdbc.registrar` compatible con H2 (el despliegue prueba en H2; `NucleoPagosIT` fallaba allí).
4. Configuración, compose y env.ejemplo. Script manual `tools/probar-niubiz-sandbox.mjs`.
5. **Fuera de alcance:** reembolsos desde el CRM (la API de anulación solo cubre órdenes pendientes), pago recurrente, el
   texto de términos y condiciones, y plantillas de WhatsApp.

## Criterios de aceptación (todos con evento de pago y gratuito)

- AC-01: En un evento de pago, la persona recibe un enlace de Niubiz con monto en soles y vencimiento; pedirlo otra vez
  devuelve el mismo enlace sin crear otra orden en Niubiz.
- AC-02: Un callback `COMPLETED` firmado y confirmado por la consulta deja la orden `PAGADA`, emite una sola entrada y confirma
  una sola vez; el mismo callback repetido responde `REPETIDO`.
- AC-03: Un callback sin firma, con firma falsa, o que dice `COMPLETED` cuando Niubiz no tiene el pago, responde `401` y no
  guarda nada.
- AC-04: Un pago por un importe distinto al de la orden la deja `PENDIENTE`, sin entrada, y audita `PAGO_MONTO_DISTINTO`.
- AC-05: Si el callback no llega, la reconciliación consulta a Niubiz y paga la orden; un callback tardío no la duplica.
- AC-06: El callback `EXPIRED` responde `200 IGNORADO` y no cambia la orden.
- AC-07: Niubiz caído: se reintenta un número acotado de veces, el bot recibe «no responde» y al reintentar usa la misma
  orden del CRM y una sola orden en Niubiz.
- AC-08: Un evento gratuito no llama a Niubiz (ni pide token).
- AC-09: Apagada (por defecto) no existe el adaptador; con el perfil `prod` y `SANDBOX` no arranca; los secretos no están
  en la base ni en el repo.
- AC-10: `./mvnw -o -B verify` pasa en H2 sin `TEST_CRM_JDBC_URL`.

## Verificación

- Unitarias (`NiubizPasarelaContratoTest`) contra un Niubiz falso sobre HTTP real (`NiubizFalso`): el contrato común de toda
  pasarela (el mismo del simulador) más token reutilizado y renovado, reintentos acotados, credenciales malas, firma válida
  e inválida, aviso repetido, importe distinto, callback que miente, expiración y consulta de conciliación.
- IT `NiubizPagosIT` del recorrido completo (AC-01…AC-08), con un evento de pago y uno gratuito.
- Manual y opcional: `NIUBIZ_CLAVE=… node tools/probar-niubiz-sandbox.mjs` contra el sandbox público. No corre en la suite.
- Antes de pasar a producción: caso exitoso y caso fallido en el sandbox con una tarjeta de pruebas y la URL del aviso
  apuntando a una instancia de prueba.

## Decisiones (27/10/2026)

- **D1:** Pago Link Integrado (ver arriba).
- **D2:** `externalId` = código de la orden del CRM; así la creación es idempotente y la reconciliación no necesita otro mapa.
- **D3:** el callback es un aviso, la consulta es la verdad. Se cumple R0 incluso si la firma documentada resultara distinta.
- **D4:** las credenciales se nombran por prefijo (`<PREFIJO>_CLAVE`, `_USUARIO`, `_MERCHANT_ID`) para soportar varias cuentas Niubiz.
- **D5:** apagada por defecto; el dueño la enciende con sus credenciales.
