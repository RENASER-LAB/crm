# 20 · Plan de mejora del CRM y conexión con las landings

> Escrito el 26/09/2026, el día de *Sistema de Alto Rendimiento · Sáb 26*. Parte de lo que se vio en
> producción entre el 24 y el 26 de septiembre: lo que funcionó, lo que falló y lo que se arregló a
> mano. El crecimiento con IA (agente, cerebro, SDR) ya tiene su plan en
> [`docs/19-renaser-agent-os.md`](19-renaser-agent-os.md); aquí no se repite, solo se enlaza donde
> toca.

## 1. Resumen

1. **Lo primero es no perder datos ni mensajes**: no hay copias automáticas de la base, Meta está
   rechazando las plantillas por un problema de pago (`131042`) y nadie se entera si algo falla.
2. **Las landings se conectan hoy de tres formas distintas** (guion inyectado por `npm run landing`,
   HTML editado a mano con su propio `fetch`, y enlace `wa.link` suelto). Se unifican en **un solo
   guion servido por el CRM** que cualquier landing incluye con una línea.
3. **La landing deja de llevar datos escritos a mano** (slug, fecha, hora): los pide al CRM. Cambiar
   la hora de un evento en la consola cambia la landing, el QR y el bot a la vez.
4. **Lo que la persona responde en el formulario se guarda en el CRM**, no solo en la hoja de Google,
   junto con de dónde vino (UTM). Con eso se puede medir qué anuncio trae gente que de verdad asiste.
5. **Los datos de prueba dejan de mezclarse con los reales** y la consola gana lo que faltó el día del
   evento: ver la versión desplegada, el historial de estados y avisos cuando algo se rompe.

## 2. De dónde partimos (26/09/2026)

**Funciona y está comprobado en producción**

- Registro por landing → `POST /api/intake`, idempotente por teléfono y evento (no duplica).
- Formulario → WhatsApp con `Hola, quiero mi entrada (<slug>)` → el bot entrega el QR con la hora de
  inicio, y después la ubicación con el pin. Pedir la entrada pasa a `CONFIRMADO` a quien estaba
  `REGISTRADO` (`5df7b3a`).
- Despliegue automático por push (CRM + agente), protegido con la clave del panel en `/api/*` de
  datos. Borrado de registros de prueba desde la consola con auditoría (`52525fa`).

**Falló o quedó cojo estos días**

| Qué pasó | Causa | Estado |
|---|---|---|
| Plantillas `Fallido` con `131042 Business eligibility payment issue` | Método de pago de la cuenta de WhatsApp Business | **Abierto**: todo lo que el bot inicia (confirmación, recordatorios, QR programado) no sale |
| La única copia de la base era del 16/09 | No hay cron de respaldo | **Abierto** |
| Una persona salió como `ASISTIO` un día antes del evento | El escáner acepta un QR válido aunque el día no haya empezado | **Abierto** (el registro se borró a mano) |
| Pedir la entrada dos veces deja el primer QR inválido | `entregarYa` / `reemitirVigentes` invalidan y emiten otro | **Abierto** |
| Tras cambiar el texto del formulario, el estado dejó de pasar a `CONFIRMADO` | El texto del enlace decidía el efecto; nadie lo notó hasta ver una ficha | Arreglado; falta test que ate formulario ↔ bot |
| No se sabía qué versión estaba desplegada | `/actuator/info` vacío | **Abierto** |
| `crm.renaser.pe` no resuelve; todo va por `crm.23-21-173-90.sslip.io` | DNS sin configurar | **Abierto** |
| CORS en `*` | Provisional hasta saber dónde viven las landings | **Abierto** |
| Memoria justa: 689 Mi disponibles de 1,9 Gi con 4 contenedores | El agente se comió el margen de la t3.small | **Abierto** |
| El horario del bot dice «17:00» y el QR «5:00 p. m.» | Dos formateadores | **Abierto** (menor) |

## 3. Arquitectura objetivo de la conexión landing ↔ CRM

