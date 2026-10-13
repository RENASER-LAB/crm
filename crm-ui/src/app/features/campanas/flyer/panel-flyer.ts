import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { ActivatedRoute, RouterLink } from '@angular/router';
import type { Angulo, Contenido, FlyerVista, VersionFlyer } from '../../../core/api/models';
import { Campana, CampanasApi } from '../../../core/campanas/campanas-api';
import { AjustesFlyer } from './ajustes-flyer';
import { EXPORTAR_PNG, FORMATOS, GUARDAR_ARCHIVO, formatoDeApi, nombreDeArchivo } from './descarga';
import { EditorContenido } from './editor-contenido';
import { SinLetras } from './exportar-png';
import { FlyerService, nuevaPeticion } from './flyer.service';
import { FondoFlyer } from './fondo-flyer';
import { FotoFlyer } from './foto-flyer';
import { HallazgosFlyer } from './hallazgos-flyer';
import { HistorialFlyer } from './historial-flyer';
import { componerVersion, disenoParaPlantilla } from './para-plantilla';
import { MiniaturasFlyer } from './miniaturas-flyer';
import { ChatFlyer } from './chat-flyer';
import { programaRecortado, type FormatoFlyer } from './plantilla';
import {
  ANGULOS,
  PIEZAS,
  avisoDeError,
  avisoDeTanda,
  disenoDeAngulo,
  costoLegible,
  faltaLegible,
  nombreDeAngulo,
  nombreDeDiseno,
  type Aviso,
} from './textos-flyer';

/**
 * `/campanas/:id/flyer`: el flyer de una campaña (specs/003, T017 y T029).
 *
 * - Generar: «Generar cuatro versiones», cada una con su ángulo y su diseño (T056, T069), con un
 *   `idPeticion` por clic y el botón desactivado mientras espera. Si a la campaña le falta un dato,
 *   se dice antes de llamar a nadie. Si falta alguna de las cuatro, se avisa de cuál.
 * - Tras generar se enseña la versión nueva y si está en uso. Si no lo está, y no tiene hallazgos
 *   ni es «no sirve», un botón la pone en uso (entrevista de T029).
 * - Los avisos de 422 (falta un dato), 503 (la IA no está, con la salida de escribir a mano, T041),
 *   `sinCaso`, `titularSobra` y 409, y los hallazgos con su descarte.
 * - El costo de IA de la campaña, que nunca dice «0» si no se sabe (FR-032).
 * - Formatos y descarga (T036): vertical, cuadrado e historia, sin red y sin IA. «Descargar PNG»
 *   baja el formato visible y «Descargar los tres», los tres (entrevista de T036). Cada uno se
 *   compone primero en memoria (ahí se comprueban las letras), se registra con su `idPeticion` y
 *   solo con el 204 se guarda: nunca hay archivo sin registro ni registro de un PNG que no salió.
 * - Los avisos de datos cambiados y de campaña pasada; la foto (T035), los días y el ponente.
 * - El historial (T039): abrir cualquier versión arriba, ponerla en uso y valorarla.
 * - El editor a mano (T041): «Corregir a mano» en cada versión y «Escribir a mano» junto a «Generar»
 *   y en el aviso de cuando la IA no responde. Mientras se escribe, la vista previa sigue al texto
 *   (entrevista de T041), y generar y el historial quedan en pausa (`inert`).
 * - El fondo con IA (T044), que solo se usa sin foto: la foto siempre manda (FR-021). El fondo va
 *   centrado, porque no tiene encuadre.
 *
 * El SVG se pinta en línea y no como `<img>`: dentro de una imagen, el SVG no alcanza las fuentes
 * de la página y el titular saldría con otra letra. Es seguro porque la plantilla escapa todo el
 * texto que mete.
 */
