# Evidencia de implementación local

Fecha: 2026-10-02. Alcance: servicio independiente en desarrollo; modelo y canal falsos.
No se modificó el agente heredado, la UI existente, emisores Java ni configuración productiva.
Este documento conserva los resultados del primer incremento. El estado posterior, con T003,
T009 y T010 cerradas, se registra en [evidencia-integracion-base.md](evidencia-integracion-base.md).

## Verificación ejecutada

Desde `conversation-service/` con el PostgreSQL propio en loopback:15434:

```bash
TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation PYDANTIC_AI_NO_BANNER=1 uv run pytest tests -q
TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation uv run python tools/demo_autonomia.py
uv run ruff check src tests tools
uv run ruff format --check src tests tools
```

La suite pasó **37 pruebas**, sin omisiones al configurar esa base. Incluye 24 reintentos
concurrentes con un único efecto; conflicto por cuerpo alterado; rollback de lote completo;
fallo real al confirmar una transacción mediante constraint trigger diferido (503, cero mensajes
e inbox); HMAC; cuerpo mayor de 1 MiB; cuenta ajena; lote con duplicado y entrada nueva;
ausencia de DSN sin aceptación en RAM; acuses fuera de orden; fencing de worker vencido;
respuesta obsoleta; BAJA; envío incierto sin reintento; fallback del modelo; captura de tercero;
aclaración de dato ambiguo; UUIDv7/ámbito/revisión en PostgreSQL; Argon2id, CSRF, rate limit,
scopes/cuentas, cambio de roles y revocación de sesiones/servicios; snapshot del OpenAPI.

El demo independiente inicia una API y un worker como procesos separados, procesa diez turnos,
detiene ambos, inicia procesos nuevos y procesa otros diez. La primera ejecución registrada:

```json
{
  "turnos": 20,
  "conteos": {"mensaje": 40, "inbox": 20, "envio": 20, "observacion": 1, "trabajo_integracion": 1},
  "nombre_durable": "Rosa",
  "procesos": [{"api": 335545, "worker": 335546}, {"api": 335746, "worker": 335747}],
  "duracion_s": 6.71,
  "crm_client": false,
  "modelo": "fake",
  "canal": "fake"
}
```

Los envíos quedan ACEPTADOS por `MetaFake`; no equivalen a una entrega de WhatsApp. La captura
queda en `trabajo_integracion` PENDIENTE; no se aplicó ninguna ficha CRM. La memoria vive en la
base propia y se conserva al cambiar procesos. No se detuvo el CRM instalado: no hay cliente
CRM en este recorrido, de modo que su disponibilidad no interviene.

Reejecución sobre el código final: mismo resultado y conteos en 5,33 s, con API/worker
379619/379620 antes del reinicio y 379775/379776 después. La suite final volvió a pasar
37 pruebas en 9,50 s; Ruff y comprobación de formato también pasaron.

## Arranque comprobado

La imagen Docker se construyó con `uv sync --locked --no-dev`. Se ejecutó el seed ficticio,
migraciones con checksum y el perfil local de `deploy/conversation-compose.yaml`. La API
en `http://127.0.0.1:8010/health/ready` devolvió 200 y:

```json
{"status":"ready","persistence":true,"crm":"no_configurado","channel":"fake"}
```

Se dejan activos únicamente los recursos nuevos `renaser-conversation-dev`: PostgreSQL,
API y worker. Datos/secretos del compose son públicos y ficticios; no sirven para producción.

## Límites y pendientes

- T003 parcial: OpenAPI del servicio implementado verificado; aún falta contrato completo de
  integración CRM, uniones/scopes de APIs futuras y sus consumidores.
- T009 parcial: leases/fencing/secuencias de conversación y recuperación de despacho incierto
  probados. Falta el procesamiento ordenado y recuperación de leases de integración CRM.
- T010 parcial: gate común para RESPUESTA, BAJA, ventana, pausa, dueño y topes verificado.
  Otros propósitos se rechazan; autorización versionada, consentimiento y plantillas se
  completan con las historias CRM/Meta. No hay excepción para campañas o envíos manuales.
- US2–US6 y cierre siguen pendientes: negocio/QR/agenda CRM, bandeja humana, sincronización,
  audio, evaluación real, presupuesto, métricas, retención, paridad, carga, restauración y migración.
- SC-001 no está completo: el ensayo registrado fue corto y falta mantenerlo treinta minutos
  con CRM apagado y realizar toma humana en US3. No demuestra los demás SLO ni RTO/RPO.
- No hay piloto, número autorizado ni despliegue productivo. La configuración production con
  canal falso se rechaza. El comportamiento natural de un modelo real todavía no fue evaluado.

Avance por tareas verificadas: **13 de 55 (23,6 %)**. Las tareas varían en esfuerzo; esta cifra
no estima tiempo restante ni certifica que 23,6 % de la paridad productiva esté conseguido.
