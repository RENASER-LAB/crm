# Lista de paridad: bandeja aparte (8443) → consola azul

**Para qué**: FR-009, SC-004 y SC-009. Es la **puerta** del retiro (T052): `conversation-ui/`, el puerto 8443 y
sus variables no se borran hasta tener **34/34** marcadas aquí, cada una con su evidencia.
**Fuente**: [research R1](../research.md#r1-inventario-función-de-la-bandeja-blanca--destino-en-la-consola-azul)
(las 34 funciones, con la evidencia de dónde está cada una hoy). **Cómo se recorre**: [quickstart §3](../quickstart.md)
con el bot en local y una conversación derivada, sin abrir la bandeja aparte.

Abreviaturas: `UI/` = `crm-ui/src/app/`. «Reutilizar» = ya existe en la azul y cambia de fuente; «Agregar» = se
suma a una pantalla azul que ya existe; «No hace falta» = se comprueba que la consola funciona sin ella.

Cómo se marca: `[x]` en «Comprobada» y, en «Evidencia», qué se hizo y dónde se vio (Q del quickstart, prueba o
commit). Cuenta: `grep -c '| \[x\] |' specs/011-consola-unica-facil/checklists/paridad.md` → 34.

## Las 34 funciones

| # | Función de la bandeja aparte | Destino en la consola azul | Cómo se comprueba | Comprobada | Evidencia |
|---|---|---|---|---|---|
| 1 | Entrar y salir por operador (`POST/DELETE /v1/sesion`) | **No hace falta** (FR-007): se entra con la clave del panel; el CRM actúa con la credencial de servicio en nombre de «consola» | Q7: «Conversaciones» atiende sin otro usuario | [ ] | |
| 2 | Restaurar la sesión y rotar el CSRF | **No hace falta**: el navegador no lleva cookie del bot | Q7: recargar la consola sigue atendiendo sin pedir nada | [ ] | |
| 3 | Vistas y botones según los permisos del operador | **No hace falta**: un solo rol de consola; la credencial fija los permisos; si el bot niega, se ve el error en llano | Q4/Q7: un rechazo del bot se muestra, no se esconde | [ ] | |
| 4 | Cuentas y «bot pausado» (`GET /v1/cuentas`) | **Agregar** «Bot pausado» al estado del canal del lateral (`UI/app.ts`, `UI/app.html`, `/api/bandeja/estado`); sin selector de cuenta | Pausar la cuenta en el bot → el lateral dice «Bot pausado» | [ ] | |
| 5 | Lista con cursor y «Cargar más» | **Reutilizar** la lista de «Conversaciones», pestaña Bandeja, con `/api/bandeja/conversaciones` y «Cargar más» por cursor (`conversation-list.ts`, `UI/core/conversaciones/bandeja-api.ts`) | Q1: más de una página de conversaciones | [ ] | |
| 6 | Sondeo cada 5 s, en pausa durante una acción incierta | **Reutilizar** el sondeo de la lista, a 5 s en Bandeja y con la misma pausa (`conversation-list.ts`) | Q1: una conversación nueva aparece sola en < 10 s | [ ] | |
| 7 | Filtro por estado (AUTOMATICA, PENDIENTE_HUMANO, TOMADA, CERRADA) | **Agregar** chips en llano: «Esperan a una persona», «Tomadas», «Las atiende el bot», «Resueltas» (`UI/core/conversaciones/filtros.ts`) | Cada chip filtra lo suyo y queda en la URL | [ ] | |
| 8 | «Pendientes» (`pending=true`) | **Reutilizar** el chip «Por atender» como «Esperan a una persona», por defecto (`filtros.ts`) | Q1: abre filtrada en las que esperan | [ ] | |
| 9 | «Postulantes» (`postulantes=solo`) | **Agregar** chip «Postulantes»; viaja en la paginación (`filtros.ts`, `conversation-list.ts`) | Conversación de postulante de EX: sale solo con el chip | [ ] | |
| 10 | Búsqueda por teléfono (`search=`) | **Reutilizar** la búsqueda; en Bandeja busca por teléfono (`filtros.ts`) | Buscar los últimos dígitos de una persona de prueba | [ ] | |
| 11 | Fila: teléfono, hora, estado, «A tu cargo» | **Reutilizar** la fila con el nombre del contacto del CRM (lo pone el proxy) y el estado con `shared/ui/etiqueta` | Q1: la fila muestra nombre (o teléfono), hora, estado y responsable | [ ] | |
| 12 | Historial paginado y «Ver mensajes anteriores» | **Reutilizar** el hilo y agregarle el cursor (`conversation-list.ts`) | Conversación larga (harness): «Ver mensajes anteriores» trae los viejos | [ ] | |
| 13 | Cuerpo del mensaje por tipo (texto, botones, medios) | **Reutilizar** la burbuja con el `content` del bot (`UI/features/conversations/presentacion.ts`) | Q2: texto, botón e imagen se ven bien; el HTML no se interpreta | [ ] | |
| 14 | Estado de ejecución y entrega | **Reutilizar** el sitio en la burbuja con Enviando, Aceptado, Entregado, Leído, «No salió», «Sin confirmar» (icono y texto) | Q2: Aceptado → Entregado → Leído con el canal falso | [ ] | |
| 15 | Tomar (`POST …/atencion {TOMAR}`) | **Agregar** «Tomar» en la cabecera del hilo (`UI/features/conversations/atencion.ts`) | Q1/Q2: tomar baja el contador | [ ] | |
| 16 | Devolver al bot | **Agregar** «Devolver al bot» (`atencion.ts`) | Devolver una tomada: vuelve a «Las atiende el bot» | [ ] | |
| 17 | Resolver (CERRAR) | **Agregar** «Resolver» con confirmación dentro de la página (`atencion.ts`) | Resolver pide confirmar en línea y pasa a «Resueltas» | [ ] | |
| 18 | «Verificar acción» si se perdió la respuesta | **Agregar**: reintenta con la misma clave y la misma revisión (`atencion.ts`, `responder.ts`) | Cortar la red al tomar o enviar → «Verificar» no duplica | [ ] | |
| 19 | Avisos en el hilo (ventana, esperando, «la tiene otra persona», errores) | **Agregar** lo que falta al bloque de avisos del hilo (`conversation-list.ts`) | Q3 y Q4: cada aviso aparece en llano | [ ] | |
| 20 | Responder texto (`POST …/mensajes`) | **Reutilizar** Responder (respuestas rápidas, Enter, contador, «Enviando…») con el cuerpo `SolicitudEnvio` (`responder.ts`) | Q2: la respuesta llega a la persona (canal falso) | [ ] | |
| 21 | Ventana de 24 h | **Reutilizar** el aviso de ventana de `responder.ts` con `window_until` del bot; fuera de ventana, solo plantillas aprobadas de servicio (FR-002) | Q3 | [ ] | |
| 22 | Idempotencia (UUIDv7 e `Idempotency-Key`) | **Agregar** `UI/shared/id.ts` y usarlo en toda escritura | Prueba de `id.spec.ts` y reintento sin duplicar (fila 18) | [ ] | |
| 23 | Revisión esperada y 409 sin perder el borrador | **Agregar** `expected_revision`; con 409 recarga y conserva lo escrito (`responder.ts`, `atencion.ts`) | Cambiar la conversación desde el bot mientras se escribe → 409 y el borrador sigue | [ ] | |
| 24 | Mensajes de error por código del bot | **Reutilizar** el patrón de `errorLegible` con los códigos del bot (`presentacion.ts`) | Q3/Q4: `ventana_cerrada` y `responsable_ajeno` en llano | [ ] | |
| 25 | Franja: pendientes, «más de 15 min», fuera de horario de Lima | **Agregar** demoradas y horario a la cabecera de «Conversaciones» y a la campana (`UI/features/conversations/avisos.ts`, `UI/app.html`) | Una pendiente de hace 20 min y una consulta a las 23:00 de Lima | [ ] | |
| 26 | «(N)» en el título de la pestaña | **Reutilizar** `tituloConContador` (`UI/core/conversaciones/atencion-pendiente.ts`) | Q1: el título muestra «(3)» | [ ] | |
| 27 | Contador de pendientes (menú, campana, menú móvil, Inicio) | **Reutilizar** `AtencionPendiente` con `/api/bandeja/pendientes` cada 5 s (SC-005) | Q1: menú, campana y título en «3» en < 10 s; baja a «2» al tomar | [ ] | |
| 28 | Nombre del responsable | **Agregar** «Consola del equipo» si es el operador `consola`, «Otra persona» si no (`presentacion.ts`) | Q4: tomada por otro operador → «Otra persona» | [ ] | |
| 29 | Crear seguimiento desde la conversación (`POST /v1/seguimientos`) | **Agregar** «Programar seguimiento», que abre el seguimiento en la ficha (`UI/features/contactos/seguimientos-persona.ts`) | Q8 | [ ] | |
| 30 | Lista de seguimientos (abiertos y vencidos) | **Agregar** a la ficha de contacto; los vencidos, tarjeta en Inicio (`contacto-ficha.ts`, `inicio-page.ts`) | Q8: aparece en la ficha y, vencido, en Inicio | [ ] | |
| 31 | Acciones de seguimiento (asignar, liberar, resolver, cancelar, reprogramar, verificar) | **Agregar** a la ficha, mismo componente (`seguimientos-persona.ts`) | Q8: cada acción una vez; reprogramar solo a futuro | [ ] | |
| 32 | Conocimiento FAQ (`POST /v1/publicaciones`) | **Agregar** a Ajustes, «Lo que el bot sabe en general», guardado en el CRM y publicado por su feed (`UI/features/settings/faq-bot.ts`) | Q9: el bot la usa en ≤ 60 s y dice «El bot ya la conoce» | [ ] | |
| 33 | Conocimiento de EVENTO y CAMPANA (mismo formulario) | **No hace falta**: ya lo publica el CRM, «Lo que el bot sabe» del evento (FR-007a) | Q13: el bot reconoce el evento publicado sin pasar por la bandeja | [ ] | |
| 34 | Métricas del bot (`GET /v1/metricas`) | **Agregar** a KPIs, sección «El bot», con `/api/bandeja/metricas`; costo desconocido = «sin dato» (`UI/features/kpis/kpis-page.ts`, `UI/core/kpis/kpis.ts`) | Q10 | [ ] | |

**Total**: 0/34 comprobadas. (13 se reutilizan, 17 se agregan y 4 no hacen falta: R1.)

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
