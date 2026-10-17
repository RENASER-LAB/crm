# Campañas: dónde quedó y cómo continuar

> Traspaso del 30/09/2026. **Todo está en producción** (`main`, desplegado solo en la EC2 de
> siempre). La spec, el plan y las tareas de esta carpeta son la fuente de verdad. Aquí va lo que
> necesitas para retomarlo sin leer la conversación.

## Qué hace (para quien usa la consola)

**Eventos → «Campañas →»** (o la pestaña Campañas dentro del evento):

1. **Nueva campaña**: un nombre y, si quieres, un día del evento (RENASER WEEK = un evento, una
   campaña por día).
2. **⬆ Subir HTML y ver la vista previa**: eliges el `.html` de diseño. Se crea la *variante* (la
   landing) con el nombre del archivo y te lleva a su página.
3. En la variante, la guía **1 Subir → 2 Revisar → 3 Aprobar → 4 Compartir** dice qué toca:
   - **Revisar**: el detector de fechas (Java) y el agente con IA (DeepSeek) comparan el HTML con
     el evento. Día de la semana, fecha, mes, año, hora o sede equivocados **bloquean** la
     aprobación. Se corrige subiendo otra versión o se descarta con motivo (queda en la auditoría).
   - **Aprobar**: se confirma a qué día va cada opción del selector. El bloque **Registro
     vinculado** muestra el evento, el endpoint y el destino de cada opción.
   - **Descargar el HTML final**: el de diseño con el registro ya conectado a `POST /api/intake`
     (endpoint absoluto), consentimiento, QR y el código de la variante para atribuir. Se publica
     en cualquier dominio, que tiene que estar en `CORS_ORIGENES` (hoy vale `*`).
4. **Enlace de WhatsApp** por campaña y por variante: `wa.me/<bot>?text=<saludo> (c:<código>)`.
5. **Bot → Respuestas → Ruta de: Campaña**: las respuestas propias de esa campaña (botón
   «Copiar la ruta del evento» e interruptor «Ruta activa»).

## Dónde está cada cosa

| Pieza | Ruta |
|---|---|
| Spec, plan, datos, contratos, tareas y prueba local | `specs/Draft/001-campanas-landing-html/` |
| Módulo backend (Modulith `campanas`) | `src/main/java/.../campanas/` (tiene su `README.md`) |
| Migración | `src/main/resources/db/migration/V17__campanas.sql` |
| Puertos hacia `intake` y el bot | `shared/ports/AtribucionSink.java`, `shared/ports/OrigenDelContacto.java` |
| Bot: enlace `(c:…)`, origen y ruta | `agentclient/application/EntradaPorCampana.java`, `MenuDelBot.java`, `campanas/aplicacion/OrigenDelContactoDb.java` |
| Agente de revisión | `agent-service/src/event_agent/agents/revisar_landing/` (`POST /agent/revisar-landing`) |
| Consola | `crm-ui/src/app/features/campanas/`, `crm-ui/src/app/core/campanas/campanas-api.ts` |
| Guion de registro de las landings | `crm-ui/src/landing/registro.ts` → `npm run landing:guion` → `public/landing/registro.js` |
| Contrato HTTP | `contracts/openapi-crm.yaml` (sección Campañas), `contracts/openapi-agent.yaml` |

## Producción (cuenta AWS 302277511407, perfil `prod`)

- **EC2** `i-07b52f26e9f7fc4cb`. El despliegue es automático con cada push a `main`
  (`.github/workflows/desplegar.yml` → `actualizar-desde-ecr.sh` en la instancia, que vuelve
  solo a la imagen anterior si falla).
- **S3** `s3-crm-renaser` (privado, SSE-S3). El rol `renaser-crm-instancia` tiene la política
  `s3-landings-de-campanas` (solo Get/Put sobre `campanas/*`).
- En el `compose.yaml` **de la instancia** (no el del repo; se edita a mano) están
  `RENASER_CAMPANAS_ALMACEN=s3`, `…_S3_BUCKET=s3-crm-renaser`, `…_API_BASE=https://${DOMINIO}` y
  **`RENASER_CAMPANAS_BOT=true`** (encendido el 30/09).
- Respaldo previo a V17: `/home/ec2-user/renaser/respaldos/`. **No hay cron de respaldo**
  (ítem 0.2 de `docs/20`): conviene montarlo.

## Cómo correrlo en local

```bash
docker compose up -d postgres                              # Postgres del repo en 5434
npm --prefix crm-ui run landing:guion
./mvnw -q compile && mkdir -p target/classes/static/landing && cp crm-ui/public/landing/registro.* target/classes/static/landing/
SERVER_PORT=8082 SPRING_PROFILES_ACTIVE=dev RENASER_GESTION_EVENTOS=true RENASER_CAMPANAS_BOT=true \
  RENASER_CAMPANAS_API_BASE=http://localhost:8082 CORS_ORIGENES=http://localhost:4201,http://localhost:5500 \
  META_APP_SECRET=secreto-local ./mvnw spring-boot:run
# consola apuntando a 8082: ng serve --port 4201 con un proxy.json hacia http://localhost:8082
# IA real: cd agent-service && DEEPSEEK_API_KEY=… uv run uvicorn app:app --port 8000, y en el CRM RENASER_AGENTE_MODO=http
```

Tests: `./mvnw verify` · `npm --prefix crm-ui test -- --watch=false` · `cd agent-service && uv run pytest -q`.

## Trampas conocidas (cada una costó tiempo)

1. **No corras `./mvnw verify` con el Postgres del 5434 levantado** mientras pruebas a mano: unos
   38 tests de integración lo usan y **vacían la base**.
2. **El bot atiende en un listener AFTER_COMMIT.** Toda escritura nueva en ese camino va en
   `TransactionTemplate` REQUIRES_NEW (como `Interesados`, `RecorridosDelBot` e
   `InscripcionPorWhatsApp`); si no, no llega a la base. Ese fue el bug de la inscripción por chat.
3. **En el perfil `dev` el bot no ve a los asistentes de la base** (usa un registro en memoria):
   «número desconocido» en local no es un fallo. Para probar el bot, webhook firmado con
   `META_APP_SECRET` (receta en `prueba-local-2026-09-30.md`).
4. **El HTML final incrusta `registro.js`**: al escapar solo se toca `</script`
   (`MontadorLanding.codigoSeguroEnScript`). Escapar todo `</` rompe las regex del guion.
5. **La consola es una PWA**: después de desplegar hay que recargar con Ctrl + Shift + R o
   cerrarla del todo.

## Pendiente (en orden de valor)

- [ ] Botón «Entra al grupo» en el HTML final: falta `grupoWhatsapp` por evento o campaña; hoy el
      panel de éxito lo menciona sin botón.
- [ ] La etiqueta de la variante sigue diciendo «Aprobada» aunque una revisión nueva encuentre un
      bloqueo (la guía sí lo avisa en rojo).
- [ ] Textos de la inscripción por chat: listan todos los días del evento aunque la campaña sea de
      uno solo.
- [ ] El chatbot no mencionó la sede cuando se le preguntó hora y lugar juntos (prompt del agente).
- [ ] Cron de respaldo de la base a S3 (`deploy/respaldo.sh` + `CUBO_RESPALDO`).
- [ ] Desplegar el HTML final en un dominio propio (`eventos.renaser.pe`) y cerrar `CORS_ORIGENES`
      a ese origen.
