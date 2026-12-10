# Plan · 046 Difusión con plantilla

Rama `046-difusion-con-plantilla`, sobre el PR #116 (034) ya mezclado con `main` (#141). Worktree
`~/Documentos/CRM/renaser-crm-046`. Convención de carpetas: `docs/21-convenciones-de-carpetas.md`.

## Partes protegidas

- No toca `landing-service/`, postulantes, `main` ni producción. Las migraciones son nuevas: CRM **V78** (V77 es
  `invitaciones`, renumerada desde V66) y bot **045** (main llega a 044).
- Envío real: ninguno. Las E2E van contra las bases de ensayo 15434 y 15435, con el proveedor de WhatsApp falso.
- Dependencia nueva: `org.dhatim:fastexcel-reader:0.19.0`, la misma familia y versión de `fastexcel`, que ya se usa
  para escribir el Excel de contactos.

## Bot · `conversation-service/` (FR-010, FR-012, FR-013, FR-015)

| Pieza | Archivo | Qué |
|---|---|---|
| Contrato | `dominio/contratos.py` | `SolicitudDifusion`: `account_id`, `interlocutor`, `nombre`, `difusion_envio_id` (clave), `plantilla` (`PlantillaInteres`), `consentimiento` (`ConsentimientoDifusion`: `origen` ∈ {`IMPORTADO_ACEPTO`,`INSCRITO_EVENTO`}, `texto`, `version`, `aceptado_en`, `evidencia: dict`). `ResultadoDifusion` igual a `ResultadoInteres`. |
| Caso de uso | `dominio/difusion.py` (nuevo) | Modelado sobre `interes_envio.Interes`: fase A decide (baja → SUPRIMIDO; sin evidencia → RECHAZADO `sin_permiso`); fase B `EnviosCRM.solicitar` con `ContenidoPlantilla`; fase C guarda el resultado. Autorización: CAMPANA si la plantilla es de finalidad CAMPANA, si no TRAMITE. Idempotente por `difusion_envio_id` + hash del cuerpo (`idempotencia_conflicto`). |
| Persistencia | `infraestructura/difusiones.py` (nuevo) y `migrations/045_difusion_envio.sql` | Tabla `difusion_envio`: `id`, `ambito`, `cuenta_id`, `interlocutor`, `payload_hash`, `resultado`, `motivo`, `envio_id`, `reintentar_desde`, `created_at`. UNIQUE(`ambito`,`id`). |
| Ruta | `api/interes.py` o `api/difusion.py` | `POST /v1/difusion`, solo con credencial de servicio y scope `channel:send`, `Idempotency-Key` = `difusion_envio_id`. |
| Sincronización | lo que hace la 034 (FR-008) | MARKETING → CAMPANA y UTILIDAD → TRAMITE. Se verifica que ya esté en la rama mezclada. |
| Contrato público | `contracts/openapi-chatbot-integration.yaml` | Ruta, cuerpo y respuestas. |
| Pruebas | `tests/unit/test_difusion.py` y `tests/integration/test_difusion.py` (Postgres 15434) | AC-04, AC-05, AC-06 (idempotencia), baja, plantilla no aprobada y reintento por calendario. |

## CRM · nuevo módulo `difusiones/` (FR-001 a FR-014, FR-018)

