import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import {
  Faq,
  FaqApi,
  LIMITES,
  ErrorFaq,
  estadoEnElBot,
  leerErrorFaq,
  palabrasDesde,
  textoDePalabras,
} from '../../core/conocimiento/faq-api';
import { Marca } from '../../core/marcas/marcas';
import { nuevoId } from '../../shared/id';
import { Etiqueta } from '../../shared/ui/etiqueta';

interface Editor {
  /** `null` = nueva. */
  id: string | null;
  revision: number | null;
  /** La Idempotency-Key de la nueva: se conserva hasta que se guarde para que repetir no cree otra. */
  clave: string | null;
  pregunta: string;
  palabras: string;
  respuesta: string;
}

/**
 * «Cerebro» de una marca (spec 038, C1): lo que sus asistentes saben además de su guía. Son las mismas preguntas frecuentes de
 * Ajustes, pero de esta marca: cada una lleva `marcaId` y el CRM nunca las mezcla con las generales ni con las de otra marca.
 * Sin ninguna, el agente de la marca conversa solo con su guía.
 */
@Component({
  selector: 'app-cerebro-marca',
  imports: [Etiqueta, NgTemplateOutlet],
  template: `
    <section aria-labelledby="t-cerebro">
      <h2 id="t-cerebro">Cerebro</h2>
      <div class="card bloque">
        <p class="muted">Lo que sabe esta marca y no depende de un evento: qué ofrece, cómo se paga, dónde atiende.</p>

        @if (cargando() && !lista().length) {
          <p class="muted" role="status">Cargando el cerebro…</p>
        } @else if (errorCarga()) {
          <div class="fila-error" role="status">
            <p>No pudimos cargar el cerebro de la marca.</p>
            <button type="button" (click)="cargar()">Reintentar</button>
          </div>
        } @else {
          @if (!vigentes().length && !editor()) {
            <p class="sin-cerebro" id="sin-cerebro" role="status">
              Sin cerebro: el agente de esta marca usa solo su guía.
            </p>
          }
          @if (!editor() && !marca().archivada) {
            <button type="button" id="agregar-pregunta" (click)="nueva()">Agregar una pregunta</button>
          } @else if (!editor()) {
            <p class="muted">La marca está archivada: restáurala para agregar preguntas.</p>
          }
          @if (editor(); as e) {
            @if (e.id === null) { <ng-container [ngTemplateOutlet]="formulario" /> }
          }

          <ul class="lista" aria-label="Preguntas del cerebro">
            @for (f of vigentes(); track f.id) {
              <li class="faq" [attr.data-faq]="f.id">
                @if (editor()?.id === f.id) {
                  <ng-container [ngTemplateOutlet]="formulario" />
                } @else {
                  <div class="cabeza">
                    <b class="pregunta">{{ f.pregunta }}</b>
                    <app-etiqueta [texto]="estado(f).texto" [tono]="estado(f).tono" />
                  </div>
                  <p class="respuesta">{{ f.respuesta }}</p>
                  @if (confirmando() === f.id) {
                    <div class="acciones" role="group" aria-label="Confirmar retiro">
                      <span>¿Retirar esta pregunta?</span>
                      <button type="button" (click)="confirmando.set(null)" [disabled]="ocupado()">No</button>
                      <button type="button" class="primary" (click)="retirar(f)" [disabled]="ocupado()">Sí, retirar</button>
                    </div>
                  } @else {
                    <div class="acciones">
                      <button type="button" (click)="cambiar(f)" [disabled]="ocupado() || marca().archivada">Cambiar</button>
                      <button type="button" (click)="confirmando.set(f.id)" [disabled]="ocupado()">Retirar</button>
                    </div>
                  }
                }
              </li>
            }
          </ul>
        }
        @if (aviso(); as a) { <p class="aviso" role="status">{{ a }}</p> }
      </div>
    </section>

    <ng-template #formulario>
      @if (editor(); as e) {
        <form class="editor" (submit)="$event.preventDefault(); guardar()" [attr.aria-label]="e.id ? 'Cambiar pregunta' : 'Nueva pregunta'">
          @if (error(); as err) { <p class="error" role="alert">{{ err.mensaje }}</p> }
          <label class="campo">
            <span class="etiqueta">Pregunta</span>
            <input type="text" name="pregunta" [maxLength]="limites.pregunta" [value]="e.pregunta" [disabled]="ocupado()"
                   placeholder="Ej.: ¿Qué ofrece la marca?" (input)="escribir('pregunta', $any($event.target).value)" />
            @if (error()?.campos?.pregunta; as m) { <small class="error">{{ m }}</small> }
          </label>
          <label class="campo">
            <span class="etiqueta">Cuándo responde</span>
            <input type="text" name="palabras" [value]="e.palabras" [disabled]="ocupado()"
                   placeholder="Ej.: qué ofrecen, servicios, precios" (input)="escribir('palabras', $any($event.target).value)" />
            <small class="muted">Palabras o frases que la gente escribe, separadas por comas.</small>
            @if (error()?.campos?.palabras; as m) { <small class="error">{{ m }}</small> }
          </label>
          <label class="campo">
            <span class="etiqueta">Respuesta</span>
            <textarea name="respuesta" rows="4" [maxLength]="limites.respuesta" [value]="e.respuesta" [disabled]="ocupado()"
                      (input)="escribir('respuesta', $any($event.target).value)"></textarea>
            @if (error()?.campos?.respuesta; as m) { <small class="error">{{ m }}</small> }
          </label>
          <div class="acciones">
            <button type="submit" class="primary" [disabled]="ocupado()">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
            <button type="button" (click)="cerrar()" [disabled]="ocupado()">Cancelar</button>
          </div>
        </form>
      }
    </ng-template>
  `,
  styles: `
    :host { display: block; margin-top: var(--e-5); }
    h2 { font-size: 1.05rem; margin: 0 0 var(--e-2); }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    p { margin: 0; }
    .sin-cerebro { color: var(--texto-sec); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; }
    .faq { display: grid; gap: var(--e-2); padding: var(--e-3) 0; border-top: 1px solid var(--borde); }
    .faq:first-child { border-top: 0; }
    .cabeza { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: baseline; justify-content: space-between; }
    .pregunta { overflow-wrap: anywhere; }
    .respuesta { white-space: pre-line; overflow-wrap: anywhere; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .editor { display: grid; gap: var(--e-2); }
    .campo { display: grid; gap: 0.25rem; min-width: 0; }
    .error { color: var(--peligro); }
    .fila-error { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    #agregar-pregunta { justify-self: start; }
  `,
})
export class CerebroMarca {
  private readonly api = inject(FaqApi);

