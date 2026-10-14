import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { CampanasApi, Embudo, EmbudoCampana, EtapaContada, RecorridoCampana, TramoRecorrido } from '../../core/campanas/campanas-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';

/** Los cuatro pasos del embudo en el CRM, en orden. Lo de antes (las visitas) es el recorrido en la landing. */
export const PASOS: readonly { clave: keyof Embudo; etiqueta: string }[] = [
  { clave: 'registros', etiqueta: 'Registros' },
  { clave: 'pidioEntrada', etiqueta: 'Pidió la entrada' },
  { clave: 'confirmados', etiqueta: 'Confirmados' },
  { clave: 'asistieron', etiqueta: 'Asistieron' },
];

/** 12 de 40 → «30 %». Sin base, nada. */
export function tasa(parte: number, base: number): string {
  return base > 0 ? `${Math.round((parte / base) * 100)} %` : '';
}

export interface FilaRecorrido {
  nombre: string;
  personas: number;
  /** Ancho de la barra: lo que es de las visitas, de 0 a 100. */
  ancho: number;
  deLasVisitas: string;
  /** «−38 %»: cuánta gente de la etapa anterior no llegó a esta. Vacío si no bajó. */
  caida: string;
  /** La etapa a la que más gente deja de llegar (si se pierde al menos el 10 %). */
  mayorCaida: boolean;
}

/** Las etapas en filas: cuánto es de las visitas, cuánto se perdió desde la anterior y dónde se pierde más. */
export function filasDelRecorrido(etapas: readonly EtapaContada[], visitas: number): FilaRecorrido[] {
  const base = visitas || Math.max(0, ...etapas.map(e => e.personas));
  const caidas = etapas.map((e, i) => {
    const antes = i > 0 ? etapas[i - 1].personas : 0;
    return antes > 0 && e.personas < antes ? (antes - e.personas) / antes : 0;
  });
  const peor = Math.max(0, ...caidas);
  return etapas.map((e, i) => ({
    nombre: e.nombre,
    personas: e.personas,
    ancho: base > 0 ? Math.min(100, (e.personas / base) * 100) : 0,
    deLasVisitas: tasa(e.personas, base),
    caida: caidas[i] > 0 ? `−${Math.round(caidas[i] * 100)} %` : '',
    mayorCaida: peor >= 0.1 && caidas[i] === peor && caidas.indexOf(peor) === i,
  }));
}

/**
 * Los resultados de una campaña. Arriba, el recorrido en la landing (specs/010): hasta dónde llega la gente
 * en las landings del generador publicadas en /l/ (entró, vio los precios, empezó el formulario…), por variante
 * y por versión, y dónde se va más gente. Abajo, el embudo en el CRM (FR-020): registros → pidió la entrada →
 * confirmados → asistieron, en total y por variante, y lo que trajo el bot.
 */
