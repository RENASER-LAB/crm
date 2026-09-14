# Plan 48 h — entrega 16 de septiembre 2026

> Estado: hoy es **14 de septiembre**. Quedan ~48 h.

---

## 0. Bloqueo duro: producción no llega al 16

| Trámite | Tiempo real | ¿Llega al 16? |
|---|---|---|
| Meta Business Verification | 2–5 días hábiles (hasta 2–6 semanas si falta documentación) | **No** |
| Official Business Account (OBA) | Posterior a la verificación | **No** |
| Número propio + revisión de display name | Días | **No** |
| Aprobación de plantillas | 30 min – 24 h (revisión automática); hasta 48 h si pasa a humano | Sí, **solo si se envían hoy** |

**Conclusión: no existe ningún camino legal para tener WhatsApp en producción el 16.** Cualquiera que prometa lo contrario está proponiendo Baileys, y eso es un baneo garantizado en semanas.

## 0.1 La salida: número de prueba de Meta

Meta entrega un **número de prueba gratuito** que funciona **hoy mismo**, sin verificación de negocio:

- No requiere Facebook Business verificado — basta una **Test Business Account** al crear la app.
- Envía mensajes reales de WhatsApp (plantillas, media, Flows, botones) **gratis**.
- Límite: **5 números destinatarios**, pre-registrados a mano en el portal.

Para una demo del 16 es suficiente y es **100% real**, no un mockup. Los 5 números son los del jurado / equipo evaluador.

> Decisión asociada: **iniciar hoy la verificación de negocio igual.** No sirve para el 16, pero es el camino crítico de producción y esperar una semana más no cuesta nada hoy.

---

## 1. Próximas 2 horas — todo es bloqueante

Este bloque va primero porque **todo lo demás depende de él** y porque las plantillas necesitan horas de revisión.

### 1.1 App y cuenta (20 min)

1. developers.facebook.com → **Crear app** → tipo **Business**.
2. Agregar el producto **WhatsApp** → seleccionar **Test Business Account**.
3. Anotar y guardar en `.env`:
   - `WHATSAPP_PHONE_NUMBER_ID`
   - `WHATSAPP_BUSINESS_ACCOUNT_ID` (WABA ID)
   - `META_APP_ID`, `META_APP_SECRET`
4. En *API Setup* → **agregar los 5 números destinatarios**. Cada uno recibe un código de verificación que hay que confirmar. **Hacerlo ahora**, no el día de la demo: si un evaluador no está disponible para confirmar el código, no recibe nada.

### 1.2 Token permanente (10 min) — trampa clásica

El token que muestra el portal **expira en 24 h**. Si armas la demo con él, se cae en medio de la presentación del 16.

Business Settings → **Usuarios del sistema** → crear system user con rol Admin → asignar la app → generar token con permisos `whatsapp_business_messaging` y `whatsapp_business_management` → marcar **sin expiración**.

`WHATSAPP_TOKEN=` ese, no el del portal.

### 1.3 Enviar plantillas a revisión (30 min) — LO MÁS URGENTE

Casi la mitad de las plantillas se rechaza en el primer intento. Si se envían mañana y rebotan, no hay margen.

Distribución de rechazos 2026: *demasiado promocional* 38 %, *falta opt-out* 24 %, *variables vagas* 18 %, *contenido engañoso* 12 %, *categoría incorrecta* 8 %.

Reglas para que pasen a la primera:

- Categoría **Utility**, no Marketing (además es ~10x más barata en producción).
- **Incluir siempre la línea de baja**: `Responde BAJA para dejar de recibir estos mensajes.` — cubre el 24 % de rechazos y es obligatorio bajo la Ley 29733.
- Nada de "¡Oferta!", "¡No te lo pierdas!", emojis de promoción → eso lo reclasifica a Marketing.
- Variables con ejemplo concreto al enviar (`{{1}}` = "Ana", no "usuario").

Plantillas a someter **hoy**:

| Nombre | Categoría | Contenido | Extra |
|---|---|---|---|
| `confirmacion_registro` | Utility | "Hola {{1}}, registramos tu lugar para {{2}} el {{3}}. ¿Confirmas tu asistencia?" | 2 botones Quick Reply: *Confirmo* / *No podré* |
| `recordatorio_evento` | Utility | "Hola {{1}}, {{2}} empieza en {{3}}. Te esperamos en {{4}}." | Reutilizable para −2 h y −1 h cambiando `{{3}}` |
| `ubicacion_evento` | Utility | "{{1}}, esta es la ubicación de {{2}}." | Acompañar con un *location message* aparte |
| `qr_acceso` | Utility | "{{1}}, este es tu código de acceso a {{2}}. Preséntalo en la entrada." | Header tipo **IMAGE** |
| `encuesta_post_evento` | Utility | "{{1}}, gracias por asistir a {{2}}. ¿Nos cuentas cómo te fue?" | Botón que abre el Flow de feedback |

