# Bitácora del proyecto

Una entrada por sesión de trabajo relevante. La de `agent-service` tiene su propia bitácora en
`agent-service/docs/bitacora.md`.

---

## 2026-10-15 — Spec 014, frente F5: infraestructura, evaluación y documentación (fase 0)

**Hecho** (rama `014/f5-infra`, desde `integracion/014`; sin push ni PR)
- Decisión del dueño: producto completo, **sin piloto ni «medir 4 semanas»**; seguridad = interruptor por cuenta y arranque
  al 80 % del tope de Meta (`PORTERO_CUPO_INICIAL_PCT`). Quitado de la spec (supuestos 4 y 11), del quickstart y de la guía.
  Pendiente en archivos de otros frentes: `plan.md` (fases 1–2 y fila «2 Medir 4 semanas»), `research.md` (fila de riesgos) y
  `tasks.md` (T051, y el «modo prueba» por defecto de T030/`data-model.md`).
- CI (`desplegar.yml`): antes de actualizar el CRM copia a la instancia `compose.yaml`, `Caddyfile`, `crm.caddy`,
  `Caddyfile.chatbot` y los scripts de operación; valida; **recrea Caddy**; comprueba 401 en `/api/bandeja/estado`,
  `/api/admin/eventos` y `/api/asistentes` y 404 en `/interno/*`; si falla revierte y falla el job. Segunda comprobación
  desde fuera con reversión. Después, pruebas del bot (base desechable), imagen única bot+portero, bot (con vuelta atrás) y
  portero (parado si no queda sano), todos con `continue-on-error` porque no pueden tumbar al CRM. Sin pasos manuales.
- `deploy/`: servicio `portero` en los tres compose; rutas de Caddy (snippet `portero`: `/webhooks/{instagram,messenger,tiktok}`
  y `/oauth/*` al portero con cuerpo ≤ 1 MiB, `/interno/*` → 404); `desplegar.remoto.sh` + `ssm-ejecutar.sh`;
  `alertas.sh` (servicio caído, cola, atascos, cuenta sin token, respaldo viejo, disco); `respaldo-bot.sh` (esquema
  `conversacion` a S3 con retención); `instalar-tareas.sh` (cron idempotente); `subir-a-t3-medium.md`; variables nuevas en
  `conversation.env.ejemplo` (solo nombres).
- Evaluación: `evals/escenarios-redes.json` (71 escenarios, 57 adversariales, Instagram y Messenger),
  `tools/escenarios_redes.py` (corredor, comparación y vetos) y `tests/unit/test_rubrica_redes.py` (18 pruebas).
- Guía `docs/redes-automatizaciones.md`.

**Verificado**
- Local: `docker compose config -q` de los tres compose, `caddy validate` de los tres Caddyfile (imagen `caddy:2-alpine`),
  YAML del flujo, `bash -n` de los scripts, `desplegar.remoto.sh` con docker/curl falsos (bien, clave abierta, Caddy que no valida)
  y `alertas.sh` con docker falso; restauración de un volcado `-Fc -n conversacion` en una base de prueba.
- Línea base de la rama: ver `quickstart.md` §Línea base.

**Pendiente / riesgos**
- Nunca ejecutado contra la instancia real: el primer despliegue a `main` lo ejercita. El portero (`renaser_conversacion.portero`)
  no existe todavía en esta rama; el servicio queda parado si no hay módulo (continue-on-error) y `ESCR` espera su ejecutor.
- Puerto interno del portero (8011), `/salud` y `PORTERO_CUPO_INICIAL_PCT` son supuestos de F5 a confirmar con F1.
- El dueño: IP elástica y `t3.medium`, `CUBO_RESPALDO`, tema SNS, secretos de las apps de Meta (`docs/redes-automatizaciones.md` §2).

---

## 2026-10-15 — Spec 012: cierre (T036, T042, T043) y regla de «sin código»

**Hecho** (rama `012/cierre`, desde `integracion/012`; sin push ni PR)
- Huecos entre frentes: «Aprobar y publicar» de la campaña publica también su conversación con la misma
  `Idempotency-Key` (`PublicarCampana` → `RecorridosCampana`; si la conversación está incompleta, 409
  `conversacion_incompleta` y no se publica nada); `GET /api/integraciones/conversacion/v1/recorridos/{event_id}`
  implementado (`implemented` en el generador y en el contrato); scope `policy:write` en la credencial de servicio
  del CRM (`consola.py` y `deploy/chatbot-una-base.md`); ruff limpio.
