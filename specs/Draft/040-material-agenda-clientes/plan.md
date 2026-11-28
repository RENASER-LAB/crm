# Plan: C6 · C7 · C8 · material, agenda y clientes (spec 040)

Base: rama `040-material-agenda-clientes`, desde `039-variables-playbooks-flujos`. Spec: `spec.md` (FR-01 a FR-54). Convención de
carpetas: `docs/21-convenciones-de-carpetas.md` (CRM por módulo y capa `dominio/aplicacion/infraestructura/web`; bot `dominio`/`workers`/
`api`/`infraestructura`; consola `features/` y `core/`). Un archivo de más de ~800 líneas no crece: `contratos.py` (>1000), `turnos.py`,
`contacto-ficha.ts` (568), `ContactosService`, `PublicacionesConversacion` reciben **piezas nuevas en archivos nuevos** y un cambio mínimo
de enganche.

## 1. Dónde vive cada dato y cómo llega

```
Consola ──► CRM ───────────────────────────────────────────────────► Bot
 Material   material (+ archivo en AlmacenDeArchivos)  ──feed marca:<id>.facts.material──► turno["marca"]
            GET integraciones/.../material/{id}/enlace  ◄── el bot pide el enlace firmado justo antes de enviar
 Agenda     agenda, tramos, bloqueos, cita, cita_aviso ──feed marca:<id>.facts.agendas (frases, nombre, id)──►
            GET horarios / POST citas / POST reagendar  ◄── el bot (lista de horarios, elegir, botón «Reagendar»)
            cita_aviso vencido ──POST /v1/envios (origen AGENDA, plantilla)──► cola, calendario y política del bot
 Clientes   cliente_marca (+ cliente_sync, la bandeja de salida) ──POST /v1/clientes/aplicar|reconciliar──► cliente_cuenta
            marca.mensaje_cliente ──feed marca:<id>.facts.mensaje_cliente──►
 Historial  ficha ──GET /api/admin/contactos/{id}/historial?marca= ──proxy──► GET /v1/historial?interlocutor&cuentas=
```

| Dato | Dueño | Tabla | Cómo llega al otro lado |
|---|---|---|---|
| Piezas de material | CRM | `material`, `biblioteca_ajuste` | publicación `marca:<id>` (`facts.material`, sin enlaces); enlace firmado a pedido |
| Agendas, horarios, citas, avisos | CRM | `agenda`, `agenda_tramo`, `agenda_bloqueo`, `cita`, `cita_aviso` | publicación (`facts.agendas`); rutas de integración; envíos al bot |
| Clientes | CRM (dueño) / Bot (copia de lectura) | `cliente_marca`, `cliente_sync` / `cliente_cuenta` | push idempotente por número de la marca |
| Texto para clientes | CRM | `marca.mensaje_cliente` (columna nueva) | publicación (`facts.mensaje_cliente`) |
| Historial | Bot (mensajes) | sin tabla nueva | `GET /v1/historial`, el CRM solo hace de proxy |

## 2. Migraciones exactas

Confirmado con `git fetch -q origin` y `git ls-tree origin/main conversation-service/migrations/`: `main` tiene el bot hasta 034 (en esta
rama: 035 de la 038 y 036 de la 039) y el CRM hasta V65 (V67/V68 en 037/038, V69 en 039). Siguientes: **CRM V70** y **bot 037**. Antes de
numerar se vuelve a mirar; el contenido no depende del número.

