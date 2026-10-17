# Contexto de continuidad — chatbot independiente RENASER

> ## ⚠️ Actualización de cierre: 2026-10-02, 17:25 Lima
>
> **Vigente desde el 05/10: ver [CONTINUAR.md](CONTINUAR.md).** Esta sección reemplaza el estado descrito más abajo (que es el corte de las 15:26).
> Ricardo autorizó retomar («continúa y termina lo que falta»). Resultado: **53/55 tareas con
> evidencia** (`tasks.md`, sección «Estado al cierre»). Todo local, datos ficticios y canales falsos.
> Única llamada externa: evaluación con DeepSeek real autorizada por Ricardo (94 % útil y correcto,
> 0 violaciones, ~0,38 USD; [evidencia-calidad.md](evidencia-calidad.md)). Sin commit, push ni despliegue.
>
> **Suites al cierre:** Java 511 unitarias + 291 IT (PostgreSQL 15435, Flyway v23) · Python 315 ·
> conversation-ui 60 · crm-ui 399 · agent-service 169 (Python 316 tras la corrección de `result.usage`).
>
> **Ensayos con evidencia:** Maestro bandeja 3/3 + SC-001 30 min ([evidencia-atencion.md](evidencia-atencion.md));
> 1.000 observaciones en 18 s ([evidencia-sincronizacion.md](evidencia-sincronizacion.md));
> carga p95 0,28 s ([evidencia-carga.md](evidencia-carga.md)); restauración RTO 1,3 s
> ([evidencia-recuperacion.md](evidencia-recuperacion.md)); corte y retorno con un solo emisor
> ([evidencia-migracion.md](evidencia-migracion.md)); paridad fila por fila ([evidencia-paridad.md](evidencia-paridad.md)).
>
> **Abiertas a propósito:** T049 (paridad 3 acreditadas,
> 5 parciales, 3 no acreditadas, 1 preservada; huecos de contrato: plantilla con imagen para el QR de agenda,
> listas interactivas, atribución de campañas), T055 (expediente de piloto sin datos reales: `piloto.md`).
>
> **Nuevo desde el corte:** migraciones Python 008–013 (`Almacen.listo()` exige 013) y Java V21–V23;
> `POST /v1/envios` (Java→Python en NUEVO/SOMBRA); ruteo por número en Java apagado por defecto
> (`renaser.conversacion.envios.*`); adaptador `MetaCloud` apagado (`channel_mode=meta`); borrado por
> sujeto con tombstone (`workers/retencion.py`); migración de historial (`tools/migrar_historial.py`);
> despliegue independiente (`deploy/conversation-prod.compose.yaml`, `conversation.Caddyfile`,
> runbooks `deploy/chatbot-operacion.md` y `deploy/chatbot-corte-retorno.md`).
>
> **Decisión tomada sin consultar (revisable):** en fase NUEVO la consola antigua no envía mensajes
> manuales (`MANUAL` desde el CRM se rechaza); se responde desde la bandeja nueva.

**Corte del contexto:** 2026-10-02, 15:26 America/Lima / 20:26 UTC.
**Repositorio:** `/home/ricardo/Documentos/CRM/renaser-crm`.
**Feature:** `specs/Draft/002-chatbot-independiente`.
**Última instrucción de Ricardo:** «solo documenta, ya no hagas pruebas».

Este documento permite continuar desde el estado real del trabajo. Los comandos incluidos son
referencias para una continuación autorizada; no son una instrucción para ejecutarlos ahora.
Se detuvieron las nuevas implementaciones de los tres agentes y el ensayo que seguía activo.
No se declara terminado el reemplazo del chatbot.

## 1. Objetivo, autorización y límites vigentes

Ricardo pidió sustituir el chatbot del CRM con WhatsApp por un servicio independiente,
usando GitHub Spec Kit y conservando las funciones existentes de RENASER. Pidió desarrollar
y comprobar primero en local, hacer E2E con Maestro y preparar una presentación. Después
autorizó expresamente usar agentes para avanzar más rápido. Finalmente pidió documentar
el contexto para entregarlo a otro agente y detener las pruebas.

Restricciones que el siguiente agente debe conservar:

- Trabajar en local. No hacer push, publicación, despliegue remoto ni corte productivo.
- No activar un número real ni enviar WhatsApp real, correo o mensajes al equipo.
- No modificar la base instalada del CRM para pruebas. Usar las bases ficticias descritas abajo.
- No activar modelos de pago, transcripción pagada ni consumo externo por encontrar credenciales.
- No detener los contenedores del CRM, Supabase, Grafana u otros servicios ajenos al compose del bot.
- No borrar cambios del usuario, hacer `git reset` ni asumir que los archivos nuevos están comprometidos.
- No ejecutar más pruebas con la instrucción actual. Esperar la nueva indicación del usuario para retomar.
- No equiparar una prueba con dobles, una tabla creada o un contrato previsto con una función completa.

La autorización para colaboración con agentes sí fue explícita. Se trabajó con tres agentes,
ya detenidos tras entregar sus snapshots; se detallan en la sección 10.

## 2. Estado de Git y Spec Kit

- Rama: `main`.
- HEAD observado: `dc0c554`, mensaje: `test: los IT vacían crm.plantilla; PlantillasAdminIT dejaba plantillas aprobadas a CanalMetaArranqueIT`.
- Hay cambios locales y archivos nuevos sin commit. No se hizo commit ni push en este trabajo.
- `.specify/feature.json` selecciona `specs/Draft/002-chatbot-independiente`.
- Spec Kit ya está instalado e integrado con Codex. No repetir la inicialización con `--force`.
- Constitución actual: `.specify/memory/constitution.md`, versión 2.0.0.
- Checklist de requisitos: 13/13 aprobados antes de implementar.
- Skills disponibles bajo `.agents/skills/speckit-*/SKILL.md`; se usó `speckit-implement`.
- `AGENTS.md` suministrado por Ricardo exige graphify cuando escriba `/graphify`; no lo invocó.
- Los directorios `.git`, `.agents` y `.codex` tienen protección de escritura en esta sesión.

