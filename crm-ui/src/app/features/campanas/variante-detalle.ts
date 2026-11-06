import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  Campana,
  CampanasApi,
  VarianteDetalle,
  errorDeArchivo,
  errorDeCodigo,
  errorDeSubida,
  estadoDerivado,
  guiaDe,
  SeccionVariante,
  sinCodigoDelCrm,
  tamanoLegible,
  tonoDeEtiqueta,
} from '../../core/campanas/campanas-api';
import { EventoAdminResumen, GestionEventos, errorLegible } from '../../core/eventos/gestion-eventos';
import { Aprobar } from './aprobar';
import { EnlaceWhatsApp } from './enlace-whatsapp';
import { Hallazgos } from './hallazgos';
import { RutaUrl } from './ruta-url';
import { VistaPrevia } from './vista-previa';
import { GuiaVariante } from './guia-variante';
import { MedicionLanding } from './medicion-landing';
import { PaginaFinal } from './pagina-final';
import { fechaDeCampana, lugarDeCampana } from './campanas-evento';

/** Fechas, lugar y entrada de la campaña, en una línea: los datos fijos de todas sus landings. */
export function datosFijosDeCampana(c: Campana): string {
  const fechas = [...(c.dias ?? [])].sort((a, b) => a.fecha.localeCompare(b.fecha)).map(fechaDeCampana);
  const lugar = lugarDeCampana(c.dias ?? []);
  const entrada = c.acceso === 'PAGO' ? `De pago${c.precio != null ? ` · S/ ${c.precio}` : ''}` : 'Gratis';
  return [fechas.join(', ') || 'sin fechas todavía', lugar ?? 'sin lugar todavía', entrada].join(' · ');
}

/**
 * `/variantes/:id`: una landing de una campaña, de principio a fin.
 *
 * Subir el HTML (arrastrando o eligiendo el archivo, o pegando el código del bloque de Systeme.io) → verlo en escritorio y móvil → la revisión
 * contra el evento → confirmar los días y aprobar → la medición en Meta y en el CRM (specs/025) → compartir: su
 * «Ruta URL», el enlace de WhatsApp de la variante y, al final, la página final para Systeme.io (una landing subida;
 * un sitio del generador se publica al aprobar). Debajo, el historial de versiones y duplicar o archivar.
 */
