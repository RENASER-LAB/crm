# Operaciones comerciales probadas en local

**Actualización del traspaso:** el recorrido HTTP se amplió de siete a doce casos aprobados,
incluyendo webhook → runtime → CRM → acuse fake. La última evidencia está en
`conversation-service/.e2e-artifacts/crm-http-01a0fe3b-45b4-744d-a8e4-37f5e7ed282f/resumen.json`.
T022 permanece parcial por imagen QR, menú y consentimiento automático. Atención humana/API
ya están verificadas. El estado completo posterior a este informe está en
[CONTEXTO_CONTINUIDAD_2026-10-02.md](CONTEXTO_CONTINUIDAD_2026-10-02.md).
Los resultados de la regresión Java descritos abajo siguen siendo los obtenidos en esa ejecución.

Fecha: 2026-10-02. T018–T021 verificadas. No es todavía el recorrido completo de WhatsApp.
Se creó PostgreSQL ficticio `renaser_conversation_crm` en `127.0.0.1:15435`, dentro del
compose exclusivo `renaser-conversation-dev`. No se usó la base existente del CRM ni Meta.

## Resultado

- Nueve pruebas del adaptador aprobaron en H2 y PostgreSQL real.
- Regresión Java completa: **511 pruebas unitarias + 256 de integración**, cero fallos y
  cero omisiones; `./mvnw -o -Dspring.test.context.cache.maxSize=6 verify`, duración 1 min 19 s.
- Cliente Python contra proceso Java exclusivo por HTTP: siete casos aprobados. Inscripción
  y 100 recuperaciones conservan el resultado; confirmación, días, QR y cancelación aplicados;
  lecturas paginadas sin marcar asistencia; hash alterado rechazado y versión vieja en conflicto.
- El runner cierra exclusivamente su proceso Java. Los datos de ensayo se conservan en la base
  ficticia; no se eliminaron datos históricos ni se publicó nada.

La autenticación exige Bearer, scope, cuenta y eventos explícitos. Solo se configuran hashes de
credenciales; el adaptador queda desactivado por defecto. El vínculo usa el teléfono acreditado
por el canal, conversación, cuenta, propósito y caducidad; no busca personas por nombre.

La transacción incluye deduplicación, consentimiento, negocio, ticket, auditoría y resultado.
Un fallo al insertar el resultado devuelve 503 y revierte los cambios. Doce peticiones
simultáneas comparten una sola inscripción. Reintentar QR no reemite otro ticket; el QR anterior
queda invalidado y pedirlo confirma a quien estaba registrado, como el recorrido existente.

## Hallazgos corregidos

H2 aceptaba fechas `Instant` que PostgreSQL JDBC no admite en parámetros ni en lecturas tipadas.
Se corrigió el adaptador y tres lecturas heredadas de notas, oportunidades y envíos, además de
una fixture de ticket. La suite completa volvió a aprobar en PostgreSQL. Se limitaron los
contextos de prueba en caché a seis: el primer ensayo mantenía suficientes pools para agotar las
100 conexiones del PostgreSQL ficticio. No se cambió el límite de la base del CRM existente.

Las inscripciones, días y tickets nuevos generan UUIDv7. Los IDs históricos permanecen iguales.
La migración aditiva es `V20__integracion_conversacion.sql`; solo se aplicó en bases de prueba.

## Repetir

Desde la raíz, con dependencias instaladas:

```bash
docker compose -f deploy/conversation-compose.yaml --profile crm-test up -d --wait crm-postgres
bash conversation-service/tools/probar_crm_local.sh --completo
```

El script fija el destino ficticio y las bases de prueba rechazan cualquier otro valor de
`TEST_CRM_JDBC_URL`. El runner HTTP limpia variables heredadas, desactiva correo y su health check,
IA y canal reales, y escucha únicamente en loopback.

Artefactos de la última integración:
[resumen](../../../conversation-service/.e2e-artifacts/crm-http-01a0fe1c-9856-7507-9782-8e3825712647/resumen.json),
[log Java](../../../conversation-service/.e2e-artifacts/crm-http-01a0fe1c-9856-7507-9782-8e3825712647/java.log).
Reporte de regresión: `target/surefire-reports`, `target/failsafe-reports`; log local
`/tmp/renaser-regresion-java-local.log`.

T022 permanece abierta: herramientas con evidencia/botones y cola durable en desarrollo,
sin acreditar todavía todo el recorrido conversacional ni el transporte de la imagen QR.
T023, la bandeja, sincronización, audio, métricas y migración siguen pendientes. T054 tampoco
se cierra: requiere otras suites y las funciones posteriores. Avance: **21/55 tareas**.
