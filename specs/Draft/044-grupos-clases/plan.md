# Plan: G1 a G9 · Grupos, clases y testimonios (spec 044)

Estado: borrador. Implementación solo tras `/harness ready` y la confirmación del controlador. Cada decisión de negocio que falta está en
`spec.md`, «Preguntas para aclarar» (Q-G…); aquí se asume la opción **recomendada** y se dice dónde cambiaría si Ricardo o Kelin eligen otra.
**G10 a G14 están fuera** (spec, «Fuera de alcance»): este plan no agrega ningún conector no oficial.

Siglas de carpeta (igual que la 043): `bot/` = `conversation-service/src/renaser_conversacion/`, `crm/` =
`src/main/java/com/renaser/crm/renaser_crm/`, `ui/` = `crm-ui/src/app/`, `agente/` = `agent-service/src/event_agent/`.
Convención: `docs/21-convenciones-de-carpetas.md` (CRM por módulo y capa `dominio / aplicacion / infraestructura / web`; bot `dominio /
infraestructura / api / workers`; consola `core/` y `features/<pantalla>/`; ningún archivo nuevo pasa de ~800 líneas).

## 1. Principios de diseño (SOLID y código limpio)

1. **Decidir con funciones puras, ejecutar con adaptadores.** `PlanDePublicacion`, `ReconocedorDePermiso`, `verificar_cita`,
   `ValidadorDeLeccion`, `ReglaDeConectores` y `Variantes` no tocan reloj, red ni base: reciben datos y devuelven una decisión.
2. **Reutilizar antes de crear.** Lo nuevo se cuelga de lo que existe (sección 2). Donde dos casos comparten un mecanismo se **extrae**, no
   se copia: el «paso con respaldo» de la bienvenida (D-02) y el cálculo de niveles de las alertas (D-03).
3. **Un cambio = una razón** (S): programar, entregar, recordar, marcar, reconocer un permiso, guardar y listar son piezas distintas.
4. **Abierto a extender, cerrado a modificar** (O): el tipo de contenido de un paso (texto, imagen, audio, video, PDF) es una estrategia
   (`ContenidoDelPaso`); el reconocimiento de permiso es una tabla de frases; la lista de conectores prohibidos es un dato.
5. **Dependencias hacia abstracciones** (D): la entrega de testimonios habla con `EntregaCRM`; el publicador con `CanalDeEntrega`; los
   grupos oficiales con el puerto `GruposOficiales`; la transcripción con `MotorTranscripcion` (ya existe). Todo con su falso.
6. **Interfaces pequeñas** (I): `GruposOficiales` expone solo `crear`, `invitar` y `enviar`; `PasoDeAgenda` expone `contenido`, `respaldo`
   y `momento`; el agente en modo resumen recibe un hecho, no la base.
7. **Un solo punto de verdad**: el hash de variante (`elegir_variante`), la lista de vías de canal, el inventario de mensajes automáticos
   (`contracts/mensajes-automaticos.json`), las frases de permiso, los tiempos de las alertas.
8. **Lo nuevo nace apagado y se prueba también apagado** (FR-41, FR-42). **Sin clave de pago, sin número real, sin datos personales al
   modelo** (FR-43): se prueban como propiedades.
9. **Método (skill `ub-mode`): cada tarea empieza por su prueba que falla**, se ve fallar por la razón esperada, y solo entonces se escribe
   el cambio mínimo; después se limpia (causa raíz, una decisión en un solo lugar, idempotencia, validar donde entra). Si una prueba honesta no
   es práctica, no se escribe una mala: se anota el porqué y se cubre con la E2E.

### Piezas nuevas y por qué no se mezclan (tabla SOLID)

