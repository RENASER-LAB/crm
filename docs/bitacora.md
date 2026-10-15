# Bitácora del proyecto

Una entrada por sesión de trabajo relevante. La de `agent-service` tiene su propia bitácora en
`agent-service/docs/bitacora.md`.

---

## 2026-10-15 — Spec 012, frente F5: evaluación con rúbrica (T001, T007, T035, T036, T042 parcial)

**Hecho** (rama `012/f5-evaluacion-v2`, desde `integracion/012`)
- Línea base en `specs/012-flujos-por-campana/quickstart.md`: MVN 839 + 602 en verde, NG 1598, PY 546, ESC0 112/112.
- `conversation-service/evals/rubrica.py`: 10 criterios (0 a 2) y 4 vetos. Vetos, «estado CRM» y «permisos» sin
  modelo; los otros 8 criterios (la spec dice «7», pero R7 lista 8: intención, respuesta directa, memoria, voz,
  veracidad, encaje, siguiente paso, cuidado) con juez opcional (`Juez`, `JuezFalso` por defecto, `JuezModelo`
  inyectable con DeepSeek). 31 pruebas en `tests/unit/test_rubrica.py`.
- `evals/escenarios-recorridos.json`: 33 escenarios (cruce, sin código, estados duros, baja, versiones,
  veracidad, sin flujo, calendario, CRM caído) escritos contra los contratos de `specs/012/contracts/`; las
  definiciones validan contra `recorrido-definicion.schema.json`.
- `tools/escenarios_whatsapp.py`: `--archivo`, `--rubrica`, `--max` (50), `--confirmo-costo`, `--real`.
  Motor falso por defecto. Omite (y lista) los escenarios que piden algo que aún no existe.
- `docs/recorridos-por-campana.md`: guía de operación y cómo leer la rúbrica.

**Decisiones**
- El corredor pasa a **motor falso por defecto**; el modelo real exige `--real`. Antes siempre usaba DeepSeek:
  quien repita la corrida real de los 112 debe añadir `--real` (y el tope de 50 la recorta, con aviso).
- La rúbrica no inventa notas: criterios sin juez quedan «no evaluado» y el total se calcula solo sobre lo
  evaluado. Sin el estado real del recorrido (tabla del bot), `estado_crm` da 0, no 2.

**Queda**
- Correr la suite completa (ESCR) cuando existan T019 y T027, primero con motor falso.
- Que el arnés siembre hechos del CRM (inscripción, Hotmart, check-in), dispare envíos del calendario y apague el
  CRM a mitad de turno; hoy esos escenarios se omiten.
- T043: tabla de resultados de quickstart Q1 a Q12 y SC-001 a SC-007 aquí mismo.
