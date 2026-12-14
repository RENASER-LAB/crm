import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import {
  AnalisisContenidoApi,
  AvisoAnalisis,
  avisoDeErrorAnalisis,
  redDeSegmento,
} from '../../core/analisis-contenido/analisis-contenido-api';
import { DetalleCuenta, Dias, Formato, PERIODOS_ANALISIS, Publicacion, Red } from '../../core/analisis-contenido/modelos';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { AvisoLectura } from './aviso-lectura';
import { EvolucionMensual } from './evolucion-mensual';
import { ExplicacionIa } from './explicacion-ia';
import { publicacionParaFicha } from './ficha-de-publicacion';
import { InteresNormal } from './interes-normal';
import { MejoresPeores } from './mejores-peores';
import { dias as textoDias } from './presentacion';
import { Ritmo } from './ritmo';
import { SelectorSegmentado } from './selector-segmentado';
import { VideoContraFlyer } from './video-contra-flyer';
import { FichaPublicacion } from '../redes/ficha-publicacion';

const NOMBRE_RED: Record<Red, string> = { INSTAGRAM: 'Instagram', FACEBOOK: 'Facebook' };

/**
 * `/analisis-contenido/:red/:cuentaId`: el detalle de una cuenta (spec 050, FR-021 a FR-024 y FR-031 a FR-037). El orden es el
 * de la maqueta: video contra flyer, interés normal y ritmo; la evolución por mes; mejores y peores con su selector de formato; y
 * el porqué con IA. Tocar una publicación abre la ficha de «Redes sociales».
 */
@Component({
  selector: 'app-analisis-cuenta-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    SelectorSegmentado,
    AvisoLectura,
    EstadoVacio,
    VideoContraFlyer,
    InteresNormal,
    Ritmo,
    EvolucionMensual,
    MejoresPeores,
    ExplicacionIa,
    FichaPublicacion,
  ],
  template: `
    <div class="contenido" [class.con-ficha]="ficha()">
      <div class="principal">
        <a class="volver" routerLink="/analisis-contenido">← Todas las cuentas</a>

        @if (red() === null) {
          <app-estado-vacio icono="buscar" titulo="No conocemos esa red" texto="Vuelve a la lista y elige una cuenta." />
        } @else if (apagado()) {
          <app-estado-vacio
            icono="metricas"
            titulo="El análisis de contenido está apagado"
            texto="Pídele a quien administra el servidor que lo encienda y vuelve a entrar."
          />
        } @else if (cargando() && !detalle()) {
          <div class="esperando" aria-busy="true">
            <span class="esqueleto"></span>
            <span class="esqueleto"></span>
            <span class="esqueleto corto"></span>
            <p class="sr-only" role="status">Cargando la cuenta…</p>
          </div>
        } @else if (error() && !detalle()) {
          <div class="mensaje" role="alert">
            <p>{{ error()!.texto }}</p>
            <button type="button" (click)="cargar()">Reintentar</button>
          </div>
        } @else if (detalle(); as d) {
          <header class="page-head">
            <div class="titulo">
              <h1>{{ d.cuenta.nombre }}</h1>
              <p class="muted subtitulo">{{ subtitulo() }}</p>
            </div>
            <div class="acciones">
              <app-selector-segmentado etiqueta="Periodo" [opciones]="periodos" [(valor)]="dias" />
            </div>
          </header>

          <app-aviso-lectura [lectura]="d.lectura" [solo]="{ red: d.cuenta.red, cuentaId: d.cuenta.cuentaId }" />

          @if (d.cuenta.publicaciones === 0) {
            <app-estado-vacio
              icono="reloj"
              titulo="Esta cuenta no publicó nada en este periodo"
              [texto]="
                d.ritmo.diasSinPublicar === null
                  ? 'Cuando publique, aquí verás cómo le va a cada formato.'
                  : 'Lleva ' + textoDias(d.ritmo.diasSinPublicar) + ' sin publicar. Cuando publique, aquí verás cómo le va a cada formato.'
              "
            />
          } @else {
            <div class="tarjetas">
              <app-video-contra-flyer [detalle]="d" />
              <app-interes-normal [detalle]="d" />
              <app-ritmo [detalle]="d" />
            </div>

            @if (d.evolucion.length) {
              <app-evolucion-mensual class="evolucion" [detalle]="d" />
            }

            @if (formatoActual(); as fmt) {
              <section class="mejores" aria-labelledby="h-mejores">
                <div class="cabeza">
                  <h2 id="h-mejores">Mejores y peores</h2>
                  @if (opcionesFormato().length > 1) {
                    <app-selector-segmentado etiqueta="Formato" [opciones]="opcionesFormato()" [valor]="fmt.formato" (valorChange)="formato.set($event)" />
                  }
                </div>
                <app-mejores-peores [detalle]="fmt" [red]="d.cuenta.red" (abrir)="abrirFicha($event)" />
              </section>

              <app-explicacion-ia
                class="explicacion"
                [red]="d.cuenta.red"
                [cuentaId]="d.cuenta.cuentaId"
                [dias]="dias()"
                [detalle]="fmt"
                (abrir)="abrirFicha($event)"
              />
            }
          }
        }
      </div>

      @if (ficha(); as pub) {
        <app-ficha-publicacion
          [red]="pub.red"
          [cuentaId]="pub.cuentaId"
          [publicacion]="pub.publicacion"
          [usuario]="pub.usuario"
          [paginaNombre]="pub.paginaNombre"
          (cerrar)="cerrarFicha()"
        />
      }
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .contenido {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--e-4);
      align-items: start;
    }
    @media (min-width: 1366px) {
      .contenido.con-ficha {
        grid-template-columns: minmax(0, 1fr) 30rem;
      }
    }
    .principal {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--e-5);
      min-width: 0;
    }
    .volver {
      justify-self: start;
      display: inline-flex;
      align-items: center;
      min-height: 2.5rem;
      color: var(--acento-texto);
      font-size: var(--fs-sm);
      text-decoration: none;
    }
    .volver:hover {
      text-decoration: underline;
    }
    .volver:focus-visible {
      outline: 2px solid var(--acento);
      outline-offset: 2px;
      border-radius: var(--r-sm);
    }
    .page-head {
      align-items: flex-start;
      justify-content: space-between;
      margin-bottom: 0;
    }
    .subtitulo {
      margin: var(--e-1) 0 0;
      font-size: var(--fs-sm);
    }
    .tarjetas {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(17rem, 1fr));
      gap: var(--e-4);
    }
    .cabeza {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-3);
      margin-bottom: var(--e-3);
    }
    .cabeza h2 {
      font-size: var(--fs-lg);
    }
    .mensaje {
      padding: var(--e-3) var(--e-4);
      border-radius: var(--r-md);
      border: 1px solid currentColor;
      background: var(--mal-fondo);
      color: var(--mal-texto);
      font-size: var(--fs-sm);
    }
    .mensaje p {
      margin: 0 0 var(--e-2);
    }
    .esperando {
      display: grid;
      gap: var(--e-3);
    }
    .esqueleto.corto {
      width: 60%;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
    }
  `,
})
export class AnalisisCuentaPage {
  private readonly api = inject(AnalisisContenidoApi);
  private readonly parametros = toSignal(inject(ActivatedRoute).paramMap, { requireSync: false });

