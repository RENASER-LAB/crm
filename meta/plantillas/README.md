# meta/plantillas — las plantillas de WhatsApp, como archivos

Las plantillas que declara `contracts/templates.md`, escritas como JSON para crearlas por la API
en vez de a mano en el Administrador de WhatsApp.

## Por qué por API y no a mano

**El idioma.** La pantalla de Meta ofrece «Spanish», «Spanish (MEX)», «Spanish (SPA)» y más, y no
enseña el código que asigna. `PersistentChannelPolicy.estadoDe()` busca por
`findByNombreAndIdioma(nombre, "es")`, con el idioma de `META_IDIOMA_PLANTILLAS`. Si alguien elige
una variante regional, el código queda en `es_MX`, la búsqueda no encuentra nada, toda plantilla
cuenta como `DESCONOCIDA` y **el gate suprime todos los envíos** — aunque Meta las tenga aprobadas
y en la pantalla se vean perfectas.

Aquí `"language": "es"` está escrito y no hay nada que elegir.

**Los botones.** Meta **elimina el guion bajo** del texto visible de un botón de respuesta rápida:
se escribe `NO_PODRE` y guarda `NOPODRE`. Por eso los botones dicen «Confirmo» y «No podré», en
lenguaje natural. `BotonId` normaliza al leerlos, así que siguen resolviendo a los ids del
contrato (`CONFIRMO` y `NO_PODRE`).

**Y porque así se repiten.** Crear una cuenta nueva, o rehacerlas tras un rechazo, es volver a
lanzar el mismo comando.

## Reglas de Meta que rechazan al crear, antes de cualquier revisión

Estas no esperan a un revisor humano: la API responde con un error en el acto.

- **Una variable no puede abrir ni cerrar el cuerpo.** Y un signo de puntuación detrás no cuenta:
  `Te esperamos en {{4}}.` fue rechazado con *«Las variables no pueden estar al principio ni al
  final de la plantilla»*. Tiene que haber palabras después. Por eso `recordatorio_evento` dice
  «La cita es en {{4}}. Te esperamos.» en vez de terminar con la sede.
- **El pie no admite variables** y se queda en 60 caracteres. El nuestro usa 51.
- **El texto de un botón de respuesta rápida pierde el guion bajo** sin avisar: se escribe
  `NO_PODRE` y se guarda `NOPODRE`.
- **Un clasificador automático decide la categoría y puede rechazarte en el acto** con
  `rejected_reason: INCORRECT_CATEGORY`, sin que intervenga ninguna persona. Le pasó a esta misma plantilla,
  cuando aún se llamaba `qr_acceso`: decía «este es tu **código de acceso**» y lo tomó por un mensaje de autenticación
  —de los de «tu código de verificación es 4821»—, que es una categoría con formato rígido, sin
  cabecera de imagen ni texto libre. Se arregla hablando como lo que es: «aquí tienes tu
  **entrada**… muéstrala en la puerta». **Evita `código`, `acceso`, `verificación` y `PIN`** en
  cualquier plantilla que no sea de verdad de autenticación.

## Rehacer una rechazada: se EDITA, nunca se borra

**Equivocarse aquí cuesta semanas.** Meta retiene el nombre de una plantilla borrada, y cualquier
intento de reutilizarlo responde *«Se está eliminando el idioma de la plantilla»* durante mucho
tiempo. Le pasó a `qr_acceso`: se borró para corregirla, el nombre quedó inservible y hubo que
renombrar la plantilla entera.

Una plantilla rechazada **sí se puede editar**, y editarla no toca el nombre ni lo quema. Hace
falta su `id`, que devuelve la consulta de estado de más abajo:

```bash
set -a; . ./.env; set +a
CUERPO=$(python -c "import json;d=json.load(open('meta/plantillas/NOMBRE.json',encoding='utf-8'));print(json.dumps({'components':d['components']},ensure_ascii=False))")
curl -s -X POST "https://graph.facebook.com/v23.0/ID_DE_LA_PLANTILLA" \
  -H "Authorization: Bearer $WHATSAPP_TOKEN" \
  -H "Content-Type: application/json" \
  -d "$CUERPO"
```

