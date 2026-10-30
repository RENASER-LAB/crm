# Implementation Plan: Varios números de WhatsApp en un solo bot, con coexistencia

**Branch**: `025-varios-numeros-whatsapp` | **Date**: 2026-10-30 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/025-varios-numeros-whatsapp/spec.md`

## Summary

El bot atiende varios números de WhatsApp, y el dueño de cada uno sigue usando su app WhatsApp Business (coexistencia).

**Bot:**
- Conecta números con el registro integrado de Meta y guarda el token de cada negocio cifrado.
- Recibe ecos y desconexiones.
- Recorta el catálogo según el número.
- Tiene bienvenida y propósito (`EVENTOS` o `MARCA`) por número.
- Redirige un código de campaña ajeno al número correcto.

**CRM:**
- Cada evento guarda qué números lo atienden y lo publica al bot.
- Recuerda por qué número se inscribió cada persona y envía desde ese número.
- Arma los enlaces con el número del evento.
- Expone a la consola la gestión de números, la Bandeja y la exportación por número.

**Consola:** «Números de WhatsApp» en Ajustes, casillas de números en el evento, filtro en la Bandeja y opción por
número en la exportación.

## Technical Context

**Language/Version**: CRM en Java 25 con Spring Boot 4.1.1; bot en Python 3.12 con FastAPI y psycopg; consola en Angular
(según `crm-ui/package.json`).

**Primary Dependencies**:
- `cryptography` en el bot, que ya es dependencia (R9);
- en la consola, el SDK de JavaScript de Facebook, cargado solo al pulsar «Conectar número» y solo fuera del perfil
  `dev`.

No se agregan dependencias nuevas.

**Storage** (migraciones solo aditivas):
- **Bot**, migración `028_numeros_whatsapp.sql`:
  - columnas nuevas en `cuenta_canal`;
  - `conversacion.celular_hasta`.
- **CRM**, migración `V51__numeros_whatsapp.sql`:
  - tabla `evento_numero`;
  - `asistente.cuenta_whatsapp_id`.

**Testing**:
- `uv run pytest` (bot, base 15434) y `./mvnw verify` (CRM en H2, como el CI);
- `ng test` y Playwright headless;
- E2E HTTP bot ↔ CRM con avisos firmados, evento de pago (Kelin) y gratuito (Renaser);
- evals de DeepSeek para `MARCA` y la redirección.

**Target Platform**: EC2 con docker compose, consola de escritorio y celular.

**Project Type**: servicio web (dos backends y un frontend).

**Performance Goals**: el recorte por número se hace en memoria sobre las publicaciones del turno, que ya se cargan; no
agrega consultas por mensaje.

**Constraints**:
- **Postulantes:** solo el cambio de `cuenta_ex` y solo con el OK de Ricardo. Hasta entonces el segundo número no se
  activa en producción.
- **Seguridad:** ningún token en la consola, en los logs ni en la auditoría.
- **Puertos:** nunca 5433, 5434, 8080 ni 4200.
- **Despliegue:** nunca el día de un evento.
- **Compatibilidad:** con un solo número todo se comporta igual que hoy.

**Scale/Scope**: 2 o 3 números al inicio (Renaser, Kelin y luego Darren); decenas de eventos.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio | Cumple | Cómo |
|---|---|---|
| I. Consentimiento previo | ✅ | No hay envíos nuevos: se cambia el número por el que salen los mismos envíos consentidos. Los ecos los manda el dueño, no el sistema. |
| II. Baja irreversible | ✅ | La BAJA va por persona y por ámbito, como hoy, y vale en todos los números. |
| III. QR sin datos | ✅ | El pase no cambia; solo cambia el número que lo envía. |
| IV. Puerta sin internet | ✅ | No aplica. El escáner no cambia. |
| V. Autoridad explícita | ✅ | El bot es dueño de los números, los tokens y los mensajes, incluidos los ecos. El CRM es dueño de qué números atiende cada evento y de las inscripciones. Se integran por contrato (`facts.numeros`, `/v1/numeros`). Hay un único despachador por número (R12). |
| VI. No romper producción | ✅ | Migraciones aditivas, `/api/intake` intacto, el principal se rellena con lo de hoy y existe un falso en `dev` del registro integrado y del cambio de token. |
| VII. Autonomía acotada | ✅ | La redirección y el recorte son código determinista. `MARCA` usa las guías con guardas de la spec 016 y, si no sabe, deriva. |
| VIII. Independencia del bot | ✅ | El bot guarda ecos y desconexiones aunque el CRM no esté. Un número desconectado no contesta y nada se desvía. |
| Stack: OpenAPI | ✅ | Los contratos propuestos están en `contracts/` y se copian a `contracts/openapi-*.yaml` en el mismo cambio. |
| Stack: auditoría | ✅ | Conectar, editar o pausar un número y cambiar los números de un evento quedan en `auditoria`, sin secretos. |
| Stack: UUIDv7 y español | ✅ | Los identificadores nuevos son UUIDv7 y los textos están en español de Perú. |

**Resultado:** pasa. El cambio en postulantes no viola la constitución, pero va contra un pedido expreso de Ricardo; por
eso queda bloqueado hasta su OK. Se revisó de nuevo después del diseño y sigue igual.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/025-varios-numeros-whatsapp/
├── spec.md, plan.md, research.md (R1–R12), data-model.md, quickstart.md
├── contracts/
│   ├── conversation-numeros.yaml   # /v1/numeros (bot): listar, conectar, editar, comprobar; contactos?solo_cuenta
│   └── crm-numeros.yaml            # /api/admin/numeros-whatsapp*, evento.numeros, bandeja?cuenta, excel?cuentaId
├── checklists/requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
conversation-service/
├── migrations/028_numeros_whatsapp.sql                 # cuenta_canal + conversacion.celular_hasta; principal = la NUEVO actual
└── src/renaser_conversacion/
    ├── settings.py                                     # meta_app_id, clave_tokens, celular_pausa_min
    ├── infraestructura/cifrado.py                      # NUEVO: AES-GCM del token
    ├── infraestructura/meta.py, medios.py              # token por cuenta (cuenta_externa → token) con respaldo global
    ├── infraestructura/meta_registro.py                # NUEVO: cambio de code, phone_numbers, subscribed_apps, comprobar (+ falso)
    ├── dominio/numeros.py                              # NUEVO: alta, edición, estado, comprobar, auditoría
    ├── api/numeros.py                                  # NUEVO: /v1/numeros*
    ├── api/webhook.py                                  # smb_message_echoes, account_update
    ├── infraestructura/postgres.py                     # ingresar ecos (SALIENTE, contenido.eco) y fija celular_hasta; ultimo_aviso
    ├── workers/cola.py                                 # salta celular_hasta > now(); recorta publicaciones por número
    ├── dominio/numero_catalogo.py                      # NUEVO: recortar_a_numero + mapa de redirección
    ├── workers/turnos.py                               # redirección, MARCA (Guias), bienvenida por número
    ├── dominio/menu.py                                 # bienvenida(texto)
    ├── dominio/atencion.py                             # «Devolver al bot» limpia celular_hasta
    ├── dominio/contactos.py, api/contactos.py          # solo_cuenta
    └── dominio/postulantes.py                          # cuenta_ex → AND principal (SOLO con OK de Ricardo)

src/main/java/com/renaser/crm/renaser_crm/
├── db/migration/V51__numeros_whatsapp.sql              # evento_numero, asistente.cuenta_whatsapp_id
├── attendee/ (Evento, GestionEventos.Datos, NumerosDelEvento)   # números del evento; inscripción guarda la cuenta
├── api/dto/EventoGuardar, EventoDetalle; api/EventosAdminController
├── campanas/aplicacion/AltaCampana (EventoAlta.numeros)
├── conversationclient/PublicacionesConversacion        # facts.numeros en el EVENTO
├── conversationclient/OperacionesConversacion          # INSCRIBIR → asistente.cuenta_whatsapp_id
├── shared/ports/MessagingContext (+cuentaWhatsapp); attendee/DominioMessagingContextSource
├── whatsapp/PeticionEnvio (+cuenta); scheduling/application/EnvioEjecutor
├── conversationclient/RuteoDeEnvios                    # fase por cuenta; desconocida = NUEVO
├── campanas/ (CampanasProperties, ConfigDelRegistro, Preparacion) + redes/.../PuenteWhatsApp   # número del evento
├── conversationclient/NumerosConversacion              # NUEVO: cliente de /v1/numeros
├── api/NumerosWhatsAppController                       # NUEVO: /api/admin/numeros-whatsapp*
├── api/BandejaController; conversationclient/BandejaConversacion   # ?cuenta=
├── conversaciones/exportar/*                           # ?cuentaId= → solo_cuenta
└── shared/audit/Acciones                               # NUMERO_WHATSAPP_CONECTADO / _ACTUALIZADO, EVENTO_NUMEROS

crm-ui/src/app/
├── features/settings/numeros-whatsapp.ts               # NUEVO: lista, Conectar número (registro integrado), Comprobar, editar
├── core/numeros/numeros-api.ts, registro-integrado.ts  # NUEVO (+ falso en dev)
├── features/eventos/evento-editor.ts, alta-evento.ts   # «Números que lo atienden»
└── features/conversations/conversation-list.ts, exportar-contactos.ts   # filtro y etiqueta; Excel por número

e2e/playwright/tests/numeros-whatsapp.spec.ts; conversation-service/tools/probar_integracion_crm.py (modo numeros)
contracts/openapi-conversation.yaml, contracts/openapi-crm.yaml
deploy/desplegar.remoto.sh                              # genera CONVERSATION_CLAVE_TOKENS si falta
```

