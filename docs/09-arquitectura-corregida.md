# Arquitectura corregida — CRM Spring Boot + Agente + WhatsApp

> Reemplaza a `arquitectura_crm_springboot_langgraph_whatsapp.md`.
> Correcciones sobre los tres problemas de `08-revision-arquitectura.md`.

---

## 0. Qué cambió

| # | Problema | Corrección |
|---|---|---|
| 1 | Arquitectura puramente reactiva: no existía el tiempo | **Nuevo plano: Scheduling Plane** (§5). Timers cancelables, reglas de supresión, regla de envío tardío |
| 2 | Agente conversacional sin fronteras → prohibido por Meta desde ene-2026 | **Frontera de intenciones cerrada** (§6). Lista blanca, handoff humano por defecto, el modelo redacta dentro de plantillas |
| 3 | El consentimiento era un módulo suelto sin modelo | **Consent Plane + Policy Gate** (§7). Un único punto por el que pasa todo envío |
| 4 | QR por registro, siempre online | `dia_evento` en el modelo, **un QR por día**, firmado con `exp` y verificable sin internet (§8) |
| 5 | El canal de WhatsApp no estaba modelado | Plantillas, categorías, ventana de 24 h, costo y tier como entidades (§7.3) |
| 6 | Alcance de 7 fases | Orden de construcción recortado (§10) |

---

## 1. Los cuatro planos

La versión anterior tenía tres. **Faltaba el que sostiene el producto.**

```text
┌──────────────────────────────────────────────────────────────┐
│  INTELLIGENCE PLANE          el agente                       │
│  conversa, clasifica, propone — dentro de una lista cerrada  │
├──────────────────────────────────────────────────────────────┤
│  SCHEDULING PLANE            ← NUEVO                          │
│  se acuerda: cuándo escribir, a quién, y cuándo NO            │
├──────────────────────────────────────────────────────────────┤
│  CONSENT & POLICY PLANE      ← NUEVO                          │
│  quién autorizó, qué se puede enviar, por qué canal y a qué   │
│  costo. Ningún mensaje sale sin pasar por aquí                │
├──────────────────────────────────────────────────────────────┤
│  BUSINESS PLANE              Spring Boot + PostgreSQL         │
│  la verdad: contactos, eventos, registros, asistencia         │
└──────────────────────────────────────────────────────────────┘
```

Regla ampliada:

```text
El agente propone.
El Scheduling Plane decide cuándo.
El Policy Gate decide si se puede.
Spring ejecuta y lo deja auditado.
```

---

## 2. Arquitectura general

```text
                              INTERNET
        ┌──────────────┬──────────────────┬──────────────┐
        ▼              ▼                  ▼              ▼
  Landing opt-in   CTWA (anuncio)   WhatsApp webhook   Escáner puerta
        └──────────────┴────────┬─────────┴──────────────┘
                                ▼
                          WAF / Gateway
════════════════════════════════╪════════════════════════ VPC ══
                                ▼
┌───────────────────────────────────────────────────────────────┐
│                       SPRING BOOT CRM                         │
│                                                               │
│  Inbox / Idempotencia ──► Conversation Service                │
│                                   │                           │
│                                   ▼                           │
│  ┌─────────────────────────────────────────────────────────┐  │
│  │  CONSENT & POLICY GATE                                  │  │
│  │  ¿consintió? ¿está en supresión? ¿hay ventana abierta?  │  │
│  │  ¿la plantilla está aprobada? ¿excede el tope? ¿tier?   │  │
│  └─────────────────────────────────────────────────────────┘  │
│                                   │                           │
│         ┌─────────────────────────┼──────────────────┐        │
│         ▼                         ▼                  ▼        │
│   SCHEDULING PLANE          Domain Rules         Outbox       │
│   envio_programado          PostgreSQL CRM     WhatsApp Sender│
│   worker + cancelación                                        │
│         │                                                     │
│         └──── Agent Gateway ────────────────────┐             │
└─────────────────────────────────────────────────┼─────────────┘
                                                  ▼
                              ╔═══════════════════════════════╗
                              ║   AGENTE (red privada)        ║
                              ║   Input Guard                 ║
                              ║   Clasificador de intención   ║
                              ║   ── lista cerrada ──         ║
                              ║   ¿está en la lista?          ║
                              ║     sí → responder / proponer ║
                              ║     no → HUMAN_HANDOFF        ║
                              ║   Output Guard                ║
                              ║   Structured Result           ║
                              ╚═══════════════════════════════╝
                                        │
                              Knowledge Layer (Markdown/Obsidian)
```

---

## 3. Responsabilidades

