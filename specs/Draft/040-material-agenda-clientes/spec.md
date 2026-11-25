# C6 · C7 · C8 · Material, agenda y clientes (Sprint 1, entrega 4)

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario puede habilitar la versión revisada
mediante `/harness ready <ruta-spec>` y la confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

Rama: `040-material-agenda-clientes` (creada desde `039-variables-playbooks-flujos`, que incluye 037, 038 y `main`).
Es la **entrega 4** (la última) de la spec 037 («Orden de construcción»); la 037 sigue siendo la fuente del comportamiento y esta
spec lo baja a requisitos verificables.

## Objetivo

Que cada marca tenga su **biblioteca de material** y el bot envíe la pieza que la persona pide (C6); que un lead **agende una cita
uno a uno** en un horario libre y reciba confirmación, recordatorios y preparación (C7); y que una persona tenga **un solo historial
por marca** aunque escriba a varios números, y que un **cliente** sea tratado como cliente y no como lead nuevo (C8).

Regla del dueño (A-01 de la 037): **manda el Encargo**. Lo que el Encargo no dice no se inventa. Kelin todavía no responde Q7, Q8 ni
Q9; por eso **todo lo que depende de ellas es configurable desde el panel** y se elige el valor más chico que no cambie nada de lo que
ya funciona. Cada valor provisional queda en «Preguntas para Kelin» y se corrige sin tocar código.

## Pruebas del Encargo (literales)

| ID | Prueba de aceptación |
|---|---|
| C6 | El agente envía la ficha de un lote cuando el lead la pide |
| C7 | Un lead elige un horario libre, recibe confirmación, recordatorio 24 h y 1 h antes y contenido de preparación; si falta, recibe opción de reagendar |
| C8 | Un cliente del programa que escribe al número de eventos es tratado como cliente, no como lead nuevo |

«El agente» de C6 es, en este sprint, el bot con una regla simple (palabra clave); el agente con IA es del Sprint 2 (R10–R14).

## Lo que ya existe (verificado en el código de esta rama)

