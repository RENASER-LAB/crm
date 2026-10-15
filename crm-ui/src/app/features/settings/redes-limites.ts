import { Component, OnInit, inject, signal } from '@angular/core';
import { CuentaAuto, FalloRedesAuto, RedesAutoApi, estadoDeCuenta, nombreRed } from '../../core/redes-auto/redes-auto-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

/** Cada tope por hora, en una frase; «—» si el CRM no lo dijo (nunca un cero inventado). */
export function textoLimite(n: number | undefined): string {
  return n == null ? '—' : String(n);
}

/**
 * «Redes: límites y avisos» en Ajustes (spec 014, FR-031/FR-036): cuánto puede mandar cada cuenta por hora y cuándo se
 * avisa. Es de lectura: los topes los fija el CRM para cuidar las cuentas (un tope bajo evita que Instagram las
 * limite). Para ver cómo va cada cuenta en este momento está «Salud», en Redes sociales ▸ Automatizaciones.
 */
@Component({
  selector: 'app-redes-limites',
  imports: [Etiqueta],
  template: `
    <div class="card bloque">
      <p class="muted ayuda">
        Para cuidar las cuentas, cada una manda como máximo esta cantidad por hora. Al llegar al tope descansa y sigue
        sola a la hora siguiente; nada se pierde.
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
            </tr>
          </thead>
          <tbody>
            @for (c of cuentas(); track c.id) {
              <tr>
                <th scope="row" [title]="'@' + c.usuario">{{ nombre(c.red) }} · &#64;{{ c.usuario }}</th>
                <td class="num">{{ limite(c.limites?.privada_h) }}</td>
                <td class="num">{{ limite(c.limites?.dm_h) }}</td>
                <td class="num">{{ limite(c.limites?.publica_h) }}</td>
                <td><app-etiqueta [texto]="estado(c).texto" [tono]="estado(c).tono" /></td>
              </tr>
            }
          </tbody>
        </table>
      }

      <h3>Cuándo te avisamos</h3>
      <ul class="avisos">
        <li>Una cuenta pide volver a conectarla (cambió la contraseña o se quitó un permiso).</li>
        <li>El permiso de una cuenta vence en menos de 10 días. Se renueva solo si se puede.</li>
        <li>Una cuenta llega a su tope de la hora y se pone a descansar.</li>
        <li>Un mensaje privado no salió o no sabemos si salió: no se reenvía solo, queda en el registro.</li>
      </ul>
      <p class="muted ayuda">
        Los avisos salen en <b>Redes sociales ▸ Automatizaciones ▸ Salud</b> y en el Registro. Para
        cambiar un tope, pídeselo a quien administra el sistema.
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
  `,
})
export class RedesLimites implements OnInit {
  private readonly api = inject(RedesAutoApi);

  protected readonly cuentas = signal<CuentaAuto[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);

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

  protected limite = textoLimite;
  protected nombre = nombreRed;
  protected estado = (c: CuentaAuto) => estadoDeCuenta(c.estado);
}
