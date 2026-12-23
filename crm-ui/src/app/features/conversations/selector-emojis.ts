import { ChangeDetectionStrategy, Component, ElementRef, afterNextRender, computed, input, output, signal, viewChild } from '@angular/core';
import { Icono, NombreIcono } from '../../shared/icono';
import { Emoji, GRUPOS_EMOJIS, buscarEmojis } from './emojis';

export const CLAVE_EMOJIS = 'crm.chats.emojis';
/** Tres renglones de la computadora. */
const MAX_RECIENTES = 24;

const ICONOS: readonly NombreIcono[] = ['emoji', 'hoja', 'taza', 'pelota', 'auto', 'foco', 'corazon', 'bandera'];
const POR_EMOJI = new Map(GRUPOS_EMOJIS.flatMap((g) => g.emojis).map((e) => [e.emoji, e]));

/** Los últimos usados en este navegador. Sin almacenamiento o con basura, ninguno. */
export function emojisRecientes(): Emoji[] {
  try {
    const guardados: unknown = JSON.parse(localStorage.getItem(CLAVE_EMOJIS) ?? '[]');
    return Array.isArray(guardados) ? [...new Set(guardados)].flatMap((e) => POR_EMOJI.get(e as string) ?? []).slice(0, MAX_RECIENTES) : [];
  } catch {
    return [];
  }
}

function recordar(emoji: string): void {
  const lista = [emoji, ...emojisRecientes().map((e) => e.emoji).filter((e) => e !== emoji)].slice(0, MAX_RECIENTES);
  try {
    localStorage.setItem(CLAVE_EMOJIS, JSON.stringify(lista));
  } catch {
    // Sin almacenamiento no hay recientes: lo demás funciona igual.
  }
}

/**
 * El selector de emojis, con los del sistema: los usados hace poco, ocho categorías y un buscador en español. Quien lo usa decide dónde
 * va, dónde se pone lo elegido y cuándo se cierra. Se carga la primera vez que se abre.
 *
 * Con el teclado: del buscador, flecha abajo entra en los emojis, las flechas los recorren e Intro pone uno (en el buscador, el primero).
 */