**Spring Boot — Business + Control Plane.** Contactos, eventos, días, registros, asistencia, conversaciones, mensajes, **consentimiento**, QR y check-in, seguridad, auditoría, y la validación de todo lo que proponga el agente.

**Scheduling Plane — dentro de Spring.** Todo lo que ocurre *sin que nadie escriba primero*.

**Consent & Policy Gate — dentro de Spring.** Autoridad única sobre si un mensaje puede salir.

**Agente — Intelligence Plane.** Clasifica intención, redacta dentro de plantillas, propone acciones, resume feedback. **No conversa libre.**

**Knowledge Layer — Markdown/Obsidian en Git.** Configuración y contenido que edita marketing: textos, offsets, FAQ, fichas de evento.

---

# 4. CORRECCIÓN 1 — El plano de tiempo

El hueco estructural de la versión anterior. Toda la arquitectura era *entra mensaje → responde*. Pero el producto es **proactivo**: nadie escribe primero.

## 4.1 Qué resuelve

```text
Confirma María
      │
      ▼
Se programa su línea de tiempo personal
      │
      ├── −2 h    recordatorio        (se suprime si ya confirmó)
      ├── −1 h    recordatorio + ubicación
      ├── −30 min QR del día
      └── +cierre encuesta            (solo si escaneó)

En cualquier momento: BAJA o "No podré" → cancela todo lo pendiente
```

## 4.2 Modelo

```text
envio_programado
├── id
├── asistente_id
├── dia_evento_id          ← un evento multi-día genera una fila por día
├── plantilla              nombre exacto aprobado por Meta
├── params                 JSONB
├── send_at                cuándo debe salir
├── estado                 PENDIENTE | ENVIADO | CANCELADO | SUPRIMIDO | FALLIDO
├── motivo_estado          por qué se suprimió o canceló
├── intentos
├── idempotency_key UNIQUE (asistente_id, dia_evento_id, plantilla)
└── creado_en
```

`idempotency_key` es lo que garantiza que un reintento nunca mande dos veces el mismo recordatorio.

## 4.3 El worker

```text
cada 30 s
   ↓
SELECT ... WHERE estado='PENDIENTE' AND send_at <= now()
   FOR UPDATE SKIP LOCKED
   ↓
Policy Gate  ──rechaza──► estado = SUPRIMIDO + motivo
   ↓ acepta
Outbox → WhatsApp Sender
   ↓
estado = ENVIADO
```

`SKIP LOCKED` permite varias instancias sin mandar duplicados. En producción se refuerza con ShedLock.

## 4.4 Las tres reglas que dan el comportamiento

**Envío tardío.** El registro cierra 15 min antes; el QR sale 30 min antes. Quien se registre en esa ventana **nunca lo recibiría**.

```text
al programar: si send_at ya pasó → send_at = now()
```

Sin esta regla, entra gente sin código.

**Supresión.** Si ya confirmó, el recordatorio de −2 h se marca `SUPRIMIDO`, no se envía. Menos ruido, menos costo y menos bloqueos — las tres cosas a la vez.

**Cancelación en cascada.** `BAJA` o `CANCELADO` marcan como `CANCELADO` todo lo `PENDIENTE` de esa persona. Es control legal, no comodidad.

## 4.5 Evolución

Fase 1: tabla + worker. Fase 2: **Temporal**, un workflow por asistente y día, con señales y versionado — para que un deploy no rompa un evento en curso.

---

# 5. CORRECCIÓN 2 — La frontera del agente

Desde el **15 de enero de 2026**, Meta prohíbe asistentes de IA de propósito general en la WhatsApp Business Platform. Siguen permitidos los bots **acotados a un proceso de negocio**.

La versión anterior no tenía ninguna frontera: `Intent Router → Chat Agent → FAQ / Guidance / Soporte`. Eso es exactamente lo prohibido.

## 5.1 Lista cerrada de intenciones

```java
enum Intencion {
    CONFIRMAR_ASISTENCIA,
    CANCELAR_ASISTENCIA,
    ELEGIR_DIAS,
    CONSULTAR_UBICACION,
    CONSULTAR_HORARIO,
    REENVIAR_QR,
    DAR_FEEDBACK,
    SOLICITAR_BAJA,
    FUERA_DE_ALCANCE      // → handoff humano, nunca al modelo
}
```

**Todo lo que no está en la lista va a `FUERA_DE_ALCANCE`.** No hay categoría "otros" que el modelo pueda improvisar.

## 5.2 Las tres barreras

**1. El modelo clasifica, no conversa.** Recibe el mensaje y devuelve una intención de la lista más los datos extraídos. No genera la respuesta libremente.

