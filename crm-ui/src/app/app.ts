import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRouteSnapshot, NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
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

  protected readonly eventos = this.eventosStore.eventos;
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