| Pieza | Capa | Responsabilidad única | Principio | Por qué no va dentro de otra |
|---|---|---|---|---|
| `crm/grupos/aplicacion/GestionPublicaciones` + `PublicacionDeGrupo` (registro) | CRM grupos | CRUD del calendario con revisión e idempotencia, validaciones del FR-01 | S | `GestionGrupos` (013) administra el **catálogo**; el calendario es otra cosa con otro ciclo de vida |
| `crm/grupos/dominio/EstadoDePublicacion` | CRM grupos | Transiciones válidas (PROGRAMADA → ENTREGADA → PUBLICADA, CANCELADA, SIN_ADMIN, FALLIDA) | S, L | Una máquina de estados pura, probada por tabla |
| `crm/grupos/aplicacion/AdministradoresDeGrupo` | CRM grupos | Administradora y segundo administrador, teléfono normalizado | S | Reutiliza `TelefonoNormalizador`; no toca el catálogo |
| `crm/grupos/aplicacion/PublicacionesVencidas`, `RegistrarEstadoDePublicacion` | CRM grupos | Lo vencido para el bot y el estado que el bot informa (idempotente) | S, I | Dos casos de uso: lectura para el worker y escritura de su avance |
| `crm/grupos/web/PublicacionesAdminController`, `crm/conversationclient/web/IntegracionGruposController` | CRM web | Ruta de consola y ruta de integración, cada una con su permiso | S | Credencial de consola ≠ credencial del bot |
| `bot/dominio/publicador_asistido.py` (`PlanDePublicacion`, `niveles`) | bot dominio | A quién y cuándo en cada nivel (1 entrega, 2 a +30 min, 3 a +60 min). Pura | S, D | Reutiliza `Responsable`, `en_silencio` y `_decidir` de `escalamiento.py` **sin modificarlos** (los importa) |
| `bot/workers/publicador.py` | bot workers | Una vuelta: pide lo vencido, reclama, arma y encola por la política común. Solo orquesta | S | Mismo esqueleto que `Alertas`; no decide nada |
| `bot/infraestructura/crm_grupos.py` | bot infra | Cliente HTTP del CRM para lo vencido y el estado | D | Igual que `crm_material.py` y `crm_agenda.py` |
| `bot/dominio/boton_publicado.py` | bot dominio | Reconoce `gpub:ver:<id>` / `gpub:ok:<id>` o «publicado»/«listo» y devuelve la orden | S, O | Una tabla de frases; el cuarto del equipo no procesa turnos, esto es **un gancho previo** al encolado de turnos |
| `bot/dominio/grupos_oficiales.py` (`GruposOficiales`, `GruposFalso`, `ReglasDeGrupo`) | bot dominio | Puerto y reglas de la Groups API (≤ 8, sin botones, consentimiento) | D, I, L | El adaptador real **no se escribe**; el falso cumple el mismo contrato |
| `bot/dominio/conectores.py` (`VIAS_PERMITIDAS`, `PROHIBIDOS`) + `tests/arquitectura/test_sin_conectores_no_oficiales.py` | bot dominio / prueba | La lista cerrada y la regla de G3 | S, O | Un dato en un solo lugar; la prueba la lee |
| `crm/leccion/dominio/Leccion` y `ValidadorDeLeccion` | CRM lección | Reglas de FR-18 (pregunta obligatoria, tipos de pieza, orden) | S | Puras; no conocen la agenda |
| `crm/leccion/aplicacion/GestionLecciones` | CRM lección | CRUD con revisión; interruptor de campaña | S | Un dueño |
| `crm/scheduling/application/EnvioDePasoConRespaldo` (**extraído** de `EnvioBienvenida`) | CRM scheduling | «Libre con ventana abierta; plantilla de respaldo con la cerrada; reintentos acotados» | S, O, DRY | Hoy vive dentro de `EnvioBienvenida.java:67-168`; se extrae para que la bienvenida **y** la lección lo usen sin copiar |
| `crm/scheduling/application/EnvioBienvenida` (**ampliar, no reescribir**) | CRM scheduling | Sigue siendo la bienvenida; delega en `EnvioDePasoConRespaldo` | O | Su comportamiento no cambia (prueba de caracterización primero) |
| `crm/scheduling/application/EnvioLeccion`, `AgendaLecciones` | CRM scheduling | Enviar una lección y programar una fila `leccion:<n>` por inscripción confirmada | S | Mismo patrón que `AgendaBienvenida`; prefijo propio |
| `crm/leccion/aplicacion/EntregarLeccionesPendientes` | CRM lección | Entrega como mensaje libre las lecciones de audio que esperaban respuesta | S | Un caso de uso disparado por la ruta de integración |
| `bot/dominio/proposito.py` | bot dominio | Los propósitos cerrados de un envío y cómo se lee «a qué responde esta persona» | S, O | Evita adivinar por el texto (D-05) |
| `bot/dominio/testimonio.py` (`MaquinaDeTestimonio`) | bot dominio | Estados resumen → permiso → video; qué sigue ante cada entrada. Pura | S | La IA no decide el permiso (D-06) |
| `bot/dominio/permiso_testimonio.py` (`ReconocedorDePermiso`) | bot dominio | Texto o botón → `CON_NOMBRE`, `ANONIMO`, `SIN_PERMISO` o «dudoso» | S, O | Una tabla de frases cerrada; un «sí» a secas es dudoso |
| `bot/dominio/cita_verificada.py` (`verificar_cita`) | bot dominio | Comprueba que lo que va entre « » es subcadena normalizada de lo dicho | S | Es la defensa contra la cita inventada (D-07); reutiliza `normalizar` de `agente/agents/conversacion/guards.py:16` por espejo en el bot |
| `bot/infraestructura/testimonios.py`, `bot/workers/testimonios.py` | bot infra/workers | SQL de pedidos y entrega recuperable al CRM; subida del video | S, D | Extiende `EntregaCRM` (`workers/atribuciones.py:34`) como `Experimentos` |
| `bot/infraestructura/medios.py` (**ampliar**) | bot infra | Descargar un **video** de testimonio por `media_id` (≤ 16 MB) cuando hay un pedido abierto, y subirlo al CRM | O | Reutiliza `CanalMedios`, validación y límites; no reescribe el descargador |
| `agente/agents/conversacion/` (**ampliar**: modo `resumen_clase` y `proponer_testimonio`) | agente | Redactar la respuesta personal con cita; proponer el testimonio | O | La 041 sigue igual; el modo es un campo más del `PeticionAgente` |
| `crm/testimonios/aplicacion/GestionTestimonios`, `ConsultarBanco` | CRM testimonios | Registrar, otorgar, revocar y listar con filtros; sin teléfono | S | Módulo propio, dueño del dato |
| `crm/testimonios/infraestructura/TestimoniosJdbc`, `crm/testimonios/web/*Controller` | CRM | SQL y rutas (consola e integración) | S | Patrón de `material/` |
| `ui/features/grupos/calendario-grupos.ts`, `ui/features/lecciones/lecciones-campana.ts`, `ui/features/testimonios/banco-testimonios.ts` | consola | Una pantalla por tarea de la persona | S | Se incrustan con una línea; no crecen `campanas-evento.ts` ni `marca-detalle.ts` |
| `crm/shared/Variantes` y `bot/dominio/variantes.py` | CRM / bot | **Una** elección estable por persona, con el mismo algoritmo | DRY, S | Hoy solo existe en el bot (`experimento.py:14`); el CRM necesita la suya para la bienvenida y la lección, con una prueba de **paridad** |
| `contracts/mensajes-automaticos.json` + prueba de inventario | contratos | Lista de cada mensaje automático y su política de variantes (FR-36) | S, O | Un solo lugar |

## 2. Qué se reutiliza (con archivo:línea) y qué se amplía

