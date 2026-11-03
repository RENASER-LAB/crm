import { Component, DestroyRef, computed, effect, inject, input, signal } from '@angular/core';
import { CampanasApi, Embudo, EmbudoCampana, EtapaContada, MetaCampana, RecorridoCampana, TramoRecorrido } from '../../core/campanas/campanas-api';
import { franjaMeta, loQueRecibioMeta, notaDeLanding } from '../../core/campanas/medicion';
import { errorLegible } from '../../core/eventos/gestion-eventos';

/** Lo que espera «Actualizar ahora» antes de dejar leer otra vez (specs/025). */
export const ESPERA_ACTUALIZAR_S = 60;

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
  /** El nombre en Meta: `Etapa_<prefijo>_<Nombre>`. */
  evento: string;
  /** Todos sus nombres en Meta: en el total, una etapa del mismo nombre en varias landings tiene uno por landing. */
  eventos: string[];
  personas: number;
  /** Ancho de la barra: lo que es de las visitas, de 0 a 100. */
  ancho: number;
  /** Lo que registró Meta (specs/025); null si no la informó. */
  meta: number | null;
  anchoMeta: number;
  /** «Meta recibió 87 %» o «Meta no la informó». */
  recibio: string;
  deLasVisitas: string;
  /** «−38 %»: cuánta gente de la etapa anterior no llegó a esta. Vacío si no bajó. */
  caida: string;
  /** La etapa a la que más gente deja de llegar (si se pierde al menos el 10 %). */
  mayorCaida: boolean;
}

/** Meta registró alguna de estas etapas (specs/025): hay algo que mostrar aunque el CRM no haya contado visitas. */
export function conDatosDeMeta(etapas: readonly EtapaContada[]): boolean {
  return etapas.some(e => (e.meta ?? 0) > 0);
}

/**
 * Las etapas en filas: cuánto es de las visitas, cuánto se perdió desde la anterior y dónde se pierde más. Una etapa
 * del total que solo midió Meta (sus landings no tienen visitas en el CRM) no es una caída ni la base de la siguiente
 * (QA F-04). Una del total que no se compara con la anterior (`sinCaida`: otras landings o un orden que se contradice
 * entre landings) no muestra caída ni puede ser la peor, pero sí es la base de la siguiente (QA F-05). Sin visitas en
 * el CRM, las barras se miden con lo que registró Meta (QA F-03).
 */
export function filasDelRecorrido(etapas: readonly EtapaContada[], visitas: number): FilaRecorrido[] {
  const enElCrm = visitas || Math.max(0, ...etapas.map(e => e.personas));
  const base = enElCrm || Math.max(0, ...etapas.map(e => e.meta ?? 0));
  let antes = 0;
  const caidas = etapas.map(e => {
    if (e.sinVisitas) return 0;
    const caida = !e.sinCaida && antes > 0 && e.personas < antes ? (antes - e.personas) / antes : 0;
    antes = e.personas;
    return caida;
  });
  const peor = Math.max(0, ...caidas);
  return etapas.map((e, i) => ({
    nombre: e.nombre,
    evento: e.evento,
    eventos: e.eventos?.length ? e.eventos : [e.evento],
    personas: e.personas,
    ancho: base > 0 ? Math.min(100, (e.personas / base) * 100) : 0,
    meta: e.meta ?? null,
    anchoMeta: base > 0 && e.meta != null ? Math.min(100, (e.meta / base) * 100) : 0,
    recibio: loQueRecibioMeta(e),
    deLasVisitas: enElCrm > 0 && !e.sinVisitas ? tasa(e.personas, enElCrm) : '',
    caida: caidas[i] > 0 ? `−${Math.round(caidas[i] * 100)} %` : '',
    mayorCaida: peor >= 0.1 && caidas[i] === peor && caidas.indexOf(peor) === i,
  }));
}