Al editar solo se mandan los `components`: el nombre, el idioma y la categoría se quedan como
están. Vuelve a `PENDING` y entra otra vez en la cola de revisión.

Borrar queda para cuando una plantilla no se va a volver a usar nunca.

## Crearlas

Las tres de solo texto van directas:

```bash
set -a; . ./.env; set +a
for p in confirmacion_registro recordatorio_evento ubicacion_evento; do
  echo "--- $p"
  curl -s -X POST "https://graph.facebook.com/v23.0/$WHATSAPP_BUSINESS_ACCOUNT_ID/message_templates" \
    -H "Authorization: Bearer $WHATSAPP_TOKEN" \
    -H "Content-Type: application/json" \
    -d @meta/plantillas/$p.json
  echo
done
```

Respuesta buena: `{"id":"…","status":"PENDING","category":"UTILITY"}`. `PENDING` es lo correcto:
queda en cola de revisión de Meta.

## Siete más: alertas del equipo y avisos de la cita (spec 042, 26 nov 2026)

Se crean igual que las demás y las envía a revisión Ricardo. Las dos de alerta llevan en el botón la dirección del panel
(`REEMPLAZAR_DOMINIO_DEL_PANEL`): se cambia al crearlas. Las cinco de la cita son el texto sugerido de `PlantillasDeAgenda` (una prueba lo compara);
los nombres son los valores por defecto, la agenda guarda el que elijan.

| Plantilla | Para qué | Variables |
|---|---|---|
| `alerta_pase_humano` | Avisar al responsable de que alguien espera a una persona del equipo. | responsable, marca, persona, motivo |
| `alerta_pase_sin_atender` | Segunda y tercera alerta: lleva minutos sin atención. | responsable, marca, persona, minutos |
| `cita_confirmacion`, `cita_recordatorio_largo`, `cita_recordatorio_corto` | Confirmación y recordatorios de la cita, con botón «Reagendar». | nombre, fecha y hora, responsable, enlace |
| `cita_preparacion` | Qué tener en cuenta antes de la cita (sin botón). | nombre, texto de preparación |
| `cita_reagendar` | Invitar a elegir otro horario tras una cita perdida. | nombre, fecha y hora |

## Tres más, para pedir aprobación ya (23 sep 2026)

Fuera de las 24 h Meta solo entrega plantillas aprobadas, así que cada mensaje nuevo que se quiera
mandar «cuando toque» necesita la suya. Se piden ahora porque la aprobación tarda:

| Plantilla | Para qué | Variables |
|---|---|---|
| `recordatorio_confirmacion` | A quien se registró y **todavía no confirma**. Lleva los mismos botones «Confirmo» / «No podré», que el CRM ya entiende. | nombre, evento, fecha |
| `evento_hoy` | El día del evento: a qué hora y dónde, y que tenga la entrada a mano. | nombre, evento, hora, sede |
| `cambio_evento` | Avisar de un cambio de hora o de lugar. | nombre, evento, qué cambió |

Se crean igual que las de solo texto:

```bash
set -a; . ./.env; set +a
for p in recordatorio_confirmacion evento_hoy cambio_evento; do
  echo "--- $p"
  curl -s -X POST "https://graph.facebook.com/v23.0/$WHATSAPP_BUSINESS_ACCOUNT_ID/message_templates" \
    -H "Authorization: Bearer $WHATSAPP_TOKEN" \
    -H "Content-Type: application/json" \
    -d @meta/plantillas/$p.json
  echo
done
```

**Honestidad sobre cuándo sirven:** la secuencia fija de hoy no las usa. Las aprovecha el motor de
flujos personalizables (rama `flujo-personalizado-wip`: «si todavía no confirmó, mandar
`recordatorio_confirmacion`»), o un botón de aviso desde la consola para `cambio_evento`. Pedirlas
ya es para que, cuando eso entre, estén aprobadas.

## Tres para los postulantes de EX (specs 007 y 034)

Los avisos «te toca» que EX le pasa al bot salen como plantilla cuando la ventana de 24 h está
cerrada o le queda menos de una hora. `{{1}}` es el nombre de pila y `{{2}}` el título de la vacante.
No usan «código», «acceso», «verificación» ni «PIN», para que el clasificador no las tome por
autenticación.

