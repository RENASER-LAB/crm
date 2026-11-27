# G1 a G9 · Grupos, clases y testimonios (dentro del Sprint 3 del Encargo Sales Machine)

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario puede habilitar la versión revisada
mediante `/harness ready <ruta-spec>` y la confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

Rama: `044-grupos-clases` (creada desde `043-coach`, que incluye los Sprints 1 a 4).
Fuentes: «Encargo de desarrollo: Sales Machine en el CRM RENASER» (bloque «Grupos, clases y testimonios», **solo G1 a G9**) y «Arquitectura
Sales Machine en el CRM RENASER» (secciones «Grupos, clases por interno y testimonios», «Publicador de grupos (asistido)», «Clases y
lecciones por interno», «Resúmenes y testimonios de los participantes» y «Que no parezca bot»).

## Objetivo

Que cada campaña tenga **un calendario de publicaciones de grupo** que el CRM entrega, a su hora, a la persona administradora del grupo
para que lo publique ella con su propio nombre (G1, G2); que ningún número conectado a la API oficial se conecte jamás a una herramienta
no oficial (G3); que los grupos de hasta 8 personas por la API oficial queden **preparados detrás de un interruptor** hasta confirmar que
la cuenta es elegible (G4); que una persona inscrita reciba **clases por su interno**, cada una cerrando con una pregunta (G5); que después
de cada clase o evento se le pida su **resumen** y el agente le responda de forma personal (G6); que con su permiso se le pida un
**video de testimonio** con 3 preguntas guía (G7); que todo quede en un **banco de testimonios** filtrable (G8); y que **cada mensaje
automático** tenga variantes de redacción (G9).

Reglas del Encargo que mandan (A-01 de la 037: lo que el Encargo no dice no se inventa; va a «Preguntas para aclarar»):
- **Los grupos grandes no se automatizan de forma oficial**: los publica una persona con el publicador asistido (Arquitectura, «Grupos,
  clases por interno y testimonios»).
- **Sin permiso, nada se comparte** (Arquitectura, «Resúmenes y testimonios»). El resumen igual sirve al coach.
- **Todo nace apagado y sin gasto**: ninguna clave de pago ni transcripción con costo se enciende sin el OK de Ricardo. **Ningún número se
  conecta a herramientas no oficiales** (G3).
- **Datos personales (Ley 29733)**: el permiso se guarda con su evidencia; al modelo no van teléfono, DNI ni datos de salud.

## Pruebas del Encargo (literales)

| ID | Requisito | Prueba de aceptación |
|---|---|---|
| G1 | Calendario de publicaciones de grupo por campaña, editable en el panel | Programar 3 publicaciones para un grupo y verlas en el calendario |
| G2 | Publicador asistido: a la hora programada, el CRM envía a la administradora del grupo el mensaje listo (texto, imagen o audio) con botón «Publicado»; recuerda a los 30 min y avisa a Kelin a los 60 | La administradora recibe el mensaje, lo reenvía y marca «Publicado»; si no marca, llegan los dos avisos |
| G3 | El número principal y los números de la API oficial nunca se conectan a herramientas no oficiales | Revisión del código: el conector no oficial solo puede usar el número de grupos (G10) |
| G4 | Grupos pequeños (hasta 8) creados y atendidos por la API oficial, si la cuenta es elegible | Crear un grupo de prueba de 3 personas y enviar un mensaje automático |
| G5 | Secuencias de clases o lecciones por interno, con texto, audio, video o PDF, cada una cerrando con una pregunta | Una persona inscrita recibe la lección 1, responde y recibe la lección 2 como mensaje normal; si no responde, la recibe como plantilla |
| G6 | Pedido de resumen después de cada clase o evento, por texto o audio, con respuesta personal del agente | Enviar un audio de resumen → el agente responde citando lo que dijo |
| G7 | Pedido de permiso para compartir y de video de testimonio con 3 preguntas guía | Decir «sí, con mi nombre» → queda registrado el permiso y llegan las 3 preguntas |
| G8 | Banco de testimonios con permiso, marca, programa, archivo y transcripción; filtrable | Ver en el panel solo los testimonios con permiso de la marca RENASER |
| G9 | Variantes de redacción en cada mensaje automático | Dos personas del mismo flujo reciben redacciones distintas del mismo mensaje |

Interpretación de G3 (decisión del orquestador): como el conector no oficial (G10) **no se construye** en esta spec, G3 se cumple con una
**regla y una prueba** que garantizan que ningún número se conecta a herramientas no oficiales (FR-13, FR-14).

## Lo que ya existe (verificado en el código de esta rama) y lo que falta de verdad

Raíz del bot: `conversation-service/src/renaser_conversacion/` (`bot/`). Raíz del CRM: `src/main/java/com/renaser/crm/renaser_crm/`
(`crm/`). Raíz de la consola: `crm-ui/src/app/` (`ui/`). Raíz del servicio de modelos: `agent-service/src/event_agent/` (`agente/`).

