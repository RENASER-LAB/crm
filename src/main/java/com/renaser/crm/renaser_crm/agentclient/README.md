# agentclient/ — P1

El puente entre un mensaje entrante y LangGraph. **El modelo propone; Spring decide.**

```
MensajeEntranteRecibido
  -> inscripción por chat (P2, determinista)
  -> MenuDelBot: menú, botones bot:…, respuestas configuradas (determinista)
  -> contexto precargado (MessagingContextSource)   <- el agente NO consulta la base
  -> POST /agent/invoke, presupuesto TOTAL 5 s
  -> si falla o handoff -> fallback fijo
  -> PolicyGate -> WhatsAppGateway
```

## Tres cosas que este módulo NO hace

1. **No ejecuta las `acciones[]`** que propone el modelo: las entrega a `AgentActionSink` para
   que P2 valide contra el estado actual, ejecute y audite.
2. **No manda WhatsApp por su cuenta**: pasa por `MensajeriaSaliente`, y por tanto por el gate.
   El fallback también.
3. **No pasa botones ni Flows por el modelo**: `CONFIRMO`/`NO_PODRE` y los Flows ya tienen su
   camino determinista; los botones del menú (`bot:…`) los atiende `MenuDelBot`. Pasarlos también
   por el modelo produciría una segunda respuesta redundante.

## El menú del bot (`MenuDelBot`)

Antes que el agente, y siempre como **respuesta** (origen `MENU`, ventana de 24 h, nunca plantilla):

| Llega | Responde |
|---|---|
| botón `bot:<ACCION>[:<uuid>]` | esa acción (id ilegible → el menú) |
| «hola», «buenas», «menú», «ayuda»… | el menú (≤3 opciones = botones, más = lista) |
| texto con un disparador configurado | esa respuesta; primero las del evento de la persona, luego las generales |
| número desconocido, nada de lo anterior | el menú, salvo que ya se lo mandamos hace < 10 min |
| lo demás | nada: sigue el agente |

La configuración la da `RespuestasBotSource` (P2). Si no hay bean, el menú por defecto
(📅 Próximos eventos · 📍 Ubicación · 🙋 Hablar con alguien) y ninguna respuesta configurada.
«🙋 Hablar con alguien» manda exactamente el texto de respaldo, que la consola marca como
«Pasado al equipo».

## El agente apagado no tumba el canal

`HttpAgentClient` traduce timeout, conexión rechazada, 5xx, JSON inválido y respuestas que no
cumplen el contrato a `Optional.empty()` — que significa «usa el fallback». Nunca lanza.

El presupuesto de 5 s es **total**: 1 s de conexión + 4 s de lectura, para que la suma no pueda
pasarse.

`renaser.agente.modo=fake` devuelve `FUERA_DE_ALCANCE` + handoff, como fija `docs/P4-*`.
