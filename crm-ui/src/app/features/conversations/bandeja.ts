import { CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { Location, NgTemplateOutlet } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { Component, DestroyRef, ElementRef, OnInit, computed, effect, inject, input, output, resource, signal, untracked, viewChild } from '@angular/core';
import { AparienciaStore } from '../../core/apariencia/apariencia';
import type { CuentaDeRed } from '../../core/api/models/cuenta-de-red';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import { BandejaApi, CambioMarcas, ConversacionBandejaApi, MensajeBandeja, falloDe } from '../../core/conversaciones/bandeja-api';
import {
  FILTRO_BANDEJA_VACIO,
  FiltroBandeja,
  IdVistaBandeja,
  VISTAS_A_LA_VISTA,
  VISTAS_BANDEJA,
  VISTAS_EN_MAS,
  consultaBandeja,
  filtroBandejaDesdeQuery,
  queryDesdeFiltroBandeja,
  textoVacioBandeja,
  textoVacioDeAlcance,
} from '../../core/conversaciones/filtros';
import { PaseApi, textoDeMotivo } from '../../core/conversaciones/pase-api';
import { Numero, NumerosApi, numeroLegible } from '../../core/numeros/numeros-api';
import { Icono } from '../../shared/icono';
import { Dialogo } from '../../shared/ui/dialogo';
import { FILTRO_RED, NOMBRE_CANAL, esDeRed, motivoVentanaDeRed } from '../redes/automatizaciones/conversacion-red';
import { BurbujaChat } from './burbuja-chat';
import { CabeceraChat } from './cabecera-chat';
import { CabezaMenu } from './cabeza-menu';
import { CELULAR, Capa, CapaDeDialogo, Capas, conHojas, esCelular } from './capas';
import { ConversacionAbierta } from './conversacion-abierta';
import { EnvioConversacion } from './envio';
import { FichaChat } from './ficha-chat';
import { FilaChat } from './fila-chat';
import { Linea, LineaChat, lineasDe } from './linea-chat';
import { NumerosChat } from './numeros-chat';
import { claveDeDia, cuerpoMensaje, diaDeMensaje, estadoEntrega, minutosDeVentana, textoCopiable, textoDeFallo } from './presentacion';
import { Responder } from './responder';

/** Cada cuánto se refrescan la lista y el hilo: lo mismo que el contador (SC-005). */
export const SONDEO_BANDEJA_MS = 5_000;
/** Cuánto se espera a que se termine de escribir en el buscador. */
export const ESPERA_BUSQUEDA_MS = 250;
/** Cuánto dura a la vista el aviso de que algo se hizo. */
const DURA_AVISO_MS = 4_000;
/** Cuánto se sostiene el hilo en el primer mensaje no leído mientras cargan las fotos, si nadie lo mueve. */
const SOSTIENE_MS = 4_000;
/** El número elegido la última vez, en este navegador. */
export const CLAVE_NUMERO = 'crm.chats.numero';
/** Lo que trae una URL que ya dice qué ver: ahí no manda el número de la última vez. */
const YA_DICE_QUE_VER = ['vista', 'q', 'id', 'pestana', 'pendientes'];

type Lector = { get(nombre: string): string | null };

/** Lo que va en el hilo: un mensaje, o la marca de otro día o de dónde empieza lo no leído, justo antes de él. */
interface Renglon {
  m: MensajeBandeja;
  dia: string | null;
  nuevos: number;
  /** El texto que se copia; nulo si no tiene. */
  copiable: string | null;
  /** El texto que se puede volver a mandar: es del equipo, no salió y la ventana sigue abierta. */
  repetible: string | null;
  /** Aquí el bot pasó el chat a una persona: la nota interna va antes de este mensaje. */
  nota: boolean;
}

/**
 * Los chats del bot nuevo como en WhatsApp (specs 011 y 052): los números a la vista, la lista por último mensaje y el chat.
 *
 * En la computadora se ve todo a la vez; en el celular, la lista o el chat a pantalla completa, y «atrás» vuelve a la lista.
 * Todo pasa por `/api/bandeja/**` del CRM, que habla con el bot en nombre de «Consola del equipo».
 *
 * Se refresca cada 5 s con la pestaña visible, salvo mientras hay una acción en curso o incierta. Los mensajes nuevos no mueven
 * el hilo mientras alguien lee más arriba: aparece «2 mensajes nuevos».
 */
@Component({
  selector: 'app-bandeja-conversaciones',
  imports: [RouterLink, NgTemplateOutlet, CdkMenu, CdkMenuItem, CdkMenuTrigger, Icono, Dialogo, CapaDeDialogo, CabezaMenu, NumerosChat, LineaChat, FilaChat, CabeceraChat, BurbujaChat, Responder, FichaChat],
  providers: [ConversacionAbierta, EnvioConversacion],
  host: { '[class.con-chat]': '!!abierta.conversacion()' },
  template: `
    <section class="marco" [class.con-chat]="!!abierta.conversacion()" [class.con-ficha]="conFicha()">
      <!-- ------------------------------------------------ lista -->
      <div class="lista">
        <header>
          <div class="titulo">
            <div>
              <h1>{{ titulo().nombre }}</h1>
              @if (sinConexion()) { <p class="urgente" role="status">Sin conexión con el bot: lo que ves puede no estar al día</p> }
              @else if (titulo().detalle; as d) { <p>{{ d }}</p> }
            </div>
            @if (variosNumeros()) {
              <button type="button" class="ver-lineas" aria-haspopup="dialog" (click)="verLineas.set(true)">
                <app-icono nombre="whatsapp" />Ver líneas<app-icono nombre="desplegar" />
              </button>
            }
            <button type="button" class="redondo" (click)="cambiarTema()" [title]="oscuro() ? 'Usar modo claro' : 'Usar modo oscuro'" [attr.aria-label]="oscuro() ? 'Usar modo claro' : 'Usar modo oscuro'">
              <app-icono [nombre]="oscuro() ? 'sol' : 'luna'" />
            </button>
            <button type="button" class="redondo" [cdkMenuTriggerFor]="menu" aria-label="Más opciones"><app-icono nombre="opciones" /></button>
          </div>
          @if (variosNumeros()) {
            <app-numeros-chat [lineas]="lineas()" [(verLineas)]="verLineas" [elegido]="numeroFiltro()" [sinLeer]="sinLeer()" (elegir)="elegirNumero($event)" />
          }
          <div class="buscador">
            <app-icono nombre="buscar" />
            <input #buscador type="search" [value]="filtro().q" (input)="buscar(buscador.value)" enterkeyhint="search"
                   placeholder="Buscar nombre o número" aria-label="Buscar nombre, teléfono o mensaje" />
          </div>
          <div class="cv-chips" role="group" aria-label="Qué chats ver">
            @for (v of vistas; track v.id) {
              <button type="button" class="filtro" [class.activo]="elegida(v.id)" [attr.aria-pressed]="elegida(v.id)" (click)="elegir(v.id)">
                {{ v.etiqueta }}@if (cuantos(v.id); as n) { <b class="num">{{ n > 99 ? '99+' : n }}</b> }
              </button>
            }
          </div>
          @if (masAbierto() || deMas()) {
            <div class="mas-filtros" role="group" aria-label="Más filtros">
              <p><b>Más filtros</b><button type="button" (click)="quitarMas()">{{ deMas() ? 'Quitar' : 'Cerrar' }}</button></p>
              <div class="cv-chips" role="group" aria-label="Más vistas">
                @for (v of vistasEnMas; track v.id) {
                  <button type="button" class="filtro" [class.activo]="elegida(v.id)" [attr.aria-pressed]="elegida(v.id)" (click)="elegir(v.id)">{{ v.etiqueta }}</button>
                }
              </div>
              <select aria-label="Red" (change)="elegirRed($any($event.target).value)">
                @for (r of redes; track r.valor) { <option [value]="r.valor" [selected]="r.valor === redFiltro()">{{ r.etiqueta }}</option> }
              </select>
              @if (cuentasDeLaRed().length > 0) {
                <select aria-label="Cuenta" (change)="elegirCuenta($any($event.target).value)">
                  <option value="" [selected]="!cuentaFiltro()">Todas las cuentas de {{ nombreRed() }}</option>
                  @for (k of cuentasDeLaRed(); track k.id) { <option [value]="k.id" [selected]="k.id === cuentaFiltro()">&#64;{{ k.usuario }}</option> }
                </select>
              }
            </div>
          }
        </header>

        <div class="desplaza">
          @if (filtro().vista === 'archivadas' && !buscando()) {
            <button type="button" class="archivados" (click)="elegir('todas')"><app-icono nombre="volver" /><span>Archivados</span></button>
          } @else if (filtro().vista === 'todas' && !buscando() && archivadas() > 0) {
            <button type="button" class="archivados" (click)="elegir('archivadas')"><app-icono nombre="archivar" /><span>Archivados</span><span class="num">{{ archivadas() }}</span></button>
          }
          @if (errorLista(); as e) {
            <p class="nota mala" role="alert">{{ e }}</p>
          } @else if (chats().length === 0) {
            <p class="nota">{{ cargando() ? 'Cargando los chats…' : vacio() }}</p>
            @if (buscando() && numeroFiltro() && !cargando()) {
              <button type="button" class="en-todos" (click)="filtrarNumero('')">Buscar en todos los números</button>
            }
          } @else if (avisoLista(); as a) {
            <p class="nota mala" role="status">{{ a }}</p>
          }
          <ul class="cv-filas" aria-label="Chats">
            @for (c of chats(); track c.conversation_id) {
              <li>
                <app-fila-chat [chat]="c" [ahora]="ahora()" [activa]="c.conversation_id === abiertaId()" [linea]="lineaDe(c)"
                               [borrador]="abierta.borradores()[c.conversation_id] ?? ''" [marcarArchivado]="buscando()"
                               (abrir)="abrir(c)" (marcar)="marcar(c, $event)" />
              </li>
            }
          </ul>
          @if (siguiente()) {
            <button type="button" class="cargar-mas" (click)="cargarMas()" [disabled]="cargandoMas()">{{ cargandoMas() ? 'Cargando más chats…' : 'Cargar más' }}</button>
          }
        </div>
        @if (bloqueo(); as b) { <p class="bloqueo" role="alert">{{ b }}</p> }
      </div>

      <!-- ------------------------------------------------ chat -->
      <article class="chat" aria-label="Chat abierto">
        @if (abierta.conversacion(); as c) {
          @let linea = lineaDe(c);
          <app-cabecera-chat [chat]="c" [ahora]="ahora()" [linea]="linea" [fichaAbierta]="conFicha()"
                             (volver)="volver()" (ficha)="conFicha() ? cerrarFicha() : abrirFicha()" (marcar)="marcar(c, $event)" (resolver)="resolviendo.set(true)" />
          @if (otrasLineas().length) {
            <div class="otras-lineas">
              También escribió a
              @for (otra of otrasLineas(); track otra.chat.conversation_id) {
                <button type="button" (click)="irAOtraLinea(otra.chat)" [disabled]="abierta.ocupada()">
                  <app-linea-chat [linea]="otra.linea" /><app-icono nombre="flecha" />
                </button>
              }
            </div>
          }
          @if (abierta.error(); as e) { <p class="tira mala" role="alert">{{ e }}</p> }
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
                  @if (r.nota) { <ng-container [ngTemplateOutlet]="nota" /> }
                  @if (r.dia) { <li class="separador"><span>{{ r.dia }}</span></li> }
                  @if (r.nuevos) { <li class="separador sin-leer"><span>{{ r.nuevos === 1 ? '1 mensaje no leído' : r.nuevos + ' mensajes no leídos' }}</span></li> }
                  <li [class.saliente]="r.m.direction === 'SALIENTE'">
                    <app-burbuja-chat [mensaje]="r.m" [conversacionId]="c.conversation_id" />
                    @if (r.repetible; as t) {
                      <button type="button" class="reintentar" (click)="reintentar(t)" [disabled]="abierta.ocupada()">Reintentar</button>
                    }
                    @if (r.copiable) {
                      <button type="button" class="del-mensaje" [cdkMenuTriggerFor]="menuMensaje" [cdkMenuTriggerData]="{ texto: r.copiable }" aria-label="Opciones del mensaje"><app-icono nombre="desplegar" /></button>
                    }
                  </li>
                } @empty {
                  <li class="vacio">{{ abierta.errorHilo() ?? (abierta.cargandoHilo() ? 'Cargando el chat…' : 'Todavía no hay mensajes.') }}</li>
                }
                @if (notaAlFinal()) { <ng-container [ngTemplateOutlet]="nota" /> }
                @for (p of envio.cola(); track p) {
                  <li class="saliente">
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
            <button type="button" class="nuevos" (click)="verNuevos()">{{ nuevos() === 1 ? '1 mensaje nuevo' : nuevos() + ' mensajes nuevos' }} · Ver</button>
          }
          @if (linea) {
            <div class="origen-respuesta" [attr.data-color]="linea.color">
              <app-icono nombre="candado" />Responder desde <strong>{{ linea.completa }}</strong>
            </div>
          }
          <app-responder [ahora]="ahora()" [motivo]="ventanaDeRed()" [persona]="c.contacto?.nombre ?? c.nombre ?? null" />
        } @else {
          <p class="vacio">Elige un chat para ver sus mensajes.</p>
        }
      </article>

      @if (conFicha() && abierta.conversacion(); as c) {
        <div class="tras-ficha" (click)="cerrarFicha()" aria-hidden="true"></div>
        <app-ficha-chat class="ficha" [chat]="c" [ahora]="ahora()" [numero]="lineaDe(c)?.completa ?? null" (cerrar)="cerrarFicha()" />
      }
    </section>

    @if (resolviendo()) {
      <app-dialogo appCapa titulo="¿Marcar como resuelta?" (cerrar)="resolviendo.set(false)">
        <p class="pregunta">El chat sale de los pendientes. Si vuelve a escribir, aparecerá otra vez.</p>
        <p class="botones">
          <button type="button" (click)="resolviendo.set(false)">Cancelar</button>
          <button type="button" class="primary" data-foco (click)="resolver()">Sí, resuelta</button>
        </p>
      </app-dialogo>
    }

    <ng-template #nota>
      <li class="nota-interna"><button type="button" (click)="abrirFicha()" title="Ver el resumen en la ficha">Nota interna: {{ notaDelPase() }}</button></li>
    </ng-template>
    <ng-template #menu>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Más opciones" />
        @if (celular()) {
          <a cdkMenuItem routerLink="/inicio" [replaceUrl]="enHoja()"><app-icono nombre="inicio" />Ir al inicio del CRM</a>
        }
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="masAbierto.set(true)"><app-icono nombre="filtros" />Más filtros</button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="exportar.emit()"><app-icono nombre="descargar" />Exportar a Excel</button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="historial.emit()"><app-icono nombre="reloj" />Historial del bot anterior</button>
      </div>
    </ng-template>
    <ng-template #menuMensaje let-texto="texto">
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Opciones del mensaje" />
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
  private readonly pendientes = inject(AtencionPendiente);
  private readonly bandeja = inject(BandejaApi);
  private readonly numerosApi = inject(NumerosApi);
  private readonly pases = inject(PaseApi);
  private readonly capas = inject(Capas);
  private readonly router = inject(Router, { optional: true });
  private capaFicha: Capa | null = null;
  private readonly location = inject(Location, { optional: true });

  protected readonly vistas = VISTAS_A_LA_VISTA.map((id) => VISTAS_BANDEJA.find((v) => v.id === id)!);
  protected readonly vistasEnMas = VISTAS_EN_MAS.map((id) => VISTAS_BANDEJA.find((v) => v.id === id)!);
  protected readonly redes = FILTRO_RED;

  protected readonly filtro = signal<FiltroBandeja>(FILTRO_BANDEJA_VACIO);
  /** Instagram, Facebook…: está en «Más filtros». Con una red elegida no hay número elegido, y al revés. */
  protected readonly redFiltro = signal('');
  protected readonly cuentaFiltro = signal('');
  protected readonly numeroFiltro = signal('');
  protected readonly masAbierto = signal(false);
  /** Las cuentas de Instagram y Facebook conectadas. Se piden una vez, la primera vez que se elige una red. */
  private readonly cuentasDeRedes = signal<CuentaDeRed[]>([]);
  private cuentasPedidas = false;
  private readonly numeros = signal<Numero[]>([]);
  protected readonly lineas = computed(() => lineasDe(this.numeros()));
  protected readonly verLineas = signal(false);

  protected readonly chats = signal<ConversacionBandejaApi[]>([]);
  protected readonly siguiente = signal<string | null>(null);
  protected readonly cargando = signal(true);
  protected readonly cargandoMas = signal(false);
  protected readonly errorLista = signal<string | null>(null);
  protected readonly avisoLista = signal<string | null>(null);
  protected readonly bloqueo = signal<string | null>(null);
  protected readonly archivadas = signal(0);
  /** Chats sin leer de cada número o cuenta de red. */
  protected readonly sinLeer = signal<Record<string, number>>({});
  /** Chats que esperan a una persona, de cada número. */
  private readonly esperan = signal<Record<string, number>>({});

  protected readonly conFicha = signal(false);
  protected readonly resolviendo = signal(false);
  protected readonly nuevos = signal(0);
  protected readonly ahora = signal(Date.now());

  /** El selector aparece cuando hay más de una línea. */
  protected readonly variosNumeros = computed(() => this.numeros().length > 1);
  protected readonly buscando = computed(() => this.filtro().q.trim().length > 0);
  protected readonly cuentasDeLaRed = computed(() => {
    const red = this.redFiltro() === 'instagram' ? 'INSTAGRAM' : this.redFiltro() === 'facebook' ? 'FACEBOOK' : null;
    return red ? this.cuentasDeRedes().filter((k) => k.red === red) : [];
  });
  protected readonly nombreRed = computed(() => NOMBRE_CANAL[this.redFiltro()] ?? 'la red');
  protected readonly titulo = computed(() => {
    if (this.redFiltro()) return { nombre: this.nombreRed(), detalle: null };
    const unica = this.numeros().length === 1 ? this.numeros()[0] : null;
    if (unica) {
      const telefono = numeroLegible(unica.numeroVisible);
      return { nombre: unica.nombre || telefono, detalle: unica.nombre ? telefono : null };
    }
    return { nombre: 'Conversaciones', detalle: null };
  });
  protected readonly sinConexion = this.pendientes.sinConexion;
  private readonly apariencia = inject(AparienciaStore);
  protected readonly oscuro = this.apariencia.oscuro;
  /** El filtro elegido dentro de «Más filtros»; nulo si no hay ninguno. Mientras haya uno, quedan a la vista. */
  protected readonly deMas = computed(() => {
    const vista = this.vistasEnMas.find((v) => v.id === this.filtro().vista)?.etiqueta;
    const red = this.redFiltro() ? this.nombreRed() : null;
    return vista && red ? `${vista} · ${red}` : (vista ?? red);
  });
  protected readonly vacio = computed(() => {
    const linea = this.lineas().find((n) => n.id === this.numeroFiltro());
    if (this.buscando() && linea) return `Ningún chat de ${linea.nombre} coincide con lo que buscas.`;
    const usuario = this.cuentasDeLaRed().find((k) => k.id === this.cuentaFiltro())?.usuario ?? null;
    return textoVacioDeAlcance(this.filtro(), { red: this.redFiltro(), usuario }) ?? textoVacioBandeja(this.filtro());
  });

  protected readonly abiertaId = computed(() => this.abierta.conversacion()?.conversation_id ?? null);
  /** La búsqueda también encuentra chats que el filtro o la paginación dejan fuera. */
  private readonly relacionados = resource({
    params: () => {
      const c = this.abierta.conversacion();
      if (!this.variosNumeros() || !c?.cuentaId || esDeRed(c)) return undefined;
      return c.interlocutor.replace(/\D/g, '') || undefined;
    },
    loader: ({ params }) => this.bandeja.porTelefono(params),
  });

  protected readonly otrasLineas = computed(() => {
    const c = this.abierta.conversacion();
    if (!this.variosNumeros() || !c?.cuentaId || esDeRed(c)) return [];
    const telefono = c.interlocutor.replace(/\D/g, '');
    if (!telefono) return [];
    const otras = new Map<string, { chat: ConversacionBandejaApi; linea: Linea }>();
    const resultados = this.relacionados.hasValue() ? this.relacionados.value() : [];
    // La búsqueda acepta coincidencias parciales. Solo un teléfono completo idéntico vincula dos chats.
    for (const chat of [...this.chats(), ...resultados]) {
      if (!chat.cuentaId || chat.cuentaId === c.cuentaId || otras.has(chat.cuentaId) || esDeRed(chat)) continue;
      if (chat.interlocutor.replace(/\D/g, '') !== telefono || chat.conversation_id === c.conversation_id) continue;
      const linea = this.lineaDe(chat);
      if (linea) otras.set(chat.cuentaId, { chat, linea });
    }
    return [...otras.values()];
  });

  protected readonly ventanaDeRed = computed(() => {
    const c = this.abierta.conversacion();
    return c ? motivoVentanaDeRed(c, this.ahora()) : null;
  });
  /** Por qué el chat espera a una persona. Cuánto espera lo dice la lista. */
  protected readonly notaDelPase = computed(() => {
    const c = this.abierta.conversacion();
    if (c?.state !== 'PENDIENTE_HUMANO' || !c.pase || !this.abierta.mensajes().length) return null;
    const motivo = textoDeMotivo(c.pase);
    return `${motivo.charAt(0).toLocaleLowerCase('es-PE')}${motivo.slice(1).replace(/\.$/, '')}.`;
  });

  /** Cuándo el bot pasó el chat a una persona: la nota va en ese punto del hilo. */
  private readonly paseEn = signal<string | null>(null);
  private readonly claveDelPase = computed(() => {
    const c = this.abierta.conversacion();
    return c?.state === 'PENDIENTE_HUMANO' && c.pase ? `${c.conversation_id} ${c.pase.motivo}` : null;
  });
  protected readonly notaAlFinal = computed(() => !!this.notaDelPase() && !this.renglones().some((r) => r.nota));

  /** El primer mensaje que faltaba leer al abrir el chat, y cuántos eran. */
  private readonly primerNoLeido = signal<{ id: string; cuantos: number } | null>(null);
  protected readonly renglones = computed<Renglon[]>(() => {
    const ahora = this.ahora();
    const nuevo = this.primerNoLeido();
    const mensajes = this.abierta.mensajes();
    const pase = this.notaDelPase() && Date.parse(this.paseEn() ?? '');
    const trasElPase = pase ? mensajes.find((m) => Date.parse(m.occurred_at) > pase)?.message_id : undefined;
    const conVentana = minutosDeVentana(this.abierta.conversacion()?.window_until, ahora) !== null;
    let dia = '';
    return mensajes.map((m, i) => {
      const suDia = claveDeDia(m.occurred_at);
      const cambia = suDia !== dia;
      dia = suDia;
      return { m, dia: cambia ? diaDeMensaje(m.occurred_at, ahora) : null, nuevos: nuevo?.id === m.message_id ? nuevo.cuantos : 0, copiable: textoCopiable(m), repetible: conVentana ? repetible(m, mensajes.slice(i + 1)) : null, nota: m.message_id === trasElPase };
    });
  });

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
  /** De dónde se abrió la ficha: al cerrarla se vuelve ahí. */
  private antesDeLaFicha: HTMLElement | null = null;
  private ultimoCambio = 0;
  private espera_: ReturnType<typeof setTimeout> | undefined;
  /** El chat que se pidió abrir mientras salía un mensaje: se abre en cuanto termine. */
  private readonly porAbrir = signal<ConversacionBandejaApi | null>(null);
  /** Cuántos faltaban leer en el chat que se acaba de abrir, hasta que llegue su hilo. */
  private faltaban = 0;
  /** Se entró con un enlace a un chat que todavía no abre: hasta saber, la URL no se toca. */
  private readonly llegando = signal(false);
  /** Abrir el chat añadió una entrada al historial del navegador: volver es ir atrás. */
  private empujada = false;

  ngOnInit(): void {
    // Sin los números (bot caído) no hay filtro por número: la lista sigue igual.
    void this.numerosApi.listar().catch(() => []).then((n) => {
      this.numeros.set(n.filter((x) => x.estado !== 'POR_CONECTAR'));
      // El número de la última vez ya no está, o no hay entre cuáles elegir: un filtro que no se ve escondería chats.
      if (this.numeroFiltro() && (!this.variosNumeros() || !this.numeros().some((x) => x.id === this.numeroFiltro()))) this.filtrarNumero('');
    });
    const consulta = this.consulta();
    this.numeroFiltro.set(consulta?.get('numero') ?? (YA_DICE_QUE_VER.some((p) => consulta?.get(p)) ? '' : numeroGuardado()));
    if (!consulta) return;
    this.filtro.set(filtroBandejaDesdeQuery(consulta));
    const id = consulta.get('id');
    if (!id) return;
    // Se vuelve con «atrás» a un chat que tenía la ficha abierta (se fue a Contactos, por ejemplo).
    const pagina = this.pagina();
    const conFicha = pagina.capa === 'ficha';
    this.empujada = !!pagina.chat;
    this.llegando.set(true);
    void this.abrirPorId(id, consulta.get('tel')).then(() => {
      if (conFicha && this.abiertaId() === id) this.abrirFicha(true);
      this.llegando.set(false);
    });
  }

  constructor() {
    const destruir = inject(DestroyRef);
    this.capas.encender();
    destruir.onDestroy(() => this.capas.apagar());
    // Conserva los números que la bandeja completa aunque luego se elija otra línea.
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
        else if (n.principal && numeros.length > 1 && !consultadoPrincipal && !this.cargando() && !this.errorLista()) {
          // Al recargar con otra línea filtrada la primera página no trae chats del principal.
          consultadoPrincipal = true;
          void this.bandeja.numeroDeCuenta(n.id).then((tel) => {
            if (tel) this.completarNumero(n.id, tel);
          }).catch(() => { /* Sin teléfono se conserva el nombre. */ });
        }
      }
    });
    // Al entrar y al cambiar de vista o de búsqueda: la lista desde la primera página.
    effect(() => {
      this.filtro();
      untracked(() => void this.cargarLista());
    });
    effect(() => {
      if (!this.llegando()) this.sincronizarUrl(this.filtro(), this.abiertaId(), this.numeroFiltro());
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
    effect(() => {
      const clave = this.claveDelPase();
      untracked(() => void this.ubicarElPase(clave));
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

  // ---------------------------------------------------------------- lista

  protected elegir(vista: IdVistaBandeja): void {
    clearTimeout(this.espera_);
    this.filtro.set({ vista, q: '' });
  }

  /** Al buscar se busca en todos los chats: ninguna vista queda marcada. */
  protected elegida(vista: IdVistaBandeja): boolean {
    return !this.buscando() && this.filtro().vista === vista;
  }

  protected elegirNumero(id: string): void {
    const actual = this.abierta.conversacion();
    if (id && actual && id !== actual.cuentaId) {
      if (this.abierta.ocupada()) {
        this.abierta.aviso.set(this.abierta.incierta() ? 'Pulsa «Verificar» antes de cambiar de línea.' : 'Espera a que termine el envío para cambiar de línea.');
        return;
      }
      this.cerrar();
    }
    guardarNumero(id);
    this.filtrarNumero(id);
  }

  protected irAOtraLinea(c: ConversacionBandejaApi): void {
    if (this.abierta.ocupada() || !c.cuentaId) return;
    this.abrir(c);
    if (this.numeroFiltro()) this.elegirNumero(c.cuentaId);
  }

  protected filtrarNumero(id: string): void {
    if (id !== this.numeroFiltro() || this.redFiltro()) this.chats.set([]);
    this.numeroFiltro.set(id);
    this.redFiltro.set('');
    this.cuentaFiltro.set('');
    void this.cargarLista();
  }

  protected elegirRed(valor: string): void {
    this.redFiltro.set(valor);
    this.cuentaFiltro.set('');
    // Una red no es de ningún número; al quitarla se vuelve al que estaba elegido.
    const guardado = numeroGuardado();
    this.numeroFiltro.set(!valor && this.variosNumeros() && this.numeros().some((n) => n.id === guardado) ? guardado : '');
    if ((valor === 'instagram' || valor === 'facebook') && !this.cuentasPedidas) {
      this.cuentasPedidas = true;
      void this.bandeja.cuentasDeRedes().then((c) => this.cuentasDeRedes.set(c)).catch(() => (this.cuentasPedidas = false));
    }
    void this.cargarLista();
  }

  protected elegirCuenta(id: string): void {
    this.cuentaFiltro.set(id);
    void this.cargarLista();
  }

  protected buscar(q: string): void {
    clearTimeout(this.espera_);
    this.espera_ = setTimeout(() => this.filtro.update((f) => ({ ...f, q })), ESPERA_BUSQUEDA_MS);
  }

  /** Cierra «Más filtros» y, si había uno elegido, vuelve a «Todos». */
  protected quitarMas(): void {
    this.masAbierto.set(false);
    if (this.redFiltro()) this.elegirRed('');
    if (this.deMas()) this.elegir('todas');
  }

  /** Claro u oscuro, para toda la consola en este navegador: es el mismo ajuste de Apariencia. */
  protected cambiarTema(): void {
    this.apariencia.actualizar({ tema: this.oscuro() ? 'claro' : 'oscuro' });
  }

  /** En el celular no está el menú del CRM: la salida va en «Más opciones». */
  protected celular(): boolean {
    return esCelular();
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

  /** El número de un chip, del número elegido o de todos. De una red no se sabe, así que no se dice. */
  protected cuantos(vista: IdVistaBandeja): number {
    if (this.redFiltro()) return 0;
    const numero = this.numeroFiltro();
    if (vista === 'esperan') return numero ? (this.esperan()[numero] ?? 0) : this.pendientes.total();
    if (vista !== 'no-leidos') return 0;
    return numero ? (this.sinLeer()[numero] ?? 0) : Object.values(this.sinLeer()).reduce((a, b) => a + b, 0);
  }

  private pedido() {
    const red = this.redFiltro();
    const cuenta = this.cuentaFiltro();
    const numero = this.numeroFiltro();
    return { ...consultaBandeja(this.filtro()), ...(red ? { red } : {}), ...(cuenta ? { cuenta } : {}), ...(numero ? { numero } : {}) };
  }

  protected async cargarMas(): Promise<void> {
    const cursor = this.siguiente();
    if (!cursor || this.cargandoMas()) return;
    this.cargandoMas.set(true);
    try {
      const pagina = await this.bandeja.listar(this.pedido(), cursor);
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
    // «Cargar más» en marcha: pedir otra vez la primera página descartaría la que viene en camino.
    if (silencioso && this.cargandoMas()) return;
    if (!silencioso) {
      this.cargando.set(true);
      this.siguiente.set(null);
    }
    try {
      const pagina = await this.bandeja.listar(this.pedido());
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
      const porCuenta = pagina.no_leidas_por_cuenta ?? [];
      this.sinLeer.set(Object.fromEntries(porCuenta.map((g) => [g.cuentaId, g.no_leidas])));
      this.esperan.set(Object.fromEntries(porCuenta.map((g) => [g.cuentaId, g.esperan ?? 0])));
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
    if ((cambio.leida === false || cambio.archivada) && id === this.abiertaId()) this.volver();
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
    if (!otro) return;
    this.alFondo = true;
    this.sostener = 0;
    this.topeAnterior = 0;
    this.recienAbierto = true;
    this.nuevos.set(0);
    this.primerNoLeido.set(null);
    this.faltaban = c.no_leidos ?? 0;
  }

  /** La flecha del celular. Si abrir el chat sumó una página al navegador, se vuelve por ella. */
  protected volver(): void {
    if (!this.empujada || this.abierta.ocupada()) return this.cerrar();
    // La página del chat y las de lo que tenga encima.
    this.location?.historyGo(-1 - this.capas.salir());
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
   * «Atrás» y «adelante» en el celular. Atrás cierra lo que esté encima del chat y, si no hay nada, el chat, y deja la lista
   * como estaba. Adelante vuelve a abrirlo.
   */
  private alNavegar(): void {
    this.capas.atras();
    const [ruta, query] = (this.location?.path() ?? '').split('?');
    if (ruta !== '/conversaciones') return;
    const id = new URLSearchParams(query ?? '').get('id');
    const abierta = this.abiertaId();
    if (id && id !== abierta) {
      this.empujada = true;
      void this.abrirPorId(id, null);
    } else if (id && this.pagina().capa === 'ficha') {
      this.abrirFicha(true);
    } else if (!id && abierta) {
      this.empujada = false;
      const enviando = this.abierta.enCurso();
      this.cerrar();
      if (!this.abiertaId()) return;
      // Con un envío en curso o sin confirmar el chat no se cierra: se dice por qué y la URL vuelve a decir cuál es.
      this.abierta.aviso.set(enviando ? 'Espera un momento: el mensaje todavía se está enviando.' : 'No sabemos si salió lo último. Pulsa «Verificar» antes de salir.');
      this.reponerPagina(abierta);
    }
  }

  /** Vuelve a poner la página del chat, cuando el navegador termina de ir a la lista: antes, la borraría. */
  private reponerPagina(id: string): void {
    setTimeout(() => {
      if (this.abiertaId() !== id || this.empujada) return;
      if (this.router?.currentNavigation()) this.reponerPagina(id);
      else this.sincronizarUrl(this.filtro(), id, this.numeroFiltro());
    }, 50);
  }

  /** Lo que el navegador recuerda de esta página, en el celular. */
  private pagina(): { chat?: boolean; capa?: string } {
    return (esCelular() && (this.location?.getState() as { chat?: boolean; capa?: string } | null)) || {};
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

  private ocultarFicha(): void {
    this.conFicha.set(false);
    // El foco se va con la ficha: vuelve a lo que la abrió.
    setTimeout(() => {
      if (document.activeElement === document.body && this.antesDeLaFicha?.isConnected) this.antesDeLaFicha.focus({ preventScroll: true });
    });
  }

  /** Un enlace `?id=` (la campana, Inicio, una ficha): se busca en lo que ya hay y, si no, en el bot. */
  private async abrirPorId(id: string, telefono: string | null): Promise<void> {
    const conocida = [...this.chats(), ...(this.pendientes.items() as ConversacionBandejaApi[])].find((c) => c.conversation_id === id);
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

  /** La hora del pase no viene en la lista. Si no se sabe, la nota va al final. */
  private async ubicarElPase(clave: string | null): Promise<void> {
    this.paseEn.set(null);
    const id = this.abiertaId();
    if (!clave || !id) return;
    const pase = await this.pases.leer(id).catch(() => null);
    if (pase && clave === this.claveDelPase()) this.paseEn.set(pase.abierto_en);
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

  protected lineaDe(c: ConversacionBandejaApi): Linea | null {
    if (!this.variosNumeros() || esDeRed(c)) return null;
    return this.lineas().find((n) => n.id === c.cuentaId) ?? null;
  }

  /** La URL refleja lo que se ve, sin navegar. En el celular, abrir un chat suma una página: «atrás» vuelve a la lista. */
  private sincronizarUrl(f: FiltroBandeja, abierta: string | null, numero: string): void {
    if (!this.location) return;
    const query = new URLSearchParams(queryDesdeFiltroBandeja(f));
    if (numero) query.set('numero', numero);
    if (!abierta) {
      this.empujada = false;
      this.location.replaceState('/conversaciones', query.toString());
      return;
    }
    const enLista = !new URLSearchParams(this.location.path().split('?')[1] ?? '').has('id');
    query.set('id', abierta);
    if (enLista && globalThis.matchMedia?.(CELULAR).matches) {
      this.empujada = true;
      this.location.go('/conversaciones', query.toString(), { chat: true });
    } else {
      this.location.replaceState('/conversaciones', query.toString(), this.location.getState());
    }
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

function numeroGuardado(): string {
  try {
    return localStorage.getItem(CLAVE_NUMERO) ?? '';
  } catch {
    return '';
  }
}
function guardarNumero(id: string): void {
  try {
    if (id) localStorage.setItem(CLAVE_NUMERO, id);
    else localStorage.removeItem(CLAVE_NUMERO);
  } catch {
    // Modo privado: la elección vale mientras la pantalla siga abierta.
  }
}

const instante = (c: ConversacionBandejaApi) => Date.parse(c.last_activity ?? '') || 0;

/**
 * La primera página nueva con lo que ya se había cargado debajo. De lo viejo se queda lo que va después del último de la página;
 * lo que iba dentro y no vino es que ya no es de esta vista. El chat abierto se queda donde estaba: leerlo lo saca de «No leídos»
 * y contestarlo, de «Te esperan», y no debe desaparecer mientras se mira.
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
