# Data model: Propósito por cuenta

Solo aditivo (principio VI). Nada de lo existente cambia de forma; las migraciones 021–023 y V40–V41 no se tocan.

## CRM: `V42__red_cuenta_proposito.sql`

```text
red_cuenta_proposito            (1:1 con red_cuenta; sin fila = NINGUNO)
  cuenta_id       uuid PK -> red_cuenta(id)
  tipo            text NOT NULL  CHECK in (NINGUNO, EVENTO, GENERICO, SOLO_ENLACE, HUMANO)
  campana_id      uuid NULL -> campana(id)          -- EVENTO: obligatoria; SOLO_ENLACE: opcional
  texto           text NULL (<= 500)                -- SOLO_ENLACE: mensaje fijo (si no, el de siempre)
  boton           text NULL (<= 20)                 -- SOLO_ENLACE: título del botón
  guia            text NULL (<= 1000)               -- GENERICO (P2): qué hace y qué NO hace la cuenta
  preguntas       text NOT NULL DEFAULT '[]'        -- GENERICO (P2): [{pregunta<=200, respuesta<=600}] (<= 20)
  actualizado_por text NOT NULL, updated_at timestamptz NOT NULL

red_regla  + campana_modo text NOT NULL DEFAULT 'EXPLICITA'
             CHECK in (CUENTA, EXPLICITA, NINGUNA)
           (backfill: campana_id IS NULL -> NINGUNA, si no EXPLICITA)
```

Reglas de integridad (validadas en `GestionPropositos`, 422 en llano por campo):

- `EVENTO`: campaña obligatoria, existente y `estado = 'ACTIVA'`. Que tenga recorrido publicado lo comprueba el
  portero/bot al aplicar (R7) y la consola lo avisa; el CRM no lo sabe (el recorrido vive en el bot).
- `campana_modo = 'EXPLICITA'` exige `campana_id`; `CUENTA` y `NINGUNA` lo ignoran (se guarda NULL).
- `GENERICO` (P2): `guia` no vacía (<= 1000); 0 a 20 preguntas con respuesta no vacía.
- Auditoría: `RED_CUENTA_PROPOSITO` (actor, tipo antes y después, campaña).

## Bot/portero: `024_proposito_por_cuenta.sql`

```text
portero_cuenta  + proposito text NOT NULL DEFAULT 'NINGUNO'     -- sin CHECK: un tipo desconocido se trata como NINGUNO
                + proposito_valido boolean NOT NULL DEFAULT true
                + proposito_motivo text NULL                    -- por qué no es válido (en llano)
                + proposito_campana_codigo text NULL
                + proposito_texto text NULL, proposito_boton text NULL
                + proposito_guia text NULL, proposito_preguntas jsonb NOT NULL DEFAULT '[]'   (P2)
portero_regla   + campana_modo text NOT NULL DEFAULT 'EXPLICITA'
                  (backfill: campana_codigo IS NULL -> NINGUNA)
portero_interaccion + campana_codigo text NULL                  -- la campaña efectiva con que se atendió (R6)
```

## Catálogo (`GET /api/integraciones/redes/v1/catalogo`)

`cuentas[].proposito` (siempre presente) y `reglas[].campana_modo`. Ver
[contracts/catalogo-proposito.md](contracts/catalogo-proposito.md).

## Evento al bot (`POST /v1/redes/eventos`)

`MensajeRed` y `BotonRed` ganan `campana_codigo` (opcional, `^[0-9a-hjkmnp-tv-z]{8}$`); `MensajeRed` gana además
`proposito` (opcional; P2). Los eventos actuales siguen siendo válidos.

## Máquina de decisión

```text
mensaje directo
  ├─ ¿baja, botón, lectura? ───────────────────▶ bot, como hoy
  └─ ¿gana una regla?
        ├─ sí, DM / derivar / ignorar ───────────▶ lo de la regla (campaña efectiva según regla.campana_modo)
        └─ sí, solo etiqueta; o no gana ninguna
              ├─ ¿respuesta a un DM de regla en < 24 h? ─▶ bot con la campaña de esa regla
              └─ propósito de la cuenta (¿válido?)
                    EVENTO ───────▶ bot + campana_codigo
                    GENERICO ─────▶ bot + proposito (P2)
                    SOLO_ENLACE ──▶ DISPARO fijo con botón (1 por 24 h)
                    HUMANO ───────▶ bot + derivar_humano
                    NINGUNO / inválido ▶ no llama al bot; queda en el Registro
```
