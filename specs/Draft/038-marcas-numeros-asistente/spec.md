# C1 · C2 · C3 · Marcas, números y asistente por número (Sprint 1, entrega 2)

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario puede habilitar la versión revisada
mediante `/harness ready <ruta-spec>` y la confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

Rama: `038-marcas-numeros-asistente` (creada desde `037-sprint1-config`). Es la **entrega 2** de la spec 037
(«Orden de construcción»); la 037 sigue siendo la fuente del comportamiento y esta spec lo baja a requisitos verificables.

## Objetivo

Que cada marca tenga su logo, su voz y su segundo cerebro; que cada número de WhatsApp pertenezca a una marca y tenga un
propósito; y que cada número tenga su asistente (nombre visible, foto, tono, instrucciones y notas de voz). Todo se edita
en el panel y nada se escribe en el código: ni nombres, ni textos, ni imágenes de marca (AC-17 de la 037).

Regla del dueño (A-01 de la 037): **manda el Encargo**. Lo que el Encargo no dice no se inventa: se anota en «Preguntas
para Kelin» y, mientras tanto, se elige la opción más chica que no cambie nada de lo que ya funciona.

## Lo que ya existe (verificado en el código de esta rama)

| Qué | Dónde vive hoy | Dueño del dato |
|---|---|---|
| Marca: nombre, slug, iniciales, color, archivada | `crm.marca` (V58); `marcas/` (`Marca`, `GestionarMarcas`, `MarcasJdbc`, `MarcasController` en `/api/admin/marcas`) | CRM |
| Qué marca tiene cada número | `crm.cuenta_marca(cuenta_id, marca_id)` (V58); se asigna con `PUT /api/admin/cuentas-meta/whatsapp/{id}/marca`; `GET /api/admin/cuentas-meta` ya devuelve `marcaId` y `marcaNombre` | CRM |
| Número de WhatsApp: nombre, número visible, **propósito** (`EVENTOS`/`MARCA`), bienvenida (600), **guía** (4000), principal, estado | `cuenta_canal` del bot (migración 028, CHECK en `proposito`); el CRM solo hace de proxy (`NumerosWhatsAppController` → `NumerosConversacion` → `PATCH /v1/numeros/{id}` del bot) | Bot |
| Guía de un número `MARCA` | `cuenta_canal.guia`; `Cola.tomar` la entrega como `turno["cuenta_guia"]`; `TurnosWorker._es_marca` + `Guias.atender` (`dominio/generico.py`) responden **solo con la guía** (la IA elige entre opciones cerradas, no redacta) y derivan a una persona si no saben. `preguntas` va hoy vacío: `{"tipo":"GENERICO","guia":…,"preguntas":[]}` | Bot |
| Preguntas frecuentes | `crm.conocimiento_faq` (V37, V48 `publico`); el CRM las publica como `faq:<id>` (tipo `FAQ`) por el feed de `PublicacionesConversacion`; el bot las ve como `turno["publicaciones"]` y, en varios números, `recortar_a_numero` las deja **solo en el principal** | CRM |
| Recorte por número | `dominio/numero_catalogo.py`: el EVENTO publica `facts.numeros=[{cuenta_id,…}]` y cada número ve solo lo suyo | Bot |
| Instrucciones de marca | `vault/marcas/*.md`: son instrucciones del **Analista de Proyecto** del `agent-service` (spec 032: propuestas de campaña). **No las lee el bot de conversación** | Repositorio |
| Archivos subidos desde el panel | `AlmacenLandings` (disco o S3), tipos y topes en `PasoBienvenida.Tipo` (imagen 5 MB, video 16 MB, PDF 100 MB), enlace firmado `EnlacesFirmados` (`/archivos/bienvenida`) para que Meta descargue | CRM |
| Envío saliente | **Todo** mensaje pasa por la tabla `envio` y sale por `Despachador.una_vez` (`workers/envios.py`), que ya carga la `cuenta_canal` del número | Bot |
| Texto «asistente de RENASER» escrito en el código del bot | `dominio/menu.py` (`BIENVENIDA`, `SALUDO_CON_NOMBRE`) y `agentes/coordinador.py` (`INSTRUCCIONES`) | Bot (deuda previa) |
| Nombre «Valeria» | Escrito a mano en textos de campañas y bienvenidas de la base; no está en el código | CRM (datos) |

## Decisiones de diseño (se explican en `plan.md`)

