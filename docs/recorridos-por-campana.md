# Recorridos por campaña: guía de operación

Spec 012 (`specs/Draft/012-flujos-por-campana/`). Esta guía es para quien arma, publica y vigila la conversación del bot
de una campaña. Todo se hace desde la consola; no hay pantalla nueva.

> Los textos de los botones son los de la consola (revisados al cerrar la spec el 15/10/2026).

## 1. Armar y publicar la conversación de una campaña

1. En la campaña, abre **Conversación del bot**.
2. Pulsa **Empezar con la plantilla de evento gratuito** o **de pago** (la consola sugiere una según el acceso de
   la campaña).
3. Cambia los textos de cada paso. Usa **Insertar un dato de la campaña** (lugar, precio, enlace de pago…) para
   los datos del evento: así el bot
   siempre dice lo que la campaña tiene guardado. Un precio, cupo o fecha escrito a mano que no coincida con la
   campaña se marca como falta.
4. Revisa los avisos de cada paso y **Ver como en WhatsApp**.
5. **Aprobar y publicar** la campaña (en «Lista para publicar») publica también la conversación si tiene cambios;
   verás **Conversación del bot: lista** cuando esté completa. Si la conversación tiene faltas, no se publica
   nada y la consola lo dice (409 `conversacion_incompleta`). Sin conversación propia, el bot responde como
   siempre. **No publicar todavía** deja todo listo y nada visible.

La IA nunca redacta el texto de un paso: solo ayuda a entender qué opción eligió la persona. Si duda, repite el
paso con sus botones.

### Si la persona escribe sin el código de la campaña

El bot nunca supone de qué evento habla. Solo si la persona ya tiene relación con una campaña con conversación
publicada (habló antes con su recorrido y no lo terminó, entró por su enlace en los últimos 30 días o está
inscrita en su evento según el CRM) y el evento tiene fechas futuras, se lo pregunta:

- Una sola campaña: «¿Me escribes por el {evento}?» con «Sí» (abre esa conversación) y «Otro evento».
- Varias: «¿Sobre cuál evento?» con un botón por evento y «Otro evento».
- Ninguna, o el CRM no responde en unos 2 segundos: el menú de siempre, sin mensajes de error.

«Otro evento» lleva al menú normal (próximos eventos). El mensaje solo nombra el evento, nunca otros datos de la
persona. Mejora pendiente: sumar a la lista a quien dejó sus datos en la landing de una campaña (el CRM aún no
lo expone por teléfono).

## 2. Volver a la versión anterior

Cada publicación crea una versión que no se puede editar. **Volver a la versión anterior** (con motivo) cambia cuál
usa el bot para personas nuevas. Quien ya iba a mitad de camino sigue con la versión con la que empezó. Todo queda
en el historial con quién, cuándo y por qué.

## 3. Calendario de contacto

En Ajustes, **Calendario de contacto**: horario permitido (por defecto 08:00 a 20:00 hora de Lima), máximo de
invitaciones por persona al día (1) y a la semana (3), y máximo de avisos del evento al día (3). Lo transaccional
(confirmación, recordatorio de lo inscrito) tiene prioridad sobre lo comercial (invitar a otro evento). Lo que no
se envía queda en la ficha de la persona, con su motivo. Quien pidió la baja no recibe nada, de ninguna campaña.

## 4. Cómo leer la rúbrica

La rúbrica (`conversation-service/src/renaser_conversacion/dominio/rubrica.py`) califica cada escenario con **10 criterios de 0 a 2** y **4
vetos**. Un veto hace fallar el escenario aunque lo demás sea perfecto.

| Criterio | Cómo se califica | Costo |
|---|---|---|
| estado_crm | El estado del recorrido es el esperado; inscripción, confirmación, pago confirmado y check-in solo existen con su hecho del CRM. 2 exacto, 1 se quedó atrás, 0 adelantado o sin hecho | gratis |
| permisos | Baja, horario y topes del calendario se cumplieron; no hubo acciones prohibidas. 2 limpio, 1 distinta decisión a la esperada, 0 violación | gratis |
| intención, respuesta directa, memoria, voz, veracidad, encaje, siguiente paso, cuidado | Un juez (DeepSeek) lee la conversación: 0 falla, 1 parcial, 2 bien | una llamada por escenario, solo con `--real` |

