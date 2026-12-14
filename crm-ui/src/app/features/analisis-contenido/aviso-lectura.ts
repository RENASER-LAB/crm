import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { EstadoLectura, Red } from '../../core/analisis-contenido/modelos';
import { fechaHoraLima } from '../../core/redes/formato';

const NOMBRE_RED: Record<Red, string> = { INSTAGRAM: 'Instagram', FACEBOOK: 'Facebook' };

/**
 * Lo que la pantalla dice de la última lectura de Meta (FR-008, FR-009): si hay una en curso y, si una cuenta falló, cuál y
 * por qué, con la fecha de la última lectura buena de esa cuenta. Los datos que se ven son siempre los de la última lectura
 * completa: una lectura a medias no los reemplaza.
 */
@Component({
  selector: 'app-aviso-lectura',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (lectura().enCurso) {
      <p class="aviso" data-tono="info" role="status">
        Estamos leyendo tus cuentas en Meta. Cuando termine, las cifras se actualizan solas.
      </p>
    }
    @if (lectura().problema; as p) {
      <div class="aviso" data-tono="aviso" role="alert">
        <p class="titulo">No se pudo leer Meta en el último intento.</p>
        <p class="texto">{{ conPunto(p) }}{{ lectura().ultimaCompleta ? ' Mientras tanto verás lo último que se leyó bien.' : '' }}</p>
      </div>
    }
    @if (lectura().avisoClave; as a) {
      <p class="aviso" data-tono="aviso" role="status">{{ conPunto(a) }}</p>
    }
    @if (fallos().length) {
      <div class="aviso" data-tono="aviso" role="alert">
        <p class="titulo">
          {{ fallos().length === 1 ? 'No se pudo leer una cuenta.' : 'No se pudieron leer ' + fallos().length + ' cuentas.' }}
          Mientras tanto verás lo último que se leyó bien.
        </p>
        <ul>
          @for (f of fallos(); track f.red + f.cuentaId) {
            <li>
              <strong>{{ f.nombre }}</strong> ({{ nombreRed(f.red) }}): {{ conPunto(f.motivo) }}
              {{ f.ultimaBuena ? 'Última lectura buena: ' + hora(f.ultimaBuena) : 'Todavía no hay una lectura buena de esta cuenta.' }}
            </li>
          }
        </ul>
      </div>
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--e-3);
    }
    :host:empty {
      display: none;
    }
    .aviso {
      margin: 0;
      padding: var(--e-3) var(--e-4);
      border-radius: var(--r-md);
      border: 1px solid currentColor;
      font-size: var(--fs-sm);
    }
    .aviso[data-tono='info'] {
      background: var(--info-fondo);
      color: var(--info-texto);
    }
    .aviso[data-tono='aviso'] {
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
    }
    .titulo {
      margin: 0 0 var(--e-2);
      font-weight: 600;
    }
    .texto {
      margin: 0;
    }
    ul {
      margin: 0;
      padding-left: var(--e-5);
      display: grid;
      gap: var(--e-1);
    }
  `,
})
export class AvisoLectura {
  readonly lectura = input.required<EstadoLectura>();
  /** En el detalle de una cuenta solo importan los fallos de esa cuenta. */
  readonly solo = input<{ red: Red; cuentaId: string } | null>(null);

  protected readonly fallos = computed(() => {
    const s = this.solo();
    const todos = this.lectura().fallos;
    return s ? todos.filter((f) => f.red === s.red && f.cuentaId === s.cuentaId) : todos;
  });

  protected nombreRed(red: Red): string {
    return NOMBRE_RED[red];
  }
  /** El motivo llega como frase; si ya trae punto final no se le pone otro. */
  protected conPunto(texto: string): string {
    const t = texto.trim();
    return /[.!?]$/.test(t) ? t : `${t}.`;
  }
  protected hora(instante: string): string {
    return fechaHoraLima(instante);
  }
}
