# Qué estamos haciendo y qué le toca a cada uno

Documento para los cuatro. Sin tecnicismos. Si algo acá no se entiende, está mal escrito — avisen y lo arreglo.

---

## 1. El problema en una frase

Una empresa organiza eventos presenciales y los promociona en TikTok, Instagram y Facebook. Hoy, una vez que alguien se interesa, **nadie le hace seguimiento**. Se registra y se olvida. No sabe llegar, no confirma, no aparece, y nadie se entera de por qué.

Nosotros vamos a construir el sistema que acompaña a esa persona desde que ve el anuncio hasta que da su opinión al final.

---

## 2. La historia completa, de principio a fin

Imaginemos a María.

María ve un anuncio en Instagram y le interesa. Toca el botón y llega a una página sencilla donde deja su nombre y su teléfono, y marca una casilla que dice que acepta recibir mensajes de la empresa por WhatsApp. **Ella tiene que marcarla**; no viene marcada de antes.

A los pocos segundos le llega un WhatsApp. La saluda por su nombre, le dice a qué evento se registró y le pregunta si confirma que va a ir. Abajo hay dos botones: *Confirmo* y *No podré*.

Si toca *No podré*, no recibe nada más. Se acabó.

Si el evento dura varios días, le llega un formulario que se abre dentro del mismo WhatsApp — no la mandamos a ninguna página — donde marca a qué días quiere venir.

El día del evento:

- **Dos horas antes** le llega un recordatorio. Pero si ya había confirmado, no se lo mandamos: le ahorramos el mensaje.
- **Una hora antes**, otro recordatorio, esta vez con la ubicación: un punto que le abre el mapa.
- **Media hora antes**, su código QR, como una imagen.

En la puerta, alguien del equipo del evento tiene un celular con una pantalla que lee códigos. Escanea el de María, aparece su nombre en verde, y entra.

Cuando el evento termina, le llega un mensaje de agradecimiento con tres preguntas: qué le pareció, qué estuvo bien, qué mejoraría. También se responde dentro de WhatsApp.

Al día siguiente, el equipo de marketing abre sus notas y encuentra un resumen escrito: *"la mayoría valoró la puntualidad, tres personas se quejaron del sonido en la sala B"*. No una hoja de cálculo con trescientas respuestas sueltas que nadie va a leer.

**Eso es todo el sistema.** Si entienden la historia de María, entienden el proyecto.

---

## 3. Cinco cosas que no se negocian

Estas no son detalles. Si alguna falla, el proyecto se cae.

**1. Nadie recibe un mensaje sin haberlo aceptado.**
La casilla que marca María es lo único que hace legal todo lo demás. Guardamos el momento exacto en que la marcó y el texto que aceptó. En Perú, mandar publicidad sin permiso tiene multas de más de medio millón de soles.

**2. Si alguien dice "BAJA", se detiene todo. Para siempre.**
No recibe un mensaje más, ni aunque se vuelva a registrar. Y no es solo por respeto: en WhatsApp, cuando la gente bloquea a un número, ese número pierde reputación hasta quedar inservible. Un usuario que quiere salir y no puede, bloquea.

**3. El código QR no lleva datos personales adentro.**
Un QR es texto que cualquiera puede leer apuntando su celular. Si le metemos el nombre y el teléfono de María, estamos regalando sus datos a quien saque una foto. Lleva un código sin significado; el nombre lo averigua el sistema al validarlo.

**4. En la puerta tiene que funcionar sin internet.**
El wifi de un local lleno de gente es lo primero que falla. Si el escáner depende de internet, se arma una cola y el evento arranca mal. Tiene que poder validar el código con el celular solo.

**5. Lo que se configura, se configura sin tocar código.**
Los textos de los mensajes y a qué hora se mandan viven en unas notas que marketing puede editar. Si mañana quieren el recordatorio 3 horas antes en vez de 2, cambian un número en la nota. No nos llaman a nosotros.

---

## 4. Las cuatro decisiones que ya tomamos

**Un código QR por cada día.** Si María viene el viernes y el sábado, recibe dos códigos distintos. El del viernes no le sirve el sábado.

