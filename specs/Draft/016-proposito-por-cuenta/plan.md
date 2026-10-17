# Implementation Plan: Propósito por cuenta de redes

**Branch**: `016-proposito-por-cuenta` | **Date**: 2026-10-16 | **Spec**: [spec.md](spec.md)
**Input**: [spec.md](spec.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts)

## Summary

Cada cuenta de red declara su propósito (`NINGUNO` por defecto, `EVENTO`, `SOLO_ENLACE`, `HUMANO` y, en la parte 2,
`GENERICO`). Un `ResolutorDeFlujo` con registro de estrategias (patrón de la 014) decide qué hace el portero con un
mensaje directo que ninguna regla atendió; la regla ganadora manda y ante cualquier configuración inválida el bot calla.
La campaña de una regla puede ser «la de la cuenta». Para que `EVENTO` sea real, el bot recibe la campaña en el evento,
la registra como atribución, recorta lo que ve de eventos a esa campaña y corre los recorridos de la spec 012 también
en redes.

## Technical Context

**Language/Version**: Java 25 / Spring Boot 4.1.1 (CRM); Python 3.12 / FastAPI / psycopg (bot y portero); Angular 22 (consola)
**Storage**: PostgreSQL con Flyway (CRM, V42) y migraciones propias del bot (024)
**Testing**: `./mvnw clean verify` (Postgres 15435), `uv run pytest` (15434), `uv run ruff check` (≤ 110 columnas),
`npm --prefix crm-ui test` y `run build`, `uv run python tools/escenarios_redes.py` (motor falso)
**Project Type**: web (CRM + consola) + dos procesos Python (portero y bot) sobre la misma base
**Constraints**: nada de DeepSeek ni Meta reales; no tocar 5433/5434/8080/4200; migraciones solo aditivas

## Constitution Check

| Principio | Cumple | Nota |
|---|---|---|
| I Consentimiento | Sí | `SOLO_ENLACE` y los avisos solo responden a quien escribió (ventana de 24 h); nada proactivo. |
| II Baja irreversible | Sí | «BAJA» va siempre al bot, sin importar el propósito (FR-004); `NINGUNO` no la bloquea. |
| III/IV QR y puerta | N/A | No se tocan. |
| V Autoridad | Sí | El CRM es autor del propósito y de la campaña; el portero solo lo lee por el catálogo. El bot no lee tablas del CRM. Lo que se ofrece sale de datos publicados. |
| VI No romper producción | Sí | Migraciones aditivas; `POST /api/intake` intacto; eventos viejos del portero siguen siendo válidos; las reglas existentes conservan su comportamiento (`EXPLICITA`/`NINGUNA`). **Cambio de comportamiento deliberado**: las cuentas pasan a `NINGUNO` (lo decidió el dueño). |
| VII Autonomía acotada | Sí | La IA de `GENERICO` solo usa la guía; código determinista valida; si no sabe, deriva. |
| VIII Independencia | Sí | El bot sigue atendiendo sin CRM con la copia local del catálogo. |

Sin violaciones; la tabla de complejidad queda vacía.

## Project Structure

```text
specs/Draft/016-proposito-por-cuenta/   spec, plan, research, data-model, contracts/, quickstart, tasks, checklists/
src/main/resources/db/migration/V42__red_cuenta_proposito.sql
src/main/java/.../redes/automatizacion/aplicacion/
    GestionPropositos.java (nuevo)  ResolucionDeFlujo.java (nuevo)  CatalogoParaPortero.java
    GestionReglas.java  RepositorioRedes.java  ConexionCuentas.java  ConsultasRedes.java
src/main/java/.../redes/automatizacion/web/AutomatizacionesAdminController.java
contracts/openapi-crm.yaml  contracts/openapi-conversation.yaml
conversation-service/migrations/024_proposito_por_cuenta.sql
conversation-service/src/renaser_conversacion/
    portero/dominio/proposito.py (nuevo: ResolutorDeFlujo + registro de estrategias)
    portero/catalogo.py  portero/datos.py  portero/workers/eventos.py  portero/simulacion.py
    dominio/contratos.py (campana_codigo)  dominio/redes.py (atribución)  dominio/recorridos.py (redes, filtro)
    workers/turnos.py (recorte de publicaciones, recorridos en redes)
conversation-service/evals/escenarios-redes.json  tools/escenarios_redes.py
crm-ui/src/app/features/redes/automatizaciones/{cuentas,regla-editor,regla-modelo,simulador}.ts
crm-ui/src/app/core/redes-auto/*   crm-ui/src/app/core/api/** (regenerado)
docs/redes-automatizaciones.md  docs/bitacora.md
```

## Orden de trabajo (un commit por bloque)

1. **Specs**: este directorio.
2. **P1-CRM**: V42, `GestionPropositos`, `ResolucionDeFlujo`, catálogo, controlador, OpenAPI, pruebas Java.
3. **P1-Bot**: 024, catálogo del portero, `proposito.py`, `eventos.py`, bot (contrato, atribución, recorte, recorridos en redes), simulación, escenarios.
4. **P1-Consola**: cliente regenerado, tarjetas de cuentas, editor, simulador, pruebas y build.
5. **P1-Docs**: `docs/redes-automatizaciones.md`, script de propuesta, bitácora. **P1 queda completa y verde.**
6. **P2**: CRM (guía y preguntas), portero/bot (`GENERICO` con guardas), consola, escenarios `prop-gen-*`.
7. **Cierre**: suites completas, informe.