| Plantilla | Para qué | Variables |
|---|---|---|
| `prueba_disponible_postulante` | Aviso `PRUEBA_DISPONIBLE`: la prueba del puesto ya está disponible. | nombre, vacante |
| `avance_postulacion` | Aviso `POSTULACION_AVANZA`: la postulación avanzó y le toca el siguiente paso. | nombre, vacante |
| `avisos_activados` | Confirmación al encender los avisos de WhatsApp en el portal de EX (spec 034). | nombre |

Se crean igual que las de solo texto (`for p in prueba_disponible_postulante avance_postulacion avisos_activados`).
Aprobadas, se cargan en el servicio de conversaciones con finalidad `POSTULACION` y variables `1..2` (`avisos_activados`, solo `1`)
(punto 3 de «Antes de empezar» en `deploy/chatbot-corte-retorno.md`).

## `continuar_postulacion`: el WhatsApp a los invitados de Drive que no postularon (V97 de EX)

Aprobada en Meta el 02/12/2026 (WABA `1895731004722615`, Utility, `es`). La manda el bot cuando EX
llama a `POST /v1/ex/recordatorios`: una sola vez a quien fue invitado por correo y a las 24 h no
postuló (`contracts/integracion-ex-v1.md`). Siempre como plantilla, también con la ventana abierta.

| Variable | Qué es |
|---|---|
| `{{1}}` del cuerpo | El nombre de pila |
| `{{2}}` del cuerpo | El título de la vacante |
| `{{3}}` del cuerpo | `Indeed`, `Bumeran` o «una plataforma de empleo» |
| `{{1}}` del botón URL «Completar postulación» | `vacanteId`: el bot lo manda como sufijo (`url_button` del contenido) |

El botón abre la página pública de la vacante, **sin token**. El JSON es el que usó
`Backend-EX/scripts/whatsapp-indeed/crear-plantilla.py` para crearla; si en Meta se editó después, se
actualiza aquí con el texto aprobado.

**Antes de encenderlo, una vez:** la sincronización con Meta (`workers/plantillas.py`, cada 6 h) crea la
fila de `plantilla_autorizada` con finalidad `TRAMITE`, y la política exige que la finalidad de la
plantilla sea la de la autorización (`POSTULACION`). Sin cambiarla, el bot responde a EX
`503 finalidad_plantilla_invalida` (reintentable, no consume la invitación): EX reintenta unas 5 veces
en ~42 min y, si sigue igual, la deja `FALLIDO SIN_RESPUESTA`. En la base del bot (esquema del
servicio de conversaciones), cuando la plantilla ya aparezca sincronizada:

```sql
UPDATE plantilla_autorizada SET finalidad='POSTULACION', revision=revision+1
WHERE nombre='continuar_postulacion' AND idioma='es' AND finalidad<>'POSTULACION';
```

La sincronización no vuelve a tocar la finalidad de una fila que ya existe.

## `entrada_dia` (spec 021): la entrada de cada día con «¿vienes?»

Mismo trámite que `entrada_evento` (cabecera IMAGE con muestra subida antes; ver abajo) con `meta/plantillas/entrada_dia.json`:
nombre, evento y día con hora, y los botones «Confirmo» / «No podré». El CRM manda el payload de cada botón con el día
(`CONFIRMO_DIA:<día>`, `NO_PODRE_DIA:<día>`), así que al aprobarla no hay que configurar nada más: en cuanto Meta la apruebe y
se sincronice, la entrada de la víspera sale con ella. Mientras tanto sale `entrada_evento`.

## `entrada_evento` lleva imagen y necesita un paso más

La cabecera es de tipo IMAGE y Meta exige una imagen de muestra **subida antes**, referenciada por
un identificador. Son dos llamadas:

