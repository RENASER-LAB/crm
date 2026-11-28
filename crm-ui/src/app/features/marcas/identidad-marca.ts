import { Component, computed, inject, input, linkedSignal, output, signal } from '@angular/core';
import { LIMITE_VOZ, Marca, MarcasApi, errorDeLogo, mensajeDeError } from '../../core/marcas/marcas';
import { LogoMarca } from './logo-marca';

/**
 * «Identidad» de una marca (spec 038, C1): su logo y su voz. El logo se ve en la lista de marcas y en esta pantalla;
 * la voz es cómo habla la marca y la toman los asistentes de sus números. Una marca archivada no se edita.
 */
@Component({
  selector: 'app-identidad-marca',
  imports: [LogoMarca],
  template: `
    <section aria-labelledby="t-identidad">
      <h2 id="t-identidad">Identidad</h2>
      <div class="card bloque">
        <div class="logo-fila">
          <app-logo-marca style="--tam: 4rem" [id]="marca().id" [tieneLogo]="marca().tieneLogo"
                          [iniciales]="marca().iniciales" [color]="marca().color" [version]="version()" />
          <div class="logo-acciones">
            <input #archivo type="file" class="oculto" accept="image/png,image/jpeg" aria-label="Archivo del logo"
                   (change)="subir($event)" />
            <button type="button" id="subir-logo" [disabled]="bloqueada()" (click)="archivo.click()">
              {{ marca().tieneLogo ? 'Cambiar logo' : 'Subir logo' }}
            </button>
            @if (marca().tieneLogo) {
              <button type="button" id="quitar-logo" [disabled]="bloqueada()" (click)="quitar()">Quitar logo</button>
            }
            <span class="muted ayuda">PNG o JPG, hasta 5 MB. Sin logo se usan las iniciales.</span>
          </div>
        </div>

        <label class="voz">
          <span class="etiqueta">Voz de la marca <span class="muted">(opcional)</span></span>
          <textarea name="voz" rows="3" [attr.maxlength]="limite" [disabled]="marca().archivada" [value]="voz()"
                    (input)="voz.set($any($event.target).value)"
                    placeholder="Cómo habla: cercana y directa, sin tecnicismos, tuteo…"></textarea>
          <span class="contador" [class.excedido]="excedida()" aria-live="polite">{{ voz().length }}/{{ limite }}</span>
        </label>
        <div class="acciones">
          <button type="button" class="primary" id="guardar-voz" [disabled]="!puedeGuardarVoz()" (click)="guardarVoz()">
            {{ ocupado() ? 'Guardando…' : 'Guardar voz' }}
          </button>
        </div>

        @if (marca().archivada) { <p class="muted" role="status">La marca está archivada: restáurala para cambiar su identidad.</p> }
        @if (aviso(); as a) { <p [class.error]="a.malo" [attr.role]="a.malo ? 'alert' : 'status'">{{ a.texto }}</p> }
      </div>
    </section>
  `,
  styles: `
    :host { display: block; margin-top: var(--e-5); }
    h2 { font-size: 1.05rem; margin: 0 0 var(--e-2); }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    .logo-fila { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; }
    .logo-acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .ayuda { font-size: var(--fs-sm); }
    .oculto { display: none; }
    .voz { display: grid; gap: 0.25rem; }
    .contador { justify-self: end; font-size: var(--fs-sm); color: var(--texto-sec); font-variant-numeric: tabular-nums; }
    .contador.excedido { color: var(--peligro); }
    .acciones { display: flex; gap: var(--e-2); }
    p { margin: 0; }
  `,
})
export class IdentidadMarca {
  private readonly api = inject(MarcasApi);

  readonly marca = input.required<Marca>();
  /** La marca ya cambió en el servidor: la pantalla vuelve a leerla. */
  readonly cambiada = output<void>();

  protected readonly limite = LIMITE_VOZ;
  protected readonly voz = linkedSignal(() => this.marca().voz ?? '');
  protected readonly version = signal(0);
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);

  protected readonly excedida = computed(() => this.voz().length > LIMITE_VOZ);
  protected readonly bloqueada = computed(() => this.marca().archivada || this.ocupado());
  protected readonly puedeGuardarVoz = computed(
    () => !this.bloqueada() && !this.excedida() && this.voz().trim() !== (this.marca().voz ?? '').trim(),
  );

  protected async subir(evento: Event): Promise<void> {
    const campo = evento.target as HTMLInputElement;
    const archivo = campo.files?.[0];
    campo.value = '';
    if (!archivo) return;
    const mal = errorDeLogo(archivo);
    if (mal) {
      this.aviso.set({ texto: mal, malo: true });
      return;
    }
    await this.hacer(() => this.api.subirLogo(this.marca().id, archivo), 'Logo guardado.', true);
  }

  protected quitar(): Promise<void> {
    return this.hacer(() => this.api.quitarLogo(this.marca().id), 'Logo quitado.', true);
  }

  protected guardarVoz(): Promise<void> {
    const m = this.marca();
    const voz = this.voz().trim();
    return this.hacer(
      () => this.api.editar(m.id, { nombre: m.nombre, iniciales: m.iniciales, color: m.color, voz: voz || null }),
      'Voz guardada.',
      false,
    );
  }

  private async hacer(llamada: () => Promise<unknown>, listo: string, cambiaLogo: boolean): Promise<void> {
    this.ocupado.set(true);
    this.aviso.set(null);
    try {
      await llamada();
      if (cambiaLogo) this.version.update((v) => v + 1);
      this.aviso.set({ texto: listo, malo: false });
      this.cambiada.emit();
    } catch (e) {
      this.aviso.set({ texto: mensajeDeError(e), malo: true });
    } finally {
      this.ocupado.set(false);
    }
  }
}
