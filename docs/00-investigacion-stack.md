# Investigación de stack — Sistema de agentes para marketing de eventos

> Alcance: selección de herramientas y justificación. **Sin arquitectura** (queda para el siguiente documento).
> Fecha: 2026-09-14.

---

## 0. TL;DR

| Capa | Elección | Alternativa | Por qué |
|---|---|---|---|
| Canal WhatsApp | **Meta WhatsApp Cloud API** vía BSP | Twilio / 360dialog | Único camino sin riesgo de baneo |
| Formularios/encuestas in-chat | **WhatsApp Flows** | Landing + link | Nativo, sin salir del chat, respuesta estructurada por webhook |
| Durabilidad y temporizadores | **Temporal** | Inngest (menos ops) | Recordatorios 2h/1h/30min y eventos multi-día que sobreviven deploys |
| Razonamiento de agentes | **LangGraph** (Python) | Mastra (si todo TS) | Grafo explícito, estado con checkpoints, human-in-the-loop |
| LLM | **Claude Sonnet 5** (Opus 5 para planificación/creativo) | — | Calidad + tool use; nunca expuesto como asistente abierto en WhatsApp |
| Interop de herramientas | **MCP** | REST interno | Desacopla agentes de integraciones |
| Estado transaccional | **PostgreSQL** (Supabase) | — | Asistencias, escaneos, consentimientos, idempotencia |
| Configuración y contenido | **Obsidian vault en Git** (frontmatter + Bases) | — | Editable por marketing, versionado, revisable |
| Landing pages | **Next.js** (repo plantilla, deploy por PR) | Astro | Generables por agente, formulario con consentimiento |
| Flyers | **HTML/SVG → PNG** (Satori/Puppeteer) + IA solo para fondo | Ideogram v3 | Texto exacto (fechas, precios) y marca consistente |
| Ads | **Meta Marketing API** + **TikTok Marketing API** | Ads CLI de Meta | Creación programática de campañas |
| Integraciones no críticas | **Ninguna herramienta extra** (~~n8n~~) | n8n solo si aparece un caso con muchos conectores | Ver §3.2: no aporta nada que este stack no cubra ya |
| Observabilidad LLM | **Langfuse** | LangSmith | Trazas, costos, evaluación |

---

## 1. Hallazgo bloqueante: el flujo "grupo de WhatsApp → DM automático" no es viable

Es el punto más importante de toda la investigación. **El requisito, tal como está escrito, no se puede implementar de forma legal ni estable.**

### 1.1 La Groups API oficial existe, pero no sirve para este caso

Meta abrió una Groups API en la Cloud API, pero con límites que la descartan:

- **Máximo 8 participantes por grupo.** No es un grupo de difusión de evento.
- Es **invite-only**: no existe endpoint para agregar participantes directamente.
- Requiere **Official Business Account (OBA)**.
- No expone un endpoint para extraer los números de los miembros y escribirles al privado.

Conclusión: no puedes "leer el grupo y mandar DM a cada quien" con la API oficial.

### 1.2 Las librerías no oficiales (Baileys, whatsapp-web.js) sí pueden, pero te queman el número

- Violan explícitamente los ToS de WhatsApp; los propios maintainers de Baileys lo advierten.
- Herramientas que hacen reverse-engineering de WhatsApp Web suelen durar **2–8 semanas** antes de ser detectadas.
- Reportes de industria: ~68% de negocios que usan automatización no oficial sufren al menos un baneo en 12 meses.
- Un baneo del número corporativo en plena campaña = pérdida total del canal y de la base de contactos.

**Veredicto: descartado para producción.** Solo aceptable en un prototipo desechable con número sacrificable.

### 1.3 Además, Meta prohibió los bots de LLM "abiertos" (enero 2026)

Desde el **15 de enero de 2026** (aplicable de inmediato a números registrados desde el 15 de octubre de 2025), la WhatsApp Business Solution Terms prohíbe **asistentes de IA de propósito general** sobre la plataforma: bots que conversan de cualquier tema sin estar acotados a un proceso de negocio.

