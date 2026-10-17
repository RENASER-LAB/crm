# Evidencia — respaldo y restauración (T053, SC-007)

**Fecha:** 2026-10-02. **Entorno:** local, PostgreSQL 16 del compose de desarrollo, datos sintéticos.
Runbook: [deploy/chatbot-operacion.md](../../../deploy/chatbot-operacion.md).

```bash
conversation-service/.venv/bin/python conversation-service/tools/ensayo_restauracion.py --conversaciones 5000 --mensajes 20
```

## Resultado (5.000 conversaciones, 100.000 mensajes)

| Etapa | Tiempo |
| --- | --- |
| `pg_dump -Fc` (3,4 MB) | 0,34 s |
| Base nueva + `pg_restore` | 0,89 s |
| Migraciones (13, ya aplicadas: verificación de checksums) | 0,01 s |
| API arrancada contra la base restaurada hasta `/health/ready` 200 | 0,44 s |
| **RTO observado** (restauración → API lista) | **1,34 s** |

Conteo por tabla y huella MD5 de todos los mensajes idénticos antes y después: ✅.

## Lo que este ensayo acredita y lo que no

- ✅ El respaldo lógico es completo y restaurable, y el servicio vuelve a estar listo sobre él.
- ✅ El esquema propio se restaura sin depender del CRM.
- ⚠️ **RPO**: depende de la frecuencia del cron (`respaldo-conversacion.sh`, cada 15 min). No se
  puede medir en local; queda configurado, no ensayado en la instancia.
- ⚠️ **RTO real** incluye crear la instancia, descargar desde S3 y DNS; el ensayo mide sólo la parte
  de base y servicio. Con el objetivo de 60 min el margen es amplio, pero hay que medirlo en el
  ensayo del piloto.
- Fallos de CRM, IA y canal: comportamiento descrito en el runbook y probado por las suites
  (`test_sincronizacion.py`, `test_presupuesto.py`, `test_meta_cloud.py`, `test_api_envios.py`).
  Las alertas a responsables no están conectadas a un sistema de avisos: no hay responsables cargados.
