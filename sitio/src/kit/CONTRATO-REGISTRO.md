# Contrato de envío de registros

Este documento es para quien construya el servidor que reciba los registros. Las páginas ya los
mandan; falta el receptor (más adelante: guardar en una base y mandar a la Conversions API de
Meta). El esquema exacto es `EnvioRegistro`, en `contratos/src/registro.ts`.

## Cómo llega

- `POST` con `Content-Type: application/json` a la URL definida en `PUBLIC_REGISTRO_URL` al
  exportar (`npm run exportar -- <evento> --registro-url https://…`).
- Sin URL, el formulario funciona en **modo demo**: no envía nada y lo avisa en la consola.
- El navegador manda `keepalive: true` y espera hasta 8 s. Si la respuesta no es 2xx (o no
  llega), **reintenta una vez**. Si vuelve a fallar, guarda el cuerpo en `localStorage`
  (`rn-pendientes`, hasta 50) y lo reenvía la próxima vez que la persona abra una página del
  evento. La persona sigue igual a la página de gracias.
- **CORS:** la página puede estar en otro dominio. El servidor debe responder al `OPTIONS` previo
  y devolver `Access-Control-Allow-Origin` con el dominio de las páginas (o `*`) y
  `Access-Control-Allow-Headers: Content-Type`.
- Basta con responder `200` o `204`. El cuerpo de la respuesta no se lee.

## Cuándo llega

| Momento | `completo` | `calificado` | `event_ids` |
|---|---|---|---|
| La persona termina el **paso 1** de un cuestionario de varios pasos | `false` | `null` | `{}` |
| La persona termina **todo** (o el formulario corto, que tiene un solo paso) | `true` | `true` o `false` | `{ lead, complete_registration }` si calificó; `{}` si no |

El envío parcial (paso 1) sale una sola vez por registro, aunque la persona vuelva atrás y avance
de nuevo. Sirve para escribirle a quien abandona el cuestionario.

## Idempotencia

- `registro_id` (UUID) es el mismo en el envío parcial y en el final, y en todos los
  reintentos. Se genera al abrir el formulario y dura mientras dure la pestaña
  (`sessionStorage`).
- **Clave única: (`registro_id`, `completo`).** Un mismo cuerpo puede llegar más de una vez: por
  el reintento, por los pendientes o porque `keepalive` lo manda aunque la página ya cambió.
- El servidor debe hacer un *upsert* por `registro_id`: el parcial crea la fila y el final la
  completa. Si el final llega antes que el parcial (pendientes), el parcial no debe pisarlo.
- Nunca confíes en `calificado` del navegador para nada sensible. Recalcúlalo con `calificar()`
  (`contratos/src/cuestionario.ts`) y el `cuestionario.json` de esa `version_cuestionario`.

## Campos

| Campo | Qué es |
|---|---|
| `registro_id` | UUID del registro (ver arriba) |
| `evento` | Id del evento (`evento.json` → `evento`) |
| `pagina` | `"registro"` (cuestionario), `"landing"` o el nombre de la variante (formulario corto) |
| `version_cuestionario` | `version` del `cuestionario.json` con el que se respondió |
| `paso` | Último paso terminado, empezando en 1 |
| `completo` | `false` en el parcial, `true` en el final |
| `calificado` | `null` en el parcial. En el final: pasó el filtro (sin filtro, siempre `true`) |
| `puntaje` | Suma de `puntos` de las opciones elegidas. `null` en el parcial |
| `respuestas` | `{ id_pregunta: valor }`: texto, lista de textos (opción múltiple) o `true`/`false`. Las opciones viajan con su **texto**. El WhatsApp va como `51XXXXXXXXX`. La sesión va con el id de la sesión. Incluye `acepta_privacidad: true` en el final |
| `utm` | `{ source, medium, campaign, content, term }`, los que haya |
| `fbclid`, `fbp`, `fbc` | Para la Conversions API (`fbc`/`fbp` son las cookies `_fbc`/`_fbp`) |
| `event_ids` | Los `eventID` que usó el Pixel del navegador en `Lead` y `CompleteRegistration`. La Conversions API debe mandar los **mismos** para que Meta no cuente doble |
| `enviado_en` | Fecha ISO de cuando salió del navegador |

## Ejemplo (envío final)

```json
{
  "registro_id": "5b0f8a52-4f0e-4c8e-9a3e-0c2b8e3f1d77",
  "evento": "alquimia-aqp-nov-2026",
  "pagina": "registro",
  "version_cuestionario": 1,
  "paso": 9,
  "completo": true,
  "calificado": true,
  "puntaje": 0,
  "respuestas": {
    "nombre": "Ana Pérez",
    "telefono": "51987654321",
    "consciente": "Sí, completamente",
    "situacion": "Tengo un emprendimiento en crecimiento o etapa inicial.",
    "compromiso": "Estoy 100% seguro y comprometido(a)",
    "confirmacion": "contestaré",
    "acepta_privacidad": true
  },
  "utm": { "source": "facebook", "campaign": "alquimia-nov" },
  "fbclid": "IwAR0abc",
  "fbp": "fb.1.1791300000000.123456789",
  "fbc": "fb.1.1791300000000.IwAR0abc",
  "event_ids": {
    "lead": "1e9f0c3a-2b7d-4e51-8f6a-9c0d1e2f3a4b",
    "complete_registration": "7c2d4e6f-8a9b-4c1d-9e2f-3a4b5c6d7e8f"
  },
  "enviado_en": "2026-11-10T22:14:03.512Z"
}
```

## Lo que el navegador ya hace (no lo repitas)

- Valida cada paso: obligatorios, correo, WhatsApp de 9 dígitos, opciones válidas y palabra de
  confirmación (sin distinguir mayúsculas ni tildes).
- Pide la casilla de privacidad en el último paso.
- Si el campo trampa (`sitio_web`) viene lleno, no envía nada y lleva a gracias.
- No envía después de que terminó la última sesión del evento.
- Dispara el Pixel: `Lead` y `CompleteRegistration` (con los `event_ids` de arriba) y
  `<prefijo>_Lead` si calificó; `<prefijo>_No_Calificado` si no.
