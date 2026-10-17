# Evidencia — recuperación de observaciones (T037, SC-006)

**Fecha:** 2026-10-02. **Entorno:** local, datos ficticios. CRM = JAR local real sobre PostgreSQL
`127.0.0.1:15435`; bot = schema efímero en `127.0.0.1:15434`. Canal y modelo falsos.

Reproducible con:

```bash
conversation-service/.venv/bin/python conversation-service/tools/ensayo_sincronizacion.py
```

Artefacto: `conversation-service/.e2e-artifacts/sincronizacion-20261002T212549Z/resumen.json` (ignorado por Git).

## Escenario

1. 1.000 entradas reales por el ingreso del webhook y 1.000 turnos que captan un nombre con evidencia
   literal: 900 propios («Me llamo …») y 100 de terceros («Mi hermana se llama …»).
2. Corte del CRM: los workers intentan contra un puerto cerrado (2.788 intentos) y todo queda en reintento.
3. 100 eventos se aplican directamente en el CRM antes de que el bot reciba el acuse (acuse perdido).
4. Vuelve el CRM: tres workers de sincronización en paralelo hasta vaciar la cola.

## Resultado

| Medida | Valor | Criterio |
| --- | --- | --- |
| Recuperación tras volver el CRM | **18,34 s** | ≤ 5 min ✅ |
| Propios aplicados en el CRM | 900 / 900 | ✅ |
| Eventos duplicados en el CRM | 0 | 0 ✅ |
| Aplicados antes del acuse, registrados una sola vez | 100 / 100 (`APLICADO sin_cambios`) | ✅ |
| Terceros que llegaron al CRM | 0 (100 en `INTERVENCION observacion_ambigua`) | 0 ✅ |
| Trabajos pendientes al final | 0 | 0 ✅ |

## Hallazgos durante el ensayo

- El primer intento usó nombres con dígitos («Ana Prueba 12»); el validador los trató como ambiguos y
  los envió a revisión humana. Es el comportamiento correcto; se corrigieron los datos del ensayo.
- Las suites de conflicto con corrección del CRM, evento viejo y ACK perdido están en
  `tests/integration/test_sincronizacion.py` (21 casos, CRM simulado) y
  `ObservacionesConversacionIT` (9 casos, Java real con H2 y PostgreSQL).

## Límites

- Una sola máquina; no mide red real ni latencia entre instancias.
- Las correcciones manuales del CRM no tienen todavía pantalla en la consola (`ObservacionesConversacion.corregir`
  existe y se prueba en los IT); tras una corrección, el bot no conoce la versión base y sus nuevas
  observaciones de ese campo terminan en CONFLICTO hasta revisión humana.
