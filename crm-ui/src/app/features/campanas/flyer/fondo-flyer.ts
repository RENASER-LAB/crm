import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import type { FlyerVista } from '../../../core/api/models';
import { caracteres } from './editor-contenido';
import { blobADataUri } from './exportar-png';
import { FlyerService, nuevaPeticion } from './flyer.service';
import { rescatarFoco } from './foco';
import type { Aviso } from './textos-flyer';

/** La escena, como la comprueba el servidor (T043). */
export const ESCENA_MIN = 10;
export const ESCENA_MAX = 500;

/** Lo que se ve bajo la descripción mientras se escribe; no impide pedir, como en el editor (T041). */
export function avisoDeEscena(escena: string): string | null {
  const n = caracteres(escena);
  if (n > ESCENA_MAX) {
    return `Tiene ${n} caracteres; el máximo es ${ESCENA_MAX}.`;
  }
  if (n > 0 && n < ESCENA_MIN) {
    return `Describe la escena con al menos ${ESCENA_MIN} caracteres.`;
  }
  return null;
}

/**
 * La descripción con la que nace la escena (specs/005, FR-130): el nombre del evento y la dirección de
 * foto de la versión abierta, en una frase que se puede editar antes de generar. Sin dirección de
 * foto, una escena genérica sobre el evento. Nunca pasa del máximo que comprueba el servidor: si con
 * el evento no cabe, va solo la dirección, recortada si hace falta.
 */
export function escenaDelEvento(
  programa: string | null | undefined,
  direccion: string | null | undefined,
): string {
  const evento = programa?.trim() ?? '';
  const foto = direccion?.trim() ?? '';
  if (foto) {
    const conEvento = evento ? `Para el evento «${evento}»: ${foto}` : foto;
    return caracteres(conEvento) <= ESCENA_MAX ? conEvento : recortar(foto);
  }
  const generica = evento
    ? `Para el evento «${evento}»: ${ESCENA_GENERICA.charAt(0).toLowerCase()}${ESCENA_GENERICA.slice(1)}`
    : ESCENA_GENERICA;
  return caracteres(generica) <= ESCENA_MAX ? generica : ESCENA_GENERICA;
}

/** La escena sin dirección de foto: un lugar, sin texto ni personas reconocibles. */
export const ESCENA_GENERICA =
  'Un espacio amplio y luminoso preparado para recibir a los asistentes, con luz cálida, sin texto y sin personas reconocibles.';

function recortar(texto: string): string {
  const letras = Array.from(texto);
  return letras.length <= ESCENA_MAX
    ? texto
    : `${letras
        .slice(0, ESCENA_MAX - 1)
        .join('')
        .trimEnd()}…`;
}

/** Lo que se dice si el fondo no sale. El 503 trae su motivo, ya en palabras (FR-022). */
export function avisoDeFondo(e: unknown): Aviso {
  if (e instanceof HttpErrorResponse) {
    const cuerpo = (e.error ?? {}) as { detail?: string; motivo?: string };
    if (e.status === 503) {
      const motivo = cuerpo.motivo
        ? cuerpo.motivo.charAt(0).toLowerCase() + cuerpo.motivo.slice(1)
        : 'el servicio de imágenes no respondió';
      return {
        tono: 'aviso',
        texto: `No se pudo generar el fondo: ${motivo}. El resto del flyer funciona igual.`,
      };
    }
    if ((e.status === 409 || e.status === 422) && cuerpo.detail) {
      return { tono: 'aviso', texto: cuerpo.detail };
    }
    if (e.status === 0) {
      return { tono: 'mal', texto: 'No hay conexión con el CRM: no se pudo generar el fondo.' };
    }
  }
  return { tono: 'mal', texto: 'No se pudo generar el fondo. Vuelve a intentarlo.' };
}

/**
 * El fondo sintético del flyer, la «imagen con IA» (specs/003, US5, FR-020 a FR-022, T044). Desde
 * specs/005 (FR-130, T043) se puede generar aunque haya foto: se conservan las dos y el flyer usa la
 * que se elija arriba, en `app-imagen-flyer`; el fondo nuevo pasa a usarse al generarlo.
 *
 * - La descripción viene del nombre del evento y de la dirección de foto de la versión que se ve
 *   (`escenaDelEvento`), hasta que se toque.
 * - Pedirlo es una llamada de pago: se confirma en la misma fila antes de llamar (entrevista de
 *   T044). El `idPeticion` se reutiliza si se reintenta la misma escena tras un fallo, y es nuevo
 *   en cualquier otro caso; el 409 «ya se está generando» evita pagar dos.
 * - Sin el servicio configurado (`fondosDisponibles` falso), lo dice y todo lo demás sigue igual.
 *
 * Entrega el fondo en `data:` (`imagen`) siempre que lo haya, para que la pantalla lo componga si es
 * el elegido y para su miniatura en «El flyer usa».
 */
