# 051 · Ver en la consola los archivos que llegan por los números de YCloud

Estado: borrador · pedido de Ricardo del 15/12/2026: «sí, todos», para que los archivos de Consulting y Paraíso también se vean.

## Contexto

- La 048 muestra en la consola las fotos, videos, stickers, audios y documentos que llegan por Meta. Los números de YCloud
  (Renaser Consulting 967 y Paraíso 913) quedaron fuera: la consola dice «El archivo no está disponible por este número».
- El 14/12/2026 un cliente mandó un PDF al 967 y nadie pudo abrirlo.
- YCloud guarda cada archivo en un enlace propio (`https://api.ycloud.com/v2/whatsapp/media/download/<id>?sig=…&payload=…`). Según su
  documentación, se baja con la cabecera `X-API-Key` dentro de los 30 días. Probado el 15/12/2026 con ese PDF real: responde 200
  con los bytes directo, sin redirigir.

## Requisitos

- **FR-001.** Si el número es de YCloud, el bot baja el archivo de su `link` con la clave de YCloud en `X-API-Key`, y lo entrega igual
  que los de Meta (mismos tipos, nombre, cabeceras seguras, caché y topes de 25 MB para video y 16 MB para el resto).
- **FR-002.** Solo pide enlaces HTTPS del host de la API de YCloud y de la ruta de descarga de medios: sin puerto, usuario ni otra
  ruta. No sigue redirecciones.
- **FR-003.** Sin enlace, o si YCloud ya no lo tiene, responde 404 `medio_no_disponible`. Sin clave de YCloud, 503.
- **FR-004.** La clave y el enlace firmado nunca salen en la respuesta ni en un registro.
- **FR-005.** Los números de Meta funcionan igual que antes.

## Criterios de aceptación

- **AC-01.** Un PDF que llega por un número de YCloud se abre en la consola con su nombre.
- **AC-02.** Un enlace de otro sitio no se pide.
- **AC-03.** Un archivo que pasa el tope corta la descarga.
- **AC-04.** Un archivo de un número de Meta se sigue bajando de Meta.
