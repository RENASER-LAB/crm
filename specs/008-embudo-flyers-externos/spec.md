# Embudo por publicación para los flyers del agente de marketing (n8n)

Estado: lista para implementar

## Objetivo

Que el CRM cuente, **por cada publicación de un flyer** (una variante de campaña), cuántas personas escribieron al
chatbot, cuántas completaron la captación, a cuántas se les envió el enlace del grupo y cuántas lo abrieron. También
debe atribuir los registros de la landing a la publicación exacta. Así el agente de marketing (proyecto
`Publicaciones-n8n`) puede mostrar un reporte por flyer y por cuenta de red social: clic → conversación → captación →
grupo → entrada → asistencia.

El recorrido completo:

1. El agente de marketing aprueba un flyer de un evento. Crea en el CRM **una campaña** para el flyer y **una variante
   por publicación** (cuenta × tipo: post, historia o anuncio) con los endpoints que ya existen. Cada variante trae su
   `codigo`.
2. Quien ve el flyer en Instagram hace clic. El enlace pasa por el contador del agente (`/webhook/r?c=<código>`) y
   abre WhatsApp con este mensaje ya escrito:
   `Hola, vengo de Instagram y quiero información de <título> (c:<código de la variante>)`.
3. El bot ya registra el código como atribución y, por "vengo de Instagram", entra en la captación (nombre, ciudad,
   enlace del grupo). **Esta spec** liga esos pasos al código y los cuenta por variante.
4. Al enviar el enlace del grupo, el bot usa el contador del agente (`…/webhook/g?c=<código>`) para que se sepa
   cuántos lo abren.
5. Quien llega a la landing con `?c=<código>` queda atribuido a esa variante.
6. El agente consulta cada hora `GET /api/admin/campanas/{id}/embudo` y lee los números nuevos por variante.

Todo va detrás de un interruptor **apagado por defecto**. Apagado, el CRM funciona exactamente como hoy.

Es la mitad del CRM de una funcionalidad que toca dos proyectos. La mitad de n8n ya está implementada en
`Publicaciones-n8n` (feature 007: WF-26 distribución, WF-27 contador de clics, WF-28 resultados). Lo que comparten es
el contrato de abajo.

## Contexto

Rama `new-chatbot-harness` (049d75a, 13/10/2026). Rutas Java relativas a
`src/main/java/com/renaser/crm/renaser_crm/`; rutas Python relativas a `conversation-service/src/renaser_conversacion/`.

- **Códigos.** Campañas y variantes comparten el espacio de códigos (`dominio/CodigosCampana.java`): 8 caracteres
  Crockford base32 en minúsculas. El bot los busca con `\(c:([0-9a-hjkmnp-tv-z]{8})\)` y resuelve primero variantes y
  luego campañas (`campanas/aplicacion/AtribucionCampanas.java:78-91`). Una variante sin HTML ya atribuye.
- **Captación.** Corre antes que el resto de rutas (`workers/turnos.py:24-26`; `dominio/captacion.py`). El código
  `(c:…)` del mismo mensaje se quita del texto y se registra aparte (`workers/cola.py:68-70`, `dominio/campanas.py`).
  Los hitos quedan en `ejecucion_ia.motivo` (`captacion_saludo`, `captacion_pide_ciudad`, `captacion_envia_grupo`…) y
  en `observacion` (`nombre`, `ciudad`, `interes`). **No están ligados a ningún código.**
- **Embudo.** `campanas/aplicacion/EmbudoCampanas.java:35-46` devuelve `total`, `porVariante` y `bot`. `bot.entradas`
  cuenta filas de `bot_recorrido` con `paso=CAMPANA_ENTRADA` solo por campaña (líneas 74-77): no separa variantes ni
  personas.
- **Grupo.** El bot envía `grupo_whatsapp_url` tal cual (`settings.py:51-55`, `dominio/captacion.py:186-200`). Nadie
  cuenta si se abre.
- **Landing.** `crm-ui/src/landing/registro.ts:327-337` lee `utm_source` y `ctwa_clid` y, en una variante de campaña,
  añade el código incrustado en el HTML. No lee un código desde la URL.
- **Flags.** `RENASER_GESTION_EVENTOS` (endpoints de campañas) y `RENASER_CAMPANAS_BOT` (atribución del bot) están en
  `false` por defecto.

## Alcance

**Incluye:**

- Contar en el embudo, por variante, las personas que escribieron con su código y los hitos de su captación.
- Ligar los hitos de la captación al código atribuido de la conversación.
- Enviar el enlace del grupo con la plantilla de seguimiento cuando la conversación tiene un código atribuido.
- Atribuir a una variante los registros de la landing que llegan con `?c=<código>`.
- Un interruptor nuevo, apagado por defecto: `RENASER_EMBUDO_PUBLICACIONES` (Java) y
  `CONVERSATION_EMBUDO_PUBLICACIONES` (Python).