@Component({
  selector: 'app-variante-detalle',
  imports: [RouterLink, DatePipe, VistaPrevia, Hallazgos, Aprobar, EnlaceWhatsApp, GuiaVariante, MedicionLanding, RutaUrl, PaginaFinal],
  template: `
    @if (cargando()) {
      <p class="card vacio">Cargando la landing…</p>
    } @else if (errorCarga()) {
      <p class="card vacio error">{{ errorCarga() }}</p>
    } @else if (variante(); as v) {
      <header class="page-head">
        @if (campana(); as c) {
          <a class="volver" [routerLink]="['/eventos', c.eventoId, 'campanas']" aria-label="Volver a las campañas">‹</a>
        }
        <div class="titulo">
          <h1>{{ v.nombre }}</h1>
          <p class="muted">{{ campana()?.nombre ?? 'Campaña' }} · código <code>{{ v.codigo }}</code></p>
        </div>
        <span class="estado" [attr.data-tono]="tono()">{{ etiqueta() }}</span>
      </header>
      @if (v.estado === 'ARCHIVADA') {
        <p class="caja aviso">Landing archivada. Si su página sigue publicada en algún sitio, los registros entran igual y
          se marcan como de una landing archivada.</p>
      }

      @if (guia(); as g) { <app-guia-variante [guia]="g" (ir)="irA($event)" /> }

      <!-- Paso 1 · Subir -->
      <section class="card seccion" id="paso-subir" aria-labelledby="t-subir">
        <p class="paso-num">Paso 1</p>
        <h2 id="t-subir">{{ v.versionVigente ? 'Subir una versión nueva (si diseño te mandó cambios)' : 'Sube la página de la landing' }}</h2>
        <p class="generador">
          <a class="boton-enlace" routerLink="/landings" [queryParams]="{ crm_variante: v.id }">Crear con el generador de landings (IA)</a>
          <span class="muted">Diseña la landing con las fechas de esta campaña y la sube aquí sola. O sube una página hecha afuera:</span>
        </p>
        <label class="zona" [class.encima]="encima()" (dragover)="$event.preventDefault(); encima.set(true)"
               (dragleave)="encima.set(false)" (drop)="soltar($event)">
          <input type="file" accept=".html,.htm,text/html" (change)="elegir($event)" [disabled]="subiendo()" />
          <strong>{{ subiendo() ? 'Subiendo…' : 'Arrastra aquí el archivo de la página que entregó diseño' }}</strong>
          <span class="muted">o toca para elegirlo · máximo 5 MB</span>
        </label>
        @if (pegando()) {
          <div class="pegar">
            <label class="campo">
              <span class="etiqueta">Código de la página</span>
              <textarea #codigo rows="8" wrap="off" spellcheck="false" autocomplete="off" [disabled]="subiendo()"
                        placeholder="Pega aquí todo el código: los &lt;style&gt;, el &lt;div&gt; y los &lt;script&gt;"
                        (input)="hayCodigo.set(!!codigo.value.trim())"></textarea>
            </label>
            <p class="ayuda">En Systeme.io, abre el bloque de código de la página, selecciona todo (Ctrl+A), cópialo
              y pégalo aquí. No copies el «Ver código fuente» de la página publicada: trae todo lo de Systeme.io.</p>
            <span class="acciones">
              <button type="button" class="primary" (click)="subirCodigo(codigo)" [disabled]="!hayCodigo() || subiendo()">
                {{ subiendo() ? 'Subiendo…' : 'Subir el código' }}</button>
              <button type="button" class="enlace" (click)="cerrarPegar()" [disabled]="subiendo()">Cancelar</button>
            </span>
          </div>
        } @else {
          <button type="button" class="enlace pegar-abrir" (click)="pegando.set(true)" [disabled]="subiendo()">
            ¿Lo tienes en Systeme.io? Pega el código</button>
        }
        <p class="mensaje" aria-live="polite">@if (avisoSubida(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
      </section>

      @if (versionVista(); as n) {
        <section class="card seccion" aria-labelledby="t-previa">
          <p class="paso-num">Así se verá</p>
          <h2 id="t-previa">Vista previa en computadora y celular</h2>
          @if (campana(); as c) {
            <!-- Las fechas, el lugar y el precio son datos de la campaña (specs/011, FR-021): la IA no los
                 escribe y aquí no se cambian. -->
            <p class="caja datos-fijos">
              <strong>Datos de la campaña:</strong> {{ datosFijos(c) }}.
              <a [routerLink]="['/eventos', c.eventoId, 'campanas']">Se cambian en la campaña</a>
            </p>
          }
          <app-vista-previa [varianteId]="v.id" [version]="n" />
        </section>

        <section class="card seccion" id="paso-revision">
          <p class="paso-num">Paso 2</p>
          <app-hallazgos [varianteId]="v.id" [revision]="v.revision" (cambio)="recargar()" />
        </section>

        <section class="card seccion" id="paso-aprobar">
          <p class="paso-num">Paso 3</p>
          <app-aprobar [variante]="v" [diaCampana]="campana()?.diaEventoId ?? null" [evento]="eventoDeCampana()"
                       (cambio)="recargar()" />
        </section>
      }

      @if (v.medicion) {
        <!-- specs/025: entre el Paso 3 y el Paso 4; la guía de 4 pasos no cambia. -->
        <section class="card seccion" id="paso-medicion" aria-labelledby="t-medir">
          <app-medicion-landing [variante]="v" (guardada)="variante.set($event)" />
        </section>
      }

      <section class="card seccion" id="paso-compartir">
        <p class="paso-num">Paso 4 · {{ conPaginaFinal() ? 'Compartir y copiar la página final' : 'Compartir' }}</p>
        <app-ruta-url [variante]="v" (guardada)="variante.set($event)" />
        <app-enlace-whatsapp [codigo]="v.codigo" [nombre]="nombreParaSaludo()" [saludoGuardado]="v.saludoWa"
                             titulo="Enlace de WhatsApp de esta landing" (guardar)="guardarSaludo($event)" />
        @if (conPaginaFinal()) {
          <!-- Lo último del recorrido: se copia cuando ya se aprobó y se revisó la medición. Siempre lleva la
               medición, así que guardar o cambiar las etapas y el Pixel después no pide volver a copiarla. -->
          <app-pagina-final id="pagina-final" [variante]="v" [diaCampana]="campana()?.diaEventoId ?? null"
                            [evento]="eventoDeCampana()" />
        }
      </section>

      @if (v.versiones.length) {
        <section class="card seccion" aria-labelledby="t-versiones">
          <h2 id="t-versiones">Versiones</h2>
          <ol class="versiones" reversed>
            @for (ver of versiones(); track ver.numero) {
              <li [class.vista]="ver.numero === versionVista()">
                <strong>v{{ ver.numero }}</strong>
                @if (ver.numero === v.versionVigente) { <span class="estado" data-tono="info">Vigente</span> }
                @if (ver.numero === v.versionAprobada) { <span class="estado" data-tono="ok">Aprobada</span> }
                <small class="muted">{{ ver.subidoEn | date: 'short' }} · {{ ver.subidoPor }} · {{ tamano(ver.bytes) }}</small>
                <button type="button" class="enlace" (click)="version.set(ver.numero)" [disabled]="ver.numero === versionVista()">
                  {{ ver.numero === versionVista() ? 'En la vista previa' : 'Ver' }}</button>
              </li>
            }
          </ol>
        </section>
      }

      <details class="card seccion mas">
        <summary>Renombrar, duplicar o archivar</summary>
        <form class="fila" (submit)="$event.preventDefault(); renombrar()">
          <label class="campo">
            <span class="etiqueta">Nombre</span>
            <input [value]="nombre()" (input)="nombre.set(valor($event))" maxlength="80" />
          </label>
          <button type="submit" [disabled]="!nombre().trim() || nombre().trim() === v.nombre || ocupado()">Renombrar</button>
        </form>

        @if (v.versionVigente) {
          <form class="fila" (submit)="$event.preventDefault(); duplicar()">
            <label class="campo">
              <span class="etiqueta">Duplicar en el evento</span>
              <select (change)="elegirEventoDestino(valor($event))">
                @for (e of eventos(); track e.id) { <option [value]="e.id" [selected]="e.id === eventoDestino()">{{ e.nombre }}</option> }
              </select>
            </label>
            <label class="campo">
              <span class="etiqueta">En la campaña</span>
              <select (change)="campanaDestino.set(valor($event))">
                <option value="" [selected]="!campanaDestino()">Elige…</option>
                @for (c of destinos(); track c.id) { <option [value]="c.id" [selected]="c.id === campanaDestino()">{{ c.nombre }}</option> }
              </select>
            </label>
            <label class="campo">
              <span class="etiqueta">Nombre de la copia</span>
              <input [value]="nombreCopia()" (input)="nombreCopia.set(valor($event))" maxlength="80" />
            </label>
            <button type="submit" [disabled]="!campanaDestino() || !nombreCopia().trim() || ocupado()">Duplicar</button>
          </form>
          <p class="ayuda">La copia nace con la página actual como v1 y se revisa desde cero: no hereda descartes ni días.</p>
        }

        @if (v.estado === 'ACTIVA') {
          <span class="acciones">
            @if (confirmandoArchivar()) {
              ¿Archivar «{{ v.nombre }}»?
              <button type="button" class="peligro-lleno" (click)="archivar()">Sí, archivar</button>
              <button type="button" class="enlace" (click)="confirmandoArchivar.set(false)">No</button>
            } @else {
              <button type="button" class="enlace peligro" (click)="confirmandoArchivar.set(true)">Archivar landing</button>
            }
          </span>
        }
        <p class="mensaje" aria-live="polite">@if (avisoMas(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
      </details>
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { max-width: 72rem; }
    .volver { color: var(--texto-sec); text-decoration: none; font-size: 1.5rem; line-height: 1; }
    .titulo { flex: 1 1 14rem; min-width: 0; }
    .titulo h1 { overflow-wrap: anywhere; }
    .zona {
      position: relative; display: flex; flex-direction: column; align-items: center; gap: var(--e-1);
      padding: var(--e-6) var(--e-4); border: 2px dashed var(--borde-fuerte); border-radius: var(--r-md);
      text-align: center; cursor: pointer; transition: background-color var(--t-rapido);
    }
    .zona.encima, .zona:hover { background: var(--superficie-2); border-color: var(--tinta); }
    .zona input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
    .pegar-abrir { align-self: flex-start; }
    .pegar { display: flex; flex-direction: column; gap: var(--e-2); }
    .pegar textarea { min-height: 10rem; font-family: var(--mono, monospace); font-size: 0.8125rem; }
    .versiones { margin: 0; padding-left: var(--e-5); display: flex; flex-direction: column; gap: var(--e-2); }
    .versiones li { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-1) var(--e-2); }
    .versiones li.vista strong { text-decoration: underline; }
    .mas summary { cursor: pointer; font-weight: 600; }
    .mas[open] { gap: var(--e-4); }
  `,
})
export class VarianteDetallePage {
  private readonly api = inject(CampanasApi);
  private readonly gestion = inject(GestionEventos);
  private readonly router = inject(Router);
  private id = '';

