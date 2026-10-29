# Investigación: exportar a Excel los números que le escribieron al bot (spec 024)

Fecha: 29/10/2026. Rutas relativas a la raíz del repo.

## R1. Quién arma la lista

- **Decisión:** el **bot** (`conversation-service`) entrega la lista de personas de WhatsApp que le escribieron, con los
  nombres que él conoce. El **CRM** le suma la relación con el evento y el nombre de la inscripción, y arma el Excel.
- **Por qué:**
  - Por la constitución (V), el bot es la autoridad de mensajes e historial: solo él sabe quién escribió.
  - El CRM es la autoridad de eventos, campañas e inscripciones, y el bot no lee tablas del CRM.
  - Las tablas viejas de WhatsApp del CRM (`conversacion` y `mensaje` de V1, `interesado` de V12) se llenaban con el bot de
    Spring, que ya no atiende. Sirven como historia, pero no están completas desde que entró el bot nuevo.
- **Alternativas descartadas:**
  - Que el bot consulte las inscripciones del CRM: rompe V (no hay acceso directo).
  - Leer solo las tablas viejas del CRM: les faltan los chats del bot nuevo.

## R2. Contrato nuevo del bot

- **Decisión:** `GET /v1/contactos` en el bot (ver `contracts/conversation-contactos.yaml`):
  - Solo WhatsApp, de las cuentas del operador CONSOLA (scope `chat:read`).
  - Sin postulantes, **siempre**. Sin la excepción de la Bandeja, que sí deja ver a los que están `PENDIENTE_HUMANO` o
    `TOMADA`.
  - Una fila por número: `telefono` E.164, `nombre_perfil`, `nombre_chat` y `ultima_vez`.
  - Paginación por cursor, hasta 1000 filas por página.
- **Por qué:**
  - Agrupar por número resuelve en el bot el caso de «escribió por dos números de RENASER».
  - La página de 1000 deja 5000 chats en 5 llamadas (AC-10).
  - El CRM ya tiene el cliente `BandejaConversacion` con credencial, reintento por credencial rechazada y errores
    502/503: se le agrega un método.
- **Cuándo cuenta como «le escribió»:** la persona tiene al menos un mensaje `ENTRANTE`, vivo o `IMPORTADO`.
  - `ultima_vez` = `max(occurred_at)` de esos mensajes. Se usa ese y no `ultima_persona`, porque `ultima_persona` no
    existe en las conversaciones antiguas.
- **Alternativa descartada:** recorrer `GET /v1/conversaciones` página por página.
  - Es de 30 en 30, con filtros de estado pensados para la Bandeja.
  - Deja pasar postulantes en atención.
  - No trae el nombre del chat.

## R3. Nombre de perfil de WhatsApp

- **Decisión:**
  - En `api/webhook.py::interpretar` se lee `value.contacts[]` (`wa_id` → `profile.name`), que Meta manda junto a cada
    mensaje.
  - El nombre se pasa en un campo opcional nuevo de `Entrada` (`nombre_perfil`).
  - Al ingresar el mensaje se guarda en `identidad_canal.evidencia->>'nombre'`, igual que ya se hace con Messenger e
    Instagram (`dominio/redes.py::guardar_nombre`).
  - Se limpia con `portero/canales/historia.py::nombre_publico`: se recorta y se descarta lo que parece correo.
  - Se guarda como mucho 80 caracteres y solo si cambió.
- **Por qué:**
  - Es el mismo lugar y la misma regla que las otras redes.
  - Se borra con la identidad (derecho de supresión).
  - La Bandeja lo empieza a mostrar sola, porque ya lee `evidencia->>'nombre'`. Eso responde al pedido del dueño de ver
    quién escribió.
- **Efecto visible:** en la Bandeja, los chats de WhatsApp sin contacto en el CRM muestran el nombre de perfil en vez de
  solo el número. Se anota en la spec como único cambio en la Bandeja.
- **Alternativa descartada:** una clave aparte (`nombre_perfil_whatsapp`). Duplicaría la lógica sin beneficio.
- **Sin migración:** `evidencia` ya es `jsonb`.

## R4. Nombre dado en el chat

- **Decisión:** `nombre_chat` = el `valor` de la `observacion` más reciente con `campo='nombre'` de cualquier conversación
  de ese número (WhatsApp, sin postulantes).
- **Por qué:** es lo que el bot captó cuando la persona escribió «me llamo…» o respondió a la captación
  (`dominio/captacion.py`).

## R5. «Por evento» en el CRM

