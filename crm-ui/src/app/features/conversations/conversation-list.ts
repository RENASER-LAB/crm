import { Component, DestroyRef, computed, effect, inject, signal } from '@angular/core';
import { DatePipe, Location } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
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
import { Responder } from './responder';
import { ResumenIaPanel } from './resumen-ia';
import { urlBandejaIndependiente } from './bandeja-independiente';

/**
 * Monitor de conversaciones de WhatsApp: `/conversaciones`.
 *
 * <p>Un número en la Cloud API de Meta **no tiene bandeja de entrada**: no sale en WhatsApp
 * Manager, no sale en Business Suite, y la app de WhatsApp Business no puede instalarse sin sacar
 * el número de la API. Los mensajes se guardaban bien desde el principio; nadie podía leerlos.
 *
 * Se contesta desde el pie del hilo (`Responder`, en su propio archivo): solo texto y solo con
 * la ventana de 24 h abierta. Con la ventana cerrada hace falta una plantilla aprobada; eso es otra
 * entrega.
 *
 * Se refresca sola cada 12 s, en la lista y en el hilo abierto. Nada de WebSockets: para
 * cuarenta personas el sondeo es más simple de operar y más fácil de depurar.
 *
 * `?id=<conversación>` la abre directamente: así llega desde `/interesados`.
 *
 * Los filtros viven en la URL (`?vista=pendientes&evento=<id>&etiqueta=vip`…): un enlace abre la
 * bandeja ya filtrada. Arriba, las vistas con cuántas hay en cada una; en «Filtros», el evento,
 * quién escribió último, la ventana, la temperatura y la etiqueta. Todo se filtra en el servidor.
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
  selector: 'app-conversation-list',
  imports: [DatePipe, RouterLink, Responder, ResumenIaPanel],
  template: `
    <section class="monitor" [class.conAbierta]="abierta() !== null">
      <!-- ------------------------------------------------ panel izquierdo -->
      <aside class="lista">
        <header>
          <h1>Conversaciones</h1>
          @if (bandejaNueva; as url) {
            <a class="bandeja-nueva" [href]="url" target="_blank" rel="noopener">Abrir bandeja de atención</a>
          }
          <input type="search" [value]="filtro().q" (input)="buscar($event)"
                 placeholder="Nombre o teléfono" aria-label="Buscar conversación" />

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
          <p class="aviso malo">{{ e }}</p>
        } @else if (resumenes().length === 0) {
          <p class="aviso">{{ cargando() ? 'Cargando…' : vacio() }}</p>
        }

        <ul>
          @for (c of resumenes(); track c.id) {
            <li>
              <button type="button" [class.activa]="c.id === abiertaId()" (click)="abrir(c.id)">
                <span class="fila">
                  <span class="titulo">{{ c.nombre ?? c.telefono }}</span>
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
                <span class="pie">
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
      <article class="hilo">
        @if (abierta(); as d) {
          <header>
            <button type="button" class="volver" (click)="cerrar()">‹ Conversaciones</button>
            <h2>{{ d.nombre ?? d.telefono }}</h2>
            <p class="meta">
              <span class="numero">{{ d.telefono }}</span>
              @if (d.evento) { · {{ d.evento }} }
              @if (d.estadoAsistente) { · {{ d.estadoAsistente }} }
              @if (d.contactoId) {
                · <a class="ficha" [routerLink]="['/contactos', d.contactoId]">Ver ficha</a>
              }
            </p>
            <p class="ventana" [class.abierta]="d.ventanaAbierta">
              @if (d.ventanaAbierta) {
                Ventana abierta — se le puede escribir texto libre
                @if (d.ventanaExpiraEn) { hasta {{ d.ventanaExpiraEn | date: 'short' }} }
              } @else {
                Ventana cerrada — sólo se le puede mandar una plantilla aprobada
              }
            </p>
          </header>
          <app-resumen-ia [conversacionId]="d.id" />

          <ol class="mensajes">
            @for (m of d.mensajes; track m.id) {
              <li [class.saliente]="m.direccion === 'SALIENTE'" [class.fallido]="fallido(m)">
                <div class="burbuja">
                  @if (m.plantilla) {
                    <span class="etiqueta">{{ m.etiqueta ?? m.plantilla }}</span>
                  }
                  <!-- Una opción de menú ya trae su título en el texto («[Próximos eventos]»);
                       el id sólo se enseña cuando no hay nada mejor, como en los botones de plantilla. -->
                  @if (m.botonId && !m.texto) {
                    <span class="boton">✓ {{ legible(m.botonId) }}</span>
                  }
                  @if (m.texto) {
                    <p class="texto">{{ m.texto }}</p>
                  } @else if (!m.botonId && !m.plantilla) {
                    <p class="texto vacio">{{ m.tipo ?? 'mensaje' }}</p>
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
                  <span class="hora">
                    {{ m.creadoEn | date: 'short' }}
                    @if (m.direccion === 'SALIENTE' && m.estadoLegible) {
                      · {{ m.estadoLegible }}
                    }
                  </span>
                </div>
              </li>
            }
          </ol>
          <app-responder [conversacion]="d" (enviado)="abrir(d.id)" />
        } @else {
          <p class="vacio-hilo">Elige una conversación para ver el hilo.</p>
        }
      </article>
    </section>
  `,
  styles: `
    :host { display: block; }

    .monitor {
      display: grid;
      grid-template-columns: minmax(260px, 340px) 1fr;
      gap: 16px;
      align-items: start;
    }

    .lista, .hilo {
      background: var(--superficie, #fff);
      border: 1px solid var(--linea, #e4e4e7);
      border-radius: 14px;
      overflow: hidden;
    }

    .bandeja-nueva { display: inline-block; margin: 0 0 8px; font-size: 14px; }
    .lista header { padding: 14px 14px 10px; border-bottom: 1px solid var(--linea, #e4e4e7); }
    .lista h1 { margin: 0 0 10px; font-size: 18px; letter-spacing: -.02em; }

    .lista header > input[type='search'] {
      width: 100%;
      min-height: 44px;
      padding: 0 10px;
      border: 1px solid var(--linea, #d4d4d8);
      border-radius: 9px;
      background: transparent;
      color: inherit;
      font: inherit;
    }

    .lista ul { list-style: none; margin: 0; padding: 0; max-height: 70dvh; overflow-y: auto; }

    .lista ul button {
      display: grid;
      gap: 3px;
      width: 100%;
      padding: 11px 14px;
      border: 0;
      border-bottom: 1px solid var(--linea, #f0f0f2);
      background: transparent;
      color: inherit;
      font: inherit;
      text-align: left;
      cursor: pointer;
    }

    .lista ul button:hover { background: var(--hover, #f7f7f8); }
    .lista ul button.activa { background: var(--activo, #eef4ff); }

    .fila { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
    .titulo { font-weight: 650; font-size: 14px; }

    /* El contador no es «sin leer» de verdad: es «cuántas veces escribió desde que le
       respondimos». Por eso es rojo — es una deuda, no una novedad. */
    .vistas, .mas-filtros {
      display: flex;
      gap: var(--e-2);
      margin-top: var(--e-2);
      overflow-x: auto;
      scrollbar-width: none;
    }
    .mas-filtros { flex-wrap: wrap; }
    .vistas .chip, .mas-filtros .chip { flex: none; }
    .chip.puesto { background: var(--acento-suave); border-color: transparent; }

    .panel-filtros {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: var(--e-2);
      margin-top: var(--e-3);
    }
    .panel-filtros label { display: grid; gap: 2px; min-width: 0; }
    .panel-filtros select, .panel-filtros input { width: 100%; min-width: 0; font-size: var(--fs-sm); }

    .caliente {
      padding: 1px 6px;
      border-radius: 999px;
      background: var(--mal-fondo);
      color: var(--mal-texto);
      font-weight: 700;
    }
    .tag {
      padding: 1px 6px;
      border-radius: 999px;
      background: var(--c-100);
      color: var(--texto-sec);
    }
    .ficha { color: var(--acento-texto); font-weight: 600; }

    /* A diferencia de «ventana cerrada», esto pide que alguien actúe. */
    .atencion {
      margin-left: 6px;
      padding: 1px 6px;
      border-radius: 999px;
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      font-size: 14px;
      font-weight: 700;
    }

    .pendientes {
      flex: 0 0 auto;
      min-width: 20px;
      padding: 1px 6px;
      border-radius: 999px;
      background: var(--alerta);
      color: #fff;
      font-size: 14px;
      font-weight: 700;
      text-align: center;
    }

    .previo {
      font-size: 14px;
      color: var(--tenue, var(--texto-sec));
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .flecha { color: var(--texto-ter); }
    .pie { font-size: 14px; color: var(--tenue, var(--texto-sec)); display: flex; flex-wrap: wrap; gap: 6px; }
    .cerrada { color: var(--ambar-texto); }

    .hilo { display: flex; flex-direction: column; min-height: 60dvh; }
    .hilo header { padding: 14px 16px; border-bottom: 1px solid var(--linea, #e4e4e7); }
    .hilo h2 { margin: 0; font-size: 17px; letter-spacing: -.02em; }
    .meta { margin: 3px 0 0; font-size: 14px; color: var(--tenue, var(--texto-sec)); }
    .numero { font-variant-numeric: tabular-nums; }

    .ventana {
      margin: 9px 0 0;
      padding: 6px 9px;
      border-radius: 8px;
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      font-size: 14px;
      font-weight: 600;
    }

    .ventana.abierta { background: var(--ok-fondo); color: var(--ok-texto); }

    .volver { display: none; }

    .mensajes {
      list-style: none;
      margin: 0;
      padding: 14px 16px;
      display: flex;
      flex-direction: column;
      gap: 9px;
      overflow-y: auto;
      max-height: 62dvh;
    }

    .mensajes li { display: flex; }
    .mensajes li.saliente { justify-content: flex-end; }

    .burbuja {
      max-width: min(76%, 520px);
      display: grid;
      gap: 3px;
      padding: 8px 11px;
      border-radius: 12px;
      background: var(--entrante, #f1f5f9);
      font-size: 14px;
      line-height: 1.45;
    }

    li.saliente .burbuja { background: var(--saliente, #dcf8c6); }

    /* El nombre de la plantilla se enseña a propósito: ni la app de WhatsApp Business lo daba,
       y es lo que permite ver de un vistazo qué se disparó y si era lo correcto. */
    .etiqueta {
      font-size: 14px;
      font-weight: 700;
      letter-spacing: .04em;
      text-transform: uppercase;
      color: var(--texto-sec);
    }

    .boton { font-weight: 650; color: var(--ok-texto); }
    .texto { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
    .texto.vacio { color: var(--texto-ter); font-style: italic; }

    /* Los parámetros con los que se mandó, tal como se guardaron al enviar. */
    .params {
      margin: 4px 0 0;
      font-size: 14px;
      color: var(--texto-sec);
      overflow-wrap: anywhere;
    }

    /* Un envío que no salió no puede parecerse a uno que sí. */
    .fallido .burbuja {
      background: var(--mal-fondo);
      border: 1px solid var(--mal-fondo);
    }

    .motivo {
      margin: 4px 0 0;
      font-size: 14px;
      color: var(--peligro);
      overflow-wrap: anywhere;
    }

    .flow {
      margin: 2px 0 0;
      padding: 6px 8px;
      border-radius: 7px;
      background: rgb(0 0 0 / 5%);
      font-size: 14px;
      overflow-x: auto;
    }

    .hora { font-size: 14px; color: var(--tenue, var(--texto-sec)); }

    .aviso { padding: 14px; font-size: 14px; color: var(--tenue, var(--texto-sec)); }
    .aviso.malo { color: var(--peligro); font-weight: 600; }
    .vacio-hilo { margin: auto; color: var(--tenue, var(--texto-sec)); font-size: 14px; }

    /* En el móvil no caben dos paneles: se ve la lista, y al abrir una conversación
       se ve el hilo con un botón para volver. Se mira desde el teléfono durante el evento. */
    @media (max-width: 760px) {
      .monitor { grid-template-columns: 1fr; }
      .monitor.conAbierta .lista { display: none; }
      .monitor:not(.conAbierta) .hilo { display: none; }
      .volver {
        display: inline-block;
        margin: 0 0 8px;
        padding: 0;
        border: 0;
        background: transparent;
        color: var(--acento-texto);
        font: inherit;
        cursor: pointer;
      }
      .mensajes { max-height: none; }
    }
  `,
})
export class ConversationList {
  private readonly sesion = inject(Sesion);
  /** Enlace a la bandeja independiente; null mientras no se configure. */
  protected readonly bandejaNueva = urlBandejaIndependiente();
  protected readonly resumenes = signal<Resumen[]>([]);
  protected readonly abierta = signal<Detalle | null>(null);
  protected readonly abiertaId = signal<string | null>(null);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);

  protected readonly vistas = VISTAS;
  protected readonly ultimos = ULTIMOS;
  protected readonly ventanas = VENTANAS;
  protected readonly temperaturas = TEMPERATURAS_CONV;

  private readonly ruta = inject(ActivatedRoute, { optional: true });
  private readonly location = inject(Location, { optional: true });

  /** Los filtros, leídos de la URL al entrar. */
  protected readonly filtro = signal<FiltroConversaciones>(
    this.ruta ? filtroDesdeQuery(this.ruta.snapshot.queryParamMap) : FILTRO_VACIO,
  );
  protected readonly conteos = signal<Record<string, number>>({});
  protected readonly panelAbierto = signal(filtrosExtra(this.filtro()) > 0);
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

  constructor() {
    void this.cargarLista();

    const pedida = this.ruta?.snapshot.queryParamMap.get('id');
    if (pedida) this.abrir(pedida);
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

    // Al cambiar un filtro se recarga, sin esperar al siguiente sondeo, y la URL lo recuerda.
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
    const query = new URLSearchParams(queryDesdeFiltro(f));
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