```
 Landing (Systeme.io, HTML propio, lo que sea)
   │  <script src="https://crm.renaser.pe/landing/registro.js"
   │          data-evento="renaser-alto-rendimiento-26" defer></script>
   ▼
 registro.js (servido por el CRM, versionado, uno solo)
   ├─ GET  /api/eventos/{slug}      → nombre, días, hora, sede, ¿registro abierto?
   ├─ POST /api/intake              → alta idempotente + respuestas + UTM
   └─ abre wa.me/<bot>?text=…(slug) → el bot entrega QR + ubicación y confirma
 CRM
   ├─ evento_formulario (respuestas del formulario por asistente)
   └─ KPIs por fuente: visita → registro → pidió entrada → confirmado → asistió
```

Reglas:

- **Un solo guion.** Hoy `crm-ui/src/landing/registro.ts` (inyectado por
  `crm-ui/tools/construir-landing.mjs`) y el `rwHandler v4` escrito a mano en `landingForm.html`
  hacen lo mismo de dos maneras. Queda el primero, servido desde el CRM en lugar de pegado dentro de
  cada HTML: se corrige una vez y se corrige en todas las landings.
- **La landing no sabe fechas.** Pide el evento por slug. Si el registro está cerrado, el guion lo
  muestra en lugar del formulario.
- **Mismo origen siempre que se pueda.** Landings en `eventos.renaser.pe` (o `/e/<slug>` del propio
  CRM) detrás del mismo Caddy: sin CORS y con `/entrada` relativo. Si marketing necesita Systeme.io,
  `CORS_ORIGENES` con ese origen exacto, nunca `*`.
- **El texto del mensaje a WhatsApp es contrato.** Se define en un solo sitio y hay un test que
  comprueba que el bot lo reconoce y que el efecto es «entrega + confirma».

## 4. Plan por fases

Esfuerzo: **S** ≤ 2 días · **M** ≤ 1 semana · **L** > 1 semana. Dueños según `docs/13`: P1 canal y
agenda, P2 dominio, P3 consola y landing, P4 agente.

### Fase 0 — esta semana: que no se pierda nada

| # | Ítem | Dueño | Esf. | Cómo se da por hecho |
|---|---|---|---|---|
| 0.1 | Arreglar el método de pago en Meta Business Manager | Cliente + P1 | S | Una plantilla fuera de ventana sale `ENVIADO`; ningún `131042` en `whatsapp_outbox` en 24 h |
| 0.2 | Respaldo automático: `respaldo.sh` por cron cada hora a S3, con retención de 14 días | P2 | S | Existe el objeto en S3; **restaurar una copia en local** y contar asistentes |
| 0.3 | Alertas mínimas: health `DOWN`, ráfaga de envíos `FALLIDO`/`RECHAZADO`, error de Meta con código | P1 | S | Un fallo provocado en local llega al canal del equipo (correo o Telegram) |
| 0.4 | `/actuator/info` con el commit y la hora de build | P2 | S | `curl …/actuator/info` devuelve el mismo hash que `git log -1` |
| 0.5 | Reenviar la entrada **sin invalidar** la vigente (se reemite solo desde la consola) | P2 | S | Test: pedirla dos veces deja un solo ticket y los dos mensajes llevan el mismo QR |
| 0.6 | El escáner rechaza un QR fuera de su día (`FUERA_DE_FECHA`), con margen configurable antes de abrir | P2 + P3 | S | Test con reloj fijo el día anterior; el escáner muestra el motivo |
| 0.7 | Subir a t3.medium o poner límites de memoria por contenedor | P2 | S | `free -m` con margen > 1 Gi durante una prueba de carga del escáner |

### Fase 1 — 2 semanas: un solo camino landing → CRM → WhatsApp

