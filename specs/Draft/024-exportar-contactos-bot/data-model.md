# Modelo de datos: spec 024

Esta spec no crea tablas. Usa las que ya existen y agrega un dato en un `jsonb` que ya está en la base.

## Bot (`conversation-service`)

### `identidad_canal.evidencia` (jsonb, ya existe)

| Clave | Antes | Ahora |
|---|---|---|
| `nombre` | solo Messenger e Instagram (portero) | también WhatsApp: `contacts[].profile.name` del webhook. Se limpia con `nombre_publico`, se guarda como mucho 80 caracteres y se actualiza solo si cambió. Se borra con la identidad. |

### `Entrada` (modelo de dominio, `dominio/modelos.py`)

- Campo nuevo opcional: `nombre_perfil: str | None = None`, con un máximo de 80 caracteres. Si viene vacío o inválido,
  queda en `None`. **Nunca** hace fallar el ingreso del mensaje.

### Vista de lectura: `ContactoBot` (respuesta de `GET /v1/contactos`)

| Campo | Origen | Regla |
|---|---|---|
| `telefono` | `identidad_canal.interlocutor` (wa_id, sin `+`) | Se devuelve en E.164 con `+`. Una fila por teléfono. |
| `nombre_perfil` | `evidencia->>'nombre'` de la identidad más reciente de ese teléfono | Puede ser `null`. |
| `nombre_chat` | `observacion.valor` más reciente con `campo='nombre'` | Puede ser `null`. |
| `ultima_vez` | `max(mensaje.occurred_at)` de los `ENTRANTE` (vivos o importados) | Siempre presente. Ordena de más reciente a más antiguo. |

Filtros fijos:
- `cuenta_canal.proveedor = 'whatsapp'`;
- la cuenta está entre las del operador;
- `NOT conversacion.postulante`;
- al menos un mensaje `ENTRANTE`.

## CRM (Spring)

### Relación persona–evento (solo lectura)

| Fuente | Condición | Aporta |
|---|---|---|
| `asistente` | `evento_id = :evento` | teléfono y `nombre` (prioridad 1) |
| `conversacion_atribucion` | `evento_id = :evento AND estado = 'APLICADO'` | teléfono |
| `recorrido_persona` ⨝ `campana` | `campana.evento_id = :evento` | teléfono |

Para el export global, el nombre de prioridad 1 sale de la inscripción más reciente de ese teléfono en cualquier evento
(`asistente` ordenado por fecha de creación).

### Fila del Excel: `FilaContacto`

| Columna | Valor |
|---|---|
| Número | `telefono` E.164, como celda de texto |
| Nombre | inscripción → `nombre_chat` → `nombre_perfil` → vacío. Si empieza con `= + - @`, va con un apóstrofo delante. |

### `auditoria` (V1, ya existe; solo inserción)

| Campo | Valor |
|---|---|
| `actor` | `CONSOLA` |
| `accion` | `EXPORTAR_CONTACTOS_BOT` |
| `entidad` / `entidad_id` | `evento` / id del evento, o `null` si es global |
| `detalle` | `{"alcance":"todos"\|"evento","filas":N}`, sin datos personales |

## Estados

No hay transiciones de estado: la exportación es una lectura. Repetirla no cambia nada.
