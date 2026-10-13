import { DOCUMENT } from '@angular/common';
import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  OnInit,
  output,
  signal,
  viewChild,
} from '@angular/core';
import type { MensajeFlyer, VersionFlyer } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { formatoFechaHora } from '../../../shared/fechas';
import { FlyerService, nuevaPeticion } from './flyer.service';
import { rescatarFoco } from './foco';
import { avisoDeChat, type Aviso } from './textos-flyer';

const MENSAJE_MAX = 500;

/** Como el servidor (`char_length`): un emoji o una tilde cuentan uno. */
const caracteres = (texto: string) => [...texto.trim()].length;

/**
 * El chat con el agente bajo la versión abierta (specs/003, historia 7, R18, T066). Se le pide un
 * cambio de texto en palabras y, si lo aplica, nace una versión nueva con las comprobaciones de
 * siempre (FR-040).
 *
 * - Dice sobre qué versión se pide, y la conversación de la campaña lleva cada mensaje con su hora,
 *   la versión sobre la que se pidió y «Abrir vN» en las respuestas que crearon una.
 * - El campo admite hasta 500 caracteres, con su contador, y el botón se desactiva mientras el
 *   agente trabaja. Reintentar sin cambiar el texto repite el `idPeticion`: el servidor no vuelve a
 *   llamar ni a cobrar.
 * - Con un 503 el texto se queda escrito, con el aviso y «Corregir a mano» (FR-042).
 * - En una campaña archivada solo se lee.
 */
@Component({
  selector: 'app-chat-flyer',
  template: `
    <section class="card seccion chat" aria-labelledby="t-chat">
      <h2 id="t-chat">Pedir cambios al agente</h2>

      <!--
        Primero lo que se escribe y después la conversación, la más nueva arriba (decisión del dueño,
        12/10: «simple y fácil»): para pedir un cambio no hay que bajar ni buscar.
      -->
      @if (archivada()) {
        <p class="nota">
          Campaña archivada: la conversación se puede leer, pero no se piden cambios.
        </p>
      } @else {
        <form class="pedido" (submit)="$event.preventDefault(); enviar()">
          <label class="campo">
            <span>¿Qué quieres cambiar de la v{{ version().numero }}?</span>
            <textarea
              #mensaje
              name="mensaje"
              rows="3"
              [maxLength]="max"
              [value]="texto()"
              (input)="escribir($any($event.target).value)"
              [disabled]="enviando()"
              placeholder="Ej.: haz el titular más corto"
              aria-describedby="chat-ayuda chat-contador"
            ></textarea>
            <span class="pie-campo">
              <small class="nota" id="chat-ayuda"
                >Solo el texto. Cada cambio crea una versión nueva.</small
              >
              <small class="contador" id="chat-contador" [class.mal]="largo()">
                {{ cuantos() }} / {{ max }}
              </small>
            </span>
          </label>
          <span class="acciones">
            <!-- Mientras trabaja, aria-disabled: el foco se queda en el botón (T035). -->
            <button
              type="submit"
              class="primary"
              [disabled]="!enviando() && !puedeEnviar()"
              [attr.aria-disabled]="enviando() || null"
            >
              {{ enviando() ? 'El agente está trabajando…' : 'Pedir el cambio' }}
            </button>
          </span>
        </form>
        @if (aviso(); as a) {
          <p
            class="caja"
            [class.aviso]="a.tono === 'aviso'"
            [class.mal]="a.tono === 'mal'"
            role="alert"
          >
            {{ a.texto }}
          </p>
          @if (a.sinIa) {
            <span class="acciones">
              <button type="button" (click)="corregirAMano.emit()">Corregir a mano</button>
            </span>
          }
        }
      }

      @if (mensajes().length) {
        <ol class="conversacion" aria-label="Conversación con el agente, la más nueva primero">
          @for (m of recientes(); track m.id) {
            <li [class.agente]="m.autor === 'AGENTE'">
              <p class="quien">
                <strong>{{ m.autor === 'AGENTE' ? 'Agente' : m.actor || 'Tú' }}</strong>
                <span class="muted">{{ detalle(m) }}</span>
              </p>
              <p class="texto">{{ m.texto }}</p>
              @if (m.versionCreadaId) {
                <button type="button" (click)="abrir.emit(m.versionCreadaId)">
                  Abrir v{{ m.versionCreadaNumero }}
                </button>
              }
            </li>
          }
        </ol>
      } @else if (cargada()) {
        <p class="muted">Todavía no hay mensajes.</p>
      }
    </section>
  `,
  styleUrl: '../campanas.css',
  styles: `
    .conversacion {
      list-style: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .conversacion li {
      padding: var(--e-2) var(--e-3);
      border-radius: var(--r-md);
      background: var(--superficie-2);
      border: 1px solid var(--borde);
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
      align-items: flex-start;
    }
    .conversacion li.agente {
      border-left: 3px solid var(--tinta);
    }
    .quien,
    .texto {
      margin: 0;
    }
    .texto {
      white-space: pre-wrap;
    }
    .pedido {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .pedido .campo {
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
    }
    textarea {
      min-height: 5.5rem;
      resize: vertical;
    }
    .pie-campo {
      display: flex;
      justify-content: space-between;
      gap: var(--e-2);
    }
    .contador {
      flex: none;
      color: var(--texto-sec);
    }
    .contador.mal {
      color: var(--mal-texto);
    }
  `,
})
export class ChatFlyer implements OnInit {
  readonly campanaId = input.required<string>();
  /** La versión abierta: sobre ella se pide el cambio. */
  readonly version = input.required<VersionFlyer>();
  readonly archivada = input(false);

