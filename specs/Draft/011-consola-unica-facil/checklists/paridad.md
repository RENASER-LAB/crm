# Lista de paridad: bandeja aparte (8443) → consola azul

**Para qué**: FR-009, SC-004 y SC-009. Es la **puerta** del retiro (T052): `conversation-ui/`, el puerto 8443 y
sus variables no se borran hasta tener **34/34** marcadas aquí, cada una con su evidencia.
**Fuente**: [research R1](../research.md#r1-inventario-función-de-la-bandeja-blanca--destino-en-la-consola-azul)
(las 34 funciones, con la evidencia de dónde está cada una hoy). **Cómo se recorre**: [quickstart §3](../quickstart.md)
con el bot en local y una conversación derivada, sin abrir la bandeja aparte.

Abreviaturas: `UI/` = `crm-ui/src/app/`. «Reutilizar» = ya existe en la azul y cambia de fuente; «Agregar» = se
suma a una pantalla azul que ya existe; «No hace falta» = se comprueba que la consola funciona sin ella.

Cómo se marca: `[x]` en «Comprobada» y, en «Evidencia», qué se hizo y dónde se vio (Q del quickstart, prueba o
commit). Cuenta: `grep -c '| \[x\] |' specs/Draft/011-consola-unica-facil/checklists/paridad.md` → 34.

## Las 34 funciones

| # | Función de la bandeja aparte | Destino en la consola azul | Cómo se comprueba | Comprobada | Evidencia |
|---|---|---|---|---|---|
| 1 | Entrar y salir por operador (`POST/DELETE /v1/sesion`) | **No hace falta** (FR-007): se entra con la clave del panel; el CRM actúa con la credencial de servicio en nombre de «consola» | Q7: «Conversaciones» atiende sin otro usuario | [x] | Q7: se entró con la clave del panel y «Conversaciones» atendió (tomar, responder, resolver) sin otro usuario ni campo de clave; en la base del bot `auditoria` registra `atencion:tomar` y `mensaje:manual` con `operador_id` = el de `consola` |
| 2 | Restaurar la sesión y rotar el CSRF | **No hace falta**: el navegador no lleva cookie del bot | Q7: recargar la consola sigue atendiendo sin pedir nada | [x] | Q7: recargar `/conversaciones` sigue atendiendo sin pedir nada (0 campos de clave); el navegador no lleva cookie del bot |
| 3 | Vistas y botones según los permisos del operador | **No hace falta**: un solo rol de consola; la credencial fija los permisos; si el bot niega, se ve el error en llano | Q4/Q7: un rechazo del bot se muestra, no se esconde | [x] | Q4: el rechazo del bot (`responsable_ajeno`, revisión cambiada) se ve en llano en el hilo: «La tiene otra persona, fuera de esta consola…» y «La conversación cambió mientras tanto…» |
| 4 | Cuentas y «bot pausado» (`GET /v1/cuentas`) | **Agregar** «Bot pausado» al estado del canal del lateral (`UI/app.ts`, `UI/app.html`, `/api/bandeja/estado`); sin selector de cuenta | Pausar la cuenta en el bot → el lateral dice «Bot pausado» | [x] | `cuenta_canal.bot_pausado=true` en el bot → el lateral dice «WhatsApp · Bot pausado» (al recargar); al reanudar, «En prueba» (caché del proxy 30 s) |
| 5 | Lista con cursor y «Cargar más» | **Reutilizar** la lista de «Conversaciones», pestaña Bandeja, con `/api/bandeja/conversaciones` y «Cargar más» por cursor (`conversation-list.ts`, `UI/core/conversaciones/bandeja-api.ts`) | Q1: más de una página de conversaciones | [x] | Q1: «Las atiende el bot» con 32 conversaciones muestra 30 y «Cargar más»; tras pulsarlo, las 32 |
| 6 | Sondeo cada 5 s, en pausa durante una acción incierta | **Reutilizar** el sondeo de la lista, a 5 s en Bandeja y con la misma pausa (`conversation-list.ts`) | Q1: una conversación nueva aparece sola en < 10 s | [x] | Q1: una conversación nueva aparece sola en «Las atiende el bot» en 3,7 s (sondeo de 5 s); pausa durante acción incierta: `bandeja.spec.ts` |
| 7 | Filtro por estado (AUTOMATICA, PENDIENTE_HUMANO, TOMADA, CERRADA) | **Agregar** chips en llano: «Esperan a una persona», «Tomadas», «Las atiende el bot», «Resueltas» (`UI/core/conversaciones/filtros.ts`) | Cada chip filtra lo suyo y queda en la URL | [x] | Chips en llano «Esperan a una persona», «Tomadas», «Las atiende el bot», «Resueltas», «Postulantes», «Todas»; cada uno filtra su estado y queda en la URL (`?vista=bot`, `tomadas`, `resueltas`, `postulantes`) |
| 8 | «Pendientes» (`pending=true`) | **Reutilizar** el chip «Por atender» como «Esperan a una persona», por defecto (`filtros.ts`) | Q1: abre filtrada en las que esperan | [x] | Q1: `/conversaciones` abre con «Esperan a una persona» activo y sus 3 filas |
| 9 | «Postulantes» (`postulantes=solo`) | **Agregar** chip «Postulantes»; viaja en la paginación (`filtros.ts`, `conversation-list.ts`) | Conversación de postulante de EX: sale solo con el chip | [x] | Conversación de postulante (`postulante=true`): no sale en «Las atiende el bot» y sí en «Postulantes» (`?vista=postulantes`); el filtro viaja en la paginación (`filtros.spec.ts`) |
| 10 | Búsqueda por teléfono (`search=`) | **Reutilizar** la búsqueda; en Bandeja busca por teléfono (`filtros.ts`) | Buscar los últimos dígitos de una persona de prueba | [x] | Buscar «100001» deja solo a «Rosa Paridad» (`?q=100001`) |
| 11 | Fila: teléfono, hora, estado, «A tu cargo» | **Reutilizar** la fila con el nombre del contacto del CRM (lo pone el proxy) y el estado con `shared/ui/etiqueta` | Q1: la fila muestra nombre (o teléfono), hora, estado y responsable | [x] | Q1: filas «Rosa Paridad · hace 2 min · Espera a una persona · +51 911 100 001» (nombre del CRM) y «+51 911 100 002 · Tomada · Otra persona» |
| 12 | Historial paginado y «Ver mensajes anteriores» | **Reutilizar** el hilo y agregarle el cursor (`conversation-list.ts`) | Conversación larga (harness): «Ver mensajes anteriores» trae los viejos | [x] | Conversación de 66 mensajes: abre con 50 y «Ver mensajes anteriores» trae los viejos (64 en pantalla, el primero es el inicial) |
| 13 | Cuerpo del mensaje por tipo (texto, botones, medios) | **Reutilizar** la burbuja con el `content` del bot (`UI/features/conversations/presentacion.ts`) | Q2: texto, botón e imagen se ven bien; el HTML no se interpreta | [x] | Q2: texto con `<b>`/`<img onerror>` se ve literal (0 elementos HTML en el hilo); menú del bot con sus botones («📅 Próximos eventos · 📝 Inscribirme · 🙋 Una persona») e imagen («Imagen») |
| 14 | Estado de ejecución y entrega | **Reutilizar** el sitio en la burbuja con Enviando, Aceptado, Entregado, Leído, «No salió», «Sin confirmar» (icono y texto) | Q2: Aceptado → Entregado → Leído con el canal falso | [x] | Q2: «Enviando…» al instante → «… Enviando» en el hilo → «✓ Aceptado» (2,9 s) → «✓✓ Entregado» y «✓✓ Leído» con los acuses firmados del canal falso |
| 15 | Tomar (`POST …/atencion {TOMAR}`) | **Agregar** «Tomar» en la cabecera del hilo (`UI/features/conversations/atencion.ts`) | Q1/Q2: tomar baja el contador | [x] | Q1/Q2: «Tomar» cambia a «Tomando…» al pulsar y el contador baja de 3 a 2 (menú y título «(2)») |
| 16 | Devolver al bot | **Agregar** «Devolver al bot» (`atencion.ts`) | Devolver una tomada: vuelve a «Las atiende el bot» | [x] | «Devolver al bot» deja la conversación en «La atiende el bot» con el aviso «Volvió al bot: él sigue atendiendo» |
| 17 | Resolver (CERRAR) | **Agregar** «Resolver» con confirmación dentro de la página (`atencion.ts`) | Resolver pide confirmar en línea y pasa a «Resueltas» | [x] | «Resolver» pregunta en la página «¿Dar por resuelta? Si vuelve a escribir, aparecerá otra vez.» (sin diálogo del navegador); confirmada pasa a «Resueltas» |
| 18 | «Verificar acción» si se perdió la respuesta | **Agregar**: reintenta con la misma clave y la misma revisión (`atencion.ts`, `responder.ts`) | Cortar la red al tomar o enviar → «Verificar» no duplica | [x] | Respuesta perdida a propósito (la petición llega al bot y se corta la vuelta): «Verificar» repite con la MISMA clave (2 peticiones, 1 clave) y en el bot hay 1 comando de toma y 1 envío |
| 19 | Avisos en el hilo (ventana, esperando, «la tiene otra persona», errores) | **Agregar** lo que falta al bloque de avisos del hilo (`conversation-list.ts`) | Q3 y Q4: cada aviso aparece en llano | [x] | Q3/Q4: en el hilo, «Espera a una persona desde hace N min», ventana «Se le puede escribir hasta…» / «Pasaron más de 24 horas…», «La tiene otra persona…» y los errores, en llano |
| 20 | Responder texto (`POST …/mensajes`) | **Reutilizar** Responder (respuestas rápidas, Enter, contador, «Enviando…») con el cuerpo `SolicitudEnvio` (`responder.ts`) | Q2: la respuesta llega a la persona (canal falso) | [x] | Q2: Responder con Enter, contador «64/4096» y burbuja «Enviando…»; la respuesta llega al canal falso (`envio` MANUAL ACEPTADO) |
| 21 | Ventana de 24 h | **Reutilizar** el aviso de ventana de `responder.ts` con `window_until` del bot; fuera de ventana, solo plantillas aprobadas de servicio (FR-002) | Q3 | [x] | Q3: tomada con el último mensaje de hace 25 h: caja de texto deshabilitada, explica por qué y ofrece solo «Seguimiento atencion» (SERVICIO; la CAMPANA no sale); «Enviar plantilla» → Aceptado; texto libre por el proxy → `ventana_cerrada` |
| 22 | Idempotencia (UUIDv7 e `Idempotency-Key`) | **Agregar** `UI/shared/id.ts` y usarlo en toda escritura | Prueba de `id.spec.ts` y reintento sin duplicar (fila 18) | [x] | `shared/id.spec.ts` (formato y orden) y reintentos sin duplicar de las filas 18 y 31 (misma `Idempotency-Key`) |
| 23 | Revisión esperada y 409 sin perder el borrador | **Agregar** `expected_revision`; con 409 recarga y conserva lo escrito (`responder.ts`, `atencion.ts`) | Cambiar la conversación desde el bot mientras se escribe → 409 y el borrador sigue | [x] | La persona escribió mientras se redactaba: «La persona escribió algo nuevo. Léelo y vuelve a pulsar «Enviar».» y el borrador sigue en la caja |
| 24 | Mensajes de error por código del bot | **Reutilizar** el patrón de `errorLegible` con los códigos del bot (`presentacion.ts`) | Q3/Q4: `ventana_cerrada` y `responsable_ajeno` en llano | [x] | Q3/Q4: `responsable_ajeno` → «La tiene otra persona…»; `ventana_cerrada` (el bot responde 409 por el proxy) → texto de plantilla aprobada (`presentacion.spec.ts`) |
| 25 | Franja: pendientes, «más de 15 min», fuera de horario de Lima | **Agregar** demoradas y horario a la cabecera de «Conversaciones» y a la campana (`UI/features/conversations/avisos.ts`, `UI/app.html`) | Una pendiente de hace 20 min y una consulta a las 23:00 de Lima | [x] | Reloj del navegador a +20 min: franja «1 conversación espera a una persona · 1 con más de 15 min», fila «Espera hace 26 min» y campana igual; a las 23:00 de Lima suma «Fuera del horario de atención (08:00–20:00, hora de Lima)» |
| 26 | «(N)» en el título de la pestaña | **Reutilizar** `tituloConContador` (`UI/core/conversaciones/atencion-pendiente.ts`) | Q1: el título muestra «(3)» | [x] | Q1: el título pasa a «(3) Renaser CRM» y baja a «(2)» al tomar |
| 27 | Contador de pendientes (menú, campana, menú móvil, Inicio) | **Reutilizar** `AtencionPendiente` con `/api/bandeja/pendientes` cada 5 s (SC-005) | Q1: menú, campana y título en «3» en < 10 s; baja a «2» al tomar | [x] | Q1: menú, campana («Avisos: 3 necesitan a una persona») y título en «3» a los 5,0 s de que la tercera persona lo pidió; barra del celular «Conversaciones 2» e Inicio «Conversaciones esperando 2» |
| 28 | Nombre del responsable | **Agregar** «Consola del equipo» si es el operador `consola`, «Otra persona» si no (`presentacion.ts`) | Q4: tomada por otro operador → «Otra persona» | [x] | Q4: tomada desde el bot por `otra-persona` → cabecera y fila «Tomada · Otra persona»; las de la consola, «Consola del equipo»; no se envió nada (0 envíos) |
| 29 | Crear seguimiento desde la conversación (`POST /v1/seguimientos`) | **Agregar** «Programar seguimiento», que abre el seguimiento en la ficha (`UI/features/contactos/seguimientos-persona.ts`) | Q8 | [x] | Q8: «Programar seguimiento» en la conversación abre `/contactos/<id>?seguimiento=nuevo&conversacion=<id>` con el formulario abierto |
| 30 | Lista de seguimientos (abiertos y vencidos) | **Agregar** a la ficha de contacto; los vencidos, tarjeta en Inicio (`contacto-ficha.ts`, `inicio-page.ts`) | Q8: aparece en la ficha y, vencido, en Inicio | [x] | Q8: aparece en la ficha («Lo atiende la consola · Vence el jue…»); con el reloj a +2 días, Inicio muestra «Seguimientos vencidos 2» (enlazan a la conversación en Bandeja: el proxy aún no pone el contacto en la lista de todo el equipo) |
| 31 | Acciones de seguimiento (asignar, liberar, resolver, cancelar, reprogramar, verificar) | **Agregar** a la ficha, mismo componente (`seguimientos-persona.ts`) | Q8: cada acción una vez; reprogramar solo a futuro | [x] | Q8: «Dejar sin responsable», «Lo atiendo yo», «Cambiar fecha» (al pasado: «Elige una fecha que todavía no haya pasado.»; a futuro, guardada), «Marcar como hecho» y «Cancelar» con confirmación en la tarjeta; «Verificar» con la misma clave |
| 32 | Conocimiento FAQ (`POST /v1/publicaciones`) | **Agregar** a Ajustes, «Lo que el bot sabe en general», guardado en el CRM y publicado por su feed (`UI/features/settings/faq-bot.ts`) | Q9: el bot la usa en ≤ 60 s y dice «El bot ya la conoce» | [x] | Q9: Ajustes → «Lo que el bot sabe en general» → «¿Tienen estacionamiento?»: «El bot ya la conoce» a los 41 s y por WhatsApp el bot respondió con esa respuesta |
| 33 | Conocimiento de EVENTO y CAMPANA (mismo formulario) | **No hace falta**: ya lo publica el CRM, «Lo que el bot sabe» del evento (FR-007a) | Q13: el bot reconoce el evento publicado sin pasar por la bandeja | [x] | ESC `--con-evento` 112/112: el bot reconoce el evento publicado por el feed del CRM, sin pasar por la bandeja |
| 34 | Métricas del bot (`GET /v1/metricas`) | **Agregar** a KPIs, sección «El bot», con `/api/bandeja/metricas`; costo desconocido = «sin dato» (`UI/features/kpis/kpis-page.ts`, `UI/core/kpis/kpis.ts`) | Q10 | [x] | Q10: KPIs → «El bot» con `/api/bandeja/metricas` (200): 40 conversaciones, 6 pasadas a una persona, 815 ms, «0.0217 USD · Todas las respuestas tienen su costo registrado»; costo desconocido = «sin dato» en `kpis-page.spec.ts` |

**Total**: 34/34 comprobadas (14/10/2026, recorrido abajo). (13 se reutilizan, 17 se agregan y 4 no hacen falta: R1.)

## Línea base

Antes de tocar código, en `integracion/local` (`3300773`, rama `011/f5-despliegue`), el 14/10/2026. Bases de ensayo
de `deploy/conversation-compose.yaml` (bot 15434, CRM 15435); nunca 5433/5434.

| Puerta | Comando | Resultado |
|---|---|---|
| MVN | `TEST_CRM_JDBC_URL='jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm' ./mvnw -Dspring.test.context.cache.maxSize=4 -Dspring.datasource.hikari.maximum-pool-size=4 verify` | **BUILD SUCCESS**: 805 unitarias + 556 de integración (contra 15435), 0 fallos, 0 errores, 0 omitidas; 3 min 24 s |
| NG | `npm --prefix crm-ui test -- --watch=false` | **En verde**: 109 archivos, 1430 pruebas; 32 s |
| PY | `cd conversation-service && TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation uv run pytest` | **530 aprobadas, 1 fallo preexistente** (ver abajo); 2 min 16 s |
| PY sin base | `(cd conversation-service && uv run pytest)`, tal cual el quickstart | 250 aprobadas, 280 saltadas (piden `TEST_DATABASE_URL`), el mismo fallo preexistente |
| ESC sin evento | `uv run python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar --llaves …/.keys/dev-ed25519.json --clave-modelo-de …/.env` (tras `./mvnw -q -DskipTests clean package`; DeepSeek real) | **112/112 sin fallas**; 5 min 14 s |
| ESC con evento | lo mismo con `--con-evento` | **112/112 sin fallas**; 6 min 4 s |

Fallos que ya estaban antes de la spec 011 (no los causa ningún frente):

- **PY**, `tests/contract/test_openapi.py::test_openapi_completo_resuelve_referencias_y_conserva_contrato_crm_anterior`:
  `contracts/openapi-crm.yaml:22` (`GET /l/{codigo}/`, respuesta 404) escribe `{ description: Sin versión aprobada,
  archivada o no existe }` sin comillas dentro de un mapa en línea; YAML corta en la coma y el validador ve una clave
  `archivada o no existe`. Viene de `60efa70` (spec 010, ya en `main`). Arreglo: poner la descripción entre comillas.
  El archivo es de F1 (T002 lo reescribe).
- No es un fallo, pero engaña: sin `TEST_DATABASE_URL`, `uv run pytest` salta 280 pruebas con PostgreSQL. La puerta
  PY se corre siempre con la base 15434.
- Bases compartidas entre frentes: cada corrida con base empieza con `DROP SCHEMA IF EXISTS crm CASCADE` en 15435
  (si otro frente dejó ahí una migración que la rama no tiene, Flyway falla con «applied migration not resolved
  locally»). Esta línea base no tuvo ese choque (MVN en verde a las 13:06; los escenarios borran el esquema al
  empezar).

## Con los cinco frentes juntos (rama `011/cierre`, Fase A, 14/10/2026)

Desde `integracion/local` (`0dd58bd`, F1–F5 fusionados) y los ajustes entre frentes (`71fe638`, `0130785`):
Inicio abre la Bandeja como la campana, un solo `nuevoId` (`shared/id.ts`), la prueba del lateral sin «Base de
conocimiento», y `BandejaControllerIT` estable.

**Los 2 fallos de `BandejaControllerIT`** (`pendientesCuentaHasta100YMuestraPocas` → 503 y
`cualquierOtraRutaEs404SinLlamarAlBot`) no venían de F3/F4 ni del contexto de Spring: el bot falso de la prueba es
un `HttpServer` sin ejecutor, que atiende **una petición a la vez**. El caso de timeout de
`credencialRechazadaEs502YCaidaEs503NuncaUn401` deja su respuesta durmiendo 1,5 s después de que el CRM ya dio
503 a los 700 ms; la prueba que JUnit corre a continuación queda en cola detrás de ese sueño, agota sus 700 ms y
recibe 503, y su petición atrasada cae en `RECIBIDAS` de la prueba siguiente (por eso «sin llamar al bot» veía
una llamada). Dependía del orden de los métodos, que cambió al sumar pruebas. Arreglo: un hilo virtual por
petición en el bot falso; la prueba no se tocó.

| Puerta | Resultado |
|---|---|
| MVN | **BUILD SUCCESS**: 838 unitarias + 601 de integración (15435), 0 fallos, 0 errores, 0 omitidas; 2 min 8 s |
| NG | **En verde 3 de 3**: 123 archivos, 1582 pruebas (16,5 s · 16,7 s · 15,6 s) |
| Build de la consola | `npm --prefix crm-ui run build` correcto; el aviso de presupuesto de `app.scss` (8,76 kB > 6 kB) ya estaba |
| PY (15434) | **541 aprobadas**, 0 fallos; 2 min 10 s (el fallo de `openapi-crm.yaml` de la línea base lo arregló F1) |
| LST | **69 pruebas en 7 archivos** en verde (necesita `npm ci` también en `landing-service/sitio`: el editor carga `@astrojs/compiler-rs` de ahí) |
| ESC sin evento | **112/112**; 4 min 55 s |
| ESC con evento | **112/112**; 5 min 14 s |

## Recorrido de la paridad (T051, 14/10/2026)

En `011/cierre` (tras la Fase A), sin abrir la bandeja aparte. Pila local: bot (API `:18121` + worker, esquema
propio `paridad011` en 15434, DeepSeek real, canal falso), CRM `java -jar` en perfil **dev** en `:18180` contra
15435 con `RENASER_CONVERSACION_BANDEJA_*` encendida (operador `consola` y credencial de servicio de 365 días
creados como en `deploy/chatbot-una-base.md`, más un operador `otra-persona` para Q4), y la consola con
`ng serve` en `:14280` (proxy a `:18180`). Las personas son el harness: mensajes y acuses firmados al webhook del
bot. Los recorridos son scripts de Playwright (Chromium, 1366×768 y 390×844) que leen la pantalla y la base.

- **Q5 (CRM caído)**: con el CRM parado, 5 mensajes de una persona: el bot respondió a los tres primeros (el
  tercero pidió persona y quedó `PENDIENTE_HUMANO`; con una persona pedida el bot ya no contesta, como siempre).
  Al volver el CRM, la conversación estaba en «Esperan a una persona» con los 5 entrantes en el historial.
- **Q6 (Historial)**: pestaña «Historial» de solo lectura («Mensajes del bot antiguo… desde el 13 de octubre se
  atiende en «Bandeja»»), sin caja de respuesta.
- **Q7**: `select accion, datos->>'operador_id' from conversacion.auditoria` → `atencion:tomar` y
  `mensaje:manual` con el id del operador `consola`.
- Diferencias con el quickstart: en Q4 la consola no puede escribir un borrador antes de tomar (la caja está
  deshabilitada mientras espera), así que «el borrador se conserva» se comprobó en la fila 23; y los seguimientos
  vencidos de Inicio enlazan a la conversación en Bandeja, no a la ficha (fila 30): el bot no tiene una consulta de
  conversación por id con la que el proxy pueda poner el contacto en la lista de todo el equipo.

## Cierre (T055, 14/10/2026, tras el retiro)

Rama `011/cierre` con T028, T052–T054 y T039. Q11–Q18 en la misma pila local (Playwright y Maestro):

- **Q11**: «Nuevo evento» con 8 filas «valor · Cambiar», sin términos prohibidos; fecha pasada → «Esa fecha ya pasó.»
  junto al campo sin borrar lo escrito; «Crear» → «Creando…» al instante y en 1,6 s la pestaña Campañas.
- **Q12**: `alta-evento.spec.ts` («si se cae la conexión, lo escrito y la clave quedan: el reintento no duplica») y
  `AltaCampanaIT` (reintento sin duplicar). No se probó cerrando la pestaña de verdad.
- **Q13**: «Aprobar» las dos landings → «Todo listo» → «Aprobar y publicar» → «Sí, publicar ahora» → «El bot ya lo
  reconoce» a los 55 s; el texto del enlace de WhatsApp (`(c:…)`) de una persona de prueba: el bot da la campaña, y
  con «Quiero inscribirme», el nombre y «Acepto e inscribo» queda en `crm.asistente` del evento.
- **Q14**: `PublicarCampanaIT.dePago` y `lista-publicar.spec.ts` («pagando por su enlace»); no se recorrió a mano.
- **Q15**: «Preparar con IA» marcado por defecto; con los falsos de `dev` la landing y el flyer quedan listos en
  segundos (el avance en palabras pasa demasiado rápido para verlo; lo cubre `lista-publicar.spec.ts`). Generador
  apagado: `GeneradorLandingsTest`.
- **Q16**: «+ Otra landing» suma «Landing 2» al instante con su revisión.
- **Q17**: dos pestañas: la primera guarda («Campaña guardada.»), la segunda ve «Otra persona cambió esta campaña.
  Recarga para ver sus cambios.» y no pisa.
- **Q18**: R13 sin hallazgos (`transition: all`, `ease-in`, `scale(0)` solo en las pruebas que lo prohíben y en un
  comentario); con «reducir movimiento» los botones solo animan opacidad y color; 0 indicadores sin texto; a 1366 px
  ninguna de 9 pantallas desborda.
- **Maestro** (T039, contra el CRM en 15435): 9/10; 01, 02 y 03 pasan tras ajustarlos. Falla `05-plantilla-en-paso`
  al elegir una opción de un `<select>`, que Maestro web no hace (lo dice su README); esa pantalla no la tocó la 011.
- **Playwright** (casos de postulantes portados a la consola): 7/7.

| Puerta | Línea base | Fase A | Cierre |
|---|---|---|---|
| MVN | 805 + 556, verde | 838 + 601, verde (2 min 8 s) | **838 + 601**, 0 fallos (3 min 21 s) |
| NG | 109 archivos, 1430 | 123 archivos, 1582 (×3) | **123 archivos, 1582** (×4 en verde); build correcto |
| PY (15434) | 530 + 1 fallo previo | 541 | **541**, 0 fallos |
| LST | — | 69 / 7 archivos | **69 / 7 archivos** |
| ESC sin evento | 112/112 | 112/112 | **112/112** (5 min 22 s) |
| ESC con evento | 112/112 | 112/112 | **112/112** (5 min 22 s) |