### CRM · `src/main/resources/db/migration/V70__material_agenda_clientes.sql` (H2 y Postgres: sin índices parciales ni `NULLS NOT DISTINCT`)
```sql
-- C6
CREATE TABLE material (
  id uuid PRIMARY KEY,
  marca_id uuid NOT NULL REFERENCES marca (id),
  tipo text NOT NULL CHECK (tipo IN ('IMAGEN','VIDEO','AUDIO','PDF','ENLACE')),
  nombre text NOT NULL CHECK (char_length(nombre) BETWEEN 1 AND 120),
  descripcion text CHECK (descripcion IS NULL OR char_length(descripcion) <= 300),
  palabras text ARRAY NOT NULL CHECK (cardinality(palabras) <= 20),
  archivo_clave text, archivo_nombre text, archivo_mime text, archivo_bytes bigint, enlace_url text,
  activo boolean NOT NULL DEFAULT true,
  creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL,
  CONSTRAINT ck_material_forma CHECK (
    (tipo = 'ENLACE' AND enlace_url IS NOT NULL AND archivo_clave IS NULL)
    OR (tipo <> 'ENLACE' AND archivo_clave IS NOT NULL AND enlace_url IS NULL))
);
CREATE INDEX material_marca_idx ON material (marca_id, activo);
CREATE TABLE biblioteca_ajuste (            -- una fila por marca; sin fila = los techos de WhatsApp
  marca_id uuid PRIMARY KEY REFERENCES marca (id),
  max_imagen_mb integer NOT NULL CHECK (max_imagen_mb BETWEEN 1 AND 5),
  max_audio_mb  integer NOT NULL CHECK (max_audio_mb  BETWEEN 1 AND 16),
  max_video_mb  integer NOT NULL CHECK (max_video_mb  BETWEEN 1 AND 16),
  max_pdf_mb    integer NOT NULL CHECK (max_pdf_mb    BETWEEN 1 AND 100),
  texto_envio text CHECK (texto_envio IS NULL OR char_length(texto_envio) <= 200),   -- la línea antes de enviar (FR-09)
  actualizada_en timestamp with time zone NOT NULL);
-- C8
ALTER TABLE marca ADD COLUMN mensaje_cliente text CHECK (mensaje_cliente IS NULL OR char_length(mensaje_cliente) <= 600);
CREATE TABLE cliente_marca (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  telefono_normalizado text NOT NULL,
  programa text NOT NULL CHECK (char_length(programa) BETWEEN 1 AND 120),
  comprado_en date, nota text CHECK (nota IS NULL OR char_length(nota) <= 200),
  origen text NOT NULL CHECK (origen IN ('MANUAL','IMPORTACION')),
  creado_por text NOT NULL,
  creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_cliente_marca UNIQUE (marca_id, telefono_normalizado, programa));
CREATE INDEX cliente_marca_telefono_idx ON cliente_marca (telefono_normalizado);
CREATE TABLE cliente_sync (                 -- bandeja de salida al bot; se reintenta hasta que el bot responde 2xx
  id uuid PRIMARY KEY, marca_id uuid NOT NULL, telefono_normalizado text NOT NULL, programa text NOT NULL,
  accion text NOT NULL CHECK (accion IN ('ALTA','BAJA')), comprado_en date,
  creada_en timestamp with time zone NOT NULL, intentos integer NOT NULL DEFAULT 0, enviada_en timestamp with time zone);
-- C7
CREATE TABLE agenda (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id), evento_id uuid,      -- sin FK: tabla de otro módulo
  nombre text NOT NULL CHECK (char_length(nombre) BETWEEN 1 AND 80),
  responsable text NOT NULL CHECK (char_length(responsable) BETWEEN 1 AND 80),
  duracion_min integer NOT NULL CHECK (duracion_min BETWEEN 5 AND 480),
  enlace_videollamada text CHECK (enlace_videollamada IS NULL OR char_length(enlace_videollamada) <= 500),
  cuenta_id uuid,                            -- número del bot (debe estar en cuenta_marca de la misma marca)
  zona text NOT NULL, anticipacion_horas integer NOT NULL CHECK (anticipacion_horas BETWEEN 0 AND 720),
  dias_adelante integer NOT NULL CHECK (dias_adelante BETWEEN 1 AND 90),
  aviso_largo_min integer NOT NULL, aviso_corto_min integer NOT NULL,                      -- 1440 y 60 por defecto de la aplicación
  texto_preparacion text CHECK (texto_preparacion IS NULL OR char_length(texto_preparacion) <= 1000),
  preparacion_min_antes integer,             -- NULL = justo después de confirmar
  frases text ARRAY NOT NULL CHECK (cardinality(frases) <= 20),
  plantillas text NOT NULL, textos text NOT NULL,   -- JSON con las cinco claves de FR-29 (lo valida Java)
  activa boolean NOT NULL DEFAULT false, archivada_en timestamp with time zone,
  creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL);
CREATE TABLE agenda_tramo (id uuid PRIMARY KEY, agenda_id uuid NOT NULL REFERENCES agenda (id),
  dia_semana smallint NOT NULL CHECK (dia_semana BETWEEN 1 AND 7), desde time NOT NULL, hasta time NOT NULL,
  CONSTRAINT ck_tramo_orden CHECK (hasta > desde));
CREATE TABLE agenda_bloqueo (id uuid PRIMARY KEY, agenda_id uuid NOT NULL REFERENCES agenda (id),
  desde timestamp with time zone NOT NULL, hasta timestamp with time zone NOT NULL, motivo text,
  CONSTRAINT ck_bloqueo_orden CHECK (hasta > desde));
CREATE TABLE cita (
  id uuid PRIMARY KEY, agenda_id uuid NOT NULL REFERENCES agenda (id),
  telefono_normalizado text NOT NULL, nombre text,
  inicio timestamp with time zone NOT NULL, fin timestamp with time zone NOT NULL,
  estado text NOT NULL CHECK (estado IN ('AGENDADA','ASISTIO','NO_ASISTIO','CANCELADA','REAGENDADA')),
  origen text NOT NULL CHECK (origen IN ('BOT','PANEL')),
  reagendada_de uuid REFERENCES cita (id),
  horario_clave text,                        -- «<agenda>|<inicio epoch>» solo mientras está AGENDADA; NULL no choca
  creada_por text, creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_cita_horario UNIQUE (horario_clave));      -- dos pedidos a la vez: uno gana (FR-18)
CREATE INDEX cita_agenda_inicio_idx ON cita (agenda_id, inicio);
CREATE INDEX cita_persona_idx ON cita (telefono_normalizado);
CREATE TABLE cita_aviso (
  id uuid PRIMARY KEY, cita_id uuid NOT NULL REFERENCES cita (id),
  tipo text NOT NULL CHECK (tipo IN ('CONFIRMACION','PREPARACION','RECORDATORIO_LARGO','RECORDATORIO_CORTO','REAGENDAR')),
  enviar_en timestamp with time zone NOT NULL,
  estado text NOT NULL CHECK (estado IN ('PENDIENTE','ENVIADO','OMITIDO','CANCELADO')),
  motivo text, intentos integer NOT NULL DEFAULT 0, enviado_en timestamp with time zone,
  CONSTRAINT uq_cita_aviso UNIQUE (cita_id, tipo));
CREATE INDEX cita_aviso_pendiente_idx ON cita_aviso (estado, enviar_en);
```
Solo agrega: no toca `marca` (salvo una columna nula), `cuenta_marca`, `oportunidad_etapa`, `envio_programado` ni nada cargado (AC-15, FR-48).
Una persona puede reagendar muchas veces: `uq_cita_aviso` es por cita, y la cita nueva tiene sus propios avisos. Pruebas de migración:
filas existentes intactas; `uq_cita_horario` rechaza el segundo `AGENDADA` del mismo horario y admite varios `NULL`; el CHECK de forma de
`material` rechaza un `ENLACE` con archivo.

