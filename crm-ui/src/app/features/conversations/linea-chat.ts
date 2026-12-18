import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { Numero, etiquetaNumero, numeroLegible } from '../../core/numeros/numeros-api';
import { Icono } from '../../shared/icono';
import { colorDeNumero } from './presentacion';

export interface Linea {
  id: string;
  nombre: string;
  telefono: string;
  completa: string;
  terminacion: string;
  color: number | null;
}

/** Solo se alarga la terminación cuando otra línea acaba igual. La identidad sigue siendo la cuenta. */
export function lineasDe(numeros: readonly Pick<Numero, 'id' | 'nombre' | 'numeroVisible'>[]): Linea[] {
  const telefonos = numeros.map((n) => n.numeroVisible?.replace(/\D/g, '') ?? '');
  return numeros.map((n, i) => {
    const digitos = telefonos[i];
    let largo = 3;
    while (largo < digitos.length && telefonos.some((t, j) => i !== j && t.endsWith(digitos.slice(-largo)))) largo++;
    const nombre = n.nombre?.trim() || (digitos ? 'WhatsApp' : `Línea ${i + 1}`);
    return {
      id: n.id, nombre, telefono: numeroLegible(n.numeroVisible),
      completa: n.numeroVisible ? etiquetaNumero(n) : nombre,
      terminacion: digitos.slice(-largo), color: colorDeNumero(numeros, n.id),
    };
  });
}

@Component({
  selector: 'app-linea-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  host: { '[attr.data-color]': 'linea().color', '[title]': 'linea().completa' },
  template: `
    <span class="sr-only">Línea de WhatsApp </span><app-icono nombre="whatsapp" /><span>{{ linea().nombre }}</span>
    @if (linea().terminacion; as t) { <b>· {{ t }}</b> }
  `,
  styles: `
    :host {
      display: inline-flex; align-items: center; gap: 0.25rem; min-width: 0; max-width: 100%; padding: 0.15rem 0.45rem;
      font-size: var(--fs-xs); line-height: 1.35; font-weight: 600; white-space: nowrap; border-radius: 0.45rem;
      color: var(--tinta-linea); background: var(--fondo-linea);
    }
    app-icono { flex: none; width: 1.1em; height: 1.1em; }
    span { overflow: hidden; text-overflow: ellipsis; }
    @container chat-abierto (max-width: 460px) {
      :host { font-size: 0.8rem; }
      app-icono { display: none; }
    }
    b { flex: none; font-variant-numeric: tabular-nums; }
  `,
})
export class LineaChat {
  readonly linea = input.required<Linea>();
}