  /** Nació una versión con el cambio; `enUso`: reemplazó a la que estaba en uso. */
  readonly cambio = output<{ version: VersionFlyer; enUso: boolean }>();
  /** Abrir una versión que creó el chat. */
  readonly abrir = output<string>();
  /** Con el agente caído: abrir el editor sobre la versión abierta. */
  readonly corregirAMano = output<void>();
  /**
   * Lo que el panel hace antes de pedir el cambio: guardar la maquetación pendiente. El servidor copia
   * la de la base a la versión nueva (FR-118), y así la copia lleva el último cambio y no el de hace
   * 1,5 s. Sin ella, el chat pide directamente.
   */
  readonly antesDePedir = input<(() => Promise<unknown> | null) | null>(null);

  private readonly flyer = inject(FlyerService);
  private readonly ajustes = inject(SettingsStore);
  private readonly documento = inject(DOCUMENT);
  private readonly injector = inject(Injector);
  private readonly campo = viewChild<ElementRef<HTMLTextAreaElement>>('mensaje');

  protected readonly max = MENSAJE_MAX;
  protected readonly mensajes = signal<MensajeFlyer[]>([]);
  /** La conversación al revés: lo último que pasó, arriba, junto a lo que se escribe. */
  protected readonly recientes = computed(() => [...this.mensajes()].reverse());
  protected readonly cargada = signal(false);
  protected readonly texto = signal('');
  protected readonly enviando = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);
  /** Se reutiliza al reintentar el mismo texto; escribir pide uno nuevo. */
  private peticion: string | null = null;

  protected readonly cuantos = computed(() => caracteres(this.texto()));
  protected readonly largo = computed(() => this.cuantos() > MENSAJE_MAX);
  protected readonly puedeEnviar = computed(
    () => !this.enviando() && this.cuantos() > 0 && !this.largo(),
  );

  async ngOnInit(): Promise<void> {
    try {
      this.mensajes.set(await this.flyer.chat(this.campanaId()));
    } catch {
      // Sin la conversación anterior se puede pedir igual: la respuesta trae la pareja nueva.
    } finally {
      this.cargada.set(true);
    }
  }

  /** « · 7 oct., 16:23 · sobre la v24», con su espacio delante: Angular quita el que va entre etiquetas. */
  protected detalle(m: MensajeFlyer): string {
    return ` · ${formatoFechaHora(m.creadoEn)} · sobre la v${m.versionBaseNumero}`;
  }

  protected escribir(valor: string): void {
    this.texto.set(valor);
    this.peticion = null;
  }

  protected async enviar(): Promise<void> {
    const version = this.version();
    if (!this.puedeEnviar() || !version.id) {
      return;
    }
    this.peticion ??= nuevaPeticion();
    this.enviando.set(true);
    this.aviso.set(null);
    try {
      // Solo se espera si hay algo que guardar: si no, el pedido sale al momento, como antes.
      const guardando = this.antesDePedir()?.();
      if (guardando) {
        await guardando;
      }
      const r = await this.flyer.pedirCambio(
        this.campanaId(),
        version.id,
        this.texto().trim(),
        this.ajustes.staffUsuario().trim() || null,
        this.peticion,
      );
      const nuevos = (r.mensajes ?? []).filter((m) => !this.mensajes().some((x) => x.id === m.id));
      this.mensajes.update((ms) => [...ms, ...nuevos]);
      this.texto.set('');
      this.peticion = null;
      if (r.version) {
        this.cambio.emit({ version: r.version, enUso: !!r.enUso });
      }
    } catch (e) {
      this.aviso.set(avisoDeChat(e));
    } finally {
      this.enviando.set(false);
      // Con el campo vacío, «Pedir el cambio» se desactiva y pierde el foco: va al campo, para
      // escribir el siguiente. Si nació una versión, el panel ya lo llevó a su título (T035).
      afterNextRender(() => rescatarFoco(this.documento, this.campo()?.nativeElement), {
        injector: this.injector,
      });
    }
  }
}