### Bot · `conversation-service/migrations/037_clientes_por_numero.sql`
```sql
-- Copia de lectura de «quién es cliente» por número (spec 040, C8). La empuja el CRM; el bot nunca decide quién es cliente.
CREATE TABLE cliente_cuenta (
 ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, interlocutor text NOT NULL,
 programa text NOT NULL CHECK (char_length(programa) BETWEEN 1 AND 120), comprado_en date,
 saludado_en timestamptz,                    -- última vez que se le mandó el texto de cliente (una vez por ventana de 24 h)
 actualizado_en timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (cuenta_id, interlocutor, programa),
 FOREIGN KEY (cuenta_id, ambito) REFERENCES cuenta_canal(id, ambito));
CREATE INDEX cliente_cuenta_persona_idx ON cliente_cuenta (ambito, interlocutor);
```
Solo aditiva. Material y citas no necesitan tabla en el bot: lo que hace falta llega en la publicación y los ids de las filas de lista
(`material:<id>`, `cita:<agenda>:<inicio epoch>`) llevan el estado. Pruebas: `tests/integration/test_clientes_migracion.py` (aplica sobre 036,
llave foránea a `cuenta_canal`, índice).

## 3. CRM (Java) · `src/main/java/com/renaser/crm/renaser_crm/`

Tres módulos nuevos, cada uno con `package-info.java` (`@ApplicationModule`) y sus capas; ninguno importa las tripas de otro:
`material/`, `citas/` y `clientes/`. Necesitan de `marcas` solo «¿existe, está activa y cuáles son sus números?»: puerto nuevo
`shared/ports/ConsultaDeMarcas` (lo implementa `marcas`, que ya lee `cuenta_marca`). `ModulithTest` es la guarda.

### C6 · `material/`
| Capa | Archivo | Cambio |
|---|---|---|
| dominio | `dominio/Material.java`, `TipoDeMaterial.java` (tipo → mimes permitidos, techo en MB) | FR-01, FR-02 |
| dominio | `dominio/CoincidenciaDePalabras.java` | normaliza (sin tildes, minúsculas) y coincide por palabra completa; la comparte el espejo de pruebas con el bot (mismos casos de prueba en ambos lados) |
| aplicación | `aplicacion/GestionMaterial.java` | alta, edición, activar/desactivar, listar (FR-01 a FR-06); guarda primero el archivo (`AlmacenDeArchivos`, molde `LogoDeMarca`), clave `marcas/<marca>/material/<uuid>-<nombre>`; 409 `marca_archivada` |
| aplicación | `aplicacion/AjustesDeBiblioteca.java` | topes por marca hacia abajo (FR-02), `texto_envio` |
| aplicación | `aplicacion/EnlaceDeMaterial.java` | FR-08: valida pieza activa y `cuenta_marca`; pide `EnlacesDeArchivos.enlace(clave, mime, ahora+15 min)`; `ENLACE` devuelve su URL |
| infraestructura | `infraestructura/MaterialJdbc.java` | SQL |
| web | `web/MaterialController.java`, `AjustesBibliotecaController.java` | rutas de abajo (multipart para el archivo) |
| archivos | `shared/ArchivosPermitidos.java` | solo se **agregan** `AUDIOS`, `VIDEOS`, `PDFS` y su firma de PDF (`%PDF-`); `IMAGENES` y `exigir(...)` quedan igual (las usan logo y bienvenida) |
| envío | `shared/ports/MedioPorEnlace.java` | `Tipo.AUDIO("audio")`; `whatsapp` y `conversationclient/SolicitudesEnvio` lo traducen como los demás, sin pie ni nombre |

