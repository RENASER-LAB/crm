# Implementation Plan: TikTok en Redes sociales

**Branch**: `007-redes-tiktok` | **Date**: 2026-10-13 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/007-redes-tiktok/spec.md`

> **Rehecho el 13/10.** El borrador del 12/10 (sin commit) se revisó y se reutilizó en lo que sigue
> valiendo: el módulo `redes`, los dos puertos con su falso, AES-GCM, la foto diaria por cron, la
> caché con copia desde la última foto y V27. Se sustituye en tres puntos, por las decisiones del 13/10:
> 1. **La dirección de vuelta** pasa de `/api/admin/redes/tiktok/vuelta` (con una excepción en Caddy y
>    un subdominio de RENASER) a **`/api/redes/tiktok/callback`**, pública, en el dominio actual y sin
>    tocar Caddy (research R2).
> 2. **El selector** pasa de «Instagram / TikTok» a **un grupo «TikTok» en el selector de cuenta** de
>    la 008 (research R10).
> 3. **La app está en Sandbox** y el primer paso es un sondeo real (research R0 y R11). La revisión de
>    TikTok deja de ser un criterio de éxito.

## Summary

La sección «Redes sociales» gana TikTok en su selector de cuenta, en un grupo «TikTok». Con TikTok
elegido, Resumen y Contenido enseñan la cuenta personal del centro (@centrorenaser_oficial), leída con
las rutas de la Display API después de conectarla con Login Kit desde la app «Renaser CRM Sandbox».
Pipeline, Calendario y Generador no cambian.

**Enfoque técnico**:

- **Primero, el sondeo** (research R0): el dueño termina la app en el portal, añade la cuenta como
  usuario de prueba y, en su terminal, comprueba con llamadas reales que el Sandbox da los datos
  reales. Los secretos entran con `read -rs` y nunca se imprimen.
- **Dentro del módulo `redes`** (R1), con dos puertos (R5):
  - `AutorizacionTiktok`: la URL de autorización, canjear, renovar y retirar;
  - `LectorTiktok`: el perfil con sus cifras y los vídeos recientes.

  Los implementan `TiktokApi` (sobre `ClienteTiktok`, la única clase que habla HTTP con TikTok, con
  una lista cerrada de cinco destinos) y `TiktokFalso`, activo en `dev` y en las pruebas. **Todo se
  desarrolla y se prueba sin la app**: el real se prueba con `MockRestServiceServer`.
- **La conexión** (R2, R3, R14): `POST /api/admin/redes/tiktok/conexion` crea un `state` de un solo
  uso (10 minutos, en memoria) y devuelve la URL de TikTok. La vuelta,
  **`GET /api/redes/tiktok/callback`**, es pública (fuera de `/api/admin*`, así que el `basic_auth` de
  Caddy no la bloquea), consume el `state`, canjea el código en el servidor, exige los cuatro permisos,
  guarda la conexión y responde 302 a `/redes?red=tiktok&tiktok=<resultado>`. Sin PKCE: TikTok solo lo
  pide en móvil y escritorio. La dirección de vuelta es configurable.
- **Los permisos de la cuenta, cifrados** (R4) con AES-256-GCM del JDK y
  `RENASER_REDES_TIKTOK_CLAVE_CIFRADO`. Se renuevan a demanda y en la tarea diaria, guardando siempre
  el último permiso de renovación (TikTok puede rotarlo). Si la renovación falla, «Reconectar TikTok».
- **La foto diaria** (R6): `@Scheduled` cada hora de 06:00 a 23:00 de Lima que solo actúa si falta la
  de hoy. Una por cuenta y día; repetirla la sustituye. Se toma también al conectar.
- **En vivo con caché** (R7, R8): lo leído se guarda 10 minutos; si TikTok falla, la copia es la
  última foto. Lo que TikTok no da (alcance, tiempo de visionado, fuentes de tráfico, audiencia) sale
  «No disponible»; un dato ausente nunca es 0.
- **La consola** (R10): el grupo «TikTok» en el selector (valor `tt`), `conexion-tiktok.ts`,
  `resumen-tiktok.ts` y `contenido-tiktok.ts`. `shared/graficos/linea.ts` aprende huecos por fecha y
  un eje que no empieza en cero. `ngsw-config.json` deja de servir `index.html` en `/api/**`.

## Technical Context

**Language/Version**: Java 25 (Spring Boot 4.1, Spring Modulith 2.1.1); TypeScript 6 con Angular 22.1
zoneless y signals.

**Primary Dependencies**: las que ya tiene el proyecto, sin ninguna nueva:
- `RestClient`, Jackson 3 y `@Scheduled` (`@EnableScheduling` ya está en `shared/RenaserConfig`);
- `javax.crypto` y `SecureRandom` del JDK;
- ArchUnit, que llega en el classpath de pruebas con `spring-modulith-core`;
- en la consola, `shared/ui/pestanas.ts`, `shared/ui/indicador.ts`, `shared/ui/avatar.ts`,
  `shared/graficos/linea.ts` y `shared/numeros.ts`.

**Storage**: PostgreSQL con Flyway. Una migración aditiva, **`V33__redes_tiktok.sql` (provisional)**,
con `redes_tiktok_conexion`, `redes_tiktok_video`, `redes_tiktok_foto_cuenta` y
`redes_tiktok_foto_video` ([data-model.md](data-model.md)).

> ⚠️ **Renumerar al fusionar.** `main` está en V23; la 005 usa V24 y V25; la 008, V26 (V28 en su
> rama). La 007 usa V27 hasta comprobarlo contra `main` justo antes del PR (research R12).

**Testing**:
- JUnit 5 con `PruebaDeIntegracion` (H2) y MockMvc; `@PostgresDisponible` solo con respaldo previo;
- `MockRestServiceServer` para TikTok y `OutputCaptureExtension` para buscar secretos en los registros;
- ArchUnit para la regla de un solo cliente HTTP;
- Vitest sobre jsdom en la consola;
- Maestro web: `e2e/maestro/11-redes-tiktok.yaml`, con el falso.

**Target Platform**: EC2 con Docker Compose y Caddy. La aplicación llama a `open.tiktokapis.com`; el
navegador solo visita `www.tiktok.com/v2/auth/authorize/` al conectar.

**Project Type**: aplicación web, con backend y consola SPA. No toca el agent-service.

**Performance Goals**:
- menos de 5 s para Resumen y Contenido sin caché (SC-002), y menos de 2 s con caché;
- unas 3 llamadas a TikTok por lectura (perfil y 2 páginas de 20 vídeos), lejos del límite de 600 por
  minuto de cada ruta.

**Constraints**:
- **Secretos solo en el servidor**: el secreto de la app y los permisos de la cuenta nunca van en una
  URL hacia el navegador, en una respuesta ni en un registro (FR-003, SC-004). La clave de cliente sí
  sale en la URL de autorización, porque OAuth lo exige.
- **Solo lectura** (FR-017): los cinco destinos de `EndpointTiktok`; nada de publicar ni de mensajes.
- **No se inventa ninguna cifra**: un nulo no pasa a ser 0 y un día sin foto no se rellena.
- **`DOMINIO` y el Caddyfile no cambian**: la vuelta ya cae fuera del `basic_auth`.
- **La migración es aditiva** y se aplica después de un respaldo. **No se despliega el día de un
  evento.**
- **Reglas 40+** en la consola: letra mínima de 14 px y controles de 40/44 px.
- **Git lo hace Andy**: ninguna tarea hace commits, ramas ni PR.

**Scale/Scope**:
- 1 cuenta de TikTok, 1 foto al día y unos 40 vídeos por foto (unas 15 000 filas al año);
- 4 tablas, 6 rutas (5 de admin y 1 pública), 2 puertos, 1 tarea programada y 3 acciones de auditoría;
- en la consola, 1 grupo del selector, 3 componentes nuevos y un cambio en `linea.ts`.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

Rige la constitución 1.0.1.

| Principio | Antes del diseño | Después del diseño |
|---|---|---|
| **I. Consentimiento previo** | No aplica: no se envía ningún mensaje | Igual |
| **II. Baja irreversible** | No aplica | Igual |
| **III. Cero datos personales en el QR** | No aplica | Igual. `DOMINIO`, `TICKET_*` y los QR no se tocan |
| **IV. La puerta funciona sin internet** | No aplica | Igual |
| **V. El CRM es la fuente de verdad** | ✅ Lo de TikTok se muestra tal cual y lo que falta se marca (FR-008, FR-015) | ✅ La evolución sale solo de las fotos guardadas; un día sin foto queda como hueco (R8, R10) |
| **VI. No romper producción** | ⚠️ Un puerto externo nuevo, una migración y una ruta pública nueva | ✅ `TiktokFalso` activo en `dev` y en pruebas (R5). V27 aditiva, tras respaldo y renumerada al fusionar (R12). Sin la app, arranca igual y TikTok sale «No disponible todavía» (FR-013). La ruta pública solo canjea con un `state` creado por el CRM (R2). Caddy, `DOMINIO` y `/api/intake` no se tocan |
| **VII. La IA propone, una persona decide** | ✅ No hay IA; nada se publica en TikTok (FR-002) | ✅ Solo permisos de lectura; la conexión la hace una persona desde la consola |
| **Stack** | ✅ Java, Spring y Angular, sin dependencias nuevas | ✅ AES-GCM del JDK, `RestClient`, `@Scheduled` (R4, R5, R6) |
| **UUIDv7, OpenAPI, auditoría y español** | ✅ | ✅ `redes_tiktok_conexion.id` es UUIDv7. Las 6 rutas se fusionan en `contracts/openapi-crm.yaml` en su tarea. 3 acciones `TIKTOK_*`. La vuelta es idempotente por el `state` de un solo uso; la foto, por cuenta y día |
| **Un dueño por paquete** | ✅ `redes/` y `crm-ui` son del frente de CRM (Andy). No se toca `whatsapp/` ni `agent-service/` | ✅ Fuera de `redes/`: `shared/audit/Acciones.java`, las páginas legales, `ngsw-config.json` y `shared/graficos/linea.ts` (CRM), y `deploy/compose.yaml` y `deploy/env.ejemplo` (solo variables vacías) |
| **Pruebas antes de publicar** | ✅ | ✅ `./mvnw verify`, `ng test` y Maestro, en [quickstart.md §2](quickstart.md#2-pruebas-automáticas) |

**Resultado**: pasa, sin violaciones. Para implementar y desplegar quedan estas condiciones:

1. **El sondeo (fase 1 de tasks.md) va antes** de escribir el código que interpreta respuestas de
   TikTok. Si V5 dice que el Sandbox no da datos reales, el dueño decide (research R11).
2. **Respaldo de la base antes de desplegar la migración.**
3. **Renumerar V27 justo antes del PR**, contra `main`, la 005, la 008 y `new-chatbot`.
4. **Al fusionar con la 008**, ampliar su `SoloLecturaMetaTest` para permitir `ClienteTiktok`, y juntar
   los tres grupos del selector en `redes-page.ts` (R1, R10).
5. **El modo por defecto es `apagado`** (decisión del 13/10): `fake` solo lo ponen `application-dev.yaml`
   y el perfil de pruebas, así que producción nunca enseña la cuenta ficticia `@renaser_demo` por
   descuido. TikTok aparece en producción cuando el dueño pone `RENASER_REDES_TIKTOK_MODO=tiktok`.
6. **El dueño pone en el `.env` de la instancia** las variables `RENASER_REDES_TIKTOK_*`. Son secretos:
   nunca van al repositorio ni al chat. La clave de cifrado se genera en la propia instancia.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/007-redes-tiktok/
├── spec.md                    # Especificación, con las entrevistas del 12/10 y del 13/10
├── plan.md                    # Este archivo
├── research.md                # Fase 0: R0–R14 y las fuentes oficiales de TikTok (F1–F13)
├── data-model.md              # Fase 1: las 4 tablas, los tipos y la configuración
├── quickstart.md              # Fase 1: el sondeo con read -rs, las pruebas y la validación
├── contracts/
│   └── redes-tiktok-api.yaml  # 5 rutas de admin + la vuelta pública → contracts/openapi-crm.yaml
├── checklists/
│   └── requirements.md        # Calidad de la especificación
└── tasks.md                   # Fase 2
```

### Source Code (repository root)

```text
src/main/java/com/renaser/crm/renaser_crm/
├── redes/                                       # el módulo de la 006 (R1)
│   ├── TiktokProperties.java                    # renaser.redes.tiktok.* (data-model §7)
│   ├── dominio/
│   │   ├── TiktokConexion.java, TiktokConexionRepository.java
│   │   ├── TiktokVideo.java, TiktokVideoRepository.java
│   │   ├── TiktokFotoCuenta.java, TiktokFotoCuentaRepository.java
│   │   └── TiktokFotoVideo.java, TiktokFotoVideoRepository.java
│   ├── aplicacion/
│   │   ├── AutorizacionTiktok.java              # puerto: URL, canjear, renovar y retirar
│   │   ├── LectorTiktok.java                    # puerto: perfil y una página de vídeos
│   │   ├── TiposTiktok.java                     # PerfilTiktok, VideoTiktok, PaginaVideos, TokensTiktok
│   │   ├── FalloTiktok.java                     # SinApp, SinConexion, Reconectar, NoDisponible, LimiteDeLlamadas
│   │   ├── CifradoDeTokens.java                 # AES-256-GCM (R4)
│   │   ├── EstadosDeVuelta.java                 # el state de un solo uso (R2)
│   │   ├── ConexionesTiktok.java                # conectar, desconectar, permiso vigente, renovar (R3)
│   │   ├── FotoDiariaTiktok.java                # el @Scheduled y la foto (R6)
│   │   ├── CacheTiktok.java                     # 10 min y copia desde la última foto (R7)
│   │   └── ResumenesTiktok.java                 # Resumen y Contenido (R8)
│   ├── infraestructura/
│   │   ├── EndpointTiktok.java                  # los cinco destinos (R1)
│   │   ├── ClienteTiktok.java                   # la única clase con HTTP hacia TikTok
│   │   ├── TiktokApi.java                       # los dos puertos sobre ClienteTiktok
│   │   ├── TiktokFalso.java                     # dev y pruebas
│   │   └── TiktokConfig.java                    # elige por renaser.redes.tiktok.modo
│   └── web/
│       ├── TiktokAdminController.java           # /api/admin/redes/tiktok/*
│       ├── TiktokVueltaController.java          # GET /api/redes/tiktok/callback (pública)
│       └── ManejadorRedes.java                  # + FalloTiktok
└── shared/audit/Acciones.java                   # + TIKTOK_CONECTADA, TIKTOK_DESCONECTADA, TIKTOK_RECONECTAR

src/main/resources/
├── db/migration/V33__redes_tiktok.sql           # provisional (R12)
├── application.yaml                             # + renaser.redes.tiktok.* (modo apagado por defecto)
└── application-dev.yaml                         # + renaser.redes.tiktok.modo: fake
src/test/resources/application-test.yaml         # + modo fake y foto-cron "-"

deploy/compose.yaml, deploy/env.ejemplo          # + RENASER_REDES_TIKTOK_* (sin valores)

src/test/java/com/renaser/crm/renaser_crm/redes/
    TiktokPropertiesTest, MigracionTiktokIT, CifradoDeTokensTest, ClienteTiktokTest,
    SoloLecturaTiktokTest, TiktokFalsoTest, TiktokConfigTest, EstadosDeVueltaTest,
    ConexionesTiktokIT, TiktokVueltaIT, TiktokConexionIT, FotoDiariaTiktokIT, CacheTiktokTest,
    ResumenesTiktokTest, TiktokResumenIT, TiktokVideosIT, SinSecretosTiktokIT

crm-ui/
├── ngsw-config.json                             # navigationUrls sin /api/** ni /webhooks/** (R2)
└── src/app/
    ├── core/redes/tiktok-api.ts                 # HttpClient + firstValueFrom, con sus tipos
    ├── shared/graficos/linea.ts                 # + huecos por fecha y eje que no empieza en cero (R10)
    ├── features/legal/privacidad-page.ts, terminos-page.ts, eliminacion-datos-page.ts   # + TikTok (R13)
    └── features/redes/
        ├── redes-page.ts                        # + grupo «TikTok» (valor tt), vuelta y Desconectar
        ├── conexion-tiktok.ts                   # Conectar / Reconectar TikTok y avisos
        ├── resumen-tiktok.ts, resumen-tiktok-datos.ts
        ├── contenido-tiktok.ts
        └── *.spec.ts

e2e/maestro/11-redes-tiktok.yaml                 # nuevo, con el falso
contracts/openapi-crm.yaml                       # se amplía en la misma tarea que cada ruta
```

**Structure Decision**:
- **El backend** sigue en el módulo `redes` y sus capas, con el prefijo `Tiktok` (R1). Fuera solo
  toca `Acciones.java`.
- **La consola** sigue la convención de la 006/008: la página y las vistas en `features/redes/`, la
  API en `core/redes/` y lo reutilizable en `shared/`.
- **La infraestructura**: Caddy no cambia; `compose.yaml` y `env.ejemplo` ganan las variables vacías,
  y los valores los pone el dueño en la instancia.

## Preguntas abiertas para el dueño

1. **¿El Sandbox da los datos reales?** Lo responde el sondeo (V5). Si no, ¿se pide la revisión de
   TikTok (con el riesgo de «uso privado o personal», research R11) o se para la 007?
2. **¿`video.list` aparece con solo Login Kit?** (V1). La documentación lo pone bajo «Display API»;
   en el portal no hay ese producto. Si no aparece, Contenido no es posible.
3. **¿Cuánto se guardan las fotos tras desconectar?** El diseño las conserva (son cifras de la cuenta
   propia). Si el dueño prefiere borrarlas al desconectar, es una tarea más.
4. **¿A qué hora la foto diaria?** El diseño dice 06:00 de Lima, con reintentos cada hora.

## Complexity Tracking

No hay violaciones de la constitución que justificar.
