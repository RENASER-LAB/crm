# sitio

Proyecto Astro que convierte un evento de `src/eventos/<evento>/` en HTML estático.
Contrato del kit: `../contratos/KIT.md`. Comandos: `../CLAUDE.md`.

```bash
EVENTO=prueba-kit npm run dev                                  # desarrollo
npm run exportar -- prueba-kit [--base /ruta/] [--pixel real] [--registro-url URL]
npm run ver -- prueba-kit                                      # sirve ../salida/prueba-kit/
npm test                                                       # vitest
```

`src/eventos/prueba-kit/` es el evento de prueba del kit: usa todos los componentes, con imágenes de relleno.
