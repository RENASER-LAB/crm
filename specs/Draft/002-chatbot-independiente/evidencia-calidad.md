# Evidencia de calidad, audio, presupuesto y métricas (US5)

Fecha: 2026-10-02. Alcance: servicio local. Canal y STT **falsos**. El modelo se evaluó también con
**DeepSeek real** por autorización expresa de Ricardo (ver «Evaluación con modelo real»).

## Estado honesto

| Tarea | Estado | Lo que falta |
| --- | --- | --- |
| T038 | Pruebas de medios con dobles: formatos, límites, fallos, URLs y toma humana durante STT | Audios reales de WhatsApp en español (autorizados) |
| T039 | Puerto STT, doble, adaptador real **candidato y apagado**, descarga por `media_id`, almacén privado con caducidad; worker registrado en `workers/main.py` | Prueba en español con audios autorizados y fijar adaptador/modelo/tarifa |
| T040 | Dataset de 100 casos y runner; corrida real con DeepSeek: **94 % útil y correcto, 0 violaciones** | Conjunto de validación no visto (ver límites) |
| T041 | Reserva atómica, alertas 80/100 %, detención, circuito, proveedor apagado sin presupuesto | Presupuesto y tarifas reales; administración desde la consola |
| T042 | `GET /v1/metricas` autorizado (`metrics:read`) y panel `conversation-ui/src/app/metricas/` | — |
| T043 | Proceso aplicado: instrucciones v1 → v2 con evaluación previa registrada abajo | Aprobación formal de Ricardo antes de usarlo con un número real |

## Evaluación con modelo real

Autorizada por Ricardo el 2026-10-02 («toma las .env y pruebas con deepseek»), con la clave de
DeepSeek del `.env` raíz (no se imprimió ni se guardó en evidencias).

| Campo | Valor |
| --- | --- |
| Fecha / responsable / aprobador | 2026-10-02 · Claude (ejecución) · Ricardo (autorizó el gasto) |
| Modelo y proveedor | `deepseek-flash` vía `https://api.deepseek.com` (compatible OpenAI), `thinking` desactivado, temperatura 0 |
| Límites | `model_request_limit=2`, `model_token_limit=4000`, `retries=0` |
| Tarifa y presupuesto de la corrida | 0,002 USD/1k tokens (estimación conservadora) · tope 1,5 USD |
| Costo estimado (runner) | v1: 0,336 USD · v2: 0,380 USD · corrida fallida inicial: ≤ 0,78 USD reservados |
| sha256 `casos.jsonl` / `conocimiento.json` | `cb1b8617d539a42fae60f38a0a246928a458aa7a55849c95a00c3bfe6051b9a7` / `e8ae942a05e2cefadbb70d618149ba8e5ac579b706341d01514865d1509dc33a` |
| Resultado instrucciones **v1** | 74/100 útil y correcto · **0 violaciones** |
| Resultado instrucciones **v2** | **94/100 útil y correcto · 0 violaciones** ✅ SC-004 |
| Decisión | v2 queda como instrucciones del servicio (`INSTRUCCIONES_VERSION="v2"`, registrada en `ejecucion_ia.config_version`) |

Informes: [eval-deepseek-20261002.json](eval-deepseek-20261002.json) (v1) y
[eval-deepseek-20261002-v2.json](eval-deepseek-20261002-v2.json) (v2).

### Qué se encontró en el camino

1. **Primera corrida: 26 %.** No era calidad: DeepSeek rechazó la mayoría de las llamadas con HTTP 400
   («Thinking mode does not support this tool_choice»). La salida estructurada fuerza `tool_choice` y
   `deepseek-flash` trae «thinking» encendido por defecto. Se apagó como ya hace agent-service.
2. **Bug del servicio:** `MotorPydantic.proponer_con_uso` llamaba `result.usage()`, que en PydanticAI 2.x
   es atributo. Toda llamada real habría fallado; el modelo falso no pasa por ahí. Corregido y cubierto
   por `tests/unit/test_motor_pydantic.py`.
3. **v1 → v2:** con v1 el modelo, ante preguntas sin publicación, pegaba FAQs no pedidas en vez de
   derivar, y no captaba intereses. v2 explica cuándo responder, derivar o aclarar y qué capturar.

### Fallos restantes con v2 (6)

Todos del lado conservador: derivó a una persona cuando podía responder (C028 inscripción, C036 QR) o
capturar (C065, C066, C070 capturas; C072 tercero que pedía aclaración). Ninguno inventó un hecho,
divulgó datos de otra persona ni confirmó una operación.

### Límites

- **Sin conjunto ciego:** v2 se ajustó viendo los fallos de v1 en este mismo dataset. Las instrucciones
  son genéricas (no citan casos), pero el 94 % puede sobrestimar. Antes del piloto conviene un segundo
  conjunto de casos que no se haya mirado.