| Req. | Ya existe (evidencia) | Falta de verdad |
|---|---|---|
| G1 | **Catálogo de grupos** (spec 013): tabla `grupo_whatsapp` y `grupo_whatsapp_id` en `evento` y `campana` (`src/main/resources/db/migration/V39__grupos_whatsapp.sql:10,29,31`); `crm/grupos/GrupoWhatsapp.java` (nombre, enlace, ciudades), `GestionGrupos`, `GruposAdminController`; consola `ui/features/settings/grupos-whatsapp.ts` y `ui/features/campanas/selector-grupo.ts`; el bot los recibe por el feed (`GRUPOS`, `bot/dominio/contratos.py:664`; `bot/dominio/grupos.py:1-30`). Un playbook es una campaña modelo (`V69__variables_playbooks.sql`: `campana.playbook`). **El «calendario» de `bot/dominio/calendario.py` y `bot/api/calendario.py` es el horario de contacto por persona (spec 012), no un calendario de publicaciones.** | **Todo el calendario de publicaciones de grupo**: no existe tabla, caso de uso, ruta ni pantalla. Falta además la **administradora** del grupo (el catálogo no guarda quién administra) y que el playbook traiga su calendario relativo a la fecha del evento. |
| G2 | El **patrón completo de «mandar algo a una persona del equipo, con tiempos»** (spec 042): cuarto del equipo `bot/dominio/conversacion_equipo.py:12` (`CuartoDelEquipo.de`, la conversación no es un lead; `bot/workers/cola.py:65` no la toma), plan de tiempos puro `bot/dominio/escalamiento.py:37,63` (`programadas`, `PlanDeAlertas`), worker que reclama una vez por `(pase, nivel)` y envía por la política común `bot/workers/alertas.py:29-155`, lista ordenada de responsables con rol `JEFE` (Kelin) y silencio (`crm/escalamiento/*`, `ResponsablesPublicados` `bot/infraestructura/responsables.py:72`), emisión por la política `SeguimientoNoResponde.encolar` (`bot/dominio/seguimiento_recorrido.py:444`), plantillas aprobadas (`meta/plantillas/alerta_pase_humano.json`). Envío de **audio, imagen y video por enlace firmado** desde la biblioteca (040: `crm/material/aplicacion/EnlaceDeMaterial.java`, `bot/infraestructura/crm_material.py:27`, `crm/shared/ports/MedioPorEnlace.java:14-17` con `AUDIO`). Botones de respuesta rápida en el bot (`bot/dominio/contratos.py:221,232`). | **El publicador**: tablas y estados de cada publicación (PROGRAMADA, ENTREGADA, PUBLICADA…), el worker que a la hora la entrega a la administradora, el recordatorio a los 30 min y el aviso a Kelin a los 60, el botón «Publicado» (hoy ningún botón entrante del equipo hace nada: el cuarto del equipo no procesa turnos), **tres plantillas nuevas**, y el reporte de cada estado de vuelta al CRM para el calendario. |
| G3 | **No hay ningún conector no oficial en el repositorio.** Los números WhatsApp se conectan solo por Meta Cloud API (`bot/infraestructura/meta.py`, `bot/api/webhook.py`) o por YCloud (`bot/infraestructura/ycloud.py`, `bot/api/webhook_ycloud.py`; la columna `cuenta_canal.via IN ('meta','ycloud')` de `conversation-service/migrations/030_numero_via_ycloud.sql:7`). Verificable con `grep` (FR-14). | Una **regla escrita y una prueba automática** que falle si aparece una dependencia o un adaptador de WhatsApp no oficial (WhatsApp Web, Baileys, whatsapp-web.js, Evolution y similares) o una vía de canal fuera de la lista cerrada. |
| G4 | Nada. No hay cliente de la Groups API. `bot/dominio/grupos.py` solo **envía el enlace** de un grupo creado a mano (spec 013). | El puerto `GruposOficiales`, su falso, el interruptor apagado y la pregunta Q-G1. **Verificación con la documentación vigente de Meta** (ver «Viabilidad de G4»). |
| G5 | Motor de **flujos** con espera, condición «respondió» y envío de **texto** (1 a 3 variantes) o **plantilla** (`bot/dominio/contrato_flujos.py:47-153`, `bot/dominio/flujos_recorrido.py:177-546`), pero **sin medios** (no hay acción de audio, video ni PDF), máximo 10 pasos y 14 días. **La bienvenida del CRM ya hace exactamente lo que pide G5**: una fila de agenda por mensaje (`envio_programado`), texto, imagen, video o documento por enlace firmado, **mensaje libre con la ventana de 24 h abierta y plantilla de respaldo con la cerrada**, reintentos y sin duplicados (`crm/scheduling/application/EnvioBienvenida.java:67,116,168`, `AgendaBienvenida.java:43,75`, `EnvioEjecutor.java:167`; V46 `bienvenida_paso`; consola `ui/features/bienvenida/bienvenida-editor.ts`). Audio por enlace desde la biblioteca (040). | **La secuencia de lecciones por campaña**: tabla, editor, programación por inscripción confirmada (días después, hora), tipo **audio** (la bienvenida no lo tiene), **la pregunta de cierre obligatoria**, el respaldo por plantilla, y la **entrega tras la respuesta** de una lección de audio cuya ventana estaba cerrada. |
| G6 | **Transcripción de audio entrante ya existe y está apagada**: puerto `MotorTranscripcion` y doble `TranscriptorFake` (`bot/infraestructura/transcripcion.py:1-60`), `ProcesadorMedios` (`bot/infraestructura/medios.py:385`; audio OGG/Opus, MP3 o WAV de hasta 60 s y 10 MiB, `:33-34`), el texto transcrito sustituye al audio en el turno (`enriquecer_mensajes`, `:338`), `CONVERSATION_STT_MODE=disabled` por defecto y exige credencial, modelo y tarifa (`bot/settings.py:75-81,164-178`), presupuesto (`011_presupuesto_ia.sql`). **Agente con IA** (041) que responde con el historial y el cerebro de la marca: `agent-service` `POST /agent/conversacion/responder` (`agente/api/routes.py:227`), guardas (`agente/agents/conversacion/guards.py:93`), `bot/dominio/agente_contexto.py:410`. Plantilla post-evento `meta/plantillas/encuesta_post_evento.json`. | **El pedido de resumen** (después de cada clase o evento, con su hora), saber que la persona **responde a ese pedido** (hoy el bot no sabe para qué fue un envío), el modo «resumen» del agente con **cita literal verificada por el código**, la respuesta fija sin IA cuando el modelo no está, y qué pasa con el audio cuando la transcripción real está apagada. |
| G7 | Consentimientos de mensajería (`crm/consent/*`, `bot/dominio/politica.py`): son permisos para **escribirle**, no para **compartir su testimonio**. Botones y lista (`bot/dominio/contratos.py:221-232`). Entrega recuperable bot → CRM (`EntregaCRM`, `bot/workers/atribuciones.py:34`). | Todo: la máquina de estados del diálogo (resumen → permiso → video), la **evidencia del permiso** (texto, hora, versión), las 3 preguntas guía, la revocación y la entrega al CRM. |
| G8 | Almacén de archivos de campañas y biblioteca con enlace firmado de 15 min (`crm/material/*`, `crm/campanas/bienvenida/EnlacesFirmados.java`), medios privados del bot con 0600 (`bot/infraestructura/medios.py:306`) y capturas de pago con retención (`CapturasDePago`, 042, `captura_retencion_dias`, `bot/settings.py:125`). Marca y programa: `crm/marcas/*`, `crm/clientes/*` (`cliente_marca`, V70). Consola de marca `ui/features/marcas/marca-detalle.ts`. | La tabla `testimonio`, la API con filtros, la **descarga del video** de Meta al almacén del CRM (hoy el video entrante «se reconoce y deriva sin descargarse», `medios.py:8`), la pantalla del banco y el uso como prueba social (solo lectura para el agente). |
| G9 | **Ya cubierto en parte**: `ENVIAR_TEXTO` de los flujos (1 a 3 variantes, `bot/dominio/contrato_flujos.py:55-69`), pasos de seguimiento y de recorrido (`bot/dominio/contratos.py:1060`), elección **estable por persona** con hash `elegir_variante` (`bot/dominio/experimento.py:14`, usada en `flujos_recorrido.py:452` y `seguimiento_recorrido.py:330`), validación en el CRM (`crm/recorridos/ValidadorFlujos.java:181-190`), A/B con medición (043). | **Lo que NO tiene variantes hoy**: el texto de la **bienvenida** (`bienvenida_paso.texto`, una sola redacción, V46:22), los textos fijos del bot (enlace del grupo `bot/dominio/grupos.py`, captación, interés) y **las plantillas de Meta** (una sola redacción aprobada). Falta además **un inventario único** de «mensajes automáticos» y una prueba que falle si uno nuevo nace sin variantes. Ver Q-G10. |

