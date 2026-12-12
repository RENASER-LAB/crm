import {
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Location } from '@angular/common';
import { RouterLink } from '@angular/router';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { CuentaDeRed } from '../../core/api/models/cuenta-de-red';
import { BandejaApi, ConversacionBandejaApi, MensajeBandeja, PaseEnLista, falloDe } from '../../core/conversaciones/bandeja-api';
import {
  FILTRO_BANDEJA_VACIO,
  FiltroBandeja,
  IdVistaBandeja,
  TotalesBandeja,
  VISTAS_BANDEJA,
  avisoDeEscondidas,
  consultaBandeja,
  filtroBandejaDesdeQuery,
  nombreDelAlcance,
  queryDesdeFiltroBandeja,
  soloDigitos,
  textoVacioBandeja,
  textoVacioDeAlcance,
} from '../../core/conversaciones/filtros';
import { formatoFechaHora, formatoHora } from '../../shared/fechas';
import { haceCuanto } from '../../shared/numeros';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { Numero, NumerosApi, etiquetaNumero, numeroLegible } from '../../core/numeros/numeros-api';
import { RedesAutoApi } from '../../core/redes-auto/redes-auto-api';
import type { Regla } from '../../core/redes-auto/tipos';
import {
  FILTRO_RED,
  NOMBRE_CANAL,
  canalDe,
  chipDeRed,
  esDeRed,
  motivoVentanaDeRed,
  vinoDe,
} from '../redes/automatizaciones/conversacion-red';
import { iconoDeRed } from '../redes/automatizaciones/red-icono';
import { textoDeMotivo } from '../../core/conversaciones/pase-api';
import { AtencionConversacion } from './atencion';
import { demorada, duracionEspera, minutosEsperando } from './avisos';
import { ConversacionAbierta } from './conversacion-abierta';
import { PaseHumanoTarjeta } from './pase-humano';
import { ScorecardChip } from './scorecard-chip';
import { MedioMensaje } from './medio-mensaje';
import { Responder } from './responder';
import {
  atendidaDesdeCelular,
  autorMensaje,
  esEco,
  esImportado,
  cuerpoMensaje,
  leyendaDeMedio,
  estadoConversacion,
  estadoEntrega,
  etiquetaPostulante,
  etiquetaResponsable,
  opcionesMensaje,
  rotuloPlantilla,
  telefonoLegible,
  textoDeFallo,
  ventanaAbierta,
} from './presentacion';

/** Cada cuánto se refrescan la lista y el hilo: lo mismo que el contador (SC-005). */
export const SONDEO_BANDEJA_MS = 5_000;

type Lector = { get(nombre: string): string | null };

/**
 * Pestaña «Bandeja» de Conversaciones (spec 011): el bot nuevo, por `/api/bandeja/**` del CRM.
 *
 * La misma pantalla de siempre —lista a la izquierda, hilo a la derecha, el esqueleto `cv-*` que
 * comparte con «Historial»— con lo que solo tenía la bandeja aparte: vistas por estado y
 * «Postulantes», «Cargar más», historial paginado, estado de entrega de cada mensaje, avisos, y
 * en la cabecera del hilo tomar, devolver y resolver. Sin segundo inicio de sesión: el CRM habla con
 * el bot en nombre de «Consola del equipo».
 *
 * Se refresca cada 5 s con la pestaña visible, salvo mientras hay una acción en curso o incierta
 * (la bandeja aparte hacía lo mismo). Los mensajes nuevos no mueven el hilo mientras alguien
 * escribe o lee más arriba: aparece «2 mensajes nuevos · Ver».
 */
