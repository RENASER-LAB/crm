# 048 · Ver en la consola las imágenes, videos, stickers, audios y documentos que mandan los clientes

Estado: borrador · pedido de Ricardo del 10/12/2026: «en los chats nos mandan imágenes o videos, deberíamos verlos en el CRM, también stickers, todo».

## Contexto

- Hoy la conversación de la consola solo muestra una etiqueta: «Imagen», «Video», «Sticker», «Audio» o «Documento» (`crm-ui/src/app/features/conversations/presentacion.ts`).
- En los últimos 30 días entraron por WhatsApp 7 imágenes y 1 video. El 10/12, tras la difusión, una persona mandó 2 imágenes y 1 video que nadie del equipo pudo ver.
- El bot ya descarga archivos de Meta de forma segura para transcribir audios (`infraestructura/medios.py`, `CanalMediosMeta`):
  - solo desde el origen de Meta y por HTTPS;
  - sin redirecciones;
  - con tope de bytes y con el token propio de cada número.
- Meta guarda cada archivo un tiempo limitado; pasado ese tiempo, ya no se puede descargar.

## Alcance

- **Incluye:** mostrar dentro de la conversación de la consola:
  - imágenes y stickers como miniatura, que se amplía al tocarla;
  - videos y audios con su reproductor;
  - documentos como enlace de descarga con su nombre.

  Aplica a los mensajes entrantes de WhatsApp en números de Meta. Si el número es de YCloud, se usa la vía de ese proveedor si ya existe; si no, el archivo se marca como «no disponible» y se documenta.
- **Queda fuera:** guardar los archivos para siempre (copiarlos a S3), Instagram y Messenger, y mandar archivos desde la consola.

## Requisitos

- **FR-001.** El bot expone `GET /v1/conversaciones/{id}/mensajes/{mensaje_id}/medio`, solo para la credencial de la consola o del CRM. Devuelve los bytes del archivo con su `Content-Type`, descargados de Meta en el momento con `CanalMediosMeta`. Solo vale para mensajes ENTRANTES de esa conversación que tengan un archivo.
- **FR-002.** Respuestas de error:
  - **404** `medio_no_disponible`: Meta ya no lo tiene o el mensaje no tiene archivo;
  - **413** `medio_excedido`: pasa el tope (25 MB para video y 16 MB para el resto);
  - **503** si el canal no está configurado.

  Nunca expone el token ni la URL de Meta.
- **FR-003.** Se guarda en memoria una caché corta (unos minutos, con tope de tamaño) para no descargar dos veces el mismo archivo al abrir la conversación.
- **FR-004.** El CRM pasa la ruta tal cual: `GET /api/bandeja/conversaciones/{id}/mensajes/{mensajeId}/medio`, detrás de la clave del panel, con el mismo `Content-Type` y en streaming.
- **FR-005.** La consola muestra cada archivo según su tipo:
  - imagen y sticker como miniatura; el sticker, sin marco;
  - video con `<video controls>`;
  - audio con `<audio controls>`;
  - documento como enlace con su nombre de archivo.

  El archivo se carga solo cuando el mensaje se ve en pantalla. Si falla, se muestra «Ya no está disponible» junto a la etiqueta de hoy.
- **FR-006.** La leyenda que acompaña al archivo se sigue mostrando debajo.

## Criterios de aceptación

- **AC-01.** Una conversación con una imagen entrante muestra la imagen en la consola.
- **AC-02.** Un video y un audio entrantes se pueden reproducir desde la consola.
- **AC-03.** Un sticker se ve como imagen y un documento se descarga con su nombre.
- **AC-04.** Si Meta ya no tiene el archivo, la consola muestra «Ya no está disponible» y no se rompe.
- **AC-05.** Sin la credencial de la consola o del CRM, el bot responde 401 o 403.
- **AC-06.** El archivo de un mensaje de otra conversación no se puede pedir con el id de esta (404).