/**
 * Los resultados de una campaña. Arriba, el recorrido en la landing (specs/010): hasta dónde llega la gente
 * en las landings del generador publicadas en /l/ y, desde la spec 025, en las subidas y publicadas fuera del CRM
 * (entró, vio los precios, empezó el formulario…), por variante y por versión, y dónde se va más gente. Cada etapa
 * con dos cifras: «En el CRM» y «En Meta», y una franja con la última lectura de Meta y «Actualizar ahora».
 * Abajo, el embudo en el CRM (FR-020): registros → pidió la entrada → confirmados → asistieron, en total y por
 * variante, y lo que trajo el bot.
 */
@Component({
  selector: 'app-embudo-campana',
  template: `
    <div class="cabecera">
      <h3>Recorrido en la landing</h3>
      @if (!recorrido()?.meta) {
        <button type="button" class="enlace" (click)="cargar()" [disabled]="cargando()">Actualizar</button>
      }
    </div>
    @if (recorrido()?.meta; as meta) {
      @if (franja(); as fr) {
        <div class="franja" [attr.data-estado]="meta.estado">
          <div class="texto">
            <p class="titulo" aria-live="polite">{{ fr.titulo }} <span class="nuevo">Nuevo</span></p>
            <p class="ayuda">{{ fr.detalle }}</p>
          </div>
          <span class="acciones">
            @if (espera() > 0 && !actualizando()) { <span class="ayuda">Otra vez en {{ espera() }} s</span> }
            <button type="button" class="primario" (click)="actualizarAhora()"
                    [disabled]="actualizando() || espera() > 0 || !fr.sePuedeActualizar">
              {{ actualizando() ? 'Actualizando…' : 'Actualizar ahora' }}</button>
          </span>
        </div>
        @if (fr.motivo) { <p class="caja" [class.mal]="meta.estado === 'SIN_ACCESO'" [class.aviso]="meta.estado !== 'SIN_ACCESO'">{{ fr.motivo }}</p> }
      }
    }
    @if (notas().length) {
      <ul class="caja aviso notas">
        @for (n of notas(); track n) { <li>{{ n }}</li> }
      </ul>
    }
    @if (errorRecorrido()) {
      <p class="caja mal">{{ errorRecorrido() }}</p>
    } @else if (recorrido(); as r) {
      @if (r.visitas === 0 && !conDatosDeMeta(r.etapas)) {
        <p class="ayuda">Todavía no hay visitas medidas. Si la landing está en Systeme.io, revisa que la página final esté pegada
          completa: a veces recorta parte del código. La primera visita lo confirma. Las landings del generador se miden en su
          link /l/… desde que se publican.</p>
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
        @if (tramo()?.visitas === 0) {
          <p class="caja aviso">El CRM todavía no contó visitas, pero Meta sí registró estas etapas: el código está bien
            pegado en la página. Lo que no llega es el aviso de cada visita al CRM; puede cortarlo un bloqueador de anuncios
            o que la página no logre conectarse con el CRM.</p>
        }
        @if (comparar()) {
          <div class="leyenda" aria-hidden="true">
            <span><span class="muestra crm"></span>En el CRM</span>
            <span><span class="muestra meta"></span>En Meta</span>
          </div>
        } @else if (version() !== null && recorrido()?.meta) {
          <p class="ayuda">Meta no separa las cifras por versión: elige «Todas» para compararlas.</p>
        }
        <ol class="recorrido" [class.con-meta]="comparar()"
            [attr.aria-label]="comparar() ? 'Recorrido en la landing, en el CRM y en Meta' : 'Recorrido en la landing'">
          @for (f of filas(); track f.evento) {
            <li [class.peor]="f.mayorCaida">
              <span class="etiqueta">{{ f.nombre }}</span>
              <span class="barra"><span [style.width.%]="f.ancho"></span></span>
              <span class="num"><span class="sr-only">En el CRM: </span>{{ f.personas }}</span>
              @if (comparar()) {
                <span class="barra meta"><span [style.width.%]="f.anchoMeta"></span></span>
                <span class="num meta"><span class="sr-only">En Meta: </span>{{ f.meta ?? '—' }}</span>
              }
              <small class="detalle">
                @if (f.deLasVisitas) { <span class="muted">{{ f.deLasVisitas }} de las visitas</span> }
                @if (comparar() && hayDatosMeta()) { <span class="muted">{{ f.recibio }}</span> }
                @if (f.caida) { <span class="caida">{{ f.caida }} desde la anterior</span> }
                @if (f.mayorCaida) { <strong class="aviso">Aquí se va más gente</strong> }
                @if (comparar()) { <code class="evento">{{ f.eventos.join(' · ') }}</code> }
              </small>
            </li>
          }
        </ol>
        @if (tramo()?.visitas) {
          <p class="ayuda">{{ tramo()?.visitas }} visitas. Cada visita cuenta una vez por etapa; sin datos de la persona.
            @if (!varianteId() && embudo(); as e) { De esas visitas, {{ e.total.registros }} {{ e.total.registros === 1 ? 'llegó' : 'llegaron' }} al CRM como registro ({{ tasa(e.total.registros, r.visitas) || '0 %' }}). }
            @if (comparar()) { Meta casi siempre recibe un poco menos: bloqueadores de anuncios, iPhone y la demora con la que Meta procesa los datos. }
          </p>
        }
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
              <thead><tr><th>Landing</th>@for (p of pasos; track p.clave) { <th class="num">{{ p.etiqueta }}</th> }</tr></thead>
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
    .recorrido.con-meta .etiqueta { grid-row: span 2; }
    .recorrido .barra.meta span { background: color-mix(in srgb, var(--acento) 42%, var(--superficie)); }
    .recorrido .num.meta { color: var(--texto-sec); }
    .recorrido .evento { color: var(--texto-sec); font-size: 0.8rem; overflow-wrap: anywhere; }
    .num { font-variant-numeric: tabular-nums; }
    .franja { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-2) var(--e-3);
      padding: var(--e-2) var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie-2); }
    .franja .texto { display: flex; flex-direction: column; min-width: 0; }
    .franja .titulo { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-weight: 550; }
    .nuevo { padding: 0.05rem 0.5rem; border-radius: var(--r-full); font-size: 0.75rem; font-weight: 650;
      background: color-mix(in srgb, var(--acento) 10%, transparent); color: var(--acento); }
    button.primario { background: var(--acento); border-color: var(--acento); color: var(--sobre-acento, #fff); }
    .leyenda { display: flex; flex-wrap: wrap; gap: var(--e-3); font-size: 0.875rem; color: var(--texto-sec); }
    .leyenda > span { display: inline-flex; align-items: center; gap: 0.4rem; }
    .muestra { width: 0.9rem; height: 0.6rem; border-radius: var(--r-full); }
    .muestra.crm { background: var(--acento); }
    .muestra.meta { background: color-mix(in srgb, var(--acento) 42%, var(--superficie)); }
    .notas { margin: 0; padding-left: var(--e-5); display: flex; flex-direction: column; gap: 0.2rem; }
    /* En celular, las dos cifras van debajo del nombre de la etapa. */
    @media (max-width: 640px) {
      .recorrido.con-meta li { grid-template-columns: minmax(0, 1fr) auto; }
      .recorrido.con-meta .etiqueta { grid-row: auto; grid-column: 1 / -1; }
    }
    table { width: 100%; font-size: 0.875rem; border-collapse: collapse; }
    th, td { padding: var(--e-1) var(--e-2); text-align: left; border-bottom: 1px solid var(--borde); }
    th.num, td.num { text-align: right; }
  `,
})
export class EmbudoCampanaVista {
  private readonly api = inject(CampanasApi);
  private reloj: ReturnType<typeof setInterval> | null = null;

