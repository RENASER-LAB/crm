import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import { Marca } from '../../core/marcas/marcas';
import { MINUTOS_AVISO, MINUTOS_RECORDATORIO, TestimoniosApi, errorDeTestimonio, validarMinutos } from '../../core/testimonios/testimonios-api';

/**
 * «Testimonios y publicador» de una marca (spec 044, D-10): si el bot pide testimonios a quienes cuentan un cambio (nace
 * apagado y se guarda al instante) y a los cuántos minutos se le recuerda a la administradora y se avisa al jefe cuando no
 * marca «Publicado». Mismo patrón que «Alertas al equipo».
 */
@Component({
  selector: 'app-testimonios-marca',
  template: `
    <section aria-labelledby="t-testimonios">
      <h2 id="t-testimonios">Testimonios y publicador de grupos</h2>
      <div class="card bloque">
        <label class="fila">
          <input type="checkbox" name="pedirTestimonios" [checked]="pedir()" [disabled]="bloqueado()" (change)="cambiarPedir($any($event.target))" />
          <span><b>Pedir testimonios.</b> Si alguien cuenta su cambio, el bot le pregunta si deja compartirlo.</span>
        </label>
        <form class="fila" (submit)="$event.preventDefault(); guardarMinutos()" aria-label="Minutos del publicador">
          <label>Recordar a la administradora a los
            <input type="number" name="minutosRecordatorio" min="1" max="240" [value]="recordatorio()" [disabled]="bloqueado()"
                   (input)="recordatorio.set(+$any($event.target).value)" /> min</label>
          <label>y avisar al jefe a los
            <input type="number" name="minutosAviso" min="1" max="240" [value]="aviso()" [disabled]="bloqueado()"
                   (input)="aviso.set(+$any($event.target).value)" /> min</label>
          <button type="submit" [disabled]="bloqueado() || problemas().length > 0">Guardar minutos</button>
        </form>
        @for (p of problemas(); track p) { <p class="error" role="status">{{ p }}</p> }
        @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
        @if (guardado(); as g) { <p class="ok" role="status">{{ g }}</p> }
        @if (marca().archivada) { <p class="muted">La marca está archivada: restáurala para cambiar esto.</p> }
      </div>
    </section>
  `,
  styles: `
    :host { display: block; margin-top: var(--e-5); }
    h2 { font-size: 1.05rem; margin: 0 0 var(--e-2); }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    p { margin: 0; }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-2) var(--e-3); align-items: center; }
    input[type='number'] { width: 4.5rem; }
    .error { color: var(--peligro); }
    .ok { color: var(--ok-texto); }
  `,
})
export class TestimoniosMarca {
  private readonly api = inject(TestimoniosApi);

  readonly marca = input.required<Marca>();

  protected readonly pedir = linkedSignal(() => this.marca().pedirTestimonios ?? false);
  protected readonly recordatorio = linkedSignal(() => this.marca().minutosRecordatorio ?? MINUTOS_RECORDATORIO);
  protected readonly aviso = linkedSignal(() => this.marca().minutosAviso ?? MINUTOS_AVISO);
  protected readonly error = signal<string | null>(null);
  protected readonly guardado = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly bloqueado = computed(() => this.ocupado() || this.marca().archivada);
  protected readonly problemas = computed(() => validarMinutos(this.recordatorio(), this.aviso()));

  protected async cambiarPedir(caja: HTMLInputElement): Promise<void> {
    const quiere = caja.checked;
    await this.guardar(async () => this.pedir.set((await this.api.pedirTestimonios(this.marca().id, quiere)).pedirTestimonios), () => (caja.checked = !quiere));
  }

  protected async guardarMinutos(): Promise<void> {
    if (this.problemas().length) return;
    await this.guardar(async () => {
      const r = await this.api.minutosDelPublicador(this.marca().id, this.recordatorio(), this.aviso());
      this.recordatorio.set(r.minutosRecordatorio);
      this.aviso.set(r.minutosAviso);
    });
  }

  /** Una escritura: ocupa el bloque y dice el resultado en llano; si falla, `deshacer` devuelve el control a como estaba. */
  private async guardar(accion: () => Promise<void>, deshacer: () => void = () => undefined): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    this.guardado.set(null);
    try {
      await accion();
      this.guardado.set('Guardado.');
    } catch (e) {
      deshacer();
      this.error.set(errorDeTestimonio(e));
    } finally {
      this.ocupado.set(false);
    }
  }
}
