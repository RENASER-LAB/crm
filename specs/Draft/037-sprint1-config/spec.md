# C1–C8 y R1–R4 · Configuración y entrada (Sprint 1 del Encargo)

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

## Objetivo

Cumplir C1–C8 (Sprint 0, «va dentro del Sprint 1») y R1–R4 del «Encargo de desarrollo: Sales Machine en el CRM
RENASER» (@Jadik, 22/11/2026), tal como los pide Kelin. El sistema debe servir a varias marcas y varios números
sin escribir en el código ningún nombre, número, imagen, precio, enlace ni texto: todo se configura en el panel.
La entrada del lead se decide por la frase con que escribe. R5–R9 (seguimiento) están en la spec 036 y no se repiten.

Todo se hace **ampliando lo que ya existe** (marca, `cuenta_canal`, campaña, recorrido, interesado). Esta spec
sigue el plan de la 035 (qué se conserva) y su mapa por carriles A, B y C.

## Reglas del Encargo que aplican (no se cambian)

- Nada se prueba en el número real ni con leads reales.
- Ninguna clave va en el código ni en el repositorio.
- Ningún cambio rompe lo que ya funciona: antes de cada entrega se prueban inscripción desde landing, QR, check-in
  y recordatorios.
- El agente nunca da el precio del programa, nunca promete resultados y nunca niega ser un asistente.
- Los textos del agente, del segundo cerebro y de los flujos se editan desde el panel.
- Lo ambiguo se pregunta a Kelin por escrito antes de programarlo (sección «Preguntas para Kelin»).
- Un cambio por requisito, con su ID en el título. Cada requisito terminado lleva un video de máximo 2 min.

## Definiciones del Encargo que usa esta spec

- **Etapa:** uno de 7 estados, en este orden: Lead, Conversación, Inscrito/VIP, Confirmado, Asistió, Cita, Cliente.
- **Flujo:** una lista de pasos guardada como datos (no como código), editable desde el panel.
- **Segundo cerebro:** los textos de conocimiento que el agente consulta.
- **Caliente / Tibio / Frío:** temperatura del lead según su negocio y su dolor (definición del Encargo).

## Lo que ya existe y se reutiliza (verificado en `main`)

- **Marcas** (V58, spec 029): tabla `marca` (nombre, slug, iniciales, color, archivada), `cuenta_marca`,
  `cuenta_anuncios`; pantalla `/marcas` (`features/marcas`). Hay instrucciones de marca en `vault/marcas/*.md`
  (escuela-renaser, kelin-merma, paraiso-renaser, renaser-consulting) sin pantalla.
- **Números de WhatsApp** (migraciones 028 y 030 del bot): `cuenta_canal` con nombre, número visible, propósito
  (`EVENTOS` o `MARCA`), bienvenida (600 caracteres), guía (4000), principal, estado, vía (meta o ycloud).
  Pantalla Ajustes → Números (`settings/numeros-whatsapp.ts`). **`cuenta_canal` no guarda a qué marca pertenece.**
- **Campaña:** `campana` y `campana_variante` con `saludo_wa`, precio, cupos, grupo, flyer, cobro. El enlace de
  WhatsApp termina en `(c:<código>)` (`features/campanas/enlace-whatsapp.ts`).
- **Recorridos por campaña** (spec 012): `recorrido_flujo`, `recorrido_version`, `recorrido`, `recorrido_persona`;
  editor «Conversación del bot» con pasos y opciones, sin esperas ni condiciones.
- **Copiar de una campaña anterior** (`AltaCampana`, `copiarDe`; `alta-evento.ts`): sirve de base a los playbooks.
- **Bienvenida por campaña** (V46, `bienvenida_paso`): hasta 5 pasos de texto, imagen, video o documento; es hoy el
  único lugar donde se suben archivos.
- **Embudo** (`EtapaOportunidad`: Nuevo, Interesado, Inscrito, Confirmado, Asistió, Perdido), temperatura en
  `interesado`, puntaje 0–100 (`seguimiento_puntaje`, spec 031), `/kpis`, `/eventos/:id/tablero`, `/seguimiento`.
- **Contactos unidos por teléfono** (`ContactosService`); etiquetas y notas (V14).
- **FAQ del bot** (`conocimiento_faq`, Ajustes → FAQ) y datos del evento.
- **Calendario de contacto** por número (`calendario_contacto`), grupos de WhatsApp por campaña.