Rutas (bajo `/api/admin`, clave de panel):
- `GET /marcas/{marcaId}/material?tipo=&estado=&q=&pagina=`
- `POST /marcas/{marcaId}/material` (multipart: `archivo` + `nombre`, `descripcion`, `palabras[]`, `tipo`; o JSON con `enlaceUrl` para `ENLACE`)
- `PUT /marcas/{marcaId}/material/{id}` (metadatos; `archivo` opcional para reemplazar) · `POST …/{id}/desactivar` · `POST …/{id}/activar`
- `GET /marcas/{marcaId}/material/{id}/archivo` (vista previa, `Content-Type` guardado, `no-store`)
- `GET|PUT /marcas/{marcaId}/biblioteca/ajustes`

Ruta de integración (credencial del bot, scope nuevo `crm:material:read`): `GET /api/integraciones/conversacion/v1/material/{id}/enlace?account_id=`.
`EnlacesFirmados` firma `clave+mime+exp`; la ruta pública `GET /archivos/bienvenida` sirve cualquier clave firmada. **Verificar en C-04** que
`GestionBienvenidas.leer(clave)` no restringe el prefijo `campanas/…`; si lo hiciera, se mueve a un lector de claves firmadas en `shared/`.

### C7 · `citas/`
| Capa | Archivo | Cambio |
|---|---|---|
| dominio | `dominio/GrillaDeHorarios.java` (pura) | tramos + duración + bloqueos + citas + anticipación + días → horarios libres; zona de la agenda; **sin reloj propio** (recibe `Instant ahora`) |
| dominio | `dominio/EstadoDeCita.java`, `TipoDeAviso.java`, `PlanDeAvisos.java` | FR-21 a FR-23: qué avisos nacen, cuándo (`inicio − min`), cuáles no aplican |
| aplicación | `aplicacion/GestionAgendas.java` | alta/edición/archivar, tramos (reemplazo semanal), bloqueos, activar (valida FR-29: plantillas completas y aprobadas) |
| aplicación | `aplicacion/DisponibilidadDeAgenda.java` | FR-16, FR-17 |
| aplicación | `aplicacion/AgendarCita.java` | FR-18 a FR-20: transacción; `horario_clave` único → 409; `Idempotency-Key`; programa avisos; marca etapa (FR-27) |
| aplicación | `aplicacion/ReagendarCita.java`, `CancelarCita.java`, `MarcarAsistencia.java` | FR-25, FR-26, FR-28 |
| aplicación | `aplicacion/EtapaDeCita.java` | FR-27 vía puerto `shared/ports/EtapaDeOportunidad` (lo implementa `contactos` con `EtapasManuales.marcar`): no pisa `CLIENTE` ni `PERDIDO` posterior |
| aplicación | `aplicacion/PlantillasDeAgenda.java` | FR-29, FR-31: estado de las cinco en el número de la agenda (usa `conversationclient/PlantillasDeNumeros` por un puerto) y texto sugerido |
| infraestructura | `infraestructura/AgendasJdbc.java`, `CitasJdbc.java` | SQL |
| infraestructura | `infraestructura/EnvioDeAvisos.java` | `@Scheduled` cada 30 s: toma `cita_aviso` `PENDIENTE` con `enviar_en <= ahora`, cancela los de citas ya no `AGENDADA`, arma `PeticionEnvio` (origen `AGENDA`, clave `cita-aviso:<id>`, `momento = enviar_en`, `cuenta = agenda.cuenta_id`, plantilla con `botonesRapidos = [CITA_REAGENDAR:<cita>]`; confirmación y preparación por chat como texto libre) y lo entrega con `MensajeriaSaliente`; guarda `ENVIADO`/`OMITIDO motivo`; con `retry_after` del bot reintenta y, si pasa del inicio, `OMITIDO vencido` (FR-22) |
| web | `web/AgendasController.java`, `CitasController.java` | rutas de abajo |