@Component({
  selector: 'app-bandeja-conversaciones',
  imports: [RouterLink, Etiqueta, AtencionConversacion, PaseHumanoTarjeta, Responder, ScorecardChip, MedioMensaje],
  providers: [ConversacionAbierta],
  template: `
    <section class="cv-monitor" [class.con-abierta]="!!abierta.conversacion()">
      <!-- ------------------------------------------------ lista -->
      <div class="cv-panel cv-lista">
        <header class="cv-cabecera">
          <input type="search" class="cv-buscar" inputmode="tel" [value]="filtro().q" (input)="buscar($event)"
                 placeholder="Buscar por teléfono" aria-label="Buscar por teléfono" />
          <div class="cv-chips" role="group" aria-label="Qué conversaciones ver">
            @for (v of vistas; track v.id) {
              <button type="button" class="chip" [class.activo]="filtro().vista === v.id"
                      [attr.aria-pressed]="filtro().vista === v.id" (click)="elegir(v.id)">
                {{ v.etiqueta }}
                @if (v.id === 'esperan' && atencionPendiente.total() > 0) {
                  <span class="num">{{ atencionPendiente.total() > 99 ? '99+' : atencionPendiente.total() }}</span>
                }
              </button>
            }
          </div>
          <label class="filtro-red">
            <span class="sr-only">Red</span>
            <select aria-label="Red" (change)="elegirRed($any($event.target).value)">
              @for (r of redes; track r.valor) {
                <option [value]="r.valor" [selected]="r.valor === redFiltro()">{{ r.etiqueta }}</option>
              }
            </select>
          </label>
          @if (cuentasDeLaRed().length > 0) {
            <label class="filtro-red">
              <span class="sr-only">Cuenta</span>
              <select aria-label="Cuenta" (change)="elegirCuenta($any($event.target).value)">
                <option value="" [selected]="!cuentaFiltro()">Todas las cuentas de {{ nombreRedElegida() }}</option>
                @for (k of cuentasDeLaRed(); track k.id) {
                  <option [value]="k.id" [selected]="k.id === cuentaFiltro()">&#64;{{ k.usuario }}</option>
                }
              </select>
            </label>
          }
          @if (numeros().length > 1 && (!redFiltro() || redFiltro() === 'whatsapp')) {
            <label class="filtro-red">
              <span class="sr-only">Número de WhatsApp</span>
              <select aria-label="Número de WhatsApp" (change)="elegirNumero($any($event.target).value)">
                <option value="" [selected]="!numeroFiltro()">Todos los números</option>
                @for (n of numeros(); track n.id) {
                  <option [value]="n.id" [selected]="n.id === numeroFiltro()">{{ etiquetaDe(n) }}</option>
                }
              </select>
            </label>
          }
          @if (digitosBuscados(); as d) {
            <p class="buscando">Buscando «{{ d }}» en todas las conversaciones.</p>
          }
        </header>

        @if (errorLista(); as e) {
          <p class="cv-nota mala" role="alert">{{ e }}</p>
        } @else if (conversaciones().length === 0) {
          <p class="cv-nota">{{ cargando() ? 'Cargando conversaciones…' : vacio() }}</p>
        } @else if (visibles().length === 0) {
          <p class="cv-nota">Ninguna de las conversaciones cargadas es de {{ nombreAlcance() ?? 'esa red' }}. Prueba con «Todas».</p>
        } @else if (avisoLista(); as a) {
          <p class="cv-nota">{{ a }}</p>
        }
        @if (avisoEscondidas(); as e) {
          <p class="cv-nota escondidas" role="status">
            {{ e }}
            <button type="button" class="ver-todas" (click)="elegir('todas')">Ver todas</button>
          </p>
        }

        <ul class="cv-filas" aria-label="Conversaciones de la bandeja">
          @for (c of visibles(); track c.conversation_id) {
            <li>
              <button type="button" class="cv-fila" [class.activa]="c.conversation_id === abiertaId()"
                      [attr.aria-current]="c.conversation_id === abiertaId() ? 'true' : null" (click)="abrir(c)">
                <span class="cv-fila-linea">
                  <span class="cv-fila-titulo" [title]="nombre(c)">{{ nombre(c) }}</span>
                  <span class="cv-hora">{{ hace(c.last_activity) }}</span>
                </span>
                <span class="cv-fila-pie">
                  @if (chip(c); as ch) { <app-etiqueta [texto]="ch.texto" tono="acento" [icono]="icono(ch.canal)" /> }
                  <app-etiqueta [texto]="estado(c).texto" [tono]="estado(c).tono" />
                  @if (postulante(c); as po) { <app-etiqueta class="postulante" [texto]="po" tono="info" /> }
                  @if (c.pase; as p) { <app-etiqueta class="motivo-pase" [texto]="motivoPase(p)" tono="aviso" /> }
                  <app-scorecard-chip [conversacionId]="c.conversation_id" [compacto]="true" />
                  @if (desdeCelular(c)) { <app-etiqueta texto="Atendida desde el celular" tono="info" /> }
                  @if (numeroDe(c); as nd) { <app-etiqueta class="numero-chat" [texto]="nd" tono="neutro" /> }
                  @if (c.state === 'TOMADA' && responsable(c); as r) { <span>{{ r }}</span> }
                  @if (esDemorada(c)) { <span class="demorada">Espera hace {{ espera(c) }}</span> }
                  @if (c.contacto?.nombre) { <span class="tel">{{ telefono(c) }}</span> }
                </span>
              </button>
            </li>
          }
        </ul>
        @if (siguiente()) {
          <button type="button" class="cargar-mas" (click)="cargarMas()" [disabled]="cargandoMas()">
            {{ cargandoMas() ? 'Cargando más conversaciones…' : 'Cargar más' }}
          </button>
        }
        @if (bloqueo(); as b) { <p class="cv-nota mala" role="alert">{{ b }}</p> }
      </div>

      <!-- ------------------------------------------------ hilo -->
      <article class="cv-panel cv-hilo" aria-label="Conversación abierta">
        @if (abierta.conversacion(); as c) {
          <header class="cv-hilo-cabecera">
            <button type="button" class="cv-volver" (click)="cerrar()">‹ Conversaciones</button>
            <div class="titulo">
              <h2 class="cv-hilo-titulo">{{ nombre(c) }}</h2>
              @if (chip(c); as ch) { <app-etiqueta [texto]="ch.texto" tono="acento" [icono]="icono(ch.canal)" /> }
              <app-etiqueta [texto]="estado(c).texto" [tono]="estado(c).tono" />
              @if (postulante(c); as po) { <app-etiqueta class="postulante" [texto]="po" tono="info" /> }
              @if (desdeCelular(c)) { <app-etiqueta texto="Atendida desde el celular" tono="info" /> }
              @if (numeroDe(c); as nd) { <app-etiqueta [texto]="nd" tono="neutro" /> }
              @if (responsable(c); as r) { <span class="responsable">{{ r }}</span> }
            </div>
            @if (origen(c); as o) {
              <aside class="vino-de" aria-label="De dónde vino esta conversación">
                <b>{{ o.titulo }}</b>
                @if (o.usuario) { <span>de {{ o.usuario }}</span> }
                @if (o.publicacion) { <span>en {{ o.publicacion }}</span> }
                @if (o.palabras) { <span class="comentario">· palabra de la regla: {{ o.palabras }}</span> }
              </aside>
            }
            <p class="cv-meta">
              <span class="numero">{{ telefono(c) }}</span>
              @if (c.contacto?.id; as contactoId) {
                · <a [routerLink]="['/contactos', contactoId]">Ver ficha</a>
                · <a [routerLink]="['/contactos', contactoId]"
                     [queryParams]="{ seguimiento: 'nuevo', conversacion: c.conversation_id }">Programar seguimiento</a>
              } @else {
                · <span>No está en Contactos</span>
              }
            </p>
            <app-atencion />
            <app-pase-humano [conversacionId]="c.conversation_id" [revision]="c.revision" />
            <app-scorecard-chip [conversacionId]="c.conversation_id" [detalle]="true" />
            <ul class="avisos-hilo" aria-live="polite">
              @for (a of avisosHilo(); track a.texto) {
                <li [attr.data-tono]="a.tono">{{ a.texto }}</li>
              }
              @if (abierta.error(); as e) { <li data-tono="mal" role="alert">{{ e }}</li> }
              @if (abierta.aviso(); as a) { <li data-tono="ok" role="status">{{ a }}</li> }
            </ul>
          </header>

          <ol class="cv-mensajes" #hilo (scroll)="alDesplazar()" aria-label="Mensajes">
            @if (abierta.cursorAnteriores()) {
              <li class="anteriores">
                <button type="button" (click)="verAnteriores()" [disabled]="abierta.cargandoAnteriores()">
                  {{ abierta.cargandoAnteriores() ? 'Cargando mensajes anteriores…' : 'Ver mensajes anteriores' }}
                </button>
              </li>
            }
            @for (m of abierta.mensajes(); track m.message_id) {
              <li [class.saliente]="m.direction === 'SALIENTE'" [class.problema]="entrega(m)?.problema">
                <div class="cv-burbuja">
                  <span class="autor">{{ autor(m) }}@if (eco(m)) { <app-etiqueta class="eco" texto="desde el celular" tono="info" /> }</span>
                  <app-medio-mensaje [conversacionId]="c.conversation_id" [mensaje]="m" [leyenda]="leyenda(m)" />
                  @if (rotulo(m); as r) { <app-etiqueta class="plantilla" [texto]="r" tono="info" /> }
                  <p class="cv-texto">{{ cuerpo(m) }}</p>
                  @if (opciones(m); as o) {
                    @if (o.length) { <p class="opciones">{{ o.join(' · ') }}</p> }
                  }
                  <span class="cv-hora">
                    {{ cuando(m.occurred_at) }}
                    @if (importado(m)) {
                      · <span class="importado" title="Es historia traída de Meta: no es un mensaje nuevo y el bot no lo atiende.">importado</span>
                    }
                    @if (entrega(m); as e) {
                      · <span class="entrega" [attr.data-entrega]="e.clave" [title]="e.ayuda"><span aria-hidden="true">{{ e.simbolo }}</span> {{ e.texto }}</span>
                    }
                  </span>
                </div>
              </li>
            } @empty {
              <li class="cv-vacio-hilo">
                {{ abierta.cargandoHilo() ? 'Cargando la conversación…' : (abierta.errorHilo() ?? 'Todavía no hay mensajes.') }}
              </li>
            }
          </ol>
          @if (nuevos() > 0) {
            <button type="button" class="nuevos" (click)="verNuevos()">
              {{ nuevos() === 1 ? '1 mensaje nuevo' : nuevos() + ' mensajes nuevos' }} · Ver
            </button>
          }
          @if (ventanaDeRed(c); as v) {
            <p class="sin-responder" role="status">{{ v }}</p>
          } @else {
            <app-responder />
          }
        } @else {
          <p class="cv-vacio-hilo">Elige una conversación para ver sus mensajes.</p>
        }
      </article>
    </section>
  `,
  styles: `
    :host { display: block; }
    .buscando { margin: 0; font-size: var(--fs-xs); color: var(--texto-sec); }
    .demorada { color: var(--mal-texto); font-weight: 650; }
    .tel { font-variant-numeric: tabular-nums; }
    .plantilla { justify-self: start; }
    .filtro-red select { width: 100%; }
    .escondidas { background: var(--aviso-fondo); color: var(--aviso-texto); font-weight: 550; }
    .ver-todas { margin-left: var(--e-2); border: 0; background: none; padding: 0; color: var(--acento-texto); font: inherit; font-weight: 650; text-decoration: underline; cursor: pointer; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    .vino-de {
      display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-1) var(--e-2);
      padding: var(--e-2) var(--e-3); border-radius: var(--r-md);
      background: var(--acento-suave); color: var(--texto); font-size: var(--fs-sm);
    }
    .vino-de .comentario { overflow-wrap: anywhere; font-weight: 600; }
    .sin-responder { margin: 0; padding: var(--e-3); background: var(--aviso-fondo); color: var(--aviso-texto); font-size: var(--fs-sm); font-weight: 550; }
    .cargar-mas { width: 100%; border: 0; border-radius: 0; background: var(--superficie-2); color: var(--acento-texto); }

    .titulo { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .responsable { font-size: var(--fs-xs); color: var(--texto-sec); }
    .numero { font-variant-numeric: tabular-nums; }

    .avisos-hilo { display: grid; gap: var(--e-1); margin: 0; padding: 0; list-style: none; }
    .avisos-hilo:empty { display: none; }
    .avisos-hilo li {
      padding: 0.35rem 0.6rem;
      border-radius: var(--r-md);
      background: var(--c-100);
      font-size: var(--fs-xs);
      font-weight: 550;
    }
    .avisos-hilo [data-tono='ok'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .avisos-hilo [data-tono='aviso'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .avisos-hilo [data-tono='mal'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .avisos-hilo [data-tono='info'] { background: var(--info-fondo); color: var(--info-texto); }

    .anteriores { justify-content: center; }
    .anteriores button { font-size: var(--fs-sm); }
    .autor { font-size: var(--fs-xs); font-weight: 650; color: var(--texto-sec); }
    .importado { font-style: italic; color: var(--texto-sec); }
    .eco { margin-left: 0.35rem; }
    .opciones { margin: 0; font-size: var(--fs-xs); color: var(--texto-sec); }
    .problema .cv-burbuja { outline: 1px solid var(--mal-texto); }
    .entrega[data-entrega='no-salio'] { color: var(--mal-texto); font-weight: 650; }
    .entrega[data-entrega='sin-confirmar'] { color: var(--aviso-texto); font-weight: 650; }
    .entrega[data-entrega='leido'] { color: var(--info-texto); }

    .nuevos {
      align-self: center;
      margin: calc(-1 * var(--e-6)) 0 var(--e-2);
      position: relative;
      border-radius: var(--r-full);
      background: var(--acento);
      border-color: var(--acento);
      color: var(--sobre-acento);
      box-shadow: var(--sombra-2);
    }
  `,
})
export class BandejaConversaciones implements OnInit {
  /** Los parámetros de la URL con que se abrió la pantalla, o nada si se llegó cambiando de pestaña. */
  readonly consulta = input<Lector | null>(null);