  protected readonly variante = signal<VarianteDetalle | null>(null);
  protected readonly campana = signal<Campana | null>(null);

  /** En qué paso va y qué hacer ahora (arriba de todo, ver GuiaVariante). */
  protected readonly guia = computed(() => {
    const v = this.variante();
    return v ? guiaDe(v, this.campana()?.diaEventoId ?? null) : null;
  });

  protected irA(seccion: SeccionVariante): void {
    // En el paso 4 de una landing subida, lo que falta es la página final, al final de la sección; un sitio del
    // generador ya está publicado y su link se ve al aprobar.
    const destino = seccion !== 'compartir' ? 'paso-' + seccion : this.conPaginaFinal() ? 'pagina-final' : 'paso-aprobar';
    document.getElementById(destino)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);

  /** La versión en la vista previa; `null` = la vigente. */
  protected readonly version = signal<number | null>(null);
  protected readonly versionVista = computed(() => this.version() ?? this.variante()?.versionVigente ?? null);
  protected readonly versiones = computed(() => [...(this.variante()?.versiones ?? [])].sort((a, b) => b.numero - a.numero));
  protected readonly etiqueta = computed(() => {
    const v = this.variante();
    return v ? v.etiqueta || estadoDerivado(v) : '';
  });
  protected readonly tono = computed(() => tonoDeEtiqueta(this.etiqueta()));
  protected readonly nombreParaSaludo = computed(() => this.campana()?.nombre ?? this.variante()?.nombre ?? '');