**2. Las respuestas salen de la Knowledge Layer, no del modelo.** La ubicación, el horario y las FAQ vienen de las notas curadas por marketing. El modelo elige *cuál* aplica; no inventa el contenido.

**3. Output Guard.** Si el resultado no se mapea a una intención permitida y a una plantilla aprobada, no sale: va a handoff.

```text
Mensaje
   ↓
Input Guard          (longitud, idioma, inyección de prompt)
   ↓
Clasificador  ──►  ¿intención ∈ lista blanca?
                        │no → HUMAN_HANDOFF  (fin)
                        │sí
                        ▼
                   Knowledge Layer → contenido curado
                        ▼
                   Output Guard  ──►  ¿mapea a plantilla aprobada?
                        │no → HUMAN_HANDOFF
                        │sí
                        ▼
                   Structured Result → Spring
```

## 5.3 Dónde sí es libre el modelo

En la **clasificación de feedback post-evento**: leer texto libre, agrupar por tema, detectar sentimiento y escribir un resumen en el vault. Ahí el resultado **no va a WhatsApp**, va a una nota para marketing. Sin riesgo de política.

> Frase para el equipo: *el modelo entiende de todo, pero solo tiene permiso de hablar de ocho cosas.*

---

# 6. CORRECCIÓN 3 — Consentimiento y canal

En la versión anterior, `consent/` aparecía como módulo en la estructura de carpetas y **en ningún otro lado**. Mientras tanto sí estaban modelados Lead, Opportunity, Pipeline y Campaign.

El consentimiento no es un módulo más: **es la condición de existencia del canal**.

## 6.1 Modelo

```text
consentimiento
├── id
├── asistente_id
├── telefono_normalizado     E.164 — la clave real de supresión
├── otorgado_en              timestamp exacto
├── ip
├── texto_aceptado           el texto literal que leyó y aceptó
├── version_politica
├── canal_origen             LANDING | CTWA | IMPORTACION
├── revocado_en              nullable
└── motivo_revocacion        BAJA_USUARIO | REPORTE | ADMIN
```

```text
supresion_global
├── telefono_normalizado  UNIQUE
├── suprimido_en
└── motivo
```

**La supresión va por teléfono, no por `asistente_id`.** Si alguien pide la baja y mañana se registra de nuevo con otro nombre, sigue suprimido. Esa es la diferencia entre respetar una baja y aparentarlo.

Y `BAJA` es **estado terminal** de la máquina de estados: no se sale nunca.

## 6.2 El Policy Gate

Punto único por el que pasa **todo** mensaje saliente, venga del scheduler, del agente o de un humano en la consola.

```text
solicitud de envío
      ↓
1. ¿existe consentimiento vigente?        no → RECHAZADO
2. ¿está en supresión global?             sí → RECHAZADO
3. ¿excede el tope de frecuencia?         sí → SUPRIMIDO
4. ¿hay ventana de 24 h abierta?
      sí → puede ir texto libre o plantilla
      no → solo plantilla aprobada
5. ¿la plantilla está APROBADA por Meta?  no → RECHAZADO
6. ¿el tier del número lo permite hoy?    no → DIFERIDO
      ↓
   AUTORIZADO → Outbox
```

Todo rechazo queda en auditoría con motivo. Esto es lo que permite responder, meses después, *"¿por qué esta persona no recibió el recordatorio?"*.

> Que el gate sea uno solo es la decisión de diseño importante. Si hay dos caminos de salida, uno se olvidará de verificar.

## 6.3 El canal, modelado

Lo que faltaba por completo:

```text
plantilla
├── nombre                  el registrado en Meta
├── categoria               UTILITY | MARKETING | AUTHENTICATION
├── estado_aprobacion       BORRADOR | EN_REVISION | APROBADA | RECHAZADA
├── motivo_rechazo
├── idioma
└── variables[]

ventana_servicio
├── conversacion_id
├── abierta_hasta           +24 h desde el último mensaje entrante
└── tipo_apertura           SERVICIO | FEP_72H   (CTWA abre 72 h gratis)

envio_registro               para costos y auditoría
├── plantilla, categoria, pais
├── costo_estimado
├── gratis_por_ventana       boolean
└── estado_entrega           SENT | DELIVERED | READ | FAILED

numero_whatsapp
├── phone_number_id
├── quality_rating          VERDE | AMARILLO | ROJO
├── tier                    250 | 2000 | 10000 | 100000
└── destinatarios_hoy
```

Tres consecuencias de diseño:

