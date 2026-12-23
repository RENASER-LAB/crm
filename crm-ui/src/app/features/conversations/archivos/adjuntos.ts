import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, effect, inject, input, output, signal, untracked, viewChild } from '@angular/core';
import type { ClaseDeArchivo } from '../../../core/conversaciones/archivos-api';
import { Icono } from '../../../shared/icono';
import { esDeRed } from '../../redes/automatizaciones/conversacion-red';
import { Capa, Capas } from '../capas';
import { ConversacionAbierta } from '../conversacion-abierta';
import { NotaDeVoz, duracionDeAudio } from '../nota-de-voz';
import { ventanaAbierta } from '../presentacion';
import { FotoIlegible, prepararFoto } from './foto';
import { SubidasDeChat } from './subidas';
import { MAX_ARCHIVOS, MAX_PIE, extensionDe, pesoLegible, reconocer } from './tipos';

/** De dónde se eligen. */
export type OrigenDeArchivos = 'fotos' | 'camara' | 'documento';

interface Elegido {
  readonly clave: number;
  readonly nombre: string;
  readonly clase: ClaseDeArchivo;
  readonly tipo: string;
  readonly url: string;
  readonly contenido: Blob;
  readonly leyenda: string;
  /** Se está achicando o midiendo: todavía no se puede mandar. */
  readonly preparando: boolean;
  readonly ancho?: number;
  readonly alto?: number;
  readonly segundos?: number;
}
interface Eleccion {
  readonly archivos: readonly Elegido[];
  /** El que se ve en grande. */
  readonly vista: number;
}

let siguiente = 0;

/**
 * Elegir archivos y verlos antes de mandarlos, como en WhatsApp (spec 053): desde el «+», arrastrándolos encima del chat o pegándolos. Tapa el chat
 * con el archivo en grande, su texto, los demás abajo y el botón verde. Nada sale hasta pulsarlo.
 *
 * Lo elegido es del chat en que se eligió: si se pasa a otro, se queda esperando en el suyo. Lo que WhatsApp no acepta se dice aquí, antes de subir.
 */