@Component({
  selector: 'app-embudo-campana',
  template: `
    <div class="cabecera">
      <h3>Recorrido en la landing</h3>
      <button type="button" class="enlace" (click)="cargar()" [disabled]="cargando()">Actualizar</button>
    </div>
    @if (errorRecorrido()) {
      <p class="caja mal">{{ errorRecorrido() }}</p>
    } @else if (recorrido(); as r) {
      @if (r.visitas === 0) {
        <p class="ayuda">Todavía no hay visitas medidas. Se miden las landings hechas con el generador y publicadas en su link /l/… Si la publicaste antes, vuelve a publicarla para que mida.</p>
      } @else {
        @if (variantesMedidas().length > 1 || versiones().length > 1) {
          <div class="filtros">
            @if (variantesMedidas().length > 1) {
              <label class="campo">
                <span>Landing</span>
                <select [value]="varianteId() ?? ''" (change)="elegirVariante($event)">
                  <option value="">Toda la campaña</option>
                  @for (v of variantesMedidas(); track v.varianteId) { <option [value]="v.varianteId">{{ v.nombre }}</option> }
                </select>
              </label>
            }
            @if (versiones().length > 1) {
              <label class="campo">
                <span>Versión</span>
                <select [value]="version() ?? ''" (change)="elegirVersion($event)">
                  <option value="">Todas</option>
                  @for (n of versiones(); track n) {
                    <option [value]="n">v{{ n }}{{ n === varianteElegida()?.versionAprobada ? ' (publicada)' : '' }}</option>
                  }
                </select>
              </label>
            }
          </div>
        }
        <ol class="recorrido" aria-label="Recorrido en la landing">
          @for (f of filas(); track f.nombre) {
            <li [class.peor]="f.mayorCaida">
              <span class="etiqueta">{{ f.nombre }}</span>
              <span class="barra"><span [style.width.%]="f.ancho"></span></span>
              <span class="num">{{ f.personas }}</span>
              <small class="detalle">
                <span class="muted">{{ f.deLasVisitas }} de las visitas</span>
                @if (f.caida) { <span class="caida">{{ f.caida }} desde la anterior</span> }
                @if (f.mayorCaida) { <strong class="aviso">Aquí se va más gente</strong> }
              </small>
            </li>
          }
        </ol>
        <p class="ayuda">{{ tramo()?.visitas }} visitas. Cada visita cuenta una vez por etapa; sin datos de la persona.
          @if (!varianteId() && embudo(); as e) { De esas visitas, {{ e.total.registros }} {{ e.total.registros === 1 ? 'llegó' : 'llegaron' }} al CRM como registro ({{ tasa(e.total.registros, r.visitas) || '0 %' }}). }
        </p>
      }
    } @else {
      <p class="ayuda">Cargando…</p>
    }

    <div class="cabecera">
      <h3>Resultados</h3>
    </div>
    @if (error()) {
      <p class="caja mal">{{ error() }}</p>
    } @else if (embudo(); as e) {
      @if (e.total.registros === 0 && !(e.bot?.entradas)) {
        <p class="ayuda">Todavía no hay registros de esta campaña.</p>
      } @else {
        <ol class="pasos" aria-label="Embudo total">
          @for (p of pasos; track p.clave) {
            <li>
              <span class="num cifra">{{ e.total[p.clave] }}</span>
              <span class="etiqueta">{{ p.etiqueta }}</span>
              <span class="barra"><span [style.width.%]="ancho(e.total[p.clave], e.total.registros)"></span></span>
              <small class="muted">{{ $first ? '' : tasa(e.total[p.clave], e.total.registros) }}</small>
            </li>
          }
        </ol>
        @if (e.porVariante.length > 1) {
          <div class="tabla">
            <table>
              <thead><tr><th>Variante</th>@for (p of pasos; track p.clave) { <th class="num">{{ p.etiqueta }}</th> }</tr></thead>
              <tbody>
                @for (v of e.porVariante; track v.varianteId) {
                  <tr><td>{{ v.nombre }}</td>@for (p of pasos; track p.clave) { <td class="num">{{ v[p.clave] }}</td> }</tr>
                }
              </tbody>
            </table>
          </div>
        }
        @if (e.bot; as b) {
          <p class="ayuda">Bot: {{ b.entradas }} entraron por el enlace de WhatsApp · {{ b.inscritosPorChat }} se inscribieron en el chat.</p>
        }
      }
    } @else {
      <p class="ayuda">Cargando…</p>
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-2); }
    .pasos { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 8rem), 1fr)); gap: var(--e-3); }
    .pasos li { display: flex; flex-direction: column; gap: 0.15rem; }
    .cifra { font-size: 1.35rem; font-weight: 650; }
    .barra { display: block; height: 0.35rem; border-radius: var(--r-full); background: var(--c-100); overflow: hidden; }
    .barra span { display: block; height: 100%; background: var(--tinta); }
    .filtros { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .filtros .campo { display: flex; flex-direction: column; gap: 0.15rem; font-size: 0.875rem; min-width: min(100%, 12rem); }
    .recorrido { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .recorrido li { display: grid; grid-template-columns: minmax(0, 9rem) minmax(0, 1fr) auto; align-items: center; gap: 0.15rem var(--e-2); }
    .recorrido .barra { height: 0.6rem; }
    .recorrido .num { font-weight: 650; text-align: right; min-width: 2.5rem; }
    .recorrido .detalle { grid-column: 1 / -1; display: flex; flex-wrap: wrap; gap: 0.15rem var(--e-2); }
    .recorrido .caida { color: var(--aviso-texto); }
    .recorrido li.peor .barra span { background: var(--peligro); }
    .recorrido .aviso { color: var(--peligro); }
    table { width: 100%; font-size: 0.875rem; border-collapse: collapse; }
    th, td { padding: var(--e-1) var(--e-2); text-align: left; border-bottom: 1px solid var(--borde); }
    th.num, td.num { text-align: right; }
  `,
})
export class EmbudoCampanaVista {
  private readonly api = inject(CampanasApi);