  protected readonly encima = signal(false);
  protected readonly subiendo = signal(false);
  protected readonly avisoSubida = signal<{ texto: string; malo: boolean } | null>(null);
  /** «Pega el código»: el bloque HTML tal como está en Systeme.io, sin pasar por un archivo. */
  protected readonly pegando = signal(false);
  protected readonly hayCodigo = signal(false);

  protected readonly nombre = signal('');
  protected readonly ocupado = signal(false);
  protected readonly confirmandoArchivar = signal(false);
  protected readonly avisoMas = signal<{ texto: string; malo: boolean } | null>(null);
  protected readonly eventos = signal<EventoAdminResumen[]>([]);
  /** «jue, 2 oct · 18:00–21:00 · Hotel Libertador · Gratis»: lo que la landing toma de su campaña. */
  protected datosFijos(c: Campana): string {
    return datosFijosDeCampana(c);
  }

  protected readonly eventoDeCampana = computed(() => {
    const id = this.campana()?.eventoId;
    return this.eventos().find((e) => e.id === id) ?? null;
  });
  protected readonly eventoDestino = signal('');
  protected readonly destinos = signal<Campana[]>([]);
  protected readonly campanaDestino = signal('');
  protected readonly nombreCopia = signal('');

  protected readonly tamano = tamanoLegible;

