# Plan técnico: bienvenida por evento

Spec: [spec.md](spec.md) · Fecha: 26/10/2026 · Rama: `feat/019-bienvenida` (sobre `feat/018-pagos-nucleo`)

## Lo que hay hoy (verificado en el código)

- El CRM programa los envíos (`envio_programado` + `EnvioWorker`). En producción, la entrega la hace el
  **servicio de conversación** (el bot), que es dueño del canal de WhatsApp (`RuteoDeEnvios` → API de envíos del bot).
- El contrato de envíos del bot acepta: `text`, `template` (con cabecera **PNG en base64 ≤ 512 KiB**, la del QR),
  `image` (medio privado ya guardado), `location` e `interactive`.
  **No acepta video ni documento**, y los bytes dentro del JSON no sirven para un video de 16 MB.
- La Cloud API de Meta acepta medios **por enlace** (`image|video|document: { link }`) y plantillas con cabecera
  `IMAGE|VIDEO|DOCUMENT` por enlace. Meta descarga el archivo una vez.

## Diseño

```
AsistenteConfirmado ──► AgendaService.programarBienvenida (CRM)
                          │  resuelve la bienvenida: la de la campaña atribuida o, si no, la del evento
                          │  una fila por paso en envio_programado (plantilla = "bienvenida:<n>", offset del orden)
                          ▼
                 EnvioWorker (reintentos, una sola vez, baja, tope, día terminado)
                          │  ventana abierta  → contenido libre {text | image | video | document} con link firmado
                          │  ventana cerrada  → plantilla de respaldo (cabecera por link) o SUPRIMIDO con su motivo
                          ▼
            API de envíos del bot (contrato v1 + tipos nuevos)  ──►  Meta Cloud API
```

| Pieza | Dónde | Qué |
| --- | --- | --- |
| `Bienvenida`, `PasoBienvenida` (TEXTO/IMAGEN/VIDEO/DOCUMENTO, texto, archivo, plantilla de respaldo) y `Orden` (`ANTES_DE_LA_ENTRADA` o `DESPUES`) | CRM, módulo `campanas` (dueño de campañas y eventos) | Dominio puro + migración V46 `bienvenida` y `bienvenida_paso` (dueño: campaña o evento) |
| `ArchivosDeBienvenida` | CRM, almacén de campañas (disco/S3) | Valida tipo y tamaño al subir (imagen 5 MB, video 16 MB, documento 100 MB); da un **enlace firmado temporal** (S3 presigned, 1 h) al enviar |
| `BienvenidaDe` (puerto en `shared`) | CRM | La agenda pregunta «¿qué bienvenida le toca a esta persona?» sin conocer campañas |
| `AgendaService.programarBienvenida` | CRM, `scheduling` | En `AsistenteConfirmado`: una fila por paso; nada si el día terminó (017) |
| `EnvioEjecutor` | CRM, `scheduling` | Arma el contenido libre o la plantilla según la ventana; el archivo, por enlace firmado |
| Contrato de envíos | bot (`contratos.py`) + `contracts/` | `ContenidoMedio {type: image|video|document, link, caption, filename}` y `header_media {type, link}` en plantillas |
| Canal Meta | bot (`infraestructura/meta.py`) | Manda `{type: video, video: {link, caption}}`, etc.; el canal falso los graba |
| Consola | `crm-ui` | Sección «Al confirmarse» en la campaña y en el evento: pasos, subir archivo, orden, plantilla de respaldo, vista previa |

## Resiliencia

| Riesgo | Medida |
| --- | --- |
| Envío repetido (aviso o confirmación repetidos) | Una fila por (asistente, día, `bienvenida:<n>`, offset) en `envio_programado`: el UNIQUE que ya existe |
| Falla del canal | Reintentos del worker; agotados, `FALLIDO` con motivo; los demás pasos siguen (cada paso es una fila) |
| Ventana cerrada | Plantilla de respaldo aprobada o `SUPRIMIDO` con motivo `VENTANA_CERRADA_SIN_PLANTILLA` |
| Archivo borrado o enlace vencido | El enlace se firma al despertar el envío, no al programarlo; si falta el archivo, `FALLIDO` con motivo |
| Evento pasado o en curso | Misma regla que los recordatorios (017): día terminado, nada |
| Baja o supresión | Las reglas de la agenda y el gate que ya existen |

## Orden de trabajo

1. Dominio + V46 + pruebas de unidad.
2. Archivos (validación, almacén, enlace firmado) + pruebas.
3. Puerto `BienvenidaDe` + `AgendaService.programarBienvenida` + `EnvioEjecutor` con ventana y respaldo.
4. Bot: contrato de medios por enlace + canal Meta + canal falso + pruebas de contrato.
5. API de administración + consola «Al confirmarse».
6. Aceptación (AC-01…AC-10, de pago y gratuito), e2e bot↔CRM y Playwright, y escenarios con DeepSeek.