- **Decisión:** los teléfonos del evento son la unión de:
  1. `asistente.telefono_normalizado` con `asistente.evento_id = :evento` (inscritos por chat o por landing; trae
     `nombre`);
  2. `conversacion_atribucion.telefono_normalizado` con `evento_id = :evento` y `estado = 'APLICADO'` (llegó con el
     código de una campaña del evento);
  3. `recorrido_persona.telefono_normalizado` con `campana_id` de una campaña cuyo `evento_id = :evento` (el bot le abrió
     el recorrido).

  El CRM cruza esa unión con la lista del bot: solo quedan los que **también** le escribieron al bot.
- **Por qué:** son las tres relaciones que el CRM ya guarda y se pueden probar.
  - «Nombró el evento en el chat» (`dominio/evento_nombrado.py`) no se guarda, así que no es confiable para filtrar.
- **Compatibilidad H2:** las tres consultas son `SELECT DISTINCT` simples, sin `jsonb` ni funciones de Postgres, porque el
  CI corre `mvnw verify` en H2.

## R6. Prioridad del nombre

- **Decisión:**
  1. el nombre de la inscripción (`asistente.nombre`). En un export por evento, el de **ese** evento. En el global, el de
     la inscripción más reciente.
  2. `nombre_chat`;
  3. `nombre_perfil`;
  4. vacío.
- **Por qué:** lo que la persona escribió a propósito vale más que su apodo de perfil.

## R7. Librería para el `.xlsx`

- **Decisión:** `org.dhatim:fastexcel` 0.19.0, que escribe en streaming. Trae una dependencia transitiva chica
  (`opczip`).
- **Por qué:**
  - Pesa unos cientos de KB, frente a los ~15 MB de Apache POI con sus dependencias.
  - Escribe celdas de texto con `value(r, c, String)`: el `+51…` queda como texto y lo que empieza con `=` no se vuelve
    fórmula. Cubre AC-04 y la inyección de fórmulas.
  - Es suficiente para 2 columnas.
- **Alternativas descartadas:**
  - Apache POI 5.5.1: demasiado peso para dos columnas.
  - Escribir el ZIP/XML a mano: es frágil.
  - Generar el archivo en el navegador con SheetJS: obliga a mandar los números al navegador como JSON y suma ~1 MB al
    bundle.
- **Defensa extra:** los nombres que empiezan con `=`, `+`, `-` o `@` llevan un apóstrofo delante. Cubre a quien lo abra
  en otra hoja de cálculo que interprete el texto.

## R8. Endpoint del CRM y forma de la descarga

- **Decisión:** `GET /api/bandeja/contactos/excel?eventoId=<uuid opcional>`, en un controlador nuevo
  (`ExportarContactosController`).
  - Con datos: responde `200` con
    `Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` y
    `Content-Disposition: attachment; filename="contactos-bot-<slug>-<AAAA-MM-DD>.xlsx"`. La fecha es la de Lima.
  - Sin filas: `204`.
  - Bot caído o credencial rechazada: los mismos `503 bandeja_no_disponible` y `502 bandeja_credencial` de la Bandeja.
  - Evento inexistente: `404 evento_no_encontrado`.
- **Por qué:**
  - Caddy ya protege `/api/bandeja*` con el acceso de la consola, así que no hace falta otra regla.
  - Con `204` la UI no tiene que leer JSON de una respuesta de tipo `blob`.
- **UI:** se reutiliza el patrón de `campanas-api.ts` (`nombreDeDescarga` y `guardarArchivo`). El servicio de la Bandeja
  gana `exportarContactos(eventoId?)`.

## R9. Registro de cada descarga

- **Decisión:** `AuditoriaService.registrarSiempre` con:
  - actor `CONSOLA` y acción `EXPORTAR_CONTACTOS_BOT`;
  - entidad `evento` y el `eventoId`, o entidad nula si es global;
  - `detalle` `{"alcance":"todos|evento","filas":N}`.
- **Por qué:**
  - La tabla `auditoria` (V1) es de solo inserción, como pide la constitución.
  - Así no hace falta una migración nueva.
  - No se guardan números ni nombres en el registro (AC-07).

## R10. Rendimiento

- **Decisión:**
  - Bot: una consulta agrupada por `interlocutor` con índice sobre `mensaje(conversacion_id)`, que ya existe, y páginas de
    1000.
  - CRM: las tres consultas del evento devuelven sets de teléfonos, el cruce se hace en memoria y el Excel se escribe en
    streaming a la respuesta.
- **Meta:** 5000 chats en menos de 10 s (AC-10), medido en el E2E con datos sembrados.