### Viabilidad de G4 (verificada el 27/11/2026 con la documentación de Meta)

Fuente: «Groups API» de Meta (developers.facebook.com/documentation/business-messaging/whatsapp/groups), contrastada con guías de terceros.
- **Existe y es oficial** (Cloud API): crea grupos por programa, **hasta 8 participantes**, 1 sola empresa de la Cloud API por grupo, hasta
  10 000 grupos por número; solo por invitación (se envía el enlace de invitación a cada persona, que decide si entra); permite texto,
  medios y plantillas (de texto o con medio); **no permite mensajes interactivos (botones)**, ni llamadas, ni editar o borrar mensajes.
  Cobra **por mensaje**.
- **Requisito: ser Official Business Account (OBA)** y **no** aplica a números de la app WhatsApp Business ni a números en
  *Multi-solution Conversations*. Una guía de terceros dice que tampoco se admite con **coexistencia**; Meta no lo aclara.
- **Nuestras cuentas hoy** (memorias del proyecto: el 969 485 100 de Kelin y el 913 123 238 van por **coexistencia**, este último vía
  YCloud): **con la información disponible, no son elegibles** y no hay evidencia de que alguna tenga el estado OBA.
- **Conclusión:** G4 es viable técnicamente, pero **hoy no es probable** que lo sea para nuestras cuentas. Se construye solo el puerto, su
  falso y el interruptor **apagado**; el adaptador real no se escribe hasta que Ricardo confirme el estado OBA (Q-G1). La prueba
  «grupo de prueba de 3 personas» corre con el falso; con Meta real queda **pendiente de elegibilidad**.

## Decisiones de diseño (se explican en `plan.md`)

- **D-01 · El CRM es dueño de lo que se edita en el panel** (calendario, lecciones, banco) y el **bot ejecuta y avisa**, como en la 039, 042 y
  043. El bot no guarda teléfonos de administradoras: los recibe del CRM al pedir lo vencido, con credencial de servicio.
- **D-02 · Las lecciones reutilizan la agenda de la bienvenida** (`envio_programado`, `EnvioEjecutor`): se extrae el «paso con respaldo» de
  `EnvioBienvenida` a una pieza común y la bienvenida y la lección la usan. **No** se escribe un segundo motor ni se estira el de flujos.
- **D-03 · El publicador asistido reutiliza el patrón de las alertas** (042): cuarto del equipo, plan de tiempos puro, reclamo único por
  `(publicación, nivel)`, política común y plantillas. Los niveles son 1 = entrega, 2 = recordatorio (30 min), 3 = aviso al jefe (60 min).
- **D-04 · Fuera de la ventana de 24 h solo salen plantillas** (regla de la 019 y de la 042). Por eso la administradora recibe primero una
  plantilla con el botón «Ver mensaje»; al tocarlo se abre la ventana y llega el mensaje **listo** (texto, imagen o audio) con «Publicado».
- **D-05 · El bot sabe para qué fue un envío** (`proposito` y `proposito_ref` en `envio`, aditivo): así «esto es la respuesta al pedido de
  resumen» deja de ser una adivinanza sobre el texto.
- **D-06 · El diálogo de resumen → permiso → video es una máquina de estados determinista** (`bot/dominio/testimonio.py`); **la IA solo
  redacta la respuesta personal** y nunca decide el permiso. El permiso se reconoce por botón o por una frase de lista cerrada; lo dudoso
  vuelve a preguntarse con botones.
- **D-07 · La cita del agente la verifica el código**: lo que va entre « » debe ser una subcadena (normalizada) de lo que dijo la persona.
- **D-08 · Una sola fuente de «variante»**: `elegir_variante` (`experimento.py:14`) para el bot y su equivalente `Variantes` en el CRM para
  la bienvenida y las lecciones; el inventario de mensajes automáticos es una lista en un archivo y una prueba lo cruza con el código.
- **D-09 · G3 es una regla ejecutable**, no una intención: una prueba de arquitectura que falla ante cualquier conector no oficial.
- **D-10 · Todo nace apagado**: interruptor por campaña (`publicador_asistido`, `lecciones_activas`), por marca (`pedir_testimonios`) y por
  entorno (`CONVERSATION_GRUPOS_API=apagado`, `CONVERSATION_STT_MODE=disabled`).

## Requisitos funcionales

### A · G1 · Calendario de publicaciones de grupo

- **FR-01 Publicación.** Una publicación tiene campaña, grupo (del catálogo de la 013), fecha y hora (zona del evento), tipo `TEXTO`,
  `IMAGEN` o `AUDIO`, texto (≤ 1 024 caracteres; la imagen lleva el texto como pie; el audio no lleva pie), pieza de la biblioteca (040) si
  es imagen o audio, y de 1 a 3 redacciones (G9). **Limitación (integración, 27/11):** el catálogo de grupos de la 013 (`grupo_whatsapp`) no tiene marca, así que el CRM no puede rechazar «un grupo de otra marca»; sí rechaza una **pieza** de otra marca. Si se quiere esa regla hace falta una marca en el grupo (migración y pantalla de la 013), fuera de esta entrega.