- **D-01 · Sin tablas que dupliquen.** No se crea tabla de marcas, de canales, de cerebros ni de asistentes. C1 amplía
  `marca` (logo, voz) y `conocimiento_faq` (`marca_id`: el segundo cerebro de una marca son sus preguntas frecuentes).
  C2 amplía el CHECK de `cuenta_canal.proposito` y reutiliza `cuenta_marca`. C3 agrega columnas a `cuenta_canal`.
- **D-02 · Cada dato conserva su dueño.** La marca, su voz, su logo y su cerebro son del CRM y llegan al bot **por el
  feed de publicaciones que ya existe** (entidad nueva `marca:<id>`, y `faq:<id>` con `marca_id`). El propósito y el
  asistente son del bot (`cuenta_canal`) y la consola los edita por el proxy de siempre. Qué marca tiene un número sigue
  en `cuenta_marca`; el bot lo sabe porque el CRM lo publica dentro de la marca (`facts.cuentas`), no se copia en una
  columna nueva del bot.
- **D-03 · El cerebro no hereda.** Una marca sin preguntas en su cerebro no usa el de otra ni el general: el número
  responde solo con su guía y deriva a una persona.
- **D-04 · `{asistente}` se reemplaza al despachar.** Un único punto, `Despachador`, convierte `{asistente}` en el nombre
  del asistente del número que envía. Cubre respuestas del bot, recorridos, bienvenidas de campaña y recordatorios de
  texto, sin tocar los once lugares donde se crea un `envio`. Las campañas con «Valeria» escrito a mano no se tocan.
- **D-05 · Propósito = ruta + guía.** `EVENTOS` conserva exactamente el flujo de hoy. `VENTAS` es el actual `MARCA`.
  `SEGUIMIENTO` y `SOPORTE` usan el mismo motor de respuesta por guía (el de `Guias`), cada uno con su guía editable.
  La diferencia entre propósitos es **dato** (la guía), no código por marca. Los textos sugeridos por propósito viven en
  la consola como sugerencia al elegir el propósito, no en el bot.
- **D-06 · Tono es texto corto** (decisión del dueño): hasta 60 caracteres, sin lista cerrada.
- **D-07 · C3 es por número** (decisión del dueño, A-03 de la 037).
- **D-08 · Voz y tono se guardan y llegan al bot; su efecto sobre texto redactado llega con el agente de IA** (Sprint 2,
  R10–R18). Hoy el bot no redacta: la IA elige y el código escribe. Lo que se verifica en esta entrega es que la voz de la
  marca del número y el tono del asistente **llegan al turno** y al contexto del coordinador, y que la guía y el cerebro
  que se usan son los de la marca correcta.
- **D-09 · Notas de voz y foto: se guardan, se escuchan y se ven en el panel; no se envían todavía.** El Encargo pide que
  sean editables por número; el momento en que el agente las envía lo decide el agente (Sprint 2) y se le pregunta a Kelin.
  Hoy el bot no envía audio por enlace (`MedioEnlace.kind` solo admite imagen, video y documento).
- **D-10 · Compatibilidad.** Los números `MARCA` pasan a `VENTAS`; los `EVENTOS` no cambian; todo número sin asistente,
  sin marca y sin cerebro se comporta exactamente como hoy. Las migraciones solo agregan columnas y valores.

## Requisitos

La columna «Prueba de aceptación» de C1, C2 y C3 es **literal del Encargo**. Los demás requisitos son los que hacen
posible esa prueba.

| ID | Requisito (Encargo) | Prueba de aceptación (Encargo, literal) |
|---|---|---|
| C1 | Marcas: crear y editar marcas con su nombre, logo, voz y segundo cerebro propio | Crear la marca «Paraíso RENASER» con su propio cerebro y ver que su agente no usa el de RENASER |
| C2 | Números: cada número pertenece a una marca y tiene un propósito (ventas, eventos, seguimiento, soporte) | Dos números de la misma marca con propósitos distintos responden distinto al mismo mensaje |
| C3 | Agentes: nombre visible, foto, tono, instrucciones y notas de voz editables por número | Cambiar el nombre del agente en el panel y ver el nuevo nombre en la siguiente conversación |

### C1 · Marcas con logo, voz y segundo cerebro

- **FR-01** Una marca tiene un **logo** opcional (PNG o JPEG, hasta 5 MB, el mismo tope y almacén que las imágenes de
  bienvenida). Se sube, se reemplaza y se quita desde `/marcas/:id`. Sin logo la consola sigue mostrando el círculo con
  iniciales y color.
