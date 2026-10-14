import { Component, DestroyRef, OnInit, computed, effect, inject, input, signal } from '@angular/core';
import { DatePipe, Location } from '@angular/common';
import { RouterLink } from '@angular/router';
import { Sesion } from '../../core/auth/sesion';
import {
  FILTRO_VACIO,
  FiltroConversaciones,
  IdVista,
  TEMPERATURAS_CONV,
  ULTIMOS,
  VENTANAS,
  VISTAS,
  conteo,
  etiquetaUltimo,
  filtroDesdeQuery,
  filtrosExtra,
  queryDesdeFiltro,
  textoVacio,
  urlConversaciones,
} from '../../core/conversaciones/filtros';
import { ResumenIaPanel } from './resumen-ia';

/**
 * Pestaña «Historial» de Conversaciones (spec 011): el chat del bot antiguo, de SOLO LECTURA.
 *
 * Desde que el bot nuevo atiende el número (13/10/2026) aquí ya no entran mensajes nuevos: se
 * atiende en la pestaña «Bandeja». Esta pestaña queda para consultar lo de antes, con sus filtros
 * (evento, quién escribió último, ventana, temperatura, etiqueta) y el resumen con IA. No tiene caja
 * de respuesta (FR-008): el bot nuevo rechazaría lo que se mandara desde aquí.
 *
 * Se refresca sola cada 12 s, en la lista y en el hilo abierto. `?pestana=historial&id=<id>` abre
 * una conversación; así llegan Interesados y la ficha de contacto, que conocen las del chat viejo.
 * Los filtros viven en la URL. Todo se filtra en el servidor.
 */

interface Resumen {
  id: string;
  telefono: string;
  nombre: string | null;
  asistenteId: string | null;
  evento: string | null;
  ultimoMensaje: string | null;
  ultimoMensajeDireccion: string | null;
  ultimaActividad: string | null;
  sinLeer: number;
  ventanaAbierta: boolean;
  /** Si hace falta una persona. Lo decide el backend; solo con la ventana abierta. */
  atencion: 'RESPONDER' | 'PASADO_AL_EQUIPO' | null;
  /** Quién dijo lo último que cuenta. */
  ultimoRespondio?: 'PERSONA' | 'BOT' | 'EQUIPO' | null;
  temperatura?: 'FRIO' | 'TIBIO' | 'CALIENTE' | null;
  etiquetas?: string[];
  contactoId?: string | null;
}

interface EventoOpcion {
  id: string;
  nombre: string;
}

interface Mensaje {
  id: string;
  direccion: string;
  tipo: string | null;
  texto: string | null;
  plantilla: string | null;
  botonId: string | null;
  flowId: string | null;
  flowDatos: string | null;
  estado: string | null;
  /** El nombre de la plantilla en cristiano. Lo traduce el backend, no la vista. */
  etiqueta: string | null;
  /** El estado en cristiano, y sin mejorarlo: «Enviado» no es «Entregado». */
  estadoLegible: string | null;
  /** Por qué no salió: motivo del gate o error de Graph. */
  motivo: string | null;
  /** Instantánea de los parámetros con los que se mandó la plantilla, como JSON. */
  params: string | null;
  creadoEn: string;
}

interface Detalle {
  id: string;
  telefono: string;
  telefonoEnmascarado: string;
  nombre: string | null;
  evento: string | null;
  estadoAsistente: string | null;
  ventanaAbierta: boolean;
  ventanaExpiraEn: string | null;
  mensajes: Mensaje[];
  /** Su ficha de contacto (`/contactos/:id`). */
  contactoId?: string | null;
}

const REFRESCO_MS = 12_000;

/** La URL de la lista con sus filtros. */
export function urlLista(q: string, soloPendientes: boolean): string {
  const params = new URLSearchParams();
  if (q.trim()) params.set('q', q.trim());
  if (soloPendientes) params.set('pendientes', 'true');
  const query = params.toString();
  return `/api/conversaciones${query ? `?${query}` : ''}`;
}

/** Lo que dice la etiqueta de una conversación que necesita a una persona. */
export function etiquetaAtencion(atencion: Resumen['atencion'] | undefined): string | null {
  switch (atencion) {
    case 'RESPONDER':
      return 'Responder';
    case 'PASADO_AL_EQUIPO':
      return 'Pasado al equipo';
    default:
      return null;
  }
}

