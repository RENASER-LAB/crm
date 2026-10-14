import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  Campana,
  CampanaGuardar,
  CampanasApi,
  DiaCampana,
  errorDeArchivo,
  errorDeSubida,
  nombreDesdeArchivo,
  tonoDeEtiqueta,
} from '../../core/campanas/campanas-api';
import { EventoDetalle, GestionEventos, errorLegible } from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';
import { CampanaForm, FormularioCampana, cuerpoDe, diasSinCambios, formularioDe, sedesDistintas } from './campana-form';
import { EmbudoCampanaVista } from './embudo-campana';
import { EnlaceWhatsApp } from './enlace-whatsapp';

/**
 * Los errores del servidor al crear o editar una campaña, en claro. Si el servidor explica el
 * conflicto (p. ej. «esa fecha tiene inscritos»), manda su texto.
 */
export function errorDeCampana(e: unknown, respaldo: string): string {
  if (e instanceof HttpErrorResponse) {
    const detalle = (e.error as { detail?: unknown } | null)?.detail;
    if (typeof detalle === 'string' && detalle.trim()) return detalle;
    if (e.status === 409) return 'Ya hay una campaña con ese nombre en este evento.';
    if (e.status === 422) return 'Ese día no es de este evento.';
  }
  return errorLegible(e, respaldo);
}

/** «jue, 2 oct · 17:00–20:00». */
export function fechaDeCampana(d: Pick<DiaCampana, 'fecha' | 'inicio' | 'fin'>): string {
  return `${formatoDia(d.fecha)} · ${d.inicio.slice(0, 5)}–${d.fin.slice(0, 5)}`;
}

/** «Hotel Libertador · Calle Bolívar 105», o `null` si la campaña no dice dónde. */
export function lugarDeCampana(dias: readonly Pick<DiaCampana, 'sede' | 'direccion'>[]): string | null {
  const d = dias.find((x) => x.sede?.trim() || x.direccion?.trim());
  if (!d) return null;
  return [d.sede?.trim(), d.direccion?.trim()].filter(Boolean).join(' · ');
}

/**
 * `/eventos/:id/campanas`: la pestaña «Campañas» del evento.
 *
 * Un evento tiene N campañas y cada campaña, sus fechas (con horario y sede) y sus variantes: una
 * landing por anuncio. Desde aquí se crean con sus fechas, se archivan, se copia el enlace de
 * WhatsApp con su código y se ven los resultados. Cada variante abre su detalle (subir HTML, vista
 * previa, revisión y aprobación).
 */