- **FR-02 Editable en el panel.** En la campaña, la sección «Calendario de grupos»: lista por día, crear, editar, mover de hora, cancelar y
  duplicar. Cambios con revisión esperada y `Idempotency-Key` (409 `revision_obsoleta`, como los grupos de la 013). No se edita una
  publicación ya `ENTREGADA` (se cancela y se crea otra).
- **FR-03 Vista de calendario.** Vista por semana con el estado de cada publicación (programada, entregada, publicada, sin marcar, cancelada,
  sin administradora). Filtro por grupo.
- **FR-04 Administradora.** Cada grupo del catálogo puede tener **una administradora y un segundo administrador** (nombre, teléfono E.164
  normalizado, activo). Sin administradora activa, la publicación queda `SIN_ADMIN` y avisa a la persona que programó (en la consola, no por
  WhatsApp). Un responsable no es un lead (FR-15 de la 042).
- **FR-05 Playbook con calendario.** Los playbooks de fábrica (039) traen su calendario **relativo a la fecha del evento** (por ejemplo,
  «−2 días 9:00 bienvenida», «día 0 7:00 hoy es el día»); al crear una campaña desde un playbook se copian con fechas reales y se pueden
  editar. Copiar un playbook **no programa nada** hasta encender el interruptor de la campaña.

### B · G2 · Publicador asistido

- **FR-06 Interruptor.** `campana.publicador_asistido` nace en **apagado**. Apagado, nada sale y las publicaciones se ven como
  «programadas, sin publicador» (la persona del equipo las copia a mano).
- **FR-07 Entrega.** A la hora de la publicación, el bot la pide al CRM y la entrega a la administradora: con su ventana de 24 h abierta, el
  **mensaje listo** (texto, imagen o audio por enlace firmado) seguido de un mensaje con el botón **«Publicado»**; con la ventana cerrada,
  la plantilla `grupo_publicar_aviso` con el botón «Ver mensaje», y al tocarlo llega lo anterior (D-04). Una sola entrega por publicación.
- **FR-08 «Publicado».** Tocar «Publicado» (o escribir «publicado» o «listo» como respuesta a ese aviso) marca la publicación `PUBLICADA` con
  hora y quién, cancela el recordatorio y el aviso a Kelin, y responde un agradecimiento breve. Tocarlo dos veces no duplica nada.
- **FR-09 Recordatorio a los 30 min.** Si no se marcó, a los 30 minutos de la entrega llega `grupo_publicar_recordatorio` (o texto libre si
  la ventana está abierta) a la administradora; si tiene segundo administrador activo, también a él.
- **FR-10 Aviso a Kelin a los 60 min.** Si sigue sin marcar, a los 60 minutos llega `grupo_publicar_sin_marcar` al responsable de rol `JEFE`
  de la lista de la marca (la de la 042), con grupo, hora y administradora; **sin texto de la publicación**. Los 30 y 60 min se editan por
  marca (1 a 120; el segundo mayor que el primero). Respeta baja, silencio y plantilla no aprobada (`OMITIDA` con su motivo, visible).
- **FR-11 Sin duplicados ni saltos.** Cada nivel se envía **una sola vez** (`(publicación, nivel)` único) aunque corran dos workers o se
  reinicie; el nivel 1 vencido por más de 3 horas se marca `FALLIDA(atraso)` y avisa a Kelin en vez de publicar a destiempo.
- **FR-12 Estados de vuelta al CRM.** El bot informa cada estado al CRM (entrega recuperable, mismo ciclo que `Atribuciones`); el calendario
  los muestra y el CRM no pierde ninguno si el bot se cae. Modo `falso` para ensayo: se registran como enviados por el canal falso.

### C · G3 · Ningún número a herramientas no oficiales

- **FR-13 Regla.** Ningún número (el principal ni los de la API oficial) se conecta a un conector no oficial. Las vías de canal
  permitidas son una **lista cerrada** (`meta`, `ycloud`, la del CHECK de `cuenta_canal.via`) en un solo lugar; agregar uno exige cambiar esa lista y su prueba.
- **FR-14 Prueba.** Una prueba automática (bot, CRM y consola) falla si en el código, las dependencias (`pyproject`, `pom.xml`,
  `package.json`) o el compose aparece un paquete o servicio de WhatsApp no oficial (lista de nombres conocidos), o un `via` fuera
  de la lista. Corre en `scripts/verificar.sh`.

### D · G4 · Grupos pequeños por la API oficial

- **FR-15 Puerto e interruptor.** Un puerto `GruposOficiales` (crear grupo de hasta 8, invitar, enviar texto, medio o plantilla) con su
  **falso**; `CONVERSATION_GRUPOS_API=apagado|falso|real`, por defecto `apagado`; `real` **no se implementa** en esta spec (Q-G1).
- **FR-16 Reglas de la API.** El código rechaza un grupo de más de 8, un mensaje interactivo (botones) a un grupo, y un número sin la marca
  `oficial` (OBA) declarada por Ricardo en la configuración del número.
- **FR-17 Prueba de aceptación (con el falso).** Crear un grupo de prueba de 3 personas y enviar un mensaje automático: el falso lo
  registra, las 3 reciben el enlace de invitación por interno (sin consentimiento no se invita) y el mensaje sale **una vez**.

### E · G5 · Clases o lecciones por interno

- **FR-18 Lección.** Una lección tiene campaña, orden (1 a 30), **día** (cuántos días después de confirmarse la inscripción) y **hora**,
  tipo `LECCION`, título, texto, **pregunta de cierre obligatoria** (≤ 200 caracteres, debe terminar en «?»), una pieza opcional de la
  biblioteca (**texto, audio, video o PDF**; también imagen) y una **plantilla de respaldo**. Una lección sin pregunta no se guarda.
- **FR-19 Programación.** Al confirmarse la inscripción (se paga o se confirma el gratuito: el hecho `AsistenteConfirmado` de la 019) se
  programa **una fila de agenda por lección** (`leccion:<orden>`), una sola vez por persona. Sin `lecciones_activas` no se programa nada.
  Una lección cuya hora ya pasó al inscribirse sale enseguida, **en orden**, una por vez (no todas juntas).
