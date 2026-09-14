# Reparto del proyecto completo — 4 personas

> Complementa `02-tareas-equipo.md`, que cubre solo las 48 h de la demo (Fase 0).

---

## 1. El criterio de división

Cuatro **áreas de propiedad estables**, no tareas sueltas. Cada persona es dueña de su área durante todo el proyecto: acumula contexto, nadie pisa el código de nadie, y las dependencias se resuelven siempre por un contrato.

| | Área | Es dueño de | La frontera |
|---|---|---|---|
| **P1** | **Integraciones externas** | WhatsApp Cloud API, Meta Marketing API, TikTok Marketing API, Conversions API. Cuentas, tokens, plantillas, cuotas, cumplimiento de políticas | Expone todo como **herramientas** (MCP). No decide *qué* se hace, solo *cómo* se hace la llamada |
| **P2** | **Núcleo: dominio, datos y API** | Entidades, consentimiento, máquina de estados, auditoría, API interna, reportes | Fuente de verdad del estado. Nadie más escribe en las tablas del dominio |
| **P3** | **Experiencia** | Landings, escáner, consola de marketing, plantillas de flyers, sistema de diseño | Todo lo que ve un humano, sea cliente o del equipo |
| **P4** | **Agentes y orquestación** | Durabilidad (Temporal), scheduler, ticketing, agentes, configuración en Obsidian | Decide *qué* hay que hacer. Consume las herramientas de P1 |

**La frontera que sostiene todo el proyecto: P1 construye herramientas, P4 construye los cerebros que las usan.** Es literalmente la línea de MCP. Cuando el sistema crezca a diez agentes, P1 sigue sin tocar lógica de agente y P4 sigue sin tocar un token de OAuth.

---

## 2. Fases

| Fase | Cuándo | Qué se logra |
|---|---|---|
| **0 — Demo** | 14–16 sep | Timeline del asistente end-to-end sobre número de prueba |
| **1 — Producción** | ~3–4 semanas | El mismo timeline, con número verificado, durable y multi-evento |
| **2 — Agentes de marketing** | ~4–6 semanas | Campañas, landings y creatividades generadas por agentes |
| **3 — Escala y aprendizaje** | continuo | Multi-cliente, segmentación, A/B, control de costos |

---

# FASE 0 — Demo (14–16 sep)

Detallada en `02-tareas-equipo.md` §C. Resumen:

| | Entrega |
|---|---|
| P1 | App de Meta, 5 números, token permanente, **5 plantillas a revisión hoy**, webhook, 2 Flows |
| P2 | Esquema, `/registro` con consentimiento, controllers falsos en la primera hora, máquina de estados |
| P3 | Landing con consentimiento, escáner con validación offline, panel de métricas |
| P4 | Ed25519 + QR, `@Scheduled`, supresión y cancelación, lectura del vault, agente de feedback |

---

# FASE 1 — Producción

Objetivo: lo mismo que la demo, pero que aguante un evento real de miles de personas.

### P1 — Integraciones

- [ ] **Verificación de negocio completada** (iniciada el 14) y OBA
- [ ] Número real provisionado; display name aprobado
- [ ] Las 5 plantillas migradas a la WABA de producción + versionado de plantillas
- [ ] **Plan de warm-up de tier**: de 250 → 2.000 → 10.000 destinatarios/24 h, con calendario previo al primer evento grande
- [ ] Webhook de **quality rating**: alerta automática al pasar a amarillo
- [ ] Reintentos y backoff ante errores de la Cloud API; manejo de rate limits
- [ ] Registro de costo por mensaje enviado (categoría, país, si cayó en ventana gratuita)
- [ ] Flows dinámicos **con endpoint** (días disponibles según aforo real)

### P2 — Núcleo

- [ ] **Multi-evento y multi-edición**: un asistente en varios eventos y varios días
- [ ] Aforo y cupos por día
- [ ] **Auditoría append-only** de todo mensaje enviado: a quién, qué plantilla, por qué, costo
- [ ] Registro de opt-out con motivo y timestamp; lista de supresión global
- [ ] Política de retención y borrado automático tras el evento (Ley 29733)
- [ ] Importación desde Sheets **con verificación de opt-in** — rechaza contactos sin consentimiento probado
- [ ] Idempotencia de extremo a extremo: ningún mensaje duplicado ante reintentos
- [ ] Reportes: asistencia, no-show, conversión por canal de origen

### P3 — Experiencia

- [ ] **Consola de operación**: ver asistentes, estados, reenviar QR, buscar por nombre
- [ ] Escáner endurecido: multi-dispositivo, sincronización de "ya admitido" entre escáneres
- [ ] Modo puerta: pantalla grande, alto contraste, usable con una mano y sin mirar
- [ ] Landing con diseño de marca real, responsive, métricas de conversión
- [ ] Accesibilidad y textos legales revisados

### P4 — Orquestación

