# E2E locales con Maestro

Estos flujos prueban el incremento implementado del chatbot mediante un simulador web de
ensayo. La API FastAPI, el worker y PostgreSQL son reales; modelo y canal son falsos y no hay
cliente CRM en este recorrido. No certifican la futura bandeja humana ni la integración Java.

## Ejecutar

Requisitos: `.venv` de Python 3.12 del proyecto, Maestro en PATH y PostgreSQL del compose local
activo en `127.0.0.1:15434`. La versión comprobada de Maestro es 2.11.0; el Java instalado es 25.
Desde la raíz del repositorio:

```bash
conversation-service/.venv/bin/python conversation-service/tools/e2e_maestro.py
```

El runner crea un schema aleatorio `e2e_*`, una cuenta y operadora ficticias, inicia su propia
API/worker y sirve el simulador exclusivamente en loopback con puertos libres. Maestro maneja
Chromium headless y sus seis flujos. El botón de reinicio cambia realmente los procesos de API
y worker. Al terminar, incluso si falla un flujo, se detienen esos procesos y se elimina
únicamente el schema creado por la ejecución. La API local compartida de puerto 8010 y su
schema `conversacion` permanecen activos.

La URL de la base está fijada en el runner; no hereda un destino remoto del entorno. No se
ejecuta `maestro cloud`, `--analyze`, push ni despliegue. Telemetría y búsqueda de actualizaciones
de Maestro están deshabilitadas mediante sus [variables oficiales](https://docs.maestro.dev/maestro-cli/environment-variables).
Maestro puede preparar Chromium en su caché si falta. Su soporte
[web usa flujos con URL y Chromium](https://docs.maestro.dev/get-started/supported-platform/web-browser).

## Casos

| Flujo | Verificación |
| --- | --- |
| 01-autonomia | Nombre captado, veinte turnos, respuesta de FAQ aprobada y memoria conservada al reiniciar API/worker; captura CRM sigue pendiente. |
| 02-duplicados | Repetición exacta da ACK sin otra entrada/respuesta; mismo ID con cuerpo distinto devuelve 409 sin cambiar el historial. |
| 03-autorizacion | Firma inválida devuelve 401 y cuenta ajena 403, sin mensajes guardados. |
| 04-baja | BAJA persiste; entradas posteriores se conservan sin nuevas respuestas aceptadas. |
| 05-derivacion | Consulta sin fuente devuelve respaldo aprobado y estado PENDIENTE_HUMANO, sin inventar precio ni condiciones. |
| 06-sesion | Contraseña incorrecta, sesión válida, logout sin CSRF rechazado, logout con CSRF y sesión revocada. Las cookies viajan entre navegador y API. |

Las aserciones de estado se muestran a partir de consultas a PostgreSQL, sin fabricar respuestas
del bot en la interfaz. El puente del simulador construye y firma fixtures del webhook y las
envía a la API real. Sesión/CSRF pasan al endpoint real. Los endpoints del puente son exclusivos
de esta herramienta y no se agregan al servicio ni al contrato publicado.

## Resultados

Cada ejecución conserva `reporte.xml` JUnit, `resumen.json` con estados/procesos/códigos HTTP,
logs de servicios y artefactos de Maestro bajo `.e2e-artifacts/<ejecución>/`. Las capturas están
en `maestro/**/takeScreenshot/`; también hay capturas/hierarquía cuando falla una aserción.
Los artefactos tienen datos ficticios y están excluidos de Git y del contexto Docker.

La ventana solicitada a Maestro es 1366×900; las capturas comprobadas son 1366×757.
No se acredita prueba móvil, sesión TLS productiva,
treinta minutos de autonomía, toma humana, integración CRM real ni envío a WhatsApp.
