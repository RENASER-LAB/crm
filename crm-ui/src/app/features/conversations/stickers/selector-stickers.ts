import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, effect, inject, input, output, signal, viewChild } from '@angular/core';
import { falloDe } from '../../../core/conversaciones/bandeja-api';
import { StickerGuardado, urlDeSticker } from '../../../core/conversaciones/stickers-api';
import { Icono } from '../../../shared/icono';
import { moverConFlechas } from '../flechas';
import { textoDeCarga } from '../presentacion';
import { DOBLE_CLIC_MS } from '../toques';
import { ColeccionStickers, stickersRecientes, textoDeSticker } from './coleccion';

export interface StickerElegido {
  /** El chat que se veía al tocarlo. */
  readonly chat: string;
  readonly sticker: StickerGuardado;
}

/**
 * La pestaña «Stickers» del panel de los emojis (spec 055): arriba los que se mandaron hace poco desde este navegador y debajo los demás del equipo.
 * Tocar uno lo manda. Con «Quitar», tocarlo lo quita, y se puede deshacer.
 */
@Component({
  selector: 'app-selector-stickers',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  template: `
    <div class="cabeza">
      <button type="button" class="crear" (click)="archivo.click()"><app-icono nombre="agregar" />Crear sticker</button>
      <input #archivo type="file" accept="image/*" hidden (change)="alElegir(archivo)" />
      @if (quitando()) {
        <button type="button" (click)="quitando.set(false)">Listo</button>
      } @else if (coleccion.lista()?.length) {
        <button type="button" (click)="empezarAQuitar()">Quitar</button>
      }
    </div>
    @if (detenido() && !quitando()) { <p class="aviso detenido" role="status">No sabemos si llegó lo anterior. Pulsa «Comprobar» y podrás mandar otro.</p> }
    @if (coleccion.lista(); as todos) {
      <!-- Sin «mousedown» del navegador el cursor no se va del mensaje. -->
      <div #lista class="lista" [class.apagada]="detenido() && !quitando()" tabindex="0" role="group" aria-label="Stickers" (mousedown)="$event.preventDefault()" (click)="alPulsar($event)" (keydown)="alTeclear($event)">
        @for (s of secciones(); track s.nombre) {
          <section [attr.aria-label]="s.nombre">
            <h3>{{ s.nombre }}</h3>
            <div class="cuadros">
              @for (x of s.stickers; track x.id) {
                <button type="button" tabindex="-1" [attr.data-sticker]="x.id" [attr.aria-label]="nombrar(x, s.desde + $index)">
                  @if (rotas().has(x.id)) { <span class="rota"><app-icono nombre="imagen" />Reintentar</span> }
                  @else { <img [src]="url(x.id)" alt="" loading="lazy" decoding="async" draggable="false" (error)="alFallar(x.id)" /> }
                  @if (quitando()) { <app-icono class="cruz" nombre="cerrar" /> }
                </button>
              }
            </div>
          </section>
        }
        @if (!todos.length) {
          <div class="vacio">
            <b>Aún no hay stickers</b>
            <p>Mándalos desde tu celular al WhatsApp del CRM. Cuando lleguen al chat, toca cada uno y elige «Guardar sticker».</p>
            <p>También puedes crear uno con una foto.</p>
          </div>
        }
      </div>
    } @else if (coleccion.fallo(); as f) {
      <p class="aviso" role="alert">{{ sinCargar(f) }} <button type="button" (click)="coleccion.cargar()">Reintentar</button></p>
    } @else {
      <p class="aviso" role="status">Cargando los stickers…</p>
    }
    @if (error(); as e) {
      <p class="pie mal" role="alert"><span>{{ e }}</span><button type="button" (click)="error.set(null)">Cerrar</button></p>
    } @else if (coleccion.yaEstaba()) {
      <p class="pie" role="status"><span>Ese sticker ya estaba guardado</span><button type="button" (click)="coleccion.yaEstaba.set(false)">Cerrar</button></p>
    } @else if (coleccion.quitados().length; as n) {
      <p class="pie" role="status"><span>{{ n === 1 ? 'Sticker quitado' : n + ' stickers quitados' }}</span><button type="button" (click)="deshacer()">Deshacer</button></p>
    }
  `,
  styles: `
    :host { position: relative; display: flex; flex-direction: column; min-height: 0; height: 100%; }
    .cabeza { display: flex; flex: none; justify-content: space-between; padding: 0 0.375rem; border-bottom: 1px solid var(--borde); }
    .cabeza button { display: flex; align-items: center; gap: 0.375rem; min-height: 2.75rem; padding: 0 0.625rem; border: 0; border-radius: var(--r-md); background: none; color: var(--acento-texto); font-size: var(--fs-sm); font-weight: 600; }
    .cabeza app-icono { width: 1.125rem; height: 1.125rem; }
    .lista { flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; padding: 0 0.5rem 0.5rem; }
    .lista:focus-visible { outline-offset: -2px; }
    h3 { margin: 0; padding: 0.625rem 0.375rem 0.25rem; color: var(--texto-sec); font-size: 0.8125rem; font-weight: 500; }
    .cuadros { display: grid; grid-template-columns: repeat(auto-fill, minmax(4.75rem, 1fr)); gap: 0.125rem; }
    .cuadros button { position: relative; display: block; min-width: 0; min-height: 0; aspect-ratio: 1; padding: 0.375rem; border: 0; border-radius: 0.625rem; background: none; transition: transform var(--dur-rapida) var(--ease-out); }
    .cuadros button:active { transform: scale(0.95); }
    .cuadros button:focus-visible { outline-offset: -2px; background: var(--superficie-2); }
    img { display: block; width: 100%; height: 100%; object-fit: contain; pointer-events: none; }
    .rota { display: grid; place-content: center; justify-items: center; gap: 0.125rem; height: 100%; border-radius: 0.5rem; background: var(--superficie-2); color: var(--texto-sec); font-size: 0.6875rem; font-weight: 400; line-height: 1.2; }
    .rota app-icono { width: 1.25rem; height: 1.25rem; }
    .cruz { position: absolute; top: 0.125rem; right: 0.125rem; box-sizing: border-box; width: 1.5rem; height: 1.5rem; padding: 0.25rem; border: 2px solid var(--superficie); border-radius: 50%; background: var(--peligro); color: var(--superficie); }
    .vacio { display: grid; gap: 0.5rem; max-width: 20rem; margin: 0 auto; padding: 1.5rem 0.75rem; color: var(--texto-sec); font-size: var(--fs-sm); line-height: 1.45; text-align: center; }
    .vacio b { color: var(--texto); font-size: var(--fs-base); }
    .vacio p { margin: 0; }
    .aviso { margin: 0; padding: 1rem; color: var(--texto-sec); font-size: var(--fs-sm); }
    .aviso button { border-radius: var(--r-full); font-size: var(--fs-sm); }
    .detenido { flex: none; padding: 0.5rem 0.875rem; border-bottom: 1px solid var(--borde); color: var(--texto); line-height: 1.35; }
    .apagada .cuadros { opacity: 0.45; }
    /* Debajo de la lista, no encima: el último renglón también se puede tocar. */
    .pie { flex: none; display: flex; align-items: center; justify-content: space-between; margin: 0 0.5rem 0.5rem; padding: 0 0.25rem 0 1rem; border-radius: 0.75rem; background: var(--texto); color: var(--superficie); font-size: var(--fs-sm); line-height: 1.35; box-shadow: var(--sombra-2); transition: opacity 180ms var(--ease-out), transform 180ms var(--ease-out); }
    @starting-style { .pie { opacity: 0; transform: translateY(0.5rem); } }
    .pie.mal { background: var(--mal-fondo); color: var(--mal-texto); }
    .pie span { padding: 0.5rem 0; }
    .pie button, .pie button:hover:not(:disabled) { flex: none; min-height: 2.75rem; padding: 0 0.75rem; border: 0; background: none; color: inherit; font-weight: 700; text-decoration: underline; text-underline-offset: 3px; }
    .pie :focus-visible { outline-color: currentColor; outline-offset: -4px; }
    @media (hover: hover) and (pointer: fine) { .cuadros button:hover { background: var(--superficie-2); } }
    @media (prefers-reduced-motion: reduce) { .pie { transform: none; } }
    /* En una pantalla baja no hay sitio para los dos: va encima, y la lista se puede correr hasta el final. */
    @media (max-height: 480px) {
      .pie { position: absolute; inset: auto 0.5rem 0.5rem; margin: 0; }
      .lista:has(~ .pie) { padding-bottom: 3.75rem; }
    }
  `,
})
export class SelectorStickers {
  protected readonly coleccion = inject(ColeccionStickers);
  private readonly inyector = inject(Injector);