@Component({
  selector: 'app-campanas-evento',
  imports: [RouterLink, EnlaceWhatsApp, EmbudoCampanaVista, CampanaForm],
  template: `
    <header class="page-head">
      <a class="volver" [routerLink]="['/eventos', eventoId]" aria-label="Volver al evento">‹</a>
      <div class="titulo">
        <h1>Campañas</h1>
        @if (evento(); as ev) { <p class="muted">{{ ev.nombre }}</p> }
      </div>
    </header>
    <nav class="pestanas" aria-label="Secciones del evento">
      <a [routerLink]="['/eventos', eventoId]">Evento</a>
      <a class="activa" aria-current="page">Campañas</a>
      <a [routerLink]="['/eventos', eventoId, 'tablero']">Tablero</a>
    </nav>

    @if (cargando()) {
      <p class="card vacio">Cargando campañas…</p>
    } @else if (errorCarga()) {
      <p class="card vacio error">{{ errorCarga() }}</p>
    } @else {
      @if (evento(); as ev) {
        @if (!ev.inscripcionWhatsapp) {
          <p class="caja aviso">Este evento no tiene la <strong>inscripción por WhatsApp</strong>: cuando alguien pulse
            «Inscribirme» en el bot, le llegará el enlace de registro en vez del mini formulario del chat.
            <a [routerLink]="['/eventos', ev.id]">Actívala en el evento</a>.</p>
        }
      }

      <section class="card seccion" aria-labelledby="t-nueva">
        <h2 id="t-nueva">Nueva campaña</h2>
        <p class="ayuda">Cada campaña tiene sus fechas, su horario y su sede: los recordatorios de WhatsApp los
          mencionan. Dentro, una variante por landing.</p>
        <app-campana-form #nueva textoGuardar="Crear campaña" [conHtml]="true" etiqueta="Nueva campaña" [ocupado]="ocupado()"
                          (guardar)="crear($event)" />
      </section>

      <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>

      @for (c of activas(); track c.id) {
        <section class="card seccion campana" [attr.aria-label]="c.nombre">
          @if (edicion()?.id === c.id) {
            <h2 class="sr-only">Editar «{{ c.nombre }}»</h2>
            <app-campana-form [inicial]="edicion()!.formulario" [etiqueta]="'Editar ' + c.nombre" [ocupado]="ocupado()"
                              [conCancelar]="true" [avisoSedes]="edicion()!.sedesDistintas"
                              (guardar)="guardarEdicion(c, $event)" (cancelar)="edicion.set(null)" />
          } @else {
            <div class="cabecera">
              <h2>{{ c.nombre }}</h2>
              <a class="estado ruta" [attr.data-tono]="c.rutaActiva ? 'ok' : null"
                 routerLink="/bot" [queryParams]="{ evento: c.eventoId, campana: c.id }">
                Ruta del bot: {{ c.rutaActiva ? 'activa' : 'la del evento' }}</a>
              <span class="acciones">
                <a class="enlace flyer" [routerLink]="['/campanas', c.id, 'flyer']">Flyer</a>
                <button type="button" class="enlace" (click)="empezarEdicion(c)">Editar</button>
                @if (confirmandoArchivar() === c.id) {
                  <span class="acciones" role="group" aria-label="Confirmar">¿Archivar «{{ c.nombre }}» y sus variantes?
                    <button type="button" class="peligro-lleno" (click)="archivar(c)">Sí, archivar</button>
                    <button type="button" class="enlace" (click)="confirmandoArchivar.set(null)">No</button>
                  </span>
                } @else {
                  <button type="button" class="enlace peligro" (click)="confirmandoArchivar.set(c.id)">Archivar</button>
                }
              </span>
            </div>
            <!-- Cuándo y dónde: lo que dicen los recordatorios de WhatsApp de esta campaña. -->
            @if (c.dias?.length) {
              <div class="agenda">
                <ul class="fechas-campana" aria-label="Fechas de la campaña">
                  @for (d of diasDe(c); track d.id) {
                    <li>
                      <span class="num">{{ fecha(d) }}</span>
                      @if (d.inscritos > 0) { <span class="muted num inscritos">{{ d.inscritos }} inscritos</span> }
                    </li>
                  }
                </ul>
                <p class="lugar">
                  <span aria-hidden="true">📍</span>
                  @if (lugar(c); as l) { <span>{{ l }}</span> } @else { <span class="muted">Lugar por defecto del evento</span> }
                  @if (mapa(c); as m) { <a [href]="m" target="_blank" rel="noopener">Ver en Google Maps ↗</a> }
                </p>
              </div>
            } @else {
              <p class="agenda sin-fechas muted">
                {{ c.diaEventoId ? diaDeId(c.diaEventoId) + ' (día del evento)' : 'Sin fechas todavía.' }}
                <button type="button" class="enlace" (click)="empezarEdicion(c)">Ponerle fechas y sede</button>
              </p>
            }
          }

          <!-- El camino corto: elegir el HTML y ver la vista previa. La variante se crea sola con el
               nombre del archivo; «Añadir variante» queda para quien quiera nombrarla antes. -->
          <label class="subir-rapido" [class.ocupado]="subiendoEn() === c.id">
            <input type="file" accept=".html,.htm,text/html" (change)="subirRapido(c, $event)"
                   [disabled]="ocupado() || subiendoEn() !== null" />
            <span class="icono" aria-hidden="true">⬆</span>
            <span>
              <strong>{{ subiendoEn() === c.id ? 'Subiendo y revisando…' : 'Subir HTML y ver la vista previa' }}</strong>
              <small class="muted">Elige el .html de la landing: se guarda en esta campaña y te lleva a verla en computadora y celular.</small>
            </span>
          </label>

          <ul class="variantes" aria-label="Landings de esta campaña">
            @for (v of variantesActivas(c); track v.id) {
              <li>
                <a class="variante" [routerLink]="['/variantes', v.id]">
                  <strong>{{ v.nombre }}</strong>
                  <span class="estado" [attr.data-tono]="tono(v.etiqueta)">{{ v.etiqueta }}</span>
                  <small class="muted">
                    {{ v.versionVigente ? 'v' + v.versionVigente : 'sin HTML' }}
                    @if (v.hallazgosAbiertos) { · {{ v.hallazgosAbiertos }} por revisar }
                  </small>
                  <span class="ir">Ver vista previa ›</span>
                </a>
              </li>
            } @empty {
              <li class="muted ayuda">Todavía no hay landings. Sube el HTML con el botón de arriba.</li>
            }
          </ul>
          <form class="fila" (submit)="$event.preventDefault(); crearVariante(c)">
            <label class="campo">
              <span class="sr-only">Nombre de la nueva variante</span>
              <input [value]="nuevaVariante()[c.id] ?? ''" (input)="escribirVariante(c.id, valor($event))" maxlength="80"
                     placeholder="O crea una landing vacía con nombre, ej.: Verde" />
            </label>
            <button type="submit" [disabled]="!(nuevaVariante()[c.id] ?? '').trim() || ocupado()">+ Añadir variante</button>
          </form>

          <details (toggle)="alternar(c.id, $event)">
            <summary>Enlace de WhatsApp, recorrido en la landing y resultados</summary>
            @if (abiertas().has(c.id)) {
              <div class="extra">
                <app-enlace-whatsapp [codigo]="c.codigo" [nombre]="c.nombre" [saludoGuardado]="c.saludoWa"
                                     titulo="Enlace de WhatsApp de la campaña" (guardar)="guardarSaludo(c, $event)" />
                <app-embudo-campana [campanaId]="c.id" />
              </div>
            }
          </details>
        </section>
      } @empty {
        <p class="card vacio">Este evento todavía no tiene campañas.</p>
      }

      @if (archivadas().length) {
        <details class="archivadas">
          <summary>Archivadas ({{ archivadas().length }})</summary>
          <ul>@for (c of archivadas(); track c.id) { <li>{{ c.nombre }} · {{ c.variantes.length }} variantes</li> }</ul>
        </details>
      }
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { max-width: 56rem; }
    .volver { color: var(--texto-sec); text-decoration: none; font-size: 1.5rem; line-height: 1; }
    .titulo p { margin: 0; }
    .pestanas { display: flex; gap: var(--e-1); margin-bottom: var(--e-4); border-bottom: 1px solid var(--borde); overflow-x: auto; }
    .pestanas a { display: inline-flex; align-items: center; min-height: 2.75rem; padding: var(--e-2) var(--e-3); color: var(--texto-sec); text-decoration: none; border-bottom: 2px solid transparent; white-space: nowrap; }
    .pestanas a.activa { color: var(--texto); border-bottom-color: var(--tinta); font-weight: 600; }
    .caja.aviso { margin-bottom: var(--e-4); }
    .campana .cabecera { justify-content: flex-start; }
    .campana .cabecera .acciones { margin-left: auto; }
    .ruta { text-decoration: none; }
    .agenda { display: flex; flex-direction: column; gap: var(--e-1); font-size: 0.875rem; }
    .fechas-campana { list-style: none; margin: 0; padding: 0; display: flex; flex-wrap: wrap; gap: var(--e-1) var(--e-2); }
    .fechas-campana li {
      display: inline-flex; align-items: baseline; gap: var(--e-2);
      padding: 0.15rem 0.6rem; border-radius: var(--r-sm); background: var(--superficie-2); border: 1px solid var(--borde);
    }
    .num { font-variant-numeric: tabular-nums; }
    .inscritos { font-size: 0.875rem; }
    .lugar { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-1) var(--e-2); color: var(--texto-sec); }
    .lugar a { font-size: 0.875rem; }
    .sin-fechas { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-2); }
    .subir-rapido {
      position: relative; display: flex; align-items: center; gap: var(--e-3); margin: var(--e-3) 0;
      padding: var(--e-4); border: 2px dashed var(--c-300); border-radius: var(--r-md); cursor: pointer;
      background: var(--superficie-2);
    }
    .subir-rapido:hover, .subir-rapido:focus-within { border-color: var(--tinta); background: var(--superficie); }
    .subir-rapido input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
    .subir-rapido.ocupado { opacity: 0.7; cursor: progress; }
    .subir-rapido .icono {
      display: inline-grid; place-items: center; flex: none; width: 2.5rem; height: 2.5rem;
      border-radius: 50%; background: var(--tinta); color: var(--sobre-tinta); font-size: 1.1rem;
    }
    .subir-rapido strong { display: block; font-size: 1rem; }
    .subir-rapido small { display: block; margin-top: 0.15rem; line-height: 1.35; }
    .variantes { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; }
    .variante { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-1) var(--e-3); padding: var(--e-3) var(--e-2); border-bottom: 1px solid var(--borde); color: inherit; text-decoration: none; }
    .variante:hover { background: var(--superficie-2); }
    .variante .ir { margin-left: auto; font-size: 0.875rem; font-weight: 600; color: var(--texto); white-space: nowrap; }
    details summary { cursor: pointer; font-size: 0.875rem; font-weight: 600; }
    .extra { display: flex; flex-direction: column; gap: var(--e-5); margin-top: var(--e-3); }
    .archivadas { color: var(--texto-sec); font-size: 0.875rem; }
  `,
})
export class CampanasEvento {
  private readonly api = inject(CampanasApi);
  private readonly gestion = inject(GestionEventos);

