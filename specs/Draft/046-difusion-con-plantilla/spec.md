# Difusión con plantilla: importar números y enviarles una plantilla aprobada

Estado: borrador · amplía la spec 034 (invitaciones, PR #116) · pedido de Ricardo del 10/12/2026

## Objetivo

Mandar un mensaje masivo por WhatsApp con una **plantilla aprobada por Meta** a una lista de números, sin
campaña de por medio. La lista sale de dos lados:

1. un **Excel** que entrega el equipo, con los números y si cada persona **aceptó** recibir mensajes;
2. los **números antiguos** que ya están en el CRM porque se inscribieron en eventos anteriores.

En palabras de Ricardo: «importar números y luego mandar mensajes mediante plantilla… a los números totales que
tenemos registrados».

## Contexto

- **Lo que existe**
  - La spec 034 (PR #116, sin fusionar) invita a un evento a quien **ya escribió** al número. Envía la plantilla
    `invitacion_evento` por `POST /v1/interes`, en tandas de 20 por minuto, una vez por persona, y muestra el
    resultado. La evidencia de permiso es `ESCRIBIO_AL_NUMERO`, que el bot comprueba él mismo.
  - El bot ya tiene la puerta común de envíos (`EnviosCRM`): política, baja, calendario de contacto, topes y
    plantilla aprobada en la cuenta de ese número.
  - `Marcas → Clientes` importa un CSV (`ImportarClientes`), pero solo admite CSV y no envía nada.
  - Al 10/12/2026 hay en producción 14 plantillas APROBADAS y 7 EN_REVISION. En el bot, todas tienen la finalidad
    TRAMITE, incluidas las de MARKETING. La 034 corrige eso (FR-008), pero todavía no se fusionó.
- **Por qué no alcanza la 034:** solo llega a quien escribió al número, solo usa `invitacion_evento` y exige un
  evento con campaña activa.

## Alcance

- **Incluye**
  - Importar una lista desde **Excel (.xlsx) o CSV**, con informe previo antes de guardar.
  - Público de una difusión: una lista importada, los inscritos de eventos anteriores, o los dos juntos.
  - Elegir **cualquier plantilla APROBADA** del número de salida y llenar sus variables.
  - Envío por tandas con el mismo motor de la 034; resultado por persona.
  - Una pantalla nueva en la consola: **Difusiones**.
- **Queda fuera**
  - Crear o editar plantillas: se siguen haciendo en Meta o en Ajustes → Plantillas.
  - Enviar a quien no aceptó, o sin un origen de permiso.
  - Programar una difusión para otro día: sale al confirmar.
  - Textos distintos por persona escritos con IA: Meta aprueba un texto fijo y solo cambian las variables.
  - Personas sin número (solo BSUID).

## Comportamiento esperado

1. El operador entra a **Difusiones → Importar lista**, sube el Excel y elige la marca.
2. Ve un informe **sin que se guarde nada**: filas leídas, cuántos aceptaron, cuántos no, repetidos, números
   inválidos (con su fila) y cuántos tienen la baja. Si está de acuerdo, confirma y la lista queda guardada con un
   nombre.
3. Crea una **difusión**: elige el número de salida, la plantilla aprobada de ese número, el público (una o varias
   listas, inscritos de eventos anteriores o ambos) y el valor de cada variable.
4. La pantalla muestra en grande **a cuántas personas les llegaría**, cuántas quedan fuera y por qué, y la vista
   previa del mensaje tal como llega a WhatsApp.
5. Confirma en un diálogo que repite la cifra, la plantilla y el número de salida. El CRM encola un envío por
   persona y lo manda al bot por tandas.
6. El bot decide en cada caso: plantilla, nada si la persona tiene la baja, o reintento si el calendario de
   contacto no deja enviar todavía.
7. La difusión muestra cuántos salieron, cuántos quedaron fuera y por qué, y cuántos respondieron.

## Requisitos

### Importar

- **FR-001** Se admite `.xlsx` y `.csv` (UTF-8, coma o punto y coma), hasta 5 000 filas. Se usa la primera hoja.
- **FR-002** Las columnas se reconocen por nombre, sin importar mayúsculas ni tildes: `telefono` (o `celular`,
  `numero`, `whatsapp`) es obligatoria; `acepto` (o `acepta`, `consentimiento`) es obligatoria; `nombre` y
  `fecha_aceptacion` son opcionales.
- **FR-003** `acepto` cuenta como sí con: sí, si, s, yes, x, 1 y verdadero. Cualquier otro valor o una celda vacía
  cuenta como **no**. Las filas con «no» se guardan, pero nunca entran a un público.
- **FR-004** Los teléfonos se normalizan como en todo el CRM. Uno que no se puede normalizar se rechaza con su
  fila; no se adivina. Un número repetido en el archivo cuenta una sola vez.
- **FR-005** La simulación devuelve el informe **sin escribir nada**. El informe no muestra teléfonos completos.
- **FR-006** Cada persona importada guarda como evidencia de permiso: el nombre del archivo, la fila, la marca,
  quién importó, cuándo y la `fecha_aceptacion` si vino. Importar no crea contactos ni conversaciones y no
  reactiva a quien tiene la baja.

### Público

- **FR-007** Público = la unión, sin repetidos, de las fuentes elegidas:
  - **Listas importadas:** solo las filas con «sí».
  - **Inscritos de eventos anteriores:** asistentes de eventos de la misma marca con consentimiento de WhatsApp
    vigente.
- **FR-008** Siempre se excluye a quien tiene la baja (`supresion_global` o `asistente.estado = BAJA`) y a los
  postulantes. El bot vuelve a filtrar la baja al enviar.
- **FR-009** Dentro de una misma difusión, a una persona se le envía **una sola vez**, aunque el operador
  confirme dos veces o esté en dos listas.

### Envío

- **FR-010** Solo se pueden elegir plantillas en estado APROBADA en la cuenta del número de salida. Si la
  plantilla pasa a PAUSADA o RECHAZADA antes de terminar, los envíos pendientes se cierran con ese motivo.
- **FR-011** Cada variable `{{n}}` se llena con un texto fijo o con `{nombre}` (primer nombre de la persona). Si
  falta el nombre, se usa el texto de respaldo que escribe el operador (por ejemplo, «hola»). Ninguna variable
  puede quedar vacía.
- **FR-012** El CRM pide el envío al bot con un origen de permiso por persona: `IMPORTADO_ACEPTO`, con la
  evidencia de FR-006, o `INSCRITO_EVENTO`, con el id del asistente y la fecha de su consentimiento. El bot guarda
  la evidencia en la autorización de campaña. Sin evidencia, rechaza con `sin_permiso`.
- **FR-013** Las plantillas de MARKETING se envían con una autorización de campaña y las de UTILIDAD como
  trámite. La sincronización con Meta asigna la finalidad según la categoría (FR-008 de la 034).
- **FR-014** Tandas de 20 por minuto como máximo, con el motor de la 034. Los rechazos por calendario de contacto
  se reintentan en la fecha que da el bot; los demás son definitivos. Un reintento usa la misma clave y el mismo
  cuerpo.
- **FR-015** Si la persona responde, la conversación sigue normal en el bot. Si toca un botón de la plantilla, el
  bot lo trata como un mensaje suyo.

### Vista

- **FR-016** Pantalla **Difusiones**: lista de difusiones con su estado y un botón «Nueva difusión». Importar una
  lista es parte de ese mismo camino.
- **FR-017** Mismo estilo que la pestaña «Invitar» de la 034: una cifra grande con el público, el número de
  salida, la burbuja de WhatsApp y un botón principal. Si nadie califica, una línea con el porqué.
- **FR-018** Después de enviar, cuatro cifras que se actualizan solas: enviados, no enviados por baja o rechazo,
  en espera por calendario, y respondieron.

## Criterios de aceptación

- **AC-01** Dado un Excel con 5 filas (3 «sí», 1 «no» y 1 teléfono inválido), cuando se simula, entonces el informe
  dice 3 aceptaron, 1 no y 1 inválido con su fila, y no se guardó nada.
- **AC-02** Dada esa lista guardada y una de las tres personas con la baja, cuando se arma una difusión con esa
  lista, entonces el público es 2.
- **AC-03** Dado un evento anterior con 2 inscritos con consentimiento, uno de ellos también en la lista, cuando
  el público es «lista + inscritos», entonces se cuenta 3 y no 4.
- **AC-04** Dada una plantilla MARKETING aprobada con `{{1}}` = `{nombre}` y `{{2}}` fijo, cuando se envía,
  entonces cada persona recibe su nombre y el bot guarda una autorización CAMPANA con evidencia
  `IMPORTADO_ACEPTO` (archivo y fila).
- **AC-05** Dada una persona sin evidencia, cuando el CRM la pide al bot, entonces el bot responde RECHAZADO con
  `sin_permiso` y no envía nada.
- **AC-06** Dada una difusión enviada, cuando el operador confirma otra vez, entonces no sale un segundo mensaje a
  nadie.
- **AC-07** Dada una plantilla EN_REVISION, cuando se arma una difusión, entonces no aparece para elegir.
- **AC-08** Probado con un evento gratuito y uno de pago como fuente de inscritos (regla del dueño).

## Casos límite y errores

- **El bot no responde:** el envío queda pendiente y se reintenta con la misma clave. No se duplica.
- **La plantilla no está aprobada en esa cuenta:** «Falta la plantilla en la cuenta de X», como en la 034.
- **La persona escribe «BAJA» a mitad de la difusión:** lo que le quede pendiente sale SUPRIMIDO.
- **Archivo .xls antiguo, protegido o sin hoja:** se rechaza con una línea que dice qué hacer.
- **Topes del calendario de contacto:** limitan cuántos mensajes comerciales recibe una persona por día y por
  semana; lo que no cabe espera y se reintenta (FR-014).

## Aclaraciones

- **A-01** (Ricardo, 10/12/2026) Los números vienen de un Excel con la columna de si aceptaron, más los números
  antiguos de los eventos. Solo se envía a quien aceptó.
- **A-02** (Ricardo, 10/12/2026) Sin campaña: solo mensaje masivo con plantilla.
- **A-03** (Ricardo, 10/12/2026) Se amplía el PR #116 en vez de hacer un módulo aparte.
- **A-04** (por defecto) Columnas, valores de «sí», topes de 5 000 filas y 20 por minuto: se reutilizan los de
  `ImportarClientes` y de la 034.
- **A-05** (por defecto) Los inscritos de eventos anteriores entran solo si su consentimiento de WhatsApp sigue
  vigente. Un inscrito sin consentimiento guardado no entra.
- **A-06** (por defecto) Enviar de verdad a la base de producción lo confirma Ricardo cada vez, viendo la cifra, la
  plantilla y el número de salida. El agente que construye esto nunca dispara una difusión real.
- **A-07** (Ricardo, 10/12/2026) Plantillas: se usan las ya aprobadas (`invitacion_evento`,
  `recordatorio_unirse_al_grupo`, `recordatorio_evento`). No se envían plantillas nuevas a Meta por ahora.
- **A-08** (Ricardo, 10/12/2026) Con `invitacion_evento` el operador elige el evento:
  - el envío va por `/v1/interes` (camino de la 034) con el permiso de la difusión;
  - «Sí, inscribirme» inscribe en la campaña activa del evento;
  - el público excluye a quien ya está inscrito en ese evento.
- **A-09** (Ricardo, 10/12/2026) Sin nombre, la variable usa el respaldo que elige el operador:
  - por defecto, «de nuevo»;
  - también «👋», el número de la persona (`{telefono}`, «987 654 321») o un texto propio;
  - Meta no deja una variable vacía.
- **A-10** (Ricardo, 10/12/2026) Respuestas cortas con emoji:
  - «Sí»: «¡Genial, {nombre}! 🎉»;
  - «Ahora no»: «¡Entendido, {nombre}! 🙌 Si cambias de idea, aquí estamos.»;
  - sin nombre, las mismas sin el nombre.
- **A-11** (Ricardo, 10/12/2026) Al escribir BAJA, el bot confirma una sola vez con «Listo ✅ No te volveremos a
  escribir.» y después no escribe nunca más. La rúbrica permite esa única confirmación.
- **A-12** (10/12/2026) Límite de Meta: el número 928 está en `TIER_250`, que permite 250 personas distintas por día,
  porque la empresa no está verificada. Lo que no entra queda en espera. Para subir el tope hay que verificar la
  empresa en Meta.
- **A-13** (decidido por defecto) «Respondieron» solo se cuenta en las invitaciones a un evento, con sus botones
  ligados. En las demás plantillas aparece vacío, no en 0.