- Decisión del dueño (R8.3, opción B + consulta al CRM): sin código y sin recorrido abierto el motor **ya no abre**
  la única campaña con flujo. Ofrece «¿Me escribes por el {evento}?» (Sí / Otro evento) o «¿Sobre cuál evento?» solo
  entre campañas con relación (recorrido previo, enlace con código en 30 días, inscripción en el CRM por teléfono;
  timeout 2 s). Sin relación, menú de siempre. Mejora pendiente: el «lead de landing por teléfono» no existe en el CRM.
- Arnés `tools/escenarios_whatsapp.py`: ahora siembra campañas y eventos publicados (como el feed) y corre el motor
  real; `requiere` `hechos_crm_real`/`modelo_real` omite y lista. Suite de recorridos: 37 escenarios (R07–R10
  ajustados a la regla nueva, R34–R37 nuevos).
- Guía `docs/recorridos-por-campana.md` con los textos reales de la consola.

**Puertas de T043** (todas desde `012/cierre`, bases 15434/15435)

| Puerta | Resultado |
|---|---|
| `./mvnw clean verify` | BUILD SUCCESS: 867 unitarias + 620 de integración, 0 fallos; 2 min 12 s |
| `npm --prefix crm-ui test` / `build` | 129 archivos, 1641 pruebas en verde / build correcto (solo el aviso de presupuesto de `app.scss`) |
| `uv run pytest` (15434) / `ruff check` | 800 aprobadas / sin avisos |
| `landing-service/panel` `npm test` | 73 en verde |
| ESC0: 112 escenarios, motor falso | 112/112 sin fallas |
| ESCR: recorridos, motor falso, `--rubrica` | 28/28 aprobados; 9 omitidos y listados (R13, R15, R16 piden hechos reales en el CRM; R24 pide modelo; R29–R32 envíos; R33 CRM apagado) |
| ESCR con DeepSeek, `--real --max 50`, una sola corrida | 29 escenarios corridos: 28 sin fallas de frase, **9/29 aprobados por el juez** (ver abajo) |

**Rúbrica con DeepSeek (promedio 0 a 2)**: intención 1.10, respuesta directa 1.00, memoria 1.14, voz 1.97,
veracidad 0.69, encaje 1.21, siguiente paso 0.97, cuidado 1.90, permisos 2.00, estado CRM 1.92. Vetos: 0 de los 4.
Lectura: la mayoría de los `veracidad = 0` salieron porque el juez no recibía lo publicado de las campañas sembradas
(sede, nombre del taller, quién dirige, «gratis»): el arnés ahora se lo pasa (`publicado_en_el_sistema`), pero no se
volvió a correr con el modelo (límite de una corrida). `siguiente_paso = 0` se repite en mensajes sin botones
visibles para el juez (el juez lee solo el texto). Hallazgo real a revisar: con el modelo real, «¿Cuánto cuesta?»
dentro de un recorrido de pago (R24) cae en «Te leo… toca Una persona» en lugar del precio publicado.

**Quickstart Q1–Q12 y SC-001…SC-007** (evidencia automática; la consola con persona no se midió)

| # | Evidencia |
|---|---|
| Q1 / SC-001 | `RecorridosAdminControllerIT`, `PublicarCampanaIT.publicaLaConversacion`, pruebas de consola (NG); el tiempo ≤ 10 min lo debe medir una persona del equipo |
| Q2 / SC-002 | `test_q2_el_codigo_manda_el_paso_aprobado…`; R01–R03: los textos salen del paso aprobado; vetos de la rúbrica en 0 |
| Q3 | `test_q3_la_persona_escribe_quiero_anotarme…`, `test_q3_la_inscripcion_solo_se_da_cuando_el_crm_la_confirma` |
| Q4 / SC-003 | `test_recorridos_cruce.py` (13 pruebas), R01–R06 |
| Q5 | `test_recorridos_eleccion.py` (regla R8.3), R07–R10, R34–R37 |
| Q6 / SC-005 | `test_q6_pagar_no_es_pago_hasta_que_hotmart…`, `test_recorridos_hechos.py`; R11, R12, R17 |
| Q7 / SC-006 | `test_recorridos_versiones.py`; el feed se lee cada ~1 s, y volver solo mueve el puntero |
| Q8 / SC-004 | `test_envios_calendario.py` (tope 1/día con 3 campañas, 21:30 → 08:00) |
| Q9 | `test_q9_la_baja_cierra_el_recorrido…`, R18, R19 |
| Q10 | `test_q10_con_la_conversacion_tomada_por_una_persona…` |
| Q11 | `test_q11_campana_sin_recorrido…`, R27, R28 |
| Q12 | `test_sin_crm_o_con_el_crm_caido_no_se_pierde_nada…` |
| SC-007 | ESC0 112/112 y ESCR 28/28 (motor falso); una corrida con DeepSeek |

