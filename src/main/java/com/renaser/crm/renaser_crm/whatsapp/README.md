# whatsapp/ — P1

Todo lo que entra y todo lo que sale. Si llega al celular de una persona, pasó por aquí.

## API del módulo (lo único que otros módulos pueden usar)

| Tipo | Qué es |
|---|---|
| `MensajeriaSaliente` | **El único camino de salida.** Dentro está la llamada obligatoria a `PolicyGate` y el registro en outbox |
| `PeticionEnvio` · `ResultadoEnvio` | Lo que se pide y lo que pasó |
| `domain/` (`@NamedInterface("dominio")`) | Vocabulario del canal: `Telefono`, `TextoBaja`, `BotonId`, estados |

Todo lo demás —`infrastructure/meta`, `infrastructure/persistence`, `application`— es interno.
`EstructuraModulithTest` lo verifica.

## Por dónde entra un mensaje

```
POST /webhooks/whatsapp
  -> firma X-Hub-Signature-256 sobre el CUERPO CRUDO   (MetaSignatureVerifier)
  -> parseo a EntradaWebhook                           (MetaWebhookParser)
  -> whatsapp_inbox                                    (InboxEscritor, UNIQUE = idempotencia)
  -> ACK 200                                           <- Meta no espera a nada mas
  ...despues...
  -> worker RECIBIDO->PROCESANDO->PROCESADO            (InboxProcesador)
  -> eventos de dominio                                (InboundDespachador)
```

**P1 no cambia estados.** Un `CONFIRMO` publica `AsistenteConfirmo`; la transición la decide P2.

## Por dónde sale

```
PeticionEnvio -> PolicyGate.evaluar -> (solo si AUTORIZADO) WhatsAppGateway -> whatsapp_outbox
```

La llamada al proveedor ocurre **fuera de transacción**. `ACEPTADO` no es `DELIVERED`:
`sent`/`delivered`/`read`/`failed` llegan después por webhook.

## Fakes

`renaser.canal.proveedor=fake` activa `FakeWhatsAppGateway` (loguea `[FAKE WA]` con el teléfono
enmascarado) y `FakeChannelPolicy`. Pasar a real es cambiar esa línea, nunca el código.
