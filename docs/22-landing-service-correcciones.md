# Generador de landings (`landing-service/`): qué corregir y cómo estructurarlo

Revisión de solo lectura del 9 nov 2026. **No se tocó nada del generador**: esto es la lista para quien lo trabaje.
Orden por prioridad: primero lo que puede romper producción, después lo que cuesta mantener.

## Estado actual, en una mirada

| Parte | Archivos | Líneas | Qué es |
| --- | --- | --- | --- |
| `agente/` | 67 | ~6 500 | El diseñador con Codex (`gpt-6.1-sol`), fotos con IA, QA visual con Chromium |
| `panel/` | 51 | ~7 400 | Servidor y panel web; `src/` en TypeScript y `public/js/` en JavaScript suelto |
| `sitio/` | 114 | ~4 700 | Plantilla Astro y kit de registro |
| `contratos/` | 17 | ~900 | Esquemas compartidos |
| `marca/`, `specs/` | 38 | — | Contexto de diseño (PRODUCT.md, DESIGN.md) y specs |

Tiene pruebas (Vitest en los cuatro paquetes, ~30 archivos de prueba) y un `HEALTHCHECK` en el Dockerfile. Eso está bien
y hay que conservarlo.

## Prioridad alta (producción)

| Problema | Dónde | Riesgo | Corrección |
| --- | --- | --- | --- |
| El contenedor corre como **root** | `Dockerfile` (no hay `USER`) | Si Codex o Chromium se comprometen, tienen root dentro del contenedor | Crear un usuario sin privilegios y `USER app` al final; dar permiso de escritura solo a `/app/codex`, `trabajo/` y `salida/` |
| **Node 22** termina su soporte en abril de 2027 | `FROM node:22-bookworm-slim` | Quedarse sin parches de seguridad | Pasar a Node 24 LTS (lo que usa la consola) y fijar la versión exacta del tag |
| Imagen y memoria pesadas | Chromium de Playwright + 4 `npm ci` en la misma etapa; `mem_limit` 1600m | Es lo que más empuja a la máquina de 4 GB (ver «Estado actual del CRM») | Construcción por etapas: compilar en una etapa y copiar solo lo que corre; podar `devDependencies` (`npm ci --omit=dev`); medir con `deploy/revisar-memoria.sh` antes de ajustar el tope |
| La sesión de ChatGPT es la misma lógica que la del agent-service, copiada | `agente/src/autenticacion.ts` y `agent-service/src/event_agent/proveedores/` | Si Codex cambia (banderas, archivo de sesión), hay que arreglarlo en dos lugares y es fácil olvidar uno | Documentar en un solo lugar las reglas comunes (sesión en `CODEX_HOME`, nunca una clave en el entorno, versión 0.167.0) y fijar la versión de Codex igual en ambos; ideal: una prueba en cada lado que compruebe esas reglas |
| Comparte el límite del plan de ChatGPT con los agentes del CRM | Misma cuenta | Un lunes con muchos diseños puede dejar sin uso a los agentes, o al revés | Agentes de madrugada (ya documentado en `deploy/agentes-suscripcion.md`) o cuenta aparte si los topes se repiten |

## Prioridad media (mantenimiento)

| Problema | Dónde | Corrección |
| --- | --- | --- |
| Dos lenguajes en el panel | `panel/src/*.ts` (servidor) y `panel/public/js/*.js` (cliente, sin tipos ni pruebas propias) | Pasar el cliente a TypeScript compilado (por ejemplo con Vite) o, como mínimo, `// @ts-check` + JSDoc y pruebas de los módulos con lógica (`editor-visual/`, `asistente.js`) |
| Archivos grandes | `agente/src/revisar/revisar.ts` (670 líneas), `panel/public/js/editor-visual/index.js` (441), `panel/src/editor/codigo.ts` (431), `panel/src/crm.ts` (420), `agente/src/referencias.ts` (417), `agente/src/fotos-molde.ts` (404) | Partir por responsabilidad cuando se toquen: reglas puras aparte de la entrada/salida (archivos, red, Codex) |
| Sin capas explícitas | `agente/src/` y `panel/src/` son carpetas planas | Misma convención que el resto del monorepo (`docs/21-convenciones-de-carpetas.md`): `dominio/` (reglas puras), `aplicacion/` (casos de uso), `infraestructura/` (Codex, disco, red, CRM) y `web/` (rutas del panel) |
| Sin chequeo de tipos en todos los paquetes | Solo un paquete tiene `"tipos": "tsc --noEmit"` | Agregar `tsc --noEmit` en `agente`, `panel` y `sitio`, y correrlo en el despliegue junto a las pruebas |
| Scripts de terceros grandes dentro del repo | `.claude/skills/impeccable/scripts/` (`live-browser.js` ~12 500 líneas, detector ~8 700) | Están bien como skill, pero no deben entrar a la imagen: revisar el `.dockerignore` del servicio y excluir `.claude/` |
| Presupuesto por diseño solo avisa | `LANDINGS_PRESUPUESTO_USD` | Con la clave de respaldo, cortar o pedir confirmación al pasar el tope, no solo avisar |

## Prioridad baja (orden)

- **README del servicio:** hoy el contexto está repartido entre `CLAUDE.md`, `deploy/landings.md` y `specs/`. Un README corto que diga qué hace cada carpeta, cómo correrlo y cómo probarlo.
- **Contrato con el CRM:** `panel/src/crm.ts` habla con el CRM; conviene que ese contrato viva en `contracts/` del monorepo como los demás (el CRM ya lo hace con el agent-service).
- **Registros:** asegurarse de que ningún log imprima el contenido de `auth.json`, claves ni datos de los asistentes del evento.

## Cómo hacerlo sin romper nada

1. Un PR por fila de la tabla, en el orden de prioridad.
2. Antes y después de cada PR: las pruebas de los cuatro paquetes y un diseño real de punta a punta en un ambiente de prueba.
3. El cambio de usuario (`USER`) y de Node primero en un ambiente de prueba: Chromium y bubblewrap (el sandbox de Codex) son sensibles a permisos.
4. Nada de esto cambia lo que el generador produce: si una landing sale distinta, el PR está mal.
