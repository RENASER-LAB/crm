import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import {
  AnalisisContenidoApi,
  AvisoAnalisis,
  TEXTO_POCAS_PUBLICACIONES,
  avisoDeErrorAnalisis,
} from '../../core/analisis-contenido/analisis-contenido-api';
import { Dias, DetalleFormato, Explicacion, Publicacion, Punto, Red } from '../../core/analisis-contenido/modelos';
import { fechaHoraLima } from '../../core/redes/formato';
import { Tarjeta } from '../../shared/ui/tarjeta';
import { nombreFormato } from './presentacion';

/** Cada cuánto se vuelve a preguntar mientras el análisis está pendiente o en curso. */
export const SONDEO_EXPLICACION_MS = 3000;
/** Cuántas veces seguidas puede fallar el sondeo antes de rendirse y decirlo. */
const FALLOS_SEGUIDOS = 3;
/** Cuántas veces se pregunta, como mucho, por un mismo encargo: con 3 s son unos 6 minutos. */
const SONDEOS_MAXIMOS = 120;

/**
 * «Por qué funcionaron estos flyers» (FR-031 a FR-037): el análisis de la IA de un formato. Pide el último guardado al
 * mostrarse; «Explicar por qué» lo encarga y mientras esté pendiente o en curso pregunta cada tanto (y deja de preguntar al
 * salir). Un análisis fallido o bloqueado no muestra texto, solo el motivo; el resto de la pantalla no se entera.
 */
