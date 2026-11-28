# Tareas: R19 a R23 · cierre (spec 042)

Un commit por pieza terminada (por qué, qué cambia y cómo se probó), **sin atribución** (nada de Co-Authored-By ni «Generated with»), en español
de Perú, con el ID del requisito en el título. **Método (skill `ub-mode`, plan §12): cada tarea empieza por su prueba que falla**, se ve fallar
por la razón esperada, y solo entonces se escribe el cambio mínimo; después se limpia (causa raíz, sin duplicar, funciones puras, validar donde
entra, idempotencia). Se abre PR; fusiona Ricardo. Nada se prueba en el número real. Lo pesado con
`~/.config/renaser-e2e/herramientas/pesado.sh`, de uno en uno; hasta 4 agentes de código en paralelo, uno por carril. Nada de landing ni
postulantes. Puertos 5433/5434/8080/4200 prohibidos. Todo **apagado por defecto**.

Carriles **Bot**, **CRM**, **Consola** y **Agent-service** (una sola tarea): **no comparten archivos** y van a la vez tras T00. E2E y Playwright al final.
Lo que depende de Kelin o Ricardo (`spec.md`, «Preguntas para aclarar») es dato o configuración; nada se decide por ellos.

## T00 · Contrato y esqueleto (bloquea a los carriles, un solo commit)

- [ ] **T00** **Prueba que falla primero:** validación de OpenAPI en `scripts/verificar.sh` con las rutas y esquemas nuevos referenciados por
  una prueba de contrato (`conversation-service/tests/contract`) y un test que pide `039` y `V73` y no los encuentra. Luego: rutas, esquemas y
  scopes de plan §5.1 y §10, migraciones `039_cierre.sql` y `V73__escalamiento_y_pago_manual.sql` (plan §2), esqueletos vacíos de módulos.
  **Archivos:** `contracts/openapi-conversation.yaml`, `openapi-crm.yaml`, `openapi-chatbot-integration.yaml`, `contracts/templates.md`,
  `conversation-service/migrations/039_cierre.sql`, `src/main/resources/db/migration/V73__escalamiento_y_pago_manual.sql`. **Prueba verde:**
  OpenAPI validan (descripciones con coma o dos puntos entre comillas); las migraciones aplican sobre 038/V72 en Postgres y H2 y son solo
  aditivas; una publicación `marca:<id>` sin `escalamiento` sigue válida; confirmar con `git fetch -q origin && git ls-tree --name-only
  origin/main conversation-service/migrations/ src/main/resources/db/migration/` que 039 y V73 siguen libres.

## Carril Bot (Python) — `conversation-service/src/renaser_conversacion/`

- [ ] **B-01 (FR-01, FR-06) Pase.** **Prueba que falla:** `tests/unit/test_pase.py` y `tests/integration/test_pase_pg.py`: un derivar abre un pase; el
  segundo no crea otro y no reinicia el reloj; tomar → `ATENDIDO`; cerrar/devolver/`devolver_sin_atender` → `CERRADO`; reabrir crea otro; repetir
  la misma llamada tras una caída deja el mismo estado. **Archivos:** `dominio/pase.py`, `dominio/pase_motivos.py`, `infraestructura/pases.py`, enganche de
  una línea en `workers/cola.py` (≈482), `dominio/redes.py` (≈230) y `dominio/atencion.py` (`comando`). **Después:** Bandeja sin cambios de comportamiento.
- [ ] **B-02 (FR-02, 03, 04) Resumen de 3 líneas.** **Prueba que falla:** `tests/unit/test_pase_resumen.py`, **de propiedad**: para cualquier entrada (textos
  largos, saltos de línea, teléfonos, DNI, temas delicados) salen ≤ 3 líneas de ≤ 140 caracteres, sin teléfono ni documento ni dato delicado; con
  `resumen` del agente lo parte y reemplaza las líneas 2 y 3; sin él usa el del código. **Archivo:** `dominio/pase_resumen.py` (función pura). Depende de B-01 solo en la integración (B-03).
- [ ] **B-03 (FR-05) API del pase.** **Prueba que falla:** `tests/integration/test_api_pase.py` (`GET /v1/conversaciones/{id}/pase`, campo `pase` en la lista, permisos, 404
  sin pase). **Archivos:** `api/pases.py`, `dominio/contratos.py` (`ResumenConversacion.pase`), `dominio/bandeja.py` (solo leer el pase). Después de B-01, B-02.
- [ ] **B-04 (FR-15) Cuarto del equipo.** **Prueba que falla:** `tests/integration/test_conversacion_equipo.py`: la conversación `equipo` no entra a `Cola.tomar`, no sale en
  la Bandeja ni en métricas, su mensaje entrante no abre pase ni recibe respuesta. **Archivos:** `dominio/conversacion_equipo.py`, `workers/cola.py` (`tomar`, filtro),
  `dominio/bandeja.py` (filtro). Después de B-01.