  constructor() {
    // Al duplicar se navega a otra variante con el mismo componente: se escucha el parámetro.
    inject(ActivatedRoute)
      .paramMap.pipe(takeUntilDestroyed())
      .subscribe((p) => {
        this.id = p.get('id') ?? '';
        this.cargando.set(true);
        this.errorCarga.set(null);
        this.version.set(null);
        this.avisoSubida.set(null);
        void this.cargar();
      });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  /** La versión vigente es un sitio del generador de landings (specs/010): se publica, no se descarga. */
  protected readonly esSitio = computed(() => {
    const v = this.variante();
    return !!v?.versiones.find(x => x.numero === v.versionVigente)?.sitio;
  });

  /**
   * La página final se copia en el Paso 4: una landing subida (la vigente o la aprobada no es un sitio del
   * generador). Un sitio del generador se publica al aprobar y no se descarga.
   */
  protected readonly conPaginaFinal = computed(() => {
    const v = this.variante();
    if (!v?.versionVigente) return false;
    const aprobada = v.versiones.find((x) => x.numero === v.versionAprobada);
    return aprobada ? !aprobada.sitio : !this.esSitio();
  });

  // ------------------------------------------------------------------ subir

  protected elegir(e: Event): void {
    const input = e.target as HTMLInputElement;
    const archivo = input.files?.[0];
    input.value = '';
    if (archivo) void this.subir(archivo);
  }

  protected soltar(e: DragEvent): void {
    e.preventDefault();
    this.encima.set(false);
    const archivo = e.dataTransfer?.files?.[0];
    if (archivo) void this.subir(archivo);
  }

  /** El código pegado se sube igual que un archivo: la vista previa, la revisión y la medición no notan la diferencia. */
  protected async subirCodigo(area: HTMLTextAreaElement): Promise<void> {
    const v = this.variante();
    if (!v || this.subiendo()) return;
    const error = errorDeCodigo(area.value);
    if (error) return this.avisoSubida.set({ texto: error, malo: true });
    const subida = await this.subir(new File([area.value], `${v.codigo}-pegado.html`, { type: 'text/html' }));
    if (subida) {
      area.value = '';
      this.cerrarPegar();
    }
  }

  protected cerrarPegar(): void {
    this.pegando.set(false);
    this.hayCodigo.set(false);
  }

  /** `true` si se subió (o ya era la vigente). */
  protected async subir(archivo: File): Promise<boolean> {
    const v = this.variante();
    if (!v || this.subiendo()) return false;
    const error = errorDeArchivo(archivo);
    if (error) {
      this.avisoSubida.set({ texto: error, malo: true });
      return false;
    }

    this.subiendo.set(true);
    this.avisoSubida.set(null);
    try {
      // La página final del CRM (lo que quedó en Systeme.io) vuelve sin el registro ni la medición del CRM.
      const { html, quitado } = sinCodigoDelCrm(await archivo.text());
      const r = await this.api.subirVersion(v.id, quitado ? new File([html], archivo.name, { type: 'text/html' }) : archivo);
      await this.recargar();
      this.version.set(null);
      const n = this.variante()?.versionVigente;
      const nota = quitado
        ? ' Traía el registro y la medición del CRM: se quitaron, y la página final los vuelve a poner.'
        : '';
      this.avisoSubida.set(
        r.sinCambios
          ? { texto: 'Esa página ya es la vigente: no se creó otra versión.' + nota, malo: false }
          : { texto: `Subida la v${n}. La revisión empieza sola.` + nota, malo: false },
      );
      return true;
    } catch (e) {
      this.avisoSubida.set({ texto: errorDeSubida(e) ?? errorLegible(e, 'No se pudo subir el HTML.'), malo: true });
      return false;
    } finally {
      this.subiendo.set(false);
    }
  }

  // ------------------------------------------------------------------ más

  protected async guardarSaludo(saludoWa: string | null): Promise<void> {
    const v = this.variante();
    if (!v) return;
    await this.hacer(async () => {
      await this.api.editarVariante(v.id, { saludoWa });
      this.variante.set({ ...v, saludoWa });
      return 'Saludo guardado.';
    }, 'No se pudo guardar el saludo.');
  }

  protected async renombrar(): Promise<void> {
    const v = this.variante();
    const nombre = this.nombre().trim();
    if (!v || !nombre) return;
    await this.hacer(async () => {
      await this.api.editarVariante(v.id, { nombre });
      this.variante.set({ ...v, nombre });
      return 'Nombre guardado.';
    }, 'No se pudo renombrar (¿ya hay otra landing con ese nombre en la campaña?).');
  }

  protected async elegirEventoDestino(eventoId: string): Promise<void> {
    this.eventoDestino.set(eventoId);
    this.campanaDestino.set('');
    try {
      const lista = await this.api.listar(eventoId);
      if (this.eventoDestino() === eventoId) this.destinos.set(lista.filter((c) => c.estado === 'ACTIVA'));
    } catch {
      this.destinos.set([]);
    }
  }

  protected async duplicar(): Promise<void> {
    const v = this.variante();
    if (!v) return;
    await this.hacer(async () => {
      const copia = await this.api.duplicar(v.id, { campanaId: this.campanaDestino(), nombre: this.nombreCopia().trim() });
      await this.router.navigate(['/variantes', copia.id]);
      return `Copia «${copia.nombre}» creada.`;
    }, 'No se pudo duplicar (¿ya hay una landing con ese nombre en esa campaña?).');
  }

  protected async archivar(): Promise<void> {
    const v = this.variante();
    this.confirmandoArchivar.set(false);
    if (!v) return;
    await this.hacer(async () => {
      await this.api.archivarVariante(v.id);
      await this.recargar();
      return 'Landing archivada.';
    }, 'No se pudo archivar.');
  }

  /** Vuelve a pedir el detalle (tras subir, descartar, aprobar o mientras se revisa). */
  async recargar(): Promise<void> {
    try {
      this.variante.set(await this.api.variante(this.id));
    } catch (e) {
      this.avisoSubida.set({ texto: errorLegible(e, 'No se pudo actualizar la variante.'), malo: true });
    }
  }

  private async hacer(op: () => Promise<string>, respaldo: string): Promise<void> {
    this.ocupado.set(true);
    try {
      this.avisoMas.set({ texto: await op(), malo: false });
    } catch (e) {
      this.avisoMas.set({ texto: errorLegible(e, respaldo), malo: true });
    } finally {
      this.ocupado.set(false);
    }
  }

  private async cargar(): Promise<void> {
    try {
      const v = await this.api.variante(this.id);
      this.variante.set(v);
      this.nombre.set(v.nombre);
      this.nombreCopia.set(`${v.nombre} (copia)`);
      const c = await this.api.campana(v.campanaId);
      this.campana.set(c);
      this.cargando.set(false);
      // Para duplicar: por defecto, otra campaña del mismo evento.
      this.eventoDestino.set(c.eventoId);
      const [eventos, delEvento] = await Promise.all([
        this.gestion.listar().catch(() => [] as EventoAdminResumen[]),
        this.api.listar(c.eventoId).catch(() => [] as Campana[]),
      ]);
      this.eventos.set(eventos);
      this.destinos.set(delEvento.filter((x) => x.estado === 'ACTIVA'));
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudo cargar la variante.'));
    } finally {
      this.cargando.set(false);
    }
  }
}