## Requisitos

| ID | Requisito (Encargo) | Prueba de aceptación (Encargo, literal) |
|---|---|---|
| C1 | Marcas: crear y editar marcas con su nombre, logo, voz y segundo cerebro propio | Crear la marca «Paraíso RENASER» con su propio cerebro y ver que su agente no usa el de RENASER |
| C2 | Números: cada número pertenece a una marca y tiene un propósito (ventas, eventos, seguimiento, soporte) | Dos números de la misma marca con propósitos distintos responden distinto al mismo mensaje |
| C3 | Agentes: nombre visible, foto, tono, instrucciones y notas de voz editables por número | Cambiar el nombre del agente en el panel y ver el nuevo nombre en la siguiente conversación |
| C4 | Playbooks de fábrica: evento gratuito, evento pagado, masterclass virtual, retiro, cita uno a uno, venta de producto, fidelización y reactivación, copiables y editables | Crear una campaña nueva desde un playbook cambiando solo sus variables, sin programar |
| C5 | Campañas con variables: fecha, lugar o enlace virtual, precio, cupos, imágenes, grupo, frases de entrada | Cambiar el enlace de una masterclass y ver que el recordatorio envía el nuevo |
| C6 | Biblioteca de material por marca (imágenes, videos, audios, PDF, enlaces) que el agente puede enviar | El agente envía la ficha de un lote cuando el lead la pide |
| C7 | Agendas para citas uno a uno: horarios disponibles, duración, enlace de videollamada y responsable | Un lead elige un horario libre, recibe confirmación, recordatorio 24 h y 1 h antes y contenido de preparación; si falta, recibe opción de reagendar |
| C8 | Un solo historial por persona aunque escriba a varios números de la misma marca, y reconocimiento de clientes que ya compraron | Un cliente del programa que escribe al número de eventos es tratado como cliente, no como lead nuevo |
| R1 | Etapas del pipeline: cada lead tiene una de las 7 etapas, su origen (campaña, anuncio o código) y su temperatura | En el panel se ve la etapa de cada lead y se puede filtrar por etapa y por campaña |
| R2 | Router de entrada: si el primer mensaje contiene la frase de la landing para gratis, entra a la ruta gratis; si contiene la de VIP, a la ruta VIP; si no, a la ruta sin contexto | Enviar «Quiero mi entrada gratis» → recibe la bienvenida gratis. Enviar «Quiero la experiencia VIP» → recibe los datos de pago sin repetir la información del evento. Enviar «hola» → recibe la bienvenida sin contexto |
| R3 | Las frases que activan cada ruta se editan desde el panel por campaña | Cambiar la frase en el panel y comprobar que la nueva activa la ruta sin tocar código |
| R4 | Motor de flujos con disparador, espera, condición y acción, guardados como datos | Crear un flujo de prueba desde el panel y ver que se ejecuta |

## Comportamiento propuesto (se confirma con las respuestas de Kelin)

Cada punto dice qué se **amplía** sobre lo existente. Carril A: solo mostrar o configurar. B: ampliar un campo, valor
o regla. C: construir (no existe).

### C1 · Marcas (carril B)
- Amplía `marca` con **logo** (archivo en el almacén de campañas), **voz** (texto: cómo habla la marca) y
  **segundo cerebro** (textos de conocimiento propios de la marca).
- Amplía `/marcas` → detalle con esas tres secciones. El segundo cerebro de la marca se edita en el panel y se
  guarda en la base; los archivos de `vault/marcas/*.md` se importan una vez como contenido inicial (sin borrarlos).
- Cada marca tiene su propio cerebro: el bot toma la voz y el conocimiento de la marca **del número** por el que
  entra la conversación (C2). Si una marca no tiene cerebro, no hereda el de otra: usa solo la FAQ del evento.
- Crear «Paraíso RENASER» ya es posible hoy; falta que su cerebro llegue al bot.

### C2 · Números (carril A+B)
- La marca del número **ya existe**: `crm.cuenta_marca` (V58, spec 029) une cada número del bot (`cuenta_canal.id`)
  con su marca; así se asignó el 913 a Paraíso el 16/11. No se agrega columna: se muestra y se edita en Ajustes →
  Números. Se amplía el **propósito** de `EVENTOS | MARCA` a
  `VENTAS | EVENTOS | SEGUIMIENTO | SOPORTE`. Los números actuales de propósito `MARCA` pasan a `VENTAS` y los de
  `EVENTOS` quedan igual (sin cambio de comportamiento hasta que alguien edite).
