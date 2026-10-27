# Postulantes de EX por WhatsApp: guía de operación

> Describe lo implementado en la spec 014 («Postulantes: vacantes, etapas, resultados y eventos por
> WhatsApp») sobre la vinculación de la spec 007. Si el bot o la consola dicen otra cosa, mandan ellos y
> se corrige esta guía. Contratos con EX: [v1](../contracts/integracion-ex-v1.md) y
> [v2](../contracts/integracion-ex-v2.md).

## Qué recibe un postulante

Con `CONVERSATION_EX_MODE` en `fake` o `real` (spec 007), un número con vínculo activo de EX pasa por el
paso de postulantes del bot (`conversation-service`: `workers/postulantes.py`; textos y reglas en
`dominio/postulantes_chat.py`).

- **Menú propio.** Sus novedades llegan con la lista «Ver opciones»: 📋 Mi proceso · 💼 Sobre la
  vacante · 🧭 Etapas del proceso · 📅 Eventos de RENASER · ❓ Dudas del proceso · 🙋 Hablar con
  alguien · 🔕 Dejar de recibir.
- **La IA entiende, el código responde.** Lo que escribe lo entiende la IA de postulantes
  (`INSTRUCCIONES_POSTULANTES` en `agentes/coordinador.py`, versión `postulantes-ia-v1` en
  `ejecucion_ia.config_version`) dentro de un juego cerrado de acciones; el texto lo compone el código
  con hechos de EX.
- **Una persona.** Pedirla, por la lista o escribiéndolo (p. ej. «asesor»), la deja en «Esperan a una
  persona» de la Bandeja.
- **Eventos.** «📅 Eventos de RENASER», MENÚ o un botón del menú general («📝 Inscribirme») la pasan al
  flujo normal hasta que vuelva a preguntar por su postulación; así puede terminar una inscripción.
- **Datos guardados** (migración del bot `026_postulantes_hacia_eventos.sql`):
  `conversacion.flujo_normal_desde` (modo flujo normal), `conversacion.contexto_postulante` (selección,
  pregunta pendiente y «Ver más»; solo referencias opacas), `postulacion_ex` (resultado consultable 30
  días, cierre de convocatoria y cancelación) y `evento_resultado_ex` (cada evento final, `ENCOLADO` u
  `OMITIDO`).

## Contrato v1 o v2 y EX simulado

`CONVERSATION_EX_VERSION` elige el contrato:

- **`1` (por defecto):** se comporta como v1: no llama a `/api/v2` y `/v1/ex/resultados` responde 404.
- **`2`:** consulta vacante, etapa, acción y resultado, y recibe los resultados finales
  ([contrato v2](../contracts/integracion-ex-v2.md)). Con varias postulaciones pregunta cuál antes de
  dar datos (9 por página; «Ver más» abre la siguiente) y conserva la elegida; una ficha larga continúa
  con «Ver más». En producción solo se pone `2` cuando EX tenga su lado desplegado (C-10).

Ningún compose pasa hoy `CONVERSATION_EX_VERSION` al contenedor del bot (`deploy/compose.yaml`,
`deploy/conversation-prod.compose.yaml`), y tampoco está en `deploy/env.ejemplo`: el bot desplegado queda
en `1`. Activar la v2 exigirá añadirla.

El **EX simulado** (`CONVERSATION_EX_MODE=fake`, `infraestructura/ex_simulado.py`; producción no lo
admite) responde sin red con los fixtures de `infraestructura/ex_fake_contextos.json` (u otro fichero en
`CONVERSATION_EX_FAKE_CONTEXTO`) o con un contexto por defecto por vínculo activo. En v2 no lista los
vínculos cerrados sin resultado. Los E2E de postulantes están descritos en
[e2e/playwright/README.md](../e2e/playwright/README.md).

## Dudas frecuentes de postulantes

### Para quien escribe las FAQ

En Ajustes → «Lo que el bot sabe en general», cada pregunta tiene **«Para quién»**: «Todos» o
«Postulantes de EX». La lista marca las de postulantes con su etiqueta y tiene el filtro «Postulantes».

**Norma del equipo:** las FAQ «Postulantes de EX» son solo para dudas generales del proceso. No llevan
datos de una vacante (horario, sueldo o pago, contrato, modalidad, lugar, beneficios, requisitos o
funciones): esos datos los da siempre EX.

### Cómo las usa el bot

- Se guardan con `crm.conocimiento_faq.publico = 'POSTULANTES'` y se publican en `faq:<id>` con
  `"publico": "POSTULANTES"`. Solo las usa la IA de postulantes; la IA general no las ve.
- Ante una duda, la IA marca los temas de vacante y **EX manda**.
- Respaldo determinista (`hechos_de_la_faq`): una FAQ es «de vacante» solo si tiene un marcador
  explícito del dato (o su pregunta pide ese dato) y un valor de la lista cerrada de ese dato en la
  misma oración.
- Esa FAQ no se entrega: la persona recibe el dato de EX. Si la FAQ afirma otro valor para la postulación
  elegida, se registra el motivo `faq_contradice_ex` con la fuente `faq_contradicha:<id>` en
  `ejecucion_ia` (y el log `postulantes.faq_contradice_ex`).
- Las FAQ que cumplen la norma se entregan tal cual.

## Limitaciones conocidas

Decisión del usuario en la spec 014:

- Una FAQ con un dato de vacante escrito en una forma no reconocida se entrega aunque contradiga a EX:
  sin marcador, con palabras entre el dato y el verbo, posesivo sin verbo, en una completiva («que…») o
  causal («porque/ya que…»); p. ej. «Sí, el contrato es indefinido» o «Tu horario siempre será
  rotativo». Solo pasa si se rompe la norma.
- Una FAQ que cumple la norma puede bloquearse por una palabra de la lista usada con otro sentido
  («desde mañana», «más tarde», «en un plazo de 2 días», «de seguro»). No hace daño: la persona recibe
  el dato de EX y queda registrado.
- La selección escrita solo reconoce las postulaciones de la primera página (9); las siguientes se
  eligen con «Ver más».

## Pendiente

- Que la consola valide las FAQ de postulantes al guardarlas y no admita datos de la vacante (otra spec).