| # | Ítem | Dueño | Esf. | Cómo se da por hecho |
|---|---|---|---|---|
| 1.1 | `registro.js` servido por el CRM (`/landing/registro.js`), configurado con `data-evento` | P3 | M | Las dos landings de RENASER WEEK y `landingForm.html` funcionan con la misma línea de script |
| 1.2 | `GET /api/eventos/{slug}` público con nombre, días, hora, sede y `registroAbierto` | P2 | S | Contrato en `openapi-crm.yaml` + test; la landing muestra la hora del CRM |
| 1.3 | Guardar el formulario en el CRM: tabla `respuesta_formulario` (asistente, versión del formulario, JSON) | P2 | M | Migración aditiva; lo que hoy va a Google Sheets aparece en la ficha |
| 1.4 | UTM y fuente: el guion manda `origen.utm_*` (el intake ya los acepta) y la consola filtra por fuente | P3 | S | Registro con `?utm_source=meta` queda con esa fuente en la ficha |
| 1.5 | Test de contrato formulario ↔ bot: el texto del enlace produce entrega + `CONFIRMADO` | P1 + P2 | S | Test de integración con el texto exacto que genera `registro.js` |
| 1.6 | Dominio propio: `crm.renaser.pe` y `eventos.renaser.pe` en DNS; CORS cerrado al origen real | Cliente + P2 | S | `dig` resuelve; preflight desde un origen ajeno da error |
| 1.7 | Anti-abuso en `/api/intake`: límite por IP en Caddy + campo trampa (*honeypot*) | P2 + P3 | S | 30 envíos seguidos desde una IP → 429; el campo trampa relleno no crea asistente |
| 1.8 | Guardar en la ficha la **razón** del estado (quién lo cambió y por qué, desde `auditoria`) | P3 | S | La ficha de Nat mostraría «REGISTRADO → CONFIRMADO · pidió la entrada · 16:27» |

### Fase 2 — 1 mes: medir y operar sin ayuda técnica

| # | Ítem | Dueño | Esf. | Cómo se da por hecho |
|---|---|---|---|---|
| 2.1 | Embudo por evento y fuente: visitas → registros → pidió entrada → confirmados → asistieron | P3 | M | Cifras del tablero cuadran con una consulta SQL escrita a mano |
| 2.2 | Registros de prueba marcados, no mezclados: `es_prueba` en asistente (o evento de pruebas) y borrado en bloque | P2 + P3 | M | Los KPIs excluyen pruebas; borrar un lote deja auditoría por cada fila |
| 2.3 | Editor de evento con todo lo que hoy se toca en la base: `inscripcion_whatsapp`, `qr_min`, cierre de registro | P3 | S | Ningún cambio de configuración de evento necesita `psql` |
| 2.4 | Panel de salud del canal: estado de cada plantilla en Meta, calidad del número, últimos errores | P1 + P3 | M | Una plantilla rechazada o el `131042` se ven en la consola sin entrar a Meta |
| 2.5 | Exportar asistentes y respuestas del formulario a CSV por evento | P3 | S | El CSV abre en Excel con tildes y el mismo número de filas que la lista |
| 2.6 | Un solo formato de hora en todo lo que lee la gente («5:00 p. m.») y revisión de respuestas guardadas en `/bot` | P1 + P4 | S | Tests de `TextosBot`, `PlantillasDeFlujos`, `responses.py` y `ParametrosPlantilla` con el mismo formato |
| 2.7 | Vuelta atrás probada: desplegar la imagen anterior desde ECR en menos de 5 minutos | P2 | S | Simulacro documentado en `docs/16` |

### Fase 3 — después

- Landings generadas desde la consola (plantilla + datos del evento), para que marketing no dependa
  de HTML suelto. Solo si la fase 1 demuestra que el guion único aguanta.
