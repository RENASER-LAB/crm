import { ChangeDetectionStrategy, Component, effect, signal } from '@angular/core';
import { OpcionPestana, Pestanas } from '../../shared/ui/pestanas';

/** Las cinco pestañas de la sección, en el orden de la spec (FR-002). */
export const PESTANAS_REDES: readonly OpcionPestana[] = [
  { valor: 'resumen', etiqueta: 'Resumen' },
  { valor: 'contenido', etiqueta: 'Contenido' },
  { valor: 'pipeline', etiqueta: 'Pipeline' },
  { valor: 'calendario', etiqueta: 'Calendario' },
  { valor: 'generador', etiqueta: 'Generador' },
];

/** Dónde se recuerda la última pestaña: es una comodidad de cada navegador, no un dato del equipo. */
export const CLAVE_PESTANA = 'crm.redes.pestana';

function pestanaGuardada(): string {
  try {
    const valor = localStorage.getItem(CLAVE_PESTANA);
    return PESTANAS_REDES.some((p) => p.valor === valor) ? valor! : 'resumen';
  } catch {
    return 'resumen'; // modo privado o almacenamiento bloqueado
  }
}

/**
 * `/redes`: las cuentas de Instagram del equipo, el pipeline de contenido, su calendario y el
 * generador de guiones (specs/006-redes-sociales). Trae al CRM el «Renaser Command Center», con el
 * diseño de la consola.
 *
 * Por ahora es el armazón (T004): el encabezado y las cinco pestañas. Cada pestaña llega con su
 * historia.
 */
@Component({
  selector: 'app-redes-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Pestanas],
  template: `
    <header class="page-head">
      <div>
        <h1>Redes sociales</h1>
        <p class="muted sub">Instagram del equipo, lo que se está preparando y cuándo sale</p>
      </div>
    </header>

    <app-pestanas
      [opciones]="pestanas"
      etiqueta="Secciones de Redes sociales"
      variante="subrayado"
      [(seleccionada)]="pestana"
    >
      @switch (pestana()) {
        @case ('resumen') {
          <p class="vacio">Aquí irá el resumen de la cuenta.</p>
        }
        @case ('contenido') {
          <p class="vacio">Aquí irán las publicaciones.</p>
        }
        @case ('pipeline') {
          <p class="vacio">Aquí irá el pipeline de ideas.</p>
        }
        @case ('calendario') {
          <p class="vacio">Aquí irá el calendario.</p>
        }
        @case ('generador') {
          <p class="vacio">Aquí irá el generador de guiones.</p>
        }
      }
    </app-pestanas>
  `,
})
export class RedesPage {
  protected readonly pestanas = PESTANAS_REDES;
  protected readonly pestana = signal<string | undefined>(pestanaGuardada());

  constructor() {
    effect(() => {
      const valor = this.pestana();
      if (!valor) return;
      try {
        localStorage.setItem(CLAVE_PESTANA, valor);
      } catch {
        /* sin almacenamiento: la sección sigue, solo no se recuerda */
      }
    });
  }
}