  readonly campanaId = input.required<string>();

  protected readonly pasos = PASOS;
  protected readonly tasa = tasa;
  protected readonly embudo = signal<EmbudoCampana | null>(null);
  protected readonly recorrido = signal<RecorridoCampana | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly errorRecorrido = signal<string | null>(null);
  protected readonly cargando = signal(false);
  /** Qué se mira del recorrido: null = toda la campaña / todas las versiones. */
  protected readonly varianteId = signal<string | null>(null);
  protected readonly version = signal<number | null>(null);

  protected readonly variantesMedidas = computed(() => (this.recorrido()?.porVariante ?? []).filter(v => v.visitas > 0));
  protected readonly varianteElegida = computed(() => this.variantesMedidas().find(v => v.varianteId === this.varianteId()) ?? null);
  /** Las versiones de la landing elegida (o de la única que tiene visitas) que tienen visitas. */
  protected readonly versiones = computed(() => {
    const v = this.varianteElegida() ?? (this.variantesMedidas().length === 1 ? this.variantesMedidas()[0] : null);
    return (v?.porVersion ?? []).filter(x => x.visitas > 0).map(x => x.version);
  });
  protected readonly tramo = computed<TramoRecorrido | null>(() => {
    const r = this.recorrido();
    if (!r) return null;
    const v = this.varianteElegida() ?? (this.variantesMedidas().length === 1 && this.version() !== null ? this.variantesMedidas()[0] : null);
    if (!v) return r;
    return v.porVersion.find(x => x.version === this.version()) ?? v;
  });
  protected readonly filas = computed(() => {
    const t = this.tramo();
    return t ? filasDelRecorrido(t.etapas, t.visitas) : [];
  });

  constructor() {
    effect(() => {
      this.campanaId();
      void this.cargar();
    });
  }

  protected ancho(valor: number, base: number): number {
    return base > 0 ? Math.min(100, (valor / base) * 100) : 0;
  }

  protected elegirVariante(e: Event): void {
    this.varianteId.set((e.target as HTMLSelectElement).value || null);
    this.version.set(null);
  }

  protected elegirVersion(e: Event): void {
    const v = (e.target as HTMLSelectElement).value;
    this.version.set(v ? Number(v) : null);
  }

  protected async cargar(): Promise<void> {
    const id = this.campanaId();
    this.cargando.set(true);
    this.error.set(null);
    this.errorRecorrido.set(null);
    const [embudo, recorrido] = await Promise.allSettled([this.api.embudo(id), this.api.recorrido(id)]);
    if (id === this.campanaId()) {
      if (embudo.status === 'fulfilled') this.embudo.set(embudo.value);
      else this.error.set(errorLegible(embudo.reason, 'No se pudieron cargar los resultados.'));
      if (recorrido.status === 'fulfilled') this.recorrido.set(recorrido.value);
      else this.errorRecorrido.set(errorLegible(recorrido.reason, 'No se pudo cargar el recorrido en la landing.'));
    }
    this.cargando.set(false);
  }
}
