import { Component, OnInit, inject, signal } from '@angular/core';
import { CuentaAuto, FalloRedesAuto, RedesAutoApi, estadoDeCuenta, nombreRed } from '../../core/redes-auto/redes-auto-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

/** Cada tope por hora, en una frase; «—» si el CRM no lo dijo (nunca un cero inventado). */
export function textoLimite(n: number | undefined): string {
  return n == null ? '—' : String(n);
}

/** Lo máximo que Meta deja por hora y cuenta: el CRM tampoco permite pasarlo. */
export const TECHOS_META = { privada_h: 750, dm_h: 3750, publica_h: 375 } as const;
export type ClaveLimite = keyof typeof TECHOS_META;

/** Un tope escrito: entero de 0 al techo de Meta; si no sirve, dice por qué en llano. */
export function errorDeLimite(clave: ClaveLimite, valor: string): string | null {
  const n = Number(valor);
  if (valor.trim() === '' || !Number.isInteger(n) || n < 0) return 'Escribe un número entero, de 0 para arriba.';
  if (n > TECHOS_META[clave]) return `Meta no deja más de ${TECHOS_META[clave]} por hora.`;
  return null;
}

/**
 * «Redes: límites y avisos» en Ajustes (spec 014, FR-031/FR-036): cuánto puede mandar cada cuenta por hora y cuándo se
 * avisa. Cada tope se puede bajar (un tope bajo evita que Instagram limite la cuenta) pero nunca pasar el máximo de
 * Meta. Para ver cómo va cada cuenta en este momento está «Salud», en Redes sociales ▸ Automatizaciones.
 */
@Component({
  selector: 'app-redes-limites',
  imports: [Etiqueta],
  template: `
    <div class="card bloque">
      <p class="muted ayuda">
        Para cuidar las cuentas, cada una manda como máximo esta cantidad por hora. Al llegar al tope descansa y sigue
        sola a la hora siguiente; nada se pierde. Puedes bajar un tope; subirlo más allá del máximo de Meta no se permite.
      </p>

      @if (cargando()) {
        <p class="muted" role="status">Cargando las cuentas…</p>
      } @else if (error(); as e) {
        <div class="fila-error" role="status">
          <p>{{ e }}</p>
          <button type="button" (click)="cargar()">Reintentar</button>
        </div>
      } @else if (!cuentas().length) {
        <p class="muted">Todavía no hay cuentas conectadas. Se conectan en Redes sociales ▸ Automatizaciones ▸ Cuentas.</p>
      } @else {
        <table class="tabla">
          <caption class="sr-only">Topes por hora de cada cuenta</caption>
          <thead>
            <tr>
              <th scope="col">Cuenta</th>
              <th scope="col" class="num">Privados por hora</th>
              <th scope="col" class="num">Mensajes por hora</th>
              <th scope="col" class="num">Respuestas públicas por hora</th>
              <th scope="col">Estado</th>
              <th scope="col"><span class="sr-only">Guardar</span></th>
            </tr>
          </thead>
          <tbody>
            @for (c of cuentas(); track c.id) {
              <tr>
                <th scope="row" [title]="'@' + c.usuario">{{ nombre(c.red) }} · &#64;{{ c.usuario }}</th>
                @for (k of claves; track k) {
                  <td class="num">
                    <input
                      type="number" inputmode="numeric" min="0" [max]="techos[k]" step="1"
                      [attr.aria-label]="etiquetas[k] + ' de ' + c.usuario"
                      [attr.aria-invalid]="errorDe(c, k) ? 'true' : null"
                      [value]="valor(c, k)"
                      (input)="escribir(c.id, k, $any($event.target).value)"
                    />
                    <small class="maximo">máx. {{ techos[k] }}</small>
                    @if (errorDe(c, k); as e) { <small class="error" role="alert">{{ e }}</small> }
                  </td>
                }
                <td><app-etiqueta [texto]="estado(c).texto" [tono]="estado(c).tono" /></td>
                <td>
                  <button type="button" class="guardar" [disabled]="!puedeGuardar(c)" (click)="guardar(c)">
                    {{ guardando() === c.id ? 'Guardando…' : 'Guardar' }}
                  </button>
                  @if (guardada() === c.id) { <small class="ok" role="status">Guardado</small> }
                  @if (falla()[c.id]; as f) { <small class="error" role="alert">{{ f }}</small> }
                </td>
              </tr>
            }
          </tbody>
        </table>
      }

      <h3>Cuándo te avisamos</h3>
      <ul class="avisos">
        <li>Una cuenta pide volver a conectarla (cambió la contraseña o se quitó un permiso).</li>
        <li>El permiso de una cuenta vence en menos de 10 días. El CRM lo renueva solo; si no puede, pide volver a conectarla.</li>
        <li>Una cuenta llega a su tope de la hora y se pone a descansar.</li>
        <li>Un mensaje privado no salió o no sabemos si salió: no se reenvía solo, queda en el registro.</li>
      </ul>
      <p class="muted ayuda">
        Los avisos salen en <b>Redes sociales ▸ Automatizaciones ▸ Salud</b> y en el Registro.
      </p>
    </div>
  `,
  styles: `
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    .bloque { padding: var(--e-4); display: flex; flex-direction: column; gap: var(--e-3); }
    .ayuda { margin: 0; font-size: var(--fs-sm); max-width: 60ch; }
    h3 { margin: var(--e-2) 0 0; font-size: var(--fs-base); }
    .avisos { margin: 0; padding-left: var(--e-5); display: grid; gap: var(--e-1); font-size: var(--fs-sm); max-width: 60ch; }
    .fila-error { display: flex; align-items: center; gap: var(--e-3); }
    .fila-error p { margin: 0; }
    .tabla { width: 100%; border-collapse: collapse; font-size: var(--fs-sm); }
    th, td { text-align: left; padding: var(--e-2) var(--e-3); border-bottom: 1px solid var(--borde); min-height: 3rem; }
    thead th { font-size: var(--fs-xs); color: var(--texto-sec); font-weight: 600; }
    tbody th { font-weight: 600; max-width: 16rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .num { text-align: right; font-variant-numeric: tabular-nums; }
    td input { width: 5.5rem; min-height: 2.5rem; text-align: right; }
    .maximo { display: block; color: var(--texto-sec); font-size: var(--fs-xs); }
    .error { display: block; color: var(--mal-texto); font-size: var(--fs-xs); max-width: 14rem; }
    .ok { color: var(--ok-texto); font-size: var(--fs-xs); }
    .guardar { min-height: 2.5rem; }
  `,
})
export class RedesLimites implements OnInit {
  private readonly api = inject(RedesAutoApi);