@Component({
  selector: 'app-adjuntos-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono, NotaDeVoz],
  template: `
    <input #entrada type="file" hidden (change)="alElegir()" (cancel)="para = null" />
    @if (!eleccion() && avisos().length) {
      <div class="reparos suelto" role="alert">
        <ul>@for (a of avisos(); track $index) { <li>{{ a }}</li> }</ul>
        <button type="button" class="redondo" (click)="olvidarAvisos()" aria-label="Cerrar el aviso"><app-icono nombre="cerrar" /></button>
      </div>
    }
    @if (encima()) {
      <div class="soltar" aria-hidden="true"><span><app-icono nombre="imagen" /><b>Suelta los archivos aquí</b>Podrás verlos antes de mandarlos.</span></div>
    }
    @if (eleccion(); as e) {
      <div #vista class="vista" role="dialog" aria-modal="true" [attr.aria-label]="'Archivos para ' + persona()" tabindex="-1" (keydown.escape)="$event.stopPropagation(); cerrar()" (keydown)="alTeclear($event)">
        <header>
          <button type="button" class="redondo" (click)="cerrar()" title="Cerrar" aria-label="Cerrar sin mandar"><app-icono nombre="cerrar" /></button>
          <!-- El chat queda tapado: hay que ver a quién se le manda. -->
          <p class="titulo">Para <b>{{ persona() }}</b></p>
        </header>
        @if (avisos().length) {
          <div class="reparos" role="alert"><ul>@for (a of avisos(); track $index) { <li>{{ a }}</li> }</ul></div>
        }
        <div class="escena">
          @let a = actual();
          @switch (a.clase) {
            @case ('image') { @if (a.preparando && !a.ancho) { <p class="detalle" role="status">Preparando la foto…</p> } @else { <img [src]="a.url" [alt]="a.nombre" /> } }
            @case ('video') { <video controls playsinline [src]="a.url"></video> }
            @case ('audio') { <div class="ficha"><app-icono nombre="musica" /><b>{{ a.nombre }}</b><span class="detalle">{{ detalle(a) }}</span><app-nota-de-voz class="oir" [url]="a.url" [dura]="a.segundos ?? null" /></div> }
            @default { <div class="ficha"><span class="hoja-doc"><app-icono nombre="plantillas" /></span><b>{{ a.nombre }}</b><span class="detalle">{{ detalle(a) }}</span></div> }
          }
        </div>
        <div class="pie">
          <div class="texto">
            @if (a.clase === 'audio') {
              <p class="detalle">En WhatsApp los audios van sin texto.</p>
            } @else {
              <textarea #pie rows="1" [value]="a.leyenda" (input)="escribir($event)" [attr.maxlength]="maxPie" placeholder="Escribe un texto" aria-label="Texto para este archivo" [attr.enterkeyhint]="tactil ? 'enter' : 'send'"></textarea>
            }
          </div>
          <ul class="tira" aria-label="Lo que vas a mandar">
            @for (x of e.archivos; track x.clave; let i = $index) {
              <li>
                <button type="button" class="mini" [class.elegida]="i === e.vista" (click)="ver(i)" [attr.aria-current]="i === e.vista" [attr.aria-label]="'Ver ' + x.nombre">
                  @switch (x.clase) {
                    @case ('image') { <img [src]="x.url" alt="" /> }
                    @case ('video') { <video [src]="x.url" preload="metadata" muted tabindex="-1"></video><span class="dura">{{ dura(x) }}</span> }
                    @case ('audio') { <app-icono nombre="musica" /> }
                    @default { <app-icono nombre="plantillas" /><span class="ext">{{ ext(x) }}</span> }
                  }
                </button>
                <button type="button" class="quitar" (click)="quitar(i)" [attr.aria-label]="'Quitar ' + x.nombre" title="Quitar"><app-icono nombre="cerrar" /></button>
              </li>
            }
            @if (e.archivos.length < maximo) {
              <li><button type="button" class="mini otro" (click)="elegir(origenDeOtro())" title="Agregar otro" aria-label="Agregar otro archivo"><app-icono nombre="agregar" /></button></li>
            }
          </ul>
          <button type="button" class="mandar" (click)="mandar()" [disabled]="preparando()" [attr.aria-label]="e.archivos.length > 1 ? 'Enviar ' + e.archivos.length + ' archivos' : 'Enviar'" title="Enviar">
            <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M4 4.7c0-1 1-1.6 1.9-1.2l14.3 7.2c1 .5 1 2 0 2.5L5.9 20.5c-.9.4-1.9-.2-1.9-1.2l1-5.7 8.3-1.6L5 10.4z" /></svg>
            @if (e.archivos.length > 1) { <span class="cuantos" aria-hidden="true">{{ e.archivos.length }}</span> }
          </button>
        </div>
        <span class="sr-only" role="status">{{ preparando() ? 'Preparando…' : '' }}</span>
      </div>
    }
  `,
  styleUrl: './adjuntos.scss',
})
export class AdjuntosChat {
  readonly ahora = input(Date.now());
  /** A quién se le mandan. */
  readonly persona = input('');
  /** Se mandaron o se cerró: el cursor vuelve al cuadro. */
  readonly terminado = output<void>();

  protected readonly maximo = MAX_ARCHIVOS;
  protected readonly maxPie = MAX_PIE;
  protected readonly tactil = !!globalThis.matchMedia?.('(pointer: coarse)').matches;

  private readonly abierta = inject(ConversacionAbierta);
  private readonly subidas = inject(SubidasDeChat);
  private readonly capas = inject(Capas);
  private readonly inyector = inject(Injector);
  private readonly raiz = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  private readonly entrada = viewChild.required<ElementRef<HTMLInputElement>>('entrada');
  private readonly cuadroDeVista = viewChild<ElementRef<HTMLElement>>('vista');
  private readonly pie = viewChild<ElementRef<HTMLTextAreaElement>>('pie');

  private readonly elecciones = signal<Readonly<Record<string, Eleccion>>>({});
  private readonly avisosDe = signal<Readonly<Record<string, readonly string[]>>>({});
  private readonly chat = computed(() => this.abierta.conversacion()?.conversation_id ?? '');
  protected readonly eleccion = computed(() => this.elecciones()[this.chat()] ?? null);
  protected readonly actual = computed(() => this.eleccion()!.archivos[this.eleccion()!.vista]);
  protected readonly avisos = computed(() => this.avisosDe()[this.chat()] ?? []);
  protected readonly preparando = computed(() => !!this.eleccion()?.archivos.some((a) => a.preparando));
  /** Hay archivos encima del chat, sin soltar. */
  protected readonly encima = signal(false);
  /** Para qué chat se abrió la ventana de elegir. */
  protected para: string | null = null;
  private capa: Capa | null = null;

  /** Por qué a este chat no se le puede mandar un archivo; vacío si no hace falta decirlo (en Instagram y Facebook ni se ofrece), y nulo si se puede. */
  private readonly porQueNo = computed(() => {
    const c = this.abierta.conversacion();
    if (!c || esDeRed(c)) return '';
    if (c.responsable === 'OTRA_PERSONA') return 'Lo tiene otra persona: desde aquí no se le puede mandar nada.';
    // En el sitio del cuadro ya se lee que pasaron las 24 horas, con «Elegir plantilla».
    if (!ventanaAbierta(this.abierta.ventanaHasta(), this.ahora())) return '';
    return this.abierta.envioIncierto() ? 'Primero pulsa «Comprobar».' : null;
  });

