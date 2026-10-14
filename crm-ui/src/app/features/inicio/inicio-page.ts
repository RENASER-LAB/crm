import { Component, DestroyRef, computed, inject, resource, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api/api';
import { apiBandejaPendientesGet } from '../../core/api/fn/operations/api-bandeja-pendientes-get';
import type { ConversacionBandeja } from '../../core/api/models/conversacion-bandeja';
import {
  EventoAdminResumen,
  EventoDetalle,
  GestionEventos,
} from '../../core/eventos/gestion-eventos';
import { InteresadosApi, etiquetaOrigen } from '../../core/interesados/interesados';
import { hoyEnLima } from '../../core/kpis/kpis';
import { PanelApi, type Periodo } from '../../core/panel/panel.service';
import { SeguimientosApi, vencidos } from '../../core/seguimientos/seguimientos-api';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoDia, formatoFechaHora } from '../../shared/fechas';
import { haceCuanto } from '../../shared/numeros';
import { Icono } from '../../shared/icono';
import {
  cuentaRegresiva,
  elegirProximo,
  fechaLarga,
  horaEnLima,
  instanteLima,
  lineaDelDia,
  proximoDia,
  saludo,
  tarjetasIndicadores,
  type TarjetaIndicador,
} from './inicio-datos';

interface Proximo {
  resumen: EventoAdminResumen;
  /** `null` si el detalle no cargó: se enseña lo que dice la lista. */
  detalle: EventoDetalle | null;
}

/** Cuántas conversaciones que esperan a una persona se ven en Inicio. */
export const MUESTRA_PENDIENTES = 5;
/** Cuántos seguimientos vencidos se ven en Inicio; el resto, en la ficha de cada persona. */
export const MUESTRA_VENCIDOS = 6;

/** Quién es, en una fila: el nombre que tiene en el CRM o su teléfono. */
export function quienEs(c: Pick<ConversacionBandeja, 'contacto' | 'interlocutor'>): string {
  return c.contacto?.nombre?.trim() || `+${c.interlocutor}`;
}

/** Por qué espera, en llano. */
export function porQueEspera(c: Pick<ConversacionBandeja, 'state' | 'responsable'>): string {
  if (c.state === 'PENDIENTE_HUMANO') return 'Pidió una persona';
  if (c.state === 'TOMADA') return c.responsable === 'OTRA_PERSONA' ? 'La tiene otra persona' : 'La tiene la consola';
  return 'Espera respuesta';
}

/**
 * `/inicio`: lo primero que se ve al entrar (specs/004). Un saludo, las 4 cifras de la semana con
 * su variación, y lo que necesita atención: quién espera, los interesados calientes y el próximo
 * evento con sus atajos, todo a la vista sin desplazarse a 1366 × 768 (FR-013).
 *
 * Cada bloque carga por su cuenta: si los indicadores o los interesados fallan (o esa API no
 * existe en un servidor viejo), el resto de la pantalla se ve igual.
 */
