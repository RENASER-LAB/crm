# Validación y continuación

**Continuidad actual:** [contexto completo del 2026-10-02](CONTEXTO_CONTINUIDAD_2026-10-02.md).
Este quickstart conserva instrucciones del incremento previo. La bandeja/API ya tienen código,
el adaptador comercial se probó con Java/PostgreSQL ficticios y hay pendientes explícitos en el contexto.
La última instrucción del usuario es solo documentar, sin más pruebas; no ejecutar estos comandos ahora.

## Estado actual

Spec Kit configurado para Codex. `conversation-service/` está implementado parcialmente y corre
en Docker local con modelo/canal falsos. Arranque y pruebas reproducibles en
[`conversation-service/README.md`](../../../conversation-service/README.md), resultados en
[`evidencia-autonomia.md`](evidencia-autonomia.md) y
[`evidencia-integracion-base.md`](evidencia-integracion-base.md).
`conversation-ui/` todavía está pendiente.
No hay reemplazo en producción ni conexión real con Meta/CRM.
La rama Git sigue siendo `main`; el selector activo es `002-chatbot-independiente`.

Por indicación del usuario, la fase actual es exclusivamente local: sin subir cambios,
despliegue externo ni activación de WhatsApp real. Con el PostgreSQL de desarrollo activo:

```bash
bash conversation-service/tools/probar_local.sh
```

Ejecuta la suite disponible y el ensayo de autonomía usando el entorno Python ya instalado,
base en loopback y proveedores simulados. No completa las historias que siguen abiertas.

E2E solicitados con Maestro, también desde esta raíz:

```bash
conversation-service/.venv/bin/python conversation-service/tools/e2e_maestro.py
```

Los seis flujos usan un simulador web, API/worker reales y schema efímero; detalles en
[`conversation-service/e2e/README.md`](../../../conversation-service/e2e/README.md).
La prueba de la bandeja independiente sigue pendiente de US3.
Resultado ejecutado: [evidencia-maestro.md](evidencia-maestro.md), seis flujos aprobados.

## Comandos disponibles ahora

Desde la raíz del repositorio:

```bash
specify version
specify integration status --json
bash .specify/scripts/bash/check-prerequisites.sh --json --require-spec --require-tasks --include-tasks
```

Los skills se invocan en Codex, no son comandos Bash:

```text
$speckit-analyze
$speckit-implement Implementa el primer incremento de tasks.md, registra solo tareas verificadas.
$speckit-converge
```

Instalados en `.agents/skills/speckit-*/SKILL.md`. Si la interfaz no actualiza el catálogo de
habilidades en esta sesión, abrir una sesión nueva desde esta raíz; los archivos ya están
instalados y pueden leerse directamente. No volver a inicializar con `--force` para mostrarlos.

## Comandos del nuevo servicio

Ejecutar desde `conversation-service/` con la base aislada levantada y `.env` configurado según
su README. Para verificar persistencia es obligatorio `TEST_DATABASE_URL`; sin ella esos casos
se omiten y no prueban autonomía.

```bash
cd conversation-service
uv sync --locked --python 3.12
TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation uv run pytest tests -q
uv run uvicorn renaser_conversacion.api.app:app --host 127.0.0.1 --port 8010
```

El setup proporciona fakes por defecto, migración de base propia y un perfil local en
`deploy/conversation-compose.yaml`. No existe aún adaptador de envío real ni modelo de pago
activado. Tests de persistencia usan Postgres propio, nunca la base CRM real. La futura bandeja
documentará `npm ci`, `npm test -- --watch=false` y `npm run build` en su README.

## Ensayos requeridos antes de cerrar tareas

| Caso | Preparación y acción | Resultado esperado |
| --- | --- | --- |
| A. Autonomía | CRM apagado, FAQ local, 20 turnos, dato nuevo, reinicio y toma humana | SC-001; nada perdido, capturas pendientes |
| B. Reconexión | 1.000 capturas, CRM corrige una ficha, reconectar | SC-006; confirmaciones y conflictos; no sobrescritura |
| C. Respuesta perdida | Aplicar operación y perder su ACK; repetir 100 veces misma clave | SC-002; resultado estable y un solo efecto |
| D. Paridad | Ejecutar todas las filas PAR-01–PAR-12 y QR/escáner | SC-002/SC-009; funciones preservadas |
| E. Toma humana | 100 carreras operador/worker, incluir envío incierto | SC-003; revisión invalida borrador; toma pendiente si envío no conciliado |
| F. Canal | Firma inválida, lote duplicado, BD caída, baja, ventana cerrada, plantilla no aprobada | Rechazo correcto; nunca ACK de mensaje no persistido |
| G. Audio/IA | Tipos soportados/no soportados, >60 s/>10 MiB, proveedor caído, límite agotado | FR-023/FR-026; alternativa explícita y sin pérdida |
| H. Calidad | 100 conversaciones en español: errores, cambio de evento, terceros, inyección y desconocimiento | SC-004; >=90 % útiles/correctas y cero fallos críticos |
| I. Carga | 50 conversaciones, 5 entradas/s, 10 minutos; medir colas y proveedor | SC-005; p95 texto/audio y aceptación durable separadas |
| J. Borrado | Eliminar sujeto con CRM caído, reconectar y reinyectar evento viejo | FR-030; sin resurrección ni adjuntos olvidados |
| K. Restauración | Copia cifrada y instancia nueva sin CRM | SC-007; RTO/RPO registrados |
| L. Corte/retorno | Número de prueba, drenar legado, cambiar dueño, producir desde agenda/consola y retornar | SC-009; único emisor y pendientes conciliados |

## Regresión del repositorio antes de publicación

Ejecutar con la configuración de pruebas del proyecto; no con secretos de producción:

```bash
./mvnw verify
```

En `agent-service/`: `uv run pytest`.
En `crm-ui/`: `npm test -- --watch=false` y `npm run build`.
En nuevos proyectos: suites y build documentados por setup.
Estos comandos no se ejecutaron en la entrega documental. Al implementar, registrar fallos de
infraestructura por separado de regresiones; no cambiar producción para hacer pasar un test.

## Requisitos del piloto

Número/cuenta habilitados y autorizados; presupuesto y tarifas verificadas; personal responsable,
horarios, alertas, política de datos, backup y retorno ensayados. Activar un número solo después
de pruebas y evidencia de paridad; no inferir permisos por encontrar credenciales en el equipo.