  protected readonly cuentas = signal<CuentaAuto[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly claves: readonly ClaveLimite[] = ['privada_h', 'dm_h', 'publica_h'];
  protected readonly techos = TECHOS_META;
  protected readonly etiquetas: Record<ClaveLimite, string> = {
    privada_h: 'Privados por hora',
    dm_h: 'Mensajes por hora',
    publica_h: 'Respuestas públicas por hora',
  };
  /** Lo escrito y aún no guardado, por cuenta. */
  private readonly borrador = signal<Record<string, Partial<Record<ClaveLimite, string>>>>({});
  protected readonly guardando = signal<string | null>(null);
  protected readonly guardada = signal<string | null>(null);
  protected readonly falla = signal<Record<string, string>>({});

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.error.set(null);
    try {
      this.cuentas.set(await this.api.cuentas());
    } catch (e) {
      this.error.set(`No pudimos cargar los límites. ${e instanceof FalloRedesAuto ? e.message : ''}`.trim());
    } finally {
      this.cargando.set(false);
    }
  }

  protected valor(c: CuentaAuto, k: ClaveLimite): string {
    return this.borrador()[c.id]?.[k] ?? (c.limites?.[k] == null ? '' : String(c.limites[k]));
  }

  protected escribir(id: string, k: ClaveLimite, texto: string): void {
    this.guardada.set(null);
    this.borrador.update((b) => ({ ...b, [id]: { ...b[id], [k]: texto } }));
  }

  protected errorDe(c: CuentaAuto, k: ClaveLimite): string | null {
    const escrito = this.borrador()[c.id]?.[k];
    return escrito === undefined ? null : errorDeLimite(k, escrito);
  }

  protected puedeGuardar(c: CuentaAuto): boolean {
    const b = this.borrador()[c.id];
    if (!b || this.guardando()) return false;
    const claves = Object.keys(b) as ClaveLimite[];
    return claves.length > 0 && claves.every((k) => errorDeLimite(k, b[k] ?? '') === null);
  }

  protected async guardar(c: CuentaAuto): Promise<void> {
    const b = this.borrador()[c.id];
    if (!b || !this.puedeGuardar(c)) return;
    this.guardando.set(c.id);
    this.falla.update((f) => ({ ...f, [c.id]: '' }));
    try {
      const nueva = await this.api.cambiarLimites(c.id, {
        ...(b.privada_h !== undefined && { privadaH: Number(b.privada_h) }),
        ...(b.dm_h !== undefined && { dmH: Number(b.dm_h) }),
        ...(b.publica_h !== undefined && { publicaH: Number(b.publica_h) }),
      });
      this.cuentas.update((l) => l.map((x) => (x.id === c.id ? { ...x, limites: nueva.limites } : x)));
      this.borrador.update(({ [c.id]: _quitar, ...resto }) => resto);
      this.guardada.set(c.id);
    } catch (e) {
      this.falla.update((f) => ({ ...f, [c.id]: e instanceof FalloRedesAuto ? e.message : 'No se pudo guardar.' }));
    } finally {
      this.guardando.set(null);
    }
  }

  protected limite = textoLimite;
  protected nombre = nombreRed;
  protected estado = (c: CuentaAuto) => estadoDeCuenta(c.estado);
}
