import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { ActivatedRoute, RouterLink } from '@angular/router';
import type { Angulo, FlyerVista, VersionFlyer } from '../../../core/api/models';
import { Campana, CampanasApi } from '../../../core/campanas/campanas-api';
import { FlyerService, nuevaPeticion } from './flyer.service';
import { HallazgosFlyer } from './hallazgos-flyer';
import { contenidoParaPlantilla, marcaParaPlantilla } from './para-plantilla';
import { armarFlyer } from './plantilla';
import {
  ANGULOS,
  avisoDeError,
  costoLegible,
  faltaLegible,
  nombreDeAngulo,
  type Aviso,
} from './textos-flyer';

/**
 * `/campanas/:id/flyer`: el flyer de una campaña (specs/003, T017 y T029).
 *
 * - Generar: se elige el ángulo y se pulsa «Generar», con un `idPeticion` por clic y el botón
 *   desactivado mientras espera. Si a la campaña le falta un dato, se dice antes de llamar a nadie.
 * - Tras generar se enseña la versión nueva y si está en uso. Si no lo está, y no tiene hallazgos
 *   ni es «no sirve», un botón la pone en uso (entrevista de T029). El historial llega con T039.
 * - Los avisos de 422 (falta un dato), 503 (la IA no está, con la salida de escribir a mano, T041),
 *   `sinCaso`, `titularSobra` y 409, y los hallazgos con su descarte.
 * - El costo de IA de la campaña, que nunca dice «0» si no se sabe (FR-032).
 *
 * El SVG se pinta en línea y no como `<img>`: dentro de una imagen, el SVG no alcanza las fuentes
 * de la página y el titular saldría con otra letra. Es seguro porque la plantilla escapa todo el
 * texto que mete.
 */
@Component({
  selector: 'app-panel-flyer',
  imports: [RouterLink, HallazgosFlyer],
  template: `
    @if (cargando()) {
      <p class="card vacio">Cargando el flyer…</p>
    } @else if (error()) {
      <p class="card vacio error" role="alert">{{ error() }}</p>
    } @else if (vista(); as v) {
      <header class="page-head">
        @if (campana(); as c) {
          <a
            class="volver"
            [routerLink]="['/eventos', c.eventoId, 'campanas']"
            aria-label="Volver a las campañas"
            >‹</a
          >
        }
        <div class="titulo">
          <h1>Flyer</h1>
          <p class="muted">{{ campana()?.nombre ?? 'Campaña' }}</p>
        </div>
      </header>
      @if (v.archivada) {
        <p class="caja aviso">
          Campaña archivada: su flyer se puede ver y descargar, pero no cambiar.
        </p>
      }

      @if (!v.archivada) {
        <section class="card seccion" aria-labelledby="t-generar">
          <h2 id="t-generar">Generar una versión</h2>
          <fieldset class="angulos" [disabled]="generando()">
            <legend class="nota">Elige por dónde entra el texto</legend>
            @for (a of angulos; track a.id) {
              <label class="angulo" [class.elegido]="angulo() === a.id">
                <input
                  type="radio"
                  name="angulo"
                  [value]="a.id"
                  [checked]="angulo() === a.id"
                  (change)="angulo.set(a.id)"
                />
                <span
                  ><strong>{{ a.nombre }}</strong
                  ><small class="muted">{{ a.guia }}</small></span
                >
              </label>
            }
          </fieldset>
          @if (falta(); as f) {
            <p class="caja aviso" role="status">Para generar falta {{ f }} en la campaña.</p>
          }
          <span class="acciones">
            <button
              type="button"
              class="primary"
              (click)="generar()"
              [disabled]="generando() || !!falta()"
            >
              {{ generando() ? 'Generando… puede tardar un minuto' : 'Generar' }}
            </button>
          </span>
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
        </section>
      }

      @if (mostrada(); as m) {
        <section class="card seccion" aria-labelledby="t-version">
          <div class="cabecera">
            <h2 id="t-version">v{{ m.numero }} · {{ nombreAngulo(m) }}</h2>
            <span class="estado" [attr.data-tono]="enUso() ? 'ok' : null">{{
              enUso() ? 'En uso' : 'No está en uso'
            }}</span>
            @if (puedePonerEnUso()) {
              <span class="acciones">
                <button type="button" (click)="ponerEnUso()" [disabled]="ocupado()">
                  {{ ocupado() ? 'Poniendo en uso…' : 'Poner en uso' }}
                </button>
              </span>
            }
          </div>
          @if (m.sinCaso) {
            <p class="caja aviso">
              «El caso» no encontró un caso verificable en la información del evento: el texto va
              por el mecanismo, sin testimonios.
            </p>
          }
          @if (m.titularSobra) {
            <p class="caja aviso">
              Al titular le
              {{
                m.titularSobra === 1 ? 'sobra 1 palabra' : 'sobran ' + m.titularSobra + ' palabras'
              }}
              para el formato cuadrado.
            </p>
          }
          <app-hallazgos-flyer
            [campanaId]="campanaId"
            [version]="m"
            [archivada]="!!v.archivada"
            (cambio)="trasDescartar($event)"
          />
          @if (svg(); as s) {
            <div class="lienzo" role="img" [attr.aria-label]="descripcion()" [innerHTML]="s"></div>
          }
        </section>
      } @else if ((v.versiones?.length ?? 0) > 0) {
        <p class="card vacio">Ninguna versión está en uso.</p>
      } @else {
        <p class="card vacio">Todavía no hay versiones.</p>
      }

      <p class="nota costo">{{ costo() }}</p>
    }
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      max-width: 72rem;
    }
    .volver {
      color: var(--texto-sec);
      text-decoration: none;
      font-size: 1.5rem;
      line-height: 1;
    }
    .titulo {
      flex: 1 1 14rem;
      min-width: 0;
    }
    .angulos {
      border: none;
      margin: 0;
      padding: 0;
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(13rem, 1fr));
      gap: var(--e-2);
    }
    .angulos legend {
      margin-bottom: var(--e-2);
    }
    .angulo {
      display: flex;
      gap: var(--e-2);
      align-items: flex-start;
      min-height: 44px;
      padding: var(--e-3);
      border: 1px solid var(--borde);
      border-radius: var(--r-sm);
      cursor: pointer;
    }
    .angulo.elegido {
      border-color: var(--tinta);
    }
    .angulo span {
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
    }
    .lienzo {
      max-width: 420px;
    }
    .lienzo ::ng-deep svg {
      display: block;
      width: 100%;
      height: auto;
      border-radius: var(--r-sm);
    }
  `,
})
export class PanelFlyer {
  private readonly flyer = inject(FlyerService);
  private readonly campanas = inject(CampanasApi);
  private readonly sanitizer = inject(DomSanitizer);
  protected readonly campanaId = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';