  protected readonly abierta = inject(ConversacionAbierta);
  protected readonly atencionPendiente = inject(AtencionPendiente);
  private readonly bandeja = inject(BandejaApi);
  private readonly redesAuto = inject(RedesAutoApi);
  private readonly numerosApi = inject(NumerosApi);
  /** Las reglas de redes, para ponerle nombre a «Vino de». Se piden una vez, la primera vez que hace falta. */
  protected readonly reglasDeRed = signal<Regla[]>([]);
  private reglasPedidas = false;
  private readonly location = inject(Location, { optional: true });
  private readonly injector = inject(Injector);

  protected readonly vistas = VISTAS_BANDEJA;
  protected readonly filtro = signal<FiltroBandeja>(FILTRO_BANDEJA_VACIO);
  protected readonly conversaciones = signal<ConversacionBandejaApi[]>([]);
  protected readonly siguiente = signal<string | null>(null);
  protected readonly cargando = signal(true);
  protected readonly cargandoMas = signal(false);
  protected readonly errorLista = signal<string | null>(null);
  protected readonly avisoLista = signal<string | null>(null);
  protected readonly bloqueo = signal<string | null>(null);
  protected readonly nuevos = signal(0);
  protected readonly redes = FILTRO_RED;
  protected readonly redFiltro = signal('');
  /** Los números de WhatsApp (spec 025). Hay filtro y etiqueta por chat solo si hay más de uno. */
  protected readonly numeros = signal<Numero[]>([]);
  /** El `id` del número elegido en «Número de WhatsApp», o '' = todos. */
  protected readonly numeroFiltro = signal('');
  /** Las cuentas de Instagram y Facebook conectadas. Se piden una vez, la primera vez que se elige una red. */
  protected readonly cuentasDeRedes = signal<CuentaDeRed[]>([]);
  private cuentasPedidas = false;
  /** El `id` de la cuenta elegida en «Cuenta», o '' = todas las de la red. */
  protected readonly cuentaFiltro = signal('');
  /** Lo que dijo el servidor: cuántas hay en esta vista y cuántas en «Todas». */
  protected readonly totales = signal<TotalesBandeja | null>(null);
  protected readonly ahora = signal(Date.now());