Lo que **sí** sigue permitido: bots estructurados de atención, captura de leads, gestión de citas, estado de pedido, encuestas. Es decir, exactamente lo que este sistema necesita.

**Implicación de diseño:** el LLM vive *detrás* (redacta, clasifica, resume, decide), y el canal WhatsApp envía **plantillas aprobadas + Flows**. Nunca un "ChatGPT por WhatsApp".

### 1.4 El primitivo correcto: opt-in, no grupo

Reemplazar "se unen a un grupo" por:

1. **Click-to-WhatsApp Ads (CTWA)** desde Meta/Instagram → el usuario escribe primero → se abre una **ventana de entrada gratuita de 72 h** (identificada por `ctwa_clid` en el referral) donde *todos* los templates, incluidos marketing, son gratis.
2. O **landing page** con formulario: nombre, teléfono, checkbox de consentimiento explícito → opt-in registrado.

Ambos generan lo que la Groups API no da: **número + consentimiento verificable + ventana de mensajería abierta**.

Bonus: Meta reporta en LATAM costos por lead notablemente menores con CTWA frente a enviar a landing page. Vale la pena medirlo con A/B en la primera campaña.

---

## 2. Economía del canal (define qué se puede automatizar)

Desde el **1 de julio de 2025** WhatsApp cobra **por mensaje entregado**, no por conversación.

| Categoría | Rango aprox. USD/mensaje | Uso en este sistema |
|---|---|---|
| Marketing | 0.025 – 0.1365 | Invitación inicial, promos |
| Utility | 0.004 – 0.0456 | **Recordatorios, confirmación, QR, encuesta post-evento** |
| Authentication | 0.004 – 0.0456 | No aplica |
| Service (respuesta dentro de 24 h) | **Gratis** | Conversación de soporte |

Tres palancas de costo que el diseño debe explotar:

1. **Los recordatorios son Utility**, no Marketing (10x más barato). Están atados a una acción del usuario (se registró al evento) → categoría correcta.
2. Desde abril 2025, **los templates Utility son gratis dentro de una ventana de servicio de 24 h abierta**. Si el usuario responde "CONFIRMO", los siguientes recordatorios de ese día salen gratis.
3. La ventana **FEP de 72 h de CTWA** hace gratis todo el onboarding. Para eventos de varios días, encadenar el registro con CTWA es directamente una decisión de costos.

> Esto también implica que "mandar 4 recordatorios a todos" no es neutro: con 5.000 registrados son miles de mensajes facturables. El sistema debe permitir **reglas de supresión** (si ya confirmó, no le mandes el de 2 h).

---

## 3. El orquestador: Hermes vs n8n vs LangGraph vs Temporal

Es la pregunta central y la respuesta es que **no compiten en la misma capa**. Comparar Hermes con n8n es como comparar un motor con un chasis.

### 3.1 Hermes (Nous Research) — **descartado**

- Es un framework de **agente único persistente**, self-hosted, orientado a un asistente personal que aprende tus flujos (perfiles, memoria multinivel, gateway a Telegram/Discord/Slack/WhatsApp, cron por perfil).
- Su fortaleza es memoria de largo plazo y auto-mejora sobre *un* usuario. Su modelo mental es "un agente que te entiende profundamente".
- Lo que aquí se necesita es lo opuesto: **miles de timelines concurrentes** (uno por asistente por evento), con garantías de ejecución, reintentos, idempotencia y auditoría.
- No ofrece durabilidad de workflows, exactly-once, ni multi-tenancy. Su integración a WhatsApp pasa además por vías con el riesgo de §1.2.

**No usar como núcleo.** Como mucho, inspiración para la capa de memoria de los agentes.

### 3.2 n8n — **descartado para este proyecto**

n8n **sí** hace cosas que LangGraph no trae de fábrica. El problema es que ninguna aplica aquí.