| Qué | Dónde vive hoy | Consecuencia |
|---|---|---|
| Marca y sus números | `marca` y `cuenta_marca` (V58, `cuenta_id` → marca); el bot lo recibe en la publicación `marca:<id>` (`PublicacionesConversacion.marcas()`, `facts.cuentas`, `voz`, cerebro) y la deja en `turno["marca"]` (`workers/cola.py`) | La biblioteca, las agendas y el texto de cliente viajan como más `facts` de esa publicación: no hay otro canal. |
| Almacén de archivos | puerto `shared/ports/AlmacenDeArchivos` (spec 038), implementado por disco y S3; claves nuevas en cada subida; `LogoDeMarca` es el molde (guarda primero el archivo, luego la base) | La biblioteca guarda sus archivos aquí. |
| Reglas de tipo y tamaño | `shared/ArchivosPermitidos`; bienvenida (`PasoBienvenida.Tipo`): imagen 5 MB (jpeg, png), video 16 MB (mp4, 3gpp), documento 100 MB (pdf); notas de voz del asistente: audio ≤ 16 MB (ogg, mpeg, mp4, aac, amr) | Son los **topes de WhatsApp** y los defaults de la biblioteca. |
| Envío de medios | CRM: `MedioPorEnlace` (imagen, video, documento) con enlace firmado de `EnlacesFirmados` (vence; se pide justo antes de enviar). Bot: `MedioEnlace` / `ContenidoMedio` (`image`, `video`, `document`), `meta.py` arma `{kind: {link, caption, filename}}` | **Falta `audio`** en ambos lados (WhatsApp lo admite por enlace, sin pie). Es el único medio que se amplía. |
| Quién arma el envío de un turno | `Propuesta` del bot solo lleva texto; los envíos con contenido propio los encola el dominio (ejemplo: `seguimiento_recorrido._encolar` → `emitir`) pasando por `politica.rechazar` y `calendario` | El material se encola como un envío aparte, con la misma política. |
| Cola, política y calendario del bot | `POST /v1/envios`; `politica.rechazar` (baja, pausa, atención humana, ventana de 24 h, plantilla aprobada, finalidad); `calendario._CLASES` (`AGENDA` = transaccional; horario de contacto y topes de Ajustes) | Confirmación, recordatorios y reagendar salen por aquí con el origen `AGENDA` (finalidad `TRAMITE`). Fuera de 24 h solo con plantilla aprobada. |
| Plantillas con botón de respuesta rápida | `PeticionEnvio.botonesRapidos` (payload que vuelve al tocarlo, spec 021) | El botón «Reagendar» usa este mecanismo. |
| Etapa «Cita» | `oportunidad_etapa` (V14, V67): una fila por teléfono **y evento**; `EtapasManuales.marcar(telefono, eventoId, etapa, …)`; marcar una reemplaza a la otra | Al agendar se marca `CITA`; por eso la agenda puede ligarse a un evento (FR-27). |
| Persona = teléfono | `ContactosService`/`IndiceContactos` (id público = UUID v3 del teléfono E.164). `IndiceContactos.construir()` **se queda con una sola conversación por teléfono** (`(a, b) -> a`) | Con varios números de la marca la ficha pierde conversaciones: FR-45. |
| Historial y mensajes | El bot es la autoridad (`GET /v1/conversaciones`, `/v1/conversaciones/{id}/mensajes`, una conversación por cuenta e identidad); el CRM solo hace de proxy (`BandejaConversacion`) | El historial único se arma en el bot por teléfono y cuentas de la marca. |
| Hechos por teléfono desde el CRM | El bot pregunta al CRM con identidad resuelta (`resolver_identidad` + `registros`/`asistencias`) | No sirve para «¿es cliente?» en cada turno: se empuja una copia al bot (FR-39). |
| Excel | `fastexcel` (solo escribe) | Leer `.xlsx` necesita `fastexcel-reader`: FR-41. |

## Decisiones de diseño (se explican en `plan.md`)

- **D-01 · La biblioteca es de la marca y viaja en la publicación `marca:<id>`.** El bot no consulta al CRM para saber qué hay;
  sí le pide el **enlace firmado** (vence en 15 min) justo antes de enviar. Los bytes nunca pasan por el bot.
- **D-02 · Palabra clave = regla del Encargo.** Cada pieza trae sus palabras clave (y etiquetas). El bot compara el mensaje
  (sin tildes ni mayúsculas, por palabra completa). Sin coincidencia no hace nada: el flujo sigue como hoy.
- **D-03 · La agenda es propia del CRM.** Lo más simple que cumple la prueba literal: horario semanal por agenda, duración,
  enlace de videollamada fijo por agenda y un responsable (texto). Google Calendar queda como pregunta (Q7), sin código.
- **D-04 · Los avisos de la cita salen por la cola del bot.** El CRM dueño de la cita programa sus avisos y los entrega con
  `POST /v1/envios` (origen `AGENDA`). Así rigen la baja, la ventana de 24 h, el horario de contacto, los topes y las plantillas
  aprobadas sin duplicar reglas. **No** se usa `envio_programado` (está atada a la inscripción de un asistente).
- **D-05 · «Cliente» es una marca puesta por una persona.** Tabla `cliente_marca` por marca y teléfono, con programa y fecha;
  se llena **a mano en la ficha o importando una lista**. **No hay regla automática** (ni «pagó VIP», ni «pagó una entrada»):
  decidirla es Q8. La etapa `CLIENTE` por evento (V67) sigue siendo otra cosa y no se toca.
- **D-06 · Una persona, un historial por marca.** La persona sigue siendo el teléfono; el historial de la marca junta, ordenado por
  hora, los mensajes de **todas las conversaciones de los números de esa marca**. Otra marca queda en otro bloque. Las
  conversaciones del bot no se fusionan (siguen una por número): se **muestran** juntas.