> Riesgo conocido: `encuesta_post_evento` puede ser reclasificada a Marketing por el revisor. Enviarla como Utility; si rebota, reenviar como Marketing con **otro nombre** (un nombre rechazado no se puede reutilizar).

### 1.4 Webhook público (20 min)

La Cloud API necesita una URL **HTTPS pública** para entregar eventos (respuestas, botones, envíos de Flow, estados de entrega).

1. `cloudflared tunnel --url http://localhost:8000` → URL estable y gratuita (preferible a ngrok, que rota el dominio en el plan free).
2. Configurar el webhook en la app con un `VERIFY_TOKEN` inventado; responder el `GET` de verificación con el `hub.challenge`.
3. Suscribir el campo **`messages`** en la WABA. Si se olvida esto, el webhook se verifica pero **nunca llega nada** — es el error más común y cuesta horas de depuración.
4. **Validar `X-Hub-Signature-256`** (HMAC-SHA256 del body crudo con el `APP_SECRET`). Sin esto, cualquiera que descubra la URL puede inyectar eventos falsos.

---

## 2. Flows (hacer hoy también, dependen de aprobación)

Los dos requisitos de encuesta se resuelven con **Flows estáticos (sin endpoint)**: toda la lógica vive en el Flow JSON, no hay backend que exponer, y la respuesta llega por webhook al enviarse.

| Flow | Componentes | Resuelve |
|---|---|---|
| `seleccion_dias` | `CheckboxGroup` con los días del evento + `Footer` de envío | "Que el cliente escoja qué días quiere venir" |
| `feedback_evento` | `RadioButtonsGroup` (1–5) + `TextArea` "¿Qué estuvo bien?" + `TextArea` "¿Qué mejorarías?" | Retroalimentación post-evento |

Se prueban en **Draft Mode** antes de publicar. Publicar hoy.

---

## 3. Qué construir en los 2 días (alcance recortado)

Con 48 h, el error fatal es intentar todo el sistema de agentes de marketing. **Se entrega el timeline del asistente end-to-end, completo y funcionando.** Eso es lo que demuestra el producto.

### Día 1 (hoy, resto del día)

- [ ] Bloque §1 completo (app, token, plantillas enviadas, webhook vivo)
- [ ] Postgres con 4 tablas: `evento`, `asistente`, `consentimiento`, `escaneo`
- [ ] Landing mínima (una página): nombre, teléfono, **checkbox de consentimiento no premarcado**, texto de la política. Guarda timestamp + IP + texto aceptado.
- [ ] Al registrarse: enviar `confirmacion_registro`

### Día 2 (15 sep)

- [ ] Scheduler de recordatorios: `temporal server start-dev` (un solo binario, arranca en segundos) con un workflow por asistente
  - `sleep` hasta −2 h → `recordatorio_evento`
  - `sleep` hasta −1 h → `recordatorio_evento` + `ubicacion_evento`
  - `sleep` hasta −30 min → `qr_acceso`
  - post-evento → `encuesta_post_evento` (solo a quienes escanearon)
- [ ] **Signal de cancelación**: al responder *No podré* o *BAJA*, se cancelan los recordatorios pendientes. Es la demo de 30 segundos que mejor vende el sistema: confirmas y los mensajes futuros desaparecen.
- [ ] QR: token firmado HMAC (`ticket_id` + `event_id` + `exp`), **sin nombre ni teléfono dentro**; PNG enviado como header IMAGE
- [ ] Escáner: página web con `html5-qrcode`, valida firma y marca `escaneo` (idempotente, rechaza el segundo escaneo)
- [ ] Un agente: clasifica el texto libre del Flow de feedback en temas + sentimiento con **Claude Sonnet 5**, y escribe el resumen en el vault de Obsidian
- [ ] Vault de Obsidian con la configuración leída de verdad por el sistema: offsets de recordatorio y copy en frontmatter

### Recortes explícitos (decir en la demo que son fase 2, no omitirlos)