- **FR-20 Ventana abierta.** Con la ventana de 24 h abierta (la persona respondió a la lección anterior o escribió por otra razón) sale el
  mensaje libre: la pieza y, en otro mensaje, el texto con la pregunta. **Mensaje normal, sin plantilla.**
- **FR-21 Ventana cerrada.** Si la persona no respondió, sale la **plantilla de respaldo** de la lección. Una lección de **audio** no cabe
  en una plantilla: sale una plantilla de aviso con el botón «Recibir clase» y la lección queda **pendiente**; al tocarlo (o responder
  cualquier cosa) el CRM la entrega como mensaje libre (Q-G5). Sin plantilla de respaldo: `SUPRIMIDO(VENTANA_CERRADA_SIN_PLANTILLA)`, visible.
- **FR-22 La respuesta a la lección.** La respuesta reabre la ventana (nada especial) y el agente con IA (041), si está encendido para ese
  número, **conversa sobre la lección** con el cerebro de la marca; sin agente, la respuesta queda en la Bandeja como cualquier mensaje.
- **FR-23 Reglas de siempre.** Baja y supresión, tope y horario de contacto del calendario (012), reintentos acotados, archivo que falta →
  esa lección falla con su motivo y las demás siguen, y el día/evento que terminó no genera nada. Editar una lección ya programada cambia lo
  que sale (se lee **al enviar**, como la bienvenida).

### F · G6 · Pedido de resumen

- **FR-24 Pedido.** Una lección de tipo `PEDIDO_RESUMEN` y, para eventos, un pedido automático **al terminar el último día** (3 horas
  después de la hora de fin, dentro del horario de contacto; Q-G11) piden: «¿Qué fue lo que más te movió hoy? Cuéntamelo en un audio o un
  mensaje.». Sale por la misma agenda y con su plantilla de respaldo `resumen_pedido`. Marca el envío con `proposito=PEDIDO_RESUMEN`.
- **FR-25 Respuesta por texto o audio.** El texto o el **audio transcrito** (puerto `MotorTranscripcion`, 60 s) se guarda como resumen de la
  persona. Con la transcripción **apagada**, el bot responde «por ahora cuéntamelo por escrito» y el pedido sigue abierto (no se deriva).
- **FR-26 Respuesta personal del agente.** El agente responde **citando lo que dijo** («…» ≤ 15 palabras, subcadena literal del resumen,
  verificada por el código; D-07). Sin modelo, con el presupuesto agotado o cita no verificable, sale una respuesta fija con su nombre y sin
  cita, y el resumen igual se guarda. **Sin datos delicados al modelo** (`es_delicado`, `bot/dominio/agente_guardas.py`).
- **FR-27 El resumen sirve.** Se guarda en el CRM (`testimonio` con estado `RESUMEN`) para el coach (043) y el equipo; **no se comparte** sin
  permiso (G7). Un solo pedido abierto por persona y lección; un segundo audio mejora el resumen, no abre otro pedido.

### G · G7 · Permiso y video de testimonio

- **FR-28 Pedido de permiso.** Si el resumen muestra un cambio (el agente lo propone con la herramienta `proponer_testimonio`, lista
  cerrada; el código exige que ya haya resumen y que el número tenga `pedir_testimonios` encendido), el bot pregunta con tres botones:
  «Con mi nombre», «Anónimo», «No, gracias»: «¿Me dejas compartir esto con otros empresarios? Puede ser con tu nombre o anónimo.».
- **FR-29 Reconocimiento.** «Sí, con mi nombre» (y variantes de una lista cerrada: «sí con mi nombre», «con mi nombre», «sí, usa mi nombre»)
  = `CON_NOMBRE`; «anónimo» o «sin nombre» = `ANONIMO`; «no», «mejor no», «no gracias» = `SIN_PERMISO`; un «sí» a secas **no basta**: se
  vuelve a preguntar con los botones. Se guarda el **texto literal, la hora y la versión del texto de la pregunta** (evidencia).
- **FR-30 Las 3 preguntas guía.** Con `CON_NOMBRE` o `ANONIMO`, llegan las 3 preguntas en un solo mensaje y se pide un **video corto**:
  1) ¿Cómo estabas antes de empezar? 2) ¿Qué hiciste? 3) ¿Cómo estás hoy?. Con `SIN_PERMISO`: se agradece y **nada se comparte ni se pide**.
- **FR-31 Revocación.** En cualquier momento «quiero retirar mi testimonio» (frase de lista cerrada o pase a una persona) pone el testimonio
  `REVOCADO`, lo oculta del banco y de la prueba social, y se avisa al equipo para borrar el archivo (Q-G9).

### H · G8 · Banco de testimonios

- **FR-32 Registro.** `testimonio`: marca, campaña, **programa**, persona (por id, sin teléfono en pantalla), nombre público solo si
  `CON_NOMBRE`, permiso con su evidencia, estado (`RESUMEN`, `CON_PERMISO`, `CON_ARCHIVO`, `PUBLICABLE`, `REVOCADO`), **archivo** y
  **transcripción**.
- **FR-33 Archivo.** El video (hasta 16 MB, el límite de WhatsApp; Q-G7) llega por el webhook, el bot lo descarga **por `media_id`** y lo sube
  al almacén del CRM; no queda copia en el bot. Retención: la del banco, no la de 30 días de las capturas de pago.
- **FR-34 Transcripción.** Por defecto **manual** (editable en el panel). La automática del video exige extraer el audio y un motor con costo:
  **apagada** hasta el OK de Ricardo (Q-G6). El resumen en audio sí usa el puerto existente (FR-25).
- **FR-35 Panel filtrable.** Pantalla «Testimonios» con filtros por **marca**, permiso, programa, campaña y estado, y vista del video y la
  transcripción. **Solo se listan los que tienen permiso** (`CON_NOMBRE` o `ANONIMO`) salvo el filtro «Sin permiso (solo equipo)», que exige el
  permiso de administrar la marca. Sin teléfono en la lista. Un testimonio `ANONIMO` nunca muestra el nombre, ni en la ventana de uso.

### I · G9 · Variantes de redacción

- **FR-36 Inventario.** Un solo archivo (`contracts/mensajes-automaticos.json`) lista **cada mensaje automático** (origen, clave, si admite
  variantes). Una prueba cruza la lista con el código: un mensaje automático nuevo sin entrada, o con texto libre y una sola redacción sin
  la marca `variantes_no_aplica`, falla.
