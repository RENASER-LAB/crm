import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, computed, effect, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  Campana,
  CampanaGuardar,
  CampanasApi,
  Conflicto,
  CamposInvalidos,
  DiaCampana,
} from '../../core/campanas/campanas-api';
import { EventoDetalle, GestionEventos, errorLegible } from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';
import { CampanaForm, FormularioCampana, MODALIDADES, cuerpoEditar, diasSinCambios, formularioDe, sedesDistintas, compartidoCon } from './campana-form';
import { EmbudoCampanaVista } from './embudo-campana';
import { ConversacionBot } from './conversacion-bot/conversacion-bot';
import { DestinoVariable, VariablesCampana } from './variables-campana';
import { CalendarioGrupos } from '../grupos/calendario-grupos';
import { LeccionesCampana } from '../lecciones/lecciones-campana';
import { SelectorGrupo } from './selector-grupo';
import { BienvenidaEditor } from '../bienvenida/bienvenida-editor';
import { ListaPublicar } from './lista-publicar';

/**
 * Los errores del servidor al guardar una campaña, en claro. Si el servidor explica el conflicto (p. ej. «esa
 * fecha tiene inscritos» u «otra persona cambió esta campaña»), manda su texto.
 */
export function errorDeCampana(e: unknown, respaldo: string): string {
  if (e instanceof Conflicto || e instanceof CamposInvalidos) return e.message;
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

/** Gratuito, de pago o mixto según sus campañas; `null` sin campañas (specs/018, AC-12). */
export function tipoDeEvento(campanas: readonly Pick<Campana, 'acceso'>[]): 'Gratuito' | 'De pago' | 'Mixto' | null {
  if (!campanas.length) return null;
  const pago = campanas.filter((c) => c.acceso === 'PAGO').length;
  return pago === 0 ? 'Gratuito' : pago === campanas.length ? 'De pago' : 'Mixto';
}

/** «Gratis · sin límite de cupos · Presencial»: cuánto y cómo, en una línea. */
export function condicionesDeCampana(c: Campana): string {
  const cobro = c.modoCobro === 'CRM' ? ' · cobro del CRM' : '';
  const entrada = c.acceso === 'PAGO' ? `De pago${c.precio != null ? ` · S/ ${c.precio}` : ''}${cobro}` : 'Gratis';
  const cupos = c.cupos != null ? `${c.cupos} cupos` : 'sin límite de cupos';
  return [entrada, cupos, MODALIDADES[c.modalidad ?? 'PRESENCIAL']].join(' · ');
}

/**
 * `/eventos/:id/campanas`: la pestaña «Campañas» del evento (specs/011, historias 2 a 5).
 *
 * Cada campaña muestra cuándo, dónde y cuánto, y su «Lista para publicar»: cada landing, el flyer, el enlace de
 * WhatsApp con su QR, el evento publicado y si el bot ya lo reconoce, con lo que falta y el botón que lo
 * resuelve. «Nueva campaña» y «Copiar» abren el alta en una pantalla con este evento ya elegido.
 */
@Component({
  selector: 'app-campanas-evento',
  imports: [RouterLink, EmbudoCampanaVista, CampanaForm, VariablesCampana, ListaPublicar, ConversacionBot, SelectorGrupo, BienvenidaEditor, CalendarioGrupos, LeccionesCampana],
  template: `
    <header class="page-head">
      <a class="volver" [routerLink]="['/eventos', eventoId]" aria-label="Volver al evento">‹</a>
      <div class="titulo">
        <h1>Campañas</h1>
        @if (evento(); as ev) { <p class="muted nombre-evento" [title]="ev.nombre">{{ ev.nombre }}</p> }
        @if (tipo(); as t) { <span class="badge tipo-evento" [attr.data-tipo]="t">{{ t }}</span> }
      </div>
      <a class="boton primary nueva" [routerLink]="['/eventos/nuevo']" [queryParams]="{ evento: eventoId }">+ Nueva campaña</a>
    </header>
    <nav class="pestanas" aria-label="Secciones del evento">
      <a [routerLink]="['/eventos', eventoId]">Evento</a>
      <a class="activa" aria-current="page">Campañas</a>
      <a [routerLink]="['/eventos', eventoId, 'tablero']">Tablero</a>
      <a [routerLink]="['/eventos', eventoId, 'invitar']">Invitar</a>
    </nav>

    @if (cargando()) {
      <p class="card vacio">Cargando campañas…</p>
    } @else if (errorCarga()) {
      <p class="card vacio error">{{ errorCarga() }}</p>
    } @else {
      <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span>
        @if (a.recargar) { <button type="button" class="enlace" (click)="recargar()">Recargar</button> } }</p>

      @for (c of activas(); track c.id) {
        <section class="card seccion campana" [attr.aria-label]="c.nombre" [attr.data-campana]="c.id"
                 [class.recien]="recien() === c.id">
          @if (edicion()?.id === c.id) {
            <h2 class="sr-only">Editar «{{ c.nombre }}»</h2>
            <app-campana-form [inicial]="edicion()!.formulario" [etiqueta]="'Editar ' + c.nombre" [ocupado]="ocupado()"
                              [conCancelar]="true" [avisoSedes]="edicion()!.sedesDistintas" [diaCompartidoCon]="edicion()!.compartidoCon" [conQuienDirige]="true"
                              [quienDelEvento]="evento()?.quienDirige ?? null"
                              (guardar)="guardarEdicion(c, $event)" (cancelar)="edicion.set(null)" />
          } @else {
            <div class="cabecera">
              <h2 class="nombre-campana" [title]="c.nombre">{{ c.nombre }}</h2>
              <span class="acciones">
                <a class="enlace flyer" [routerLink]="['/campanas', c.id, 'flyer']" aria-label="Abrir el flyer de la campaña">Flyer</a>
                <button type="button" class="enlace" (click)="empezarEdicion(c)">Editar</button>
                <a class="enlace" [routerLink]="['/eventos/nuevo']" [queryParams]="{ evento: eventoId, copiar: c.id }">Copiar</a>
                @if (confirmandoArchivar() === c.id) {
                  <span class="acciones" role="group" aria-label="Confirmar">¿Archivar «{{ c.nombre }}» y sus landings?
                    <button type="button" class="peligro-lleno" (click)="archivar(c)">Sí, archivar</button>
                    <button type="button" class="enlace" (click)="confirmandoArchivar.set(null)">No</button>
                  </span>
                } @else {
                  <button type="button" class="enlace peligro" (click)="confirmandoArchivar.set(c.id)">Archivar</button>
                }
              </span>
            </div>
            <!-- Cuándo, dónde y cuánto: lo que dicen la landing, el flyer y los recordatorios de WhatsApp. -->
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
                  @if (lugar(c); as l) { <span>{{ c.ciudad ? c.ciudad + ' · ' : '' }}{{ l }}</span> } @else { <span class="muted">Sin lugar todavía</span> }
                  @if (mapa(c); as m) { <a [href]="m" target="_blank" rel="noopener">Ver en Google Maps ↗</a> }
                </p>
                <p class="muted condiciones">{{ condiciones(c) }}</p>
              </div>
            } @else {
              <p class="agenda sin-fechas muted">
                {{ c.diaEventoId ? diaDeId(c.diaEventoId) + ' (día del evento)' : 'Sin fechas todavía.' }}
                <button type="button" class="enlace" (click)="empezarEdicion(c)">Ponerle fechas y lugar</button>
              </p>
            }
          }

          <!-- Spec 013: el grupo de WhatsApp de la campaña; manda sobre el del evento. -->
          <div class="grupo-campana">
            <app-selector-grupo tipo="campana" [id]="c.id" (cambiado)="refrescoGrupo.update(n => n + 1)" />
          </div>

          <app-lista-publicar [campana]="c" [refrescoBot]="refrescoBot()" [refrescoGrupo]="refrescoGrupo()" (cambio)="refrescar(c.id)"
                              (guardarSaludo)="guardarSaludo(c, $event)" (irAConversacion)="abrirConversacion(c.id)"
                              (irAGrupo)="enfocarGrupo(c.id)" />

          <details class="variables" (toggle)="alternarVariables(c.id, $event)">
            <summary>Variables de la campaña</summary>
            @if (variablesAbiertas().has(c.id)) {
              <div class="extra">
                <app-variables-campana [campana]="c" [refresco]="refrescoGrupo() + refrescoBot()" (ir)="irAVariable(c, $event)" />
              </div>
            }
          </details>

          <details class="conversacion" [open]="conversaciones().has(c.id)" (toggle)="alternarConversacion(c.id, $event)">
            <summary>Conversación del bot</summary>
            @if (conversaciones().has(c.id)) {
              <div class="extra"><app-conversacion-bot [campana]="c" (cambio)="refrescoBot.update(n => n + 1)" /></div>
            }
          </details>

          <details class="bienvenida" (toggle)="alternarBienvenida(c.id, $event)">
            <summary>Al confirmarse (bienvenida)</summary>
            @if (bienvenidas().has(c.id)) {
              <div class="extra"><app-bienvenida-editor dueno="campana" [id]="c.id" /></div>
            }
          </details>

          <!-- Spec 044: lo que se publica en los grupos y las lecciones por interno; cada uno pide sus datos al abrirse. -->
          <details class="calendario-grupos" (toggle)="alternarExtra('grupos', c.id, $event)">
            <summary>Calendario de grupos</summary>
            @if (extrasAbiertos().has('grupos:' + c.id)) {
              <div class="extra"><app-calendario-grupos [campanaId]="c.id" [marcaId]="evento()?.marcaId ?? null" /></div>
            }
          </details>

          <details class="lecciones" (toggle)="alternarExtra('lecciones', c.id, $event)">
            <summary>Lecciones</summary>
            @if (extrasAbiertos().has('lecciones:' + c.id)) {
              <div class="extra"><app-lecciones-campana [campanaId]="c.id" [marcaId]="evento()?.marcaId ?? null" /></div>
            }
          </details>

          <details (toggle)="alternar(c.id, $event)">
            <summary>Recorrido en la landing y resultados</summary>
            @if (abiertas().has(c.id)) {
              <div class="extra"><app-embudo-campana [campanaId]="c.id" /></div>
            }
          </details>
        </section>
      } @empty {
        <div class="card vacio">
          <p>Este evento todavía no tiene campañas.</p>
          <a class="boton primary" [routerLink]="['/eventos/nuevo']" [queryParams]="{ evento: eventoId }">Crear la primera</a>
        </div>
      }

      @if (archivadas().length) {
        <details class="archivadas">
          <summary>Archivadas ({{ archivadas().length }})</summary>
          <ul>@for (c of archivadas(); track c.id) { <li>{{ c.nombre }} · {{ c.variantes.length }} landings</li> }</ul>
        </details>
      }
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { max-width: 56rem; }
    .page-head { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); }
    .volver { display: inline-grid; place-items: center; width: 2.75rem; height: 2.75rem; color: var(--texto-sec);
              text-decoration: none; font-size: 1.5rem; line-height: 1; }
    .titulo { min-width: 0; flex: 1 1 12rem; }
    .titulo p { margin: 0; }
    .nombre-evento, .nombre-campana { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 100%; }
    .nueva, .vacio .boton { display: inline-flex; align-items: center; min-height: 2.75rem; padding: 0.5rem 1.1rem;
                            border-radius: var(--r-sm); text-decoration: none; font-weight: 600;
                            background: var(--tinta); color: var(--sobre-tinta); }
    .vacio { display: flex; flex-direction: column; align-items: flex-start; gap: var(--e-3); }
    .pestanas { display: flex; gap: var(--e-1); margin-bottom: var(--e-4); border-bottom: 1px solid var(--borde); overflow-x: auto; }
    .pestanas a { display: inline-flex; align-items: center; min-height: 2.75rem; padding: var(--e-2) var(--e-3); color: var(--texto-sec); text-decoration: none; border-bottom: 2px solid transparent; white-space: nowrap; }
    .pestanas a.activa { color: var(--texto); border-bottom-color: var(--tinta); font-weight: 600; }
    .campana .cabecera { justify-content: flex-start; flex-wrap: nowrap; }
    .campana .cabecera h2 { min-width: 0; }
    .campana .cabecera .acciones { margin-left: auto; flex-wrap: wrap; justify-content: flex-end; }
    /* La campaña recién creada se marca dos segundos al llegar: sin animar (R13: solo transform y opacidad). */
    .campana.recien { outline: 2px solid var(--acento); outline-offset: 2px; }
    .agenda { display: flex; flex-direction: column; gap: var(--e-1); font-size: var(--fs-sm); }
    .fechas-campana { list-style: none; margin: 0; padding: 0; display: flex; flex-wrap: wrap; gap: var(--e-1) var(--e-2); }
    .fechas-campana li {
      display: inline-flex; align-items: baseline; gap: var(--e-2);
      padding: 0.15rem 0.6rem; border-radius: var(--r-sm); background: var(--superficie-2); border: 1px solid var(--borde);
    }
    .num { font-variant-numeric: tabular-nums; }
    .lugar { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-1) var(--e-2); color: var(--texto-sec); }
    .condiciones { margin: 0; }
    .sin-fechas { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-2); }
    details summary { cursor: pointer; font-size: var(--fs-sm); font-weight: 600; min-height: 2.5rem; display: flex; align-items: center; }
    .extra { display: flex; flex-direction: column; gap: var(--e-5); margin-top: var(--e-3); }
    .archivadas { color: var(--texto-sec); font-size: var(--fs-sm); }
    @media (max-width: 40rem) {
      .campana .cabecera { flex-wrap: wrap; }
    }
  `,
})
export class CampanasEvento {
  private readonly api = inject(CampanasApi);
  private readonly gestion = inject(GestionEventos);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly host = inject(ElementRef<HTMLElement>);

  protected readonly eventoId = this.ruta.snapshot.paramMap.get('id') ?? '';
  /** La campaña recién creada en el alta (`?campana=<id>`): se lleva a la vista y se marca un momento. */
  protected readonly recien = signal<string | null>(this.ruta.snapshot.queryParamMap?.get('campana') ?? null);

  protected readonly evento = signal<EventoDetalle | null>(null);
  protected readonly campanas = signal<Campana[]>([]);
  protected readonly tipo = computed(() => tipoDeEvento(this.campanas()));
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean; recargar?: boolean } | null>(null);

  protected readonly edicion = signal<{ id: string; formulario: FormularioCampana; sedesDistintas: boolean; compartidoCon: string[] } | null>(null);
  protected readonly confirmandoArchivar = signal<string | null>(null);
  /** Campañas con «Recorrido en la landing y resultados» abierto: el recorrido y el embudo se piden solo al abrirlo. */
  protected readonly abiertas = signal<Set<string>>(new Set());

  /** Campañas con «Al confirmarse» abierto: la bienvenida se pide al abrirlo. */
  protected readonly bienvenidas = signal<Set<string>>(new Set());

  /** «Calendario de grupos» y «Lecciones» abiertos, como `grupos:<campaña>` o `lecciones:<campaña>` (spec 044). */
  protected readonly extrasAbiertos = signal<Set<string>>(new Set());

  /** Campañas con «Variables» abierto: el resumen se pide al abrirlo. */
  protected readonly variablesAbiertas = signal<Set<string>>(new Set());

  /** Campañas con «Conversación del bot» abierta: se pide al abrirla. */
  protected readonly conversaciones = signal<Set<string>>(new Set());
  /** Sube cuando cambia lo que usa el bot, para que «Lista para publicar» vuelva a mirar. */
  protected readonly refrescoBot = signal(0);
  /** Sube cuando se eligió otro grupo: «Lista para publicar» vuelve a mirar. */
  protected readonly refrescoGrupo = signal(0);

  protected readonly dias = computed(() => [...(this.evento()?.dias ?? [])].sort((a, b) => a.fecha.localeCompare(b.fecha)));
  protected readonly activas = computed(() => this.campanas().filter((c) => c.estado === 'ACTIVA'));
  protected readonly archivadas = computed(() => this.campanas().filter((c) => c.estado === 'ARCHIVADA'));
  protected readonly condiciones = condicionesDeCampana;

  constructor() {
    void this.cargar();
    effect(() => {
      const id = this.recien();
      if (!id || this.cargando()) return;
      queueMicrotask(() => {
        const el = (this.host.nativeElement as HTMLElement).querySelector?.(`[data-campana="${id}"]`);
        const quieto = typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
        el?.scrollIntoView?.({ behavior: quieto ? 'auto' : 'smooth', block: 'start' });
        setTimeout(() => this.recien.set(null), 2000);
      });
    });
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

  protected alternar(id: string, e: Event): void {
    const abierto = (e.target as HTMLDetailsElement).open;
    this.abiertas.update((s) => {
      const n = new Set(s);
      if (abierto) n.add(id);
      else n.delete(id);
      return n;
    });
  }

  protected alternarVariables(id: string, e: Event): void {
    const abierto = (e.target as HTMLDetailsElement).open;
    this.variablesAbiertas.update((s) => {
      const n = new Set(s);
      if (abierto) n.add(id);
      else n.delete(id);
      return n;
    });
  }

  /** Cada «Completar» de «Variables» lleva al lugar donde se edita esa variable. */
  protected irAVariable(c: Campana, destino: DestinoVariable): void {
    if (destino === 'editar') this.empezarEdicion(c);
    else if (destino === 'grupo') this.enfocarGrupo(c.id);
    else if (destino === 'flyer') void this.router.navigate(['/campanas', c.id, 'flyer']);
    else if (destino === 'bienvenida') {
      this.bienvenidas.update((s) => new Set(s).add(c.id));
      queueMicrotask(() => {
        const d = (this.host.nativeElement as HTMLElement).querySelector<HTMLDetailsElement>(`[data-campana="${c.id}"] details.bienvenida`);
        if (d) d.open = true;
        d?.scrollIntoView?.({ block: 'start' });
      });
    } else {
      (this.host.nativeElement as HTMLElement).querySelector(`[data-campana="${c.id}"] app-lista-publicar`)?.scrollIntoView?.({ block: 'start' });
    }
  }

  protected alternarExtra(cual: 'grupos' | 'lecciones', id: string, e: Event): void {
    const abierto = (e.target as HTMLDetailsElement).open;
    this.extrasAbiertos.update((s) => {
      const n = new Set(s);
      if (abierto) n.add(`${cual}:${id}`);
      else n.delete(`${cual}:${id}`);
      return n;
    });
  }

  protected alternarBienvenida(id: string, e: Event): void {
    const abierto = (e.target as HTMLDetailsElement).open;
    this.bienvenidas.update((s) => {
      const n = new Set(s);
      if (abierto) n.add(id);
      else n.delete(id);
      return n;
    });
  }

  protected alternarConversacion(id: string, e: Event): void {
    const abierto = (e.target as HTMLDetailsElement).open;
    this.conversaciones.update((s) => {
      const n = new Set(s);
      if (abierto) n.add(id);
      else n.delete(id);
      return n;
    });
  }

  /** «Elegir grupo» de la lista lleva al selector de esa campaña. */
  protected enfocarGrupo(id: string): void {
    const select = document.querySelector<HTMLSelectElement>(`[data-campana="${id}"] app-selector-grupo select`);
    select?.scrollIntoView({ block: 'center' });
    select?.focus();
  }

  protected abrirConversacion(id: string): void {
    this.conversaciones.update((s) => new Set(s).add(id));
    queueMicrotask(() => (this.host.nativeElement as HTMLElement).querySelector(`[data-campana="${id}"] .conversacion`)?.scrollIntoView?.({ block: 'start' }));
  }

  protected empezarEdicion(c: Campana): void {
    this.edicion.set({ id: c.id, formulario: formularioDe(c, this.evento()?.dias ?? []), sedesDistintas: sedesDistintas(c), compartidoCon: compartidoCon(c) });
  }

  protected async guardarEdicion(c: Campana, f: FormularioCampana): Promise<void> {
    const cuerpo = cuerpoEditar(f, c.version ?? 0, { saludoWa: c.saludoWa, diaEventoId: c.diaEventoId });
    const ok = await this.guardarCampana(c, cuerpo, 'Campaña guardada.');
    if (ok) {
      this.edicion.set(null);
      await this.refrescarEvento();
    }
  }

  /** Solo cambia el saludo: las fechas y lo demás van tal cual (o no van, si la campaña no tiene). */
  protected async guardarSaludo(c: Campana, saludoWa: string | null): Promise<void> {
    const cuerpo: CampanaGuardar = { nombre: c.nombre, diaEventoId: c.diaEventoId, saludoWa };
    if (c.dias?.length) cuerpo.dias = diasSinCambios(c.dias);
    await this.guardarCampana(c, { ...cuerpo, expectedVersion: c.version ?? 0 }, 'Saludo guardado.');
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

  /** Una landing nueva o la campaña publicada: se vuelve a leer esa campaña sin recargar la página. */
  protected async refrescar(id: string): Promise<void> {
    try {
      const c = await this.api.campana(id);
      this.campanas.update((l) => l.map((x) => (x.id === id ? c : x)));
      await this.refrescarEvento();
    } catch {
      /* la lista ya avisó; no es grave */
    }
  }

  protected async recargar(): Promise<void> {
    this.aviso.set(null);
    this.edicion.set(null);
    await this.cargar();
  }

  private async guardarCampana(c: Campana, cuerpo: Parameters<CampanasApi['editar']>[1], ok: string): Promise<boolean> {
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
      const otraPersona = e instanceof Conflicto && e.codigo === 'version_obsoleta';
      this.aviso.set({ texto: errorDeCampana(e, respaldo), malo: true, recargar: otraPersona });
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
    this.cargando.set(true);
    try {
      const [evento, campanas] = await Promise.all([this.gestion.detalle(this.eventoId), this.api.listar(this.eventoId)]);
      this.evento.set(evento);
      this.campanas.set(campanas);
      this.errorCarga.set(null);
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudieron cargar las campañas.'));
    } finally {
      this.cargando.set(false);
    }
  }
}