- [ ] **B-05 (FR-09, 11, 12) Plan de alertas (pura).** **Prueba que falla:** `tests/unit/test_plan_alertas.py` con tiempos sintéticos: 0 / 5 / 15 min, sin segundo →
  `OMITIDA(sin_siguiente)`, jefe repetido → `ya_avisado`, baja → `OMITIDA(baja)` y sigue la cadena, minutos cambiados, reintento idempotente. **Archivo:** `dominio/escalamiento.py`. Independiente.
- [ ] **B-06 (FR-08) Responsables publicados.** **Prueba que falla:** `tests/unit/test_responsables.py`: lee `facts.escalamiento` de `marca:<id>`, la lista por número manda sobre la de la
  marca, teléfonos inválidos se ignoran, sin `escalamiento` no hay responsables. **Archivo:** `infraestructura/responsables.py`. Independiente.
- [ ] **B-07 (FR-10, 13, 14, 16, 17) Worker de alertas.** **Prueba que falla:** `tests/integration/test_alertas.py` con reloj controlado y canal falso: las 3 alertas
  en t0, 5 y 15 min a los destinatarios correctos una sola vez (también con dos workers); tomar a los 3 min cancela 2 y 3; sin plantilla aprobada →
  `OMITIDA(plantilla_no_aprobada)` y **nada de texto libre**; modo `apagado` no envía; `EQUIPO` no pasa por el horario de contacto; la alerta no lleva teléfono del lead.
  **Archivos:** `workers/alertas.py`, `infraestructura/pases.py` (alertas), `dominio/politica.py` (`"EQUIPO": "TRAMITE"`), `dominio/seguimiento_recorrido.py` (solo si `emitir` necesita
  aceptar el nuevo origen; sin copiarlo), `settings.py` (`CONVERSATION_ALERTAS_MODO`), `workers/main.py` (una línea). Después de B-01, B-04, B-05, B-06.
- [ ] **B-08 (FR-24, 25) Captura de pago.** **Prueba que falla:** `tests/integration/test_captura_pago.py`: imagen con pago pendiente → pase `captura_pago` (botones **y** agente, sin pasar por el
  modelo), contestación única, imagen guardada privada ≤ 5 MiB y purgada a los 30 días/al resolver; sin almacén privado → registrada sin imagen; sin pago pendiente → flujo normal;
  la expectativa de la prueba existente de captura (hoy sin derivar) se corrige con su razón. **Archivos:** `dominio/captura_pago.py`, `dominio/pagos_metodos.py` (`captura`, ≈716-749),
  `infraestructura/medios.py` (solo la regla de qué se descarga), `workers/retencion.py` (purga). Después de B-01.
- [ ] **B-09 (FR-27, 29) API de capturas.** **Prueba que falla:** `tests/integration/test_api_capturas.py`: listar, bajar el archivo, resolver con `Idempotency-Key` (doble resolución → una); **el token del agente/bot
  sin `crm:capturas` recibe 403**; `VALIDADA` deja el «llegó» listo y `RECHAZADA` manda `captura_rechazada` dentro de la ventana. **Archivo:** `api/pases.py` (capturas) o `api/capturas.py`. Después de B-08.
- [ ] **B-10 (FR-19, 20, 23) Acceso VIP.** **Prueba que falla:** `tests/unit/test_acceso_vip.py` (pura: grupo de la campaña, ya enviado → `None`, sin grupo → `None`, gratuito → `None`) y
  `tests/integration/test_pagos_acceso.py` (pago confirmado por cualquier camino → «llegó» + grupo **una vez**; fuera de 24 h no sale texto libre; con baja o atención humana no sale). **Archivos:**
  `dominio/acceso_vip.py`, `workers/pagos.py` (`_avisar_pagado`, ≈173-196). Independiente de B-01.
- [ ] **B-11 Cierre del carril.** Compuertas de calidad (plan §12.7), `scripts/verificar.sh --rapido`, cobertura de lo nuevo, código muerto fuera. Después de B-01 a B-10.

## Carril CRM (Java) — `src/main/java/com/renaser/crm/renaser_crm/`

- [ ] **C-01 (FR-08, 09, 39) Escalamiento.** **Prueba que falla:** `escalamiento/GestionEscalamientoTest` (teléfono normalizado y único por lista, orden único, un `JEFE`, minutos 1-60 y jefe > siguiente, silencio `HH:MM`,
  auditoría) y `EscalamientoControllerTest` (`GET|PUT /marcas/{id}/escalamiento`, permisos). **Archivos:** `escalamiento/**` (dominio, aplicación, infraestructura, web, `package-info`). Después de T00.
