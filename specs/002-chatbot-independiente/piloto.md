# Expediente de piloto — chatbot independiente

**Estado: NO LISTO.** Este expediente reúne lo que debe estar firmado antes de mover un número real
al servicio nuevo. Lo técnico está ensayado en local con canales y modelos falsos; lo que falta son
datos y decisiones del negocio que no se pueden inventar ni ensayar sin consumo real.

## 1. Número y cuenta

| Dato | Valor | Estado |
| --- | --- | --- |
| Número piloto (no el principal de eventos) | — | ⛔ falta |
| `phone_number_id` y WABA | — | ⛔ falta |
| Token de sistema con `whatsapp_business_messaging` (y `whatsapp_business_management` para plantillas) | — | ⛔ falta |
| Secreto de la app para validar el webhook | — | ⛔ falta |
| Dominio de la bandeja (`DOMINIO_BANDEJA`) y DNS | — | ⛔ falta |
| Método de pago de Meta activo (error 131042 pendiente en el número actual) | — | ⛔ falta |

## 2. Presupuesto y tarifas

| Dato | Valor | Estado |
| --- | --- | --- |
| Modelo y proveedor de IA elegidos tras evaluación real (T040/T043) | `deepseek-flash`, instrucciones v2: 94 % útil y correcto, 0 violaciones ([evidencia-calidad.md](evidencia-calidad.md)) | ⚠️ falta conjunto ciego y aprobación |
| Precio por 1.000 tokens (`CONVERSATION_MODEL_PRECIO_1K_TOKENS`) | — | ⛔ falta |
| Tope mensual y alertas 80/100 % (tabla `presupuesto`) | — | ⛔ falta |
| STT: proveedor, precio por minuto, prueba con audios autorizados en español | — | ⛔ falta (hoy cada audio se deriva a una persona) |
| Tarifas de conversación de Meta por categoría | — | ⛔ falta |

## 3. Personas y horarios

| Dato | Valor | Estado |
| --- | --- | --- |
| Operadores con usuario individual (`tools/operadores.py`) y sus cuentas/scopes | — | ⛔ falta |
| Responsable técnico (caídas, envíos INCIERTOS, restauración) | — | ⛔ falta |
| Responsable de conocimiento (aprueba publicaciones) | — | ⛔ falta |
| Horario de atención humana (hoy: lun–sáb 08:00–20:00 Lima, provisional en `avisos.ts`) | — | ⚠️ confirmar |

## 4. Datos

| Dato | Valor | Estado |
| --- | --- | --- |
| Política de retención (`CONVERSATION_RETENCION_HISTORIAL_DIAS`; sin valor no se purga) | — | ⛔ decidir |
| Autorización para migrar historial del número (T046) | — | ⛔ falta |
| Texto de privacidad que mencione el servicio nuevo | — | ⛔ revisar con legal |

## 5. Evidencias técnicas (local, ficticio)

| Área | Evidencia |
| --- | --- |
| Autonomía y conversación | [evidencia-autonomia.md](evidencia-autonomia.md) |
| Operaciones comerciales con CRM real | [evidencia-operaciones-crm.md](evidencia-operaciones-crm.md) |
| Atención humana y bandeja | [evidencia-atencion.md](evidencia-atencion.md) |
| Sincronización de capturas | [evidencia-sincronizacion.md](evidencia-sincronizacion.md) |
| Calidad (sólo modelo falso) | [evidencia-calidad.md](evidencia-calidad.md) |
| Carga | [evidencia-carga.md](evidencia-carga.md) |
| Respaldo y restauración | [evidencia-recuperacion.md](evidencia-recuperacion.md) |
| Corte y retorno | [evidencia-migracion.md](evidencia-migracion.md) |
| Paridad con el chatbot actual | [evidencia-paridad.md](evidencia-paridad.md) |

## 6. Huecos conocidos antes de un corte real

- La entrada con QR como **plantilla con imagen** no existe en el contrato: en fase NUEVO el CRM
  no puede mandar el QR fuera de la ventana de 24 h. Bloquea PAR-03/PAR-07 en NUEVO.
- Listas interactivas (`MenuDelBot.conLista`) sin equivalente en el contrato.
- Mensajes manuales desde la consola antigua: en NUEVO se rechazan; se atiende desde la bandeja nueva.
- STT real pendiente: hoy cada audio se deriva a una persona. La evaluación del modelo real ya se hizo
  con DeepSeek, pero sin un conjunto de casos ciego.

## 7. Firma

Ningún corte se hace sin: todas las casillas ⛔ resueltas, ensayo de corte y retorno repetido en la
instancia real con canal de prueba, y aprobación expresa de Ricardo.
