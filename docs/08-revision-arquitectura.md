# Revisión de la arquitectura CRM + LangGraph

> Sobre `arquitectura_crm_springboot_langgraph_whatsapp.md`.

**Veredicto: buena arquitectura de destino, mala arquitectura de arranque.** El reparto de responsabilidades es correcto y la sostendría a 12–18 meses. Pero tiene un hueco estructural, un riesgo de plataforma y un alcance imposible para el 16.

---

## 1. Lo que está bien — y no es poco

**"LangGraph propone, Spring valida y ejecuta."** Es el principio correcto y está bien sostenido en todo el documento. Un modelo nunca escribe en la base; devuelve acciones propuestas que el dominio acepta o rechaza. Mucha gente no llega a esto hasta después del primer incidente.

**Inbox/Outbox con idempotencia por `provider_message_id`.** Correcto y necesario: Meta reintenta webhooks y duplica entregas.

**ACK 200 rápido sin esperar a LangGraph** (§6). Correcto. Si el webhook tarda, Meta reintenta y se procesa dos veces el mismo mensaje.

**Separación de la verdad empresarial y el estado del agente** (§4, §19). Que los checkpoints vivan en otro esquema evita que el estado conversacional contamine el dominio.

**LangGraph nunca expuesto a internet** (§27).

**Auditoría con `actor_type = AI`** (§28). Poder distinguir qué hizo un agente de qué hizo un humano es exactamente lo que se necesita cuando algo sale mal.

**No usar el teléfono como PK** (§8). Correcto: la gente cambia de número.

**Spring Modulith** (§20). Buena elección — módulos con frontera verificable sin pagar el costo de microservicios.

---

## 2. Problemas, por gravedad

### 2.1 🔴 Choca de frente con la política de Meta de enero 2026

Desde el **15 de enero de 2026** la WhatsApp Business Solution Terms prohíbe **asistentes de IA de propósito general**: bots con LLM que sostienen conversación abierta y no están acotados a un proceso de negocio concreto.

Lo que describe el documento es justamente eso: `Intent Router` → `Chat Agent` → *Event Help*, *FAQ*, *Guidance*, *Soporte*, "mesa de ayuda inteligente", "razonamiento". No hay en todo el documento **una sola frontera** que diga qué NO puede responder el agente.

Lo que sigue permitido son bots estructurados: citas, encuestas, captura de leads, estado de pedido.

**No es que la arquitectura sea inviable — es que le falta el límite.** Hay que añadir explícitamente:

- Lista cerrada de intenciones atendibles; todo lo demás va a handoff humano, no al modelo.
- El LLM clasifica y redacta dentro de plantillas; no conversa libre.
- Las respuestas salen de la Knowledge Layer curada, no de conocimiento general del modelo.

Sin esto, el riesgo no es técnico: es que Meta cierre el número.

### 2.2 🔴 Falta la dimensión TIEMPO — la omisión estructural

Toda la arquitectura es **reactiva**: entra un mensaje → se responde. Los 35 apartados describen ese ciclo.

Pero el requisito central del proyecto es **proactivo y programado**:

- recordatorio a −2 h, a −1 h
- QR a −30 min
- encuesta post-evento
- eventos multi-día con días elegidos por la persona
- cancelación de todo lo pendiente ante `BAJA`

Nada de eso entra por webhook. **Nadie escribe primero.**

En el documento solo aparece §26 "Follow-up" con *"sin respuesta durante X tiempo → FollowUpRequested"*, sin decir **quién dispara ese reloj**.

Y **Outbox no es un scheduler**: el outbox garantiza que un mensaje ya decidido se entregue; no decide *cuándo* nace. Falta la pieza que sabe que a las 18:00 hay que escribirle a 400 personas, que puede cancelarse, y que sobrevive a un deploy.

> Es el hueco más grande del documento. Sin esto no existe el producto que se pidió.

### 2.3 🟠 El consentimiento es un ciudadano de segunda

Aparece `consent/` como módulo en §20 y **en ningún otro lado**: ni en el modelo de datos (§8), ni en el flujo (§5), ni en los estados de `EventRegistration`, ni en la auditoría.

En cambio sí están modelados `Lead`, `Opportunity`, `Pipeline`, `Campaign`, `Ticket`.

Las prioridades están invertidas. Bajo la Ley 29733 (reglamento vigente desde el 31-mar-2025) y bajo la política de opt-in de Meta, **el consentimiento es la condición de existencia del canal**, no un módulo más. Y `BAJA` debería ser un estado terminal irreversible en el modelo, no una regla suelta.

### 2.4 🟠 El QR contradice dos decisiones ya tomadas

§13 genera **un `unique_checkin_token` por registro**. Ustedes decidieron **un QR por día** — hace falta `dia_evento` y que el token firme `(asistente, día)`. `Event` (§8) ni siquiera modela días.

Y el check-in de §13 es `QR → Spring → token → Registration`: **siempre online**. Contradice la regla de que la puerta funciona sin internet. Falta que el token lleve firma verificable en el dispositivo y `exp` (necesario para "escaneo post-evento inválido").

### 2.5 🟠 No modela las restricciones del canal

§26 dice bien que las reglas de WhatsApp viven en Spring y no en prompts. Pero después no las modela:

- la **ventana de 24 h** (fuera de ella no se puede mandar texto libre, solo plantilla aprobada)
- la **categoría** de plantilla (utility vs marketing: ~10x de diferencia de precio)
- el **estado de aprobación** de cada plantilla
- el **costo** por mensaje
- el **límite de destinatarios únicos por 24 h** y el quality rating

Sin esto, `Conversation Service` no puede decidir si lo que LangGraph propuso responder es siquiera enviable. Es *el* constraint del canal y está ausente del modelo.

### 2.6 🟡 Alcance desproporcionado

Fases 1 a 7 incluyen Leads, Opportunities, Pipeline, Campaigns, Reporting, RRHH, Dirección, Analytics. La entrega es **en dos días**, con cuatro personas.

Además, dos lenguajes, dos servicios y dos esquemas de base para un equipo de cuatro es un costo operativo real: dos pipelines, dos despliegues, dos formas de depurar, y una frontera HTTP que hay que versionar.

---

## 3. Qué haría

**Conservar sin tocar:** el principio propone/valida, Inbox/Outbox, ACK rápido, separación de verdad y estado, auditoría con actor AI, LangGraph en red privada, Spring Modulith.

**Añadir antes de escribir código:**

1. **Un módulo de programación de envíos** (`scheduling/`) con timers cancelables. Es la pieza que falta y es el corazón del producto.
2. **`consent/` como ciudadano de primera**: tabla, estado terminal `BAJA`, verificación obligatoria antes de todo envío.
3. **Una frontera explícita de intenciones** para el agente, y handoff humano por defecto fuera de ella.
4. **`dia_evento`** en el modelo, y token de check-in firmado con `exp` y verificable offline.
5. **Modelo de plantillas y ventanas** de WhatsApp: categoría, estado de aprobación, ventana de 24 h, costo.

**Posponer:** Lead, Opportunity, Pipeline, Campaign, Reporting, y las fases 6–7 completas.

**Reconsiderar para el arranque:** LangGraph como servicio Python separado. Para el 16, con un solo agente (clasificar feedback), es una llamada al SDK de Java desde Spring. LangGraph entra cuando haya **varios agentes que coordinar** — que es real en fase 2, no ahora.

---

## 4. En una frase

El documento describe muy bien **cómo conversar**. El proyecto necesita primero resolver **cómo acordarse** — y eso no está.