| Necesidad | Se reutiliza | Se amplía o se agrega |
|---|---|---|
| Catálogo de grupos (G1, G2, G4) | `crm/grupos/GrupoWhatsapp.java`, `GestionGrupos`, `GruposAdminController`; `V39__grupos_whatsapp.sql:10,29,31`; `ui/features/settings/grupos-whatsapp.ts`; feed `GRUPOS` `bot/dominio/contratos.py:664` | Tabla `grupo_whatsapp_admin` y pantalla «Administradoras» dentro de la ficha del grupo |
| Campaña, playbook, fechas del evento (G1, G5) | `V69__variables_playbooks.sql` (`campana.playbook`), `crm/campanas/aplicacion/AltaCampana.java`, `GestionCampanas.java` (copiar) | Copiar el calendario y las lecciones al crear desde un playbook; offsets relativos |
| Agenda con ventana y respaldo (G5, G6) | `crm/scheduling/application/EnvioBienvenida.java:67,116,168`, `AgendaBienvenida.java:43,75`, `EnvioEjecutor.java:167`, `EnvioWorker.java`, `V1__schema.sql:258` (`envio_programado`), `MedioPorEnlace.java:14-17` (`AUDIO`) | Extraer `EnvioDePasoConRespaldo`; prefijo `leccion:`; tipo audio; pregunta; pendiente por respuesta |
| Editor por pasos (G5) | `ui/features/bienvenida/bienvenida-editor.ts` y `core/bienvenida/*` | Editor de lecciones que **reutiliza sus piezas** (subir archivo, vista previa, elegir plantilla) |
| Biblioteca de material (G1, G2, G5) | `crm/material/*` (`Material.java`, `EnlaceDeMaterial.java`), `bot/infraestructura/crm_material.py:27`, `bot/dominio/material.py:104` | Elegir una pieza de la biblioteca en una publicación o lección |
| Avisos al equipo con tiempos (G2) | `bot/dominio/escalamiento.py:37,63,95,105`, `bot/workers/alertas.py:29-155`, `bot/dominio/conversacion_equipo.py:12`, `bot/infraestructura/responsables.py:72`, `crm/escalamiento/*`, `meta/plantillas/alerta_pase_sin_atender.json` | Niveles con minutos propios (30 y 60), destinatarios (administradora, segundo, jefe), gancho del botón |
| Emisión por la política común (G2, G5, G7) | `bot/dominio/seguimiento_recorrido.py:410,444` (`emitir`, `encolar`) | Ninguna: se llama tal cual |
| Variantes (G9) | `bot/dominio/experimento.py:14` (`elegir_variante`), `contrato_flujos.py:55-69`, `flujos_recorrido.py:452`, `seguimiento_recorrido.py:330`, `crm/recorridos/ValidadorFlujos.java:181-190` | Bienvenida (V46), lecciones, publicaciones, textos fijos del bot; inventario y prueba |
| Transcripción de audio (G6) | `bot/infraestructura/transcripcion.py` (puerto y falso), `bot/infraestructura/medios.py:33-34,338,385`, `bot/settings.py:75-81,164-178`, `011_presupuesto_ia.sql` | **Nada nuevo**: queda apagada; solo el mensaje cuando está apagada y hay pedido abierto |
| Agente con IA (G6, G7) | `agente/api/routes.py:227`, `agente/agents/conversacion/{graph,guards,prompts,schemas}.py`, `bot/dominio/agente_contexto.py:410`, `agente_herramientas.py:107`, `agente_salida.py:11` | Modo `resumen_clase`, herramienta `proponer_testimonio`, guarda de cita |
| Entrega bot → CRM sin pérdida (G2, G7) | `bot/workers/atribuciones.py:34` (`EntregaCRM`), `bot/workers/experimentos.py:38` | Dos entregas más: estado de publicación y testimonio |
| Capturas y medios privados (G8) | `bot/infraestructura/medios.py:306` (`AlmacenMediosPrivado`), `CapturasDePago` (042), `captura_retencion_dias` (`settings.py:125`) | El video **no** se queda en el bot: se sube al almacén del CRM; retención propia |
| Almacén y enlaces firmados (G8) | `crm/campanas/bienvenida/EnlacesFirmados.java`, `ArchivosBienvenidaController.java`, `crm/shared/ArchivosPermitidos.java` | Clave `testimonios/<marca>/…`; tope de 16 MB; enlace firmado de 15 min |
| Marca y programa (G8) | `crm/marcas/*`, `crm/clientes/*` (`cliente_marca`, V70), `ui/features/marcas/marca-detalle.ts` | Interruptor `pedir_testimonios` en la marca |
| Plantillas (G2, G5, G6) | `crm/whatsapp/plantillas/*`, `meta/plantillas/*.json`, `meta/plantillas/README.md`, `contracts/templates.md`, `bot/workers/plantillas.py` | 6 archivos JSON nuevos (sección 6) |
| Navegación y rutas | `ui/app.routes.ts:114-119` (coach), `ui/core/navegacion/navegacion.ts:90` | Entrada «Testimonios» y la sección en la campaña |
| Prueba de pantalla | `e2e/playwright/tests/coach.spec.ts`, `consola.ts`, `pila-grupos.py`, `correr-grupos.sh`, `.arnes/chequear-playwright.sh` | `grupos-clases.spec.ts` (sección 9) |

## 3. Migraciones exactas (verificar antes del PR)

Bot: `origin/main` llega a `034_alta_desde_el_portal_ex.sql`; esta rama a `040_coach.sql` → **`041_grupos_clases.sql`**.
CRM: V74 es de la 043 → **`V75__grupos_clases_testimonios.sql`**.
Repetir `git fetch -q origin && git ls-tree --name-only origin/main conversation-service/migrations/ src/main/resources/db/migration/` al abrir
el PR (hoy `origin/main` llega a V65: el número se confirma al integrar las ramas 037 a 043). Todas son **solo aditivas**.

### Bot · `conversation-service/migrations/041_grupos_clases.sql`

```sql
-- Grupos, clases y testimonios (spec 044, G2, G6 a G8). Solo agrega: sin filas, el bot se comporta como antes.
-- Nace apagado (CONVERSATION_PUBLICADOR_MODO, CONVERSATION_TESTIMONIOS_MODO).

-- D-05 · para qué fue cada envío: así el bot sabe a qué responde la persona (no se adivina por el texto)
ALTER TABLE envio ADD COLUMN proposito text
 CHECK (proposito IS NULL OR proposito IN ('LECCION','PEDIDO_RESUMEN','PEDIDO_PERMISO','PEDIDO_VIDEO','PUBLICACION_GRUPO'));
ALTER TABLE envio ADD COLUMN proposito_ref text CHECK (proposito_ref IS NULL OR char_length(proposito_ref) <= 64);
CREATE INDEX envio_proposito_idx ON envio (conversacion_id, created_at DESC) WHERE proposito IS NOT NULL;

-- G2 · cada nivel del publicador, una sola vez por (publicación, nivel). El texto de la publicación NO se guarda aquí.
CREATE TABLE aviso_publicacion_grupo (
 id uuid_v7 PRIMARY KEY, publicacion_id uuid NOT NULL,
 nivel smallint NOT NULL CHECK (nivel BETWEEN 1 AND 3),             -- 1 entrega, 2 recordatorio, 3 aviso al jefe
 estado text NOT NULL CHECK (estado IN ('PROGRAMADA','ENVIADA','OMITIDA','FALLIDA')),
 motivo text, destino text,                                         -- teléfono solo para no repetir destinatario
 envio_id uuid_v7, programada_para timestamptz NOT NULL, enviada_en timestamptz,
 UNIQUE (publicacion_id, nivel));
CREATE INDEX aviso_publicacion_pendiente_idx ON aviso_publicacion_grupo (programada_para) WHERE estado = 'PROGRAMADA';

-- G2 · el estado que el bot debe informar al CRM (entrega recuperable, como atribucion_campana)
CREATE TABLE estado_publicacion_envio (
 id uuid_v7 PRIMARY KEY, publicacion_id uuid NOT NULL,
 estado text NOT NULL CHECK (estado IN ('ENTREGADA','PUBLICADA','RECORDADA','AVISADA_JEFE','FALLIDA')),
 ocurrio_en timestamptz NOT NULL, entrega text NOT NULL DEFAULT 'PENDIENTE' CHECK (entrega IN ('PENDIENTE','ENVIADA','RECHAZADA')),
 intentos smallint NOT NULL DEFAULT 0, siguiente_en timestamptz NOT NULL DEFAULT now(),
 UNIQUE (publicacion_id, estado));

-- G6/G7 · el diálogo resumen → permiso → video de una persona. Un pedido abierto por (persona, referencia).
CREATE TABLE testimonio_pedido (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 campana_id uuid, referencia text NOT NULL CHECK (char_length(referencia) <= 64),   -- 'leccion:3', 'evento:<dia>'
 estado text NOT NULL DEFAULT 'RESUMEN_PEDIDO'
  CHECK (estado IN ('RESUMEN_PEDIDO','RESUMEN_RECIBIDO','PERMISO_PEDIDO','CON_PERMISO','VIDEO_PEDIDO','VIDEO_RECIBIDO','SIN_PERMISO','REVOCADO','VENCIDO')),
 permiso text CHECK (permiso IS NULL OR permiso IN ('CON_NOMBRE','ANONIMO','SIN_PERMISO')),
 permiso_evidencia jsonb,           -- {texto, hora, version_pregunta, via: 'boton'|'texto'}
 resumen text CHECK (resumen IS NULL OR char_length(resumen) <= 4000), resumen_via text CHECK (resumen_via IS NULL OR resumen_via IN ('TEXTO','AUDIO')),
 abierto_en timestamptz NOT NULL DEFAULT now(), actualizado_en timestamptz NOT NULL DEFAULT now(),
 revision bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
 FOREIGN KEY (conversacion_id, cuenta_id, ambito) REFERENCES conversacion (id, cuenta_id, ambito),
 UNIQUE (conversacion_id, referencia));
CREATE INDEX testimonio_pedido_abierto_idx ON testimonio_pedido (conversacion_id) WHERE estado NOT IN ('SIN_PERMISO','REVOCADO','VENCIDO','VIDEO_RECIBIDO');

-- G7/G8 · bandeja de salida al CRM del testimonio (permiso, resumen y video ya subido); se reintenta hasta 2xx
CREATE TABLE testimonio_entrega (
 id uuid_v7 PRIMARY KEY, pedido_id uuid_v7 NOT NULL REFERENCES testimonio_pedido (id),
 tipo text NOT NULL CHECK (tipo IN ('RESUMEN','PERMISO','VIDEO','REVOCACION')), carga jsonb NOT NULL,
 entrega text NOT NULL DEFAULT 'PENDIENTE' CHECK (entrega IN ('PENDIENTE','ENVIADA','RECHAZADA')),
 intentos smallint NOT NULL DEFAULT 0, siguiente_en timestamptz NOT NULL DEFAULT now(),
 UNIQUE (pedido_id, tipo));
```

