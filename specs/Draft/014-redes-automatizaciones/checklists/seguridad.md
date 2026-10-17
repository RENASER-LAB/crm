# Auditoría de seguridad de la spec 014 (T053)

Revisión enfocada (16/10/2026, rama `014/cierre`) de lo nuevo de la spec: portero, vínculo `(r:token)`, catálogo y
sobre entre portero y CRM, cuentas y OAuth de Meta, API de la consola y pantallas. Fuente leída, pruebas corridas en
local con dobles; no se probó contra Meta ni contra producción. Severidad: **Alta** (se podía perder dinero, datos o
mensajes), **Media** (necesita otra condición), **Baja** (endurecimiento).

## Hallazgos y arreglos

| # | Qué | Sev. | Arreglo | Prueba |
|---|---|---|---|---|
| S1 | La credencial de cada cuenta viajaba del CRM al portero en un formato que el portero **no podía leer** (el CRM usaba `v1:` + AAD con el `source_id`; el portero esperaba base64 sin AAD). Resultado: ninguna cuenta real habría podido enviar nada y el portero la habría marcado «requiere reconexión» | Alta (funcional; también empujaba a «arreglarlo» aflojando el cifrado) | `CifradoTransito` en el CRM, idéntico al del portero: AES-GCM, nonce de 12 bytes, base64, sin AAD, `REDES_CLAVE_TRANSITO` en base64. La clave en reposo conserva su AAD | `CifradoTransitoTest` (CRM) y `test_portero_cifrado_cruzado.py` (portero) con el **mismo vector fijo** |
| S2 | El despliegue generaba `REDES_CLAVE_TRANSITO` con `openssl rand -hex 32` (64 caracteres: no son 32 bytes en base64, ninguno de los dos lados la acepta) | Alta (funcional) | `openssl rand -base64 32`, con validación de que decodifica a 32 bytes y regeneración si no | `desplegar.remoto.sh` (`base64_de_32`) |
| S3 | El portero se presentaba ante el CRM con la credencial del bot (`CONVERSATION_CRM_TOKEN`) en lugar de `PORTERO_SERVICIO_TOKEN`, la única que el CRM acepta en `/api/integraciones/redes/v1`. Catálogo y sobre habrían dado 403 | Media (funcional) | El portero usa `PORTERO_SERVICIO_TOKEN`; sin ella falla cerrado | `portero/app.py`; `PorteroIntegracionController` 401/403 en `RecepcionIT.credencial` |
| S4 | Un código `(r:…)` **reenviado** a otra persona la vinculaba al instante con el teléfono de quien lo escribió (suplantación: heredaba etiquetas, campaña y el historial del contacto de red) | Alta | El código solo deja una confirmación pendiente; el bot pregunta «¿Eres @usuario de Instagram?» (Sí/No) y solo con «Sí» se vincula; tras vincular avisa **por la red** «terminado en NNNN; si no fuiste tú, responde NO» y un NO desvincula, avisa al CRM y suelta toda unión de fichas. Un token sigue siendo de un solo uso y vence a los 7 días | `test_vinculo.py` (13 pruebas), escenario `ig-q3-token-ajeno`, `RecepcionIT.revocadoPorLaPersona` |
| S5 | La unión automática de fichas (A.11) podía mezclar personas distintas si se unía por un dato no verificado | Alta (si se hacía mal) | La unión **solo** nace del vínculo confirmado por el código de WhatsApp (teléfono sacado del propio canal de WhatsApp). Un teléfono/correo escrito en el chat se guarda aparte como «sin verificar» (`telefono_no_verificado`) y no une ni autoriza escribir a ese número. Nada se borra: la ficha queda `unida_a`, auditada (`RED_CONTACTO_UNIDO`) y se puede deshacer | `RecepcionIT.unionPorTelefonoVerificado`, `sinCodigoNoUne`; `test_redes_turnos.py` (dato sin verificar) |
| S6 | Los webhooks leían el cuerpo entero aunque faltara `Content-Length` (envío por trozos) antes de revisar el tope de 1 MiB | Media | Se lee por trozos y se corta al pasar 1 MiB; además Caddy limita 1 MiB en las rutas públicas del portero | `test_cuerpo_enorme_sin_content_length_tambien_es_413` |
| S7 | `/api/integraciones/*` (bots y portero, con credencial propia) no tenía tope de tamaño en Caddy | Baja | `request_body` de 2 MiB para esas rutas en `deploy/crm.caddy` | `caddy validate` (verificación de despliegue) |
| S8 | `portero_evento.error` guardaba el mensaje de cualquier excepción; el de la base o la red puede traer valores de la consulta (datos de la persona) | Baja | Solo el tipo de la excepción y, de las propias, el motivo | `test_el_error_guardado_no_arrastra_datos_de_la_excepcion` |
| S9 | `debug_token` de Facebook mandaba `app_id|secreto` en la dirección | Baja | El secreto de la app va en la cabecera `Authorization`; solo `input_token` queda en la consulta (Meta lo exige así) | `ClienteGraphMetaTest`/`SoloLecturaMetaTest` |
| S10 | La Bandeja solo listaba la cuenta de WhatsApp; las conversaciones de redes ni se veían ni se podían contestar desde su cuenta | Media (funcional) | El bot lista por `canal` (solo cuentas del mismo ámbito que el actor ya puede ver); el CRM contesta desde la cuenta de cada conversación; la consola del CRM recibe sola las cuentas de redes | `test_bandeja_redes.py`, `BandejaControllerIT` |
| S11 | Las acciones de la regla llegaban al portero con `tipo` y el motor esperaba `accion`: una regla creada en la consola no habría hecho nada | Media (funcional) | El portero acepta las dos formas | `test_portero_regla_del_crm.py` |