1. **Los recordatorios son UTILITY, no MARKETING** — ~10x más baratos, y gratis dentro de una ventana de servicio abierta.
2. **El tier limita el día del evento.** Un número nuevo solo alcanza 250 destinatarios únicos por 24 h. Con 3.000 registrados hay que escalar semanas antes: es planificación, no un detalle técnico.
3. **El quality rating se monitorea.** Al pasar a amarillo, alerta. Es la señal temprana de que el número se está quemando.

## 6.4 Origen del opt-in

El "grupo de WhatsApp" del requisito original **no es implementable**: la Groups API oficial limita a 8 participantes, es invite-only y no expone los números de los miembros. Las librerías no oficiales banean el número en semanas.

Los dos orígenes válidos:

```text
LANDING  → formulario con casilla NO premarcada → consentimiento completo
CTWA     → anuncio abre WhatsApp → la persona escribe primero
           → ventana gratuita de 72 h (ctwa_clid en el referral)
```

`IMPORTACION` solo se acepta **con prueba de consentimiento previo**. Una lista de Excel sin opt-in verificable se rechaza en la importación: es la causa número uno de baneo y, bajo la Ley 29733 (reglamento vigente desde el 31-mar-2025), expone a multas de hasta 100 UIT.

---

# 7. Modelo de datos — lo corregido

```text
evento
├── id, nombre, sede, aforo, estado
└── dias[]                      ← faltaba por completo

dia_evento                      ← NUEVO
├── id, evento_id
├── fecha, inicio, fin
├── aforo_dia
└── cierre_registro             inicio − 15 min

asistente
├── id, whatsapp_id, telefono_normalizado
├── nombre, email
└── estado   REGISTRADO | CONFIRMADO | ASISTIO | RESPONDIO
          | CANCELADO | NO_SHOW | BAJA(terminal)

inscripcion_dia                 ← NUEVO: qué días eligió
├── asistente_id, dia_evento_id
└── estado

ticket_checkin                  ← un QR POR DÍA
├── id, asistente_id, dia_evento_id
├── token_firmado               Ed25519, opaco, sin PII
├── exp                         fin de ESE día → vencido no sirve
├── emitido_en
└── invalidado_en               al reemitir, el anterior muere

escaneo
├── ticket_id UNIQUE            ← la unicidad impide el segundo escaneo
├── escaneado_en, dispositivo
├── modo                        QR | MANUAL
└── motivo_manual               obligatorio si modo = MANUAL
```

**El token firma `(asistenteId, diaEventoId, exp)`** y no lleva nombre ni teléfono: un QR es texto que cualquiera lee con un celular. El escáner verifica la firma **con la clave pública, en el propio dispositivo**, sin red — porque el wifi de un local lleno es lo primero que falla.

---

# 8. Lo que se conserva sin cambios

De la arquitectura original, intacto:

- **"El agente propone, Spring valida y ejecuta"** — el principio correcto
- **Inbox/Outbox con idempotencia** por `provider_message_id`
- **ACK 200 rápido** sin esperar al agente
- **Separación** entre verdad empresarial y estado del agente
- **Agente en red privada**, nunca expuesto a internet
- **Auditoría con `actor_type = AI`**
- **No usar el teléfono como PK**
- **Spring Modulith**
- **Knowledge Layer en Markdown/Obsidian + Git**

---

# 9. Orden de construcción

Recortado. Leads, Opportunities, Pipeline, Campaigns, RRHH y Dirección salen del alcance hasta que el módulo de seguimiento esté en producción.

```text
Fase 1  Dominio + Consent Plane
        asistente · evento · dia_evento · consentimiento · supresion_global
        máquina de estados con BAJA terminal

Fase 2  Canal
        webhook · inbox · idempotencia · plantillas · POLICY GATE · outbox

Fase 3  Scheduling Plane
        envio_programado · worker · envío tardío · supresión · cancelación

Fase 4  Check-in
        dia_evento · ticket por día · firma Ed25519 · escáner offline
        check-in manual con motivo

Fase 5  Agente acotado
        clasificador con lista cerrada · guards · handoff · Knowledge Layer
        resumen de feedback

Fase 6  Producción
        verificación de negocio · número real · warm-up de tier
        Temporal · monitoreo de quality rating
```

**El agente es la fase 5, no la 1.** Sin las fases 1–4 no hay producto; sin el agente, sí lo hay.

---

# 10. Principio final

```text
El agente propone — dentro de ocho intenciones permitidas.
El Scheduling Plane decide cuándo.
El Policy Gate decide si se puede.
Spring ejecuta y lo deja auditado.
```

La versión anterior resolvía muy bien **cómo conversar**. Esta resuelve además **cómo acordarse** y **cuándo callarse**.