- [ ] **C-02 (FR-08) Publicación.** **Prueba que falla:** `FactsDeMarcaTest`: con regla aparece `facts.escalamiento`; sin ella el hash de `marca:<id>` **no cambia**. **Archivo:** `conversationclient/FactsDeMarca.java`. Después de C-01.
- [ ] **C-03 (FR-28, 29, 39) Validar captura.** **Prueba que falla:** `pagos/aplicacion/ValidarCapturaDePagoTest` (función pura de elegir orden y armar aviso + caso de uso con puertos falsos): orden pendiente → `PAGADA` medio
  `MANUAL`, cupo −1, entrega; sin orden → `SolicitarCobro`; sin cupo → devolución y error legible; segunda validación de la misma captura → mismo resultado sin duplicar (`uq_validacion_captura`); auditoría con quién y cuándo.
  **Archivos:** `pagos/aplicacion/ValidarCapturaDePago.java`, `RechazarCapturaDePago.java`, `shared/ports/CapturasDelBot.java`, `pagos/infra/ValidacionesManualesJdbc.java`. Después de T00. **No modifica** `RecibirAvisoPago`.
- [ ] **C-04 (FR-26, 27, 29, 40) Rutas y adaptador.** **Prueba que falla:** `PagosPorValidarControllerTest` (sin `pagos:validar` → 403; con permiso, lista, archivo, validar y rechazar; `Idempotency-Key`) y
  `CapturasConversacionTest` (HTTP al bot con el scope `crm:capturas`; el token del bot **no** puede llamar a validar). **Archivos:** `pagos/web/PagosPorValidarController.java`, `conversationclient/CapturasConversacion.java`,
  propiedad `renaser.pagos.validar-permitido`. Después de C-03.
- [ ] **C-05 (FR-38) Textos.** **Prueba que falla:** `TextosDelAgenteTest` con `captura_rechazada` y `acceso_vip` (variables, largo, neutro sin marca). **Archivo:** `agente/dominio/TextosDelAgente.java`. Independiente.
- [ ] **C-06 (FR-30) Insignia VIP.** **Prueba que falla:** test de la ficha: con orden `PAGADA` de entrada de pago la ficha trae `vip=true`; en gratuito no. **Archivo:** `contactos/…` (cambio mínimo). Independiente.
- [ ] **C-07 (FR-33) Plantillas Meta.** **Prueba que falla:** `meta/plantillas` validado por un test que revisa las reglas del README (variable no abre/cierra el cuerpo, pie ≤ 60 sin variables, sin las palabras
  prohibidas, `language: es`, categoría UTILITY) para las **7** plantillas. **Archivos:** `meta/plantillas/alerta_pase_humano.json`, `alerta_pase_sin_atender.json`, `cita_*.json` (5, generadas desde `PlantillasDeAgenda.sugerido`), `meta/plantillas/README.md` solo la tabla.
  Independiente.
- [ ] **C-08 Cierre del carril.** Compuertas de calidad (plan §12.7), `./mvnw -B -ntp verify` en H2 y con `TEST_CRM_JDBC_URL` en 15435, código muerto fuera. Después de C-01 a C-07.

## Carril Consola (Angular) — `crm-ui/src/app/`

- [ ] **U-01 Clientes y modelos.** **Prueba que falla:** `pase-api.spec.ts`, `escalamiento-api.spec.ts`, `pagos-por-validar-api.spec.ts` (URLs, cuerpos, `Idempotency-Key`, errores legibles; el teléfono llega enmascarado salvo en el formulario).
  **Archivos:** `core/conversaciones/pase-api.ts`, `core/escalamiento/escalamiento-api.ts`, `core/pagos/pagos-por-validar-api.ts`. Después de T00.
- [ ] **U-02 (FR-05) Tarjeta del pase.** **Prueba que falla:** `pase-humano.spec.ts` (motivo en español, las 3 líneas, «espera hace N min», alertas con estado; sin pase no se ve). **Archivos:** `features/conversations/pase-humano.ts`; una línea en
  `conversacion-abierta.ts` y el chip en `conversation-list.ts`. Después de U-01.
- [ ] **U-03 (FR-08, 09) Alertas de la marca.** **Prueba que falla:** `alertas-marca.spec.ts` (alta/orden/rol/silencio, minutos válidos, avisos de plantilla, encendido con confirmación). **Archivos:** `features/marcas/alertas-marca.ts`, pestaña en `marca-detalle.ts`. Después de U-01.
- [ ] **U-04 (FR-26, 27) Pagos por validar.** **Prueba que falla:** `pagos-por-validar.spec.ts` (lista, vista previa, «Validar» pide confirmar el monto, doble clic valida una vez, «Rechazar» con motivo, error de cupo legible; sin permiso el botón explica por qué). **Archivos:**
  `features/pagos/pagos-por-validar.ts`. Después de U-01.
