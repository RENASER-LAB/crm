import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  Campana,
  CampanaGuardar,
  CampanasApi,
  errorDeArchivo,
  errorDeSubida,
  nombreDesdeArchivo,
  tonoDeEtiqueta,
} from '../../core/campanas/campanas-api';
import { DiaDetalle, EventoDetalle, GestionEventos, errorLegible } from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';
import { EmbudoCampanaVista } from './embudo-campana';
import { EnlaceWhatsApp } from './enlace-whatsapp';

interface EdicionCampana {
  id: string;
  nombre: string;
  diaEventoId: string;
}

/** Los errores del servidor al crear o editar una campaña, en claro. */
export function errorDeCampana(e: unknown, respaldo: string): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 409) return 'Ya hay una campaña con ese nombre en este evento.';
    if (e.status === 422) return 'Ese día no es de este evento.';
  }
  return errorLegible(e, respaldo);
}

/**
 * `/eventos/:id/campanas`: la pestaña «Campañas» del evento.
 *
 * Un evento tiene N campañas (en RENASER WEEK, una por día) y cada campaña, sus variantes: una
 * landing por anuncio. Desde aquí se crean, se atan a un día, se archivan, se copia el enlace de
 * WhatsApp con su código y se ven los resultados. Cada variante abre su detalle (subir HTML, vista
 * previa, revisión y aprobación).
 */