  readonly chat = input.required<string>();
  readonly tactil = input(false);
  /** Hay algo por comprobar: hasta entonces no sale ninguno. */
  readonly detenido = input(false);
  readonly elegir = output<StickerElegido>();
  /** Se eligió una foto para hacer uno. */
  readonly crear = output<File>();

  protected readonly quitando = signal(false);
  /** Dónde y cuándo se quitó el último. */
  private ultimo = { sitio: -1, cuando: 0 };
  /** Los que no cargaron. Tocarlos los pide otra vez: no se manda lo que no se ve. */
  protected readonly rotas = signal<ReadonlySet<string>>(new Set());
  protected readonly error = signal<string | null>(null);
  /** Los de cuando se abrió: si cambiaran al mandar uno, se moverían bajo el dedo. */
  private readonly recientes = stickersRecientes();
  protected readonly secciones = computed(() => {
    const todos = this.coleccion.lista() ?? [];
    if (this.quitando()) return todos.length ? [{ nombre: 'Toca los que quieras quitar', stickers: todos, desde: 1 }] : [];
    const recientes = this.recientes.flatMap((id) => todos.find((s) => s.id === id) ?? []);
    const demas = todos.filter((s) => !recientes.includes(s));
    return [{ nombre: 'Recientes', stickers: recientes, desde: 1 }, { nombre: 'Stickers del equipo', stickers: demas, desde: recientes.length + 1 }].filter((s) => s.stickers.length);
  });

