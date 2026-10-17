# Data Model: Rediseño del panel del CRM

**Fase 1 de** [plan.md](plan.md) · Contrato en [contracts/panel-api.yaml](contracts/panel-api.yaml)

**No hay tablas nuevas ni migraciones.** El rediseño lee datos que ya existen (ver R4 de
[research.md](research.md)). Lo nuevo son las vistas que devuelven los endpoints de `/api/admin/panel`
y dos preferencias del navegador.

## Periodo

| Valor | Actual | Anterior |
|---|---|---|
| `SEMANA` (por defecto) | Los últimos 7 días, contando hoy, en hora de Lima | Los 7 días anteriores a esos |
| `MES` | Los últimos 30 días | Los 30 días anteriores |

Todas las vistas con periodo devuelven `desde` y `hasta`, para que la consola muestre el rango.

## Indicador

| Campo | Regla |
|---|---|
| `clave` | `LEADS_NUEVOS`, `NECESITAN_PERSONA`, `INSCRITOS` o `ASISTENCIA_ULTIMO_EVENTO` |
| `valor` | Entero ≥ 0. En la asistencia, el número de personas escaneadas |
| `anterior` | Valor del periodo anterior. **Nulo** si no aplica: «necesitan a una persona» es un estado de ahora, y la asistencia no tiene periodo |
| `variacion` | Porcentaje con un decimal. **Nulo** si `anterior` es nulo o 0. Nunca infinito ni un 0 % falso |
| `total` | Solo en la asistencia: los registrados de ese evento |
| `eventoId`, `evento` | Solo en la asistencia: qué evento es. Nulos si todavía no hubo ninguno |

## Origen de leads

Por cada fila: `origen` (`LANDING`, `CTWA`, `WHATSAPP` o `IMPORTACION`), la `cantidad` y el
`porcentaje`. En `WHATSAPP` va además un `desglose` por `MENU`, `INSCRIPCION_A_MEDIAS` y `CONSULTA`.

Solo aparecen los orígenes que tienen al menos un lead en el periodo. La vista también trae el
`total`.

## Punto de conversión

Hay uno por día del periodo, sin huecos: los días sin leads van con 0 leads y la tasa nula. Cada
punto lleva:
- la `fecha`;
- los `leads` nuevos de ese día;
- los `inscritos`, es decir, cuántos de esos leads se inscribieron;
- la `tasa`, un porcentaje que es **nulo si `leads` vale 0**.

La vista trae también la tasa del periodo y su `variacion` frente al periodo anterior.

## Rendimiento por campaña

Hay una fila por campaña con algún día dentro del periodo, o por campaña activa. Cada fila lleva:
- `campanaId`, `campana`, `eventoId` y `evento`;
- los `leads`, los `inscritos` (registros) y las `conversaciones` del periodo;
- la `conversion`, que vale `inscritos / leads` y es **nula si `leads` vale 0**.

Las filas van ordenadas por inscritos, de mayor a menor.

## Actividad

| Campo | Regla |
|---|---|
| `tipo` | `MENSAJE_ENTRANTE`, `LEAD_NUEVO`, `INSCRIPCION` o `ESCANEO` |
| `ocurrido` | Instante, en UTC. La consola lo muestra en hora de Lima, como «hace 2 min» |
| `titulo` | Por ejemplo, «Mensaje de Ana Torres» o «Ana Torres se inscribió a …» |
| `detalle` | Opcional: el inicio del mensaje, que no se recorta en el servidor más allá de 120 caracteres, o el nombre del evento |
| `canal` | `WHATSAPP` o nulo |
| `enlace` | La ruta de la consola adonde lleva el ítem, por ejemplo `/conversaciones?c=…` o `/contactos/…` |

El tope por defecto es 20 ítems y el máximo, 50. Van de los más recientes a los más antiguos.

## Canal

| Campo | Regla |
|---|---|
| `canal` | `WHATSAPP`, `FACEBOOK`, `INSTAGRAM`, `TIKTOK` o `LLAMADAS` |
| `estado` | Ver la tabla siguiente |

| Estado | Cuándo |
|---|---|
| `CONECTADO` | Proveedor `meta`, con su identificador de número |
| `PRUEBA` | Proveedor `fake` |
| `SIN_CONECTAR` | Proveedor `meta` pero sin identificador de número |
| `PROXIMAMENTE` | Cualquier canal que no sea WhatsApp |

## Resultado de búsqueda

| Campo | Regla |
|---|---|
| `clave` | La clave que acepta `GET /api/admin/contactos/{clave}` |
| `nombre`, `telefono` y `email` | El teléfono va en E.164 y el correo puede ser nulo |
| `origen` | Como en «Origen de leads»; puede ser nulo |
| `coincide` | `NOMBRE`, `TELEFONO` o `EMAIL` |
| `conversacionId` | Opcional |

**Reglas de la búsqueda**:
- Hacen falta al menos 2 caracteres, o 3 dígitos si se busca un teléfono.
- Se devuelven como mucho 10 resultados.
- Si el texto contiene dígitos, se comparan solo esos dígitos con el teléfono, tenga o no prefijo y
  espacios.

## Preferencias del navegador

Ya existen y siguen en el navegador:

| Clave | Contenido | Cambio |
|---|---|---|
| `crm.apariencia` | El nombre, el logo, el acento, la densidad, el tema y `lateralColapsado` | El acento por defecto pasa de `tinta` a **azul**. Quien guardó otro acento lo conserva. El lateral plegado sigue guardándose aquí |
| `crm.staffUsuario` | El nombre del usuario | Sin cambio: es el nombre del saludo |
