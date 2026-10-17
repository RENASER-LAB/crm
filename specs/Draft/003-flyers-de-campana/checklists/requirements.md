# Specification Quality Checklist: Flyers del evento desde la campaña

**Purpose**: Validar que la especificación está completa y tiene calidad antes de pasar al plan
**Created**: 2026-10-01
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

Primera pasada: cinco fallos, todos corregidos en la segunda.

- **Detalles de implementación**: el glosario citaba la migración V18 y los supuestos, una ruta de
  archivo de UHGO. Se quitaron los dos. La mención a V18 sigue solo dentro de la cita textual del
  pedido (`Input`), que es el registro de lo que se pidió.
- **Requisito no comprobable**: «las franjas que tapa Instagram» no tenía medida. Ahora son los
  250 px de arriba y de abajo, en la historia 2, en FR-024 y en SC-005.
- **Requisito incompleto**: FR-028 decía que se avisa si la campaña cambió, pero no cuándo. Ahora
  es al abrir el flyer.
- **Requisito no comprobable**: FR-009 decía «tener en cuenta las valoraciones». Ahora dice qué
  llega a la siguiente generación: las versiones marcadas «no sirve» con su motivo.
- **Requisito sin escenario**: el registro de costo (FR-031 y FR-032) no tenía escenario de
  aceptación. Se añadió el escenario 7 a la historia 1.

Tercera pasada, tras la aclaración del 01/10 (sesión en `## Clarifications`):

- **FR-029 resuelto**: cada flyer contiene lo mismo que el de UHGO. Para actuar está el botón; la
  imagen no lleva número, QR ni enlace.
- **Paridad con UHGO hecha comprobable**: FR-002 lleva ahora la tabla de campos con sus límites,
  FR-036 la voz y sus prohibiciones, FR-037 la dirección de foto, y SC-010 lo mide.
- **Supuesto añadido**: el nombre y la firma de la marca se configuran una vez, para RENASER.

Resultado: los 16 puntos pasan. Lista para `/speckit-plan`.
