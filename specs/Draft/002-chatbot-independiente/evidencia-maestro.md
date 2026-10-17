# E2E locales ejecutados con Maestro

Fecha: 2026-10-02. Alcance: incremento implementado del chatbot, mediante simulador web
de ensayo. API y worker en procesos reales, PostgreSQL local, modelo/canal falsos y sin cliente
CRM. Se mantiene la indicación del usuario: nada se sube, publica o activa en un número real.

## Resultado final

**6/6 flujos aprobados, cero fallos**, Maestro 2.11.0 en Chromium headless.
El JUnit registra **173,663 s** para la suite; el runner completo duró **178,81 s**.
Además, las **107 pruebas existentes pasaron en 8,25 s**, sin omisiones. Ruff y comprobación
de formato también aprobaron (48 archivos Python). No se cambió el runtime del servicio, el
agente heredado, Java, la UI existente ni los contratos publicados durante este ensayo.

| Flujo | Resultado | Evidencia observada |
| --- | --- | --- |
| Memoria y veinte turnos | PASS, 74,086 s | 20 entradas, 20 respuestas aceptadas por el canal falso, 40 mensajes, nombre Rosa y una captura pendiente; FAQ publicada visible después del reinicio. |
| Duplicados/conflicto | PASS, 8,629 s | Repetir webhook da 200 y un duplicado; queda una sola entrada/respuesta. Alterar cuerpo con el mismo ID da 409 y conserva los dos mensajes. |
| Firma/cuenta | PASS, 5,750 s | Firma inválida: 401; cuenta ajena: 403; cero entradas, respuestas o mensajes guardados. |
| BAJA | PASS, 7,599 s | Tres entradas guardadas, BAJA activa, una sola respuesta anterior; la pregunta posterior no genera otra respuesta. |
| Derivación | PASS, 25,682 s | Respaldo «No puedo confirmar esa información ahora…» y PENDIENTE_HUMANO, sin capturas comerciales inventadas. |
| Sesión/CSRF | PASS, 51,889 s | Contraseña inválida 401, sesión válida 200, salida sin CSRF 403, salida autorizada 204 y repetición sin sesión 401; cero sesiones activas al terminar. |

El botón de reinicio detuvo e inició realmente los procesos exclusivos del ensayo:

```json
{
  "antes": {"api": 670180, "worker": 670181},
  "despues": {"api": 672529, "worker": 672530},
  "maestro_exit_code": 0,
  "crm_client": false,
  "modelo": "fake",
  "canal": "fake"
}
```

El runner terminó con éxito después de cerrar servidor/procesos de ensayo y eliminar su
schema `e2e_5fc1ababe9af4a79b68ab2c0ca6d83fd`. La API local compartida de puerto 8010 siguió
devolviendo 200 con `persistence=true`, `crm=no_configurado` y `channel=fake`.

## Repetir y revisar

Con Maestro en PATH y el PostgreSQL del compose local activo, desde la raíz:

```bash
conversation-service/.venv/bin/python conversation-service/tools/e2e_maestro.py
```

Flujos y alcance del runner: [conversation-service/e2e/README.md](../../../conversation-service/e2e/README.md).
Cada ejecución usa un schema/puertos propios y genera un directorio diferente.

Artefactos de esta ejecución, conservados en el equipo y excluidos de Git:

- [Reporte JUnit](../../../conversation-service/.e2e-artifacts/20261002T184048Z-281877-1366x900/reporte.xml).
- [Estados y procesos](../../../conversation-service/.e2e-artifacts/20261002T184048Z-281877-1366x900/resumen.json).
- [Captura: memoria y reinicio](<../../../conversation-service/.e2e-artifacts/20261002T184048Z-281877-1366x900/maestro/2026-10-02_134050/Memoria y veinte turnos con reinicio real/takeScreenshot/autonomia-reinicio.png>).
- [Captura: derivación](<../../../conversation-service/.e2e-artifacts/20261002T184048Z-281877-1366x900/maestro/2026-10-02_134050/Información sin fuente queda pendiente de atención/takeScreenshot/derivacion-sin-inventar.png>).
- Los seis flujos tienen su captura en `maestro/2026-10-02_134050/*/takeScreenshot/`, además de logs y comandos.

La ventana solicitada a Maestro fue 1366×900; los PNG generados miden 1366×757.
Se inspeccionaron las capturas de memoria/reinicio y derivación.

## Ajuste y límites

La primera ejecución aprobó cinco flujos y falló en un selector de derivación: el historial
mostraba el prefijo SALIENTE y la expresión esperaba empezar por «No puedo…». La captura y
el estado real confirmaban la derivación. Se agregó al simulador una vista de la última
respuesta guardada, se reforzó la aserción de FAQ tras el reinicio y se repitieron los seis
flujos hasta aprobar todos. No se omitió el escenario ni se fabricó la respuesta en la UI.

El simulador es una herramienta de prueba; no es la bandeja humana ni la consola CRM existente.
No acredita toma humana, integración comercial Java, WhatsApp real, IA de pago, prueba móvil,
TLS productivo, treinta minutos de autonomía, paridad completa ni corte/retorno. Son seis
recorridos E2E del incremento local y sus límites. T054 sigue abierta porque requiere también
las suites/regresiones y funciones futuras; el avance por tareas permanece **17/55**.