Fuentes a leer:

1. [Especificación](spec.md).
2. [Plan](plan.md).
3. [Tareas y dependencias](tasks.md).
4. [Modelo de datos](data-model.md).
5. [Contrato explicado](contracts/integracion-v1.md).
6. [Matriz de paridad](parity-matrix.md).
7. [Plan original preservado](sources/plan-original-2026-10-01.md).

El archivo original del usuario está en `/home/ricardo/Descargas/PLAN_CHATBOT_EXTERNO_RENASER.md`.
La copia dentro de `sources/` permite trabajar sin modificar el original.

## 3. Avance real

**24/55 tareas verificadas, 43,6 % por conteo de tareas; no es porcentaje de esfuerzo.**
Las verificadas son T001–T021 y T024–T026. El último porcentaje comunicado antes de terminar
la atención humana fue 21/55, 38,2 %. La bandeja Angular tiene implementación, build y pruebas
unitarias, pero se conserva T027 abierta para verificar su estado final y la integración visual.

El producto sigue parcial. No están terminadas todas las historias US1–US6 y no está preparado
para reemplazar el número productivo. Hay **31 tareas abiertas**, incluidas tareas parcialmente
implementadas. Su detalle completo está en la sección 9.

### Funciones que ya tienen implementación y evidencia

| Área | Estado real |
| --- | --- |
| Servicio independiente | Python/FastAPI y PostgreSQL propios; sin SQL del bot sobre tablas CRM. |
| Entrada WhatsApp | Webhook HMAC, cuenta autorizada, límite 1 MiB, deduplicación y commit antes del ACK. |
| Persistencia y turnos | Historial, observaciones con evidencia, leases, fencing, secuencia y revisión por conversación. |
| Conversación de ensayo | FAQ aprobada vigente y extracción explícita de nombre/ciudad/interés; modelo falso. |
| Envío | Outbox durable, política común, canal falso, ejecución separada de entrega y estado incierto sin reenvío ciego. |
| Política | BAJA irreversible, pausa, ventana de 24 h, autorizaciones versionadas, plantillas aprobadas, topes y dueño del número. |
| Operadores | Argon2id, sesión individual HttpOnly, CSRF, scopes/cuentas, revocación y límite de login. |
| CRM Java | Identidad acreditada, consultas de registro/asistencia y cinco operaciones comerciales transaccionales. |
| Cliente comercial Python | HTTP tipado, recuperación de resultado, deduplicación, configuración opcional y cola durable. |
| Recorrido comercial por botones | Webhook real local → bot → Java → PostgreSQL ficticio → acuse por canal falso, probado para cinco acciones. |
| Atención humana | TOMAR/DEVOLVER/CERRAR, responsable, revisión, auditoría, invalidación de borradores y reapertura. |
| API de bandeja | Cuentas, conversaciones, filtros, historial paginado, comandos y envío manual con política común. |
| Angular independiente | Login, cuentas, filtros, historial, toma, envío, estados, errores y ventanas; 19 pruebas unitarias y build previo aprobados. |

### Límites que no deben ocultarse en la presentación

- El modelo falso no acredita comprensión natural, errores ortográficos, dos preguntas juntas ni calidad del modelo real.
- El canal falso no acredita entrega en WhatsApp. `ACEPTADO` y `delivered/read` son estados distintos.
- El QR se reemite e invalida correctamente en el CRM de prueba; **todavía no se transporta su imagen al chat**.
- El consentimiento del ensayo comercial se presentó con un mensaje manual del operador. Falta la oferta automática y el menú completo.
- La sincronización de capturas empezó a codificarse, pero **carece de pruebas funcionales nuevas y de endpoints Java**.
- La bandeja real todavía no tiene resultado Maestro. Los seis flujos antiguos son del simulador.
- El ensayo de 30 minutos se interrumpió por instrucción del usuario; SC-001 completo sigue pendiente.
- Faltan agenda/flujos, seguimiento, audio, evaluación, presupuesto, métricas, migración, retención, carga y restauración.

## 4. Arquitectura y decisiones que se deben preservar

El CRM Java sigue siendo dueño de eventos, campañas, inscripción, asistencia, tickets,
agenda y datos comerciales. El servicio nuevo es dueño de conversaciones, historial,
atención humana y despacho del número migrado. Debe existir un único emisor por número.
No reemplazar las otras rutas IA del `agent-service` ni añadir LangGraph al servicio nuevo.

Stack observado:

- Servicio nuevo: Python 3.12.14, FastAPI 0.142.2, Pydantic 2.13.5, PydanticAI 2.53.0,
  psycopg 3.3.6, httpx 0.28.1; entorno `conversation-service/.venv`, `uv.lock` propio.
- CRM existente: Java 25, Spring Boot 4.1.1.
- Bandeja nueva: Angular 22, paquete y `package-lock.json` independientes; 284 dependencias instaladas.
- Maestro local: 2.11.0; soporte web Chromium headless usado con telemetría y update checks desactivados.
- PostgreSQL local de ensayo: imagen `postgres:16`.

Invariantes importantes:

1. UUIDv7 para entidades y operaciones nuevas. IDs CRM históricos siguen opacos y no se reescriben.
2. Deduplicación, efecto local y resultado se confirman juntos en SQL. Mismo ID con otro hash es conflicto.
3. No hacer llamadas de IA, CRM o canal dentro de una transacción que mantiene locks de negocio.
4. Usar orden de locks compatible: sujeto → cuenta → conversación → envío. Auth toma los locks
   de operador/sesión en orden compatible con revocación.
