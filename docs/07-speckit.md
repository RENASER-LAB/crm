# Arrancar con Spec Kit

## Flujo vigente para el chatbot independiente — 2026-10-02

Spec Kit ya está instalado desde `github/spec-kit` (CLI `1.0.14.dev0`, commit
`d2ddd910266ad14afe79c5414c88ee316aca6e9a`). Codex es la integración predeterminada;
Claude se conserva. No se necesita reinstalar el CLI ni reinicializar el repositorio.

- [Especificación del chatbot](../specs/Draft/002-chatbot-independiente/spec.md).
- [Plan técnico](../specs/Draft/002-chatbot-independiente/plan.md).
- [Tareas de implementación](../specs/Draft/002-chatbot-independiente/tasks.md).
- [Validación y continuación](../specs/Draft/002-chatbot-independiente/quickstart.md).
- [Constitución vigente 2.0.0](../.specify/memory/constitution.md).

Verificar con `specify integration status --json`. Las habilidades Codex se instalan en
`.agents/skills/speckit-*/SKILL.md` y se invocan como `$speckit-specify`, `$speckit-plan`,
`$speckit-tasks`, `$speckit-analyze`, `$speckit-implement` y `$speckit-converge`.
Son instrucciones del agente, no comandos de terminal. El selector `.specify/feature.json`
apunta a `002-chatbot-independiente`; la especificación 001 conserva sus documentos.

El contenido siguiente documenta el arranque original del proyecto. Sus fechas, Java 21,
instalación para Claude y restricciones del bot original son históricos; para el nuevo chatbot
mandan la constitución vigente y los artefactos 002, incluidos criterios de paridad y autonomía.

## Guía histórica del arranque inicial

## Instalación

```bash
uv tool install specify-cli --from git+https://github.com/github/spec-kit.git
```

```bash
specify init --here --integration claude
```

`--here` porque el repo ya existe con `docs/`. Si se queja por directorio no vacío, agregar `--force`.

---

## Orden de comandos

`/speckit.constitution` → `/speckit.specify` → `/speckit.plan` → `/speckit.tasks` → `/speckit.implement`

**Salten `/speckit.clarify`**: las decisiones abiertas ya se resolvieron en `05-modulo-seguimiento.md` §5.

⚠️ Con dos días, **no dejen que `/speckit.implement` corra todo de una**. Úsenlo por tarea, revisando cada una. La ceremonia completa puede comerse el tiempo que no tienen.

---

## 1. `/speckit.constitution`

Pegar:

```
Establece la constitución del proyecto "Seguimiento de asistentes a eventos por WhatsApp".
Cinco principios innegociables:

1. CONSENTIMIENTO PREVIO. Nadie recibe un mensaje sin haber aceptado explícitamente.
   Se guarda timestamp, IP, texto exacto aceptado y versión de la política.
   Un registro sin fila de consentimiento es un bug crítico, no un caso borde.

2. BAJA IRREVERSIBLE. "BAJA" detiene todo envío futuro para siempre, incluso si la
   persona se registra de nuevo. Cancela en cascada todo lo pendiente.

3. CERO DATOS PERSONALES EN EL QR. El token es opaco y firmado. Nombre y teléfono
   se resuelven en el servidor al validar. Un QR es texto legible por cualquiera.

4. LA PUERTA FUNCIONA SIN INTERNET. El escáner valida la firma localmente y encola
   los escaneos. Depender de la red en la puerta es un defecto de diseño.

5. CONFIGURACIÓN FUERA DEL CÓDIGO. Textos de mensajes y offsets de recordatorio se
   leen de notas Markdown con frontmatter. Un horario hardcodeado rompe la promesa
   central del producto.

Reglas transversales: toda operación que toque a un asistente es idempotente y deja
rastro en una auditoría append-only.
```

---

## 2. `/speckit.specify`

Pegar el contenido de `docs/05-modulo-seguimiento.md` §1 a §5, precedido de:

```
Construye la especificación de este módulo. El alcance es EXACTAMENTE lo listado
como "Dentro"; lo listado como "Fuera" no debe aparecer en la especificación.
La máquina de estados y las cuatro decisiones tomadas son requisitos, no sugerencias.

[pegar aquí §1 Alcance, §2 El flujo, §3 Máquina de estados, §5 Decisiones tomadas]

Restricción de contexto adicional: la entrega es el 16 de septiembre sobre el número
de prueba de Meta (5 destinatarios, sin verificación de negocio). El código debe ser
idéntico en producción: solo cambia el Phone Number ID.
```

---

## 3. `/speckit.plan`

```
Stack: Java 21 + Spring Boot, PostgreSQL con Flyway, Angular para landing y escáner.

- Mensajería: WhatsApp Cloud API por HTTP directo con RestClient (sin SDK de terceros).
- Programación de envíos: tabla envio_programado + @Scheduled cada 30s + ShedLock.
  Temporal queda fuera del alcance de esta fase.
- Firma de tickets: Ed25519 nativo del JDK (Signature.getInstance("Ed25519")).
  El escáner verifica con la clave pública en el navegador.
- QR: ZXing.
- Análisis de feedback: SDK oficial com.anthropic:anthropic-java, modelo claude-opus-5.
- Configuración: frontmatter YAML leído con SnakeYAML.

Define estos cuatro puertos como frontera entre módulos, cada uno con una
implementación falsa activa bajo el perfil "dev":

  WhatsAppGateway     — sendTemplate, sendImage, sendLocation
  TicketSigner        — sign(asistenteId, diaEventoId, exp), verify(token)
  EventConfigSource   — load(slug) -> EventConfig
  FeedbackAnalyzer    — summarize(List<String>) -> FeedbackSummary

Organiza en paquetes con un único dueño cada uno:
  whatsapp/ · attendee/ + web/ · scheduling/ ticketing/ insights/ config/
```

---

## 4. `/speckit.tasks`

Sale solo del plan. Después **contrástenlo contra `05-modulo-seguimiento.md` §4** y agreguen lo que falte, sobre todo:

- Registrar los 5 números destinatarios y confirmar cada código
- Someter las 5 plantillas a revisión de Meta (no es una tarea de código, pero bloquea todo)
- La regla de envío tardío: si al programar un envío su hora ya pasó, se envía de inmediato

Repartan las tareas según el dueño del paquete que tocan.

---

## Nota

Spec Kit no sabe de los tiempos de Meta ni de la Ley 29733. Esos plazos y restricciones viven en `01-plan-48h.md` y `02-tareas-equipo.md`, y hay que sostenerlos a mano.