- Amplía Ajustes → Números con el selector de marca, el selector de propósito de 4 valores y el control de
  «principal».
- Cada propósito trae una **guía por defecto** que el panel muestra y se puede editar: ventas (vende y orienta),
  eventos (inscribe y cobra entradas), seguimiento (retoma a quien no respondió), soporte (resuelve dudas y pasa a
  humano). Con eso, dos números de la misma marca responden distinto al mismo mensaje.

### C3 · Agentes por número (carril B)
- Amplía `cuenta_canal` con **nombre visible del asistente**, **foto**, **tono** (campo corto) y **notas de voz**
  (archivos de audio). La **guía** ya existe y hace de «instrucciones».
- Los textos (bienvenida, guía, plantillas propias) pueden usar la variable `{asistente}`, que el bot reemplaza por
  el nombre del número. Cambiar el nombre en el panel se ve en la siguiente conversación.
- Las campañas que ya traen el nombre escrito a mano («Valeria») **no se tocan**.

### C4 · Playbooks de fábrica (carril B)
- Parte de «Copiar de una campaña anterior». Se agrega la opción «Empezar desde un playbook» en el alta de campaña
  (`alta-evento.ts`) con los 8 tipos del Encargo.
- Un playbook es una **campaña modelo** guardada como datos (marcada como «de fábrica», no editable por accidente,
  copiable): trae su recorrido, bienvenida, textos y las **variables** que hay que llenar (fecha, lugar o enlace,
  precio, cupos, imágenes, grupo, frases). Al crear la campaña solo se llenan las variables.
- No se crea una tabla de playbooks: se marca la campaña modelo y se reutiliza `AltaCampana.copiarDe`.
- Los dos primeros (evento gratuito y pagado) ya existen como campañas; los otros seis son nuevos y dependen de
  la respuesta de Kelin (Q5).

### C5 · Variables de campaña (carril A+B)
- Ya existen fecha, sede, precio, cupos, flyer, grupo y saludo. Se amplía `campana` con **enlace virtual**
  (masterclass) y se muestra junto a «lugar».
- Los textos y recordatorios usan la variable `{enlace}`; cambiar el enlace en la campaña hace que el siguiente
  recordatorio envíe el nuevo.
- Las **frases de entrada** son R3.

### C6 · Biblioteca de material por marca (carril C)
- Se construye una biblioteca por marca: archivos (imagen, video, audio, PDF) y enlaces, con nombre, etiquetas y
  una descripción corta que sirve para que el agente sepa cuándo enviarlo.
- Se reutiliza el almacén de archivos de campañas (disco o S3) y las reglas de la bienvenida (tipos permitidos).
  Pantalla nueva en `/marcas` → «Material».
- El «agente envía la ficha cuando el lead la pide» depende del agente conversacional (Sprint 2, R10–R14). En este
  sprint se deja la biblioteca lista y el bot la consulta con una regla simple (palabra clave de la etiqueta); el
  agente con IA la usará después.

### C7 · Agendas de citas uno a uno (carril C)
- Se construye una agenda por responsable: horarios disponibles, duración, enlace de videollamada.
- La confirmación, el recordatorio 24 h y 1 h antes, el contenido de preparación y la opción de reagendar reutilizan
  las plantillas y la cola de envíos del bot. La etapa «Cita» (R1) se marca al agendar.
- R23 del Sprint 3 (agenda en la agenda de Kelin) se resuelve aquí o allá según la respuesta Q7.

### C8 · Un historial por persona y cliente que ya compró (carril B)
- Hoy el CRM une a la persona por teléfono (`ContactosService`). Se amplía para que la conversación de **cualquier
  número de la misma marca** cuelgue de la misma persona (usa `cuenta_marca`, que ya existe) y se vea un solo historial.
- Se agrega la **marca «Cliente»** en la ficha de la persona, con el programa y la fecha de compra. El bot trata
  como cliente a quien la tenga: no le da la bienvenida de lead nuevo.
- Cómo se decide quién es cliente se define con Kelin (Q8).

