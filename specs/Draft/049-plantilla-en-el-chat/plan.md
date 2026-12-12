# Plan · 049

- **Dónde se junta:** en el CRM, al leer `GET /api/bandeja/conversaciones/{id}/mensajes`. El bot ya da nombre, idioma y datos; el CRM ya
  tiene el texto. Sin migraciones y sin cambios en el bot.
- **Puerto:** `CatalogoPlantillas.textos(nombre, idioma)` (ya existía el puerto; lo implementa `GestionPlantillas`).
- **Caso de uso:** `PlantillasEnElChat` elige el texto de la cuenta del chat y pone los datos. Una lectura por plantilla y página; si el
  número es el principal se pregunta al bot cada 5 minutos como mucho.
- **Consola:** `cuerpoMensaje` y `opcionesMensaje` usan `plantilla` si viene; `rotuloPlantilla` da el nombre. Angular escapa el texto.
- **Alternativa descartada:** guardar el texto ya armado al enviar. Sería exacto aunque la plantilla cambie, pero pide migración y no
  serviría para lo ya enviado.
