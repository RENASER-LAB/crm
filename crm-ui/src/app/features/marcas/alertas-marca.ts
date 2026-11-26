import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import {
  EscalamientoApi,
  EscalamientoMarca,
  GuardarEscalamiento,
  MINUTOS_JEFE,
  MINUTOS_SIGUIENTE,
  PlantillasDeAlerta,
  ResponsableGuardado,
  RolResponsable,
  errorDeEscalamiento,
  normalizarTelefono,
  validarEscalamiento,
} from '../../core/escalamiento/escalamiento-api';
import { Marca } from '../../core/marcas/marcas';

/** El silencio de la spec 042 (A-04): de 22:00 a 07:00, por responsable. */
const SILENCIO = { desde: '22:00', hasta: '07:00' } as const;

/** Una fila del formulario. `telefono` es lo que se escribió; un responsable ya guardado conserva el suyo (enmascarado). */
interface Fila {
  clave: number;
  id?: string;
  nombre: string;
  telefono: string;
  enmascarado: string | null;
  cambiaTelefono: boolean;
  rol: RolResponsable;
  activo: boolean;
  silencio: boolean;
  cuentaId: string | null;
}

/**
 * «Alertas al equipo» de una marca (spec 042, R20): a quién se le avisa por WhatsApp cuando una conversación espera a
 * una persona, en qué orden y a los cuántos minutos. La alerta 1 va al primero de la lista, la 2 al segundo y la 3 al
 * jefe. Nacen apagadas; encender pide confirmación. Los teléfonos ya guardados se ven enmascarados.
 */
