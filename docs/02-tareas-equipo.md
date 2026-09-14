# Tareas para 4 personas — 14 al 16 de septiembre

---

## A. ¿WhatsApp pide requisitos para crear un chatbot?

### Para la demo del 16 (número de prueba): **nada**

Cuenta de Facebook + crear la app. Sin documentos, sin verificación, sin costo, sin espera.

### Para producción: sí, y son varios

| Requisito | Detalle |
|---|---|
| Meta Business Portfolio **verificado** | Documentos legales: RUC / ficha de constitución, comprobante de domicilio, web con dominio propio, correo corporativo (no Gmail) |
| Número dedicado | **No puede estar activo** en WhatsApp normal ni en la app WhatsApp Business. Si lo está, hay que darlo de baja primero y esperar |
| Display name | Pasa revisión de Meta; debe corresponder al negocio real |
| Plantillas | Cada una aprobada individualmente |
| **Opt-in** | **Obligatorio por política**, no solo por ley. Desde nov 2024 puede ser general (no específico de WhatsApp), pero **debe nombrar explícitamente al negocio** del que se recibirán mensajes |
| Rubro permitido | Prohibidos: armas, drogas, contenido adulto, tabaco, apuestas con dinero real fuera de regiones licenciadas |
| Sin IA de propósito general | Desde el 15 ene 2026. Bots estructurados (citas, encuestas, leads) sí |

> ⚠️ **Relevante para eventos**: si el evento incluye venta de alcohol, las plantillas no pueden promocionarlo. El recordatorio de asistencia no tiene problema; un "2x1 en tragos" sí lo tiene.

---

## B. ¿Nos pueden banear por spam?

Sí, pero **funciona distinto** a lo que se suele temer, y es gestionable.

### No es un interruptor, es un termómetro

Con la API oficial no hay baneo instantáneo por volumen. Lo que existe es un **quality rating** (verde / amarillo / rojo) calculado sobre **bloqueos y reportes de usuarios reales**, más cómo interactúan con los mensajes.

La degradación es progresiva y da margen para corregir:

```
verde → amarillo (aviso) → rojo (número marcado) → bajada de tier → restricción
```

Muy distinto del baneo por Baileys (§1.2 del doc de investigación), que sí es muerte súbita del número por usar un cliente no oficial.

### La escalera de límites

| Estado | Destinatarios únicos / 24 h |
|---|---|
| Cuenta nueva | 250 |
| Tras Business Verification | 2.000 |
| Siguientes niveles | 10.000 → 100.000 → ilimitado |

Meta revisa cada **6 horas** si corresponde subir de nivel. Sube automáticamente si la calidad es buena y usaste al menos la mitad del límite actual cada día durante 7 días.

**Implicación directa:** una cuenta nueva **no puede** avisar a 5.000 asistentes el día del evento. Hay que subir de tier con semanas de anticipación. Es planificación de campaña, no un detalle técnico.

### El riesgo real de este sistema

4 recordatorios × miles de personas es exactamente el patrón que dispara bloqueos. Si un 2 % bloquea, la calidad cae.

### Mitigaciones — que son features del producto, no parches

1. **Opt-in explícito** en la landing, con el nombre del negocio visible. Sin esto, todo lo demás da igual.
2. **Opt-out en cada plantilla** y honrado en segundos. Un usuario que quiere salir y no puede, bloquea — y el bloqueo sí cuenta contra ti.
3. **Supresión inteligente**: si ya confirmó asistencia, **no** mandarle el recordatorio de 2 h. Menos mensajes, menos bloqueos, menos costo. Las tres cosas a la vez.
4. **Tope de frecuencia** por persona y por evento, configurable en el vault de Obsidian.
5. **Warm-up**: subir volumen gradualmente, nunca saltar de 50 a 5.000.
6. **Monitoreo del quality rating**: Meta lo expone en el panel y avisa por webhook. Alerta en cuanto pase a amarillo.
7. **Segmentar**: priorizar a quien interactuó antes.

### Para la demo del 16: riesgo prácticamente nulo

Número de prueba, 5 destinatarios que aceptaron participar. No hay a quién molestar.

---

## C. Reparto de tareas — 4 personas, sin dependencias entre sí

Stack: **Spring Boot + PostgreSQL + Angular**.

La independencia no sale del reparto, sale de **congelar los contratos antes de empezar**. Una sesión de 90 minutos hoy compra 40 horas de trabajo en paralelo.

---

### C.0 Hora 0 — los 4 juntos, 90 minutos

Se escribe, se mergea a `main`, y **a partir de ahí nadie vuelve a tocar estos archivos sin avisar al grupo**.

