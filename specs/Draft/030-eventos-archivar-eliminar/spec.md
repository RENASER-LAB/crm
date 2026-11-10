# Eventos: archivar y eliminar

Estado: borrador

## Objetivo

Completar el ciclo de vida del evento (ya se puede crear, leer y editar; faltaba quitarlo). Dos caminos distintos:
**archivar** (siempre permitido, reversible, no pierde nada) y **eliminar** (definitivo, solo si el evento está limpio).
Nunca se borran datos de personas.

## Reglas

1. **Archivar** (`POST /api/admin/eventos/{id}/archivar`) pone `evento.archivado_en` (migración V57). Archivar un evento ya
   archivado no cambia nada. **Restaurar** (`.../restaurar`) deja `archivado_en` en nulo; el evento vuelve como estaba
   (con su `publicado` de antes).
2. Un evento archivado:
   - no sale en `GET /api/eventos` ni en la lista de la consola salvo con el filtro «Archivados» (`GET /api/admin/eventos?archivados=true`);
   - no admite inscripciones: el registro público (intake) responde `REGISTRO_CERRADO` (el mismo error de «registro cerrado»)
     y la inscripción por chat se rechaza como `evento_no_habilitado`;
   - deja de publicarse al bot: sigue el mismo camino que `publicado=false` (el feed retira el evento, sus campañas y recorridos);
   - los interesados de la landing lo ven como no vigente;
   - conserva inscripciones, asistentes, pagos, entradas, consentimientos y conversaciones;
   - no se edita (ni sus días ni sus números): 409 «Está archivado: restáuralo para editarlo». Solo se puede restaurar.
3. **Eliminar** (`DELETE /api/admin/eventos/{id}`) solo procede si no hay nada de personas ni de dinero. Lo bloquea cualquiera de:
   asistentes o inscripciones, pagos (`orden_pago`, `compra_hotmart`), entradas (`ticket_checkin`), escaneos, registros de
   intake (`inscripcion_chat`), interesados (`interesado`, `interesado_landing`), envíos programados, encuestas
   (`feedback`), y datos de sus campañas (atribuciones, cupos, lista de espera, recorridos de personas, contactos de redes,
   publicaciones y mediciones de Meta) o del bot (`conversacion_atribucion`, `bot_recorrido`, `oportunidad_etapa`).
4. Si lo bloquea algo: 409 `{code: "evento_con_datos", message: "Tiene N inscritos y M pagos: archívalo en vez de eliminarlo", detalle: {conteos}}`
   y no se borra nada.
5. Si está limpio, en una sola transacción se borran el evento y lo que cuelga solo de él: días, información, números,
   campañas (con variantes, versiones, revisiones, flyers, borradores, recorridos y reglas de redes), respuestas del bot,
   producto de Hotmart y claves de idempotencia de altas. Al bot se le retira lo que ya tenía publicado.
6. Auditoría `EVENTO_ARCHIVADO`, `EVENTO_RESTAURADO`, `EVENTO_ELIMINADO`, solo con el id del evento (sin datos personales).
7. Consola: en el editor, zona «Peligro» con «Archivar evento» (confirmación simple) y «Eliminar evento» (hay que escribir el
   nombre; si la API responde 409 se muestra el motivo y se ofrece archivar). En la lista, filtro Activos / Archivados y
   botón «Restaurar». Los diálogos son accesibles (foco, Escape, `role="dialog"`).

## Criterios de aceptación

- AC-01 Archivar y restaurar con evento de pago y gratuito: desaparece y reaparece en `/api/eventos` y en la lista.
- AC-02 Evento archivado: intake lo rechaza con `REGISTRO_CERRADO`; el feed del bot lo retira y al restaurar vuelve.
- AC-03 Editar un archivado responde 409 con el mensaje exacto; restaurar lo habilita.
- AC-04 Eliminar limpio borra el evento y todo lo suyo, y retira lo publicado al bot.
- AC-05 Eliminar con inscritos o pagos responde 409 con conteos y no borra nada (de pago y gratuito).
- AC-06 Las rutas están en `contracts/openapi-crm.yaml` y el contrato del bot sigue pasando.
- AC-07 e2e Playwright: archivar, ver en Archivados, restaurar; eliminar uno limpio; eliminar uno con inscritos muestra el motivo.