| Capa | Archivos | Qué |
|---|---|---|
| dominio | `Lectura`, `ColumnasDeLista`, `AceptoSi`, `PublicoDeDifusion` (puro), `ValoresDeVariables` | Reconocer columnas y el «sí» (FR-002, FR-003), unir y quitar repetidos (FR-007, FR-009), llenar variables con `{nombre}` y respaldo (FR-011). |
| aplicacion | `ImportarLista` (simular o guardar), `ArmarDifusion`, `ConfirmarDifusion`, `EnviarDifusiones` (tandas), `ProgramadorDifusiones`, `ConsultarDifusiones` | Reusa el normalizador de teléfonos y el lector CSV de `ImportarClientes` (se extrae a `shared/` sin cambiar su comportamiento). Las tandas siguen el patrón de `invitaciones/aplicacion/EnviarInvitaciones`: 20 por minuto, reintento con la misma clave y reprogramación por calendario. |
| infraestructura | `LectorDeExcel` (fastexcel-reader), `DifusionesJdbc`, cliente al bot (`conversationclient/DifusionAlBot` junto a `InteresAlBot`) | `V78__difusiones.sql`: `crm.lista_importada` (id, marca_id, nombre, archivo, filas, creado_por, creado_en), `crm.persona_importada` (lista_id, telefono_normalizado, nombre, acepto, fila, fecha_aceptacion; UNIQUE lista+teléfono), `crm.difusion` (id, marca_id, cuenta_id, plantilla, idioma, variables jsonb, fuentes jsonb, estado, creado_por, creado_en), `crm.difusion_envio` (id, difusion_id, telefono_normalizado, nombre, origen, evidencia jsonb, estado, resultado, motivo, envio_id, reintentar_desde, respondio; UNIQUE difusion+teléfono). |
| web | `DifusionesController` | `POST /api/admin/difusiones/listas?simular=true` (multipart), `GET /api/admin/difusiones/listas`, `GET /api/admin/difusiones/plantillas?cuentaId=` (solo APROBADA), `POST /api/admin/difusiones/vista-previa` (cifra y motivos), `POST /api/admin/difusiones` (crea y confirma; idempotente por `Idempotency-Key`), `GET /api/admin/difusiones` y `GET /api/admin/difusiones/{id}`. Mismo rol que la edición de eventos. |
| Inscritos antiguos | lectura SQL sobre `asistente` + `consentimiento` (`aceptado` y `revocado_en IS NULL`) de eventos de la marca | FR-007, con la evidencia `INSCRITO_EVENTO` (asistente, versión y texto aceptado, `otorgado_en`). |
| Contrato | `contracts/openapi-crm.yaml` | Las rutas nuevas. |
| Interruptor | `RENASER_DIFUSIONES_HABILITADO` (por defecto `false`) en `deploy/compose.yaml` | Nace apagado. |
| Pruebas | unitarias del dominio; IT en H2 y en 15435 | AC-01, AC-02, AC-03, AC-06 y AC-07. |

## Consola · `crm-ui/` (FR-016, FR-017, FR-018)

- `core/difusiones/difusiones-api.ts` y `features/difusiones/`: `difusiones-page` (lista y «Nueva difusión»), `importar-lista` (subir, informe y confirmar), `nueva-difusion` (número, plantilla, público, variables, cifra, burbuja y diálogo) y `resultado-difusion` (cuatro cifras que se refrescan).
- Ruta `difusiones` en `app.routes.ts` y una entrada en el menú.
- Mismo movimiento que «Invitar» (034, FR-011).
- Pruebas: `*.spec.ts` de cada pantalla.

## E2E y verificación

- `probar_integracion_crm.py difusion`: HTTP real CRM ↔ bot en 15434 y 15435. Cubre las AC-01 a AC-08, con un
  evento gratuito y uno de pago como fuente de inscritos.
- Playwright `tests/difusiones.spec.ts`: importar el Excel de ejemplo, ver el informe, armar la difusión, ver la
  cifra y la burbuja, confirmar y ver el resultado.
- Suites completas: `mvnw verify`, `ng test`, Ruff y pytest del bot, y pytest del agente.

## Riesgos

- **Topes del calendario:** con 1 mensaje comercial por persona al día, una difusión grande tarda días. Es correcto
  (FR-014) y la vista lo muestra como «en espera».
- **Calidad del número:** un envío masivo de MARKETING a números fríos baja la calidad en Meta. Mitigación: solo a
  quien aceptó, tandas de 20 por minuto y confirmación de Ricardo para cada difusión real.
