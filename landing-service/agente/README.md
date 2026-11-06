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
- Variables: `OPENAI_API_KEY`, `MODELO` (`gpt-6.1-sol`), `ESFUERZO` (`medium`), `MAX_PASOS` (120),
  `PRESUPUESTO_USD` (solo avisa), `RN_SANDBOX` (`workspace-write` o `danger-full-access`), `RN_CODEX_HOME`
  (`trabajo/_codex`), `RN_PRECIOS` (costo estimado), `RN_CHROME` (Chromium), `RN_REGISTRO_URL` (URL de registros
  del HTML final).
- La revisión asume que el motor del cuestionario usa `name="<id de la pregunta>"` en sus campos y
  `value="<texto de la opción>"` (o un `<label>` con ese texto) en las opciones.
