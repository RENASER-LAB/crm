import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { Direccion } from '../numeros';
import { Icono, NombreIcono } from '../icono';

/** La variación frente al periodo anterior: la dirección pinta la flecha y el color; el texto, la cifra. */
export interface VariacionIndicador {
  direccion: Direccion;
  texto: string;
}

export type TonoIndicador = 1 | 2 | 3 | 4 | 5 | 6;

/**
 * Tarjeta de un indicador (specs/006, research R6), con el aspecto de las de Inicio
 * (`inicio-page.ts`): icono en un cuadro de color suave, valor grande, variación con flecha y una
 * línea que explica la cifra. No es un enlace: la tarjeta solo informa.
 *
 * La flecha acompaña al color y no lo sustituye, y lleva «Sube» o «Baja» para lectores de pantalla.
 * Con `noDisponible`, la cifra no se inventa: dice «No disponible» y el detalle explica por qué.
 */
@Component({
  selector: 'app-indicador',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  template: `
    <div class="card indicador" [attr.aria-busy]="cargando()">
      <span class="cabeza">
        @if (icono(); as i) {
          <span class="icono" [attr.data-tono]="tono()" aria-hidden="true"
            ><app-icono [nombre]="i"
          /></span>
        }
        <span class="nombre">{{ etiqueta() }}</span>
      </span>
      <span class="cuerpo">
        @if (cargando()) {
          <span class="esqueleto valor-esqueleto"></span>
        } @else if (noDisponible()) {
          <span class="valor no-disponible">No disponible</span>
        } @else {
          <span class="valor num">{{ valor() }}</span>
        }
        @if (!cargando() && !noDisponible()) {
          @if (variacion(); as v) {
            <span
              class="variacion"
              [attr.data-direccion]="v.direccion"
              [attr.data-mejor-si-baja]="mejorSiBaja() || null"
            >
              @if (v.direccion !== 'igual') {
                <app-icono nombre="flecha" class="flecha" />
                <span class="sr-only">{{ v.direccion === 'sube' ? 'Sube' : 'Baja' }}</span>
              }
              {{ v.texto }}
            </span>
          }
        }
        @if (detalle()) {
          <span class="detalle">{{ detalle() }}</span>
        }
      </span>
    </div>
  `,
  styles: `
    :host {
      display: flex;
      min-width: 0;
    }
    .indicador {
      flex: 1;
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
      padding: var(--e-4) var(--e-5) var(--e-5);
      min-width: 0;
    }
    .cabeza {
      display: flex;
      align-items: center;
      gap: var(--e-3);
      min-width: 0;
    }
    .icono {
      flex: none;
      display: grid;
      place-items: center;
      width: 2.5rem;
      height: 2.5rem;
      border-radius: var(--r-md);
      app-icono {
        width: 1.3rem;
        height: 1.3rem;
      }
      &[data-tono='1'] {
        background: var(--tono-1-fondo);
        color: var(--tono-1-texto);
      }
      &[data-tono='2'] {
        background: var(--tono-2-fondo);
        color: var(--tono-2-texto);
      }
      &[data-tono='3'] {
        background: var(--tono-3-fondo);
        color: var(--tono-3-texto);
      }
      &[data-tono='4'] {
        background: var(--tono-4-fondo);
        color: var(--tono-4-texto);
      }
      &[data-tono='5'] {
        background: var(--tono-5-fondo);
        color: var(--tono-5-texto);
      }
      &[data-tono='6'] {
        background: var(--tono-6-fondo);
        color: var(--tono-6-texto);
      }
    }
    .nombre {
      font-size: var(--fs-sm);
      font-weight: 600;
      color: var(--texto-sec);
    }
    .cuerpo {
      display: flex;
      flex-direction: column;
      gap: 0.2rem;
      min-width: 0;
    }
    .valor {
      font-size: 1.9rem;
      font-weight: 700;
      letter-spacing: -0.03em;
      line-height: 1.15;
    }
    .valor.no-disponible {
      font-size: var(--fs-md);
      font-weight: 600;
      letter-spacing: 0;
      color: var(--texto-sec);
    }
    .valor-esqueleto {
      width: 4rem;
      height: 2.2rem;
    }
    .variacion {
      display: inline-flex;
      align-items: center;
      gap: 0.25rem;
      font-size: var(--fs-sm);
      font-weight: 700;
    }
    .variacion[data-direccion='sube'] {
      color: var(--ok-texto);
    }
    .variacion[data-direccion='baja'] {
      color: var(--mal-texto);
    }
    .variacion[data-direccion='igual'] {
      color: var(--texto-sec);
    }
    /* Una cifra que es mejor que baje (seguidores perdidos): los colores se cruzan; la flecha y el
       texto «Sube»/«Baja» siguen diciendo hacia dónde fue. */
    .variacion[data-mejor-si-baja][data-direccion='sube'] {
      color: var(--mal-texto);
    }
    .variacion[data-mejor-si-baja][data-direccion='baja'] {
      color: var(--ok-texto);
    }
    .flecha {
      width: 1rem;
      height: 1rem;
      transform: rotate(-90deg);
    }
    [data-direccion='baja'] .flecha {
      transform: rotate(90deg);
    }
    .detalle {
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class Indicador {
  readonly etiqueta = input.required<string>();
  /** Ya formateado: «1,248», «6.8%», «+12». */
  readonly valor = input<string>('—');
  /** La línea que explica la cifra: «Cuentas alcanzadas», «Meta no respondió para esta bandeja». */
  readonly detalle = input<string | null>(null);
  readonly variacion = input<VariacionIndicador | null>(null);
  readonly icono = input<NombreIcono | null>(null);
  readonly tono = input<TonoIndicador>(1);
  readonly cargando = input(false);
  readonly noDisponible = input(false);
  /** Si es mejor que la cifra baje (seguidores perdidos): subir va en rojo y bajar en verde. */
  readonly mejorSiBaja = input(false);
}