  protected readonly angulos = ANGULOS;
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly vista = signal<FlyerVista | null>(null);
  protected readonly campana = signal<Campana | null>(null);
  /** La versión que se enseña: la recién generada o, si no, la que está en uso. */
  protected readonly mostrada = signal<VersionFlyer | null>(null);
  protected readonly angulo = signal<Angulo>('ESPEJO');
  protected readonly generando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);

  protected readonly falta = computed(() => faltaLegible(this.vista()?.faltan));
  protected readonly costo = computed(() => costoLegible(this.vista()?.costo));
  protected readonly enUso = computed(() => {
    const m = this.mostrada();
    return !!m?.id && m.id === this.vista()?.versionEnUso?.id;
  });
  protected readonly puedePonerEnUso = computed(() => {
    const m = this.mostrada();
    return (
      !!m && !this.vista()?.archivada && !this.enUso() && !m.bloqueada && m.veredicto !== 'NO_SIRVE'
    );
  });

  /** La versión mostrada, compuesta en vertical; null si no hay ninguna. */
  protected readonly svg = computed<SafeHtml | null>(() => {
    const v = this.vista();
    const m = this.mostrada();
    if (!v || !m?.contenido) {
      return null;
    }
    const texto = armarFlyer(
      contenidoParaPlantilla(m.contenido, v.datos),
      marcaParaPlantilla(v),
      null,
      'centro',
      'vertical',
    );
    return this.sanitizer.bypassSecurityTrustHtml(texto);
  });

  protected readonly descripcion = computed(() => {
    const c = this.mostrada()?.contenido;
    return c ? `Flyer: ${c.titular} ${c.titularAcento ?? ''}`.trim() : 'Flyer';
  });

  constructor() {
    void this.cargar();
  }

  protected nombreAngulo(m: VersionFlyer): string {
    return nombreDeAngulo(m.angulo);
  }

  protected async generar(): Promise<void> {
    if (this.generando()) {
      return;
    }
    this.generando.set(true);
    this.aviso.set(null);
    try {
      const v = await this.flyer.generar(this.campanaId, this.angulo(), nuevaPeticion());
      this.mostrada.set(v);
      await this.recargar();
    } catch (e) {
      this.aviso.set(avisoDeError(e, 'generar'));
    } finally {
      this.generando.set(false);
    }
  }

  protected async ponerEnUso(): Promise<void> {
    const m = this.mostrada();
    if (!m?.id || this.ocupado()) {
      return;
    }
    this.ocupado.set(true);
    this.aviso.set(null);
    try {
      const vista = await this.flyer.ponerEnUso(this.campanaId, m.id);
      this.vista.set(vista);
      this.mostrada.set(vista.versionEnUso ?? m);
    } catch (e) {
      this.aviso.set(avisoDeError(e, 'poner en uso la versión'));
      // Un 409 puede traer hallazgos nuevos de la revisión con los días de hoy.
      this.mostrada.set(await this.flyer.version(this.campanaId, m.id).catch(() => m));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async trasDescartar(v: VersionFlyer): Promise<void> {
    this.mostrada.set(v);
    // La v1 puede haber entrado en uso al quedar libre (FR-013).
    await this.recargar();
  }

  private async recargar(): Promise<void> {
    this.vista.set(await this.flyer.ver(this.campanaId));
  }

  private async cargar(): Promise<void> {
    try {
      const [vista, campana] = await Promise.all([
        this.flyer.ver(this.campanaId),
        this.campanas.campana(this.campanaId).catch(() => null),
      ]);
      this.vista.set(vista);
      this.mostrada.set(vista.versionEnUso ?? null);
      this.campana.set(campana);
    } catch (e) {
      this.error.set(
        e instanceof HttpErrorResponse && e.status === 404
          ? 'Esta campaña no existe.'
          : 'No se pudo cargar el flyer. Vuelve a intentarlo.',
      );
    } finally {
      this.cargando.set(false);
    }
  }
}
