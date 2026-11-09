# Modelo de datos: varios números de WhatsApp (spec 025)

Todas las migraciones son solo aditivas.

## Bot: `028_numeros_whatsapp.sql`

### `cuenta_canal` (columnas nuevas)

| Columna | Tipo | Regla |
|---|---|---|
| `nombre` | text | Visible en la consola; hasta 60 caracteres. |
| `numero_visible` | text | E.164 sin «+», por ejemplo `51969485100`. Sirve para los enlaces `wa.me` de la redirección. |
| `proposito` | text NOT NULL DEFAULT `'EVENTOS'` | CHECK `EVENTOS` o `MARCA`. |
| `bienvenida` | text | Opcional; hasta 600 caracteres. Vacía usa la bienvenida de hoy. |
| `guia` | text | Obligatoria si el propósito es `MARCA`; hasta 4000 caracteres. |
| `principal` | boolean NOT NULL DEFAULT false | Índice único parcial: un principal por `(ambito, proveedor)`. |
| `estado` | text NOT NULL DEFAULT `'ACTIVO'` | CHECK `POR_CONECTAR`, `ACTIVO`, `PAUSADO` o `DESCONECTADO`. |
| `waba_id` | text | Cuenta de WhatsApp en Meta; con ella se buscan los avisos `account_update`. |
| `coexistencia` | boolean NOT NULL DEFAULT false | Lo informa Meta (`is_on_biz_app`). |
| `token_cifrado` | bytea | AES-GCM con nonce. Vacío significa que usa el token global. Nunca sale por la API. |
| `ultimo_aviso` | timestamptz | Último aviso válido de Meta para el número. |

**Relleno** (en la misma migración):
- la única cuenta `whatsapp` en fase `NUEVO` queda con `principal=true` y `estado='ACTIVO'`;
- su `numero_visible` queda vacío y lo completa el alta en la consola. Mientras tanto, los enlaces usan la configuración
  del CRM.

**Transiciones de `estado`:**

```text
POR_CONECTAR ──(comprobar en verde + primer aviso)──▶ ACTIVO
ACTIVO ──(Pausar)──▶ PAUSADO ──(Reanudar)──▶ ACTIVO
ACTIVO|PAUSADO ──(account_offboarded / PARTNER_REMOVED)──▶ DESCONECTADO ──(account_reconnected)──▶ ACTIVO
```

Solo `ACTIVO` contesta. En cualquier otro estado, los mensajes se guardan pero no abren turno.

### `conversacion.celular_hasta` (timestamptz, nula)

- Un eco del dueño la fija en `now() + celular_pausa_min`.
- La cola de turnos ignora las conversaciones con `celular_hasta > now()`.
- «Devolver al bot» la deja en NULL.

### Ecos (sin migración)

Un mensaje del dueño desde su celular se guarda en `mensaje` así:
- `direccion='SALIENTE'`, `procedencia='VIVO'`;
- `provider_message_id` = el `id` del eco, de modo que un eco duplicado se descarta;
- `contenido` = el eco tal cual llega, más `"eco": true`;
- `texto` = el cuerpo del mensaje.

Si no había conversación con esa persona, se crea en el número del eco.

## CRM: `V53__numeros_whatsapp.sql`

### `evento_numero`

| Columna | Tipo | Regla |
|---|---|---|
| `evento_id` | uuid NOT NULL | FK a `evento(id)`, con ON DELETE CASCADE. |
| `cuenta_id` | uuid NOT NULL | La `cuenta_canal.id` del bot (UUIDv7). |
| `numero_visible` | text NOT NULL | Copia para armar los enlaces sin llamar al bot. |
| `nombre` | text NOT NULL | Copia para la consola. |
| `orden` | int NOT NULL | 0 es el número de los enlaces y de las inscripciones por la landing. |

- PK `(evento_id, cuenta_id)`.
- Un evento sin filas es un evento del principal: así quedan todos los existentes y la publicación no lleva `numeros`.

### `asistente.cuenta_whatsapp_id` (uuid, nula)

- Es la cuenta por la que se inscribió la persona: el `subject_ref.account_id` de `INSCRIBIR`.
- Queda nula si se inscribió por la landing o antes de esta spec.

### Publicación del EVENTO hacia el bot (`facts`)

```json
"numeros": [{"cuenta_id": "0199…", "numero": "51969485100", "nombre": "Kelin Merma"}]
```

Va ordenado por `orden` y se omite si el evento no tiene filas.

### Auditoría (`Acciones`)

| Acción | Detalle |
|---|---|
| `NUMERO_WHATSAPP_CONECTADO` | `{cuenta_id, numero_visible}` |
| `NUMERO_WHATSAPP_ACTUALIZADO` | `{cuenta_id, campos:[…], estado}` |
| `EVENTO_NUMEROS_CAMBIADOS` | `{evento_id, antes:[…], despues:[…]}` |

Ninguna lleva tokens.