- **FR-02** Una marca tiene una **voz**: texto libre de hasta 2000 caracteres que dice cómo habla la marca. Se edita en
  `/marcas/:id`. Vacía es válido.
- **FR-03** El **segundo cerebro** de una marca es una lista de preguntas frecuentes propias (las de `conocimiento_faq`
  con `marca_id` = esa marca): pregunta, palabras con que la gente la pregunta, respuesta (hasta 2000), con la misma
  revisión, retiro y aprobación que ya tienen. Se edita en `/marcas/:id → Cerebro`. Las preguntas generales (sin
  marca) siguen en Ajustes → FAQ y no cambian.
- **FR-04** El CRM publica al bot, por el feed existente, una entidad `marca:<id>` por marca activa
  (`type: "MARCA"`, sin caducidad, para cualquier credencial) con su nombre, voz y los `cuenta_id` de sus números. Una
  marca archivada se retira. Cambiar la voz, el logo o la lista de números genera una revisión nueva; las preguntas
  del cerebro viajan como `faq:<id>` con `facts.marca_id`.
- **FR-05** El bot resuelve la marca de un turno **por el número por el que entró**: `turno["marca"]` es la publicación
  `MARCA` cuyos `cuentas` incluyen la cuenta del turno; `turno["cerebro"]` son las preguntas con ese `marca_id`. Un número
  sin marca no tiene `marca` ni `cerebro`.
- **FR-06** Aislamiento: una pregunta con `marca_id` **nunca** llega al turno de un número que no sea de esa marca, haya
  uno o varios números en el ámbito. El recorte de `numero_catalogo.recortar_a_numero` se amplía para esto; hoy las
  preguntas sin evento quedan solo en el principal y eso no cambia para las generales.
- **FR-07** Un número de propósito `VENTAS`, `SEGUIMIENTO` o `SOPORTE` responde con su guía **y** el cerebro de su marca
  (las preguntas se ofrecen como opciones cerradas, igual que hoy se ofrece la guía). Sin cerebro responde solo con la
  guía; si no hay respuesta, deriva a una persona. Nunca usa preguntas de otra marca ni las generales.
- **FR-08** La voz de la marca del número se entrega al contexto del coordinador (campo `marca`), de modo que el agente de
  IA (Sprint 2) la use. Hoy no cambia ningún texto redactado (D-08).
- **FR-09** Nada de lo cargado en `vault/marcas/*.md` se importa al cerebro ni se borra: son instrucciones del analista,
  no conocimiento de venta. El contenido inicial del cerebro de cada marca lo da Kelin (Q1).
- **FR-10** Crear la marca «Paraíso RENASER» (ya posible hoy), darle una pregunta propia y asignarle un número hace que
  **solo ese número** conteste con esa pregunta (prueba de aceptación de C1).

### C2 · Números con marca y propósito

- **FR-11** El propósito de un número es uno de `VENTAS`, `EVENTOS`, `SEGUIMIENTO`, `SOPORTE`. Las migraciones pasan los
  `MARCA` a `VENTAS` y dejan los `EVENTOS` igual. El bot acepta `MARCA` como sinónimo de `VENTAS` solo al recibir (para
  que un CRM o consola sin actualizar no falle durante el despliegue); nunca lo devuelve.
- **FR-12** Ajustes → Números muestra y permite elegir la **marca** del número (usa `PUT /api/admin/cuentas-meta/whatsapp/{id}/marca`
  y `GET /api/admin/cuentas-meta`, ya existentes) y el **propósito** con los cuatro valores.
- **FR-13** `EVENTOS` conserva todo su comportamiento (menú, inscripción, recorridos, precio, grupos). `VENTAS`,
  `SEGUIMIENTO` y `SOPORTE` no ofrecen inscripción ni nombran eventos: responden con la guía del número y el cerebro de
  su marca (FR-07) y derivan a una persona cuando no saben. Un número `EVENTOS` sin código de campaña ya funciona así.
- **FR-14** Un número `VENTAS`, `SEGUIMIENTO` o `SOPORTE` necesita su guía para guardarse (hoy es la regla `marca_sin_guia`;
  el código de error pasa a `proposito_sin_guia`, y el bot sigue devolviendo también `marca_sin_guia` mientras exista
  el sinónimo `MARCA`).
- **FR-15** Al elegir un propósito, la consola ofrece una **guía sugerida** que la persona puede aceptar, editar o ignorar
  (ventas orienta y vende; eventos inscribe y cobra entradas; seguimiento retoma a quien no respondió; soporte resuelve
  dudas y pasa a humano). La sugerencia solo se copia al campo; lo que cuenta es la guía guardada. Q2 confirma el
  sentido de cada propósito.