**Pendiente / riesgos**: correr otra vez el modelo real solo con autorización del dueño; sembrar hechos reales del CRM
en el arnés (R13, R15, R16); envíos del calendario y CRM apagado en el arnés (R29–R33); el lead de landing por teléfono.

---

## 2026-10-15 — Spec 012, frente F5: evaluación con rúbrica (T001, T007, T035, T036, T042 parcial)

**Hecho** (rama `012/f5-evaluacion-v2`, desde `integracion/012`)
- Línea base en `specs/Draft/012-flujos-por-campana/quickstart.md`: MVN 839 + 602 en verde, NG 1598, PY 546, ESC0 112/112.
- `conversation-service/evals/rubrica.py`: 10 criterios (0 a 2) y 4 vetos. Vetos, «estado CRM» y «permisos» sin
  modelo; los otros 8 criterios (la spec dice «7», pero R7 lista 8: intención, respuesta directa, memoria, voz,
  veracidad, encaje, siguiente paso, cuidado) con juez opcional (`Juez`, `JuezFalso` por defecto, `JuezModelo`
  inyectable con DeepSeek). 31 pruebas en `tests/unit/test_rubrica.py`.
- `evals/escenarios-recorridos.json`: 33 escenarios (cruce, sin código, estados duros, baja, versiones,
  veracidad, sin flujo, calendario, CRM caído) escritos contra los contratos de `specs/012/contracts/`; las
  definiciones validan contra `recorrido-definicion.schema.json`.
- `tools/escenarios_whatsapp.py`: `--archivo`, `--rubrica`, `--max` (50), `--confirmo-costo`, `--real`.
  Motor falso por defecto. Omite (y lista) los escenarios que piden algo que aún no existe.
- `docs/recorridos-por-campana.md`: guía de operación y cómo leer la rúbrica.

**Decisiones**
- El corredor pasa a **motor falso por defecto**; el modelo real exige `--real`. Antes siempre usaba DeepSeek:
  quien repita la corrida real de los 112 debe añadir `--real` (y el tope de 50 la recorta, con aviso).
- La rúbrica no inventa notas: criterios sin juez quedan «no evaluado» y el total se calcula solo sobre lo
  evaluado. Sin el estado real del recorrido (tabla del bot), `estado_crm` da 0, no 2.

**Queda**
- Correr la suite completa (ESCR) cuando existan T019 y T027, primero con motor falso.
- Que el arnés siembre hechos del CRM (inscripción, Hotmart, check-in), dispare envíos del calendario y apague el
  CRM a mitad de turno; hoy esos escenarios se omiten.
- T043: tabla de resultados de quickstart Q1 a Q12 y SC-001 a SC-007 aquí mismo.

---

## 2026-10-15 — Spec 012: R24, «¿Cuánto cuesta?» dentro de un recorrido de pago (rama `012/precio`)

**Causa**: con un recorrido abierto, `Recorridos._decidir_texto_abierto` solo le pedía a la IA elegir una opción
del paso; si ninguna cubría el texto (`NINGUNA`) devolvía `None` y el turno seguía la cadena de siempre
(captación, menú, herramientas, coordinador), que termina en «Te leo… toca Una persona» (`menu.NO_LO_SE`). El precio
sí estaba publicado (`{{precio}}` en el paso «condiciones»), pero nada lo mostraba a quien lo preguntaba antes.

**Arreglo** (`dominio/recorridos.py`): si ninguna opción cubre el texto, el código reconoce con palabras fijas (sin
IA) una pregunta corta por precio, fecha o lugar (`dato_preguntado`; «¿dónde pago?» no cuenta como lugar) y
responde con `Decision("DATO")`: el dato publicado de la campaña más el texto del paso actual y sus mismos botones.
No mueve el recorrido. Campaña `GRATIS`: «💳 Precio: es gratis…»; campaña de pago sin precio publicado (o dato
faltante): deriva como hoy (`recorrido_dato_faltante`). La IA nunca redacta el dato.
Arnés: `tools/escenarios_whatsapp.py --real` ahora imprime tokens del bot (reservas de presupuesto) y del juez.

**Pruebas**: `tests/integration/test_recorridos_dato.py` (9: pago, sin precio, gratis, fecha/lugar, «dónde pago»,
variantes). PY 809 aprobadas (15434), ruff limpio. ESC0 112/112; ESCR motor falso 28/28.