Rutas (bajo `/api/admin`):
- `GET|POST /marcas/{marcaId}/agendas` · `GET|PUT /agendas/{id}` · `POST /agendas/{id}/activar|archivar`
- `PUT /agendas/{id}/horarios` (cuerpo: tramos semanales) · `POST|DELETE /agendas/{id}/bloqueos`
- `GET /agendas/{id}/disponibilidad?desde=&hasta=&pagina=`
- `GET /agendas/{id}/citas?desde=&hasta=&estado=` · `POST /agendas/{id}/citas` (`Idempotency-Key`; teléfono, nombre, inicio)
- `POST /citas/{id}/reagendar` · `/cancelar` (`{avisar}`) · `/asistencia` (`{asistio}`)
- `GET /agendas/{id}/plantillas`

Rutas de integración (credencial del bot, scope `crm:agenda:write`; la identidad se resuelve **igual que en `/operaciones`**, no se inventa otra):
- `GET /api/integraciones/conversacion/v1/agendas/{id}/horarios?account_id=&limite=&despues=`
- `POST …/agendas/{id}/citas` (`Idempotency-Key`) · `POST …/citas/{id}/reagendar`
Un horario o cita de una agenda cuya marca no es la de la cuenta devuelve `404`.

Aviso con plantilla: `{{1}}` nombre (o «hola» si no hay), `{{2}}` fecha y hora local (`FormatoParaPersonas`), `{{3}}` responsable,
`{{4}}` enlace (o texto «te lo enviamos antes» si la agenda no tiene). Los parámetros se arman **al enviar** (como `ParametrosPlantilla`):
cambiar el enlace de la agenda llega a los avisos que aún no salieron.

### C8 · `clientes/`
| Capa | Archivo | Cambio |
|---|---|---|
| dominio | `dominio/ClienteDeMarca.java` | FR-34 |
| aplicación | `aplicacion/GestionClientes.java` | poner, editar, quitar por contacto y marca (FR-35); escribe `cliente_sync` en la misma transacción; auditoría |
| aplicación | `aplicacion/ImportarClientes.java` | FR-36, FR-37: CSV con el lector de `java` (sin dependencia) y `.xlsx` con `fastexcel-reader` (**dependencia nueva del mismo autor que `fastexcel`; pide OK de Ricardo; sin OK solo CSV**); normaliza con `Telefonos`; informe sin teléfonos completos en rechazadas |
| aplicación | `aplicacion/MensajeParaClientes.java` | FR-40 (columna `marca.mensaje_cliente`, por SQL del módulo `marcas` vía su puerto de escritura) |
| infraestructura | `infraestructura/ClientesJdbc.java` | SQL |
| web | `web/ClientesController.java` | rutas de abajo |
| bot | `conversationclient/ClientesConversacion.java` | patrón `NumerosConversacion`: `POST /v1/clientes/aplicar` y `/reconciliar` con la credencial del bot; `@Scheduled` vacía `cliente_sync` (reintento con espera creciente); `ApplicationRunner` + hook al asignar o quitar un número de la marca reconcilian ese número |
| historial | `conversationclient/HistorialDePersona.java` + `web/HistorialController.java` | FR-45: arma `cuentas` desde `cuenta_marca`, llama `GET /v1/historial`, rotula el número (`nombre` y últimos 3 dígitos) |

Rutas (bajo `/api/admin`):
- `GET /marcas/{marcaId}/clientes?q=&pagina=` (teléfono enmascarado)
- `POST /marcas/{marcaId}/clientes/importacion?simular=true|false` (multipart `archivo`)
- `GET|PUT /marcas/{marcaId}/clientes/mensaje`
- `GET /contactos/{contactoId}/clientes` · `POST /contactos/{contactoId}/clientes` (`{marcaId, programa, compradoEn, nota}`) · `DELETE /contactos/{contactoId}/clientes/{id}`
- `GET /contactos/{contactoId}/citas` · `GET /contactos/{contactoId}/historial?marca=&cursor=`

El `contactoId` es el UUID v3 del teléfono de siempre (`IndiceContactos.idDe`): el teléfono no viaja en la URL (FR-52). `ContactosService` e
`IndiceContactos` **no se tocan** (esa «una conversación por teléfono» de `construir()` sigue para la lista); el historial único sale de
rutas nuevas. Quitar un número de la marca (`cuenta_marca`) no borra clientes: solo se reconcilia el número.

### Feed al bot · `conversationclient/FactsDeMarca.java` (nuevo; `PublicacionesConversacion.marcas()` solo lo llama)
`facts.material` (FR-07), `facts.agendas` (`[{id, nombre, frases, activa}]`, solo agendas activas con número) y `facts.mensaje_cliente`. Cada
campo **solo se escribe si hay algo**: una marca sin esto publica exactamente lo de hoy y el hash no cambia (FR-49, AC-07). Se prueba con reloj fijo.

## 4. Contratos y feed (T00)