  constructor() {
    const destruir = inject(DestroyRef);
    const zona = this.raiz.closest<HTMLElement>('.chat');
    afterNextRender(() => {
      const z = zona ?? this.raiz.closest<HTMLElement>('.chat');
      if (z) this.oirArrastres(z, destruir);
    });
    const alPegar = (e: ClipboardEvent) => this.alPegar(e);
    document.addEventListener('paste', alPegar);
    destruir.onDestroy(() => {
      document.removeEventListener('paste', alPegar);
      this.capas.cerrada(this.capa);
      for (const e of Object.values(this.elecciones())) e.archivos.forEach(soltar);
    });
    // Se abre o se cambia de archivo: el cursor, en su texto. En el celular no, que abriría el teclado encima de la foto.
    let antes: string | null = null;
    effect(() => {
      const e = this.eleccion();
      const cual = e ? `${this.chat()} ${e.archivos[e.vista].clave}` : null;
      untracked(() => {
        if (cual === antes) return;
        // Se pasó a otro chat: lo elegido se queda en el suyo.
        if (antes && !cual) this.cerrarCapa();
        if (!antes && cual) this.capa = this.capas.abrir('archivos', () => this.descartar(), { siempre: true });
        antes = cual;
        if (cual) afterNextRender(() => (this.tactil ? this.cuadroDeVista() : this.pie() ?? this.cuadroDeVista())?.nativeElement.focus({ preventScroll: true }), { injector: this.inyector });
      });
    });
  }

  // ------------------------------------------------------------------ elegir

  /** Abre la ventana del navegador. Hay que llamarla en el mismo clic: después el navegador no la deja abrir. */
  elegir(origen: OrigenDeArchivos): void {
    const no = this.porQueNo();
    if (no !== null) return this.avisar(this.chat(), no ? [no] : []);
    this.para = this.chat();
    const e = this.entrada().nativeElement;
    e.value = '';
    e.multiple = origen !== 'camara';
    // Pidiéndole JPG y MP4, el celular convierte él mismo sus fotos HEIC y sus videos.
    e.accept = origen === 'documento' ? '.pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt,audio/mpeg,audio/mp4,audio/aac,audio/amr,audio/ogg'
      : origen === 'camara' ? 'image/*' : this.tactil ? 'image/jpeg,image/png,video/mp4,video/3gpp' : 'image/*,video/*';
    if (origen === 'camara') e.setAttribute('capture', 'environment');
    else e.removeAttribute('capture');
    e.click();
  }

  protected alElegir(): void {
    const chat = this.para;
    this.para = null;
    const archivos = [...(this.entrada().nativeElement.files ?? [])];
    if (chat && archivos.length) void this.agregar(chat, archivos);
  }

  /** Lo que ya se eligió dice de dónde se quiere más. */
  protected origenDeOtro(): OrigenDeArchivos {
    return ['image', 'video'].includes(this.actual().clase) ? 'fotos' : 'documento';
  }

  private oirArrastres(zona: HTMLElement, destruir: DestroyRef): void {
    const conArchivos = (e: DragEvent) => !!e.dataTransfer?.types.includes('Files');
    const mover = (e: DragEvent) => {
      if (!conArchivos(e)) return;
      // Sin esto, el navegador saldría del CRM para abrir el archivo.
      e.preventDefault();
      const puede = this.porQueNo() !== '';
      e.dataTransfer!.dropEffect = puede ? 'copy' : 'none';
      this.encima.set(puede);
    };
    const salir = (e: DragEvent) => {
      if (!e.relatedTarget || !zona.contains(e.relatedTarget as Node)) this.encima.set(false);
    };
    const soltarlos = (e: DragEvent) => {
      if (!conArchivos(e)) return;
      e.preventDefault();
      this.encima.set(false);
      this.recibir([...(e.dataTransfer?.files ?? [])]);
    };
    const oyentes = { dragenter: mover, dragover: mover, dragleave: salir, drop: soltarlos };
    for (const [cual, f] of Object.entries(oyentes)) zona.addEventListener(cual, f as EventListener);
    destruir.onDestroy(() => {
      for (const [cual, f] of Object.entries(oyentes)) zona.removeEventListener(cual, f as EventListener);
    });
  }

