# Tareas: C1 · C2 · C3 · marcas, números y asistente por número (spec 038)

Un commit por pieza terminada (qué hace, a qué afecta y por qué se decidió), sin atribución, en español de Perú, con el ID
del requisito en el título. Un cambio por requisito. Nada se prueba en el número real. Lo pesado va con
`~/.config/renaser-e2e/herramientas/pesado.sh` y de uno en uno; hasta 4 agentes de código en paralelo, uno por carril.

Los tres carriles (**CRM**, **Bot**, **Consola**) no comparten archivos: pueden ir a la vez una vez hecha la tarea T00.
La **E2E** va al final. Cada tarea dice su prueba; ninguna se da por terminada sin ella en verde.

## T00 · Contrato (bloquea a los tres carriles, un solo commit)

- [ ] **T00** Cambios de `contracts/openapi-crm.yaml` (marcas con `voz` y `tieneLogo`; rutas de logo; `marcaId` en FAQ;
  cuatro propósitos y campos del asistente en `NumeroWhatsApp`; rutas de foto y notas de voz), de
  `contracts/openapi-conversation.yaml` (`Numero` y `CambioNumero`) y del tipo de feed `MARCA` y `facts.marca_id` en el
  contrato del feed. **Archivos:** `contracts/openapi-crm.yaml`, `contracts/openapi-conversation.yaml`,
  `contracts/openapi-chatbot-integration.yaml`/`contracts/events.md` (donde esté documentado el tipo `FAQ`).
  **Prueba:** los dos OpenAPI validan (el validador de contratos que corre `scripts/verificar.sh`); la regla de comillas del
  409 de la 037 (`7e2aadfd`) se respeta.

## Carril CRM (Java) — `src/main/java/com/renaser/crm/renaser_crm/`

- [ ] **C-01 (FR-01, FR-02, FR-24) Migración V68.** **Archivo:** `src/main/resources/db/migration/V68__marca_voz_logo_cerebro.sql`
  (columnas de `marca` y `conocimiento_faq.marca_id`, sección 2 del plan; confirmar que V68 sigue libre).
  **Prueba:** `PruebaDeIntegracion` aplica las migraciones en H2 y en el Postgres de ensayo (15435); las FAQ y marcas
  existentes quedan intactas (`marca_id` y `voz` nulos).
- [ ] **C-02 (FR-02) Voz de la marca.** **Archivos:** `marcas/dominio/Marca.java`, `marcas/aplicacion/GestionarMarcas.java`,
  `RepositorioDeMarcas.java`, `marcas/infraestructura/MarcasJdbc.java`, `marcas/web/MarcasController.java`
  (`MarcaRequest`/`MarcaResponse`). **Prueba:** `marcas/MarcasIT`: crear y editar con voz, voz de 2001 caracteres → 400,
  vacía válida, auditoría sin el texto.
- [ ] **C-03 (FR-01, FR-24) Logo de la marca.** **Archivos:** `marcas/aplicacion/LogoDeMarca.java` (nuevo), las mismas de
  C-02, y `shared/ports/AlmacenDeArchivos.java` solo si `ModulithTest` rechaza importar `AlmacenLandings` desde `marcas`.
  **Prueba:** `MarcasIT`: subir PNG, leer con su `Content-Type`, reemplazar, quitar, mime `text/html` → 400
  `archivo_invalido`, más de 5 MB → 400, marca archivada → 409; `ModulithTest` en verde.
- [ ] **C-04 (FR-03) Cerebro = FAQ con marca.** **Archivos:** `conocimiento/ConocimientoFaq.java`,
  `ConocimientoFaqRepository.java`, `GestionFaq.java`, `FaqAdminController.java`. **Prueba:** IT de conocimiento: crear una
  pregunta con `marcaId`, listar con y sin `marcaId` (las generales no mezclan las de marca), marca inexistente o archivada
  → 404/409, `PUT` no cambia la marca, retirar. Prueba de que una FAQ general conserva su contenido y su hash.
- [ ] **C-05 (FR-04, FR-26) Publicación de la marca y su cerebro al bot.** **Archivo:** `conversationclient/PublicacionesConversacion.java`
  (`marcas()` y `faqs()` con `marca_id`). **Prueba:** `conversationclient/PublicacionesMarcasIT`: el feed trae `marca:<id>`
  con `voz` y `cuentas`; asignar otro número sube la revisión; archivar la marca la retira; la FAQ de marca lleva
  `facts.marca_id` y la general no; sin cambios no se anota revisión nueva (reloj fijo).
- [ ] **C-06 (FR-11, FR-14, FR-17, FR-26) Números: cuatro propósitos y campos del asistente por el proxy.** **Archivos:**
  `conversationclient/web/NumerosWhatsAppController.java` (`EDITABLES`, `numero()`), `NumerosConversacion.java`,
  `BandejaFalsa.java`. **Prueba:** `NumerosConversacionTest` y una prueba del controlador con `BotFalsoHttp`: los cuatro
  valores, `MARCA` aceptado como sinónimo y devuelto como `VENTAS`, `proposito_sin_guia` (422), nombre >40 y tono >60 → 422,
  auditoría con los campos cambiados, el token nunca sale.
