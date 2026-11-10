# Tareas: Calificación y Seguimiento (spec 031)

Una tarea en curso a la vez (WIP=1). Cada una termina con su evidencia. Commits por pieza, sin atribución.
Base: la rama con Marcas fase 2 y la fase 3 de agentes (alcance `MARCA`), no main de hoy.

## CRM
- [ ] T001 Migración: `seguimiento_puntaje`, `seguimiento_caso`, `seguimiento_resultado`, tipo `SEGUIMIENTO` en
  `agente_tarea`. **Evidencia:** IT de migración en H2 y limpieza en `PruebaDeIntegracion`.
- [ ] T002 `seguimiento/dominio`: `Calificador` (pesos D-01, desglose) y `Elegibilidad` (BAJA, D-09).
  **Evidencia:** pruebas unitarias por señal, combinación y exclusión.
- [ ] T003 `aplicacion`: `RecalcularPuntajes` (al cambiar una señal y diario) y `ListarElegibles` (por marca, filtro
  por evento). **Evidencia:** IT con reloj fijo.
- [ ] T004 Reglas nuevas del Validador (D-04, D-05, FR-006): ajuste ≤ 10 con frase real, «ya pagué» amable + verificar
  pago, no contacto bloqueado, 24 h / plantilla `seguimiento_interes`, nunca el mismo evento dos veces.
  **Evidencia:** pruebas unitarias del Validador.
- [ ] T005 `LecturaDiaria` (5:00, top 20 por marca), botón «Analizar», cache por huella y topes de la spec 028.
  **Evidencia:** IT: huella igual → no llama a la IA.
- [ ] T006 `web`: API de la bandeja (lista, caso, tomar/soltar, decisión con huella, recalcular con comentario,
  analizar) y envío con recomprobación. Contrato en `openapi-crm.yaml`. **Evidencia:** IT con evento de pago y
  gratuito; BAJA entre aprobar y enviar → no envía.
- [ ] T007 Aprendizaje: `seguimiento_resultado` y reporte de acierto por rango. **Evidencia:** IT.

## agent-service
- [ ] T008 Grafo `seguimiento` (nodos `leer_conversacion` y `redactar`), ruta `POST /agent/seguimiento`, espejo del
  contrato. **Evidencia:** pytest sin red (proveedor falso), guardarraíl de frase real, eval lista.

## Consola
- [ ] T009 `features/seguimiento/`: bandeja por marca con filtro por evento, desglose, etiquetas con evidencia,
  tomar/soltar, aprobar/editar/descartar, recalcular con comentario. **Evidencia:** Vitest.

## Cierre
- [ ] T010 E2E HTTP modo `seguimiento` (pago, gratuito, «ya pagué», «no me escriban») y Playwright; `numeros`,
  `interesados`, `bienvenida`, `marcas` en verde. **Evidencia:** salidas en el PR.
- [ ] T011 `scripts/verificar.sh` completo en verde con `pesado.sh`; revisión del subagente `verificador`; PR.

## Pendiente de Ricardo
- Crear en Meta la plantilla `seguimiento_interes` en la cuenta de cada número.