| Lo que n8n aporta de verdad | Por qué no aplica en este stack |
|---|---|
| ~500+ conectores con OAuth gestionado (refresco de token, reintentos, paginación) | Solo se usan ~5 integraciones (Cloud API, Meta Ads, TikTok, Obsidian, Postgres) y todas requieren control fino. El nodo de WhatsApp de n8n no cubre Flows, validación de firma del webhook, gestión de plantillas ni envío del QR como media. Los otros 495 conectores son valor muerto. |
| Editor visual para perfiles no técnicos | **Ya resuelto por Obsidian** (§4). Meter n8n crea una *segunda fuente de verdad* de configuración compitiendo con el vault. |
| Runtime operativo incluido: receptor de webhooks, scheduler, cola, bóveda de credenciales, UI de ejecuciones | Temporal ya da scheduler durable, reintentos y visibilidad; el backend expone el webhook; el secret manager guarda credenciales. Redundante. |
| Prototipado en horas | Cierto, pero sería código desechable: nada de lo hecho en n8n se reutiliza al migrar. |

Costos de incorporarlo:

- **La lógica de negocio queda en JSON de nodos**: no testeable unitariamente, no revisable en PR, no refactorizable. Choca de frente con el requisito de *bajo acoplamiento y alta cohesión*.
- Consenso de la industria 2026: sacar la lógica de agente de n8n **en cuanto pasa de ~3 nodos**. Aquí se pasa el día uno.
- **Licencia Sustainable Use License**: uso interno libre, pero alojar workflows/credenciales *de clientes* o embeber n8n en tu producto exige licencia Enterprise o Embed. Si esto se vende como servicio, es un costo recurrente a presupuestar.

**Criterio general:** n8n gana cuando el valor está en la *cantidad de integraciones* y el flujo es lineal. Pierde cuando el valor está en la *lógica de dominio*. Este proyecto es el segundo caso.

**Cuándo reconsiderarlo:** si más adelante aparece un caso real de "conectar 20 SaaS distintos" (CRM, facturación, email marketing, formularios de terceros), n8n self-hosted vuelve a tener sentido — **aislado**, como servicio periférico, nunca en el timeline de recordatorios ni en el ciclo de vida del asistente.

### 3.3 LangGraph — **sí, para el razonamiento**

- Grafo explícito: nodos = agentes/pasos, aristas = control de flujo. Estado tipado con checkpoints y human-in-the-loop nativo.
- **1.0 estable desde octubre 2025**; en 2026 añadió streaming type-safe y subagentes async.
- Expone cada agente como **endpoint MCP** de fábrica → desacoplamiento real entre agentes y herramientas.
- Caveat: la edición **TypeScript va 4–8 semanas detrás de Python**. Si el equipo es TS-first, **Mastra** es la opción más limpia (mismo framing de workflow engine, mejor DX en Node).

**Rol:** decidir *qué* hace un agente (qué copy, qué segmento, qué campaña, cómo clasificar un feedback).

### 3.4 Temporal — **sí, es la columna vertebral**

El patrón de producción en 2026 es explícito: **un framework de agentes corriendo dentro de un motor de workflows durable**. El framework define *qué* hace el agente; el motor define *cómo sobrevive a un deploy*.

Por qué Temporal encaja exactamente con este problema:

- Es el estándar para *durable agent execution*: agentes que **esperan horas o días** (justo el caso: recordatorio a 2 h, a 1 h, QR a 30 min, encuesta post-evento, día 2, día 3).
- Un workflow por asistente: `sleep(hasta T-2h)` es una línea de código, no una tabla de cron.
- **Cancelación y señales**: si el usuario confirma o hace opt-out, se señaliza el workflow y los recordatorios pendientes se cancelan. Esto es lo que evita el desastre reputacional de seguir escribiendo a quien pidió parar.
- Historial replayable = **auditoría gratis** de qué se envió a quién y por qué.
- SDK en Python y TypeScript → convive con LangGraph (Python) y Next.js (TS).

**Alternativa pragmática: Inngest.** Mejor DX, steps que duermen días, tier gratis generoso, mucho menos ops que Temporal (que exige operar un cluster o pagar Cloud). Si el equipo es de 1–3 personas, **empezar en Inngest y migrar a Temporal si el volumen o compliance lo exige** es una decisión defendible. Trigger.dev es equivalente si prefieres compute gestionado.

