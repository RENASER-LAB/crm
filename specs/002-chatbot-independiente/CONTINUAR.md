# Chatbot independiente: dónde quedó y cómo continuar

> Traspaso del 05/10/2026. **Nada de esto está en producción.** Vive en la rama `new-chatbot`
> (no en `main`) y solo se probó en local, con WhatsApp y CRM de ensayo. No se ha mandado ningún
> mensaje real. La spec, el plan y las tareas de esta carpeta son la fuente de verdad; aquí va lo
> necesario para retomarlo sin leer la conversación.

## En una frase

El servicio nuevo de conversación ya hace en local todo lo que hace el chatbot de Java (55/55
tareas, PAR-01 a PAR-11 acreditadas), pero **todavía no atiende a nadie**: falta el paso al número
real, que tiene bloqueos externos y una regla de Ricardo (ver «Siguiente paso»).

## Qué hay

| Pieza | Ruta | Qué hace |
| --- | --- | --- |
| Servicio de conversación (Python, FastAPI) | `conversation-service/` | Webhook de WhatsApp, turnos con IA (DeepSeek), política de envíos, despachador, workers de integración con el CRM |
| Bandeja nueva (Angular) | `conversation-ui/` | Atención humana: tomar, responder, devolver, historial |
| Adaptador en el CRM (Java) | `src/main/java/.../conversationclient/` | Envíos del CRM al servicio (`POST /v1/envios`), operaciones, publicaciones, atribuciones, Flows |
| Contratos | `contracts/openapi-conversation.yaml`, `contracts/openapi-chatbot-integration.yaml` | **Generados**: se editan los modelos y `conversation-service/tools/construir_contratos.py`, nunca el YAML a mano |
| Despliegue y runbooks | `deploy/conversation-*.yaml`, `deploy/chatbot-operacion.md`, `deploy/chatbot-corte-retorno.md` | Compose de producción, Caddy, respaldo, corte LEGADO→SOMBRA→PREPARADO→NUEVO→RETORNO |
| Evidencias | `evidencia-*.md` de esta carpeta | Una por área; la de paridad es `evidencia-paridad.md` |
| Expediente de piloto | `piloto.md` | Decisiones de Ricardo y bloqueos antes de NUEVO |

## Qué se hizo el 05/10 (cierre de T049 y T055)

1. **Entrada con QR de la agenda** (`entrada_evento`): plantilla con `header_image`. El PNG viaja
   en bytes con su sha256 y se guarda como medio privado (migración Python `014`). Nunca hay URL.
2. **Listas interactivas** en el contrato. El bot nuevo usa una lista cuando hay más de 3 eventos.
3. **Atribución de campaña `(c:…)`**: `POST /atribuciones` (Python `015`, Java `V31`, antes V24).
4. **Respuestas de Flows** (encuesta y elección de días): `POST /flujos` (Python `016`, Java `V32`, antes V25).
5. **Bug corregido**: los envíos del CRM seguidos a la misma persona se invalidaban entre sí
   (`revision_obsoleta`) y solo salía el último.
6. **Expediente de piloto** con las decisiones de Ricardo: número actual de eventos, 10 USD/mes de
   IA, Ricardo responsable de todo, historial de 365 días y **piloto solo con el equipo**.

Próximas migraciones libres: **Python 018**, **Java V33**. El 13/10 las del chatbot se corrieron dos veces al traer main: redes V20 y flyers V21–V23 (de V20–V25 a V24–V29, sin la V26__flyers duplicada) luego la 005 del editor de flyers V24–V25 (a V26–V31) y la 008 de redes V26 (a V27–V32).

## Estado de las pruebas (corrida final del 05/10)

| Suite | Resultado | Cómo correrla |
| --- | --- | --- |
| Python | 345/345 | `TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation conversation-service/.venv/bin/pytest conversation-service/tests -q` |
| Java | 511 unitarias + 299 de integración | `TEST_CRM_JDBC_URL='jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm' ./mvnw -o verify` |
| Bandeja nueva | 60 | `cd conversation-ui && npm test` |
| Consola del CRM | 399 | `cd crm-ui && npm test` |
| E1: servicio ↔ JAR real del CRM | 18 casos | `conversation-service/.venv/bin/python conversation-service/tools/probar_integracion_crm.py` (antes `./mvnw -o -DskipTests package`) |
| Ensayo de corte de 5 fases | 7/7 | `cd conversation-service && .venv/bin/python tools/ensayo_corte.py` |

Bases de ensayo: levantar con `docker start renaser-conversation-dev-postgres-1
renaser-conversation-dev-crm-postgres-1` (puertos **15434** y **15435**). **Nunca** usar 5433 ni
5434: son las bases del CRM y de otro proyecto.

## Siguiente paso (dónde se quedó)

**Regla de Ricardo:** el piloto solo puede escribir a números del equipo. Hoy el ruteo de Java
decide por número de negocio (todo el número va a Java o todo al servicio). No puede separar por
persona. Por eso:

1. **Pendiente, sin empezar:** una lista de interlocutores autorizados (los teléfonos del equipo).
   Con ella, solo esos números se atienden en el servicio nuevo y todos los demás siguen con el bot
   de Java. Toca el ruteo de envíos de Java (`RuteoDeEnvios`) y el reenvío del webhook entrante.
   Ricardo aún no lo aprobó.
2. Mientras tanto, el número real solo puede llegar a **SOMBRA**: el servicio decide qué
   respondería y lo compara con Java, pero no envía nada.

Bloqueos externos antes de NUEVO (detalle en `piloto.md`):

- Pagar Meta: el error 131042 está pendiente desde el 23/09.
- Cargar en el `.env` del servidor el token, el secreto de la app y el presupuesto, y crear el
  operador de Ricardo con `tools/operadores.py`.
- Texto de privacidad y autorización para migrar el historial.
- Autorización de Ricardo para fusionar `new-chatbot` en `main`.

## Diferencias que quedan frente al bot de Java

- Ubicación: el bot nuevo responde la sede, la dirección y el enlace de Maps, pero no manda el pin
  de mapa (las publicaciones no llevan coordenadas).
- En NUEVO, los mensajes manuales se escriben desde la bandeja nueva, no desde la consola antigua.
- Los audios se derivan a una persona hasta elegir proveedor de transcripción.
