import { Component, computed, inject, input, output } from '@angular/core';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { componerVersion } from './para-plantilla';
import { nombreDeAngulo, nombreDeDiseno } from './textos-flyer';

/**
 * Las versiones de la última generación, una al lado de otra para elegir (specs/003, US6, R18, T060).
 * Cada miniatura es la plantilla en pequeño, compuesta en el navegador y sin red (SC-007), con su
 * número, su ángulo, su diseño y su estado: en uso, con hallazgos o «no sirve». El estado sale del
 * resumen del flyer, que se recarga tras cada cambio, y no de la versión que trajo la generación.
 * Tocarla la abre grande, como «Abrir» en el historial.
 */
@Component({
  selector: 'app-miniaturas-flyer',
  template: `
    <ul class="miniaturas" aria-label="Las versiones de esta generación">
      @for (m of piezas(); track m.id) {
        <li>
          <button
            type="button"
            class="miniatura"
            [class.abierta]="m.id === abierta()"
            [attr.aria-pressed]="m.id === abierta()"
            (click)="abrir.emit(m.id)"
          >
            <span class="lienzo" aria-hidden="true" [innerHTML]="m.svg"></span>
            <strong>v{{ m.numero }} · {{ m.angulo }}</strong>
            <small>{{ m.diseno }}</small>
            @if (m.enUso) {
              <span class="estado" data-tono="ok">En uso</span>
            } @else if (m.bloqueada) {
              <span class="estado" data-tono="mal">Con hallazgos</span>
            } @else if (m.noSirve) {
              <span class="estado" data-tono="aviso">No sirve</span>
            }
          </button>
        </li>
      }
    </ul>
  `,
  styles: `
    .miniaturas {
      list-style: none;
      margin: var(--e-3) 0 0;
      padding: 0;
      display: grid;
      /* De dos en dos en el teléfono, para comparar sin bajar cuatro pantallas; las cuatro en fila
         cuando caben. */
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--e-3);
    }
    @media (min-width: 720px) {
      .miniaturas {
        grid-template-columns: repeat(4, minmax(0, 1fr));
      }
    }
    .miniatura {
      width: 100%;
      min-height: 44px;
      display: grid;
      gap: var(--e-1);
      justify-items: start;
      padding: var(--e-2);
      text-align: left;
      background: var(--superficie);
      border: 2px solid var(--borde);
      border-radius: var(--r-md);
      cursor: pointer;
    }
    .miniatura.abierta {
      border-color: var(--tinta);
    }
    .miniatura:focus-visible {
      outline: 3px solid var(--tinta);
      outline-offset: 2px;
    }
    .lienzo {
      display: block;
      width: 100%;
      border-radius: var(--r-sm);
      overflow: hidden;
    }
    .lienzo ::ng-deep svg {
      display: block;
      width: 100%;
      height: auto;
    }
    strong {
      font-size: 1rem;
    }
    small {
      font-size: 0.875rem;
      color: var(--texto-sec);
    }
    .estado {
      padding: 0.1rem 0.5rem;
      border-radius: var(--r-sm);
      font-size: 0.875rem;
      font-weight: 600;
      white-space: nowrap;
      background: var(--superficie-2);
      color: var(--texto-sec);
    }
    .estado[data-tono='ok'] {
      background: var(--ok-fondo);
      color: var(--ok-texto);
    }
    .estado[data-tono='mal'] {
      background: var(--mal-fondo);
      color: var(--mal-texto);
    }
    .estado[data-tono='aviso'] {
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
    }
    .estado[data-tono='info'] {
      background: var(--info-fondo);
      color: var(--info-texto);
    }
  `,
})
export class MiniaturasFlyer {
  readonly vista = input.required<FlyerVista>();
  readonly versiones = input.required<VersionFlyer[]>();
  /** La foto y el fondo ya leídos, como `data:`: las miniaturas no piden nada. */
  readonly foto = input<string | null>(null);
  readonly fondo = input<string | null>(null);
  /** La que se ve grande arriba. */
  readonly abierta = input<string | null>(null);

  /** Pide abrir grande la versión con este id. */
  readonly abrir = output<string>();

  private readonly sanitizer = inject(DomSanitizer);

  protected readonly piezas = computed(() => {
    const vista = this.vista();
    const resumen = new Map((vista.versiones ?? []).map((r) => [r.id, r]));
    const imagen = { foto: this.foto(), fondo: this.fondo() };
    return this.versiones()
      .filter((v) => !!v.id && !!v.contenido)
      .map((v) => {
        const r = resumen.get(v.id);
        return {
          id: v.id!,
          numero: v.numero,
          angulo: nombreDeAngulo(v.angulo),
          diseno: nombreDeDiseno(v.diseno),
          enUso: vista.versionEnUso?.id === v.id,
          bloqueada: r?.bloqueada ?? v.bloqueada,
          noSirve: (r?.veredicto ?? v.veredicto) === 'NO_SIRVE',
          svg: this.sanitizer.bypassSecurityTrustHtml(
            componerVersion(vista, v.contenido!, imagen, 'vertical', v.diseno),
          ) as SafeHtml,
        };
      });
  });
}
