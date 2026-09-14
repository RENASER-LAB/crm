# Requisitos del cliente + cómo funciona el sistema

---

# PARTE 1 — Lo que hay que pedirle al cliente

> Ordenado por urgencia. El Bloque 1 bloquea producción; sin eso no existe el sistema fuera de la demo.

## Bloque 1 — Accesos (bloqueantes)

1. **¿Tienen Meta Business Manager (Business Portfolio)?** Si sí, el **ID**. Si no, hay que crearlo y lo debe crear el dueño del negocio, no nosotros.
2. **¿El negocio ya está verificado ante Meta?** Si no, necesitamos quién puede reunir:
   - Ficha RUC de SUNAT o ficha de constitución
   - Comprobante de domicilio a nombre de la empresa
   - **Web con dominio propio** (Meta la verifica; no sirve un Linktree ni una página de Facebook)
   - Correo corporativo con ese dominio (**no Gmail**)
3. **Acceso de administrador o socio** en el Business Manager para nuestro equipo.
4. **Página de Facebook e Instagram** del negocio, vinculadas al portfolio.
5. **Cuenta publicitaria con método de pago activo** (para las campañas y el Click-to-WhatsApp).

## Bloque 2 — El número de WhatsApp

6. **¿Qué número van a usar?** Tiene que ser **dedicado al sistema**.
7. **¿Ese número está hoy en uso en WhatsApp normal o en la app WhatsApp Business?**
   > ⚠️ Advertirlo con claridad: si lo está, hay que **darlo de baja de la app** para migrarlo a la API, y **se pierde el historial de chats**. Es el punto donde más clientes se sorprenden. Si es el número que usan a diario para atender, conviene conseguir uno nuevo.
8. **¿Con qué nombre quieren que aparezca?** (display name — pasa revisión de Meta y debe corresponder al negocio).
9. **¿Quién atiende cuando alguien responde algo que el bot no maneja?** Tiene que haber una persona; la gente responde preguntas reales.

## Bloque 3 — Legal (Ley 29733)

10. **¿Tienen política de privacidad publicada?** URL. La necesitamos para la landing y para Meta.
11. **La base de contactos actual (el Excel / Sheets): ¿esas personas dieron consentimiento explícito para recibir WhatsApp del negocio?**
    > ⚠️ **La pregunta más importante de toda la lista.** Si la respuesta es "no" o "no sabemos", **esa base no se puede usar**. Importar una lista sin opt-in es la causa número uno de degradación y baneo, y bajo la Ley 29733 expone a multas de hasta 100 UIT (más de S/ 515.000). Hay que reconstruir la base con opt-in nuevo.
12. **¿Quién es el responsable de datos personales ante la ANPD?**
13. **¿Cuánto tiempo quieren conservar los datos** después del evento?

## Bloque 4 — El evento y el contenido

14. **Fechas y horarios exactos**, y **la dirección precisa de la sede** (para el pin de ubicación).
15. **¿Es un evento de varios días? ¿La gente elige a qué días viene?**
16. **¿Cuántos asistentes esperan?**
    > Define la planificación de tier: una cuenta nueva solo alcanza **250 destinatarios únicos cada 24 h**, y sube a 2.000 recién tras la verificación. Si esperan 3.000 personas, hay que escalar el número **semanas antes**.
17. **¿Cuántos recordatorios quieren y a qué hora?** (nuestra propuesta: −2 h, −1 h con ubicación, −30 min con el QR).
18. **Texto y tono de los mensajes.** ¿Tutean o ustedean? ¿Formal o cercano?
19. **¿El evento incluye venta de alcohol?**
    > Si sí, las plantillas no pueden promocionarlo. Los recordatorios de asistencia no tienen problema; un "2x1 en tragos" es rechazado por Meta.
20. **Logo, colores y tipografía** de la marca.

## Bloque 5 — Operación

21. **¿Presupuesto mensual para mensajes?** En producción cada mensaje se paga: los recordatorios (Utility) son ~10x más baratos que los promocionales (Marketing).
22. **¿Quién aprueba el texto de las plantillas** antes de enviarlas a revisión de Meta?
23. **¿Son eventos recurrentes o uno solo?** Cambia si vale la pena invertir en escalar el tier del número.

---

## Lo que hay que advertirle al cliente (antes de que pregunte)

| Realidad | Por qué importa |
|---|---|
| La verificación de negocio toma **de 2 a 5 días hábiles**, y hasta semanas si falta documentación | No se puede lanzar una campaña "para el viernes" |
| El número empieza limitado a **250 destinatarios únicos / 24 h** | Se escala con anticipación, no el día del evento |
| Cada plantilla se aprueba una por una y **casi la mitad rebota** al primer intento | El texto se congela con días de margen, no la noche anterior |
| Migrar un número a la API **borra el historial de chats** | Mejor usar un número nuevo |
| **Sin opt-in no hay sistema** | No es una formalidad: es la condición de que el canal exista |

