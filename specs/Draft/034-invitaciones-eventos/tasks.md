# Tareas — 034 Invitaciones a eventos

Un commit por tarea, sin atribución, en español de Perú.

## Bot (agente A)
- [ ] T001 `ConsentimientoInteres.origen` acepta `ESCRIBIO_AL_NUMERO`; comprobación del mensaje ENTRANTE en `interes_envio` y `nunca_escribio` (FR-005, AC-02, AC-03). Pruebas unit + contrato con DB.
- [ ] T002 Sincronización: MARKETING → CAMPANA al dar de alta (FR-008). Pruebas.

## CRM backend (agente B)
- [ ] T003 `V66__invitaciones.sql` + dominio puro (`Publico`, `TextoDeInvitacion`) con unit.
- [ ] T004 `PublicoDeInvitacion` + `InvitarAlEvento` (FR-001..004, AC-01, AC-04, AC-07).
- [ ] T005 `EnviarInvitaciones` + programador, 20/min, reintentos (FR-006).
- [ ] T006 Respuesta Sí/No marca `respondio` (AC-05).
- [ ] T007 API GET/POST y contrato OpenAPI.

## Consola (agente C)
- [ ] T008 Pestaña «Invitar», servicio y vista con estados: cargando, vacío, sin campaña, listo, enviando y resumen (FR-009..011, AC-07).

## Integración (yo)
- [ ] T009 E2E HTTP bot↔CRM (gratis y pago) + Playwright; verificar.sh completo; PR.