  readonly campanaId = input.required<string>();

  protected readonly pasos = PASOS;
  protected readonly tasa = tasa;
  protected readonly conDatosDeMeta = conDatosDeMeta;
  protected readonly embudo = signal<EmbudoCampana | null>(null);
  protected readonly recorrido = signal<RecorridoCampana | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly errorRecorrido = signal<string | null>(null);
  protected readonly cargando = signal(false);
  /** Qué se mira del recorrido: null = toda la campaña / todas las versiones. */
  protected readonly varianteId = signal<string | null>(null);
  protected readonly version = signal<number | null>(null);

  /**
   * Las landings que se pueden mirar solas: con visitas en el CRM o con lo que registró Meta (QA F-03). Una sin nada
   * no suma al total ni se elige aquí: su propia página ya dice «Todavía no hay visitas» (medicion-landing.ts).
   */
  protected readonly variantesMedidas = computed(() =>
    (this.recorrido()?.porVariante ?? []).filter(v => v.visitas > 0 || conDatosDeMeta(v.etapas)));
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

  /** «Actualizar ahora» está leyendo y los segundos que faltan para dejar leer otra vez. */
  protected readonly actualizando = signal(false);
  protected readonly espera = signal(0);
  /** Para «hace N min»: se renueva con cada carga. */
  private readonly ahora = signal(new Date());

