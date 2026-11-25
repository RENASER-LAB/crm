# Guía del Sales Machine en el CRM RENASER

Qué logras con cada pieza, dónde se configura en el panel y cómo la pruebas tú mismo. Todo se configura desde el panel,
sin tocar código. Las pruebas se hacen en el entorno de pruebas o con un número de ensayo, nunca con leads reales.

> Estado al 25/11/2026: Sprint 1 completo (PR #117 en producción; #118, #121, #122 y #123 por fusionar) y Sprint 2
> (agente con IA) en su PR. Orden de fusión: #116 → #118 → #121 → #122 → #123 → Sprint 2. Despliegue: bot → CRM → consola.

---

## 1. Entrada por frase y etapas (R1–R3, PR #118)

| Qué logras | Dónde se hace | Cómo lo pruebas |
|---|---|---|
| El lead entra a la campaña correcta escribiendo la frase de la landing, **sin ver ningún código** | Campaña → Enlace de WhatsApp → **Frase de entrada** | Escribe al número «Quiero mi entrada gratis» → recibe la bienvenida de esa campaña |
| Cambiar la frase y que funcione al instante | La misma pantalla: cambia la frase y guarda | Escribe la frase nueva → entra; la vieja ya no |
| El panel avisa si dos campañas tienen frases que chocan | Al guardar la frase | Pon la misma frase en dos campañas → sale el aviso |
| Marcar a mano las etapas **Cita** y **Cliente**, y filtrar por etapa y campaña | **Oportunidades** y **Contactos** → filtros de etapa y campaña | Marca a alguien como Cita → aparece en esa columna y en el filtro |

## 2. Seguimiento a quien no responde (R5–R9, PR #117, en producción)

| Qué logras | Dónde se hace | Cómo lo pruebas |
|---|---|---|
| El bot vuelve a escribir a quien no respondió: a los 15 min, 3 h y 20 h; con plantilla el día 2 y el día 4 | Campaña → Conversación del bot → **Seguimiento si no responde** (encender y escribir los textos) | Escribe y no respondas → llegan los mensajes en esos tiempos (en pruebas, con tiempos acelerados) |
| Nada sale fuera del horario ni a quien pidió no recibir mensajes | Ajustes → horario y topes de contacto | Un mensaje programado a las 11 p. m. sale al día siguiente en horario |

Está **apagado** hasta tener los textos de Kelin. Para enviar 3 por día hay que subir los topes en Ajustes.

## 3. Marcas, números y asistente (C1–C3, PR #121)

| Qué logras | Dónde se hace | Cómo lo pruebas |
|---|---|---|
| Cada marca con su **logo, voz y segundo cerebro** (preguntas y respuestas propias) | **Marcas** → la marca → Identidad y Cerebro | Carga en Paraíso una respuesta distinta a la de RENASER → cada número contesta con la suya |
| Cada número con su **marca** y su **uso** (ventas, eventos, seguimiento, soporte) | **Ajustes → Números** → Editar | Dos números de la misma marca con usos distintos responden distinto al mismo mensaje |
| El **asistente** de cada número: nombre, tono, foto y notas de voz | Ajustes → Números → bloque Asistente | Cambia el nombre → la siguiente conversación usa el nombre nuevo (escribe `{asistente}` en los textos) |

Las campañas con «Valeria» escrito a mano no cambian.

## 4. Variables, playbooks y flujos (C5, C4, R4, PR #122)

| Qué logras | Dónde se hace | Cómo lo pruebas |
|---|---|---|
| El **enlace de la masterclass** por día; si lo cambias, el recordatorio manda el nuevo | Campaña → Días → **Enlace de la sesión** (modalidad Virtual o Mixta) | Cambia el enlace → el siguiente recordatorio trae el nuevo |
| Ver qué variables de la campaña están listas y cuáles faltan | Campaña → **Variables** | Deja el precio vacío → sale «Falta» con el botón para completarlo |
| Crear una campaña **desde un playbook**, llenando solo sus variables | Alta de evento → **Empezar desde un playbook** | Elige «Evento gratuito», llena fecha y lugar → la campaña nace con su conversación |
| Editar los modelos de fábrica | **Playbooks** | Los 6 nuevos salen «Sin contenido todavía» hasta tener los textos de Kelin |
| **Flujos simples**: disparador (frase, inscripción, pago), espera, «si respondió / si no» y acción | Campaña → Conversación del bot → **Automatizaciones** | Arma un flujo, usa **Simular** (no envía nada) o **Ejecutar con una persona** de prueba |

Los flujos nacen apagados y respetan la ventana de 24 h, el horario, los topes y las bajas. La campaña debe estar
**activa** para simular.

## 5. Material, agenda y clientes (C6–C8, PR #123)

| Qué logras | Dónde se hace | Cómo lo pruebas |
|---|---|---|
| **Biblioteca de material** por marca (imagen, video, audio, PDF, enlace) que el bot envía cuando se lo piden | Marcas → la marca → **Material** (con palabras clave) | Sube «Ficha del lote» con la palabra «ficha» → escribe «mándame la ficha» → llega el PDF |
| **Agenda de citas** con responsable, horarios, duración y enlace de videollamada | Marcas → la marca → **Agendas** | El lead elige un horario por chat → confirmación, recordatorios 24 h y 1 h, preparación y botón para reagendar |
| Cobro de la cita: sin cobro, pagar antes o reservar y pagar después | La agenda → **Cobro de la cita** | Con cobro, el bot pasa a una persona para coordinar el pago; la cita queda «Pago pendiente» |
| Conectar la agenda con **Google Calendar** | La agenda → **Google Calendar** → Conectar | Requiere las credenciales de Google en el servidor (apagado por defecto) |
| Reconocer al **cliente que ya compró** | Marcas → la marca → **Clientes** (a mano o CSV) y en la campaña «Marcar como cliente al pagar» | Un cliente que escribe al número de eventos no recibe la bienvenida de lead nuevo |
| **Un solo historial** por persona en todos los números de la marca | **Contactos** → la ficha → Historial por marca | Escribe a dos números de la misma marca → un solo historial |

Para activar una agenda hacen falta las 5 plantillas de Meta: `cita_confirmacion`, `cita_recordatorio_24h`,
`cita_recordatorio_1h`, `cita_preparacion` y `cita_reagendar`.

## 6. Agente con IA (R10–R18, Sprint 2)

| Qué logras | Dónde se hace | Cómo lo pruebas |
|---|---|---|
| El agente responde con las **instrucciones y el cerebro** de la marca, editables, con **versiones** para volver atrás | Marcas → la marca → **Agente** (instrucciones, textos, versiones) y documentos del cerebro | Cambia un dato del cerebro → la siguiente respuesta lo usa; «Restaurar» vuelve a la versión anterior |
| Recuerda lo que el lead dijo antes | Automático (lee el historial) | Di tu negocio hoy → mañana el agente lo menciona sin volver a preguntar |
| Junta mensajes seguidos y responde en burbujas cortas con «escribiendo…» | Ajustes → Números → Agente (espera en segundos) | Manda 3 mensajes en 5 s → una sola respuesta, burbujas de 3 líneas o menos |
| Usa las 10 herramientas: inscribir, VIP, datos de pago, captura, grupo, calificar, etapa, pase a humano, cita, detener | Automático, con reglas en el código | Cada acción aparece en el historial de la persona |
| No inventa: lo que no está en el cerebro pasa a una persona | Automático | «¿Hay estacionamiento?» → pasa a una persona |
| No niega ser asistente | Textos del agente | «¿Eres un bot?» → «Soy el asistente del equipo…» |
| Si la IA falla o tarda más de 20 s, responde el bot de botones y pasa a una persona | Automático | Apaga la sesión de ChatGPT → el lead igual recibe respuesta |
| Encender o apagar el agente por número, y ver el estado de ChatGPT | **Ajustes → Números** → Agente IA | El interruptor solo funciona si el servidor tiene `RENASER_AGENTE_ENCENDER_PERMITIDO=true` |

**Reglas fijas:** nunca da el precio del programa, nunca promete resultados, nunca valida pagos (siempre pasa a
humano) y nunca guarda datos de salud.

### Vincular tu cuenta de ChatGPT (al desplegar)

1. El servidor del CRM debe estar prendido.
2. Inicia sesión con ChatGPT **solo para el chat**, en una sesión aparte de la del analista y de las landings. Los pasos
   están en `deploy/agentes-suscripcion.md`, sección «Chat de ventas». La contraseña la escribes tú.
3. Revisa en Ajustes → Números que el estado diga «ChatGPT conectado».
4. Activa `RENASER_AGENTE_ENCENDER_PERMITIDO=true` y enciende el agente en **un** número de prueba.
5. Sin tu OK, el chat **no** usa la clave de pago (`AGENTE_CHAT_RESPALDO_CLAVE=false`).

**Riesgos que decides tú:** usar una suscripción personal de ChatGPT para atender clientes puede chocar con los términos
de OpenAI y tiene topes no garantizados. Los mensajes de los leads pasan por OpenAI, así que conviene mencionarlo en el
aviso de privacidad (Ley 29733).

---

## Lo que falta de otros

- **Kelin:** textos del seguimiento, número de prueba, documento «Sales Machine RENASER», textos de los 6 playbooks,
  definición de responsables y horarios de la agenda, y los 50 casos difíciles de la prueba de calidad.
- **Meta:** aprobar las plantillas de citas y `ultimo_aviso_evento`.
- **Despliegue:** sumar a la credencial del bot los scopes `crm:material:read`, `crm:agenda:write` y `crm:agente:write`.
