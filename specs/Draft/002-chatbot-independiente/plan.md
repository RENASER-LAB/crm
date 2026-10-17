# Implementation Plan: Chatbot independiente de RENASER

**Feature**: `002-chatbot-independiente` | **Date**: 2026-10-02 | **Spec**: [spec.md](spec.md)
**Git**: trabajo local sobre `main`; el identificador de Spec Kit no acredita una rama Git creada.
**Status**: Diseño de implementación. No acredita bot implementado, pruebas de aplicación ni despliegue.

## Summary

Construir un servicio conversacional que atienda WhatsApp con historial y captación propios,
conserve las funciones actuales de RENASER y use el CRM mediante contratos. Mantener la autoridad
comercial en CRM y mover autoridad de chat, atención y envío del número migrado al nuevo servicio.
El primer incremento demuestra conversación sin CRM. El corte exige las seis historias y paridad.

**Condición vigente del usuario (2026-10-02)**: primero implementar y probar en local.
No subir cambios, desplegar fuera del equipo ni activar WhatsApp real durante esta fase.
Probar las integraciones con dobles o instancias locales aisladas y datos ficticios.
Los pasos de publicación/piloto permanecen diferidos hasta una nueva indicación del usuario.

## Technical Context

**Language/Version**: Python 3.12 nuevo servicio; Java 25/Spring Boot 4.1.1 y Angular 22 existentes.
**Primary Dependencies**: FastAPI, Pydantic, psycopg, httpx; PydanticAI candidato tras spike;
Angular para bandeja independiente. Congelar versiones reales en cada lockfile durante setup.
**Storage**: PostgreSQL 16 propio y credenciales sin permisos sobre CRM; objetos de audio con
caducidad y acceso autenticado. SQL versionado y runner transaccional para migraciones del bot.
**Testing**: pytest/httpx, Postgres real para concurrencia, pruebas de contrato Java/Python,
Vitest para UI, evaluación IA versionada y ensayo de corte con proveedor falso.
**Target Platform**: Linux/contenedores, TLS en proxy; despliegue y salud independientes de Java.
**Project Type**: Servicio HTTP + workers + bandeja web + adaptadores en CRM existente.
**Performance Goals**: SC-001–SC-009; texto p95 <=8 s y audio <=20 s en carga de ensayo.
**Constraints**: No SQL del modelo ni acceso a tablas CRM; sin LangGraph en el recorrido nuevo;
un emisor por número; preserve contratos públicos, consentimiento, QR y escáner sin internet.
**Scale/Scope**: Un número piloto; 50 conversaciones activas y 5 entradas/s como objetivo inicial
medible. No es una afirmación de capacidad real del despliegue existente.

## Constitution Check

| Principio 2.0.0 | Decisión y evidencia requerida |
| --- | --- |
| I Consentimiento | Separar respuesta solicitada, trámite y campañas; conservar aceptación y origen |
| II Baja irreversible | Supresión local antes del despacho; propagación confirmada y prueba de reintento |
| III QR opaco | Ticket sigue en CRM; test de reenvío e invalidación sin datos personales en token |
| IV Puerta sin internet | Escáner conservado; regresión de firma/cola antes del corte |
| V Autoridades | Modelo de datos y contratos separan conversación de negocio y publicación de lectura |
| VI No romper producción | Matriz de paridad, migraciones aditivas, respaldo y flag por número apagado |
| VII Autonomía acotada | IA propone; validadores y CRM ejecutan; publicaciones oficiales siguen revisadas |
| VIII Independencia | Ensayo con CRM detenido, reinicio, sincronización y bandeja independiente |

Control previo y posterior al diseño: compatible con constitución 2.0.0. Estos controles validan
el diseño; la implementación debe aportar evidencia de cada fila. La enmienda mayor reemplaza
la prohibición global antigua de autonomía solo dentro del alcance expresamente autorizado.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/002-chatbot-independiente/
  spec.md
  plan.md
  research.md
  data-model.md
  parity-matrix.md
  quickstart.md
  tasks.md
  contracts/integracion-v1.md
  checklists/requirements.md
  sources/plan-original-2026-10-01.md
```

### Source Code (repository root, destinos de implementación)

```text
conversation-service/
  pyproject.toml, uv.lock, .env.example, Dockerfile
  src/renaser_conversacion/
    api/                 webhook, conversaciones, comandos y sesión
    dominio/             modelos, estados, política, observaciones y permisos
    agentes/             puerto IA, coordinación, validadores, conocimiento
    infraestructura/     PostgreSQL, Meta, CRM, transcripción, medios, autenticación
    workers/             turnos, envíos, sincronización, retención
  migrations/
  tests/{unit,integration,contract}/
  evals/
conversation-ui/
  src/app/{auth,conversaciones,seguimiento,conocimiento,metricas}/