5. Comprobar lease/token/revisión al completar. Una respuesta preparada no adquiere autoridad por estar en memoria.
6. IA propone; validadores y negocio deciden. Nunca confirmar `PENDIENTE` como inscripción aplicada.
7. BAJA prevalece en todas las cuentas del ámbito y todo origen de envío. No retirarla para facilitar una prueba.
8. Un despacho incierto no se repite a ciegas. Una toma inicial con despacho en vuelo/incierto queda pendiente.
9. Consultar sólo al sujeto acreditado y con cuenta/ámbito/eventos autorizados. No vincular por nombre parecido.
10. Decir «ya asistí» nunca registra un escaneo de puerta.

La auditoría propia es de inserción únicamente. PostgreSQL exige revisión creciente cuando
cambia una entidad; esto también afecta a las fixtures. La ventana y el consentimiento se
validan con datos propios, no con booleanos proporcionados por el modelo.

## 5. Código donde quedó cada área

### 5.1 Servicio Python y persistencia

Raíz: `conversation-service/src/renaser_conversacion/`.

- `api/app.py`: registro de routers, ciclo de vida del almacén y errores correlacionados.
- `api/webhook.py`: ingesta firmada; ahora conserva el título literal de `interactive.button_reply`,
  `interactive.list_reply` y `button.text` como evidencia, sin sustituirlo por el ID del botón.
- `infraestructura/postgres.py`: almacén, ingesta y `bloquear_sujeto`; reabre CERRADA al recibir nueva entrada.
- `infraestructura/migraciones.py`: runner explícito de migraciones propias.
- `workers/cola.py`: turnos y `ColaIntegracion` ordenada por entidad; dedup, leases y fencing.
- `workers/turnos.py`: ruta comercial determinista anterior al coordinador del modelo.
- `workers/envios.py`: política común, despacho fuera de SQL, estado incierto y revalidación del operador manual.
- `agentes/coordinador.py`, `conocimiento.py`, `validadores.py`: modelo de ensayo y validación de fuentes/sujeto.
- `dominio/politica.py`: gate común para los cinco tipos de contenido previstos.
- `dominio/contratos.py`: DTO tipados, UUIDv7, hashes, revisiones y uniones discriminadas.
- `settings.py`: modelo/canal fake predeterminados; integración CRM opcional; producción rechazada mientras sólo exista canal falso.

Migraciones propias existentes:

| Versión | Contenido |
| --- | --- |
| 001 | Entidades base, inbox/outbox, conversaciones, operadores, observaciones, trabajos, políticas, medios y auditoría. |
| 002 | Invariantes, revisiones, unicidad y orden de secuencias. |
| 003 | Revisión inmutable de auditoría. |
| 004 | Sobre de integración, orden por entidad y fencing. |
| 005 | Autorizaciones/plantillas versionadas, BAJA irreversible y operador del envío manual. |
| 006 | Lease, intentos y reintento de solicitudes comerciales. |
| 007 | Comandos de atención humana con deduplicación y resultado durable. |

`Almacen.listo()` exige `007_atencion_humana.sql`. No reescribir las migraciones ya aplicadas.
No existe una migración 008 al corte del contexto.

### 5.2 Operaciones comerciales Java

Directorio: `src/main/java/com/renaser/crm/renaser_crm/conversationclient/`.

- `JsonContrato.java`: JSON estricto, hashes canónicos, UUIDv7, sujeto y fechas UTC.
- `IntegracionCredenciales.java`: hashes Bearer, scopes, cuenta y eventos explícitos; feature apagada por defecto.
- `CoordinacionCRM.java`: coordinación persistente por ámbito.
- `ConsultasConversacion.java`: vínculo por teléfono acreditado/propósito/caducidad, registros y asistencias paginados.
- `OperacionesConversacion.java`: INSCRIBIR, CONFIRMAR_PARTICIPACION, CANCELAR_PARTICIPACION,
  ELEGIR_DIAS, REENVIAR_QR; dedup + consentimiento + negocio + ticket + resultado en una transacción.
- `ErrorIntegracion.java`: errores públicos sanitizados.
- `api/IntegracionConversacionController.java` y `api/IntegracionConversacionErrores.java`:
  rutas autorizadas y errores del adaptador, separados de los controladores antiguos.
- Migración aditiva `src/main/resources/db/migration/V20__integracion_conversacion.sql`.
- Suite `src/test/java/com/renaser/crm/renaser_crm/integracion/ConversacionOperacionesIT.java`.

Cambios relacionados en código existente:

- `attendee/Asistente.java`: versión comercial optimista y nuevos IDs UUIDv7.
- `attendee/AsistenteService.java`: cambios de días actualizan la versión comercial.
- `attendee/InscripcionDia.java` y `ticketing/TicketService.java`: nuevos IDs UUIDv7.
- `shared/JdbcFechas.java`: lectura PostgreSQL de fechas con `getTimestamp().toInstant()`.
- `contactos/EtiquetasYNotas.java`, `contactos/EtapasManuales.java`, `api/EnviosLookup.java`:
  tres lecturas `Instant` corregidas; la regresión Java completa aprobó con PostgreSQL.
- `TicketYCheckinIT.java`: fixture JDBC usa `Timestamp.from(Instant)`.
- `integracion/BaseAislada.java`, `PruebaDeIntegracion.java`, `BaseIntegracion.java`,
  `PostgresDisponible.java`: aislamiento explícito de la base ficticia de pruebas.

Problemas encontrados y resueltos: H2 ocultaba incompatibilidades de `Instant` con PostgreSQL;
muchos contextos Spring simultáneos agotaban las 100 conexiones de la base ficticia. Se corrigieron
fechas y se usa `-Dspring.test.context.cache.maxSize=6`; no se aumentó el límite del CRM instalado.

