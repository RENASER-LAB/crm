# Pasarela de pago real: Niubiz (tarjeta, Yape, transferencia o banca)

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

Que el CRM cobre las entradas de S/ 30 a S/ 80 con **Niubiz** sin cambiar nada del núcleo de pagos, y que la persona
**elija cómo pagar**: Yape sin enlace, transferencia o banca (con un código CIP de PagoEfectivo) o tarjeta (enlace). En
todos los casos el dinero entra por Niubiz, Niubiz lo confirma y luego lo abona a la cuenta bancaria de la empresa. Con
tarjeta el bot manda un enlace de pago por WhatsApp, la persona paga, Niubiz confirma, y el CRM marca la orden `PAGADA`, emite la entrada y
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

## Métodos de pago (ampliación del 27/10/2026)

El dueño pidió todas las vías porque una parte de la gente desconfía de los enlaces. Qué quedó y qué no:

| Método | Producto de Niubiz | Estado | Fuente |
|---|---|---|---|
| Tarjeta | Pago Link Integrado (enlace) | Implementado (D1) | [Pago Link Integrado](https://desarrolladores.niubiz.com.pe/docs/pago-link-integrado) |
| **Yape sin enlace** | API Yape + API de Autorización | Implementado | [Pago con Yape](https://desarrolladores.niubiz.com.pe/docs/pago-con-yape) |
| **Transferencia, banca por internet, app o agente de cualquier banco** | API de PagoEfectivo (CIP) | Implementado | [API de PagoEfectivo](https://desarrolladores.niubiz.com.pe/docs/pago-con-pagoefectivo-copy), [Callback](https://desarrolladores.niubiz.com.pe/docs/callback-pago-efectivo-copy) |
| Plin | «Pago con PLIN» | **No se implementa** | [Pago con PLIN](https://desarrolladores.niubiz.com.pe/docs/pago-con-plin) |

**Plin no aplica a un comercio normal.** En el índice de la documentación (`/llms.txt`) «Pago con PLIN» solo existe dentro de
**Facilitadores de pago** (junto a Yape y PagoEfectivo de esa categoría), la página solo enlaza una guía en PDF
(`PLIN_PF.pdf`) y no trae endpoints; en Soluciones e-commerce, que es la de este comercio, no hay Plin. Si Niubiz lo habilitara
para el comercio, se agrega como otro método detrás de los mismos puertos; mientras tanto el bot no lo ofrece.

### Yape sin enlace (síncrono)

1. El bot pide, en **un solo mensaje**, el celular de Yape (9 dígitos) y el código de 6 dígitos que genera la app.
2. El bot llama al CRM (`POST /cobros/metodo`) y el CRM llama a Niubiz host a host:
   `POST api.yape/v2/yape/transaction/{merchant}` (celular, código, `purchaseNumber`, monto, moneda) devuelve `YAPE_TRX_TOKEN`;
   luego `POST api.authorization/v3/authorization/ecommerce/{merchantId}` con ese `tokenId` y el **mismo** `purchaseNumber`,
   monto y moneda. Éxito = `actionCode 000`.
3. `purchaseNumber` = código de la orden + `-` + número de intento (p. ej. `RN-7K4Q2M-2`, máx. 12 caracteres): único por intento
   como exige Niubiz, y de ahí se reconstruye para una reversa.
4. Con éxito la orden queda `PAGADA` **por el mismo camino de un aviso** (`RecibirAvisoPago.aplicar`, idempotente por
   `YAPE:<compra>:<transactionId>`): una sola forma de marcar una orden pagada. R0 intacta.
5. Un fallo vuelve con un texto claro por código de acción de Yape (410/416-418 código incorrecto o vencido, 414 bloqueado,
   411/412/415 cuenta que no puede pagar, 413 límite diario, 402 datos mal, 403 comercio sin Yape, 5xx comunicación). Se puede
   probar con otro código hasta un tope por orden (`renaser.pagos.yape-intentos`, 5); al agotarlo el bot ofrece los otros métodos.
6. **Sin reintentos automáticos**: si Niubiz no responde no se sabe si cobró, y repetir daría un «duplicado» (406). Queda
   `EN_REVISION` (auditoría `PAGO_YAPE_INCIERTO`), se le dice «no pagues otra vez» y el bot pasa la conversación al equipo.
7. Si la autorización cobra y el CRM no puede anotarlo, queda `EN_REVISION` con un log `pagos.yape_cobrado_sin_aplicar` (con la
   orden, nunca el código) para conciliar a mano.

**El código de aprobación es sensible** y no se guarda en ningún lado:

- En el bot, el ingreso lo **oculta antes de guardar el mensaje** (`mensaje.texto` queda «[datos de Yape ocultos]»): ni el historial ni
  la IA lo ven. El valor real espera en `pago_yape_espera.secreto` solo hasta que el turno lo usa; el turno lo vacía antes de llamar
  al CRM y el worker vacía lo que sobre a los 5 minutos. El paso es determinista: la IA no decide nada ni lo recibe.
- Entre bot y CRM viaja solo en el cuerpo de `POST /cobros/metodo`. El CRM lo pasa a Niubiz y no lo guarda: la orden solo cuenta
  los intentos; su `toString` está oculto; no se escribe en logs ni en la auditoría.
- Limitación honesta: entre que llega el mensaje y el turno que lo usa (segundos) el valor existe en `pago_yape_espera.secreto`; el
  `payload_hash` del ingreso es un resumen del mensaje completo (no reversible en la práctica por incluir ids y hora).

### Transferencia, banca por internet y agentes: CIP de PagoEfectivo

- El CRM crea el CIP (`POST api.pagoefectivo/v1/create/{merchantId}` con `channel`, `email`, `firstName`, `amount`,
  `externalTransactionId` = código de la orden). El bot manda **el número de CIP con instrucciones cortas** («Pago de servicios →
  PagoEfectivo → ingresa el código …»); **no** se manda `cipUrl` como enlace principal.
- Se pide una sola vez por orden; la orden guarda el CIP (`referencia_cip`) y el texto, y vuelve a darlos tal cual. El nombre y
  el correo son los de la persona; sin correo se usa `renaser.pagos.niubiz.correo-cip` (la doc no dice si el correo es obligatorio).
- **El aviso** (`POST`, cuerpo `{operationNumber, cip, status: Paid|Expired, amount}`) **no documenta firma**, y en toda la
  documentación **no hay una API para consultar el estado de un CIP** (se revisó el índice completo). Por eso no se puede confirmar
  contra Niubiz como con Pago Link. Lo que se hace:
  - la URL lleva un **token secreto en la ruta** (`/webhooks/pagos/niubiz/{cuentaId}/{token}`), configurado por la variable
    `<PREFIJO>_TOKEN_AVISO_CIP`; sin esa variable el aviso se rechaza; comparación en tiempo constante;
  - el CIP debe ser el de una orden de este CRM (un CIP ajeno responde 200 `SIN_ORDEN`, queda guardado y no paga nada);
  - el importe se contrasta con la orden (distinto = `MONTO_DISTINTO`, no se paga y se audita);
  - `Expired` se responde 200 `IGNORADO` sin guardar; el repetido se reconoce por `CIP:<n>:PAID`.
- **Riesgo que se acepta y se documenta**: quien conozca la URL con el token puede mandar un aviso falso de pago para un CIP
  válido de una orden y con su importe. Mitigaciones: token de 32+ caracteres al azar, solo HTTPS, no se muestra en la consola
  (se ve `<TOKEN_AVISO_CIP>`), se puede rotar cambiando la variable y pidiéndole a Niubiz que registre la URL nueva, y se debe pedir
  a Niubiz firma del aviso o una lista de IP de origen. No hay reconciliación automática del CIP: si el aviso no llega, la orden
  se revisa a mano en el panel de PagoEfectivo.
- **Vigencia**: la orden vence a las 24 h (`venceEn`). La API del CIP **no recibe un vencimiento** (no se inventó un campo); PagoEfectivo
  fija el suyo y lo devuelve en `expiryDate`. La instrucción muestra el **menor** entre `venceEn` y ese `expiryDate`, así nunca se
  promete más que la orden. Un pago del CIP entre `venceEn` y el vencimiento real de PagoEfectivo se trata como pago tardío del
  núcleo (el dinero ya entró); la 023 lo devuelve si no hay cupo.

### Elección en el bot (conversation-service)

- Si la cuenta de cobro ofrece **más de un método**, tras inscribirse (o al elegir una oferta) el bot muestra botones **Yape**,
  **Transferencia/banca** y **Tarjeta** (hasta 3: caben en botones de WhatsApp, títulos de ≤ 20 caracteres) con una línea
  explicando cada uno. Con un solo método (la tarjeta) todo sigue como antes: el bot manda el enlace.
- Los textos los arma el bot con lo que dice el CRM (`instruccion_pago.metodos`, `monto`, y el `texto` de cada método): no inventa
  nada ni lo decide el modelo. Cada botón (`pago:<MÉTODO>:<registro>[:<campaña>]`) manda al flujo que le toca, antes de todo lo
  demás del turno y sin IA.
- Sin pago no hay entrada (R0): el bot solo confirma lo que el CRM confirma; una captura de pantalla no confirma nada.
- **Si la persona no elige**, se le recuerda **una sola vez**, 30 minutos después, solo dentro de la ventana de 24 h de su último
  mensaje, de 8:00 a 20:00 (Lima), sin baja ni atención humana. Sale como respuesta de servicio con la revisión de la conversación:
  si la persona escribe antes, el envío se descarta solo.
- **Los métodos activos se configuran por cuenta de cobro** (`cuenta_cobro.metodos`: TARJETA, YAPE, CIP; por defecto TARJETA). Un
  método que la cuenta no tiene, o cuyo adaptador no sabe hacer, no se ofrece.
- Contratos pydantic con `extra=forbid` (`InstruccionPago.metodos/monto/moneda`, `CobroCRM.metodos`, `PagoMetodoCRM`) y OpenAPI
  actualizado (esquemas `InstruccionPago`, `CobroCRM`, `PagoMetodoCRM`; `instruccion_pago` en `ResultadoOperacion`).

### Antifraude: capturas de pantalla y «pago confirmado»

- **Una imagen (captura del Yape, voucher, QR, cualquier foto) nunca confirma un pago.** Si la persona manda una imagen o un
  documento mientras tiene un pago PENDIENTE y en plazo (hecho del CRM: `pago_pendiente` en el registro), el bot contesta sin IA:
  «Recibimos tu imagen 🙌. Estamos verificando tu pago con el banco; apenas nos llegue la confirmación te aviso por aquí.» No
  amplía la reserva ni el vencimiento. Las capturas repetidas no generan más mensajes (turno silencioso) hasta pasados 5 minutos.
  Sin pago pendiente sigue el flujo normal de imágenes (las revisa el equipo).
- **El bot no puede decir «pago confirmado»** (ni equivalentes: «recibimos tu pago», «ya pagaste», «tu pago llegó»…) con un texto que
  no venga de la confirmación del CRM: `sin_afirmar_pago` reemplaza cualquier respuesta así, incluida la de la IA, por «Todavía no tengo
  la confirmación de tu pago». Solo los textos deterministas con motivo `pago_confirmado…` lo afirman.
- **Cuando llega la confirmación de verdad** (webhook, conciliación con Niubiz o la respuesta síncrona de Yape), la persona recibe
  «¡Tu pago de S/ X llegó con éxito! ✅» **una sola vez**: el worker del bot lee `pago_confirmado` del CRM y marca el menú como `PAGADO`
  (si Yape ya lo dijo en el turno, no se repite; si llegan webhook y conciliación a la vez, el CRM aplica una vez y el bot avisa una
  vez). Dentro de la ventana de 24 h; fuera de ella no hay texto libre y la entrada sale por su plantilla. Después sigue todo lo
  que ya existe: entrada, bienvenida, recordatorios.

### Plazo de la orden y cupo (con la spec 023)

- **Antes de autorizar el cobro de Yape**, en la misma transacción que consulta la orden se verifica que siga `PENDIENTE` y que su
  `venceEn` no haya pasado; y **otra vez justo antes de la autorización** (entre validar el código y cobrar). Si no se cumple NO se
  llama a la autorización y se responde `SIN_CUPO` («Ya no hay cupo o tu reserva venció, y no se te cobró nada»). Lo mismo para pedir
  un CIP o el enlace. La 023 hará vencer la orden cuando se acabe la reserva del cupo; esta parte solo lo respeta.
- El enlace de Pago Link vence exactamente en el `venceEn` de la orden (`expirationDate`, ya antes). El CIP, como se explicó, vale
  el menor entre `venceEn` y el vencimiento de PagoEfectivo.

### Devolver un pago (`ProveedorPago.devolver`)

Operación nueva del puerto, red de seguridad para un pago que llegue sin cupo (la usará la 023):
`devolver(orden, cuenta, motivo)`; si el método no tiene API documentada lanza `DevolucionNoDisponible` con un mensaje claro.

| Método | Qué hace en Niubiz | Fuente |
|---|---|---|
| Simulador | Anota la devolución (para pruebas) | — |
| Yape | [API de Reversa](https://desarrolladores.niubiz.com.pe/docs/api-de-reversa-copy): `POST api.authorization/v3/reverse/ecommerce/{merchantId}` con `purchaseNumber` y `transactionDate` | doc de la Reversa |
| Tarjeta (enlace) | [API de Devoluciones](https://desarrolladores.niubiz.com.pe/docs/api-de-registro-individual-copy): `POST api.refund/v1/refund/{merchantId}/{transactionId}` con RUC, motivo, referencia y monto. Solo Visa y Mastercard, ya abonada (48 h útiles), hasta 6 meses; solo **registra** la solicitud | doc de Devoluciones |
| CIP | **No hay API documentada** → `DevolucionNoDisponible`; se devuelve desde el panel de Niubiz o con el ejecutivo | — |

Notas: la API de **Anulación de Orden** de Pago Link solo anula órdenes **pendientes** («no aplica para anulaciones de pagos»), por
eso no sirve para devolver. Para la tarjeta se necesita el `transactionId` del callback (se guarda como número de operación); si la
orden se pagó solo por reconciliación no lo tiene y `devolver` lo dice. La reversa de Yape reconstruye el `purchaseNumber` (código
+ intento que cobró) y la fecha de Niubiz; **la doc de la Reversa no dice si aplica a Yape ni en qué plazo** (supuesto).

## Flujo (tarjeta con Pago Link)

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

Ampliación: `url-comercio` (la dirección web que exige la Autorización de Yape), `ruc` (Devoluciones), `correo-cip`, y
`renaser.pagos.yape-intentos` (5). Variables en `deploy/compose.yaml` y `deploy/env.ejemplo`: `NIUBIZ_PRINCIPAL_USUARIO`,
`NIUBIZ_PRINCIPAL_CLAVE`, `NIUBIZ_PRINCIPAL_MERCHANT_ID`, `NIUBIZ_PRINCIPAL_CLAVE_FIRMA`, `NIUBIZ_PRINCIPAL_MERCHANT_ID_YAPE`
(solo si Yape tiene otro código de comercio), `NIUBIZ_PRINCIPAL_TOKEN_AVISO_CIP`. Los métodos se eligen al crear la cuenta de
cobro en la consola (`metodos`: `TARJETA`, `YAPE`, `CIP`). La pasarela se elige **por cuenta de cobro**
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
5. **Pedirle a Niubiz que active, por escrito, cada método**: Pago Link Integrado; **API Yape** en el código de comercio (sin eso
   responde 403 «Comercio no tiene habilitado pagos con Yape»), y si el código de Yape es otro, dárnoslo; **PagoEfectivo (CIP)**;
   la **API de Devoluciones** (con el RUC) y la **Reversa**. Preguntarles: cómo se firma o se restringe el aviso de PagoEfectivo
   (firma o IP de origen), si la creación del CIP acepta un vencimiento, qué valores esperan en `serviceLocation*` y `urlAddress` de la
   Autorización de Yape, y si la Reversa aplica a Yape. Registrar con ellos la URL del aviso del CIP
   (`https://DOMINIO/webhooks/pagos/niubiz/<id de la cuenta>/<TOKEN_AVISO_CIP>`).
6. La certificación de Yape pide páginas con checkout, términos y condiciones, respuestas aprobada y denegada: el bot debe mostrar los
   términos antes de pagar (pendiente de redactar con Ricardo).
7. Poner las variables en la instancia, `RENASER_PAGOS_NIUBIZ=true` y `AMBIENTE=PRODUCCION`, y activar la cuenta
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
- **Yape**: la tabla de la Autorización marca como obligatorios `dataMap`, `urlAddress` y los datos de ubicación del servicio, pero
  sus ejemplos no los traen y no dice qué validan: se mandan valores configurables (`url-comercio`, Lima/LIM/PER/15001) y `dataMap`
  vacío. La doc no da un tope de monto ni celulares y códigos de prueba (solo el 413 «límite diario»).
- **PagoEfectivo**: la tabla de campos de la creación del CIP está vacía en la doc; se usan los del ejemplo. No documenta vencimiento,
  montos mínimo o máximo, ni consulta o anulación de un CIP. El aviso no documenta firma ni reintentos; `operationNumber` solo aplica
  a «pasarela o formulario desacoplado», así que el CIP es lo que enlaza la orden.
- **Reversa y Devoluciones**: no dicen si la Reversa aplica a Yape ni su plazo; las Devoluciones solo mencionan Visa y Mastercard.
- **Prefijo/forma del enlace** (`link`, máx. 58 caracteres) y si ofrece Yape: no se documenta.

## Alcance

1. `NiubizPasarela` + `NiubizApi` + `NiubizProperties` detrás de `ProveedorPago`.
2. `ProveedorPago.SinEfecto` y resultado `IGNORADO` en el webhook.
3. `AvisosPagoJdbc.registrar` compatible con H2 (el despliegue prueba en H2; `NucleoPagosIT` fallaba allí).
4. Configuración, compose y env.ejemplo. Script manual `tools/probar-niubiz-sandbox.mjs`.
5. **Fuera de alcance:** reembolsos desde el CRM (la API de anulación solo cubre órdenes pendientes), pago recurrente, el
   texto de términos y condiciones, y plantillas de WhatsApp.

## Criterios de aceptación (todos con evento de pago y gratuito)

**Métodos de pago (ampliación)**
- AC-11: Con una cuenta que ofrece Yape, CIP y tarjeta, la inscripción trae los tres métodos y el bot muestra botones; con solo
  tarjeta, el bot manda el enlace como antes. Un método que la cuenta no tiene no se ofrece ni se acepta.
- AC-12: Yape con un código correcto deja la orden `PAGADA` al instante, emite una sola entrada y un reintento no cobra de nuevo;
  con uno incorrecto responde un texto claro y se puede probar otro hasta el tope; al agotarlo se ofrecen los otros métodos.
- AC-13: El código y el celular de Yape no están en ninguna tabla del CRM ni del bot, ni en el historial, ni llegan a la IA.
- AC-14: El CIP se pide una sola vez por orden; su aviso `Paid` con el token de la ruta paga la orden; sin token o con uno falso, `401`;
  con un CIP ajeno, `SIN_ORDEN`; con otro importe, queda `PENDIENTE` y auditado; `Expired`, `IGNORADO`.
- AC-15: Con la reserva vencida o sin cupo no se llama a la autorización de Yape ni se da CIP o enlace: `SIN_CUPO`.
- AC-16: Si la persona no elige, se le recuerda una sola vez, dentro de la ventana de 24 h y entre 8:00 y 20:00; nunca dos.
- AC-17: `devolver` reversa Yape, devuelve la tarjeta con el RUC y lanza una excepción clara para el CIP o sin `transactionId`.
- AC-18: Un evento gratuito no ofrece métodos ni toca la pasarela.
- AC-19: Una captura con un pago pendiente recibe «estamos verificando» sin IA, una vez cada 5 minutos como máximo, y no confirma
  nada: la orden sigue `PENDIENTE` y sin entrada hasta que llega el aviso de verdad.
- AC-20: Ni la IA ni ningún texto libre pueden afirmar que el pago llegó; solo el aviso «llegó con éxito» que sale del hecho del CRM.
- AC-21: Al confirmarse el pago, por el camino que sea, la persona recibe «¡Tu pago de S/ X llegó con éxito! ✅» una sola vez.
- AC-22: Quien manda una captura y nunca paga no recibe confirmación y su reserva vence igual.

**Tarjeta con Pago Link**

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
- IT `NiubizPagosIT` del recorrido completo (AC-01…AC-08 y AC-11…AC-18), con un evento de pago y uno gratuito; `NiubizMetodosTest`
  (Yape, CIP, devolver) contra el Niubiz falso.
- Bot: `tests/integration/test_pago_metodos.py` (menú, Yape que no deja rastro, CIP, tarjeta, SIN_CUPO, un solo recordatorio).
- e2e HTTP bot ↔ CRM (`conversation-service/tools/probar_integracion_crm.py`, con `tools/niubiz_falso.py`): paga con Yape (código
  malo y luego bueno), con CIP, con tarjeta, y un evento gratuito que no toca la pasarela.
- Manual y opcional: `NIUBIZ_CLAVE=… node tools/probar-niubiz-sandbox.mjs` contra el sandbox público. No corre en la suite.
- Antes de pasar a producción: caso exitoso y caso fallido en el sandbox con una tarjeta de pruebas y la URL del aviso
  apuntando a una instancia de prueba.

## Decisiones (27/10/2026)

- **D1:** Pago Link Integrado (ver arriba).
- **D2:** `externalId` = código de la orden del CRM; así la creación es idempotente y la reconciliación no necesita otro mapa.
- **D3:** el callback es un aviso, la consulta es la verdad. Se cumple R0 incluso si la firma documentada resultara distinta.
- **D4:** las credenciales se nombran por prefijo (`<PREFIJO>_CLAVE`, `_USUARIO`, `_MERCHANT_ID`) para soportar varias cuentas Niubiz.
- **D5:** apagada por defecto; el dueño la enciende con sus credenciales.
- **D6:** todos los métodos pasan por el puerto y por `RecibirAvisoPago.aplicar`: Yape es síncrono pero marca la orden pagada igual
  que un aviso; no hay otro camino para marcar pagada.
- **D7:** Plin no se implementa (solo Facilitadores de pago).
- **D8:** el CIP se autentica con un token en la ruta porque no hay firma ni consulta documentadas; el riesgo queda escrito.
- **D9:** Yape no se reintenta solo (no se sabe si cobró) y su código no se guarda; se oculta en el ingreso del bot.
- **D10:** `devolver` es parte del puerto; lo que Niubiz no documenta lanza una excepción clara en vez de fingir.
