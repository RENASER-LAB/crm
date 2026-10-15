import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { OpcionCampana, OpcionesCampana } from '../../../core/redes-auto/opciones-campana';
import { FalloRedesAuto, NOMBRE_RED, Puente, REDES_AUTO, RedAuto, RedesAutoApi } from '../../../core/redes-auto/redes-auto-api';
import { EventosStore } from '../../../core/eventos/eventos-store';
import { miles } from '../../../shared/numeros';
import { EstadoVacio } from '../../../shared/ui/estado-vacio';

/**
 * Redes ▸ Automatizaciones ▸ **Enlace y QR** (spec 014, US7, FR-038): para cualquier red, y sobre todo para TikTok, que
 * no deja mandar mensajes, un enlace a WhatsApp con el código de la campaña y su QR. Dice cuántas personas entraron
 * por ahí.
 */
@Component({
  selector: 'app-auto-puente',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EstadoVacio],
  template: `
    <p class="intro">
      Pega este enlace en la biografía o en un video, o imprime el QR. Quien lo use cae en nuestro WhatsApp ya con el
      código de la campaña.
    </p>

    <div class="selectores">
      <label>
        <span class="etiqueta">Campaña</span>
        <select [value]="campana()" (change)="elegirCampana($any($event.target).value)" [disabled]="cargandoCampanas()">
          <option value="">{{ cargandoCampanas() ? 'Cargando campañas…' : 'Elige una campaña…' }}</option>
          @for (c of campanas(); track c.id) { <option [value]="c.id" [selected]="c.id === campana()">{{ c.nombre }}</option> }
        </select>
      </label>
      <label>
        <span class="etiqueta">Para poner en</span>
        <select [value]="red()" (change)="elegirRed($any($event.target).value)">
          @for (r of redes; track r) { <option [value]="r" [selected]="r === red()">{{ nombreRed[r] }}</option> }
        </select>
      </label>
    </div>

    @if (error(); as e) {
      <p class="error" role="alert">{{ e }} <button type="button" (click)="cargar()">Reintentar</button></p>
    } @else if (!campana()) {
      <app-estado-vacio titulo="Elige una campaña" texto="Verás aquí el enlace, el QR y cuántas personas entraron por él." icono="enlace" />
    } @else if (cargando()) {
      <p class="cargando" role="status">Preparando el enlace…</p>
    } @else if (puente(); as p) {
      <section class="resultado" aria-label="Enlace y QR">
        <div class="enlace">
          <label>
            <span class="etiqueta">Enlace a WhatsApp</span>
            <input type="text" readonly [value]="p.enlace" (focus)="$any($event.target).select()" />
          </label>
          <button type="button" class="primary" (click)="copiar(p.enlace)">{{ copiado() ? 'Copiado' : 'Copiar enlace' }}</button>
          <p class="entradas">
            @if (p.entradas != null) { <b class="num">{{ miles(p.entradas) }}</b> {{ p.entradas === 1 ? 'persona entró' : 'personas entraron' }} por este enlace. }
            @else { Todavía no hay conteo de entradas. }
          </p>
        </div>
        @if (qr(); as src) {
          <figure class="qr">
            <img [src]="src" alt="Código QR que abre WhatsApp con el código de la campaña" width="200" height="200" />
            <a class="boton-enlace" [href]="src" [download]="'qr-' + campana() + '.png'">Descargar QR</a>
          </figure>
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; }
    .intro { margin: 0 0 var(--e-4); color: var(--texto-sec); max-width: 56ch; }
    .selectores { display: flex; flex-wrap: wrap; gap: var(--e-4); margin-bottom: var(--e-4); }
    label { display: grid; gap: var(--e-1); }
    .selectores select { min-width: 16rem; }
    .cargando { color: var(--texto-sec); }
    .error { padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--mal-fondo); color: var(--mal-texto); font-weight: 550; }
    .resultado { display: flex; flex-wrap: wrap; gap: var(--e-5); align-items: flex-start; padding: var(--e-5); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); }
    .enlace { display: grid; gap: var(--e-3); flex: 1 1 22rem; min-width: 0; }
    .enlace input { width: 100%; font-variant-numeric: tabular-nums; }
    .entradas { margin: 0; color: var(--texto-sec); }
    .entradas .num { color: var(--texto); font-size: var(--fs-lg); }
    .qr { margin: 0; display: grid; gap: var(--e-2); justify-items: center; }
    .qr img { border: 1px solid var(--borde); border-radius: var(--r-md); background: #fff; padding: var(--e-2); }
  `,
})
export class PuenteAuto implements OnInit {
  private readonly api = inject(RedesAutoApi);
  private readonly opciones = inject(OpcionesCampana);
  private readonly eventos = inject(EventosStore);

  protected readonly redes = REDES_AUTO.filter((r) => r !== 'messenger');
  protected readonly nombreRed = NOMBRE_RED;
  protected readonly miles = miles;

  protected readonly campanas = signal<OpcionCampana[]>([]);
  protected readonly cargandoCampanas = signal(true);
  protected readonly campana = signal('');
  protected readonly red = signal<RedAuto>('tiktok');
  protected readonly puente = signal<Puente | null>(null);
  protected readonly cargando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly copiado = signal(false);
  protected readonly qr = computed(() => {
    const png = this.puente()?.qr_png;
    return png ? `data:image/png;base64,${png}` : null;
  });
  private consulta = 0;

  ngOnInit(): void {
    void this.cargarCampanas();
  }

  private async cargarCampanas(): Promise<void> {
    try {
      // La lista de eventos puede tardar un momento en llegar: se espera a que esté.
      const lista = await this.eventosListos();
      this.campanas.set(await this.opciones.deEventos(lista));
    } finally {
      this.cargandoCampanas.set(false);
    }
  }

  private async eventosListos(): Promise<readonly { id: string; nombre: string }[]> {
    for (let i = 0; i < 50 && this.eventos.eventos.isLoading(); i++) await new Promise((r) => setTimeout(r, 100));
    return this.eventos.eventos.value() ?? [];
  }

  protected elegirCampana(id: string): void {
    this.campana.set(id);
    void this.cargar();
  }

  protected elegirRed(r: string): void {
    this.red.set(r as RedAuto);
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    const campana = this.campana();
    this.copiado.set(false);
    if (!campana) {
      this.puente.set(null);
      return;
    }
    const yo = ++this.consulta;
    this.cargando.set(true);
    this.error.set(null);
    try {
      const p = await this.api.puente(campana, this.red());
      if (yo === this.consulta) this.puente.set(p);
    } catch (e) {
      if (yo === this.consulta) this.error.set(e instanceof FalloRedesAuto ? e.message : 'No se pudo preparar el enlace.');
    } finally {
      if (yo === this.consulta) this.cargando.set(false);
    }
  }

  protected async copiar(enlace: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(enlace);
      this.copiado.set(true);
      setTimeout(() => this.copiado.set(false), 2000);
    } catch {
      this.error.set('Este navegador no dejó copiar. Selecciona el enlace y cópialo a mano.');
    }
  }
}