contracts/openapi-conversation.yaml
contracts/openapi-crm.yaml
src/main/java/com/renaser/crm/renaser_crm/conversationclient/
src/main/java/com/renaser/crm/renaser_crm/api/
src/main/resources/db/migration/
deploy/conversation-compose.yaml
```

**Structure Decision**: Nuevo servicio y UI con ciclos independientes; `agent-service/` conserva
consumidores heredados. Esos destinos aún no se crean como aplicación en esta fase documental.

## Recorrido y transacciones

1. Webhook verifica firma sobre bytes originales, cuenta y tamaño. Una transacción guarda
   inbox/mensajes y solo después devuelve 200; duplicado devuelve 200 sin repetir efectos.
2. Worker toma trabajo con lease y fencing token por conversación. Secuencia local creciente,
   revisión esperada, agrupación corta configurable de ráfagas y resumen con referencia a mensajes.
3. Resuelve conocimiento vigente y permisos localmente, ejecuta IA con presupuesto; el conector
   CRM no es requisito para preguntas generales. Consultas actuales de negocio usan API autorizada.
4. Transacción guarda resultado, observaciones, propuesta saliente y outbox de integración.
5. Despachador revalida revisión, baja, autorización, ventana, plantilla y dueño del número.
   Solo este adaptador llama a Meta. Aceptado, entregado, leído y fallido son estados distintos.
6. Integración reintenta con backoff/jitter; receptor aplica deduplicación y cambio en una misma
   transacción. Un ACK de transporte no es éxito comercial; son necesarios resultado e IDs CRM.
7. Timeout de envío implica INCIERTO y conciliación; no repetir automáticamente. Timeout de
   operación CRM conserva operation_id y consulta/repite con la misma clave.

### Carreras de atención

Toma humana y despacho comparten coordinación persistente por conversación. La toma solicitada
bloquea nuevos despachos. No se confirma como TOMADA mientras exista envío en vuelo sin resultado
conciliado; se muestra «toma pendiente». Un envío ya aceptado no puede retirarse. Una revisión
posterior invalida borradores aún no despachados. La exclusión solo en memoria no cumple.
En caso incierto persistente, alertar y exigir conciliación operativa antes de afirmar aceptación.

### Operaciones de negocio y agenda

Registro/confirmación/cancelación/días/QR son comandos validados en CRM con resultado recuperable.
La emisión del ticket nunca depende de que IA afirme haberlo creado. La agenda sigue determinista
en CRM, publica solicitudes de envío por la autoridad nueva y confirma aplicación del despacho.
Durante caída de CRM, recordatorios no publicados aún no se inventan; los ya publicados se
revalidan por vigencia. La bandeja informa degradación de operaciones comerciales.

## Seguridad, conocimiento y medios

- Servicio a servicio: TLS y credenciales opacas rotables con scopes/cuentas; el ámbito procede
  de la credencial, no solo del cuerpo. El modelo nunca elige su propia autorización.
- Operadores: identidad individual y sesión propia; cookie HttpOnly/Secure/SameSite, CSRF,
  rate limit de login, expiración, revocación y auditoría sin contraseña/token.
- Conocimiento: publicación completa versionada, cursor de cambios con recuperación y tombstones.
  FAQ generales sin expiración solo si publicador lo declara; datos dinámicos requieren vigencia.
- Medios: descargar únicamente media_id del canal mediante adaptador, límites de tipo/tamaño/duración,
  almacenamiento privado, expiración y registros sin URL firmada. Audio ambiguo pide confirmación.
- No convertir mensajes de cliente en conocimiento oficial ni incluir datos ajenos en prompts.
- Eliminación: tombstone por sujeto/ámbito bloquea eventos antiguos; borrar copias, adjuntos,
  proyecciones y evaluaciones según política configurada, con pendientes visibles.

## Secuencia y puertas de salida

1. **Preparación**: contratos propuestos, paridad y prueba de compatibilidad de IA; generar lockfiles.
2. **Fundación**: BD propia, migraciones, fakes, autorización, inbox/outbox y recuperación.
3. **US1**: conversación y captación con CRM apagado, texto y respaldo. Demostración local.
4. **US2 + US4**: comandos CRM, idempotencia, conocimiento, capturas, conflictos y seguimiento.
5. **US3**: bandeja humana independiente y carreras; integrar acceso desde consola.
6. **US5**: audio, evals, métricas y presupuestos. Medir con proveedor elegido antes del piloto.
7. **US6**: importar historial, redirigir TODOS los emisores, shadow sin envíos reales, piloto de
   un número, ensayo de retorno y restauración. Cutover condicionado a resultados, no a fecha fija.

Un incremento terminado se marca en tasks.md después de sus pruebas. El MVP local es US1;
US1 sola no autoriza migrar producción. Nuevos canales/pagos no se añaden a esta entrega.

## Operación y costos

Límites separados para CRM, IA, transcripción y canal. `/health/live` indica proceso vivo;
`/health/ready` exige BD/migraciones propias, no CRM/LLM; dependencias publican estado degradado.
Alertas: pendientes sin atender 15 min (configurable por horario), outbox >5 min, error de firma,
credencial revocada, plantilla no válida y presupuesto al 80/100 %. Presupuesto no configurado
impide proveedor real; uso desconocido de costo conserva tokens y se reconcilia sin asumir cero.
Repartir presupuesto entre workers de forma atómica antes de consumo; limitar llamadas y tokens.
Backups cifrados y restauración ensayada para RTO 60 min/RPO 15 min. Antes del piloto registrar
responsable, topología, volumen, precio vigente del modelo/canal y política de retención acordada.

## Validación requerida

[quickstart.md](quickstart.md) define comandos de herramientas y escenarios. Se requieren pruebas
unitarias relevantes, contratos, Postgres real para carreras, CRM desconectado y evaluación IA.
En corte: pruebas Java, UI y agente heredado existentes, más todas las nuevas, con canales falsos
por defecto. Credenciales reales y cambios de Meta solo en el procedimiento de piloto.

## Complexity Tracking

| Complejidad | Razón | Alternativa evaluada |
| --- | --- | --- |
| Servicio/base adicionales | Historial y recepción independientes del CRM | Mismo proceso/base no tolera su caída |
| Bandeja separada | Operador debe atender sin CRM ni su autenticación | Vista solo embebida incumple US3 |
| Doble servicio IA temporal | Preservar consumidores del agente anterior | Reemplazo global aumenta regresión |

No hay violaciones constitucionales justificadas por esta tabla; son costos operativos explícitos.
