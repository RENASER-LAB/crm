# material — biblioteca de material por marca (spec 040, C6)

Piezas (imagen, video, audio, PDF o enlace) con palabras clave que el bot envía cuando la persona las pide. El archivo vive en el almacén; el bot recibe la lista en
`facts.material` de la publicación `marca:<id>` (sin claves ni enlaces) y pide el enlace firmado justo antes de enviar
(`GET /api/integraciones/conversacion/v1/material/{id}/enlace`, 15 minutos, solo de la marca del número). Los topes por tipo son por marca y nunca pasan del techo de
WhatsApp. La ruta pública firmada sirve las claves `bienvenidas/…` y `marcas/<marca>/material/…`; el logo no.