### 3.5 Veredicto

```
Temporal (o Inngest)   → durabilidad, timers, reintentos, cancelación   [columna vertebral]
  └── LangGraph        → razonamiento y coordinación de agentes         [cerebro]
        └── MCP        → herramientas (WhatsApp, Meta Ads, Obsidian…)   [contratos]
n8n                    → descartado (ver §3.2)
Hermes                 → descartado (ver §3.1)
```

Esto es literalmente lo que pide el requisito de bajo acoplamiento: cada capa reemplazable sin tocar las otras.

---

## 4. Obsidian como base de datos: sí, pero solo para la mitad correcta

Obsidian **no es una base de datos transaccional**. Son archivos Markdown en disco: sin transacciones, sin concurrencia segura, sin índices bajo carga, sin integridad referencial. Escribir ahí cada escaneo de QR sería un error.

Pero **sí es excelente como fuente de verdad de configuración y contenido**, que es justo el requisito de "todo debe ser configurable":

- **Frontmatter YAML** = configuración estructurada y validable (plantillas de mensaje, offsets de recordatorio, reglas de segmento, prompts de cada agente, copy por campaña).
- **Bases** (plugin core desde Obsidian 1.9, archivos `.base` en YAML) da vistas tipo tabla/tarjetas sobre esas propiedades: marketing edita en una tabla, el sistema lee Markdown.
- **Local REST API** (plugin con CRUD completo, *patching* quirúrgico de headings/bloques/claves de frontmatter, búsqueda con JsonLogic y servidor MCP incluido) → los agentes leen y escriben el vault sin parsear archivos a mano. Existe también `markdown-vault`, un servidor REST compatible y dockerizable, si no quieres que Obsidian esté abierto en un equipo.
- **Git** como sincronización → cada cambio de un mensaje queda versionado, revisable en PR y reversible. Esto es auditoría de contenido regalada.

### División recomendada

| Va en Obsidian (Git) | Va en PostgreSQL |
|---|---|
| Plantillas de mensajes y su versión | Contactos, teléfonos, consentimiento |
| Offsets de recordatorio (−2h, −1h, −30m) | Estado por asistente y evento |
| Prompts y políticas de cada agente | Escaneos de QR, idempotencia |
| Copy y briefs de campaña | Métricas, costos por mensaje |
| Playbooks, criterios de segmentación | Logs de envío y errores |
| Fichas de evento (sede, horarios) | Respuestas de Flows |

Regla práctica: **si lo edita una persona, va en Obsidian; si lo escribe una máquina a alta frecuencia, va en Postgres.** Un paso de CI valida el frontmatter contra un JSON Schema antes de publicar la config — así una errata en un `.md` no tumba los envíos.

Google Sheets/Drive queda como **entrada y espejo de reporte**, nunca como estado operativo: no tiene bloqueos ni idempotencia y rompe con concurrencia.

---

## 5. Check-in por QR

Corrección importante al requisito: **el QR no debe contener nombre ni teléfono.**

- Un QR es texto plano legible por cualquiera; un JWT se decodifica trivialmente. Meter PII ahí es una fuga de datos servida en bandeja (y con la Ley 29733 vigente, sancionable).
- Correcto: **token firmado y opaco** (`ticket_id` + `event_id` + `exp`, firmado con Ed25519 o HMAC). El nombre se resuelve en el servidor al validar.
- **Validación offline**: el escáner (PWA) verifica la firma localmente con la clave pública — sin depender del wifi del local, que en eventos presenciales es lo primero que falla.
- **Cola local durable**: cada escaneo se persiste en el dispositivo y se sincroniza al recuperar red.
- La firma **no** evita el *passback* (pasarle el celular a un amigo). Eso requiere estado compartido de "ya admitido" — servidor o sincronización entre escáneres.

Stack: generación con cualquier lib de QR + firma en el backend; escáner PWA con `html5-qrcode`/zxing; envío del PNG como media message por Cloud API.

---

## 6. Encuestas y elección de días

**WhatsApp Flows** resuelve dos requisitos de golpe:

