# Evidencia — atención humana y bandeja (T029, SC-001, SC-003)

**Fecha:** 2026-10-02. Local, datos ficticios, modelo y canal falsos, CRM apagado.

## Maestro contra la bandeja Angular real

```bash
conversation-service/.venv/bin/python conversation-service/tools/e2e_bandeja_maestro.py
```

Artefacto: `conversation-service/.e2e-artifacts/bandeja-20261002T211143Z-37cb9e/` (JUnit `reporte.xml`,
capturas, `resumen.json`). **3/3 flujos PASS** (17 min 52 s):

| Flujo | Qué prueba |
| --- | --- |
| 01 toma humana y mensaje manual | login, toma, envío manual, entrada que llega durante la toma, devolver, volver a tomar, cerrar, logout |
| 02 pendientes y búsqueda | búsqueda por teléfono, filtro de pendientes, conversación derivada sin toma |
| 03 ventana cerrada | con la ventana de 24 h vencida no se puede enviar texto libre |

Verificación posterior en PostgreSQL (aserciones del runner, todas PASS):

- exactamente un envío manual y aceptado; **cero respuestas automáticas después de la toma** (SC-003);
- la conversación quedó CERRADA; ningún envío con ventana vencida;
- la derivación pendiente se conserva; cero sesiones de operador sin revocar.

Correcciones que hicieron falta: el runner no incrementaba la revisión del operador al cambiar scopes;
los flujos no limpiaban la sesión entre sí (un fallo dejaba la cookie y el siguiente flujo esperaba un
login que no aparecía) y comparaban textos con espacios alrededor.

## Ensayo SC-001 de 30 minutos

```bash
TEST_DATABASE_URL=… conversation-service/.venv/bin/python conversation-service/tools/demo_autonomia.py --duracion-minutos 30
```

Artefacto: `conversation-service/.e2e-artifacts/autonomia-01a0feb4-fd6a-7797-b792-8a4ee5d596e2/resumen.json`.

| Medida | Valor |
| --- | --- |
| Duración | 1.804,99 s (objetivo 30 min) ✅ |
| Turnos | 20 ✅ |
| Captura durable | nombre «Rosa» ✅ |
| Toma humana por HTTP | sí ✅ |
| Mensajes / envíos conservados | 42 / 21 |
| Reinicios de API y worker durante el ensayo | 2 (tres pares de procesos), sin pérdida |

## Límites

- Maestro web es lento con esta UI (hasta ~80 s por toque); no afecta el resultado, sí la duración.
- Las vistas nuevas (Seguimiento, Conocimiento, Métricas) tienen pruebas unitarias, no flujos Maestro.
- Canal falso: «aceptado por el canal» no acredita entrega en WhatsApp.
