# Quickstart: validar los flujos por campaña

**Spec**: [spec.md](spec.md) · Modelo: [data-model.md](data-model.md) · Contratos: [contracts/](contracts/)

Todo en local sobre `012-flujos-por-campana`. **Nunca las bases 5433/5434**: bot y CRM de ensayo en
15434/15435 (`deploy/conversation-compose.yaml`). Sin push, sin PR, sin producción.

## 1. Puertas automáticas

```bash
./mvnw verify                                   # CRM (IT con TEST_CRM_JDBC_URL → 15435)
npm --prefix crm-ui test                        # consola
(cd conversation-service && uv run pytest)      # bot (incluye tests/contract/test_openapi.py)
```

Escenarios: los 112 existentes **con el motor falso** como no-regresión en cada tarea. Con el modelo real solo
cuando el dueño lo pida y **≤ 50 escenarios** por corrida:

```bash
cd conversation-service
uv run python tools/escenarios_whatsapp.py --archivo evals/escenarios-recorridos.json --rubrica --max 50 \
  --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar --llaves ../.keys/dev-ed25519.json --clave-modelo-de ../.env
```

## 2. Pruebas manuales (consola + canal falso)

| # | Paso | Resultado esperado | Cubre |
|---|---|---|---|
| Q1 | Campaña A (gratis): «Conversación del bot» → «Empezar con la plantilla de evento gratuito», cambiar un texto, «Aprobar y publicar» | Sin pantalla nueva; ≤ 10 min; renglón de la lista «Conversación del bot: lista» | US3, SC-001 |
| Q2 | Escribir «Hola (c:códigoA)» | Llega el paso «Bienvenida» con sus botones, texto idéntico al aprobado y marcadores llenos | US1 |
| Q3 | Responder «quiero anotarme» | Se ejecuta INSCRIBIR; «inscripción» solo tras confirmar el CRM | US1, US5 |
| Q4 | Escribir con el código de B (pagada); luego otra vez con el de A | A se cierra «CAMBIO_DE_CAMPANA»; B empieza; al volver a A retoma su paso; ficha: dos recorridos, datos separados | US2, SC-003 |
| Q5 | Con A y B vigentes: un número nuevo escribe «hola» (menú de siempre, no abre nada); otro con enlaces previos a A y B o inscrito en ambos escribe «hola» | Sin relación: menú. Con relación a ambas: «¿Sobre cuál evento?» con 2 botones y «Otro evento»; «lo de Arequipa» elige sin preguntar; con una sola: «¿Me escribes por el …?» | US2 (R8.3) |
| Q6 | En B tocar «Pagar» sin pagar; luego simular Hotmart `PURCHASE_APPROVED` | `CHECKOUT` → `PAGO_CONFIRMADO` en ≤ 60 s; el bot nunca dijo «pagaste» antes | US5, SC-005 |
| Q7 | Publicar v2 de A con una conversación a mitad en v1; «Volver a la versión anterior» | La de v1 termina en v1; nuevas usan v2; tras volver, v1; auditoría con actor y motivo | US4, SC-006 |
| Q8 | Ajustes → calendario: tope comercial 1/día. Programar 2 invitaciones (A y B) y 1 recordatorio a la misma persona; otra a las 21:30 | Sale recordatorio + 1 invitación; la otra «tope por persona»; la de 21:30 reprogramada a las 08:00; todo visible en la ficha | US6, SC-004 |
| Q9 | BAJA a mitad del flujo | Recorrido cerrado «BAJA», ningún envío posterior de ninguna campaña | FR-010 |
| Q10 | Tomar la conversación en la consola a mitad del flujo, devolverla | El flujo no avanza mientras está tomada; retoma al devolver | Edge |
| Q11 | Campaña sin flujo | El bot responde exactamente como hoy (menú y captación) | FR-009 |
| Q12 | Apagar el CRM y escribir con código de A | El bot sigue con la versión que tiene; INSCRIBIR queda pendiente con texto aprobado | Principio VIII |

## Línea base

Antes de cualquier código de la spec, en `012/f5-evaluacion-v2` (desde `integracion/012`, `b367e20`), el 15/10/2026.
Bases de ensayo de `deploy/conversation-compose.yaml` (bot 15434, CRM 15435); nunca 5433/5434.

| Puerta | Comando | Resultado |
|---|---|---|
| MVN | `TEST_CRM_JDBC_URL='jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm' ./mvnw -Dspring.test.context.cache.maxSize=4 -Dspring.datasource.hikari.maximum-pool-size=4 verify` | **BUILD SUCCESS**: 839 unitarias + 602 de integración, 0 fallos, 0 errores, 0 omitidas; 3 min 8 s |
| NG | `npm --prefix crm-ui test -- --watch=false` | **En verde**: 126 archivos, 1598 pruebas; 29 s |
| PY | `cd conversation-service && TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation uv run pytest` | **546 aprobadas**, 0 fallos; 1 min 54 s (sin los 39 de F5, que llegan después: 585 con ellos) |
| ESC0 | `uv run python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar --llaves ../.keys/dev-ed25519.json` (motor falso, sin clave) | **112/112 sin fallas** |

Notas: el comando de PY del párrafo 1 (`uv run pytest` sin base) salta las pruebas que piden `TEST_DATABASE_URL`;
la puerta se corre siempre con la base 15434. El corredor usa el motor falso por defecto; el modelo real exige
`--real`, queda limitado a `--max` (50) y pasar de 50 pide `--confirmo-costo`. El JAR de ESC0 es el de
`target/` de la raíz del repo (compilado el 14/10/2026), porque ESC0 no ejercita nada de la spec 012.
