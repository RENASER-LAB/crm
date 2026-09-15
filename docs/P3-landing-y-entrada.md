# P3 — Landing conectada y entrada con QR

> Estado al 15/09/2026. Cubre el registro desde la landing de RENASER WEEK,
> el QR que ve el asistente al terminar y la página `/entrada`.

## 1. Qué hay hecho

| Pieza | Dónde | Estado |
|---|---|---|
| Generador de QR (SVG) | `crm-ui/src/app/core/qr/qr-svg.ts` | Hecho, 9 pruebas |
| Pase en el fragmento de la URL | `crm-ui/src/app/core/qr/pase.ts` | Hecho, 7 pruebas |
| Página `/entrada` del asistente | `crm-ui/src/app/features/entrada/` | Hecho |
| Guion de registro de la landing | `crm-ui/src/landing/registro.ts` | Hecho, 15 pruebas |
| Empaquetado de las landings | `crm-ui/tools/construir-landing.mjs` | Hecho |

```bash
npm --prefix crm-ui run landing      # deja las landings listas en "Landing page/publicar/"
```

El HTML original que entrega diseño **no se toca**. La herramienta le inyecta al
final del `<body>` la casilla de consentimiento, el envío a `POST /api/intake` y
el panel con el QR. Cuando diseño cambie el HTML, se vuelve a correr y ya está.

La configuración está en `Landing page/config.json`: `eventoSlug`, el mes del
evento, el texto de consentimiento y su versión, el prefijo de país, el enlace
del grupo de WhatsApp y —importante— `apiBase` y `baseEntrada`.

### Lo que el guion garantiza

- **La casilla de consentimiento se monta desde código**, nunca premarcada. No
  puede desaparecer en una reedición de la landing ni quedarse marcada por
  descuido. Sin ella el formulario no envía.
- **El teléfono se normaliza a E.164** antes de salir. `999 888 777`,
  `999-888-777`, `0051999888777` y `(+51) 999-888-777` acaban todos en
  `+51999888777`. Sin esto el backend responde 400 y la persona no entiende qué
  hizo mal.
- **La sesión se traduce a fecha** leyendo las etiquetas del `<select>` en tiempo
  de compilación. Las dos landings escriben la misma sesión distinta
  («Miércoles 16 de septiembre» y «Miércoles 16»); ninguna lista escrita a mano
  sobreviviría a un retoque de diseño.
- **El guion se queda con el control del formulario.** El HTML de diseño trae su
  propio manejador que abre el grupo de WhatsApp sin guardar nada; se quita
  clonando el nodo, y la elección de sesión por tarjetas se vuelve a cablear.

## 2. Lo que falta, y es de P2

La landing ya envía el registro. Lo que **todavía no puede** es enseñar el QR,
porque `POST /api/intake` no devuelve ningún ticket. Hoy el panel de éxito cae en
su variante honesta: «ya estás dentro, te enviamos el QR por WhatsApp».

Hacen falta dos cosas, y las dos son pequeñas.

### 2.1 El contrato devuelve los tickets

`contracts/openapi-crm.yaml`, dentro de `IntakeResponse`:

```yaml
    IntakeResponse:
      type: object
      properties:
        asistenteId: { type: string, format: uuid }
        estado: { $ref: '#/components/schemas/Estado' }
        diasInscritos: { type: array, items: { type: string, format: uuid } }
        tickets:                       # nuevo
          type: array
          description: Un ticket vigente por día inscrito, para que la landing pinte el QR al momento.
          items:
            type: object
            properties:
              diaEventoId: { type: string, format: uuid }
              fecha: { type: string, format: date }
              token: { type: string, description: "ver ticket-format.md" }
```

### 2.2 El intake emite el ticket

Hoy el ticket solo nace al **confirmar** (`AsistenteConfirmado` →
`TicketEmisionListener`). Para enseñar el QR al registrarse hay que emitirlo
también al registrar.

El sitio natural es `IntakeController`, no `IntakeService`: el paquete `api` ya
depende de `ticketing` —lo hacen `AsistenteController` y `CheckinController`— así
que no se abre ninguna dependencia nueva entre módulos.

