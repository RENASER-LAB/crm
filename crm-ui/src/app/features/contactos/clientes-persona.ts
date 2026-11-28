import { Component, computed, effect, inject, input, resource, signal, untracked } from '@angular/core';
import { ClienteDePersona, ClientesApi, LIMITES_CLIENTES, errorDeClientes, errorDeFechaCompra } from '../../core/clientes/clientes-api';
import { MarcasApi } from '../../core/marcas/marcas';
import { formatoDia } from '../../shared/fechas';
import { Etiqueta } from '../../shared/ui/etiqueta';

interface Editor {
  marcaId: string;
  programa: string;
  compradoEn: string;
  nota: string;
}

/**
 * «Cliente» en la ficha (spec 040, FR-34, FR-35, FR-47): por cada marca, los programas que compró esta persona. Se agrega, se
 * cambia (repetir marca y programa actualiza esa fila) y se quita; quitarla la deja como lead y pide confirmar antes.
 */
@Component({
  selector: 'app-clientes-persona',
  imports: [Etiqueta],
  template: `
    <h2 id="t-clientes-persona">Cliente</h2>
    @if (cargando()) {
      <p class="muted" role="status">Cargando…</p>
    } @else if (errorCarga()) {
      <p class="muted" role="alert">No se pudo cargar. <button type="button" class="enlace" (click)="cargar()">Reintentar</button></p>
    } @else {
      <ul class="lista" aria-label="Marcas de las que es cliente">
        @for (c of lista(); track c.id) {
          <li [attr.data-cliente]="c.id">
            <app-etiqueta [texto]="'Cliente · ' + c.programa" tono="ok" />
            <span class="muted peque">{{ c.marca }}@if (c.compradoEn) { · compró el {{ dia(c.compradoEn) }} }@if (c.nota) { · {{ c.nota }} }</span>
            @if (quitando() === c.id) {
              <span class="confirmar" role="group" aria-label="Confirmar">
                ¿Quitarla? Vuelve a ser un lead de {{ c.marca }}; no se borra nada más.
                <button type="button" (click)="quitando.set(null)" [disabled]="ocupado()">No</button>
                <button type="button" class="primary" (click)="quitar(c)" [disabled]="ocupado()">Sí, quitar</button>
              </span>
            } @else {
              <span class="acciones">
                <button type="button" (click)="cambiar(c)" [disabled]="ocupado()">Cambiar</button>
                <button type="button" (click)="quitando.set(c.id)" [disabled]="ocupado()">Quitar</button>
              </span>
            }
          </li>
        } @empty {
          <li class="muted">No figura como cliente de ninguna marca.</li>
        }
      </ul>
      @if (editor(); as e) {
        <form class="editor" novalidate (submit)="$event.preventDefault(); guardar()" aria-label="Marcar como cliente">
          <label class="campo"><span>Marca</span>
            <select name="marcaId" [disabled]="ocupado()" (change)="poner('marcaId', $any($event.target).value)">
              @for (m of marcasActivas(); track m.id) { <option [value]="m.id" [selected]="e.marcaId === m.id">{{ m.nombre }}</option> }
            </select></label>
          <label class="campo"><span>Programa</span>
            <input type="text" name="programa" [maxLength]="limites.programa" [value]="e.programa" (input)="poner('programa', $any($event.target).value)" /></label>
          <label class="campo"><span>Fecha de compra (opcional)</span>
            <input type="date" name="compradoEn" [value]="e.compradoEn" (input)="poner('compradoEn', $any($event.target).value)" /></label>
          <label class="campo"><span>Nota (opcional)</span>
            <input type="text" name="nota" [maxLength]="limites.nota" [value]="e.nota" (input)="poner('nota', $any($event.target).value)" /></label>
          @if (error(); as m) { <p class="error" role="alert">{{ m }}</p> }
          <div class="acciones">
            <button type="submit" class="primary" [disabled]="ocupado()">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
            <button type="button" (click)="editor.set(null)" [disabled]="ocupado()">Cancelar</button>
          </div>
        </form>
      } @else {
        @if (error(); as m) { <p class="error" role="alert">{{ m }}</p> }
        <button type="button" id="marcar-cliente" (click)="nuevo()" [disabled]="!marcasActivas().length">Marcar como cliente</button>
      }
    }
  `,
  styles: `
    :host { display: block; }
    h2 { margin: 0 0 var(--e-3); font-size: var(--fs-md); }
    .lista { list-style: none; margin: 0 0 var(--e-3); padding: 0; display: grid; gap: var(--e-2); }
    li { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .acciones, .confirmar { display: inline-flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .editor { display: grid; gap: var(--e-2); }
    .campo { display: grid; gap: 0.25rem; }
    .peque { font-size: var(--fs-sm); }
    .error { color: var(--peligro); margin: 0; }
  `,
})
export class ClientesPersona {
  private readonly api = inject(ClientesApi);
  private readonly marcasApi = inject(MarcasApi);

  readonly contactoId = input.required<string>();

  protected readonly limites = LIMITES_CLIENTES;
  protected readonly dia = formatoDia;
  protected readonly lista = signal<ClienteDePersona[]>([]);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal(false);
  protected readonly editor = signal<Editor | null>(null);
  protected readonly quitando = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);

  private readonly marcas = resource({ loader: () => this.marcasApi.listar().catch(() => []) });
  protected readonly marcasActivas = computed(() => (this.marcas.hasValue() ? this.marcas.value().filter((m) => !m.archivada) : []));

  constructor() {
    effect(() => {
      this.contactoId();
      untracked(() => void this.cargar());
    });
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(false);
    try {
      this.lista.set(await this.api.deLaPersona(this.contactoId()));
    } catch {
      this.errorCarga.set(true);
    } finally {
      this.cargando.set(false);
    }
  }

  protected nuevo(): void {
    this.error.set(null);
    this.editor.set({ marcaId: this.marcasActivas()[0]?.id ?? '', programa: '', compradoEn: '', nota: '' });
  }

  protected cambiar(c: ClienteDePersona): void {
    this.error.set(null);
    this.editor.set({ marcaId: c.marcaId, programa: c.programa, compradoEn: c.compradoEn ?? '', nota: c.nota ?? '' });
  }

  protected poner(campo: keyof Editor, valor: string): void {
    this.editor.update((e) => (e ? { ...e, [campo]: valor } : e));
  }

  protected async guardar(): Promise<void> {
    const e = this.editor();
    if (!e) return;
    const programa = e.programa.trim();
    if (!e.marcaId) return void this.error.set('Elige la marca.');
    if (!programa) return void this.error.set('Di qué programa compró.');
    const fecha = errorDeFechaCompra(e.compradoEn || null);
    if (fecha) return void this.error.set(fecha);
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.api.marcar(this.contactoId(), { marcaId: e.marcaId, programa, compradoEn: e.compradoEn || null, nota: e.nota.trim() || null });
      this.editor.set(null);
      await this.cargar();
    } catch (x) {
      this.error.set(errorDeClientes(x));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async quitar(c: ClienteDePersona): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.api.quitar(this.contactoId(), c.id);
      this.quitando.set(null);
      await this.cargar();
    } catch (x) {
      this.error.set(errorDeClientes(x));
    } finally {
      this.ocupado.set(false);
    }
  }
}