### R1 · Etapas del pipeline (carril B)
- Hoy el embudo tiene 6 estados calculados (Nuevo, Interesado, Inscrito, Confirmado, Asistió, Perdido). Se mapea a
  las 7 del Encargo:

  | Encargo | Hoy en el CRM |
  |---|---|
  | Lead | Nuevo |
  | Conversación | Interesado |
  | Inscrito/VIP | Inscrito |
  | Confirmado | Confirmado |
  | Asistió | Asistió |
  | Cita | **nuevo** |
  | Cliente | **nuevo** |

- Se amplía `EtapaOportunidad` con **Cita** y **Cliente**. «Perdido» se conserva como estado aparte (no es una de
  las 7 del Encargo). Las dos etapas nuevas las marca una persona o la agenda (Q6); las otras siguen calculadas.
- Contrato real (consola alineada): `PUT /api/admin/oportunidades/{clave}/eventos/{eventoId}/etapa` con
  `{"etapa":"CITA"|"CLIENTE","nota"?}` → 204; `DELETE` a la misma ruta → 204 y vuelve la etapa calculada (también quita
  «Perdido»). `{clave}` es el `contactoId` de la tarjeta. La tarjeta no trae `etapaManual`: la marca a mano se reconoce
  por `manual` dentro de la columna Cita o Cliente (en Perdido, por `manual` + `motivo = A_MANO`). Filtros:
  `GET /api/admin/oportunidades?eventoId=&campanaId=&etapa=` y `GET /api/admin/contactos?...&eventoId=&etapa=&campanaId=`.
- Cada lead muestra **etapa, origen (campaña, anuncio o código) y temperatura**. Se agrega el **filtro por etapa y por
  campaña** en `/kpis`, el tablero del evento y los contactos.

### R2 · Router de entrada (carril B)
- Hoy el bot decide la ruta por el código `(c:…)` del enlace. Según la decisión de Ricardo (A-04), el cliente **no
  debe ver el código**: la ruta y la campaña se deciden por la **frase de entrada** de cada campaña.
- El router compara el primer mensaje con las frases de las campañas activas del número (sin distinguir
  mayúsculas ni tildes, y por «contiene»). Resultados:
  - frase de gratis → ruta gratis (bienvenida de la campaña gratuita);
  - frase de VIP → ruta VIP (datos de pago, sin repetir la información del evento);
  - ninguna → ruta **sin contexto** (bienvenida general del número, C2/C3).
- El código `(c:…)` se mantiene como **respaldo interno**: si llega, decide igual que hoy; si no llega, manda la frase.
- Si una frase coincide con dos campañas, gana la más larga; si empata, la campaña más reciente. El panel avisa del
  empate al guardar.

### R3 · Frases editables por campaña (carril A+B)
- La frase vive en el **saludo de WhatsApp** de la campaña o variante (`saludo_wa`). Se reutiliza ese campo y se
  agrega en `/variantes/:id` → Enlace de WhatsApp: «Frase de entrada», con el rol (gratis, VIP) y un aviso si choca
  con otra.
- El enlace y el QR se generan con la frase, **sin mostrar el código** al cliente. Cambiar la frase y guardar basta:
  la ruta nueva funciona sin tocar código ni reiniciar.

### R4 · Motor de flujos (carril B, acotado)
Ver «Alcance de R4».

## Alcance de R4

El Encargo pide un motor con disparador, espera, condición y acción **guardados como datos**. Lo que hoy se puede
hacer ampliando los recorridos y lo que queda para después:

| Pieza | En esta spec | Cómo |
|---|---|---|
| Disparador | **Sí, tres** | Primer mensaje con una frase (R2), inscripción confirmada, pago confirmado |
| Acción | **Sí, las que ya hace el recorrido** | Enviar texto, botones, imagen, video o documento; cambiar de paso; marcar etapa |
| Espera | **Sí, simple** | «Esperar N minutos u horas» como paso del recorrido, con la ventana de 24 h y el horario de contacto respetados. Usa el mismo mecanismo de la spec 036 (R5–R9) |
| Condición | **Sí, sencilla** | «Si respondió / no respondió», «si es cliente» (C8), «si la temperatura es X», con una rama «sí» y otra «no» |
| Editor | **Sí** | El editor «Conversación del bot» gana pasos de espera y de condición |
| Flujo de prueba | **Sí** | Se crea desde el panel, se ejecuta con un número de prueba y deja registro |
| Ramas libres, bucles, variables entre pasos, llamadas a otros sistemas | **Después** | Un motor genérico completo queda para el Sprint 2 en adelante, con el agente |
| Constructor visual (lienzo de nodos) | **Después** | Primero la lista de pasos editable |