## Requisitos funcionales

### C6 · Biblioteca de material por marca

- **FR-01 Piezas.** Cada pieza es de una marca y tiene: nombre (1–120), descripción corta (0–300; es lo que verá el agente del Sprint 2),
  tipo (`IMAGEN`, `VIDEO`, `AUDIO`, `PDF`, `ENLACE`), palabras clave (0–20, de 2 a 40 caracteres) y estado activa/inactiva.
  Un `ENLACE` guarda una URL `https` (≤ 500) y ningún archivo; los demás guardan un archivo y ninguna URL.
- **FR-02 Formatos y tamaños.** Imagen `image/jpeg` y `image/png`; video `video/mp4` y `video/3gpp`; audio `audio/ogg`, `audio/mpeg`,
  `audio/mp4`, `audio/aac`, `audio/amr`; PDF `application/pdf`. Tope por tipo = **configurable por marca hacia abajo** con estos
  máximos de WhatsApp como techo y como valor inicial: imagen 5 MB, audio 16 MB, video 16 MB, PDF 100 MB. Una subida que no cumple
  responde `400 archivo_invalido` con el motivo en llano y no guarda nada. El panel no deja subir el tope por encima del techo (422).
- **FR-03 Almacén.** El archivo se guarda primero en `AlmacenDeArchivos` con clave nueva (`marcas/<marca>/material/<uuid>-<nombre>`);
  si el almacén falla (`502`) la base no se toca. Reemplazar un archivo guarda otro con clave nueva; el anterior queda (como el logo).
- **FR-04 Alta, edición, vista previa, desactivar.** Se puede crear, editar nombre, descripción, palabras y archivo, ver el archivo
  y desactivar/reactivar. No hay borrado físico (un envío ya hecho puede apuntar a la pieza). Una marca archivada no admite cambios (409).
- **FR-05 Búsqueda.** La lista se filtra por tipo, estado y texto (nombre, descripción, palabras).
- **FR-06 Auditoría.** Alta, cambio de archivo, desactivación y cambio de topes quedan en la auditoría con el actor.
- **FR-07 Llega al bot.** La publicación `marca:<id>` suma `facts.material`: `[{id, tipo, nombre, descripcion, palabras, mime, bytes}]`
  de las piezas **activas**, sin enlaces ni claves de almacén. Desactivar una pieza la retira en la siguiente revisión (≤ 60 s).
  Una marca sin piezas publica lo mismo que hoy (sin el campo): el hash no cambia.
- **FR-08 Enlace firmado a pedido.** `GET /api/integraciones/conversacion/v1/material/{id}/enlace?account_id=` entrega
  `{enlace, vence_en, kind, mime, nombre}` solo si la pieza está activa y la cuenta pertenece a la **misma marca** (`cuenta_marca`);
  si no, `404`. Un `ENLACE` devuelve su URL sin firmar. Vence a los 15 minutos.
- **FR-09 El bot envía lo pedido.** Con un mensaje de texto que contiene la palabra clave de **una** pieza activa de la marca del
  número, el bot envía esa pieza: imagen, video o PDF como medio por enlace con el nombre como pie o nombre de archivo; audio sin
  pie; `ENLACE` como texto con la URL. Antes dice una línea fija, configurable por marca (por defecto neutra, sin nombre de marca).
- **FR-10 Varias coincidencias.** Si coinciden de 2 a 10 piezas, el bot manda una lista para elegir (título = nombre, ≤ 24 caracteres) y
  envía la elegida; más de 10, las 10 mejores por número de palabras acertadas y luego por nombre. Elegir una fila ya mostrada no
  vuelve a buscar.
- **FR-11 Solo la marca del número.** Nunca se envía material de otra marca, inactivo ni de un número sin marca. Un número sin
  biblioteca **no cambia en nada**: el turno sigue por donde seguía.
