# Enviar stickers desde el chat

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

## Objetivo
Quien atiende los chats desde el CRM no puede mandar stickers: tiene que sacar el celular. Con esto los manda en el mismo
chat, como en WhatsApp, y el equipo junta los suyos.

## Contexto
- Comportamiento actual: los stickers que manda la persona se ven en el chat (spec 048), pero no se pueden guardar ni mandar.
  Desde la spec 053 el equipo manda fotos, videos, documentos y notas de voz.
- Pantallas o procesos afectados: Conversaciones (panel de los emojis, hilo y lista), archivos del chat y su limpieza en el CRM,
  contrato de envío del bot y `deploy/crm.caddy`.
- Referencias existentes: specs 048, 051, 052 y 053.

## Alcance
- Incluye: chats de WhatsApp, por Meta y por YCloud. Mandar, guardar uno que llegó, crear uno con una foto y quitarlo. Fijos y
  animados.
- Queda fuera: quitar el fondo, textos o dibujos encima, crear animados, paquetes, buscar, Instagram, Facebook y TikTok.

## Comportamiento esperado
1. La carita abre el panel de siempre con dos pestañas, «Emojis» y «Stickers». Se abre en la última que se usó en ese
   navegador. En Instagram y Facebook no hay pestañas.
2. Tocar un sticker lo manda en el acto. La burbuja sale al instante; si falla, «Reintentar». El borrador no se toca. En la
   computadora el panel se cierra y el cursor vuelve al mensaje; en el celular se queda abierto, como en WhatsApp.
3. El mismo sticker otra vez antes de 0,5 s, contado desde el último que salió, se toma por un toque doble y no sale. Los
   distintos salen todos, en el orden en que se tocaron.
   Un texto escrito después de un sticker espera a que ese sticker entre en la cola. Si el sticker falla o se quita, el texto
   sale igual. Las fotos y los videos esperan como en la spec 053.
4. Los stickers son de todo el equipo. Arriba, los que se mandaron hace poco desde ese navegador (8 como mucho); debajo, los
   demás, el último guardado primero.
5. Tocar un sticker del chat lo abre en grande con «Guardar sticker». Si ya está, «Quitar de tus stickers».
6. «Crear sticker» pide una foto y enseña cómo queda: «Completa», con lo que sobra transparente, o «Recortada» en cuadrado.
   Un sticker ya hecho se guarda tal como está, también si se mueve. Un GIF queda quieto, y se dice. Si la foto no sirve,
   ofrece «Elegir otra». Si el sticker ya estaba, se dice.
7. «Quitar» deja tocar los que sobran. Un toque doble quita uno. «Deshacer» devuelve todos los que se quitaron seguidos,
   también después de pasar a Emojis y volver. Lo ya mandado se sigue viendo.
8. Sin ninguno, el panel explica cómo juntarlos: mandarlos desde el celular al WhatsApp del CRM y guardarlos.
9. En la lista de chats dice «Sticker». La ventana de 24 horas, la baja, otra persona atendiendo y un envío sin confirmar se
   comportan igual que con un archivo. Con un envío sin confirmar, el panel dice por qué no sale otro.

## Diseño
**Un sticker mandado es un archivo más del chat.** No hay otro camino de envío.

| Paso | Quién | Qué |
|---|---|---|
| 1. Anotar | `POST /api/bandeja/conversaciones/{id}/archivos` con `clase: sticker` y `sticker_id` | El CRM pregunta al bot si ese chat acepta un sticker ahora, copia los bytes de la colección a un archivo de ese chat y responde `LISTO`. El navegador no sube nada. |
| 2. Mandar | `POST …/mensajes`, igual que la spec 053 | El mismo atado a chat y clave, el mismo enlace firmado y la misma fila del bot. Va sin pie ni nombre. |

- **Colección** (`V81__stickers.sql`, solo añade): tabla `sticker` con la huella SHA-256 única, así que el mismo no se guarda dos
  veces. Los bytes van al almacén. Tope de 200, también con pedidos a la vez. No guarda de quién vino. Uno quitado se borra a las 24 horas: hasta entonces se
  puede recuperar y sale el que alguien ya había tocado.
- **Qué sticker es** queda en `chat_archivo.sticker_id`, para reconocer un reintento. El nombre guardado es «Sticker»: así se
  lee también en el CRM anterior si hay que volver atrás.