## Revisado sin hallazgo

- **Secretos y tokens**: ninguna respuesta de la API ni de la consola lleva credenciales (`Cuenta.toString`,
  `CuentaNueva.toString`, auditoría sin la clave; `ClavesNoSeFiltranIT`). Los clientes de Meta capturan
  `RestClientException` y lanzan un mensaje llano sin la dirección. En el portero solo se registra el **tipo** de la
  excepción. La credencial se descifra en memoria, se manda a Meta en `Authorization` y no se guarda en
  `portero_evento`, `portero_interaccion` ni logs.
  *Límite honesto*: dos llamadas de Meta exigen el token en la dirección (`ig_exchange_token`, `ig_refresh_token`, y
  `input_token` de `debug_token`); no se registran direcciones, pero cualquier proxy delante de Meta las vería.
- **Firma de webhooks**: HMAC-SHA256 del cuerpo crudo, comparación con `hmac.compare_digest` sin cortocircuito entre
  secretos, cada red con el suyo, 401 sin copiar cuerpo ni cabecera, cuerpo guardado antes de responder 200. GET de
  verificación con el token en tiempo constante; sin token configurado, todo falla cerrado.
- **Dominios fijos (SSRF)**: Graph usa `graph.instagram.com`, `graph.facebook.com`, `api.instagram.com` y `www.instagram.com`
  escritos en el código; ninguna dirección sale de datos de terceros (los adjuntos se descartan al llegar al bot, solo
  viaja su tipo). `httpx` no sigue redirecciones; el CRM→portero y portero→bot son nombres internos de compose.
- **Autorización**: `/api/admin/redes/**` queda detrás del `basic_auth` de Caddy (`/api/admin*`) y apagado sin
  `RENASER_GESTION_EVENTOS`. `/api/integraciones/redes/v1/*` exige la credencial del portero, comparada con
  `MessageDigest.isEqual`, y sin ella configurada cierra (403). `/interno/*` devuelve 404 desde fuera (Caddy) y además
  pide `PORTERO_SERVICIO_TOKEN` en tiempo constante.
- **Inyección SQL**: todo con parámetros; los únicos fragmentos dinámicos (`UPDATE … SET {columnas}` del catálogo,
  filtros del Registro) se arman con nombres fijos del código.
- **XSS**: usuario, texto del comentario y título de la publicación son texto de terceros; Angular los escapa y no hay
  `innerHTML` ni `bypassSecurityTrust*` en lo nuevo (prueba `registro.spec.ts`: `<img onerror>` queda como texto).
  El portero recorta el texto a 500 caracteres.
- **Reintentos que duplican mensajes**: el evento entra una vez (`UNIQUE(cuenta,id,tipo)`), el DISPARO al bot es
  idempotente por `evento_id`, el envío al portero por `envio_id`, el acuse por `envio_id`, el sobre al CRM por su
  `Idempotency-Key`; un envío cuyo resultado se desconoce queda `INCIERTO` y **nunca** se reintenta.
- **Datos personales en registros**: el teléfono se enmascara en la auditoría y el aviso de vínculo solo dice los
  cuatro últimos dígitos; el CRM guarda el id de la red como hash. El texto de un tercero se guarda recortado y el
  evento crudo del portero se purga a los 30 días.

## Riesgos que quedan (a conocimiento del dueño)

1. **El aviso «si no fuiste tú, responde NO» puede no entregarse**: Instagram solo deja escribir a quien escribió en las
   últimas 24 h. Si ya pasó (la persona solo comentó y tocó el botón), el despachador lo rechaza y queda en el envío.
   La confirmación «¿Eres @usuario?» en WhatsApp es la defensa principal; el aviso, la segunda cuando hay ventana.
2. **Quien reciba el código y diga «Sí» miente**: la unión necesita además estar en posesión del enlace. El CRM
   audita y permite revocar y deshacer la unión.
3. La app de Meta sin Acceso Avanzado puede no recibir los webhooks de personas comunes (ver la nota en
   `docs/redes-automatizaciones.md` §5).
4. `state` de OAuth en memoria del CRM (10 min, un solo uso): un reinicio entre el permiso y la vuelta obliga a repetir.
