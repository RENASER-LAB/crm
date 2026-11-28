import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import {
  AdministradorAGuardar, AdministradorGuardado, AdministradoresApi, AdministradoresGuardados, errorDeAdministradores, validarAdministradores,
} from '../../core/grupos/administradores-api';
import { normalizarTelefono } from '../../core/escalamiento/escalamiento-api';

/** Una persona del formulario. Si ya estaba guardada conserva su teléfono (enmascarado) hasta que se pida cambiarlo. */
interface Persona {
  nombre: string;
  telefono: string;
  enmascarado: string | null;
  cambiaTelefono: boolean;
  activo: boolean;
}
type Cual = 'administradora' | 'segundo';

const vacia = (): Persona => ({ nombre: '', telefono: '', enmascarado: null, cambiaTelefono: true, activo: true });
const deGuardada = (g: AdministradorGuardado | null): Persona | null =>
  g ? { nombre: g.nombre, telefono: '', enmascarado: g.telefonoEnmascarado, cambiaTelefono: false, activo: g.activo } : null;

/**
 * «Administradoras» dentro de la ficha de un grupo (spec 044, FR-04): quién recibe el mensaje a publicar y su respaldo.
 * Sin una administradora activa, las publicaciones de ese grupo no salen y el calendario lo avisa.
 */
@Component({
  selector: 'app-administradoras-grupo',
  template: `
    <form class="bloque" (submit)="$event.preventDefault(); guardar()" aria-label="Administradoras del grupo">
      @if (cargando()) {
        <p class="muted" role="status">Cargando…</p>
      } @else if (errorCarga(); as e) {
        <div class="fila"><p role="alert">{{ e }}</p><button type="button" (click)="cargar()">Reintentar</button></div>
      } @else {
        @if (!administradora()) { <p class="muted">Este grupo no tiene administradora: sus publicaciones no saldrán.</p> }
        @for (c of cuales; track c.clave) {
          @if (persona(c.clave); as p) {
            <fieldset [attr.data-persona]="c.clave">
              <legend>{{ c.titulo }}</legend>
              <div class="fila">
                <input type="text" [name]="'nombre-' + c.clave" placeholder="Nombre" maxlength="60" [value]="p.nombre" aria-label="Nombre"
                       (input)="poner(c.clave, 'nombre', $any($event.target).value)" />
                @if (p.enmascarado && !p.cambiaTelefono) {
                  <span class="telefono">{{ p.enmascarado }}</span>
                  <button type="button" class="enlace" (click)="poner(c.clave, 'cambiaTelefono', true)">Cambiar teléfono</button>
                } @else {
                  <input type="tel" [name]="'telefono-' + c.clave" placeholder="+51 911 000 000" [value]="p.telefono" aria-label="Teléfono"
                         (input)="poner(c.clave, 'telefono', $any($event.target).value)" />
                }
                <label class="marca"><input type="checkbox" [name]="'activo-' + c.clave" [checked]="p.activo"
                       (change)="poner(c.clave, 'activo', $any($event.target).checked)" /> Activa</label>
                @if (c.clave === 'segundo') { <button type="button" class="enlace" (click)="quitar(c.clave)">Quitar</button> }
              </div>
            </fieldset>
          }
        }
        <div class="fila">
          @if (!administradora()) { <button type="button" (click)="agregar('administradora')">Agregar administradora</button> }
          @if (administradora() && !segundo()) { <button type="button" (click)="agregar('segundo')">Agregar segundo administrador</button> }
        </div>
        @for (p of problemas(); track p) { <p class="error" role="status">{{ p }}</p> }
        @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
        @if (aviso(); as a) { <p class="ok" role="status">{{ a }}</p> }
        <button type="submit" class="primary" [disabled]="ocupado() || problemas().length > 0">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
      }
    </form>
  `,
  styles: `
    :host { display: block; }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-3); border-radius: var(--r-md); background: var(--superficie-2); }
    p { margin: 0; }
    fieldset { border: 0; padding: 0; margin: 0; display: grid; gap: var(--e-1); }
    legend { font-weight: 600; font-size: var(--fs-sm); padding: 0; }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-2) var(--e-3); align-items: center; }
    .telefono { font-variant-numeric: tabular-nums; color: var(--texto-sec); }
    .marca { display: inline-flex; gap: 0.3rem; align-items: center; font-size: var(--fs-sm); }
    .enlace { border: 0; background: none; padding: 0; color: var(--acento-texto); font-weight: 600; text-decoration: underline; cursor: pointer; }
    .error { color: var(--peligro); }
    .ok { color: var(--ok-texto); }
    button.primary { justify-self: start; }
  `,
})
export class AdministradorasGrupo {
  private readonly api = inject(AdministradoresApi);

  readonly grupoId = input.required<string>();

  protected readonly cuales: { clave: Cual; titulo: string }[] = [
    { clave: 'administradora', titulo: 'Administradora' },
    { clave: 'segundo', titulo: 'Segundo administrador (respaldo)' },
  ];
  protected readonly administradora = signal<Persona | null>(null);
  protected readonly segundo = signal<Persona | null>(null);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  private readonly cuerpo = computed(() => ({
    administradora: this.aGuardar(this.administradora()),
    segundoAdministrador: this.aGuardar(this.segundo()),
  }));
  protected readonly problemas = computed(() => validarAdministradores(this.cuerpo()));

  constructor() {
    effect(() => {
      const id = this.grupoId();
      untracked(() => void this.cargar(id));
    });
  }

  protected persona(c: Cual): Persona | null {
    return c === 'administradora' ? this.administradora() : this.segundo();
  }

  private fijar(c: Cual, p: Persona | null): void {
    (c === 'administradora' ? this.administradora : this.segundo).set(p);
  }

  protected async cargar(id: string = this.grupoId()): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      this.aplicar(await this.api.leer(id));
    } catch (e) {
      this.errorCarga.set(errorDeAdministradores(e));
    } finally {
      this.cargando.set(false);
    }
  }

  private aplicar(g: AdministradoresGuardados): void {
    this.administradora.set(deGuardada(g?.administradora ?? null));
    this.segundo.set(deGuardada(g?.segundoAdministrador ?? null));
  }

  private aGuardar(p: Persona | null): AdministradorAGuardar | null {
    if (!p) return null;
    const telefono = normalizarTelefono(p.telefono);
    return { nombre: p.nombre.trim(), ...(p.cambiaTelefono ? { telefono } : {}), activo: p.activo };
  }

  protected poner<K extends keyof Persona>(c: Cual, campo: K, valor: Persona[K]): void {
    const p = this.persona(c);
    if (p) this.fijar(c, { ...p, [campo]: valor });
  }
  protected agregar(c: Cual): void {
    this.fijar(c, vacia());
  }
  protected quitar(c: Cual): void {
    this.fijar(c, null);
  }

  protected async guardar(): Promise<void> {
    if (this.ocupado() || this.problemas().length) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.aplicar(await this.api.guardar(this.grupoId(), this.cuerpo()));
      this.aviso.set('Guardado.');
    } catch (e) {
      this.error.set(errorDeAdministradores(e));
    } finally {
      this.ocupado.set(false);
    }
  }
}