### 5.3 Herramientas comerciales Python: T022 parcial

`dominio/operaciones.py`, clase `HerramientasNegocio`:

- Sólo acepta acciones con ID de botón literal persistido y evidencia del sujeto real.
- Para inscripción exige publicación aprobada, nombre observado y consentimiento previamente presentado.
- Usa petición/operation_id estables, cola SQL, recuperación del resultado y acuse posterior al ACK.
- Verifica IDs y versión comercial antes de comunicar aplicación; respeta baja, revisión, atención y ventana.
- Pedir QR de un REGISTRADO confirma participación; los tickets anteriores quedan invalidados en Java.

`infraestructura/crm.py` crea `ClienteCRM.configurado(settings)` sólo con configuración completa.
Variables nuevas: `CONVERSATION_CRM_BASE_URL`, `CONVERSATION_CRM_TOKEN`, `CONVERSATION_CRM_CUENTAS`
(JSON de UUIDv7), `CONVERSATION_CRM_TIMEOUT_S`, `CONVERSATION_CRM_PERMITIR_HTTP_LOCAL`.
HTTP sólo se admite con permiso explícito en loopback de desarrollo/test; fuera de ese caso exige HTTPS.
Para autonomía: origen/token vacíos y cuentas `[]`.

Queda por hacer en T022: transporte privado y autorizado de la imagen QR; oferta automática
del consentimiento y selección de evento/días; menú de inscripción; revalidación de retirada/vigencia
de la publicación al ejecutar una solicitud diferida, además de la comprobación al encolar.

Una operación externa ya reclamada puede completarse mientras se solicita atención humana;
su resultado se conserva y se omite el acuse automático. No afirmar que una toma cancela un HTTP ya iniciado.

### 5.4 Atención humana y API: T024–T026 verificadas

- `dominio/atencion.py`: `Atencion.comando`, helper `cargar_conversacion`, `sujeto`, `auditar`.
- `dominio/bandeja.py`: listados/cursors y enqueue manual transaccional.
- `api/acceso.py`: sesión con CSRF en escrituras o credencial de servicio.
- `api/conversaciones.py`: rutas de cuentas/conversaciones/mensajes/atención.
- `api/sesion.py`: GET restaura sesión rotando CSRF; sólo se almacena su hash.
- `infraestructura/autenticacion.py`: `vigente()` revalida operador/credencial bajo locks al actuar.
- `tests/integration/test_atencion_humana.py`: nueve pruebas, incluida una con 100 carreras.
- `tests/integration/test_api_conversaciones.py`: catorce pruebas API sobre PostgreSQL propio.

Comportamiento importante:

- Primera TOMA invalida borradores y leases del bot; sólo un operador queda responsable.
- Con envio DESPACHANDO/INCIERTO o solicitud comercial con lease activo, la primera toma queda PENDIENTE_HUMANO.
- Repetir el mismo comando devuelve el resultado original; distinto cuerpo con misma clave da conflicto.
- TOMAR de nuevo una conversación ya TOMADA por el mismo operador refresca la evidencia sin
  cambiar la revisión ni cancelar mensajes manuales pendientes.
- DEVOLVER/CERRAR invalidan pendientes; devolver no reactiva entradas antiguas ya atendidas.
- Una nueva entrada reabre CERRADA como pendiente del responsable si sigue habilitado;
  si fue revocado, pasa a automática y sólo procesa la nueva entrada.
- El enqueue manual conserva orden de dos mensajes sucesivos; actualiza el gate interno de
  pendientes manuales del mismo responsable cuando el único cambio fue otro enqueue autorizado.
- Un operador revocado o sin permiso no puede despachar un manual aún pendiente.
- Mensajes guardados y aceptación/entrega no son conversiones comerciales.

### 5.5 Bandeja Angular: implementación sin E2E final

Raíz: `conversation-ui/`; no comparte `node_modules` con `crm-ui/`.

- `src/app/app.ts`, `app.html`, `app.css`: login/bandeja/detalle responsive, filtros y estado de atención.
- `api.ts`: HTTP, cookie y CSRF; `types.ts`: DTO; `id.ts`: UUIDv7.
- `presentation.ts`: texto/estados/ventana/errores; tres archivos `.spec.ts` con 19 pruebas.
- `package.json`, `package-lock.json`, `angular.json`, tsconfigs, proxy y README propios.
- Dev server previsto: `127.0.0.1:4201`, proxy hacia la API `127.0.0.1:8010`.
- Build: `conversation-ui/dist/conversation-ui/browser`.

Login/restore no guardan credenciales ni mensajes en localStorage. Perdida de ACK mantiene en
memoria la misma petición y clave para verificar; no genera un segundo envío por reintentar.
Abrir otra pestaña rota CSRF: recargar la primera antes de actuar si su token quedó viejo.

El build y 19 pruebas aprobaron **antes de añadir IDs HTML/data-phone para Maestro**. No se recompiló
después de ese cambio. No hay dev server Angular dejado activo. Falta el enlace desde la consola
antigua, avisos/horarios de equipo y E2E contra esta UI. No se editaron rutas de `crm-ui` para ese enlace.

### 5.6 Sincronización: código parcial y no acreditado

Últimos archivos escritos por el agente de API:

- `workers/sincronizacion.py`: worker `Sincronizacion`, validación del sobre contra observación/mensaje/identidad,
  extracción determinista del interlocutor, reintento con backoff/jitter y conflictos terminales.
- `infraestructura/crm.py`: `registrar_observacion` / `consultar_observacion` con DTO y recuperación de resultado.
- `workers/main.py`: integración opcional del nuevo worker; sin CRM configurado no reclama trabajos.