  protected readonly periodos = PERIODOS_ANALISIS.map((p) => ({ valor: p.dias, etiqueta: p.etiqueta }));
  protected readonly textoDias = textoDias;

  protected readonly red = computed<Red | null>(() => redDeSegmento(this.parametros()?.get('red')));
  protected readonly cuentaId = computed(() => this.parametros()?.get('cuentaId') ?? '');

  protected readonly dias = signal<Dias>(365);
  protected readonly detalle = signal<DetalleCuenta | null>(null);
  protected readonly cargando = signal(true);
  protected readonly error = signal<AvisoAnalisis | null>(null);
  protected readonly apagado = signal(false);
  /** El formato que eligió la persona; sin elegir, el que tiene más publicaciones. */
  protected readonly formato = signal<Formato | null>(null);
  protected readonly ficha = signal<{
    red: Red;
    cuentaId: string;
    publicacion: ReturnType<typeof publicacionParaFicha>;
    usuario?: string;
    paginaNombre?: string;
  } | null>(null);

  private peticion = 0;
  private origenDeFoco: HTMLElement | null = null;

  protected readonly opcionesFormato = computed(() =>
    (this.detalle()?.formatos ?? []).map((f) => ({ valor: f.formato, etiqueta: f.formato === 'VIDEO' ? 'Videos' : 'Flyers' })),
  );

  protected readonly formatoActual = computed(() => {
    const formatos = this.detalle()?.formatos ?? [];
    const elegido = this.formato();
    return (
      formatos.find((f) => f.formato === elegido) ??
      [...formatos].sort((a, b) => b.publicaciones - a.publicaciones)[0] ??
      null
    );
  });

  protected readonly subtitulo = computed(() => {
    const d = this.detalle();
    if (!d) return '';
    const periodo = PERIODOS_ANALISIS.find((p) => p.dias === d.dias)?.etiqueta ?? '';
    const n = d.cuenta.publicaciones;
    return `${NOMBRE_RED[d.cuenta.red]}, últimos ${periodo}, ${n} ${n === 1 ? 'publicación' : 'publicaciones'}`;
  });

  constructor() {
    effect(() => {
      this.red();
      this.cuentaId();
      this.dias();
      untracked(() => void this.cargar());
    });
  }

  protected async cargar(): Promise<void> {
    const red = this.red();
    const cuentaId = this.cuentaId();
    if (red === null || !cuentaId) {
      this.cargando.set(false);
      return;
    }
    const esta = ++this.peticion;
    this.cargando.set(true);
    this.error.set(null);
    try {
      const d = await this.api.detalle(red, cuentaId, this.dias());
      if (esta !== this.peticion) return;
      this.detalle.set(d);
      this.apagado.set(false);
      // Si el formato elegido ya no está en esta cuenta, se vuelve al que más publicaciones tiene.
      if (!d.formatos.some((f) => f.formato === this.formato())) this.formato.set(null);
    } catch (e) {
      if (esta !== this.peticion) return;
      const aviso = avisoDeErrorAnalisis(e);
      if (aviso.codigo === 'APAGADO') this.apagado.set(true);
      else this.error.set(aviso);
    } finally {
      if (esta === this.peticion) this.cargando.set(false);
    }
  }

  protected abrirFicha(p: Publicacion): void {
    const d = this.detalle();
    if (!d) return;
    this.origenDeFoco = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const red = d.cuenta.red;
    this.ficha.set({
      red,
      cuentaId: d.cuenta.cuentaId,
      publicacion: publicacionParaFicha(red, p),
      usuario: red === 'INSTAGRAM' ? d.cuenta.nombre.replace(/^@/, '') : undefined,
      paginaNombre: red === 'FACEBOOK' ? d.cuenta.nombre : undefined,
    });
  }

  /** Cierra la ficha y devuelve el foco al botón que la abrió, si sigue en pantalla. */
  protected cerrarFicha(): void {
    this.ficha.set(null);
    const origen = this.origenDeFoco;
    this.origenDeFoco = null;
    if (origen?.isConnected) queueMicrotask(() => origen.focus({ preventScroll: true }));
  }

}
