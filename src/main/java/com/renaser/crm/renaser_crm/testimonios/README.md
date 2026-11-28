# testimonios

Banco de testimonios (spec 044, G7 y G8): el resumen que cuenta una persona, el permiso que da (con su evidencia y la versión de la pregunta) y,
mientras haya permiso, su video privado (hasta 16 MB). Nunca guarda teléfonos.

- Revocar (o decir «no» después de haber dado permiso y subido el video) oculta el testimonio ya y fija el borrado del archivo a los **7 días**.
- `TareaDeTestimonios` borra esos archivos cada hora (con ShedLock). Si el borrado falla lo deja como **error** en el registro.

## Para desplegar

- **IAM:** el rol de la instancia necesita `s3:DeleteObject` sobre `marcas/*/testimonios/*` (con `s3:GetObject` y `s3:PutObject`). Sin él, el video de
  quien retiró su permiso no se borra. Ver `docs/16-despliegue-ec2-cli.md`.
- Los interruptores nacen apagados: `marca.pedir_testimonios` y `CONVERSATION_TESTIMONIOS_MODO` en el bot.