- **Guardar uno que llegó**: el servidor pide el archivo al bot con el chat y el mensaje. El bot dice en `X-Medio-Clase` si es un
  sticker, porque una foto también puede ser WebP.
- **WebP**: se comprueba que esté entero, 512 × 512 y el peso: 100 KB si está quieto, 500 KB si se mueve. Si trae bytes
  de más después de lo que declara, se guarda solo lo declarado; uno cortado se rechaza.
- **Crear**: se convierte en el navegador bajando la calidad hasta que quepa. Safari no sabe hacer WebP: baja entonces el
  codificador de libwebp (`@jsquash/webp`, Apache-2.0, 281 KB), que sirve el propio CRM.
- **Orden de despliegue**: primero sube el CRM. Mientras el bot sea el anterior, su permiso no trae `clases` y se dice «El bot
  se está actualizando…», sin mandar nada.
- **El bot no cambia cuándo habla**: un sticker del equipo es un mensaje manual como otro.

## Referencia visual
No hay maqueta. Se reutiliza el panel de los emojis de la spec 052, el visor de fotos y el diálogo del CRM. Se comprueba en
1440 × 900, 390 × 844 y 844 × 390, en claro y oscuro: con stickers, vacío, quitando, creando y en grande.

## Criterios de aceptación
- AC-01: Dado un chat de WhatsApp abierto con un borrador, cuando se toca un sticker, entonces sale uno a ese chat y el borrador sigue.
- AC-02: Dado un doble toque, cuando termina, entonces salió uno. Dados cinco distintos seguidos, salen los cinco en orden.
- AC-03: Dado un sticker saliendo, cuando se cambia de chat, entonces le llega a quien era.
- AC-04: Dado un corte de red, cuando vuelve, entonces sale una sola vez, aunque ya se haya quitado de la colección.
- AC-05: Dado un sticker que llegó, cuando dos personas lo guardan a la vez, entonces queda uno.
- AC-06: Dado un mensaje de otro chat o que no es un sticker, cuando se pide guardarlo, entonces se rechaza.
- AC-07: Dado un archivo falso, cortado, de otra medida o muy pesado, cuando se pide guardarlo, entonces se explica y no se guarda.
- AC-08: Dado el bot anterior, cuando se toca un sticker, entonces se dice que se está actualizando y no sale nada.
- AC-09: Dado un chat de Instagram, cuando se abre el panel, entonces solo hay emojis.
- AC-10: Dado un navegador que no hace WebP, cuando se crea un sticker, entonces se crea igual y no se pide nada a otros servidores.
- AC-11: Dada una red lenta, cuando se manda un sticker y enseguida un texto, entonces llegan en ese orden.
- AC-12: Dados 199 guardados, cuando se guardan varios a la vez, entonces quedan 200.

## Casos límite y errores
- Datos vacíos o inválidos: AC-07; panel vacío con su explicación.
- Usuario sin permisos: las rutas van con la clave del panel. La imagen se pide con la cookie, como las fotos del chat.
- Recarga, reintento o doble envío: el identificador es el mismo en cada reintento. Recargar mientras sale no lo repite.
- Otros casos relevantes: 200 guardados, `stickers_llenos`; sin almacenamiento en el navegador no hay recientes y lo demás sigue.

## Datos y compatibilidad
- Información que debe guardarse: tabla `sticker`, y la clase `sticker` y la columna `sticker_id` en `chat_archivo`.
- Comportamiento para registros existentes: no cambian.
- Restricciones de compatibilidad: los contratos solo suman. En `openapi-crm.yaml` el `enum` publicado de `clase` no se toca; se explica en `sticker_id`.

## Verificación
- Actor/rol y datos de prueba necesarios: consola del equipo; stickers de muestra dibujados para las pruebas.
- Recorridos que deben quedar como E2E repetibles en headless: `e2e/playwright/tests/stickers-pantalla.spec.ts`.
- Riesgos que QA debe explorar con Chrome visible: Safari e iPhone reales; tocar rápido con el dedo.
- Comparación visual de QA (si aplica): no hay capturas aprobadas.
- Resultado que quiero comprobar personalmente: un envío real, fijo y animado, por Meta y por YCloud.

## Dependencias y dudas
- Requiere: spec 053 en producción.
- Decisiones pendientes: ninguna.
