# Invitaciones a eventos

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

## Objetivo

Invitar a un evento a las personas que **ya le escribieron** al número de WhatsApp de la marca y todavía no se
inscribieron. Hoy esto no se puede hacer: solo existen las plantillas que siguen a un inscrito.

Lo pidió Ricardo el 23/11/2026: «una plantilla para cuando ofrecemos un evento y queremos invitarlo a participar
pese a no registrarse… solo a los que ya escribieron». Sobre la vista pidió: limpia, poco texto, poco trabajo para
el equipo, y diseñada con las reglas de Emil Kowalski (skill `emil-design-eng`).

## Contexto

- **Comportamiento actual**
  - El bot ya ofrece eventos por plantilla de campaña con dos botones a quien dejó datos en la landing (spec 026,
    `POST /v1/interes`). Al tocar «Sí», arranca la inscripción con el código de campaña.
  - Ese camino exige una autorización de campaña con evidencia. La única evidencia que acepta hoy es la casilla
    de la landing (`ConsentimientoInteres.origen = LANDING`).
  - Al 23/11/2026, en producción, 38 personas le habían escrito al bot y ninguna tenía autorización de campaña.
  - La sincronización de plantillas con Meta (#110) da de alta toda plantilla nueva con finalidad TRAMITE. Una
    plantilla de marketing necesita finalidad CAMPANA.
- **Pantallas afectadas**
  - Una pestaña nueva, «Invitar», en el evento: `eventos/:id/invitar`.
- **Referencias**
  - specs 026 (ofrecimiento e inscripción por botón), 024 (contactos que escribieron al bot), 025 (varios números),
    029 (marcas) y 012 (calendario de contacto y topes).

## Alcance

- **Incluye**
  - Plantilla de marketing `invitacion_evento`, con su texto aprobado por Ricardo y enviada a Meta.
  - Evidencia nueva en el bot: «escribió al número». El bot la comprueba él mismo; no confía en el CRM.
  - Finalidad CAMPANA para las plantillas de categoría MARKETING en la sincronización.
  - Público, envío por tandas y resultado en el CRM.
  - Pestaña «Invitar» en la consola.
- **Queda fuera**
  - Responder a personas identificadas solo por BSUID (sin número).
  - Textos distintos por persona escritos con IA. Meta aprueba un texto fijo; solo cambian las variables.
  - Invitar a quien nunca escribió al número (listas compradas o importadas).
  - Programar la invitación para otro día. Sale al presionar el botón.

## Comportamiento esperado

1. Un operador abre un evento y entra a «Invitar».
2. La pantalla muestra en grande **cuántas personas pueden recibir la invitación**, por qué número sale, y la vista
   previa del mensaje tal como llega a WhatsApp.
3. El operador presiona «Enviar invitación» y confirma en un diálogo de un paso.
4. El CRM encola una invitación por persona y la envía por tandas al bot.
5. El bot decide en cada caso qué sale:
   - si la última vez que escribió fue hace más de 24 h: la plantilla `invitacion_evento`;
   - si escribió hace menos de 24 h y el bot la atiende solo: el mismo texto como mensaje con botones;
   - si está con una persona del equipo, en un recorrido o pausada: no sale nada (`OMITIDO_YA_CONVERSA`);
   - si pidió baja: no sale nada (`SUPRIMIDO`).
6. Al tocar «Sí, inscribirme», sigue la inscripción normal de la campaña del evento. Al tocar «Ahora no», el bot
   agradece y no insiste.
7. La pestaña muestra cuántas salieron, cuántas quedaron fuera y por qué, y cuántas dijeron que sí.

## Requisitos

### Público

- **FR-001** Público de un evento = personas con al menos un mensaje ENTRANTE en alguno de los números del evento
  (`evento_numero`; sin filas, el número principal), con número de teléfono (no solo BSUID).
- **FR-002** Se excluye a quien está inscrito en ese evento (`asistente`), a quien tiene baja en el CRM
  (`asistente.estado = BAJA` o `supresion_global`) y a quien es postulante. El bot vuelve a filtrar la baja al
  enviar (`supresion`).
- **FR-003** A una persona se la invita **una sola vez por evento**, aunque el operador presione dos veces.

### Envío

- **FR-004** El CRM usa `POST /v1/interes` con un solo evento: su campaña ACTIVA con código y etapa DATOS. Si el
  evento no tiene campaña activa, no se puede invitar y la pantalla lo dice.
- **FR-005** La evidencia es `consentimiento.origen = ESCRIBIO_AL_NUMERO`. El bot la acepta solo si encuentra un
  mensaje ENTRANTE de esa persona en esa cuenta, y la guarda con la fecha de ese mensaje y su id. Si no lo
  encuentra, rechaza con `nunca_escribio`.
- **FR-006** Las tandas son de 20 personas por minuto como máximo. Los rechazos por calendario de contacto
  (`calendario_*`) se reintentan en la fecha que da el bot; los demás rechazos son definitivos.
- **FR-007** La plantilla `invitacion_evento` (MARKETING, `es`) lleva `{{1}}` primer nombre, `{{2}}` evento y
  `{{3}}` día («sáb 28/11 17:00»), más los botones de respuesta rápida «Sí, inscribirme» y «Ahora no».
- **FR-008** La sincronización con Meta da de alta las plantillas MARKETING con finalidad CAMPANA y las demás con
  TRAMITE. A una plantilla que ya existe no se le cambia la finalidad.

### Vista

- **FR-009** Una sola columna, sin tablas en el estado inicial:
  - una cifra grande con el público;
  - el número de salida;
  - la burbuja de WhatsApp con el mensaje;
  - un botón principal.
  Si nadie califica, la pantalla muestra un estado vacío con una línea de por qué.
- **FR-010** Después de enviar, la misma tarjeta pasa a mostrar el resultado en cuatro cifras (enviadas, ya
  conversaban, baja o rechazadas, dijeron que sí) y se actualiza sola mientras quedan pendientes.
- **FR-011** Movimiento con las reglas de Emil Kowalski:
  - el botón se escala a 0.97 al presionarlo;
  - el diálogo entra en 200 ms con `ease-out` fuerte, desde `scale(0.96)` y opacidad 0, nunca desde `scale(0)`;
  - las cifras cambian sin animaciones largas;
  - se respeta `prefers-reduced-motion`.

## Criterios de aceptación

- **AC-01** Dado un evento con 3 personas que escribieron (una inscrita y otra con baja), cuando el operador abre
  «Invitar», entonces ve «1 persona».
- **AC-02** Dada esa persona con su último mensaje hace 3 días, cuando se envía, entonces el bot manda
  `invitacion_evento` con los payloads `INTERES_SI:<oferta>` e `INTERES_NO:<oferta>`, y queda una autorización
  CAMPANA con evidencia `ESCRIBIO_AL_NUMERO`.
- **AC-03** Dada una persona que nunca escribió a esa cuenta, cuando el CRM la pide, entonces el bot responde
  RECHAZADO con `nunca_escribio` y no crea ninguna autorización.
- **AC-04** Dado un envío ya hecho, cuando el operador vuelve a presionar «Enviar invitación», entonces no sale un
  segundo mensaje a nadie.
- **AC-05** Dada la invitación recibida, cuando la persona toca «Sí, inscribirme», entonces el bot sigue la
  inscripción de la campaña del evento, y la vista suma 1 en «dijeron que sí».
- **AC-06** Dado un evento gratuito y otro de pago, la invitación y el «Sí» funcionan en ambos (regla del dueño:
  toda funcionalidad se prueba con evento de pago y gratuito).
- **AC-07** Dado un evento sin campaña activa, cuando se abre «Invitar», entonces el botón está deshabilitado con
  la razón en una línea.

## Casos límite y errores

- **El bot no responde:** la invitación queda pendiente y se reintenta con la misma clave. No se duplica.
- **La plantilla no está aprobada en esa cuenta:** se rechaza con «Falta la plantilla en la cuenta de X», como en
  la 026, y la vista lo muestra.
- **La persona escribe «BAJA» después:** las invitaciones que le queden pendientes salen SUPRIMIDO.
- **Usuario sin permisos:** la pestaña exige el mismo rol que la edición del evento.

## Aclaraciones

- **A-01** (Ricardo, 23/11/2026) Solo a los que ya escribieron. Haber escrito cuenta como permiso para la
  invitación, con evidencia guardada (FR-005).
- **A-02** (Ricardo, 23/11/2026) Texto «cálida y corta»: «Hola {{1}} 👋 / Te invitamos a *{{2}}*, el {{3}}. Nos
  encantaría verte ahí. / ¿Te reservamos un lugar?», pie «Responde BAJA para dejar de recibir estos mensajes.» y
  botones «Sí, inscribirme» / «Ahora no». Enviada a Meta el 23/11 (id 2143175886400616, MARKETING, PENDING).
- **A-03** (decidido por defecto) Una invitación por persona y evento; 20 por minuto. Los topes por día y semana
  del calendario de contacto los sigue poniendo el bot.
- **A-04** (decidido por defecto) Sin IA en el texto: Meta solo aprueba un texto fijo. La «IA» de la experiencia
  es que el sistema arma el público y elige el canal (plantilla o mensaje) solo.
