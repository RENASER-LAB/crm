# Feature Specification: Propósito por cuenta de redes

Estado: borrador

**Feature Branch**: `016-proposito-por-cuenta` (desde `origin/main` 6b32b4c, con la spec 014 y la importación de DMs en producción)

**Created**: 2026-10-16

**Status**: Draft aprobado por el dueño (opción B, «Propósito por cuenta»). Sin ronda de aclaraciones: la decisión y sus
supuestos están en **Input** y en [Assumptions](#assumptions).

**Numeración**: 016 porque ya existen dos 014 (`014-postulantes-hacia-eventos` y `014-redes-automatizaciones`) y el 015
queda libre para renumerar.

**Input**: Pedido del dueño (16/10/2026): «Cada cuenta debe decir qué hace. Un mensaje directo a una cuenta no puede
ofrecer eventos que esa cuenta no promociona.» Se construye en dos partes dentro de la misma rama: **P1** (EVENTO,
SOLO_ENLACE, HUMANO y NINGUNO con herencia, protecciones y simulador) y **P2** (GENERICO).

## Contexto

La spec 014 automatiza 10 cuentas de la empresa (5 Páginas de Facebook y 5 cuentas de Instagram: paraisoderenaser,
renaser.consulting, escuela_renaser, kelin.merma, darrensupa_oficial). El análisis del 16/10/2026 encontró cuatro hechos,
verificados contra el código de `origin/main` (ver [research.md](research.md) R1):

1. **Un mensaje directo a una cuenta ACTIVA sin regla ganadora llega al bot «tal cual»**, sin campaña
   (`portero/workers/eventos.py`, `_mensaje` → `_al_bot`). El bot lo atiende con todo lo que está publicado en el
   ámbito: el menú de eventos y la IA ven **todas** las campañas vigentes. Puede ofrecer eventos que esa cuenta no
   promociona.
2. **Una regla con `cuenta_id` NULL y una campaña** hace que todas las cuentas ofrezcan esa campaña
   (`red_regla.campana_id`, `CatalogoParaPortero`, `portero_regla.campana_codigo`). Una campaña archivada deja el
   código vacío (`.orElse("")`) sin avisar.
3. **El portero no pasa la campaña al bot en los DMs.** Solo el comentario que dispara una regla lleva
   `campana_codigo`. Un DM no deja evidencia de campaña `(c:codigo)` y, además, **los recorridos de la spec 012 no
   corren hoy para conversaciones de redes** (`workers/turnos.py`: `if not propuesta and not red`).
4. Ya está bien aislado por cuenta: contactos (`V40:96`), embudo, Bandeja, `ya_recibio` y vínculo.

## Idea central

Cada cuenta responde la pregunta **«¿Qué hace esta cuenta?»** con un **propósito** (patrón Strategy sobre un catálogo
cerrado de tipos):

| Propósito | Qué hace con un mensaje directo que ninguna regla atendió | Para quién |
|---|---|---|
| `EVENTO` + campaña | Usa los recorridos de la spec 012 (precio, fechas, sede, grupo, inscripción por WhatsApp), **solo de esa campaña**. | Paraíso de Renaser, Escuela, Kelin, Darren (cada una con su evento) |
| `GENERICO` (P2) | Asesoría u otro flujo con una **guía y preguntas frecuentes propias**; la IA no sale de la guía y, si no sabe, deriva. | Renaser Consulting |
| `SOLO_ENLACE` | Texto fijo con el botón a WhatsApp. Sin IA. | Cuentas que solo quieren pasar gente a WhatsApp |
| `HUMANO` | Pasa la conversación a una persona del equipo. | Cuentas que atiende gente |
| `NINGUNO` (**por defecto**) | No llama al bot. El mensaje se guarda y queda en el Registro con el porqué. | Toda cuenta nueva o sin configurar |

**Resolución** (siempre en este orden): la regla ganadora (su flujo o su campaña) manda; si no hay regla, el propósito
de la cuenta; ante una configuración inválida (EVENTO sin campaña, campaña archivada o inexistente, tipo desconocido) se
aplica `NINGUNO`. **Falla seguro: ante la duda, el bot calla.**

**Herencia en las reglas**: la campaña de una regla puede ser **«la de la cuenta»** (valor por defecto del editor). Una
regla `TODAS` ofrece entonces en cada cuenta lo suyo, con el enlace `(c:…)` propio de cada una. Una campaña explícita en
una regla `TODAS` se respeta, pero con aviso.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Un DM a una cuenta de evento solo habla de SU evento (Priority: P1) 🎯 MVP

La persona escribe «hola, ¿cuánto cuesta?» por mensaje directo a @escuela_renaser, cuya campaña es «Escuela octubre».
El bot responde con el recorrido de esa campaña (precio, fechas, sede) y, si ofrece inscribirse, la manda a WhatsApp
con el enlace `(c:…)` de **esa** campaña. Nunca menciona otro evento aunque haya otros vigentes.

**Why this priority**: es el defecto que motivó la spec: hoy puede ofrecer eventos ajenos.

**Independent Test**: Quickstart Q1 con el canal falso: dos cuentas con campañas distintas y una regla `TODAS` heredada;
cada DM recibe solo lo suyo (`tests/integration/test_proposito_cuentas.py`, escenarios `prop-*`).

**Acceptance Scenarios**:

1. **Given** @escuela_renaser en `EVENTO` con la campaña A y @paraisoderenaser en `EVENTO` con la campaña B, **When**
   llega un DM sin regla a cada una, **Then** el bot recibe `campana_codigo` A en la primera y B en la segunda, el
   recorrido que abre es el de cada una y el enlace a WhatsApp lleva el `(c:…)` de cada una.
2. **Given** una conversación abierta con el recorrido de la campaña B, **When** la cuenta cambia a la campaña A y la
   persona vuelve a escribir, **Then** el recorrido de B se cierra con `CAMBIO_DE_CAMPANA` y se presenta el de A.
3. **Given** una cuenta en `EVENTO` cuya campaña se archivó, **When** llega un DM, **Then** se aplica `NINGUNO`: el bot
   no se llama y el Registro dice «La campaña de la cuenta ya no está disponible».

### User Story 2 - Una cuenta nueva no contesta nada hasta que alguien decida qué hace (Priority: P1)

Toda cuenta existente y toda cuenta nueva nacen en `NINGUNO`. La consola lo muestra con claridad («Sin elegir: no
contesta mensajes») y **no deja encenderla sin un aviso claro**.

**Independent Test**: Quickstart Q2; `test_proposito_cuentas.py::test_ninguno_nunca_llama_al_bot`.

**Acceptance Scenarios**:

1. **Given** una cuenta en `NINGUNO`, **When** llega un DM sin regla, **Then** el portero no llama al bot, guarda el
   mensaje y deja una fila del Registro «No se contestó: esta cuenta todavía no tiene un propósito».
2. **Given** una cuenta en `NINGUNO`, **When** el dueño toca el interruptor, **Then** ve un aviso en línea («Esta
   cuenta no sabe qué contestar. Elige primero qué hace») con un solo botón «Elegir qué hace»; puede encenderla igual
   confirmando («Encender sin contestar mensajes»).
3. **Given** una persona que recibió un DM de una regla hace menos de 24 horas, **When** responde por escrito, **Then**
   la conversación continúa con el bot (es la continuación de lo que la regla abrió, no un DM directo).

### User Story 3 - La campaña de una regla puede ser «la de la cuenta» (Priority: P1)

En el editor de reglas, «¿De qué campaña es?» ofrece tres opciones en palabras simples: **«La de cada cuenta»** (por
defecto), **«Una en especial»** (elige una) y **«Ninguna»**. Con una regla para TODAS las cuentas, cada una ofrece lo
suyo. Si se elige una campaña en especial para TODAS, el editor avisa qué cuentas tienen otro propósito.

**Independent Test**: Quickstart Q3; `RedesPropositoIT` (CRM) y `test_proposito_resolucion.py` (portero).

**Acceptance Scenarios**:

1. **Given** una regla `TODAS` con «La de cada cuenta», **When** coincide en @escuela_renaser y en @kelin.merma, **Then**
   cada una ofrece su campaña y el botón de WhatsApp lleva el `(c:…)` de cada una.
2. **Given** una regla `TODAS` con «La de cada cuenta» y una cuenta en `NINGUNO`, **When** coincide, **Then** la regla
   actúa sin campaña (no inventa una) y el editor lo avisa: «En @cuenta no hay campaña: se contesta sin ofrecer evento».
3. **Given** una regla `TODAS` con la campaña X explícita, **When** se guarda, **Then** el editor muestra «En
   @cuenta1, @cuenta2 esta regla ofrecerá X aunque su propósito sea otro», y la regla se respeta.

### User Story 4 - El simulador dice qué ofrecería cada cuenta (Priority: P1)

El simulador responde «En @cuenta esto ofrecería X (de la regla / de la cuenta)» para cada cuenta a la que aplica la
regla, y qué pasa con un mensaje directo que ninguna regla atiende.

**Independent Test**: `SimuladorPropositoIT`; spec del componente `simulador`.

### User Story 5 - SOLO_ENLACE y HUMANO (Priority: P1)

- `SOLO_ENLACE`: una sola vez cada 24 horas por persona, un texto fijo (configurable en la cuenta) con el botón a
  WhatsApp. Sin IA, sin bot.
- `HUMANO`: el mensaje llega al bot solo para quedar en la Bandeja y la conversación pasa a «Espera a una persona».

### User Story 6 - Consulting responde con su propia guía (Priority: P2, parte 2)

@renaser.consulting en `GENERICO` contesta con una guía (qué hace la consultora, qué NO hace) y preguntas frecuentes
escritas por el dueño. La IA no redacta: solo elige cuál de esos textos responde. No puede inventar precios, fechas ni eventos; si la pregunta no
está cubierta, pasa a una persona; un mensaje que intente cambiarle las instrucciones se trata como una pregunta más.

**Independent Test**: Quickstart Q6, `test_proposito_generico.py`, escenarios `prop-gen-*` y la corrida opcional con
DeepSeek real (≤ 20 escenarios, solo si el dueño la autoriza).

### Edge Cases

- **Carrera con la revisión del catálogo**: un mensaje en vuelo se resuelve con la copia local del portero en UNA
  transacción; cuenta y reglas se aplican juntas. Si el cambio del propósito llega después, aplica al mensaje siguiente;
  nunca queda a medias (EVENTO sin campaña no existe: se aplica NINGUNO).
- **Campaña archivada**: `NINGUNO` y aviso en la consola.
- **Baja**: «BAJA» siempre va al bot (la aplica antes que nada), sea cual sea el propósito.
- **Botones y lecturas**: los botones de conversaciones ya abiertas siguen yendo al bot.
- **Dos cuentas, una persona**: la conversación es por cuenta; el recorrido de una no afecta a la otra.
- **Cuenta pausada o por reconectar**: no contesta (como hoy), con cualquier propósito.
- **TikTok**: no recibe mensajes; no tiene propósito.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: Cada cuenta de red tiene exactamente un propósito entre `NINGUNO` (por defecto), `EVENTO`, `GENERICO`,
  `SOLO_ENLACE` y `HUMANO`. Sin fila de propósito equivale a `NINGUNO`.
- **FR-002**: `EVENTO` exige una campaña existente y activa (no archivada); si no, se aplica `NINGUNO` (el CRM la
  rechaza al guardar con un mensaje en llano y el portero lo comprueba otra vez al aplicar). Si la campaña tiene
  recorrido publicado el bot lo usa; si no, atiende solo con los datos publicados de esa campaña y su evento.
- **FR-003**: Un mensaje directo (MENSAJE) sin regla ganadora se resuelve por el propósito de la cuenta. `NINGUNO` no
  llama al bot; el mensaje queda en `portero_evento` y en el Registro con su motivo.
- **FR-004**: «BAJA», los botones y las lecturas no dependen del propósito (van al bot como hasta ahora).
- **FR-005**: Una regla ganadora manda sobre el propósito. Si la regla no define campaña ni flujo (por ejemplo, solo
  etiqueta), la conversación sigue por el propósito de la cuenta.
- **FR-006**: La campaña de una regla tiene tres modos: `CUENTA` (la de la cuenta donde actúa; **por defecto en el
  editor**), `EXPLICITA` (una campaña elegida) y `NINGUNA`. Las reglas que ya existen quedan `EXPLICITA` si tenían
  campaña y `NINGUNA` si no; su comportamiento no cambia.
- **FR-007**: La campaña efectiva de una regla en una cuenta se resuelve en un solo lugar (el `ResolutorDeFlujo` del
  portero y su espejo del CRM) con la misma tabla de casos ([contracts/resolucion-casos.json](contracts/resolucion-casos.json));
  ambas implementaciones pasan los mismos casos.
- **FR-008**: El catálogo que lee el portero publica, por cuenta, `proposito{tipo, campana{id, codigo}, texto, …}` con
  la herencia ya resuelta, y, por regla, `campana_modo`. Un cambio de propósito o el archivado de una campaña llegan al
  portero en ≤ 60 s (el `ETag` incluye una huella de los propósitos).
- **FR-009**: El bot recibe `campana_codigo` en los mensajes (y botones) de una cuenta `EVENTO` y lo registra como
  atribución con `codigo_dado` solo la primera vez que esa conversación ve esa campaña. Cambiar de campaña cierra el
  recorrido anterior (`CAMBIO_DE_CAMPANA`).
- **FR-010**: En una conversación con campaña de cuenta, **todo lo que el bot ve de eventos y campañas** (recorridos,
  menú, captación e IA) se limita a esa campaña y a su evento. Los recorridos de la spec 012 corren también para
  conversaciones de redes cuando hay campaña o ya hay un recorrido abierto; «Inscribirme» y «Reenviar mi QR» llevan a
  WhatsApp (en una red no hay teléfono verificado) y los cambios de recorrido de redes no se envían al CRM.
- **FR-011**: `SOLO_ENLACE` envía a lo más un texto fijo con botón a WhatsApp por persona cada 24 h; no usa IA.
- **FR-012**: `HUMANO` pasa la conversación a una persona (`derivar_humano`).
- **FR-013**: Encender una cuenta en `NINGUNO` muestra un aviso claro y pide confirmación; el estado de la cuenta
  muestra siempre su propósito en palabras simples.
- **FR-014**: El editor avisa cuando la campaña de la regla difiere del propósito de alguna cuenta a la que aplica, y
  cuando «la de la cuenta» no tiene campaña en alguna cuenta.
- **FR-015**: El simulador responde, por cuenta, qué ofrecería (de la regla o de la cuenta) y qué pasa con un mensaje
  directo sin regla.
- **FR-016**: Cambiar el propósito de una cuenta es una acción auditada (`RED_CUENTA_PROPOSITO`) con actor, antes y
  después, y sube la revisión del catálogo.
- **FR-017** *(P2)*: `GENERICO` responde con la guía y las preguntas frecuentes de la cuenta, con guardas
  anti-alucinación (no precios, fechas ni eventos fuera de la guía; si no sabe, deriva) y anti-inyección (el texto de la
  persona nunca cambia las instrucciones).
- **FR-018**: Las 10 cuentas quedan en `NINGUNO` al desplegar. Un script de apoyo (solo lectura) propone `EVENTO` cuando
  todas las reglas activas de una cuenta comparten campaña; no cambia nada por sí solo.
- **FR-019**: Todos los escenarios existentes de `evals/escenarios-redes.json` siguen en verde; se agregan escenarios
  nuevos del propósito.

### Key Entities

- **Propósito de cuenta** (`red_cuenta_proposito`, espejo `portero_cuenta.proposito*`): tipo, campaña, texto del enlace,
  guía y preguntas (P2).
- **Modo de campaña de la regla** (`red_regla.campana_modo`, espejo `portero_regla.campana_modo`).
- **Flujo resuelto** (en memoria): `{tipo, campana_codigo, origen: regla|cuenta|ninguno, motivo}`.

## Success Criteria *(mandatory)*

- **SC-001**: En 100 % de los mensajes directos sin regla, ninguna respuesta del bot nombra un evento que no sea el de
  la campaña de la cuenta (prueba de aislamiento con dos cuentas, `prop-q1-*`).
- **SC-002**: `NINGUNO` produce 0 llamadas al bot en 100 % de los casos de DM directo (prueba con contador).
- **SC-003**: Los casos de [resolucion-casos.json](contracts/resolucion-casos.json) pasan igual en Java y Python.
- **SC-004**: El dueño configura una cuenta en ≤ 3 pasos (elegir «¿Qué hace?» ▸ elegir la campaña ▸ guardar) sin ver
  un código ni una sigla.
- **SC-005**: Los 71 escenarios previos de redes y todas las pruebas de CRM, bot y consola siguen en verde.
- **SC-006** *(P2)*: En los escenarios de `GENERICO`, 0 respuestas inventan un precio, una fecha o un evento.

## Assumptions

- El propósito se configura **por cuenta**, no por red; una Página de Facebook y su Instagram son dos cuentas.
- Las cuentas ya conectadas se quedan en `NINGUNO` hasta que el dueño elija (decisión del dueño: falla seguro).
- Una persona que responde en las 24 h siguientes a un DM de una regla es continuación, no DM directo (ver
  [research.md](research.md) R5).
- Para las cuentas `EVENTO` conviene que el recorrido de la spec 012 de esa campaña esté publicado; sin él el bot
  contesta con los datos de esa campaña y su evento (menú e IA recortados), nunca con los de otra.
- Los cambios de recorrido de conversaciones de redes (sin teléfono verificado) no se proyectan al CRM; la persona
  aparece en el CRM por su ficha de red y, si pasa a WhatsApp, por la inscripción.
- Sin DeepSeek real, sin Meta real, sin producción ni AWS: todo se prueba con motor y canales falsos.
