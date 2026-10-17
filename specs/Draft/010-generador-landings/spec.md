# Feature Specification: Generador de landings dentro del CRM

Estado: borrador

**Feature Branch**: `010-generador-landings`

**Created**: 2026-10-13

**Status**: Implementado, en revisión (PR)

**Input**: "Pon en el CRM lo de la landing page que hicimos (el generador), conéctalo al CRM y a WhatsApp. En el CRM
ya hay algo de landings: reemplázalo manteniendo lo que el nuestro no tenga."

## Contexto

- **El generador** (`landing-service/`, antes el repo `LandingPage`) diseña con IA (Opus) las páginas de un evento:
  landing, versión corta, cuestionario y gracias, como sitio estático. Tiene su panel: crear el evento, diseño,
  editor visual, datos, versiones y pedir cambios.
- **El CRM** (spec 001, Campañas) recibe un HTML hecho afuera por variante y hace varias cosas que se conservan: lo
  revisa, mapea las fechas, lo aprueba y entrega el HTML final con el registro y el código de la campaña. También
  tiene los enlaces `wa.me` con `(c:código)`, el embudo y el flyer.

**Decisión:** el generador **reemplaza el «subir un HTML hecho afuera»**, que sigue disponible, y **conserva** todo lo
demás de Campañas. El panel del generador corre al lado del CRM, en `https://<dominio>:8444`, con la clave del panel.
Necesita la t3.medium: el usuario la eligió, porque la t3.small no tiene memoria para compilar ni para Chromium.

## User Scenarios & Testing

### User Story 1 - Crear la landing de una campaña con el generador (Priority: P1)

En la consola, en la variante de una campaña, marketing toca «Crear con el generador de landings». Se abre el panel
con un evento nuevo que ya trae las fechas y el lugar de la campaña. Lo diseña la IA y queda vinculado a esa variante.

**Independent Test**: `panel/test/crm.test.ts` («un evento nuevo desde una campaña ya sale con su código…»).

1. **Given** una variante, **When** se abre el panel con `?crm_variante=<id>`, **Then** el asistente trae las sesiones
   de los días de la campaña (o del evento) y el vínculo.
2. **Given** el evento creado, **Then** su `evento.json` lleva `crm_evento` (slug) y `crm_campana` (código, número
   del bot y saludo).

### User Story 2 - Publicar en el CRM y servirla en su dominio (Priority: P1)

En el panel, «Publicar esta versión en el CRM» compila la landing para `/l/<código>/v<n>/` y la sube como versión de
la variante. Se revisa y se aprueba en la consola. Aprobada, el CRM la sirve en `/l/<código>/`, que es el link del
anuncio.

**Independent Test**: `SitiosIT`, `panel/test/crm.test.ts` y la prueba local de punta a punta (quickstart).

1. **Given** un zip compilado para la v1, **When** se sube con `numero=1`, **Then** 201, versión con `sitio=true` y
   revisión de todas sus páginas.
2. **Given** otra subida que se adelantó, **When** se sube con un número viejo, **Then** 409 y el panel vuelve a
   compilar con el número nuevo.
3. **Given** la versión aprobada, **When** alguien abre `/l/<código>/?utm_source=…`, **Then** 302 a la versión, con la
   misma query, y la página carga entera desde el CRM.
4. **Given** una versión sin aprobar, **Then** se ve en `/l/<código>/v<n>/` con `noindex`. La vista previa de la
   consola (`?rn_vista=1` o el marco aislado) no registra a nadie y no dispara el Pixel real.

### User Story 3 - Registro, atribución y WhatsApp de la campaña (Priority: P1)

1. **Given** la landing publicada, **When** alguien se registra, **Then** el registro va a `/api/intake` del mismo
   dominio (sin CORS), con `origen.campana` = código de la variante y el día de su sesión. La atribución queda en
   `campana_atribucion` con las UTM.
2. **Given** la landing, **Then** sus botones de WhatsApp van al número del bot con el saludo y `(c:<código>)`, que
   el bot nuevo reconoce.
3. **Given** un evento de pago (Hotmart, spec 009), **Then** el registro va con `requierePago` y el link del pago
   lleva `src` = slug del evento.

### Edge Cases

- **Zip peligroso:** rutas con `..` o absolutas, tipos que no son de una web estática, más de 30 MB o 500 archivos, o
  sin `index.html` → 415/413, y no se crea versión.
- **Revisión:** una landing de una sola sesión no necesita selector de fecha (su registro manda esa fecha); nombre y
  WhatsApp se exigen igual.
- **Sin descarga:** un sitio no tiene «HTML final»; el endpoint responde 409 y la consola muestra el link publicado.
- **Duplicar** una variante con sitio la copia sin versión: el sitio está compilado para el código de la original.
- **Disponibilidad:** `/l/` es público y no depende de `renaser.gestion-eventos`, para que una landing publicada no se
  caiga si se apaga la consola.

## Requirements

- **FR-001**: `campana_version.sitio` (V35, aditiva) distingue un sitio de un HTML suelto. Para un sitio, `bytes` es
  lo que pesa su `index.html`.
- **FR-002**: `POST /api/admin/variantes/{id}/sitios` valida y guarda cada archivo en el almacén (S3 o disco) bajo
  `campanas/<c>/<v>/v<n>-<sha>/`.
- **FR-003**: La revisión de un sitio lee todas sus páginas (salvo privacidad) como un solo documento.
- **FR-004**: Un sitio no pasa por el mapeo opción → día ni por el montaje del guion de registro.
- **FR-005**: `/l/{código}/` y `/l/{código}/v{n}/…` los sirve el CRM, con caché larga para lo inmutable.
- **FR-006**: El kit manda `origen.campana` y la fecha de la sesión, y arma los `wa.me` con el número del bot y
  `(c:código)`. En vista previa no envía nada.
- **FR-007**: El panel lee eventos, campañas y variantes por `/api/admin`, crea variantes, vincula y publica.
- **FR-008**: La consola ofrece «Crear con el generador de landings» en la variante y, para un sitio aprobado, el link
  publicado en vez de la descarga.
- **FR-009**: Despliegue: imagen `renaser-landings` (CI, después del CRM y sin poder tumbarlo), servicio `landings` con
  el perfil `landings` y `mem_limit`, y Caddy en el `:8444` con la clave del panel.

## Success Criteria

- **SC-001**: Una landing del generador se publica y se registra a alguien con atribución a su variante, sin CORS.
- **SC-002**: Lo de spec 001 sigue igual para el HTML suelto (las pruebas de campañas pasan sin cambios).
- **SC-003**: `./mvnw verify`, `ng test` y las pruebas de `landing-service` pasan.