  protected readonly eventoId = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';

  protected readonly evento = signal<EventoDetalle | null>(null);
  protected readonly campanas = signal<Campana[]>([]);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);

  protected readonly nuevaVariante = signal<Record<string, string>>({});
  protected readonly edicion = signal<{ id: string; formulario: FormularioCampana; sedesDistintas: boolean } | null>(null);
  private readonly formNueva = viewChild<CampanaForm>('nueva');
  protected readonly confirmandoArchivar = signal<string | null>(null);
  /** Campañas con «Enlace de WhatsApp, recorrido…» abierto: el recorrido y el embudo se piden solo al abrirlo. */
  protected readonly abiertas = signal<Set<string>>(new Set());

  protected readonly dias = computed(() => [...(this.evento()?.dias ?? [])].sort((a, b) => a.fecha.localeCompare(b.fecha)));
  protected readonly activas = computed(() => this.campanas().filter((c) => c.estado === 'ACTIVA'));
  protected readonly archivadas = computed(() => this.campanas().filter((c) => c.estado === 'ARCHIVADA'));
  protected readonly tono = tonoDeEtiqueta;

  constructor() {
    void this.cargar();
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected diasDe(c: Campana): DiaCampana[] {
    return [...(c.dias ?? [])].sort((a, b) => a.fecha.localeCompare(b.fecha) || a.inicio.localeCompare(b.inicio));
  }

  protected fecha(d: DiaCampana): string {
    return fechaDeCampana(d);
  }

  protected lugar(c: Campana): string | null {
    return lugarDeCampana(c.dias ?? []);
  }

  protected mapa(c: Campana): string | null {
    return (c.dias ?? []).find((d) => d.mapsUrl?.trim())?.mapsUrl ?? null;
  }

  protected diaDeId(id: string): string {
    const d = this.dias().find((x) => x.id === id);
    return d ? formatoDia(d.fecha) : 'Día que ya no está en el evento';
  }

  protected variantesActivas(c: Campana) {
    return c.variantes.filter((v) => v.estado === 'ACTIVA');
  }

  protected escribirVariante(campanaId: string, nombre: string): void {
    this.nuevaVariante.update((m) => ({ ...m, [campanaId]: nombre }));
  }

  protected alternar(id: string, e: Event): void {
    const abierto = (e.target as HTMLDetailsElement).open;
    this.abiertas.update((s) => {
      const n = new Set(s);
      if (abierto) n.add(id);
      else n.delete(id);
      return n;
    });
  }

  protected async crear(f: FormularioCampana): Promise<void> {
    await this.hacer(async () => {
      const archivo = this.formNueva()?.archivo() ?? null;
      const c = await this.api.crear(this.eventoId, cuerpoDe(f, { saludoWa: null }));
      const creada = { ...c, variantes: c.variantes ?? [] };
      this.campanas.update((l) => [...l, creada]);
      this.formNueva()?.reiniciar();
      await this.refrescarEvento();
      if (archivo) {
        // Nace con su landing: se sube y se va a la vista previa, como con «Subir HTML».
        void this.subirHtml(creada, archivo);
        return `Campaña «${c.nombre}» creada. Subiendo su HTML…`;
      }
      return `Campaña «${c.nombre}» creada. Sube su HTML abajo.`;
    }, 'No se pudo crear la campaña.');
  }

  protected empezarEdicion(c: Campana): void {
    this.edicion.set({ id: c.id, formulario: formularioDe(c, this.evento()?.dias ?? []), sedesDistintas: sedesDistintas(c) });
  }

  protected async guardarEdicion(c: Campana, f: FormularioCampana): Promise<void> {
    const ok = await this.guardarCampana(c, cuerpoDe(f, { saludoWa: c.saludoWa, diaEventoId: c.diaEventoId }), 'Campaña guardada.');
    if (ok) {
      this.edicion.set(null);
      await this.refrescarEvento();
    }
  }

  /** Solo cambia el saludo: las fechas van tal cual (o no van, si la campaña no tiene). */
  protected async guardarSaludo(c: Campana, saludoWa: string | null): Promise<void> {
    const cuerpo: CampanaGuardar = { nombre: c.nombre, diaEventoId: c.diaEventoId, saludoWa };
    if (c.dias?.length) cuerpo.dias = diasSinCambios(c.dias);
    await this.guardarCampana(c, cuerpo, 'Saludo guardado.');
  }

  protected async archivar(c: Campana): Promise<void> {
    this.confirmandoArchivar.set(null);
    await this.hacer(async () => {
      await this.api.archivar(c.id);
      this.campanas.update((l) =>
        l.map((x) => (x.id === c.id ? { ...x, estado: 'ARCHIVADA', variantes: x.variantes.map((v) => ({ ...v, estado: 'ARCHIVADA' as const })) } : x)),
      );
      return `«${c.nombre}» archivada.`;
    }, 'No se pudo archivar.');
  }

  /** La campaña donde se está subiendo un HTML con el atajo, para pintar «Subiendo…» solo ahí. */
  protected readonly subiendoEn = signal<string | null>(null);
  private readonly router = inject(Router);

  /** Elegir el .html → variante con el nombre del archivo → subir → ir a su vista previa. */
  protected async subirRapido(c: Campana, evento: Event): Promise<void> {
    const entrada = evento.target as HTMLInputElement;
    const archivo = entrada.files?.[0];
    entrada.value = '';
    if (!archivo) return;
    await this.subirHtml(c, archivo);
  }

  /** Variante con el nombre del archivo → subir → ir a su vista previa. */
  private async subirHtml(c: Campana, archivo: File): Promise<void> {
    const problema = errorDeArchivo(archivo);
    if (problema) {
      this.aviso.set({ texto: problema, malo: true });
      return;
    }
    this.subiendoEn.set(c.id);
    try {
      const usados = new Set(c.variantes.map((v) => v.nombre.toLowerCase()));
      const base = nombreDesdeArchivo(archivo.name);
      let nombre = base;
      for (let i = 2; usados.has(nombre.toLowerCase()); i++) nombre = `${base.slice(0, 74)} (${i})`;
      const v = await this.api.crearVariante(c.id, { nombre });
      this.campanas.update((l) => l.map((x) => (x.id === c.id ? { ...x, variantes: [...x.variantes, v] } : x)));
      await this.api.subirVersion(v.id, archivo);
      await this.router.navigate(['/variantes', v.id]);
    } catch (e) {
      this.aviso.set({ texto: errorDeSubida(e) ?? errorDeCampana(e, 'No se pudo subir el HTML.'), malo: true });
    } finally {
      this.subiendoEn.set(null);
    }
  }

  protected async crearVariante(c: Campana): Promise<void> {
    const nombre = (this.nuevaVariante()[c.id] ?? '').trim();
    if (!nombre) return;
    await this.hacer(async () => {
      const v = await this.api.crearVariante(c.id, { nombre });
      this.campanas.update((l) => l.map((x) => (x.id === c.id ? { ...x, variantes: [...x.variantes, v] } : x)));
      this.escribirVariante(c.id, '');
      return `Variante «${v.nombre}» creada. Ábrela para subir su HTML.`;
    }, 'No se pudo crear la variante.');
  }

  private async guardarCampana(c: Campana, cuerpo: CampanaGuardar, ok: string): Promise<boolean> {
    return this.hacer(async () => {
      const guardada = await this.api.editar(c.id, cuerpo);
      this.campanas.update((l) => l.map((x) => (x.id === c.id ? { ...x, ...guardada, variantes: guardada.variantes ?? x.variantes } : x)));
      return ok;
    }, 'No se pudo guardar la campaña.');
  }

  /** Hace la operación y avisa del resultado. Devuelve si salió bien. */
  private async hacer(op: () => Promise<string>, respaldo: string): Promise<boolean> {
    this.ocupado.set(true);
    try {
      this.aviso.set({ texto: await op(), malo: false });
      return true;
    } catch (e) {
      this.aviso.set({ texto: errorDeCampana(e, respaldo), malo: true });
      return false;
    } finally {
      this.ocupado.set(false);
    }
  }

  /** Los días del evento cambian al guardar una campaña: se vuelven a pedir sin molestar. */
  private async refrescarEvento(): Promise<void> {
    try {
      this.evento.set(await this.gestion.detalle(this.eventoId));
    } catch {
      // No es grave: solo sirve para resolver los días de campañas antiguas.
    }
  }

  private async cargar(): Promise<void> {
    try {
      const [evento, campanas] = await Promise.all([this.gestion.detalle(this.eventoId), this.api.listar(this.eventoId)]);
      this.evento.set(evento);
      this.campanas.set(campanas);
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudieron cargar las campañas.'));
    } finally {
      this.cargando.set(false);
    }
  }
}