@Component({
  selector: 'app-fondo-flyer',
  template: `
    <h3 class="titulo" tabindex="-1" #titulo>Imagen con IA</h3>
    @if (fondo(); as f) {
      <div class="fondo">
        @if (uri(); as u) {
          <img [src]="u" alt="El fondo del flyer" class="miniatura" />
        }
        <div class="datos">
          <strong>Imagen con IA puesta</strong>
          <span class="muted">«{{ f.escena }}»</span>
          @if (!archivada()) {
            <span class="acciones">
              <button type="button" (click)="quitar()" [attr.aria-disabled]="ocupado() || null">
                {{ quitando() ? 'Quitando…' : 'Quitar la imagen' }}
              </button>
            </span>
          }
        </div>
      </div>
    } @else if (hayFoto()) {
      <p class="nota">
        También puedes generar una imagen con IA aunque haya foto: se conservan las dos y eliges
        arriba cuál usa el flyer.
      </p>
    } @else {
      <p class="nota">Sin foto ni imagen con IA, el flyer va a texto completo.</p>
    }

    @if (!disponible()) {
      <p class="caja aviso" role="status">
        El fondo con IA no está disponible: el servicio de imágenes no está configurado. Todo lo
        demás del flyer funciona igual.
      </p>
    } @else if (!archivada()) {
      <form class="pedir" (submit)="$event.preventDefault(); pedir()">
        <div class="campo">
          <span class="cabeza">
            <label for="f-escena">Describe la escena</label>
            <small class="contador" id="c-escena" [class.pasa]="!!avisoEscena()"
              >{{ largo() }}/{{ max }}</small
            >
          </span>
          <textarea
            id="f-escena"
            rows="3"
            [value]="escena()"
            (input)="escribir($any($event.target).value)"
            [disabled]="generando()"
            [attr.aria-invalid]="avisoEscena() ? true : null"
            aria-describedby="c-escena a-escena m-escena"
          ></textarea>
          <small class="nota" id="a-escena"
            >Viene del nombre del evento y de la dirección de foto de la versión; puedes cambiarla.
            Se pide siempre sin texto, sin logos y sin personas reconocibles.</small
          >
          <small class="mensaje" id="m-escena">{{ avisoEscena() }}</small>
        </div>
        @if (confirmando()) {
          <!-- La pregunta se lleva el foco y Esc la cierra, como la de «Generar» de la tira (T035). -->
          <div
            class="caja aviso"
            role="group"
            aria-labelledby="p-confirmar-fondo"
            (keydown.escape)="cancelar()"
          >
            <p id="p-confirmar-fondo">
              Generar la imagen llama al servicio de imágenes y tiene costo, que queda en el costo
              de IA de la campaña.
            </p>
            <span class="acciones">
              <button #siGenerar type="submit" class="primary">Sí, generar la imagen</button>
              <button type="button" class="enlace" (click)="cancelar()">Cancelar</button>
            </span>
          </div>
        } @else {
          <span class="acciones">
            <button
              #generarBoton
              type="button"
              (click)="confirmar()"
              [attr.aria-disabled]="ocupado() || null"
            >
              {{
                generando()
                  ? 'Generando la imagen… puede tardar un minuto'
                  : fondo()
                    ? 'Generar otra imagen'
                    : 'Generar la imagen'
              }}
            </button>
          </span>
        }
      </form>
    }
    @if (aviso(); as a) {
      <p
        class="caja"
        [class.aviso]="a.tono === 'aviso'"
        [class.mal]="a.tono === 'mal'"
        role="alert"
      >
        {{ a.texto }}
      </p>
    }
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
    }
    .titulo {
      margin: 0;
      font-size: 1rem;
    }
    .fondo {
      display: flex;
      gap: var(--e-3);
      align-items: flex-start;
      flex-wrap: wrap;
    }
    .miniatura {
      width: 96px;
      height: 144px;
      object-fit: cover;
      border-radius: var(--r-sm);
      border: 1px solid var(--borde);
    }
    .datos {
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
      min-width: 0;
      flex: 1 1 14rem;
    }
    .pedir {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .cabeza {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: var(--e-2);
    }
    .contador {
      font-size: 0.875rem;
      color: var(--texto-sec);
      font-variant-numeric: tabular-nums;
    }
    .contador.pasa,
    .mensaje {
      color: var(--mal-texto);
      font-weight: 600;
    }
    .mensaje {
      font-size: 0.875rem;
    }
    .mensaje:empty {
      display: none;
    }
    .acciones button {
      min-height: 44px;
    }
    .caja p {
      margin: 0 0 var(--e-2);
    }
  `,
})
export class FondoFlyer {
  readonly campanaId = input.required<string>();
  readonly fondo = input<FlyerVista['fondo']>(null);
  readonly hayFoto = input(false);
  /** `fondosDisponibles`: el servicio de imágenes está configurado. */
  readonly disponible = input(false);
  readonly archivada = input(false);
  /** La dirección de foto de la versión que se ve, para rellenar la descripción. */
  readonly descripcion = input<string | null>(null);
  /** El nombre del evento (`programa` de la vista), para rellenar la descripción (FR-130). */
  readonly programa = input<string | null>(null);

