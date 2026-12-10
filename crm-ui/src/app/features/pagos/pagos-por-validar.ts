import { Component, DestroyRef, OnInit, inject, input, signal } from '@angular/core';
import { CapturasPendientes } from '../../core/pagos/capturas-pendientes';
import { CapturaPorValidar, PagosPorValidarApi, dinero, errorDeValidacion } from '../../core/pagos/pagos-por-validar-api';
import { nuevoId } from '../../shared/id';
import { haceCuanto } from '../../shared/numeros';

/** La imagen privada de una captura: se trae con la sesión (no es un enlace público) y se suelta al irse. */
@Component({
  selector: 'app-captura-imagen',
  template: `
    @if (url(); as u) {
      <img [src]="u" alt="Captura del pago enviada por la persona" />
    } @else if (!conImagen()) {
      <p class="muted">La imagen no se guardó: mírala en la app de WhatsApp.</p>
    } @else if (fallo()) {
      <p class="muted">No pudimos cargar la imagen. Mírala en la app de WhatsApp.</p>
    } @else {
      <p class="muted" role="status">Cargando la imagen…</p>
    }
  `,
  styles: `
    :host { display: block; }
    img { display: block; max-width: 100%; max-height: 22rem; border-radius: var(--r-md); border: 1px solid var(--borde); }
    p { margin: 0; font-size: var(--fs-sm); }
  `,
})
export class CapturaImagen implements OnInit {
  private readonly api = inject(PagosPorValidarApi);
  readonly id = input.required<string>();
  readonly conImagen = input(true);
  protected readonly url = signal<string | null>(null);
  protected readonly fallo = signal(false);

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      const u = this.url();
      if (u) URL.revokeObjectURL(u);
    });
  }

  async ngOnInit(): Promise<void> {
    if (!this.conImagen()) return;
    try {
      this.url.set(URL.createObjectURL(await this.api.archivo(this.id())));
    } catch {
      this.fallo.set(true);
    }
  }
}

type Paso = 'confirmar-validar' | 'rechazar';

/**
 * «Pagos por validar» (spec 042, R22): las capturas de quien dice haber pagado, para que una persona del equipo las
 * valide con un botón. Validar aplica el pago por la misma ruta que uno real (cupo, entrada y grupo); rechazar hace
 * que el CRM confirme con la pasarela y, si no hay pago, anule la orden y libere el cupo. Cualquier usuario de la
 * consola puede (A-08) y su nombre queda en la auditoría. Cada captura se resuelve una sola vez: la clave de
 * idempotencia se arma al primer intento y un reintento la repite.
 */
@Component({
  selector: 'app-pagos-por-validar',
  imports: [CapturaImagen],
  template: `
    <header class="page-head">
      <h1>Pagos por validar</h1>
      <p class="muted">Capturas de quien dice haber pagado. Compara el monto y el nombre con tu banco o Yape.</p>
    </header>

    @if (aviso(); as a) { <p class="ok" role="status">{{ a }}</p> }

    @if (cargando() && !cargada()) {
      <p class="card vacio" role="status">Cargando las capturas…</p>
    } @else if (errorCarga(); as e) {
      <div class="card vacio error"><p role="alert">{{ e }}</p><button type="button" (click)="cargar()">Reintentar</button></div>
    } @else if (capturas().length === 0) {
      <p class="card vacio">No hay pagos por validar. Cuando alguien mande una captura, aparecerá aquí.</p>
    } @else {
      <ul class="lista" aria-label="Capturas por validar">
        @for (c of capturas(); track c.id) {
          <li class="card captura" [attr.data-captura]="c.id">
            <div class="datos">
              <h2>{{ c.persona }}</h2>
              <p class="muted">{{ c.evento ?? 'Sin evento' }} · {{ hace(c) }}</p>
              <p class="monto">{{ monto(c) }}</p>
              @if (!c.ordenId) { <p class="muted">No tenía una orden pendiente: se creará al validar.</p> }
            </div>
            <app-captura-imagen [id]="c.id" [conImagen]="c.conImagen" />

            <div class="acciones">
              @if (paso(c.id) === 'confirmar-validar') {
                <span class="pregunta">¿Confirmas que {{ monto(c) }} llegó?</span>
                <button type="button" (click)="cancelar(c.id)" [disabled]="ocupada(c.id)">No</button>
                <button type="button" class="primary" (click)="validar(c)" [disabled]="ocupada(c.id)">Sí, validar</button>
              } @else if (paso(c.id) === 'rechazar') {
                <p class="explicacion">Al rechazar, el CRM confirma con la pasarela. Si no hay pago, anula la orden y libera el cupo.</p>
                <input type="text" name="motivo" maxlength="140" placeholder="Motivo corto (la persona lo verá)" aria-label="Motivo"
                       [value]="motivo(c.id)" (input)="poner(c.id, $any($event.target).value)" [disabled]="ocupada(c.id)" />
                <button type="button" (click)="cancelar(c.id)" [disabled]="ocupada(c.id)">Cancelar</button>
                <button type="button" class="peligro" (click)="rechazar(c)" [disabled]="ocupada(c.id) || !motivo(c.id).trim()">Rechazar captura</button>
              } @else {
                <button type="button" class="primary" (click)="elegir(c.id, 'confirmar-validar')">Validar pago</button>
                <button type="button" (click)="elegir(c.id, 'rechazar')">Rechazar</button>
              }
            </div>
            @if (errores()[c.id]; as e) { <p class="error" role="alert">{{ e }}</p> }
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-3); grid-template-columns: repeat(auto-fill, minmax(20rem, 1fr)); }
    .captura { display: grid; gap: var(--e-3); padding: var(--e-4); align-content: start; }
    h2 { margin: 0; font-size: 1.05rem; overflow-wrap: anywhere; }
    p { margin: 0; }
    .monto { font-size: 1.4rem; font-weight: 700; font-variant-numeric: tabular-nums; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .acciones input { flex: 1 1 100%; }
    .explicacion { flex: 1 1 100%; font-size: var(--fs-sm); color: var(--texto-sec); }
    .pregunta { font-weight: 600; flex: 1 1 100%; }
    .ok { color: var(--ok-texto); margin-bottom: var(--e-3); }
    .error { color: var(--peligro); }
    .peligro { border-color: var(--peligro); color: var(--peligro); }
  `,
})
export class PagosPorValidar implements OnInit {
  private readonly api = inject(PagosPorValidarApi);
  private readonly pendientes = inject(CapturasPendientes);