**Sólo se comprobó Ruff/formato de esos últimos cambios.** No existe todavía
`tests/integration/test_sincronizacion.py`; no existe `ObservacionesConversacion.java`, migración V21
ni API Java `/observaciones`. T030/T031/T032 siguen abiertas. T034 tampoco se implementó.

Hallazgos de la exploración Java para el siguiente agente:

- El ID público actual del contacto es `IndiceContactos.idDe(telefono)`, UUIDv3; no tratarlo como UUIDv7 nuevo.
- El CRM agrega asistentes/interesados por teléfono; ciudad/interés no tienen campos consolidados actuales.
- `Interesados.registrar` usa `REQUIRES_NEW` y oculta errores: **no reutilizarlo directamente** si debe
  cumplirse atomicidad entre deduplicación, efecto comercial y resultado.
- Resolver propiedad de campos/versiones y correcciones comerciales antes de inventar una ficha paralela.

## 6. Contratos y rutas

Contratos bajo `contracts/`:

- `openapi-conversation.yaml`: snapshot de rutas realmente registradas más referencias previstas.
- `openapi-chatbot-integration.yaml`: diseño tipado con `x-implementation-status`.
- `openapi-crm.yaml`: preserva rutas anteriores y referencia el adaptador nuevo.

Se corrigieron siete descripciones YAML antiguas mal citadas; no se cambió la semántica de
sus rutas/componentes. Los generadores preservan el bloque anterior.

Disponibles en Python:

| Método | Ruta |
| --- | --- |
| GET | `/health/live`, `/health/ready`, `/webhooks/whatsapp` |
| POST | `/webhooks/whatsapp` |
| GET/POST/DELETE | `/v1/sesion` |
| GET | `/v1/cuentas`, `/v1/conversaciones` |
| GET/POST | `/v1/conversaciones/{id}/mensajes` |
| POST | `/v1/conversaciones/{id}/atencion` |

Disponibles en Java bajo `/api/integraciones/conversacion/v1`:

| Método | Ruta | Scope |
| --- | --- | --- |
| POST | `/identidades/resolver` | `crm:identity` |
| GET | `/registros` | `crm:records:read` |
| GET | `/asistencias` | `crm:attendance:read` |
| POST | `/operaciones` | `crm:operations` |
| GET | `/operaciones/{operation_id}` | `crm:operations:read` |

Atención manual usa `chat:read`, `chat:assign`, `chat:send` y cuentas explícitas. Escrituras
requieren `Idempotency-Key`, revisión vigente y CSRF cuando se usa cookie. `SolicitudEnvio`
incluye sujeto y autorización emitidos por el servidor; la UI no fabrica pruebas de canal.
Listados usan `{items,next_cursor}`, `limit` 1–100, cursor firmado de hasta 2048 caracteres.

Todavía previstas: envíos generales/cambios/políticas/publicaciones/seguimientos/métricas del
servicio y observaciones/publicaciones/proyecciones del CRM. Que aparezcan como `planned` no
implica que un proceso ofrezca esos endpoints.

Regeneración futura, en este orden desde la raíz:

```bash
conversation-service/.venv/bin/python conversation-service/tools/construir_contratos.py
conversation-service/.venv/bin/python conversation-service/tools/exportar_openapi.py
```

El generador ya conserva como implementadas las cinco rutas CRM y las rutas humanas de diseño.
Actualizar su conjunto `IMPLEMENTADAS` sólo después de implementar y verificar nuevas rutas.
Los placeholders de atención son `{id}` en diseño y API; no duplicarlos como `{conversation_id}`.

## 7. Pruebas y evidencias ya obtenidas

Estas ejecuciones sucedieron **antes** de la última instrucción de detener pruebas.

| Verificación | Resultado | Alcance y límite |
| --- | --- | --- |
| Java completo | 767 PASS: 511 unitarias + 256 integración; cero fallos/omisiones, 1 min 19 s | PostgreSQL ficticio; no certifica futuras funciones ni UI/agente heredado. |
| Adaptador comercial Java | 9 PASS, H2 y PostgreSQL | 100 reintentos, concurrencia, rollback real, versiones, scopes, días, QR y asistencia sólo lectura. |
| Python completo | 154 PASS, 36,41 s; Ruff y formato aprobados en ese corte | Antes de los últimos cambios parciales de sincronización y del nuevo runner Maestro. |
| Atención humana dominio | 9 PASS, 5,05 s | Incluye 100 carreras, sesión revocada, ámbito ajeno, reapertura e incertidumbre. |
| API de bandeja | 14 PASS, 6,28 s | 100 reintentos → un envío, dos manuales ordenados, CSRF, revocación, filtros/cursors, BAJA/24 h. |
| Herramientas/config CRM | 21 PASS | Cola y runtime comercial con dobles y configuración segura local. |
| HTTP Python → Java → PG | 12/12 PASS | Siete casos de contrato y cinco recorridos con webhook, bot, consentimiento manual y acuse fake. |
| Maestro del simulador | 6/6 PASS, ejecución histórica | API/worker/PG reales; simulador, modelo/canal fake; no es E2E de Angular actual. |
| Angular nueva | Build PASS, 19/19 pruebas PASS | Antes de IDs HTML finales; E2E visual pendiente. |
| SC-001 de 30 minutos | **Interrumpido, no completado** | Se observaron 22 minutos y un reinicio intermedio; no acredita los 30 minutos requeridos. |
| Sincronización nueva | Sólo Ruff/formato PASS | No tiene nueva prueba funcional ni productor Java. |

Artefactos útiles:

