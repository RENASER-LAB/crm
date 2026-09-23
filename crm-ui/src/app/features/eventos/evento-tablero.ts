import { Component, computed, inject, resource } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import {
  ColumnaTablero,
  EstadoAsistente,
  GestionEventos,
  Tablero,
  duracionLegible,
} from '../../core/eventos/gestion-eventos';
import { formatoFechaHora } from '../../shared/fechas';

/**
 * `/eventos/:id/tablero`: en qué va cada persona y cómo va la secuencia de mensajes.
 *
 * **Sin arrastrar tarjetas, a propósito.** Mover a alguien de columna es una transición de estado
 * auditada —y `BAJA` es irreversible—; hacerlo con un gesto accidental sería peor que no poder
 * hacerlo. Los cambios de estado se hacen desde la ficha de la persona.
 */

/** El recorrido normal, en orden. Lo demás son salidas del recorrido. */
export const RECORRIDO: readonly EstadoAsistente[] = ['REGISTRADO', 'CONFIRMADO', 'ASISTIO', 'RESPONDIO'];
export const SALIDAS: readonly EstadoAsistente[] = ['CANCELADO', 'NO_SHOW', 'BAJA'];

/** Separa las columnas en recorrido y salidas, respetando el orden de cada grupo. */
export function repartir(columnas: ColumnaTablero[]): { recorrido: ColumnaTablero[]; salidas: ColumnaTablero[] } {
  const por = (orden: readonly EstadoAsistente[]) =>
    orden.map((e) => columnas.find((c) => c.estado === e)).filter((c): c is ColumnaTablero => !!c);
  return { recorrido: por(RECORRIDO), salidas: por(SALIDAS) };
}

/** «24 h antes», «al registrarse», «2 h después». */
export function momentoDe(offsetMin: number): string {
  if (offsetMin === 0) return 'al registrarse';
  return offsetMin < 0 ? `${duracionLegible(offsetMin)} antes` : `${duracionLegible(offsetMin)} después`;
}

