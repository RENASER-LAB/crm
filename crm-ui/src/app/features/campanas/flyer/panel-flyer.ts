import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { ActivatedRoute, RouterLink } from '@angular/router';
import type { FlyerVista } from '../../../core/api/models';
import { Campana, CampanasApi } from '../../../core/campanas/campanas-api';
import { FlyerService } from './flyer.service';
import { contenidoParaPlantilla, marcaParaPlantilla } from './para-plantilla';
import { armarFlyer } from './plantilla';

/**
 * `/campanas/:id/flyer`: el flyer de una campaña (specs/003, T017). Por ahora compone la versión en
 * uso en vertical con la plantilla de UHGO y las filas de datos del servidor. Generar, la foto, los
 * formatos, la descarga y el historial llegan con T029, T035, T036 y T039.
 *
 * El SVG se pinta en línea y no como `<img>`: dentro de una imagen, el SVG no alcanza las fuentes
 * de la página y el titular saldría con otra letra. Es seguro porque la plantilla escapa todo el
 * texto que mete.
 */
@Component({
  selector: 'app-panel-flyer',
  imports: [RouterLink],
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

      @if (svg(); as s) {
        <section class="card seccion" aria-labelledby="t-en-uso">
          <h2 id="t-en-uso">Versión en uso · v{{ v.versionEnUso?.numero }}</h2>
          <div class="lienzo" role="img" [attr.aria-label]="descripcion()" [innerHTML]="s"></div>
        </section>
      } @else if ((v.versiones?.length ?? 0) > 0) {
        <p class="card vacio">Ninguna versión está en uso.</p>
      } @else {
        <p class="card vacio">Todavía no hay versiones.</p>
      }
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
  private readonly campanaId = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';

  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly vista = signal<FlyerVista | null>(null);
  protected readonly campana = signal<Campana | null>(null);

  /** La versión en uso, compuesta en vertical; null si no hay ninguna en uso. */
  protected readonly svg = computed<SafeHtml | null>(() => {
    const v = this.vista();
    const enUso = v?.versionEnUso;
    if (!v || !enUso?.contenido) {
      return null;
    }
    const texto = armarFlyer(
      contenidoParaPlantilla(enUso.contenido, v.datos),
      marcaParaPlantilla(v),
      null,
      'centro',
      'vertical',
    );
    return this.sanitizer.bypassSecurityTrustHtml(texto);
  });

  protected readonly descripcion = computed(() => {
    const c = this.vista()?.versionEnUso?.contenido;
    return c ? `Flyer: ${c.titular} ${c.titularAcento ?? ''}`.trim() : 'Flyer';
  });

  constructor() {
    void this.cargar();
  }

  private async cargar(): Promise<void> {
    try {
      const [vista, campana] = await Promise.all([
        this.flyer.ver(this.campanaId),
        this.campanas.campana(this.campanaId).catch(() => null),
      ]);
      this.vista.set(vista);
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