@Component({
  selector: 'app-historial-conversaciones',
  imports: [DatePipe, RouterLink, ResumenIaPanel],
  template: `
    <p class="solo-lectura" role="note">
      Mensajes del bot antiguo, de solo lectura. Lo que llega desde el 13 de octubre se atiende en «Bandeja».
    </p>
    <section class="cv-monitor" [class.con-abierta]="abierta() !== null">
      <!-- ------------------------------------------------ panel izquierdo -->
      <aside class="cv-panel cv-lista">
        <header class="cv-cabecera">
          <input type="search" class="cv-buscar" [value]="filtro().q" (input)="buscar($event)"
                 placeholder="Nombre o teléfono" aria-label="Buscar en el historial" />

          <div class="vistas" role="group" aria-label="Vistas">
            @for (v of vistas; track v.id) {
              <button type="button" class="chip" [class.activo]="filtro().vista === v.id"
                      [attr.aria-pressed]="filtro().vista === v.id" (click)="elegirVista(v.id)">
                {{ v.etiqueta }}
                @if (cuantas(v.conteo); as n) { <span class="num">{{ n }}</span> }
              </button>
            }
          </div>

          <div class="mas-filtros">
            <button type="button" class="chip" [class.activo]="panelAbierto()" (click)="panelAbierto.set(!panelAbierto())"
                    [attr.aria-expanded]="panelAbierto()">
              Filtros @if (extra() > 0) { <span class="num">{{ extra() }}</span> }
            </button>
            @for (a of activos(); track a.clave) {
              <button type="button" class="chip puesto" (click)="quitar(a.clave)" [attr.aria-label]="'Quitar ' + a.texto">
                {{ a.texto }} <span aria-hidden="true">×</span>
              </button>
            }
          </div>

          @if (panelAbierto()) {
            <div class="panel-filtros">
              <label>
                <span class="etiqueta">Evento</span>
                <select [value]="filtro().evento ?? ''" (change)="poner('evento', $any($event.target).value)">
                  <option value="">Todos los eventos</option>
                  @for (e of eventos(); track e.id) {
                    <option [value]="e.id">{{ e.nombre }}</option>
                  }
                </select>
              </label>
              <label>
                <span class="etiqueta">Quién escribió último</span>
                <select [value]="filtro().ultimo ?? ''" (change)="poner('ultimo', $any($event.target).value)">
                  <option value="">Cualquiera</option>
                  @for (u of ultimos; track u.valor) {
                    <option [value]="u.valor">{{ u.etiqueta }}{{ sufijo('ultimo.' + u.valor) }}</option>
                  }
                </select>
              </label>
              <label>
                <span class="etiqueta">Ventana de 24 h</span>
                <select [value]="filtro().ventana ?? ''" (change)="poner('ventana', $any($event.target).value)">
                  <option value="">Abierta o cerrada</option>
                  @for (v of ventanas; track v.valor) {
                    <option [value]="v.valor">{{ v.etiqueta }}{{ sufijo('ventana.' + v.valor) }}</option>
                  }
                </select>
              </label>
              <label>
                <span class="etiqueta">Temperatura</span>
                <select [value]="filtro().temperatura ?? ''" (change)="poner('temperatura', $any($event.target).value)">
                  <option value="">Cualquiera</option>
                  @for (t of temperaturas; track t.valor) {
                    <option [value]="t.valor">{{ t.etiqueta }}{{ sufijo('temperatura.' + t.valor) }}</option>
                  }
                </select>
              </label>
              <label>
                <span class="etiqueta">Etiqueta</span>
                <input type="text" list="etiquetas-conversaciones" [value]="filtro().etiqueta ?? ''"
                       placeholder="vip, beca…" (change)="poner('etiqueta', $any($event.target).value)" />
                <datalist id="etiquetas-conversaciones">
                  @for (e of etiquetasEnUso(); track e) { <option [value]="e"></option> }
                </datalist>
              </label>
            </div>
          }
        </header>

        @if (error(); as e) {
          <p class="cv-nota mala">{{ e }}</p>
        } @else if (resumenes().length === 0) {
          <p class="cv-nota">{{ cargando() ? 'Cargando el historial…' : vacio() }}</p>
        }

        <ul class="cv-filas">
          @for (c of resumenes(); track c.id) {
            <li>
              <button type="button" class="cv-fila" [class.activa]="c.id === abiertaId()" (click)="abrir(c.id)">
                <span class="cv-fila-linea">
                  <span class="cv-fila-titulo" [title]="c.nombre ?? c.telefono">{{ c.nombre ?? c.telefono }}</span>
                  @if (c.sinLeer > 0) {
                    <span class="pendientes" [attr.aria-label]="c.sinLeer + ' sin responder'">
                      {{ c.sinLeer }}
                    </span>
                  }
                </span>
                <span class="previo">
                  @if (c.ultimoMensajeDireccion === 'SALIENTE') { <span class="flecha">↪</span> }
                  {{ c.ultimoMensaje ?? 'Sin mensajes' }}
                </span>
                <span class="cv-fila-pie">
                  {{ c.ultimaActividad | date: 'short' }}
                  @if (!c.ventanaAbierta) { <span class="cerrada">ventana cerrada</span> }
                  @if (etiqueta(c); as e) { <span class="atencion">{{ e }}</span> }
                  @if (c.temperatura === 'CALIENTE') { <span class="caliente">caliente</span> }
                  @for (t of (c.etiquetas ?? []).slice(0, 2); track t) { <span class="tag">{{ t }}</span> }
                </span>
              </button>
            </li>
          }
        </ul>
      </aside>

      <!-- ------------------------------------------------ panel derecho -->
      <article class="cv-panel cv-hilo">
        @if (abierta(); as d) {
          <header class="cv-hilo-cabecera">
            <button type="button" class="cv-volver" (click)="cerrar()">‹ Historial</button>
            <h2 class="cv-hilo-titulo">{{ d.nombre ?? d.telefono }}</h2>
            <p class="cv-meta">
              <span class="numero">{{ d.telefono }}</span>
              @if (d.evento) { · {{ d.evento }} }
              @if (d.estadoAsistente) { · {{ d.estadoAsistente }} }
              @if (d.contactoId) {
                · <a class="ficha" [routerLink]="['/contactos', d.contactoId]">Ver ficha</a>
              }
            </p>
          </header>
          <app-resumen-ia [conversacionId]="d.id" />

          <ol class="cv-mensajes">
            @for (m of d.mensajes; track m.id) {
              <li [class.saliente]="m.direccion === 'SALIENTE'" [class.fallido]="fallido(m)">
                <div class="cv-burbuja">
                  @if (m.plantilla) {
                    <span class="etiqueta">{{ m.etiqueta ?? m.plantilla }}</span>
                  }
                  <!-- Una opción de menú ya trae su título en el texto («[Próximos eventos]»);
                       el id sólo se enseña cuando no hay nada mejor, como en los botones de plantilla. -->
                  @if (m.botonId && !m.texto) {
                    <span class="boton">✓ {{ legible(m.botonId) }}</span>
                  }
                  @if (m.texto) {
                    <p class="cv-texto">{{ m.texto }}</p>
                  } @else if (!m.botonId && !m.plantilla) {
                    <p class="cv-texto vacio">{{ m.tipo ?? 'mensaje' }}</p>
                  }
                  @if (m.params) {
                    <p class="params">{{ parametros(m.params) }}</p>
                  }
                  @if (m.flowDatos) {
                    <pre class="flow">{{ m.flowDatos }}</pre>
                  }
                  @if (m.motivo) {
                    <p class="motivo">{{ m.motivo }}</p>
                  }
                  <span class="cv-hora">
                    {{ m.creadoEn | date: 'short' }}
                    @if (m.direccion === 'SALIENTE' && m.estadoLegible) {
                      · {{ m.estadoLegible }}
                    }
                  </span>
                </div>
              </li>
            }
          </ol>
          <p class="cv-nota pie-lectura">Solo lectura: para escribirle, búscala por su teléfono en «Bandeja».</p>
        } @else {
          <p class="cv-vacio-hilo">Elige una conversación para ver el hilo.</p>
        }
      </article>
    </section>
  `,
  styles: `
    :host { display: block; }

    .solo-lectura {
      margin: 0 0 var(--e-3);
      padding: var(--e-2) var(--e-3);
      border-radius: var(--r-md);
      background: var(--info-fondo);
      color: var(--info-texto);
      font-size: var(--fs-sm);
    }

    .vistas, .mas-filtros { display: flex; gap: var(--e-2); overflow-x: auto; scrollbar-width: none; }
    .mas-filtros { flex-wrap: wrap; }
    .vistas .chip, .mas-filtros .chip { flex: none; }
    .chip.puesto { background: var(--acento-suave); border-color: transparent; }

    .panel-filtros { display: grid; grid-template-columns: 1fr 1fr; gap: var(--e-2); }
    .panel-filtros label { display: grid; gap: 2px; min-width: 0; }
    .panel-filtros select, .panel-filtros input { width: 100%; min-width: 0; font-size: var(--fs-sm); }

    .caliente, .tag, .atencion, .pendientes { padding: 1px 6px; border-radius: var(--r-full); font-weight: 700; }
    .caliente { background: var(--mal-fondo); color: var(--mal-texto); }
    .tag { background: var(--c-100); color: var(--texto-sec); font-weight: 400; }
    .atencion { background: var(--aviso-fondo); color: var(--aviso-texto); }
    /* No es «sin leer» de verdad: es cuántas veces escribió desde que le respondimos. Rojo: es una deuda. */
    .pendientes { flex: none; min-width: 20px; background: var(--alerta); color: #fff; text-align: center; font-size: var(--fs-xs); }
    .ficha { color: var(--acento-texto); font-weight: 600; }

    .previo { font-size: var(--fs-xs); color: var(--texto-sec); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .flecha { color: var(--texto-ter); }
    .cerrada { color: var(--ambar-texto); }
    .numero { font-variant-numeric: tabular-nums; }

    /* El nombre de la plantilla se enseña a propósito: es lo que permite ver qué se disparó. */
    .etiqueta { font-size: var(--fs-xs); font-weight: 700; letter-spacing: .04em; text-transform: uppercase; color: var(--texto-sec); }
    .boton { font-weight: 650; color: var(--ok-texto); }
    .cv-texto.vacio { color: var(--texto-ter); font-style: italic; }
    .params { margin: 4px 0 0; font-size: var(--fs-xs); color: var(--texto-sec); overflow-wrap: anywhere; }
    /* Un envío que no salió no puede parecerse a uno que sí. */
    .fallido .cv-burbuja { background: var(--mal-fondo); border: 1px solid var(--mal-fondo); }
    .motivo { margin: 4px 0 0; font-size: var(--fs-xs); color: var(--peligro); overflow-wrap: anywhere; }
    .flow { margin: 2px 0 0; padding: 6px 8px; border-radius: 7px; background: rgb(0 0 0 / 5%); font-size: var(--fs-xs); overflow-x: auto; }
    .pie-lectura { border-top: 1px solid var(--borde); }
  `,
})
export class HistorialConversaciones implements OnInit {
  private readonly sesion = inject(Sesion);

