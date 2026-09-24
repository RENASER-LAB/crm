import { Component, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { SwUpdate, type VersionReadyEvent } from '@angular/service-worker';
import { ActivatedRouteSnapshot, NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { Sesion } from './core/auth/sesion';
import { AtencionPendiente } from './core/conversaciones/atencion-pendiente';
import { EventosStore } from './core/eventos/eventos-store';
import { SettingsStore } from './core/settings/settings-store';
import { AparienciaStore } from './core/apariencia/apariencia';
import { AJUSTES, SECCIONES, migasDe } from './core/navegacion/navegacion';
import { Icono } from './shared/icono';
import { MenuMovil } from './shared/menu-movil';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, Icono, MenuMovil],
  templateUrl: './app.html',
  styleUrl: './app.scss',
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
      })),
    ),
    { initialValue: null },
  );

  /** true cuando la ruta activa pide pantalla completa, o todavía no se sabe. */
  protected readonly fullscreen = computed(() => this.navegacion()?.fullscreen ?? true);
  protected readonly url = computed(() => this.navegacion()?.url ?? '');

  // ---- navegación agrupada
  protected readonly apariencia = inject(AparienciaStore);
  protected readonly secciones = SECCIONES;
  protected readonly ajustes = AJUSTES;
  protected readonly migas = computed(() => migasDe(this.url()));
  protected readonly colapsado = computed(() => this.apariencia.apariencia().lateralColapsado);

  private readonly aplicarApariencia = effect(() => {
    const nav = this.navegacion();
    // Antes de la primera navegación manda lo que puso el script de index.html.
    if (nav) this.apariencia.aplicar(!nav.fullscreen);
  });

  protected alternarLateral(): void {
    this.apariencia.actualizar({ lateralColapsado: !this.colapsado() });
  }


  protected elegirEvento(id: string): void {
    this.settings.eventoId.set(id || null);
  }

  private deepest(r: ActivatedRouteSnapshot): ActivatedRouteSnapshot {
    return r.firstChild ? this.deepest(r.firstChild) : r;
  }
}
