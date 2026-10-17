# Generador de landings de eventos Renaser

> Vive en `landing-service/` del repo del CRM (specs/Draft/010-generador-landings). Se conecta al CRM por su API de
> administración (`CRM_API`): crea landings desde una campaña, las publica como versión de su variante y el CRM las
> sirve en `/l/<código>/`. En producción corre en `https://<dominio>:8444` (`deploy/landings.md`).

Genera las páginas de cada evento presencial de Renaser (landing, versión corta, cuestionario y
gracias) como HTML estático. **Proyecto aparte de Uhgo** (`piloto-marketing`): no se mezclan.
Todo en español: código, comentarios y textos.

- Spec funcional: `specs/` (README + 3 fases). Contrato técnico entre paquetes: `contratos/KIT.md`.
- Paquetes: `contratos/` (zod), `sitio/` (Astro + kit), `agente/` (Claude Agent SDK + revisión),
  `panel/` (servidor Fastify + frontend).
- Referencias de la cliente: `marca/referencias/`. Datos de marca aprobados: `marca/marca.json`.

## Reglas que no se negocian
- La IA nunca inventa fechas, precios, cifras, testimonios ni nombres: salen de `evento.json` o
  de `marca.json`, y se pintan con los componentes del kit.
- El kit (`sitio/src/kit/`) es fijo; la IA solo escribe en `sitio/src/eventos/<evento>/`.
- Primero el celular (390 px). Sin despliegue por ahora: la salida es `salida/<evento>/` y su .zip.
- Las pruebas no llaman a modelos pagos (Anthropic, OpenAI): se simulan.

## Comandos
```bash
cd sitio && EVENTO=ejemplo npm run dev            # desarrollo de un evento
cd sitio && npm run exportar -- ejemplo           # salida/ejemplo/ + salida/ejemplo.zip
cd sitio && npm run ver -- ejemplo                # servir la salida en local
cd sitio && npm run revisar -- ejemplo            # revisión automática (Playwright)
cd contratos && npm run tipos && npm test
```
