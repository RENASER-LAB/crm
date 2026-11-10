# Tareas: Marcas (spec 029)

Spec: `spec.md`. Dos fases, para no cruzarse con el CRUD de eventos (spec 030). Un commit por pieza terminada.

## Fase 1: marcas y cuentas de Meta (no toca eventos, campañas, intake ni atribución)

- [x] T001 Migración Flyway: `marca`, `cuenta_marca`, `cuenta_anuncios` y, en `red_cuenta`, `marca_id`, `id_portafolio`,
  `compartida`, `dueno`. Semilla: Paraíso Renaser, Escuela Renaser, Renaser Consulting y Kelin Merma. Aditiva y portable a H2.
- [x] T002 Módulo `marcas/` por capas (`dominio`, `aplicacion`, `infraestructura`, `web`) con `@ApplicationModule`.
- [x] T003 CRUD de marcas: `GET/POST /api/admin/marcas`, `GET/PUT /api/admin/marcas/{id}`, `POST .../archivar`,
  `POST .../restaurar`. Sin `DELETE`: una marca con cuentas no se elimina (AC-09). Auditoría sin datos personales.
- [x] T004 Puerto `shared.ports.PortafolioMeta` (por borde), adaptador de la Graph API (solo GET, token en cabecera, límites
  `X-Business-Use-Case-Usage` / `X-App-Usage`, códigos 4, 17, 32, 613 y 80000 a 80014) y falso para dev y pruebas.
- [x] T005 Sincronización: `POST /api/admin/cuentas-meta/sincronizar` y tarea diaria con ShedLock. Lo nuevo llega «Sin
  asignar»; lo que desaparece queda «Por reconectar» / «Sin acceso» y nunca se borra; compartidas con su dueño (AC-02, AC-03).
- [x] T006 Vista única `GET /api/admin/cuentas-meta` (páginas, Instagram, números del bot, cuentas de anuncios) y
  `PUT /api/admin/cuentas-meta/{tipo}/{id}/marca` (AC-04).
- [x] T007 Límites y permisos (AC-07): el borde limitado espera lo que dijo Meta y los demás siguen; con un permiso faltante
  la API y la consola dicen cuál. Token solo por variable de entorno; nunca en la API ni en registros (AC-08). Apagado por
  defecto en producción (`renaser.marcas.meta.habilitado=false`).
- [x] T008 Consola: pantallas «Marcas» y «Cuentas de Meta» y sus entradas en el menú (el menú «Eventos» no cambia todavía).
- [x] T009 Contrato `contracts/openapi-crm.yaml` con las rutas nuevas.
- [x] T010 Pruebas: IT de marcas y de sincronización con Meta simulado por HTTP, pruebas de la consola, e2e Playwright
  `marcas-cuentas`.

## Fase 2: marcas en eventos, campañas y atribución

- [ ] T020 `evento.marca_id` (reglas 2 y 3): se rellena en la misma migración con Paraíso Renaser por defecto (o la marca que
  indique Ricardo) y recién después pasa a obligatorio para eventos nuevos. Coordinar con la spec 030 (archivar y eliminar
  eventos) y con la migración que esté libre en `main`.
- [ ] T021 CRUD de eventos pide la marca; los números de WhatsApp se proponen desde la marca (`cuenta_marca`, regla 6). Un
  evento con marca no deja eliminar a la marca (AC-01, AC-09 completo).
- [ ] T022 Campañas desde varias cuentas (regla 15): una variante por cuenta que anuncia (`campana_variante.red_cuenta_id`)
  con su código propio, misma landing, mismo formulario, mismo bot (AC-05).
- [ ] T023 Atribución (reglas 5 y 16): el registro guarda la marca organizadora y la cuenta (y su marca) que trajo a la
  persona; el consentimiento nombra a la marca organizadora; la conversación sale por el número del evento (AC-06).
- [ ] T024 Reportes por marca organizadora y por marca o cuenta que trajo a la gente (regla 17).
- [ ] T025 Agentes (regla 18): el alcance `PROYECTO` pasa a `MARCA` en `agente_tarea` (valores y CHECK), en
  `POST /agent/analisis-proyecto` y en su prueba de contrato; el reporte del Analista es por marca.
- [ ] T026 `metrica_cuenta_diaria` (regla 19) como fuente única de cifras de los agentes.
- [ ] T027 Menú: «Eventos» pasa a «Marcas» (Marca → Evento → Campaña).
- [ ] T028 E2E HTTP bot↔CRM nuevo `marcas`: marca creada → cuentas sincronizadas y asignadas → evento de pago y gratuito en la
  marca → campaña con dos variantes de cuentas de marcas distintas → registro por cada variante → conversación por el número
  del evento → atribución por marca y cuenta. E2E Playwright completa (eventos y reporte por marca) y pruebas juntas antes de
  fusionar, como en la spec 027.
