import type { CanDeactivateFn, Routes } from '@angular/router';
import { conSesion } from './core/auth/sesion.guard';
import type { ConEditorMaquetacion } from './features/campanas/flyer/editor-maquetacion';
import type { ConCambiosSinGuardar } from './features/landings/landings-page';

/**
 * Al salir del flyer (specs/005, FR-113): primero guarda la maquetación pendiente y solo pregunta si
 * ese guardado falla. Solo importa el tipo: el editor llega con la pantalla, en su trozo perezoso.
 */
export const guardarMaquetacionAlSalir: CanDeactivateFn<Partial<ConEditorMaquetacion>> = (
  pantalla,
) => pantalla?.editorMaquetacion?.salir() ?? true;

/** Al salir de «Landings»: si el generador tiene algo sin guardar, se pregunta. */
export const generadorAlSalir: CanDeactivateFn<Partial<ConCambiosSinGuardar>> = (pantalla) =>
  pantalla?.puedeSalir?.() ?? true;

export const routes: Routes = [
  // Al entrar se llega a Inicio. /asistentes y el resto siguen igual: hay enlaces guardados.
  { path: '', pathMatch: 'full', redirectTo: 'inicio' },
  {
    // El tablero de bienvenida: próximo evento, lo pendiente y las cifras de la semana.
    path: 'inicio',
    canActivate: [conSesion],
    loadComponent: () => import('./features/inicio/inicio-page').then((m) => m.InicioPage),
  },
  {
    path: 'asistentes',
    canActivate: [conSesion],
    loadComponent: () => import('./features/attendees/attendee-list').then((m) => m.AttendeeList),
  },
  {
    path: 'asistentes/:id',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/attendees/attendee-detail').then((m) => m.AttendeeDetail),
  },
  {
    // Gestión de eventos: crear, editar y seguir cada evento. Detrás del basic_auth de
    // Caddy, como /asistentes.
    path: 'eventos',
    canActivate: [conSesion],
    loadComponent: () => import('./features/eventos/eventos-list').then((m) => m.EventosList),
  },
  {
    // El alta en una pantalla (specs/011): evento + primera campaña + primera landing. Con ?evento=<id> es
    // «Nueva campaña» de un evento que ya existe; con ?copiar=<campaña>, todo menos las fechas.
    path: 'eventos/nuevo',
    canActivate: [conSesion],
    loadComponent: () => import('./features/eventos/alta-evento').then((m) => m.AltaEvento),
  },
  {
    path: 'eventos/:id',
    canActivate: [conSesion],
    loadComponent: () => import('./features/eventos/evento-editor').then((m) => m.EventoEditor),
  },
  {
    path: 'eventos/:id/tablero',
    canActivate: [conSesion],
    loadComponent: () => import('./features/eventos/evento-tablero').then((m) => m.EventoTablero),
  },
  {
    // Pestaña «Campañas» del evento: campañas, sus variantes (una landing cada una) y resultados.
    path: 'eventos/:id/campanas',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/campanas/campanas-evento').then((m) => m.CampanasEvento),
  },
  {
    // Pestaña «Invitar» del evento: invitar por WhatsApp a quienes ya escribieron al número (spec 034).
    path: 'eventos/:id/invitar',
    canActivate: [conSesion],
    loadComponent: () => import('./features/eventos/invitar-evento').then((m) => m.InvitarEvento),
  },
  {
    // Los playbooks de fábrica (spec 039): los modelos con que se empieza una campaña nueva.
    path: 'playbooks',
    canActivate: [conSesion],
    loadComponent: () => import('./features/playbooks/playbooks-page').then((m) => m.PlaybooksPage),
  },
  {
    // El banco de testimonios con permiso (spec 044).
    path: 'testimonios',
    canActivate: [conSesion],
    loadComponent: () => import('./features/testimonios/banco-testimonios').then((m) => m.BancoTestimonios),
  },
  {
    // Una variante: subir el HTML, vista previa, revisión, aprobar y descargar el HTML final.
    path: 'variantes/:id',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/campanas/variante-detalle').then((m) => m.VarianteDetallePage),
  },
  {
    // El flyer de una campaña (specs/003): la versión en uso, y más adelante generar, foto y descarga.
    path: 'campanas/:id/flyer',
    canActivate: [conSesion],
    canDeactivate: [guardarMaquetacionAlSalir],
    loadComponent: () => import('./features/campanas/flyer/panel-flyer').then((m) => m.PanelFlyer),
  },
  {
    // El generador de landings (specs/010) dentro de la consola: el panel de landing-service en un iframe,
    // de borde a borde del área de contenido (plano).
    path: 'landings',
    canActivate: [conSesion],
    canDeactivate: [generadorAlSalir],
    data: { plano: true },
    loadComponent: () => import('./features/landings/landings-page').then((m) => m.LandingsPage),
  },
  {
    path: 'metricas',
    canActivate: [conSesion],
    loadComponent: () => import('./features/metrics/metrics-panel').then((m) => m.MetricsPanel),
  },
  {
    // Tablero por campaña y anuncio con el costo por venta (specs/043).
    path: 'tablero',
    canActivate: [conSesion],
    loadComponent: () => import('./features/tablero/tablero-page').then((m) => m.TableroPage),
  },
  {
    path: 'experimentos',
    canActivate: [conSesion],
    loadComponent: () => import('./features/experimentos/experimentos-page').then((m) => m.ExperimentosPage),
  },
  {
    // El informe semanal del coach con sus cambios aprobables (specs/043).
    path: 'coach',
    canActivate: [conSesion],
    loadComponent: () => import('./features/coach/informes-page').then((m) => m.InformesPage),
  },
  {
    // KPIs de ventas y del bot por rango de fechas. Aparte de /metricas, que se
    // proyecta en la sala. Su API es /api/admin/kpis, detras del basic_auth de Caddy.
    path: 'kpis',
    canActivate: [conSesion],
    loadComponent: () => import('./features/kpis/kpis-page').then((m) => m.KpisPage),
  },
  {
    // Reportes con IA (specs/028): el reporte semanal de un evento. Su API es /api/admin/agentes/reportes, detras del
    // basic_auth de Caddy, y existe solo con renaser.agentes.habilitado.
    path: 'reportes-ia',
    canActivate: [conSesion],
    loadComponent: () => import('./features/agentes/reportes-page').then((m) => m.ReportesPage),
  },
  {
    // Propuestas con IA (specs/032): el reporte de una marca y sus propuestas para atraer más gente. Misma API de agentes
    // y mismo flag que los reportes; `?marca=` deja la marca elegida.
    path: 'propuestas-ia',
    canActivate: [conSesion],
    loadComponent: () => import('./features/agentes/propuestas-page').then((m) => m.PropuestasPage),
  },
  {
    // Seguimiento (specs/031): interesados que no terminaron, con puntaje, borrador de la IA y aprobación del equipo. Su API
    // es /api/admin/seguimiento, detras del basic_auth de Caddy.
    path: 'seguimiento',
    canActivate: [conSesion],
    loadComponent: () => import('./features/seguimiento/seguimiento-page').then((m) => m.SeguimientoPage),
  },
  {
    // Redes sociales (specs/006): Instagram del equipo, el pipeline de contenido, su calendario y el
    // generador de guiones. Su API es /api/admin/redes, detras del basic_auth de Caddy.
    path: 'redes',
    canActivate: [conSesion],
    loadComponent: () => import('./features/redes/redes-page').then((m) => m.RedesPage),
  },
  {
    // Análisis de contenido (specs/050): video contra flyer por cuenta. Su API es /api/admin/redes/analisis y existe solo con
    // renaser.redes.analisis.habilitado; apagado, la entrada del menú no aparece.
    path: 'analisis-contenido',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/analisis-contenido/analisis-tablero-page').then((m) => m.AnalisisTableroPage),
  },
  {
    // El detalle de una cuenta: :red es instagram o facebook y :cuentaId el id de la cuenta o de la página.
    path: 'analisis-contenido/:red/:cuentaId',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/analisis-contenido/analisis-cuenta-page').then((m) => m.AnalisisCuentaPage),
  },
  {
    // Marcas (specs/029, fase 1): su API es /api/admin/marcas, detras del basic_auth de Caddy.
    path: 'marcas',
    canActivate: [conSesion],
    loadComponent: () => import('./features/marcas/marcas-page').then((m) => m.MarcasPage),
  },
  {
    // Una marca por dentro (specs/029, fase 2): sus eventos, sus cuentas y la atribución de sus registros.
    path: 'marcas/:id',
    canActivate: [conSesion],
    loadComponent: () => import('./features/marcas/marca-detalle').then((m) => m.MarcaDetalle),
  },
  {
    // Una marca por dentro (specs/029, fase 2): sus eventos, sus cuentas y la atribución de sus registros.
    path: 'marcas/:id',
    canActivate: [conSesion],
    loadComponent: () => import('./features/marcas/marca-detalle').then((m) => m.MarcaDetalle),
  },
  {
    // Una agenda por dentro (spec 040, C7): datos, plantillas de aviso, horarios, bloqueos y citas.
    path: 'agendas/:id',
    canActivate: [conSesion],
    loadComponent: () => import('./features/agendas/agenda-detalle').then((m) => m.AgendaDetalle),
  },
  {
    // Cuentas de Meta (specs/029): paginas, Instagram, numeros de WhatsApp y cuentas de anuncios con su marca.
    path: 'cuentas-meta',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/cuentas-meta/cuentas-meta-page').then((m) => m.CuentasMetaPage),
  },
  {
    // Monitor de WhatsApp. Un numero en la Cloud API de Meta no tiene bandeja de
    // entrada: esta pantalla es la unica forma de leer lo que escribe la gente.
    // Va detras del basic_auth de Caddy, como /asistentes y /metricas.
    path: 'conversaciones',
    canActivate: [conSesion],
    data: { plano: true, inmersivo: true },
    loadComponent: () =>
      import('./features/conversations/conversation-list').then((m) => m.ConversationList),
  },
  {
    // Capturas de pago que una persona valida con un boton (spec 042). Su API es /api/admin/pagos.
    path: 'pagos',
    canActivate: [conSesion],
    loadComponent: () => import('./features/pagos/pagos-por-validar').then((m) => m.PagosPorValidar),
  },
  {
    // Quien escribio o pregunto y no se inscribio. Detras del basic_auth de Caddy,
    // como /eventos (su API es /api/admin/interesados).
    path: 'interesados',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/interesados/interesados-page').then((m) => m.InteresadosPage),
  },
  {
    // Cada persona una vez (un telefono), con sus eventos, etiquetas y notas. Su API es
    // /api/admin/contactos, detras del basic_auth de Caddy como /interesados.
    path: 'contactos',
    canActivate: [conSesion],
    loadComponent: () => import('./features/contactos/contactos-page').then((m) => m.ContactosPage),
  },
  {
    // La ficha 360. :id es el id del contacto, o el de un asistente, interesado o conversacion.
    path: 'contactos/:id',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/contactos/contacto-ficha').then((m) => m.ContactoFichaPage),
  },
  {
    // El pipeline de un evento, derivado de lo que hace cada persona (/api/admin/oportunidades).
    path: 'oportunidades',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/oportunidades/oportunidades-page').then((m) => m.OportunidadesPage),
  },
  {
    // Plantillas de WhatsApp: se escriben aquí, Meta las revisa y luego se eligen en el flujo de
    // cada evento. Su API es /api/admin/plantillas.
    path: 'plantillas',
    canActivate: [conSesion],
    loadComponent: () =>
      import('./features/plantillas/plantillas-page').then((m) => m.PlantillasPage),
  },
  {
    // Difusión con plantilla (spec 046): importar una lista de quienes aceptaron y enviarles una plantilla aprobada.
    path: 'difusiones',
    canActivate: [conSesion],
    loadComponent: () => import('./features/difusiones/difusiones-page').then((m) => m.DifusionesPage),
  },
  {
    path: 'difusiones/importar',
    canActivate: [conSesion],
    loadComponent: () => import('./features/difusiones/importar-lista').then((m) => m.ImportarLista),
  },
  {
    path: 'difusiones/nueva',
    canActivate: [conSesion],
    loadComponent: () => import('./features/difusiones/nueva-difusion').then((m) => m.NuevaDifusion),
  },
  {
    path: 'difusiones/:id',
    canActivate: [conSesion],
    loadComponent: () => import('./features/difusiones/resultado-difusion').then((m) => m.ResultadoDifusion),
  },
  {
    path: 'ajustes',
    loadComponent: () => import('./features/settings/settings-page').then((m) => m.SettingsPage),
  },
  {
    // Modo puerta: sin barra de navegación, pantalla completa.
    path: 'escaner',
    data: { fullscreen: true },
    loadComponent: () => import('./features/checkin/scanner').then((m) => m.Scanner),
  },
  {
    // La entrada del asistente. Pública, sin barra de navegación: la abre alguien
    // de fuera del equipo desde el móvil. El pase viaja en el fragmento.
    path: 'entrada',
    data: { fullscreen: true },
    loadComponent: () => import('./features/entrada/entrada-page').then((m) => m.EntradaPage),
  },
  {
    // Saca tu entrada. El enlace que se reparte por WhatsApp: publica, sin barra
    // de navegacion y con paleta clara fijada, porque la abre gente de fuera
    // desde el movil y el QR necesita contraste.
    path: 'pase',
    data: { fullscreen: true },
    loadComponent: () => import('./features/pase/pase-page').then((m) => m.PasePage),
  },
  {
    // Las tres paginas legales. Publicas y sin barra de navegacion: las abre
    // gente de fuera —y el revisor de Meta, que exige una URL de politica de
    // privacidad y otra de eliminacion de datos para publicar la App—.
    //
    // Van aqui, ANTES del comodin: `**` redirige a /inicio, que esta detras
    // del basic_auth de Caddy. Una ruta legal declarada despues pediria
    // contrasena, que es justo lo contrario de lo que tiene que hacer.
    path: 'privacidad',
    data: { fullscreen: true },
    loadComponent: () => import('./features/legal/privacidad-page').then((m) => m.PrivacidadPage),
  },
  {
    path: 'terminos',
    data: { fullscreen: true },
    loadComponent: () => import('./features/legal/terminos-page').then((m) => m.TerminosPage),
  },
  {
    path: 'eliminacion-datos',
    data: { fullscreen: true },
    loadComponent: () =>
      import('./features/legal/eliminacion-datos-page').then((m) => m.EliminacionDatosPage),
  },
  {
    // La clave del panel. Pantalla completa y pública: es la puerta de entrada.
    path: 'login',
    data: { fullscreen: true },
    loadComponent: () => import('./features/login/login-page').then((m) => m.LoginPage),
  },
  { path: '**', redirectTo: 'inicio' },
];
