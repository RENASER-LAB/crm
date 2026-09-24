import { HttpClient } from '@angular/common/http';
import { Component, DestroyRef, computed, inject, resource, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import {
  EventoAdminResumen,
  EventoDetalle,
  GestionEventos,
} from '../../core/eventos/gestion-eventos';
import { InteresadosApi, etiquetaOrigen } from '../../core/interesados/interesados';
import { KpisApi, atendidoPorElBot, hoyEnLima, rangoUltimos, textoPorcentaje } from '../../core/kpis/kpis';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoDia, formatoFechaHora } from '../../shared/fechas';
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
} from './inicio-datos';

/** Lo mínimo que se usa de `GET /api/conversaciones`. */
interface ConversacionPendiente {
  id: string;
  telefono: string;
  nombre: string | null;
  evento: string | null;
  ultimoMensaje: string | null;
  ultimaActividad: string | null;
  atencion: 'RESPONDER' | 'PASADO_AL_EQUIPO' | null;
}

interface Proximo {
  resumen: EventoAdminResumen;
  /** `null` si el detalle no cargó: se enseña lo que dice la lista. */
  detalle: EventoDetalle | null;
}

export const URL_PENDIENTES_INICIO = '/api/conversaciones?pendientes=true&size=5';

/**
 * `/inicio`: lo primero que se ve al entrar. Un saludo, el próximo evento con sus atajos, lo
 * que está esperando a una persona y cuatro cifras de la semana.
 *
 * Cada bloque carga por su cuenta: si los KPIs o los interesados fallan (o esa API no existe en
 * un servidor viejo), el resto de la pantalla se ve igual.
 */