- **FR-37 Bienvenida y lecciones con variantes.** El texto de la bienvenida (V46) y el de las lecciones y publicaciones admiten de 1 a 3
  redacciones, elegidas por persona de forma estable (`elegir_variante`, D-08). Una sola redacción sigue funcionando **igual que hoy**.
- **FR-38 Textos fijos del bot.** El enlace del grupo, el pedido de ciudad, el agradecimiento de «Publicado» y los pedidos de resumen y
  permiso tienen 2 o 3 redacciones elegidas por el mismo hash. Los **textos con precio, fecha, horario o monto** conservan **los mismos
  hechos** en todas las variantes (los hechos entran por marcadores; la prueba lo exige).
- **FR-39 Plantillas.** Las plantillas aprobadas por Meta **no cambian de texto**: una sola redacción hasta que existan familias aprobadas
  (Q-G10). Mientras tanto, las variantes cubren todo lo que sale como mensaje libre.
- **FR-40 Prueba de aceptación.** Dos personas del mismo flujo reciben redacciones distintas del mismo mensaje; la misma persona recibe
  siempre la misma; el reparto entre 3 variantes con 3 000 semillas queda entre 30 % y 37 % cada una.

### J · Reglas transversales

- **FR-41 Apagado y sin gasto.** Interruptores de D-10 apagados por defecto; ninguna prueba toca el número real ni la clave de pago
  (`AGENTE_CHAT_RESPALDO_CLAVE`, `AGENTES_AUTH`, credenciales de transcripción); en ensayo, el modelo y el transcriptor son falsos.
- **FR-42 Compatibilidad.** Una campaña sin calendario, sin lecciones y con los interruptores apagados se comporta **exactamente como hoy**;
  los contratos solo suman campos opcionales y rutas nuevas (`proposito` y `proposito_ref` en el envío; nada se quita).
- **FR-43 Datos personales.** El teléfono de la administradora y de la persona no sale en listas ni en registros; el permiso se guarda con
  evidencia; el banco no se entrega a ningún modelo con nombre o teléfono; el archivo se sirve solo con enlace firmado de 15 min.
- **FR-44 Auditoría y registro.** Crear, editar, cancelar, entregar, marcar, otorgar y revocar quedan en `auditoria` con actor. Cada
  funcionalidad y entrega se registra en Renaser OS con su horario y estado.

## Casos de la entrega (evento gratuito y de pago)

Cada caso corre **dos veces**: con un evento gratuito (se confirma al inscribirse) y con uno de pago (se confirma al pagar con el CRM, spec 018).

| Caso | Qué se prueba |
|---|---|
| E1 (G1) | Programar 3 publicaciones para un grupo, verlas en el calendario, mover una de hora y cancelar otra; copiar un playbook trae su calendario sin programar nada |
| E2 (G2) | A la hora, la administradora recibe el mensaje listo (texto), lo «reenvía» y marca «Publicado»: no llegan avisos. Otra publicación (imagen): sin marcar, llega el recordatorio a los 30 min y el aviso a Kelin a los 60 (reloj controlado, canal falso); con ventana cerrada, primero la plantilla y al tocar «Ver mensaje» llega el audio |
| E3 (G3) | La prueba de arquitectura pasa; agregar un paquete de WhatsApp no oficial a un `pom.xml` o `pyproject` de ensayo la hace fallar |
| E4 (G4) | Con el falso: grupo de 3, un mensaje automático, una sola vez; un grupo de 9 se rechaza; con el interruptor apagado no pasa nada |
| E5 (G5) | Inscribirse; lección 1 libre; responder; lección 2 como mensaje normal; otra persona **no responde**: lección 2 como plantilla; lección de audio con ventana cerrada: aviso y entrega al tocar «Recibir clase» |
| E6 (G6) | Pedido de resumen tras el último día; la persona manda un audio (transcriptor falso): el agente (falso) responde citando lo que dijo; con el modelo apagado, respuesta fija sin cita y resumen guardado |
| E7 (G7) | «Sí, con mi nombre»: queda `CON_NOMBRE` con su evidencia y llegan las 3 preguntas; «no, gracias»: no llega nada más y no se comparte; revocar oculta el testimonio |
| E8 (G8) | En el panel, el filtro por la marca RENASER muestra solo los testimonios con permiso; el de otra marca no aparece |
| E9 (G9) | Dos personas del mismo flujo reciben redacciones distintas; la misma persona, siempre la misma; los hechos (fecha, precio) son idénticos |

## Criterios de aceptación

1. Las 9 pruebas literales de la tabla superior pasan, con evento gratuito y de pago, y la de G4 con el falso (con Meta real: pendiente de OBA).
2. Con todos los interruptores apagados **no cambia ningún comportamiento**: las suites existentes (bot, CRM, consola, agente) pasan intactas.
3. Ningún número real, ninguna clave de pago y ninguna transcripción con costo se usan en ninguna prueba.
4. `scripts/verificar.sh` en 0, el escenario `grupos-clases` de `probar_integracion_crm.py` aprobado, la prueba de pantalla
   `e2e/playwright/tests/grupos-clases.spec.ts` pasada y registrada con `.arnes/chequear-playwright.sh` en OK (I-002).
5. La prueba de G3 corre dentro de `scripts/verificar.sh`.

## Fuera de alcance

- **G10 a G14 (conector tipo WhatsApp Web no oficial, publicación automática en grupos grandes, interruptor por campaña del módulo y su
  estado de conexión): quedan FUERA por decisión del orquestador, hasta que Ricardo confirme el riesgo de bloqueo del número.** Esta spec no
  agrega ningún conector, ni número de grupos, ni código que publique en un grupo por sí solo. Lo único relacionado que sí se hace es G3
  (la regla y su prueba).
- El adaptador **real** de la Groups API (G4): solo puerto, falso e interruptor apagado hasta confirmar OBA.
- Transcripción automática del **video** y motor real de transcripción de audio encendido (necesitan el OK de Ricardo).
- Publicar un testimonio en anuncios o redes (el equipo de contenido lo usa desde el banco; no se automatiza).
- Cursos con evaluación, certificados o seguimiento de progreso más allá de «recibió y respondió».
- La landing (`landing-service/`) y postulantes. Puertos 5433/5434/8080/4200.