  protected readonly franja = computed(() => {
    const m = this.recorrido()?.meta;
    return m ? franjaMeta(m, this.ahora(), this.actualizando()) : null;
  });
  /** La landing elegida (o la campaña) se compara con Meta: hay lectura y no se mira una sola versión. */
  protected readonly comparar = computed(() => {
    const m: MetaCampana | null | undefined = this.recorrido()?.meta;
    if (!m || m.estado === 'SIN_PIXEL' || this.version() !== null) return false;
    const v = this.varianteElegida();
    const estado = v ? this.recorrido()?.porVariante.find((x) => x.varianteId === v.varianteId)?.meta?.estado : null;
    return !estado || !['PRUEBA', 'ANTES', 'SIN_MEDICION', 'SIN_PIXEL'].includes(estado);
  });
  protected readonly hayDatosMeta = computed(() => !!this.recorrido()?.meta?.actualizadoEn);
  /** Por qué alguna landing no se compara con Meta (modo de prueba, publicada antes, sin medición…). */
  protected readonly notas = computed(() => {
    const r = this.recorrido();
    if (!r?.meta) return [];
    const elegida = this.varianteId();
    return r.porVariante
      .filter((v) => !elegida || v.varianteId === elegida)
      // Las del generador en prueba o de antes, siempre; una sin Pixel, si ya tiene visitas.
      .filter((v) => ['PRUEBA', 'ANTES'].includes(v.meta?.estado ?? '') || v.visitas > 0)
      .map((v) => notaDeLanding(v.nombre, v.meta))
      .filter(Boolean);
  });

  constructor() {
    effect(() => {
      this.campanaId();
      void this.cargar();
    });
    inject(DestroyRef).onDestroy(() => this.pararReloj());
  }

  /**
   * Lee en ese momento los Pixel de la campaña y recarga lo del CRM. Después espera 60 s antes de dejar leer otra
   * vez (el CRM tampoco vuelve a leer un Pixel leído hace menos).
   */
  protected async actualizarAhora(): Promise<void> {
    if (this.actualizando() || this.espera() > 0) return;
    const id = this.campanaId();
    this.actualizando.set(true);
    this.errorRecorrido.set(null);
    const [embudo, recorrido] = await Promise.allSettled([this.api.embudo(id), this.api.actualizarMeta(id)]);
    if (id === this.campanaId()) {
      if (embudo.status === 'fulfilled') this.embudo.set(embudo.value);
      if (recorrido.status === 'fulfilled') this.recorrido.set(recorrido.value);
      else this.errorRecorrido.set(errorLegible(recorrido.reason, 'No se pudo leer lo que registró Meta.'));
    }
    this.ahora.set(new Date());
    this.actualizando.set(false);
    this.esperar(ESPERA_ACTUALIZAR_S);
  }

  private esperar(segundos: number): void {
    this.pararReloj();
    this.espera.set(segundos);
    this.reloj = setInterval(() => {
      const resto = this.espera() - 1;
      this.espera.set(Math.max(0, resto));
      if (resto <= 0) this.pararReloj();
    }, 1000);
  }

  private pararReloj(): void {
    if (this.reloj) clearInterval(this.reloj);
    this.reloj = null;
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
    this.ahora.set(new Date());
    this.cargando.set(false);
  }
}