- [Última integración comercial HTTP, 12 casos](../../../conversation-service/.e2e-artifacts/crm-http-01a0fe3b-45b4-744d-a8e4-37f5e7ed282f/resumen.json).
- Log Java de esa ejecución: `conversation-service/.e2e-artifacts/crm-http-01a0fe3b-45b4-744d-a8e4-37f5e7ed282f/java.log`.
- Regresión Java: `/tmp/renaser-regresion-java-local.log`; XML en `target/surefire-reports` y `target/failsafe-reports`.
  Los XML y `target` son mutables si otro trabajo ejecuta Maven después.
- Maestro histórico: `conversation-service/.e2e-artifacts/20261002T184048Z-281877-1366x900/reporte.xml`
  y `resumen.json`; screenshots bajo `maestro/`.
- Evidencias previas: [operaciones CRM](evidencia-operaciones-crm.md), [Maestro](evidencia-maestro.md),
  [autonomía](evidencia-autonomia.md), [integración base](evidencia-integracion-base.md),
  [compatibilidad IA](compatibilidad-ia.md).

Las carpetas `.e2e-artifacts` están ignoradas por Git. Una transferencia a otra máquina debe
incluirlas por separado si se desea conservar evidencia. No contienen credenciales reales.

### Ensayo cancelado de 30 minutos

Comando que se había iniciado:

```bash
TEST_DATABASE_URL='postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation' conversation-service/.venv/bin/python conversation-service/tools/demo_autonomia.py --duracion-minutos 30
```

Sesión de herramienta `50689`; padre PID `856961`. Se detuvo con SIGINT por la instrucción
«ya no hagas pruebas» y terminó con código 130. El script ejecutó su `finally`: detiene sólo
API/worker propios y elimina su schema temporal. No quedó un resumen final `autonomia-*`
de esta ejecución; el script lo escribe únicamente al completar el ensayo.

Antes de detenerlo, la salida observada conservaba: 20 turnos automáticos, captura Rosa,
21 entradas, 42 mensajes, 21 envíos aceptados por canal falso y atención humana. Reinició
sus procesos al minuto 15. Eso demuestra el avance observado, **no SC-001 completo**.
No relanzarlo hasta recibir autorización para pruebas.

## 8. Entorno local y comandos de referencia

Compose exclusivo: `deploy/conversation-compose.yaml`, proyecto `renaser-conversation-dev`.
Estado consultado: cuatro servicios seguían activos; no se detuvieron al documentar.

| Servicio | Dirección | Base/uso |
| --- | --- | --- |
| postgres | `127.0.0.1:15434` | `renaser_conversation`, usuario `conversation`, secreto ficticio `solo-desarrollo`. |
| crm-postgres, profile crm-test | `127.0.0.1:15435` | `renaser_conversation_crm`, usuario `conversation_crm`, secreto ficticio `solo-desarrollo`. |
| api, profile app | `127.0.0.1:8010` | Imagen anterior del bot; **no incluye los últimos cambios humanos/comerciales**. |
| worker, profile app | Sin puerto de uso externo | Imagen anterior del bot, modelo/canal falsos. |

**Atención:** la API compartida de 8010 tiene una imagen de hace unas tres horas. Abrir la
nueva UI con su proxy actual sin reconstruir/migrar puede producir 404 o estado antiguo.
Las pruebas ejecutadas usaban procesos propios, puertos libres y schemas aleatorios con
migraciones actuales; no probaban esa imagen anterior.

No tocar el PostgreSQL instalado del CRM, incluido el destino antiguo de pruebas en 5434.
`BaseAislada` sólo admite esta URL cuando se define `TEST_CRM_JDBC_URL`:

```text
jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm
```

Referencias de continuación, **no ejecutar bajo la instrucción actual**:

```bash
docker compose -f deploy/conversation-compose.yaml up -d postgres
docker compose -f deploy/conversation-compose.yaml --profile crm-test up -d --wait crm-postgres
docker compose -f deploy/conversation-compose.yaml --profile app build
docker compose -f deploy/conversation-compose.yaml --profile app run --rm api /app/.venv/bin/python tools/sembrar_demo.py
docker compose -f deploy/conversation-compose.yaml --profile app up -d api worker
```

`sembrar_demo.py` aplica migraciones y fixtures sólo en desarrollo/canal fake. No configura
Meta ni el CRM productivo. Su cuenta es `phone_number_id=111`, ámbito `renaser-demo`.
Operadores se crean por `tools/operadores.py` con getpass, cuenta explícita y cada scope explícito;
no dejar una contraseña real en argumentos o logs.

Referencia de regresión local:

```bash
bash conversation-service/tools/probar_local.sh
bash conversation-service/tools/probar_crm_local.sh --completo
conversation-service/.venv/bin/python conversation-service/tools/e2e_maestro.py
```

`probar_crm_local.sh --completo` fija el destino ficticio, usa Maven offline con cache de
contextos limitada a seis y después hace el ensayo HTTP. No lanzar dos Maven simultáneos:
comparten `target/` y los reportes. Los runners cierran únicamente sus procesos y schemas.

Referencia de bandeja:

```bash
cd /home/ricardo/Documentos/CRM/renaser-crm/conversation-ui
npm run build
npm test
npm start
```

Maestro de bandeja, pendiente de correcciones previas:

```bash
conversation-service/.venv/bin/python conversation-service/tools/e2e_bandeja_maestro.py
```

Entornos ya instalados: `.venv` Python y dependencias Angular propias. npm 10 falló con
`edgesOut` durante instalación; el agente instaló con npm 11.19.0 vía caché temporal
`/tmp/renaser-conversation-npm-cache`. No reinstalar por defecto si el entorno está disponible.
Si una futura operación requiere red, sockets locales o Docker fuera del sandbox, seguir el
mecanismo de permisos del entorno; no evadirlo con otra herramienta.

### Fallos/pendientes concretos del runner Maestro nuevo

