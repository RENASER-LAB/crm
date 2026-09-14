# policy — P2

`PolicyGate`: **punto único de salida**. Ningún mensaje sale sin pasar por aquí.

Seis pasos en orden, cortando en el primero que falla y auditando todo rechazo con su motivo:

1. consentimiento aceptado y vigente
2. teléfono fuera de `supresion_global`
3. tope de mensajes del día (`tope_mensajes_dia` del vault, con la fila del evento como respaldo)
4. ventana de 24 h (`ChannelPolicy.ventanaAbierta`) — solo corta si el envío es texto libre:
   una plantilla aprobada es justamente el mecanismo para escribir con la ventana cerrada
5. plantilla aprobada (`ChannelPolicy.estadoDe`)
6. tier (`ChannelPolicy.tierPermite`)

`ChannelPolicy` es de P1 y se inyecta con `ObjectProvider`: si su bean no existe, en perfil `dev`
los pasos 4-6 se dejan pasar pero la autorización queda auditada con `SIN_CHANNEL_POLICY`, y fuera
de `dev` la decisión es `DIFERIDO`.

El tope se cuenta sobre `auditoria` (cada autorización deja fila) para no leer las tablas de envío
de P1. `ConversacionLookup` hace la única lectura cruzada: teléfono → `conversacion.id`, porque
`SolicitudEnvio` (contrato congelado) solo lleva el teléfono.