@Component({
  selector: 'app-panel-flyer',
  imports: [
    RouterLink,
    NgTemplateOutlet,
    HallazgosFlyer,
    HistorialFlyer,
    EditorContenido,
    ChatFlyer,
    MiniaturasFlyer,
    FotoFlyer,
    FondoFlyer,
    AjustesFlyer,
  ],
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
      @if (v.datosCambiados) {
        <p class="caja aviso" role="status">
          Los datos de la campaña cambiaron desde la última descarga: el flyer que circula ya no
          coincide. Descárgalo otra vez.
        </p>
      }
      @if (v.campanaPasada) {
        <p class="caja aviso" role="status">Todos los días que anuncia el flyer ya pasaron.</p>
      }

      @if (!v.archivada) {
        <section
          class="card seccion"
          aria-labelledby="t-generar"
          [attr.inert]="editando() ? '' : null"
          [class.en-pausa]="!!editando()"
        >
          <h2 id="t-generar">Generar el flyer</h2>
          <p class="nota">Salen cuatro versiones a la vez, cada una con su ángulo y su diseño:</p>
          <ul class="angulos">
            @for (p of piezas; track p.clave) {
              <li class="angulo">
                <strong>{{ p.nombre }}</strong>
                <small class="muted">{{ p.guia }}</small>
              </li>
            }
          </ul>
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
              {{ generando() ? 'Generando… puede tardar un minuto' : 'Generar cuatro versiones' }}
            </button>
            <button type="button" (click)="escribir(null)" [disabled]="generando()">
              Escribir a mano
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
            @if (a.sinIa) {
              <span class="acciones">
                @if (faltaron(); as n) {
                  <button
                    type="button"
                    class="primary"
                    (click)="generar(true)"
                    [disabled]="generando()"
                  >
                    {{ n === 1 ? 'Reintentar la que faltó' : 'Reintentar las que faltaron' }}
                  </button>
                }
                <button
                  type="button"
                  [class.primary]="!faltaron()"
                  (click)="escribir(null)"
                  [disabled]="generando()"
                >
                  Escribir a mano
                </button>
              </span>
            }
          }
          @if (tanda()?.versiones?.length) {
            <h3 class="sub">Las de esta generación</h3>
            <app-miniaturas-flyer
              [vista]="v"
              [versiones]="tanda()!.versiones"
              [foto]="foto()"
              [fondo]="fondo()"
              [abierta]="mostrada()?.id ?? null"
              (abrir)="abrir($event)"
            />
          }
        </section>
      }

      @if (editando(); as e) {
        <section class="card seccion" aria-labelledby="t-editor">
          <h2 id="t-editor" tabindex="-1" #tituloEditor>
            {{ e.base ? 'Corregir la v' + e.base.numero : 'Escribir a mano' }}
          </h2>
          <p class="nota">
            {{
              e.base
                ? 'Se guarda como versión nueva: la v' + e.base.numero + ' no cambia.'
                : 'Se guarda como versión nueva, con las mismas comprobaciones que el texto de la IA.'
            }}
          </p>
          <div class="edicion">
            <app-editor-contenido
              [campanaId]="campanaId"
              [base]="e.base"
              (cambio)="borrador.set($event)"
              (anguloElegido)="anguloEditor.set($event)"
              (guardada)="trasEscribir($event)"
              (cancelado)="cerrarEditor()"
            />
            <div class="previa">
              <ng-container *ngTemplateOutlet="previa" />
            </div>
          </div>
        </section>
      } @else if (mostrada(); as m) {
        <section class="card seccion" aria-labelledby="t-version">
          <div class="cabecera">
            <h2 id="t-version" tabindex="-1" #tituloVersion>
              v{{ m.numero }} · {{ nombreAngulo(m) }}
            </h2>
            <span class="estado" [attr.data-tono]="enUso() ? 'ok' : null">{{
              enUso() ? 'En uso' : 'No está en uso'
            }}</span>
            @if (!v.archivada) {
              <span class="acciones">
                @if (puedePonerEnUso()) {
                  <button type="button" (click)="ponerEnUso()" [disabled]="ocupado()">
                    {{ ocupado() ? 'Poniendo en uso…' : 'Poner en uso' }}
                  </button>
                }
                <button type="button" (click)="escribir(m)">Corregir a mano</button>
              </span>
            }
          </div>
          @if (avisoVersion(); as a) {
            <p
              class="caja"
              [class.ok]="a.tono === 'ok'"
              [class.aviso]="a.tono === 'aviso'"
              role="status"
            >
              {{ a.texto }}
            </p>
          }
          @if (m.veredicto === 'NO_SIRVE') {
            <p class="caja aviso">
              Marcada «no sirve»: no se puede poner en uso.{{
                m.motivoValoracion ? ' Motivo: ' + m.motivoValoracion : ''
              }}
            </p>
          }
          @if (m.sinCaso) {
            <p class="caja aviso">
              «El caso» no encontró un caso verificable en la información del evento: el texto va
              por el mecanismo, sin testimonios.
            </p>
          }
          @if (programaLargo()) {
            <p class="caja aviso" role="status">
              El nombre del evento es largo para el diseño {{ nombreDisenoMostrado() }} y sale
              cortado con «…». Puedes acortarlo en el evento; el flyer se descarga igual.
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
          <ng-container *ngTemplateOutlet="previa" />
          <span class="acciones">
            <button
              type="button"
              class="primary"
              (click)="descargar([formato()])"
              [disabled]="!!bloqueoDescarga() || descargando()"
            >
              {{ descargando() ? 'Descargando…' : 'Descargar PNG' }}
            </button>
            <button
              type="button"
              (click)="descargar(todos)"
              [disabled]="!!bloqueoDescarga() || descargando()"
            >
              Descargar los tres
            </button>
          </span>
          @if (bloqueoDescarga(); as b) {
            <p class="nota">{{ b }}</p>
          }
          @if (avisoDescarga(); as a) {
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
        <!-- El chat bajo la versión abierta (T066): el cambio nace sobre lo que se ve. -->
        <app-chat-flyer
          [campanaId]="campanaId"
          [version]="m"
          [archivada]="!!v.archivada"
          (cambio)="trasChat($event)"
          (abrir)="abrir($event)"
          (corregirAMano)="escribir(m)"
        />
      } @else if ((v.versiones?.length ?? 0) > 0) {
        <p class="card vacio">
          Ninguna versión está en uso: abre una del historial para verla o ponerla en uso.
        </p>
      } @else {
        <p class="card vacio">Todavía no hay versiones.</p>
      }

      @if (v.versiones?.length) {
        <section
          class="card seccion"
          aria-labelledby="t-historial"
          [attr.inert]="editando() ? '' : null"
          [class.en-pausa]="!!editando()"
        >
          <h2 id="t-historial">Historial</h2>
          @if (avisoAbrir(); as a) {
            <p class="caja mal" role="alert">{{ a.texto }}</p>
          }
          <app-historial-flyer
            [campanaId]="campanaId"
            [versiones]="v.versiones ?? []"
            [abierta]="mostrada()?.id ?? null"
            [archivada]="!!v.archivada"
            (abrir)="abrir($event)"
            (valorada)="trasValorar($event)"
            (enUso)="trasPonerEnUso($event)"
            (rechazada)="trasRechazo($event)"
          />
        </section>
      }

      <section class="card seccion" aria-labelledby="t-ajustes">
        <h2 id="t-ajustes">Foto, fondo, días y ponente</h2>
        <app-foto-flyer
          [campanaId]="campanaId"
          [foto]="v.foto ?? null"
          [archivada]="!!v.archivada"
          (cambio)="vista.set($event)"
          (imagen)="foto.set($event)"
        />
        <app-fondo-flyer
          [campanaId]="campanaId"
          [fondo]="v.fondo ?? null"
          [hayFoto]="!!v.foto"
          [disponible]="!!v.fondosDisponibles"
          [archivada]="!!v.archivada"
          [descripcion]="mostrada()?.fotoIdeal ?? null"
          (cambio)="vista.set($event)"
          (imagen)="fondo.set($event)"
        />
        <app-ajustes-flyer
          [campanaId]="campanaId"
          [vista]="v"
          [archivada]="!!v.archivada"
          (cambio)="trasAjustes($event)"
        />
      </section>

      <p class="nota costo">{{ costo() }}</p>
    }

    <ng-template #previa>
      <div class="formatos" role="group" aria-label="Formato">
        @for (fmt of formatos; track fmt.id) {
          <button
            type="button"
            [attr.aria-pressed]="formato() === fmt.id"
            [class.elegido]="formato() === fmt.id"
            (click)="formato.set(fmt.id)"
          >
            {{ fmt.nombre }} <small class="muted">{{ fmt.medidas }}</small>
          </button>
        }
      </div>
      @if (svg(); as s) {
        <div
          class="lienzo"
          [attr.data-formato]="formato()"
          role="img"
          [attr.aria-label]="descripcion()"
          [innerHTML]="s"
        ></div>
      }
    </ng-template>
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      max-width: 72rem;
    }
    /* Un área de 44 × 44 px: el «‹» solo medía 24 de alto (40+, T046). */
    .volver {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: 2.75rem;
      min-height: 2.75rem;
      border-radius: var(--r-sm);
      color: var(--texto-sec);
      text-decoration: none;
      font-size: 1.5rem;
      line-height: 1;
    }
    .titulo {
      flex: 1 1 14rem;
      min-width: 0;
    }
    .sub {
      margin: var(--e-4) 0 0;
      font-size: 1.0625rem;
    }
    .angulos {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(13rem, 1fr));
      gap: var(--e-2);
    }
    .angulo {
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
      padding: var(--e-3);
      border: 1px solid var(--borde);
      border-radius: var(--r-sm);
    }
    .lienzo {
      max-width: 420px;
    }
    .lienzo[data-formato='historia'] {
      max-width: 320px;
    }
    .formatos {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2);
    }
    .formatos button {
      min-height: 44px;
    }
    .formatos button.elegido {
      border-color: var(--tinta);
      font-weight: 650;
    }
    .en-pausa {
      opacity: 0.55;
    }
    .edicion {
      display: grid;
      gap: var(--e-4);
    }
    .previa {
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
    }
    @media (min-width: 64rem) {
      .edicion {
        grid-template-columns: minmax(0, 1fr) minmax(0, 26rem);
        align-items: start;
      }
      .previa {
        position: sticky;
        top: var(--e-4);
      }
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
  private readonly exportar = inject(EXPORTAR_PNG);
  private readonly guardar = inject(GUARDAR_ARCHIVO);
  private readonly injector = inject(Injector);
  private readonly tituloVersion = viewChild<ElementRef<HTMLElement>>('tituloVersion');
  private readonly tituloEditor = viewChild<ElementRef<HTMLElement>>('tituloEditor');
  protected readonly campanaId = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';

  /** Lo que sale al generar, en el orden del servidor (T056, T069). */
  protected readonly piezas = PIEZAS.map((p) => {
    const angulo = ANGULOS.find((a) => a.id === p.angulo)!;
    return {
      clave: p.diseno,
      nombre: `${angulo.nombre} · ${nombreDeDiseno(p.diseno)}`,
      guia: angulo.guia,
    };
  });
  protected readonly formatos = FORMATOS;
  protected readonly todos: FormatoFlyer[] = FORMATOS.map((f) => f.id);
  protected readonly formato = signal<FormatoFlyer>('vertical');
  /** La foto en `data:`, de `app-foto-flyer`. */
  protected readonly foto = signal<string | null>(null);
  /** El fondo en `data:`, de `app-fondo-flyer`; solo se usa sin foto. */
  protected readonly fondo = signal<string | null>(null);
  protected readonly descargando = signal(false);
  protected readonly avisoDescarga = signal<Aviso | null>(null);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly vista = signal<FlyerVista | null>(null);
  protected readonly campana = signal<Campana | null>(null);
  /** La versión que se enseña: la recién generada o, si no, la que está en uso. */
  protected readonly mostrada = signal<VersionFlyer | null>(null);
  protected readonly generando = signal(false);
  /**
   * La última generación de esta visita (T060): su `idPeticion`, para reintentar solo lo que faltó, y
   * sus versiones, para las miniaturas. No sobrevive a recargar la página: para eso está el historial.
   */
  protected readonly tanda = signal<{
    idPeticion: string;
    versiones: VersionFlyer[];
    faltaron: number;
  } | null>(null);
  /** Cuántas faltaron en la última generación; 0 si ninguna. */
  protected readonly faltaron = computed(() => this.tanda()?.faltaron ?? 0);
  /** El ángulo del editor: escrita desde cero, la versión va en el diseño de su ángulo. */
  protected readonly anguloEditor = signal<Angulo>('ESPEJO');
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);
  protected readonly avisoAbrir = signal<Aviso | null>(null);
  /** Lo que pasó con la versión en uso al guardar una corrección. */
  protected readonly avisoVersion = signal<Aviso | null>(null);
  /** Abierto el editor: con la versión que se corrige, o sin ella para escribir desde cero. */
  protected readonly editando = signal<{ base: VersionFlyer | null } | null>(null);
  /** El texto del editor, para la vista previa en vivo. */
  protected readonly borrador = signal<Contenido | null>(null);
  /** Lo que enseña la vista previa: lo que se escribe o la versión abierta. */
  private readonly contenidoVisible = computed(() =>
    this.editando() ? this.borrador() : (this.mostrada()?.contenido ?? null),
  );
  /**
   * El diseño de lo que se ve: el de la versión abierta; mientras se edita, el de la base o, si se
   * escribe desde cero, el de su ángulo, como lo guardará el servidor (T060).
   */
  private readonly disenoVisible = computed(() => {
    const e = this.editando();
    if (!e) {
      return this.mostrada()?.diseno;
    }
    return e.base ? e.base.diseno : disenoDeAngulo(this.anguloEditor());
  });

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

  /** Por qué no se puede descargar la versión que se ve, o null. */
  protected readonly bloqueoDescarga = computed(() => {
    const m = this.mostrada();
    if (!m) {
      return null;
    }
    if (m.bloqueada) {
      return 'Con hallazgos abiertos no se descarga: corrígela o descártalos con un motivo.';
    }
    if (this.vista()?.diasNoCaben) {
      return 'Los días anunciados no caben en el flyer: limítalos abajo para poder descargar.';
    }
    return null;
  });

  /** Si el nombre del programa sale cortado en el diseño de la versión que se ve (R14). */
  protected readonly programaLargo = computed(() => {
    const v = this.vista();
    const m = this.mostrada();
    return (
      !!v &&
      !!m &&
      programaRecortado(v.programa, disenoParaPlantilla(m.diseno), !!(v.foto || v.fondo))
    );
  });

  protected readonly nombreDisenoMostrado = computed(() => nombreDeDiseno(this.mostrada()?.diseno));

  /** La versión mostrada, en el formato elegido y con la foto; null si no hay ninguna. */
  protected readonly svg = computed<SafeHtml | null>(() => {
    const texto = this.componer(this.formato());
    return texto ? this.sanitizer.bypassSecurityTrustHtml(texto) : null;
  });

  protected readonly descripcion = computed(() => {
    const c = this.contenidoVisible();
    return c ? `Flyer: ${c.titular} ${c.titularAcento ?? ''}`.trim() : 'Flyer';
  });

  constructor() {
    void this.cargar();
  }

  protected nombreAngulo(m: VersionFlyer): string {
    return nombreDeAngulo(m.angulo);
  }

  /**
   * Generar las cuatro (T056) o, con `reintentar`, repetir la última petición con el mismo
   * `idPeticion`: el servidor devuelve las que ya existen y solo vuelve a llamar por las que faltaron
   * (R15, R18).
   */
  protected async generar(reintentar = false): Promise<void> {
    if (this.generando()) {
      return;
    }
    const antes = this.tanda();
    const idPeticion = reintentar && antes ? antes.idPeticion : nuevaPeticion();
    this.generando.set(true);
    this.aviso.set(null);
    try {
      const g = await this.flyer.generar(this.campanaId, idPeticion);
      this.avisoVersion.set(null);
      await this.recargar();
      const todas = g.versiones ?? [];
      this.tanda.set({ idPeticion, versiones: todas, faltaron: g.fallidas?.length ?? 0 });
      // Se abre la que quedó en uso, si es una de las nuevas; si no, la primera nueva.
      const yaEstaban = new Set(
        (antes?.idPeticion === idPeticion ? antes.versiones : []).map((v) => v.id),
      );
      const nuevas = todas.filter((v) => !yaEstaban.has(v.id));
      const enUso = this.vista()?.versionEnUso?.id;
      this.mostrada.set(nuevas.find((v) => v.id === enUso) ?? nuevas[0] ?? this.mostrada());
      this.aviso.set(avisoDeTanda(g));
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

  /**
   * Cada formato: compone el PNG en memoria (las letras se comprueban ahí), registra la descarga con
   * su `idPeticion` y solo con el 204 guarda el archivo. Ante un 409 recarga la versión y el flyer:
   * puede haber hallazgos nuevos de la revisión con los días de hoy, o días que no caben.
   */
  protected async descargar(formatos: FormatoFlyer[]): Promise<void> {
    const m = this.mostrada();
    if (!m?.id || this.descargando() || this.bloqueoDescarga()) {
      return;
    }
    this.descargando.set(true);
    this.avisoDescarga.set(null);
    try {
      for (const f of formatos) {
        const texto = this.componer(f, m.contenido ?? null);
        if (!texto) {
          return;
        }
        const png = await this.exportar(texto);
        await this.flyer.registrarDescarga(this.campanaId, m.id, formatoDeApi(f), nuevaPeticion());
        this.guardar(png, nombreDeArchivo(this.campana()?.nombre, m.numero, f));
      }
      await this.recargar();
    } catch (e) {
      if (e instanceof SinLetras) {
        this.avisoDescarga.set({ tono: 'aviso', texto: e.message });
      } else {
        this.avisoDescarga.set(avisoDeError(e, 'descargar el flyer'));
        if (e instanceof HttpErrorResponse && e.status === 409) {
          await this.recargar();
          this.mostrada.set(await this.flyer.version(this.campanaId, m.id).catch(() => m));
        }
      }
    } finally {
      this.descargando.set(false);
    }
  }

  protected async trasAjustes(v: FlyerVista): Promise<void> {
    this.vista.set(v);
    // Con los días cambiados, las versiones se revisaron de nuevo: la que se ve puede tener hallazgos.
    const m = this.mostrada();
    if (m?.id) {
      this.mostrada.set(await this.flyer.version(this.campanaId, m.id).catch(() => m));
    }
  }

  /** Abre arriba una versión del historial y lleva el foco a su título (SC-007: sin IA). */
  protected async abrir(id: string): Promise<void> {
    this.avisoAbrir.set(null);
    try {
      this.mostrar(await this.flyer.version(this.campanaId, id));
    } catch (e) {
      this.avisoAbrir.set(avisoDeError(e, 'abrir la versión'));
    }
  }

  protected async trasValorar(v: VersionFlyer): Promise<void> {
    if (v.id === this.mostrada()?.id) {
      this.mostrada.set(v);
    }
    // «No sirve» en la versión en uso la saca de uso.
    await this.recargar();
  }

  protected trasPonerEnUso(vista: FlyerVista): void {
    this.vista.set(vista);
    if (vista.versionEnUso) {
      this.mostrar(vista.versionEnUso);
    }
  }

  /** Un 409 al poner en uso: la revisión pudo dejar hallazgos nuevos, que se ven al abrirla. */
  protected async trasRechazo(id: string): Promise<void> {
    await this.recargar();
    await this.abrir(id);
  }

  /** Abre el editor: para corregir `base`, o vacío para escribir desde cero (FR-015, FR-016). */
  protected escribir(base: VersionFlyer | null): void {
    this.aviso.set(null);
    this.avisoVersion.set(null);
    this.borrador.set(null);
    this.editando.set({ base });
    afterNextRender(() => this.tituloEditor()?.nativeElement.focus(), { injector: this.injector });
  }

  protected cerrarEditor(): void {
    this.editando.set(null);
    this.borrador.set(null);
    afterNextRender(() => this.tituloVersion()?.nativeElement.focus(), { injector: this.injector });
  }

  /**
   * La versión nueva se enseña arriba. Si se corrigió la que estaba en uso, se dice si la corrección
   * la reemplazó o si la anterior sigue en uso porque la nueva salió con hallazgos (T040).
   */
  protected async trasEscribir(v: VersionFlyer): Promise<void> {
    const base = this.editando()?.base ?? null;
    const baseEnUso = !!base?.id && base.id === this.vista()?.versionEnUso?.id;
    this.editando.set(null);
    this.borrador.set(null);
    this.mostrar(v);
    await this.recargar();
    if (this.vista()?.versionEnUso?.id === v.id) {
      this.avisoVersion.set({
        tono: 'ok',
        texto: baseEnUso
          ? `La corrección pasó a estar en uso en lugar de la v${base!.numero}.`
          : `La v${v.numero} está en uso.`,
      });
    } else if (baseEnUso) {
      this.avisoVersion.set({
        tono: 'aviso',
        texto: `La v${base!.numero} sigue en uso hasta que la v${v.numero} quede sin hallazgos.`,
      });
    }
  }

  /**
   * Nació una versión desde el chat (T066): se abre y se recarga el flyer. Si reemplazó a la que
   * estaba en uso, se dice (FR-040).
   */
  protected async trasChat(e: { version: VersionFlyer; enUso: boolean }): Promise<void> {
    const antes = this.vista()?.versionEnUso?.numero;
    this.mostrar(e.version);
    await this.recargar();
    if (e.enUso) {
      this.avisoVersion.set({
        tono: 'ok',
        texto: antes
          ? `La v${e.version.numero} pasó a estar en uso en lugar de la v${antes}.`
          : `La v${e.version.numero} está en uso.`,
      });
    }
  }

  protected async trasDescartar(v: VersionFlyer): Promise<void> {
    this.mostrada.set(v);
    // La v1 puede haber entrado en uso al quedar libre (FR-013).
    await this.recargar();
  }

  private componer(
    formato: FormatoFlyer,
    contenido: Contenido | null = this.contenidoVisible(),
  ): string | null {
    const v = this.vista();
    if (!v || !contenido) {
      return null;
    }
    return componerVersion(
      v,
      contenido,
      { foto: this.foto(), fondo: this.fondo() },
      formato,
      this.disenoVisible(),
    );
  }

  private mostrar(v: VersionFlyer): void {
    this.avisoVersion.set(null);
    this.mostrada.set(v);
    afterNextRender(() => this.tituloVersion()?.nativeElement.focus(), {
      injector: this.injector,
    });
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
