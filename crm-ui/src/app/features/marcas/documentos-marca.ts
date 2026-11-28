import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { AgenteApi, leerErrorAgente } from '../../core/agente/agente-api';
import {
  Documento, DocumentoNuevo, LIMITE_DOCUMENTO, LIMITE_TITULO, MAX_DOCUMENTOS, MAX_PALABRAS, TipoDocumento,
} from '../../core/agente/agente-modelos';
import { Marca } from '../../core/marcas/marcas';
import { nuevoId } from '../../shared/id';
import { Etiqueta } from '../../shared/ui/etiqueta';

interface Editor {
  id: string | null;
  revision: number | null;
  clave: string | null;
  tipo: TipoDocumento;
  titulo: string;
  texto: string;
  palabras: string;
  siempre: boolean;
  activo: boolean;
}

export function palabrasDe(texto: string): string[] {
  return texto.split(',').map((p) => p.trim()).filter(Boolean);
}

/**
 * Documentos del segundo cerebro (spec 041, R10): material largo que el agente consulta además de las preguntas frecuentes.
 * Las preguntas cortas siguen en «Cerebro»; aquí van los textos de venta y las respuestas a objeciones.
 */
@Component({
  selector: 'app-documentos-marca',
  imports: [Etiqueta],
  template: `
    <div class="card bloque">
      <p class="muted">Textos que el agente consulta cuando la conversación los pide. Las preguntas cortas van en «Cerebro».</p>
      @if (cargando() && !lista().length) {
        <p class="muted" role="status">Cargando documentos…</p>
      } @else if (errorCarga()) {
        <div class="fila"><p role="alert">No pudimos cargar los documentos.</p><button type="button" (click)="cargar()">Reintentar</button></div>
      } @else {
        @if (!editor() && !marca().archivada) {
          <button type="button" id="nuevo-documento" class="alta" (click)="nuevo()" [disabled]="lista().length >= tope">Agregar un documento</button>
          @if (lista().length >= tope) { <p class="muted">Ya hay {{ tope }} documentos: quita uno para agregar otro.</p> }
        }
        @if (editor(); as e) {
          <form class="editor" (submit)="$event.preventDefault(); guardar()" [attr.aria-label]="e.id ? 'Cambiar documento' : 'Documento nuevo'">
            <label class="campo"><span class="etiqueta">Título</span>
              <input type="text" name="titulo" [maxLength]="limTitulo" [value]="e.titulo" [disabled]="ocupado()" (input)="escribir('titulo', $any($event.target).value)" /></label>
            <label class="campo"><span class="etiqueta">Tipo</span>
              <select name="tipo" [disabled]="ocupado()" (change)="escribir('tipo', $any($event.target).value)">
                <option value="CEREBRO" [selected]="e.tipo === 'CEREBRO'">Información</option>
                <option value="OBJECION" [selected]="e.tipo === 'OBJECION'">Respuesta a una objeción</option>
              </select></label>
            <label class="campo"><span class="etiqueta">Texto</span>
              <textarea name="texto" rows="6" [maxLength]="limTexto" [value]="e.texto" [disabled]="ocupado()" (input)="escribir('texto', $any($event.target).value)"></textarea>
              <small class="muted contador">{{ e.texto.length }} / {{ limTexto }}</small></label>
            <label class="campo"><span class="etiqueta">Cuándo se usa</span>
              <input type="text" name="palabras" [value]="e.palabras" [disabled]="ocupado()" placeholder="Palabras que la gente escribe, separadas por comas"
                     (input)="escribir('palabras', $any($event.target).value)" />
              <small class="muted" [class.excede]="nPalabras() > maxPalabras">{{ nPalabras() }} / {{ maxPalabras }} palabras</small></label>
            <label class="marca"><input type="checkbox" name="siempre" [checked]="e.siempre" [disabled]="ocupado()" (change)="escribir('siempre', $any($event.target).checked)" />
              Usar siempre, sin esperar las palabras</label>
            <label class="marca"><input type="checkbox" name="activo" [checked]="e.activo" [disabled]="ocupado()" (change)="escribir('activo', $any($event.target).checked)" />
              Activo</label>
            @if (error(); as m) { <p class="error" role="alert">{{ m }}</p> }
            <div class="acciones">
              <button type="submit" class="primary" [disabled]="ocupado() || !valido()">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
              <button type="button" (click)="editor.set(null)" [disabled]="ocupado()">Cancelar</button>
            </div>
          </form>
        }
        <ul class="lista" aria-label="Documentos del agente">
          @for (d of lista(); track d.id) {
            <li [attr.data-documento]="d.id">
              <div class="cabeza">
                <b>{{ d.titulo }}</b>
                <app-etiqueta [texto]="d.activo ? 'Activo' : 'Apagado'" [tono]="d.activo ? 'ok' : 'neutro'" />
                @if (d.siempre) { <app-etiqueta texto="Siempre" tono="info" /> }
                @if (d.tipo === 'OBJECION') { <app-etiqueta texto="Objeción" tono="neutro" /> }
              </div>
              @if (confirmando() === d.id) {
                <div class="acciones" role="group" aria-label="Confirmar quitar">
                  <span>¿Quitar este documento?</span>
                  <button type="button" (click)="confirmando.set(null)" [disabled]="ocupado()">No</button>
                  <button type="button" class="primary" (click)="quitar(d)" [disabled]="ocupado()">Sí, quitar</button>
                </div>
              } @else {
                <div class="acciones">
                  <button type="button" (click)="cambiar(d)" [disabled]="ocupado() || marca().archivada">Cambiar</button>
                  <button type="button" (click)="confirmando.set(d.id)" [disabled]="ocupado() || marca().archivada">Quitar</button>
                </div>
              }
            </li>
          } @empty {
            <li class="muted">Todavía no hay documentos.</li>
          }
        </ul>
      }
      @if (aviso(); as a) { <p class="ok" role="status">{{ a }}</p> }
    </div>
  `,
  styles: `
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    p { margin: 0; }
    .alta { justify-self: start; }
    .editor { display: grid; gap: var(--e-2); }
    .campo { display: grid; gap: 0.25rem; min-width: 0; }
    .marca { display: flex; gap: var(--e-2); align-items: center; }
    .contador { justify-self: end; font-variant-numeric: tabular-nums; }
    .excede, .error { color: var(--peligro); }
    .ok { color: var(--ok-texto); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; }
    .lista li { display: grid; gap: var(--e-2); padding: var(--e-3) 0; border-top: 1px solid var(--borde); }
    .lista li:first-child { border-top: 0; }
    .cabeza, .acciones, .fila { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
  `,
})
export class DocumentosMarca {
  private readonly api = inject(AgenteApi);

