import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { Marca, MarcasApi } from '../../core/marcas/marcas';
import {
  EstadoTestimonio, FiltroTestimonios, PermisoTestimonio, Testimonio, TestimoniosApi, ETIQUETA_ESTADO_TESTIMONIO, ETIQUETA_PERMISO, errorDeTestimonio,
} from '../../core/testimonios/testimonios-api';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { TarjetaTestimonio } from './tarjeta-testimonio';

const SIN_FILTRO: FiltroTestimonios = { marcaId: '', permiso: '', programa: '', campanaId: '', estado: '' };

/**
 * `/testimonios` (spec 044, G8): el banco de testimonios para usarlos como prueba social. Por defecto solo los que la persona
 * dejó usar (con su nombre o anónimos); «Sin permiso (solo equipo)» lo ve únicamente quien administra la marca. Sin teléfonos.
 */
@Component({
  selector: 'app-banco-testimonios',
  imports: [TarjetaTestimonio, EstadoVacio],
  template: `
    <header class="page-head">
      <h1>Testimonios</h1>
      <p class="muted">Lo que cuentan quienes pasaron por los eventos, con su permiso.</p>
    </header>

    <div class="card filtros" role="search" aria-label="Filtros">
      <label>Marca
        <select name="marca" (change)="poner('marcaId', $any($event.target).value)">
          <option value="">Todas</option>
          @for (m of marcas(); track m.id) { <option [value]="m.id">{{ m.nombre }}</option> }
        </select>
      </label>
      <label>Permiso
        <select name="permiso" (change)="poner('permiso', $any($event.target).value)">
          <option value="">Con permiso</option>
          <option value="CON_NOMBRE">{{ permisos.CON_NOMBRE }}</option>
          <option value="ANONIMO">{{ permisos.ANONIMO }}</option>
          @if (puedeVerSinPermiso()) { <option value="SIN_PERMISO">Sin permiso (solo equipo)</option> }
        </select>
      </label>
      <label>Programa <input type="text" name="programa" [value]="filtro().programa" (input)="poner('programa', $any($event.target).value)" /></label>
      <label>Campaña
        <select name="campana" (change)="poner('campanaId', $any($event.target).value)">
          <option value="">Todas</option>
          @for (c of campanas(); track c[0]) { <option [value]="c[0]">{{ c[1] }}</option> }
        </select>
      </label>
      <label>Estado
        <select name="estado" (change)="poner('estado', $any($event.target).value)">
          <option value="">Todos</option>
          @for (e of estados; track e[0]) { <option [value]="e[0]">{{ e[1] }}</option> }
        </select>
      </label>
    </div>

    @if (errorCarga(); as e) {
      <p class="card vacio" role="alert">{{ e }} <button type="button" class="enlace" (click)="cargar()">Reintentar</button></p>
    } @else if (cargando() && !cargado()) {
      <p class="card vacio" role="status">Cargando los testimonios…</p>
    } @else if (!items().length) {
      <app-estado-vacio titulo="No hay testimonios" texto="Cuando alguien cuente su cambio y dé su permiso, aparecerá aquí." />
    } @else {
      <div class="rejilla">
        @for (t of items(); track t.id) {
          <app-tarjeta-testimonio [t]="t" (cambiado)="reemplazar($event)" (retirado)="quitar($event)" />
        }
      </div>
    }
  `,
  styles: `
    :host { display: block; }
    .filtros { display: flex; flex-wrap: wrap; gap: var(--e-3); padding: var(--e-3); margin-bottom: var(--e-3); }
    .filtros label { display: grid; gap: 0.25rem; font-size: var(--fs-sm); }
    .rejilla { display: grid; gap: var(--e-3); grid-template-columns: repeat(auto-fill, minmax(min(100%, 22rem), 1fr)); }
    .vacio { padding: var(--e-4); }
    .enlace { border: 0; background: none; padding: 0; color: var(--acento-texto); font-weight: 600; text-decoration: underline; cursor: pointer; }
  `,
})
export class BancoTestimonios {
  private readonly api = inject(TestimoniosApi);
  private readonly marcasApi = inject(MarcasApi);

  protected readonly permisos = ETIQUETA_PERMISO;
  protected readonly estados = Object.entries(ETIQUETA_ESTADO_TESTIMONIO) as [EstadoTestimonio, string][];
  protected readonly filtro = signal<FiltroTestimonios>({ ...SIN_FILTRO });
  protected readonly marcas = signal<Marca[]>([]);
  protected readonly items = signal<Testimonio[]>([]);
  protected readonly puedeVerSinPermiso = signal(false);
  protected readonly cargando = signal(false);
  protected readonly cargado = signal(false);
  protected readonly errorCarga = signal<string | null>(null);
  /** Las campañas que han salido en la lista (id → nombre): el filtro se arma con lo que hay, sin pedir otra lista. */
  private readonly conocidas = signal<Map<string, string>>(new Map());
  protected readonly campanas = computed(() => [...this.conocidas()].sort((a, b) => a[1].localeCompare(b[1], 'es')));

  constructor() {
    void this.marcasApi.listar().then((m) => this.marcas.set(m.filter((x) => !x.archivada))).catch(() => undefined);
    effect(() => {
      this.filtro();
      untracked(() => void this.cargar());
    });
  }

  protected poner<K extends keyof FiltroTestimonios>(campo: K, valor: string): void {
    this.filtro.update((f) => ({ ...f, [campo]: valor as FiltroTestimonios[K] }));
  }

  protected async cargar(): Promise<void> {
    const f = this.filtro();
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      const b = await this.api.listar(f);
      if (f !== this.filtro()) return; // se cambió un filtro mientras tanto
      this.items.set(b.items);
      this.puedeVerSinPermiso.set(b.puedeVerSinPermiso);
      this.conocidas.update((m) => {
        const n = new Map(m);
        for (const t of b.items) if (t.campanaId && t.campanaNombre) n.set(t.campanaId, t.campanaNombre);
        return n;
      });
      this.cargado.set(true);
    } catch (e) {
      this.errorCarga.set(errorDeTestimonio(e));
    } finally {
      this.cargando.set(false);
    }
  }

  protected reemplazar(nuevo: Testimonio): void {
    this.items.update((l) => l.map((t) => (t.id === nuevo.id ? nuevo : t)));
  }

  protected quitar(id: string): void {
    this.items.update((l) => l.filter((t) => t.id !== id));
  }
}