- [ ] **C-07 (FR-17, FR-24) Foto y notas de voz del asistente.** **Archivos:** `conversationclient/ArchivosDelAsistente.java`
  (nuevo) y las rutas en `NumerosWhatsAppController.java`. **Prueba:** IT con `BotFalsoHttp`: subir foto, subir 5 notas y la
  sexta → 409 `demasiadas_notas`, audio de más de 16 MB → 400, tipo no permitido → 400, quitar, escuchar; un 409 de revisión
  del bot se reintenta una vez; el archivo se sirve solo con la clave del panel.
- [ ] **C-08 Contrato y espejo.** **Archivos:** pruebas de contrato del CRM (validar que las respuestas reales coinciden con
  `openapi-crm.yaml`), `README` del módulo `marcas` si lista las rutas. **Prueba:** la suite de contrato en verde.
- [ ] **C-09 Suite del carril.** `./mvnw -B -ntp verify` con `pesado.sh`, sin `TEST_CRM_JDBC_URL` (H2, como el CI) y con él
  (15435). **Prueba:** todo verde; los IT que vacían la base usan 15435, nunca 5433/5434.

## Carril Bot (Python) — `conversation-service/`

- [ ] **B-01 (FR-11, FR-17) Migración 035.** **Archivo:** `migrations/035_marcas_numeros_asistente.sql` (sección 2 del plan;
  confirmar que 035 sigue libre en `main`). **Prueba:** `tests/integration/test_numeros_migracion.py` ampliado: `MARCA`→`VENTAS`
  con la guía intacta, `EVENTOS` igual, columnas nuevas nulas o `[]`, constraint con los cuatro valores, tope de 5 notas.
- [ ] **B-02 (FR-11, FR-14, FR-17) API y dominio de números.** **Archivos:** `src/renaser_conversacion/api/numeros.py`,
  `dominio/numeros.py`. **Prueba:** `tests/integration/test_numeros.py`: los cuatro propósitos, `MARCA` entra y se guarda
  `VENTAS`, `proposito_sin_guia`/`marca_sin_guia`, campos del asistente, revisión desactualizada → 409, auditoría, token
  nunca en la respuesta.
- [ ] **B-03 (FR-18, FR-19, FR-21) `{asistente}` al despachar.** **Archivos:** `dominio/asistente.py` (nuevo),
  `workers/envios.py` (`Despachador.una_vez`), y `dominio/bandeja.py` solo si `mensaje` no admite `UPDATE`. **Prueba:**
  `tests/unit/test_asistente.py` (texto, botones, pie, sin nombre → «el asistente», plantilla intacta, sin variable →
  contenido idéntico) y `tests/integration/test_numeros_envios.py` (el envío sale resuelto y el historial lo guarda
  resuelto).
- [ ] **B-04 (FR-05, FR-06) Marca y cerebro por número.** **Archivos:** `dominio/numero_catalogo.py` (`recortar_a_numero` y
  `separar_marca`), `workers/cola.py` (`tomar`). **Prueba:** `tests/unit/test_numero_catalogo.py`: la FAQ de la marca A no
  llega a un número de la marca B ni a uno sin marca, con uno y con varios números; la publicación `MARCA` correcta queda en
  `turno["marca"]`; las generales siguen en el principal; sin marcas el resultado es idéntico al de hoy.
- [ ] **B-05 (FR-07, FR-13, FR-16) Motor por guía para los tres propósitos.** **Archivos:** `workers/turnos.py`
  (`_es_marca` → `_por_guia`, `preguntas` del cerebro), `dominio/generico.py` (`cerebro_de`). **Prueba:**
  `tests/unit` del motor: responde con el cerebro de su marca, solo con la guía si no hay cerebro, deriva sin dato, nunca
  usa preguntas de otra marca; `EVENTOS` sin cambios (las pruebas existentes de menú, recorridos y captación siguen verdes).
- [ ] **B-06 (FR-08, FR-22, FR-23) Contexto del coordinador y bienvenida con asistente.** **Archivos:**
  `agentes/coordinador.py` (contexto `marca` y `asistente`, una línea en `INSTRUCCIONES`), `dominio/menu.py`
  (bienvenida por defecto con `{asistente}` solo si hay nombre y no hay bienvenida propia). **Prueba:** unitarias: sin
  nombre la bienvenida es `BIENVENIDA` exacta; con nombre dice «Soy {asistente}»; con bienvenida propia manda la propia; el
  contexto del coordinador lleva voz y tono como datos.
- [ ] **B-07 Suite del carril.** `scripts/verificar.sh` (Ruff y pytest unit/integration/contract) con `pesado.sh`.
  **Prueba:** verde; los de integración con Postgres de ensayo 15435.

## Carril Consola (Angular) — `crm-ui/src/app/`