  /** La lista con el filtro «Red» aplicado a lo que ya se cargó (el CRM manda el canal de cada conversación). */
  protected readonly visibles = computed(() => {
    // El servidor ya filtró por red; esto solo cubre lo que ya estaba cargado mientras llega la lista nueva.
    const red = this.redFiltro();
    const usuario = this.cuentaElegida()?.usuario;
    const todas = this.conversaciones();
    const mismo = (c: ConversacionBandejaApi) => canalDe(c) === red || (red === 'facebook' && canalDe(c) === 'messenger');
    const deLaCuenta = (c: ConversacionBandejaApi) => !usuario || c.cuenta_usuario === usuario;
    return red ? todas.filter((c) => mismo(c) && deLaCuenta(c)) : todas;
  });

  /** Solo hay selector «Cuenta» con Instagram o Facebook elegidos: las cuentas de esa red. */
  protected readonly cuentasDeLaRed = computed(() => {
    const red = this.redFiltro() === 'instagram' ? 'INSTAGRAM' : this.redFiltro() === 'facebook' ? 'FACEBOOK' : null;
    return red ? this.cuentasDeRedes().filter((k) => k.red === red) : [];
  });
  protected readonly cuentaElegida = computed(() => this.cuentasDeLaRed().find((k) => k.id === this.cuentaFiltro()) ?? null);
  protected readonly nombreRedElegida = computed(() => NOMBRE_CANAL[this.redFiltro()] ?? 'la red');
  /** «@escuela_renaser», «Instagram» o nada: de qué se está mirando la lista. */
  protected readonly nombreAlcance = computed(() =>
    nombreDelAlcance({ red: this.redFiltro(), usuario: this.cuentaElegida()?.usuario ?? null }),
  );
  protected readonly avisoEscondidas = computed(() =>
    avisoDeEscondidas(this.filtro(), { red: this.redFiltro(), usuario: this.cuentaElegida()?.usuario ?? null }, this.totales()),
  );

