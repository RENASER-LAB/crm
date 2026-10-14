# Quickstart: validar la consola única

**Spec**: [spec.md](spec.md) · Contratos: [contracts/](contracts/) · Modelo: [data-model.md](data-model.md) ·
Reglas de interacción: [research.md § R13](research.md#r13-criterios-de-interacción-emil-kowalski--reglas-concretas-para-la-consola)

Todo en local sobre `integracion/local`. **No usar las bases 5433/5434**: el bot y el CRM de ensayo usan
15434/15435 (`deploy/conversation-compose.yaml`). Sin push, sin PR, sin producción.

## Requisitos

- JDK 25, Node según `crm-ui/package.json`, `uv` para `conversation-service`.
- `.keys/dev-ed25519.json` y `.env` con `DEEPSEEK_API_KEY` (para los escenarios).
- Bases de ensayo arriba: `docker compose -f deploy/conversation-compose.yaml up -d`.

## 1. Pruebas automáticas (puerta de cada tarea)

```bash
./mvnw verify                                   # CRM (los IT con TEST_CRM_JDBC_URL apuntan a 15435)
npm --prefix crm-ui test                        # consola (vitest)
(cd conversation-service && uv run pytest)      # bot, incluye tests/contract/test_openapi.py
```

Escenarios reales de WhatsApp (canal falso), **los 112, sin y con evento**:

```bash
./mvnw -q -DskipTests package
cd conversation-service
uv run python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \
  --llaves ../.keys/dev-ed25519.json --clave-modelo-de ../.env --salida /tmp/esc-sin.json
uv run python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \
  --llaves ../.keys/dev-ed25519.json --clave-modelo-de ../.env --con-evento --salida /tmp/esc-con.json
```

Esperado: 112/112 en ambos; ninguna respuesta del respaldo viejo.

## 2. Preparar la bandeja en local

1. Alta del operador `consola` y de la credencial de servicio en la base del bot de ensayo (pasos de
   `deploy/chatbot-una-base.md`, sección «Consola del equipo»; scopes en [research R2](research.md#r2-autenticación-crm--bot-sin-segundo-inicio-de-sesión)).
2. Arrancar el CRM con `RENASER_CONVERSACION_BANDEJA_HABILITADA=true`, `…_TOKEN`, `…_OPERADOR_ID`, `…_CUENTA_ID` y
   `RENASER_CONVERSACION_ENVIOS_BASE_URL=http://127.0.0.1:<puerto del bot>` (loopback permitido).
3. `npm --prefix crm-ui start` y entrar con la clave del panel.

## 3. Escenarios de aceptación

| # | Escenario | Pasos | Resultado esperado |
|---|---|---|---|
| Q1 | Contador (1.1, SC-005) | Con el harness, 3 personas piden «hablar con alguien» | Menú, campana y título muestran «3» en < 10 s; al tomar una baja a «2» sin recargar |
| Q2 | Tomar y responder (1.2) | Abrir una, «Tomar», escribir y enviar | La burbuja aparece al instante con «Enviando»; luego «Aceptado» → «Entregado» → «Leído» (estados falsos del canal) |
| Q3 | Fuera de 24 h (1.3) | Conversación con último entrante de hace > 24 h y PENDIENTE_HUMANO; «Tomar» | La consola explica por qué no se puede escribir libre y ofrece solo plantillas aprobadas de servicio; enviar una sale con 202; texto libre da «ventana cerrada» en llano |
| Q4 | Ya la tiene otra persona (1.4) | Tomar desde el bot con otro operador; intentar responder desde la consola | «La tiene otra persona»; no se envía nada; el borrador se conserva |
| Q5 | CRM caído (1.5, SC-006) | Parar el CRM; mandar 5 mensajes (uno pide persona); esperar; arrancar el CRM | El bot respondió a todo; los 5 mensajes están en el historial; la que pidió persona aparece en el contador (o volvió al bot si pasaron 10 min) |
| Q6 | Historial (1.6, FR-008) | Pestaña «Historial» | Conversaciones del bot antiguo, de solo lectura, sin caja de respuesta |
| Q7 | Sin segundo login (1.7, FR-007) | Abrir Conversaciones tras entrar a la consola | Se atiende sin otro usuario; en la base del bot, `auditoria` registra `operador_id` = consola con fecha y hora |
| Q8 | Seguimiento en la ficha | Desde la conversación, «Programar seguimiento»; abrir la ficha | El seguimiento aparece en la ficha; vencido, también en Inicio |
| Q9 | FAQ | Ajustes → «Lo que el bot sabe en general» → nueva pregunta | En ≤ 60 s el bot la usa (escenario del harness); la FAQ muestra «El bot ya la conoce» |
| Q10 | Métricas | KPIs → «El bot» | Números del bot nuevo; costo desconocido se muestra como «sin dato», nunca 0 |
| Q11 | Alta en una pantalla (2.1–2.6, SC-001–SC-003) | «Nuevo evento»: nombre, quién dirige, fecha, ciudad, sede → «Crear» | Evento, campaña y landing creados en un paso; lo demás visible como «… · Cambiar»; ningún término de la lista prohibida; fecha pasada → error junto al campo sin borrar lo escrito; «Copiar de una campaña anterior» llena todo menos fechas |
| Q12 | Pestaña cerrada a mitad | Pulsar «Crear» y cerrar antes de la respuesta; volver | Lo escrito sigue (borrador local) o la campaña ya creada; reintentar no duplica (misma clave) |
| Q13 | Lista para publicar (3.1–3.4, SC-007) | Abrir la campaña creada | Cada pieza con estado, motivo y botón; «Aprobar y publicar» publica el evento y enciende la inscripción (gratis); tras «El bot ya lo reconoce», el enlace de WhatsApp inscribe a una persona de prueba al primer intento |
| Q14 | Pago | Campaña con acceso «De pago» | Inscripción por WhatsApp apagada; la campaña invita a pagar por su enlace |
| Q15 | Borradores IA (4.1–4.4) | Crear con «Preparar con IA» | Avance en palabras de landing y flyer; el primero que termina se revisa sin esperar al otro; fechas, sede y precio como datos fijos; con el generador apagado: «no está encendido» + «Subir landing hecha afuera» |
| Q16 | Otra landing (5.1–5.2) | «Otra landing para otro anuncio» | Nueva landing con enlace propio y su revisión; inscripciones por cada enlace se cuentan por separado en el embudo |
| Q17 | Edición concurrente | Dos pestañas editan la misma campaña | La segunda ve «Otra persona cambió esta campaña» y no pisa |
| Q18 | Interacción (FR-024–FR-027) | Revisar con [R13](research.md) | Sin animación en acciones frecuentes; botón cambia al presionar; ningún spinner sin texto; con «reducir movimiento» solo opacidad y color; a 1366 px sin desplazamiento lateral; nombres largos con «…» y `title` |

## 4. Paridad antes de retirar la bandeja aparte (FR-009, SC-004, SC-009)

Recorrer las 34 filas de [research R1](research.md#r1-inventario-función-de-la-bandeja-blanca--destino-en-la-consola-azul)
y marcar cada una como comprobada en la consola. Solo con 34/34 se borra `conversation-ui/`, el bloque `:8443` de
`deploy/Caddyfile.chatbot`, su servicio y variables en `deploy/compose.yaml`, y sus enlaces. Comprobar después:

```bash
git grep -n -e 'conversation-ui' -e '8443' -e 'renaser-bandeja-url' -- ':!specs/00*' ':!specs/010*'
```

Esperado: solo referencias históricas en `specs/` y la enmienda de la constitución.
