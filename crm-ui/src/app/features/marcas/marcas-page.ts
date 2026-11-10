import { Component, computed, inject, resource, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Marca, MarcasApi, mensajeDeError } from '../../core/marcas/marcas';

/**
 * `/marcas`: las marcas de Renaser (Paraíso Renaser, Escuela Renaser, Renaser Consulting, Kelin Merma…) (specs/029, fase 1).
 *
 * Crear, editar, archivar y restaurar. No hay «Eliminar»: una marca con cuentas o con eventos solo se archiva, y conserva su
 * historial. «Abrir» entra a la marca: sus eventos, sus cuentas y sus registros por cuenta (fase 2).
 */
@Component({
  selector: 'app-marcas-page',
  imports: [RouterLink],
  template: `
    <header class="page-head">
      <h1>Marcas</h1>
      <p class="muted intro">
        Cada marca tiene sus cuentas de Meta. Una marca no se elimina: se archiva y conserva su historial.
      </p>
    </header>

    <section class="card formulario" aria-labelledby="titulo-form">
      <h2 id="titulo-form">{{ editando() ? 'Editar marca' : 'Nueva marca' }}</h2>
      <form (submit)="guardar($event)">
        <label>
          <span>Nombre</span>
          <input
            name="nombre"
            aria-label="Nombre de la marca"
            maxlength="80"
            required
            [value]="nombre()"
            (input)="nombre.set($any($event.target).value)"
          />
        </label>
        <label>
          <span>Iniciales <span class="muted">(opcional)</span></span>
          <input
            name="iniciales"
            aria-label="Iniciales"
            maxlength="3"
            [value]="iniciales()"
            (input)="iniciales.set($any($event.target).value)"
          />
        </label>
        <label>
          <span>Color</span>
          <input
            name="color"
            type="color"
            aria-label="Color de la marca"
            [value]="color()"
            (input)="color.set($any($event.target).value)"
          />
        </label>
        <div class="acciones">
          <button type="submit" class="primary" [disabled]="ocupado() || !nombre().trim()">
            {{ editando() ? 'Guardar cambios' : 'Crear marca' }}
          </button>
          @if (editando()) {
            <button type="button" (click)="cancelar()">Cancelar</button>
          }
        </div>
      </form>
    </section>

    @if (error()) {
      <p class="card vacio error" role="alert">{{ error() }}</p>
    }

    @if (lista.error() && !lista.hasValue()) {
      <p class="card vacio error">{{ mensaje(lista.error()) }}</p>
    } @else if (lista.isLoading() && !lista.hasValue()) {
      <p class="card vacio">Cargando…</p>
    } @else if (!marcas().length) {
      <p class="card vacio">Todavía no hay marcas. Crea la primera arriba.</p>
    } @else {
      <ul class="marcas" aria-label="Marcas">
        @for (m of marcas(); track m.id) {
          <li class="card marca" [attr.data-marca]="m.nombre" [attr.data-archivada]="m.archivada">
            <span class="logo" [style.background]="m.color" aria-hidden="true">{{ m.iniciales }}</span>
            <div class="datos">
              <h2>{{ m.nombre }}</h2>
              <p class="muted">
                {{ m.eventos === 1 ? '1 evento' : (m.eventos ?? 0) + ' eventos' }} ·
                {{ m.cuentas === 1 ? '1 cuenta de Meta' : m.cuentas + ' cuentas de Meta' }}
                @if (m.archivada) { · <b>Archivada</b> }
              </p>
            </div>
            <div class="acciones">
              <a class="abrir" [routerLink]="['/marcas', m.id]" [attr.aria-label]="'Abrir ' + m.nombre">Abrir →</a>
              <button type="button" [disabled]="ocupado()" (click)="editar(m)">Editar</button>
              @if (m.archivada) {
                <button type="button" [disabled]="ocupado()" (click)="restaurar(m)">Restaurar</button>
              } @else {
                <button type="button" [disabled]="ocupado()" (click)="archivar(m)">Archivar</button>
              }
            </div>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; }
    .intro { margin: 0; }
    .formulario { display: grid; gap: var(--e-3); padding: var(--e-4); margin-bottom: var(--e-4); }
    .formulario h2 { margin: 0; font-size: 1.05rem; }
    .formulario form { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: flex-end; }
    .formulario label { display: grid; gap: 0.2rem; }
    .formulario input[name='nombre'] { min-width: 16rem; }
    .formulario input[name='iniciales'] { width: 5rem; }
    .formulario input[type='color'] { width: 3.5rem; height: 2.5rem; padding: 0.15rem; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .marcas { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .marca { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; padding: var(--e-3) var(--e-4); }
    .marca[data-archivada='true'] { opacity: 0.75; }
    .logo { display: inline-grid; place-items: center; width: 2.75rem; height: 2.75rem; border-radius: 50%;
            color: #fff; font-weight: 700; letter-spacing: 0.02em; }
    .datos { flex: 1 1 12rem; min-width: 0; }
    .datos h2 { margin: 0; font-size: 1.05rem; overflow-wrap: anywhere; }
    .datos p { margin: 0; }
    .abrir { display: inline-flex; align-items: center; padding: 0 0.9rem; min-height: 2.25rem; border: 1px solid var(--tinta);
             border-radius: var(--r-sm); font-weight: 550; text-decoration: none; }
  `,
})
export class MarcasPage {
  private readonly api = inject(MarcasApi);

  protected readonly lista = resource({ loader: () => this.api.listar() });
  protected readonly marcas = computed<Marca[]>(() => (this.lista.hasValue() ? this.lista.value() : []));

  protected readonly nombre = signal('');
  protected readonly iniciales = signal('');
  protected readonly color = signal('#0f766e');
  protected readonly editando = signal<Marca | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly mensaje = mensajeDeError;

  protected editar(m: Marca): void {
    this.editando.set(m);
    this.nombre.set(m.nombre);
    this.iniciales.set(m.iniciales);
    this.color.set(m.color);
    this.error.set(null);
  }

  protected cancelar(): void {
    this.editando.set(null);
    this.nombre.set('');
    this.iniciales.set('');
    this.error.set(null);
  }

  protected async guardar(evento: Event): Promise<void> {
    evento.preventDefault();
    const entrada = { nombre: this.nombre().trim(), iniciales: this.iniciales().trim(), color: this.color() };
    const actual = this.editando();
    await this.hacer(() => (actual ? this.api.editar(actual.id, entrada) : this.api.crear(entrada)));
    if (!this.error()) this.cancelar();
  }

  protected archivar(m: Marca): Promise<void> {
    return this.hacer(() => this.api.archivar(m.id));
  }

  protected restaurar(m: Marca): Promise<void> {
    return this.hacer(() => this.api.restaurar(m.id));
  }

  private async hacer(llamada: () => Promise<unknown>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await llamada();
      this.lista.reload();
    } catch (e) {
      this.error.set(mensajeDeError(e));
    } finally {
      this.ocupado.set(false);
    }
  }
}