- `contracts/openapi-crm.yaml`: las rutas de material, agendas, citas, clientes e historial; `409` con códigos `horario_ocupado`, `ya_tiene_cita`,
  `marca_archivada`, `agenda_incompleta`; `400 archivo_invalido`. **Las descripciones con coma o dos puntos van entre comillas** (regla del 409
  de la 037, `7e2aadfd`).
- `contracts/openapi-chatbot-integration.yaml`: `GET …/material/{id}/enlace`, `GET …/agendas/{id}/horarios`, `POST …/agendas/{id}/citas`,
  `POST …/citas/{id}/reagendar`; scopes `crm:material:read` y `crm:agenda:write`.
- `contracts/openapi-conversation.yaml`: `POST /v1/clientes/aplicar`, `POST /v1/clientes/reconciliar`, `GET /v1/historial`; `MedioEnlace.kind` suma `audio`.
- `contracts/events.md`: `facts.material`, `facts.agendas`, `facts.mensaje_cliente` de `MARCA`; evento `ClienteCambiado` (CRM interno).
- `contracts/templates.md`: las cinco plantillas de abajo.

### Plantillas Meta que harían falta (se crean y aprueban **después**; categoría `UTILITY`, idioma el de las demás, finalidad `TRAMITE`)

| Nombre sugerido (lo guarda la agenda, no el código) | Cuándo sale | Variables | Botón |
|---|---|---|---|
| `cita_confirmacion` | al agendar desde el panel; por chat sale como texto libre | `{{1}}` nombre · `{{2}}` fecha y hora · `{{3}}` responsable · `{{4}}` enlace | «Reagendar» |
| `cita_recordatorio_24h` | 24 h antes | las mismas cuatro | «Reagendar» |
| `cita_recordatorio_1h` | 1 h antes | las mismas cuatro | «Reagendar» |
| `cita_preparacion` | tras confirmar, o N min antes | `{{1}}` nombre · `{{2}}` texto de preparación (una sola línea, ≤ 1000) | — |
| `cita_reagendar` | al marcar «No asistió» | `{{1}}` nombre · `{{2}}` fecha de la cita perdida | «Reagendar» |

Material y mensaje de cliente **no** necesitan plantilla: responden a un mensaje de la persona dentro de las 24 h. Los nombres reales se
escriben en cada agenda desde el panel; mientras falte alguna, la agenda no se puede activar (FR-29) y todo lo demás sigue igual.

## 5. Bot (Python) · `conversation-service/src/renaser_conversacion/`

| Capa | Archivo | Cambio |
|---|---|---|
| dominio | `dominio/material.py` (nuevo) | `Material.atender(turno)`: normaliza el texto (la misma normalización de `dominio/frases.py`), busca en `turno["marca"]["facts"]["material"]` activas, 1 coincidencia → pide el enlace y encola el medio; 2–10 → lista; elegir fila `material:<id>` envía. Sin coincidencia: `None` |
| dominio | `dominio/citas.py` (nuevo) | `Citas.atender(turno)`: frase de una agenda → pide horarios, arma la lista (9 + «Ver más fechas»), elige `cita:<agenda>:<epoch>` → `agendar`; botón `CITA_REAGENDAR:<cita>` → horarios → `reagendar`; `409` → lista nueva; sin horarios → deriva |
| dominio | `dominio/clientes.py` (nuevo) | `Clientes.de(turno)` (consulta `cliente_cuenta`), `atender(turno)`: texto de la marca (`facts.mensaje_cliente` o neutro de código; variables `{nombre}`, `{programa}`, `{asistente}`) una vez por ventana de 24 h (`saludado_en`); sin saludo pendiente devuelve `None` y el turno sigue por la guía y el cerebro |
| dominio | `dominio/historial.py` (nuevo) | `Historial.de_persona(ambito, interlocutor, cuentas, cursor)` y `ordenar` (por `occurred_at`, luego cuenta y secuencia) |
| dominio | `dominio/contratos.py` | **una línea**: `MedioEnlace.kind` suma `"audio"`; `ContenidoMedio` rechaza `audio` con `filename` o `caption` (validador nuevo en `contrato_material.py`, como `contrato_flujos.py`) |
| infraestructura | `infraestructura/crm_material.py`, `crm_agenda.py` (nuevos) | `enlace_material`, `horarios`, `agendar`, `reagendar` con la credencial de servicio, `Idempotency-Key` estable (`cita:<mensaje id>`) y los errores de dominio del CRM |
| infraestructura | `infraestructura/meta.py`, `ycloud.py` | `medio_por_enlace`: `audio` sin pie ni nombre (cambio mínimo; imagen, video y documento igual) |
| api | `api/clientes.py` (nuevo) | `POST /v1/clientes/aplicar` (altas y bajas idempotentes por `(cuenta, interlocutor, programa)`), `POST /v1/clientes/reconciliar` (reemplaza lo de ese número; preserva `saludado_en`) |
| api | `api/historial.py` (nuevo) | `GET /v1/historial?interlocutor&cuentas=…&limit&cursor`; exige acceso a cada cuenta (`_con_acceso`); mensajes con `cuenta_id`, `conversacion_id`, `direccion`, `tipo`, `texto`, `plantilla`, `occurred_at` |
| api | `api/app.py` | registra los dos routers (cambio de dos líneas) |
| enganche | `workers/turnos.py` | **un solo cambio al final**: `Material` y `Citas` después de `recorridos`, `pagos` y `redirigir` y antes de `grupos.atender`; `Clientes.atender` justo antes de `captacion.atender` y de `menu.atender` (y el saludo genérico de la cuenta) **solo si** `Clientes.de(turno)`; sin cliente, rama intacta |