**Structure Decision**: se usan los tres proyectos que ya existen.
- Los números y los tokens viven en el bot, que es el dueño del canal.
- Qué números atiende cada evento vive en el CRM, que es el dueño del evento.
- La consola habla solo con el CRM, y el CRM con el bot, como en la Bandeja.

## Fases de implementación (para `/speckit-tasks`)

Hay un commit por pieza terminada. Las fases 1 a 5 (bot) y 6 a 9 (CRM) pueden avanzar en paralelo una vez que los
contratos están fijos.

1. **Bot, números:**
   - migración 028 y cifrado;
   - registro con Meta y su falso;
   - `/v1/numeros`, con auditoría.
2. **Bot, envíos:** token por número en envíos y en la descarga de medios.
3. **Bot, coexistencia:**
   - ecos y `celular_hasta`;
   - la cola salta esas conversaciones;
   - `account_update` y `ultimo_aviso`;
   - «Devolver al bot» limpia la pausa.
4. **Bot, catálogo:**
   - `recortar_a_numero` y la redirección;
   - bienvenida y `MARCA` por número.
5. **Bot, contactos y postulantes:**
   - `solo_cuenta`;
   - `cuenta_ex` con `principal`, bloqueado hasta el OK de Ricardo.
6. **CRM, eventos:**
   - V51 y `evento_numero`;
   - los DTO del evento y del alta;
   - `facts.numeros` en las publicaciones.
7. **CRM, envíos:** la inscripción guarda la cuenta; luego `MessagingContext`, `PeticionEnvio` y `RuteoDeEnvios` por
   cuenta.
8. **CRM, enlaces:** el número del evento en la landing, en «Preparación» y en `PuenteWhatsApp`.
9. **CRM, consola:**
   - `/api/admin/numeros-whatsapp*`;
   - la Bandeja y el Excel por número;
   - auditoría.
10. **Consola, Ajustes:** la tarjeta «Números de WhatsApp» con el registro integrado (y su falso en `dev`).
11. **Consola, evento y Conversaciones:** las casillas de números, el filtro y la etiqueta, y el Excel por número.
12. **E2E y cierre:**
    - HTTP bot ↔ CRM con dos números, ecos y desconexión;
    - Playwright;
    - evals de DeepSeek;
    - las suites completas.

## Complexity Tracking

No hay violaciones que justificar. El único punto sensible es postulantes, que queda bloqueado hasta el OK de Ricardo.