- Lo proactivo con IA (seguimiento a interesados, bandeja de aprobación): se queda en la fase 3 de
  [`docs/19`](19-renaser-agent-os.md#6-roadmap-por-fases), con opt-in por categoría antes.
- Pagos y entradas de pago, cuando exista un producto pagado.

## 5. Qué no se rompe

- **`POST /api/intake` sigue aceptando lo de hoy.** Los campos nuevos (`respuestas`, `origen`) son
  opcionales; las landings viejas siguen registrando mientras se migran.
- **El texto `Hola, quiero mi entrada (<slug>)` no cambia** sin cambiar a la vez el test de 1.5.
- **Migraciones solo aditivas** y siempre con respaldo previo (0.2 va antes que cualquier migración).
- **Nada de la fase 1 se despliega el día de un evento.** Ventana de despliegue: hasta las 12:00 del
  día anterior; el día del evento, solo arreglos que bloqueen la puerta.

## 6. Cómo se prueba cada entrega

1. Tests del backend (`./mvnw verify`), de la consola (`ng test`) y del agente (`uv run pytest`): el
   flujo de despliegue ya no publica si alguno falla.
2. Humo en navegador contra el mock del contrato (`npm run mock` + Chrome por CDP), como se hizo con
   el botón de eliminar: el formulario, el enlace a WhatsApp y la vuelta de la consola.
3. Prueba real con **dos números del equipo** antes de mandar una landing a un grupo: uno ya inscrito
   y uno nuevo. Se comprueba un solo registro por número, QR con la hora correcta, ubicación y estado
   `CONFIRMADO`. Los registros de prueba se borran después con el botón de la consola.
4. Nunca se escanea un QR de prueba en el escáner de la puerta.

## 7. Campañas (spec 001)

Detalle en [`specs/Draft/001-campanas-landing-html/`](../specs/Draft/001-campanas-landing-html). Cada evento
tiene campañas (una por día en RENASER WEEK), cada campaña tiene variantes (una landing por anuncio)
y cada variante, versiones del HTML. Cada versión se revisa contra el CRM y la aprobada se descarga
como **HTML final**, ya conectado a `POST /api/intake`. El módulo está en
`src/main/java/.../campanas/` (ver su `README.md`) y la revisión con IA, en el agente
`revisar_landing`.

**Qué cubre de este plan**

| # | Estado | Cómo |
|---|---|---|
| 1.1 Guion único | Hecho, con otra forma | Ya no se enlaza `/landing/registro.js`: el CRM incrusta el mismo guion (`npm run landing:guion`) dentro del HTML final, junto con el endpoint, el código de la variante y el mapeo opción → día. El archivo es autónomo y no depende de que el CRM sirva nada |
| 1.4 UTM y fuente | Hecho | El guion manda `utm_source`, `utm_campaign`, `utm_content` y el código de campaña. Quedan en la atribución y se ven en la ficha del contacto |
| 2.1 Embudo | En parte | Por campaña y variante: registros → pidió la entrada → confirmados → asistieron, más las entradas por el bot. Faltan las visitas, porque el CRM no sirve la landing |

Además, la revisión evita que se repita lo del 26/09: un día de la semana que no cuadra con la
fecha, una fecha fuera del evento o un formulario al que le falta un campo **bloquean** la
aprobación hasta que se corrigen o se descartan con motivo.

**Qué queda pendiente**

- **Desplegar el HTML final en un dominio.** Queda fuera de la spec 001 y depende de la decisión
  «Dónde viven las landings» (abajo) y de 1.6.
- **`CORS_ORIGENES`** con ese dominio en la EC2. Sin él, el navegador bloquea el registro. La
  consola lo recuerda al aprobar.
- **Encender `renaser.campanas.bot`** (`RENASER_CAMPANAS_BOT=true`) solo después de probar los
  escenarios 5–7 del [quickstart](../specs/Draft/001-campanas-landing-html/quickstart.md) con **dos números
  del equipo**. Apagado, el bot se comporta exactamente como en `main`.

## 8. Decisiones pendientes

| Decisión | Quién | Opciones | Recomendación |
|---|---|---|---|
| Dónde viven las landings | Cliente + marketing | Dominio propio detrás del CRM · Systeme.io | Dominio propio: sin CORS y un solo sitio que vigilar |
| ¿Se deja Google Sheets? | Cliente | Mantener como respaldo · Quitar cuando 1.3 esté | Mantener un mes en paralelo y comparar; luego quitar |
| ¿Pedir la entrada confirma siempre? | Cliente | Siempre · Solo desde el formulario | Siempre: es lo que hace hoy y la gente lo entiende así |
| Aforo por evento | Cliente | Sin tope · Tope con lista de espera | Tope opcional por evento; el guion lo muestra |
| Tamaño de la instancia | Cliente (coste) | t3.small con límites · t3.medium | t3.medium mientras corran los cuatro contenedores |
