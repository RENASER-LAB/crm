# Plan del proyecto

Sistema de seguimiento de asistentes a eventos por WhatsApp.

---

## Qué hace el sistema

La persona ve el anuncio, deja sus datos y acepta recibir mensajes.
El sistema le escribe para que confirme, le recuerda antes del evento, le manda la ubicación y su código de entrada.
En la puerta se escanea su código.
Al terminar, le pide su opinión y entrega un resumen escrito de lo que dijo la gente.

---

## ¿Dónde está el chatbot?

**El chatbot no es una etapa: son tres partes trabajando juntas.**

| Parte del chatbot | Qué hace | Etapa | Quién |
|---|---|---|---|
| **El que habla** | Envía y recibe los mensajes de WhatsApp | 2 | Persona 1 |
| **El que se acuerda** | Decide a qué hora escribirle a cada uno, y cuándo no | 3 | Persona 4 |
| **El que responde** | Contesta preguntas: horario, ubicación, reenviar el código | 5 | Persona 4 |

Lo que la gente percibe como "el chatbot" —los mensajes que llegan solos a la hora correcta— es sobre todo **la etapa 3**, no la 5.
La etapa 5 es el añadido: que además sepa contestar cuando le preguntan.

---

## Las seis etapas

**Etapa 1 — Las personas y sus permisos** · *Persona 2*
Registrar quién es cada persona, a qué evento y qué días viene, y guardar el permiso que dio para escribirle.
Si alguien pide no recibir más mensajes, queda bloqueado para siempre, aunque se vuelva a registrar.

**Etapa 2 — La conexión con WhatsApp** · *Persona 1, con Persona 2*
Poder enviar y recibir mensajes.
Incluye un filtro por el que pasa **todo** mensaje antes de salir: revisa que la persona dio permiso, que no pidió la baja, y que WhatsApp permite ese envío en ese momento. Nada sale sin pasar por ahí.

**Etapa 3 — La agenda** · *Persona 4*
Que el sistema se acuerde solo.
Cuando alguien confirma, queda anotado a qué hora escribirle: dos horas antes, una hora antes, y media hora antes con su código.
También sabe cuándo **no** escribir: si ya confirmó, se le ahorra el recordatorio.

**Etapa 4 — La entrada al evento** · *Personas 4, 2 y 3*
Un código distinto por cada día.
Lleva un sello imposible de falsificar y no contiene datos personales.
El celular de la puerta lo valida sin internet. Si alguien intenta usarlo dos veces, avisa.
Se puede dejar entrar a alguien a mano, anotando el motivo.

**Etapa 5 — El asistente que responde** · *Persona 4*
Contesta las preguntas frecuentes: horario, ubicación, reenviar el código.
Solo esas. Cualquier otra cosa pasa a una persona del equipo.
También lee las opiniones del final y escribe el resumen.

**Etapa 6 — Salir a producción** · *los cuatro*
Verificar la empresa ante WhatsApp, pasar al número definitivo y ampliar poco a poco el límite de mensajes diarios.

---

## Por qué ese orden

Sin las etapas 1 a 4 no hay producto.
Sin la etapa 5, sí lo hay.
Por eso la parte que conversa va casi al final, aunque sea la más llamativa.

---

## Quién hace qué

**Persona 1 — WhatsApp**
La cuenta ante Meta, los permisos, los mensajes aprobados, y que todo salga y entre bien.
Empieza primero: los mensajes necesitan aprobación de WhatsApp y eso tarda.

**Persona 2 — Los datos y las reglas**
Quién es cada persona, qué permiso dio, en qué situación está, y quién entró al evento.
También el filtro que revisa cada mensaje antes de enviarlo.

**Persona 3 — Las pantallas**
La página de registro, el lector de códigos de la puerta y la pantalla del equipo para buscar gente y reenviar códigos.

**Persona 4 — La agenda, los códigos y el asistente**
Que el sistema se acuerde de escribir a la hora correcta, los códigos de entrada, y el resumen de opiniones.

---

## Qué necesitamos de ustedes

**Urgente**
- Cuenta de empresa en Meta, y si ya está verificada.
- Qué número de WhatsApp van a usar. Si hoy lo usan a diario, conviene uno nuevo: al pasarlo al sistema se pierde el historial de chats.
- Su base de contactos actual: ¿esas personas dieron permiso para recibir WhatsApp? Si no, no se puede usar.
- Cuántos asistentes esperan.
- Quién responde cuando alguien pregunta algo que el sistema no cubre.

**Antes del evento**
- Fechas, horarios y dirección exacta.
- Cuántos recordatorios quieren y a qué hora.
- El texto y el tono de los mensajes.
- Logo y colores.
- Si el evento vende alcohol (WhatsApp no permite promocionarlo).

---

## Fechas

**16 de septiembre: demostración.**

El sistema no puede estar en producción ese día. WhatsApp exige verificar la empresa con documentos legales y esa revisión tarda entre dos días y varias semanas. No hay atajo.

Lo que se muestra es **el sistema completo funcionando de verdad**, sobre un número de prueba que WhatsApp entrega gratis y sin trámites. Manda mensajes reales. La única limitación es que llega a cinco números registrados antes.

Cuando la empresa esté verificada, se cambia un dato y el mismo sistema atiende a todos.

---

## Tres cosas que conviene saber desde ahora

**El permiso es la base de todo.** Sin él no se puede escribir a nadie. En Perú, enviar publicidad sin autorización tiene multas de más de medio millón de soles.

**WhatsApp limita cuánta gente se puede contactar por día.** Un número nuevo empieza en 250 personas cada 24 horas. Ese límite sube con el uso, pero toma semanas. Si esperan 3.000 asistentes, hay que prepararlo con tiempo.

**Cada mensaje enviado se paga.** Los recordatorios son la categoría barata y varios son gratis. Por eso el sistema evita mandar mensajes de más: es mejor experiencia y menos costo.
