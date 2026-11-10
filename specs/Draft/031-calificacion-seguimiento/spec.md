# Calificación y Seguimiento de interesados

Estado: borrador (nodo «especificar» del arnés; las decisiones de Ricardo van en «Aclaraciones»)

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

## Objetivo

Que el equipo sepa **a quién atender primero** entre los interesados que no terminaron de inscribirse, **por qué**, y
tenga **un borrador listo** para cada uno, sin que nada salga a un cliente sin aprobación. Pedido por Ricardo el
10/11/2026, tras revisar el «lead score flow» de CrewAI: se toman sus dos ideas útiles (ordenar por puntaje y recalcular
con el comentario de una persona) dentro de nuestro diseño (Orquestador y Validador en Spring, agentes en
`agent-service`), sin CrewAI.

Encaja como el **Analista de Seguimiento** del diseño (https://claude.ai/artifact/1f2hPrGSK3Astv6ViQyb6w), con un paso
previo de **calificación** en el mismo grafo. No suma un agente nuevo.

## Requisitos

### Calificación (sin IA)

- **FR-001** Spring calcula para cada interesado un **puntaje de 0 a 100 con su desglose** (cuánto aporta cada señal),
  con reglas puras en `dominio/` y pesos en configuración.
- **FR-002** Señales usadas (todas existen hoy): etapa en la landing (spec 026: DATOS o DIA), respuesta al bot
  (SI, NO o sin respuesta), pago pendiente, asistencia a eventos anteriores, cupos que quedan en el evento, marca y
  cuenta que lo trajo (spec 029), y hace cuánto escribió o llenó la landing.
- **FR-003** Los pesos iniciales se fijan en «Aclaraciones» (A-01); no se inventan. Se pueden cambiar sin desplegar
  código (configuración).
- **FR-004** Una persona con BAJA, «no me escriban» o supresión global **no se califica ni se lista** (principio II).

### Lectura de la conversación (IA, acotada)

- **FR-005** El Analista lee la conversación del interesado con el bot y devuelve **etiquetas de un conjunto cerrado**
  (A-02), cada una con la frase de la conversación que la respalda.
- **FR-006** La IA **no cambia el puntaje base**. Puede proponer un ajuste dentro de un tope (A-03) con su motivo; el
  Validador lo rechaza si pasa el tope o no cita una frase real de la conversación.
- **FR-007** Si la IA no responde, el interesado queda calificado solo con el puntaje base y sin etiquetas (el CRM sigue
  igual).

### Seguimiento (borrador)

- **FR-008** Para cada interesado listado, el Analista propone **una acción** de un conjunto cerrado (A-04) y, si la
  acción es escribirle, **un borrador** en español de Perú.
- **FR-009** El borrador respeta las reglas del canal: dentro de la ventana de 24 h, texto libre; fuera, solo una
  plantilla aprobada en Meta (A-05). Nunca dos ofrecimientos del mismo evento (spec 026).

### Bandeja y aprobación

- **FR-010** Pantalla «Seguimiento» en la consola: la lista ordenada por puntaje, con el desglose, las etiquetas con su
  evidencia, la acción y el borrador.
- **FR-011** La persona puede **aprobar, editar, descartar o tomar el caso**. La aprobación queda ligada al texto final y
  al destinatario exactos (huella).
- **FR-012** **Recalcular con comentario**: la persona escribe un comentario y el Analista vuelve a proponer para ese
  interesado (o para la lista); el comentario queda en la bitácora. No duplica filas.
- **FR-013** Justo antes de enviar, Spring vuelve a comprobar BAJA, cupo y ventana de 24 h; si algo cambió, no envía y
  lo dice.
- **FR-014** Envío: solo lo aprobado, por el número del evento (spec 025), con los topes de mensajes vigentes.

### Cuándo corre y cuánto cuesta

- **FR-015** La calificación (sin IA) se recalcula cuando cambia una señal o una vez al día (A-06). La lectura con IA
  corre con la frecuencia y el volumen de A-06, en la cola de agentes (una tarea a la vez) y con el cerebro de la spec
  028 (suscripción de ChatGPT, respaldo DeepSeek).
- **FR-016** Tope de gasto y de tokens de la spec 028; si se pasa, la lectura con IA se pausa y la calificación base
  sigue.

### Aprendizaje

- **FR-017** Se guarda el puntaje y las etiquetas junto con el resultado real (se inscribió, pagó, asistió o no) para
  ajustar los pesos después; un reporte simple muestra el acierto por rango de puntaje.

### Auditoría y privacidad

- **FR-018** Bitácora completa (contexto, puntaje con desglose, etiquetas, validación, decisión, envío) como en la spec
  028, sin datos personales en logs.
- **FR-019** Sin búsqueda en la web de las personas ni datos de fuera del CRM y el bot.

## Criterios de éxito

- **SC-001** La lista se ordena igual con los mismos datos (determinista) y cada puntaje muestra su desglose.
- **SC-002** Ningún mensaje sale sin aprobación; una persona con BAJA nunca aparece.
- **SC-003** Una etiqueta sin frase real de la conversación es rechazada por el Validador.
- **SC-004** Recalcular con comentario no duplica filas y deja el comentario en la bitácora.
- **SC-005** E2E con evento de **pago** y **gratuito**: interesado calificado → borrador → aprobado → enviado por el
  número del evento; y uno descartado.

## Fuera de alcance

Envío automático sin aprobación, búsqueda web de personas, puntaje 100 % por IA, CrewAI, la landing y postulantes.

## Aclaraciones (decididas por Ricardo el 10/11/2026, nodo «aclarar» del arnés)

- **D-01 Pesos iniciales (A-01), «intención primero»:** respondió SÍ al bot 30 · llegó a DIA en la landing 20 ·
  escribió hace menos de 48 h 15 · asistió antes a un evento 15 · pago pendiente 10 · quedan pocos cupos 5 · vino por
  una cuenta que convierte bien 5. Configurables (`renaser.seguimiento.pesos.*`).
- **D-02 Etiquetas cerradas (A-02):** `quiere_pagar`, `duda_precio`, `pide_fecha_o_lugar`, `quiere_hablar_con_persona`,
  `no_puede_esa_fecha`, `molesto`, `pidio_no_contacto`, `dice_que_ya_pago`, `problema_con_pago`, `interes_otro_evento`.
  Cada una con la frase de la conversación que la respalda.
- **D-03 Tope del ajuste de la IA (A-03):** ± 10 puntos sobre el puntaje base, con motivo y frase real.
- **D-04 Acción del Analista (A-04):** solo **escribir con borrador**. El Validador separa los casos límite:
  - `pidio_no_contacto` → **BLOQUEADO**, nunca se le escribe (principio II).
  - `dice_que_ya_pago` con el pago pendiente en el CRM → borrador **amable y sin discusión** («¡Gracias! Estamos
    validando tu pago y te confirmamos apenas se refleje»), sin oferta comercial, y el caso queda marcado «verificar
    pago» para el equipo. Cuando la pasarela (Niubiz) esté encendida, el pago se confirma solo por su webhook y el
    interesado sale de la lista; hoy la pasarela está apagada.
  - `interes_otro_evento` → el borrador puede ofrecer otro evento de la misma marca (nunca uno ya ofrecido).
- **D-05 Fuera de las 24 h (A-05):** plantilla de marketing nueva `seguimiento_interes` (nombre y evento), que Ricardo
  crea en Meta en la cuenta de cada número. Sin plantilla aprobada, no se propone escribir fuera de las 24 h.
- **D-06 Frecuencia y volumen (A-06), elegido como «lo más escalable y resiliente»:**
  - el puntaje base (sin IA) se recalcula al instante cuando cambia una señal (eventos del CRM) y una vez al día;
  - la lectura con IA corre a diario a las 5:00 sobre los **20 de mayor puntaje base por marca**, más un botón
    «Analizar» en la bandeja para un caso o la lista;
  - no se vuelve a llamar a la IA si la huella del contexto no cambió; una tarea a la vez en la cola de agentes;
    topes de gasto de la spec 028; si la IA falla, queda el puntaje base.
- **D-07 Quién usa la bandeja (A-07):** todo el equipo del panel; **tomar un caso** lo deja a nombre de quien lo tomó
  para que dos personas no le escriban a la misma; se puede soltar.
- **D-08 Alcance (A-08):** por **marca**, con filtro por evento (spec 029). Mientras la fase 2 de Marcas no esté en
  main, por evento.
- **D-09 Con la spec 026 (A-09):** el flujo actual no cambia: quien se inscribe va al bot, y el bot escribe una vez a
  quien dejó sus datos (landing o Pixel) y no terminó. Seguimiento solo lista a quien **ya recibió ese mensaje único
  hace más de 3 días y no se inscribió**.

## Decisiones de Ricardo del 11/11/2026 (revisión del PR #94)

- **D-10 Cola propia:** la lectura con IA del Seguimiento tiene su propia cola (`analisis_pedido_en` en `seguimiento_caso`), no filas de
  `agente_tarea`. Comparte con la cola de agentes de la spec 028 el candado (`agentes-procesar-tareas`: una tarea de IA a la vez) y el
  tope de gasto mensual (`seguimiento_lectura` se suma a `agente_propuesta`). Las reglas nuevas del Validador viven en
  `seguimiento/dominio`.
- **D-11 Baja automática ante «no me escriban» claro:** una regla de código determinista (no la IA, `FrasesDeBaja`) reconoce frases
  inequívocas («no me escriban», «no quiero que me escriban», «ya no quiero mensajes», «bórrenme», «stop», «dame de baja», …) sin
  importar tildes ni mayúsculas, registra la BAJA por el mecanismo existente de consentimiento (supresión global por teléfono,
  irreversible y auditada) y deja el caso `BLOQUEADO`, sin llamar a la IA. Una frase con aplazamiento («no me escriban más tarde,
  ahora estoy ocupado») **no** es inequívoca: si la IA la etiqueta `pidio_no_contacto`, el caso queda `BLOQUEADO` pero sin baja.
- **D-12 «Ya pagué» fuera de las 24 h:** no se envía nada (ni texto ni plantilla comercial); el caso queda marcado «verificar pago» sin
  borrador. Dentro de las 24 h sigue el texto amable fijo.
- **D-13 Tomar caso:** queda a nombre de «equipo» (la consola no manda el nombre de quien opera). La cabecera `X-Operador` es opcional.
- **D-14 Umbrales por confirmar con Ricardo:** «pocos cupos ≤ 10» y «cuenta que convierte ≥ 30 % con muestra de 5» son valores por
  defecto configurables (`renaser.seguimiento.pesos.cupos-pocos`, `umbral-conversion`, `muestra-conversion`).
- **Fuera de las 24 h** la consola avisa junto al borrador que saldrá la plantilla `seguimiento_interes` y no el texto editado.
- **D-15 Prioridad de la cola de IA (decidido por Ricardo el 10/11/2026):** una tarea que una persona pidió desde la consola (un
  reporte de evento o de marca en `agente_tarea`, «Generar reporte») va **antes** que el Seguimiento automático. En cada vuelta de
  `ProcesarLecturas` (que comparte el candado `agentes-procesar-tareas`), si hay tareas de agentes `PENDIENTE` (y los agentes están
  encendidos) cede el turno; la lectura de Seguimiento solo toma la vuelta cuando no hay. Entre los de Seguimiento, el pedido con
  «Analizar» o «Recalcular» (`analisis_manual`, V64) va antes que la lectura diaria. El candado único, el tope de gasto y la caché por
  huella no cambian.
