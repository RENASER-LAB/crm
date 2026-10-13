# Evidencia — carga (T052, SC-005)

**Fecha:** 2026-10-02. **Entorno:** una máquina local; API y worker reales (un proceso de cada uno),
PostgreSQL 16 del compose de desarrollo, schema efímero. Modelo y canal **falsos**; CRM apagado.

```bash
conversation-service/.venv/bin/python conversation-service/tests/load/escenario.py   # 10 min, 5/s, 50 conversaciones
```

Artefacto: `conversation-service/.e2e-artifacts/carga-20261002T214048Z/resumen.json`.

## Resultado

| Medida | Valor | Criterio |
| --- | --- | --- |
| Entradas enviadas (webhook firmado) | 3.000 en 600 s, 5,0/s | 5/s × 10 min ✅ |
| Respuestas HTTP distintas de 200 | 0 | — |
| ACK del webhook, p95 | 0,036 s | — |
| Latencia entrada → respuesta aceptada por el canal, p50 / **p95** / máx. | 0,163 / **0,276** / 0,346 s | p95 texto ≤ 8 s ✅ |
| Envíos inciertos | 0 | — |
| Respuestas aceptadas / rechazadas por tope | 1.500 / 1.494 | ver nota |

**Tope:** cada conversación recibió ~60 mensajes en 10 minutos. La política limita a 30 respuestas
automáticas por hora y conversación (`CONVERSATION_RESPONSE_LIMIT`), así que 50 × 30 = 1.500
aceptadas y el resto rechazadas con motivo `tope`. Es el comportamiento esperado, no una falla.

## Hallazgo del primer intento

La primera corrida mezclaba preguntas no publicadas («Soy de Arequipa»). El bot derivó esas
conversaciones a una persona (`PENDIENTE_HUMANO`) y dejó de responder en ellas, como corresponde;
al cabo de minutos casi no quedaban conversaciones automáticas y la corrida medía sólo la ingesta.
El escenario final usa sólo preguntas que el conocimiento aprobado responde.

## Lo que no acredita

- **Tiempo del proveedor de IA:** el modelo falso responde al instante. Con un modelo real hay que
  sumar su latencia (p95 típico de 1–4 s según proveedor); con el presupuesto de 8 s queda margen,
  pero se mide en la evaluación real (T040), pendiente por costo.
- **Audio (p95 ≤ 20 s):** sin STT real no se puede medir; con STT apagado cada audio se deriva.
- **Red y Meta reales:** el canal falso no tiene latencia de red.
