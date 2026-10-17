# Publicación de cambios de prompts y conocimiento (T043)

Estado: proceso definido y runner local disponible. **No existe todavía una evaluación con modelo
real**; ningún cambio de prompt o modelo puede publicarse a un número real hasta registrarla en
`specs/Draft/002-chatbot-independiente/evidencia-calidad.md`.

## Qué se versiona

| Pieza | Dónde vive | Versión |
| --- | --- | --- |
| Instrucciones del motor | `agentes/coordinador.py` (`MotorPydantic`) | commit + `config_version` en `ejecucion_ia` |
| Validadores | `agentes/validadores.py` | commit |
| Conocimiento aprobado | tabla `publicacion` (fuente, entidad, revisión, vigencia, retirada) | `revision` por entidad |
| Dataset de evaluación | `evals/casos.jsonl` (`version` por caso) + `evals/conocimiento.json` | sha256 en el informe |
| Runner | `evals/run.py` (`VERSION_RUNNER`) | constante + commit |
| Modelo/proveedor y límites | variables `CONVERSATION_*` y `CONVERSATION_EVAL_*` | registrados en el informe |

Un mensaje de un cliente nunca modifica conocimiento oficial (US5-3): las correcciones entran
como propuesta del equipo y siguen este proceso.

## 1. Propuesta

1. Registrar el error observado (conversación, fecha, revisión de conocimiento usada).
2. Si el error revela un caso no cubierto, añadir el caso a `evals/casos.jsonl` con un ID nuevo
   (`C101`…), `version: 1` y el comportamiento esperado. Un caso existente no se reescribe: si su
   expectativa cambia, se incrementa `version` y se explica en el commit.
3. Preparar el cambio de prompt o la nueva revisión de publicación **sin publicarla**.

## 2. Evaluación previa (obligatoria)

1. Corrida falsa, sin red, para validar dataset y garantías del pipeline:
   `uv run python evals/run.py --salida /tmp/eval-fake.json`.
   Debe terminar con `casos_con_violacion = 0`. Su porcentaje **no** acredita calidad.
2. Corrida real, solo con autorización explícita de gasto y presupuesto configurado:

   ```bash
   CONVERSATION_EVAL_MODEL=... CONVERSATION_EVAL_BASE_URL=https://... \
   CONVERSATION_EVAL_API_KEY=... CONVERSATION_EVAL_PRECIO_1K_TOKENS=... \
   CONVERSATION_EVAL_PRESUPUESTO=... \
   uv run python evals/run.py --real --confirmo-costo --exigir-umbral --salida eval-real.json
   ```

   El runner reserva el costo máximo por caso contra `CONVERSATION_EVAL_PRESUPUESTO` y se
   detiene al agotarlo. Comparar siempre contra la corrida real de la versión vigente con el
   mismo dataset (mismo sha256).
3. Criterios de aprobación (SC-004): ≥ 90 % útil y correcto; **cero** hechos no aprobados,
   divulgaciones, confirmaciones sin CRM, capturas no autorizadas o bajas no solicitadas; sin
   regresión por categoría respecto de la versión vigente. Cualquier violación bloquea.

## 3. Aprobación

- Revisa una persona distinta de quien preparó el cambio, con permiso `knowledge:publish`.
- Se adjuntan: diff, informe JSON real (modelo, límites, costo estimado, sha256 del dataset),
  comparación con la versión vigente y decisión.
- La aprobación se registra en `evidencia-calidad.md` (fecha, aprobador, versiones, resultado).
- El conocimiento se publica como **nueva revisión** de la publicación (`publicacion.revision`
  creciente, `approved_by` obligatorio). Las revisiones anteriores no se editan ni se borran.

## 4. Publicación gradual

1. Activar primero en la cuenta de ensayo (canal falso) y repetir la corrida falsa.
2. En piloto, activar en el número piloto con presupuesto (`presupuesto`, recurso `modelo`)
   y vigilar `/v1/metricas`: derivaciones, `unknown_cost_executions`, alertas 80/100 %.

## 5. Rollback

- **Conocimiento:** publicar una nueva revisión con el contenido anterior o marcar la revisión
  defectuosa como retirada; `agentes/conocimiento.publicaciones` usa la última revisión vigente
  no retirada. No se reescribe una revisión ya publicada.
- **Prompt/validadores:** revertir el commit y redeplegar; `ejecucion_ia.modelo/config_version`
  permite identificar qué turnos usaron la versión retirada.
- **Proveedor:** `CONVERSATION_MODEL_MODE=disabled` (respaldo + derivación) o detener el
  presupuesto (`detenido=true`): no se hace ninguna llamada automática.
- Registrar el rollback y su motivo en `evidencia-calidad.md`.