  readonly marca = input.required<Marca>();

  protected readonly limites = LIMITES;
  protected readonly lista = signal<Faq[]>([]);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal(false);
  protected readonly editor = signal<Editor | null>(null);
  protected readonly error = signal<ErrorFaq | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly confirmando = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly vigentes = computed(() => this.lista().filter((f) => !f.retirada));
  protected readonly estado = estadoEnElBot;
  private readonly idMarca = computed(() => this.marca().id);

  constructor() {
    // Pide el cerebro cuando se sabe la marca (y de nuevo si cambia de una a otra).
    effect(() => {
      const id = this.idMarca();
      untracked(() => void this.cargar(id));
    });
  }

  protected cargar(id: string = this.marca().id): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(false);
    return this.api
      .listar(id)
      .then((l) => this.lista.set(l))
      .catch(() => this.errorCarga.set(true))
      .finally(() => this.cargando.set(false));
  }

  protected nueva(): void {
    this.abrir({ id: null, revision: null, clave: nuevoId(), pregunta: '', palabras: '', respuesta: '' });
  }

  protected cambiar(f: Faq): void {
    this.abrir({ id: f.id, revision: f.revision, clave: null, pregunta: f.pregunta, palabras: textoDePalabras(f.palabras), respuesta: f.respuesta });
  }

  private abrir(e: Editor): void {
    this.error.set(null);
    this.aviso.set(null);
    this.confirmando.set(null);
    this.editor.set(e);
  }

  protected cerrar(): void {
    this.editor.set(null);
    this.error.set(null);
  }

  protected escribir(campo: 'pregunta' | 'palabras' | 'respuesta', valor: string): void {
    this.editor.update((e) => (e ? { ...e, [campo]: valor } : e));
  }

  protected async guardar(): Promise<void> {
    const e = this.editor();
    if (!e || this.ocupado()) return;
    const cuerpo = {
      pregunta: e.pregunta.trim(),
      palabras: palabrasDesde(e.palabras),
      respuesta: e.respuesta.trim(),
      marcaId: this.marca().id,
    };
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (e.id === null) await this.api.crear(cuerpo, e.clave!);
      else await this.api.cambiar(e.id, cuerpo, e.revision!);
      this.editor.set(null);
      this.aviso.set('Guardado. El bot la aprende en un minuto.');
      await this.cargar();
    } catch (x) {
      const leido = leerErrorFaq(x);
      this.error.set(leido);
      if (leido.codigo === 'no_existe' || leido.codigo === 'revision_obsoleta') {
        this.editor.set(null);
        this.aviso.set(leido.mensaje);
        await this.cargar();
      }
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async retirar(f: Faq): Promise<void> {
    this.ocupado.set(true);
    try {
      await this.api.retirar(f.id);
      this.confirmando.set(null);
      this.aviso.set('Retirada: el bot deja de usarla en un minuto.');
      await this.cargar();
    } catch (x) {
      this.aviso.set(leerErrorFaq(x).mensaje);
    } finally {
      this.ocupado.set(false);
    }
  }
}