```bash
set -a; . ./.env; set +a

# 1. Abrir la sesión de subida (ajusta el tamaño real del archivo)
TAM=$(stat -c%s muestra-qr.png)
SESION=$(curl -s -X POST \
  "https://graph.facebook.com/v23.0/$META_APP_ID/uploads?file_length=$TAM&file_type=image/png" \
  -H "Authorization: Bearer $WHATSAPP_TOKEN" | sed -E 's/.*"id":"([^"]+)".*/\1/')

# 2. Subir los bytes; devuelve el handle en el campo "h"
HANDLE=$(curl -s -X POST "https://graph.facebook.com/v23.0/$SESION" \
  -H "Authorization: OAuth $WHATSAPP_TOKEN" \
  -H "file_offset: 0" \
  --data-binary @muestra-qr.png | sed -E 's/.*"h":"([^"]+)".*/\1/')

echo "$HANDLE"
```

Ese valor sustituye a `REEMPLAZAR_POR_EL_HANDLE_DE_LA_IMAGEN` en `entrada_evento.json`, y entonces la
plantilla se crea como las otras tres.

> La imagen de muestra es solo para que Meta revise el formato. En producción, cada mensaje lleva
> el QR real de esa persona, que sube `CloudApiWhatsAppGateway.sendTemplateConImagen()` en cada
> envío.

## Comprobar cómo van

```bash
set -a; . ./.env; set +a
curl -s "https://graph.facebook.com/v23.0/$WHATSAPP_BUSINESS_ACCOUNT_ID/message_templates?fields=name,status,language&limit=50" \
  -H "Authorization: Bearer $WHATSAPP_TOKEN"
```

Lo que hay que mirar: que digan **`"language":"es"`**.

Si alguna saliera con variante regional, no hay arreglo barato: el idioma **no se puede cambiar**
y editar solo toca los `components`, así que habría que borrarla —quemando el nombre— y crearla
con otro. De ahí que estas plantillas se definan en archivos con `"language": "es"` escrito:
crearlas por la API es lo que hace que ese caso no pueda darse.

El backend hace esta misma llamada al arrancar y cada 15 minutos
(`SincronizadorPlantillas`), así que en cuanto Meta apruebe una, el sistema se entera solo.

## La quinta

`encuesta_post_evento` lleva un botón que abre el Flow `feedback_evento`, y ese Flow tiene que
existir y estar **publicado** antes. Ver `meta/flows/README.md`.

## Por qué se llama `entrada_evento` y no `qr_acceso`

`contracts/templates.md` la llama `qr_acceso`, y ese nombre **está quemado**: se creó, Meta la
rechazó, y se borró para rehacerla. Ese fue el error —**una plantilla rechazada se edita, no se
borra**— porque Meta retiene el nombre de una plantilla borrada durante semanas y devuelve
«Se está eliminando el idioma de la plantilla» a cualquier intento de reutilizarlo.

El nombre nuevo describe mejor lo que es, ahora que el cuerpo dice «aquí tienes tu entrada».
El mapeo vive en la nota del vault de cada evento (`plantillas.qr`), así que el cambio es de
configuración y no de código.

**Pendiente de P2:** `contracts/templates.md` y el valor por defecto de
`shared/ports/PlantillasEvento` siguen diciendo `qr_acceso`. Son suyos y no se tocan sin su visto
bueno. El defecto no se usa hoy —las seis notas del vault declaran el nombre— pero un evento
nuevo que omita el bloque `plantillas` apuntaría a una plantilla que no existe.

## `confirmacion_inscripcion`: la confirmación con otro tono (24 sep 2026)

La de siempre (`confirmacion_registro`) sale seca: «registramos tu inscripción a X del Y». Esta
dice lo mismo con emojis y cuenta qué viene después (la entrada con QR por este chat). Mismos tres
parámetros y mismos botones, así que **no hay que desplegar nada para usarla**: en cuanto Meta la
aprueba, `EnvioEjecutor` la manda en lugar de `confirmacion_registro`; mientras está en revisión o
si la rechazan, sigue saliendo la de siempre.

No se edita la aprobada: editarla la devuelve a revisión y, mientras tanto, la confirmación dejaría
de salir. Se crea con nombre nuevo:

```bash
set -a; . ./.env; set +a
curl -s -X POST "https://graph.facebook.com/v23.0/$WHATSAPP_BUSINESS_ACCOUNT_ID/message_templates" \
  -H "Authorization: Bearer $WHATSAPP_TOKEN" -H "Content-Type: application/json" \
  -d @meta/plantillas/confirmacion_inscripcion.json
```