### CRM · `src/main/resources/db/migration/V75__grupos_clases_testimonios.sql`

```sql
-- Grupos, clases y testimonios (spec 044, G1 a G9). Solo agrega. Todo nace apagado.

-- Interruptores (D-10): por campaña y por marca
ALTER TABLE campana ADD COLUMN publicador_asistido boolean NOT NULL DEFAULT false;
ALTER TABLE campana ADD COLUMN lecciones_activas boolean NOT NULL DEFAULT false;
ALTER TABLE marca   ADD COLUMN pedir_testimonios  boolean NOT NULL DEFAULT false;

-- G1/G2 · quién publica en cada grupo: una administradora y un segundo administrador
CREATE TABLE grupo_whatsapp_admin (
    id uuid PRIMARY KEY, grupo_id uuid NOT NULL REFERENCES grupo_whatsapp (id),
    puesto smallint NOT NULL CHECK (puesto IN (1, 2)),                    -- 1 administradora, 2 segundo administrador
    nombre text NOT NULL CHECK (char_length(nombre) BETWEEN 1 AND 80),
    telefono text NOT NULL CHECK (telefono ~ '^\+[1-9][0-9]{7,14}$'),    -- E.164, normalizado
    activo boolean NOT NULL DEFAULT true,
    CONSTRAINT uq_grupo_admin_puesto UNIQUE (grupo_id, puesto));

-- G1 · el calendario de publicaciones por campaña
CREATE TABLE publicacion_grupo (
    id uuid PRIMARY KEY, campana_id uuid NOT NULL REFERENCES campana (id), grupo_id uuid NOT NULL REFERENCES grupo_whatsapp (id),
    programada_para timestamp with time zone NOT NULL,
    tipo text NOT NULL CHECK (tipo IN ('TEXTO','IMAGEN','AUDIO')),
    redacciones text[] NOT NULL CHECK (cardinality(redacciones) BETWEEN 1 AND 3),   -- G9: de 1 a 3 redacciones, cada una ≤ 1024
    material_id uuid REFERENCES material (id),                           -- obligatorio en IMAGEN y AUDIO (CHECK abajo)
    estado text NOT NULL DEFAULT 'PROGRAMADA'
        CHECK (estado IN ('PROGRAMADA','ENTREGADA','PUBLICADA','CANCELADA','SIN_ADMIN','FALLIDA')),
    entregada_en timestamp with time zone, recordada_en timestamp with time zone,
    avisada_jefe_en timestamp with time zone, publicada_en timestamp with time zone, publicada_por text,
    creada_por text NOT NULL, revision bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
    CONSTRAINT ck_publicacion_material CHECK ((tipo = 'TEXTO') = (material_id IS NULL)));
CREATE INDEX ix_publicacion_vencida ON publicacion_grupo (estado, programada_para) WHERE estado = 'PROGRAMADA';
CREATE INDEX ix_publicacion_campana ON publicacion_grupo (campana_id, programada_para);

-- G1/FR-05 · el calendario que trae cada playbook, relativo a la fecha del evento (se copia con fechas reales)
CREATE TABLE plantilla_publicacion_grupo (
    id uuid PRIMARY KEY, campana_modelo_id uuid NOT NULL REFERENCES campana (id),   -- la campaña modelo del playbook
    dias_desde_evento integer NOT NULL CHECK (dias_desde_evento BETWEEN -30 AND 30), hora time NOT NULL,
    tipo text NOT NULL CHECK (tipo IN ('TEXTO','IMAGEN','AUDIO')), redacciones text[] NOT NULL CHECK (cardinality(redacciones) BETWEEN 1 AND 3));

-- G5/G6 · las lecciones de una campaña (y el pedido de resumen, que es un tipo de lección)
CREATE TABLE leccion (
    id uuid PRIMARY KEY, campana_id uuid NOT NULL REFERENCES campana (id),
    orden integer NOT NULL CHECK (orden BETWEEN 1 AND 30),
    dias_despues integer NOT NULL CHECK (dias_despues BETWEEN 0 AND 120), hora time NOT NULL,
    tipo text NOT NULL DEFAULT 'LECCION' CHECK (tipo IN ('LECCION','PEDIDO_RESUMEN')),
    titulo text NOT NULL CHECK (char_length(titulo) BETWEEN 1 AND 80),
    redacciones text[] NOT NULL CHECK (cardinality(redacciones) BETWEEN 1 AND 3),   -- G9
    pregunta text NOT NULL CHECK (char_length(pregunta) BETWEEN 3 AND 200 AND pregunta LIKE '%?'),   -- FR-18
    material_id uuid REFERENCES material (id),                                       -- audio, video, PDF o imagen; NULL = solo texto
    plantilla_respaldo text, activa boolean NOT NULL DEFAULT true,
    creada_en timestamp with time zone NOT NULL, revision bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
    CONSTRAINT uq_leccion_orden UNIQUE (campana_id, orden));

-- FR-21 · lecciones de audio que esperan a que la persona responda para entregarse como mensaje libre
CREATE TABLE leccion_pendiente (
    asistente_id uuid NOT NULL REFERENCES asistente (id), leccion_id uuid NOT NULL REFERENCES leccion (id),
    desde timestamp with time zone NOT NULL, entregada_en timestamp with time zone,
    PRIMARY KEY (asistente_id, leccion_id));

-- G8 · el banco de testimonios
CREATE TABLE testimonio (
    id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id), campana_id uuid REFERENCES campana (id),
    programa text CHECK (programa IS NULL OR char_length(programa) <= 120),
    asistente_id uuid REFERENCES asistente (id), conversacion_ref text,       -- id de la conversación del bot; sin teléfono
    nombre_publico text CHECK (nombre_publico IS NULL OR char_length(nombre_publico) <= 80),
    permiso text CHECK (permiso IS NULL OR permiso IN ('CON_NOMBRE','ANONIMO','SIN_PERMISO')),
    permiso_evidencia jsonb, permiso_en timestamp with time zone,
    estado text NOT NULL DEFAULT 'RESUMEN' CHECK (estado IN ('RESUMEN','CON_PERMISO','CON_ARCHIVO','PUBLICABLE','REVOCADO')),
    resumen text, archivo_clave text, archivo_mime text, archivo_bytes bigint CHECK (archivo_bytes IS NULL OR archivo_bytes <= 16777216),
    transcripcion text, transcripcion_origen text CHECK (transcripcion_origen IS NULL OR transcripcion_origen IN ('MANUAL','STT')),
    creado_en timestamp with time zone NOT NULL, actualizado_en timestamp with time zone NOT NULL,
    revoca_en timestamp with time zone, borrar_archivo_antes_de timestamp with time zone,
    revision bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
    CONSTRAINT ck_testimonio_nombre CHECK (permiso = 'CON_NOMBRE' OR nombre_publico IS NULL),   -- el anónimo nunca lleva nombre
    CONSTRAINT uq_testimonio_conversacion UNIQUE (conversacion_ref, campana_id));
CREATE INDEX ix_testimonio_banco ON testimonio (marca_id, permiso, estado);

-- G9 · la bienvenida admite de 1 a 3 redacciones del texto (la columna `texto` sigue siendo la primera: compatibilidad)
ALTER TABLE bienvenida_paso ADD COLUMN redacciones_extra text[] NOT NULL DEFAULT '{}' CHECK (cardinality(redacciones_extra) <= 2);
```

