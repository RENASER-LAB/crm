# devsupport/ — TEMPORAL

**Stand-ins de los puertos de P2 y harness de demo. Esta carpeta se borra cuando P2 entregue.**

Nada de aquí es negocio. Son las versiones mínimas que el plan de integración llama «fakes de
la hora 0», más los tres puertos que P1 detectó que faltaban.

| Stand-in | Sustituye a | Qué hace |
|---|---|---|
| `AllowAllPolicyGate` | `PolicyGate` (P2) | Autoriza, pero **sí** consulta `ChannelPolicy`, para dejar esa integración probada |
| `VaultEventConfigSource` | `EventConfigSource` (P2) | Lee `vault/eventos/<slug>.md` según `contracts/vault-schema.md` |
| `RegistroMessagingContext` | `MessagingContextSource` (propuesto) | Registro en memoria; el harness y los tests lo alimentan |
| `TicketAssetStub` | `TicketAssetSource` (propuesto) | PNG mínimo **sin QR dentro**: P1 no firma tickets y no debe aparentarlo |
| `LogAgentActionSink` | `AgentActionSink` (propuesto) | Registra la propuesta y **no la ejecuta** |

## Dos salvaguardas para que no lleguen a producción

1. `@Profile({"dev","demo","test"})`: fuera de esos perfiles ni se cargan.
2. `@ConditionalOnMissingBean` desde una **auto-configuración** (`P2StubAutoConfiguration`),
   que se evalúa *después* del escaneo de componentes: en cuanto P2 anote su `PolicyGate` real
   con `@Service`, el stub desaparece solo, sin tocar una línea.

En producción, si falta un bean de P2 **la aplicación no arranca**. Es preferible a arrancar
con un gate que autoriza todo.

## demo/

`DemoHarness` simula a P2 para CP1 y CP3: publica `AsistenteRegistrado`,
`AsistenteConfirmado`, `TicketEmitido` y `AsistenteEstadoCambiado`. `DemoController` lo expone
bajo `/dev/demo/**` — **no** bajo `/api/**`, que es de P2.

Existe precisamente para **no** autoconfirmar registros en producción sólo para que la demo
cuadre. Ver `docs/P1-implementacion.md` §8.
