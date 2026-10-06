# Agente diseñador (fase 2)

Del brief a las páginas del evento, revisadas y exportadas. Spec: `specs/fase-2-agente-disenador.md`.
Contrato con el sitio: `contratos/KIT.md`.

```bash
npm run generar -- trabajo/<evento>/brief.json            # diseña con Opus 5.5 (gasta: ver PRESUPUESTO_USD, por defecto 6)
npm run generar -- brief.json --simular                    # sin modelo: copia el ejemplo o una landing mínima
npm run generar -- brief.json --cambios "Botón más grande" --pagina landing
cd ../sitio && npm run revisar -- <evento>                 # revisión automática (Playwright); código 1 si algo bloquea
cd ../sitio && npm run capturar -- <evento>                # solo capturas
npm test                                                   # pruebas, sin llamar a modelos pagos
```

- `src/index.ts` exporta `generar(brief, opciones)` (la usa el panel). Etapas: validando → medios →
  referencias → diseñando → revisando → exportando.
- `src/permisos.ts`: qué puede tocar la IA (`canUseTool`). `src/prompt-sistema.md`: sus reglas.
- `src/revisar/`: la revisión; deja `trabajo/<evento>/revision.json` y `trabajo/<evento>/capturas/`.
- Variables: `ANTHROPIC_API_KEY` (o `ant auth login`), `PRESUPUESTO_USD`, `RN_CHROME` (Chromium),
  `RN_REGISTRO_URL` (URL de registros del HTML final).
- La revisión asume que el motor del cuestionario usa `name="<id de la pregunta>"` en sus campos y
  `value="<texto de la opción>"` (o un `<label>` con ese texto) en las opciones.
