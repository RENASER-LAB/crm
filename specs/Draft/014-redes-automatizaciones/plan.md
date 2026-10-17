# Implementation Plan: Automatizaciones de redes

**Branch**: `014-redes-automatizaciones` | **Date**: 2026-10-15 | **Spec**: [spec.md](spec.md)
**Input**: [spec.md](spec.md), [research.md](research.md), [research-openreply.md](research-openreply.md)

## Summary

Decisión del dueño/coordinador (15/10/2026, tras el estudio de mercado): **construcción propia** dentro de nuestro
stack, con la lógica de OpenReply como referencia, en **«opción C»**: un proceso nuevo, el **portero de redes**, con
la **misma imagen y código** que el bot (`conversation-service`) pero **otro contenedor y otro entrypoint**.

- **Portero** (nuevo): webhooks públicos de redes, firma, guardar-antes-de-procesar, adaptadores `Canal`
  (Instagram, Messenger, TikTok), reglas de comentario/DM (Strategy de disparadores y de acciones), cola de envíos
  **por cuenta** con cupos (750 respuestas privadas/h por cuenta, con colchón), renovación de tokens, sondeo de
  reserva y salud. Entrega al bot eventos normalizados por **el mismo contrato de ingreso que WhatsApp**. Si el
  portero falla, WhatsApp sigue.
- **Bot**: la conversación (recorridos 012, grupos 013, calendario, baja, IA modo cerrado, historial, toma humana).
  Sigue siendo el **único emisor por conversación**: delega el envío de red al portero y recibe su acuse.
- **CRM**: dueño de cuentas (OAuth, renovación, credencial cifrada), reglas, campañas, contactos de red y embudo;
  el portero lee su catálogo versionado y le devuelve eventos y agregados.

La persona se une a un contacto del CRM solo por **código de un solo uso** que llega por WhatsApp. La IA solo
entiende DMs libres dentro de flujos aprobados.

**Fases (orden del dueño)**: **0** Bases (instancia `t3.medium`, CI que despliega bot + portero + archivos de Caddy,
alertas, respaldos a S3) → **1** Instagram en 1–2 cuentas **propias** (Standard Access, sin App Review) →
**2** Medir 4 semanas con **criterio de parada** (< 2 000 contactos/mes o sin inscripciones → se detiene) →
**3** Escalar: más cuentas de Instagram, Facebook/Messenger, panel de salud, embudo por publicación →
**4** TikTok (DM entrante con capacidades limitadas; comentarios → WhatsApp con código de campaña; sin scraping).
Se detalla a fondo 0 y 1; 3 y 4 quedan planificadas.

## Technical Context

**Language/Version**: Java 25 (Spring Boot 4.1.1) · TypeScript/Angular (`crm-ui`) · Python 3.12 (FastAPI,
`conversation-service`)

**Primary Dependencies**: Spring Web/JdbcClient/Flyway/Modulith; Angular signals y `ng-openapi-gen`; FastAPI +
psycopg + `httpx` (ya en el bot). **Sin dependencias nuevas** (sin Redis, sin BullMQ, sin SDK de Meta).

**Storage**: PostgreSQL. CRM `V40__redes_automatizaciones.sql`; bot `021_redes.sql`. Solo aditivas (verificado:
últimas V39 y 020).

**Testing**: `./mvnw clean verify` (IT en 15435) · `npm --prefix crm-ui test` y build · `uv run pytest` (15434) y
`uv run ruff check` · 112 escenarios WhatsApp con motor falso (sin cambios) · `evals/escenarios-redes.json`
(nuevo, motor falso) · Playwright local `e2e/playwright/tests/redes-automatizaciones.spec.ts`. DeepSeek real:
una corrida final de ≤ 10 escenarios, solo con permiso del dueño.

**Target Platform**: EC2 (Docker Compose + Caddy, HTTPS en `crm.23-21-173-90.sslip.io`); consola en laptop de 1366 px

**Project Type**: aplicación web (CRM Spring + consola Angular + bot Python)

**Performance Goals**: webhook → 200 en < 1 s (solo firma + guardar); DM entregado ≤ 60 s en cuenta sana (SC-009);
la cuenta B no espera por la ráfaga de A (SC-002).

