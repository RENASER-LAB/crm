import { Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { SwUpdate, type VersionReadyEvent } from '@angular/service-worker';
import { ActivatedRouteSnapshot, NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { Sesion } from './core/auth/sesion';
import { AtencionPendiente } from './core/conversaciones/atencion-pendiente';
import { EventosStore } from './core/eventos/eventos-store';
import { SettingsStore } from './core/settings/settings-store';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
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
  protected readonly eventos = this.eventosStore.eventos;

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

  /** true cuando la ruta activa pide pantalla completa (escáner). */
  protected readonly fullscreen = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map(() => this.deepest(this.router.routerState.snapshot.root).data['fullscreen'] === true),
    ),
    { initialValue: false },
  );

  protected elegirEvento(id: string): void {
    this.settings.eventoId.set(id || null);
  }

  private deepest(r: ActivatedRouteSnapshot): ActivatedRouteSnapshot {
    return r.firstChild ? this.deepest(r.firstChild) : r;
  }
}
