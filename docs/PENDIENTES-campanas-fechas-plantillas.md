# Pendientes: campañas con fechas, plantillas desde la consola e IA libre

> Traspaso del 01/10/2026. Lo que entró a `main` con la rama `002-campanas-con-fechas-y-sede`
> y lo que falta. Se subió **sin respaldo previo de la base** por decisión del dueño: las
> migraciones V18 y V19 son solo aditivas, pero si algo falla no hay copia de justo antes.

## Qué entró

| Pieza | Dónde |
|---|---|
| El evento se crea solo con el nombre. Cada campaña tiene sus fechas, horario, sede, dirección y enlace de Maps | `V18__lugar_por_dia_y_dias_de_campana.sql`, `attendee/LugarDeDia`, `campanas/aplicacion/DiasDeCampana` |
| Los recordatorios dicen la fecha, la hora de inicio y de fin y la sede del día de la persona, **con las plantillas ya aprobadas** | `scheduling/application/ParametrosPlantilla` |
| Flujo de mensajes en tres fases, sin scroll lateral; «El evento» sin hora | `crm-ui/.../eventos/flujo-mensajes.ts` |
| Campo «Landing (HTML)» al crear la campaña | `crm-ui/.../campanas/campana-form.ts` |
| Plantillas de WhatsApp desde la consola: crear, mandar a Meta, ver estado, elegir por paso | `V19__plantillas_whatsapp.sql`, `whatsapp/plantillas/`, `crm-ui/.../plantillas/` |
| IA libre si la ventana de 24 h está abierta; si no, plantilla | `scheduling/application/MensajesLibres`, `agent-service/.../redactar_mensaje/`. **Apagado en prod** (`RENASER_MENSAJES_LIBRES=false`) |
| Consola legible para 40+: letra de 16 px, mínimo 14 px, contraste 7:1, controles de 44 px | `crm-ui/src/styles.scss` y estilos de los componentes |
| Pruebas e2e con Maestro (web) | `e2e/maestro/` (ver su `README.md`) |

## 1. Hacer ya, en producción

- [ ] **Respaldo de la base.** No se hizo antes de V18/V19. Hacerlo ahora y montar el cron
      (`deploy/respaldo.sh` lo documenta; hoy no hay copia automática):
      ```
      aws ssm start-session --profile prod --target i-07b52f26e9f7fc4cb
      sudo -i; cd /home/ec2-user/renaser && mkdir -p respaldos
      docker compose exec -T db pg_dump -U renaser renaser | gzip > respaldos/despues-de-v19-$(date -u +%Y%m%dT%H%M%SZ).sql.gz
      ```
- [ ] Comprobar que el despliegue aplicó V18 y V19:
      `select max(version::int) from crm.flyway_schema_history` debe dar 19.
- [ ] **CORS:** el dominio donde se publique cada landing tiene que estar en `CORS_ORIGENES`, en el
      `compose.yaml` de la instancia. Sin eso, el formulario no registra a nadie.
- [ ] **Meta, para crear plantillas reales:**
  - El token (`WHATSAPP_TOKEN`) necesita el permiso `whatsapp_business_management`.
  - `WHATSAPP_BUSINESS_ACCOUNT_ID` tiene que estar en el entorno de la app.
  - Suscribir el campo `message_template_status_update` en el webhook de la app de Meta.
- [ ] **Error 131042 (pago de la cuenta de WhatsApp).** Mientras siga abierto, **nada de lo
      que inicia el sistema sale**: confirmación, recordatorios ni QR programado. Se arregla en
      Business Manager, no en código.

## 2. Terminar de probar

- [ ] `e2e/maestro/05-plantilla-en-paso.yaml` está escrito y **nunca se corrió**: el backend local se apagó.
      Correr la suite completa con el backend en el 8095:
      `cd e2e/maestro && ~/.maestro/bin/maestro test --headless --test-output-dir capturas --format junit --output reporte.xml .`
- [ ] Escribir `06-navegacion-movil` con `--screen-size` (390×844). También falta revisar la
      consola a 390 px y a 1280 px: los arreglos de accesibilidad se verificaron solo leyendo el CSS.