@Component({
  selector: 'app-evento-tablero',
  imports: [RouterLink, NgTemplateOutlet],
  template: `
    <header class="page-head">
      <a class="volver" [routerLink]="['/eventos', id]">‹ Evento</a>
      <h1>Tablero</h1>
      <div class="acciones">
        <button type="button" (click)="tablero.reload()" [disabled]="tablero.isLoading()">
          {{ tablero.isLoading() ? 'Actualizando…' : 'Actualizar' }}
        </button>
      </div>
    </header>

    @if (tablero.error()) {
      <p class="card vacio error">No se pudo cargar el tablero.</p>
    } @else if (tablero.value(); as t) {
      <section class="card secuencia" aria-label="Secuencia de mensajes">
        <h2>Secuencia de mensajes</h2>
        <ol>
          @for (p of t.secuencia; track p.plantilla + p.offsetMin) {
            <li>
              <span class="paso">
                <b>{{ p.etiqueta }}</b>
                <span class="muted">{{ momento(p.offsetMin) }}</span>
              </span>
              <span class="cifras num">
                <span title="Enviados"><i class="ok"></i>{{ p.enviados }} enviados</span>
                <span title="Pendientes"><i></i>{{ p.pendientes }} pendientes</span>
                @if (p.fallidos > 0) { <span class="malo"><i class="mal"></i>{{ p.fallidos }} fallidos</span> }
                @if (p.suprimidos > 0) { <span title="Frenados por consentimiento, tope diario o ventana"><i class="warn"></i>{{ p.suprimidos }} suprimidos</span> }
                @if (p.cancelados > 0) { <span class="muted">{{ p.cancelados }} cancelados</span> }
              </span>
              <span class="barra" [attr.aria-hidden]="true">
                <span class="ok" [style.flex-grow]="p.enviados"></span>
                <span class="pend" [style.flex-grow]="p.pendientes"></span>
                <span class="mal" [style.flex-grow]="p.fallidos + p.suprimidos"></span>
              </span>
            </li>
          } @empty {
            <li class="muted">Todavía no hay envíos programados.</li>
          }
        </ol>
      </section>

      <p class="muted nota">Solo lectura: los cambios de estado se hacen desde la ficha de cada persona.</p>

      <div class="kanban">
        @for (c of columnas().recorrido; track c.estado) {
          <ng-container *ngTemplateOutlet="columna; context: { $implicit: c }" />
        }
      </div>

      @if (columnas().salidas.length > 0) {
        <h2 class="salidas">Fuera del recorrido</h2>
        <div class="kanban">
          @for (c of columnas().salidas; track c.estado) {
            <ng-container *ngTemplateOutlet="columna; context: { $implicit: c }" />
          }
        </div>
      }
    } @else {
      <p class="card vacio">Cargando el tablero…</p>
    }

    <ng-template #columna let-c>
      <section class="columna" [attr.aria-label]="c.etiqueta">
        <header>
          <span class="badge" [attr.data-estado]="c.estado">{{ c.etiqueta }}</span>
          <span class="num muted">{{ c.personas.length }}</span>
        </header>
        <ul>
          @for (p of c.personas; track p.id) {
            <li>
              <a class="tarjeta" [routerLink]="['/asistentes', p.id]">
                <span class="nombre">{{ p.nombre }}</span>
                <span class="num muted">{{ p.telefono }}</span>
                @if (p.ultimoMensaje; as m) {
                  <span class="mensaje">
                    {{ m.direccion === 'SALIENTE' ? '↪ ' : '' }}{{ m.texto ?? '—' }}
                    <small class="muted">{{ fechaHora(m.cuando) }}{{ m.estado ? ' · ' + m.estado : '' }}</small>
                  </span>
                }
                @if (p.proximoEnvio; as e) {
                  <span class="proximo">Próximo: {{ e.etiqueta }} · {{ fechaHora(e.cuando) }}</span>
                }
              </a>
            </li>
          } @empty {
            <li class="muted vacia">Nadie aquí.</li>
          }
        </ul>
      </section>
    </ng-template>
  `,
  styles: `
    :host { display: block; }
    .volver { color: var(--texto-sec); text-decoration: none; width: 100%; font-size: 0.875rem; }
    .volver:hover { color: var(--texto); }
    h2 { font-size: 1rem; margin: 0 0 var(--e-3); }
    .nota { font-size: 0.875rem; margin: var(--e-3) 0; }
    .salidas { margin-top: var(--e-5); }

    .secuencia { padding: var(--e-4); }
    .secuencia ol { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-3); }
    .secuencia li { display: grid; gap: var(--e-1); grid-template-columns: minmax(12rem, 1fr) 2fr; align-items: center; }
    .paso { display: flex; flex-direction: column; }
    .cifras { display: flex; flex-wrap: wrap; gap: var(--e-3); font-size: 0.8125rem; color: var(--texto-sec); }
    .cifras i { display: inline-block; width: 8px; height: 8px; border-radius: var(--r-full); background: var(--c-300); margin-right: 0.3rem; }
    .cifras i.ok { background: #15803d; }
    .cifras i.mal { background: #b42318; }
    .cifras i.warn { background: #f59e0b; }
    .cifras .malo { color: #9b2d21; }
    .barra { grid-column: 1 / -1; display: flex; height: 4px; border-radius: var(--r-full); overflow: hidden; background: var(--c-100); }
    .barra .ok { background: #15803d; }
    .barra .pend { background: var(--c-300); }
    .barra .mal { background: #b42318; }

    .kanban {
      display: grid;
      gap: var(--e-3);
      grid-auto-flow: column;
      grid-auto-columns: minmax(15rem, 1fr);
      overflow-x: auto;
      padding-bottom: var(--e-2);
    }
    .columna {
      background: var(--c-100);
      border-radius: var(--r-md);
      padding: var(--e-2);
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      min-height: 8rem;
    }
    .columna header { display: flex; justify-content: space-between; align-items: center; padding: var(--e-1); }
    .columna ul { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .vacia { padding: var(--e-2); font-size: 0.875rem; }
    .tarjeta {
      display: flex;
      flex-direction: column;
      gap: 0.2rem;
      padding: var(--e-3);
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-sm);
      color: inherit;
      text-decoration: none;
      font-size: 0.875rem;
    }
    .tarjeta:hover { border-color: var(--c-400); }
    .nombre { font-weight: 600; }
    .mensaje { display: flex; flex-direction: column; overflow-wrap: anywhere; }
    .proximo { color: #1d4a8f; font-size: 0.8125rem; }

    @media (max-width: 40rem) {
      .secuencia li { grid-template-columns: 1fr; }
    }
  `,
})
export class EventoTablero {
  private readonly gestion = inject(GestionEventos);
  protected readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';

  protected readonly tablero = resource<Tablero, unknown>({
    loader: () => this.gestion.tablero(this.id),
  });

  protected readonly columnas = computed(() => repartir(this.tablero.value()?.columnas ?? []));

  protected momento(offsetMin: number): string {
    return momentoDe(offsetMin);
  }

  protected fechaHora(iso: string): string {
    return formatoFechaHora(iso);
  }
}
