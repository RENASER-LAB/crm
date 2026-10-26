import { Component, OnInit, inject, signal } from '@angular/core';
import { CobrosApi, CuentaCobro, mensajeDeCobro } from '../../core/cobros/cobros-api';
import { formatoFechaHora } from '../../shared/fechas';

/**
 * «Cobros» en Ajustes (specs/018): con qué cuenta de la empresa se cobra, su historial y el cambio de cuenta. Cambiar
 * no rompe nada: lo pendiente termina con la cuenta anterior y lo nuevo usa la nueva.
 */
@Component({
  selector: 'app-cobros-ajustes',
  template: `
    <div class="card bloque">
      <p class="muted ayuda">
        Las campañas que cobran con el CRM le mandan a cada persona su propio código de pago. El dinero llega a la
        cuenta de la empresa que tenga la pasarela; aquí se elige cuál se usa. Las credenciales nunca se escriben
        aquí: se guardan como secreto del servidor y aquí va solo su nombre.
      </p>

      @if (cargando()) {
        <p class="muted" role="status">Cargando las cuentas…</p>
      } @else if (error(); as e) {
        <div class="fila-error" role="status">
          <p>{{ e }}</p>
          <button type="button" (click)="cargar()">Reintentar</button>
        </div>
      } @else {
        @if (!cuentas().length) {
          <p class="aviso" role="status">Todavía no hay cuenta de cobro: las campañas con «Cobro del CRM» no pueden cobrar.</p>
        } @else {
          <table class="tabla">
            <caption class="sr-only">Cuentas de cobro, la activa primero</caption>
            <thead>
              <tr>
                <th scope="col">Cuenta</th>
                <th scope="col">Pasarela</th>
                <th scope="col">Abona en</th>
                <th scope="col">Desde</th>
                <th scope="col">Estado</th>
              </tr>
            </thead>
            <tbody>
              @for (c of cuentas(); track c.id) {
                <tr>
                  <th scope="row">{{ c.alias }}</th>
                  <td>{{ c.proveedor }}</td>
                  <td>{{ c.datosAbono || '—' }}</td>
                  <td class="num">{{ fecha(c.vigenteDesde) }}</td>
                  <td>
                    @if (c.activa) {
                      <span class="badge" data-estado="CONFIRMADO">Activa</span>
                      <small class="muted url">Aviso de pagos: {{ origen }}{{ c.urlAviso }}</small>
                    } @else {
                      <span class="badge">Hasta {{ fecha(c.vigenteHasta) }}</span>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        }

        <form class="nueva" (submit)="activar($event)">
          <h3>{{ cuentas().length ? 'Cambiar la cuenta activa' : 'Activar una cuenta de cobro' }}</h3>
          <div class="fila">
            <label class="campo">
              <span class="etiqueta">Pasarela</span>
              <select name="proveedor" [value]="proveedor()" (change)="proveedor.set($any($event.target).value)">
                @for (p of proveedores(); track p) { <option [value]="p">{{ p }}</option> }
              </select>
            </label>
            <label class="campo">
              <span class="etiqueta">Nombre de la cuenta</span>
              <input name="alias" [value]="alias()" (input)="alias.set($any($event.target).value)" placeholder="Ej.: BCP Renaser SAC" />
            </label>
          </div>
          <div class="fila">
            <label class="campo">
              <span class="etiqueta">Secreto con las credenciales</span>
              <input name="secreto" [value]="secreto()" (input)="secreto.set($any($event.target).value)" placeholder="Ej.: PAGOS_NIUBIZ_CLAVE" />
              <small class="muted">El nombre de la variable del servidor, no la clave.</small>
            </label>
            <label class="campo">
              <span class="etiqueta">Abona en (opcional)</span>
              <input name="abono" [value]="abono()" (input)="abono.set($any($event.target).value)" placeholder="Ej.: BCP soles ****1234" />
            </label>
          </div>
          @if (errorGuardar(); as e) { <p class="error" role="alert">{{ e }}</p> }
          <button type="submit" class="primary" [disabled]="guardando() || !puedeActivar()">
            {{ guardando() ? 'Activando…' : 'Activar esta cuenta' }}
          </button>
        </form>
      }
    </div>
  `,
  styles: `
    .bloque { display: grid; gap: var(--e-3); }
    .tabla { width: 100%; }
    .url { display: block; word-break: break-all; }
    .nueva { display: grid; gap: var(--e-2); border-top: 1px solid var(--borde); padding-top: var(--e-3); }
    .nueva h3 { margin: 0; font-size: var(--fs-md, 1rem); }
    .fila { display: grid; grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr)); gap: var(--e-2) var(--e-3); }
    .campo { display: grid; gap: 0.25rem; }
    .aviso { color: var(--aviso-texto, inherit); }
    .error { color: var(--peligro-texto, #9b2d21); margin: 0; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
  `,
})
export class CobrosAjustes implements OnInit {
  private readonly api = inject(CobrosApi);

  protected readonly origen = location.origin;
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly cuentas = signal<CuentaCobro[]>([]);
  protected readonly proveedores = signal<string[]>([]);
  protected readonly proveedor = signal('');
  protected readonly alias = signal('');
  protected readonly secreto = signal('');
  protected readonly abono = signal('');
  protected readonly guardando = signal(false);
  protected readonly errorGuardar = signal<string | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.error.set(null);
    try {
      const r = await this.api.listar();
      this.cuentas.set(r.cuentas);
      this.proveedores.set(r.proveedoresDisponibles);
      if (!this.proveedor() && r.proveedoresDisponibles.length) this.proveedor.set(r.proveedoresDisponibles[0]);
    } catch {
      this.error.set('No se pudieron cargar las cuentas de cobro.');
    } finally {
      this.cargando.set(false);
    }
  }

  protected puedeActivar(): boolean {
    return !!this.proveedor() && this.alias().trim().length >= 2 && !!this.secreto().trim();
  }

  protected async activar(evento: Event): Promise<void> {
    evento.preventDefault();
    if (!this.puedeActivar()) return;
    this.guardando.set(true);
    this.errorGuardar.set(null);
    try {
      await this.api.activar({
        proveedor: this.proveedor(),
        alias: this.alias().trim(),
        referenciaCredenciales: this.secreto().trim(),
        datosAbono: this.abono().trim() || null,
      });
      this.alias.set('');
      this.secreto.set('');
      this.abono.set('');
      await this.cargar();
    } catch (e) {
      this.errorGuardar.set(mensajeDeCobro(e));
    } finally {
      this.guardando.set(false);
    }
  }

  protected fecha(valor: string | null): string {
    return valor ? formatoFechaHora(valor) : '—';
  }
}
