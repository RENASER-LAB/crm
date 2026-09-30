# Prueba local de punta a punta (T052) · 30/09/2026

CRM en `:8082` (perfil dev, Postgres local en 5434, V17 aplicada sobre Postgres real),
`renaser.campanas.bot=true`, WhatsApp fake con webhooks firmados y consola en `:4201`. El
navegador fue Chromium headless (Playwright), porque la extensión de Chrome no estaba conectada.

| § | Escenario | Resultado |
|---|---|---|
| 1 | Campaña de día, dos variantes, subir, duplicado, 413 y 415 | ✅ día ajeno → 422, mismo archivo → «sin cambios», `.txt` → 415, 6 MB → 413 |
| 2 | Revisión | ✅ landing de septiembre contra evento de octubre: 10 hallazgos, bloqueada · ❌→✅ el hero «16–19 SEPTIEMBRE» no se detectaba (arreglado en 4799e6e: fechas sin «de» y `MES_INCORRECTO`) |
| 3 | Mapeo, aprobar, HTML final | ✅ mapeo propuesto con confianza 1.0, `FALTA_CONFIRMACION_MANUAL` sin IA, dos descargas con el mismo sha, `viewport`, código y versión |
| 3 | Registrarse desde el HTML final (otro origen, móvil 390 px) | ❌→✅ el guion no cargaba: el montador rompía la regex `/</g` (arreglado en 04d36b4). Después: 201, día elegido (jue 15), QR en pantalla, sin scroll horizontal. CORS: `:5500` → 200, origen ajeno → 403 |
| 4 | Atribución y embudo | ✅ campaña, variante, v2, LANDING, `primera`, UTM; embudo = 1 |
| 5 | Persona registrada escribe «hola» | ✅ recibe la ruta de la campaña (`fuente=ATRIBUCION`); editar en la consola se ve al instante |
| 6 | Número nuevo con `(c:código)` → Inscribirme → nombre → SÍ, ACEPTO | ❌→✅ la fila pendiente de la inscripción por chat nunca se guardaba (arreglado en 5d40e3e). Después: inscrito en el día de la campaña (14), atribuido a «Verde», canal WHATSAPP |
| 7 | Número sin rastro escribe «hola» | ✅ lista de próximos eventos |
| — | Consola: campañas, variante y bot a 1280 y 390 px | ✅ sin scroll horizontal ni errores de API; el iframe de vista previa no puede leer `localStorage` (aislamiento comprobado) |

## Hallazgo importante para producción

El fallo de §6 **no es solo de campañas**. Con el enlace de siempre, `Hola, quiero mi entrada
(<slug>)`, una persona **nueva** recibía «¿me dices tu nombre?», pero la fila pendiente nunca
llegaba a la base: el bot atiende en un listener AFTER_COMMIT y el `save()` se unía a una
transacción ya terminada. El código de ese paso es igual al de `main`, así que casi seguro pasa
en producción. El arreglo (5d40e3e) usa REQUIRES_NEW, como `Interesados` y `RecorridosDelBot`, y
lleva un test que reproduce el AFTER_COMMIT.

## Pendientes menores vistos

- El HTML final no lleva `grupoWhatsapp`: el panel de éxito dice «Entra al grupo» sin botón. Falta
  la propiedad del evento o de la campaña.
- Si una revisión relanzada encuentra un bloqueo nuevo en la versión ya aprobada, la etiqueta
  sigue diciendo «Aprobada vN». Debería avisar.
- Los textos de la inscripción por chat listan todos los días del evento aunque la campaña sea de
  un solo día.
- Los tests de integración que usan Postgres vacían la base local del 5434: no hay que correrlos
  mientras se prueba a mano.
