import { CdkContextMenuTrigger, CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { Location } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { ChangeDetectorRef, Component, DestroyRef, ElementRef, OnInit, computed, effect, inject, input, output, resource, signal, untracked, viewChild } from '@angular/core';
import { AparienciaStore } from '../../core/apariencia/apariencia';
import type { CuentaDeRed } from '../../core/api/models/cuenta-de-red';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import { BandejaApi, CambioMarcas, ConversacionBandejaApi, MensajeBandeja, falloDe } from '../../core/conversaciones/bandeja-api';
import {
  FILTRO_BANDEJA_VACIO,
  FiltroBandeja,
  IdVistaBandeja,
  consultaBandeja,
  filtroBandejaDesdeQuery,
  queryDesdeFiltroBandeja,
  textoVacioBandeja,
  textoVacioDeAlcance,
} from '../../core/conversaciones/filtros';
import { Numero, NumerosApi } from '../../core/numeros/numeros-api';
import { Icono } from '../../shared/icono';
import { Dialogo } from '../../shared/ui/dialogo';
import { FILTRO_RED, esDeRed, motivoVentanaDeRed } from '../redes/automatizaciones/conversacion-red';
import { iconoDeRed } from '../redes/automatizaciones/red-icono';
import { AvisoCuenta, LlamadoDeOtra } from './aviso-cuenta';
import { BurbujaChat } from './burbuja-chat';
import { CabeceraChat } from './cabecera-chat';
import { CabezaMenu } from './cabeza-menu';
import { CELULAR, Capa, CapaDeDialogo, Capas, conHojas, esCelular } from './capas';
import { ConteoCuentas } from './conteo-cuentas';
import { ConversacionAbierta } from './conversacion-abierta';
import { CuentaChat, TODOS, consultaDeCuenta, cuentaDeChat, cuentaGuardada, cuentasDe, guardarCuenta, nombrarCuentas } from './cuentas';
import { CuentasChat } from './cuentas-chat';
import { EnvioConversacion } from './envio';
import { FichaChat, OtroChat } from './ficha-chat';
import { FilaChat } from './fila-chat';
import { FiltrosChat, Origen } from './filtros-chat';
import { MenuCrm } from './menu-crm';
import { autorMensaje, claveDeDia, cuerpoMensaje, diaDeMensaje, estadoEntrega, minutosDeVentana, textoCopiable, textoDeFallo } from './presentacion';
import { PulsacionLarga } from './pulsacion-larga';
import { Responder } from './responder';
import { SinChat } from './sin-chat';
import { TurnoChat } from './turno-chat';

/** Cada cuánto se refrescan la lista y el hilo: lo mismo que el contador (SC-005). */
export const SONDEO_BANDEJA_MS = 5_000;
/** Cuánto se espera a que se termine de escribir en el buscador. */
export const ESPERA_BUSQUEDA_MS = 250;
/** Cuánto dura a la vista el aviso de que algo se hizo. */
const DURA_AVISO_MS = 4_000;
/** Cuánto dura el aviso de que alguien espera en otro WhatsApp: hay que leer un nombre y decidir. */
export const DURA_LLAMADO_MS = 8_000;
/** Cuánto se sostiene el hilo en el primer mensaje no leído mientras cargan las fotos, si nadie lo mueve. */
const SOSTIENE_MS = 4_000;
/** Cada cuántos refrescos se pregunta por las cuentas que la lista abierta no cuenta. */
const CONTAR_CADA = 3;
/** Lo que trae una URL que ya dice qué ver: ahí no manda el WhatsApp de la última vez. */
const YA_DICE_QUE_VER = ['vista', 'q', 'pestana', 'pendientes'];

type Lector = { get(nombre: string): string | null };
/** Lo que el navegador recuerda de cada página: cuántas suyas tiene debajo y qué hay abierto encima (`Capas`). */
type Pagina = { debajo?: number; capa?: string };

/** Lo que va en el hilo: un mensaje, o la marca de otro día o de dónde empieza lo no leído, justo antes de él. */
interface Renglon {
  m: MensajeBandeja;
  dia: string | null;
  nuevos: number;
  /** El primero de los seguidos de quien habla. */
  primera: boolean;
  /** El texto que se copia; nulo si no tiene. */
  copiable: string | null;
  /** El texto que se puede volver a mandar: es del equipo, no salió y la ventana sigue abierta. */
  repetible: string | null;
}

/**
 * Los WhatsApp de la empresa, como varios celulares sobre la mesa: se elige uno y dentro todo es suyo, su lista y sus chats.
 *
 * En la computadora se ve todo a la vez: los WhatsApp, los chats del elegido y el chat. En el celular es una pantalla a la vez, en ese
 * orden, y «atrás» recorre el camino al revés. Con un solo número no hay nada que elegir: se entra directo a sus chats.
 *
 * Todo pasa por `/api/bandeja/**` del CRM, que habla con el bot en nombre de «Consola del equipo». Se refresca cada 5 s con la pestaña
 * visible, salvo mientras hay una acción en curso o incierta. Los mensajes nuevos no mueven el hilo mientras alguien lee más arriba:
 * aparece «2 mensajes nuevos».
 */
@Component({
  selector: 'app-bandeja-conversaciones',
  imports: [
    RouterLink, CdkContextMenuTrigger, CdkMenu, CdkMenuItem, CdkMenuTrigger, PulsacionLarga, Icono, Dialogo, CapaDeDialogo, CabezaMenu,
    CuentasChat, FiltrosChat, FilaChat, AvisoCuenta, CabeceraChat, BurbujaChat, TurnoChat, Responder, FichaChat, SinChat,
  ],
  providers: [ConversacionAbierta, EnvioConversacion, ConteoCuentas],
  host: { '[class.con-chat]': '!!abierta.conversacion()' },
  template: `
    <section class="marco" [class.con-cuentas]="conCuentas() || (!listos() && !!cuenta())" [class.con-chat]="!!abierta.conversacion()" [class.con-ficha]="conFicha()" (keydown.escape)="alEscapar($event)">
      <!-- ------------------------------------------------ los WhatsApp -->
      @if (conCuentas() && (!angosto() || eligiendo())) {
        <app-cuentas-chat class="cuentas" [cuentas]="cuentas()" [elegida]="cuenta()" [columna]="!angosto()" [porResponder]="pendientes.total()"
                          (elegir)="elegirCuenta($event)" (buscar)="buscarEnTodos()" (urgente)="irALoUrgente(cuentas())">
          @if (angosto()) {
            <button type="button" class="redondo" [cdkMenuTriggerFor]="menu" cdkMenuTriggerTransformOriginOn=".menu-chat" aria-label="Más opciones"><app-icono nombre="opciones" /></button>
          }
          @if (eligiendo() && bloqueo(); as b) { <p class="bloqueo" role="alert">{{ b }}</p> }
        </app-cuentas-chat>
      }

      <!-- ------------------------------------------------ los chats del elegido -->
      @if (!eligiendo()) {
        <div class="lista">
          <header class="barra" [attr.data-cuenta]="conCuentas() ? (cuentaActual()?.color ?? 'todos') : null">
            @if (conCuentas()) {
              @if (angosto()) { <button type="button" class="redondo" (click)="volverA(1)" aria-label="Volver a tus WhatsApp"><app-icono nombre="volver" /></button> }
            } @else if (listos()) {
              <!-- Sin la columna, la salida al resto del CRM va aquí. -->
              @if (angosto()) { <a class="redondo" routerLink="/inicio" title="Volver al CRM" aria-label="Volver al CRM"><app-icono nombre="volver" /></a> }
              @else { <button type="button" class="redondo" (click)="menuCrm.abrir()" title="Menú del CRM" aria-label="Menú del CRM"><app-icono nombre="menu" /></button> }
            }
            <div class="titulo">
              <h1>{{ titulo().nombre }}</h1>
              @if (titulo().detalle; as d) { <p>{{ d }}</p> }
            </div>
            <button type="button" class="redondo" [cdkMenuTriggerFor]="menu" cdkMenuTriggerTransformOriginOn=".menu-chat" aria-label="Más opciones"><app-icono nombre="opciones" /></button>
          </header>
          @if (pendientes.sinConexion()) { <p class="urgente" role="status">Sin conexión. Lo que ves puede no estar al día.</p> }
          <app-filtros-chat [filtro]="filtro()" [ayuda]="cuentaActual() ? 'Buscar en ' + cuentaActual()!.corto : conCuentas() ? 'Buscar en todos' : 'Buscar'" [porResponder]="porResponder()"
                            [origenes]="origenes()" [soloDe]="soloDe()"
                            (vista)="elegir($event)" (busca)="buscar($event)" (origen)="soloDe.set($event)" (quitar)="quitarFiltros()" />
          @if (enOtras(); as o) {
            <button type="button" class="en-otras" (click)="irALoUrgente(o.cuentas)">
              <app-icono nombre="campana" /><span><b>{{ o.cuantos > 99 ? '99+' : o.cuantos }} por responder</b> en {{ o.donde }}</span><app-icono nombre="desplegar" />
            </button>
          }

          <div class="desplaza">
            @if (filtro().vista === 'todas' && !buscando() && archivadas() > 0) {
              <button type="button" class="archivados" (click)="elegir('archivadas')"><app-icono nombre="archivar" />Archivados</button>
            }
            @if (errorLista(); as e) {
              <p class="nota mala" role="alert">{{ e }}</p>
            } @else if (chats().length === 0) {
              <p class="nota">{{ cargando() ? 'Cargando los chats…' : vacio() }}</p>
            } @else if (avisoLista(); as a) {
              <p class="nota mala" role="status">{{ a }}</p>
            }
            <ul class="cv-filas" aria-label="Chats">
              @for (c of chats(); track c.conversation_id) {
                <li>
                  <app-fila-chat [chat]="c" [ahora]="ahora()" [activa]="c.conversation_id === abiertaId()" [cuenta]="cuentaDeFila(c)"
                                 [borrador]="abierta.borradores()[c.conversation_id] ?? ''" [marcarArchivado]="buscando()"
                                 (abrir)="abrir(c)" (marcar)="marcar(c, $event)" />
                </li>
              }
            </ul>
            @if (siguiente()) {
              <button type="button" class="cargar-mas" (click)="cargarMas()" [disabled]="cargandoMas()">{{ cargandoMas() ? 'Cargando más chats…' : 'Cargar más' }}</button>
            }
            @if (buscando() && cuentaActual() && !cargando()) {
              <button type="button" class="en-todos" (click)="ponerCuenta(todos, { vista: 'todas', q: filtro().q })">Buscar «{{ filtro().q.trim() }}» en todos</button>
            }
          </div>
          @if (bloqueo(); as b) { <p class="bloqueo" role="alert">{{ b }}</p> }
        </div>
      }

      <!-- ------------------------------------------------ el chat -->
      <article class="chat" aria-label="Chat abierto">
        @if (abierta.conversacion(); as c) {
          <app-cabecera-chat [chat]="c" [cuenta]="cuentaALaVista()" [deColor]="angosto() && conCuentas()" [conLista]="!!cuentaActual()" [fichaAbierta]="conFicha()"
                             (volver)="volverA(2)" (ficha)="conFicha() ? cerrarFicha() : abrirFicha()" (marcar)="marcar(c, $event)" (resolver)="resolviendo.set(true)" />
          <!-- Un cambio del que no se supo si se hizo ya lo dice la franja de abajo, con su botón. -->
          @if (!abierta.tomaIncierta() && abierta.error(); as e) { <p class="tira" role="alert">{{ e }}</p> }
          <div class="ventana">
            @if (abierta.aviso(); as a) { <p class="aviso" role="status">{{ a }}</p> }
            <div class="hilo" #hilo (scroll)="alDesplazar()" (wheel)="soltar()" (touchmove)="soltar()" (pointerdown)="soltar()" (keydown)="soltar()" tabindex="0" role="region" aria-label="Mensajes">
              <div class="contenido" #contenido>
                @if (abierta.cursorAnteriores()) {
                  <p class="anteriores">
                    <button type="button" (click)="verAnteriores()" [disabled]="abierta.cargandoAnteriores()">
                      {{ abierta.cargandoAnteriores() ? 'Cargando mensajes anteriores…' : 'Ver mensajes anteriores' }}
                    </button>
                  </p>
                }
                <ol class="cv-mensajes">
                  @for (r of renglones(); track r.m.message_id) {
                    @if (r.dia) { <li class="separador"><span>{{ r.dia }}</span></li> }
                    @if (r.nuevos) { <li class="separador sin-leer"><span>{{ r.nuevos === 1 ? '1 mensaje no leído' : r.nuevos + ' mensajes no leídos' }}</span></li> }
                    <li [class.saliente]="r.m.direction === 'SALIENTE'" [class.primera]="r.primera">
                      <app-burbuja-chat [mensaje]="r.m" [conversacionId]="c.conversation_id" [primera]="r.primera" [copiable]="r.copiable" [menu]="menuMensaje"
                                        [cdkContextMenuTriggerFor]="menuMensaje" cdkContextMenuTriggerTransformOriginOn=".menu-chat" [cdkContextMenuTriggerData]="{ texto: r.copiable }" [cdkContextMenuDisabled]="!r.copiable" appPulsacionLarga />
                      @if (r.repetible; as t) {
                        <button type="button" class="reintentar" (click)="reintentar(t)" [disabled]="abierta.ocupada()">Reintentar</button>
                      }
                    </li>
                  } @empty {
                    <li class="vacio">{{ abierta.errorHilo() ?? (abierta.cargandoHilo() ? 'Cargando el chat…' : 'Todavía no hay mensajes.') }}</li>
                  }
                  @for (p of envio.cola(); track p) {
                    <li class="saliente primera">
                      <div class="pendiente" aria-live="polite">
                        <p>{{ p.texto }}</p>
                        <span><app-icono nombre="reloj" />{{ p.estado === 'sin-confirmar' ? 'Sin confirmar' : 'Enviando…' }}</span>
                      </div>
                    </li>
                  }
                </ol>
              </div>
            </div>
            @if (nuevos() > 0) {
              <button type="button" class="nuevos" (click)="verNuevos()">{{ nuevos() === 1 ? '1 mensaje nuevo' : nuevos() + ' mensajes nuevos' }}<app-icono nombre="desplegar" /></button>
            }
          </div>
          <app-turno-chat [ahora]="ahora()" (resolver)="resolviendo.set(true)" />
          <app-responder [ahora]="ahora()" [motivo]="ventanaDeRed()" [persona]="c.contacto?.nombre ?? c.nombre ?? null" />
        } @else if (listos()) {
          <app-sin-chat [esperan]="esperando()" [total]="pendientes.total()" [ahora]="ahora()" [cuentas]="conCuentas() ? cuentas() : []"
                        (abrir)="abrir($event)" (verTodas)="irALoUrgente([])" />
        }
      </article>

      @if (conFicha() && abierta.conversacion(); as c) {
        <div class="tras-ficha" (click)="cerrarFicha()" aria-hidden="true"></div>
        <app-ficha-chat class="ficha" [chat]="c" [ahora]="ahora()" [cuenta]="cuentaDelChat()" [otros]="otros()" [ocupada]="abierta.ocupada()"
                        (cerrar)="cerrarFicha()" (irA)="abrir($event)" />
      }
      <app-aviso-cuenta [llamado]="llamado()" [visible]="llamando()" (ver)="atenderLlamado()" (cerrar)="llamando.set(false)" />
    </section>

    @if (resolviendo()) {
      <app-dialogo appCapa titulo="¿Marcar como resuelto?" (cerrar)="resolviendo.set(false)">
        <p class="pregunta">El chat sale de lo que tienes por responder. Si te vuelve a escribir, aparecerá otra vez.</p>
        <p class="botones">
          <button type="button" (click)="resolviendo.set(false)">Cancelar</button>
          <button type="button" class="primary" data-foco (click)="resolver()">Sí, resuelto</button>
        </p>
      </app-dialogo>
    }

    <ng-template #menu>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Más opciones" />
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="cambiarTema()"><app-icono [nombre]="oscuro() ? 'sol' : 'luna'" />{{ oscuro() ? 'Modo claro' : 'Modo oscuro' }}</button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="exportar.emit()"><app-icono nombre="descargar" />Exportar a Excel</button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="historial.emit()"><app-icono nombre="reloj" />Historial del bot anterior</button>
        @if (angosto() && conCuentas() && !eligiendo()) {
          <hr class="aparte" />
          <a cdkMenuItem routerLink="/inicio" [replaceUrl]="enHoja()"><app-icono nombre="inicio" />Volver al CRM</a>
        }
      </div>
    </ng-template>
    <ng-template #menuMensaje let-texto="texto">
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Mensaje" />
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="copiar(texto)"><app-icono nombre="copiar" />Copiar</button>
      </div>
    </ng-template>
  `,
  styleUrl: './bandeja.scss',
})
export class BandejaConversaciones implements OnInit {
  /** Los parámetros de la URL con que se abrió la pantalla, o nada si se volvió del historial. */
  readonly consulta = input<Lector | null>(null);
  readonly exportar = output<void>();
  readonly historial = output<void>();

  protected readonly abierta = inject(ConversacionAbierta);
  protected readonly envio = inject(EnvioConversacion);
  protected readonly pendientes = inject(AtencionPendiente);
  private readonly conteo = inject(ConteoCuentas);
  private readonly bandeja = inject(BandejaApi);
  private readonly numerosApi = inject(NumerosApi);
  private readonly capas = inject(Capas);
  protected readonly menuCrm = inject(MenuCrm);
  private readonly cambios = inject(ChangeDetectorRef);
  private readonly router = inject(Router, { optional: true });
  private capaFicha: Capa | null = null;
  private readonly location = inject(Location, { optional: true });

  protected readonly todos = TODOS;
  private readonly numeros = signal<Numero[]>([]);
  private readonly redes = signal<CuentaDeRed[]>([]);
  private redesListas = false;
  /** Ya se sabe qué números hay: antes no se puede decir si hay que elegir uno. */
  protected readonly listos = signal(false);
  protected readonly cuentas = computed(() => cuentasDe(this.numeros(), this.redes()));
  /** Con un solo número, o si no se pudo saber cuáles hay, no hay nada que elegir. */
  protected readonly conCuentas = computed(() => this.numeros().length > 1);
  /** Qué WhatsApp se está viendo (`CuentaChat.clave` o `TODOS`). Vacío: todavía no se elige, o solo hay uno. */
  protected readonly cuenta = signal('');
  protected readonly cuentaActual = computed(() => this.cuentas().find((k) => k.clave === this.cuenta()) ?? null);
  /** No caben los WhatsApp al lado de sus chats: son la primera pantalla. */
  protected readonly angosto = signal(esCelular());
  protected readonly eligiendo = computed(() => this.angosto() && this.conCuentas() && !this.cuenta() && !this.llegando());

  protected readonly filtro = signal<FiltroBandeja>(FILTRO_BANDEJA_VACIO);
  /** En una lista que junta varias cuentas, solo las de WhatsApp o las de una red (`Origen.clave`). */
  protected readonly soloDe = signal('');
  protected readonly chats = signal<ConversacionBandejaApi[]>([]);
  protected readonly siguiente = signal<string | null>(null);
  protected readonly cargando = signal(true);
  protected readonly cargandoMas = signal(false);
  protected readonly errorLista = signal<string | null>(null);
  protected readonly avisoLista = signal<string | null>(null);
  protected readonly bloqueo = signal<string | null>(null);
  protected readonly archivadas = signal(0);

  protected readonly conFicha = signal(false);
  protected readonly resolviendo = signal(false);
  protected readonly nuevos = signal(0);
  protected readonly ahora = signal(Date.now());

  /** Qué se pide al bot; nulo si todavía no hay de qué WhatsApp. Pedir lo mismo otra vez no vuelve a cargar la lista. */
  private readonly pedido = computed(() => {
    if (!this.cuenta() && (!this.listos() || this.conCuentas())) return null;
    return { ...consultaBandeja(this.filtro()), ...consultaDeCuenta(this.soloDe() || this.cuenta()) };
  }, { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) });
  protected readonly buscando = computed(() => this.filtro().q.trim().length > 0);
  protected readonly titulo = computed(() => {
    const k = this.cuentaActual();
    if (k) return { nombre: k.nombre, detalle: k.detalle };
    if (!this.listos()) return { nombre: '', detalle: '' };
    return this.conCuentas() ? { nombre: 'Todos juntos', detalle: 'Tus chats en una sola lista' } : { nombre: 'Chats', detalle: '' };
  });
  /** Cuántos esperan respuesta en la lista abierta. De una red suelta no se sabe, así que no se dice. */
  protected readonly porResponder = computed(() => {
    const k = this.cuentaActual();
    if (this.soloDe()) return 0;
    return k ? this.conteo.de(k.id).esperan : this.pendientes.total();
  });
  /** Donde no se ve la columna: quiénes esperan en los demás WhatsApp, en una sola línea. */
  protected readonly enOtras = computed(() => {
    if (!this.angosto() || !this.cuentaActual() || this.buscando()) return null;
    const cuentas = this.cuentas().filter((k) => k.clave !== this.cuenta() && this.conteo.de(k.id).esperan > 0);
    const cuantos = cuentas.reduce((n, k) => n + this.conteo.de(k.id).esperan, 0);
    return cuantos ? { cuentas, cuantos, donde: nombrarCuentas(cuentas) } : null;
  });
  /** Con un WhatsApp abierto, la lista no cuenta los de otro canal; en la primera pantalla no hay lista. */
  private readonly faltaContar = computed(() => {
    if (!this.conCuentas()) return false;
    const red = this.cuentaActual()?.red;
    return red ? this.cuentas().some((k) => k.red !== red) : this.cuenta() !== TODOS;
  });
  /** «Solo de Instagram»: donde los chats de varias cuentas van juntos. */
  protected readonly origenes = computed<Origen[]>(() => {
    if (this.cuentaActual()) return [];
    return FILTRO_RED.filter((r) => r.valor && r.valor !== 'messenger').flatMap(({ valor, etiqueta }) => {
      const icono = iconoDeRed(valor);
      const suyas = this.redes().filter((k) => k.red.toLowerCase() === valor);
      const deCadaUna = suyas.length > 1 ? suyas.map((k) => ({ clave: `${valor}:${k.id}`, etiqueta: `${etiqueta} @${k.usuario}`, icono })) : [];
      return [{ clave: `${valor}:`, etiqueta, icono }, ...deCadaUna];
    });
  });
  private readonly apariencia = inject(AparienciaStore);
  protected readonly oscuro = this.apariencia.oscuro;
  protected readonly vacio = computed(() => {
    const k = this.cuentaActual();
    if (this.buscando() && k) return `Ningún chat de ${k.corto} dice eso.`;
    const [red, cuenta] = this.soloDe().split(':');
    const usuario = this.redes().find((r) => r.id === cuenta)?.usuario ?? null;
    return textoVacioDeAlcance(this.filtro(), { red, usuario }) ?? textoVacioBandeja(this.filtro());
  });

  protected readonly abiertaId = computed(() => this.abierta.conversacion()?.conversation_id ?? null);
  /** A qué WhatsApp escribió la persona del chat abierto. Con un solo número no hace falta decirlo. */
  protected readonly cuentaDelChat = computed(() => {
    const c = this.abierta.conversacion();
    return c && (this.conCuentas() || esDeRed(c)) ? cuentaDeChat(c, this.cuentas()) : null;
  });
  /** La misma, para la cabecera: solo donde la lista de al lado no lo dice ya. */
  protected readonly cuentaALaVista = computed(() => (this.cuentaActual() && !this.angosto() ? null : this.cuentaDelChat()));

  /** La búsqueda también encuentra chats que el filtro o la paginación dejan fuera. */
  private readonly relacionados = resource({
    params: () => {
      const c = this.abierta.conversacion();
      if (!this.conCuentas() || !c?.cuentaId || esDeRed(c)) return undefined;
      return c.interlocutor.replace(/\D/g, '') || undefined;
    },
    loader: ({ params }) => this.bandeja.porTelefono(params),
  });
  /** La misma persona, en otro WhatsApp de la empresa. */
  protected readonly otros = computed<OtroChat[]>(() => {
    const c = this.abierta.conversacion();
    const telefono = c?.interlocutor.replace(/\D/g, '');
    if (!this.conCuentas() || !c?.cuentaId || esDeRed(c) || !telefono) return [];
    const otros = new Map<string, OtroChat>();
    const resultados = this.relacionados.hasValue() ? this.relacionados.value() : [];
    // La búsqueda acepta coincidencias parciales. Solo un teléfono completo idéntico vincula dos chats.
    for (const chat of [...this.chats(), ...resultados]) {
      if (!chat.cuentaId || chat.cuentaId === c.cuentaId || otros.has(chat.cuentaId) || esDeRed(chat)) continue;
      if (chat.interlocutor.replace(/\D/g, '') !== telefono || chat.conversation_id === c.conversation_id) continue;
      const cuenta = cuentaDeChat(chat, this.cuentas());
      if (cuenta) otros.set(chat.cuentaId, { chat, cuenta });
    }
    return [...otros.values()];
  });

  protected readonly ventanaDeRed = computed(() => {
    const c = this.abierta.conversacion();
    return c ? motivoVentanaDeRed(c, this.ahora()) : null;
  });

  /** El primer mensaje que faltaba leer al abrir el chat, y cuántos eran. */
  private readonly primerNoLeido = signal<{ id: string; cuantos: number } | null>(null);
  protected readonly renglones = computed<Renglon[]>(() => {
    const ahora = this.ahora();
    const nuevo = this.primerNoLeido();
    const mensajes = this.abierta.mensajes();
    const conVentana = minutosDeVentana(this.abierta.conversacion()?.window_until, ahora) !== null;
    let dia = '';
    let quien = '';
    return mensajes.map((m, i) => {
      const suDia = claveDeDia(m.occurred_at);
      const cambia = suDia !== dia;
      const nuevos = nuevo?.id === m.message_id ? nuevo.cuantos : 0;
      const suyo = `${m.direction} ${autorMensaje(m)}`;
      const primera = cambia || nuevos > 0 || suyo !== quien;
      dia = suDia;
      quien = suyo;
      return { m, dia: cambia ? diaDeMensaje(m.occurred_at, ahora) : null, nuevos, primera, copiable: textoCopiable(m), repetible: conVentana ? repetible(m, mensajes.slice(i + 1)) : null };
    });
  });

  /** Las que esperan a una persona en cualquier WhatsApp, las más recientes (hasta 10): las mismas de la campana. */
  protected readonly esperando = computed(() => this.pendientes.items() as ConversacionBandejaApi[]);
  /** Quien acaba de empezar a esperar en un WhatsApp que no se está viendo. */
  protected readonly llamado = signal<LlamadoDeOtra | null>(null);
  protected readonly llamando = signal(false);
  /** Los que ya esperaban la última vez que se miró. */
  private esperaban: { ids: Set<string>; total: number } | null = null;

  private readonly filtros = viewChild(FiltrosChat);
  private readonly hilo = viewChild<ElementRef<HTMLElement>>('hilo');
  private readonly contenido = viewChild<ElementRef<HTMLElement>>('contenido');
  /** El hilo está abajo del todo: los mensajes nuevos se ven sin hacer nada. */
  private alFondo = true;
  /** Hasta cuándo se sostiene el hilo en lo primero que faltaba leer. */
  private sostener = 0;
  private topeAnterior = 0;
  /** El hilo que llegue es el de un chat que se acaba de abrir: se lee entero. */
  private recienAbierto = false;
  private enCola = 0;
  private sondeos = 0;
  /** De dónde se abrió la ficha: al cerrarla se vuelve ahí. */
  private antesDeLaFicha: HTMLElement | null = null;
  private ultimoCambio = 0;
  private espera_: ReturnType<typeof setTimeout> | undefined;
  /** El chat que se pidió abrir mientras salía un mensaje: se abre en cuanto termine. */
  private readonly porAbrir = signal<ConversacionBandejaApi | null>(null);
  /** Cuántos faltaban leer en el chat que se acaba de abrir, hasta que llegue su hilo. */
  private faltaban = 0;
  /** Se entró con un enlace a un chat que todavía no abre: hasta saber de qué WhatsApp es, no se elige ninguno ni se toca la URL. */
  private readonly llegando = signal(false);

  ngOnInit(): void {
    // Sin los números (bot caído) no hay entre qué elegir: van todos los chats juntos.
    const numeros = this.numerosApi.listar().catch(() => []).then((n) => {
      this.numeros.set(n.filter((x) => x.estado !== 'POR_CONECTAR'));
      this.listos.set(true);
      this.acomodar();
    });
    void this.bandeja.cuentasDeRedes().catch(() => []).then((c) => {
      this.redes.set(c);
      this.redesListas = true;
      this.acomodar();
    });
    const consulta = this.consulta();
    const id = consulta?.get('id');
    if (consulta) this.filtro.set(filtroBandejaDesdeQuery(consulta));
    // Un enlace que ya dice qué ver (la campana, Inicio) no es de ningún WhatsApp en particular; el de un chat, es del suyo.
    this.cuenta.set(consulta?.get('numero') ?? (id ? '' : YA_DICE_QUE_VER.some((p) => consulta?.get(p)) ? TODOS : cuentaGuardada()));
    if (!id) return;
    // Se vuelve con «atrás» a un chat que tenía la ficha abierta (se fue a Contactos, por ejemplo).
    const conFicha = this.pagina().capa === 'ficha';
    this.llegando.set(true);
    void Promise.all([this.abrirPorId(id, consulta!.get('tel')), numeros]).then(() => {
      const c = this.abierta.conversacion();
      if (c) this.ponerEnSuCuenta(c);
      if (conFicha && c?.conversation_id === id) this.abrirFicha(true);
      this.llegando.set(false);
      this.acomodar();
    });
  }

  constructor() {
    const destruir = inject(DestroyRef);
    this.capas.encender();
    destruir.onDestroy(() => this.capas.apagar());
    const angosta = globalThis.matchMedia?.(CELULAR);
    const medirAncho = () => {
      this.angosto.set(esCelular());
      this.acomodar();
    };
    angosta?.addEventListener('change', medirAncho);
    destruir.onDestroy(() => angosta?.removeEventListener('change', medirAncho));

    // Conserva los números que la bandeja completa aunque luego se elija otro.
    let consultadoPrincipal = false;
    effect(() => {
      const numeros = this.numeros();
      if (!numeros.some((n) => !n.numeroVisible)) return;
      const actual = this.abierta.conversacion();
      const chats = actual ? [actual, ...this.chats()] : this.chats();
      for (const n of numeros) {
        if (n.numeroVisible) continue;
        const visible = chats.find((c) => !esDeRed(c) && c.cuentaId === n.id && c.numeroVisible)?.numeroVisible;
        if (visible) this.completarNumero(n.id, visible);
        else if (n.principal && numeros.length > 1 && !consultadoPrincipal && !this.errorLista() && !(this.pedido() && this.cargando())) {
          // Con otro WhatsApp abierto, la primera página no trae chats del principal.
          consultadoPrincipal = true;
          void this.bandeja.numeroDeCuenta(n.id).then((tel) => {
            if (tel) this.completarNumero(n.id, tel);
          }).catch(() => { /* Sin teléfono se conserva el nombre. */ });
        }
      }
    });
    // Al entrar y al cambiar de WhatsApp, de vista o de búsqueda: la lista desde la primera página.
    effect(() => {
      if (this.pedido()) untracked(() => void this.cargarLista());
    });
    // Los WhatsApp y las redes que la lista abierta no cuenta: al entrar y cuando cambia cuántos esperan.
    effect(() => {
      this.pendientes.total();
      if (this.faltaContar()) untracked(() => void this.conteo.contar());
    });
    effect(() => {
      const esperan = this.esperando();
      const total = this.pendientes.total();
      if (this.pendientes.listo() && this.listos()) untracked(() => this.mirarQuienEspera(esperan, total));
    });
    effect((alLimpiar) => {
      if (!this.llamando()) return;
      const t = setTimeout(() => this.llamando.set(false), DURA_LLAMADO_MS);
      alLimpiar(() => clearTimeout(t));
    });
    effect(() => {
      const [filtro, abierta, cuenta] = [this.filtro(), this.abiertaId(), this.cuenta()];
      if (this.listos() && !this.llegando()) untracked(() => this.sincronizarUrl(filtro, abierta, cuenta));
    });
    // Tomar, devolver, resolver o escribir: la lista se pone al día enseguida.
    effect(() => {
      const n = this.abierta.cambios();
      if (n === this.ultimoCambio) return;
      this.ultimoCambio = n;
      untracked(() => void this.cargarLista(true));
    });
    effect(() => {
      const c = this.porAbrir();
      if (c && !this.abierta.enCurso()) untracked(() => this.abrir(c));
    });
    effect(() => {
      if (!this.abierta.incierta()) this.bloqueo.set(null);
    });
    // Lo que se acaba de escribir se ve, aunque se estuviera leyendo más arriba.
    effect(() => {
      const cuantos = this.envio.cola().length;
      if (cuantos > this.enCola) untracked(() => this.verNuevos());
      this.enCola = cuantos;
    });
    // Lo que se ve, se marca como leído para todo el equipo.
    effect(() => {
      const mensajes = this.abierta.mensajes();
      const c = this.abierta.conversacion();
      if (c && mensajes.length) untracked(() => this.llegoElHilo(c, mensajes));
    });
    effect((alLimpiar) => {
      if (!this.abierta.aviso()) return;
      const t = setTimeout(() => this.abierta.aviso.set(null), DURA_AVISO_MS);
      alLimpiar(() => clearTimeout(t));
    });
    // Un mensaje, una foto que termina de cargar o el cuadro que crece: si se estaba abajo, se sigue abajo.
    effect((alLimpiar) => {
      const hilo = this.hilo()?.nativeElement;
      const contenido = this.contenido()?.nativeElement;
      if (!hilo || !contenido || typeof ResizeObserver === 'undefined') return;
      const observador = new ResizeObserver(() => {
        if (Date.now() < this.sostener) this.irAlNoLeido();
        else if (this.alFondo) this.bajar();
      });
      observador.observe(hilo);
      observador.observe(contenido);
      alLimpiar(() => observador.disconnect());
    });

    const reloj = setInterval(() => void this.sondear(), SONDEO_BANDEJA_MS);
    const minuto = setInterval(() => this.ahora.set(Date.now()), 30_000);
    const alVolver = () => void this.sondear();
    document.addEventListener('visibilitychange', alVolver);
    const atras = this.location?.subscribe(() => this.alNavegar());
    destruir.onDestroy(() => {
      clearInterval(reloj);
      clearInterval(minuto);
      clearTimeout(this.espera_);
      document.removeEventListener('visibilitychange', alVolver);
      atras?.unsubscribe();
    });
    this.seguirAlTeclado(inject<ElementRef<HTMLElement>>(ElementRef).nativeElement, destruir);
  }

  // ---------------------------------------------------------------- los WhatsApp

  /** Con los números y las redes ya sabidos: que lo elegido exista. Un filtro que no se ve escondería chats. */
  private acomodar(): void {
    if (!this.listos() || this.llegando()) return;
    const cuenta = this.cuenta();
    if (!this.conCuentas()) {
      // Sin nada que elegir, «Todos juntos» ya era esta lista: se queda la que está llegando.
      if (cuenta === TODOS) this.cuenta.set('');
      else if (cuenta) this.ponerCuenta('', this.filtro());
      return;
    }
    if (cuenta === TODOS || this.cuentaActual() || (cuenta.includes(':') && !this.redesListas)) return;
    // Primera vez, o el de la última vez ya no está: en la computadora se abre el principal; en el celular, se elige.
    const primero = this.numeros().find((n) => n.principal) ?? this.numeros()[0];
    if (!this.angosto()) this.ponerCuenta(primero.id, this.filtro());
    else if (cuenta) this.ponerCuenta('', this.filtro());
  }

  /** Se entra como a otro celular: desde el principio, sin la búsqueda ni el filtro del anterior. */
  protected elegirCuenta(clave: string, vista: IdVistaBandeja = 'todas', recordar = true): void {
    const c = this.abierta.conversacion();
    if (c && clave !== TODOS && this.claveDe(c) !== clave) {
      if (this.abierta.ocupada()) {
        this.abierta.aviso.set(this.abierta.incierta() ? 'Pulsa «Verificar» antes de cambiar de WhatsApp.' : 'Espera a que termine el envío para cambiar de WhatsApp.');
        return;
      }
      this.cerrar();
    }
    if (recordar) guardarCuenta(clave);
    this.ponerCuenta(clave, { vista, q: '' });
  }

  protected ponerCuenta(clave: string, filtro: FiltroBandeja = FILTRO_BANDEJA_VACIO): void {
    clearTimeout(this.espera_);
    if (clave !== this.cuenta() || this.soloDe()) this.chats.set([]);
    this.soloDe.set('');
    this.cuenta.set(clave);
    this.filtro.set({ ...filtro });
  }

  private claveDe(c: ConversacionBandejaApi): string {
    return cuentaDeChat(c, this.cuentas())?.clave || TODOS;
  }

  /** Se abrió un chat de otro WhatsApp (un aviso, la ficha, un enlace): se pasa a ese. En «Todos juntos» ya están todos. */
  private ponerEnSuCuenta(c: ConversacionBandejaApi): void {
    if (!this.listos() || !this.conCuentas() || this.cuenta() === TODOS) return;
    const suya = this.claveDe(c);
    if (suya === this.cuenta()) return;
    if (suya !== TODOS) guardarCuenta(suya);
    this.ponerCuenta(suya);
  }

  /** A quien espera: a su WhatsApp si todos son del mismo; si no, a todos juntos. Ese atajo no cambia cuál se recuerda. */
  protected irALoUrgente(cuentas: readonly CuentaChat[]): void {
    const con = cuentas.filter((k) => this.conteo.de(k.id).esperan > 0);
    if (!this.conCuentas()) this.elegir('esperan');
    else if (con.length === 1) this.elegirCuenta(con[0].clave, 'esperan');
    else this.elegirCuenta(TODOS, 'esperan', false);
  }

  /** «Buscar en todos», en la primera pantalla del celular. */
  protected buscarEnTodos(): void {
    this.elegirCuenta(TODOS, 'todas', false);
    // En el mismo toque: el iPhone solo abre el teclado si el campo se enfoca ahí.
    this.cambios.detectChanges();
    this.filtros()?.enfocar();
  }

  /** Si alguien empezó a esperar en un WhatsApp que no se está viendo, se avisa una vez. */
  private mirarQuienEspera(esperan: readonly ConversacionBandejaApi[], total: number): void {
    const antes = this.esperaban;
    this.esperaban = { ids: new Set(esperan.map((c) => c.conversation_id)), total };
    if (!antes || !this.cuentaActual()) return;
    // En el celular, con la lista a la vista, ya lo dice la línea de encima.
    if (this.angosto() && !this.abiertaId()) return;
    // La campana trae solo los 10 más recientes: si había más, uno viejo que asoma no es nuevo.
    if (total <= antes.total && antes.total > antes.ids.size) return;
    const chat = esperan.find((c) => !antes.ids.has(c.conversation_id) && c.conversation_id !== this.abiertaId() && this.claveDe(c) !== this.cuenta());
    const cuenta = chat && cuentaDeChat(chat, this.cuentas());
    if (!cuenta) return;
    this.llamado.set({ chat, cuenta });
    this.llamando.set(true);
  }

  protected atenderLlamado(): void {
    const l = this.llamado();
    this.llamando.set(false);
    if (l) this.abrir(l.chat);
  }

  // ---------------------------------------------------------------- lista

  protected elegir(vista: IdVistaBandeja): void {
    clearTimeout(this.espera_);
    this.filtro.set({ vista, q: '' });
  }

  protected buscar(q: string): void {
    clearTimeout(this.espera_);
    this.espera_ = setTimeout(() => this.filtro.update((f) => ({ ...f, q })), ESPERA_BUSQUEDA_MS);
  }

  protected quitarFiltros(): void {
    this.soloDe.set('');
    if (!this.buscando()) this.elegir('todas');
  }

  /** Claro u oscuro, para toda la consola en este navegador: es el mismo ajuste de Apariencia. */
  protected cambiarTema(): void {
    this.apariencia.actualizar({ tema: this.oscuro() ? 'claro' : 'oscuro' });
  }

  /** La hoja ya sumó una página: el enlace ocupa esa. */
  protected enHoja(): boolean {
    return conHojas();
  }

  protected async copiar(texto: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(texto);
      this.abierta.aviso.set('Mensaje copiado.');
    } catch {
      this.abierta.aviso.set('Este navegador no deja copiar. Selecciona el texto y cópialo.');
    }
  }

  protected async cargarMas(): Promise<void> {
    const cursor = this.siguiente();
    const pedido = this.pedido();
    if (!cursor || !pedido || this.cargandoMas()) return;
    this.cargandoMas.set(true);
    try {
      const pagina = await this.bandeja.listar(pedido, cursor);
      if (!pagina) return;
      const vistos = new Set(this.chats().map((c) => c.conversation_id));
      this.chats.update((c) => [...c, ...pagina.items.filter((x) => !vistos.has(x.conversation_id))]);
      this.siguiente.set(pagina.next_cursor ?? null);
    } catch (e) {
      this.avisoLista.set(textoDeFallo(falloDe(e)));
    } finally {
      this.cargandoMas.set(false);
    }
  }

  /** La primera página. En silencio (sondeo) se conserva lo que se cargó con «Cargar más» y el chat abierto. */
  private async cargarLista(silencioso = false): Promise<void> {
    const pedido = this.pedido();
    // «Cargar más» en marcha: pedir otra vez la primera página descartaría la que viene en camino.
    if (!pedido || (silencioso && this.cargandoMas())) return;
    if (!silencioso) {
      this.cargando.set(true);
      this.siguiente.set(null);
    }
    try {
      const pagina = await this.bandeja.listar(pedido);
      if (!pagina) return;
      if (silencioso && this.chats().length) {
        const { lista, deAbajo } = mezclar(pagina.items, this.chats(), this.abiertaId(), !!pagina.next_cursor);
        this.chats.set(lista);
        if (!deAbajo) this.siguiente.set(pagina.next_cursor ?? null);
      } else {
        this.chats.set(pagina.items);
        this.siguiente.set(pagina.next_cursor ?? null);
      }
      this.archivadas.set(pagina.archivadas_total ?? 0);
      const red = pedido.red ?? (pedido.numero ? 'whatsapp' : null);
      this.conteo.anotar(pagina.no_leidas_por_cuenta ?? [], red ? this.cuentas().filter((k) => k.red === red).map((k) => k.id) : null);
      this.errorLista.set(null);
      this.avisoLista.set(null);
      const abierta = pagina.items.find((c) => c.conversation_id === this.abiertaId());
      if (abierta && !this.abierta.ocupada()) this.abierta.actualizar(abierta);
    } catch (e) {
      const texto = textoDeFallo(falloDe(e));
      if (!silencioso) this.chats.set([]);
      if (this.chats().length === 0) this.errorLista.set(texto);
      else this.avisoLista.set(`No pudimos actualizar la lista: ${texto}`);
    } finally {
      if (!silencioso) this.cargando.set(false);
    }
  }

  /** Cada 5 s: la lista, el estado del chat abierto y su hilo. En pausa con una acción en curso o incierta. */
  private async sondear(): Promise<void> {
    if (document.visibilityState !== 'visible' || this.abierta.ocupada()) return;
    this.sondeos++;
    if (this.faltaContar() && (this.eligiendo() || this.sondeos % CONTAR_CADA === 0)) void this.conteo.contar();
    const id = this.abiertaId();
    await this.cargarLista(true);
    if (!id || id !== this.abiertaId()) return;
    if (!this.chats().some((x) => x.conversation_id === id)) await this.abierta.refrescar();
    const llegaron = await this.abierta.cargarHilo({ silencioso: true });
    if (llegaron > 0 && !this.alFondo) this.nuevos.update((n) => n + llegaron);
  }

  /** Fijar, archivar, marcar como leído o no. Se ve al instante; si falla, se deshace y se dice. */
  protected async marcar(c: ConversacionBandejaApi, cambio: CambioMarcas): Promise<void> {
    const id = c.conversation_id;
    // Marcar como no leído el chat abierto lo cierra, como en WhatsApp: si no, se volvería a leer solo.
    if ((cambio.leida === false || cambio.archivada) && id === this.abiertaId()) this.volverA(2);
    this.cambiar(id, {
      ...(cambio.leida === undefined ? {} : { marcada_no_leida: !cambio.leida, ...(cambio.leida ? { no_leidos: 0 } : {}) }),
      ...(cambio.fijada === undefined ? {} : { fijada: cambio.fijada }),
      ...(cambio.archivada === undefined ? {} : { archivada: cambio.archivada }),
    });
    try {
      await this.bandeja.marcar(id, cambio);
    } catch (e) {
      this.avisoLista.set(textoDeFallo(falloDe(e)));
      this.cambiar(id, { no_leidos: c.no_leidos, marcada_no_leida: c.marcada_no_leida, fijada: c.fijada, archivada: c.archivada });
      return;
    }
    void this.cargarLista(true);
  }

  private cambiar(id: string, cambio: Partial<ConversacionBandejaApi>): void {
    this.chats.update((l) => l.map((x) => (x.conversation_id === id ? { ...x, ...cambio } : x)));
    const abierta = this.abierta.conversacion();
    if (abierta?.conversation_id === id) this.abierta.actualizar({ ...abierta, ...cambio });
  }

  // ---------------------------------------------------------------- abrir y cerrar

  protected abrir(c: ConversacionBandejaApi): void {
    const otro = c.conversation_id !== this.abiertaId();
    if (otro && this.abierta.enCurso()) {
      this.porAbrir.set(c);
      return;
    }
    this.porAbrir.set(null);
    if (!this.abierta.abrir(c)) {
      this.bloqueo.set('No sabemos si salió lo último de este chat. Pulsa «Verificar» antes de abrir otro.');
      return;
    }
    this.bloqueo.set(null);
    this.ponerEnSuCuenta(c);
    if (!otro) return;
    this.alFondo = true;
    this.sostener = 0;
    this.topeAnterior = 0;
    this.recienAbierto = true;
    this.nuevos.set(0);
    this.primerNoLeido.set(null);
    this.faltaban = c.no_leidos ?? 0;
  }

  /** Las flechas de volver: 2 son los chats y 1, los WhatsApp. Si lo que se ve sumó páginas al navegador, se vuelve por ellas. */
  protected volverA(nivel: 1 | 2): void {
    const paginas = this.nivelDeLaUrl() - nivel;
    if (this.angosto() && paginas > 0 && (this.pagina().debajo ?? 0) >= paginas && !this.abierta.ocupada()) {
      // Las de los chats y las de lo que tengan encima.
      this.location!.historyGo(-paginas - this.capas.salir());
      return;
    }
    this.cerrar();
    if (nivel === 1 && !this.abiertaId()) this.ponerCuenta('');
  }

  private cerrar(): void {
    this.porAbrir.set(null);
    if (this.abierta.cerrar()) {
      this.conFicha.set(false);
      this.capas.olvidar();
      this.bloqueo.set(null);
    } else if (this.abierta.incierta()) {
      this.bloqueo.set('No sabemos si salió lo último de este chat. Pulsa «Verificar» antes de salir.');
    }
  }

  /**
   * «Atrás» y «adelante» en el celular. Atrás cierra lo que esté encima del chat y, si no hay nada, el chat; después, los chats de ese
   * WhatsApp, y quedan todos los WhatsApp. Adelante lo vuelve a abrir.
   */
  private alNavegar(): void {
    this.capas.atras();
    const [ruta, query] = (this.location?.path() ?? '').split('?');
    if (ruta !== '/conversaciones') return;
    const parametros = new URLSearchParams(query ?? '');
    const id = parametros.get('id');
    const cuenta = parametros.get('numero') ?? '';
    const abierta = this.abiertaId();
    const seCierra = !id && !!abierta;
    if (seCierra) {
      const enviando = this.abierta.enCurso();
      this.cerrar();
      if (this.abiertaId()) {
        // Con un envío en curso o sin confirmar el chat no se cierra: se dice por qué y la URL vuelve a decir cuál es.
        this.abierta.aviso.set(enviando ? 'Espera un momento: el mensaje todavía se está enviando.' : 'No sabemos si salió lo último. Pulsa «Verificar» antes de salir.');
        this.reponerUrl();
        return;
      }
    }
    // De un chat se vuelve a la lista de SU WhatsApp, aunque se llegara a él desde otro (por un aviso o la ficha).
    const cambia = cuenta !== this.cuenta() && (cuenta ? !seCierra : this.angosto());
    if (this.conCuentas() && cambia) this.ponerCuenta(cuenta, filtroBandejaDesdeQuery(parametros));
    if (seCierra && cuenta && cuenta !== this.cuenta()) this.reponerUrl();
    if (id && id !== abierta) void this.abrirPorId(id, null);
    else if (id && this.pagina().capa === 'ficha') this.abrirFicha(true);
  }

  /** La URL vuelve a decir lo que se ve cuando el navegador termina de ir a la otra página: antes, la borraría. */
  private reponerUrl(): void {
    setTimeout(() => {
      if (this.router?.currentNavigation()) this.reponerUrl();
      else if (this.location?.path().split('?')[0] === '/conversaciones') this.sincronizarUrl(this.filtro(), this.abiertaId(), this.cuenta());
    }, 50);
  }

  /** Lo que el navegador recuerda de esta página, en el celular. */
  private pagina(): Pagina {
    return (this.angosto() && (this.location?.getState() as Pagina | null)) || {};
  }

  protected abrirFicha(yaEnHistorial = false): void {
    if (this.conFicha()) return;
    this.antesDeLaFicha = document.activeElement as HTMLElement | null;
    this.conFicha.set(true);
    this.capaFicha = this.capas.abrir('ficha', () => this.ocultarFicha(), yaEnHistorial);
  }

  protected cerrarFicha(): void {
    this.ocultarFicha();
    this.capas.cerrada(this.capaFicha);
  }

  /** Escape cierra la ficha, si no había nada encima que cerrar antes. */
  protected alEscapar(e: Event): void {
    if (this.conFicha() && !e.defaultPrevented && !(e.target as HTMLElement).closest('[role="dialog"]')) this.cerrarFicha();
  }

  private ocultarFicha(): void {
    this.conFicha.set(false);
    // El foco se va con la ficha: vuelve a lo que la abrió.
    setTimeout(() => {
      if (document.activeElement === document.body && this.antesDeLaFicha?.isConnected) this.antesDeLaFicha.focus({ preventScroll: true });
    });
  }

  /** Un enlace `?id=` (la campana, Inicio, una ficha): se busca en lo que ya hay y, si no, en el bot. */
  private async abrirPorId(id: string, telefono: string | null): Promise<void> {
    const conocida = [...this.chats(), ...this.esperando()].find((c) => c.conversation_id === id);
    try {
      const c = conocida ?? (await this.bandeja.localizar(id, telefono));
      if (c) this.abrir(c);
      else this.bloqueo.set('No encontramos ese chat. Búscalo por su nombre o su teléfono.');
    } catch (e) {
      this.bloqueo.set(textoDeFallo(falloDe(e)));
    }
  }

  /** Dos pulsaciones seguidas mandan uno solo. */
  protected reintentar(texto: string): void {
    if (!this.envio.cola().some((m) => m.texto === texto)) void this.envio.mandar({ type: 'text', body: texto }, texto);
  }

  protected resolver(): void {
    this.resolviendo.set(false);
    void this.abierta.atender('CERRAR');
  }

  // ---------------------------------------------------------------- hilo

  private llegoElHilo(c: ConversacionBandejaApi, mensajes: MensajeBandeja[]): void {
    if (this.faltaban) {
      const entrantes = mensajes.filter((m) => m.direction === 'ENTRANTE');
      const primero = entrantes.at(-this.faltaban) ?? entrantes[0];
      if (primero) {
        this.primerNoLeido.set({ id: primero.message_id, cuantos: Math.min(this.faltaban, entrantes.length) });
        this.sostener = Date.now() + SOSTIENE_MS;
      }
      this.faltaban = 0;
    }
    const abriendo = this.recienAbierto;
    this.recienAbierto = false;
    // Quien lee más arriba todavía no vio lo que acaba de llegar.
    if (abriendo || this.alFondo) this.marcarLeido(c, mensajes);
  }

  private marcarLeido(c: ConversacionBandejaApi, mensajes: MensajeBandeja[]): void {
    if (!mensajes.length || (!c.no_leidos && !c.marcada_no_leida) || document.visibilityState !== 'visible') return;
    const id = c.conversation_id;
    this.cambiar(id, { no_leidos: 0, marcada_no_leida: false });
    // Si falla, la lista lo volverá a traer sin leer en el próximo sondeo.
    void this.bandeja.marcar(id, { leida: true, hasta: mensajes[mensajes.length - 1].sequence }).then(() => this.cargarLista(true), () => undefined);
  }

  protected async verAnteriores(): Promise<void> {
    const hilo = this.hilo()?.nativeElement;
    const primero = hilo?.querySelector<HTMLElement>('app-burbuja-chat');
    if (!hilo || !primero) return;
    const donde = () => primero.getBoundingClientRect().top + hilo.scrollTop;
    const antes = donde();
    // Lo de arriba crece: se compensa para que lo que se lee no se mueva. Safari no lo hace solo; a los que sí, se les pide que no.
    hilo.style.overflowAnchor = 'none';
    await this.abierta.cargarHilo({ anteriores: true });
    requestAnimationFrame(() => {
      hilo.scrollTop += donde() - antes;
      this.topeAnterior = hilo.scrollTop;
      requestAnimationFrame(() => (hilo.style.overflowAnchor = ''));
    });
  }

  protected verNuevos(): void {
    this.sostener = 0;
    this.alFondo = true;
    this.bajar();
    this.llegoAbajo();
  }

  private llegoAbajo(): void {
    this.nuevos.set(0);
    const c = this.abierta.conversacion();
    if (c) this.marcarLeido(c, this.abierta.mensajes());
  }

  /** Alguien movió el hilo: ya no se le lleva a ningún lado. */
  protected soltar(): void {
    this.sostener = 0;
  }

  protected alDesplazar(): void {
    const h = this.hilo()?.nativeElement;
    if (!h) return;
    const subio = h.scrollTop < this.topeAnterior - 1;
    this.topeAnterior = h.scrollTop;
    // Deja de seguir lo último solo quien sube: una foto que termina de cargar también aleja el final.
    if (h.scrollHeight - h.scrollTop - h.clientHeight < 48) this.alFondo = true;
    else if (subio) this.alFondo = false;
    if (this.alFondo && (this.nuevos() || this.abierta.conversacion()?.no_leidos)) this.llegoAbajo();
    if (h.scrollTop < 60 && h.scrollHeight > h.clientHeight && this.abierta.cursorAnteriores() && !this.abierta.cargandoAnteriores()) void this.verAnteriores();
  }

  private bajar(): void {
    const h = this.hilo()?.nativeElement;
    if (!h) return;
    h.scrollTop = h.scrollHeight;
    this.topeAnterior = h.scrollTop;
  }

  /** Deja arriba la marca «N mensajes no leídos», o baja del todo si lo que falta leer cabe en la pantalla. */
  private irAlNoLeido(): void {
    const h = this.hilo()?.nativeElement;
    const marca = h?.querySelector<HTMLElement>('.sin-leer');
    if (!h || !marca) return this.bajar();
    const arriba = h.scrollTop + marca.getBoundingClientRect().top - h.getBoundingClientRect().top - 12;
    this.alFondo = arriba >= h.scrollHeight - h.clientHeight - 1;
    if (this.alFondo) return this.bajar();
    h.scrollTop = arriba;
    this.topeAnterior = h.scrollTop;
  }

  // ---------------------------------------------------------------- para la vista

  private completarNumero(id: string, numeroVisible: string): void {
    this.numeros.update((lista) => lista.map((n) => n.id === id && !n.numeroVisible ? { ...n, numeroVisible } : n));
  }

  /** Dentro de un WhatsApp todos son suyos. Donde van juntos se dice de cuál es cada uno; con un solo número, solo los de una red. */
  protected cuentaDeFila(c: ConversacionBandejaApi): CuentaChat | null {
    if (this.cuentaActual() || (!this.conCuentas() && !esDeRed(c))) return null;
    return cuentaDeChat(c, this.cuentas());
  }

  /** Qué pantalla dice la URL: 1, los WhatsApp; 2, los chats de uno; 3, un chat. */
  private nivelDeLaUrl(): number {
    const query = new URLSearchParams(this.location?.path().split('?')[1] ?? '');
    return query.has('id') ? 3 : query.has('numero') || !this.conCuentas() ? 2 : 1;
  }

  /** La URL refleja lo que se ve, sin navegar. En el celular, entrar a un WhatsApp o a un chat suma una página: «atrás» vuelve por ellas. */
  private sincronizarUrl(f: FiltroBandeja, abierta: string | null, cuenta: string): void {
    if (!this.location) return;
    const lista = new URLSearchParams(queryDesdeFiltroBandeja(f));
    if (cuenta) lista.set('numero', cuenta);
    const query = new URLSearchParams(lista);
    if (abierta) query.set('id', abierta);
    const sube = (abierta ? 3 : cuenta || !this.conCuentas() ? 2 : 1) - this.nivelDeLaUrl();
    if (!this.angosto() || sube <= 0) {
      this.location.replaceState('/conversaciones', query.toString(), this.location.getState());
      return;
    }
    const debajo = this.pagina().debajo ?? 0;
    // De los WhatsApp directo a un chat (un aviso): debajo queda su lista.
    if (sube === 2) this.location.go('/conversaciones', lista.toString(), { debajo: debajo + 1 });
    this.location.go('/conversaciones', query.toString(), { debajo: debajo + sube });
  }

  /** En el celular el teclado tapa la página en vez de achicarla: el chat toma el alto que queda a la vista. */
  private seguirAlTeclado(raiz: HTMLElement, destruir: DestroyRef): void {
    const vista = globalThis.visualViewport;
    if (!vista) return;
    const medir = () => {
      raiz.style.setProperty('--alto-visible', `${vista.height}px`);
      raiz.style.setProperty('--corrido', `${vista.offsetTop}px`);
    };
    medir();
    vista.addEventListener('resize', medir);
    vista.addEventListener('scroll', medir);
    destruir.onDestroy(() => {
      vista.removeEventListener('resize', medir);
      vista.removeEventListener('scroll', medir);
    });
  }
}

