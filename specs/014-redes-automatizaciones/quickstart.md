# Quickstart: Automatizaciones de redes

Todo con canales falsos y motor de IA falso; nada contra 5433/5434 (bots 15434, CRM 15435); sin DeepSeek real. Los escenarios de Instagram y de Messenger de cada Q están en `conversation-service/evals/escenarios-redes.json` (`uv run python tools/escenarios_redes.py`).

## Línea base y cierre

Línea base medida el 15/10/2026 en `014/f5-infra` (desde `integracion/014`, 4e6619e + docs); **cierre** medido el 16/10/2026 en
`014/cierre`, con bases 15434/15435 y el candado compartido.

| Comando | Línea base (15/10) | Cierre (16/10) |
|---|---|---|
| `MVN` (`./mvnw clean verify`, `TEST_CRM_JDBC_URL` a 15435, esquema `crm` borrado antes) | no corrió (candado ocupado); `main` 4e6619e: 867 unitarias + 620 de integración | **880 unitarias + 667 de integración, BUILD SUCCESS** |
| `NG` (`npm --prefix crm-ui test` y `run build`) | 132 archivos, 1660 pruebas; build con el aviso de `app.scss` | **140 archivos, 1734 pruebas**; build correcto (mismos avisos de presupuesto) |
| Panel de landings (`npm --prefix landing-service/panel test`) | — | 7 archivos, 73 pruebas (requiere `npm ci` también en `landing-service/sitio`) |
| `PY` (`uv run pytest -q`, 15434) y `uv run ruff check` | 850 en verde; ruff limpio | **1218 en verde** (6 min 44 s; la línea base era anterior a integrar F1–F5); ruff limpio |
| `ESC0` (112 de WhatsApp, motor falso) | no corrió | **112/112** |
| Recorridos (spec 012, `evals/escenarios-recorridos.json`) | — | **28/28** (9 omitidos por falta de capacidades, como siempre) |
| Grupos (spec 013, `evals/escenarios-grupos.json`) | — | **14/14** |
| `ESCR` (71 de redes, `tools/escenarios_redes.py`) | 71 validados, sin portero | **71/71** (57 adversariales) |
| Playwright (mock de redes 3, recorrido local completo de redes 1, postulantes y publicar sin landing 8, grupos 1) | — | **13/13**; el recorrido local de redes (`correr-redes.sh`: consola → CRM → portero → bot, Meta falso) tarda 2,0 min |

## Pruebas de aceptación

| # | Qué | Cómo | Esperado |
|---|---|---|---|
| Q1 | «CATÁLOGO» en un reel (US1) | webhook falso de comentario «Catálogo!!! 😍» en la cuenta A, regla activa | 1 respuesta pública (variación aprobada), 1 DM con botón, interacción «coincidió», contacto de red con campaña y etiqueta; repetir ×10 no duplica; comentario de la propia cuenta, eco y eliminado no disparan |
| Q2 | Reglas y simulador (US3) | crear regla, simular «precio!!», «no quiero catálogo», «catalogos» | coincide / excluido por «no quiero» / no coincide (palabra exacta); el porqué se lee en pantalla |
| Q3 | Vínculo | tocar el botón a WhatsApp con `(r:token)`; reusar el token; token vencido | un solo vínculo con evidencia; reuso y vencido ignorados; sin token, sin vínculo |
| Q4 | Aislamiento (US2) | 3 cuentas de Instagram y 1 Página falsas, ráfaga de 2 000 en A, 1 comentario en B | B responde ≤ 60 s mientras A sigue en cola; A muestra «cupo agotado, reanuda a…» |
| Q5 | Salud y errores (US4) | token invalidado en la cuenta; DM con resultado incierto | cuenta «Requiere reconexión» con aviso; `INCIERTO` sin botón de reenvío ciego |
| Q6 | Continuidad (US5) | conversación de Instagram con recorrido, grupo por ciudad, «BAJA», toma humana, ventana cerrada | igual que WhatsApp; BAJA suprime a la persona vinculada en todos los canales |
| Q7 | Messenger (US6) | mismo escenario con `MessengerFalso` | mismas decisiones |
| Q8 | TikTok (US7) | cuenta sin acceso; luego con `dm_entrante` | «Solo enlace a WhatsApp» + QR con código; con acceso, solo responde a DM entrante dentro de 48 h |
| Q9 | Portero caído | parar el portero | WhatsApp sigue; al volver se recogen los eventos reintentados y el sondeo cubre el hueco |
| Q10 | CRM caído | parar el CRM | el portero usa la copia del catálogo; al volver el sobre se entrega sin duplicados |

## Lo que debe hacer el dueño

**Meta**
1. Confirmar que la clave de larga duración existente pertenece a la app correcta y que las cuentas de Instagram son profesionales.
2. Tener en la app de Meta a cada dueño de cuenta con rol (admin, desarrollador o probador); con eso basta el acceso estándar, sin revisión ni verificación del negocio (hoy no verificado). Cuentas de terceros: fuera de alcance.
3. Suscribir la URL de webhook del portero (`https://<dominio>/webhooks/instagram`) con el token de verificación; activar los campos `comments`, `messages`, `messaging_postbacks`, `messaging_seen` (y `mentions`); lo mismo para Messenger en `/webhooks/messenger`.
4. Publicar la URL de política de privacidad y la de eliminación de datos.
5. Pasar la app a «Live» cuando se quiera dejar el modo desarrollo. No hay piloto: la seguridad es el interruptor por cuenta y el arranque al 80 % del tope de Meta.
6. Decidir cuándo iniciar la verificación del negocio (solo si se quieren cuentas ajenas).

**TikTok**: crear/usar la cuenta de TikTok for Business, pedir acceso a la Business Messaging API (beta con aprobación) y avisar el resultado; mientras tanto TikTok = enlace/QR a WhatsApp.

**Infraestructura**: subir la instancia a `t3.medium` fuera de un día de evento, con la IP elástica primero (`deploy/subir-a-t3-medium.md`); guardar los secretos de las apps de Meta en el `.env` del servidor (nunca en el repo). Todo lo demás (compose, Caddy, bot, portero, alertas, respaldos) lo despliega el CI al fusionar a `main`: `docs/redes-automatizaciones.md` §1 y §2.

## Apéndice (F5): si algún día se pide revisión de app

`META_APP_REVIEW.md` de OpenReply sirve de plantilla: justificación por permiso y un video de 2–3 minutos con
conexión, regla, comentario real y DM recibido.