**Se puede dejar entrar a alguien a mano.** A María se le puede quedar el celular sin batería. La persona de la puerta puede marcarla como presente desde una pantalla, pero tiene que escribir por qué. Queda anotado que fue manual.

**El registro se cierra 15 minutos antes de que empiece.**
Esto trae una consecuencia que hay que resolver: el QR se manda 30 minutos antes. Si alguien se registra entre esos dos momentos, ese envío **ya pasó**. La regla es: si cuando programamos un envío la hora ya pasó, se manda de inmediato. Sin esto, entra gente sin código.

**Un código vencido no sirve.** Termina el día del evento, deja de funcionar. Si de verdad esa persona tiene que entrar, se usa la entrada manual.

---

## 5. Qué le toca a cada uno

Cada persona es dueña de una parte. **Nadie toca la parte de otro.** Si necesitas algo de otra parte, se lo pides y él lo construye — no entras tú a modificarlo.

---

### P1 — El que habla con WhatsApp

**Eres dueño de:** todo lo que sale y entra por WhatsApp.

Construyes la pieza que manda los mensajes y la que recibe las respuestas de la gente. Cuando María toca *Confirmo*, esa respuesta llega a tu parte, y tú le avisas al resto: "María confirmó". Los demás no necesitan saber cómo funciona WhatsApp por dentro; solo escuchan tu aviso.

**Tu trabajo más urgente, hoy:** WhatsApp no deja mandar cualquier texto. Cada mensaje tiene que estar aprobado por ellos antes, y esa revisión tarda entre media hora y un día entero. **Casi la mitad se rechaza al primer intento.** Si los mandamos mañana y rebotan, no llegamos a la entrega.

También eres el dueño de las cuentas: la de Meta, los permisos, los números de prueba. Si algo de eso falla, el equipo entero se queda sin canal.

**Lo que nadie más puede hacer por ti:** registrar los 5 números que van a recibir los mensajes en la demo. Cada persona tiene que confirmar un código desde su celular. Si lo dejas para el día de la entrega y alguien no contesta, esa persona no ve nada.

---

### P2 — El que guarda la verdad

**Eres dueño de:** los datos y las reglas de qué puede pasar.

Tu parte responde a las preguntas importantes: ¿quién se registró? ¿aceptó recibir mensajes y cuándo exactamente? ¿confirmó? ¿entró al evento? ¿pidió que no le escribamos más?

Lo más delicado que construyes son **las situaciones en las que puede estar una persona** y cómo pasa de una a otra. María empieza como *registrada*, pasa a *confirmada* cuando toca el botón, y a *asistió* cuando escanean su código. De *pidió la baja* no se sale nunca, ni aunque se vuelva a registrar.

Una regla clave de tu parte: **si el mismo código se escanea dos veces, la segunda no cuenta**. Alguien puede pasar su celular a un amigo para que entre con el mismo código. La pantalla tiene que decir "esta persona ya entró" y a qué hora.

**Tu tarea más importante del primer día** no es la más complicada: es publicar rápido las direcciones que P3 necesita para conectar su pantalla, aunque al principio devuelvan datos inventados. Mientras eso no exista, P3 no puede avanzar. Hazlo en la primera hora y después construye la lógica de verdad.

---

### P3 — El que hace las pantallas

**Eres dueño de:** todo lo que ve una persona, sea María o alguien del equipo del evento.

Son tres pantallas:

**La página de registro.** Corta: nombre, teléfono y la casilla de aceptación. La casilla es lo más importante de toda la página, aunque parezca un detalle: **no puede venir marcada**, y al lado tiene que verse claramente de qué empresa va a recibir mensajes.

**El lector de códigos en la puerta.** Esta es la pantalla más exigente del proyecto, aunque sea la más simple de ver. La usa una persona parada, con una cola de gente esperando, con una sola mano, con poca luz, y a veces sin internet. Tiene que decir tres cosas y que se lean a dos metros de distancia: **verde con el nombre** (pasa), **amarillo** (ese código ya entró, y a qué hora), **rojo** (no sirve).

