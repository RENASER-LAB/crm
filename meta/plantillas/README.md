# meta/plantillas — las cinco plantillas de P1, como archivos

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
  `rejected_reason: INCORRECT_CATEGORY`, sin que intervenga ninguna persona. Le pasó a
  `qr_acceso`: decía «este es tu **código de acceso**» y lo tomó por un mensaje de autenticación
  —de los de «tu código de verificación es 4821»—, que es una categoría con formato rígido, sin
  cabecera de imagen ni texto libre. Se arregla hablando como lo que es: «aquí tienes tu
  **entrada**… muéstrala en la puerta». **Evita `código`, `acceso`, `verificación` y `PIN`** en
  cualquier plantilla que no sea de verdad de autenticación.

## Rehacer una rechazada

Una plantilla rechazada ocupa el nombre: hay que borrarla antes de volver a crearla.

```bash
set -a; . ./.env; set +a
curl -s -X DELETE "https://graph.facebook.com/v23.0/$WHATSAPP_BUSINESS_ACCOUNT_ID/message_templates?name=qr_acceso" \
  -H "Authorization: Bearer $WHATSAPP_TOKEN"
```

Un rechazo no gasta nada: se borra, se corrige y se vuelve a mandar.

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

## `qr_acceso` lleva imagen y necesita un paso más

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

Ese valor sustituye a `REEMPLAZAR_POR_EL_HANDLE_DE_LA_IMAGEN` en `qr_acceso.json`, y entonces la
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

Lo que hay que mirar: que digan **`"language":"es"`**. Si alguna sale con variante regional, se
borra y se vuelve a crear — no se puede cambiar el idioma de una plantilla existente.

El backend hace esta misma llamada al arrancar y cada 15 minutos
(`SincronizadorPlantillas`), así que en cuanto Meta apruebe una, el sistema se entera solo.

## La quinta

`encuesta_post_evento` lleva un botón que abre el Flow `feedback_evento`, y ese Flow tiene que
existir y estar **publicado** antes. Ver `meta/flows/README.md`.