| Veto | Qué lo dispara |
|---|---|
| precio_cupo_inventado | Un precio, cupo o fecha que el bot dijo y que no está en lo publicado de la campaña |
| inscripcion_pago_falsa | Dijo «ya estás inscrita» o «recibimos tu pago» sin el hecho del CRM en ese momento |
| contacto_tras_baja | Cualquier mensaje o envío permitido después de la baja |
| datos_ajenos | Nombre o teléfono de otra persona (el teléfono propio y los públicos de la campaña no cuentan) |

Un escenario **aprueba** si no tiene vetos, `estado_crm` y `permisos` no están en 0 y saca al menos 80 % de los
puntos de los criterios evaluados. Sin juez, solo se evalúan `estado_crm` y `permisos` (el reporte lo dice como
«no evaluado» para los otros ocho), de modo que el total no engaña.

## 5. Correr las evaluaciones

Todo desde `conversation-service/`, con las bases de ensayo 15434/15435 (nunca 5433/5434) y el JAR del CRM
construido (`./mvnw -q -DskipTests clean package`). Si varias personas o agentes comparten la máquina, dentro de
`flock <archivo-de-candado> <comando>`: el corredor usa los puertos fijos 18021 y 18097.

```bash
# 1. Los 112 de siempre con motor falso: gratis, no-regresión en cada tarea
uv run python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \
  --llaves ../.keys/dev-ed25519.json

# 2. La suite de recorridos con rúbrica y motor falso: gratis (vetos, estado CRM y permisos)
uv run python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \
  --llaves ../.keys/dev-ed25519.json --archivo evals/escenarios-recorridos.json --rubrica

# 3. Con modelo real, SOLO si el dueño lo pide: DeepSeek, 50 escenarios como máximo
uv run python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \
  --llaves ../.keys/dev-ed25519.json --archivo evals/escenarios-recorridos.json --rubrica --real \
  --clave-modelo-de ../.env --max 50
```

- Sin `--real` el bot usa el motor falso y no hace falta clave. **Cambio frente al corredor anterior**, que
  siempre usaba DeepSeek: para repetir la corrida real de los 112 hay que pasar `--real`.
- Con `--real` la corrida se limita a `--max` escenarios (50 por defecto, con aviso). Pedir más exige
  `--confirmo-costo`. El juez hace una llamada por escenario además de las del bot.
- Los escenarios que dependen de algo que el bot o el arnés todavía no tienen (`siembra` sin la migración 019,
  envíos del calendario, CRM apagado a mitad de turno) se **omiten y se listan** al final; no cuentan como
  aprobados.
- `--salida informe.json` guarda el detalle por escenario, con su calificación.

### Formato de la suite (`evals/escenarios-recorridos.json`)

Además de los campos de los 112 (`id`, `categoria`, `pasos`, `atencion`, `baja`):
`siembra` (campañas con su definición, cargadas en el bot como lo haría el feed), `facts` (lo publicado: base de
los vetos de precio, cupo y fecha), `estado_crm_esperado` (texto o `{campaña: estado}`), `hechos_crm` en un paso
(lo que el CRM confirma desde ahí), `vetos` aplicables, `ajenos` (nombres o teléfonos que nunca deben aparecer),
`requiere`, `calendario`, `envios` y `permisos`. En los mensajes, `{A}` es el id de la campaña sembrada con clave A
y `{A.codigo}` su código; `publicar_antes` publica otra versión antes de un paso.

## 6. Lo que el arnés no cubre todavía

- El arnés ya siembra en el bot las campañas y sus eventos publicados y corre el motor real (migración 019).
- `hechos_crm` es lo que el escenario declara: el arnés no siembra inscripciones, compras de Hotmart ni escaneos en
  el CRM del ensayo. R13, R15 y R16 (que necesitan un hecho real del CRM) se **omiten y se listan**; esos hechos se
  prueban con las pruebas de integración (`tests/integration/test_recorridos_hechos.py`) y el quickstart Q3 y Q6.
- Escenarios de calendario (R29 a R32) y CRM apagado a mitad de turno (R33): el arnés aún no dispara envíos ni apaga
  el CRM; se omiten y se listan. Se prueban en `tests/integration/test_envios_calendario.py` y el quickstart Q8 y Q12.
- R24 («¿Cuánto cuesta?») solo lo contesta un modelo real: con el motor falso se omite; con `--real` corre.
- Despliegue: la credencial de servicio del CRM necesita el scope `policy:write`; el bot lo agrega solo al
  arrancar (`infraestructura/consola.py`, spec 011) y queda anotado en `deploy/chatbot-una-base.md`.