- Agentes de campañas Meta Ads / TikTok Ads
- Generación de landing pages y flyers
- n8n (descartado, ver `00-investigacion-stack.md` §3.2)
- LangGraph: con un solo agente no se justifica el grafo. Una llamada directa con tool use basta. Se introduce cuando haya coordinación real entre agentes.

> Para acelerar el 15: **cronometrar el evento de demo**. Crear un evento que empiece en ~3 h reales para que los recordatorios de −2 h y −1 h se disparen en vivo durante la preparación, y un segundo evento con offsets en minutos para poder reproducir el ciclo completo ante el jurado sin esperar.

---

## 3.1 ¿Hace falta backend? Sí — pero mínimo

Cuatro cosas **no pueden** vivir en el navegador:

1. **El webhook.** Meta hace POST a una URL pública HTTPS ante cada respuesta, botón o envío de Flow. Eso es un backend por definición.
2. **El token de WhatsApp.** Autoriza a enviar en nombre de la WABA. En el frontend queda expuesto a cualquiera con DevTools.
3. **La clave HMAC que firma los QR.** Si llega al cliente, cualquiera fabrica entradas válidas.
4. **Los recordatorios.** Se disparan a −2 h del evento, cuando no hay ninguna pestaña abierta.

Superficie total: **un proceso, seis endpoints.**

```
GET  /webhook        → responder hub.challenge (verificación)
POST /webhook        → eventos: respuestas, botones, nfm_reply de Flows, estados
POST /registro       → form de la landing → consentimiento → agenda recordatorios
POST /scan           → valida firma del QR, marca asistencia (idempotente)
GET  /               → landing (estática)
GET  /scanner        → escáner (estático, valida firma offline)
```

Más un worker que despierta y envía. FastAPI + Postgres. Para la demo no hace falta desplegar: `cloudflared tunnel` publica el localhost con HTTPS.

### Decisión sobre el scheduler

| Situación del equipo | Qué usar el 15 de septiembre |
|---|---|
| Ya trabajó con Temporal | `temporal server start-dev` + un workflow por asistente |
| No lo ha usado nunca | Tabla `envios_programados (asistente_id, plantilla, send_at, estado)` + loop cada 30 s |

Aprender workflows, workers y activities consume el día 2 completo. El loop son ~40 líneas y cancelar es un `UPDATE ... SET estado='cancelado'`; ante el jurado se comporta igual.

Temporal se sostiene en el documento de arquitectura con su argumento real: **sobrevive a deploys y deja historial replayable para auditoría**, que es justo lo que el loop no da.

---

## 4. Variables de entorno

```
META_APP_ID=
META_APP_SECRET=
WHATSAPP_TOKEN=              # system user, sin expiración
WHATSAPP_PHONE_NUMBER_ID=
WHATSAPP_BUSINESS_ACCOUNT_ID=
WEBHOOK_VERIFY_TOKEN=
QR_SIGNING_KEY=              # HMAC, 32 bytes aleatorios
DATABASE_URL=
ANTHROPIC_API_KEY=
OBSIDIAN_VAULT_PATH=
```

---

## 5. Riesgos de las próximas 48 h

| Riesgo | Probabilidad | Mitigación |
|---|---|---|
| Plantilla rechazada y sin tiempo de reenvío | Alta (~50 % rebota) | Enviarlas **hoy**; tener nombres alternativos listos |
| Token de 24 h expira en plena demo | Alta si se olvida | System user token, §1.2 |
| Webhook verificado pero sin suscripción a `messages` | Alta | Verificar con un mensaje de prueba real hoy mismo |
| Un evaluador no confirmó su número | Media | Registrar los 5 números hoy, no el 16 |
| Wifi del lugar de la demo falla | Media | Escáner valida firma **offline**; llevar hotspot |
| Intentar meter agentes de marketing y no terminar el timeline | Alta | Recortes de §3, sin negociación |

---

## 6. Lo que se dice en la entrega

Tres frases que convierten la limitación en criterio técnico:

1. *"El flujo por grupo de WhatsApp no es implementable: la API oficial limita los grupos a 8 participantes y no expone los números de los miembros. Lo resolvimos con opt-in por landing y Click-to-WhatsApp, que además es lo único que da consentimiento válido bajo la Ley 29733."*
2. *"Corremos sobre el número de prueba de Meta porque la verificación de negocio toma de 2 a 5 días hábiles. El código es idéntico en producción: solo cambia el Phone Number ID."*
3. *"Los recordatorios son plantillas Utility, no Marketing: aproximadamente 10x más baratas y gratis dentro de la ventana de servicio de 24 h."*