---

# PARTE 2 — Cómo funciona, de corrido

## Antes de todo: la configuración

Todo empieza días antes, cuando alguien de marketing abre Obsidian. No abre un panel de administración ni pide nada a un desarrollador: abre una nota. Ahí está la ficha del evento — el nombre, las fechas, la sede — y debajo, el texto exacto de cada mensaje que va a recibir la gente y cuántas horas antes se manda cada uno.

Si quieren que el recordatorio salga 3 horas antes en lugar de 2, cambian un número. Si quieren que el saludo sea más cercano, editan la línea. Guardan, y el sistema ya trabaja con eso. Como las notas viven en Git, queda registrado quién cambió qué y se puede volver atrás si un cambio salió mal.

## La captación

Sale la campaña en TikTok, Instagram y Facebook.

Alguien la ve, le interesa, y toca el botón. Cae en una landing corta: su nombre, su teléfono, y una casilla que tiene que marcar **él mismo** — no viene marcada — donde dice con claridad que acepta recibir mensajes del negocio por WhatsApp.

Esa casilla no es burocracia. Es lo único que vuelve legal todo lo que viene después, así que el sistema guarda el momento exacto, la IP y el texto literal que esa persona aceptó. Si algún día alguien reclama, hay prueba.

## El primer contacto

Segundos después le llega el primer WhatsApp. No es un mensaje genérico: la saluda por su nombre, le dice a qué evento se registró y le pregunta si confirma su asistencia. Abajo, dos botones: **Confirmo** / **No podré**.

Mientras tanto, por dentro, el sistema ya le armó una línea de tiempo personal. Sabe que a tal hora le toca el recordatorio, a tal otra la ubicación, y a tal otra el código de entrada. Esa línea de tiempo queda esperando sola, sin que nadie tenga que acordarse de nada.

**Si toca "No podré"**, toda esa línea de tiempo se borra. No recibe nada más. Eso importa por dos razones: porque es lo que la persona pidió, y porque cada mensaje no deseado es un bloqueo potencial, y los bloqueos degradan la reputación del número hasta dejarlo inservible.

**Si el evento dura varios días**, recibe un formulario que se abre **dentro de WhatsApp**, sin mandarla a ninguna web: marca los días a los que quiere venir, envía, y el sistema le arma los recordatorios solo de esos días.

## El día del evento

**Dos horas antes** llega el recordatorio — pero solo si no había confirmado ya. Si ya confirmó, se le ahorra el mensaje. Menos ruido para ella, menos costo para el negocio, menos riesgo de que bloquee. Las tres cosas a la vez.

**Una hora antes**, el recordatorio con la ubicación: un pin que le abre el mapa directamente.

**Media hora antes**, el código QR, como imagen.

Ese QR **no lleva su nombre ni su teléfono adentro**. Un QR es texto que cualquiera puede leer apuntando un celular; si lleva datos personales, es una filtración servida. Lo que lleva es un código sin significado, firmado criptográficamente. El nombre aparece recién cuando el sistema lo resuelve al validarlo.

## La puerta

En la entrada, alguien del staff con un celular abre una página web y escanea.

La página **verifica la firma en el propio teléfono, sin internet** — porque el wifi de un local lleno de gente es lo primero que falla, y una cola detenida en la puerta arruina el evento. En pantalla sale verde con el nombre. Si alguien intenta usar el mismo QR dos veces, sale amarillo: ya entró. Los escaneos se guardan en el teléfono y se sincronizan solos cuando vuelve la señal.

## Después del evento

Cuando termina, el sistema sabe exactamente **quién entró** — no quién se registró, quién efectivamente entró. A esos, y solo a esos, les llega el mensaje de agradecimiento con una encuesta que también se abre dentro de WhatsApp: una calificación y dos preguntas abiertas.

Ahí entra el agente. Lee las respuestas de texto libre, las agrupa por tema, detecta el tono y escribe un resumen en prosa. Ese resumen aparece como una nota nueva en el mismo Obsidian donde marketing configuró el evento.

Al día siguiente abren el vault y tienen la conclusión escrita — "la mayoría valoró la puntualidad, tres personas se quejaron del sonido en la sala B" — en vez de un Excel con 300 filas de texto libre que nadie va a leer.

## Y el ciclo se cierra

Quien asistió y calificó bien es la audiencia natural del próximo evento. Ese dato vuelve a alimentar las campañas: a quién volver a invitar, qué mensaje funcionó, qué día se llenó.

## En cualquier momento

Si en cualquier punto la persona escribe **BAJA**, todo se detiene. Los recordatorios pendientes se cancelan, no recibe nada más, y queda registrado que pidió salir. Es lo que exige la ley, y es lo que evita que el número termine bloqueado por medio Arequipa.
