import { Component, DestroyRef, effect, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { ActivatedRoute } from '@angular/router';
import { Sesion } from '../../core/auth/sesion';
import { Responder } from './responder';
import { ResumenIaPanel } from './resumen-ia';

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
  imports: [DatePipe, Responder, ResumenIaPanel],
  template: `
    <section class="monitor" [class.conAbierta]="abierta() !== null">
      <!-- ------------------------------------------------ panel izquierdo -->
      <aside class="lista">
        <header>
          <h1>Conversaciones</h1>
          <input type="search" [value]="busqueda()" (input)="buscar($event)"
                 placeholder="Nombre o teléfono" aria-label="Buscar conversación" />
          <label class="solo-pendientes">
            <input type="checkbox" [checked]="soloPendientes()" (change)="filtrarPendientes($event)" />
            Solo las que necesitan respuesta
          </label>
        </header>

        @if (error(); as e) {
          <p class="aviso malo">{{ e }}</p>
        } @else if (resumenes().length === 0) {
          <p class="aviso">{{ cargando() ? 'Cargando…'
            : soloPendientes() ? 'Nadie espera respuesta ahora mismo.' : 'No hay conversaciones todavía.' }}</p>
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

    .lista header { padding: 14px 14px 10px; border-bottom: 1px solid var(--linea, #e4e4e7); }
    .lista h1 { margin: 0 0 10px; font-size: 18px; letter-spacing: -.02em; }

    .lista input:not([type='checkbox']) {
      width: 100%;
      min-height: 38px;
      padding: 0 10px;
      border: 1px solid var(--linea, #d4d4d8);
      border-radius: 9px;
      background: transparent;
      color: inherit;
      font: inherit;
    }

    .lista ul { list-style: none; margin: 0; padding: 0; max-height: 70dvh; overflow-y: auto; }

    .lista button {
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

    .lista button:hover { background: var(--hover, #f7f7f8); }
    .lista button.activa { background: var(--activo, #eef4ff); }

    .fila { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
    .titulo { font-weight: 650; font-size: 14px; }

    /* El contador no es «sin leer» de verdad: es «cuántas veces escribió desde que le
       respondimos». Por eso es rojo — es una deuda, no una novedad. */
    .solo-pendientes {
      display: flex;
      align-items: center;
      gap: 6px;
      margin-top: 8px;
      font-size: 13px;
      color: var(--tenue, #6b7280);
    }

    /* A diferencia de «ventana cerrada», esto pide que alguien actúe. */
    .atencion {
      margin-left: 6px;
      padding: 1px 6px;
      border-radius: 999px;
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      font-size: 11px;
      font-weight: 700;
    }

    .pendientes {
      flex: 0 0 auto;
      min-width: 20px;
      padding: 1px 6px;
      border-radius: 999px;
      background: var(--alerta);
      color: #fff;
      font-size: 11px;
      font-weight: 700;
      text-align: center;
    }

    .previo {
      font-size: 12.5px;
      color: var(--tenue, #6b7280);
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .flecha { color: var(--texto-ter); }
    .pie { font-size: 11px; color: var(--tenue, #9ca3af); display: flex; gap: 6px; }
    .cerrada { color: var(--ambar-texto); }

    .hilo { display: flex; flex-direction: column; min-height: 60dvh; }
    .hilo header { padding: 14px 16px; border-bottom: 1px solid var(--linea, #e4e4e7); }
    .hilo h2 { margin: 0; font-size: 17px; letter-spacing: -.02em; }
    .meta { margin: 3px 0 0; font-size: 12.5px; color: var(--tenue, #6b7280); }
    .numero { font-variant-numeric: tabular-nums; }

    .ventana {
      margin: 9px 0 0;
      padding: 6px 9px;
      border-radius: 8px;
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      font-size: 12px;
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
      font-size: 13.5px;
      line-height: 1.45;
    }

    li.saliente .burbuja { background: var(--saliente, #dcf8c6); }

    /* El nombre de la plantilla se enseña a propósito: ni la app de WhatsApp Business lo daba,
       y es lo que permite ver de un vistazo qué se disparó y si era lo correcto. */
    .etiqueta {
      font-size: 10.5px;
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
      font-size: 12px;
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
      font-size: 12px;
      color: var(--peligro);
      overflow-wrap: anywhere;
    }

    .flow {
      margin: 2px 0 0;
      padding: 6px 8px;
      border-radius: 7px;
      background: rgb(0 0 0 / 5%);
      font-size: 11px;
      overflow-x: auto;
    }

    .hora { font-size: 10.5px; color: var(--tenue, #9ca3af); }

    .aviso { padding: 14px; font-size: 13px; color: var(--tenue, #6b7280); }
    .aviso.malo { color: var(--peligro); font-weight: 600; }
    .vacio-hilo { margin: auto; color: var(--tenue, #9ca3af); font-size: 13.5px; }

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
  protected readonly resumenes = signal<Resumen[]>([]);
  protected readonly abierta = signal<Detalle | null>(null);
  protected readonly abiertaId = signal<string | null>(null);
  protected readonly busqueda = signal('');
  protected readonly soloPendientes = signal(false);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);

  /** La petición de lista en vuelo, para poder cancelarla si llega otra. */
  private enVuelo: AbortController | null = null;

  constructor() {
    void this.cargarLista();

    const pedida = inject(ActivatedRoute, { optional: true })?.snapshot.queryParamMap.get('id');
    if (pedida) this.abrir(pedida);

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

    // Al cambiar la búsqueda se recarga, sin esperar al siguiente sondeo.
    effect(() => {
      this.busqueda();
      this.soloPendientes();
      void this.cargarLista();
    });
  }

  protected buscar(e: Event): void {
    this.busqueda.set((e.target as HTMLInputElement).value);
  }

  protected filtrarPendientes(e: Event): void {
    this.soloPendientes.set((e.target as HTMLInputElement).checked);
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
      const url = urlLista(this.busqueda(), this.soloPendientes());
      const r = await fetch(url, { signal: corte.signal, headers: this.conClave() });
      if (r.status === 401) return this.sesion.expirada();
      if (!r.ok) throw new Error(String(r.status));
      const datos = (await r.json()) as { items: Resumen[] };
      this.resumenes.set(datos.items ?? []);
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
