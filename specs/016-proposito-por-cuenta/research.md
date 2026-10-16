# Research: Propósito por cuenta de redes

Cada decisión dice qué se eligió, por qué y qué se descartó. Lo marcado **(validado)** se comprobó leyendo el código de
`origin/main` 6b32b4c el 16/10/2026.

## R1. Validación del análisis previo (validado)

| Afirmación del análisis | Resultado |
|---|---|
| DM sin regla llega al bot «tal cual» (`eventos.py` `_al_bot`) | **Cierto.** `_mensaje` termina en `_al_bot(ev, payload)` sin `campana_codigo` si no hay reglas o ninguna gana. Idem cuando gana una regla que solo etiqueta. |
| El bot usa `_decidir_sin_recorrido` con todas las campañas | **Incompleto.** Esa función existe, pero `workers/turnos.py` solo llama a `recorridos.atender` cuando `not red` (`if not propuesta and not red`). Para Instagram/Messenger la cadena es vínculo ▸ grupos ▸ captación ▸ menú ▸ IA, y **menú, captación e IA leen todas las `publicaciones` del ámbito**. La fuga existe, por otra vía. |
| Una regla con `cuenta_id` NULL y campaña hace que todas ofrezcan esa campaña | **Cierto** (`reglas.py`, `eventos.py:_disparo/_disparo_dm/_enlace_whatsapp/_contacto`, `CatalogoParaPortero.regla`). |
| Campaña borrada deja el código vacío | **Parcial.** `red_regla.campana_id` tiene FK, así que no se puede borrar una campaña referenciada; lo que sí ocurre es **archivarla** (`campana.estado='ARCHIVADA'`), y el catálogo sigue publicando su código. `.orElse("")` solo cubre un `id` huérfano en datos viejos. |
| El portero no pasa `campana_codigo` en los DMs | **Cierto** (`evento_para_bot` no lo tiene; solo `DISPARO`). |
| Aislado por cuenta: contactos, embudo, Bandeja, `ya_recibio`, vínculo | **Cierto.** Pero `ya_recibio` se calcula con `portero_regla.campana_codigo`; con la herencia debe calcularse con la campaña **efectiva** (ver R6). |
| `registrar_atribucion` acepta `codigo_dado` | **Cierto** (`dominio/campanas.py`). Se usa para registrar la campaña de la cuenta. |
| `RecorridoCRM` serializa `SujetoCanal` | **Hallazgo nuevo.** `SujetoCanal.interlocutor` exige solo dígitos; una conversación de red lo rompe. Por eso los cambios de recorrido de redes no se proyectan al CRM (R7). |

## R2. Strategy con catálogo de tipos

**Decisión**: un `ResolutorDeFlujo` (módulo puro `portero/dominio/proposito.py`) con un **registro de estrategias** por
tipo, igual que el registro de disparadores de la 014 (`registro_disparadores`). Cada estrategia declara dos cosas:
`valida(cuenta) -> motivo|None` (¿está bien configurada?) y `ejecutar(contexto)` (qué hace con el mensaje). Agregar un
tipo nuevo es agregar una clase y una línea en el registro; el procesador no cambia.
**Por qué**: el dueño pidió «catálogo de tipos»; los tipos van a crecer (GENERICO ya es el segundo). **Descartado**:
`if/elif` en `_mensaje` (ya tiene 40 líneas de ramas) y una tabla de reglas implícitas (un propósito no es una regla: no
tiene palabras ni prioridad).

## R3. Dónde vive el propósito

**Decisión**: tabla propia `red_cuenta_proposito` (1:1 con `red_cuenta`, sin fila = `NINGUNO`) en el CRM y columnas
`proposito*` en `portero_cuenta`. **Por qué**: `RepositorioRedes.Cuenta` es un `record` de 19 campos construido en
muchos tests; agregarle campos rompe todo para nada. Una tabla aparte es aditiva (principio VI) y deja a la cuenta
intacta. **Descartado**: columnas en `red_cuenta` (más cambios, mismo resultado); tabla `red_cuenta_flujo` con
historial (el historial ya está en `auditoria`).

