# Implementation Plan: Generador de landings dentro del CRM

**Branch**: `010-generador-landings` | **Date**: 2026-10-13 | **Spec**: [spec.md](spec.md)

## Summary

`landing-service/` es el generador (Node: Astro, Claude Agent SDK, Playwright, Fastify), traído con su historial
(`git subtree`). El CRM gana las versiones de tipo **sitio** y las sirve en `/l/`. El panel del generador habla con el
CRM por su API de administración. La consola enlaza al generador y muestra el link publicado.

## Constitution Check

| Principio | Cómo se cumple |
|---|---|
| I. Consentimiento | El registro del kit pide la casilla («…y que me contacten por WhatsApp sobre este evento») y la manda con su versión (hash del texto y de la política). |
| III. QR sin datos | No cambia: el registro pasa por `/api/intake` y los tickets son los de siempre. |
| V. Autoridad CRM | Fechas, sede y días salen del CRM; la revisión del CRM bloquea las que no coinciden. Publicar exige la aprobación de siempre. |
| VI. No romper producción | V35 aditiva; `/api/intake` sin cambios; el servicio `landings` está apagado por perfil; el CI lo despliega después del CRM y con `continue-on-error`. |
| VII. Ejecución verificable | Subida idempotente por número de versión (409), zip validado, todo auditado (`VARIANTE_VERSION_SUBIDA` con motivo `SITIO`). |
| Stack | UUIDv7, contrato en `contracts/openapi-crm.yaml`, código y textos en español. |
| Dueños | `campanas/` era de Andy (dejó el proyecto el 13/10); la landing es del frente de N4ND0. Este cambio lo hace N4ND0. |

## Estructura

```
landing-service/                       el generador (antes LandingPage), con Dockerfile
  panel/src/crm.ts                     cliente del CRM y rutas /api/crm/*, /api/eventos/:id/crm[/publicar]
  panel/public/js/crm.js               conectar, publicar y crear desde una campaña
  sitio/src/lib/formato.ts             urlConsultas: el wa.me del bot con (c:código)
  sitio/src/kit/registro/*             origen.campana y la fecha de la sesión; vista previa sin envíos
src/main/java/.../campanas/
  aplicacion/Sitios.java               zip → archivos (validado), manifiesto, HTML para revisar
  aplicacion/GestionVariantes.java     subirSitio(varianteId, numero, zip)
  web/LandingPublicaController.java    /l/{código}/ y /l/{código}/v{n}/**
  revision/RevisorLanding.java         revisa todas las páginas de un sitio
src/main/resources/db/migration/V35__campanas_sitio.sql
crm-ui/…/variante-detalle.ts, aprobar.ts   «Crear con el generador» y el link publicado
deploy/compose.yaml, crm.caddy, Caddyfile*  servicio `landings` (perfil) y Caddy :8444
.github/workflows/desplegar.yml        pruebas e imagen del generador, sin bloquear al CRM
```

## Por qué en el :8444 y no bajo una ruta

El panel y las páginas que muestra usan rutas de la raíz (`/api`, `/vista`, `/_astro`, `/gracias/`). Bajo `/landings/`
caerían en la consola. Es lo mismo que hizo el equipo con la bandeja del bot en el `:8443`.

## Activar en producción

Ver `deploy/landings.md`.