Reglas por envío (las de siempre, sin tocar `politica.py` ni `calendario.py`): material y mensaje de cliente salen con origen `RESPUESTA`
por `emitir`/cola, en ventana abierta; los avisos de cita los trae el CRM con origen `AGENDA` (finalidad `TRAMITE`, clase transaccional del
calendario; `envios_crm.py` crea la autorización local como con las demás peticiones del CRM — **verificar en B-05** que alcanza para una
persona que no es asistente; si no, el bot anota la autorización `TRAMITE` al agendar por chat con evidencia «agendó una cita»).
`atencion_humana`, pausa de cuenta y baja ya frenan los tres.

Compatibilidad con «número sin biblioteca/agenda/clientes»: `Material`, `Citas` y `Clientes` devuelven `None` sin consultar nada más cuando la
publicación de la marca no trae su campo o la tabla no tiene filas del número (una consulta indexada). Las pruebas existentes de turnos pasan
sin editarlas.

## 6. Consola (Angular) · `crm-ui/src/app/`

| Pieza | Archivo | Cambio |
|---|---|---|
| API | `core/material/material-api.ts`, `core/agendas/agendas-api.ts`, `core/clientes/clientes-api.ts`, modelos en `core/api/models/` | un cliente por tema |
| Material | `features/marcas/material-marca.ts` (nuevo) | pestaña «Material» en `/marcas/:id`: lista con filtros, subir (arrastrar), tipos y topes, palabras clave, vista previa, activar/desactivar, topes y «línea antes de enviar» |
| Agendas | `features/marcas/agendas-marca.ts`, `features/agendas/agenda-detalle.ts`, ruta `/agendas/:id` | lista por marca; detalle con datos, horarios semanales, bloqueos, plantillas (estado de las cinco y texto sugerido), citas por día con avisos, «Asistió / No asistió», reagendar, cancelar |
| Clientes | `features/marcas/clientes-marca.ts` (nuevo) | lista, **importar** (simulación primero, informe por fila, confirmar) y el «mensaje para clientes» |
| Ficha | `features/contactos/clientes-persona.ts`, `citas-persona.ts`, `historial-persona.ts` (nuevos) | insignia «Cliente · programa» con agregar/quitar por marca; citas de la persona; **un solo historial por marca** rotulado por número. `contacto-ficha.ts` solo suma los tres tags (568 líneas) |
| Rutas | `app.routes.ts` | `/agendas/:id` |
| Navegación | `marca-detalle.ts` (219) | pestañas: Material, Agendas, Clientes (cambio mínimo) |

Accesibilidad: etiquetas, foco, `role="status"` en mensajes; textos en español de Perú. Ningún texto de marca ni nombre de plantilla en el código.
Estados vacíos honestos («Todavía no hay material») y avisos antes de acciones que tocan a una persona (cancelar con aviso, quitar «Cliente»).

## 7. E2E · escenario `material-agenda-clientes`

`conversation-service/tools/probar_integracion_crm.py`: `probar_material_agenda_clientes(salida)` y la rama
`if sys.argv[1:] == ["material-agenda-clientes"]` (mismo formato `APROBADO/FALLIDO` que `variables-playbooks-flujos`). Bases de ensayo 15434/15435,
canal falso, reloj controlado, enlaces firmados contra el CRM de ensayo; nunca el número real. Cada caso corre en **evento gratuito y de pago**.

