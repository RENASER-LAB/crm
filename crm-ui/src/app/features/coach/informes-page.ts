import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { Component, inject, resource, signal } from '@angular/core';
import { Cambio, CoachApi, Informe, leerErrorCoach } from '../../core/coach/coach-api';
import { InformesNuevos } from '../../core/coach/informes-nuevos';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { CambioCard } from './cambio-card';

/**
 * `/coach`: el informe del lunes con tres cambios que se aprueban o se descartan (spec 043, FR-21). Lo nuevo se marca leído
 * al abrirlo y apaga la insignia del menú. Las semanas anteriores quedan plegadas: ahí también se puede revertir.
 */
@Component({
  selector: 'app-informes-page',
  imports: [DatePipe, NgTemplateOutlet, CambioCard, EstadoVacio],
  template: `
    <header class="page-head"><h1>Informe semanal</h1><p class="muted">Tres cambios para revisar cada lunes. Aprobar uno lo aplica; se puede revertir.</p></header>
    @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
    @if (lista.error() && !lista.hasValue()) {
      <div class="card fila"><p role="alert">No pudimos cargar los informes.</p><button type="button" (click)="lista.reload()">Reintentar</button></div>
    } @else if (!lista.hasValue()) {
      <p class="card vacio" role="status">Cargando los informes…</p>
    } @else {
      @for (i of informes(); track i.id; let primero = $first) {
        @if (primero) {
          <ng-container [ngTemplateOutlet]="cuerpo" [ngTemplateOutletContext]="{ $implicit: i }" />
        } @else {
          <details data-anterior class="card anterior">
            <summary>{{ i.marcaNombre }} · semana del {{ i.semana | date: 'd MMM' }}</summary>
            <ng-container [ngTemplateOutlet]="cuerpo" [ngTemplateOutletContext]="{ $implicit: i }" />
          </details>
        }
      } @empty {
        <app-estado-vacio titulo="Todavía no hay informes" texto="El primero llega el lunes a las 7:00, cuando la marca tenga el informe encendido." />
      }
    }
    <ng-template #cuerpo let-i>
      <section class="informe" [attr.data-informe]="i.id">
        <h2>{{ i.marcaNombre }} <small class="muted">· semana del {{ i.semana | date: 'd MMM' }}</small></h2>
        <p>{{ i.resumen }}</p>
        @for (c of i.cambios; track c.id) {
          <app-cambio-card [cambio]="c" (cambiado)="poner(i, $event)" (desactualizado)="recargar()" />
        } @empty {
          <p class="card sin">Sin cambios esta semana{{ i.estado === 'SIN_MODELO' ? ': el modelo no estaba disponible, solo van las cifras.' : '.' }}</p>
        }
        <div><button type="button" (click)="regenerar(i)" [disabled]="ocupado()">Pedir otro informe</button></div>
      </section>
    </ng-template>
  `,
  styles: `
    :host { display: grid; gap: var(--e-3); }
    h1, h2, p { margin: 0; }
    h2 { font-size: 1.05rem; }
    .informe { display: grid; gap: var(--e-3); }
    .sin, .fila { padding: var(--e-4); }
    .fila { display: flex; gap: var(--e-2); align-items: center; }
    .anterior { padding: var(--e-3); }
    .anterior summary { cursor: pointer; font-weight: 550; }
    .error { color: var(--peligro); }
  `,
})
export class InformesPage {
  private readonly api = inject(CoachApi);
  private readonly nuevos = inject(InformesNuevos);

  protected readonly informes = signal<Informe[]>([]);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly lista = resource({
    loader: async () => {
      const l = await this.api.informes();
      this.informes.set(l);
      void this.marcarLeidos(l);
      return l;
    },
  });

  /** Abrir el detalle lo marca leído en el CRM; después se refresca la insignia del menú. */
  private async marcarLeidos(l: Informe[]): Promise<void> {
    const nuevos = l.filter((i) => i.nuevo);
    if (!nuevos.length) return;
    await Promise.allSettled(nuevos.map((i) => this.api.informe(i.id)));
    await this.nuevos.consultar();
  }

  protected poner(informe: Informe, cambio: Cambio): void {
    this.informes.update((l) => l.map((i) => (i.id === informe.id ? { ...i, cambios: i.cambios.map((c) => (c.id === cambio.id ? cambio : c)) } : i)));
  }

  protected recargar(): void {
    this.lista.reload();
  }

  protected async regenerar(informe: Informe): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const nuevo = await this.api.regenerar(informe.id);
      this.informes.update((l) => l.map((i) => (i.id === informe.id ? nuevo : i)));
    } catch (e) {
      this.error.set(leerErrorCoach(e).message);
    } finally {
      this.ocupado.set(false);
    }
  }
}
