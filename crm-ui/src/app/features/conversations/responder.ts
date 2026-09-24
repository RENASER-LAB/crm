import { Component, ElementRef, computed, effect, inject, input, output, signal, viewChild } from '@angular/core';
import { Sesion } from '../../core/auth/sesion';
import { MAX_LARGO_RAPIDA, RespuestasRapidasStore } from './respuestas-rapidas';

/**
 * El cuadro para contestar al pie de una conversación abierta en `/conversaciones`.
 *
 * Solo texto libre y solo con la ventana de 24 h abierta: es lo único que WhatsApp deja escribir
 * sin plantilla aprobada. El backend lo vuelve a comprobar todo (la baja, la ventana, el tope),
 * así que lo que se decide aquí es solo para avisar antes y con palabras de la consola.
 *
 * Mientras sale, el mensaje se ve abajo como «Enviando…» y el cuadro queda libre; cuando el hilo
 * recargado ya lo trae, el aviso se va solo. Si no sale, el texto vuelve al cuadro para no
 * perderlo y se explica por qué.
 *
 * Vive en su propio archivo a propósito: `conversation-list.ts` lo pinta con una sola línea.
 */

/** Lo que necesita de la conversación abierta. `Detalle`, de la lista, encaja tal cual. */
export interface HiloAbierto {
  id: string;
  ventanaAbierta: boolean;
  ventanaExpiraEn: string | null;
  mensajes: readonly { direccion: string; texto: string | null }[];
}

/** Lo que devuelve `POST /api/conversaciones/{id}/mensajes`. */
export interface EnvioConsola {
  estado: 'ENVIADO' | 'RECHAZADO' | 'SUPRIMIDO' | 'DIFERIDO' | 'FALLIDO';
  motivo: string | null;
}

/** El máximo de WhatsApp para un mensaje de texto; el backend aplica el mismo. */
export const MAX_TEXTO = 4096;

const SIN_CONEXION = 'No pudimos enviar el mensaje. Revisa tu conexión e inténtalo otra vez.';

/** Por qué no se puede escribir, dicho para quien atiende. */
export function motivoVentanaCerrada(hilo: Pick<HiloAbierto, 'ventanaExpiraEn'>): string {
  return hilo.ventanaExpiraEn
    ? 'Pasaron más de 24 h desde su último mensaje: por WhatsApp solo se le puede escribir con una '
      + 'plantilla aprobada. Si es urgente, llámale.'
    : 'Esta persona todavía no nos ha escrito: por WhatsApp solo se le puede escribir con una '
      + 'plantilla aprobada.';
}