- **FR-12 Reglas de envío.** El material es una respuesta a lo que la persona pidió: sale con origen `RESPUESTA`, dentro de la
  ventana de 24 h, y pasa por baja, pausa, atención humana y tope por hora. Una conversación en atención humana no recibe material
  del bot. Si el envío es rechazado, el bot lo anota con su motivo y no insiste.
- **FR-13 Prioridad.** Una frase de entrada de campaña, un código, un botón de recorrido abierto y un pago en curso siguen ganando
  sobre el material. El material va **después** de ellos y **antes** de la captación, el menú y la IA libre.
- **FR-14 Audio.** `MedioEnlace.kind` admite `audio` (CRM `MedioPorEnlace.Tipo.AUDIO`, bot `ContenidoMedio`, `meta.py` y `ycloud.py`);
  un `audio` con `filename` o con pie es inválido. Lo ya enviado de imagen, video y documento no cambia.

### C7 · Agendas de citas uno a uno

- **FR-15 Agenda.** Una agenda es de una marca y tiene: nombre (1–80), responsable (texto 1–80), duración de la cita (5–480 min),
  enlace de videollamada fijo (`https`, ≤ 500; vacío = la cita no lleva enlace), número de WhatsApp por el que escribe (uno de los
  de su marca; sin número la agenda no se ofrece), zona horaria (por defecto `America/Lima`), anticipación mínima en horas
  (por defecto 0), días hacia adelante que se ofrecen (por defecto 14), frases con que se pide una cita (0–20) y estado
  activa/archivada.
- **FR-16 Horarios disponibles.** Cada agenda tiene tramos semanales `(día de la semana, desde, hasta)`; la agenda ofrece horarios
  cada «duración» minutos dentro de cada tramo. Se pueden agregar **bloqueos** (un rango con motivo) que quitan horarios. Un horario
  deja de estar libre si hay una cita `AGENDADA` que lo ocupa, si cae en un bloqueo, si queda antes de la anticipación mínima o
  más allá de los días ofrecidos.
- **FR-17 Disponibilidad.** `GET …/disponibilidad` y la ruta del bot devuelven los horarios libres con hora local y hora UTC, en orden,
  paginados; sin tramos devuelven lista vacía (no error).
- **FR-18 Agendar sin choques.** Agendar un horario libre crea la cita `AGENDADA`; dos pedidos a la vez por el mismo horario: uno
  gana y el otro recibe `409 horario_ocupado`. Reintentar con la misma `Idempotency-Key` devuelve la misma cita. Un horario que no
  existe en la grilla o ya pasó es `422 horario_invalido`.
- **FR-19 Una cita por persona y agenda.** Si la persona ya tiene una cita `AGENDADA` futura en esa agenda, agendar otra responde
  `409 ya_tiene_cita` con la existente (la salida es reagendar).
- **FR-20 Quién agenda.** El lead lo hace por chat (FR-24) y una persona del equipo lo hace desde la ficha o la agenda (teléfono,
  nombre, horario). El origen queda en la cita (`BOT` o `PANEL`).
- **FR-21 Confirmación.** Al agendar sale la confirmación con: nombre, fecha y hora local, responsable, duración y enlace. Por chat
  (ventana abierta) sale como texto de la agenda; desde el panel sale como plantilla.
- **FR-22 Recordatorios 24 h y 1 h.** Se programan dos avisos: 24 h y 1 h antes del inicio (los minutos son editables por agenda, con
  esos valores por defecto). Salen como **plantilla aprobada** (no se sabe si la ventana está abierta). Un aviso cuyo momento ya pasó
  al agendar no se programa (queda `CANCELADO no_aplica`); uno que el bot difiere más allá del inicio de la cita se omite
  (`OMITIDO vencido`).
- **FR-23 Preparación.** La agenda guarda un texto de preparación (≤ 1000, editable). Sale **una vez** por cita: por defecto justo
  después de la confirmación; editable a «N minutos antes». Sin texto de preparación no se envía nada.