@Component({
  selector: 'app-alertas-marca',
  template: `
    <section aria-labelledby="t-alertas">
      <h2 id="t-alertas">Alertas al equipo</h2>
      <div class="card bloque">
        @if (cargando() && !guardado()) {
          <p class="muted" role="status">Cargando las alertas…</p>
        } @else if (errorCarga(); as e) {
          <div class="fila"><p role="alert">{{ e }}</p><button type="button" (click)="cargar()">Reintentar</button></div>
        } @else {
          <p class="fila" data-estado-alertas>
            <b>Las alertas están {{ activo() ? 'encendidas' : 'apagadas' }}.</b>
            @if (confirmandoEncender()) {
              <span>Se mandarán WhatsApp a los responsables. ¿Encender?</span>
              <button type="button" (click)="confirmandoEncender.set(false)">No</button>
              <button type="button" class="primary" (click)="encender()">Sí, encender</button>
            } @else if (activo()) {
              <button type="button" (click)="activo.set(false)" [disabled]="bloqueado()">Apagar</button>
            } @else {
              <button type="button" (click)="confirmandoEncender.set(true)" [disabled]="bloqueado() || !puedeEncender()">Encender</button>
            }
          </p>
          @if (!tieneJefe()) { <p class="aviso" id="aviso-jefe">Marca a un jefe en la lista: la tercera alerta va a él.</p> }
          @if (faltaPlantilla(); as p) {
            <p class="aviso" id="aviso-plantillas" role="status">Falta aprobar en Meta: {{ p }}. Mientras tanto, esas alertas no saldrán.</p>
          }

          <form (submit)="$event.preventDefault(); guardar()" aria-label="Alertas al equipo">
            <div class="minutos">
              <label>Si nadie la toma, avisar al siguiente a los
                <input type="number" name="minutosSiguiente" min="1" max="60" [value]="minutosSiguiente()" [disabled]="bloqueado()"
                       (input)="minutosSiguiente.set(numero($any($event.target).value))" /> min</label>
              <label>y al jefe a los
                <input type="number" name="minutosJefe" min="1" max="60" [value]="minutosJefe()" [disabled]="bloqueado()"
                       (input)="minutosJefe.set(numero($any($event.target).value))" /> min</label>
            </div>

            @if (filas().length === 0) {
              <p class="muted">Agrega a quien debe recibir los avisos. El primero recibe la alerta 1 y el segundo la alerta 2.</p>
            }
            <ol class="responsables" aria-label="Responsables, en orden">
              @for (f of filas(); track f.clave; let i = $index) {
                <li [attr.data-responsable]="f.nombre">
                  <input type="text" [name]="'nombre-' + i" placeholder="Nombre" maxlength="60" [value]="f.nombre" [disabled]="bloqueado()"
                         aria-label="Nombre" (input)="poner(f, 'nombre', $any($event.target).value)" />
                  @if (f.enmascarado && !f.cambiaTelefono) {
                    <span class="telefono">{{ f.enmascarado }}</span>
                    <button type="button" class="enlace" (click)="poner(f, 'cambiaTelefono', true)" [disabled]="bloqueado()">Cambiar teléfono</button>
                  } @else {
                    <input type="tel" [name]="'telefono-' + i" placeholder="+51 911 000 000" [value]="f.telefono" [disabled]="bloqueado()"
                           aria-label="Teléfono" (input)="poner(f, 'telefono', $any($event.target).value)" />
                  }
                  <select [name]="'rol-' + i" aria-label="Rol" [disabled]="bloqueado()" (change)="cambiarRol(f, $any($event.target).value)">
                    <option value="RESPONSABLE" [selected]="f.rol === 'RESPONSABLE'">Responsable</option>
                    <option value="JEFE" [selected]="f.rol === 'JEFE'">Jefe</option>
                  </select>
                  <label class="marca"><input type="checkbox" [name]="'activo-' + i" [checked]="f.activo" [disabled]="bloqueado()"
                         (change)="poner(f, 'activo', $any($event.target).checked)" /> Activo</label>
                  <label class="marca" title="No recibe alertas de 22:00 a 07:00"><input type="checkbox" [name]="'silencio-' + i" [checked]="f.silencio"
                         [disabled]="bloqueado()" (change)="poner(f, 'silencio', $any($event.target).checked)" /> Silenciar 22:00–07:00</label>
                  <span class="orden">
                    <button type="button" (click)="mover(i, -1)" [disabled]="bloqueado() || i === 0"><span class="sr">Subir a {{ f.nombre }}</span><span aria-hidden="true">↑</span></button>
                    <button type="button" (click)="mover(i, 1)" [disabled]="bloqueado() || i === filas().length - 1"><span class="sr">Bajar a {{ f.nombre }}</span><span aria-hidden="true">↓</span></button>
                    <button type="button" (click)="quitar(f)" [disabled]="bloqueado()"><span class="sr">Quitar a {{ f.nombre }}</span><span aria-hidden="true">✕</span></button>
                  </span>
                </li>
              }
            </ol>
            <button type="button" (click)="agregar()" [disabled]="bloqueado()">Agregar responsable</button>

            @for (p of problemas(); track p) { <p class="error" role="status">{{ p }}</p> }
            @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
            @if (aviso(); as a) { <p class="ok" role="status">{{ a }}</p> }
            <div class="acciones">
              <button type="submit" class="primary" [disabled]="bloqueado() || problemas().length > 0">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
              @if (marca().archivada) { <span class="muted">La marca está archivada: restáurala para cambiar sus alertas.</span> }
            </div>
          </form>
        }
      </div>
    </section>
  `,
  styles: `
    :host { display: block; margin-top: var(--e-5); }
    h2 { font-size: 1.05rem; margin: 0 0 var(--e-2); }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    p { margin: 0; }
    form { display: grid; gap: var(--e-3); }
    .fila, .acciones, .minutos { display: flex; flex-wrap: wrap; gap: var(--e-2) var(--e-3); align-items: center; }
    .minutos input { width: 4.5rem; }
    .responsables { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .responsables li { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; padding: var(--e-2) 0; border-top: 1px solid var(--borde); }
    .responsables li:first-child { border-top: 0; }
    .telefono { font-variant-numeric: tabular-nums; color: var(--texto-sec); }
    .marca { display: inline-flex; gap: 0.3rem; align-items: center; font-size: var(--fs-sm); }
    .orden { margin-left: auto; display: inline-flex; gap: var(--e-1); }
    .enlace { border: 0; background: none; padding: 0; color: var(--acento-texto); font-weight: 600; text-decoration: underline; cursor: pointer; }
    .aviso { color: var(--aviso-texto); }
    .error { color: var(--peligro); }
    .ok { color: var(--ok-texto); }
    .sr { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
  `,
})
export class AlertasMarca {
  private readonly api = inject(EscalamientoApi);
  private siguienteClave = 0;

  readonly marca = input.required<Marca>();

  protected readonly guardado = signal<EscalamientoMarca | null>(null);
  protected readonly activo = signal(false);
  protected readonly minutosSiguiente = signal(MINUTOS_SIGUIENTE);
  protected readonly minutosJefe = signal(MINUTOS_JEFE);
  protected readonly filas = signal<Fila[]>([]);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly confirmandoEncender = signal(false);

  protected readonly bloqueado = computed(() => this.ocupado() || this.marca().archivada);
  protected readonly tieneJefe = computed(() => this.filas().some((f) => f.rol === 'JEFE' && f.activo));
  protected readonly puedeEncender = computed(() => this.tieneJefe() && this.filas().some((f) => f.rol === 'RESPONSABLE' && f.activo));
  private readonly cuerpo = computed<GuardarEscalamiento>(() => this.armar());
  protected readonly problemas = computed(() => validarEscalamiento(this.cuerpo()));