@Component({
  selector: 'app-responder',
  template: `
    <form class="responder" (submit)="$event.preventDefault(); enviar()">
      @if (!abierta()) {
        <p class="cerrada" role="note">{{ motivoCerrada() }}</p>
      }

      @if (pendiente(); as p) {
        <div class="pendiente" aria-live="polite">
          <p class="burbuja">{{ p }}</p>
          <span>Enviando…</span>
        </div>
      }

      @if (error(); as e) {
        <p class="error" role="alert">{{ e }}</p>
      }

      @if (menuAbierto()) {
        <div class="rapidas" role="menu" aria-label="Respuestas rápidas">
          @if (editando()) {
            <ul class="editor">
              @for (r of rapidas.lista(); track $index) {
                <li>
                  <textarea rows="2" [value]="r" [attr.maxlength]="maxRapida"
                            (change)="rapidas.cambiar($index, valor($event))"
                            aria-label="Texto de la respuesta rápida"></textarea>
                  <button type="button" class="quitar" (click)="rapidas.quitar($index)">Quitar</button>
                </li>
              }
            </ul>
            <div class="nueva">
              <textarea #nueva rows="2" [attr.maxlength]="maxRapida"
                        placeholder="Nueva respuesta rápida" aria-label="Nueva respuesta rápida"></textarea>
              <button type="button" (click)="agregar(nueva)">Agregar</button>
            </div>
            @if (!rapidas.persistida()) {
              <p class="nota">No se pudo guardar en este navegador: se perderán al cerrar la pestaña.</p>
            }
            <p class="acciones">
              <button type="button" class="enlace" (click)="rapidas.restablecer()">Volver a las de siempre</button>
              <button type="button" class="enlace" (click)="editando.set(false)">Listo</button>
            </p>
          } @else {
            @if (rapidas.lista().length === 0) {
              <p class="nota">No tienes respuestas rápidas. Agrega las que más repites.</p>
            }
            <ul>
              @for (r of rapidas.lista(); track $index) {
                <li><button type="button" role="menuitem" (click)="insertar(r)">{{ r }}</button></li>
              }
            </ul>
            <p class="acciones">
              <button type="button" class="enlace" (click)="editando.set(true)">Editar respuestas rápidas</button>
            </p>
          }
        </div>
      }

      <div class="caja">
        <button type="button" class="rapido" [disabled]="!abierta()" (click)="alternarMenu()"
                [attr.aria-expanded]="menuAbierto()" title="Respuestas rápidas" aria-label="Respuestas rápidas">
          ⚡
        </button>
        <textarea #campo rows="2" [value]="texto()" (input)="texto.set(valor($event))"
                  (keydown)="alTeclear($event)" [disabled]="!abierta()" [attr.maxlength]="max"
                  [placeholder]="abierta() ? 'Escribe una respuesta…' : 'No se puede escribir ahora'"
                  aria-label="Respuesta"></textarea>
        <button type="submit" class="enviar" [disabled]="!puedeEnviar()">
          {{ enviando() ? 'Enviando…' : 'Enviar' }}
        </button>
      </div>
      <p class="pie">
        <span>Enter envía · Shift+Enter, nueva línea</span>
        <span class="contador" [class.cerca]="cerca()">{{ texto().length }}/{{ max }}</span>
      </p>
    </form>
  `,
  styles: `
    :host { display: block; border-top: 1px solid var(--borde); background: var(--superficie); }

    .responder { display: grid; gap: 8px; padding: 10px 12px 8px; }

    .cerrada, .error {
      margin: 0;
      padding: 7px 10px;
      border-radius: var(--r-md);
      font-size: var(--fs-sm);
      line-height: 1.4;
    }
    .cerrada { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .error { background: var(--mal-fondo); color: var(--mal-texto); font-weight: 600; }

    .pendiente {
      display: grid;
      justify-items: end;
      gap: 2px;
      font-size: var(--fs-xs);
      color: var(--texto-ter);
    }
    .pendiente .burbuja {
      margin: 0;
      max-width: min(76%, 520px);
      padding: 8px 11px;
      border-radius: 12px;
      background: var(--saliente, var(--ok-fondo));
      color: var(--texto);
      font-size: var(--fs-sm);
      white-space: pre-wrap;
      overflow-wrap: anywhere;
      opacity: .7;
    }

    .caja { display: flex; align-items: flex-end; gap: 8px; }

    textarea {
      flex: 1;
      min-height: 42px;
      max-height: 30dvh;
      padding: 9px 11px;
      border: 1px solid var(--borde-fuerte);
      border-radius: var(--r-md);
      background: var(--bg);
      color: var(--texto);
      font: inherit;
      font-size: var(--fs-base);
      line-height: 1.4;
      resize: vertical;
    }
    textarea:focus-visible { outline: 2px solid var(--acento); outline-offset: 1px; }
    textarea:disabled { opacity: .6; cursor: not-allowed; }

    button { font: inherit; cursor: pointer; }
    button:disabled { cursor: not-allowed; opacity: .5; }

    .enviar {
      min-height: 42px;
      padding: 0 16px;
      border: 0;
      border-radius: var(--r-md);
      background: var(--acento);
      color: var(--sobre-acento);
      font-weight: 650;
    }

    .rapido {
      min-width: 42px;
      min-height: 42px;
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      background: transparent;
      color: var(--texto);
    }
    .rapido[aria-expanded='true'] { background: var(--acento-suave); }

    .pie {
      display: flex;
      justify-content: space-between;
      margin: 0;
      font-size: var(--fs-xs);
      color: var(--texto-ter);
    }
    .contador { font-variant-numeric: tabular-nums; }
    .contador.cerca { color: var(--peligro); font-weight: 650; }

    .rapidas {
      display: grid;
      gap: 6px;
      max-height: 40dvh;
      overflow-y: auto;
      padding: 8px;
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      background: var(--superficie);
    }
    .rapidas ul { list-style: none; margin: 0; padding: 0; display: grid; gap: 4px; }
    .rapidas li > button {
      width: 100%;
      padding: 7px 9px;
      border: 0;
      border-radius: var(--r-sm);
      background: transparent;
      color: var(--texto);
      text-align: left;
      font-size: var(--fs-sm);
    }
    .rapidas li > button:hover { background: var(--hover, var(--acento-suave)); }

    .editor li, .nueva { display: flex; gap: 6px; align-items: flex-start; }
    .editor textarea, .nueva textarea { min-height: 0; font-size: var(--fs-sm); }
    .quitar, .nueva button {
      padding: 6px 10px;
      border: 1px solid var(--borde);
      border-radius: var(--r-sm);
      background: transparent;
      color: var(--texto);
      font-size: var(--fs-sm);
    }
    .quitar { color: var(--peligro); }

    .acciones { display: flex; justify-content: space-between; gap: 8px; margin: 0; }
    .enlace {
      padding: 0;
      border: 0;
      background: transparent;
      color: var(--acento-texto);
      font-size: var(--fs-sm);
      text-decoration: underline;
    }
    .nota { margin: 0; font-size: var(--fs-xs); color: var(--texto-sec); }
  `,
})
export class Responder {
  private readonly sesion = inject(Sesion);
  protected readonly rapidas = inject(RespuestasRapidasStore);