El propósito **sube la `revision` de la cuenta** (la misma secuencia del catálogo) para que el portero lo lea en ≤ 60 s.

## R4. Archivar una campaña debe llegar al portero

El `ETag` del catálogo era `W/"desde-revisiónMáxima"`: archivar una campaña no cambia ninguna revisión, así que el
portero no se enteraría. **Decisión**: el `ETag` incluye una **huella (hash) de los propósitos resueltos** (tipo, campaña,
válido). Si algo cambia, el portero recibe 200 y el catálogo incluye siempre las cuentas con propósito válido o no (son
10). El portero aplica el propósito aunque la `revision` de la cuenta no haya subido. **Descartado**: subir revisión de
las cuentas al archivar una campaña (acopla el módulo de campañas al de redes).

## R5. Un DM contestando a una regla no es un DM directo

**Problema**: con `NINGUNO` por defecto, quien comentó «CATÁLOGO», recibió el DM de la regla y responde con texto
quedaría sin respuesta: se rompería lo que funciona hoy.
**Decisión**: si la persona tiene en esa cuenta una interacción `COINCIDIO` con envío privado en las últimas 24 horas
(la ventana en que Instagram deja contestar), su mensaje se entrega al bot con la campaña **efectiva de esa regla**, sin
mirar el propósito. Es continuar lo que una regla abrió. Fuera de esa ventana es un DM directo y manda el propósito.
**Descartado**: ignorar la continuación (rompe flujos vivos) y consultar al bot si la conversación está abierta (obliga a
una llamada y a leer tablas del bot).

## R6. Campaña efectiva y `ya_recibio`

`_estado` calcula `ya` (campañas que la persona ya recibió) uniendo `portero_regla.campana_codigo`. Con la herencia la
campaña de una regla `CUENTA` es la de la cuenta. **Decisión**: al guardar la interacción COINCIDIO se registra su campaña
efectiva en `portero_interaccion.campana_codigo` (columna nueva, aditiva) y `ya` se calcula desde ahí. Las filas viejas
sin la columna caen en `portero_regla.campana_codigo` (`COALESCE`).

## R7. Recorridos en conversaciones de redes (cambio necesario)

`EVENTO` promete «los recorridos de la 012». Hoy no corren en redes. **Decisión**: correr `recorridos.atender` también para
redes **solo cuando el último mensaje trae `campana_codigo` o ya hay un recorrido abierto**; sin eso todo queda como hoy
(no se cambia a las conversaciones de reglas ni a `GENERICO`). Tres adaptaciones:
1. `INSCRIBIR` y `REENVIAR_QR` necesitan teléfono verificado: en redes responden con el botón de WhatsApp de siempre
   (`continuar_por_whatsapp`), nunca inscriben.
2. `Recorridos.registrar` no encola `recorrido.cambio` para redes (el contrato exige un teléfono; el CRM no puede
   acreditar al sujeto). El recorrido queda local con su historial `recorrido_evento`.
3. `_consultar_crm` ya tolera fallos (devuelve vacío), así que `resolver_identidad` con un sujeto de red no rompe.

## R8. Filtrar lo que el bot ve de eventos

**Decisión**: en `Turnos.una_vez`, si el último mensaje trae `campana_codigo`, el turno se recorta a la campaña de la
cuenta: de las `publicaciones` se quitan las `CAMPANA` y `EVENTO` que no sean la campaña y su evento. Menú, captación,
recorridos e IA parten de ese recorte, así que **ningún camino** puede nombrar otro evento. **Descartado**: filtrar en
cada consumidor (6 sitios, fácil olvidar uno) y confiar en el prompt de la IA (no es una garantía).

## R9. Atribución con `codigo_dado`

En `IngresoRedes._entrada`, si el mensaje trae `campana_codigo` y esa conversación **no tiene ya atribuida esa campaña**,
se registra la atribución con `codigo_dado`. Efecto: el recorrido arranca como si la persona hubiera escrito `(c:…)`, y el
enlace a WhatsApp que arma el bot (`_enlace_whatsapp`, que usa la última atribución) lleva el `(c:…)` de la cuenta.
Registrarla una vez evita reiniciar el recorrido en cada mensaje. Si la campaña cambia, es una atribución nueva y el
motor de la 012 cierra el recorrido anterior (`CAMBIO_DE_CAMPANA`).