## Riesgos

| Riesgo | Mitigación |
|---|---|
| **Grupos por la API oficial no son elegibles** (exige OBA; no aplica a la app Business ni a Multi-solution; coexistencia dudosa; sin botones; cobra por mensaje) | Interruptor apagado, puerto con falso, pregunta Q-G1; nada se promete a Kelin hasta confirmar |
| La administradora no responde y la ventana de 24 h está cerrada: no se puede mandar el audio | Plantilla con «Ver mensaje» (D-04), segundo administrador y aviso a Kelin a los 60 min |
| Meta rechaza las 6 plantillas nuevas o las reclasifica como MARKETING | Se editan, no se borran; el estado queda `OMITIDA(plantilla_no_aprobada)` visible; nombres y texto sin las palabras prohibidas por el README de `meta/plantillas` |
| Reconocer mal un permiso («sí» a secas) y compartir un testimonio sin querer | Botones primero; un «sí» a secas se repregunta; evidencia literal; revocación; `SIN_PERMISO` por defecto ante la duda |
| Ley 29733: guardar video y nombre de una persona | Permiso con evidencia, finalidad declarada en el texto del pedido, revocación, archivo con enlace firmado y retención definida (Q-G9) |
| El agente inventa una cita | La cita se verifica por el código (D-07); si no coincide, respuesta fija |
| Costo de transcripción | Apagada; falso en pruebas; presupuesto de la 011 antes de cualquier uso real |
| Un video de 16 MB por persona llena el disco | Tope por marca y retención; se sube al almacén del CRM (disco o S3), no al bot |
| Lecciones fuera de orden o duplicadas por reintentos | Una fila única por `(asistente, lección)` y salida **en orden** (FR-19) |
| «Variantes» que cambian un hecho (precio, fecha) | Los hechos entran por marcadores y una prueba compara los hechos de todas las variantes |
| Alguien agrega luego un conector no oficial «solo para probar» | La prueba de FR-14 en `scripts/verificar.sh` y la regla D-09 |

## Preguntas para aclarar

Cada duda tiene de 2 a 4 opciones; la **recomendada va primero**, con su porqué. Mientras no haya respuesta, el plan asume la recomendada.
Se preguntan a Ricardo con el diálogo de opciones del arnés.

**Q-G1 · G4: ¿qué hacemos con los grupos pequeños por la API oficial, si nuestras cuentas hoy no parecen elegibles?** (Ricardo)
1. **(Recomendada) Puerto + falso + interruptor apagado, y Ricardo revisa si algún número tiene el estado de cuenta oficial (OBA).** Porque
   deja lista y probada toda la lógica (máximo 8, sin botones, consentimiento) sin pagar ni arriesgar, y el adaptador real se escribe en una
   tarea corta cuando haya un número elegible.
2. No construir nada de G4 hasta confirmar OBA. Ahorra trabajo, pero la prueba «grupo de 3» queda sin cumplir y hay que volver a abrir la spec.
3. Pedir el estado OBA a Meta/YCloud ahora y esperar su respuesta antes de decidir. Es lo más seguro, pero detiene G4 sin fecha.

**Q-G2 · G2: ¿cómo llega el audio a la administradora si su ventana de 24 h está cerrada?** (Ricardo y Kelin)
1. **(Recomendada) Plantilla «toca publicar» con el botón «Ver mensaje»; al tocarlo llega el mensaje listo con «Publicado».** Porque una
   plantilla no puede llevar audio y esto cumple la regla de las 24 h sin pedirle nada raro a la administradora.
2. Plantilla con la **imagen** en la cabecera y el audio solo si la ventana está abierta. Menos pasos, pero el audio queda sin cubrir.
3. Pedir a las administradoras que escriban «hola» cada mañana para abrir la ventana. Funciona sin plantillas, pero depende de la disciplina.

**Q-G3 · G2: ¿quién es la administradora y quién recibe el aviso de los 60 min?** (Kelin)
1. **(Recomendada) Una administradora y un segundo administrador por grupo (el recordatorio llega a ambos) y el aviso de los 60 min al
   responsable de rol `JEFE` de la lista de la 042 (Kelin).** Porque reutiliza la lista que ya existe y el Encargo pide «segundo
   administrador persona».
2. Solo una administradora por grupo. Más simple, pero sin respaldo si ella no puede.
3. Aviso a los 60 min a una lista distinta solo de grupos. Más flexible, pero duplica la lista de responsables.

**Q-G4 · G5: ¿la lección siguiente espera la respuesta de la persona o sale a su hora?** (Kelin)
1. **(Recomendada) A su hora fija: libre si la persona respondió o escribió en las últimas 24 h, plantilla si no.** Porque es literalmente la
   prueba del Encargo y mantiene el ritmo del programa.
2. Espera la respuesta hasta N días y, si no llega, sale la plantilla. Respeta la conversación, pero estira el programa y complica el calendario.
3. Mixta por lección (el equipo elige «espera respuesta» o «hora fija»). Más control, más pantallas y más casos de prueba.

**Q-G5 · G5: ¿qué se hace con una lección de audio cuando la ventana está cerrada?** (Kelin)
1. **(Recomendada) Plantilla de aviso con «Recibir clase»; al tocarlo o responder, se entrega el audio como mensaje libre.** Porque la
   plantilla no lleva audio y así la lección sí llega.
2. Omitir la lección y avisar al equipo. Cero complejidad, pero la persona se pierde una clase.
3. Permitir solo audio en lecciones con ventana garantizada (la anterior exige respuesta). Evita el caso, pero limita el diseño del curso.

**Q-G6 · G6/G8: ¿qué transcripción se usa, si se usa alguna?** (Ricardo; lleva costo o RAM)
1. **(Recomendada) Mantener apagada la real (`stt_mode=disabled`) y probar todo con el falso; el audio se transcribe en producción solo
   cuando Ricardo apruebe proveedor y tarifa.** Porque el puerto ya existe y no se gasta nada sin su OK; mientras, se pide el resumen por
   escrito y el video se transcribe a mano en el panel.
2. Whisper local (`faster-whisper`) sin costo por minuto. No hay cuota, pero consume RAM en una máquina compartida con regla de ≥ 1 GB libre.
3. Proveedor compatible con OpenAI en la nube (ya soportado por el adaptador). Calidad probable y sin RAM, con costo por minuto y tarifa
   que hay que fijar antes.
