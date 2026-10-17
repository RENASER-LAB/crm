# Expediente de piloto — chatbot independiente

**Estado (2026-10-05): decisiones tomadas, listo para ensayar SOMBRA en la instancia real; NO listo
para pasar el número a NUEVO.** Ricardo fijó número, presupuesto, responsables y retención. Lo que
sigue en ⛔ son bloqueos externos (pago de Meta, credenciales cargadas en el servidor, textos
legales) que no se resuelven desde el código.

Decisiones de Ricardo (2026-10-05): piloto con **el número actual de eventos**, tope de IA de
**10 USD/mes**, **Ricardo responsable de todo** y retención del historial de **365 días**.

**Regla de Ricardo (2026-10-05): el piloto solo conversa con el equipo.** Nadie fuera del equipo
debe recibir mensajes del servicio nuevo ni ver alterado su proceso. Mientras no exista una lista
de números autorizados (interlocutores del equipo) que el ruteo respete por persona, el número se
queda en LEGADO/SOMBRA: en SOMBRA el servicio decide pero **no envía nada a nadie**.

## 1. Número y cuenta

| Dato | Valor | Estado |
| --- | --- | --- |
| Número piloto | El número actual de eventos (decisión de Ricardo). Se mueve por fases según [chatbot-corte-retorno.md](../../../deploy/chatbot-corte-retorno.md): LEGADO → SOMBRA → PREPARADO → NUEVO, con RETORNO ensayado | ✅ decidido |
| `phone_number_id` y WABA | Los mismos que ya usa el CRM en producción (`META_PHONE_NUMBER_ID`); en `renaser.conversacion.envios.numeros` se fija la fase de ese número | ✅ conocidos, ⚠️ no cargados en el servicio nuevo |
| Token de sistema (`whatsapp_business_messaging`, `whatsapp_business_management`) | El del CRM; se carga en el `.env` del servicio (`deploy/conversation.env.ejemplo`), nunca en git | ⚠️ falta cargarlo en el servidor |
| Secreto de la app para validar el webhook | El de la app de Meta actual; mismo destino que el token | ⚠️ falta cargarlo en el servidor |
| Dominio de la bandeja (`DOMINIO_BANDEJA`) y DNS | — | ⛔ falta |
| Método de pago de Meta activo (error 131042 en el número actual) | Pendiente desde el 23 sep. Sin él, las plantillas (agenda, QR) fallan en cualquier fase | ⛔ bloquea NUEVO |

**Riesgo propio de usar el número principal:** cualquier error afecta a personas reales. Por eso el
orden no se salta: SOMBRA primero (el servicio decide pero no envía nada y se compara con lo que
envió Java), y NUEVO solo con el RETORNO probado en la instancia real. El servicio no inicia
conversaciones por su cuenta: solo responde y entrega lo que pide la agenda del CRM.

## 2. Presupuesto y tarifas

| Dato | Valor | Estado |
| --- | --- | --- |
| Modelo y proveedor de IA | `deepseek-flash`, instrucciones v2: 94 % útil y correcto, 0 violaciones ([evidencia-calidad.md](evidencia-calidad.md)) | ✅ elegido, ⚠️ falta conjunto ciego |
| Precio por 1.000 tokens (`CONVERSATION_MODEL_PRECIO_1K_TOKENS`) | `0.002` USD (estimación conservadora usada en la evaluación real; revisar con la factura del primer mes) | ✅ |
| Tope mensual y alertas 80/100 % (tabla `presupuesto`) | **10 USD/mes** (decisión de Ricardo). Al 100 % el bot deriva a una persona en lugar de llamar al modelo | ✅ decidido |
| STT (audios) | Sin proveedor: cada audio se deriva a una persona | ⚠️ aceptado para el piloto |
| Tarifas de conversación de Meta por categoría | Las vigentes de la cuenta actual; el servicio no agrega plantillas de marketing | ⚠️ confirmar en el administrador de Meta |

Referencia de consumo: 100 conversaciones de evaluación costaron ~0,38 USD; 10 USD alcanzan para
unas 2.600 conversaciones parecidas al mes.

## 3. Personas y horarios

| Dato | Valor | Estado |
| --- | --- | --- |
| Operadores de la bandeja (`tools/operadores.py`) | Ricardo, usuario individual con `chat:read`, `chat:send` y `knowledge:publish` | ✅ decidido, ⚠️ falta crearlo en el servidor |
| Responsable técnico (caídas, envíos INCIERTOS, restauración) | Ricardo | ✅ |
| Responsable de conocimiento (aprueba publicaciones) | Ricardo | ✅ |
| Horario de atención humana | lun–sáb 08:00–20:00 Lima (provisional en `avisos.ts`) | ⚠️ confirmar |

## 4. Datos

| Dato | Valor | Estado |
| --- | --- | --- |
| Retención (`CONVERSATION_RETENCION_HISTORIAL_DIAS`) | **365** (decisión de Ricardo); el worker `retencion.py` borra con tombstone, sin resucitar | ✅ decidido |
| Migrar el historial del número (T046, `tools/migrar_historial.py`) | — | ⛔ falta autorización expresa |
| Texto de privacidad que mencione el servicio nuevo | — | ⛔ revisar con legal |

## 5. Evidencias técnicas (local, ficticio)

| Área | Evidencia |
| --- | --- |
| Autonomía y conversación | [evidencia-autonomia.md](evidencia-autonomia.md) |
| Operaciones comerciales con CRM real | [evidencia-operaciones-crm.md](evidencia-operaciones-crm.md) |
| Atención humana y bandeja | [evidencia-atencion.md](evidencia-atencion.md) |
| Sincronización de capturas | [evidencia-sincronizacion.md](evidencia-sincronizacion.md) |
| Calidad (DeepSeek real) | [evidencia-calidad.md](evidencia-calidad.md) |
| Carga | [evidencia-carga.md](evidencia-carga.md) |
| Respaldo y restauración | [evidencia-recuperacion.md](evidencia-recuperacion.md) |
| Corte y retorno (incluye QR de agenda y encuesta en NUEVO) | [evidencia-migracion.md](evidencia-migracion.md) |
| Paridad con el chatbot actual | [evidencia-paridad.md](evidencia-paridad.md) |

Suites al 2026-10-05: ver «Estado al cierre» en [tasks.md](tasks.md).

## 6. Diferencias que quedan frente al chatbot actual

- Mensajes manuales desde la consola antigua: en NUEVO se rechazan; se atiende desde la bandeja
  nueva (decisión de diseño, revisable).
- Ubicación: el bot nuevo responde sede, dirección y enlace de Maps desde lo publicado; no envía el
  pin de mapa que manda el menú heredado (las publicaciones no llevan coordenadas).
- Audios: se derivan a una persona hasta elegir proveedor de transcripción.

## 7. Firma

Pasos antes de NUEVO, en orden:

1. Pagar Meta (131042) y comprobar una plantilla real desde el CRM actual.
2. Cargar token, secreto y presupuesto en el `.env` del servidor; crear el operador de Ricardo.
3. SOMBRA en la instancia real durante al menos un ciclo de evento, comparando decisiones con Java.
4. Ensayo de RETORNO en la instancia real.
5. Aprobación expresa de Ricardo para NUEVO.
