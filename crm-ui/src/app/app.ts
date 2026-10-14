import { Component, computed, effect, inject, resource, signal } from '@angular/core';
import { CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { HttpClient } from '@angular/common/http';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { SwUpdate, type VersionReadyEvent } from '@angular/service-worker';
import { ActivatedRouteSnapshot, NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, firstValueFrom, map } from 'rxjs';
import { Sesion } from './core/auth/sesion';
import { AtencionPendiente } from './core/conversaciones/atencion-pendiente';
import { EventosStore } from './core/eventos/eventos-store';
import { SettingsStore } from './core/settings/settings-store';
import { AparienciaStore } from './core/apariencia/apariencia';
import { AJUSTES, PROXIMAMENTE, SECCIONES, migasDe } from './core/navegacion/navegacion';
import { EstadoCanal, PanelApi, etiquetaEstadoCanal } from './core/panel/panel.service';
import { CANALES, ORDEN_CANALES, type Canal } from './shared/canales';
import { Icono } from './shared/icono';
import { MenuMovil } from './shared/menu-movil';
import { haceCuanto } from './shared/numeros';
import { Avatar } from './shared/ui/avatar';
import { Contador } from './shared/ui/contador';
import { Proximamente } from './shared/ui/proximamente';

/** Lo que la campana enseña de cada conversación que espera a una persona. */
export interface Aviso {
  id: string;
  nombre: string | null;
  telefono: string;
  atencion: 'RESPONDER' | 'PASADO_AL_EQUIPO' | null;
  ultimaActividad: string | null;
}

/** Las que lista la campana: las mismas que cuenta el globo, las diez más recientes. */
export const URL_AVISOS = '/api/conversaciones?pendientes=true&size=10';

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
      })),
    ),
    { initialValue: null },
  );

  /** true cuando la ruta activa pide pantalla completa, o todavía no se sabe. */
  protected readonly fullscreen = computed(() => this.navegacion()?.fullscreen ?? true);
  protected readonly url = computed(() => this.navegacion()?.url ?? '');
  /** La pantalla ocupa todo el área de contenido, sin márgenes (el generador de landings). */
  protected readonly plano = computed(() => this.navegacion()?.plano ?? false);

  // ---- navegación agrupada
  protected readonly apariencia = inject(AparienciaStore);
  protected readonly secciones = SECCIONES;
  protected readonly proximamente = PROXIMAMENTE;
  protected readonly ajustes = AJUSTES;
  protected readonly migas = computed(() => migasDe(this.url()));
  protected readonly colapsado = computed(() => this.apariencia.apariencia().lateralColapsado);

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
   * Los cinco, en su orden. Los que no son WhatsApp son «Próximamente» siempre (FR-004), llegue
   * o no la respuesta. WhatsApp sin respuesta queda «Sin comprobar»: no se da por conectado.
   */
  protected readonly canales = computed(() => {
    const r = this.estadoCanales;
    const estados = new Map<Canal, EstadoCanal>(r.hasValue() ? r.value().canales.map((c) => [c.canal, c.estado]) : []);
    return ORDEN_CANALES.map((canal) => {
      const estado = estados.get(canal) ?? (canal === 'WHATSAPP' ? null : 'PROXIMAMENTE');
      return {
        canal,
        estado,
        ...CANALES[canal],
        texto: estado ? etiquetaEstadoCanal(estado) : 'Sin comprobar',
      };
    });
  });

  protected alternarLateral(): void {
    this.apariencia.actualizar({ lateralColapsado: !this.colapsado() });
  }


  // ---- Barra superior (T013)
  private readonly http = inject(HttpClient);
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

  /** Lo que lista la campana. Se pide al abrirla: el número ya lo trae el sondeo de siempre. */
  protected readonly avisos = signal<{ estado: 'cargando' | 'listo' | 'error'; items: Aviso[] }>({
    estado: 'cargando',
    items: [],
  });

  protected async cargarAvisos(): Promise<void> {
    this.avisos.update((a) => ({ ...a, estado: 'cargando' }));
    try {
      const r = await firstValueFrom(this.http.get<{ items?: Aviso[] }>(URL_AVISOS));
      this.avisos.set({ estado: 'listo', items: r?.items ?? [] });
    } catch {
      this.avisos.set({ estado: 'error', items: [] });
    }
  }

  protected motivo(a: Aviso): string {
    return a.atencion === 'PASADO_AL_EQUIPO' ? 'Pidió una persona' : 'Espera respuesta';
  }

  protected hace(a: Aviso): string {
    return haceCuanto(a.ultimaActividad);
  }

  protected elegirEvento(id: string): void {
    this.settings.eventoId.set(id || null);
  }

  private deepest(r: ActivatedRouteSnapshot): ActivatedRouteSnapshot {
    return r.firstChild ? this.deepest(r.firstChild) : r;
  }
}
