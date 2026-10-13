# Specification Quality Checklist: Ficha de cada publicación en Redes sociales

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-10-12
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

- Las dos decisiones del dueño del 12/10 (Instagram y Facebook; la ficha como panel a la derecha)
  están en Clarifications. No queda ninguna duda que bloquee el plan.
- Los nombres de las métricas y de los permisos de Meta solo salen en «Qué tiene que hacer el dueño
  en Meta» y en el anexo. Son la fuente de cada cifra y lo que el dueño tiene que marcar en Meta,
  no decisiones de implementación. El cuerpo de la spec habla con los nombres de la ficha.
- «Meta», «Instagram» y «Facebook» son el proveedor y las redes de los que trata la funcionalidad,
  como en la 006. Lo mismo vale para «Perú/Lima» y para 1366 × 768.
- Lo que Business Suite enseña y la API no da (la curva acumulada, la comparación con las
  publicaciones típicas, el público por edad, sexo y país en Instagram, los guardados y los
  seguidores en Facebook) está fuera del alcance de forma explícita.
- **A confirmar con una llamada real antes del plan** (ver Assumptions):
  - el tipo de `post_clicks_by_type` que es «clics en el enlace»;
  - los desgloses de `post_media_view` por seguidores y por anuncios;
  - que `post_impressions` ya no responde en la v26;
  - si hace falta `pages_read_user_content` para las publicaciones de la propia página;
  - si los reels de Facebook necesitan `pages_manage_engagement`.
- **Decisiones del dueño que no bloquean**: una curva propia guardando cifras desde que se publica;
  comparar con la mediana de las últimas 25; pedir `pages_manage_engagement` para los reels de
  Facebook.
- Para el plan:
  - **Constitución VI**: el lector de Meta gana operaciones (ficha de Instagram, páginas,
    publicaciones y ficha de Facebook, permisos de la clave) y su falso en `dev` tiene que
    simularlas, incluido un reel, una foto de Facebook y una clave sin permisos de Facebook.
  - **Constitución VII**: solo se lee de Meta. Ningún permiso de escritura sin decisión del dueño.
  - **FR-005 de la 006**: la clave de cada página se pide en memoria y se borra de los errores,
    como hoy en las conversaciones.
  - **La copia guardada** de la 006 gana una entrada por ficha de publicación.
  - **Las imágenes de la vista previa** vienen de dominios de Meta: comprobar la política de
    contenido de la consola.