- [ ] **U-05 (FR-30) Insignia en la ficha.** **Prueba que falla:** spec de la ficha con `vip`. **Archivo:** `features/contactos/…` (mínimo). Independiente.
- [ ] **U-06 Ruta y menú.** **Prueba que falla:** spec de navegación: la ruta `pagos` y el contador. **Archivos:** `app.routes.ts`, `core/navegacion/…`. Después de U-04.
- [ ] **U-07 Cierre del carril.** `ng test` y `ng build`, compuertas de calidad (plan §12.7), español de Perú, sin código muerto. Después de U-01 a U-06.

## Carril Agent-service (Python) — `agent-service/` (una tarea)

- [ ] **A-01 (FR-03) Prompt del resumen.** **Prueba que falla:** golden del prompt en `tests/` del servicio: `pasar_a_humano.resumen` pide «3 líneas: quién y qué, qué pidió, por qué pasa»; no incluye teléfonos ni ids; el canario sigue en el sistema.
  **Archivo:** `src/event_agent/agents/conversacion/prompts.py`. Sin endpoint nuevo.

## E2E, pantalla y cierre (después de los carriles)

- [ ] **E-01 (AC-01) Escenario `cierre`.** **Prueba que falla primero:** el escenario con los casos C0 a C5 (plan §9) ejecutado contra la pila antes de terminar los carriles, y rojo por lo que falta; verde al final.
  **Archivo:** `conversation-service/tools/probar_integracion_crm.py` (`probar_cierre` y la rama `["cierre"]`). **Prueba verde:** `python conversation-service/tools/probar_integracion_crm.py cierre` → `APROBADO`, gratuito y de pago.
- [ ] **E-02 (AC-03, I-002) Prueba de pantalla.** **Archivos:** `e2e/playwright/tests/cierre.spec.ts` y su entrada en `correr-grupos.sh`. **Prueba:** escrita antes que las pantallas y roja hasta U-02 a U-04; verde con
  `E2E_NAVEGADOR=chromium e2e/playwright/correr-grupos.sh <carpeta>` y `.arnes/chequear-playwright.sh specs/Draft/042-cierre <registro>` en OK (pasos de plan §9).
- [ ] **E-03 (AC-02) No romper lo que ya funciona.** Escenarios existentes (`numeros`, `interesados`, `bienvenida`, `agente-ia`, `material-agenda-clientes`), pagos 022/023, grupos y seguimiento, gratuito y de pago, sin diferencias salvo captura (FR-37).
- [ ] **E-04 (AC-04, AC-05, AC-06) Verificación independiente.** `pesado.sh scripts/verificar.sh` en 0; el agente `verificador` revisa: migraciones solo aditivas; nada de marca, teléfono, precio ni enlace en el código; el token del bot recibe 403 al validar;
  ningún envío al número real; funciones puras sin reloj ni red; idempotencia probada; landing y postulantes intactos. Informe sin hallazgos abiertos.
- [ ] **E-05 (FR-34) Google real de Kelin (manual).** **Solo con permiso de Ricardo y con las credenciales y la agenda de Kelin**: conectar, ver que lo ocupado se descuenta y que la cita aparece en su calendario. Sin prueba honesta automática: se anota.
- [ ] **E-06 Videos.** Uno por requisito (R19 a R23), máximo 2 minutos, con la prueba pasando.
- [ ] **E-07 (FR-41) Registros y PR.** `.arnes/PROGRESO.md`, `.arnes/funcionalidades.json` y evidencia en el PR (log de acciones incluido); en Renaser OS cada entrega con horario y un estado por vez. Las respuestas de «Preguntas para aclarar» se registran como
  aclaración y se aplican **por panel o variables**; solo Q-A1 opción 2 o 3 y Q-A4 opción 2 piden código nuevo. Orden de despliegue: bot (039) → CRM (V73) → consola; todo apagado hasta que Ricardo encienda.

## Dependencias entre tareas

- T00 → todos los carriles.
- Bot: B-01 → B-02, B-03, B-04, B-08; B-05 y B-06 independientes; B-07 después de B-01, B-04, B-05, B-06; B-09 después de B-08; B-10 independiente; B-11 al final.
- CRM: C-01 → C-02; C-03 → C-04; C-05, C-06, C-07 independientes; C-08 al final.
- Consola: U-01 → U-02, U-03, U-04; U-04 → U-06; U-05 independiente; U-07 al final.
- Agent-service: A-01 sola.
- E2E: E-01 y E-02 se **escriben** al empezar (rojas) y se ponen verdes cuando cierran los carriles; E-03 a E-07 al final. **Los archivos de cada carril no se comparten**:
  `probar_integracion_crm.py` y `e2e/playwright/**` son solo de E2E.