- **FR-16** Dos números de la misma marca con propósitos distintos (por ejemplo `EVENTOS` y `SOPORTE`) responden distinto al
  mismo mensaje (prueba de aceptación de C2): el de eventos con su menú y el de soporte con su guía y su cerebro.

### C3 · Asistente por número

- **FR-17** Cada número tiene un **nombre visible del asistente** (hasta 40 caracteres), un **tono** (texto corto de hasta
  60 caracteres, sin lista cerrada), una **foto** (PNG o JPEG, hasta 5 MB) y hasta **5 notas de voz** (audio de hasta
  16 MB, cada una con una etiqueta de hasta 60 caracteres). La **guía** del número hace de «instrucciones» y ya existe.
  Todo se edita en Ajustes → Números → «Asistente» y se guarda por número.
- **FR-18** `{asistente}` en cualquier texto que sale por un número (respuestas del bot, guía, bienvenida del número,
  recorridos, bienvenidas de campaña, recordatorios de texto) se reemplaza por el nombre del asistente **de ese número** en
  el momento de enviar. Sin nombre, se reemplaza por «el asistente». Una plantilla de Meta no lleva la variable (sus
  variables las fija Meta).
- **FR-19** Lo que se guarda en el historial del número (`mensaje`) y lo que se ve en la Bandeja es el texto ya reemplazado,
  no el `{asistente}` sin resolver.
- **FR-20** Cambiar el nombre en el panel y guardar hace que la **siguiente** conversación ya muestre el nombre nuevo, sin
  reiniciar nada (prueba de aceptación de C3).
- **FR-21** Los números que no tienen nombre de asistente se comportan exactamente como hoy: sin `{asistente}` no cambia
  ningún texto. Las campañas con «Valeria» escrito a mano no se modifican en datos ni en código.
- **FR-22** Cuando un número tiene nombre de asistente y **no** tiene bienvenida propia, la bienvenida por defecto lo
  nombra («Soy {asistente}…»); sin nombre se usa la de siempre. La bienvenida propia del número manda sobre ambas.
- **FR-23** El tono y el nombre del asistente se entregan al contexto del coordinador junto con la voz de la marca (D-08).

### Seguridad y reglas transversales

- **FR-24** Los archivos (logo, foto, notas de voz) se validan por tipo y tamaño antes de guardarse y se sirven solo con la
  clave del panel (los de logo y foto, para mostrarse; las notas, para escucharse). Ningún archivo se descarga con enlace
  público.
- **FR-25** Ninguna clave, número, nombre, precio, enlace ni texto de marca queda escrito en el código. Los textos sugeridos
  por propósito (FR-15) son genéricos, sin marca. El texto «asistente de RENASER» que ya existe en `menu.py` y en
  `coordinador.py` se registra como deuda y se reduce solo lo necesario para FR-22 (ver `plan.md`).
- **FR-26** Cada cambio de marca, de cerebro, de propósito y de asistente queda en la auditoría con quién y qué campos
  (como hoy `NUMERO_WHATSAPP_ACTUALIZADO`); los archivos solo registran nombre y tamaño.
- **FR-27** Nada se prueba en el número real ni con leads reales. La E2E usa las bases de ensayo (15434/15435) y el canal falso.

## Casos de evento gratuito y de pago (AC-13 de la 037)

| Caso | Evento gratuito | Evento de pago |
|---|---|---|
| Marca con cerebro propio | La marca «Paraíso RENASER» tiene una pregunta propia («¿El evento tiene costo?» → «Es gratuito, solo debes inscribirte»). Su número `SOPORTE` la responde; el número de «RENASER» con su propio cerebro responde otra cosa a la misma pregunta | Misma marca con una pregunta de cobro («¿Cómo pago?» → los datos que escribió la marca). El agente de la otra marca **no** la usa al hablar del cobro |
| Dos números, dos propósitos | Mismo mensaje «Quiero información» al `EVENTOS` (menú de eventos) y al `SOPORTE` (su guía): respuestas distintas | Ídem con el evento de pago: el `EVENTOS` sigue llevando a la inscripción y al cobro; el `SOPORTE` no cobra, deriva |
| Asistente | Cambiar el nombre y ver `{asistente}` resuelto en la siguiente bienvenida de la campaña gratuita | Ídem en el recordatorio o mensaje de la campaña de pago; la campaña con «Valeria» a mano sigue diciendo «Valeria» |
| No romper | Inscripción desde landing, QR, check-in y recordatorios del evento gratuito siguen igual | Ídem, más la orden de pago y la confirmación |

