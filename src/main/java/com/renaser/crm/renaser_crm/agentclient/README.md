# agentclient/ — P1

El puente entre un mensaje entrante y LangGraph. **El modelo propone; Spring decide.**

```
MensajeEntranteRecibido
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
3. **No responde a botones ni a Flows**: ya tienen su camino determinista. Pasarlos también por
   el modelo produciría una segunda respuesta redundante.

## El agente apagado no tumba el canal

`HttpAgentClient` traduce timeout, conexión rechazada, 5xx, JSON inválido y respuestas que no
cumplen el contrato a `Optional.empty()` — que significa «usa el fallback». Nunca lanza.

El presupuesto de 5 s es **total**: 1 s de conexión + 4 s de lectura, para que la suma no pueda
pasarse.

`renaser.agente.modo=fake` devuelve `FUERA_DE_ALCANCE` + handoff, como fija `docs/P4-*`.