**1. `build.gradle` con TODAS las dependencias de una vez.** Si cada uno agrega las suyas después, hay conflicto garantizado.

```groovy
implementation("org.springframework.boot:spring-boot-starter-web")
implementation("org.springframework.boot:spring-boot-starter-data-jpa")
implementation("org.springframework.boot:spring-boot-starter-validation")
implementation("org.flywaydb:flyway-core")
implementation("org.flywaydb:flyway-database-postgresql")
runtimeOnly("org.postgresql:postgresql")
implementation("com.anthropic:anthropic-java:2.34.0")
implementation("com.google.zxing:core:3.5.3")
implementation("com.google.zxing:javase:3.5.3")
implementation("net.javacrumbs.shedlock:shedlock-spring:5.16.0")
implementation("org.yaml:snakeyaml")
```

**2. `V1__schema.sql`** (Flyway): `evento`, `asistente`, `consentimiento`, `escaneo`, `envio_programado`.
Después de esta, **cada quien numera la suya**: `V2__p1_...`, `V3__p4_...`. Nunca se edita una migración ya mergeada.

**3. Los cuatro puertos.** Esto es lo que vuelve el trabajo independiente: cada persona es dueña de una interfaz y nadie necesita la implementación de otro para avanzar.

```java
public interface WhatsAppGateway {                      // P1
    String sendTemplate(String to, String template, Map<String,String> params);
    String sendImage(String to, byte[] png, String caption);
    String sendLocation(String to, double lat, double lng, String nombre);
}

public interface TicketSigner {                         // P4
    String sign(UUID ticketId, UUID eventoId, Instant exp);
    Optional<TicketClaims> verify(String token);
}

public interface EventConfigSource {                    // P4 — lee Obsidian
    EventConfig load(String slug);   // offsets, copy, sede
}

public interface FeedbackAnalyzer {                     // P4
    FeedbackSummary summarize(List<String> respuestas);
}
```

**4. Los fakes, en el mismo commit.** Sin esto el contrato no sirve de nada.

```java
@Profile("dev")
@Component
class FakeWhatsAppGateway implements WhatsAppGateway {
    public String sendTemplate(String to, String t, Map<String,String> p) {
        log.info("[FAKE WA] -> {} | {} | {}", to, t, p);
        return "fake-" + UUID.randomUUID();
    }
}
```

Todos corren con `--spring.profiles.active=dev` hasta que P1 termine. Cuando termina, **se cambia un perfil**, no se toca código ajeno.

**5. El contrato HTTP** (rutas + DTOs de request/response), aunque los métodos devuelvan datos falsos.

**6. Los nombres exactos de las plantillas.** Si P1 registra `recordatorio_evento` y P4 invoca `recordatorio`, se descubre el 16 y no antes.

---

### C.1 Paquetes — un dueño cada uno, cero conflictos de merge

```
com.renaser.agents
├── whatsapp/     P1   gateway, webhook, parseo de eventos
├── attendee/     P2   entidades, repos, dominio, máquina de estados
├── web/          P2   controllers + DTOs
├── scheduling/   P4   @Scheduled, envíos programados
├── ticketing/    P4   firma Ed25519, generación de QR
├── insights/     P4   agente de feedback
└── config/       P4   lector del vault de Obsidian

frontend/        P3   Angular: landing + escáner (carpeta aparte)
```

Nadie edita el paquete de otro. Si hace falta algo, se pide por el puerto.

---

### P1 — Canal WhatsApp

**No depende de nadie. Empieza primero porque su trámite tiene reloj.**

Hoy:
- [ ] App de Meta + Test Business Account
- [ ] Registrar y confirmar los **5 números** destinatarios
- [ ] **Token de system user sin expiración**
- [ ] **Someter las 5 plantillas a revisión** ← lo más urgente del proyecto
- [ ] `cloudflared` + `POST /webhook` con validación de `X-Hub-Signature-256`
- [ ] **Suscribir el campo `messages` en la WABA**
- [ ] Publicar los 2 Flows estáticos
- [ ] Iniciar la verificación de negocio (para producción, no para el 16)

Mañana:
- [ ] `CloudApiWhatsAppGateway implements WhatsAppGateway` con `RestClient`
- [ ] Parseo del webhook → publica eventos de dominio (`AsistenteConfirmo`, `AsistenteSolicitoBaja`, `FlowRespondido`)

> P2 escucha esos eventos con `@EventListener` y no necesita saber nada de la Cloud API.

---

### P2 — Dominio y datos

**No depende de nadie.**