  constructor() {
    effect(() => {
      const id = this.marca().id;
      untracked(() => void this.cargar(id));
    });
  }

  protected async cargar(id: string = this.marca().id): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      this.poner_datos(await this.api.leer(id));
    } catch (e) {
      this.errorCarga.set(errorDeEscalamiento(e));
    } finally {
      this.cargando.set(false);
    }
  }

  private poner_datos(d: EscalamientoMarca): void {
    this.guardado.set(d);
    this.activo.set(d.activo);
    this.minutosSiguiente.set(d.minutosSiguiente);
    this.minutosJefe.set(d.minutosJefe);
    this.filas.set(d.responsables.map((r) => this.deGuardado(r)));
  }

  private deGuardado(r: ResponsableGuardado): Fila {
    return {
      clave: this.siguienteClave++, id: r.id, nombre: r.nombre, telefono: '', enmascarado: r.telefonoEnmascarado, cambiaTelefono: false,
      rol: r.rol, activo: r.activo, silencio: r.silencioDesde !== null, cuentaId: r.cuentaId,
    };
  }

  private armar(): GuardarEscalamiento {
    return {
      activo: this.activo(),
      minutosSiguiente: this.minutosSiguiente(),
      minutosJefe: this.minutosJefe(),
      responsables: this.filas().map((f) => {
        const telefono = normalizarTelefono(f.telefono);
        return {
          ...(f.id ? { id: f.id } : {}),
          nombre: f.nombre.trim(),
          ...(!f.id || telefono ? { telefono } : {}),
          rol: f.rol,
          activo: f.activo,
          silencioDesde: f.silencio ? SILENCIO.desde : null,
          silencioHasta: f.silencio ? SILENCIO.hasta : null,
          cuentaId: f.cuentaId,
        };
      }),
    };
  }

  /** Qué plantillas de alerta faltan aprobar, en palabras; null si todas están o el CRM no lo sabe. */
  protected faltaPlantilla(): string | null {
    const p: PlantillasDeAlerta | null | undefined = this.guardado()?.plantillas;
    if (!p) return null;
    const faltan = [p.alertaPaseHumano ? null : 'el aviso inicial', p.alertaPaseSinAtender ? null : 'el aviso «sin atender»'].filter((x) => x);
    return faltan.length ? faltan.join(' y ') : null;
  }

  protected numero(v: string): number {
    return v === '' ? 0 : Number(v);
  }

  protected poner<K extends keyof Fila>(f: Fila, campo: K, valor: Fila[K]): void {
    this.filas.update((fs) => fs.map((x) => (x.clave === f.clave ? { ...x, [campo]: valor } : x)));
  }

  protected cambiarRol(f: Fila, rol: RolResponsable): void {
    // Un solo jefe: quien lo era pasa a responsable.
    this.filas.update((fs) => fs.map((x) => (x.clave === f.clave ? { ...x, rol } : rol === 'JEFE' && x.rol === 'JEFE' ? { ...x, rol: 'RESPONSABLE' as const } : x)));
  }

  protected agregar(): void {
    const fila: Fila = {
      clave: this.siguienteClave++, nombre: '', telefono: '', enmascarado: null, cambiaTelefono: false,
      rol: 'RESPONSABLE', activo: true, silencio: false, cuentaId: null,
    };
    this.filas.update((fs) => [...fs, fila]);
  }

  protected quitar(f: Fila): void {
    this.filas.update((fs) => fs.filter((x) => x.clave !== f.clave));
  }

  protected mover(i: number, delta: -1 | 1): void {
    this.filas.update((fs) => {
      const j = i + delta;
      if (j < 0 || j >= fs.length) return fs;
      const copia = [...fs];
      [copia[i], copia[j]] = [copia[j], copia[i]];
      return copia;
    });
  }

  protected encender(): void {
    this.confirmandoEncender.set(false);
    this.activo.set(true);
  }

  protected async guardar(): Promise<void> {
    if (this.bloqueado() || this.problemas().length) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.poner_datos(await this.api.guardar(this.marca().id, this.cuerpo()));
      this.aviso.set('Guardado.');
    } catch (e) {
      this.error.set(errorDeEscalamiento(e));
      if (e instanceof Object && 'status' in e && e.status === 409) await this.cargar(); // alguien se adelantó: se muestra la vigente
    } finally {
      this.ocupado.set(false);
    }
  }
}
