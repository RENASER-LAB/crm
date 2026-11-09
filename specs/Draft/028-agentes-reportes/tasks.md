# Tareas: agentes Sprint 1 (spec 028)

**Entrada:** `spec.md` (reglas 1 a 8, AC-01 a AC-08).

**Rama:** `028-agentes-reportes`, desde `main` **después** de fusionar la spec 027 y la 029 (Proyectos).

**Reglas:** un commit por pieza, sin atribución; puertos de prueba 15434/15435 o H2; nada de postulantes ni landing;
ningún dato personal en logs; pesados con `~/.config/renaser-e2e/herramientas/pesado.sh`.

## CRM
- [ ] T001 `V55__agentes.sql`: tablas `agente_tarea` (tipo, proyecto, período, clave única, estado), `agente_contexto`
  (JSON + huella), `agente_propuesta` (texto, modelo, versión de instrucciones, tokens, costo), `agente_validacion`
  (resultado, regla), `agente_decision` (quién, texto final, huella). Limpieza en `PruebaDeIntegracion`.
- [ ] T002 Módulo `agentes/` con `dominio` (estados, `Validador` con reglas puras y pruebas unitarias),
  `aplicacion` (`GenerarReporte`, `RegistrarDecision`), `infraestructura` (SQL, cliente al `agent-service`, cifras
  desde KPIs/pagos/interesados/cupos) y `web` (`POST/GET /api/agentes/reportes`). Puerto en `shared/ports`.
- [ ] T003 Topes de tokens y de gasto mensual (`renaser.agentes.*`) y estado `PAUSADA_POR_TOPE`.
- [ ] T004 IT en H2: AC-01 a AC-08 con evento de pago y gratuito; el analista con un doble.

## agent-service
- [x] T005 Grafo `analisis_proyecto`, ruta `POST /agent/analisis-proyecto`, contrato en `contracts/openapi-agent.yaml` y su
  espejo en `schemas.py`; instrucciones en `vault/proyectos/<proyecto>.md` con versión.
- [x] T006 Pruebas sin red y eval con DeepSeek (`evals/analisis_proyecto.py`): no inventa cifras, pago vs gratuito.

## Consola
- [ ] T007 `features/agentes/`: botón «Generar reporte» por proyecto y semana, estado, texto, regla y costo.
- [ ] T008 Pruebas unitarias y Playwright (evento de pago y gratuito).

## Cierre
- [ ] T009 Suites completas (`mvnw clean verify`, `pytest` del agente, `ng test`, Ruff) y e2e; PR.