- **FR-24 Pedir cita por chat.** Si el mensaje contiene una frase de una agenda activa de la marca del número, el bot muestra los
  próximos horarios libres como lista (hasta 9 horarios y una fila «Ver más fechas»), la persona elige y el bot agenda. Con una
  elección que ya no está libre (`409`) muestra la lista actualizada. Sin horarios libres lo dice y deriva a una persona.
- **FR-25 Reagendar.** Las plantillas de confirmación y de recordatorios llevan el botón «Reagendar» (payload `CITA_REAGENDAR:<cita>`).
  Al tocarlo el bot muestra los horarios libres y la elección reagenda: la cita vieja pasa a `REAGENDADA`, nace la nueva con sus
  avisos, y los avisos pendientes de la vieja quedan `CANCELADO`. Reagendar a un horario ocupado es `409`.
- **FR-26 Si falta.** El responsable marca «No asistió» (o «Asistió») en la agenda del panel. «No asistió» envía **una vez** el
  mensaje de reagendar (plantilla con el botón «Reagendar»). Nada lo marca solo (ver Q-C7e).
- **FR-27 Etapa «Cita».** Si la agenda está ligada a un evento, al agendar se marca la etapa `CITA` de la persona en ese evento
  (`EtapasManuales.marcar`), sin pisar una etapa `CLIENTE` ya puesta ni una `PERDIDO` puesta a mano después de la cita. Sin evento
  ligado no se marca nada y la cita lo dice en su detalle. Cancelar o reagendar no devuelve la etapa.
- **FR-28 Cancelar y bloquear.** El equipo puede cancelar una cita (los avisos pendientes quedan `CANCELADO`; no se avisa a la persona
  salvo que lo pida con una casilla, que envía el mensaje de reagendar). Archivar una agenda no borra sus citas.
- **FR-29 Plantillas por agenda.** La agenda guarda el **nombre de la plantilla Meta** de cada aviso (confirmación, recordatorio
  largo, recordatorio corto, preparación, reagendar) y el texto libre de la confirmación y de reagendar. Una agenda **no se puede
  activar** si falta alguna plantilla o si no está `APROBADA` en la cuenta de la agenda; el panel dice cuál (FR-31). Las variables
  de las plantillas son fijas: `{{1}}` nombre, `{{2}}` fecha y hora local, `{{3}}` responsable, `{{4}}` enlace.
- **FR-30 Reglas de envío.** Los avisos salen con origen `AGENDA`: pasan por baja, pausa, horario de contacto y topes de Ajustes,
  y por la política de plantillas del bot. Un aviso rechazado queda `OMITIDO` con el motivo del bot y se ve en la cita.
- **FR-31 Qué plantillas faltan.** `GET …/agendas/{id}/plantillas` lista las cinco necesarias, su estado en el número de la agenda y,
  si no existen, el texto sugerido para crearlas desde «Plantillas» (las plantillas de Meta se crean y aprueban después; nada de esto
  bloquea guardar la agenda).
- **FR-32 Zona horaria.** Todo se calcula en la zona de la agenda; se guarda en UTC. Las horas en los mensajes salen en esa zona.
- **FR-33 Lectura.** El panel muestra por agenda las citas por día con estado, origen, avisos con su estado y motivo, y la ficha de la
  persona muestra sus citas.

### C8 · Un historial por persona y clientes

- **FR-34 Marca «Cliente».** Una persona puede tener la marca «Cliente» **por marca**, con uno o más programas: programa (1–120,
  texto libre), fecha de compra (opcional, no futura), nota (≤ 200), quién y cuándo la puso, y origen (`MANUAL` o `IMPORTACION`).
  Repetir persona, marca y programa actualiza esa fila.
- **FR-35 Ponerla y quitarla a mano.** En la ficha de la persona, por cada marca, se agrega, edita y quita. Quitarla la deja
  como lead (no borra nada más). Todo queda auditado.
