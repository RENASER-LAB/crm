# Tasks: Generador de landings dentro del CRM

**Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

- [x] T001 `git subtree` de LandingPage en `landing-service/` (con historial); dependencias y pruebas en verde.
- [x] T002 V35 `campana_version.sitio` y `Version.esSitio()`.
- [x] T003 `Sitios`: zip validado (rutas, tipos, topes, carpeta común), manifiesto, HTML para revisar.
- [x] T004 `POST /api/admin/variantes/{id}/sitios` con número de versión (409 si otro se adelantó).
- [x] T005 Revisión de sitios (todas las páginas; sin selector de fecha si es de una sesión) y aprobación sin mapeo.
- [x] T006 `LandingPublicaController`: `/l/{código}/` (302 con query) y `/l/{código}/v{n}/**` (caché, noindex, 404).
- [x] T007 Vista previa de la consola: marco con `/l/…/v{n}/?rn_vista=1`; el kit no envía ni mide en vista previa.
- [x] T008 Kit: `crm_campana` (código, bot, saludo), `origen.campana`, fecha de la sesión y `urlConsultas`.
- [x] T009 Panel: `crm.ts` (eventos, campañas, variantes, vincular, publicar con reintento) y `crm.js` (resultado y asistente).
- [x] T010 Consola: «Crear con el generador de landings» y el link publicado al aprobar un sitio.
- [x] T011 Despliegue: Dockerfile, servicio `landings` (perfil, `mem_limit`, volúmenes), Caddy `:8444`, CI.
- [x] T012 Contrato `openapi-crm.yaml` y pruebas: `SitiosIT` (3), `aprobar.spec` (+2), `panel/test/crm.test.ts` (4).
- [x] T013 Prueba local de punta a punta: publicar, aprobar, abrir `/l/`, registrarse y ver la atribución.
- [ ] T014 Producción: t3.medium, puerto 8444, `.env` y primer despliegue (`deploy/landings.md`).
