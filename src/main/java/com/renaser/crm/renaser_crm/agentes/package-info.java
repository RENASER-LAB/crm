/**
 * Agentes del CRM, Sprint 1 (specs/028-agentes-reportes): el equipo pide un reporte semanal redactado por IA y recibe un
 * texto con cifras que <b>calcula el CRM, no la IA</b>. Es la estructura que después usarán otros analistas: tareas,
 * contexto, propuesta, validación, decisión y bitácora.
 *
 * <p>Roles: el <b>Orquestador</b> es este módulo (sin IA); el <b>Analista de Proyecto</b> vive en el {@code agent-service} y
 * solo ve el contexto que se le manda (puerto {@code shared.ports.AnalistaDeProyecto}); el <b>Validador</b> son reglas puras
 * de {@code dominio}; el <b>Responsable</b> es la persona en la consola.
 *
 * <p>Capas: {@code dominio} (estados y reglas del Validador), {@code aplicacion} (un caso de uso por clase),
 * {@code infraestructura} (SQL, cifras y vault) y {@code web} (rutas bajo {@code /api/admin/agentes}, detrás del
 * {@code basic_auth} de Caddy). Las cifras del evento se leen por SQL, como {@code interesados}; las de la pantalla de KPIs,
 * por el puerto {@code shared.ports.KpisDeEvento}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Agentes y reportes con IA")
package com.renaser.crm.renaser_crm.agentes;
