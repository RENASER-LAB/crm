# C5 · C4 · R4 · Variables de campaña, playbooks de fábrica y motor de flujos (Sprint 1, entrega 3)

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario puede habilitar la versión revisada
mediante `/harness ready <ruta-spec>` y la confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

Rama: `039-variables-playbooks-flujos` (creada desde `038-marcas-numeros-asistente`, que incluye 037 y `main` hasta #119).
Es la **entrega 3** de la spec 037 («Orden de construcción»); la 037 sigue siendo la fuente del comportamiento y esta spec lo
baja a requisitos verificables.

## Objetivo

Que una campaña lleve todas sus variables (fecha, lugar o enlace virtual, precio, cupos, imágenes, grupo, frases de
entrada) y que **cambiar una variable llegue al siguiente mensaje que salga** (C5); que se pueda crear una campaña nueva
desde un playbook de fábrica llenando solo sus variables (C4); y que el recorrido de una campaña pueda llevar flujos con
disparador, espera, condición y acción guardados como datos (R4, alcance acotado de la 037).

Regla del dueño (A-01 de la 037): **manda el Encargo**. Lo que el Encargo no dice no se inventa: se anota en «Preguntas para
Kelin» y, mientras tanto, se elige lo más chico que no cambie nada de lo que ya funciona.

## Pruebas del Encargo (literales)

| ID | Prueba de aceptación |
|---|---|
| C5 | Cambiar el enlace de una masterclass y ver que el recordatorio envía el nuevo |
| C4 | Crear una campaña nueva desde un playbook cambiando solo sus variables, sin programar |
| R4 | Crear un flujo de prueba desde el panel y ver que se ejecuta |

## Lo que ya existe (verificado en el código de esta rama)

| Qué | Dónde vive hoy | Consecuencia para esta entrega |
|---|---|---|
| Variables de campaña: ciudad, cupos, modalidad (`PRESENCIAL`/`VIRTUAL`/`MIXTA`), acceso, precio, moneda, enlace de pago, cómo llegar, quién dirige, hora de registro, modo de cobro | `campana` (`CondicionesCampana`, V37/V45) | Ya existen. **Falta solo el enlace de la sesión virtual.** |
| Fecha, sede, dirección, enlace de Maps, pin | `dia_evento` (V18), escritos desde la campaña por `DiasDeCampana.DiaPedido`; varias campañas pueden compartir un día (`campana_dia`) | El enlace virtual sigue el mismo camino que `maps_url`. |
| Frase de entrada | `campana.saludo_wa` / `campana_variante.saludo_wa` (entrega 1, R2/R3) | Ya existe; solo se muestra en el resumen. |
| Imágenes | flyer de campaña (spec 003/005) y pasos de bienvenida (V46, `bienvenida_paso`) | Ya existen; solo se muestran en el resumen. |
| Grupo | `grupo` por campaña (spec 013) | Ya existe. |
| Marcadores de los textos del bot: `{{evento}} {{fecha}} {{hora}} {{lugar}} {{como_llegar}} {{precio}} {{enlace_pago}} {{grupo}} {{quien_dirige}}` | CRM `ValidadorRecorrido.MARCADORES`; bot `dominio/recorridos.MARCADORES` y `datos_de_campana`; consola `recorrido-paso.ts` | La lista es **cerrada** en las tres piezas: el enlace virtual se agrega a las tres. |
| Recordatorio de evento | plantilla Meta `recordatorio_evento` (`{{4}}` = sede y dirección del día), parámetros armados **al enviar** por `ParametrosPlantilla.recordatorio` desde `MessagingContext` | Un cambio de enlace llega solo a los recordatorios que aún no salieron, sin plantilla nueva. |
| «Copiar de una campaña anterior» | `AltaCampana.Alta.copiarDe` (+ `?copiar=` en `alta-evento.ts`): copia **solo condiciones y saludo**, nunca días, recorrido ni bienvenida | Se extiende solo cuando el origen es un playbook. |
| Plantillas de recorrido gratuito y de pago | recursos `src/main/resources/recorridos/gratuito.json` y `pagado.json` (`PlantillasRecorrido`), textos «de ejemplo» que el dueño revisa antes de publicar | Son lo único que se puede sembrar como playbook sin inventar texto. |
| Recorrido por campaña | `recorrido_flujo` (borrador + `version_vigente_id`), `recorrido_version` (definición JSON inmutable, huella), publicado al bot como `recorrido:<campana_id>`; editor `features/campanas/conversacion-bot/conversacion-bot.ts` | R4 lo amplía; no hay tablas nuevas de flujos. |
| Seguimiento a quien no responde | bot: `dominio/seguimiento_recorrido.py`, tabla `seguimiento_envio` (migración 033), origen `SEGUIMIENTO` en `politica.rechazar` y `calendario._CLASES` | Es el mecanismo de espera que se reutiliza. |
| Hechos del CRM que mueven el recorrido | `workers/recorridos.py` (`estado_por_hechos`: `INSCRIPCION`, `PAGO_CONFIRMADO`, `CHECKIN`) | Son los disparadores de inscripción y de pago. |

## Decisiones de diseño (se explican en `plan.md`)

- **D-01 · El enlace virtual vive en el día, no en la campaña.** La 037 decía «se amplía `campana`». Se verificó que el
  recordatorio no sabe de qué campaña es la persona (la inscripción no guarda campaña; el contexto trae los días del evento y
  un día puede ser de varias campañas), pero sí resuelve el **lugar de cada día** (`LugarDeDia`). Guardar el enlace en
  `dia_evento.enlace_virtual`, escrito desde el formulario de la campaña como la sede, evita una segunda fuente de verdad y
  hace que el recordatorio, el bot y la consola lean lo mismo. La consola lo sigue mostrando «en la campaña».
- **D-02 · Playbook = campaña modelo marcada.** Sin tabla de playbooks (A-05 y AC-16 de la 037): `campana.playbook` (tipo)
  marca la campaña modelo, que vive en un evento de fábrica archivado, así no sale en listas, KPIs, feed al bot ni se publica.
  El alta copia el modelo con `copiarDe`.
- **D-03 · Un playbook sin contenido no se ofrece.** Los ocho tipos del Encargo existen como valor, pero solo se ofrece el que
  tiene su campaña modelo con recorrido válido. Hoy son dos (gratuito y pagado, sembrados desde los recursos que ya trae el
  CRM). Los otros seis **no se inventan**: la consola los lista como «Sin contenido todavía» sin poder elegirlos.
- **D-04 · Los flujos viven dentro de la definición del recorrido.** Un bloque opcional `flujos` en el JSON de la definición,
  versionado e inmutable como el resto (huella, publicación, vuelta atrás). Sin el bloque, la definición, su huella y el
  comportamiento son exactamente los de hoy.
- **D-05 · La ejecución reutiliza `seguimiento_envio`.** Cada paso programado es una fila de esa tabla, con la columna nueva
  `flujo` (el seguimiento de la 036 sigue siendo `flujo = 'seguimiento'`). Mismos candados de la 036: una vez por paso
  (clave única), ventana de 24 h, calendario de contacto, pausa, baja.
- **D-06 · Los flujos nacen apagados.** Como el seguimiento de la 036: `activo = false` hasta que una persona lo encienda.
  Nada proactivo sin ese gesto (miedo a baneo, memoria del dueño).
- **D-07 · Acciones del flujo.** `ENVIAR_TEXTO` (variantes), `ENVIAR_PLANTILLA` (aprobada), `ENVIAR_PASO` (un paso del recorrido
  con sus botones), `ENVIAR_BIENVENIDA` (los pasos de bienvenida de la campaña, único lugar donde hay imagen, video y
  documento) y `MARCAR_ETAPA`. Con ellas el flujo hace «lo que ya hace el recorrido».
- **D-08 · Qué es «respondió».** La persona escribió algo (mensaje entrante) después de que el flujo empezó. Se evalúa cuando
  el paso de condición llega a su hora, no antes.

## Requisitos

### C5 · Variables de campaña

- **FR-01 Enlace de la sesión.** `dia_evento` gana `enlace_virtual` (texto, nulo). Se escribe desde la campaña
  (`DatosCampana.enlaceVirtual`, junto a sede, dirección y mapsUrl) y se devuelve en `Campana`/`DiaCampana`. Válido: `https://`,
  hasta 500 caracteres, sin espacios; vacío lo borra. Se pide solo si la modalidad es `VIRTUAL` o `MIXTA`; con `PRESENCIAL` se
  rechaza con el mensaje «Esta campaña es presencial: cambia la modalidad para poner un enlace».
- **FR-02 Un día compartido.** Si un día lo usan varias campañas, el enlace es del día (igual que su sede). Cambiarlo desde una
  campaña avisa «Este día también lo usan: <campañas>».
- **FR-03 Marcador `{{enlace}}`.** Entra en la lista cerrada de marcadores de las tres piezas (validador del CRM, bot y consola).
  En el bot se llena con el enlace del primer día de la campaña; sin enlace, el paso no se envía y se pasa a una persona (regla
  de siempre: nunca sale un marcador vacío). El validador dice «no tiene enlace de la sesión» y no deja publicar.
- **FR-04 Recordatorio con el enlace.** `ParametrosPlantilla.recordatorio` arma `{{4}}`: si el día tiene `enlace_virtual`,
  modalidad solo virtual → «la sesión en línea: <enlace>»; mixta → «<sede, dirección>, o en línea: <enlace>». Sin enlace, el
  parámetro es idéntico al de hoy, byte a byte. La plantilla de Meta no cambia. El valor se calcula **al enviar**, así que un
  cambio de enlace llega a todo recordatorio que aún no salió. Pasa por `limpio()` (sin saltos de línea).
- **FR-05 El feed lleva el enlace.** El lugar de cada día publicado al bot (`facts.dias[].lugar`) trae `enlace_virtual`; solo
  republica si cambió (el hash de lo que no tiene enlace no cambia).
- **FR-06 Cambiar el enlace con inscritos.** Es válido (no es 409 como cambiar fecha u hora): se audita con el campo cambiado y
  la consola dice «Los recordatorios que faltan por salir usarán este enlace».
- **FR-07 Resumen de variables.** La campaña muestra «Variables» con: fecha, lugar o enlace (según modalidad), precio, cupos,
  imágenes (flyer y bienvenida), grupo y frase de entrada; cada una «lista» o «falta», con un botón al lugar donde se edita. Es
  una vista; no guarda nada nuevo.
- **FR-08 Compatibilidad.** Una campaña sin enlace envía los mismos recordatorios, entradas y mensajes que antes.

### C4 · Playbooks de fábrica

- **FR-09 Marca de playbook.** `campana.playbook` (texto, nulo) con los ocho valores del Encargo: `EVENTO_GRATUITO`,
  `EVENTO_PAGADO`, `MASTERCLASS_VIRTUAL`, `RETIRO`, `CITA_UNO_A_UNO`, `VENTA_PRODUCTO`, `FIDELIZACION`, `REACTIVACION`. A lo
  sumo una campaña modelo por valor (índice único parcial).
- **FR-10 Sembrado de los dos que existen.** Al arrancar, el CRM crea (idempotente) el evento «Playbooks de fábrica» archivado y
  dos campañas modelo, `EVENTO_GRATUITO` y `EVENTO_PAGADO`, con acceso y recorrido tomados de `gratuito.json` y `pagado.json`. No
  toca ninguna campaña ni recorrido existente. Los textos son los de ejemplo que ya están en el repositorio: el dueño los
  revisa (no se escribe ninguno nuevo).
- **FR-11 Catálogo.** `GET /api/admin/playbooks` devuelve los ocho tipos con `tipo`, `nombre` (el del Encargo), `disponible`,
  `modeloId` y las `variables` que pide (calculadas del modelo: lugar o enlace según modalidad, precio si es de pago, y los
  marcadores que usa su recorrido). `disponible` es verdadero solo si el modelo existe y su recorrido pasa la validación de
  forma (no la de datos de campaña).
- **FR-12 Empezar desde un playbook.** En el alta (`/eventos/nuevo`), «Empezar desde un playbook» llena el formulario con las
  condiciones del modelo y pide solo sus variables. Al guardar, `copiarDe` es el id del modelo y el servidor, además de lo que
  copia hoy (condiciones y saludo), crea el **borrador del recorrido** copiado del modelo (`recorrido_flujo.tipo` y borrador). Los
  días, el evento y la marca son los que elige la persona.
- **FR-13 Sin programar.** La campaña nacida de un playbook queda como cualquier campaña nueva: sin ruta activa, sin envíos
  programados y sin recorrido publicado. Publicarlo es el gesto de siempre (con su validador y su motivo). La consola muestra
  «Faltan: …» con las variables sin llenar.
- **FR-14 Copiar y editar.** El playbook se **copia** (cada campaña lleva su propio borrador; cambiar el modelo después no
  cambia campañas ya creadas) y se **edita** desde `Playbooks` en la consola, abriendo el editor «Conversación del bot» del
  modelo, tras un aviso «Estás editando el playbook de fábrica: las campañas nuevas saldrán con este cambio».
- **FR-15 No se mezcla con lo real.** Una campaña modelo no se publica, no recibe landings ni inscripciones, no entra a listas,
  KPIs, enlaces ni al feed del bot. Publicarla es 409 `campana_de_fabrica`.
- **FR-16 Sin contenido, no se ofrece.** Pedir una campaña desde un playbook con `disponible = false` es 409
  `playbook_sin_contenido` y no crea nada. La consola lista esos tipos aparte como «Sin contenido todavía».
- **FR-17 Compatibilidad.** «Copiar de una campaña anterior» (origen sin `playbook`) sigue copiando solo condiciones y saludo.
  La auditoría `ALTA_COMBINADA` agrega `"playbook":"<tipo>"` solo cuando lo hay.

### R4 · Motor de flujos (alcance acotado de la 037)

- **FR-18 Definición.** La definición del recorrido admite `flujos` (máximo 5), cada uno con `id`, `nombre` (hasta 60),
  `activo` (falso por defecto), `disparador` y `pasos` (máximo 10, contando los de las ramas).
- **FR-19 Disparadores (tres).** `FRASE_ENTRADA` (la persona abrió el recorrido con la frase de entrada de la campaña),
  `INSCRIPCION_CONFIRMADA` (hecho `INSCRIPCION` del CRM; solo en recorridos gratuitos) y `PAGO_CONFIRMADO` (hecho del CRM; solo
  en recorridos de pago). Cada hecho dispara cada flujo una sola vez por persona (la clave única de FR-23 lo garantiza).
- **FR-20 Pasos.** `ESPERAR` (`minutos` de 15 a 10 080, que la consola muestra en minutos, horas o días), `CONDICION`
  (`RESPONDIO` con rama `si` y rama `no`, cada una una lista de acciones y esperas, sin otra condición dentro) y las acciones de D-07.
  El tiempo total acumulado del flujo no pasa de 14 días.
- **FR-21 Marcadores y datos.** Los textos usan `{nombre}` y los marcadores cerrados de FR-03, con la misma regla que el
  seguimiento: sin dato, el paso queda omitido con su motivo; nunca sale un marcador crudo.
- **FR-22 Validación.** El validador del CRM y el contrato del bot rechazan: flujo sin pasos, esperas fuera de rango, condición
  dentro de condición, disparador que no corresponde al tipo del recorrido, plantilla no aprobada, `ENVIAR_PASO` a un paso que no
  existe, `ENVIAR_BIENVENIDA` sin bienvenida en la campaña, etapa inexistente y total mayor de 14 días. Dice qué y dónde, en llano.
- **FR-23 Ejecución.** Al ocurrir el disparador, el bot inserta los pasos del flujo en `seguimiento_envio` (con `flujo`), de modo
  que dos workers o un reinicio no los repitan. Una espera suma su tiempo al paso siguiente; al llegar a una condición se
  evalúa «respondió» (mensaje entrante posterior al arranque del flujo) y se programa solo la rama elegida.
- **FR-24 Reglas que se respetan en cada envío** (las de la 036, no se reescriben): texto solo dentro de las 24 h
  (si no, queda `OMITIDO` con `ventana_cerrada`; la plantilla sí sale), horario de contacto y topes del calendario (el paso se
  reprograma con la fecha que da `calendario.py`), bot pausado y número no activo, baja (cancela todo), y atención humana. Un flujo
  tiene su propio origen `FLUJO` en la política (servicio dentro de la ventana, campaña para plantilla).
- **FR-25 La respuesta no cancela el flujo.** A diferencia del seguimiento, que la persona responda no lo detiene (para eso es
  la condición). Sí lo cancelan la baja, el cierre del recorrido y el pase a una persona.
- **FR-26 Registro.** Cada paso queda con su estado (`PENDIENTE`, `ENVIADO`, `CANCELADO`, `OMITIDO`) y su motivo. El CRM los
  muestra por flujo («Ejecuciones»: persona, paso, estado, motivo, hora), sin teléfonos completos.
- **FR-27 Flujo de prueba desde el panel.** En el editor, «Probar» tiene dos modos: **Simular** (el bot calcula, con una persona
  imaginaria y sin enviar nada, qué haría paso a paso, con las dos ramas de cada condición y los motivos de omisión) y
  **Ejecutar con una persona del recorrido** (la persona la elige el equipo entre las que ya tienen recorrido en esa campaña, con
  una confirmación «Se le enviará de verdad»; solo si el flujo está activo; deja el mismo registro de FR-26).
- **FR-28 Editor.** «Conversación del bot» gana la sección **Automatizaciones**: crear un flujo, elegir disparador, agregar
  pasos (espera, condición con sus dos ramas, acciones), encender y apagar, y ver sus ejecuciones. Lista de pasos, sin lienzo.
- **FR-29 Publicación.** Los flujos viajan en la versión publicada del recorrido (feed `recorrido:<id>`), con su huella. Un
  recorrido sin `flujos` produce el mismo JSON y la misma huella que hoy.
- **FR-30 Fuera de esta entrega.** Condiciones «es cliente» y «temperatura» (esperan Q-R4a/Q-R4b), ramas libres, bucles, variables
  entre pasos, llamadas a otros sistemas y lienzo de nodos.

## Casos de evento gratuito y de pago (AC-13 de la 037)

| Caso | Evento gratuito | Evento de pago |
|---|---|---|
| C4 desde playbook | Alta desde `EVENTO_GRATUITO` llenando fecha, lugar, cupos y frase: nace con su borrador de recorrido y «Faltan» vacío; no se programó nada | Alta desde `EVENTO_PAGADO` llenando además precio y cobro: ídem, con el paso de pago |
| C5 enlace | Masterclass gratuita virtual: el recordatorio dice el enlace A; se cambia a B y el recordatorio que aún no salió dice B | Masterclass de pago virtual: ídem, tras confirmarse el pago |
| R4 flujo | `INSCRIPCION_CONFIRMADA` → esperar 15 min → si respondió: texto «gracias»; si no: plantilla de recordatorio | `PAGO_CONFIRMADO` → esperar → condición → texto con `{{enlace}}` o `{{grupo}}` |
| No romper | Inscripción desde landing, QR, check-in y recordatorios del evento gratuito sin diferencias | Ídem, más orden de pago y confirmación |

## Compatibilidad (nada de lo cargado cambia)

- Las migraciones solo **agregan** columnas, un índice y un valor de texto; ningún dato existente se reescribe.
- Campañas, bienvenidas, recorridos publicados, textos, botones y seguimientos cargados por el equipo quedan iguales: sin
  `flujos` ni `enlace_virtual` la definición, la huella, los parámetros de la plantilla y el feed son idénticos (AC-15 de la 037).
- Una campaña con «Valeria» escrito a mano no se toca (A-02).
- El seguimiento de la 036 conserva sus filas (`flujo = 'seguimiento'` por defecto) y su comportamiento.
- Despliegue: bot (migración 036 y contrato que acepta `flujos`, `{{enlace}}`) → CRM (V69) → consola. Un bot nuevo con un CRM
  viejo no ve cambios; un CRM nuevo con un bot viejo rechazaría publicar `flujos`, por eso va después.
- Revertir es seguro: las columnas nuevas aceptan nulos y un flujo apagado no corre.

## Preguntas para Kelin

Ya enviadas y pendientes (de la 037): **Q4** y **Q5** (textos de cada playbook y cuál quieres ver primero; se preguntó también
por el documento «Sales Machine RENASER»). Sin ellas, esta entrega entrega el **mecanismo completo** y los dos playbooks que ya
existen; los seis restantes se agregan cuando lleguen los textos, sin tocar código (se siembran como campañas modelo).

Nuevas, solo lo que el Encargo no dice:
- **Q-C5.** Para la masterclass virtual: ¿el enlace (Zoom, Meet u otro) es **uno por campaña** o uno por día/sesión? Hoy es uno
  por día, que en una masterclass de un solo día es lo mismo.
- **Q-C4.** ¿La campaña nacida de un playbook debe quedar lista para publicar al llenar las variables (un clic) o pasa siempre
  por revisión de Ricardo antes de publicar? Hoy se publica con el gesto de siempre.
- **Q-R4a.** Condición **«es cliente»** (C8): depende de tu respuesta a Q8 (qué es «cliente que ya compró»). Queda fuera hasta entonces.
- **Q-R4b.** Condición **«temperatura»**: ¿se evalúa con la temperatura que ya calcula el CRM (caliente/tibio/frío por puntaje) o con
  otra definición? Queda fuera hasta entonces.
- **Q-R4c.** Los flujos proactivos tras una inscripción o un pago: ¿quieres que salgan solo dentro de las 24 h (texto) y con
  plantilla aprobada fuera de ellas, como el seguimiento? Es lo que hace hoy el bot; si quieres otro tiempo, dilo.
- **Q-R4d.** ¿Qué número o persona de tu equipo usamos para «Ejecutar con una persona del recorrido» en producción? En ensayo es
  un canal falso.

(Q12 de la 037, aceptar el alcance acotado del motor, sigue abierta; esta spec asume que sí.)

## Fuera de alcance

- Los textos de los seis playbooks nuevos, y su recorrido (esperan Q4/Q5). Cita uno a uno depende además de la agenda (C7).
- Condiciones «es cliente» y «temperatura»; ramas libres, bucles, variables entre pasos, llamadas a otros sistemas, lienzo.
- Biblioteca de material (C6), agendas (C7), historial por persona (C8), entrada por frase y etapas (entrega 1), marcas y
  números (entrega 2), seguimiento (036).
- Copiar a una campaña nueva los archivos de la bienvenida del modelo (los modelos sembrados no tienen bienvenida).
- Cambios a landings, flyers, QR y check-in, `landing-service/`, postulantes.

## Criterios de aceptación

- **AC-01** Las tres pruebas literales (C5, C4, R4) pasan en el entorno de ensayo (escenario E2E `variables-playbooks-flujos`).
- **AC-02** Evento gratuito y evento de pago en cada prueba (tabla de arriba).
- **AC-03** Una campaña, un recorrido o un seguimiento existentes quedan idénticos tras las migraciones (`huella` del recorrido
  vigente sin cambios; parámetros de `recordatorio_evento` sin cambios sin enlace).
- **AC-04** El enlace cambiado llega a un recordatorio **programado antes del cambio** y todavía no enviado.
- **AC-05** Un playbook sin contenido no se puede elegir ni crear (409) y no crea nada.
- **AC-06** Un flujo no envía dos veces el mismo paso (reinicio y dos workers), no escribe fuera de las 24 h (texto), no sale fuera
  del horario ni de los topes, no sale con el bot pausado ni a quien pidió la baja.
- **AC-07** Ningún texto de playbook nuevo, nombre, número, imagen, precio ni enlace de marca queda escrito en el código (AC-17
  de la 037); los textos sembrados son los recursos que ya existían.
- **AC-08** Un video de máximo 2 minutos por requisito (C5, C4, R4) con su prueba pasando (AC-14 de la 037).
- **AC-09** `scripts/verificar.sh` en 0 y las pruebas de no romper (inscripción desde landing, QR, check-in, recordatorios), en
  evento gratuito y de pago.