@Component({
  selector: 'app-inicio-page',
  imports: [RouterLink, Icono],
  template: `
    <section class="hero" aria-labelledby="saludo">
      <div class="hero-texto">
        @if (nombre()) {
          <p class="saludo-base">{{ saludoBase() }},</p>
          <h1 id="saludo">{{ nombre() }}</h1>
        } @else {
          <h1 id="saludo">{{ saludoBase() }}</h1>
        }
        <p class="linea">{{ linea() }}</p>
      </div>
      <div class="hoy">
        <span class="hoy-titulo">Hoy</span>
        <span class="hoy-fecha"><app-icono nombre="eventos" /> {{ fecha() }}</span>
      </div>
    </section>

    <section class="indicadores" aria-label="Indicadores de los últimos 7 días">
      @if (indicadores.error()) {
        <div class="card sin-cifras">
          <p>Las cifras de la semana no están disponibles ahora.</p>
          <button type="button" (click)="indicadores.reload()">Reintentar</button>
        </div>
      } @else {
        <ul class="kpis">
          @for (t of tarjetas(); track t.clave) {
            <li>
              <a class="card kpi" [routerLink]="t.enlace" [queryParams]="t.queryParams" (click)="abrirTarjeta(t)"
                 [attr.aria-busy]="cargandoIndicadores()">
                <span class="kpi-cabeza">
                  <span class="kpi-icono" [attr.data-tono]="t.tono" aria-hidden="true"><app-icono [nombre]="t.icono" /></span>
                  <span class="kpi-etiqueta">{{ t.etiqueta }}</span>
                </span>
                <span class="kpi-cuerpo">
                  @if (cargandoIndicadores()) {
                    <span class="esqueleto kpi-esqueleto"></span>
                  } @else {
                    <span class="kpi-valor num">{{ t.valor }}</span>
                  }
                  @if (t.variacion; as v) {
                    <span class="kpi-variacion" [attr.data-direccion]="v.direccion">
                      @if (v.direccion !== 'igual') {
                        <app-icono nombre="flecha" class="flecha-variacion" />
                        <span class="sr-only">{{ v.direccion === 'sube' ? 'Sube' : 'Baja' }}</span>
                      }
                      {{ v.texto }}
                    </span>
                  }
                  <span class="kpi-pie">{{ t.pie }}</span>
                  @if (t.detalle) { <span class="kpi-detalle">{{ t.detalle }}</span> }
                </span>
              </a>
            </li>
          }
        </ul>
      }
    </section>

    <section class="atencion" aria-labelledby="t-atencion">
      <h2 id="t-atencion">Lo que necesita tu atención</h2>
      <!-- Seguimientos vencidos de todo el equipo (spec 011, R4). Solo aparece si hay alguno: es un aviso. -->
      @if (listaVencidos(); as v) {
        @if (v.total > 0) {
          <section class="card vencidos" aria-labelledby="t-vencidos">
            <header class="cabeza">
              <h3 id="t-vencidos">Seguimientos vencidos</h3>
              <span class="total num">{{ v.total }}</span>
            </header>
            <ul>
              @for (s of v.items; track s.id) {
                <li>
                  <a class="fila" [routerLink]="s.contacto?.id ? ['/contactos', s.contacto!.id] : '/conversaciones'"
                     [queryParams]="s.contacto?.id ? null : { id: s.conversation_id }" [attr.title]="s.evidencia">
                    <span class="quien">{{ s.contacto?.nombre || 'Persona sin ficha' }}</span>
                    <span class="motivo tarde">Venció {{ hace(s.vencimiento) }}</span>
                    <span class="detalle">{{ s.evidencia }}</span>
                  </a>
                </li>
              }
            </ul>
            @if (v.total > v.items.length) {
              <p class="pie muted">Y {{ v.total - v.items.length }} más. Cada uno se atiende desde la ficha de su persona.</p>
            }
          </section>
        }
      }
      <div class="tres">
        <div class="card lista">
          <header class="cabeza">
            <h3>Conversaciones esperando</h3>
            @if (listaPendientes(); as p) { <span class="total num">{{ p.total }}{{ p.hayMas ? '+' : '' }}</span> }
          </header>
          @if (pendientes.isLoading() && !pendientes.hasValue()) {
            <div class="cargando" aria-label="Cargando conversaciones"><span class="esqueleto"></span><span class="esqueleto"></span></div>
          } @else if (pendientes.error()) {
            <p class="vacio">Sin conexión con el bot: no pudimos ver las conversaciones ahora.</p>
          } @else {
            <ul>
              @for (c of listaPendientes()?.items ?? []; track c.conversation_id) {
                <li>
                  <a class="fila" [routerLink]="'/conversaciones'" [queryParams]="{ id: c.conversation_id }" [attr.title]="quien(c)">
                    <span class="quien">{{ quien(c) }}</span>
                    <span class="motivo">{{ porQue(c) }}</span>
                    <span class="detalle">{{ c.contacto?.nombre ? '+' + c.interlocutor : 'Sin ficha en el CRM' }}</span>
                    <span class="cuando num">{{ hora(c.last_activity ?? null) }}</span>
                  </a>
                  @if (c.contacto?.id; as contactoId) {
                    <a class="ficha" [routerLink]="['/contactos', contactoId]" [attr.aria-label]="'Ficha de ' + quien(c)">Ficha</a>
                  }
                </li>
              } @empty {
                <li class="vacio">Nadie está esperando respuesta.</li>
              }
            </ul>
          }
          <a class="pie" routerLink="/conversaciones">Abrir conversaciones</a>
        </div>

        <div class="card lista">
          <header class="cabeza">
            <h3>Interesados calientes</h3>
            @if (listaCalientes(); as p) { <span class="total num">{{ p.total }}</span> }
          </header>
          @if (calientes.isLoading() && !calientes.hasValue()) {
            <div class="cargando"><span class="esqueleto"></span><span class="esqueleto"></span></div>
          } @else if (calientes.error()) {
            <p class="vacio">No pudimos ver los interesados ahora.</p>
          } @else {
            <ul>
              @for (i of (listaCalientes()?.items ?? []).slice(0, 5); track i.id) {
                <li>
                  <a class="fila" [routerLink]="i.conversacionId ? '/conversaciones' : '/interesados'"
                     [queryParams]="i.conversacionId ? { id: i.conversacionId } : null">
                    <span class="quien">{{ i.nombre || i.telefono }}</span>
                    <span class="motivo">{{ origen(i.origen) }}</span>
                    <span class="detalle">{{ i.evento || 'Sin evento' }}</span>
                    <span class="cuando num">{{ hora(i.ultimoContacto) }}</span>
                  </a>
                  <a class="ficha" [routerLink]="['/contactos', i.id]" [attr.aria-label]="'Ficha de ' + (i.nombre || i.telefono)">Ficha</a>
                </li>
              } @empty {
                <li class="vacio">No hay interesados calientes sin inscribir.</li>
              }
            </ul>
          }
          <a class="pie" routerLink="/interesados">Ver interesados</a>
        </div>

        <section class="card proximo" aria-labelledby="t-proximo">
          <header class="cabeza">
            <h3 id="t-proximo">Próximo evento</h3>
            @if (cuenta(); as c) { <span class="cuenta" [class.ya]="c === 'En curso ahora'">{{ c }}</span> }
          </header>

          @if (proximo.isLoading() && !proximo.hasValue()) {
            <div class="cargando" aria-label="Cargando el próximo evento">
              <span class="esqueleto titulo"></span>
              <span class="esqueleto corto"></span>
              <span class="esqueleto medio"></span>
            </div>
          } @else if (proximo.error()) {
            <div class="vacio">
              <p>No pudimos cargar tus eventos.</p>
              <button type="button" (click)="proximo.reload()">Reintentar</button>
            </div>
          } @else if (prox(); as p) {
            <p class="nombre">{{ p.resumen.nombre }}</p>
            <ul class="meta">
              <li><app-icono nombre="eventos" /> {{ cuandoTexto() }}</li>
              @if (lugar(); as l) { <li><app-icono nombre="lugar" /> {{ l }}</li> }
            </ul>
            <dl class="cifras num">
              <div><dt>Registrados</dt><dd>{{ p.resumen.registrados }}</dd></div>
              <div><dt>Confirmados</dt><dd>{{ p.resumen.confirmados }}</dd></div>
            </dl>
            <div class="acciones">
              <a class="boton-enlace primary" [routerLink]="['/eventos', p.resumen.id]">
                Ver evento <app-icono nombre="flecha" />
              </a>
              @if (p.detalle) {
                <button type="button" class="con-icono" (click)="copiarEnlace(p.detalle)">
                  <app-icono nombre="enlace" /> Copiar enlace de registro
                </button>
              }
              <a class="boton-enlace" routerLink="/escaner"><app-icono nombre="escaner" /> Abrir escáner</a>
            </div>
            @if (aviso(); as a) { <p class="aviso" role="status">{{ a }}</p> }
          } @else {
            <div class="vacio">
              <p>No hay eventos próximos.</p>
              <a class="boton-enlace primary" routerLink="/eventos/nuevo">Crear un evento</a>
            </div>
          }
        </section>
      </div>
    </section>
  `,
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-5); }

    /* ---- saludo: un banner azul suave, como en la referencia */
    .hero {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-4);
      padding: var(--e-5) var(--e-6);
      border: 1px solid var(--borde);
      border-radius: var(--r-lg);
      background: linear-gradient(115deg, var(--azul-suave) 0%, var(--superficie) 75%);
    }
    .saludo-base { margin: 0; color: var(--texto-sec); font-size: var(--fs-md); font-weight: 500; }
    .hero h1 { margin: 0; font-size: var(--fs-2xl); font-weight: 700; letter-spacing: -0.035em; line-height: 1.15; }
    /* Decorativa: fuera del texto, para que no se lea ni ensucie el título. */
    .hero h1::after { content: ' 👋' / ''; }
    .linea { margin: var(--e-2) 0 0; color: var(--texto-sec); font-size: var(--fs-base); }
    .hoy { display: flex; flex-direction: column; align-items: flex-end; gap: var(--e-1); }
    .hoy-titulo { font-size: var(--fs-sm); color: var(--texto-sec); }
    .hoy-fecha { display: flex; align-items: center; gap: var(--e-2); font-weight: 600; }
    .hoy-fecha::first-letter { text-transform: uppercase; }
    .hoy-fecha app-icono { width: 1.1rem; height: 1.1rem; color: var(--acento-texto); }
    @media (max-width: 599px) { .hoy { align-items: flex-start; } }

    /* ---- las 4 tarjetas. Las columnas dependen del ancho del contenido, no de la ventana: con
       el lateral desplegado, a 1250 px quedan unos 900 de contenido. */
    .indicadores, .atencion { container-type: inline-size; }
    .kpis { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-4); grid-template-columns: minmax(0, 1fr); }
    @container (min-width: 520px) { .kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
    @container (min-width: 860px) { .kpis { grid-template-columns: repeat(4, minmax(0, 1fr)); } }
    .kpis li { display: flex; }
    .kpi {
      flex: 1;
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
      padding: var(--e-4) var(--e-5) var(--e-5);
      color: inherit;
      text-decoration: none;
      box-shadow: var(--sombra-1);
      transition: box-shadow var(--t-rapido) var(--curva), border-color var(--t-rapido) var(--curva);
    }
    .kpi:hover { border-color: var(--borde-fuerte); box-shadow: var(--sombra-2); }
    .kpi-cabeza { display: flex; align-items: center; gap: var(--e-3); }
    .kpi-icono {
      flex: none;
      display: grid;
      place-items: center;
      width: 2.5rem;
      height: 2.5rem;
      border-radius: var(--r-md);
      app-icono { width: 1.3rem; height: 1.3rem; }
      &[data-tono='1'] { background: var(--tono-1-fondo); color: var(--tono-1-texto); }
      &[data-tono='2'] { background: var(--tono-2-fondo); color: var(--tono-2-texto); }
      &[data-tono='3'] { background: var(--tono-3-fondo); color: var(--tono-3-texto); }
      &[data-tono='4'] { background: var(--tono-4-fondo); color: var(--tono-4-texto); }
    }
    .kpi-cuerpo { display: flex; flex-direction: column; gap: 0.2rem; min-width: 0; }
    .kpi-etiqueta { font-size: var(--fs-sm); font-weight: 600; color: var(--texto-sec); }
    .kpi-valor { font-size: 1.9rem; font-weight: 700; letter-spacing: -0.03em; line-height: 1.15; }
    .kpi-esqueleto { width: 4rem; height: 2.2rem; }
    .kpi-variacion { display: inline-flex; align-items: center; gap: 0.25rem; font-size: var(--fs-sm); font-weight: 700; }
    .kpi-variacion[data-direccion='sube'] { color: var(--ok-texto); }
    .kpi-variacion[data-direccion='baja'] { color: var(--mal-texto); }
    .kpi-variacion[data-direccion='igual'] { color: var(--texto-sec); }
    .flecha-variacion { width: 1rem; height: 1rem; transform: rotate(-90deg); }
    [data-direccion='baja'] .flecha-variacion { transform: rotate(90deg); }
    .kpi-pie, .kpi-detalle { font-size: var(--fs-xs); color: var(--texto-sec); }
    .kpi-detalle { font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .sin-cifras { display: flex; align-items: center; justify-content: space-between; gap: var(--e-3); padding: var(--e-4) var(--e-5); }
    .sin-cifras p { margin: 0; color: var(--texto-sec); }

    /* ---- lo que necesita atención: tres tarjetas a la vista */
    .atencion h2 { margin: 0 0 var(--e-3); font-size: var(--fs-lg); }
    .tres { display: grid; gap: var(--e-4); }
    @container (min-width: 640px) { .tres { grid-template-columns: repeat(2, minmax(0, 1fr)); } .proximo { grid-column: 1 / -1; } }
    @container (min-width: 900px) { .tres { grid-template-columns: repeat(3, minmax(0, 1fr)); } .proximo { grid-column: auto; } }

    .cabeza { display: flex; align-items: center; justify-content: space-between; gap: var(--e-2); }
    .proximo { padding: var(--e-4); display: flex; flex-direction: column; gap: var(--e-3); }
    .proximo h3 { margin: 0; font-size: var(--fs-base); font-weight: 600; }
    .cuenta {
      padding: 0.15rem 0.6rem; border-radius: var(--r-full); font-size: var(--fs-xs); font-weight: 600;
      background: var(--acento-suave); color: var(--texto); white-space: nowrap;
    }
    .cuenta.ya { background: var(--ok-fondo); color: var(--ok-texto); }
    .nombre { margin: 0; font-size: var(--fs-lg); font-weight: 650; letter-spacing: -0.02em; text-wrap: balance; }
    .meta { list-style: none; margin: 0; padding: 0; display: flex; flex-wrap: wrap; gap: var(--e-2) var(--e-4); color: var(--texto-sec); font-size: var(--fs-sm); }
    .meta li { display: flex; align-items: center; gap: var(--e-2); }
    .meta app-icono { width: 1rem; height: 1rem; }
    .cifras { display: flex; gap: var(--e-6); margin: 0; }
    .cifras dt { font-size: var(--fs-xs); color: var(--texto-sec); }
    .cifras dd { margin: 0; font-size: 1.6rem; font-weight: 650; letter-spacing: -0.03em; line-height: 1.1; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); margin-top: auto; }
    @media (max-width: 520px) { .acciones > * { flex: 1 1 100%; } }
    .aviso { margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); }
    .cargando { display: flex; flex-direction: column; gap: var(--e-3); padding: var(--e-3) 0; }
    .esqueleto.titulo { width: 60%; height: 1.5rem; }
    .esqueleto.corto { width: 40%; }
    .esqueleto.medio { width: 50%; }
    .vacio { display: flex; flex-direction: column; align-items: center; gap: var(--e-3); }
    .vacio p { margin: 0; }

    .pie { font-size: var(--fs-sm); color: var(--texto-sec); text-decoration: none; }
    .pie:hover { color: var(--texto); text-decoration: underline; text-underline-offset: 3px; }
    .lista { display: flex; flex-direction: column; }
    .lista .cabeza { padding: var(--e-3) var(--e-4); border-bottom: 1px solid var(--borde); }
    .lista h3 { margin: 0; font-size: var(--fs-base); font-weight: 600; }
    .total { font-size: var(--fs-sm); font-weight: 600; color: var(--texto-sec); }
    .lista ul { list-style: none; margin: 0; padding: 0; flex: 1; }
    .lista li + li { border-top: 1px solid var(--borde); }
    .lista li:has(.fila) { display: flex; align-items: stretch; }
    .lista li a.fila {
      flex: 1; min-width: 0;
      display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 0.1rem var(--e-3);
      padding: var(--e-3) var(--e-4); color: inherit; text-decoration: none;
    }
    .lista li a.fila:hover, .vencidos a.fila:hover { background: var(--superficie-2); }
    .lista li a.ficha {
      display: flex; align-items: center; padding: 0 var(--e-3);
      font-size: var(--fs-xs); font-weight: 600; color: var(--texto-sec); text-decoration: none;
      border-left: 1px solid var(--borde);
    }
    .lista li a.ficha:hover { color: var(--texto); background: var(--superficie-2); }
    .quien { font-weight: 550; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .motivo { font-size: var(--fs-xs); font-weight: 600; color: var(--aviso-texto); text-align: right; }
    .detalle { font-size: var(--fs-sm); color: var(--texto-sec); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .cuando { font-size: var(--fs-xs); color: var(--texto-ter); text-align: right; }
    .lista .vacio, .lista .cargando { padding: var(--e-5) var(--e-4); }

    /* ---- seguimientos vencidos: una franja a todo lo ancho, en columnas si hay sitio */
    .vencidos { margin-bottom: var(--e-4); display: flex; flex-direction: column; }
    .vencidos .cabeza { padding: var(--e-3) var(--e-4); border-bottom: 1px solid var(--borde); }
    .vencidos h3 { margin: 0; font-size: var(--fs-base); font-weight: 600; }
    .vencidos ul { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(min(17rem, 100%), 1fr)); }
    .vencidos li { display: flex; border-bottom: 1px solid var(--borde); }
    .vencidos a.fila {
      flex: 1; min-width: 0; display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 0.1rem var(--e-3);
      padding: var(--e-3) var(--e-4); color: inherit; text-decoration: none;
    }
    .vencidos .detalle { grid-column: 1 / -1; }
    .motivo.tarde { color: var(--mal-texto); }
    .vencidos .pie { margin: 0; padding: var(--e-3) var(--e-4); }
    .lista .pie { padding: var(--e-3) var(--e-4); border-top: 1px solid var(--borde); }

    .sr-only {
      position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px;
      overflow: hidden; clip-path: inset(50%); white-space: nowrap;
    }
  `,
})
export class InicioPage {
  private readonly api = inject(Api);
  private readonly seguimientos = inject(SeguimientosApi);
  private readonly gestion = inject(GestionEventos);
  private readonly interesados = inject(InteresadosApi);
  private readonly panel = inject(PanelApi);
  private readonly settings = inject(SettingsStore);

  /** El reloj de la pantalla: saludo y cuenta regresiva. Medio minuto de precisión basta. */
  protected readonly ahora = signal(new Date());

  constructor() {
    const reloj = setInterval(() => this.ahora.set(new Date()), 30_000);
    inject(DestroyRef).onDestroy(() => clearInterval(reloj));
  }

  protected readonly proximo = resource<Proximo | null, { elegido: string | null }>({
    params: () => ({ elegido: this.settings.eventoId() }),
    loader: async ({ params }) => {
      const lista = await this.gestion.listar();
      const resumen = elegirProximo(lista, hoyEnLima(), params.elegido);
      if (!resumen) return null;
      const detalle = await this.gestion.detalle(resumen.id).catch(() => null);
      return { resumen, detalle };
    },
  });

  /**
   * Quién espera a una persona, del bot nuevo por el proxy del CRM (spec 011): ya no del chat del
   * bot antiguo, que dejó de recibir mensajes el 13/10.
   */
  protected readonly pendientes = resource({
    loader: () =>
      this.api.invoke(apiBandejaPendientesGet, { muestra: MUESTRA_PENDIENTES }).then((r) => ({
        items: (r?.items ?? []).slice(0, MUESTRA_PENDIENTES),
        total: Number(r?.total ?? r?.items?.length ?? 0),
        hayMas: !!r?.hayMas,
      })),
  });

  /** Los seguimientos abiertos de todo el equipo que ya vencieron. */
  protected readonly vencidosEquipo = resource({
    loader: async () => {
      const pagina = await this.seguimientos.listar({ abiertos: true });
      const todos = vencidos(pagina.items, Date.now());
      return { items: todos.slice(0, MUESTRA_VENCIDOS), total: todos.length };
    },
  });

  protected readonly calientes = resource({
    loader: () => this.interesados.listar({ eventoId: null, temperatura: 'CALIENTE' }),
  });

  /** El periodo de las cifras y los gráficos. El selector llega con los gráficos (T028). */
  protected readonly periodo = signal<Periodo>('SEMANA');

  protected readonly indicadores = resource({
    params: () => ({ periodo: this.periodo() }),
    loader: ({ params }) => this.panel.indicadores(params.periodo),
  });

  /**
   * Lo cargado, o `null`. Un resource en error LANZA al leer `value()`: por eso la vista y las
   * cuentas leen de aquí y nunca del resource directamente.
   */
  protected readonly prox = computed(() => (this.proximo.hasValue() ? this.proximo.value() : null));
  protected readonly listaPendientes = computed(() => (this.pendientes.hasValue() ? this.pendientes.value() : null));
  protected readonly listaCalientes = computed(() => (this.calientes.hasValue() ? this.calientes.value() : null));
  protected readonly listaVencidos = computed(() => (this.vencidosEquipo.hasValue() ? this.vencidosEquipo.value() : null));

  // ---- hero

  protected readonly fecha = computed(() => fechaLarga(this.ahora()));
  protected readonly saludoBase = computed(() => saludo(horaEnLima(this.ahora())));
  /** El nombre tal como se puso en Ajustes. Sin nombre se saluda sin él: no se inventa uno. */
  protected readonly nombre = computed(() => this.settings.staffUsuario().trim());

  private readonly dia = computed(() => {
    const d = this.prox()?.detalle;
    return d ? proximoDia(d.dias, this.ahora()) : null;
  });

  protected readonly linea = computed(() =>
    lineaDelDia(
      this.listaPendientes()?.total ?? null,
      this.dia()?.fecha === hoyEnLima(this.ahora()),
    ),
  );

  // ---- próximo evento

  protected readonly cuenta = computed(() => {
    const d = this.dia();
    return d
      ? cuentaRegresiva(instanteLima(d.fecha, d.inicio), instanteLima(d.fecha, d.fin), this.ahora())
      : null;
  });

  protected readonly cuandoTexto = computed(() => {
    const d = this.dia();
    if (d) return `${formatoDia(d.fecha)} · ${d.inicio.slice(0, 5)} a ${d.fin.slice(0, 5)}`;
    return formatoDia(this.prox()?.resumen.primerDia);
  });

  protected readonly lugar = computed(() => {
    const p = this.prox();
    return p?.detalle?.lugar.sede ?? p?.resumen.sede ?? null;
  });

  protected readonly aviso = signal<string | null>(null);

  protected async copiarEnlace(d: EventoDetalle): Promise<void> {
    try {
      await navigator.clipboard.writeText(`${location.origin}${d.enlaceRegistro}`);
      this.aviso.set('Enlace copiado. Ya puedes pegarlo en WhatsApp.');
    } catch {
      this.aviso.set(`No se pudo copiar. Este es el enlace: ${location.origin}${d.enlaceRegistro}`);
    }
  }

  // ---- indicadores

  protected readonly cargandoIndicadores = computed(() => this.indicadores.isLoading() && !this.indicadores.hasValue());

  protected readonly tarjetas = computed(() =>
    tarjetasIndicadores(this.indicadores.hasValue() ? this.indicadores.value() : null, this.periodo()),
  );

  /** La asistencia abre Métricas con su evento elegido arriba, que es como Métricas sabe cuál mostrar. */
  protected abrirTarjeta(t: TarjetaIndicador): void {
    if (t.eventoId) this.settings.eventoId.set(t.eventoId);
  }

  // ---- listas

  protected hora(iso: string | null): string {
    return formatoFechaHora(iso);
  }

  protected origen(o: string): string {
    return etiquetaOrigen(o);
  }

  protected quien(c: ConversacionBandeja): string {
    return quienEs(c);
  }

  protected porQue(c: ConversacionBandeja): string {
    return porQueEspera(c);
  }

  protected hace(iso: string): string {
    return haceCuanto(iso, this.ahora());
  }
}