```java
// IntakeController
private final IntakeService intake;
private final TicketService tickets;          // nuevo
private final DiaEventoRepository dias;       // nuevo, para la fecha del día

@PostMapping
public ResponseEntity<IntakeResponse> registrar(@Valid @RequestBody IntakeRequest peticion) {
    ResultadoIntake resultado = intake.registrar(aSolicitud(peticion));

    // emitirSiFalta es idempotente: un segundo POST del mismo teléfono devuelve
    // el mismo token, que es justo lo que quiere quien recarga la página.
    List<TicketEmitidoDto> emitidos = resultado.diasInscritos().stream()
            .map(dia -> {
                TicketCheckin ticket = tickets.emitirSiFalta(resultado.asistenteId(), dia);
                return new TicketEmitidoDto(dia,
                        dias.findById(dia).map(DiaEvento::getFecha).orElse(null),
                        ticket.getToken());
            })
            .toList();

    IntakeResponse cuerpo = new IntakeResponse(resultado.asistenteId(), resultado.estado(),
            resultado.diasInscritos(), emitidos);
    return ResponseEntity.status(resultado.creado() ? HttpStatus.CREATED : HttpStatus.OK)
            .body(cuerpo);
}
```

Con `record TicketEmitidoDto(UUID diaEventoId, LocalDate fecha, String token)` en
`api/dto/`.

**Consecuencia que conviene decidir a conciencia:** esto cambia el momento en que
nace el ticket. Hoy el QR es el premio por confirmar; con este cambio, registrarse
ya da entrada. `TicketEmitido` se publica igual, así que P1 sigue programando el
envío por WhatsApp sin tocar nada. Lo que cambia es que habrá tickets de gente que
nunca confirmó. Para la puerta da igual —el escáner valida firma y día, no
estado—; para la métrica de «confirmados» no, y quien la mire debería saberlo.

Después del cambio, en `crm-ui`:

```bash
npm run api:gen && git diff --stat src/app/core/api
```

La landing ya lee `respuesta.tickets[].token` y pinta el QR sola. No hay que
tocar nada más del front.

## 3. Dónde se aloja la landing: hay que decidirlo

El guion hace `fetch` a `${apiBase}/api/intake`.

- **Si la landing se sirve desde nuestro propio dominio**, junto al CRM, con
  `apiBase: ""` funciona tal cual. Sin CORS, sin nada más.
- **Si se sube a Systeme.io**, la petición es de origen cruzado y el backend
  **no tiene CORS configurado** (no hay ningún `CorsConfig` en `src/`). Haría
  falta permitir el origen de Systeme.io para `POST /api/intake`. Es otra
  decisión de P2, de unas diez líneas.

Lo mismo vale para `baseEntrada`, que es el origen donde vive `/entrada`: es el
enlace que se pega en el correo y en el WhatsApp, y tiene que ser absoluto.

## 4. El correo con el QR

**Hoy no existe ninguna capacidad de correo en el backend.** No hay JavaMail, ni
SMTP, ni proveedor: se buscó y no hay nada. Montarlo de cero pide cuenta con un
proveedor, dominio verificado con SPF y DKIM y código nuevo; y un dominio recién
estrenado entrega mal, que es el problema que no se arregla con prisa.

La vía que sí está disponible hoy: **el correo lleva un enlace, no una imagen.**
`/entrada#<pase>` es una URL normal, la manda cualquier herramienta de correo
—Systeme.io incluido— y al abrirla el asistente ve su QR a pantalla completa,
listo para la captura. Es lo que ya construye el panel de éxito de la landing.

Cuando haya proveedor de correo, el paso siguiente es adjuntar el PNG en el
propio mensaje. Para esa imagen conviene pedir `svgDe(token, { nivel: 'M' })`: se
mira en grande, los módulos de más no cuestan resolución de cámara y aguanta
mejor una impresión.

## 5. Notas sobre el QR

El token de 289 caracteres da **61×61 módulos** con corrección `L` y 69×69 con
`M`. Se usa `L` a propósito: la entrada se mira en la pantalla del móvil, que es
una fuente de luz limpia, y lo que de verdad la degrada es el reescalado de una
captura de pantalla —donde menos módulos ayuda—. La corrección alta protege del
daño físico, que aquí casi no se da.

Si P2 acorta el token quitando los campos redundantes `a` y `d`, esto baja a unos
45×45 y la lectura en la puerta se acelera de forma notable. Sigue siendo el
cambio con más efecto por línea tocada de todo el proyecto.
