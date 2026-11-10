# Plan técnico: agentes por marca (spec 032)

**Base:** Marcas fase 2 (evento con marca, atribución por marca) sobre `base/marcas-eventos`. **Protegido:** nada de
envíos a clientes (las propuestas son internas); no toca landing ni postulantes.

| Requisito | Dónde | Cómo se prueba |
| --- | --- | --- |
| FR-001 `PROYECTO`→`MARCA` | Migración nueva (CHECK de `agente_tarea.alcance_tipo`), enum del contrato `openapi-agent.yaml` y `schemas.py`, `agentes/dominio` | IT de migración; prueba de espejo del contrato; pytest |
| FR-002 Cifras por marca | `agentes/infraestructura/CifrasDeMarca` (suma eventos de la marca + atribución de la spec 029) | IT con evento de pago, gratuito y gente traída por cuenta de otra marca |
| FR-003, FR-004 Propuestas | `agent-service`: el grafo `analisis_proyecto` devuelve `propuestas[]` (tipo D-02, cambio, dato `{cifra, valor}`, resultado esperado); contrato ampliado | Pytest sin red; eval con modelo real |
| FR-005 Validador | Reglas nuevas en `agentes/dominio/Validador`: dato existe en el contexto, muestra D-03, tipo permitido | Unitarias |
| FR-006, FR-007 Bandeja y tareas | `agentes/web` (`/api/admin/agentes/propuestas*`, tareas con responsable y fecha) + consola `features/agentes/propuestas` | IT + Vitest + Playwright |
| FR-008–FR-010 Medición | Tabla `agente_resultado` (línea base, a 7 y 14 días, veredicto D-03) y tarea programada; resultados previos al contexto del Analista | IT con reloj fijo |
| FR-011 Instrucciones por marca | `vault/marcas/<slug>.md` (borradores para aprobar, D-05) leídos por el CRM | IT con y sin archivo |
| FR-012 Ejecución | Cola y cerebro de la spec 028; programación lunes 5:00 | IT de huella sin cambios |
| FR-013 Plantillas | Pantalla «Plantillas» existente; soporte de la cuenta de WhatsApp del número (token por cuenta, spec 025) | IT con la cuenta de otro número (falso de Meta) |

**E2E:** Playwright con `correr-agentes.sh` (consola → CRM → agent-service falso): reporte por marca → propuestas →
aprobar → tarea hecha → resultado simulado; más `numeros`, `interesados`, `bienvenida`, `marcas`.
**Verificación:** `scripts/verificar.sh` con `pesado.sh`; revisión del subagente `verificador`.