R4 no crea tablas de flujos nuevas: amplía `recorrido_flujo` y `recorrido_version`.

## Preguntas para Kelin (por escrito, antes de programar)

- **Q1 (C1).** Para el segundo cerebro de cada marca: ¿nos pasas el documento «Sales Machine RENASER» con los textos?
  Los archivos de `vault/marcas` ¿los tomamos como punto de partida o los escribes de nuevo?
- **Q2 (C2).** ¿Qué hace cada propósito (ventas, eventos, seguimiento, soporte)? Proponemos: ventas orienta y vende;
  eventos inscribe y cobra entradas; seguimiento retoma a quien no respondió; soporte resuelve dudas y pasa a humano.
  ¿Es así? ¿Quieres otro propósito?
- **Q3 (C3).** ¿Qué es «tono»: una lista de opciones (cercano, formal, entusiasta…) o texto libre? ¿Cuántas notas
  de voz por número y para qué momentos (saludo, despedida, invitación)?
- **Q4 (C4).** Los 8 playbooks: ¿hay un texto de fábrica de Kelin para cada uno? Si no, ¿empezamos con los dos que
  ya existen (gratis y pagado) y armamos los demás con ejemplos tuyos?
- **Q5 (C4).** De los 6 playbooks nuevos (masterclass, retiro, cita uno a uno, venta de producto, fidelización,
  reactivación): ¿cuáles pasos y cuáles mensajes lleva cada uno? ¿Cuál quieres ver primero?
- **Q6 (R1).** ¿Quién marca las etapas **Cita** y **Cliente**? ¿Una persona con un botón, la agenda (al agendar la
  cita) y el pago de un programa (al comprarlo), o las tres?
- **Q7 (C7).** La agenda de citas: ¿calendario propio dentro del CRM o conectado a tu Google Calendar? ¿Un solo
  responsable (tú) o varios? ¿Cuántas horas de anticipación mínima para agendar? Y para la videollamada: ¿Zoom, Meet
  u otro, con un enlace fijo o uno por cita?
- **Q8 (C8).** ¿Qué es «cliente que ya compró»? ¿Quien pagó un programa de alto valor, quien pagó cualquier entrada
  VIP, o una lista que tú nos das (importada de un Excel)? ¿Cómo lo marcamos hoy: por teléfono?
- **Q9 (C6).** Biblioteca: ¿qué tipos y tamaños máximos necesitas (por ejemplo, imagen hasta 5 MB, video hasta 16 MB,
  PDF hasta 100 MB)? WhatsApp limita los videos a 16 MB. ¿Cómo se llaman las categorías: «ficha», «brochure», «audio
  de bienvenida»?
- **Q10 (R2).** Confirma las frases de las landings: gratis «Quiero mi entrada gratis», VIP «Quiero la experiencia
  VIP». ¿Son siempre iguales en todas las campañas o cambian por evento? ¿Qué pasa si la persona escribe algo
  parecido («quiero entrar gratis»)?
- **Q11 (R2).** En la ruta «sin contexto» (por ejemplo «hola»): ¿qué debe decir la bienvenida? ¿Mostramos las
  campañas activas del número para que elija?
- **Q12 (R4).** ¿Aceptas el alcance acotado del motor (espera y condición sencillas dentro de los recorridos) y que
  el motor genérico completo vaya después, con el agente?

## Orden de construcción

Cuatro entregas pequeñas. Cada una se muestra a Kelin al terminar y pasa por el arnés como su propia rama, con tres
carpetas de trabajo (bot, CRM y consola), un verificador independiente y su E2E.

| # | Entrega | IDs | Por qué en este orden |
|---|---|---|---|
| 1 | **Entrada por frase y etapas** | R2, R3, R1 | Es lo que más rápido ve Kelin: escribe «Quiero mi entrada gratis» y llega a su ruta; el panel muestra etapas y filtros. Ricardo ya decidió que el código no se vea. |
| 2 | **Marcas y números configurables** | C1, C2, C3 | Cada número con su marca, propósito y asistente; el cerebro de la marca llega al bot. Es la base de C4–C8. |
| 3 | **Variables, playbooks y flujos** | C5, C4, R4 | Con las variables listas se arman los playbooks; las esperas y condiciones del R4 los hacen útiles. |
| 4 | **Material, agenda y clientes** | C6, C7, C8 | Lo que no existe hoy y depende de respuestas de Kelin (Q7, Q8, Q9). Va al final para no bloquear lo demás. |