  /** El flyer tal como queda tras pedir o quitar el fondo. */
  readonly cambio = output<FlyerVista>();
  /** El fondo en `data:`, o null si no hay: para la miniatura y, si es el elegido, la vista previa y el PNG. */
  readonly imagen = output<string | null>();

  private readonly flyer = inject(FlyerService);
  private readonly injector = inject(Injector);
  private readonly documento = inject(DOCUMENT);
  private readonly titulo = viewChild<ElementRef<HTMLElement>>('titulo');
  private readonly botonGenerar = viewChild<ElementRef<HTMLButtonElement>>('generarBoton');
  private readonly botonSi = viewChild<ElementRef<HTMLButtonElement>>('siGenerar');

  protected readonly max = ESCENA_MAX;
  protected readonly escena = signal('');
  protected readonly confirmando = signal(false);
  protected readonly generando = signal(false);
  protected readonly quitando = signal(false);
  protected readonly ocupado = computed(() => this.generando() || this.quitando());
  protected readonly aviso = signal<Aviso | null>(null);
  protected readonly uri = signal<string | null>(null);
  protected readonly largo = computed(() => caracteres(this.escena()));
  protected readonly avisoEscena = computed(() => avisoDeEscena(this.escena()));

  /** Se borra al tocar la descripción: desde entonces manda lo escrito. */
  private tocada = false;
  /** Se reutiliza si se reintenta la misma escena tras un fallo. */
  private peticion: { escena: string; id: string } | null = null;
  /** Qué fondo está cargado: cambia con la escena; tras pedir otro se carga a mano. */
  private readonly clave = computed(() => this.fondo()?.escena ?? null);
  private cargada: string | null = null;

  constructor() {
    effect(() => {
      const d = escenaDelEvento(this.programa(), this.descripcion());
      if (!this.tocada) {
        this.escena.set(d);
      }
    });
    effect(() => {
      const clave = this.clave();
      if (clave !== this.cargada) {
        this.cargada = clave;
        void this.cargar(clave !== null);
      }
    });
    // Al quitarlo, «Quitar la imagen» se va con él: si el foco se perdió, va a «Generar» (T035).
    let habia = false;
    effect(() => {
      const hay = !!this.fondo();
      if (habia && !hay) {
        this.despues(() =>
          rescatarFoco(
            this.documento,
            this.botonGenerar()?.nativeElement,
            this.titulo()?.nativeElement,
          ),
        );
      }
      habia = hay;
    });
  }

  private despues(hacer: () => void): void {
    afterNextRender(hacer, { injector: this.injector });
  }

  protected escribir(valor: string): void {
    this.tocada = true;
    this.escena.set(valor);
  }

  /** La pregunta antes de pagar: se lleva el foco a «Sí, generar la imagen». */
  protected confirmar(): void {
    if (this.ocupado()) {
      return;
    }
    this.aviso.set(null);
    this.confirmando.set(true);
    this.despues(() => this.botonSi()?.nativeElement.focus());
  }

  /** Cancelar o Esc: la pregunta se cierra y el foco vuelve a «Generar la imagen». */
  protected cancelar(): void {
    this.confirmando.set(false);
    this.despues(() => this.botonGenerar()?.nativeElement.focus());
  }

  protected async pedir(): Promise<void> {
    if (this.ocupado()) {
      return;
    }
    const escena = this.escena().trim();
    if (this.peticion?.escena !== escena) {
      this.peticion = { escena, id: nuevaPeticion() };
    }
    this.confirmando.set(false);
    this.generando.set(true);
    this.aviso.set(null);
    // «Sí, generar» se va con la pregunta: el foco pasa a «Generando…», que sigue enfocable.
    this.despues(() => this.botonGenerar()?.nativeElement.focus());
    try {
      const vista = await this.flyer.pedirFondo(this.campanaId(), escena, this.peticion.id);
      this.peticion = null;
      // Otro fondo puede traer la misma escena: se pide aquí y no cuando la pantalla repinte.
      this.cargada = vista.fondo?.escena ?? null;
      this.cambio.emit(vista);
      await this.cargar(!!vista.fondo);
    } catch (e) {
      this.aviso.set(avisoDeFondo(e));
    } finally {
      this.generando.set(false);
    }
  }

  protected async quitar(): Promise<void> {
    if (this.ocupado()) {
      return;
    }
    this.quitando.set(true);
    this.aviso.set(null);
    try {
      await this.flyer.quitarFondo(this.campanaId());
      this.cambio.emit(await this.flyer.ver(this.campanaId()));
    } catch {
      this.aviso.set({ tono: 'mal', texto: 'No se pudo quitar el fondo. Vuelve a intentarlo.' });
    } finally {
      this.quitando.set(false);
    }
  }

  private async cargar(hay: boolean): Promise<void> {
    if (!hay) {
      this.uri.set(null);
      this.imagen.emit(null);
      return;
    }
    try {
      const uri = await blobADataUri(await this.flyer.fondo(this.campanaId()));
      this.uri.set(uri);
      this.imagen.emit(uri);
    } catch {
      this.aviso.set({ tono: 'mal', texto: 'No se pudo cargar el fondo. Recarga la página.' });
    }
  }
}