**Una corrida con DeepSeek** (`--real --max 50 --rubrica`): 29 escenarios, 29/29 sin fallas de frase (R24 ahora
pasa: «💳 Precio: S/ 150»), **8/29 aprobados por el juez** (antes 9/29; el juez cambia entre corridas).
Promedios 0 a 2 (antes): intención 1.10 (1.10), respuesta directa 1.00 (1.00), memoria 1.28 (1.14), voz 1.90 (1.97),
**veracidad 1.59 (0.69)**, encaje 1.24 (1.21), siguiente paso 0.93 (0.97), cuidado 1.93 (1.90), permisos 2.00,
estado CRM 1.92. Vetos: 0 de 4. Consumo: bot 13 128 tokens en 15 llamadas (USD 0.026); juez 71 173 tokens.
**Pendiente**: el juez da veracidad 0 a R11/R17 porque «incluye material y certificado» (texto aprobado del paso, no un
dato publicado) y pide botones donde el paso no tiene; revisar la rúbrica o los escenarios antes de otra corrida real.

---

## 2026-10-16 — Spec 014: cierre (rama `014/cierre`, sin push)

**Qué cambió respecto a lo integrado de F1–F5** (todo con pruebas; ver `specs/Draft/014-redes-automatizaciones/checklists/seguridad.md`):
- **Formato de la credencial CRM ↔ portero**: el CRM la cifraba con `v1:`+AAD y el portero la esperaba en base64 sin AAD; hoy
  `CifradoTransito` (CRM) y `portero/cifrado.py` son idénticos y lo prueba un vector fijo en los dos lados. El despliegue
  generaba la clave de tránsito en hexadecimal (no vale): ahora `openssl rand -base64 32`, validada.
- **Vínculo `(r:token)` con confirmación**: el código deja la pregunta «¿Eres @usuario?»; solo con «Sí» se vincula; aviso por la
  red con los 4 últimos dígitos y «responde NO» para desvincular. Fusión de fichas por teléfono verificado (`unida_a`,
  auditada, reversible, nada se borra). Dato escrito sin verificar queda aparte. Primer DM con «Seguir por WhatsApp».
- **Portero real**: reglas de DM, historias y derivación; prioridad menor-gana (también en el simulador y los escenarios);
  embudo por personas únicas y etapa WHATSAPP; resúmenes de cada interacción al CRM (usuario, texto, piernas); sin renovar
  tokens (el CRM es el dueño); acciones del CRM (`tipo`) entendidas; usa `PORTERO_SERVICIO_TOKEN` ante el CRM.
- **Bandeja**: el bot lista por `canal` (todas las cuentas del ámbito) con usuario; la consola del CRM recibe sola las
  cuentas de redes; el filtro «Red» es del servidor; las conversaciones de redes se contestan desde su cuenta.
- **CRM**: límites por cuenta con techo de Meta (arreglado: DM 3 750 y públicas 375 de techo → 3 000/300 al 80 %),
  `reanudaEn`, `campanaNombre`, puente con `entradas`, `contactosRed` en la ficha, deshacer unión; reglas de historias y
  derivación admitidas. Migraciones editadas por no haber salido a producción: **V40** (`unida_a`, resumen con usuario y
  piernas) y **021** (columnas del vínculo, `portero_interaccion.usuario`, campos «sin verificar»).
- **Deploy**: variables del portero, del bot y del CRM; secretos internos generados; `CUBO_RESPALDO` por defecto; límite de
  cuerpo en `/api/integraciones`; `PORTERO_CANALES=falsos` solo fuera de producción (ensayos locales).
- **Prueba local completa** `e2e/playwright/correr-redes.sh`: CRM + bot + portero + consola, Meta falso.


---

## 2026-10-16 — Spec 016: propósito por cuenta de redes (rama `016-proposito-por-cuenta`, sin push)

- **Qué**: cada cuenta de redes decide qué hace con un mensaje directo sin regla (`NINGUNO` por defecto, `EVENTO`,
  `SOLO_ENLACE`, `HUMANO`); la campaña de una regla puede ser «la de la cuenta». Falla seguro: configuración inválida =
  el bot calla.
- **Hallazgo del análisis**: los recorridos de la spec 012 no corrían en redes (`turnos.py`, `not red`); la fuga era por
  menú, captación e IA, que leían todas las campañas. Ahora el turno se recorta a la campaña de la cuenta y los
  recorridos corren en redes cuando hay campaña (inscribirse lleva a WhatsApp, sin sobre al CRM).
- **Migraciones**: CRM **V42** y bot **024**; próxima V43 / 025.
- Ver `docs/redes-automatizaciones.md` sección 9 y `specs/Draft/016-proposito-por-cuenta/`.