  readonly marca = input.required<Marca>();

  protected readonly limTitulo = LIMITE_TITULO;
  protected readonly limTexto = LIMITE_DOCUMENTO;
  protected readonly maxPalabras = MAX_PALABRAS;
  protected readonly tope = MAX_DOCUMENTOS;
  protected readonly lista = signal<Documento[]>([]);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal(false);
  protected readonly editor = signal<Editor | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly confirmando = signal<string | null>(null);
  protected readonly nPalabras = computed(() => palabrasDe(this.editor()?.palabras ?? '').length);
  protected readonly valido = computed(() => {
    const e = this.editor();
    return !!e && !!e.titulo.trim() && !!e.texto.trim() && e.texto.length <= LIMITE_DOCUMENTO && this.nPalabras() <= MAX_PALABRAS;
  });

  constructor() {
    effect(() => {
      const id = this.marca().id;
      untracked(() => void this.cargar(id));
    });
  }

  protected async cargar(id: string = this.marca().id): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(false);
    try {
      this.lista.set(await this.api.documentos(id));
    } catch {
      this.errorCarga.set(true);
    } finally {
      this.cargando.set(false);
    }
  }

  protected nuevo(): void {
    this.abrir({ id: null, revision: null, clave: nuevoId(), tipo: 'CEREBRO', titulo: '', texto: '', palabras: '', siempre: false, activo: true });
  }

  protected cambiar(d: Documento): void {
    this.abrir({ id: d.id, revision: d.revision, clave: null, tipo: d.tipo, titulo: d.titulo, texto: d.texto, palabras: d.palabras.join(', '), siempre: d.siempre, activo: d.activo });
  }

  private abrir(e: Editor): void {
    this.error.set(null);
    this.aviso.set(null);
    this.confirmando.set(null);
    this.editor.set(e);
  }

  protected escribir(campo: keyof Editor, valor: unknown): void {
    this.editor.update((e) => (e ? { ...e, [campo]: valor } : e));
  }

  protected async guardar(): Promise<void> {
    const e = this.editor();
    if (!e || this.ocupado() || !this.valido()) return;
    const cuerpo: DocumentoNuevo = {
      tipo: e.tipo, titulo: e.titulo.trim(), texto: e.texto.trim(), palabras: palabrasDe(e.palabras), siempre: e.siempre, activo: e.activo,
    };
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (e.id === null) await this.api.crearDocumento(this.marca().id, cuerpo, e.clave!);
      else await this.api.cambiarDocumento(this.marca().id, e.id, cuerpo, e.revision!);
      this.editor.set(null);
      this.aviso.set('Guardado. El agente lo usa en un minuto.');
      await this.cargar();
    } catch (x) {
      const f = leerErrorAgente(x);
      this.error.set(f.message);
      if (f.conflicto) await this.cargar();
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async quitar(d: Documento): Promise<void> {
    this.ocupado.set(true);
    try {
      await this.api.quitarDocumento(this.marca().id, d.id);
      this.confirmando.set(null);
      this.aviso.set('Quitado: el agente deja de usarlo en un minuto.');
      await this.cargar();
    } catch (x) {
      this.aviso.set(leerErrorAgente(x).message);
    } finally {
      this.ocupado.set(false);
    }
  }
}