  private alPegar(e: ClipboardEvent): void {
    const archivos = [...(e.clipboardData?.files ?? [])];
    const donde = e.target as HTMLElement | null;
    // Solo si se pega en el chat: ni en un buscador ni en otra ventana.
    if (!archivos.length || e.defaultPrevented || !(donde === document.body || donde?.closest?.('.chat'))) return;
    // Al copiar de Word o Excel viene el texto y, además, su dibujo: se quiere el texto.
    const tipos = e.clipboardData!.types;
    if (tipos.includes('text/plain') && (tipos.includes('text/html') || tipos.includes('text/rtf'))) return;
    if (this.porQueNo() === '') return;
    e.preventDefault();
    this.recibir(archivos);
  }

  private recibir(archivos: File[]): void {
    const no = this.porQueNo();
    if (no !== null) return this.avisar(this.chat(), no ? [no] : []);
    // Una carpeta llega como un archivo sin tipo que no se puede leer: `reconocer` lo dice.
    if (archivos.length) void this.agregar(this.chat(), archivos);
  }

  private async agregar(chat: string, archivos: File[]): Promise<void> {
    const avisos: string[] = [];
    let caben = MAX_ARCHIVOS - (this.elecciones()[chat]?.archivos.length ?? 0);
    const nuevos: { a: Elegido; origen: File; rehacer: boolean }[] = [];
    for (const f of archivos) {
      const r = await reconocer(f);
      if ('motivo' in r) avisos.push(`«${f.name}»: ${r.motivo}`);
      else if (caben-- > 0) {
        nuevos.push({
          a: { clave: ++siguiente, nombre: f.name, clase: r.clase, tipo: r.tipo, url: r.clase === 'image' && r.rehacer ? '' : URL.createObjectURL(f), contenido: f, leyenda: '', preparando: r.clase !== 'document' },
          origen: f, rehacer: !!r.rehacer,
        });
      } else if (!avisos.some((t) => t.startsWith('Puedes'))) avisos.push(`Puedes mandar hasta ${MAX_ARCHIVOS} archivos a la vez: los demás quedaron fuera.`);
    }
    this.avisar(chat, avisos);
    if (!nuevos.length) return;
    this.elecciones.update((t) => {
      const antes = t[chat]?.archivos ?? [];
      return { ...t, [chat]: { archivos: [...antes, ...nuevos.map((n) => n.a)], vista: antes.length } };
    });
    // De una en una: diez fotos grandes a la vez no caben en la memoria de un celular.
    for (const n of nuevos) await this.preparar(chat, n.a, n.origen, n.rehacer);
  }

  private async preparar(chat: string, a: Elegido, origen: File, rehacer: boolean): Promise<void> {
    const sigue = () => this.elecciones()[chat]?.archivos.some((x) => x.clave === a.clave);
    if (!a.preparando || !sigue()) return;
    if (a.clase !== 'image') return this.cambiar(chat, a.clave, { ...(await medir(a.clase, a.url)), preparando: false });
    try {
      const foto = await prepararFoto(origen, a.tipo, rehacer);
      if (!sigue()) return;
      const otra = foto.contenido !== origen;
      const url = otra ? URL.createObjectURL(foto.contenido) : a.url;
      if (otra) soltar(a);
      this.cambiar(chat, a.clave, { contenido: foto.contenido, tipo: foto.tipo, url, ancho: foto.ancho, alto: foto.alto, preparando: false });
    } catch (e) {
      if (!sigue()) return;
      const heic = /^hei[cf]$/.test(extensionDe(a.nombre));
      this.avisar(chat, [...(this.avisosDe()[chat] ?? []), `«${a.nombre}»: ${heic ? 'es una foto HEIC del iPhone y este navegador no sabe abrirla. Guárdala como JPG y vuelve a elegirla.' : e instanceof FotoIlegible ? 'no se pudo abrir. Puede estar dañada: guárdala como JPG y vuelve a elegirla.' : 'no se pudo preparar. Vuelve a elegirla.'}`]);
      this.sacar(chat, a.clave);
    }
  }

  // ------------------------------------------------------------------ antes de mandar

  protected ver(i: number): void {
    this.elecciones.update((t) => ({ ...t, [this.chat()]: { ...t[this.chat()], vista: i } }));
  }

  protected quitar(i: number): void {
    const clave = this.eleccion()?.archivos[i]?.clave;
    if (clave) this.sacar(this.chat(), clave);
    if (!this.eleccion()) this.cerrada();
  }

