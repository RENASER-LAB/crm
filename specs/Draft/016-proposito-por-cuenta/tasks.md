# Tasks: Propósito por cuenta de redes

**Input**: [spec.md](spec.md), [plan.md](plan.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts)

**Abreviaturas**: `CS` = `conversation-service/src/renaser_conversacion` · `CST` = `conversation-service/tests` ·
`J` = `src/main/java/com/renaser/crm/renaser_crm/redes/automatizacion` · `JT` = `src/test/java/com/renaser/crm/renaser_crm/redes` ·
`UI` = `crm-ui/src/app` · `MVN` = `./mvnw clean verify` (15435) · `PY` = `uv run pytest -q` (15434) + `uv run ruff check` ·
`NG` = `npm --prefix crm-ui test` y `run build` · `ESCR` = `uv run python tools/escenarios_redes.py` (motor falso).

**Formato**: `- [ ] Txxx [P] [USn] Descripción con ruta · Verifica: …`. Un commit por bloque. P1 completa y verde antes de P2.

## Bloque 0: Specs

- [x] T001 Línea base: `PY` y `ESCR` en verde antes de tocar código (anotado al pie de `quickstart.md`)
- [x] T002 Artefactos spec-kit en `specs/Draft/016-proposito-por-cuenta/`

## Bloque 1 (P1): CRM

- [x] T010 [US2] `V42__red_cuenta_proposito.sql` según [data-model](data-model.md) · Verifica: `MVN` migra desde V41
- [x] T011 [US1] `J/aplicacion/ResolucionDeFlujo.java` (espejo del resolutor del portero) + `contracts/resolucion-casos.json` · Verifica: `ResolucionDeFlujoTest` pasa todos los casos
- [x] T012 [US2] `J/aplicacion/GestionPropositos.java` y `RepositorioRedes` (leer/guardar propósito): validaciones en llano, revisión del catálogo, auditoría `RED_CUENTA_PROPOSITO` · Verifica: `RedesPropositoIT`
- [x] T013 [US3] `GestionReglas`: `campanaModo` (`CUENTA|EXPLICITA|NINGUNA`), compatibilidad con clientes anteriores, validación · Verifica: `RedesPropositoIT`, `RedesAdminIT` existentes en verde
- [x] T014 [US1] `CatalogoParaPortero`: `proposito` por cuenta con la herencia resuelta, `campana_modo` por regla, huella de propósitos en el `ETag`; campaña archivada → `null` · Verifica: `CatalogoPropositoIT`
- [x] T015 [US2] `AutomatizacionesAdminController` `PUT /cuentas/{id}/proposito`; `ConexionCuentas.Vista` con `proposito` · Verifica: `RedesPropositoIT`
- [x] T016 [US4] `ConsultasRedes.simular`: `porCuenta[]` y `mensajeDirecto[]` · Verifica: `SimuladorPropositoIT`
- [x] T017 `contracts/openapi-crm.yaml` + regenerar `UI/core/api` · Verifica: `api:gen` sin diff extra y `NG` compila

## Bloque 2 (P1): bot y portero

- [x] T020 [US2] `CS/../migrations/024_proposito_por_cuenta.sql` · Verifica: `test_portero_migracion.py` (migra desde 023, esquema anterior intacto)
- [x] T021 [US1] `portero/dominio/proposito.py`: `ResolutorDeFlujo`, registro de estrategias, `campana_efectiva` · Verifica: `test_proposito_resolucion.py` con los casos compartidos
- [x] T022 [US1] `portero/catalogo.py`: aplicar propósito y `campana_modo` (también con la misma `revision`) · Verifica: `test_proposito_catalogo.py`
- [x] T023 [US1] `portero/workers/eventos.py`: `_mensaje` aplica el propósito; continuación en 24 h; `NINGUNO` con Registro; `campana_efectiva` en `_enlace_whatsapp`, `_disparo*`, `_contacto` y `ya_recibio` · Verifica: `test_proposito_cuentas.py`
- [x] T024 [US1] `dominio/contratos.py` (`campana_codigo`), `dominio/redes.py` (atribución `codigo_dado` una vez por campaña) · Verifica: `test_proposito_bot.py`
- [x] T025 [US1] `workers/turnos.py` + `dominio/recorridos.py`: recorte de publicaciones a la campaña, recorridos en redes, `INSCRIBIR`/`REENVIAR_QR` a WhatsApp, sin sobre al CRM · Verifica: `test_proposito_bot.py` (incluye `CAMBIO_DE_CAMPANA`)
- [x] T026 [US5] Estrategias `SOLO_ENLACE` y `HUMANO` · Verifica: `test_proposito_cuentas.py`
- [x] T027 [US4] `portero/simulacion.py`: cuentas con propósito en el mundo de escenarios · Verifica: `ESCR`
- [x] T028 Escenarios `prop-*` en `evals/escenarios-redes.json` y `tools/escenarios_redes.py` · Verifica: `ESCR` con los 71 anteriores + nuevos

## Bloque 3 (P1): consola

- [x] T030 [US2] `UI/core/redes-auto/*`: tipos, mapeo y `cambiarProposito` · Verifica: `redes-auto-api.spec.ts`
- [x] T031 [US2] `cuentas.ts`: tarjeta por cuenta con «¿Qué hace esta cuenta?» en 3 pasos y aviso al encender en `NINGUNO` · Verifica: `cuentas.spec.ts`
- [x] T032 [US3] `regla-modelo.ts` y `regla-editor.ts`: «¿De qué campaña es?» (la de cada cuenta / una en especial / ninguna) y avisos · Verifica: `regla-modelo.spec.ts`, `reglas.spec.ts`
- [x] T033 [US4] `simulador.ts`: «En @cuenta esto ofrecería X (de la regla / de la cuenta)» y mensaje directo sin regla · Verifica: `simulador.spec.ts`
- [x] T034 Revisión de diseño con `emil-design-eng` y `taste-skill`; build de producción · Verifica: `NG`

## Bloque 4 (P1): docs

- [x] T040 `docs/redes-automatizaciones.md` (propósito, migración de las 10 cuentas, pasos de la consola) y script `tools/proponer_propositos.py` (solo lectura) · Verifica: prueba del script
- [x] T041 `docs/bitacora.md`

**Checkpoint P1**: `MVN`, `PY`, `ESCR`, `NG` en verde.

## Bloque 5 (P2): GENERICO

- [x] T050 [US6] CRM: `guia` y `preguntas` en `GestionPropositos`, validación y catálogo · Verifica: `RedesPropositoIT`
- [x] T051 [US6] Bot: `proposito` en `MensajeRed`; manejador `GENERICO` con guía + preguntas (reutiliza el conocimiento de la 011 si encaja), guardas anti-alucinación y anti-inyección, derivación si no sabe · Verifica: `test_proposito_generico.py`
- [x] T052 [US6] Portero: estrategia `GENERICO` · Verifica: `test_proposito_cuentas.py`
- [x] T053 [US6] Consola: guía y preguntas en la tarjeta · Verifica: `cuentas.spec.ts`
- [x] T054 [US6] Escenarios `prop-gen-*` y rúbrica (0 precios o eventos inventados) · Verifica: `ESCR`
- [ ] T055 Corrida opcional con DeepSeek real (≤ 20 escenarios) **solo si el dueño la autoriza**: no se hizo

## Bloque 6: cierre

- [x] T060 Suites completas: `MVN`, `PY`, `ruff` (≤ 110), `ESCR`, `NG`
- [x] T061 Detener las bases (`docker stop`) y revisar que no queden procesos
