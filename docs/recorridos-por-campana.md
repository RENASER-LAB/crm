# Recorridos por campaña: guía de operación

Spec 012 (`specs/012-flujos-por-campana/`). Esta guía es para quien arma, publica y vigila la conversación del bot
de una campaña. Todo se hace desde la consola; no hay pantalla nueva.

> Estado: la evaluación (rúbrica y suite) ya existe. Las secciones 1 a 3 describen lo que dejan los frentes de
> consola y de calendario (F3, F4, F2); se ajustan a los textos reales al cerrar la fase 10 (T043).

## 1. Armar y publicar la conversación de una campaña

1. En la campaña, abre **Conversación del bot**.
2. Pulsa **Empezar con la plantilla de evento gratuito** o **de pago** (la consola sugiere una según el acceso de
   la campaña).
3. Cambia los textos de cada paso. Usa **Insertar fecha, lugar, precio…** para los datos del evento: así el bot
   siempre dice lo que la campaña tiene guardado. Un precio, cupo o fecha escrito a mano que no coincida con la
   campaña se marca como falta.
4. Revisa los avisos de cada paso y **Ver como en WhatsApp**.
5. **Aprobar y publicar** la campaña publica también la conversación si está completa. En «Lista para publicar»
   verás **Conversación del bot: lista**. Sin conversación propia, el bot responde como siempre.

La IA nunca redacta el texto de un paso: solo ayuda a entender qué opción eligió la persona. Si duda, repite el
paso con sus botones.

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

La rúbrica (`conversation-service/evals/rubrica.py`) califica cada escenario con **10 criterios de 0 a 2** y **4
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

## 6. Pendiente de otros frentes

- Para que `siembra` corra, el bot necesita la migración 019 (T003) y el motor (T013, T015); para el estado de
  cada recorrido, la tabla `recorrido` y la elección de campaña (T018, T019).
- `hechos_crm` hoy es lo que el escenario declara: falta que el arnés lo siembre de verdad en el CRM (inscripción,
  compra de Hotmart, escaneo) cuando F1 y F3 fijen los endpoints (T030, T029).
- Escenarios de calendario: el arnés aún no dispara envíos (T026 a T028).
- Despliegue: la credencial de servicio del CRM necesita el scope `policy:write` para escribir el calendario
  (T033, `deploy/`); no pertenece a ningún frente.