- **FR-36 Importar una lista.** Se sube un CSV (UTF-8, separador `,` o `;`) o un `.xlsx` con columnas `telefono` (obligatoria),
  `programa` (obligatoria), `fecha` (opcional) y `nombre` (opcional). Primero se **simula** (`simular=true`) y devuelve el informe
  sin escribir: altas, actualizaciones, duplicadas en el archivo, rechazadas con número de fila y motivo (teléfono inválido, falta
  programa, fecha mal escrita). Confirmar escribe lo válido; el informe se conserva solo en la respuesta. Hasta 5 000 filas; más es 422.
- **FR-37 Teléfonos.** Los teléfonos se normalizan como en todo el CRM (`Telefonos`); uno que no se puede normalizar se rechaza, no se
  adivina. La importación **no** crea contactos ni conversaciones, y **no** reactiva a quien pidió la baja: su marca se guarda pero
  la supresión sigue mandando (FR-43).
- **FR-38 Sin regla automática.** Ningún pago, inscripción ni asistencia marca «Cliente». (Q8.)
- **FR-39 El bot lo sabe.** El CRM empuja al bot, por cada número de la marca, las altas y bajas de clientes
  (`POST /v1/clientes/aplicar`, idempotente) y reconcilia la lista completa de un número cuando se le asigna o quita a la marca
  (`POST /v1/clientes/reconciliar`) y al arrancar. El bot guarda solo `(número, teléfono, programa, fecha)`. Si el CRM no puede
  empujar, el cambio queda pendiente y se reintenta; mientras tanto el bot trata a esa persona con lo último que sabe.
- **FR-40 Texto para el cliente.** La marca guarda un **mensaje para clientes** (0–600, con `{nombre}`, `{programa}` y `{asistente}`).
  Sin texto, el bot usa uno **neutro** de código, sin nombre de marca ni oferta: reconoce a la persona, dice que ya es parte de la
  comunidad y la deja escribir su consulta o pedir una persona.
- **FR-41 El bot lo trata como cliente.** Si el teléfono es cliente de la marca del número, el bot **no** le da la bienvenida de lead
  nuevo: ni el saludo de menú con «Próximos eventos / Inscribirme», ni la captación (nombre → ciudad → grupo), ni la bienvenida
  genérica de la cuenta. Le manda el mensaje para clientes **una vez por ventana de 24 h** y atiende su consulta con la guía y el
  cerebro de la marca; lo que no sabe lo deriva a una persona.
- **FR-42 Lo que el cliente sí puede hacer.** Una frase de entrada de campaña, un código, un botón o un pedido de material o de cita
  funcionan igual que para cualquiera (FR-13). El tratamiento de cliente solo reemplaza lo que sería de «lead nuevo». (Q-C8c.)
- **FR-43 Prioridades.** La baja y la supresión mandan sobre todo; un cliente en atención humana sigue en atención humana.
- **FR-44 Alcance por marca.** Ser cliente de una marca no lo hace cliente de otra: un número de otra marca lo trata como lead.
- **FR-45 Historial único.** La ficha de la persona muestra, por marca, **un solo historial**: los mensajes de todas las conversaciones
  de los números de esa marca, ordenados por hora, cada uno rotulado con el número (nombre del número y últimos 3 dígitos). El bot
  expone `GET /v1/historial?interlocutor&cuentas=…` (paginado) y el CRM lo sirve en `GET /api/admin/contactos/{id}/historial?marca=`.
  La lista de conversaciones sigue una por número; no se fusiona nada en el bot.
- **FR-46 Contexto compartido.** El bot ofrece `Historial.de_persona(ambito, interlocutor, cuentas)` para que el agente del Sprint 2
  lea lo ya dicho en otro número de la marca; hoy solo lo usa la ficha.
- **FR-47 Ficha.** La ficha muestra la insignia «Cliente · <programa>» por marca, el bloque de citas (FR-33) y el historial único.

### Transversales

- **FR-48 Nada de lo cargado cambia (AC-15).** Bienvenidas, recorridos, textos y botones existentes quedan iguales; las migraciones solo
  agregan; la huella de los recorridos no cambia.