@Component({
  selector: 'app-selector-emojis',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  host: { '[class.tactil]': 'tactil()' },
  template: `
    <div class="pestanas" role="group" aria-label="Categorías">
      @for (s of secciones(); track s.nombre; let i = $index) {
        <button type="button" [class.activa]="!q() && i === activa()" [attr.aria-pressed]="!q() && i === activa()" [title]="s.nombre" [attr.aria-label]="s.nombre" (click)="irA(i)"><app-icono [nombre]="s.icono" /></button>
      }
      @if (tactil()) { <button type="button" class="borrar" (click)="borrar.emit()" title="Borrar" aria-label="Borrar"><app-icono nombre="retroceso" /></button> }
    </div>
    <div class="buscador">
      <app-icono nombre="buscar" />
      <input #campo type="search" placeholder="Buscar un emoji" aria-label="Buscar un emoji" autocomplete="off" enterkeyhint="search" (input)="q.set(campo.value.trim())" (keydown)="enElBuscador($event)" />
    </div>
    <p class="sr-only" role="status">{{ q() ? (hallados().length === 1 ? '1 emoji' : hallados().length + ' emojis') : '' }}</p>
    <!-- Sin «mousedown» del navegador el cursor no se va del mensaje al elegir. -->
    <div #lista class="lista" tabindex="0" role="group" aria-label="Emojis" (scroll)="alDesplazar()" (mousedown)="$event.preventDefault()" (click)="alPulsar($event)" (keydown)="moverse($event)">
      @if (q()) {
        @if (hallados().length) {
          <div class="cuadros">@for (e of hallados(); track e.emoji) {<button type="button" tabindex="-1" [title]="e.nombre" [attr.aria-label]="e.nombre" [attr.data-emoji]="e.emoji">{{ e.emoji }}</button>}</div>
        } @else { <p class="nada">Ningún emoji se llama así. Prueba con otra palabra.</p> }
      } @else {
        @for (s of secciones(); track s.nombre) {
          <section [attr.aria-label]="s.nombre">
            <h3>{{ s.nombre }}</h3>
            <div class="cuadros">@for (e of s.emojis; track e.emoji) {<button type="button" tabindex="-1" [title]="e.nombre" [attr.aria-label]="e.nombre" [attr.data-emoji]="e.emoji">{{ e.emoji }}</button>}</div>
          </section>
        }
      }
    </div>
  `,
  styles: `
    :host { display: flex; flex-direction: column; min-height: 0; height: 100%; }
    .pestanas { display: flex; flex: none; padding: 0 0.5rem; border-bottom: 1px solid var(--borde); }
    .pestanas button { position: relative; display: grid; place-items: center; flex: 1; min-width: 0; min-height: 2.75rem; padding: 0; border: 0; border-radius: 0; background: none; color: var(--texto-sec); transition: none; }
    .pestanas .activa { color: var(--acento-texto); }
    .pestanas .activa::after { content: ''; position: absolute; inset: auto 0 -1px; height: 3px; border-radius: 3px 3px 0 0; background: var(--acento); }
    .buscador { position: relative; flex: none; margin: 0.625rem 0.75rem 0.25rem; }
    .buscador app-icono { position: absolute; left: 0.75rem; top: 50%; width: 1.125rem; height: 1.125rem; transform: translateY(-50%); color: var(--texto-sec); pointer-events: none; }
    input { width: 100%; min-height: 2.25rem; padding: 0 0.75rem 0 2.375rem; border: 1px solid transparent; border-radius: var(--r-full); background: var(--superficie-2); color: var(--texto); font-size: 0.9375rem; }
    input::placeholder { color: var(--texto-sec); opacity: 1; }
    input:focus { outline: none; border-color: var(--acento); box-shadow: 0 0 0 1px var(--acento); }
    input::-webkit-search-cancel-button { filter: grayscale(1); cursor: pointer; }
    .lista { position: relative; flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; padding: 0 0.5rem 0.5rem; }
    .lista:focus-visible { outline-offset: -2px; }
    h3 { margin: 0; padding: 0.625rem 0.375rem 0.25rem; color: var(--texto-sec); font-size: 0.8125rem; font-weight: 500; }
    .cuadros { display: grid; grid-template-columns: repeat(auto-fill, minmax(2.5rem, 1fr)); }
    .cuadros button { display: grid; place-items: center; min-width: 0; height: 2.5rem; min-height: 0; padding: 0; border: 0; border-radius: 0.5rem; background: none; color: var(--texto); font-family: 'Apple Color Emoji', 'Segoe UI Emoji', 'Noto Color Emoji', sans-serif; font-size: 1.5rem; line-height: 1; transition: transform var(--dur-rapida) var(--ease-out); }
    .cuadros button:active { transform: scale(0.95); }
    .cuadros button:focus-visible { outline-offset: -2px; background: var(--superficie-2); }
    .nada { margin: 0; padding: 1rem 0.375rem; color: var(--texto-sec); font-size: 0.875rem; }
    :host(.tactil) .cuadros { grid-template-columns: repeat(auto-fill, minmax(2.75rem, 1fr)); }
    :host(.tactil) .cuadros button { height: 2.75rem; font-size: 1.75rem; }
    :host(.tactil) input { min-height: 2.75rem; font-size: 1rem; }
    /* Al buscar, el teclado se queda con media pantalla: primero, lo que se encuentra. */
    :host(.tactil:has(input:focus)) .pestanas { display: none; }
    @media (hover: hover) and (pointer: fine) { .cuadros button:hover, .pestanas button:hover { background: var(--superficie-2); } }
  `,
})
export class SelectorEmojis {
  /** Pantalla táctil: cuadros más grandes, y no se enfoca el buscador, que abriría el teclado. */
  readonly tactil = input(false);
  readonly elegir = output<string>();
  /** Con el panel en el sitio del teclado no hay otra tecla para borrar. */
  readonly borrar = output<void>();

