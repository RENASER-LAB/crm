# Quickstart: Propósito por cuenta

Todo en local, con canales y motor falsos. Bases solo en 15434 (bot) y 15435 (CRM); todo con el cerrojo
`flock …/locks/bases-y-puertos.lock`.

| Q | Qué se prueba | Cómo |
|---|---|---|
| Q1 | Dos cuentas `EVENTO` con campañas distintas y una regla `TODAS` heredada: cada DM recibe solo lo suyo | `pytest tests/integration/test_proposito_cuentas.py -k aislamiento` y escenarios `prop-q1-*` |
| Q2 | `NINGUNO` nunca llama al bot; el Registro dice por qué | `-k ninguno` y `prop-q2-*` |
| Q3 | La campaña de una regla «de la cuenta» / explícita / ninguna | CRM `RedesPropositoIT`, Python `test_proposito_resolucion.py`, casos compartidos `contracts/resolucion-casos.json` |
| Q4 | Carrera del catálogo, campaña archivada, tipo desconocido | `test_proposito_cuentas.py -k "carrera or archivada or desconocido"` |
| Q5 | Conversación abierta con el recorrido de otra campaña | `test_proposito_bot.py -k cambio_de_campana` |
| Q6 | (P2) `GENERICO`: la IA no inventa precios ni eventos | `test_proposito_generico.py` y `prop-gen-*` |
| Q7 | La consola: tarjeta de la cuenta, aviso de encender en `NINGUNO`, editor, simulador | `npm --prefix crm-ui test` |

Comandos de cierre: `./mvnw clean verify` (con `TEST_CRM_JDBC_URL` a 15435), `uv run pytest -q` y `uv run ruff check`
en `conversation-service`, `uv run python tools/escenarios_redes.py`, `npm --prefix crm-ui test` y `run build`.

## Línea base (antes de tocar código)

Sobre `origin/main` 6b32b4c, antes de tocar código (16/10/2026): bot **1276** pruebas en verde (8 min 12 s, base 15434),
`ESCR` **71/71**, consola **1752** pruebas (140 archivos). El CRM (`MVN`) se midió ya con los cambios de la spec: ver el
informe final de la rama.