  /** La conversación abierta. */
  readonly conversacion = input.required<HiloAbierto>();
  /** Hubo un intento (salga o no): la lista recarga el hilo para enseñarlo. */
  readonly enviado = output<EnvioConsola>();

  protected readonly max = MAX_TEXTO;
  protected readonly maxRapida = MAX_LARGO_RAPIDA;

  protected readonly texto = signal('');
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);
  /** Lo que se está enviando o ya salió pero el hilo todavía no trae. */
  protected readonly pendiente = signal<string | null>(null);
  protected readonly menuAbierto = signal(false);
  protected readonly editando = signal(false);

  protected readonly abierta = computed(() => this.conversacion().ventanaAbierta);
  protected readonly motivoCerrada = computed(() => motivoVentanaCerrada(this.conversacion()));
  protected readonly cerca = computed(() => this.texto().length > MAX_TEXTO - 200);
  protected readonly puedeEnviar = computed(
    () => this.abierta() && !this.enviando() && this.texto().trim().length > 0
      && this.texto().length <= MAX_TEXTO,
  );

  private readonly campo = viewChild<ElementRef<HTMLTextAreaElement>>('campo');
  private ultimaId: string | null = null;

  constructor() {
    effect(() => {
      const hilo = this.conversacion();
      // Otra conversación: el borrador y los avisos eran de la anterior.
      if (hilo.id !== this.ultimaId) {
        this.ultimaId = hilo.id;
        this.texto.set('');
        this.error.set(null);
        this.pendiente.set(null);
        this.menuAbierto.set(false);
        return;
      }
      // El hilo recargado ya trae lo que enviamos: el «Enviando…» sobra.
      const p = this.pendiente();
      if (p && !this.enviando()
        && hilo.mensajes.some((m) => m.direccion === 'SALIENTE' && m.texto?.trim() === p)) {
        this.pendiente.set(null);
      }
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  /** Enter envía; Shift+Enter hace una nueva línea. Con un IME a medio escribir, no se envía. */
  protected alTeclear(e: KeyboardEvent): void {
    if (e.key !== 'Enter' || e.shiftKey || e.isComposing) return;
    e.preventDefault();
    void this.enviar();
  }

  protected alternarMenu(): void {
    this.menuAbierto.update((v) => !v);
    this.editando.set(false);
  }

  /** Pone la respuesta rápida donde está el cursor, sin borrar lo que ya se escribió. */
  protected insertar(rapida: string): void {
    const campo = this.campo()?.nativeElement;
    const actual = this.texto();
    const inicio = campo?.selectionStart ?? actual.length;
    const fin = campo?.selectionEnd ?? actual.length;
    const nuevo = (actual.slice(0, inicio) + rapida + actual.slice(fin)).slice(0, MAX_TEXTO);
    this.texto.set(nuevo);
    this.menuAbierto.set(false);
    if (campo) {
      campo.value = nuevo;
      const cursor = Math.min(inicio + rapida.length, nuevo.length);
      campo.focus();
      campo.setSelectionRange(cursor, cursor);
    }
  }

  protected agregar(campo: HTMLTextAreaElement): void {
    if (!campo.value.trim()) return;
    this.rapidas.agregar(campo.value);
    campo.value = '';
  }

  async enviar(): Promise<void> {
    if (!this.puedeEnviar()) return;
    const texto = this.texto().trim();
    const id = this.conversacion().id;

    this.enviando.set(true);
    this.error.set(null);
    this.pendiente.set(texto);
    this.texto.set('');

    const fallo = (motivo: string) => {
      this.pendiente.set(null);
      // Se devuelve al cuadro para no perder lo escrito, salvo que ya haya otro borrador.
      if (!this.texto()) this.texto.set(texto);
      this.error.set(motivo);
    };

    try {
      const cabecera = this.sesion.cabecera();
      const r = await fetch(`/api/conversaciones/${id}/mensajes`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...(cabecera ? { Authorization: cabecera } : {}) },
        body: JSON.stringify({ texto }),
      });
      if (r.status === 401) {
        fallo('Tu sesión venció. Vuelve a entrar y envíalo otra vez.');
        this.sesion.expirada();
        return;
      }
      if (!r.ok) {
        fallo(SIN_CONEXION);
        return;
      }
      const resultado = (await r.json()) as EnvioConsola;
      if (resultado.estado !== 'ENVIADO') {
        fallo(resultado.motivo ?? 'No se pudo enviar el mensaje.');
      }
      this.enviado.emit(resultado);
    } catch {
      fallo(SIN_CONEXION);
    } finally {
      this.enviando.set(false);
    }
  }
}