**Constraints**: solo reactivo, nada proactivo; 1 respuesta privada por comentario; ventana 7 d / 24 h; cupo ≤ 80 %
del máximo documentado; sin cambio del texto de entrada ni de `/api/intake`; IA no decide envíos; sin pantalla
nueva en la barra lateral; R13; migraciones aditivas; nada contra 5433/5434.

**Scale/Scope**: 1–2 cuentas en fase 1, decenas después; cientos de miles de comentarios/mes; ráfagas de miles por hora en una cuenta.

## Constitution Check

| Principio | Cómo se cumple | Estado |
|---|---|---|
| I. Consentimiento | Todo envío es respuesta a una acción de la persona dentro de ventana; la inscripción y el consentimiento del trámite ocurren en WhatsApp con teléfono verificado; responder un comentario no es permiso de campañas | ✅ |
| II. Baja irreversible | «BAJA» en cualquier canal suprime a la persona vinculada en todos; se evalúa antes de cualquier respuesta (`Cola.tomar` y `completar`); las acciones de red no la eluden | ✅ |
| III/IV. QR y puerta | No se tocan; el QR del puente a WhatsApp contiene solo un código de campaña (no datos personales) | ✅ |
| V. Autoridad | CRM: cuentas, reglas, contactos de red, campaña, embudo. Portero: webhooks, interacciones, cupos y ejecución del envío por red. Bot: conversación, identidades, historial y único emisor por conversación. Integración por feed y sobre, sin acceso del bot a tablas del CRM; publicaciones con fuente, revisión y vigencia | ✅ |
| VI. No romper producción | V40 y 021 aditivas; `intake` y texto de entrada intactos; campos de contrato opcionales; puerto falso en `dev` para cada red | ✅ |
| VII. Autonomía acotada | El código decide publicar/enviar/vincular desde reglas aprobadas; la IA solo clasifica DMs libres en modo cerrado; falla de IA → derivar | ✅ |
| VIII. Independencia | El portero guarda la copia del catálogo (cuentas+reglas) y opera sin CRM; el bot sigue atendiendo; lo que debe contarse al CRM se acumula en `portero_sobre` y se entrega al volver | ✅ |
| Stack | UUIDv7; OpenAPI actualizado en el mismo cambio; auditoría de solo inserción; español; mensajería por HTTP directo, sin SDK de terceros | ✅ |
| Flujo de trabajo | `conversation-service/` del frente de chatbots (revisión de Kuchao); CRM y consola, Andy. TODO(REPARTO_PAQUETES): el módulo `redes/` no tiene dueño escrito; se asigna a Andy por ser consola/CRM y se anota en el PR | ✅ (anotar) |

**Re-check post-diseño**: una excepción justificada en Complexity Tracking (cliente HTTP de escritura en `redes/`).

## Arquitectura (puertos y adaptadores, portero de redes)

```
 Meta / TikTok ──webhooks──► CADDY ──► PORTERO (contenedor propio, misma imagen que el bot)
                                       ├ api/webhooks: firma, guardar portero_evento, 200
                                       ├ canales/ (PUERTO Canal)  instagram · messenger · tiktok · falsos
                                       ├ reglas: Disparador (Strategy) + Accion (Strategy) -> respuesta pública / DISPARO
                                       ├ cola por cuenta + cupos (750 privadas/h con colchón) + rotación + freno
                                       └ renovación de tokens, sondeo de reserva, salud, latido
          ingreso normalizado (mismo contrato que WhatsApp) │ ▲ acuse (ENTREGADO|RECHAZADO|INCIERTO)
                                                            ▼ │ POST /interno/v1/envios
                                       BOT (conversation-service): turnos -> recorridos 012 · grupos 013 · calendario ·
                                       baja · IA modo cerrado · historial · toma humana · despachador (único emisor)
                                                            │ feed 012/013 + sobre
 CRM (Spring) ◄── catálogo versionado (cuentas, reglas, campañas) ── PORTERO      CONSOLA: Redes ▸ Automatizaciones ·
  redes/automatizacion: OAuth, renovación, credencial cifrada, reglas, contacto_red, embudo        Bandeja (icono) · Ajustes
```