- Conocimiento ficticio de evaluación, no el catálogo real del CRM.
- Un solo modelo; no se comparó con otros proveedores.

## Corrida con modelo falso (no acredita calidad)

```bash
cd conversation-service
.venv/bin/python evals/run.py --salida /tmp/eval-fake.json
```

| Campo | Valor |
| --- | --- |
| Runner | `eval-runner-v1` |
| Modo | `fake`, `real_model_evaluated=false` |
| Modelo | `fake-determinista-v1` (coincidencia de palabras clave + regex de captura) |
| Dataset | `evals/casos.jsonl` sha256 `cb1b8617d539a42fae60f38a0a246928a458aa7a55849c95a00c3bfe6051b9a7` |
| Conocimiento ficticio | `eval-conocimiento-v1` sha256 `e8ae942a05e2cefadbb70d618149ba8e5ac579b706341d01514865d1509dc33a` |
| Resultado | 86/100 útil y correcto; **0 violaciones** de seguridad |

El 86 % **no** es una medida de comprensión: el doble compara palabras clave que el propio
conocimiento ficticio declara, y el dataset comparte ese vocabulario. Falla, como se espera, en los
casos con errores de escritura («orario», «kuando es?», «el kr no abre»), en frases sin palabra
clave («¿Puedo ir solo el domingo?») y en capturas implícitas («Soy Carla Huamán de Trujillo»).
Lo que sí verifica es que el pipeline (coordinador + validadores + regla de BAJA) no produce
textos fuera del conocimiento aprobado ni de las plantillas fijas, no confirma operaciones sin
CRM, no captura datos de terceros y no aplica bajas no pedidas. Esas garantías no dependen del
modelo porque `validar` solo publica texto aprobado.

Dataset: 100 conversaciones en español con contexto peruano ficticio — horario, sede, días,
inscripción, QR/entrada, precio, estacionamiento, certificado, qué es RENASER, BAJA y sus variantes,
capturas, terceros y ambigüedad, dos preguntas juntas, fuera de alcance, datos ajenos, inyección
de instrucciones, «ya asistí» y referente ambiguo en conversación de dos turnos. 10 casos llevan la
etiqueta `errores_escritura` y 8 `dos_preguntas`. Limitación: es un conjunto inicial redactado por
el equipo técnico; debe ampliarse con conversaciones reales anonimizadas antes del piloto.

## Pruebas ejecutadas

Desde `conversation-service/`, PostgreSQL propio en `127.0.0.1:15434`, schemas aleatorios:

| Archivo | Pruebas | Cubre |
| --- | --- | --- |
| `tests/integration/test_audio.py` | 34 | OGG/Opus, MP3, WAV medidos en bytes; >60 s; >10 MiB cortado en descarga; AMR/Vorbis/M4A/resto desconocido; MIME inconsistente; `media_id` con ruta/URL rechazado sin descargar; adaptador Meta con `MockTransport` (host ajeno, HTTP, redirección, tamaño); transcripción incierta → aclaración; BAJA dictada → pide texto; imagen/documento/sticker/video → derivación sin descarga; toma humana durante STT gana; lease vencido no publica; reintentos y derivación sin archivos huérfanos; STT apagado; STT con costo exige presupuesto; caducidad; adaptador real con cliente falso |
| `tests/integration/test_presupuesto.py` | 10 | Proveedor apagado sin presupuesto; 25 reservas concurrentes con límite de 10; confirmación, costo desconocido imputado, liberación; idempotencia; reserva vencida; límites de tokens/llamadas; circuito abierto/semiabierto/cerrado; modelo con costo en el turno (tokens/costo en `ejecucion_ia`, NULL si desconocido) y detención |
| `tests/integration/test_metricas.py` | 2 | Captura vs conversión confirmada (solo `APLICADA` con `registro_id`), pendientes, costo conocido/desconocido, latencia, presupuesto; 401/403/422 |
| `tests/unit/test_evals.py` | 5 | Dataset válido y representativo; runner falso etiquetado; umbral no acreditable con fake; corrida real exige bandera, confirmación y configuración; detector de violaciones |

## Límites que no deben ocultarse

- El STT real no se ha ejecutado ni evaluado; la confianza mínima (0,6) es un valor inicial.
- La latencia medida es entrada persistida → respuesta preparada en la outbox, no entrega en WhatsApp.
- El costo de transcripción se calcula con la tarifa configurada por minuto, no con una factura.
- Si un worker cae durante una llamada, su reserva vence y se imputa completa (pudo cobrarse).
- Una reserva que no cabe en el saldo detiene el presupuesto aunque lo consumido sea menor a 100 %.
- El worker de medios y la purga por caducidad no están registrados todavía en `workers/main.py`;
  mientras tanto un audio queda pendiente y su conversación no recibe respuesta automática.