  protected readonly abiertaId = computed(() => this.abierta.conversacion()?.conversation_id ?? null);
  protected readonly vacio = computed(
    () =>
      textoVacioDeAlcance(this.filtro(), { red: this.redFiltro(), usuario: this.cuentaElegida()?.usuario ?? null }) ??
      textoVacioBandeja(this.filtro()),
  );
  protected readonly digitosBuscados = computed(() => soloDigitos(this.filtro().q) || null);

  /** Lo que hay que saber de la abierta, encima del hilo: ventana, espera y quién la tiene. */
  protected readonly avisosHilo = computed(() => {
    const c = this.abierta.conversacion();
    const ahora = this.ahora();
    if (!c) return [];
    const lista: { texto: string; tono: 'ok' | 'aviso' | 'mal' | 'info' }[] = [];
    if (c.responsable === 'OTRA_PERSONA') {
      lista.push({ texto: 'La tiene otra persona, fuera de esta consola. Aquí no se puede responder.', tono: 'info' });
    }
    if (c.state === 'PENDIENTE_HUMANO') {
      const m = minutosEsperando(c, ahora);
      lista.push(
        demorada(c, ahora)
          ? { texto: `Lleva ${duracionEspera(m)} esperando a una persona.`, tono: 'mal' }
          : { texto: m === null ? 'Espera a una persona.' : `Espera a una persona desde hace ${duracionEspera(m)}.`, tono: 'aviso' },
      );
    }
    if (c.responsable === 'OTRA_PERSONA') return lista;
    if (atendidaDesdeCelular(c, ahora)) {
      lista.push({
        texto: `Atendida desde el celular: el bot no contesta hasta las ${formatoHora(c.celular_hasta)}. Pulsa «Devolver al bot» para que vuelva a contestar antes.`,
        tono: 'info',
      });
    }
    if (ventanaAbierta(c.window_until, ahora)) {
      lista.push({ texto: `Se le puede escribir hasta las ${formatoHora(c.window_until)} (ventana de 24 horas).`, tono: 'ok' });
    } else if (c.window_until && !esDeRed(c)) {
      lista.push({ texto: 'Pasaron más de 24 horas desde su último mensaje: solo se le puede escribir con una plantilla aprobada.', tono: 'aviso' });
    }
    return lista;
  });