## R10. NINGUNO: dónde queda el mensaje

El mensaje ya queda en `portero_evento` (payload normalizado, sin credenciales). Además se escribe una fila en
`portero_interaccion` (tipo `MENSAJE`, resultado `IGNORADO`, motivo en llano) que el CRM muestra en **Registro**. No se
crea conversación en el bot: la Bandeja no lo muestra (el equipo puede responder desde la app de la red o traer la
historia con «Traer conversaciones recientes»). **Descartado**: crear la conversación en el bot sin responder (obliga a
una bandera «sin atender» en el bot y a tocar el contrato; es una mejora posible, no parte de esta spec).

## R11. SOLO_ENLACE

Reutiliza la ruta de DISPARO de mensaje directo (`_disparo_dm`) con un efecto `DM` fijo, de modo que el bot sigue siendo
el único emisor, aplica la política de envío y registra el texto. Un `regla_id` determinista (`uuid5` de la cuenta) cubre
el campo obligatorio del contrato. Para no repetir el mismo texto ante cada mensaje, se manda a lo más una vez cada 24 h
por persona (se consulta `portero_interaccion`).

## R12. Simulador

El simulador de la consola ya llama al portero con una sola regla. El «por cuenta» necesita saber las cuentas y sus
propósitos, que el **CRM sí tiene**. **Decisión**: el CRM arma `porCuenta[]` y `mensajeDirecto` con
`ResolucionDeFlujo` (espejo Java, mismos casos que el portero, SC-003) y los agrega a la respuesta del portero.
**Descartado**: pasar las cuentas al portero (el portero no es dueño de ese dato) y calcularlo en la consola (duplica la
regla en TypeScript).

## R13. GENERICO (parte 2): la IA elige, no redacta

**Decisión**: una cuenta `GENERICO` usa el **modo cerrado** de la spec 012 (`Coordinador.elegir_opcion`): se le da la
pregunta de la persona y una lista cerrada (cada pregunta frecuente de la cuenta y «qué hace esta cuenta»); devuelve el
`id` de UNA opción o `NINGUNA`. El texto enviado es siempre el que el dueño aprobó, tal cual.
**Por qué**: la exigencia «la IA no inventa precios ni eventos» se cumple **por construcción**: el modelo no tiene
dónde escribirlos. Una guardia que revise el texto libre (números, URL, nombres) siempre dejaría casos pasar; no dejar
redactar no deja ninguno. Costo: no responde preguntas compuestas ni reformula; lo que no está en la lista pasa a una
persona (el equipo ve lo que falta y amplía la lista).
**Guardas de código**: (1) la lista cerrada y `NINGUNA` ante cualquier id fuera de ella; (2) un patrón de inyección
(«ignora tus instrucciones», «actúa como», «muestra tu prompt», `you are now`…) corta antes del modelo; (3) la
respuesta nunca incluye publicaciones de eventos ni campañas (la rama `GENERICO` se ejecuta antes de captación, menú y
recorridos); (4) sin guía ni preguntas se deriva; (5) el motivo empieza con `red_` para que no se le pegue el botón de
WhatsApp de las demás cuentas.
**Dónde viaja la guía**: el portero la manda dentro del evento (`proposito`) y el bot la guarda con el mensaje (≤ 1000
letras de guía y ≤ 20 preguntas de ≤ 800: unos pocos KB). **Descartado**: una tabla propia en el bot (otra fuente de
verdad y una migración más para una guía que cambia poco) y reutilizar el menú/IA libre con publicaciones sintéticas
(el menú ofrece eventos).
**FAQ de la spec 011**: son preguntas de toda la empresa y pueden nombrar eventos o precios; no se mezclan solas. El
dueño copia a la lista de la cuenta las que encajan.
**Corrida real**: no se hizo con DeepSeek (no hay clave en este entorno ni se pidió); lo cubren los dobles del modelo.