**La pantalla del equipo.** Para buscar a alguien por su nombre, ver si confirmó, reenviarle el código si lo perdió, o dejarlo entrar a mano.

**Lo que nadie puede hacer por ti:** entender que esa pantalla de la puerta se usa bajo presión. Si dudas un segundo de qué color estás viendo, está mal diseñada.

---

### P4 — El que se acuerda de todo

**Eres dueño de:** el tiempo, los códigos QR y el resumen final.

Esta es la parte que hace que el sistema parezca inteligente. Cuando María confirma, tu parte anota: "a esta persona hay que escribirle a tal hora, a tal otra, y mandarle su código a tal otra". Y después se acuerda sola, sin que nadie esté pendiente.

También decide **cuándo NO mandar**. Si María ya confirmó, no le mandamos el recordatorio de dos horas antes. Si pidió la baja, se borra todo lo que estaba pendiente para ella. Esa cancelación es de las cosas que mejor se ven en una demostración: la persona dice que no va, y los mensajes futuros desaparecen.

Construyes también **los códigos QR**: el código en sí y la firma que impide que alguien se fabrique uno falso. La firma funciona como un sello que solo nosotros podemos poner, pero que cualquiera puede comprobar — por eso el celular de la puerta puede verificarlo sin internet.

Y construyes **la parte que lee las notas de marketing**: los textos y los horarios no están escritos en el programa, están en unas notas que ellos editan. Tu parte las lee y hace lo que digan. Si alguien deja un horario hardcodeado en el código, rompió la promesa central del proyecto.

Por último, **el resumen de opiniones**: cuando llegan las respuestas de la encuesta, le pides a una inteligencia artificial que las lea, las agrupe por tema y escriba un párrafo. Ese párrafo aparece como una nota nueva para marketing.

---

## 6. Cómo trabajamos sin estorbarnos

El riesgo más grande de ser cuatro no es que falte tiempo: es que tres estén esperando al cuarto.

**La solución es una reunión de hora y media, al principio, los cuatro juntos.** Ahí acordamos por escrito cómo se piden las cosas entre las partes. Por ejemplo: "para mandar un mensaje se pide así, con estos datos". Una vez acordado, cada uno puede construir su parte **como si las otras ya estuvieran listas**.

El truco concreto: mientras P1 termina la conexión real con WhatsApp, los demás usan una versión de mentira que, en vez de mandar el mensaje, lo escribe en pantalla. Funciona igual para efectos de construir. Cuando P1 termina, se cambia una sola línea y empieza a mandar de verdad. **Nadie tuvo que esperar.**

Tres reglas más:

- **Nadie edita el código de otro.** Si necesitas algo, lo pides.
- **Subimos nuestro trabajo al menos dos veces al día.** Si alguien trabaja tres días sin subir nada, juntar todo al final es un infierno.
- **Cada cambio lo revisa alguien de otra parte.** Es lo único que evita que terminemos siendo cuatro islas que no se entienden.

---

## 7. Las fechas

**16 de septiembre: la entrega.**

Hay algo que hay que decir de frente: **el sistema no puede estar en producción ese día, y no es culpa nuestra.** WhatsApp exige verificar la empresa con documentos legales, y esa revisión tarda entre dos días y varias semanas. No hay atajo — el que existe (usar programas no oficiales) hace que bloqueen el número en pocas semanas.

Lo que sí entregamos es **el sistema completo funcionando de verdad**, sobre un número de prueba que WhatsApp da gratis y sin trámites. Manda mensajes reales de WhatsApp. La única limitación es que solo llega a 5 números que registramos antes. Para mostrarlo, sobra.

Cuando la empresa esté verificada, **cambia un dato de configuración**. El código es el mismo.

**El 16 por la mañana no se programa nada nuevo.** Se ensaya dos veces completo y se corrige solo lo que falle en el ensayo. Esta regla es la que salva entregas.

---

## 8. Si te quedas atascado

Avisa el mismo día, no al siguiente. En dos días, medio día perdido es el 25% del tiempo de una persona.

Y si algo de este documento no te cuadra con lo que estás construyendo, dilo. Probablemente el documento esté mal.
