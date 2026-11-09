# Guía de prueba: varios números de WhatsApp (spec 025)

## 1. En local, sin Meta

**Requisitos:**
- bases de prueba en 15434 (bot) y 15435 (CRM), o H2 para el CRM;
- nunca los puertos 5433, 5434, 8080 ni 4200.

**Suites:**
- `cd conversation-service && TEST_DATABASE_URL=postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation uv run pytest`
- `./mvnw verify` (H2, como el CI)
- `cd crm-ui && npx ng test --watch=false`

**E2E HTTP bot ↔ CRM:** `conversation-service/tools/probar_integracion_crm.py numeros`. Usa dos números falsos, Renaser
(principal) y Kelin, y comprueba:

| Paso | Espera |
|---|---|
| «hola» a cada número | Cada menú lista solo su evento: Kelin, de pago; Renaser, gratuito (AC-01) |
| Kelin con `MARCA`, sin código | Respuesta de la guía, sin eventos de Renaser (AC-02) |
| Código de Kelin al número de Kelin, inscripción y pago | El pase sale con la cuenta de Kelin (AC-03) |
| Código de Renaser al número de Kelin | Enlace `wa.me/<renaser>?text=…(c:código)`, sin datos del evento (AC-04) |
| Recordatorios | Cada uno sale por la cuenta de su inscripción (AC-05) |
| Plantilla que falta en la cuenta de Kelin | Pendiente con motivo, nunca por la otra cuenta (AC-06) |
| Firma inválida o número sin alta | 401 o 403, sin guardar nada (AC-07) |
| Evento en los dos números, inscripción por uno y «Reenviar mi QR» por el otro | Un solo pase (AC-13) |
| Eco firmado de Kelin | Mensaje «desde el celular», y el bot calla 12 h (AC-15) |
| `account_offboarded` y `account_reconnected` | `DESCONECTADO`, luego `ACTIVO` (AC-16) |

**Playwright:** `E2E_SPECS=tests/numeros-whatsapp.spec.ts e2e/playwright/correr-grupos.sh <carpeta>`, a 1280 × 800 y
390 × 844. Cubre:
- Ajustes → «Conectar número», con el registro integrado falso del perfil `dev` (AC-17);
- «Comprobar conexión» (AC-14);
- edición de propósito, bienvenida y guía;
- casillas de números en el evento, y el enlace de la landing con `wa.me/51969485100` (AC-08);
- filtro de la Bandeja (AC-09) y Excel por número (AC-10);
- que nunca aparezca un token (AC-12).

**Evals de DeepSeek:** escenarios nuevos de `MARCA` y de redirección en `evals/`.

## 2. Preparar Meta (lo hace Ricardo, una sola vez)

1. **Verificar el negocio Renaser Lab:** Configuración del negocio → Centro de seguridad.
2. **App «Renaser Lab CRM» (1455496459751864):**
   - pedir **acceso avanzado** a `whatsapp_business_management` y `whatsapp_business_messaging`, en Revisión de la app;
   - completar el alta como **proveedor de tecnología**.
3. **Registro integrado:** en la app, en Facebook Login for Business, crear una configuración de WhatsApp con
   coexistencia. Su `config_id` va a `RENASER_META_REGISTRO_CONFIG_ID`.
4. **Dominio:** agregar `crm.23-21-173-90.sslip.io` a los dominios permitidos del SDK de JavaScript, con HTTPS.
5. **Avisos:** en Configuración de WhatsApp de la app, suscribir los campos `messages`, `smb_message_echoes` y
   `account_update`. La URL no cambia.
6. **Servidor:**
   - `CONVERSATION_META_APP_ID=1455496459751864`;
   - `CONVERSATION_CLAVE_TOKENS`, que la genera el despliegue si falta;
   - `RENASER_META_REGISTRO_CONFIG_ID`.
7. **Plantillas:** crear y aprobar en la cuenta de Kelin las mismas plantillas de pase, recordatorio y pago.

## 3. Conectar el número de Kelin (con el OK de Ricardo)

1. Kelin actualiza WhatsApp Business a la versión 2.24.17 o posterior y tiene el celular a la mano.
2. En Ajustes → Números de WhatsApp, pulsar «Conectar número», entrar con un usuario de Facebook con acceso al
   portafolio de Kelin, elegir el 969 485 100 y confirmar en el celular.
3. Pulsar «Comprobar conexión»: todo en verde, salvo quizás las plantillas mientras Meta las aprueba.
4. Ponerle nombre, propósito `MARCA`, bienvenida y guía.
5. `bash deploy/revisar-numeros-meta.sh 969485100` debe responder **OK**.
6. Marcar el evento de Kelin con su número y escribir desde dos celulares.