**Queda fuera:**

- Saber quién **entra** realmente al grupo: WhatsApp no lo informa. Se mide "abrió el enlace del grupo" en el contador
  del agente.
- Webhooks salientes hacia n8n: el agente consulta el embudo.
- Crear campañas o variantes desde el CRM para el agente: ya existen los endpoints.
- El `referral`/`ctwa_clid` de los anuncios Click-to-WhatsApp.

## Comportamiento esperado

### El interruptor

Con los interruptores apagados (valor por defecto), nada cambia: ni el embudo, ni el enlace del grupo, ni la landing.
Encendidos, rige todo lo de abajo. Con `CONVERSATION_GRUPO_URL_SEGUIMIENTO` vacío, el bot envía el enlace del grupo
como hoy, aunque el interruptor esté encendido.

### Conversaciones por variante

Cuando un mensaje trae un código válido de una variante, la conversación queda atribuida a esa variante (como hoy).
El embudo cuenta **personas distintas** (por teléfono) por variante, no mensajes.

### Captación ligada al código

Si la conversación tiene un código atribuido, el código queda asociado a cada hito de la captación de esa
conversación:

- **captación completa**: la persona dio nombre y ciudad;
- **grupo enviado**: el bot le envió el enlace del grupo (`captacion_envia_grupo` o `captacion_reenvia_grupo`).

Se cuenta una vez por persona y variante, aunque reenvíe mensajes.

### Enlace del grupo con seguimiento

Si la conversación tiene un código atribuido y `CONVERSATION_GRUPO_URL_SEGUIMIENTO` está definido (por ejemplo
`https://n8n.renaser.com/webhook/g?c={codigo}`), el bot envía esa URL con `{codigo}` reemplazado por el código
atribuido, en vez de `grupo_whatsapp_url`. El contador del agente redirige al grupo. Sin código atribuido, envía
`grupo_whatsapp_url` como hoy.

### Landing con código en la URL

Si la URL de la landing trae `c=<código>` válido de una variante **del mismo evento** que la landing, el registro se
atribuye a esa variante (en lugar de al código incrustado), y se guarda `utm_content`. Un código inválido, desconocido o
de otro evento se ignora con un WARN y el registro entra como hoy.

## El contrato con n8n

**n8n llama al CRM** (basic auth de Caddy en producción; en local no hay auth):

| Llamada | Ya existe | Uso |
|---|---|---|
| `GET /api/admin/eventos` | sí | Lista de eventos para el formulario del flyer (filtra por `ultimoDia`) |
| `POST /api/admin/eventos/{eventoId}/campanas` `{nombre, saludoWa}` | sí | Una campaña por flyer aprobado. Nombre `<título> · <opción> · <job8>` (≤120, único) |
| `POST /api/admin/campanas/{id}/variantes` `{nombre, saludoWa}` | sí | Una variante por publicación. Nombre `<cuenta> · <tipo> · <nombre visible>` (≤80, único) |
| `GET /api/admin/campanas/{id}/embudo` | sí, se **amplía** | Lo consulta cada hora (WF-28) |

**Respuesta ampliada del embudo** (campos nuevos en negrita; los existentes no cambian):

```json
{"total": {"registros": 12, "pidioEntrada": 8, "confirmados": 7, "asistieron": 5},
 "porVariante": [{"varianteId": "0199…", "nombre": "ig_kellin · post · Instagram Kellin", "registros": 7,
                  "pidioEntrada": 5, "confirmados": 4, "asistieron": 3,
                  "bot": {"personas": 15, "mensajes": 22, "captacionCompleta": 9, "grupoEnviado": 8}}],
 "bot": {"entradas": 20, "inscritosPorChat": 4}}
```

- `porVariante[].bot.personas`: teléfonos distintos con una atribución aceptada a esa variante.
- `porVariante[].bot.mensajes`: entradas `CAMPANA_ENTRADA` de esa variante.
- `porVariante[].bot.captacionCompleta`: de esas personas, cuántas dieron nombre y ciudad.
- `porVariante[].bot.grupoEnviado`: de esas personas, a cuántas se les envió el enlace del grupo.
- Con el interruptor apagado, `porVariante[].bot` no aparece (n8n lo trata como "sin datos").

**El bot llama al contador de n8n** (público, sin auth): `GET <CONVERSATION_GRUPO_URL_SEGUIMIENTO con {codigo}>` →
302 al grupo. El bot no lo llama: solo envía la URL en el mensaje.

## Criterios de aceptación

- **AC-01:** Dados los interruptores apagados, cuando se ejecuta la suite actual, entonces todo pasa sin cambios y
  `GET …/embudo` no incluye `porVariante[].bot`.