## Compatibilidad (sin cambio de comportamiento hasta que alguien edite)

- Los números actuales de propósito `MARCA` pasan a `VENTAS` con la misma guía y el mismo motor (`Guias`). Los `EVENTOS`
  quedan igual.
- Sin marca asignada, sin cerebro y sin asistente: el turno es idéntico al de hoy (`preguntas: []`, ningún `{asistente}`).
- `conocimiento_faq` existente queda con `marca_id` nulo: su contenido en el feed y su hash no cambian, así que no se
  republica ninguna pregunta general.
- Las campañas, bienvenidas, recorridos y textos cargados por el equipo no se modifican (AC-15 de la 037).
- Despliegue en este orden: migración del bot (acepta `MARCA` y `VENTAS`) → CRM → consola. Revertir es seguro porque las
  columnas nuevas aceptan nulos.

## Preguntas para Kelin

Ya enviadas y pendientes de respuesta:
- **Q1 (C1).** El documento «Sales Machine RENASER» con los textos del segundo cerebro de cada marca. Sin él, los
  cerebros empiezan vacíos y cada marca los llena desde el panel.

Nuevas, solo lo que el Encargo no dice y esta entrega no puede decidir sola:
- **Q2 (C2).** ¿Es correcto lo que hace cada propósito? Proponemos: **ventas** orienta y vende; **eventos** inscribe y cobra
  entradas; **seguimiento** retoma a quien no respondió (¿también contesta cuando la persona escribe a ese número, o solo
  envía?); **soporte** resuelve dudas y pasa a humano. ¿Hay otro propósito que falte? (El tope de cuatro es del Encargo.)
- **Q3 (C3).** ¿Para qué se usa la **foto** del asistente? La foto de perfil de un número de WhatsApp Business la cambia
  Meta, no el CRM: ¿la quieres solo en el panel y en las respuestas del agente, o también enviada en la bienvenida?
- **Q4 (C3).** Las **notas de voz**: ¿cuántas por número y en qué momento las envía el agente (saludo, despedida,
  invitación…)? Hoy se guardan y se escuchan en el panel; el envío espera tu respuesta y al agente del Sprint 2.
- **Q5 (C1/C2).** Si un número de marca **no** tiene cerebro cargado y la persona pregunta algo que su guía no cubre, el
  bot hoy deriva a una persona. ¿Es lo que quieres, o prefieres un mensaje distinto?

## Fuera de alcance

- Cambiar qué número es el **principal** (mueve las preguntas generales y los enlaces; el Encargo no lo pide en C1–C3).
- Enviar notas de voz y la foto por WhatsApp (D-09) y redactar con la voz de la marca (D-08): agente de IA del Sprint 2.
- Biblioteca de material por marca (C6), playbooks (C4), agendas (C7), historial por persona (C8).
- Entrada por frase y etapas (entrega 1), seguimiento (spec 036).
- Mover o reescribir el texto «asistente de RENASER» ya escrito en `menu.py` y `coordinador.py` más allá de FR-22.
- `landing-service/` y postulantes.

## Criterios de aceptación

- **AC-01** Las tres pruebas literales de C1, C2 y C3 pasan en el entorno de ensayo (E2E `marcas-numeros`).
- **AC-02** Evento gratuito y evento de pago en cada prueba (tabla de arriba).
- **AC-03** Un número `MARCA` existente, tras migrar, responde igual que antes con el mismo texto.
- **AC-04** Una pregunta de la marca A no aparece en `turno["publicaciones"]`, `turno["cerebro"]` ni en el contexto del
  coordinador de un número de la marca B ni de un número sin marca (prueba unitaria y E2E).
- **AC-05** `{asistente}` se resuelve en un mensaje del bot, en una bienvenida de campaña y en el historial de la Bandeja; la
  campaña con «Valeria» no cambia.
- **AC-06** `scripts/verificar.sh` en 0 y las pruebas de no romper lo que ya funciona (inscripción desde landing, QR,
  check-in, recordatorios).
- **AC-07** Ninguna tabla nueva; solo columnas y valores (revisión del verificador sobre V68 y 035).
- **AC-08** Un video de máximo 2 minutos por requisito (C1, C2, C3), como pide el Encargo.
