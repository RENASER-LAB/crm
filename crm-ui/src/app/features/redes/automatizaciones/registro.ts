import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import {
  CuentaAuto,
  FalloRedesAuto,
  FiltroInteracciones,
  Interaccion,
  RedesAutoApi,
  ResultadoInteraccion,
  accionSugerida,
  motivoLegible,
  nombreRed,
  piernaPrivadaLegible,
  piernaPublicaLegible,
  resultadoLegible,
} from '../../../core/redes-auto/redes-auto-api';
import { formatoFechaHora } from '../../../shared/fechas';
import { haceCuanto } from '../../../shared/numeros';
import { EstadoVacio } from '../../../shared/ui/estado-vacio';
import { Etiqueta } from '../../../shared/ui/etiqueta';

/**
 * Redes ▸ Automatizaciones ▸ **Registro** (spec 014, US4, SC-006): «comenté y no me respondió». Se busca la persona o
 * el comentario y se lee el porqué en palabras llanas, con lo que se puede hacer. Sin reenvío a ciegas: si no se sabe
 * si el mensaje salió, no se ofrece mandarlo otra vez.
 */
@Component({
  selector: 'app-auto-registro',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Etiqueta, EstadoVacio],
  template: `
    <form class="filtros" role="search" aria-label="Buscar en el registro" (submit)="$event.preventDefault(); buscarYa()">
      <label class="busca">
        <span class="sr-only">Buscar por usuario o comentario</span>
        <input type="search" [value]="q()" (input)="escribir($any($event.target).value)" placeholder="Busca un usuario o parte del comentario" aria-label="Buscar por usuario o comentario" />
      </label>
      <label>
        <span class="sr-only">Cuenta</span>
        <select (change)="poner('cuenta', $any($event.target).value)" aria-label="Cuenta">
          <option value="">Todas las cuentas</option>
          @for (c of cuentas(); track c.id) { <option [value]="c.id">{{ nombreRed(c.red) }} · @{{ c.usuario }}</option> }
        </select>
      </label>
      <label>
        <span class="sr-only">Qué pasó</span>
        <select (change)="poner('resultado', $any($event.target).value)" aria-label="Qué pasó">
          <option value="">Todo</option>
          <option value="COINCIDIO">Respondió</option>
          <option value="IGNORADO">No respondió</option>
          <option value="NO_COINCIDIO">No era para una regla</option>
          <option value="DERIVADO">Pasó a una persona</option>
        </select>
      </label>
    </form>

    @if (error(); as e) {
      <p class="mensaje" role="alert">{{ e }} <button type="button" (click)="cargar()">Reintentar</button></p>
    } @else if (cargando() && !items().length) {
      <p class="cargando" role="status">Cargando el registro…</p>
    } @else if (!items().length) {
      <app-estado-vacio
        [titulo]="hayFiltro() ? 'No encontramos nada con esa búsqueda' : 'Todavía no hay movimientos'"
        [texto]="hayFiltro() ? 'Prueba con otro nombre, otra parte del comentario o quita los filtros.' : 'Cuando alguien comente en una publicación con regla, aparecerá aquí con el motivo de lo que se hizo.'"
        icono="buscar"
      />
    } @else {
      <ul class="filas" aria-label="Movimientos" [attr.aria-busy]="cargando()">
        @for (i of items(); track i.id) {
          <li class="fila" [attr.data-resultado]="i.resultado">
            <div class="cabeza">
              <strong class="persona">{{ quien(i) }}</strong>
              @if (cuentaDe(i); as c) { <span class="cuenta">{{ c }}</span> }
              <app-etiqueta [texto]="resultado(i).texto" [tono]="resultado(i).tono" />
              <time class="cuando" [attr.datetime]="i.ocurrio_en" [title]="fecha(i.ocurrio_en)">{{ hace(i.ocurrio_en) }}</time>
            </div>
            @if (i.publicacion_titulo || i.publicacion_externa) {
              <p class="publicacion">En: <span>{{ i.publicacion_titulo || ('la publicación ' + i.publicacion_externa) }}</span></p>
            }
            @if (i.texto) { <p class="texto" [title]="i.texto">«{{ i.texto }}»</p> }
            <p class="motivo"><b>Por qué:</b> {{ motivo(i) }}</p>
            <p class="piernas">
              @if (publica(i); as p) { <app-etiqueta [texto]="p.texto" [tono]="p.tono" /> }
              @if (privada(i); as p) { <app-etiqueta [texto]="p.texto" [tono]="p.tono" /> }
            </p>
            @if (sugerida(i); as s) { <p class="sugerida"><b>Qué hacer:</b> {{ s }}</p> }
          </li>
        }
      </ul>
      <p class="pie">Se muestran los movimientos más recientes.</p>
    }
  `,
  styles: `
    :host { display: block; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    .filtros { display: flex; flex-wrap: wrap; gap: var(--e-2); margin-bottom: var(--e-4); }
    .busca { flex: 1 1 18rem; }
    .busca input { width: 100%; }
    .cargando, .pie { color: var(--texto-sec); font-size: var(--fs-sm); }
    .mensaje { padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--mal-fondo); color: var(--mal-texto); font-weight: 550; }
    .filas { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila { display: grid; gap: var(--e-1); padding: var(--e-3) var(--e-4); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); min-height: 3rem; }
    .cabeza { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .cuenta { font-size: var(--fs-xs); color: var(--texto-sec); }
    .cuando { margin-left: auto; font-size: var(--fs-xs); color: var(--texto-sec); font-variant-numeric: tabular-nums; }
    .texto { margin: 0; overflow-wrap: anywhere; white-space: pre-wrap; max-height: 4.5rem; overflow: hidden; }
    .motivo, .sugerida { margin: 0; font-size: var(--fs-sm); }
    .publicacion { margin: 0; font-size: var(--fs-xs); color: var(--texto-sec); }
    .publicacion span { overflow-wrap: anywhere; }
    .sugerida { color: var(--info-texto); }
    .piernas { margin: 0; display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .piernas:empty { display: none; }
  `,
})
export class RegistroAuto implements OnInit {
  private readonly api = inject(RedesAutoApi);

