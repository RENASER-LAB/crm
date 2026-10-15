# Data Model: Grupos de WhatsApp (spec 013)

## CRM — `V39__grupos_whatsapp.sql` (solo aditiva; corre también en H2)

```sql
CREATE TABLE grupo_whatsapp (
    id             uuid PRIMARY KEY,                       -- UUIDv7 (la Idempotency-Key de la consola)
    nombre         text NOT NULL CHECK (char_length(nombre) BETWEEN 2 AND 80),
    enlace         text NOT NULL,                          -- https://chat.whatsapp.com/<código>
    ciudades       text ARRAY NOT NULL,                    -- normalizadas (sin tildes, minúsculas)
    ciudades_texto text ARRAY NOT NULL,                    -- como las escribió el equipo, para mostrarlas
    fuera_del_peru boolean NOT NULL DEFAULT false,
    activo         boolean NOT NULL DEFAULT true,
    revision       bigint NOT NULL DEFAULT 1,
    creado_por     text NOT NULL,
    creado_en      timestamp with time zone NOT NULL,
    actualizado_en timestamp with time zone NOT NULL
);
ALTER TABLE evento  ADD COLUMN grupo_whatsapp_id uuid REFERENCES grupo_whatsapp (id);
ALTER TABLE campana ADD COLUMN grupo_whatsapp_id uuid REFERENCES grupo_whatsapp (id);

CREATE TABLE grupo_whatsapp_auditoria (                    -- solo inserción
    id uuid PRIMARY KEY, grupo_id uuid NOT NULL, accion text NOT NULL, actor text NOT NULL,
    detalle text, en timestamp with time zone NOT NULL
);
```

Reglas: la unicidad de ciudades entre grupos activos y de «fuera del Perú» se valida en la aplicación (con el
grupo bloqueado) y se prueba; el grupo borrado se registra en la auditoría. Sin datos iniciales.

**Grupo efectivo de una campaña** = el de la campaña si está activo; si no, el del evento si está activo; si no,
ninguno (`origen` = `CAMPANA` | `EVENTO` | `NINGUNO`).

## Feed (CRM → bot), sin cambio de esquema del sobre

`GRUPOS` — `external_entity = "grupos:catalogo"`, `source = "crm"`:

```json
{"type": "GRUPOS", "palabras": [], "respuesta": "Grupos de WhatsApp (3).",
 "facts": {"grupos": [{"id": "…", "nombre": "Arequipa", "enlace": "https://chat.whatsapp.com/…",
                        "ciudades": ["arequipa", "cayma"], "fuera_del_peru": false}]}}
```

`CAMPANA.facts` gana, si hay grupo efectivo: `"grupo_whatsapp_id": "<uuid>"`, `"grupo_origen": "CAMPANA|EVENTO"`.

## Bot — `020_grupos_whatsapp.sql` (solo aditiva)

```sql
CREATE TABLE grupo_whatsapp_envio (            -- qué enlace se mandó a quién (solo inserción)
    id uuid_v7 PRIMARY KEY, ambito text NOT NULL, interlocutor text NOT NULL,
    conversacion_id uuid_v7 NOT NULL, campana_id uuid, grupo_ref text NOT NULL,   -- id del CRM o 'general'
    enlace text NOT NULL, motivo text NOT NULL,                                    -- CIUDAD|FUERA_DEL_PERU|CAMPANA|EVENTO|GENERAL
    created_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX ON grupo_whatsapp_envio (ambito, interlocutor, enlace);

CREATE TABLE grupo_whatsapp_eleccion (         -- lo que eligió cuando la campaña era de otra ciudad
    ambito text NOT NULL, interlocutor text NOT NULL, campana_id uuid NOT NULL, grupo_ref text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(), PRIMARY KEY (ambito, interlocutor, campana_id));
```

Ciudad de la persona: `observacion(campo='ciudad')`, la más reciente (sin tabla nueva); el historial son las
filas anteriores.

## Estados del hilo (en el bot, deducidos del último mensaje que salió)

| Último saliente termina en | Espera | Respuesta válida |
|---|---|---|
| `¿De qué ciudad eres?` | ciudad | botón `grupo:ciudad:<id>`/`otra`/`fuera`, o texto con la ciudad |
| `Escríbeme el nombre de tu ciudad.` | ciudad (tras «Otra ciudad») | texto |
| `¿Qué grupo te paso?` | elegir | botón `grupo:elegir:<campana>:<id>` |