- [ ] Ver la vista previa de una landing a 1280 y 390 px dentro de la consola.
- [ ] **Sede equivocada en la landing:** solo la detecta la capa de IA. En local el agente es
      falso. Probar con `RENASER_AGENTE_MODO=http` y `agent-service` con `DEEPSEEK_API_KEY`:
      una landing que diga otra sede tiene que salir con un hallazgo.
- [ ] Probar `/agent/redactar-mensaje` con DeepSeek real antes de encender `RENASER_MENSAJES_LIBRES`.
- [ ] En el perfil `dev` la agenda no programa nada (`schedule.sin_contexto`), porque usa un
      contexto en memoria. Para ver los recordatorios de verdad hace falta un perfil sin esos dobles.

## 3. Bugs y huecos conocidos de esta entrega

- La landing acepta inscripciones aunque el evento **no esté publicado**. Hay que decidir si
  eso se queda así o se bloquea.
- La ficha de la persona **no muestra de qué campaña vino**; solo aparece en el embudo.
- Tras «Sincronizar con Meta», todas las plantillas quedan con el mismo `actualizadoEn` y el
  orden «más recientes primero» pierde sentido.
- Si alguien se inscribe por WhatsApp en una campaña de varias fechas, queda inscrito solo en
  el primer día.
- Un evento no puede tener dos días en la misma fecha (`uq_dia_evento_fecha`). Si dos campañas
  caen el mismo día, tienen que compartir hora y sede (si no, da 409).
- El paso del QR solo acepta plantillas con imagen, y desde la consola no se pueden crear
  cabeceras. Tampoco se pueden editar ni borrar plantillas desde la consola.
- La encuesta no usa la IA libre: como texto perdería el formulario `feedback_evento`.

## 4. De la auditoría del 01/10 (por gravedad)

**Crítico**
1. Cualquier push a `main` llega a producción sin revisión (GitHub sin Pro no deja proteger la
   rama). Usar una rama `release` para desplegar, o pasar a GitHub Pro.
2. No hay respaldo automático y Postgres vive en una sola EC2.
3. Volver a la imagen anterior no deshace las migraciones.
4. Los 11 `@Scheduled` y el bot comparten un solo hilo. Con la IA lenta se retrasan los
   recordatorios y el QR. Subir `spring.task.scheduling.pool.size` y darle al bot su propio executor.

**Alto**
5. `TextoBaja` salta con la palabra «baja» dentro de cualquier frase (`find()`) y no hay forma
   de deshacerlo. Exigir el mensaje exacto, confirmar y permitir reactivar desde la consola.
6. El escáner marca ASISTIÓ antes de que empiece el día (`CheckinService`).
7. El paso a una persona no avisa a nadie: hace falta una marca de handoff y un aviso por correo.
8. Hasta 8 capas deciden qué responde el bot (`PuenteAgente`, `MenuDelBot` con 773 líneas).
   Hace falta una tabla de decisión y un test por caso.
9. `POST /api/checkin/manual` y `/actuator` no piden clave (`deploy/Caddyfile`).
10. `/api/intake` no tiene límite de peticiones ni campo trampa (honeypot).
11. Los envíos `FALLIDO` no generan ninguna alerta.
12. Consola:
    - «Compartir» aparece en tres sitios.
    - La misma gente está en cuatro listas: Contactos, Asistentes, Interesados y Oportunidades.
    - Hay cinco sitios de reportes.
    - «Flujo» significa dos cosas distintas.
    - La landing aprobada se descarga en vez de publicarse desde el CRM.

**Medio**
- Los errores engañan: cualquier 404 muestra «No encontramos ese evento».
- Hay texto de desarrollador a la vista del operador.
- Las respuestas del bot no se reintentan.
- El bot tiene un tope fijo de 30 respuestas al día por número, y los toques de menú cuentan.
- La memoria del agente vive en RAM.
- Los evals del agente nunca se corrieron con la clave real.
- Los tests de integración vacían la base local del 5434.

**Bajo**
- Hay un archivo vacío `source` en la raíz.
- Sobran `render.yaml` y `HELP.md`.
- La hora sale como «17:00» en el bot y como «5:00 p. m.» en el QR.
