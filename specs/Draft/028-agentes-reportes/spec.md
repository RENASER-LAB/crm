# Agentes del CRM, Sprint 1: estructura de tareas y el Analista de Reportes

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

## Objetivo

Que el equipo pulse «Generar reporte» para un **proyecto** (Paraíso Renaser, Escuela Renaser, Renaser Consulting,
Kelin Merma) y una semana y reciba un resumen redactado por IA, con cifras
que **calcula el CRM, no la IA**. Este sprint deja lista la estructura que después usará el Analista de Seguimiento:
tareas, contexto, propuesta, validación, decisión y bitácora.

Diseño completo, con el porqué de cada decisión: documento «Diseño del sistema de agentes del CRM»
(https://claude.ai/artifact/1f2hPrGSK3Astv6ViQyb6w). Pedido por Ricardo el 09/11/2026.

## Roles

| Rol | Dónde | IA |
| --- | --- | --- |
| Orquestador | CRM, módulo nuevo `agentes/` | No |
| Analista de Proyecto | `agent-service`, grafo `analisis_proyecto` | Sí (DeepSeek, por la fábrica `llm.py`) |
| Validador | CRM, `agentes/dominio` (reglas puras) | No |
| Responsable | Consola, pantalla `features/agentes/` | — |

## Reglas

**Alcance mientras llega la spec 029:** la tarea es genérica (`alcance_tipo` + `alcance_id`). En este sprint solo
existe `EVENTO`; `PROYECTO` y `CUENTA` se activan con la 029 sin cambiar tablas ni contrato.

**Cerebro (decisión de Ricardo, 09/11):** la **suscripción de ChatGPT** con una sola sesión de Codex en el servidor,
como el generador de landings: `AGENTES_AUTH=chatgpt`, `AGENTES_MODELO=gpt-6.1-sol`, `AGENTES_ESFUERZO=xhigh`, sesión en
el volumen `agentes-codex` (aparte de la del generador). Respaldo automático con clave de API (DeepSeek) cuando el plan
llega a su límite o la sesión vence. Ninguna clave en el entorno de Codex en modo suscripción. Las tareas de IA corren
**una a la vez** (cola) y en segundo plano: `POST /api/agentes/reportes` responde 202 con la tarea; un trabajo la
procesa con timeout de 15 min.

**Cuando exista la spec 029 (Proyectos):** el reporte es por proyecto y suma sus eventos y campañas, incluida la gente
que trajeron anuncios desde cuentas de otros proyectos. El agente es uno solo (Analista de Proyecto, grafo
`analisis_proyecto`) y corre una vez por proyecto con `vault/proyectos/<proyecto>.md`.

1. **Una tarea por clave.** `PROYECTO` + proyecto + semana (lunes a domingo, hora de Lima) es único. Pedirlo otra vez
   devuelve la misma tarea; «Regenerar» crea una propuesta nueva dentro de la misma tarea.
2. **Las cifras las calcula Spring** con `KpisService.calcular(eventoId, desde, hasta)` y lo que ya existe de pagos,
   interesados y cupos. Se guardan en `agente_contexto` con su huella SHA-256 antes de llamar a la IA.
3. **El analista solo ve el contexto.** Recibe las cifras y las instrucciones `vault/proyectos/<proyecto>.md` (con su
   versión). No consulta la base ni otros servicios. Devuelve markdown corto (máximo 1200 caracteres) con: lo que
   pasó, lo que preocupa y una acción sugerida.
4. **El Validador comprueba:** que hable del proyecto y la semana de la tarea; que **cada número** del texto exista en
   el contexto (una cifra inventada = `BLOQUEADO`, regla `CIFRA_NO_CALCULADA`); largo máximo; sin teléfonos ni correos.
   Un reporte interno que pasa todo queda `AUTOMÁTICO`.
5. **Si la IA no responde** (sin clave, timeout de 60 s, error), la tarea queda `FALLIDA` con su motivo y se puede
   reintentar. El CRM no se cae y el resto sigue igual.
6. **Costos:** tope de tokens por tarea y tope de gasto mensual configurables (`renaser.agentes.*`). Al pasar el tope
   mensual, las tareas nuevas quedan `PAUSADA_POR_TOPE`.
7. **Bitácora:** cada paso queda auditado (`AGENTE_TAREA_CREADA`, `AGENTE_PROPUESTA`, `AGENTE_VALIDACION`,
   `AGENTE_DECISION`) sin datos personales en claro.
8. **Pago y gratuito:** el reporte de un evento gratuito no habla de ingresos; el de pago incluye ingresos y pagos
   pendientes.

## Fuera de alcance

Seguimiento (Sprint 3), programación semanal (Sprint 2), Google Sheets, mensajes a clientes. Nada de postulantes ni de
la landing.

## Criterios de aceptación

- AC-01 Pulsar «Generar reporte» dos veces para el mismo evento y semana deja una sola tarea.
- AC-02 Las cifras del reporte coinciden con las de la pantalla de KPIs del mismo período.
- AC-03 Un texto con una cifra que no está en el contexto queda `BLOQUEADO` con la regla `CIFRA_NO_CALCULADA`.
- AC-04 Sin clave de IA, la tarea queda `FALLIDA` con motivo legible y el botón permite reintentar.
- AC-05 Evento de pago: el reporte menciona ingresos; evento gratuito: no los menciona.
- AC-06 Al pasar el tope mensual, la tarea queda `PAUSADA_POR_TOPE`.
- AC-07 La consola muestra el reporte, su estado, la regla del Validador y el costo.
- AC-08 Cada paso queda en la auditoría sin datos personales.

## Datos

Migración `V55__agentes.sql` (apta para H2 y Postgres): `agente_tarea`, `agente_contexto`, `agente_propuesta`,
`agente_validacion`, `agente_decision`. El detalle va en `plan.md`.
