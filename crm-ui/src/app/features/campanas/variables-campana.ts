import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { BienvenidaApi } from '../../core/bienvenida/bienvenida-api';
import { Campana, CampanasApi, Preparacion } from '../../core/campanas/campanas-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

/**
 * «Variables» de una campaña (spec 039, FR-07): una vista, no guarda nada. Dice, en una línea cada una, qué
 * tiene la campaña y qué le falta —fecha, lugar o enlace de la sesión, precio, cupos, imágenes, grupo y frase
 * de entrada—, y cada «Falta» lleva al lugar donde se completa. Cambiar una variable llega al siguiente
 * mensaje que salga: no hay nada que republicar.
 */

export type DestinoVariable = 'editar' | 'frase' | 'flyer' | 'bienvenida' | 'grupo';
export type ClaveVariable = 'fecha' | 'lugar' | 'precio' | 'cupos' | 'imagenes' | 'grupo' | 'frase';

export interface Variable {
  clave: ClaveVariable;
  nombre: string;
  estado: 'lista' | 'falta';
  /** El valor, si es corto y útil («S/ 150», «Arequipa · Hotel Libertador»). */
  detalle: string | null;
  /** Adónde lleva el botón cuando falta (o «Cambiar» cuando está lista). */
  destino: DestinoVariable;
}

/** Lo que no está en la campaña y se sabe de otros lados; `null` = no se pudo saber (la fila no se muestra). */
export interface ContextoVariables {
  flyerListo: boolean | null;
  bienvenidaConImagen: boolean | null;
  grupo: boolean | null;
}

const SIN_CONTEXTO: ContextoVariables = { flyerListo: null, bienvenidaConImagen: null, grupo: null };

function dinero(n: number): string {
  return `S/ ${n.toFixed(2).replace(/\.00$/, '')}`;
}

/** Las variables de la campaña, en el orden en que se piensan: cuándo, dónde, cuánto, con qué y por dónde entran. */
export function variablesDe(c: Campana, ctx: ContextoVariables = SIN_CONTEXTO): Variable[] {
  const dias = c.dias ?? [];
  const virtual = c.modalidad === 'VIRTUAL' || c.modalidad === 'MIXTA';
  const presencial = c.modalidad !== 'VIRTUAL';
  const out: Variable[] = [];
  out.push({
    clave: 'fecha', nombre: 'Fecha', estado: dias.length ? 'lista' : 'falta',
    detalle: dias.length ? (dias.length === 1 ? '1 fecha' : `${dias.length} fechas`) : null, destino: 'editar',
  });
  const sede = dias.some((d) => d.sede?.trim()) || !!c.ciudad?.trim();
  const enlace = dias.some((d) => d.enlaceVirtual?.trim());
  // El lugar se pide si hay sesión presencial; el enlace, si hay sesión en línea. Con Mixta, las dos.
  const listaLugar = (!presencial || sede) && (!virtual || enlace);
  const faltaQue = presencial && !sede ? 'el lugar' : 'el enlace de la sesión';
  out.push({
    clave: 'lugar',
    nombre: virtual ? (presencial ? 'Lugar y enlace' : 'Enlace de la sesión') : 'Lugar',
    estado: listaLugar ? 'lista' : 'falta',
    detalle: listaLugar ? null : `Falta ${faltaQue}`,
    destino: 'editar',
  });
  if (c.acceso === 'PAGO') {
    out.push({
      clave: 'precio', nombre: 'Precio', estado: c.precio && c.precio > 0 ? 'lista' : 'falta',
      detalle: c.precio && c.precio > 0 ? dinero(c.precio) : null, destino: 'editar',
    });
  }
  out.push({
    clave: 'cupos', nombre: 'Cupos', estado: 'lista', detalle: c.cupos == null ? 'Sin límite' : `${c.cupos} personas`, destino: 'editar',
  });
  if (ctx.flyerListo !== null || ctx.bienvenidaConImagen !== null) {
    const listo = ctx.flyerListo === true || ctx.bienvenidaConImagen === true;
    out.push({
      clave: 'imagenes', nombre: 'Imágenes', estado: listo ? 'lista' : 'falta',
      detalle: listo ? [ctx.flyerListo ? 'Flyer' : null, ctx.bienvenidaConImagen ? 'Bienvenida' : null].filter(Boolean).join(' y ') : null,
      destino: ctx.flyerListo === null ? 'bienvenida' : 'flyer',
    });
  }
  if (ctx.grupo !== null) {
    out.push({ clave: 'grupo', nombre: 'Grupo de WhatsApp', estado: ctx.grupo ? 'lista' : 'falta', detalle: null, destino: 'grupo' });
  }
  const frase = c.saludoWa?.trim() ?? '';
  out.push({
    clave: 'frase', nombre: 'Frase de entrada', estado: frase ? 'lista' : 'falta', detalle: frase ? `«${frase}»` : null, destino: 'frase',
  });
  return out;
}

