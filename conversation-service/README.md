# Servicio de conversación RENASER

**Contexto de traspaso, 2026-10-02:** leer
[CONTEXTO_CONTINUIDAD_2026-10-02.md](../specs/Draft/002-chatbot-independiente/CONTEXTO_CONTINUIDAD_2026-10-02.md)
para el estado actual: atención humana/API implementadas, Angular con build y pruebas previas,
operaciones comerciales parcialmente integradas y sincronización recién iniciada sin verificación funcional.
Algunos párrafos siguientes describen el incremento anterior. Última orden: solo documentación,
sin ejecutar más pruebas. El ensayo de 30 minutos se detuvo sin completarse.

Implementación parcial de `specs/Draft/002-chatbot-independiente`. Python 3.12, FastAPI, PostgreSQL propio
y PydanticAI detrás de un puerto tipado. Sin LangGraph ni acceso SQL al CRM.

Implementado: webhook firmado con límite de 1 MiB; inbox transaccional; historial y observaciones
con evidencia; FAQ local aprobada; turnos con lease/revisión; outbox con estados de ejecución
y acuses separados; BAJA, pausa, ventana, topes y dueño del canal; sesiones individuales,
Argon2id, CSRF, scopes/cuentas y revocación. Cola de integración ordenada por entidad, con
recuperación de lease y fencing; autorizaciones versionadas y plantillas aprobadas consultadas
en la base propia antes de despachar. Las conversaciones derivadas quedan pendientes;
la bandeja humana y su toma aún no están implementadas.

El modelo y canal son falsos por defecto. El motor de prueba reconoce FAQ por palabras y
declaraciones explícitas (`Me llamo…`, `Vivo en…`, `Me interesa…`); no representa la calidad
conversacional de un modelo real. Todo texto comercial enviado proviene de una publicación
aprobada vigente. No hay llamadas pagadas ni mensajes externos. Producción permanece bloqueada
en settings mientras el único canal disponible sea falso.

## Arranque con Docker (desde la raíz del repositorio)

```bash
docker compose -f deploy/conversation-compose.yaml up -d postgres
docker compose -f deploy/conversation-compose.yaml --profile app build
docker compose -f deploy/conversation-compose.yaml --profile app run --rm api /app/.venv/bin/python tools/sembrar_demo.py
docker compose -f deploy/conversation-compose.yaml --profile app up -d api worker
curl -f http://127.0.0.1:8010/health/ready
```

Solo crea recursos `renaser-conversation-dev`; PostgreSQL se expone en loopback:15434 y la API
en loopback:8010. Las credenciales `solo-desarrollo` son fixtures públicas para este entorno.
La cuenta ficticia es `phone_number_id=111`, ámbito `renaser-demo`. El seed se puede repetir.
Las migraciones son explícitas: si faltan, readiness devuelve 503 y el worker no procesa.
Nunca utilizar este compose ni esos secretos como despliegue de producción.

## Desarrollo sin contenedor de aplicación

Desde `conversation-service/`, con el PostgreSQL anterior activo:

```bash
uv sync --locked --python 3.12
cp .env.example .env
uv run python tools/sembrar_demo.py
uv run uvicorn renaser_conversacion.api.app:app --host 127.0.0.1 --port 8010
```

En otra terminal del mismo directorio: `uv run python -m renaser_conversacion.workers.main`.
Para aplicar únicamente migraciones: `uv run python -m renaser_conversacion.infraestructura.migraciones`.
No hay fallback a memoria. CRM no configurado no afecta readiness de la base propia.
Un resultado de envío desconocido pasa a `INCIERTO`, bloquea nuevos despachos de esa conversación
y requiere conciliación; esa herramienta llegará con el adaptador Meta real.

## Dónde va el SQL (spec 027, frente C)