- **FR-49 Un número sin biblioteca, sin agenda y sin clientes se comporta exactamente igual** que antes de esta entrega, en el bot y
  en el CRM (feed idéntico, mismos mensajes).
- **FR-50 Nada de marca en el código (AC-17).** Ningún nombre, número, texto de marca, enlace ni nombre de plantilla queda escrito en el
  código; los textos neutros de código no nombran marcas.
- **FR-51 Sin tablas equivalentes (AC-16).** No se crea otra tabla de marcas, números, etapas, plantillas ni envíos. Las nuevas son
  contenido: `material`, `biblioteca_ajuste`, `agenda`, `agenda_tramo`, `agenda_bloqueo`, `cita`, `cita_aviso`, `cliente_marca` (CRM) y
  `cliente_cuenta` (bot, copia de lectura).
- **FR-52 Privacidad.** Los teléfonos no viajan en URLs ni en la publicación al bot; en listas del panel salen enmascarados salvo en la
  ficha. El informe de importación no repite teléfonos completos de las filas rechazadas.
- **FR-53 Confiabilidad.** Reintentos idempotentes en agendar, reagendar, push de clientes y avisos; reinicios no duplican envíos.
- **FR-54 Accesibilidad y español de Perú** en toda la consola nueva.

## Casos de la entrega (evento gratuito y de pago, AC-13)

| Caso | Evento gratuito | Evento de pago |
|---|---|---|
| C6 | La persona escribe «ficha» y recibe el PDF de la marca | Igual, tras haber pagado por chat: el material no interfiere con el cobro; escribir «ficha» en pleno cobro sigue el cobro (FR-13) |
| C7 | Agenda ligada al evento gratuito: agenda, confirmación, 24 h, 1 h, preparación, falta y reagenda; etapa Cita | Agenda ligada al evento de pago: la persona ya con pago confirmado agenda y recibe lo mismo; la etapa Cita no pisa a un `CLIENTE` |
| C8 | Cliente de la marca escribe al número de eventos con campaña gratuita: trato de cliente; un lead sigue igual | Ídem con campaña de pago: el cliente no recibe captación; si escribe la frase VIP entra a su recorrido |

## Criterios de aceptación

Las tres pruebas literales en el entorno de pruebas, más:

- **AC-01** Un lead pide la ficha, la recibe y el envío queda registrado; el mismo número sin biblioteca no cambia (FR-09, FR-11, FR-49).
- **AC-02** Un lead agenda un horario libre y recibe confirmación; el reloj controlado dispara 24 h, 1 h y preparación como plantillas con
  los parámetros correctos; «No asistió» manda la opción de reagendar y reagendar deja la cita vieja `REAGENDADA` (FR-18 a FR-26).
- **AC-03** Dos personas piden el mismo horario a la vez: una sola agenda (FR-18).
- **AC-04** Un cliente marcado escribe al número de eventos y no recibe menú ni captación; su texto de cliente sale una vez por ventana
  (FR-41); un lead de la misma marca recibe lo de siempre.
- **AC-05** Una persona que escribe a dos números de la misma marca ve un solo historial; un número de otra marca queda aparte (FR-45).
- **AC-06** Importar una lista de prueba con filas válidas, duplicadas y erróneas informa cada caso y no escribe en la simulación (FR-36).
- **AC-07** Nada de lo cargado cambia: feed `marca:<id>` sin campos nuevos tiene el mismo hash; recorridos y bienvenidas iguales (FR-48).
- **AC-08** Un video de máximo 2 minutos por requisito (C6, C7, C8) con su prueba pasando (AC-14 de la 037).
- **AC-09** Evento gratuito y de pago en cada caso (AC-13 de la 037); `scripts/verificar.sh` en 0 y las pruebas de no romper lo que ya
  funciona (inscripción desde landing, QR, check-in, recordatorios, seguimiento, flujos).

## Fuera de alcance