  protected readonly cuentas = signal<CuentaAuto[]>([]);
  protected readonly items = signal<Interaccion[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly q = signal('');
  private readonly filtro = signal<FiltroInteracciones>({});
  private espera: ReturnType<typeof setTimeout> | undefined;
  /** Una respuesta tardía de una consulta vieja no pisa la nueva. */
  private consulta = 0;

  protected nombreRed = nombreRed;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.espera));
  }

  ngOnInit(): void {
    void this.api.cuentas().then((c) => this.cuentas.set(c)).catch(() => undefined);
    void this.cargar();
  }

  protected hayFiltro(): boolean {
    const f = this.filtro();
    return !!(f.cuenta || f.resultado || f.q?.trim());
  }

  protected poner(campo: 'cuenta' | 'resultado', valor: string): void {
    this.filtro.update((f) => ({ ...f, [campo]: valor as ResultadoInteraccion }));
    void this.cargar();
  }

  protected escribir(texto: string): void {
    this.q.set(texto);
    clearTimeout(this.espera);
    this.espera = setTimeout(() => this.buscarYa(), 350);
  }

  protected buscarYa(): void {
    clearTimeout(this.espera);
    this.filtro.update((f) => ({ ...f, q: this.q() }));
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    const yo = ++this.consulta;
    this.cargando.set(true);
    try {
      const lista = await this.api.interacciones(this.filtro());
      if (yo !== this.consulta) return;
      this.items.set(lista);
      this.error.set(null);
    } catch (e) {
      if (yo !== this.consulta) return;
      this.error.set(e instanceof FalloRedesAuto ? e.message : 'No se pudo cargar el registro.');
    } finally {
      if (yo === this.consulta) this.cargando.set(false);
    }
  }

  protected tipo = (i: Interaccion) => (i.tipo === 'DM' || i.tipo === 'MENSAJE' ? 'Mensaje privado recibido' : 'Comentario');
  /** «@rosa_ig · Comentario»: quién escribió (su usuario público) y qué hizo. */
  protected quien = (i: Interaccion) => (i.usuario ? `@${i.usuario} · ${this.tipo(i)}` : this.tipo(i));
  protected cuentaDe(i: Interaccion): string | null {
    const c = this.cuentas().find((x) => x.id === i.cuenta_id);
    return c ? `${nombreRed(c.red)} @${c.usuario}` : null;
  }
  protected resultado = (i: Interaccion) => resultadoLegible(i.resultado);
  protected motivo = (i: Interaccion) => motivoLegible(i.motivo);
  protected publica = (i: Interaccion) => piernaPublicaLegible(i.pierna_publica);
  protected privada = (i: Interaccion) => piernaPrivadaLegible(i.pierna_privada);
  protected sugerida = (i: Interaccion) => accionSugerida(i);
  protected hace = (iso: string) => haceCuanto(iso);
  protected fecha = (iso: string) => formatoFechaHora(iso);
}