@Component({
  selector: 'app-campanas-evento',
  imports: [RouterLink, EnlaceWhatsApp, EmbudoCampanaVista],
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
        <p class="ayuda">Una campaña por día o por público (ej.: «Riqueza · Mié 16»). Dentro, una variante por landing.</p>
        <form class="fila" (submit)="$event.preventDefault(); crear()">
          <label class="campo">
            <span class="etiqueta">Nombre</span>
            <input [value]="nuevoNombre()" (input)="nuevoNombre.set(valor($event))" maxlength="120" placeholder="Ej.: Riqueza · Mié 16" />
          </label>
          <label class="campo">
            <span class="etiqueta">Día del evento</span>
            <select (change)="nuevoDia.set(valor($event))">
              <option value="" [selected]="!nuevoDia()">Todo el evento</option>
              @for (d of dias(); track d.id) { <option [value]="d.id" [selected]="d.id === nuevoDia()">{{ dia(d) }}</option> }
            </select>
          </label>
          <button type="submit" class="primary" [disabled]="!nuevoNombre().trim() || ocupado()">Crear campaña</button>
        </form>
      </section>

      <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>

      @for (c of activas(); track c.id) {
        <section class="card seccion campana" [attr.aria-label]="c.nombre">
          @if (edicion()?.id === c.id) {
            <form class="fila" (submit)="$event.preventDefault(); guardarEdicion(c)">
              <label class="campo">
                <span class="etiqueta">Nombre</span>
                <input [value]="edicion()!.nombre" (input)="editar('nombre', valor($event))" maxlength="120" />
              </label>
              <label class="campo">
                <span class="etiqueta">Día del evento</span>
                <select (change)="editar('diaEventoId', valor($event))">
                  <option value="" [selected]="!edicion()!.diaEventoId">Todo el evento</option>
                  @for (d of dias(); track d.id) { <option [value]="d.id" [selected]="d.id === edicion()!.diaEventoId">{{ dia(d) }}</option> }
                </select>
              </label>
              <span class="acciones">
                <button type="submit" class="primary" [disabled]="!edicion()!.nombre.trim() || ocupado()">Guardar</button>
                <button type="button" class="enlace" (click)="edicion.set(null)">Cancelar</button>
              </span>
            </form>
          } @else {
            <div class="cabecera">
              <h2>{{ c.nombre }}</h2>
              <span class="estado">{{ c.diaEventoId ? diaDeId(c.diaEventoId) : 'Todo el evento' }}</span>
              <a class="estado ruta" [attr.data-tono]="c.rutaActiva ? 'ok' : null"
                 routerLink="/bot" [queryParams]="{ evento: c.eventoId, campana: c.id }">
                Ruta del bot: {{ c.rutaActiva ? 'activa' : 'la del evento' }}</a>
              <span class="acciones">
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
            <summary>Enlace de WhatsApp y resultados</summary>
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
    .pestanas a { padding: var(--e-2) var(--e-3); color: var(--texto-sec); text-decoration: none; border-bottom: 2px solid transparent; white-space: nowrap; }
    .pestanas a.activa { color: var(--texto); border-bottom-color: var(--tinta); font-weight: 600; }
    .caja.aviso { margin-bottom: var(--e-4); }
    .campana .cabecera { justify-content: flex-start; }
    .campana .cabecera .acciones { margin-left: auto; }
    .ruta { text-decoration: none; }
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
    .variante .ir { margin-left: auto; font-size: 0.8125rem; font-weight: 600; color: var(--texto); white-space: nowrap; }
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

  protected readonly nuevoNombre = signal('');
  protected readonly nuevoDia = signal('');
  protected readonly nuevaVariante = signal<Record<string, string>>({});
  protected readonly edicion = signal<EdicionCampana | null>(null);
  protected readonly confirmandoArchivar = signal<string | null>(null);
  /** Campañas con «Enlace de WhatsApp y resultados» abierto: el embudo se pide solo al abrirlo. */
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

  protected dia(d: Pick<DiaDetalle, 'fecha' | 'inicio'>): string {
    return `${formatoDia(d.fecha)} · ${d.inicio}`;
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

  protected async crear(): Promise<void> {
    const nombre = this.nuevoNombre().trim();
    if (!nombre) return;
    await this.hacer(async () => {
      const c = await this.api.crear(this.eventoId, { nombre, diaEventoId: this.nuevoDia() || null, saludoWa: null });
      this.campanas.update((l) => [...l, { ...c, variantes: c.variantes ?? [] }]);
      this.nuevoNombre.set('');
      this.nuevoDia.set('');
      return `Campaña «${c.nombre}» creada. Añádele sus variantes.`;
    }, 'No se pudo crear la campaña.');
  }

  protected empezarEdicion(c: Campana): void {
    this.edicion.set({ id: c.id, nombre: c.nombre, diaEventoId: c.diaEventoId ?? '' });
  }

  protected editar(campo: 'nombre' | 'diaEventoId', valor: string): void {
    this.edicion.update((e) => (e ? { ...e, [campo]: valor } : e));
  }

  protected async guardarEdicion(c: Campana): Promise<void> {
    const e = this.edicion();
    if (!e) return;
    await this.guardarCampana(c, { nombre: e.nombre.trim(), diaEventoId: e.diaEventoId || null, saludoWa: c.saludoWa }, 'Campaña guardada.');
    this.edicion.set(null);
  }

  protected guardarSaludo(c: Campana, saludoWa: string | null): Promise<void> {
    return this.guardarCampana(c, { nombre: c.nombre, diaEventoId: c.diaEventoId, saludoWa }, 'Saludo guardado.');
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

  private async guardarCampana(c: Campana, cuerpo: CampanaGuardar, ok: string): Promise<void> {
    await this.hacer(async () => {
      const guardada = await this.api.editar(c.id, cuerpo);
      this.campanas.update((l) => l.map((x) => (x.id === c.id ? { ...x, ...guardada, variantes: guardada.variantes ?? x.variantes } : x)));
      return ok;
    }, 'No se pudo guardar la campaña.');
  }

  private async hacer(op: () => Promise<string>, respaldo: string): Promise<void> {
    this.ocupado.set(true);
    try {
      this.aviso.set({ texto: await op(), malo: false });
    } catch (e) {
      this.aviso.set({ texto: errorDeCampana(e, respaldo), malo: true });
    } finally {
      this.ocupado.set(false);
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
