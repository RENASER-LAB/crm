import { Component, effect, inject, input, output, signal, untracked } from '@angular/core';
import { ETIQUETA_TIPO, Material, MaterialApi, TipoMaterial } from '../../core/material/material-api';

/**
 * Elige una pieza de la biblioteca de la marca (spec 040) para una publicación o una lección (spec 044). Solo ofrece las
 * activas de los tipos que se piden; no sube nada: para eso está la biblioteca.
 */
@Component({
  selector: 'app-selector-pieza',
  template: `
    <label class="campo">
      <span class="etiqueta">Pieza de la biblioteca</span>
      <select name="pieza" [disabled]="cargando()" (change)="cambio.emit($any($event.target).value || null)">
        <option value="" [selected]="!valor()">{{ cargando() ? 'Cargando…' : 'Sin pieza' }}</option>
        @for (m of piezas(); track m.id) { <option [value]="m.id" [selected]="m.id === valor()">{{ etiqueta(m) }}</option> }
      </select>
      @if (error()) { <small class="error" role="alert">No se pudo cargar la biblioteca.</small> }
      @else if (!cargando() && !piezas().length) { <small class="muted">La marca no tiene piezas de este tipo. Súbelas en su biblioteca.</small> }
    </label>
  `,
  styles: `:host { display: block; } .campo { display: grid; gap: 0.25rem; } .error { color: var(--peligro); }`,
})
export class SelectorPieza {
  private readonly api = inject(MaterialApi);

  readonly marcaId = input.required<string>();
  readonly tipos = input<readonly TipoMaterial[]>(['IMAGEN', 'VIDEO', 'AUDIO', 'PDF']);
  readonly valor = input<string | null>(null);
  readonly cambio = output<string | null>();

  protected readonly piezas = signal<Material[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal(false);

  constructor() {
    effect(() => {
      const marca = this.marcaId();
      untracked(() => void this.cargar(marca));
    });
  }

  protected etiqueta(m: Material): string {
    return `${m.nombre} (${ETIQUETA_TIPO[m.tipo].toLowerCase()})`;
  }

  private async cargar(marca: string): Promise<void> {
    this.cargando.set(true);
    this.error.set(false);
    try {
      const pagina = await this.api.listar(marca, { tipo: '', estado: 'activas', q: '', pagina: 0 });
      this.piezas.set(pagina.items.filter((m) => this.tipos().includes(m.tipo)));
    } catch {
      this.error.set(true);
    } finally {
      this.cargando.set(false);
    }
  }
}