  /** Los parámetros de la URL con que se abrió la pantalla (filtros e `id`), o nada si se llegó cambiando de pestaña. */
  readonly consulta = input<{ get(nombre: string): string | null } | null>(null);

  protected readonly resumenes = signal<Resumen[]>([]);
  protected readonly abierta = signal<Detalle | null>(null);
  protected readonly abiertaId = signal<string | null>(null);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);

  protected readonly vistas = VISTAS;
  protected readonly ultimos = ULTIMOS;
  protected readonly ventanas = VENTANAS;
  protected readonly temperaturas = TEMPERATURAS_CONV;

  private readonly location = inject(Location, { optional: true });

  /** Los filtros; se leen de la URL al entrar (`ngOnInit`). */
  protected readonly filtro = signal<FiltroConversaciones>(FILTRO_VACIO);
  protected readonly conteos = signal<Record<string, number>>({});
  protected readonly panelAbierto = signal(false);
  protected readonly eventos = signal<EventoOpcion[]>([]);
  protected readonly etiquetasEnUso = signal<string[]>([]);

  protected readonly extra = computed(() => filtrosExtra(this.filtro()));
  protected readonly vacio = computed(() => textoVacio(this.filtro()));

  /** Los filtros puestos, como chips que se quitan con un toque. */
  protected readonly activos = computed(() => {
    const f = this.filtro();
    const lista: { clave: keyof FiltroConversaciones; texto: string }[] = [];
    if (f.evento) lista.push({ clave: 'evento', texto: this.eventos().find((e) => e.id === f.evento)?.nombre ?? 'Un evento' });
    if (f.ultimo) lista.push({ clave: 'ultimo', texto: etiquetaUltimo(f.ultimo) ?? f.ultimo });
    if (f.ventana) lista.push({ clave: 'ventana', texto: f.ventana === 'ABIERTA' ? 'Ventana abierta' : 'Ventana cerrada' });
    if (f.temperatura) {
      lista.push({ clave: 'temperatura', texto: TEMPERATURAS_CONV.find((t) => t.valor === f.temperatura)?.etiqueta ?? f.temperatura });
    }
    if (f.etiqueta) lista.push({ clave: 'etiqueta', texto: `#${f.etiqueta}` });
    return lista;
  });

  /** La petición de lista en vuelo, para poder cancelarla si llega otra. */
  private enVuelo: AbortController | null = null;

  ngOnInit(): void {
    const consulta = this.consulta();
    if (consulta) {
      this.filtro.set(filtroDesdeQuery(consulta));
      this.panelAbierto.set(filtrosExtra(this.filtro()) > 0);
      const pedida = consulta.get('id');
      if (pedida) this.abrir(pedida);
    }
  }

  constructor() {
    void this.cargarOpciones();

    // Sondeo. Se limpia solo cuando el componente muere: sin esto, salir de la vista
    // deja un temporizador pidiendo a la API para siempre.
    const reloj = setInterval(() => {
      void this.cargarLista();
      const id = this.abiertaId();
      if (id) void this.cargarHilo(id);
    }, REFRESCO_MS);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(reloj);
      this.enVuelo?.abort();
    });

    // Al entrar y al cambiar un filtro se recarga, sin esperar al siguiente sondeo, y la URL lo recuerda.
    effect(() => {
      this.filtro();
      void this.cargarLista();
    });
    effect(() => this.sincronizarUrl(this.filtro(), this.abiertaId()));
  }

  protected buscar(e: Event): void {
    const q = (e.target as HTMLInputElement).value;
    this.filtro.update((f) => ({ ...f, q }));
  }

  protected elegirVista(vista: IdVista): void {
    this.filtro.update((f) => ({ ...f, vista }));
  }

  /** Pone o quita (con vacío) uno de los filtros de «Filtros». */
  protected poner(clave: 'evento' | 'ultimo' | 'ventana' | 'temperatura' | 'etiqueta', valor: string): void {
    const limpio = valor.trim();
    this.filtro.update((f) => ({ ...f, [clave]: limpio ? (clave === 'etiqueta' ? limpio.toLowerCase() : limpio) : null }));
  }

  protected quitar(clave: keyof FiltroConversaciones): void {
    this.filtro.update((f) => ({ ...f, [clave]: null }));
  }

  /** Cuántas hay en esa vista, o nada si el backend no lo dijo. */
  protected cuantas(clave: string): number | null {
    return conteo(this.conteos(), clave);
  }

  /** « (3)» detrás de una opción, si se sabe cuántas hay. */
  protected sufijo(clave: string): string {
    const n = conteo(this.conteos(), clave);
    return n === null ? '' : ` (${n})`;
  }

  protected etiqueta(c: Resumen): string | null {
    return etiquetaAtencion(c.atencion);
  }

  protected abrir(id: string): void {
    this.abiertaId.set(id);
    void this.cargarHilo(id);
  }

  protected cerrar(): void {
    this.abiertaId.set(null);
    this.abierta.set(null);
  }

  /** `CONFIRMO` → `Confirmo`. Lo que llega es un identificador, no algo que leer. */
  protected legible(botonId: string): string {
    const limpio = botonId.replace(/[_-]+/g, ' ').toLowerCase().trim();
    return limpio.charAt(0).toUpperCase() + limpio.slice(1);
  }

  /**
   * Aquí había un mapa propio con `ENCOLADO`, `ENTREGADO` y `LEIDO`, un vocabulario que el
   * backend nunca escribió: los estados reales vienen del webhook de Meta (`ACEPTADO`, `SENT`,
   * `DELIVERED`, `READ`, `FAILED`) más los del gate (`RECHAZADO`, `SUPRIMIDO`, `DIFERIDO`).
   * Ninguno coincidía, así que todos caían al `?? estado.toLowerCase()`. La traducción vive
   * ahora en el backend, en un único sitio, y la vista sólo la muestra.
   */
  protected fallido(m: Mensaje): boolean {
    return m.direccion === 'SALIENTE'
      && (m.estado === 'FAILED' || m.estado === 'RECHAZADO' || m.estado === 'SUPRIMIDO');
  }

  /** `["Ana","Dirige tu Vida"]` → `Ana · Dirige tu Vida`. Si no es JSON, se enseña crudo. */
  protected parametros(params: string): string {
    try {
      const valores = JSON.parse(params) as unknown;
      return Array.isArray(valores) ? valores.join(' · ') : params;
    } catch {
      return params;
    }
  }

  private async cargarLista(): Promise<void> {
    // Cancela la petición anterior si sigue en vuelo. Sin esto, escribir en el buscador
    // o un sondeo que se solapa dejan varias peticiones compitiendo, y gana la que llegue
    // última —que no tiene por qué ser la del texto que hay en pantalla—.
    this.enVuelo?.abort();
    const corte = new AbortController();
    this.enVuelo = corte;

    try {
      const url = urlConversaciones(this.filtro());
      const r = await fetch(url, { signal: corte.signal, headers: this.conClave() });
      if (r.status === 401) return this.sesion.expirada();
      if (!r.ok) throw new Error(String(r.status));
      const datos = (await r.json()) as { items: Resumen[]; conteos?: Record<string, number> };
      this.resumenes.set(datos.items ?? []);
      this.conteos.set(datos.conteos ?? {});
      this.error.set(null);
    } catch (e) {
      // Una cancelación nuestra no es un fallo: no se avisa de nada.
      if (e instanceof DOMException && e.name === 'AbortError') {
        return;
      }
      // Un sondeo que falla con datos ya en pantalla tampoco merece un aviso rojo: pasa
      // cada vez que se redespliega y el siguiente intento, doce segundos después, lo
      // arregla solo. El aviso queda para cuando no hay nada que enseñar.
      if (this.resumenes().length === 0) {
        this.error.set('No pudimos cargar las conversaciones. Reintentando…');
      }
    } finally {
      this.cargando.set(false);
    }
  }

  /** Esta pantalla usa fetch y no HttpClient: la clave del panel se pone a mano. */
  private conClave(): HeadersInit {
    const cabecera = this.sesion.cabecera();
    return cabecera ? { Authorization: cabecera } : {};
  }

  /**
   * Eventos y etiquetas para los desplegables. Son de la API de gestión: si está apagada, los
   * filtros siguen funcionando con lo que venga en la URL, solo que sin sugerencias.
   */
  private async cargarOpciones(): Promise<void> {
    try {
      const [eventos, etiquetas] = await Promise.all([
        fetch('/api/admin/eventos', { headers: this.conClave() }).then((r) => (r.ok ? r.json() : [])),
        fetch('/api/admin/contactos/etiquetas', { headers: this.conClave() }).then((r) => (r.ok ? r.json() : [])),
      ]);
      if (Array.isArray(eventos)) {
        this.eventos.set(eventos.map((e: EventoOpcion) => ({ id: e.id, nombre: e.nombre })));
      }
      if (Array.isArray(etiquetas)) {
        this.etiquetasEnUso.set(etiquetas.map((e: { etiqueta: string }) => e.etiqueta));
      }
    } catch {
      /* sin sugerencias: no es un error que merezca aviso */
    }
  }

  /** La URL refleja lo que se ve, sin navegar: así se puede copiar y compartir. */
  private sincronizarUrl(f: FiltroConversaciones, abierta: string | null): void {
    if (!this.location) return;
    const query = new URLSearchParams({ pestana: 'historial', ...queryDesdeFiltro(f) });
    if (abierta) query.set('id', abierta);
    this.location.replaceState('/conversaciones', query.toString());
  }

  private async cargarHilo(id: string): Promise<void> {
    try {
      const r = await fetch(`/api/conversaciones/${id}`, { headers: this.conClave() });
      if (!r.ok) throw new Error(String(r.status));
      this.abierta.set((await r.json()) as Detalle);
    } catch {
      /* el sondeo lo reintenta; no se borra lo que ya está en pantalla */
    }
  }
}
