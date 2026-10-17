# Contrato: puerto `Canal`, portero y eventos normalizados

Estado: **propuesto** (diseño de la spec 014); no está implementado.

## Procesos

| Proceso | Entrypoint (misma imagen que `conversation-service`) | Hace |
|---|---|---|
| bot (existe) | `python -m renaser_conversacion` | conversación, recorridos, políticas, IA, historial, outbox |
| **portero de redes** (nuevo) | `python -m renaser_conversacion.portero` | webhooks públicos de redes, verificación de firma, adaptadores `Canal`, reglas de comentario/DM (Strategy), envíos por red con cupo por cuenta, renovación de tokens, sondeo, salud |

Si el portero cae, WhatsApp y el bot siguen; si el bot cae, el portero guarda los eventos y los entrega al volver.

## Evento normalizado (el portero → el bot, mismo contrato de ingreso que WhatsApp)

El portero llama al endpoint de ingreso del bot con credencial de servicio y una `Idempotency-Key` =
`evento_id`. Campos comunes: `evento_id` (`<red>:<cuenta_externa>:<id_proveedor>`), `red`, `cuenta_externa`,
`ocurrio_en`, `persona{id_externo, usuario?}` (nunca nombre real), `crudo_hash`, `tipo`.

| `tipo` | Campos propios |
|---|---|
| `MENSAJE` | `mensaje_id`, `texto?`, `adjuntos[]`, `respuesta_a_historia?`, `mencion_historia?`, `ref?` |
| `BOTON` | `payload`, `mid?` |
| `DISPARO` | (el portero decidió abrir conversación tras un comentario) `comentario_id`, `publicacion`, `regla_id`, `campana_codigo`, `etiqueta`, `contenido_inicial{texto, botones[]}`, `ventana: PRIVADA_7D` |
| `LEIDO` | `marca?` |

Los `COMENTARIO` y `MENCION` **no pasan al bot**: los resuelve el portero con sus reglas; solo si una regla abre
conversación se emite `DISPARO`. Se descartan en `normalizar`: eco, eliminados, no soportados, propios.

## Salida (bot → portero)

El despachador del bot, para un envío con `destino_remoto='portero'`, llama
`POST /interno/v1/envios` del portero (credencial de servicio, idempotente por `envio_id`) con
`{envio_id, cuenta_externa, persona|comentario_id, contenido, ventana, prioridad}`. El portero responde `202` y
encola en la cuenta. El resultado vuelve por el mecanismo de **acuse** existente:
`POST bot /v1/acuses {envio_id, estado: ENTREGADO|RECHAZADO|INCIERTO, id_externo?, motivo?}`. Un envío sin acuse
pasado su plazo queda `INCIERTO` (igual que hoy). **Un solo emisor por conversación**: el bot; el portero solo
ejecuta.

## Puerto `Canal` (dentro del portero)

```python
class Canal(Protocol):
    red: str
    def verificar(self, cabeceras: Mapping[str,str], cuerpo: bytes) -> bool: ...
    def normalizar(self, carga: Mapping) -> list[EventoEntrante]: ...
    def enviar(self, cuenta: CuentaRed, destino: Destino, contenido: Contenido, contexto: ContextoEnvio) -> Resultado: ...
    def responder_comentario(self, cuenta: CuentaRed, comentario_id: str, texto: str) -> Resultado: ...
    def capacidades(self, cuenta: CuentaRed) -> Capacidades: ...
    def salud(self, cuenta: CuentaRed) -> Salud: ...
    def renovar(self, cuenta: CuentaRed) -> Credencial | None: ...
```

`Resultado` = `ENTREGADO{id_externo}` · `RECHAZADO_DEFINITIVO{motivo}` · `REINTENTABLE{motivo,despues}` ·
`INCIERTO{motivo}`. `Capacidades`: `comentarios_webhook`, `respuesta_publica`, `respuesta_privada`,
`dm_a_quien_escribio`, `dm_entrante`, `botones_max`, `titulo_boton_max`, `ventana_mensaje_h`,
`ventana_privada_dias`, `verifica_seguidor`, `sondeo`, `historias`. El adaptador de WhatsApp **no** se mueve al
portero: sigue en el bot (`infraestructura/meta.py`) y se declara con el mismo puerto para que el motor sea
uniforme.

## Webhooks HTTP (portero)

| Ruta | Comportamiento |
|---|---|
| `GET /webhooks/{instagram|messenger}` | `hub.mode=subscribe` + `hub.verify_token` en tiempo constante → eco de `hub.challenge`; si no, 403 |
| `POST /webhooks/{instagram|messenger}` | firma `X-Hub-Signature-256` con el/los secretos de la app; 401 si falla (registra longitud y presencia de cabecera, **no** el cuerpo); guarda `portero_evento`; 200 solo si quedó guardado; 500 si no (Meta reintenta) |
| `POST /webhooks/tiktok` | solo si la cuenta lo declara; verificación por definir (T-fase 4) |

Caddy enruta `/webhooks/*` y `/oauth/*` públicos al portero; `/interno/*` solo en la red de Docker.

## Clasificación de errores (Meta)

Tabla de dato en `portero/canales/errores.py` (ver research R8) con prueba por código.

## Compatibilidad

`SujetoCanal` (WhatsApp) no cambia. `AtribucionCRM.canal` pasa a `Literal["WHATSAPP","INSTAGRAM","MESSENGER","TIKTOK"]`
(opcional, defecto `WHATSAPP`). Prueba de contrato: los JSON actuales de 019/020 se validan sin cambios.