  protected readonly q = signal('');
  protected readonly activa = signal(0);
  protected readonly hallados = computed(() => buscarEmojis(this.q()));
  /** Los recientes son los de cuando se abrió: si cambiaran al elegir, se moverían bajo el puntero. */
  private readonly recientes = emojisRecientes();
  protected readonly secciones = computed(() => [
    ...(this.recientes.length ? [{ nombre: 'Recientes', icono: 'reloj' as NombreIcono, emojis: this.recientes as readonly Emoji[] }] : []),
    ...GRUPOS_EMOJIS.map((g, i) => ({ ...g, icono: ICONOS[i] })),
  ]);

  private readonly campo = viewChild.required<ElementRef<HTMLInputElement>>('campo');
  private readonly lista = viewChild.required<ElementRef<HTMLElement>>('lista');

  constructor() {
    afterNextRender(() => {
      if (!this.tactil()) this.campo().nativeElement.focus({ preventScroll: true });
    });
  }

  protected irA(i: number): void {
    const campo = this.campo().nativeElement;
    campo.value = '';
    this.q.set('');
    // Si se venía de buscar, las categorías se pintan recién ahora.
    setTimeout(() => {
      const lista = this.lista().nativeElement;
      const seccion = lista.querySelectorAll<HTMLElement>('section')[i];
      if (seccion) lista.scrollTop = seccion.offsetTop;
      this.activa.set(i);
    });
  }

  protected alDesplazar(): void {
    if (this.q()) return;
    const lista = this.lista().nativeElement;
    const secciones = [...lista.querySelectorAll<HTMLElement>('section')];
    const alFinal = lista.scrollTop + lista.clientHeight >= lista.scrollHeight - 2;
    this.activa.set(alFinal ? secciones.length - 1 : Math.max(0, secciones.filter((s) => s.offsetTop <= lista.scrollTop + 8).length - 1));
  }

  protected alPulsar(e: Event): void {
    const emoji = (e.target as HTMLElement).closest<HTMLElement>('[data-emoji]')?.dataset['emoji'];
    if (emoji) this.poner(emoji);
  }

  private poner(emoji: string): void {
    recordar(emoji);
    this.elegir.emit(emoji);
  }

  protected enElBuscador(e: KeyboardEvent): void {
    if (e.isComposing) return;
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      this.botones()[0]?.focus();
    } else if (e.key === 'Enter') {
      e.preventDefault();
      if (e.repeat) return;
      const primero = this.hallados()[0];
      if (primero) this.poner(primero.emoji);
    }
  }

  private botones(): HTMLElement[] {
    return [...this.lista().nativeElement.querySelectorAll<HTMLElement>('[data-emoji]')];
  }

  /** Las flechas recorren los cuadros; hacia arriba y abajo, al más cercano del renglón de al lado. */
  protected moverse(e: KeyboardEvent): void {
    const paso = ({ ArrowRight: 1, ArrowLeft: -1, ArrowDown: 1, ArrowUp: -1 } as Record<string, number>)[e.key];
    if (!paso) return;
    e.preventDefault();
    const botones = this.botones();
    const i = botones.indexOf(e.target as HTMLElement);
    if (i < 0) return botones[0]?.focus();
    if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') return botones[i + paso]?.focus();
    const aqui = botones[i].getBoundingClientRect();
    let mejor: HTMLElement | null = null;
    let renglon = 0;
    let lejos = Infinity;
    for (let j = i + paso; botones[j]; j += paso) {
      const caja = botones[j].getBoundingClientRect();
      if (Math.abs(caja.top - aqui.top) < 2) continue;
      if (!mejor) renglon = caja.top;
      else if (Math.abs(caja.top - renglon) > 2) break;
      const d = Math.abs(caja.left - aqui.left);
      if (d < lejos) [mejor, lejos] = [botones[j], d];
    }
    if (mejor) mejor.focus();
    else if (paso < 0) this.campo().nativeElement.focus();
  }
}