La agenda **no cambia de esquema**: las lecciones usan `envio_programado.plantilla = 'leccion:<orden>'` (como `bienvenida:<n>`) y la
clave única `(asistente_id, dia_evento_id, plantilla)` (V1:258) impide duplicarlas.

## 4. Rutas y contratos

Todo **aditivo** (FR-42): ningún campo ni ruta existente cambia. Se validan los 4 OpenAPI en `scripts/verificar.sh`.

### 4.1 CRM · consola (`contracts/openapi-crm.yaml`, tag `grupos-clases`)

| Ruta | Qué hace | Quién (el mismo esquema de la consola y de la 043) |
|---|---|---|
| `GET/POST /api/admin/campanas/{id}/publicaciones-grupo`, `PUT/DELETE /api/admin/publicaciones-grupo/{id}` | Calendario: listar por rango y grupo, crear, editar (revisión), cancelar | operador de la consola |
| `POST /api/admin/publicaciones-grupo/{id}/duplicar` | Duplicar a otra hora | operador de la consola |
| `PUT /api/admin/campanas/{id}/publicador` | Encender o apagar el publicador asistido (`{activo}`) | operador de la consola |
| `GET/PUT /api/admin/grupos-whatsapp/{id}/administradores` | Administradora y segundo administrador | operador de la consola |
| `GET/POST/PUT/DELETE /api/admin/campanas/{id}/lecciones` y `/lecciones/{leccionId}` | Lecciones (incluye `PEDIDO_RESUMEN`) | operador de la consola |
| `PUT /api/admin/campanas/{id}/lecciones/activas` | Interruptor de lecciones | operador de la consola |
| `GET /api/admin/testimonios` | Banco con filtros `marcaId`, `permiso`, `programa`, `campanaId`, `estado`; sin teléfono | operador de la consola (ver el filtro sin permiso: quien administra la marca) |
| `GET /api/admin/testimonios/{id}` y `/archivo` | Detalle y enlace firmado (15 min) | operador de la consola (ver el filtro sin permiso: quien administra la marca) |
| `PUT /api/admin/testimonios/{id}/transcripcion`, `POST /api/admin/testimonios/{id}/revocar` | Transcripción manual; revocar con borrado del archivo | quien administra la marca |
| `PUT /api/admin/marcas/{id}/testimonios` | Interruptor `pedir_testimonios` | quien administra la marca |
| `PUT /api/admin/marcas/{id}/publicador` | Minutos del recordatorio y del aviso (por defecto 30 y 60) | quien administra la marca |

### 4.2 CRM · integración con el bot (`contracts/openapi-chatbot-integration.yaml`)

| Ruta | Qué hace |
|---|---|
| `GET /api/integraciones/conversacion/v1/grupos/publicaciones/vencidas?hasta=` | Publicaciones `PROGRAMADA` o `ENTREGADA` con su administradora, redacción elegida, enlace firmado del archivo y minutos de la marca (credencial de servicio; el teléfono solo viaja aquí) |
| `POST /api/integraciones/conversacion/v1/grupos/publicaciones/{id}/estados` | El bot informa `ENTREGADA`, `PUBLICADA`, `RECORDADA`, `AVISADA_JEFE` o `FALLIDA`; idempotente por `(id, estado)` |
| `POST /api/integraciones/conversacion/v1/lecciones/pendientes/entregar` | El bot avisa que la persona respondió; el CRM entrega ya sus lecciones pendientes (FR-21) |
| `POST /api/integraciones/conversacion/v1/testimonios` | Entrega recuperable del bot: `RESUMEN`, `PERMISO` (con evidencia), `REVOCACION`; idempotente por `(conversacion, referencia, tipo)` |
| `PUT /api/integraciones/conversacion/v1/testimonios/{id}/archivo` | El bot sube el video (≤ 16 MB, `video/mp4` o `video/3gpp`); respuesta con la clave del almacén |
| `SolicitudEnvio` (campos **opcionales** nuevos) | `purpose` (`LECCION`, `PEDIDO_RESUMEN`, `PEDIDO_PERMISO`, `PEDIDO_VIDEO`, `PUBLICACION_GRUPO`) y `purpose_ref` (≤ 64): D-05 |
| `facts.testimonios` en la publicación `marca:<id>` | `{ "pedir": bool, "textos": {…} }`; sin teléfonos |

