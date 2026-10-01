import { Component, effect, inject, input, signal, untracked } from '@angular/core';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { AsistenteIaApi, ResumenIa, etiquetaIntencion, trozos } from '../../core/ia/asistente-ia';

type Copiado = 'no' | 'si' | 'error';

/**
 * «✨ Resumir» en el panel de una conversación: resumen, intención, siguiente paso y un borrador
 * de respuesta que se puede copiar.
 *
 * No envía nada: el borrador se copia al portapapeles y la persona decide qué hacer con él.
 * Los `[COMPLETAR …]` van resaltados: son datos que la IA no sabía y no inventó.
 *
 * Solo se pide al pulsar (cada resumen es una consulta al modelo) y se borra al cambiar de
 * conversación, para no enseñar el resumen de otra persona.
 */
@Component({
  selector: 'app-resumen-ia',
  template: `
    <section class="ia" aria-label="Resumen con IA">
      @if (!resultado() && !cargando()) {
        <button type="button" class="resumir" (click)="resumir()">✨ Resumir</button>
        @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
      } @else if (cargando()) {
        <p class="cargando" aria-live="polite">✨ Resumiendo la conversación…</p>
      } @else if (resultado(); as r) {
        <div class="cabecera">
          <span class="chip" [attr.data-intencion]="r.intencion">{{ etiqueta(r.intencion) }}</span>
          <button type="button" class="enlace" (click)="resumir()">Volver a resumir</button>
          <button type="button" class="enlace" (click)="cerrar()" aria-label="Cerrar resumen">✕</button>
        </div>
        <p class="resumen">{{ r.resumen }}</p>
        <p class="paso"><strong>Siguiente paso:</strong> {{ r.siguientePaso }}</p>
        @if (r.borradorRespuesta; as b) {
          <div class="borrador">
            <span class="titulo">Borrador de respuesta</span>
            <p class="texto">
              @for (t of trozos(b); track $index) {
                @if (t.marcador) { <mark>{{ t.texto }}</mark> } @else { <span>{{ t.texto }}</span> }
              }
            </p>
            <button type="button" (click)="copiar(b)">{{ copiado() === 'si' ? '✓ Copiado' : 'Copiar' }}</button>
            @if (copiado() === 'error') { <small class="error">No se pudo copiar: selecciónalo y cópialo a mano.</small> }
          </div>
        }
        <small class="nota">Hecho por IA: revísalo antes de usarlo. No se envió nada.</small>
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .ia { display: grid; gap: 8px; padding: 10px 16px; border-bottom: 1px solid var(--linea, #e4e4e7); font-size: 14px; }
    .resumir { justify-self: start; }
    .cargando, .nota { margin: 0; color: var(--tenue, var(--texto-sec)); }
    .nota { font-size: 14px; }
    .error { margin: 0; color: var(--peligro); }
    .cabecera { display: flex; align-items: center; gap: 8px; }
    .cabecera .enlace:first-of-type { margin-left: auto; }
    .enlace { border: 0; background: none; padding: 2px 4px; color: var(--texto-sec); text-decoration: underline; font: inherit; cursor: pointer; }
    .chip { padding: 2px 9px; border-radius: 999px; background: var(--info-fondo); color: var(--info-texto); font-size: 14px; font-weight: 700; }
    .chip[data-intencion='PROBLEMA'], .chip[data-intencion='QUIERE_PERSONA'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .chip[data-intencion='INTERESADO'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .resumen, .paso { margin: 0; line-height: 1.45; }
    .borrador { display: grid; gap: 6px; padding: 8px 10px; border-radius: 10px; background: var(--saliente, #dcf8c6); }
    .borrador .titulo { font-size: 14px; font-weight: 700; letter-spacing: .04em; text-transform: uppercase; color: var(--texto-sec); }
    .borrador .texto { margin: 0; white-space: pre-wrap; line-height: 1.45; }
    .borrador button { justify-self: start; }
    mark { padding: 0 3px; border-radius: 4px; background: var(--aviso-fondo); color: var(--aviso-texto); font-weight: 600; }
  `,
})
export class ResumenIaPanel {
  private readonly api = inject(AsistenteIaApi);

  readonly conversacionId = input.required<string>();

  protected readonly resultado = signal<ResumenIa | null>(null);
  protected readonly cargando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly copiado = signal<Copiado>('no');
  protected readonly etiqueta = etiquetaIntencion;
  protected readonly trozos = trozos;

  /** La conversación para la que se pidió el resumen en vuelo: si cambia, la respuesta se descarta. */
  private pedidaPara: string | null = null;

  constructor() {
    effect(() => {
      this.conversacionId();
      untracked(() => this.cerrar());
    });
  }

  protected async resumir(): Promise<void> {
    const id = this.conversacionId();
    this.pedidaPara = id;
    this.cargando.set(true);
    this.error.set(null);
    this.copiado.set('no');
    try {
      const r = await this.api.resumir(id);
      if (this.pedidaPara === id) this.resultado.set(r);
    } catch (e) {
      if (this.pedidaPara === id) {
        this.resultado.set(null);
        this.error.set(errorLegible(e, 'No se pudo resumir la conversación.'));
      }
    } finally {
      if (this.pedidaPara === id) this.cargando.set(false);
    }
  }

  protected cerrar(): void {
    this.pedidaPara = null;
    this.resultado.set(null);
    this.cargando.set(false);
    this.error.set(null);
    this.copiado.set('no');
  }

  protected async copiar(texto: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(texto);
      this.copiado.set('si');
    } catch {
      this.copiado.set('error');
    }
  }
}