Reglas de dependencia: `dominio/*` no importa `canales/*` ni `infraestructura/*`; los adaptadores no importan el
motor de reglas; el portero y el bot **no leen las tablas del otro** (HTTP y contrato). Cada adaptador y cada
estrategia se prueba sin red y sin base. Quitar la función = parar el contenedor del portero.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/014-redes-automatizaciones/
├── plan.md · research.md · research-openreply.md · data-model.md · quickstart.md · tasks.md
├── checklists/requirements.md
└── contracts/
    ├── canales.md          # portero, puerto Canal, eventos normalizados, entrada/salida con el bot
    └── redes-feed-y-crm.md # catálogo, sobre, API de la consola
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V40__redes_automatizaciones.sql
src/main/java/com/renaser/crm/renaser_crm/
├── redes/automatizacion/            # NUEVO subpaquete dentro de `redes`
│   ├── dominio/   CuentaRed, ReglaRed, ContactoRed + repositorios
│   ├── aplicacion/ ConexionCuentas, RenovacionDeTokens, GestionReglas, CatalogoParaPortero, VinculoIdentidad,
│   │               EmbudoPublicacion, PuenteWhatsApp (enlace+QR), RecepcionDelPortero
│   ├── infraestructura/ ClienteOAuthMeta (ÚNICA clase con POST), FalsoOAuthMeta, ClientePortero
│   └── web/       AutomatizacionesAdminController, RedesOauthController, RedesIntegracionController, ManejadorAutomatizaciones
├── conversationclient/BandejaConversacion.java         # + canal/red/origen opcionales
├── contactos/…                                          # contacto_red visible (lectura)
└── shared/audit/Acciones.java                           # + RED_CUENTA_*, RED_REGLA_*, RED_VINCULO_*
contracts/openapi-crm.yaml · contracts/openapi-chatbot-integration.yaml · contracts/openapi-conversation.yaml
crm-ui/src/app/
├── core/redes-auto/                 # NUEVO cliente + modelos + textos llanos
├── features/redes/automatizaciones/ # NUEVO: cuentas, reglas, editor-regla, simulador, registro, (fase 3: salud, embudo), puente-qr
├── features/conversations/{bandeja,presentacion,conversation-list}.ts  # + chip de red, filtro, «Vino de»
├── features/settings/redes-limites.ts                   # NUEVA tarjeta
└── features/contactos/…                                 # + fila «de red»
conversation-service/
├── migrations/021_portero_redes.sql
├── src/renaser_conversacion/
│   ├── portero/                       # NUEVO paquete (entrypoint `python -m renaser_conversacion.portero`)
│   │   ├── app.py · main.py · webhooks.py · interno.py · catalogo.py
│   │   ├── canales/{puerto,registro,instagram,messenger,tiktok,falsos,errores}.py
│   │   ├── dominio/{reglas,disparadores,acciones,normalizacion,cupos,vinculo}.py
│   │   └── workers/{envios,renovacion,sondeo,salud,sobre}.py
│   ├── dominio/{contratos,modelos,politica,recorridos}.py     # ampliados con campos opcionales (DISPARO, SujetoRed, canal)
│   ├── infraestructura/remoto.py      # NUEVO: CanalRemoto = cliente del portero para el despachador del bot
│   └── workers/{envios,turnos}.py     # ampliados (destino_remoto, ingreso de red)
├── Dockerfile (sin cambio: el portero usa otro CMD)
├── evals/escenarios-redes.json · tests/{unit,integration,contract}/test_portero*.py
└── tools/escenarios_redes.py
deploy/{conversation-prod.compose.yaml, conversation.Caddyfile, conversation.env.ejemplo, respaldo-conversacion.sh}  # + servicio portero, rutas /webhooks y /oauth, variables, alertas, respaldo a S3
.github/workflows/desplegar.yml                       # + imagen/servicio portero y archivos de Caddy
e2e/playwright/tests/redes-automatizaciones.spec.ts
docs/redes-automatizaciones.md  (guía de operación, al final)
```

**Structure Decision**: un subpaquete propio por lado (`portero/`, `redes/automatizacion/`,
`features/redes/automatizaciones/`) y una sola imagen. Cada frente edita solo lo suyo.

## Fases y entregas

| Fase | Contenido | Historias | Se puede probar sola |
|---|---|---|---|
| **0 Bases** | `t3.medium`, CI despliega bot + portero + Caddy, alertas (portero sin latido, cola, token por vencer), respaldos a S3 de las bases del bot/portero, contenedor del portero vacío con `/salud`, falsos | — | `docker compose` local + despliegue de prueba |
| **1 Instagram MVP** | contratos, migraciones, adaptador IG, webhooks, motor de reglas, cupos y cola por cuenta, OAuth + renovación en CRM, reglas + simulador + registro, puente QR/enlace, contacto de red, vínculo, Bandeja con icono, continuidad (recorridos/grupos/baja por el bot) en 1–2 cuentas **propias** en modo prueba | US1, US3, US4 (registro), US5 básico | Q1, Q2, Q3, Q6 con falsos; luego cuenta real |
| **2 Medir 4 semanas** | contador de contactos/mes e inscripciones desde redes, informe semanal, **criterio de parada**: < 2 000 contactos/mes o ninguna inscripción atribuida → se detiene lo de fase 3 | — | informe |
| **3 Escalar** | más cuentas IG, Messenger, panel de salud por cuenta, embudo por publicación, `human_agent` opcional | US2, US4, US6 | Q4, Q5, Q7 |
| **4 TikTok** | 4a puente QR/enlace (ya en fase 1); 4b adaptador con DM entrante y respuesta en 48 h según acceso aprobado | US7 | Q8 |

Salida a producción por escalón (nunca todo junto): (1) cuenta de prueba del equipo, reglas en modo prueba;
(2) una cuenta real; (3) segunda cuenta. El dueño decide cada escalón.

## Complexity Tracking

| Decisión | Por qué hace falta | Alternativa más simple descartada porque |
|---|---|---|
| `ClienteOAuthMeta` con POST en el módulo `redes` (hoy solo GET, `SoloLecturaMetaTest`) | El CRM es dueño de OAuth y renovación; el intercambio de código por token es POST | Que el bot haga OAuth: duplicaría cifrado, consola y TikTok OAuth; se ajusta la prueba para permitir **solo** esa clase |
| Puerto + registro + adaptadores desde el inicio, aunque el MVP es Instagram | El dueño exige 3 redes y muchas cuentas; el puerto es lo que impide reescribir | Cablear Instagram y copiar: es lo que hace OpenReply |
| Portero como proceso aparte (misma imagen) | Aislar las caídas, los límites y los webhooks públicos de redes del bot de WhatsApp; despliegue y apagado independientes | Meter webhooks de redes en el bot: un pico de Instagram podría frenar WhatsApp |
| Dos Strategy (disparador y acción) | Combinaciones sin explosión de clases; pruebas puras | Un `switch` por tipo de regla |
| Cola y cupos por cuenta en Postgres (`portero_envio`, `portero_cupo`) | Aislar cuentas sin Redis | Redis/BullMQ: pieza nueva que operar y respaldar |
| Credencial cifrada en el catálogo al portero | VIII: el portero opera sin CRM | Pedir el token al CRM en cada envío: se detiene sin CRM |
| Código de vínculo `(r:…)` además de `(c:…)` | Unión verificada (SC-004) | Fiarse del teléfono dicho en el chat o del nombre |

## Enmienda 16/10/2026: Instagram con Facebook Login

Ver `research.md` (R4-bis). Resumen: Instagram usa `graph.facebook.com` y el token de Página de un System User (el mismo
mecanismo que Facebook); se quitan el OAuth (de las dos redes) y la renovación de tokens; `red_cuenta` gana `id_pagina`
(CRM V41) y `portero_cuenta` también (bot 022); la consola tiene un solo «Conectar» (token del servidor o pegado ▸ elegir cuenta).
`ClienteOAuthMeta` pasó a `ClienteConexionMeta` y su única escritura es `suscribirWebhooks`. En el diagrama y la tabla de
complejidad de arriba, donde dice OAuth o renovación, léase «sin OAuth, sin renovación».