| Caso | Qué prueba |
|---|---|
| M1 | La marca tiene un PDF con la palabra «ficha»; la persona escribe «me pasas la ficha del lote»; el canal falso recibe un `document` con enlace firmado y nombre; queda un envío `RESPUESTA` (C6) |
| M2 | Dos piezas con la misma palabra → lista; la persona elige y recibe solo esa; elegir otra vez no duplica |
| M3 | Audio y enlace: el audio sale como `audio` sin pie; el enlace como texto; una pieza desactivada, de otra marca o un número sin biblioteca no envían nada y el turno sigue como antes |
| M4 | Un archivo sobre el tope de la marca (p. ej. imagen de 6 MB, o de 3 MB con tope 2) es `400 archivo_invalido` y no queda en el almacén ni en el feed |
| M5 | Con cobro en curso (evento de pago) escribir «ficha» no interrumpe el cobro (FR-13) |
| A1 | Agenda activa con tramos y plantillas aprobadas; la persona pide cita, ve horarios, elige y recibe la confirmación; el horario deja de estar libre; la etapa `CITA` queda en el evento ligado |
| A2 | Reloj controlado: −24 h y −1 h salen como plantillas con `{{1}}..{{4}}` correctos y botón «Reagendar»; la preparación sale tras confirmar; cambiar el enlace de la agenda antes de −1 h hace que el aviso lo lleve |
| A3 | Dos personas piden el mismo horario a la vez: una cita y un `409 horario_ocupado` (la segunda ve la lista nueva) |
| A4 | «No asistió» → sale `cita_reagendar`; la persona toca «Reagendar», elige otro horario; la vieja queda `REAGENDADA`, sus avisos `CANCELADO`, la nueva tiene los suyos |
| A5 | Fuera de horario de contacto el aviso se difiere; si el nuevo momento pasa del inicio queda `OMITIDO vencido`; baja y atención humana frenan los avisos |
| A6 | Agenda sin plantillas aprobadas: no se activa (`409 agenda_incompleta`) y el panel dice cuál falta; evento de pago: la persona con pago confirmado agenda y la etapa `CITA` no pisa a `CLIENTE` |
| C1 | Se marca a una persona «Cliente» en la ficha y se sincroniza al bot; escribe «hola» al número de eventos: recibe el texto de cliente (neutro o el de la marca) y **no** el menú ni la captación; un lead de la misma marca recibe lo de siempre |
| C2 | Importar una lista con una fila válida, una repetida, una sin teléfono y una con fecha mala: la simulación informa y no escribe; confirmar escribe la válida; el bot la trata como cliente |
| C3 | La persona escribe a dos números de la misma marca y a uno de otra: `GET historial?marca=` devuelve un solo hilo ordenado de los dos primeros, rotulado por número, y el otro queda aparte |
| C4 | Quitar la marca → vuelve a recibir lo de lead; la baja de una persona cliente se respeta; el texto de cliente no sale dos veces en 24 h |
| K1 | Compatibilidad: marca sin material, agendas ni clientes → mismo hash de `marca:<id>`, mismas respuestas del bot (seguimiento de la 036, flujos de la 039, bienvenidas e inscripción) |

Playwright: `e2e/playwright/tests/material-agenda-clientes.spec.ts` (subir material y verlo en la lista; armar una agenda y ver el aviso de
plantillas; agendar desde la ficha; importar clientes con simulación) y su entrada en `correr-grupos.sh`. DeepSeek no interviene (todo es
determinista: palabras clave, listas y botones).

## 8. Riesgos y respuestas

| Riesgo | Respuesta |
|---|---|
| El material sale por una palabra dicha de pasada | Solo palabras que fija el equipo, por palabra completa; con varias coincidencias se pregunta; el equipo ve los envíos y puede desactivar una pieza; el agente con IA (Sprint 2) afina |
| El bot nuevo con CRM viejo (o al revés) | Orden de despliegue: bot (037) → CRM (V70) → consola. Sin `facts.*` el bot no hace nada nuevo; si el bot viejo recibe `audio` responde 422 y el material de audio falla visible, no otro envío; el empuje de clientes queda en `cliente_sync` hasta que el bot lo acepte |
| Dos personas quieren el mismo horario | `uq_cita_horario` (clave única, no solo una lectura previa) y la prueba A3 |
| Una persona que nunca escribió no tiene autorización de envío | Verificar en B-05 (ver arriba); si no alcanza, el bot la anota al agendar por chat; las citas del panel exigen que la persona tenga una conversación abierta o salen solo como plantilla |
| Tope transaccional del calendario (3 al día) con confirmación, preparación, 1 h y reagendar el mismo día | Se prueba en A5; si molesta, el tope sube desde Ajustes (no se cambia el código) |
| «Una conversación por teléfono» en `IndiceContactos` | No se toca; el historial único usa rutas nuevas y el bot como autoridad (D-06) |
| `.xlsx` sin dependencia | `fastexcel-reader` pide OK de Ricardo; mientras tanto el panel acepta CSV y dice cómo guardar el Excel como CSV |
| Respuestas de Kelin distintas al valor provisional | Todo es dato del panel (topes, anticipación, textos, plantillas, palabras, marca a mano); lo único que cambiaría código es una regla automática de «cliente» (Q8) o Google Calendar (Q7) |
| El número de V70/037 se ocupa antes | Se renumera al integrar |