Archivos creados, todavía sin ejecución:

- `conversation-service/tools/e2e_bandeja_maestro.py`.
- `e2e/bandeja-maestro/01-atencion-manual.yaml`.
- `e2e/bandeja-maestro/02-pendientes-busqueda.yaml`.
- `e2e/bandeja-maestro/03-ventana-cerrada.yaml`.

Correcciones necesarias detectadas por lectura y por el último chequeo de formato previo a
la orden de detener pruebas:

1. El UPDATE de scopes en `BandejaEnsayo.preparar()` no incrementa `operador.revision`.
   Con el trigger actual, PostgreSQL lo rechazará. Añadir incremento o usar el administrador
   `Autenticacion.roles` antes de intentar Maestro.
2. Ruff reportó imports desordenados, `pathlib.Path` sin uso y dos líneas largas. El archivo
   también necesita formato. No se corrigió porque se pasó a documentación.
3. Reconstruir Angular tras los IDs HTML añadidos; el runner requiere el dist previamente compilado.
4. Forzar CRM desactivado también en `Ensayo.settings` y en el entorno de hijos del runner
   heredado `e2e_maestro.py`; hoy hereda `os.environ` y no vacía las nuevas variables CRM.
5. Revisar estabilidad de la entrada inyectada durante toma y los selectores después del build.
6. El resultado válido debe incluir JUnit, capturas y aserciones contra PG; no declarar PASS sólo
   porque se abra Angular. El runner comprueba manual único, ausencia de respuesta automática,
   ventana vencida y sesiones revocadas.

El último `probar_local.sh` pasó antes de crear ese runner sin formato. Con el estado actual,
una nueva ejecución puede detenerse en Ruff antes de llegar a pytest. Su frase final antigua
también dice que la bandeja/integración siguen pendientes; es texto desactualizado, no una
descripción correcta de todo lo que se implementó.

## 9. Todas las tareas que faltan

Mantener abiertas hasta completar el resultado descrito y su evidencia. No simplificar los
criterios de la especificación para aumentar el porcentaje.

| Tarea | Estado al corte | Trabajo restante concreto |
| --- | --- | --- |
| T022 | Parcial, runtime comercial probado | Imagen QR privada/autorizada; inscripción y consentimiento automáticos; oferta evento/días; revalidación de publicación diferida; completar recorrido y paridad. |
| T023 | No implementada | `SolicitudesEnvio.java`: traducir agenda, botones/flujos y recordatorio con origen, fechas, cancelación y clave estable; verificar PAR-02–PAR-09 antes de routing US6. |
| T027 | UI implementada, verificación final abierta | Rebuild tras HTML final, integración real de la bandeja y revisión de comportamiento; conservar lockfile propio, permisos/estados/errores. |
| T028 | No implementada completa | `avisos.ts`: pendientes, horarios y avisos internos; enlace desde consola `crm-ui` hacia bandeja independiente; sin mensajes externos al equipo. |
| T029 | Parcial | E2E real de login/filtros/toma/devolución/cierre/CRM ausente; corregir y ejecutar Maestro cuando se autorice; repetir SC-001 completo 30 min; crear `evidencia-atencion.md`. |
| T030 | No hay archivo de pruebas | `test_sincronizacion.py`: terceros, conflicto con corrección CRM, evento viejo, ACK perdido y casos de recuperación. |
| T031 | Sólo exploración Java | `ObservacionesConversacion.java`, endpoints de POST/GET, migración V21 si sigue libre, dedup+efecto+resultado atómicos, versiones y evidencia; no `REQUIRES_NEW` que rompa atomicidad. |
| T032 | Código parcial, sin pruebas nuevas | Verificar worker/cliente de observaciones; recuperación de ACK, backoff/jitter, conflictos operables, orden y no eco; integración real tras T031. |
| T033 | No implementada | `PublicacionesConversacion.java`: publicar catálogo/config resuelta CRM-vault y retiradas, source/revision/vigencia y cursor. |
| T034 | No implementada | API `/v1/publicaciones` + UI conocimiento; aprobación autorizada, sobre idempotente, UNIQUE por fuente/entidad/revisión y rechazo de revisión antigua/retirada. |
| T035 | Tablas preparadas, función no implementada | Dominio/API/UI seguimiento: PENDIENTE/ASIGNADA/RESUELTA/CANCELADA, responsable/vencimiento/evidencia y source_operation_id único. |
| T036 | No implementada | Proyección Java auditada de conversación/tareas/notas/etiquetas/interés; preservar propiedad CRM de ficha e interés y evitar segundo dueño del chat. |
| T037 | No ejecutada | Recuperar 1.000 observaciones en cinco minutos, sin duplicar ni pisar correcciones; evidencia de resultados/conflictos. |
| T038 | No implementada | Pruebas de medios, límites, fallos y toma durante STT; OGG/Opus/MP3/WAV, máximo 60 s y 10 MiB; no URLs arbitrarias. |
| T039 | No implementada | Puerto/adaptador STT elegido y versionado, descarga por media_id, almacenamiento privado/caducidad/transcripción; alternativas y aclaraciones. Sin activar pago ahora. |
| T040 | No implementada | Dataset versionado de 100 conversaciones y runner; separar fake/evaluación real, ≥90 % útil/correcto y cero hechos inventados/divulgación/acciones no autorizadas. |
| T041 | No implementada | Reserva atómica de presupuesto/tokens/llamadas, alertas 80/100 %, stop y circuitos; proveedor apagado sin configuración. |
| T042 | No implementada | API/panel autorizado de capturas, conversiones confirmadas, pendientes, latencia y costos; costo desconocido no es cero. |
| T043 | No implementada | Evaluación previa, aprobación y rollback de prompts/conocimiento; registrar modelo/límites/costo/resultados reales. |
| T044 | No implementada | Test `EmisorUnicoIT.java` que enumere todos los emisores Java y routing por número. |
| T045 | No implementada | `ConversationClient.java` y routing LEGADO/SOMBRA/PREPARADO/NUEVO/RETORNO; para NUEVO, Java no llama Meta directamente. |
| T046 | No implementada | Import/export autorizado de historial, IDs/fechas/estados, checkpoint reanudable, conteos/hashes y exclusión de secretos. |
| T047 | Sólo MetaFake y acuses | Adaptador Meta real configurable/desactivado, conciliación INCIERTO y API autorizada de políticas/cambios/envíos. No activarlo sobre número real. |
| T048 | Compose local parcial | Preparar despliegue independiente, DNS/TLS de bandeja, backup/base y flag apagado; no desplegar remoto con autorización local. |
| T049 | No completada | Ejecutar PAR-01–PAR-12 contra nuevo recorrido, UI/QR/escáner y agente heredado; evidencia fila por fila. La regresión Java sola no acredita paridad. |
| T050 | No implementada/ensayada | Runbook y ensayo fake de congelar/drenar, webhook/suscripción, shadow, nuevo dueño y retorno sin doble emisor ni pérdida. |
| T051 | Tablas preparadas, worker no implementado | Retención configurada, eliminación/tombstones/propagación y no resurrección; no purgar histórico con defaults. |
| T052 | No ejecutada | Carga 50 conversaciones y 5 entradas/s por 10 min; p95 texto ≤8 s/audio ≤20 s, separar proveedor/cola y registrar. |
| T053 | No ejecutada | Backup/restauración y fallos CRM/IA/canal; medir RTO≤60 min/RPO≤15 min real, alertas/responsables y límites. |
| T054 | Parcial: Java completo y Python corte previo | Suites nuevas actualizadas, `crm-ui`, `agent-service`, QR/escáner y contratos; actualizar evidencias/versiones/bitácora; no cerrar mientras falten funciones exigidas. |
| T055 | No preparado | Expediente piloto: cuenta/número autorizados, presupuesto/tarifas, responsables/horarios/datos y todas evidencias; comprobar US1–US6 completas antes de cualquier corte real. |