  private sacar(chat: string, clave: number): void {
    const e = this.elecciones()[chat];
    const i = e?.archivos.findIndex((a) => a.clave === clave) ?? -1;
    if (i < 0) return;
    soltar(e.archivos[i]);
    const archivos = e.archivos.filter((a) => a.clave !== clave);
    this.elecciones.update(({ [chat]: _, ...t }) => (archivos.length ? { ...t, [chat]: { archivos, vista: Math.min(e.vista > i ? e.vista - 1 : e.vista, archivos.length - 1) } } : t));
    if (!archivos.length && chat === this.chat()) this.cerrarCapa();
  }

  protected escribir(e: Event): void {
    this.cambiar(this.chat(), this.actual().clave, { leyenda: (e.target as HTMLTextAreaElement).value });
  }

  private cambiar(chat: string, clave: number, cambio: Partial<Elegido>): void {
    this.elecciones.update((t) => (t[chat] ? { ...t, [chat]: { ...t[chat], archivos: t[chat].archivos.map((a) => (a.clave === clave ? { ...a, ...cambio } : a)) } } : t));
  }

  protected alTeclear(e: KeyboardEvent): void {
    if (e.key === 'Tab') return atrapar(e, this.cuadroDeVista()!.nativeElement);
    if (e.key !== 'Enter' || e.shiftKey || e.isComposing || this.tactil || (e.target as HTMLElement).tagName !== 'TEXTAREA') return;
    e.preventDefault();
    if (!e.repeat) this.mandar();
  }

  protected mandar(): void {
    const chat = this.chat();
    const e = this.eleccion();
    if (!e || this.preparando()) return;
    const mandados = this.subidas.mandar(chat, e.archivos.map((a) => ({
      datos: { clase: a.clase, tipo: a.tipo, nombre: a.nombre, bytes: a.contenido.size, nota_de_voz: false, ancho: a.ancho, alto: a.alto, segundos: a.segundos },
      contenido: a.contenido, leyenda: a.leyenda,
    })));
    if (mandados) this.cerrar();
  }

  /** La ✕, Escape o después de mandar: lo elegido se suelta. */
  protected cerrar(): void {
    this.descartar();
    this.cerrarCapa();
  }

  private descartar(): void {
    const chat = this.chat();
    this.elecciones()[chat]?.archivos.forEach(soltar);
    this.elecciones.update(({ [chat]: _, ...t }) => t);
    this.olvidarAvisos();
    this.cerrada();
  }

  private cerrada(): void {
    afterNextRender(() => this.terminado.emit(), { injector: this.inyector });
  }

  private cerrarCapa(): void {
    this.capas.cerrada(this.capa);
    this.capa = null;
  }

  private avisar(chat: string, avisos: readonly string[]): void {
    this.avisosDe.update((t) => ({ ...t, [chat]: avisos }));
  }

  protected olvidarAvisos(): void {
    this.avisar(this.chat(), []);
  }

  protected detalle(a: Elegido): string {
    return [this.ext(a), pesoLegible(a.contenido.size)].filter(Boolean).join(' · ');
  }
  protected ext(a: Elegido): string {
    return extensionDe(a.nombre).toUpperCase();
  }
  protected dura(a: Elegido): string {
    return a.segundos ? (duracionDeAudio(a.segundos) ?? '') : '';
  }
}

function soltar(a: Elegido): void {
  if (a.url) URL.revokeObjectURL(a.url);
}

/** Cuánto dura y cuánto mide, si el navegador lo sabe. Si no, se manda igual. */
function medir(clase: ClaseDeArchivo, url: string): Promise<Pick<Elegido, 'ancho' | 'alto' | 'segundos'>> {
  return new Promise((listo) => {
    const m = document.createElement(clase === 'video' ? 'video' : 'audio');
    const fin = () => {
      clearTimeout(t);
      const v = m as HTMLVideoElement;
      const r = { ancho: v.videoWidth || undefined, alto: v.videoHeight || undefined, segundos: Number.isFinite(m.duration) ? Math.max(1, Math.round(m.duration)) : undefined };
      m.removeAttribute('src');
      listo(r);
    };
    const t = setTimeout(fin, 4000);
    m.preload = 'metadata';
    m.onloadedmetadata = m.onerror = fin;
    m.src = url;
  });
}

/** Tab da la vuelta dentro de la vista. */
function atrapar(e: KeyboardEvent, caja: HTMLElement): void {
  const lista = [...caja.querySelectorAll<HTMLElement>('button:not([disabled]), textarea, video[controls], input:not([disabled])')];
  const [de, a] = e.shiftKey ? [lista[0], lista.at(-1)] : [lista.at(-1), lista[0]];
  if (document.activeElement !== de && !(e.shiftKey && document.activeElement === caja)) return;
  e.preventDefault();
  a?.focus();
}