/** Lo que falta, en una línea: «Faltan: precio y grupo». */
export function resumenFaltan(vs: readonly Variable[]): string | null {
  const f = vs.filter((v) => v.estado === 'falta').map((v) => v.nombre.toLowerCase());
  if (!f.length) return null;
  return `${f.length === 1 ? 'Falta' : 'Faltan'}: ${f.length === 1 ? f[0] : `${f.slice(0, -1).join(', ')} y ${f.at(-1)}`}`;
}

@Component({
  selector: 'app-variables-campana',
  imports: [Etiqueta],
  template: `
    <section class="variables" aria-label="Variables de la campaña">
      <ul class="lista">
        @for (v of variables(); track v.clave) {
          <li [attr.data-variable]="v.clave">
            <span class="que">{{ v.nombre }}</span>
            <span class="valor" [title]="v.detalle ?? ''">{{ v.detalle }}</span>
            <app-etiqueta [texto]="v.estado === 'lista' ? 'Lista' : 'Falta'" [tono]="v.estado === 'lista' ? 'ok' : 'aviso'" />
            <button type="button" class="ir" (click)="ir.emit(v.destino)"
                    [attr.aria-label]="(v.estado === 'lista' ? 'Cambiar ' : 'Completar ') + v.nombre.toLowerCase()">
              {{ v.estado === 'lista' ? 'Cambiar' : 'Completar' }}
            </button>
          </li>
        }
      </ul>
      <p class="muted nota">Cambiar una variable llega al siguiente mensaje que salga; no hay que volver a publicar.</p>
    </section>
  `,
  styles: `
    .lista { list-style: none; margin: 0; padding: 0; border: 1px solid var(--borde); border-radius: var(--r-md); }
    li { display: grid; grid-template-columns: minmax(7rem, 12rem) minmax(0, 1fr) auto auto; align-items: center; gap: var(--e-1) var(--e-3); min-height: 3rem; padding: var(--e-2) var(--e-3); }
    li + li { border-top: 1px solid var(--borde); }
    .que { color: var(--texto-sec); font-size: var(--fs-sm); }
    .valor { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-weight: 550; }
    .ir { min-height: 2.5rem; padding: 0.35rem 0.9rem; background: transparent; color: var(--acento-texto); border-color: transparent; font-weight: 600; }
    .ir:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
    .nota { margin: var(--e-2) 0 0; font-size: var(--fs-xs); }
    @media (hover: hover) and (pointer: fine) { .ir:hover { background: var(--acento-suave); } }
    @media (max-width: 34rem) {
      li { grid-template-columns: minmax(0, 1fr) auto auto; }
      .valor { grid-column: 1 / -1; grid-row: 2; }
    }
  `,
})
export class VariablesCampana {
  private readonly campanas = inject(CampanasApi);
  private readonly bienvenida = inject(BienvenidaApi);

  readonly campana = input.required<Campana>();
  /** Cada vez que cambia, se vuelve a mirar lo de afuera (grupo, flyer, bienvenida). */
  readonly refresco = input(0);
  readonly ir = output<DestinoVariable>();

  protected readonly contexto = signal<ContextoVariables>(SIN_CONTEXTO);
  protected readonly variables = computed(() => variablesDe(this.campana(), this.contexto()));

  constructor() {
    effect(() => {
      const id = this.campana().id;
      this.refresco();
      untracked(() => void this.cargar(id));
    });
  }

  private async cargar(id: string): Promise<void> {
    const [prep, bien] = await Promise.allSettled([this.campanas.preparacion(id), this.bienvenida.obtener('campana', id)]);
    const piezas = (p: Preparacion) => p.piezas;
    const prepOk = prep.status === 'fulfilled' ? piezas(prep.value) : null;
    this.contexto.set({
      flyerListo: prepOk ? prepOk.find((p) => p.clave === 'flyer')?.estado === 'LISTO' : null,
      bienvenidaConImagen: bien.status === 'fulfilled' ? !!bien.value?.pasos.some((p) => p.tipo !== 'TEXTO') : null,
      grupo: prepOk ? prepOk.find((p) => p.clave === 'grupo')?.estado === 'LISTO' : null,
    });
  }
}