4. Sin transcripción, siempre a mano. Cero costo, pero G6 «audio → el agente cita» no se cumple.

**Q-G7 · G7/G8: ¿tamaño del video y dónde se guarda?** (Ricardo)
1. **(Recomendada) Hasta 16 MB (el límite de WhatsApp), guardado en el almacén del CRM (disco o S3) y servido con enlace firmado de 15 min.**
   Porque es donde ya viven los archivos de campañas y la biblioteca, y la consola ya los lee.
2. Hasta 10 MiB (el tope actual del bot para audio). Menos disco, pero rechaza videos normales de celular.
3. Guardar solo el audio extraído del video. Menos peso, pero pierde la imagen que sirve para anuncios.

**Q-G8 · G7: ¿cómo se pide y se reconoce el permiso?** (Kelin)
1. **(Recomendada) Tres botones «Con mi nombre / Anónimo / No, gracias», más reconocimiento de frases de lista cerrada; un «sí» a secas se
   repregunta.** Porque un botón es una evidencia clara y evita un permiso mal entendido.
2. Solo texto libre interpretado por el agente. Más natural, pero un permiso dudoso es un riesgo legal.
3. Botones y, además, una confirmación final («Entonces, ¿publicamos con tu nombre?»). Más seguro, con un paso extra.

**Q-G9 · G7/G8: ¿cuánto se guarda un testimonio y cómo se retira?** (Ricardo y Kelin; Ley 29733)
1. **(Recomendada) Se guarda mientras tenga permiso; la persona puede retirarlo en cualquier momento y el equipo borra el archivo en 7 días.**
   Porque el permiso es revocable y no hay motivo de conservar lo que ya no se puede usar.
2. Plazo fijo (por ejemplo 24 meses) y luego se pide renovar el permiso. Más ordenado, pero genera más mensajes.
3. Se guarda siempre y solo se oculta al revocar. Es lo más simple, pero conserva datos que la persona ya retiró.

**Q-G10 · G9: ¿«cada mensaje automático» incluye las plantillas aprobadas por Meta?** (Ricardo)
1. **(Recomendada) Variantes en todo mensaje libre ahora; las plantillas siguen con una redacción hasta tener 2 o 3 aprobadas por mensaje.**
   Porque cambiar el texto de una plantilla exige una aprobación nueva de Meta por cada una y no se puede simular.
2. Familias de plantillas desde ya (cada mensaje con 2 o 3 plantillas distintas aprobadas, elegidas por el mismo hash). Cumple «cada
   mensaje», pero multiplica las aprobaciones y el trabajo de mantener textos.
3. Dejarlo solo en flujos, seguimiento y bienvenida (lo ya hecho más la bienvenida). Menos trabajo, pero deja fuera los textos fijos del bot.

**Q-G11 · G6: ¿cuándo se pide el resumen?** (Kelin)
1. **(Recomendada) 3 horas después de la hora de fin de la clase o del último día del evento, dentro del horario de contacto, editable por
   campaña.** Porque la persona aún lo recuerda fresco y no es de madrugada.
2. Al día siguiente a las 9 a. m. Más descansado, pero la emoción ya bajó y se pierden respuestas.
3. Inmediatamente al terminar. Máxima frescura, pero choca con la encuesta post-evento que ya sale.

**Q-G12 · G1: ¿los playbooks traen el calendario con fechas relativas?** (Kelin)
1. **(Recomendada) Sí: offsets relativos a la fecha del evento («−2 días 9:00») copiados con fechas reales al crear la campaña.** Porque el
   Encargo dice que cada playbook trae su calendario y las fechas cambian en cada campaña.
2. Calendario solo manual por campaña. Menos código, pero cada campaña parte de cero.
3. Plantillas de calendario independientes de los playbooks. Más flexible, pero otra cosa que mantener.

## Aclaraciones de Ricardo (27/11/2026, nodo aclarar)

- **A-01 (G4 y G10–G14):** quedan **para el final**, fuera de esta entrega. Mientras tanto se investigan proveedores de grupos de WhatsApp, oficiales (Groups API, que exige OBA y no admite coexistencia) y no oficiales (con riesgo de bloqueo). G3 se mantiene como regla y prueba: ningún número se conecta a herramientas no oficiales.
- **A-02 (Q-G6):** la transcripción de audio queda **apagada hasta el OK de Ricardo** y se prueba con un transcriptor falso. Sin ella, el bot pide el resumen por texto. Cero gasto.
- **A-03 (Q-G4):** la lección siguiente sale **cuando la persona responde** la pregunta de la anterior. Si no responde, se le recuerda y luego se sigue (prueba literal de G5).
- **A-04 (Q-G7 y Q-G9):** los videos de testimonio (hasta 16 MB) se guardan privados **mientras haya permiso**. Si se revoca, se borran a los 7 días.
- **Resto (Q-G2, Q-G3, Q-G5, Q-G8, Q-G10, Q-G11 y Q-G12):** la opción recomendada de cada una.

## Decisiones de integración (27/11/2026, nodo integrar)

- **A-03 hecha (V76 `leccion_avance`).** La lección 1 sale a su día y hora. Las siguientes salen **cuando la persona responde** la pregunta de la anterior
  (el aviso del bot `lecciones/pendientes/entregar` libera la fila siguiente); si no responde, a las 24 h de enviada la anterior se le recuerda la
  pregunta (una vez, libre o con la plantilla de respaldo de esa lección) y a las 24 h del recordatorio sale la siguiente (libre o con plantilla). El
  día y hora de las lecciones 2 en adelante hacen de piso del plazo de espera. El pedido de resumen no espera respuestas: sale por la hora del evento.
- **Zona horaria.** Ni el evento ni la campaña guardan zona propia: toda la plataforma usa `renaser.zona-horaria` (America/Lima). La hora local del
  calendario de grupos, del calendario de los playbooks y de las lecciones se lee en esa zona (el bean `ZoneId`, un único lugar). Si algún día un evento
  trae su zona, se cambia ahí.
- **Grupo de otra marca:** ver la limitación de FR-01.
- **Retiro con video:** quien dio permiso, subió su video y después dice «no» pasa a `REVOCADO` y su video se borra a los 7 días.
