import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import {
  CuentaAuto,
  ETAPAS_EMBUDO,
  EmbudoPublicacion,
  EtapaEmbudo,
  FalloRedesAuto,
  Publicacion,
  RedesAutoApi,
  nombreRed,
} from '../../../core/redes-auto/redes-auto-api';
import { FilaBarra, GraficoBarras } from '../../../shared/graficos/barras-embudo';
import { miles, porcentaje } from '../../../shared/numeros';
import { EstadoVacio } from '../../../shared/ui/estado-vacio';

export const PERIODOS_EMBUDO = [7, 30, 90] as const;
const ORDEN = ['COMENTARIO', 'DM', 'WHATSAPP', 'INSCRIPCION', 'ASISTENCIA'];

/** Las etapas en su orden, con las que el CRM no mandó como «pendiente» (sin cifra, nunca un cero inventado). */
export function filasDeEmbudo(etapas: readonly EtapaEmbudo[]): FilaBarra[] {
  const por = new Map(etapas.map((e) => [e.etapa, e.personas]));
  return ORDEN.map((clave) => {
    const v = por.get(clave);
    return { etiqueta: ETAPAS_EMBUDO[clave], valor: v ?? null, pendiente: v == null };
  });
}

/** Del día de hoy (Lima, por la fecha local del navegador) hacia atrás: `AAAA-MM-DD`. */
export function rangoDe(dias: number, hoy = new Date()): { desde: string; hasta: string } {
  const f = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
  const desde = new Date(hoy);
  desde.setDate(desde.getDate() - dias);
  return { desde: f(desde), hasta: f(hoy) };
}

/** De cuántas personas que comentaron pasaron a cada etapa: la lectura que el equipo necesita. */
export function pasosLegibles(filas: readonly FilaBarra[]): { etiqueta: string; texto: string }[] {
  const base = filas[0]?.valor;
  return filas.slice(1).map((f) => ({
    etiqueta: f.etiqueta,
    texto:
      f.valor == null || base == null || base <= 0
        ? 'Todavía sin dato'
        : `${miles(f.valor)} de ${miles(base)} · ${porcentaje(Math.round((f.valor / base) * 1000) / 10)}`,
  }));
}

/**
 * Redes ▸ Automatizaciones ▸ **Embudo** (spec 014, US4, fase 3): por publicación, cuántas personas comentaron,
 * recibieron el mensaje, pasaron a WhatsApp, se inscribieron y asistieron.
 */
@Component({
  selector: 'app-auto-embudo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GraficoBarras, EstadoVacio],
  template: `
    <div class="filtros">
      <label>
        <span class="etiqueta">Cuenta (para buscar la publicación)</span>
        <select (change)="elegirCuenta($any($event.target).value)">
          <option value="">Todas las cuentas</option>
          @for (c of cuentas(); track c.id) { <option [value]="c.id">{{ nombreRed(c.red) }} · @{{ c.usuario }}</option> }
        </select>
      </label>
      <label>
        <span class="etiqueta">Publicación</span>
        <select [disabled]="!cuenta()" (change)="elegirPublicacion($any($event.target).value)">
          <option value="">Todas las publicaciones</option>
          @for (p of publicaciones(); track p.id) { <option [value]="p.id">{{ p.titulo }}</option> }
        </select>
      </label>
      <div class="periodos" role="group" aria-label="Periodo">
        @for (d of periodos; track d) {
          <button type="button" class="chip" [class.activo]="dias() === d" [attr.aria-pressed]="dias() === d" (click)="elegirDias(d)">
            {{ d }} días
          </button>
        }
      </div>
    </div>

    @if (error(); as e) {
      <p class="error" role="alert">{{ e }} <button type="button" (click)="cargar()">Reintentar</button></p>
    } @else if (cargando() && !etapas().length) {
      <p class="cargando" role="status">Calculando el embudo…</p>
    } @else if (!hayDatos()) {
      <app-estado-vacio titulo="Todavía no hay movimiento en este periodo" texto="Aparecerá cuando alguien comente en una publicación con regla." icono="metricas" />
    } @else {
      <section class="grafico" aria-label="Embudo" [attr.aria-busy]="cargando()">
        <app-grafico-barras [filas]="filas()" etiqueta="Embudo de la publicación" modo="embudo" />
        <ul class="pasos" aria-label="De cuántas personas pasaron">
          @for (p of pasos(); track p.etiqueta) {
            <li><span>{{ p.etiqueta }}</span> <b class="num">{{ p.texto }}</b></li>
          }
        </ul>
      </section>
      @if (!publicacion() && porPublicacion().length > 1) {
        <section class="por-publicacion" aria-label="Embudo de cada publicación">
          <h3>Publicación por publicación</h3>
          <table>
            <thead>
              <tr><th scope="col">Publicación</th>
                @for (e of columnas; track e) { <th scope="col" class="num">{{ nombreEtapa(e) }}</th> }
              </tr>
            </thead>
            <tbody>
              @for (p of porPublicacion(); track p.id) {
                <tr>
                  <th scope="row" [title]="p.titulo || p.id">{{ p.titulo || 'Publicación sin título' }}</th>
                  @for (e of columnas; track e) { <td class="num">{{ cifra(p, e) }}</td> }
                </tr>
              }
            </tbody>
          </table>
        </section>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .filtros { display: flex; flex-wrap: wrap; align-items: flex-end; gap: var(--e-4); margin-bottom: var(--e-4); }
    label { display: grid; gap: var(--e-1); }
    .filtros select { min-width: 15rem; max-width: 22rem; }
    .periodos { display: flex; gap: var(--e-2); }
    .cargando { color: var(--texto-sec); }
    .error { padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--mal-fondo); color: var(--mal-texto); font-weight: 550; }
    .grafico { padding: var(--e-5); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); display: grid; gap: var(--e-4); }
    .pasos { list-style: none; margin: 0; padding: var(--e-3) 0 0; border-top: 1px solid var(--borde); display: grid; gap: var(--e-2); font-size: var(--fs-sm); }
    .por-publicacion { margin-top: var(--e-5); padding: var(--e-5); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); overflow-x: auto; }
    .por-publicacion h3 { margin: 0 0 var(--e-3); font-size: var(--fs-md); }
    table { width: 100%; border-collapse: collapse; font-size: var(--fs-sm); }
    th, td { padding: var(--e-2) var(--e-3); border-bottom: 1px solid var(--borde); text-align: left; }
    thead th { font-size: var(--fs-xs); color: var(--texto-sec); font-weight: 600; }
    tbody th { max-width: 20rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-weight: 600; }
    .num { text-align: right; font-variant-numeric: tabular-nums; }
    .pasos li { display: flex; justify-content: space-between; gap: var(--e-3); flex-wrap: wrap; }
  `,
})
export class EmbudoAuto implements OnInit {
  private readonly api = inject(RedesAutoApi);