Orden útil después de nueva autorización:

1. Leer este contexto y `tasks.md`; preservar cambios locales y revisar instrucciones del repositorio.
2. Corregir los pendientes del runner/imagen local y terminar US3 con evidencia real; no presentar el simulador como bandeja.
3. Completar T022/T023 y paridad comercial/agenda; no marcar QR completo sin imagen enviada por el canal de ensayo.
4. Completar T030–T037: propiedad/versiones de captura Java, worker, publicaciones y seguimiento.
5. US5: medios, evaluación, presupuesto y métricas con proveedor apagado hasta configuración autorizada.
6. US6: inventario/routing de todos los emisores, historial, adaptador real apagado y ensayo fake de retorno.
7. Validación transversal, restauración/carga/retención, regresión completa y expediente piloto.

Se puede repartir trabajo en archivos distintos. Serializar cambios en contratos, migraciones,
auth y `workers/main.py`; no lanzar dos Maven sobre el mismo árbol. La prioridad P1 de US6
no elimina sus dependencias de US1–US5.

## 10. Traspaso de los agentes y procesos

| Agente de esta sesión | Área | Último estado |
| --- | --- | --- |
| `/root/herramientas_comerciales` | T022 runtime/herramientas + tool HTTP | Entrega estable 21 pruebas y 12 casos HTTP; T031 no escrito, sólo explorado; sin procesos propios. |
| `/root/api_bandeja` | T026 y comienzo T032 | T026 14 pruebas aprobadas; T032 código parcial sin tests; sin procesos propios. Su snapshot de `crm.py/main.py` es posterior al comercial. |
| `/root/bandeja_angular` | UI independiente y runner Maestro | Build/19 tests previos PASS; IDs finales y runner sin ejecución; sin procesos propios; sin enlace `crm-ui`. |

No depender de esos identificadores para continuar en otra conversación. Sus cambios están
en el mismo filesystem y el documento describe lo necesario. No quedaron Maven, Java de
fixture ni servidor Angular propios de esos agentes.

Java del último ensayo HTTP: PID 873377 / puerto 48645, detenido mediante `finally`.
El padre del ensayo de autonomía PID 856961 terminó con 130 y limpió sus hijos. La sesión
de pruebas Python 57645 terminó con 0 antes de la instrucción final. Quedaron activos sólo
los cuatro servicios del compose local que ya existían; no se apagaron servicios ajenos.

## 11. Texto para entregar al siguiente agente

> Lee primero `/home/ricardo/Documentos/CRM/renaser-crm/specs/Draft/002-chatbot-independiente/CONTEXTO_CONTINUIDAD_2026-10-02.md`
> y la spec/plan/tasks de esa feature. El proyecto está en main con cambios locales sin commit.
> Hay 24/55 tareas verificadas; atención humana y API ya están implementadas, UI Angular tiene
> build y 19 tests previos, T022 es parcial y T032 acaba de empezarse sin tests ni endpoints Java.
> Todo es local con datos ficticios y modelos/canal falsos. No publicar, tocar CRM productivo,
> activar WhatsApp ni gastar en proveedores. La última orden fue sólo documentar y no hacer
> más pruebas; no ejecutar comandos de este contexto hasta recibir una nueva instrucción.
> Cuando Ricardo autorice retomar, empieza por los pendientes explícitos del runner Maestro
> de bandeja y la imagen API vieja, preserva el código existente y actualiza tareas sólo con evidencia.

**El siguiente agente debe consultar este snapshot antes que los porcentajes o frases antiguas
de los README. El resto de las tareas y sus requisitos siguen definidos por la especificación.**
