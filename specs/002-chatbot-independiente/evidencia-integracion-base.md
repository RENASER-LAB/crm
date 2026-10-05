# Evidencia de contratos, cola y política de envío

Fecha: 2026-10-02. Segundo incremento local de `002-chatbot-independiente`.
Base propia de desarrollo, modelo y canal falsos; cliente CRM probado con `httpx.MockTransport`.
No se ejecutaron operaciones en el CRM instalado ni se enviaron mensajes externos.

## Resultado verificado

La suite completa pasó **107 pruebas en 12,63 s**, sin omisiones, usando PostgreSQL real del
compose de desarrollo. Ruff y la comprobación de formato pasaron: 47 archivos Python.

```bash
cd conversation-service
TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation PYDANTIC_AI_NO_BANNER=1 .venv/bin/pytest tests -q --tb=short
.venv/bin/ruff check src tests tools
.venv/bin/ruff format --check src tests tools
```

| Tarea | Evidencia y alcance completado |
| --- | --- |
| T003 | Tres documentos OpenAPI validados formalmente, referencias resueltas, uniones discriminadas de contenido/operaciones, scopes, errores e idempotencia. Comparación semántica de todas las rutas y componentes CRM anteriores. |
| T009 | Cola PostgreSQL de integración: dedup/hash, rollback, secuencia por entidad, lease, fencing, recuperación y estados terminales. Cien consumidores concurrentes obtienen un solo propietario. Un hueco de versión no bloquea otras entidades. |
| T010 | Gate común con autorización local versionada, ámbito/cuenta/sujeto, revocación y caducidad; plantilla aprobada/vigente y variables exactas; ventana, topes, pausa, atención y operador responsable. BAJA prevalece para los cinco orígenes. |
| T017 | Contratos positivos/negativos de sujeto, identidad, inscripción, consentimiento, operaciones permitidas, expiración, resultado pendiente y medios privados; cliente HTTP probado con fixtures ficticias. |

`contracts/openapi-chatbot-integration.yaml` contiene 22 operaciones futuras, marcadas `planned`:
generar un contrato no publica un endpoint. El OpenAPI del servicio conserva por separado las
rutas implementadas. Siete correcciones de descripciones YAML antiguas del CRM eliminan
propiedades nulas creadas por comas sin citar; no cambian endpoints ni DTO. El validador de
desarrollo es `openapi-spec-validator==0.9.0`, fijado en `uv.lock`.

Las migraciones 004 y 005 agregan orden/correlación/hash de integración, autorización por sujeto,
plantillas y operador del envío. BAJA bloquea UPDATE/DELETE y cancela inmediatamente envíos
pendientes y seguimientos pendientes/asignados del mismo sujeto en todas las cuentas del ámbito.
Ingreso, finalización de turno y despacho coordinan locks por sujeto/cuenta/conversación.
Las pruebas verifican BAJA desde otra cuenta durante un turno de modelo en vuelo.
Un despacho iniciado o aceptado por el proveedor no se puede retirar retroactivamente.

## Cliente CRM: prueba aislada, integración todavía pendiente

`infraestructura/crm.py` exige HTTPS y una credencial separada con cuentas explícitas; HTTP solo
se permite optando por loopback de pruebas. Tiene timeout, cuatro peticiones concurrentes como
máximo y redirecciones deshabilitadas. No muestra cuerpos de error del servidor ni credenciales.

El doble CRM registra un resultado aplicado y pierde la respuesta del POST. El cliente lo
recupera por GET; **cien repeticiones generan un único POST** y conservan IDs/versión.
Esto valida al consumidor y su conciliación, no la atomicidad del futuro adaptador Java ni
SC-002 completo. T018/T019 probarán dedup, negocio y resultado juntos en CRM.

También se probaron caída antes del POST, timeout, petición caducada sin ejecución, recuperación
de un resultado ya aplicado tras vencer la petición, error permanente, cuenta ajena, identidad
de otra persona, redirección y conflicto del hash al reutilizar un ID con contenido diferente.
Un HTTP 202 permanece PENDIENTE sin IDs comerciales; 202 con cuerpo APLICADA se rechaza.
Registros/asistencias requieren vínculo VINCULADA y devuelven páginas tipadas y acotadas.

T021 queda **abierta**: el cliente existe y tiene 23 casos de prueba, pero falta integrarlo con
el productor Java y las herramientas durables de negocio. El resultado local PENDIENTE con
`reason=resultado_desconocido` expresa incertidumbre, no una aceptación durable por el CRM.
La cola tampoco sincroniza aún: el worker HTTP de T032 sigue pendiente.
La publicación de autorizaciones y aprobación de plantillas desde CRM/Meta llegará con las
APIs correspondientes. Las pruebas cargan estos hechos localmente; no aprueban plantillas reales.

## Autonomía y arranque revalidados

La nueva imagen Docker se construyó con el lockfile; el seed aplicó las migraciones nuevas
solo a `renaser-conversation-dev`. Se reiniciaron su API y worker y readiness devolvió 200:

```json
{"status":"ready","persistence":true,"crm":"no_configurado","channel":"fake"}
```

El ensayo con procesos independientes volvió a pasar sobre el código actualizado:

```json
{
  "turnos": 20,
  "conteos": {"mensaje": 40, "inbox": 20, "envio": 20, "observacion": 1, "trabajo_integracion": 1},
  "nombre_durable": "Rosa",
  "procesos": [{"api": 497629, "worker": 497630}, {"api": 497961, "worker": 497962}],
  "duracion_s": 5.9,
  "crm_client": false,
  "modelo": "fake",
  "canal": "fake"
}
```

La captura sigue PENDIENTE y los envíos son aceptaciones del canal falso. El ensayo dura 5,9 s;
no acredita los treinta minutos con toma humana requeridos por SC-001. No se modificaron
los emisores Java, la UI existente, el agente heredado ni la configuración productiva.

Avance registrado: **17 de 55 tareas, 30,9 % por conteo**. No es una estimación de esfuerzo ni
de tiempo restante. Siguen pendientes el negocio real/QR/agenda, la bandeja humana,
sincronización, audio/evaluación, presupuesto/métricas, retención, paridad, carga,
restauración y ensayo de corte/retorno. No hay reemplazo productivo ni piloto autorizado.

## Revalidación exclusivamente local solicitada por el usuario

El usuario indicó probar primero en local y no subir los cambios. Esta restricción quedó
registrada en plan, tareas, quickstart y README. Se agregó el comando reproducible:

```bash
bash conversation-service/tools/probar_local.sh
```

Se ejecutó completo: Ruff y formato aprobados; **107 pruebas en 8,22 s**, sin omisiones;
veinte turnos con reinicio en **5,67 s**, mismos conteos y nombre durable Rosa. API/worker
535703/535704 antes y 535894/535895 después. CRM ausente, modelo y canal falsos.
La API de desarrollo siguió devolviendo readiness 200 con `crm=no_configurado`, `channel=fake`.
No hubo push, publicación ni activación de un número real. Este ensayo no cierra tareas nuevas
ni demuestra las historias futuras: el avance registrado continúa en 17/55.