/** El texto de un mensaje del equipo que no salió, si nadie lo volvió a mandar después. */
function repetible(m: MensajeBandeja, despues: readonly MensajeBandeja[]): string | null {
  if (m.source !== 'MANUAL' || estadoEntrega(m)?.clave !== 'no-salio') return null;
  const texto = textoDe(m);
  return texto && !despues.some((x) => x.direction === 'SALIENTE' && textoDe(x) === texto) ? texto : null;
}
const textoDe = (m: MensajeBandeja) => (m.content['type'] === 'text' ? cuerpoMensaje(m).trim() : '');

const instante = (c: ConversacionBandejaApi) => Date.parse(c.last_activity ?? '') || 0;

/**
 * La primera página nueva con lo que ya se había cargado debajo. De lo viejo se queda lo que va después del último de la página;
 * lo que iba dentro y no vino es que ya no es de esta vista. El chat abierto se queda donde estaba: leerlo lo saca de «No leídos»
 * y contestarlo, de «Por responder», y no debe desaparecer mientras se mira.
 */
export function mezclar(
  nuevos: ConversacionBandejaApi[],
  viejos: ConversacionBandejaApi[],
  abierto: string | null,
  hayMas: boolean,
): { lista: ConversacionBandejaApi[]; deAbajo: boolean } {
  const vinieron = new Set(nuevos.map((c) => c.conversation_id));
  const ultimo = nuevos.at(-1);
  const abajo = hayMas && ultimo
    ? viejos.filter((c) => !vinieron.has(c.conversation_id) && (!c.fijada || !!ultimo.fijada) && instante(c) < instante(ultimo) && c.conversation_id !== abierto)
    : [];
  const lista = [...nuevos, ...abajo];
  const i = viejos.findIndex((c) => c.conversation_id === abierto);
  if (i >= 0 && !vinieron.has(abierto!)) lista.splice(Math.min(i, lista.length), 0, viejos[i]);
  return { lista, deAbajo: abajo.length > 0 };
}
