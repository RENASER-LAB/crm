# meta/flows — WhatsApp Flows de P1

Dos Flows **estáticos** (sin endpoint): los define `contracts/templates.md` y los parsea
`whatsapp/infrastructure/meta/MetaWebhookParser`.

| Archivo | Flow | Vuelve como |
|---|---|---|
| `seleccion_dias.json` | `seleccion_dias` | `FlowRespondido.datos.dias[]` (ids de `dia_evento`) |
| `feedback_evento.json` | `feedback_evento` | `FlowRespondido.datos.{calificacion, bien, mejorar}` |

## Cómo sabe P1 de qué Flow viene una respuesta

`nfm_reply` **no trae el nombre del Flow de forma fiable**. Convención de este proyecto:

```
flow_token = "<nombreFlow>:<asistenteId>"
```

Se fija al **enviar** el mensaje del Flow (no va en el JSON del Flow) y Meta lo devuelve dentro
de `response_json`. El parser lo lee, se queda con la parte anterior a `:` y **elimina el
`flow_token` de los datos** antes de publicar el evento. Si por lo que sea faltara, deduce el
Flow por la forma de los datos (`dias` → `seleccion_dias`, `calificacion` → `feedback_evento`).

## Datos dinámicos de `seleccion_dias`

Los días de un evento no se pueden fijar en el JSON. La pantalla declara `data.dias` y los
valores reales viajan en el `flow_action_payload` del mensaje que abre el Flow:

```json
{
  "flow_token": "seleccion_dias:<asistenteId>",
  "flow_action_payload": {
    "screen": "SELECCION_DIAS",
    "data": {
      "dias": [
        { "id": "<diaEventoId>", "title": "Lunes 20 de octubre · 09:00" }
      ]
    }
  }
}
```

`__example__` dentro del JSON es sólo para que el editor de Meta valide la pantalla; no se
envía a nadie.

## Publicarlos en Meta (manual — requiere tu sesión)

1. **WhatsApp Manager** → *Cuenta de WhatsApp Business* → **Flows** → *Crear flujo*.
2. Nombre exacto: `seleccion_dias` / `feedback_evento`. Categoría: **Otro** (`OTHER`).
3. *Editor* → pestaña **JSON** → pegar el contenido del archivo → **Guardar**.
4. **Vista previa** para comprobar que la pantalla renderiza.
5. **Publicar**. Un Flow en borrador no se puede enviar a nadie.
6. Anotar el **Flow ID** que asigna Meta: hará falta para enviarlo desde el mensaje.

> Un Flow publicado **no se puede editar**: se crea una versión nueva. Revisa el texto antes.