  protected readonly periodos = PERIODOS_EMBUDO;
  protected readonly columnas = ORDEN;
  protected nombreEtapa = (e: string) => ETAPAS_EMBUDO[e] ?? e;
  protected cifra(p: EmbudoPublicacion, etapa: string): string {
    const v = p.etapas.find((x) => x.etapa === etapa)?.personas;
    return v == null ? '—' : miles(v);
  }
  protected readonly nombreRed = nombreRed;
  protected readonly cuentas = signal<CuentaAuto[]>([]);
  protected readonly publicaciones = signal<Publicacion[]>([]);
  protected readonly cuenta = signal('');
  protected readonly publicacion = signal('');
  protected readonly dias = signal<number>(30);
  protected readonly etapas = signal<EtapaEmbudo[]>([]);
  protected readonly porPublicacion = signal<EmbudoPublicacion[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  private consulta = 0;

  protected readonly filas = computed(() => filasDeEmbudo(this.etapas()));
  protected readonly pasos = computed(() => pasosLegibles(this.filas()));
  protected readonly hayDatos = computed(() => (this.etapas().find((e) => e.etapa === 'COMENTARIO')?.personas ?? 0) > 0);

  ngOnInit(): void {
    void this.api.cuentas().then((c) => this.cuentas.set(c)).catch(() => undefined);
    void this.cargar();
  }

  protected elegirCuenta(id: string): void {
    this.cuenta.set(id);
    this.publicacion.set('');
    this.publicaciones.set([]);
    if (id) void this.api.publicaciones(id).then((p) => this.cuenta() === id && this.publicaciones.set(p)).catch(() => undefined);
    void this.cargar();
  }

  protected elegirPublicacion(id: string): void {
    this.publicacion.set(id);
    void this.cargar();
  }

  protected elegirDias(d: number): void {
    this.dias.set(d);
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    const yo = ++this.consulta;
    this.cargando.set(true);
    try {
      const { desde, hasta } = rangoDe(this.dias());
      const r = await this.api.embudo(this.cuenta() || null, this.publicacion() || null, desde, hasta);
      if (yo !== this.consulta) return;
      this.etapas.set(r?.etapas ?? []);
      this.porPublicacion.set(r?.publicaciones ?? []);
      this.error.set(null);
    } catch (e) {
      if (yo !== this.consulta) return;
      this.error.set(e instanceof FalloRedesAuto ? e.message : 'No se pudo calcular.');
    } finally {
      if (yo === this.consulta) this.cargando.set(false);
    }
  }
}