Cada entrega cierra con su E2E, en bases de ensayo y canal falso (nunca el número real):

| Entrega | E2E evento gratuito | E2E evento de pago |
|---|---|---|
| 1 | «Quiero mi entrada gratis» → bienvenida gratis; «hola» → sin contexto; el lead aparece en etapa Lead y se filtra por campaña | «Quiero la experiencia VIP» → datos de pago sin repetir el evento; la etapa pasa a Inscrito/VIP al confirmarse el pago |
| 2 | Dos números de la misma marca con propósitos distintos contestan distinto; el nombre del asistente cambia en la siguiente conversación | Marca «Paraíso RENASER» con cerebro propio: su agente no usa el de RENASER al hablar del cobro |
| 3 | Campaña gratuita creada desde el playbook solo con variables; un flujo de prueba con espera y condición se ejecuta | Campaña de pago creada desde el playbook; cambiar el enlace virtual y ver que el recordatorio envía el nuevo |
| 4 | El lead pide la ficha y la recibe; un cliente que escribe al número de eventos se trata como cliente | Cita pagada: agenda, confirmación, recordatorios 24 h y 1 h, reagendar si falta |

Cada entrega pasa antes `scripts/verificar.sh` en 0 y las pruebas de no romper lo que ya funciona (inscripción desde
landing, QR, check-in, recordatorios).

## Criterios de aceptación

Son las 12 pruebas de la tabla de requisitos, en el entorno de pruebas, más:

- **AC-13** Evento gratuito y evento de pago en cada entrega (regla del dueño).
- **AC-14** Un video de máximo 2 minutos por requisito con su prueba pasando (forma de entrega del Encargo).
- **AC-15** Nada de lo cargado por el equipo cambia: bienvenidas, recorridos, textos y botones de las campañas
  existentes siguen iguales después de las migraciones.
- **AC-16** Ninguna tabla nueva equivale a una existente (marcas, canales, negocios, flujos). Solo se agregan columnas,
  valores y las tablas de contenido nuevo (biblioteca, agenda).
- **AC-17** Ningún nombre, número, imagen, precio, enlace ni texto de marca queda escrito en el código.

## Fuera de alcance

- Seguimiento a quien no responde (R5–R9): spec 036.
- El agente con IA, sus herramientas y el segundo cerebro consultado por IA (R10–R18): Sprint 2.
- Pase a humano con alertas, pagos por pasarela con validación manual y agenda de Kelin (R19–R23): Sprint 3.
- Grupos, clases y testimonios (G1–G14).
- Coach, A/B, informe semanal y tablero por anuncio (R24–R28).
- Constructor visual de flujos y motor con ramas libres (ver «Alcance de R4»).
- Cambios a landings, flyers, QR y check-in, salvo para conectarlos.

## Aclaraciones

- **A-01** (Ricardo, 24/11/2026) Manda el Encargo. Lo que el Encargo no dice se le pregunta a Kelin.
- **A-02** (Ricardo, 24/11/2026) No se toca la configuración que el equipo ya cargó en las campañas (por ejemplo, el
  texto con «Valeria»).
- **A-03** (Ricardo, 24/11/2026, C3) El nombre visible del asistente se configura **por número**, como dice el
  Encargo. Los textos pueden usar la variable `{asistente}`. Las campañas que ya lo escriben a mano no se tocan.
- **A-04** (Ricardo, 24/11/2026, R2/R3) El cliente **no debe ver el código** `(c:…)` en el mensaje. La ruta (gratis,
  VIP, sin contexto) y la campaña se deciden por la **frase de entrada** de cada campaña, editable en el panel. El
  código queda solo como respaldo interno.
- **A-05** (Ricardo, 24/11/2026) No se crean tablas paralelas (`brands`, `channels`, `deals`, `flows`…): se amplían
  `marca`, `cuenta_canal`, `campana`, `recorrido` e `interesado` / seguimiento.
