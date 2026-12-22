import { Component, DestroyRef, ElementRef, computed, effect, inject, resource, signal, untracked, viewChild } from '@angular/core';
import { CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { SwUpdate, type VersionReadyEvent } from '@angular/service-worker';
import { ActivatedRouteSnapshot, NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { Sesion } from './core/auth/sesion';
import { AtencionPendiente } from './core/conversaciones/atencion-pendiente';
import { InformesNuevos } from './core/coach/informes-nuevos';
import { CapturasPendientes } from './core/pagos/capturas-pendientes';
import { BandejaApi } from './core/conversaciones/bandeja-api';
import { calcularAvisos, demorada, duracionEspera, minutosEsperando } from './features/conversations/avisos';
import { MenuCrm } from './features/conversations/menu-crm';
import { telefonoLegible } from './features/conversations/presentacion';
import { EventosStore } from './core/eventos/eventos-store';
import { SettingsStore } from './core/settings/settings-store';
import { AparienciaStore } from './core/apariencia/apariencia';
import { AJUSTES, ItemNav, PROXIMAMENTE, esItemActivo, migasDe, seccionesVisibles } from './core/navegacion/navegacion';
import { AnalisisHabilitado } from './core/analisis-contenido/analisis-habilitado';
import { EstadoCanal, PanelApi, etiquetaEstadoCanal } from './core/panel/panel.service';
import { CANALES, ORDEN_CANALES, type Canal } from './shared/canales';
import { Icono } from './shared/icono';
import { MenuMovil } from './shared/menu-movil';
import { haceCuanto } from './shared/numeros';
import { Avatar } from './shared/ui/avatar';
import { Contador } from './shared/ui/contador';
import { Proximamente } from './shared/ui/proximamente';

/** Lo que la campana enseña de cada conversación que espera a una persona (bot nuevo, spec 011). */
export interface Aviso {
  id: string;
  nombre: string;
  /** Para abrirla directo en «Bandeja»: el bot la busca por su teléfono. */
  telefono: string;
  detalle: string;
  demorada: boolean;
}

/** Cada cuánto se vuelve a mirar si el bot está pausado. El CRM lo guarda 30 s. */
export const SONDEO_ESTADO_BOT_MS = 60_000;
/** El informe llega una vez por semana: preguntar cada 5 minutos sobra. */
const SONDEO_INFORMES_MS = 300_000;

export const TEXTO_BUSCADOR = 'Buscar por nombre, teléfono, correo…';

@Component({
  selector: 'app-root',
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    CdkMenu,
    CdkMenuItem,
    CdkMenuTrigger,
    Icono,
    MenuMovil,
    Avatar,
    Contador,
    Proximamente,
  ],
  templateUrl: './app.html',
  styleUrl: './app.scss',
  host: { '(document:keydown)': 'atajo($event)' },
})
export class App {
  private readonly router = inject(Router);
  private readonly settings = inject(SettingsStore);
  private readonly eventosStore = inject(EventosStore);

  protected readonly sesion = inject(Sesion);
  /** Conversaciones que esperan a una persona: el globo rojo de la barra y el «(N)» de la pestaña. */
  protected readonly atencion = inject(AtencionPendiente);
  /** Capturas de pago por validar: el globo de «Pagos por validar». */
  protected readonly capturas = inject(CapturasPendientes);
  /** Informes del coach sin abrir (spec 043, A-08): la insignia de «Informe semanal». */
  protected readonly informesNuevos = inject(InformesNuevos);
  /** La lista del selector. Si /api/eventos falla, el selector queda solo con «Todos los eventos». */
  protected readonly eventos = computed(() =>
    this.eventosStore.eventos.hasValue() ? this.eventosStore.eventos.value() : [],
  );

  /**
   * Hay una versión nueva descargada. El service worker sirve la vieja hasta recargar, y sin
   * aviso nadie se entera: tras un despliegue la gente seguía viendo pantallas que ya no
   * existían. No se recarga solo a propósito: se perdería un formulario a medio llenar o se
   * cortaría el escáner en la puerta.
   */
  protected readonly versionNueva = signal(false);

  constructor() {
    this.atencion.iniciar();
    this.capturas.iniciar();
    void this.informesNuevos.consultar();
    effect(() => {
      if (this.sesion.activa()) untracked(() => void this.analisis.consultar());
    });
    const relojInformes = setInterval(() => void this.informesNuevos.consultar(), SONDEO_INFORMES_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(relojInformes));
    const reloj = setInterval(() => this.estadoBot.reload(), SONDEO_ESTADO_BOT_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(reloj));

    const actualizaciones = inject(SwUpdate, { optional: true });
    if (actualizaciones?.isEnabled) {
      actualizaciones.versionUpdates
        .pipe(
          filter((e): e is VersionReadyEvent => e.type === 'VERSION_READY'),
          takeUntilDestroyed(),
        )
        .subscribe(() => this.versionNueva.set(true));
    }
  }

  protected actualizar(): void {
    document.location.reload();
  }
  protected readonly eventoId = this.settings.eventoId;

  /**
   * La última navegación terminada: su URL y si pide pantalla completa (escáner, pase, entrada,
   * legales, login). `null` hasta la primera: así la barra lateral no asoma un instante encima
   * de una página pública.
   */
  private readonly navegacion = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => ({
        url: e.urlAfterRedirects,
        fullscreen: this.deepest(this.router.routerState.snapshot.root).data['fullscreen'] === true,
        plano: this.deepest(this.router.routerState.snapshot.root).data['plano'] === true,
        inmersivo: this.deepest(this.router.routerState.snapshot.root).data['inmersivo'] === true,
      })),
    ),
    { initialValue: null },
  );

  /** true cuando la ruta activa pide pantalla completa, o todavía no se sabe. */
  protected readonly fullscreen = computed(() => this.navegacion()?.fullscreen ?? true);
  protected readonly url = computed(() => this.navegacion()?.url ?? '');
  /** La pantalla ocupa todo el área de contenido, sin márgenes (el generador de landings). */
  protected readonly plano = computed(() => this.navegacion()?.plano ?? false);
  /** La pantalla se queda con todo: sin barras y con el menú guardado, que se abre encima cuando se pide (Conversaciones). */
  protected readonly inmersivo = computed(() => this.navegacion()?.inmersivo ?? false);
  protected readonly menuCrm = inject(MenuCrm);
  private readonly lateral = viewChild<ElementRef<HTMLElement>>('lateral');
  private readonly alAbrirMenu = effect(() => {
    if (!this.menuCrm.abierto()) return;
    // Cuando ya se puede enfocar: cerrado, el menú está inerte.
    setTimeout(() => this.lateral()?.nativeElement.querySelector<HTMLElement>('.menu a')?.focus({ preventScroll: true }));
  });

  /** Elegir una sección cierra el menú, también si es la que ya está abierta. */
  protected alPulsarMenu(e: Event): void {
    if ((e.target as HTMLElement).closest('a')) this.menuCrm.cerrar();
  }

  // ---- navegación agrupada
  protected readonly apariencia = inject(AparienciaStore);
  /** «Análisis de contenido» (spec 050) solo aparece si el servidor lo tiene encendido. */
  private readonly analisis = inject(AnalisisHabilitado);
  protected readonly secciones = computed(() => seccionesVisibles({ analisisContenido: this.analisis.habilitado() }));
  protected readonly proximamente = PROXIMAMENTE;
  protected readonly ajustes = AJUSTES;
  protected readonly migas = computed(() => migasDe(this.url()));

  /** Marca el item de la ruta abierta, sus subrutas y sus rutas alternas (los eventos viven bajo «Marcas»). */
  protected esActivo(item: ItemNav): boolean {
    return esItemActivo(this.url(), item);
  }
  protected readonly colapsado = computed(() => !this.inmersivo() && this.apariencia.apariencia().lateralColapsado);

  private readonly aplicarApariencia = effect(() => {
    const nav = this.navegacion();
    // Antes de la primera navegación manda lo que puso el script de index.html.
    if (nav) this.apariencia.aplicar(!nav.fullscreen);
  });

  // ---- «Canales conectados» (FR-005)
  private readonly panel = inject(PanelApi);

  /**
   * Se pregunta solo con la sesión abierta y el lateral a la vista: una pantalla pública o el
   * escáner no tienen por qué llamar a la API de administración.
   */
  private readonly estadoCanales = resource({
    params: () => (this.sesion.activa() && !this.fullscreen() ? true : undefined),
    loader: () => this.panel.canales(),
  });

  /**
   * El bot nuevo (spec 011): si está pausado, WhatsApp lo dice en «Canales conectados». Mismas
   * condiciones que los canales; si el bot no contesta, no se inventa nada.
   */
  private readonly bandeja = inject(BandejaApi);
  private readonly estadoBot = resource({
    params: () => (this.sesion.activa() && !this.fullscreen() ? true : undefined),
    loader: () => this.bandeja.estado(),
  });

  /**
   * Los cinco, en su orden. Los que no son WhatsApp son «Próximamente» siempre (FR-004), llegue
   * o no la respuesta. WhatsApp sin respuesta queda «Sin comprobar»: no se da por conectado. Con el
   * bot pausado, WhatsApp dice «Bot pausado»: los mensajes llegan, pero nadie automático contesta.
   */
  protected readonly canales = computed(() => {
    const r = this.estadoCanales;
    const estados = new Map<Canal, EstadoCanal>(r.hasValue() ? r.value().canales.map((c) => [c.canal, c.estado]) : []);
    const botPausado = this.estadoBot.hasValue() && this.estadoBot.value().botPausado === true;
    return ORDEN_CANALES.map((canal) => {
      const estado = estados.get(canal) ?? (canal === 'WHATSAPP' ? null : 'PROXIMAMENTE');
      const pausado = canal === 'WHATSAPP' && botPausado;
      return {
        canal,
        estado,
        ...CANALES[canal],
        bot: pausado ? 'pausado' : null,
        texto: pausado ? 'Bot pausado' : estado ? etiquetaEstadoCanal(estado) : 'Sin comprobar',
      };
    });
  });

  protected alternarLateral(): void {
    this.apariencia.actualizar({ lateralColapsado: !this.colapsado() });
  }


  // ---- Barra superior (T013)
  protected readonly textoBuscador = TEXTO_BUSCADOR;

  /** Quien opera, como lo puso en Ajustes. Vacío si todavía no lo puso: no se inventa un nombre. */
  protected readonly nombreUsuario = computed(() => this.settings.staffUsuario().trim());

  /**
   * Buscador provisional: con Enter lleva a Contactos filtrando por lo escrito. La búsqueda
   * global, con resultados al vuelo, llega en la historia 4 (T037 a T039).
   */
  protected buscar(evento: Event, campo: HTMLInputElement): void {
    evento.preventDefault();
    const q = campo.value.trim();
    if (!q) return;
    void this.router.navigate(['/contactos'], { queryParams: { q } });
    campo.blur();
  }

  /** Ctrl+K (o ⌘K) lleva al buscador desde cualquier parte de la consola. */
  protected atajo(e: KeyboardEvent): void {
    if (!(e.ctrlKey || e.metaKey) || e.key.toLowerCase() !== 'k') return;
    const campo = document.getElementById('buscador') as HTMLInputElement | null;
    if (!campo) return;
    e.preventDefault();
    campo.focus();
    campo.select();
  }

  /** El reloj de la campana (demoras y horario): se pone en hora al abrirla. */
  protected readonly ahora = signal(Date.now());

  /**
   * Lo que lista la campana: las que esperan a una persona según el bot nuevo, las más recientes.
   * Las trae el mismo sondeo del contador (`/api/bandeja/pendientes`, cada 5 s): al abrirla se ven
   * al instante, sin otra espera.
   */
  protected readonly avisos = computed<Aviso[]>(() => {
    const ahora = this.ahora();
    return this.atencion.items().map((c) => {
      const minutos = minutosEsperando(c, ahora);
      const tarde = demorada(c, ahora);
      return {
        id: c.conversation_id,
        nombre: c.contacto?.nombre?.trim() || telefonoLegible(c.interlocutor),
        telefono: c.interlocutor,
        demorada: tarde,
        detalle: tarde ? `Espera hace ${duracionEspera(minutos)}` : `Pidió una persona · ${haceCuanto(c.last_activity, new Date(ahora))}`,
      };
    });
  });

  /** Debajo del título de la campana: demoradas, fuera de horario y si el bot no contesta. */
  protected readonly franjaCampana = computed(() => {
    const avisos = calcularAvisos(this.atencion.items(), this.ahora(), { total: this.atencion.total() });
    const partes: string[] = [];
    if (avisos.demoradas) partes.push(`${avisos.demoradas} con más de 15 min esperando`);
    if (!avisos.enHorario) partes.push('Fuera del horario de atención (08:00–20:00, hora de Lima)');
    if (this.atencion.sinConexion()) partes.push('Sin conexión con el bot: puede no estar al día');
    return partes.join(' · ');
  });

  /** Cuántas esperan además de las que se listan, en una frase; nada si se ven todas. */
  protected readonly textoMasAvisos = computed(() => {
    const total = this.atencion.total();
    const mas = total - this.avisos().length;
    if (mas <= 0) return null;
    return total > 99 ? 'Y muchas más en Conversaciones.' : `Y ${mas} más en Conversaciones.`;
  });

  /** Al abrir la campana se pregunta otra vez, sin esperar al siguiente turno. */
  protected abrirCampana(): void {
    this.ahora.set(Date.now());
    void this.atencion.consultar();
  }

  protected elegirEvento(id: string): void {
    this.settings.eventoId.set(id || null);
  }

  private deepest(r: ActivatedRouteSnapshot): ActivatedRouteSnapshot {
    return r.firstChild ? this.deepest(r.firstChild) : r;
  }
}