- `dominio/` guarda las reglas y no ejecuta SQL: así se prueban sin base (`tests/unit/`).
- `infraestructura/` guarda los repositorios: funciones que reciben la conexión y hacen solo las consultas
  (ejemplos: `ofertas_interes.py`, `publicaciones.py`, `seguimientos.py`, `contactos.py`). No abren ni cierran
  transacciones: quien las llama decide dónde empieza y termina cada una, y el orden de las escrituras.
- Todo `UPDATE` de `cuenta_canal` sube `revision` (trigger `revision_creciente`).
- Se migra sin cambiar el comportamiento: mismas consultas, mismos parámetros, mismas transacciones.

Ya migrados: `publicaciones`, `seguimiento`, `contactos`.
Faltan (aún con `execute(` en `dominio/`): `bandeja`, `envios_crm`, `atencion`, `flujos`, `grupos`,
`interes_envio`, `campanas`, `plantillas`, `redes`, `numeros`, `precio`, `presupuesto`, `pagos_metodos`,
`recorridos`, `vinculo_red`; y, por criticidad, para las últimas tandas: `operaciones`, `postulantes`.

## Verificación reproducible

Por indicación del usuario, primero se desarrolla y prueba exclusivamente en local. No subir
cambios, desplegar fuera de este equipo ni activar un número real durante esta fase.

Con el PostgreSQL local activo y `.venv` instalado, desde la raíz del repositorio:

```bash
bash conversation-service/tools/probar_local.sh
```

Este comando fija la base de ensayo en `127.0.0.1:15434`, fuerza modelo/canal falsos y ejecuta
Ruff, la suite y el ensayo de veinte turnos con reinicio. El cliente CRM usa un doble HTTP en
sus pruebas. No instala dependencias, no publica cambios ni contacta servicios reales.
Las pruebas todavía cubren solo el incremento implementado; no certifican el reemplazo completo.

Comandos individuales desde `conversation-service/`:

```bash
TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation PYDANTIC_AI_NO_BANNER=1 uv run pytest tests -q
TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation uv run python tools/demo_autonomia.py
PYDANTIC_AI_NO_BANNER=1 uv run python tools/compatibilidad_ia.py
uv run ruff check src tests tools
uv run ruff format --check src tests tools
```

Las pruebas crean y eliminan exclusivamente schemas aleatorios `test_*`/`demo_*` en la base
indicada. Rechazan bases cuyo nombre no empiece por `renaser_conversation`. Sin esa variable,
las pruebas PostgreSQL se omiten: eso no constituye validación de persistencia.
El demo inicia API y worker en procesos separados, reinicia ambos tras 10 turnos y verifica
40 mensajes, 20 entradas, 20 envíos aceptados por el canal falso y una captura conservada.
No detiene el CRM instalado; demuestra funcionamiento sin cliente ni dependencia de CRM.

## E2E con Maestro

Desde la raíz del repositorio, con Maestro instalado y el PostgreSQL local activo:

```bash
conversation-service/.venv/bin/python conversation-service/tools/e2e_maestro.py
```

Ejecuta seis flujos web con Chromium sobre un simulador de ensayo conectado a la API, worker
y base reales del bot. Usa datos ficticios, modelo/canal falsos, procesos propios y un schema
efímero. Guarda reporte JUnit, estados y capturas en `.e2e-artifacts/`. El simulador no es la
bandeja humana pendiente. Alcance, fixtures y limpieza en [e2e/README.md](e2e/README.md).

## Números por YCloud

Cada número de WhatsApp (`cuenta_canal`) sale y entra por `meta` (Cloud API directa, el valor por defecto) o por
`ycloud` (proveedor de tecnología de Meta, con coexistencia). La columna es `cuenta_canal.via` (migración 030);
`proveedor` sigue siendo la red.

Para un número nuevo por YCloud (por ejemplo el +51 969 485 100):