- **AC-02:** Dada una variante `v1` con código `k7m2p9xq` y el interruptor encendido, cuando 3 teléfonos distintos
  escriben "Hola, vengo de Instagram y quiero información de X (c:k7m2p9xq)" y uno de ellos escribe 2 veces, entonces
  `porVariante[v1].bot.personas = 3` y `mensajes = 4`.
- **AC-03:** Dada la conversación anterior, cuando la persona da nombre y ciudad, entonces
  `captacionCompleta` de `v1` sube en 1. Si después vuelve a escribir, no sube de nuevo.
- **AC-04:** Dado `CONVERSATION_GRUPO_URL_SEGUIMIENTO=https://n8n.x/webhook/g?c={codigo}`, cuando el bot envía el grupo a
  una conversación atribuida a `k7m2p9xq`, entonces el mensaje contiene `https://n8n.x/webhook/g?c=k7m2p9xq` y no
  `grupo_whatsapp_url`, y `grupoEnviado` de `v1` sube en 1.
- **AC-05:** Dada una conversación de captación **sin** código, cuando el bot envía el grupo, entonces envía
  `grupo_whatsapp_url` como hoy.
- **AC-06:** Dada la landing de una campaña del evento E abierta con `?c=<código de una variante de E>&utm_content=…`,
  cuando alguien se registra, entonces el registro cuenta en `porVariante[esa variante].registros` y se guarda
  `utm_content`.
- **AC-07:** Dado `?c=` con un código de otro evento, inexistente o mal formado, cuando alguien se registra, entonces
  el registro entra como hoy y queda un WARN.
- **AC-08:** Dadas dos variantes y una persona atribuida a ambas, cuando se consulta el embudo, entonces cuenta en cada
  variante y una sola vez en `total`.

## Casos límite y errores

- Mensaje con dos códigos: vale el primero (como hoy).
- Código de una variante **archivada**: atribuye con la marca `desde_archivada` (como hoy) y cuenta en el embudo.
- La persona escribe primero sin código y después con código: desde ese mensaje los hitos se ligan al código. Lo
  anterior no se reatribuye.
- Plantilla de seguimiento sin `{codigo}`: el servicio no arranca (error de configuración claro).
- Variante borrada después de la conversación: sus filas no aparecen en el embudo y no rompen la consulta.

## Datos y compatibilidad

- Python: migración `conversation-service/migrations/017_*.sql`. Asocia el código atribuido a los hitos de captación,
  por ejemplo con columnas `codigo_atribuido` en las tablas de hitos u observaciones, o con una tabla de hitos por
  código. Hay que reutilizar el outbox `trabajo_integracion` / `ColaIntegracion` para enviar los hitos al CRM con un
  tipo de sobre nuevo.
- Java: migración `src/main/resources/db/migration/V27__*.sql` para guardar los hitos por variante. El cálculo va en
  `EmbudoCampanas.java`, y la recepción del sobre en `api/IntegracionConversacionController.java` y
  `AtribucionesConversacion.java`.
- Landing: `crm-ui/src/landing/registro.ts`, más el intake (`intake/IntakeService.java`) para aceptar `c` y guardar
  `utm_content` con atribución a la variante.
- `contracts/openapi-crm.yaml` y `contracts/openapi-chatbot-integration.yaml`: documentar el campo `bot` del embudo y
  el sobre nuevo.
- Compatibilidad: campos nuevos opcionales; ningún consumidor existente se rompe.

## Verificación

- **Actor y datos:** un evento con una campaña y dos variantes creadas por la API; tres teléfonos de prueba.
- **Pruebas:**
  - `pytest` del conversation-service: captación ligada al código, plantilla del grupo e interruptor;
  - `./mvnw -B verify`: embudo por variante, sobre nuevo, intake con `c` e interruptor apagado;
  - pruebas de `crm-ui`: lectura de `c` en la landing.
- **E2E:** con el CRM local (`RENASER_GESTION_EVENTOS=true RENASER_CAMPANAS_BOT=true RENASER_EMBUDO_PUBLICACIONES=true`)
  y `Publicaciones-n8n` con `CRM_API_URL=http://host.docker.internal:8080`:
  1. aprobar un flyer: se crean campaña y variantes;
  2. simular mensajes con `(c:…)`;
  3. `POST /webhook/results/sync` en n8n;
  4. el reporte `/webhook/review/reportes` muestra conversaciones, captación y grupo por cuenta.
- El harness solo levanta el conversation-service como servicio: el backend Java se valida con sus pruebas.

## Dependencias y dudas

- Depende de `Publicaciones-n8n` feature 007, ya implementada en local en modo simulado.
- **Duda:** ¿los flyers que genera el propio CRM (spec 003) deben usar también variantes por publicación? Esta spec
  no lo cambia.
- **Duda:** dominio público del contador de n8n para `CONVERSATION_GRUPO_URL_SEGUIMIENTO` (pendiente del despliegue en
  el VPS).