  protected readonly url = urlDeSticker;

  /** Un sticker no dice qué es: queda su lugar y si se mueve. */
  protected nombrar(s: StickerGuardado, n: number): string {
    if (this.quitando()) return `Quitar el sticker ${n}`;
    return this.rotas().has(s.id) ? `Sticker ${n}, sin cargar. Reintentar` : `Sticker ${n}${s.animado ? ', se mueve' : ''}`;
  }
  protected readonly sinCargar = (f: Parameters<typeof textoDeCarga>[1]) => textoDeCarga('los stickers', f);
  private readonly lista = viewChild<ElementRef<HTMLElement>>('lista');

  constructor() {
    void this.coleccion.cargar();
    // Con teclado, las flechas ya los recorren desde que se ven.
    let enfocada = false;
    effect(() => {
      const lista = this.lista()?.nativeElement;
      if (!lista || enfocada || this.tactil()) return;
      enfocada = true;
      lista.focus({ preventScroll: true });
    });
  }

  protected alElegir(campo: HTMLInputElement): void {
    const archivo = campo.files?.[0];
    // El mismo archivo se puede volver a elegir.
    campo.value = '';
    if (archivo) this.crear.emit(archivo);
  }

  protected alFallar(id: string): void {
    this.rotas.update((r) => new Set(r).add(id));
  }

  protected empezarAQuitar(): void {
    this.coleccion.sinAvisos();
    this.quitando.set(true);
  }

  protected alPulsar(e: Event): void {
    const boton = (e.target as HTMLElement).closest<HTMLElement>('[data-sticker]');
    const sticker = this.coleccion.lista()?.find((s) => s.id === boton?.dataset['sticker']);
    if (!boton || !sticker) return;
    if (this.quitando()) {
      const [sitio, cuando] = [this.botones().indexOf(boton), performance.now()];
      // El segundo toque de un toque doble cae en el que ocupó su sitio.
      if (sitio === this.ultimo.sitio && cuando - this.ultimo.cuando < DOBLE_CLIC_MS) return;
      this.ultimo = { sitio, cuando };
      void this.quitar(sticker);
    } else if (this.rotas().has(sticker.id)) {
      this.rotas.update((r) => new Set([...r].filter((x) => x !== sticker.id)));
    } else {
      this.elegir.emit({ chat: this.chat(), sticker });
    }
  }

  protected alTeclear(e: KeyboardEvent): void {
    // Intro se quedó apretado: ya se mandó.
    if (e.key === 'Enter' && e.repeat) return e.preventDefault();
    if (e.key === 'Home' || e.key === 'End') {
      e.preventDefault();
      return this.botones().at(e.key === 'Home' ? 0 : -1)?.focus();
    }
    moverConFlechas(e, this.botones());
  }

  private async quitar(s: StickerGuardado): Promise<void> {
    const donde = this.botones().findIndex((b) => b === document.activeElement);
    this.error.set(null);
    this.coleccion.yaEstaba.set(false);
    this.coleccion.quitados.update((q) => [...q, s.id]);
    const hecho = this.coleccion.quitar(s.id);
    if (!this.coleccion.lista()?.length) this.quitando.set(false);
    // El foco iba en el que se quitó: pasa al que ocupa su sitio.
    if (donde >= 0) afterNextRender(() => (this.botones()[donde] ?? this.botones().at(-1) ?? this.lista()?.nativeElement)?.focus(), { injector: this.inyector });
    try {
      await hecho;
    } catch (e) {
      this.coleccion.quitados.update((q) => q.filter((id) => id !== s.id));
      this.error.set(textoDeSticker('No se pudo quitar.', falloDe(e)));
    }
  }

  protected async deshacer(): Promise<void> {
    const ids = this.coleccion.quitados();
    this.coleccion.quitados.set([]);
    try {
      await this.coleccion.recuperar(ids);
    } catch (e) {
      // Repetirlo con los que sí volvieron no cambia nada.
      this.coleccion.quitados.update((q) => [...ids, ...q]);
      this.error.set(textoDeSticker('No se pudo recuperar.', falloDe(e)));
    }
  }

  private botones(): HTMLElement[] {
    return [...(this.lista()?.nativeElement.querySelectorAll<HTMLElement>('[data-sticker]') ?? [])];
  }
}