1. En el `.env` del servidor: `CONVERSATION_YCLOUD_API_KEY` (clave de API de YCloud) y
   `CONVERSATION_YCLOUD_WEBHOOK_SECRET` (secreto del endpoint de webhook). Reiniciar `conversation-api` y
   `conversation-worker`. Sin ellas un número `ycloud` no envía (el envío queda `RECHAZADO` con motivo
   `ycloud_no_configurado`, nunca sale por Meta) y `/webhooks/ycloud` responde 503.
2. En YCloud, registrar un endpoint de webhook con la URL `https://<dominio>/webhooks/ycloud` y los eventos
   `whatsapp.inbound_message.received`, `whatsapp.message.updated` y `whatsapp.smb.message.echoes`.
3. Dar de alta la cuenta (idempotente: guarda el número en E.164 sin «+» como `cuenta_externa`, porque YCloud no
   usa `phone_number_id`; la deja `ACTIVO` en `via=ycloud` y la suma a las cuentas del operador «consola»):

   ```bash
   docker compose exec conversation-api /app/.venv/bin/python tools/numero_ycloud.py \
     --ambito renaser --numero +51969485100 --nombre "Kelin Merma"
   ```

   Si la cuenta ya existía, solo pasa a YCloud. El `--ambito` es el de las demás cuentas del bot.

Los medios que llegan por YCloud (audio, imagen) traen un `id` de YCloud que el procesador de medios todavía no sabe
descargar: esas conversaciones se derivan a una persona (`MedioNoDisponible`), no se pierden.

## Operadores y contrato

`uv run python tools/operadores.py alta rosa --ambito renaser-demo --cuenta UUID_DE_CUENTA --scope chat:read`
solicita la contraseña mediante getpass. `revocar UUID_DE_OPERADOR` invalida operador y sesiones.
`roles UUID_DE_OPERADOR --cuenta UUID_DE_CUENTA --scope chat:read` cambia permisos/cuentas y
revoca las sesiones anteriores; todos los permisos y cuentas deben pasarse explícitamente.
No colocar contraseñas en argumentos, fixtures persistentes ni logs. La cookie de desarrollo
es HttpOnly/SameSite=Strict; la futura instalación con TLS exige Secure. DELETE `/v1/sesion`
requiere `X-CSRF-Token`. Login está limitado a cinco intentos por usuario/IP en quince minutos.

`contracts/openapi-conversation.yaml` conserva las rutas reales con
`x-implementation-status: implemented` y referencia las rutas futuras de
`contracts/openapi-chatbot-integration.yaml`, marcadas `planned`. El Swagger del proceso solo
publica sus rutas implementadas. Regenerar desde aquí con
`uv run python tools/construir_contratos.py` y después `uv run python tools/exportar_openapi.py`.
Los tres contratos se validan formalmente y las rutas/componentes CRM anteriores se comparan
con Git; se corrigieron únicamente siete descripciones YAML mal citadas del contrato previo.

`infraestructura/crm.py` tiene un cliente HTTPS con límites, cuentas autorizadas, consulta de
resultado antes de repetir y verificación del hash de la petición. Sus pruebas usan transporte
HTTP simulado: una respuesta perdida y cien repeticiones producen un solo POST. `PENDIENTE`
con motivo `resultado_desconocido` es incertidumbre local, no evidencia de aceptación por el CRM.
El cliente todavía no se conecta a workers ni al CRM real; el adaptador Java y las herramientas
comerciales siguen pendientes. No se confirma un registro a partir de un 202 ni se reejecuta
una solicitud vencida. BAJA cancela pendientes para el mismo sujeto en todas las cuentas del
ámbito; un envío ya iniciado no se puede retirar del proveedor.

La publicación de autorizaciones/plantillas desde CRM/Meta, integración comercial, bandeja,
audio, presupuesto, métricas y migración siguen abiertos en sus specs. Las tablas preparadas
para esas historias no significan que sus funciones estén implementadas.
`sesion`, `intento_login` y `schema_migrations` son tablas de
detalle con claves hash/natural; las entidades nuevas tienen UUIDv7 y ámbito.
