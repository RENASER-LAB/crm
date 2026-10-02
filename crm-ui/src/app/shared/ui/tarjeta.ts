import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

/**
 * Tarjeta del rediseño (specs/004): fondo blanco, radio de 14 px y sombra mínima, con su título,
 * un «Ver todo» opcional y sus propios estados de carga y de error. Cada bloque de Inicio carga y
 * falla por su lado: si un endpoint no responde, avisa en su sitio y el resto se sigue viendo.
 *
 * Lo de arriba a la derecha (un selector de periodo, por ejemplo) entra con `[acciones]`, y el
 * cuerpo con el contenido normal.
 */

export type EstadoTarjeta = 'listo' | 'cargando' | 'error';

let siguiente = 0;

@Component({
  selector: 'app-tarjeta',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <section class="tarjeta" [attr.aria-labelledby]="idTitulo" [attr.aria-busy]="estado() === 'cargando'">
      <header>
        @if (nivelTitulo() === 3) {
          <h3 [id]="idTitulo">{{ titulo() }}</h3>
        } @else {
          <h2 [id]="idTitulo">{{ titulo() }}</h2>
        }
        <div class="acciones">
          <ng-content select="[acciones]" />
          @if (verTodo(); as ruta) {
            <a [routerLink]="ruta" class="ver-todo">{{ verTodoTexto() }}</a>
          }
        </div>
      </header>
      @switch (estado()) {
        @case ('cargando') {
          <div class="carga" aria-hidden="true">
            <span class="esqueleto"></span>
            <span class="esqueleto"></span>
            <span class="esqueleto corto"></span>
          </div>
          <span class="sr-only">Cargando {{ titulo() }}…</span>
        }
        @case ('error') {
          <div class="error" role="status">
            <p>{{ mensajeError() }}</p>
            <button type="button" (click)="reintentar.emit()">Reintentar</button>
          </div>
        }
        @default {
          <div class="cuerpo"><ng-content /></div>
        }
      }
    </section>
  `,
  styles: `
    :host { display: block; min-width: 0; }
    .tarjeta {
      height: 100%;
      padding: var(--e-5);
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-lg);
      box-shadow: var(--sombra-1);
    }
    header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-3);
      margin-bottom: var(--e-4);
    }
    h2, h3 { margin: 0; font-size: var(--fs-md); font-weight: 600; color: var(--texto); }
    .acciones { display: flex; align-items: center; gap: var(--e-3); }
    .ver-todo {
      font-size: var(--fs-sm);
      font-weight: 550;
      color: var(--acento-texto);
      text-decoration: none;
      min-height: 2.5rem;
      display: inline-flex;
      align-items: center;
    }
    .ver-todo:hover { text-decoration: underline; }
    .carga { display: grid; gap: var(--e-3); }
    .esqueleto.corto { width: 60%; }
    .error { display: grid; gap: var(--e-3); justify-items: start; color: var(--texto-sec); }
    .error p { margin: 0; }
  `,
})
export class Tarjeta {
  readonly titulo = input.required<string>();
  readonly estado = input<EstadoTarjeta>('listo');
  /** Ruta de la lista completa. Nula: sin «Ver todo». */
  readonly verTodo = input<string | null>(null);
  readonly verTodoTexto = input('Ver todo');
  readonly mensajeError = input('No pudimos cargar este bloque.');
  /** 2 en una pantalla normal; 3 si la tarjeta va dentro de una sección con su propio título. */
  readonly nivelTitulo = input<2 | 3>(2);
  readonly reintentar = output<void>();

  protected readonly idTitulo = `tarjeta-titulo-${++siguiente}`;
}
