# Agente diseñador (fase 2)

Del brief a las páginas del evento, revisadas y exportadas. Spec: `specs/fase-2-agente-disenador.md`.
Contrato con el sitio: `contratos/KIT.md`.

```bash
npm run generar -- trabajo/<evento>/brief.json            # diseña con Codex (gpt-6.1-sol, gasta: ver MAX_PASOS)
npm run generar -- brief.json --simular                    # sin modelo: copia el ejemplo o una landing mínima
npm run generar -- brief.json --cambios "Botón más grande" --pagina landing
cd ../sitio && npm run revisar -- <evento>                 # revisión automática (Playwright); código 1 si algo bloquea
cd ../sitio && npm run capturar -- <evento>                # solo capturas
npm test                                                   # pruebas, sin llamar a modelos pagos
```

- `src/index.ts` exporta `generar(brief, opciones)` (la usa el panel). Etapas: validando → medios →
  referencias → diseñando → revisando → exportando.
- `src/disenar.ts`: la sesión de Codex (`@openai/codex-sdk`). `src/permisos.ts`: qué puede tocar la IA;
  `src/guardia.ts` deshace al final lo que no podía tocar. `src/prompt-sistema.md`: sus reglas.
- `src/revisar/`: la revisión; deja `trabajo/<evento>/revision.json` y `trabajo/<evento>/capturas/`.
- Autenticación (`src/autenticacion.ts`): `LANDINGS_AUTH=chatgpt` usa la suscripción de ChatGPT (la sesión de
  `codex login` en `RN_CODEX_HOME/auth.json`; Codex no recibe ninguna clave y el costo queda en 0);
  `LANDINGS_AUTH=apikey` usa `OPENAI_API_KEY`. Vacío: `chatgpt` si hay sesión de ChatGPT, si no `apikey`. Cómo
  iniciar sesión en el servidor: `deploy/landings.md` del CRM, «Suscripción de ChatGPT». En local:
  `CODEX_HOME=~/.codex-landings codex login` y luego `RN_CODEX_HOME=~/.codex-landings`.
- `src/texto.ts`: una respuesta JSON de Codex sin herramientas (la usa el panel para el cuestionario en modo chatgpt).
- `src/imagenes.ts`: una foto con la herramienta de imágenes de Codex (`image_gen`) y la suscripción de ChatGPT, sin
  clave (la usa el panel para las «Fotos con IA» en modo chatgpt). Las referencias van como rutas locales; el PNG que
  Codex deja en `RN_CODEX_HOME/generated_images/` se recorta al tamaño pedido (1024×1536) con sharp y se borra.
  `ErrorImagen.sinRespaldo` dice si el panel puede pasar a la clave: no con la sesión vencida ni con el límite del plan.
  El diseño sigue con `image_generation` apagado. `transparente: true` pide fondo transparente.
- `src/fotos-molde.ts`: con molde, fotos del ponente (con IA autorizada) a la manera de las fotos de personas del
  molde (portada y quien dirige): detección con `pedirJson` + imágenes, foto con `crearImagen`, reutiliza lo hecho
  (`trabajo/<evento>/fotos-molde/`). Nunca lanza: avisa y el diseño sigue con las fotos reales. `RN_FOTOS_MOLDE=0` lo
  apaga; `RN_FOTOS_MOLDE_MAX` (3) es el tope. En `simular` no se llama (las pruebas pasan un motor falso).
- `src/animaciones.ts`: el movimiento del molde (script espía durante la captura + @keyframes, :hover, librerías),
  resumido por sección para el prompt. La revisión espera a que terminen las animaciones antes de medir y capturar, y
  avisa si hay texto que no se ve sin JavaScript (`sin_js`).
- Variables: `LANDINGS_AUTH`, `OPENAI_API_KEY`, `MODELO` (`gpt-6.1-sol`), `ESFUERZO` (`medium`), `MAX_PASOS` (120),
  `PRESUPUESTO_USD` (solo avisa), `RN_SANDBOX` (`workspace-write` o `danger-full-access`), `RN_CODEX_HOME`
  (`trabajo/_codex`), `RN_PRECIOS` (costo estimado), `RN_CHROME` (Chromium), `RN_FOTOS_MOLDE`, `RN_FOTOS_MOLDE_MAX`, `RN_REGISTRO_URL` (URL de registros
  del HTML final).
- La revisión asume que el motor del cuestionario usa `name="<id de la pregunta>"` en sus campos y
  `value="<texto de la opción>"` (o un `<label>` con ese texto) en las opciones.