Hoy:
- [ ] Entidades JPA + repositorios sobre `V1__schema.sql`
- [ ] `POST /registro`: valida, guarda asistente + **consentimiento (timestamp, IP, texto aceptado, versión de política)**
- [ ] **Publicar los controllers con respuestas falsas en la primera hora y mergear.** Es lo que desbloquea a P3: tiene un endpoint real devolviendo datos inventados mientras la lógica se construye.
- [ ] Máquina de estados: `REGISTRADO → CONFIRMADO → ASISTIO` / `CANCELADO` / `BAJA`

Mañana:
- [ ] `@EventListener` de los eventos de P1
- [ ] `POST /scan`: verifica con `TicketSigner`, **idempotente** (segundo escaneo → 409 con mensaje claro)
- [ ] `GET /metricas`: registrados / confirmados / escaneados

---

### P3 — Angular: landing y escáner

**No depende de nadie desde la hora 1**, porque los endpoints de P2 ya existen aunque mientan.

Hoy:
- [ ] Landing: nombre, teléfono, **checkbox de consentimiento NO premarcado**, política visible con el nombre del negocio
- [ ] Validación de teléfono internacional (`+51...`)
- [ ] POST a `/registro` + pantalla de éxito
- [ ] Servicio Angular con los DTOs del contrato

Mañana:
- [ ] Escáner con `html5-qrcode`: cámara, lectura, POST a `/scan`
- [ ] Estados legibles a 2 metros: ✅ válido con nombre / ⚠️ ya escaneado / ❌ inválido
- [ ] Cola offline: si falla la red, guarda y reintenta
- [ ] Panel de métricas para proyectar en la demo

---

### P4 — Programación, ticketing, agente y configuración

**No depende de nadie: trabaja contra `FakeWhatsAppGateway`.**

Hoy:
- [ ] `TicketSigner` con **Ed25519 nativo del JDK** (`Signature.getInstance("Ed25519")`), sin PII en el token
- [ ] Generación del PNG con ZXing
- [ ] `@Scheduled(fixedDelay = 30000)` que toma `envio_programado` vencidos y llama al puerto
- [ ] ShedLock, por si corren más de una instancia

Mañana:
- [ ] Al confirmarse un registro, programar: −2 h, −1 h (+ ubicación), −30 min (QR), post-evento
- [ ] **Regla de supresión**: si ya confirmó, se salta el de −2 h
- [ ] Cancelación en cascada ante `BAJA`
- [ ] `EventConfigSource`: lee el frontmatter del vault con SnakeYAML — offsets y copy **de verdad**, no hardcodeados
- [ ] `FeedbackAnalyzer` con `com.anthropic:anthropic-java` y `claude-opus-5`; escribe el resumen como nota nueva en el vault

---

### C.2 Las reglas que mantienen la independencia

1. **Nadie espera a P1.** Todos corren con perfil `dev` y el gateway falso.
2. **P2 mergea los controllers con datos falsos en la primera hora.** Es su obligación más importante del día, por encima de la lógica real.
3. **Nadie edita el paquete de otro.** Si necesitas algo ajeno, se agrega al puerto y se avisa en el grupo.
4. **Nadie edita una migración ya mergeada.** Se agrega una nueva numerada.
5. **`build.gradle` y `application.yml` solo se tocan en la hora 0.** Después, avisando.
6. **Ramas cortas, merge a `main` al menos 2 veces al día.** Una rama de 20 horas es un conflicto garantizado.

## D. Puntos de sincronización

| Momento | Qué tiene que estar listo |
|---|---|
| **Hoy 14, fin del día** | Plantillas **enviadas** a revisión. Webhook recibiendo un mensaje real. Landing guardando en BD. |
| **15, mediodía** | Stub reemplazado por el envío real. Registro → confirmación funcionando de punta a punta. |
| **15, fin del día** | Ciclo completo con un evento de prueba con offsets en **minutos**: registro → recordatorios → QR → escaneo → encuesta. |
| **16, mañana** | **Ensayo completo dos veces.** Sin tocar código. Solo se arreglan fallos que aparezcan en el ensayo. |

> El 16 por la mañana **no se programa nada nuevo**. Es la regla que salva la entrega.

---

## E. Reglas del sprint

1. **Nadie espera a P1.** Todos programan contra el stub.
2. Un evento de prueba con offsets en minutos (no horas) para poder reproducir el ciclo entero las veces que haga falta.
3. Si algo de la lista de recortes (§3 del plan 48 h) se cuela, se saca. Los agentes de Meta Ads y la generación de flyers son fase 2.
4. Todo secreto en `.env`, nunca commiteado. El token de WhatsApp permite enviar en nombre de la cuenta.