- [ ] **Migración del scheduler a Temporal**: un workflow por asistente y evento
- [ ] Señales de confirmación, opt-out y cambio de días
- [ ] **Versionado de workflows** (un evento en curso no puede romperse por un deploy)
- [ ] Reglas de supresión y tope de frecuencia, configurables desde el vault
- [ ] Validación del frontmatter del vault contra JSON Schema en CI
- [ ] Publicación de la configuración validada al runtime
- [ ] Observabilidad: Langfuse para las llamadas al modelo, UI de Temporal para los timelines

---

# FASE 2 — Agentes de marketing

Aquí el sistema deja de ser "recordatorios de eventos" y se convierte en lo que pide el enunciado.

### P1 — Integraciones (las herramientas)

- [ ] **Servidor MCP de Meta Ads**: crear y pausar campañas, ad sets, creatividades; leer insights
- [ ] **Servidor MCP de TikTok Ads** (Smart+ unificó la creación de campañas)
- [ ] **Conversions API** con `ctwa_clid`: reportar leads y asistencias reales de vuelta a Meta
- [ ] Gestión de credenciales y refresco de tokens por cliente
- [ ] **Límites de gasto por herramienta**: un agente no puede exceder un presupuesto diario. Barrera dura, no un prompt
- [ ] Modo simulación para todas las herramientas de gasto (dry-run obligatorio antes de ejecutar)

### P2 — Núcleo

- [ ] Modelo de campaña, creatividad, audiencia y atribución
- [ ] Vinculación lead → campaña → asistencia → feedback (el ciclo cerrado)
- [ ] Cálculo de costo por lead y costo por asistente confirmado, por canal
- [ ] Segmentos derivados: asistió y calificó bien, no-show reincidente, nunca confirmó

### P3 — Experiencia

- [ ] **Generador de landing pages**: repo plantilla + despliegue por PR, con aprobación humana
- [ ] **Plantillas de flyer en HTML/SVG** parametrizadas (fecha, hora, sede, precio) → PNG
  > El texto se renderiza con datos reales; la IA solo genera el fondo. Ningún modelo garantiza una fecha correcta dentro de una imagen
- [ ] Sistema de diseño con los tokens de marca del cliente
- [ ] **Consola de agentes**: qué propuso cada agente, qué se aprobó, qué se ejecutó y cuánto costó

### P4 — Agentes (los cerebros)

- [ ] **Plataforma de agentes**: registro, memoria, trazas, evaluación
- [ ] Agente de campaña: propone segmento, presupuesto, copy y creatividad a partir del brief del vault
- [ ] Agente creativo: genera copy y briefs visuales
- [ ] Agente de análisis: lee insights y propone ajustes de presupuesto
- [ ] Agente de feedback (evolución del de Fase 0): temas, sentimiento, tendencia entre eventos
- [ ] **Human-in-the-loop obligatorio** en todo lo que gaste dinero o se publique
- [ ] Coordinación entre agentes — **aquí sí entra LangGraph**, cuando hay más de un agente que coordinar
- [ ] Evaluación: conjunto de casos para medir si un cambio de prompt mejora o empeora

---

# FASE 3 — Escala y aprendizaje

| | Tareas |
|---|---|
| **P1** | Multi-WABA (un número por cliente), rotación de números, panel de salud y calidad por número |
| **P2** | Multi-tenant con aislamiento de datos, exportación por cliente, SLA de borrado |
| **P3** | Autoservicio: el cliente crea su evento y ve sus métricas sin pedírnoslo |
| **P4** | A/B de copy y horarios de recordatorio, optimización de la ventana gratuita de 72 h, predicción de no-show |

---

## 3. Lo que se comparte

No tiene dueño fijo; rota:

- **Revisión de código**: cada PR lo revisa alguien de otra área. Es el mecanismo que evita cuatro islas.
- **Guardia de evento**: en cada evento real, una persona de turno. Rota.
- **Documentación de decisiones**: quien toma una decisión de arquitectura la escribe en `docs/`.

---

## 4. Definición de terminado

Una tarea está lista cuando:

1. Tiene prueba automatizada (o una razón escrita de por qué no)
2. Funciona con la configuración leída del vault, **no con valores hardcodeados**
3. Es idempotente ante reintentos
4. Deja rastro en la auditoría si toca a un asistente o gasta dinero
5. La revisó alguien de otra área

---

## 5. Riesgos por área

| Área | Riesgo principal | Señal temprana |
|---|---|---|
| P1 | El número pierde calidad y baja de tier en plena campaña | Quality rating en amarillo |
| P2 | Contactos sin opt-in probado entrando por la importación de Sheets | Registros sin fila en `consentimiento` |
| P3 | El escáner falla en la puerta con cola de gente | Latencia o errores en el ensayo previo |
| P4 | Un agente gasta presupuesto sin supervisión | Ejecución de una herramienta de gasto sin aprobación registrada |