  /** Para mirar una sola marca (el CRM filtra); sin él, todas. */
  readonly marcaId = input<string | null>(null);

  protected readonly capturas = signal<CapturaPorValidar[]>([]);
  protected readonly cargando = signal(true);
  protected readonly cargada = signal(false);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly errores = signal<Record<string, string>>({});
  private readonly pasos = signal<Record<string, Paso>>({});
  private readonly motivos = signal<Record<string, string>>({});
  private readonly enCurso = signal<ReadonlySet<string>>(new Set());
  /** La clave de cada captura, armada una vez: reintentar no resuelve dos veces. */
  private readonly claves = new Map<string, string>();

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      this.capturas.set(await this.api.listar(this.marcaId()));
      this.cargada.set(true);
    } catch {
      this.errorCarga.set('No pudimos cargar las capturas. Revisa la conexión y vuelve a intentarlo.');
    } finally {
      this.cargando.set(false);
    }
  }

  protected hace(c: CapturaPorValidar): string {
    return haceCuanto(c.recibidaEn);
  }
  protected monto(c: CapturaPorValidar): string {
    return dinero(c.monto, c.moneda);
  }
  protected paso(id: string): Paso | null {
    return this.pasos()[id] ?? null;
  }
  protected motivo(id: string): string {
    return this.motivos()[id] ?? '';
  }
  protected ocupada(id: string): boolean {
    return this.enCurso().has(id);
  }
  protected poner(id: string, texto: string): void {
    this.motivos.update((m) => ({ ...m, [id]: texto }));
  }
  protected elegir(id: string, paso: Paso): void {
    this.cambiarPaso(id, paso);
    this.errores.update((e) => ({ ...e, [id]: '' }));
  }
  protected cancelar(id: string): void {
    this.cambiarPaso(id, null);
  }
  private cambiarPaso(id: string, paso: Paso | null): void {
    this.pasos.update((p) => {
      const { [id]: _, ...resto } = p;
      return paso ? { ...resto, [id]: paso } : resto;
    });
  }

  protected validar(c: CapturaPorValidar): Promise<void> {
    return this.resolver(c, (clave) => this.api.validar(c.id, clave), 'Pago validado: la persona recibe su entrada y su grupo.');
  }

  protected rechazar(c: CapturaPorValidar): Promise<void> {
    return this.resolver(c, (clave) => this.api.rechazar(c.id, this.motivo(c.id), clave), 'Captura rechazada: la persona recibe el aviso.');
  }

  /** Una sola resolución a la vez por captura; la clave se conserva para el reintento. */
  private async resolver(c: CapturaPorValidar, accion: (clave: string) => Promise<unknown>, exito: string): Promise<void> {
    if (this.ocupada(c.id)) return;
    this.enCurso.update((s) => new Set(s).add(c.id));
    this.errores.update((e) => ({ ...e, [c.id]: '' }));
    const paso = this.pasos()[c.id];
    const clave = this.claves.get(c.id + paso) ?? nuevoId();
    this.claves.set(c.id + paso, clave);
    try {
      await accion(clave);
      this.capturas.update((l) => l.filter((x) => x.id !== c.id));
      this.cambiarPaso(c.id, null);
      this.aviso.set(exito);
      void this.pendientes.consultar();
    } catch (e) {
      this.errores.update((m) => ({ ...m, [c.id]: errorDeValidacion(e) }));
    } finally {
      this.enCurso.update((s) => {
        const n = new Set(s);
        n.delete(c.id);
        return n;
      });
    }
  }
}