- [ ] **U-01 (FR-01, FR-02) Servicios y modelos.** **Archivos:** `core/marcas/marcas.ts`, `core/conocimiento/faq-api.ts`,
  `core/numeros/numeros-api.ts` (y sus `.spec.ts`), regeneración de `core/api/generated` si está versionado.
  **Prueba:** Vitest: URLs, cuerpos, parseo y mensajes de error (`proposito_sin_guia`, `demasiadas_notas`,
  `archivo_invalido`).
- [ ] **U-02 (FR-01, FR-02) Identidad de la marca.** **Archivos:** `features/marcas/marca-detalle.ts` (sección Identidad: logo
  y voz), `features/marcas/marcas-page.ts` (logo en la tarjeta). **Prueba:** `marca-detalle.spec.ts` y `marcas-page.spec.ts`:
  subir y quitar logo, voz con contador y límite de 2000, marca archivada deshabilitada, tarjeta con logo o con iniciales.
- [ ] **U-03 (FR-03, FR-10) Cerebro de la marca.** **Archivos:** `features/marcas/marca-detalle.ts` (sección Cerebro; si
  crece, un componente propio `features/marcas/cerebro-marca.ts`), reutilizando los campos de `features/settings/faq-bot.ts`.
  **Prueba:** Vitest: la lista se pide con `marcaId`, crear, editar, retirar, aviso «Sin cerebro», no mezcla las generales.
- [ ] **U-04 (FR-12, FR-13, FR-15) Marca y propósito del número.** **Archivos:** `features/settings/numeros-whatsapp.ts`,
  `features/settings/guias-por-proposito.ts` (nuevo). **Prueba:** `numeros-whatsapp.spec.ts`: el selector de marca llama a
  `PUT /api/admin/cuentas-meta/whatsapp/{id}/marca`, los cuatro propósitos, la guía sugerida solo si la guía está vacía, el
  error de guía obligatoria para `VENTAS`, `SEGUIMIENTO` y `SOPORTE`, y que los textos sugeridos no llevan nombres de marca.
- [ ] **U-05 (FR-17, FR-20, FR-24) Asistente del número.** **Archivos:** `features/settings/numeros-whatsapp.ts` (bloque
  Asistente: nombre, tono, foto, notas con reproductor y quitar). **Prueba:** Vitest: límites de 40 y 60, foto y notas
  (subir, quitar, sexta nota rechazada), solo viaja lo que cambió.
- [ ] **U-06 Suite del carril.** `npm test` y `ng build` con `pesado.sh`, y accesibilidad básica (etiquetas, foco, mensajes
  con `role`). **Prueba:** verde.

## E2E y cierre (después de los tres carriles)

- [ ] **E-01 (AC-01, AC-02, AC-04, AC-05) Escenario `marcas-numeros` del bot y el CRM.** **Archivo:**
  `conversation-service/tools/probar_integracion_crm.py` (`probar_marcas_numeros` y la rama `["marcas-numeros"]`), con los
  casos M1 a M8 del plan, evento gratuito y de pago, bases de ensayo 15434/15435 y canal falso. **Prueba:**
  `python conversation-service/tools/probar_integracion_crm.py marcas-numeros` termina en `APROBADO` con todos los casos.
- [ ] **E-02 (AC-01) Playwright de la consola.** **Archivo:** `e2e/playwright/tests/marcas-numeros.spec.ts` y su entrada en
  `e2e/playwright/correr-grupos.sh` si agrupa por tema. **Prueba:** `e2e/playwright/correr-grupos.sh` en verde: crear la
  marca, logo, voz, pregunta de cerebro, asignar número, propósito, nombre del asistente.
- [ ] **E-03 (AC-06) No romper lo que ya funciona.** Inscripción desde landing, QR, check-in y recordatorios, en evento
  gratuito y en evento de pago (los escenarios existentes del probador y de Playwright). **Prueba:** sin diferencias.
- [ ] **E-04 (AC-06, AC-07) Verificación independiente.** `~/.config/renaser-e2e/herramientas/pesado.sh scripts/verificar.sh`
  en 0; el agente `verificador` revisa que V68 y 035 solo agreguen columnas y valores, que no haya texto de marca en el
  código y que las campañas con «Valeria» no cambien. **Prueba:** informe del verificador sin hallazgos abiertos.
- [ ] **E-05 (AC-08) Videos.** Uno por requisito (C1, C2, C3), máximo 2 minutos, con la prueba pasando.
- [ ] **E-06 Registros y PR.** `.arnes/PROGRESO.md`, `.arnes/funcionalidades.json`, evidencia en el PR; Ricardo aprueba y
  fusiona. Las respuestas de Kelin (Q1 a Q5 de `spec.md`) se registran en una nota de aclaración si cambian algo.

## Dependencias entre tareas

- T00 → todos los carriles.
- Dentro del CRM: C-01 → C-02/C-03/C-04 → C-05; C-06 → C-07; C-08 y C-09 al final.
- Dentro del bot: B-01 → B-02; B-03 y B-04 son independientes entre sí; B-04 → B-05 → B-06; B-07 al final.
- Dentro de la consola: U-01 → U-02/U-03/U-04 → U-05; U-06 al final.
- E-01 a E-06 esperan a los tres carriles. Orden de despliegue: bot (035) → CRM (V68) → consola.