  private readonly hilo = viewChild<ElementRef<HTMLOListElement>>('hilo');
  /** El hilo está abajo del todo: los mensajes nuevos se ven sin hacer nada. */
  private alFondo = true;
  /** Cuántas páginas de la lista se cargaron con «Cargar más». */
  private paginas = 1;
  private ultimoCambio = 0;

  ngOnInit(): void {
    // Sin la lista (bot caído) no hay filtro por número: la bandeja sigue igual.
    void this.numerosApi.listar().then((n) => this.numeros.set(n)).catch(() => undefined);
    const consulta = this.consulta();
    if (!consulta) return;
    this.filtro.set(filtroBandejaDesdeQuery(consulta));
    const id = consulta.get('id');
    if (id) void this.abrirPorId(id, consulta.get('tel'));
  }

  constructor() {
    // Al entrar y al cambiar de chip o de búsqueda: la lista desde la primera página.
    effect(() => {
      this.filtro();
      untracked(() => void this.cargarLista());
    });
    effect(() => this.sincronizarUrl(this.filtro(), this.abiertaId()));
    // Tomar, devolver, resolver o responder: la lista se pone al día enseguida.
    effect(() => {
      const n = this.abierta.cambios();
      if (n === this.ultimoCambio) return;
      this.ultimoCambio = n;
      untracked(() => void this.cargarLista({ silencioso: true }));
    });
    // Al abrir otra conversación, el aviso de nuevos y la posición del hilo empiezan de cero.
    effect(() => {
      this.abiertaId();
      this.nuevos.set(0);
      this.alFondo = true;
    });

    const reloj = setInterval(() => void this.sondear(), SONDEO_BANDEJA_MS);
    const minuto = setInterval(() => this.ahora.set(Date.now()), 30_000);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(reloj);
      clearInterval(minuto);
    });
  }

  // ---------------------------------------------------------------- lista

  protected elegir(vista: IdVistaBandeja): void {
    this.filtro.update((f) => ({ ...f, vista }));
  }

  /** Lo que se pide a la lista: la vista, la búsqueda y la red elegida (el filtro de red lo hace el servidor). */
  private pedidoDeLista() {
    const red = this.redFiltro();
    const cuenta = this.cuentaFiltro();
    const numero = this.numeroFiltro();
    return {
      ...consultaBandeja(this.filtro()),
      ...(red ? { red } : {}),
      ...(red && cuenta ? { cuenta } : {}),
      ...(numero && (!red || red === 'whatsapp') ? { numero } : {}),
    };
  }

  protected elegirRed(valor: string): void {
    this.redFiltro.set(valor);
    // Otra red, otras cuentas: se vuelve a «Todas las cuentas».
    this.cuentaFiltro.set('');
    if (valor === 'instagram' || valor === 'facebook' || valor === 'messenger') this.numeroFiltro.set('');
    if (valor === 'instagram' || valor === 'facebook') this.traerCuentasDeRedes();
    void this.cargarLista();
  }

  protected elegirNumero(id: string): void {
    this.numeroFiltro.set(id);
    void this.cargarLista();
  }

  protected elegirCuenta(id: string): void {
    this.cuentaFiltro.set(id);
    void this.cargarLista();
  }

  private traerCuentasDeRedes(): void {
    if (this.cuentasPedidas) return;
    this.cuentasPedidas = true;
    void this.bandeja.cuentasDeRedes().then((c) => this.cuentasDeRedes.set(c)).catch(() => (this.cuentasPedidas = false));
  }

  protected buscar(e: Event): void {
    const q = (e.target as HTMLInputElement).value;
    this.filtro.update((f) => ({ ...f, q }));
  }

  protected async cargarMas(): Promise<void> {
    const cursor = this.siguiente();
    if (!cursor || this.cargandoMas()) return;
    this.cargandoMas.set(true);
    try {
      const pagina = await this.bandeja.listar(this.pedidoDeLista(), cursor);
      if (!pagina) return;
      this.conversaciones.update((actuales) => juntar(actuales, pagina.items));
      this.siguiente.set(pagina.next_cursor ?? null);
      this.paginas++;
    } catch (e) {
      this.avisoLista.set(textoDeFallo(falloDe(e)));
    } finally {
      this.cargandoMas.set(false);
    }
  }

  /**
   * La primera página. En silencio (sondeo), si ya se habían cargado más páginas, se mezclan las
   * novedades arriba sin perder las de abajo; si no, se reemplaza.
   */
  private async cargarLista(opciones: { silencioso?: boolean } = {}): Promise<void> {
    if (!opciones.silencioso) this.cargando.set(true);
    try {
      const pagina = await this.bandeja.listar(this.pedidoDeLista());
      if (!pagina) return;
      if (opciones.silencioso && this.paginas > 1) {
        const nuevas = new Set(pagina.items.map((c) => c.conversation_id));
        this.conversaciones.update((actuales) => [...pagina.items, ...actuales.slice(pagina.items.length).filter((c) => !nuevas.has(c.conversation_id))]);
      } else {
        this.conversaciones.set(pagina.items);
        this.siguiente.set(pagina.next_cursor ?? null);
        this.paginas = 1;
      }
      this.totales.set(typeof pagina.total === 'number' && typeof pagina.total_en_todas === 'number' ? { vista: pagina.total, todas: pagina.total_en_todas } : null);
      this.errorLista.set(null);
      this.avisoLista.set(null);
      const abierta = pagina.items.find((c) => c.conversation_id === this.abiertaId());
      if (abierta) this.abierta.actualizar(abierta);
    } catch (e) {
      const texto = textoDeFallo(falloDe(e));
      if (this.conversaciones().length === 0) this.errorLista.set(texto);
      else this.avisoLista.set(`No pudimos actualizar la lista: ${texto}`);
    } finally {
      this.cargando.set(false);
    }
  }

  /** Cada 5 s: la lista, el estado de la abierta y su hilo. En pausa con una acción en curso o incierta. */
  private async sondear(): Promise<void> {
    if (document.visibilityState !== 'visible' || this.abierta.ocupada()) return;
    await this.cargarLista({ silencioso: true });
    const c = this.abierta.conversacion();
    if (!c) return;
    if (!this.conversaciones().some((x) => x.conversation_id === c.conversation_id)) await this.abierta.refrescar();
    const llegaron = await this.abierta.cargarHilo({ silencioso: true });
    if (llegaron > 0) this.llegaronMensajes(llegaron);
  }

  // ---------------------------------------------------------------- abrir

  private traerReglasDeRed(): void {
    if (this.reglasPedidas) return;
    this.reglasPedidas = true;
    void this.redesAuto.reglas().then((r) => this.reglasDeRed.set(r)).catch(() => (this.reglasPedidas = false));
  }

  protected abrir(c: ConversacionBandejaApi): void {
    if (esDeRed(c)) this.traerReglasDeRed();
    if (!this.abierta.abrir(c)) {
      this.bloqueo.set('Antes de abrir otra conversación, verifica la acción pendiente de esta.');
      return;
    }
    this.bloqueo.set(null);
    this.alFondo = true;
    this.bajarCuandoCargue();
  }

  protected cerrar(): void {
    if (!this.abierta.cerrar()) {
      this.bloqueo.set('Antes de salir de esta conversación, verifica la acción pendiente.');
    }
  }

  /** Un enlace `?id=` (la campana, Inicio): se busca en lo que ya hay y, si no, en el bot. */
  private async abrirPorId(id: string, telefono: string | null): Promise<void> {
    const conocida = [...this.conversaciones(), ...this.atencionPendiente.items()].find((c) => c.conversation_id === id);
    try {
      const c = conocida ?? (await this.bandeja.localizar(id, telefono));
      if (c) this.abrir(c);
      else this.bloqueo.set('No encontramos esa conversación en la bandeja. Búscala por su teléfono.');
    } catch (e) {
      this.bloqueo.set(textoDeFallo(falloDe(e)));
    }
  }

  // ---------------------------------------------------------------- hilo

  protected async verAnteriores(): Promise<void> {
    const ol = this.hilo()?.nativeElement;
    const antes = ol?.scrollHeight ?? 0;
    await this.abierta.cargarHilo({ anteriores: true });
    // Lo de arriba crece: se compensa para que lo que se estaba leyendo no se mueva.
    afterNextRender(() => {
      if (ol) ol.scrollTop += ol.scrollHeight - antes;
    }, { injector: this.injector });
  }

  protected verNuevos(): void {
    this.nuevos.set(0);
    this.alFondo = true;
    this.bajar();
  }

  protected alDesplazar(): void {
    const ol = this.hilo()?.nativeElement;
    if (!ol) return;
    this.alFondo = ol.scrollHeight - ol.scrollTop - ol.clientHeight < 48;
    if (this.alFondo) this.nuevos.set(0);
  }

  /** Mensajes nuevos: si se está escribiendo o leyendo más arriba, el hilo no se mueve. */
  private llegaronMensajes(cuantos: number): void {
    if (this.alFondo && !this.abierta.borrador().trim()) this.bajarCuandoCargue();
    else this.nuevos.update((n) => n + cuantos);
  }

  private bajarCuandoCargue(): void {
    afterNextRender(() => this.bajar(), { injector: this.injector });
  }

  private bajar(): void {
    const ol = this.hilo()?.nativeElement;
    if (ol) ol.scrollTop = ol.scrollHeight;
  }

  // ---------------------------------------------------------------- para la vista

  protected chip(c: ConversacionBandejaApi) {
    return chipDeRed(c);
  }
  protected icono(canal: string) {
    return iconoDeRed(canal);
  }
  protected origen(c: ConversacionBandejaApi) {
    return vinoDe(c, this.reglasDeRed());
  }
  protected ventanaDeRed(c: ConversacionBandejaApi): string | null {
    return motivoVentanaDeRed(c, this.ahora());
  }
  /** En una red, el `interlocutor` no es un teléfono: sin nombre en Contactos se dice de dónde es. */
  protected motivoPase(p: PaseEnLista): string {
    return textoDeMotivo(p);
  }

  protected nombre(c: ConversacionBandejaApi): string {
    const propio = c.contacto?.nombre?.trim();
    if (propio) return propio;
    if (!esDeRed(c)) return telefonoLegible(c.interlocutor);
    // Messenger: el nombre público; Instagram: @usuario; si no se sabe, de qué red es.
    const publico = c.nombre?.trim();
    if (publico) return publico;
    const usuario = c.usuario?.trim().replace(/^@/, '');
    return usuario ? `@${usuario}` : `Persona de ${NOMBRE_CANAL[canalDe(c)] ?? 'una red'}`;
  }
  protected telefono(c: ConversacionBandejaApi): string {
    return esDeRed(c) ? 'Sin teléfono todavía' : telefonoLegible(c.interlocutor);
  }
  protected estado(c: ConversacionBandejaApi) {
    return estadoConversacion(c.state, !!c.importada);
  }
  protected postulante(c: ConversacionBandejaApi): string | null {
    return etiquetaPostulante(c);
  }
  protected responsable(c: ConversacionBandejaApi): string | null {
    return etiquetaResponsable(c.responsable);
  }
  protected esDemorada(c: ConversacionBandejaApi): boolean {
    return demorada(c, this.ahora());
  }
  protected espera(c: ConversacionBandejaApi): string {
    return duracionEspera(minutosEsperando(c, this.ahora()));
  }
  protected hace(instante: string | null | undefined): string {
    return haceCuanto(instante, new Date(this.ahora()));
  }
  protected cuando(instante: string): string {
    return formatoFechaHora(instante);
  }
  protected cuerpo(m: MensajeBandeja): string {
    return cuerpoMensaje(m);
  }
  protected leyenda(m: MensajeBandeja): string | null {
    return leyendaDeMedio(m);
  }
  protected rotulo(m: MensajeBandeja): string | null {
    return rotuloPlantilla(m);
  }

  protected opciones(m: MensajeBandeja): string[] {
    return opcionesMensaje(m);
  }
  protected eco(m: MensajeBandeja): boolean {
    return esEco(m);
  }
  protected desdeCelular(c: ConversacionBandejaApi): boolean {
    return atendidaDesdeCelular(c, this.ahora());
  }
  protected etiquetaDe(n: Numero): string {
    return etiquetaNumero(n);
  }
  /** A qué número llegó el chat: solo se dice si hay más de uno (con uno solo sería ruido). */
  protected numeroDe(c: ConversacionBandejaApi): string | null {
    if (esDeRed(c) || !c.numeroVisible || this.numeros().length === 1) return null;
    const propio = this.numeros().find((n) => n.id === c.cuentaId)?.nombre?.trim();
    return propio || numeroLegible(c.numeroVisible);
  }
  protected autor(m: MensajeBandeja): string {
    return autorMensaje(m);
  }
  protected importado(m: MensajeBandeja): boolean {
    return esImportado(m);
  }
  protected entrega(m: MensajeBandeja) {
    return estadoEntrega(m);
  }

  /** La URL refleja lo que se ve, sin navegar: así se puede copiar y compartir. */
  private sincronizarUrl(f: FiltroBandeja, abierta: string | null): void {
    if (!this.location) return;
    const query = new URLSearchParams(queryDesdeFiltroBandeja(f));
    if (abierta) query.set('id', abierta);
    this.location.replaceState('/conversaciones', query.toString());
  }
}

/** Añade una página a la lista sin repetir conversaciones. */
function juntar(actuales: ConversacionBandejaApi[], nuevas: ConversacionBandejaApi[]): ConversacionBandejaApi[] {
  const vistas = new Set(actuales.map((c) => c.conversation_id));
  return [...actuales, ...nuevas.filter((c) => !vistas.has(c.conversation_id))];
}