### 4.3 Bot (`contracts/openapi-conversation.yaml`)

Casi todo el bot es **worker** y no expone rutas nuevas. Se agrega solo `GET /v1/publicador/estado` (scope `chat:read`: cuántas publicaciones
vencidas, entregadas y sin marcar, sin teléfonos) para la prueba de pantalla y la salud. El bot sigue sin que la consola le hable.

### 4.4 Servicio de modelos (`contracts/openapi-agent.yaml`)

`POST /agent/conversacion/responder` suma, **opcionales**: `modo: "normal" | "resumen_clase"` y `resumen: {texto}`; la respuesta suma la
herramienta `proponer_testimonio` en la lista cerrada. Sin esos campos, el comportamiento es el de la 041.

## 5. Capas

### 5.1 Bot (Python)

- **Propósito del envío (D-05).** `dominio/proposito.py`: `PROPOSITOS`, `pedido_abierto(conn, conversacion)` (último envío con propósito sin
  respuesta posterior). `SeguimientoNoResponde.encolar` y `Cola` escriben `proposito` si la solicitud lo trae.
- **Publicador (G2).** `dominio/publicador_asistido.py` (pura): reutiliza `Responsable`, `en_silencio` y `_decidir` de `escalamiento.py` y
  agrega `niveles(entregada_en, minutos_recordatorio, minutos_jefe)`: nivel 1 al vencer, 2 a +30, 3 a +60; destinatarios: nivel 1 y 2 →
  administradora (y segundo administrador en el 2), nivel 3 → el `JEFE`. `workers/publicador.py`: `una_vez()` pide lo vencido
  (`infraestructura/crm_grupos.py`), reclama `(publicación, nivel)` (`aviso_publicacion_grupo`), arma y encola con `SeguimientoNoResponde.encolar`
  (`origen="EQUIPO"`, `proposito="PUBLICACION_GRUPO"`), informa el estado (`estado_publicacion_envio`). Modo `CONVERSATION_PUBLICADOR_MODO=apagado|falso|real`
  (por defecto `apagado`; `real` prohibido en `production` si `falso`, como `alertas_modo` en `settings.py:129`).
  `dominio/boton_publicado.py`: gancho en la **recepción** de un mensaje de una conversación `equipo` (`api/webhook.py:81` ya separa `interactive`):
  `gpub:ver:<id>` entrega el mensaje listo y «Publicado»; `gpub:ok:<id>` marca; el texto «publicado»/«listo» como respuesta al aviso marca igual.
- **Lecciones y pedidos (G5, G6).** No hay worker nuevo en el bot: la lección sale del CRM. El bot solo recibe, guarda el `proposito` y,
  cuando una persona con lección pendiente escribe, llama `POST …/lecciones/pendientes/entregar` (una vez por mensaje, idempotente).
- **Resumen y testimonio (G6, G7).** `dominio/testimonio.py` (`MaquinaDeTestimonio.siguiente(estado, entrada) -> Orden`), `permiso_testimonio.py`
  (tabla cerrada de frases; botón gana al texto), `cita_verificada.py`. Gancho en el turno **antes** del agente: si hay `pedido_abierto` de
  tipo resumen o permiso, la máquina decide; el agente solo redacta (modo `resumen_clase`) y su cita se verifica. Sin transcripción real y con
  pedido abierto, el audio recibe «por ahora cuéntamelo por escrito» y **no** se deriva (cambio mínimo en `medios.propuesta_por_medios`, `medios.py:360`).
  `workers/testimonios.py`: entrega recuperable (`EntregaCRM`, `workers/atribuciones.py:34`) del resumen, el permiso y la revocación; descarga el
  video por `media_id` con `medios.py` (límite propio de 16 MB solo en pedido de video) y lo sube al CRM; borra su copia.
- **Grupos oficiales (G4).** `dominio/grupos_oficiales.py`: puerto, `GruposFalso` y `ReglasDeGrupo` (≤ 8, sin interactivos, número `oficial`,
  invitación solo con consentimiento). `CONVERSATION_GRUPOS_API=apagado|falso|real`; `real` **lanza** `NoImplementado` hasta la Q-G1.
- **Sin conectores no oficiales (G3).** `dominio/conectores.py` (`VIAS_PERMITIDAS = ("meta","ycloud")`, `PROHIBIDOS`) y
  `tests/arquitectura/test_sin_conectores_no_oficiales.py`.
- **Variantes (G9).** `dominio/variantes.py` envuelve `elegir_variante` (no la reescribe); los textos fijos de `grupos.py`, el agradecimiento de
  «Publicado» y los pedidos pasan a listas de 2 a 3 redacciones con marcadores para los hechos.

### 5.2 CRM (Java)

- **grupos**: `PublicacionDeGrupo`, `EstadoDePublicacion`, `GestionPublicaciones`, `AdministradoresDeGrupo`, `PublicacionesVencidas`,
  `RegistrarEstadoDePublicacion`, `GruposJdbc` (amplía `GruposRepository`), controladores de consola e integración. Playbook: al crear una
  campaña desde uno, `CopiarCalendarioDePlaybook` convierte `plantilla_publicacion_grupo` a fechas reales (`campana` + fecha del evento).
- **leccion**: `Leccion`, `ValidadorDeLeccion`, `GestionLecciones`, `LeccionesJdbc`, `EntregarLeccionesPendientes`. `AgendaLecciones` (en
  `scheduling`) escucha `AsistenteConfirmado` (mismo hecho que `AgendaBienvenida.alConfirmar`, `:87`), programa `leccion:<orden>` por persona y
  solo si `campana.lecciones_activas`; el pedido automático de resumen del evento sale de `AgendaLecciones.alTerminarElEvento`.
- **scheduling**: **primero** una prueba de caracterización de `EnvioBienvenida` (libre, respaldo, sin respaldo, reintento, calendario);
  **después** se extrae `EnvioDePasoConRespaldo` y `EnvioBienvenida` delega; `EnvioEjecutor.java:167` suma una rama por prefijo `leccion:` hacia
  `EnvioLeccion`. El texto se elige con `Variantes` (paridad con el bot). La lección de audio con ventana cerrada envía la plantilla de aviso y
  crea la fila de `leccion_pendiente`.