- El agente con IA que decide qué material enviar y cuándo ofrecer una cita (Sprint 2, R10–R14).
- Google Calendar (según Q7), Zoom o Meet con enlace por cita, pagos al agendar, citas grupales, varios responsables por agenda.
- Regla automática de «cliente» (Q8) y su alta desde un pago.
- Crear o aprobar las plantillas en Meta (se hace después; esta entrega solo dice cuáles).
- Texto de cliente por número (se guarda por marca; el override por número es un campo más cuando Kelin lo pida).
- Enviar material por campaña o recorrido (solo respuesta a un pedido).

## Preguntas para Kelin (lo que falta; valor provisional entre paréntesis)

- **Q7 · Agenda.** (a) ¿Calendario propio dentro del CRM o conectado a tu Google Calendar? (propio). (b) ¿Un responsable por agenda o
  varios en la misma? (uno, escrito como texto). (c) ¿Horas de anticipación mínima para agendar? (0) y ¿hasta cuántos días adelante se
  ofrece? (14). (d) ¿Zoom, Meet u otro, con enlace fijo o uno por cita? (un enlace fijo por agenda).
- **Q-C7e · Si falta.** ¿Quién marca que la persona no asistió: el responsable a mano o el sistema a los N minutos sin marca? (a mano).
- **Q-C7f · Preparación.** ¿Cuándo debe llegar el contenido de preparación y de qué consta: texto, un PDF de la biblioteca? (una vez, justo
  después de confirmar, solo texto).
- **Q-C7g · Cita y pago.** ¿La cita se agenda antes o después de pagar? ¿Se cobra al agendar? (no se cobra; no se exige pago).
- **Q-C7h · Textos.** Los textos de confirmación, recordatorios, preparación y reagendar y los nombres de las plantillas: ¿los pasas tú?
  (los carga el equipo desde el panel).
- **Q8 · Cliente.** ¿Qué es «cliente que ya compró»: quien pagó un programa de alto valor, quien pagó cualquier entrada VIP o una lista
  tuya de Excel? (solo lista y marca a mano). ¿Cómo lo marcamos: por teléfono? (sí, por teléfono).
- **Q-C8c · Cliente y campañas.** Si un cliente escribe la frase de una campaña, ¿entra a la campaña como cualquiera o prefieres que
  siempre lo atienda una persona? (entra a la campaña). ¿Qué dice el bot a un cliente y cada cuánto lo saluda? (texto neutro, una vez
  por ventana de 24 h).
- **Q-C8d · Varias marcas.** Si una persona es cliente de una marca y escribe a otra, ¿se la trata como lead de la otra? (sí).
- **Q9 · Biblioteca.** ¿Qué tipos y tamaños máximos necesitas (imagen 5 MB, video 16 MB, PDF 100 MB)? ¿Cómo se llaman las categorías
  («ficha», «brochure», «audio de bienvenida»)? (sin categorías: nombre, descripción y palabras clave). ¿La persona debe poder pedir
  el material con sus propias palabras (lo hace el agente en el Sprint 2) o con palabras que tú fijas? (palabras que fija el equipo).

## Aclaraciones de Ricardo (25/11/2026, en el chat)

- **A-01 (C8, cliente que ya compró):** es quien pagó un programa **y** quien pagó cualquier entrada VIP, además del alta a mano y la importación. Cada campaña tiene la opción «Al confirmarse el pago, marcar como cliente de la marca», activada por defecto en las de pago y sin aplicarse hacia atrás.
- **A-02 (C8, importación):** solo CSV.
- **A-03 (C7, cobro de la cita):** las tres opciones, configurables por agenda: sin cobro (por defecto), pagar antes de elegir horario, o reservar y pagar antes de la cita.
- **A-04 (C7, agenda):** conectada a Google Calendar. La agenda propia es la base; con Google conectado, la disponibilidad descuenta lo ocupado del responsable y la cita se crea, se mueve o se borra en su calendario. Queda apagada hasta tener las credenciales de Google como variables del servidor.
