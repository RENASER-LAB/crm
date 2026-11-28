import { Component, inject, input, output, signal } from '@angular/core';
import { Cambio, CoachApi, EstadoCambio, TipoCambio, leerErrorCoach } from '../../core/coach/coach-api';
import { nuevoId } from '../../shared/id';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';

const TIPOS: Record<TipoCambio, string> = {
  INSTRUCCIONES_DEL_AGENTE: 'Instrucciones del agente',
  DOCUMENTO_DEL_CEREBRO: 'Documento del cerebro',
  VARIANTE_GANADORA: 'Dejar la variante ganadora',
};
const ESTADOS: Record<EstadoCambio, { texto: string; tono: TonoEtiqueta }> = {
  PROPUESTO: { texto: 'Por decidir', tono: 'info' },
  APLICADO: { texto: 'Aplicado', tono: 'ok' },
  DESCARTADO: { texto: 'Descartado', tono: 'neutro' },
  REVERTIDO: { texto: 'Revertido', tono: 'aviso' },
  BLOQUEADO: { texto: 'Bloqueado', tono: 'mal' },
};

type Pendiente = 'aprobar' | 'revertir' | null;

/**
 * Un cambio propuesto por el informe del coach (spec 043, FR-21 y FR-25), con el antes y el después y la cifra que lo respalda.
 * Aprobar y revertir piden confirmación, como «Volver a esta versión» de la 041; descartar no, porque no toca el agente.
 * Una misma acción repetida (reintento tras un corte) lleva la misma clave y el CRM no la aplica dos veces.
 */
@Component({
  selector: 'app-cambio-card',
  imports: [Etiqueta],
  template: `
    @let c = cambio();
    <article class="card cambio" [attr.data-cambio]="c.id" [attr.data-estado]="c.estado">
      <header>
        <span class="tipo muted">{{ tipo(c.tipo) }}</span>
        <app-etiqueta [texto]="estado(c.estado).texto" [tono]="estado(c.estado).tono" />
      </header>
      <h3>{{ c.titulo }}</h3>
      <p class="cifra">{{ c.cifra }}</p>
      <div class="comparar">
        <div><b>Antes</b><pre data-antes>{{ c.antes }}</pre></div>
        <div><b>Después</b><pre data-despues>{{ c.despues }}</pre></div>
      </div>
      @if (c.estado === 'APLICADO' || c.estado === 'REVERTIDO') {
        <p class="muted">
          @if (c.aprobadoPor) { Aprobado por {{ c.aprobadoPor }}. }
          @if (c.versionCreada) { Creó la versión {{ c.versionCreada }} del agente. }
        </p>
      }
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
      @if (pendiente() === 'aprobar') {
        <div class="acciones" role="group" aria-label="Confirmar">
          <span>¿Aprobar este cambio? Se aplica y crea una versión nueva.</span>
          <button type="button" (click)="pendiente.set(null)" [disabled]="ocupado()">No</button>
          <button type="button" class="primary" (click)="ejecutar('aprobar')" [disabled]="ocupado()">Sí, aprobar</button>
        </div>
      } @else if (pendiente() === 'revertir') {
        <div class="acciones" role="group" aria-label="Confirmar">
          <span>¿Revertir este cambio? Vuelve a lo anterior en una versión nueva.</span>
          <button type="button" (click)="pendiente.set(null)" [disabled]="ocupado()">No</button>
          <button type="button" class="primary" (click)="ejecutar('revertir')" [disabled]="ocupado()">Sí, revertir</button>
        </div>
      } @else {
        <div class="acciones">
          @if (c.estado === 'PROPUESTO') {
            <button type="button" class="primary" (click)="pendiente.set('aprobar')" [disabled]="ocupado()">Aprobar</button>
          }
          @if (c.estado === 'PROPUESTO' || c.estado === 'BLOQUEADO') {
            <button type="button" (click)="ejecutar('descartar')" [disabled]="ocupado()">Descartar</button>
          }
          @if (c.estado === 'APLICADO') {
            <button type="button" (click)="pendiente.set('revertir')" [disabled]="ocupado()">Revertir este cambio</button>
          }
        </div>
      }
    </article>
  `,
  styles: `
    :host { display: block; }
    .cambio { display: grid; gap: var(--e-2); padding: var(--e-4); }
    header { display: flex; justify-content: space-between; gap: var(--e-2); align-items: center; }
    h3, p { margin: 0; }
    h3 { font-size: 1rem; }
    .cifra { color: var(--texto-sec); font-size: var(--fs-sm); }
    .comparar { display: grid; gap: var(--e-2); grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr)); }
    .comparar > div { min-width: 0; }
    pre { margin: 0.2rem 0 0; white-space: pre-wrap; overflow-wrap: anywhere; font: inherit; font-size: var(--fs-sm);
          background: var(--borde); border-radius: var(--r-md); padding: var(--e-2); max-height: 14rem; overflow: auto; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .error { color: var(--peligro); }
  `,
})
export class CambioCard {
  private readonly api = inject(CoachApi);

  readonly cambio = input.required<Cambio>();
  /** El cambio ya con su estado nuevo. */
  readonly cambiado = output<Cambio>();
  /** El CRM dijo 409: el informe cambió y hay que recargarlo. */
  readonly desactualizado = output<void>();

  protected readonly pendiente = signal<Pendiente>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly tipo = (t: TipoCambio) => TIPOS[t];
  protected readonly estado = (e: EstadoCambio) => ESTADOS[e];
  /** Una clave por acción y cambio: reintentar la misma no la aplica dos veces. */
  private readonly claves = new Map<string, string>();

  protected async ejecutar(accion: 'aprobar' | 'descartar' | 'revertir'): Promise<void> {
    const id = this.cambio().id;
    const llave = `${id}:${accion}`;
    const clave = this.claves.get(llave) ?? nuevoId();
    this.claves.set(llave, clave);
    this.pendiente.set(null);
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const nuevo = await this.api[accion](id, clave);
      this.claves.delete(llave);
      this.cambiado.emit(nuevo);
    } catch (e) {
      const f = leerErrorCoach(e);
      this.error.set(f.message);
      if (f.desactualizado) this.desactualizado.emit();
    } finally {
      this.ocupado.set(false);
    }
  }
}