- **testimonios**: `Testimonio`, `GestionTestimonios` (otorgar, revocar, transcribir), `ConsultarBanco` (filtros, sin teléfono; el filtro por
  defecto exige permiso), `TestimoniosJdbc`, controladores. El archivo va al almacén con clave `testimonios/<marca>/<id>` y se sirve con
  `EnlacesFirmados` (15 min). Revocar fija `borrar_archivo_antes_de = ahora + 7 días` y una tarea (ShedLock, como `TareaDeCupos`) lo borra.
- **recorridos/marcas**: `facts.testimonios` en la publicación de la marca (como `facts.escalamiento`, 042); `Variantes` en `crm/shared`.

### 5.3 Consola (Angular, `ui/`)

| Archivo | Qué hace |
|---|---|
| `features/grupos/calendario-grupos.ts` (+ spec) | Sección «Calendario de grupos» en la campaña: semana, crear/editar/mover/cancelar, estado por publicación, interruptor del publicador con aviso de qué grupos no tienen administradora |
| `features/grupos/administradoras-grupo.ts` (+ spec) | Administradora y segundo administrador dentro de la ficha del grupo (`grupos-whatsapp.ts`) |
| `features/lecciones/lecciones-campana.ts` (+ spec) | Editor de lecciones (reutiliza las piezas de `bienvenida-editor.ts`): orden, día y hora, pieza de la biblioteca, pregunta obligatoria, plantilla de respaldo, vista previa y simulación |
| `features/testimonios/banco-testimonios.ts` (+ spec) | Pantalla «Testimonios»: filtros (marca, permiso, programa, campaña, estado), tarjetas con video y transcripción editable, revocar; entrada en `navegacion.ts` y ruta `testimonios` en `app.routes.ts` |
| `features/marcas/testimonios-marca.ts` (+ spec) | Interruptor `pedir_testimonios` y minutos del publicador, como `alertas-marca.ts` |
| `core/grupos/publicaciones-api.ts`, `core/lecciones/lecciones-api.ts`, `core/testimonios/testimonios-api.ts` | Servicios con `Idempotency-Key` y revisión, sobre `core/api` generado desde `openapi-crm.yaml` |

Lenguaje llano, sin términos técnicos (regla de la 011/012). Accesibilidad: foco, etiquetas y contraste como el resto.

### 5.4 Servicio de modelos (`agente/`)

Solo lo necesario para G6 y G7: en `agents/conversacion/` el campo `modo`, el prompt de `resumen_clase` (cita ≤ 15 palabras entre « »), la
herramienta `proponer_testimonio` en la lista cerrada y en `guards.py` la comprobación de cita (si hay « », deben ser subcadena del resumen).
Evals con el juez falso. Nada de clave de pago en pruebas.

## 6. Plantillas de Meta nuevas (`meta/plantillas/*.json`, idioma `es`, categoría UTILITY, creadas por API)

Reglas del `README` de `meta/plantillas`: sin las palabras `código`, `acceso`, `verificación`, `PIN`; la variable no abre ni cierra el cuerpo;
pie ≤ 60 sin variables. Los nombres son los **valores por defecto**; la campaña guarda el que elijan (como las de agenda, 042). Aprobación de
Meta pendiente: sin ella, el paso queda `OMITIDA(plantilla_no_aprobada)` visible; **no** se manda texto libre fuera de la ventana.

| Plantilla | Variables | Botón | Texto sugerido |
|---|---|---|---|
| `grupo_publicar_aviso` (G2, nivel 1 con ventana cerrada) | `{{1}}` nombre · `{{2}}` grupo | respuesta rápida «Ver mensaje» (`gpub:ver:<id>`) | «Hola {{1}}, hoy toca publicar un mensaje en el grupo {{2}}. Toca el botón para recibirlo listo.» |
| `grupo_publicar_recordatorio` (G2, nivel 2) | `{{1}}` nombre · `{{2}}` grupo | respuesta rápida «Ya lo publiqué» (`gpub:ok:<id>`) | «Hola {{1}}, todavía no marcaste como publicado el mensaje del grupo {{2}}. Si ya lo publicaste, toca el botón.» |
| `grupo_publicar_sin_marcar` (G2, nivel 3, al jefe) | `{{1}}` nombre del jefe · `{{2}}` grupo · `{{3}}` hora · `{{4}}` administradora | ninguno | «{{1}}, en el grupo {{2}} no se marcó como publicado el mensaje de las {{3}}. Revisa con {{4}} cuando puedas.» |
| `leccion_aviso` (G5, respaldo de una lección de audio) | `{{1}}` nombre · `{{2}}` programa | respuesta rápida «Recibir clase» (`leccion:ver`) | «Hola {{1}}, tu siguiente clase de {{2}} ya está lista. Toca el botón para recibirla aquí.» |
| `leccion_respaldo_texto` (G5, respaldo genérico de una lección de texto, imagen, video o PDF; el equipo puede crear otras) | `{{1}}` nombre · `{{2}}` programa · `{{3}}` pregunta | ninguno | «Hola {{1}}, ya tienes disponible tu siguiente clase de {{2}}. Para continuar, respóndenos: {{3}} Gracias.» (cabecera opcional de imagen, video o documento) |
| `resumen_pedido` (G6, respaldo del pedido de resumen) | `{{1}}` nombre · `{{2}}` programa | ninguno | «Hola {{1}}, gracias por participar en {{2}}. ¿Qué fue lo que más te movió? Cuéntamelo en un audio o un mensaje.» |

`contracts/templates.md` suma las 6 filas. En `finalidad` entran solas como `TRAMITE` (`bot/workers/plantillas.py`); `leccion_respaldo_texto` y
`resumen_pedido` podrían ser reclasificadas como MARKETING por Meta: se registra y se explica en el PR si ocurre.

## 7. Configuración (todo apagado por defecto)

| Variable / dato | Por defecto | Qué enciende |
|---|---|---|
| `CONVERSATION_PUBLICADOR_MODO` | `apagado` (`falso` en ensayo) | El worker del publicador (G2) |
| `campana.publicador_asistido` | `false` | El publicador de esa campaña |
| `campana.lecciones_activas` | `false` | Las lecciones de esa campaña |
| `marca.pedir_testimonios` y `CONVERSATION_TESTIMONIOS_MODO` | `false` / `apagado` | El diálogo de permiso y video |
| `CONVERSATION_GRUPOS_API` | `apagado` | G4 (`falso` solo en ensayo; `real` no existe) |
| `CONVERSATION_STT_MODE` | `disabled` (ya existe) | **No se toca**: encenderla real exige el OK de Ricardo (Q-G6) |
| `AGENTE_CHAT_RESPALDO_CLAVE`, `AGENTES_AUTH` | sin valor | **Nunca** en pruebas |

## 8. Escenario E2E `grupos-clases` (`conversation-service/tools/probar_integracion_crm.py`)