- "Que el cliente escoja qué días quiere venir" → Flow con date picker / multi-select, respuesta estructurada por webhook.
- Feedback post-evento (¿cómo le fue? ¿qué mejorar?) → Flow con rating picker + texto libre.

Ventaja medida: encuestas post-servicio en Flows reportan tasas de completado varias veces superiores a email, porque el usuario no sale de WhatsApp. Y el resultado llega como **datos estructurados**, no como texto libre que hay que parsear (el LLM solo se usa para clasificar el campo abierto).

---

## 7. Agentes de marketing (el resto del sistema)

| Agente | Herramienta | Nota |
|---|---|---|
| Campañas Meta/Instagram | **Meta Marketing API**; existe además un **Ads CLI** oficial pensado para agentes (salida JSON, flags sin prompt, exit codes) | El CLI simplifica mucho el tool-calling |
| Campañas TikTok | **TikTok Marketing API** (Smart+ unificó la creación de campañas en 2026); existe Agentic Hub | El endpoint legacy de creación quedó reemplazado |
| Landing pages | Repo plantilla **Next.js** + deploy por PR | El agente abre PR, un humano aprueba → control de marca y rollback |
| Flyers | **HTML/SVG → PNG** (Satori/Puppeteer) con IA solo para el fondo | Ver abajo |
| Atribución | **Conversions API** con `ctwa_clid` | Cierra el loop: lead de WhatsApp → conversión reportada a Meta |

### Sobre flyers generados por IA

Ideogram v3 lidera en tipografía legible y Nano Banana 2 / Imagen 4 en fotorrealismo. Pero para un flyer de evento **el texto debe ser exacto** (fecha, hora, dirección, precio). Ningún modelo garantiza eso.

Recomendación: **plantilla HTML/SVG con los datos reales + imagen generada solo como fondo**. Resultado: texto perfecto, marca consistente, costo casi cero por variante, y A/B testing trivial. La IA generativa se reserva para el arte, no para el dato.

---

## 8. Cumplimiento legal (Perú) — no es opcional

El **Reglamento de la Ley 29733** (D.S. 016-2024-JUS) está **vigente desde el 31 de marzo de 2025** y endureció el consentimiento para fines publicitarios:

- El consentimiento debe ser **previo, expreso, informado e inequívoco**. Un checkbox premarcado no vale.
- Si el titular **niega** el consentimiento, queda **prohibido** volver a contactarlo.
- Multas de hasta **100 UIT** (> S/ 515.000). La ANPD ya viene sancionando uso comercial indebido de datos.

Requisitos que esto impone al sistema desde el día uno:

1. **Registro de consentimiento**: timestamp, IP, texto exacto aceptado, versión de la política. Inmutable.
2. **Opt-out honrado en segundos**: palabra clave (BAJA/STOP) → cancela el workflow del asistente y suprime envíos futuros. Aquí es donde la cancelación de Temporal deja de ser lujo técnico y pasa a ser control legal.
3. **Retención definida** y borrado tras el evento.

Esto refuerza la conclusión de §1: sacar números de un grupo de WhatsApp y escribirles **no tiene consentimiento válido**. El opt-in de landing/CTWA sí.

---

## 9. Riesgos abiertos

| Riesgo | Impacto | Mitigación |
|---|---|---|
| Aprobación de templates por Meta (24–48 h, puede rechazar) | Bloquea el lanzamiento | Aprobar plantillas con antelación; variables, no texto nuevo por campaña |
| Límites de mensajería del número (tiers) | Cuello de botella con miles de registrados | Calentar el número; escalar tier antes del evento |
| Costo por mensaje escala lineal con asistentes | Presupuesto | Reglas de supresión + priorizar Utility + ventana FEP |
| Verificación de negocio + OBA | Semanas de trámite | Iniciar el proceso **ya**, es el camino crítico |

---

## Fuentes