@Component({
  selector: 'app-inicio-page',
  imports: [RouterLink, Icono],
  template: `
    <section class="hero" aria-labelledby="saludo">
      <p class="fecha">{{ fecha() }}</p>
      <h1 id="saludo">{{ saludoTexto() }}</h1>
      <p class="linea">{{ linea() }}</p>
    </section>

    <div class="rejilla">
      <section class="card proximo" aria-labelledby="t-proximo">
        <header class="cabeza">
          <h2 id="t-proximo" class="etiqueta">Próximo evento</h2>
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
          <h3 class="nombre">{{ p.resumen.nombre }}</h3>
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

      <section class="semana" aria-labelledby="t-semana">
        <header class="cabeza">
          <h2 id="t-semana" class="etiqueta">Últimos 7 días</h2>
          <a routerLink="/kpis" class="mas">Ver KPIs</a>
        </header>
        @if (kpis.error()) {
          <p class="card vacio">Las cifras de la semana no están disponibles ahora.</p>
        } @else {
          <ul class="tiles">
            @for (t of tiles(); track t.etiqueta) {
              <li class="card tile">
                <span class="n num">{{ t.valor ?? '·' }}</span>
                <span class="l">{{ t.etiqueta }}</span>
              </li>
            }
          </ul>
        }
      </section>
    </div>

    <section class="atencion" aria-labelledby="t-atencion">
      <h2 id="t-atencion">Lo que necesita tu atención</h2>
      <div class="dos">
        <div class="card lista">
          <header class="cabeza">
            <h3>Conversaciones esperando</h3>
            @if (listaPendientes(); as p) { <span class="total num">{{ p.total }}</span> }
          </header>
          @if (pendientes.isLoading() && !pendientes.hasValue()) {
            <div class="cargando"><span class="esqueleto"></span><span class="esqueleto"></span></div>
          } @else if (pendientes.error()) {
            <p class="vacio">No pudimos ver las conversaciones ahora.</p>
          } @else {
            <ul>
              @for (c of listaPendientes()?.items ?? []; track c.id) {
                <li>
                  <a class="fila" [routerLink]="'/conversaciones'" [queryParams]="{ id: c.id }">
                    <span class="quien">{{ c.nombre || c.telefono }}</span>
                    <span class="motivo">{{ c.atencion === 'PASADO_AL_EQUIPO' ? 'Pidió una persona' : 'Espera respuesta' }}</span>
                    <span class="detalle">{{ c.ultimoMensaje || 'Sin texto' }}</span>
                    <span class="cuando num">{{ hora(c.ultimaActividad) }}</span>
                  </a>
                  <a class="ficha" [routerLink]="['/contactos', c.id]" [attr.aria-label]="'Ficha de ' + (c.nombre || c.telefono)">Ficha</a>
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
      </div>
    </section>
  `,
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-6); }

    .hero { padding-top: var(--e-2); max-width: 44rem; }
    .fecha { margin: 0 0 var(--e-1); color: var(--texto-sec); font-size: var(--fs-sm); }
    .fecha::first-letter { text-transform: uppercase; }
    .hero h1 { font-size: var(--fs-2xl); font-weight: 600; letter-spacing: -0.035em; line-height: 1.1; }
    .linea { margin: var(--e-2) 0 0; color: var(--texto-sec); font-size: var(--fs-md); }

    .rejilla { display: grid; gap: var(--e-4); }
    @media (min-width: 960px) { .rejilla { grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr); } }

    .cabeza { display: flex; align-items: center; justify-content: space-between; gap: var(--e-2); }
    .proximo { padding: var(--e-5); display: flex; flex-direction: column; gap: var(--e-4); }
    .cuenta {
      padding: 0.15rem 0.6rem; border-radius: var(--r-full); font-size: var(--fs-xs); font-weight: 600;
      background: var(--acento-suave); color: var(--texto); white-space: nowrap;
    }
    .cuenta.ya { background: var(--ok-fondo); color: var(--ok-texto); }
    .nombre { margin: 0; font-size: var(--fs-lg); font-weight: 620; letter-spacing: -0.02em; text-wrap: balance; }
    .meta { list-style: none; margin: 0; padding: 0; display: flex; flex-wrap: wrap; gap: var(--e-2) var(--e-5); color: var(--texto-sec); font-size: var(--fs-sm); }
    .meta li { display: flex; align-items: center; gap: var(--e-2); }
    .meta app-icono { width: 1rem; height: 1rem; }
    .cifras { display: flex; gap: var(--e-6); margin: 0; }
    .cifras dt { font-size: var(--fs-xs); color: var(--texto-sec); }
    .cifras dd { margin: 0; font-size: 1.75rem; font-weight: 620; letter-spacing: -0.03em; line-height: 1.1; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); margin-top: auto; }
    @media (max-width: 520px) { .acciones > * { flex: 1 1 100%; } }
    .aviso { margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); }
    .cargando { display: flex; flex-direction: column; gap: var(--e-3); padding: var(--e-3) 0; }
    .esqueleto.titulo { width: 60%; height: 1.5rem; }
    .esqueleto.corto { width: 40%; }
    .esqueleto.medio { width: 50%; }
    .vacio { display: flex; flex-direction: column; align-items: center; gap: var(--e-3); }
    .vacio p { margin: 0; }

    .semana { display: flex; flex-direction: column; gap: var(--e-3); }
    .mas, .pie { font-size: var(--fs-sm); color: var(--texto-sec); text-decoration: none; }
    .mas:hover, .pie:hover { color: var(--texto); text-decoration: underline; text-underline-offset: 3px; }
    .tiles { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--e-3); flex: 1; }
    .tile { padding: var(--e-4); display: flex; flex-direction: column; justify-content: space-between; gap: var(--e-2); min-height: 6rem; }
    .tile .n { font-size: 1.75rem; font-weight: 620; letter-spacing: -0.03em; line-height: 1; }
    .tile .l { font-size: var(--fs-sm); color: var(--texto-sec); }

    .atencion h2 { margin-bottom: var(--e-3); }
    .dos { display: grid; gap: var(--e-4); }
    @media (min-width: 760px) { .dos { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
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
    .lista li a.fila:hover { background: var(--superficie-2); }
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
    .lista .pie { padding: var(--e-3) var(--e-4); border-top: 1px solid var(--borde); }
  `,
})
export class InicioPage {
  private readonly http = inject(HttpClient);
  private readonly gestion = inject(GestionEventos);
  private readonly interesados = inject(InteresadosApi);
  private readonly kpisApi = inject(KpisApi);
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

  protected readonly pendientes = resource({
    loader: () =>
      firstValueFrom(
        this.http.get<{ items?: ConversacionPendiente[]; total?: number }>(URL_PENDIENTES_INICIO),
      ).then((r) => ({ items: r?.items ?? [], total: Number(r?.total ?? r?.items?.length ?? 0) })),
  });

  protected readonly calientes = resource({
    loader: () => this.interesados.listar({ eventoId: null, temperatura: 'CALIENTE' }),
  });

  protected readonly kpis = resource({
    params: () => ({ eventoId: this.settings.eventoId(), ...rangoUltimos(7) }),
    loader: ({ params }) => this.kpisApi.leer(params),
  });

  /**
   * Lo cargado, o `null`. Un resource en error LANZA al leer `value()`: por eso la vista y las
   * cuentas leen de aquí y nunca del resource directamente.
   */
  protected readonly prox = computed(() => (this.proximo.hasValue() ? this.proximo.value() : null));
  protected readonly listaPendientes = computed(() => (this.pendientes.hasValue() ? this.pendientes.value() : null));
  protected readonly listaCalientes = computed(() => (this.calientes.hasValue() ? this.calientes.value() : null));

  // ---- hero

  protected readonly fecha = computed(() => fechaLarga(this.ahora()));

  protected readonly saludoTexto = computed(() => {
    const nombre = this.settings.staffUsuario().trim().split(/\s+/)[0];
    const base = saludo(horaEnLima(this.ahora()));
    return nombre ? `${base}, ${nombre}` : base;
  });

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

  // ---- semana

  protected readonly tiles = computed(() => {
    const k = this.kpis.hasValue() ? this.kpis.value() : null;
    return [
      { etiqueta: 'Conversaciones nuevas', valor: k?.embudo.conversacionesIniciadas },
      { etiqueta: 'Inscritos', valor: k?.embudo.inscritos },
      { etiqueta: 'Confirmados', valor: k?.embudo.confirmados },
      {
        etiqueta: 'Resuelto por el bot',
        valor: k ? textoPorcentaje(atendidoPorElBot(k.bot.fallbacks, k.bot.entrantesTexto)) : undefined,
      },
    ];
  });

  // ---- listas

  protected hora(iso: string | null): string {
    return formatoFechaHora(iso);
  }

  protected origen(o: string): string {
    return etiquetaOrigen(o);
  }
}