Se agrega `probar_grupos_clases(salida)` y su despacho junto a `probar_coach` (`if sys.argv[1:] == ["grupos-clases"]:`, hoy en `:12331` para el
coach), con las constantes `AMBITO_044`, `TOKEN_044`, `TOKEN_CONSOLA_044`. Bot real (API en un hilo, canal falso, **transcriptor falso**, **modelo
falso**, `publicador_modo="falso"`) y CRM real (el JAR, sobre la base de ensayo **15435**; nunca 5433/5434/8080/4200) con los reglajes
`--renaser.agenda.envio-intervalo-ms=1000` y reloj controlado. Corre **dos veces**: evento **gratuito** y evento de **pago** (se confirma por
el CRM con Niubiz falso, spec 018).

| Caso | Qué hace y qué espera |
|---|---|
| **GC0** apagado | Interruptores apagados: no se programa nada, no sale nada, el bot responde como antes (FR-42); las suites de bienvenida y recordatorios siguen verdes |
| **GC1** (G1) | Crea 3 publicaciones para un grupo, las lista (3, en orden y con estado `PROGRAMADA`), mueve una, cancela otra; un grupo de otra marca se rechaza |
| **GC2** (G2) | Administradora con ventana abierta: a la hora recibe el mensaje y «Publicado»; toca el botón: `PUBLICADA`, no llegan avisos. Otra publicación (imagen) sin marcar: +30 min recordatorio, +60 min aviso a Kelin (`JEFE`), cada uno **una sola vez** aunque corra dos veces; ventana cerrada: plantilla y, al tocar «Ver mensaje», llega el **audio** |
| **GC3** (G3) | Corre la prueba de arquitectura y comprueba que un `pom.xml` de ensayo con un paquete no oficial la hace fallar |
| **GC4** (G4) | `GruposFalso`: grupo de 3, un mensaje automático (una vez); un grupo de 9 se rechaza; apagado no hace nada |
| **GC5** (G5) | Inscribe a A y B. A: lección 1 libre, responde, lección 2 **libre** (mensaje normal). B: no responde, lección 2 **plantilla**. Lección de audio con ventana cerrada: aviso y, al tocar «Recibir clase», entrega libre. Orden y una vez por persona |
| **GC6** (G6) | Pedido de resumen; A manda un **audio** (transcriptor falso «me ayudó a ordenar mis ventas»): el agente falso responde con una cita que **es subcadena**; una cita inventada es rechazada y sale la respuesta fija; modelo apagado: respuesta fija y resumen guardado |
| **GC7** (G7) | «Sí, con mi nombre» → `CON_NOMBRE` con evidencia y llegan las 3 preguntas; «sí» a secas → repregunta con botones; «no, gracias» → nada más; revocar oculta el testimonio |
| **GC8** (G8) | Con testimonios de RENASER (con permiso), de otra marca y uno sin permiso: la API del banco filtrada por RENASER devuelve **solo** los de RENASER con permiso, sin teléfono; sube el video (16 MB) y se descarga con el enlace firmado; alterado, 404 |
| **GC9** (G9) | 3 000 personas simuladas reparten 30 a 37 % por variante; dos del mismo flujo reciben textos distintos; la misma persona, el mismo; los hechos coinciden |
| **GC10** seguridad | Sin credencial de servicio: 401 en la integración; el token del bot no ve el banco completo; ningún teléfono ni secreto en columnas del esquema `crm` (usa `columnas_crm_con`, `:962`) |

## 9. Prueba de pantalla `e2e/playwright/tests/grupos-clases.spec.ts` (obligatoria por el I-002)

Modelada en `coach.spec.ts`. Pila de `pila-grupos.py`, ampliada con las variables de la 044 (publicador `falso`, testimonios `falso`, lecciones
habilitadas). Se corre con `E2E_SPECS=tests/grupos-clases.spec.ts e2e/playwright/correr-grupos.sh <carpeta>` y se registra con
`.arnes/chequear-playwright.sh e2e/playwright/tests/grupos-clases.spec.ts <registro>` (debe decir OK). Capturas en `E2E_CAPTURAS`.

Un solo `test` largo con pasos (`test.step`), evento **gratuito** y evento de **pago**:
1. `/eventos/:id/campanas`: abrir la campaña, la sección «Calendario de grupos»; ver el aviso «el grupo no tiene administradora»; cargar la
   administradora; programar **3 publicaciones** y verlas en la semana (G1).
2. Encender el publicador; avanzar el reloj de ensayo; el estado de una pasa a «Entregada» y, tras «Publicado» (webhook firmado del botón),
   a «Publicada»; otra queda «Sin marcar» y muestra «Recordada» y «Avisó a Kelin» (G2).
3. Sección «Lecciones»: crear 2 lecciones (una con audio de la biblioteca) y verificar que **sin pregunta no se guarda** (mensaje en llano);
   inscribir a una persona (webhook) y ver en la Bandeja la lección 1, su respuesta y la lección 2 libre; otra persona, lección 2 por plantilla (G5).
4. Bandeja: el audio de resumen (transcriptor falso) y la respuesta del agente con cita; «sí, con mi nombre» y las 3 preguntas (G6, G7).
5. `/testimonios`: con filtro **marca RENASER** se ven solo los testimonios con permiso; la tarjeta de otra marca no aparece; editar la
   transcripción; revocar y ver que desaparece (G8).
6. `/marcas/:id` pestaña de testimonios: interruptor y minutos (por defecto 30 y 60).
Cada paso toma captura; el test **falla** si aparece un teléfono en pantalla o en el DOM de las listas (FR-43).

## 10. Compatibilidad y despliegue

- Sin filas nuevas ni interruptores, nada cambia: se prueba con las suites existentes y GC0.
- El orden de despliegue es CRM primero (V75 y rutas), bot después (041 y workers apagados), consola al final. Nada se enciende en producción
  sin Ricardo; las plantillas se envían a Meta **antes** de encender el publicador, las lecciones o los pedidos.
- G3 corre en `scripts/verificar.sh`; G4 queda sin adaptador real.

## 11. Riesgos de implementación

| Riesgo | Plan |
|---|---|
| Extraer `EnvioDePasoConRespaldo` rompe la bienvenida | Prueba de caracterización **antes**; el comportamiento no cambia; E2E `bienvenida` del perfil sigue verde |
| El cuarto del equipo no procesa turnos y el botón se pierde | Gancho previo en la recepción; prueba de que un mensaje común del equipo **no** abre pase ni lo toma el bot (FR-15 de la 042) |
| Meta reclasifica plantillas | Se editan, no se borran; ver sección 6 |
| El video excede el tope del bot (10 MiB) | Límite propio de 16 MB solo en pedido de video; el audio conserva 60 s y 10 MiB |
| Paridad de variantes bot ↔ CRM | Prueba de paridad con vectores fijos en ambos lenguajes |