@Component({
  selector: 'app-explicacion-ia',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Tarjeta, NgTemplateOutlet],
  template: `
    <app-tarjeta [titulo]="titulo()" [estado]="cargando() ? 'cargando' : 'listo'">
      @let e = explicacion();
      @if (esperando()) {
        <p class="estado" role="status">
          Estamos preparando el análisis. La IA mira el texto, las cifras y la imagen de las publicaciones; puede tardar un
          par de minutos y aparece solo.
        </p>
      } @else if (e?.estado === 'LISTA') {
        <div class="cabeza">
          <p class="quien">{{ quien(e!) }}</p>
          <button type="button" class="primary" [attr.aria-disabled]="pidiendo()" (click)="pedir(true)">Volver a generar</button>
        </div>
        <div class="columnas">
          <section aria-labelledby="ia-mejores">
            <h3 id="ia-mejores">Los mejores</h3>
            @for (p of e!.mejores; track $index) {
              <p>{{ p.texto }} <ng-container [ngTemplateOutlet]="apoyo" [ngTemplateOutletContext]="{ $implicit: p }" /></p>
            }
          </section>
          <section aria-labelledby="ia-peores">
            <h3 id="ia-peores">Los más flojos</h3>
            @for (p of e!.peores; track $index) {
              <p>{{ p.texto }} <ng-container [ngTemplateOutlet]="apoyo" [ngTemplateOutletContext]="{ $implicit: p }" /></p>
            }
          </section>
          <section aria-labelledby="ia-acciones">
            <h3 id="ia-acciones">Qué repetir</h3>
            <ol>
              @for (p of e!.acciones; track $index) {
                <li>{{ p.texto }} <ng-container [ngTemplateOutlet]="apoyo" [ngTemplateOutletContext]="{ $implicit: p }" /></li>
              }
            </ol>
          </section>
        </div>
        @for (s of e!.suposiciones; track $index) {
          <p class="suposicion"><strong>Suposición:</strong> {{ s }}</p>
        }
      } @else if (e?.estado === 'BLOQUEADA') {
        <p class="estado" data-tono="mal" role="alert">
          No se pudo generar un análisis confiable{{ e!.motivo ? ': ' + e!.motivo : '.' }}
        </p>
        <button type="button" [attr.aria-disabled]="pidiendo()" (click)="pedir(true)">Intentar de nuevo</button>
      } @else if (e?.estado === 'FALLIDA') {
        <p class="estado" data-tono="mal" role="alert">
          No se pudo generar el análisis{{ e!.motivo ? ': ' + e!.motivo : '.' }} Lo demás de esta pantalla sigue igual.
        </p>
        <button type="button" [attr.aria-disabled]="pidiendo()" (click)="pedir(true)">Intentar de nuevo</button>
      } @else if (!detalle().sePuedeExplicar) {
        <p class="estado">{{ pocas }}</p>
        <p class="detalle">
          @if ((detalle().comparables ?? detalle().publicaciones) < 8) {
            Hacen falta al menos 8 {{ plural() }} con 3 días publicados y 100 personas alcanzadas; ahora hay
            {{ detalle().comparables ?? detalle().publicaciones }}.
          } @else {
            Nadie guardó, compartió ni comentó {{ plural() }} en este periodo, así que no hay con qué comparar.
          }
        </p>
        <button type="button" disabled>Explicar por qué</button>
      } @else {
        <p class="detalle">
          La IA mira el texto, las cifras y la imagen de las mejores y las más flojas, y cuenta qué tienen en común. Nunca ve
          datos de personas.
        </p>
        <button type="button" class="primary" [attr.aria-disabled]="pidiendo()" (click)="pedir(false)">Explicar por qué</button>
      }
      @if (aviso(); as a) {
        <p class="estado" data-tono="mal" role="alert">{{ a.texto }}</p>
      }
    </app-tarjeta>

    <ng-template #apoyo let-p>
      @if (publicacionesDe(p).length) {
        <span class="apoyo">
          <span class="sr-only">Se apoya en: </span>
          @for (pub of publicacionesDe(p); track pub.id) {
            <button type="button" class="enlace" (click)="abrir.emit(pub)">«{{ recorte(pub.primeraLinea) }}»</button>
          }
        </span>
      }
    </ng-template>
  `,
  styles: `
    :host {
      display: block;
    }
    .cabeza {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-start;
      justify-content: space-between;
      gap: var(--e-3);
      margin-bottom: var(--e-4);
    }
    .quien {
      flex: 1 1 18rem;
      margin: 0;
      color: var(--texto-sec);
      font-size: var(--fs-sm);
    }
    .columnas {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(16rem, 1fr));
      gap: var(--e-5);
    }
    h3 {
      margin: 0 0 var(--e-2);
      font-size: var(--fs-md);
    }
    section p,
    ol {
      margin: 0 0 var(--e-3);
    }
    ol {
      padding-left: var(--e-5);
    }
    .suposicion {
      margin: var(--e-4) 0 0;
      padding: var(--e-3) var(--e-4);
      border-radius: var(--r-md);
      background: var(--info-fondo);
      color: var(--info-texto);
    }
    .estado {
      margin: 0 0 var(--e-3);
    }
    .estado[data-tono='mal'] {
      padding: var(--e-3) var(--e-4);
      border-radius: var(--r-md);
      background: var(--mal-fondo);
      color: var(--mal-texto);
    }
    .detalle {
      margin: 0 0 var(--e-3);
      color: var(--texto-sec);
      font-size: var(--fs-sm);
    }
    button[aria-disabled='true'] {
      opacity: 0.45;
      cursor: default;
    }
    .apoyo {
      display: inline-flex;
      flex-wrap: wrap;
      gap: var(--e-1);
    }
    .enlace {
      padding: 0;
      border: 0;
      background: transparent;
      color: var(--acento-texto);
      font: inherit;
      font-size: var(--fs-sm);
      font-weight: 500;
      text-align: left;
    }
    .enlace:hover {
      text-decoration: underline;
    }
    button:focus-visible {
      outline: 2px solid var(--acento);
      outline-offset: 2px;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class ExplicacionIa {
  private readonly api = inject(AnalisisContenidoApi);

  readonly red = input.required<Red>();
  readonly cuentaId = input.required<string>();
  readonly dias = input.required<Dias>();
  readonly detalle = input.required<DetalleFormato>();
  /** Tocar una publicación citada pide su ficha. */
  readonly abrir = output<Publicacion>();

  protected readonly pocas = TEXTO_POCAS_PUBLICACIONES;
  protected readonly explicacion = signal<Explicacion | null>(null);
  protected readonly cargando = signal(true);
  protected readonly pidiendo = signal(false);
  /** Se encargó (o ya estaba encargado) y todavía no hay resultado. */
  protected readonly encargado = signal(false);
  protected readonly aviso = signal<AvisoAnalisis | null>(null);

  protected readonly esperando = computed(() => {
    const e = this.explicacion();
    return this.encargado() || e?.estado === 'PENDIENTE' || e?.estado === 'EN_CURSO';
  });
  protected readonly plural = computed(() => nombreFormato(this.detalle().formato, true));
  protected readonly titulo = computed(() => `Por qué funcionaron estos ${this.plural()}`);

  private temporizador: ReturnType<typeof setTimeout> | null = null;
  private peticion = 0;
  private fallosSeguidos = 0;
  private sondeos = 0;
  /** Lo que había antes de «Volver a generar»: hasta que cambie, lo que llegue es lo viejo. */
  private anterior: Explicacion | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.detenerSondeo();
      this.peticion++;
    });
    // Al cambiar de cuenta, de formato o de periodo se pide la explicación que corresponde.
    effect(() => {
      const clave = [this.red(), this.cuentaId(), this.detalle().formato, this.dias()];
      untracked(() => void this.cargar(clave));
    });
  }

  /** Qué vio la IA: si no pudo ver alguna imagen, lo dice (FR-036). */
  protected quien(e: Explicacion): string {
    const n = e.publicaciones;
    const que = this.plural();
    const base =
      e.imagenesVistas >= n
        ? `La IA vio el texto, las cifras y la imagen de ${n} ${que}.`
        : e.imagenesVistas === 0
          ? `La IA vio el texto y las cifras de ${n} ${que}. No pudo ver las imágenes.`
          : `La IA vio el texto y las cifras de ${n} ${que}, y la imagen de ${e.imagenesVistas}. Las demás imágenes no se pudieron leer.`;
    // La hora ya termina en punto («a. m.»).
    return e.generadaEn ? `${base} Generado el ${fechaHoraLima(e.generadaEn)}`.replace(/\.?$/, '.') : base;
  }

  /** Las publicaciones de la lista completa que cita un punto, en su orden. */
  protected publicacionesDe(p: Punto): Publicacion[] {
    const todas = this.detalle().todas;
    return p.publicacionIds
      .map((id) => todas.find((x) => x.id === id))
      .filter((x): x is Publicacion => x !== undefined);
  }

  protected recorte(texto: string): string {
    const t = texto.trim() || 'Sin texto';
    return t.length > 40 ? `${t.slice(0, 40).trimEnd()}…` : t;
  }

  protected async pedir(regenerar: boolean): Promise<void> {
    if (this.pidiendo()) return;
    this.pidiendo.set(true);
    this.aviso.set(null);
    const esta = ++this.peticion;
    this.anterior = regenerar ? this.explicacion() : null;
    this.sondeos = 0;
    try {
      const e = await this.api.pedirExplicacion(this.red(), this.cuentaId(), this.detalle().formato, this.dias(), regenerar);
      if (esta !== this.peticion) return;
      this.fallosSeguidos = 0;
      if (e && !this.esLoAnterior(e)) this.explicacion.set(e);
      // Aunque el servidor no devuelva la fila, quedó encargado: se espera su resultado.
      this.encargado.set(!e || this.esLoAnterior(e) || e.estado === 'PENDIENTE' || e.estado === 'EN_CURSO');
      this.programarSondeo();
    } catch (error) {
      if (esta !== this.peticion) return;
      this.aviso.set(avisoDeErrorAnalisis(error));
    } finally {
      this.pidiendo.set(false);
    }
  }

  private async cargar(clave: readonly unknown[]): Promise<void> {
    void clave;
    this.detenerSondeo();
    const esta = ++this.peticion;
    this.explicacion.set(null);
    this.encargado.set(false);
    this.aviso.set(null);
    this.fallosSeguidos = 0;
    this.sondeos = 0;
    this.anterior = null;
    this.cargando.set(true);
    try {
      const e = await this.api.explicacion(this.red(), this.cuentaId(), this.detalle().formato, this.dias());
      if (esta !== this.peticion) return;
      this.explicacion.set(e);
      this.programarSondeo();
    } catch (error) {
      if (esta !== this.peticion) return;
      this.aviso.set(avisoDeErrorAnalisis(error));
    } finally {
      if (esta === this.peticion) this.cargando.set(false);
    }
  }

  /** Mientras esté pendiente o en curso, pregunta cada tanto; al terminar, o a los fallos seguidos, para. */
  private programarSondeo(): void {
    this.detenerSondeo();
    if (!this.esperando()) return;
    const esta = this.peticion;
    this.temporizador = setTimeout(() => void this.sondear(esta), SONDEO_EXPLICACION_MS);
  }

  private async sondear(peticion: number): Promise<void> {
    if (peticion !== this.peticion) return;
    this.sondeos++;
    try {
      const e = await this.api.explicacion(this.red(), this.cuentaId(), this.detalle().formato, this.dias());
      if (peticion !== this.peticion) return;
      this.fallosSeguidos = 0;
      if (e && !this.esLoAnterior(e)) {
        this.explicacion.set(e);
        if (e.estado === 'LISTA' || e.estado === 'FALLIDA' || e.estado === 'BLOQUEADA') {
          this.encargado.set(false);
          this.anterior = null;
        }
      }
    } catch (error) {
      if (peticion !== this.peticion) return;
      if (++this.fallosSeguidos >= FALLOS_SEGUIDOS) {
        this.encargado.set(false);
        this.aviso.set(avisoDeErrorAnalisis(error));
        return;
      }
    }
    if (this.esperando() && this.sondeos >= SONDEOS_MAXIMOS) {
      this.encargado.set(false);
      this.aviso.set({ codigo: 'OTRO', texto: 'El análisis está tardando más de lo normal. Vuelve a abrir esta pantalla en un rato.' });
      return;
    }
    this.programarSondeo();
  }

  /** Lo que llegó es lo mismo que había antes de pedir «Volver a generar»: el encargo nuevo todavía no aparece. */
  private esLoAnterior(e: Explicacion): boolean {
    const a = this.anterior;
    return a != null && e.id === a.id && e.estado === a.estado && e.generadaEn === a.generadaEn;
  }

  private detenerSondeo(): void {
    if (this.temporizador != null) clearTimeout(this.temporizador);
    this.temporizador = null;
  }
}