- [Groups API — Meta for Developers](https://developers.facebook.com/documentation/business-messaging/whatsapp/groups)
- [WhatsApp Group API 2026: límites y alternativas — Unipile](https://www.unipile.com/whatsapp-group-api/)
- [Baileys, whatsapp-web.js, Selenium: el riesgo de baneo](https://leadnotifi.com/articles/unofficial-whatsapp-tools-ban-risk)
- [Baileys — repositorio oficial](https://github.com/whiskeysockets/Baileys)
- [WhatsApp cambia sus términos para excluir chatbots de propósito general — TechCrunch](https://techcrunch.com/2025/10/18/whatssapp-changes-its-terms-to-bar-general-purpose-chatbots-from-its-platform)
- [No todos los chatbots están prohibidos: la política de IA 2026 — respond.io](https://respond.io/blog/whatsapp-general-purpose-chatbots-ban)
- [Cambios en el precio de WhatsApp (julio 2025) — Twilio](https://help.twilio.com/articles/30304057900699-Notice-Changes-to-WhatsApp-s-Pricing-July-2025)
- [WhatsApp Business API Pricing 2026 — SetSmart](https://setsmart.io/blog/whatsapp-business-api-pricing)
- [La ventana de 72 h de Click-to-WhatsApp — 360Dialog](https://360dialog.com/blog/72-hour-click-to-whatsapp-ad-window/)
- [Click-to-WhatsApp Ads (CTWA): guía 2026 — AsisteClick](https://asisteclick.com/en/blog/click-to-whatsapp-ads-ctwa-conversion-2026/)
- [WhatsApp Flows: casos de uso y setup — EngageLab](https://www.engagelab.com/blog/whatsapp-flows)
- [LangGraph vs Temporal — LangChain](https://www.langchain.com/resources/langgraph-vs-temporal)
- [LangGraph vs n8n — ZenML](https://www.zenml.io/blog/langgraph-vs-n8n)
- [Automation Orchestration Tools 2026: Zapier vs n8n vs Temporal vs LangGraph](https://anycap.ai/page/en-US/ai/automation-orchestration-tools-guide)
- [Hermes Agent — Nous Research (docs)](https://hermes-agent.nousresearch.com/docs/integrations/providers)
- [Hermes Agent: guía de setup multi-agente — Codersera](https://codersera.com/blog/hermes-agent-guide-to-multi-agent-ai-setup/)
- [Mastra vs LangGraph.js — Developers Digest](https://www.developersdigest.tech/blog/mastra-vs-langgraph-js-2026)
- [Claude Agent SDK vs LangGraph — Developers Digest](https://www.developersdigest.tech/blog/claude-agent-sdk-vs-langgraph)
- [Mejores alternativas de colas de trabajo en 2026 — Inngest](https://www.inngest.com/blog/best-job-queue-alternatives)
- [Sustainable Use License — n8n Docs](https://docs.n8n.io/sustainable-use-license/)
- [Obsidian Local REST API (+ MCP)](https://github.com/coddingtonbear/obsidian-local-rest-api)
- [Obsidian Bases: guía completa de vistas de base de datos](https://got.md/obsidian-bases/)
- [Marketing API — Meta for Developers](https://developers.facebook.com/social-technologies/marketing-api/)
- [Meta Ads CLI para agentes de IA — PPC Land](https://ppc.land/metas-new-ads-cli-lets-ai-agents-manage-ad-campaigns-from-the-command-line/)
- [TikTok Marketing API: cómo funciona la automatización](https://winninghunter.com/blog/tiktok-marketing-api)
- [Diseñando check-in por QR que funciona sin wifi — DEV](https://dev.to/animesh_gupta_705a19fc6f8/designing-event-qr-check-in-that-works-when-the-venues-wi-fi-doesnt-i1l)
- [JWT Security Best Practices — Curity](https://curity.io/resources/learn/jwt-best-practices/)
- [Nuevo reglamento de Protección de Datos Personales — MINJUS](https://www.gob.pe/institucion/minjus/noticias/1137398-nuevo-reglamento-de-proteccion-de-datos-personales-refuerza-el-consentimiento-de-usuarios-para-recibir-llamadas-publicitarias)
- [Ley 29733 y marketing digital en Perú — Funnel](https://funnel.pe/ley-29733-proteccion-datos-marketing-peru/)
