import { CdkContextMenuTrigger, CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { Location } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { ChangeDetectorRef, Component, DestroyRef, ElementRef, Injector, OnInit, afterNextRender, computed, effect, inject, input, output, resource, signal, untracked, viewChild } from '@angular/core';
import { AparienciaStore } from '../../core/apariencia/apariencia';
import type { CuentaDeRed } from '../../core/api/models/cuenta-de-red';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import { BandejaApi, CambioMarcas, ConversacionBandejaApi, MensajeBandeja, falloDe } from '../../core/conversaciones/bandeja-api';
import {
  FILTRO_BANDEJA_VACIO,
  VISTAS_EN_MAS,
  FiltroBandeja,
  IdVistaBandeja,
  consultaBandeja,
  filtroBandejaDesdeQuery,
  pestanaDesdeQuery,
  queryDesdeFiltroBandeja,
  textoVacioBandeja,
  textoVacioDeAlcance,
} from '../../core/conversaciones/filtros';
import { Numero, NumerosApi } from '../../core/numeros/numeros-api';
import { Icono } from '../../shared/icono';
import { Dialogo } from '../../shared/ui/dialogo';
import { FILTRO_RED, esDeRed, motivoVentanaDeRed } from '../redes/automatizaciones/conversacion-red';
import { iconoDeRed } from '../redes/automatizaciones/red-icono';
import { AdjuntosChat } from './archivos/adjuntos';
import { ArchivoEnCaminoChat } from './archivos/archivo-en-camino';
import { ArchivoEnCamino, archivoDe, datosDe } from './archivos/en-camino';
import { SubidasDeChat } from './archivos/subidas';
import { AvisoBreve, Breve } from './aviso-breve';
import { AvisoCuenta, LlamadoDeOtra } from './aviso-cuenta';
import { BajarChat } from './bajar-chat';
import { BarraLista } from './barra-lista';
import { BurbujaChat } from './burbuja-chat';
import { CabeceraChat } from './cabecera-chat';
import { CabezaMenu } from './cabeza-menu';
import { CELULAR, Capa, CapaDeDialogo, Capas, conHojas, esCelular } from './capas';
import { ConteoCuentas } from './conteo-cuentas';
import { ConversacionAbierta } from './conversacion-abierta';
import { CuentaChat, TODOS, consultaDeCuenta, cuantasGuardadas, cuentaDeChat, cuentaGuardada, cuentasDe, guardarCuantas, guardarCuenta, nombrarCuentas } from './cuentas';
import { CuentasChat } from './cuentas-chat';
import { EnvioConversacion, MensajeEnCola } from './envio';
import { FichaChat, OtroChat } from './ficha-chat';
import { FilaChat } from './fila-chat';
import { FiltrosChat, Origen } from './filtros-chat';
import { FondoChat } from './fondo-chat';
import { nombreDeChat } from './identidad';
import { MenuCrm } from './menu-crm';
import { autorMensaje, claveDeDia, cuerpoMensaje, diaDeMensaje, estadoEntrega, minutosDeVentana, nombrarEnvio, sePuedeSeguir, textoCopiable, textoDeCarga, textoDeFallo, ventanaAbierta } from './presentacion';
import { PulsacionLarga } from './pulsacion-larga';
import { PendienteChat } from './pendiente-chat';
import { ALTO_TECLADO_PX, Responder } from './responder';
import { SinChat } from './sin-chat';
import { ignorarElDobleClic } from './toques';
import { TurnoChat } from './turno-chat';

/** Cada cuánto se refrescan la lista y el hilo: lo mismo que el contador (SC-005). */
export const SONDEO_BANDEJA_MS = 5_000;
/** Cuánto se espera a que se termine de escribir en el buscador. */
export const ESPERA_BUSQUEDA_MS = 250;
/** Cuánto dura a la vista el aviso de que algo se hizo. */
const DURA_AVISO_MS = 4_000;
/** Con «Deshacer» hay que leerlo y decidir. */
const DURA_DESHACER_MS = 6_000;
/** Cuánto se sostiene el hilo en el primer mensaje no leído mientras cargan las fotos, si nadie lo mueve. */
const SOSTIENE_MS = 4_000;
/** Cuánto tarda el hilo en quedarse quieto cuando entra o sale el teclado. */
const ACOMODA_MS = 500;
/** A cuántos píxeles del último mensaje sale el botón para bajar: unos dos mensajes. */
const LEJOS_PX = 160;
/** Cada cuántos refrescos se pregunta por las cuentas que la lista abierta no cuenta. */
const CONTAR_CADA = 3;
/** Lo que trae una URL que ya dice qué ver: ahí no manda el WhatsApp de la última vez. */
const YA_DICE_QUE_VER = ['vista', 'q', 'solo', 'pestana', 'pendientes'];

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
  /** El texto, o el archivo, que se puede volver a mandar: es del equipo, no salió y la ventana sigue abierta. */
  repetible: string | null;
  /** No se sabe si llegó y detiene lo demás: se puede dejar de esperar. */
  enDuda: boolean;
}

/**
 * Los WhatsApp de la empresa, como varios celulares sobre la mesa: se elige uno y dentro todo es suyo, su lista y sus chats.
 *
 * En la computadora se ve todo a la vez: los WhatsApp, los chats del elegido y el chat. En el celular es una pantalla a la vez, en ese
 * orden, y «atrás» recorre el camino al revés. Con un solo número no hay nada que elegir: se entra directo a sus chats.
 *
 * Todo pasa por `/api/bandeja/**` del CRM, que habla con el bot en nombre de «Consola del equipo». Se refresca cada 5 s con la pestaña
 * visible, salvo mientras el chat abierto tiene una acción en curso o incierta. Un envío sigue por su cuenta aunque se pase a otro chat. Los mensajes nuevos no mueven el hilo mientras alguien lee más arriba:
 * aparece «2 mensajes nuevos».
 */
@Component({
  selector: 'app-bandeja-conversaciones',
  imports: [
    RouterLink, CdkContextMenuTrigger, CdkMenu, CdkMenuItem, CdkMenuTrigger, PulsacionLarga, Icono, Dialogo, CapaDeDialogo, CabezaMenu,
    CuentasChat, BarraLista, FiltrosChat, FilaChat, AvisoCuenta, AvisoBreve, CabeceraChat, FondoChat, BurbujaChat, PendienteChat, BajarChat, TurnoChat, AdjuntosChat, ArchivoEnCaminoChat, Responder, FichaChat, SinChat,
  ],
  providers: [ConteoCuentas],
  // Escribir donde sea ya es estar en algo: un enlace que todavía carga no puede cambiar el chat.
  host: { '[class.con-chat]': '!!abierta.conversacion()', '(document:keydown.escape)': 'alEscapar($event)', '(input)': 'decidir()' },
  template: `
    <section class="marco" [class.con-cuentas]="conCuentas() || siluetas() > 0" [class.con-chat]="!!abierta.conversacion()" [class.con-ficha]="conFicha()">
      <!-- ------------------------------------------------ los WhatsApp -->
      @if ((conCuentas() || siluetas()) && (!angosto() || eligiendo())) {
        <app-cuentas-chat class="cuentas" [attr.inert]="tapa() ? '' : null" [siluetas]="siluetas()" [cuentas]="cuentas()" [elegida]="cuenta()" [columna]="!angosto()" [porResponder]="pendientes.total()" [porRevisar]="porRevisarEn()"
                          (elegir)="elegirCuenta($event)" (buscar)="buscarEnTodos()" (urgente)="irALoUrgente(cuentas())">
          @if (angosto()) {
            <button type="button" class="redondo" [cdkMenuTriggerFor]="menu" cdkMenuTriggerTransformOriginOn=".menu-chat" aria-label="Más opciones"><app-icono nombre="opciones" /></button>
          }
          @if (eligiendo() && bloqueo(); as b) { <p class="bloqueo" role="alert">{{ b }}</p> }
        </app-cuentas-chat>
      }

      <!-- ------------------------------------------------ los chats del elegido -->
      @if (!eligiendo()) {
        <div class="lista" [attr.inert]="tapa() ? '' : null">
          <app-barra-lista [nombre]="titulo().nombre" [detalle]="titulo().detalle" [cuenta]="conCuentas() ? (cuentaActual()?.color ?? 'todos') : null" [conVolver]="conCuentas() ? angosto() : listos()">
            <ng-container ngProjectAs="[volver]">
              @if (conCuentas()) {
                @if (angosto()) { <button type="button" class="redondo" (click)="volverA(1)" aria-label="Volver a tus WhatsApp"><app-icono nombre="atras" /></button> }
              } @else if (listos()) {
                <!-- Sin la columna, la salida al resto del CRM va aquí. -->
                @if (angosto()) { <a class="redondo" routerLink="/inicio" title="Volver al CRM" aria-label="Volver al CRM"><app-icono nombre="atras" /></a> }
                @else { <button type="button" class="redondo" (click)="menuCrm.abrir()" title="Menú del CRM" aria-label="Menú del CRM"><app-icono nombre="menu" /></button> }
              }
            </ng-container>
            <button type="button" class="redondo" [cdkMenuTriggerFor]="menu" cdkMenuTriggerTransformOriginOn=".menu-chat" aria-label="Más opciones"><app-icono nombre="opciones" /></button>
          </app-barra-lista>
          @if (sinRed()) {
            <p class="urgente" role="status">Sin conexión. Lo que ves puede no estar al día.</p>
          } @else if (numerosFallo()) {
            <p class="urgente" role="status">No se pudieron cargar tus números. <button type="button" (click)="cargarNumeros()">Reintentar</button></p>
          }
          <app-filtros-chat [filtro]="filtro()" [texto]="escrito()" [ayuda]="cuentaActual() ? 'Buscar en ' + cuentaActual()!.corto : conCuentas() ? 'Buscar en todos' : 'Buscar'" [porResponder]="porResponder()"
                            [origenes]="origenes()" [soloDe]="soloDe()"
                            (vista)="elegir($event)" (busca)="buscar($event)" (origen)="soloDe.set($event)" (quitar)="quitarFiltros()" />
          <div class="desplaza">
            @if (filtro().vista === 'todas' && !buscando() && archivadas() > 0) {
              <button type="button" class="archivados" (click)="elegir('archivadas')"><app-icono nombre="archivar" /><span>Archivados</span><span class="cuantos">{{ archivadas() }}</span></button>
            }
            @if (errorLista(); as e) {
              <p class="nota mala" role="alert">{{ e }} <button type="button" (click)="cargarLista()" [disabled]="cargando()">Reintentar</button></p>
            } @else if (chats().length === 0) {
              <p class="nota" role="status">{{ cargando() ? 'Cargando los chats…' : vacio() }}</p>
            } @else if (avisoLista(); as a) {
              <p class="nota mala" role="status">{{ a }}</p>
            } @else if (listaVieja() && !sinRed()) {
              <p class="nota mala" role="status">No se pudo actualizar la lista. Lo volvemos a intentar solos.</p>
            }
            <ul class="cv-filas" aria-label="Chats" (keydown)="moverse($event)">
              @for (c of chats(); track c.conversation_id) {
                <li>
                  <app-fila-chat [chat]="c" [ahora]="ahora()" [activa]="c.conversation_id === abiertaId()" [cuenta]="cuentaDeFila(c)"
                                 [borrador]="abierta.borradores()[c.conversation_id] ?? ''" [marcarArchivado]="buscando()"
                                 [envio]="abierta.envios()[c.conversation_id] ?? null" [enfocable]="c.conversation_id === conFoco()" (focusin)="enfocada.set(c.conversation_id)"
                                 (abrir)="abrir(c)" (marcar)="marcar(c, $event)" />
                </li>
              }
            </ul>
            @if (siguiente()) {
              @if (errorMas(); as e) { <p class="nota mala" role="alert">{{ e }}</p> }
              <button type="button" class="cargar-mas" (click)="cargarMas()" [disabled]="cargandoMas()">{{ cargandoMas() ? 'Cargando más chats…' : 'Cargar más' }}</button>
            }
            @if (buscando() && cuentaActual() && !cargando()) {
              <button type="button" class="en-todos" (click)="ponerCuenta(todos, { vista: 'todas', q: filtro().q })">Buscar «{{ filtro().q.trim() }}» en todos</button>
            }
          </div>
          @if (bloqueo(); as b) { <p class="bloqueo" role="alert">{{ b }}</p> }
          <!-- Al pie: aparece y desaparece sin mover los chats de sitio. -->
          @if (enOtras(); as o) {
            <button type="button" class="en-otras" (click)="irALoUrgente(o.cuentas)">
              <app-icono nombre="campana" /><span><b>{{ o.cuantos > 99 ? '99+' : o.cuantos }} por responder</b> en {{ o.donde }}</span><app-icono nombre="desplegar" />
            </button>
          }
        </div>
      }

      <!-- ------------------------------------------------ el chat -->
      <article class="chat" aria-label="Chat abierto" [attr.inert]="tapa() ? '' : null">
        @if (abierta.conversacion(); as c) {
          <app-cabecera-chat [chat]="c" [cuenta]="cuentaALaVista()" [conLista]="!!cuentaActual()" [fichaAbierta]="conFicha()" [enFranja]="turno.ofrece"
                             (volver)="volverA(2)" (ficha)="conFicha() ? cerrarFicha() : abrirFicha()" (marcar)="marcar(c, $event)" (resolver)="preguntarSiResuelto()" (cerrar)="cerrarChat()" />
          <!-- Donde se ve la lista, ya lo dice ella. -->
          @if (sinRed()) { <p class="tira sin-red" role="status">{{ enLinea() ? 'Sin conexión' : 'Sin internet' }}. Los mensajes nuevos no aparecerán hasta que vuelva.</p> }
          <!-- Un cambio del que no se supo si se hizo ya lo dice la franja de abajo, con su botón. -->
          @if (!abierta.tomaIncierta() && abierta.error(); as e) { <p class="tira" role="alert">{{ e }}</p> }
          <app-fondo-chat />
          <div class="ventana">
            @if (abierta.aviso(); as a) { <p class="aviso" role="status">{{ a }}@if (abierta.devuelto()) { <button type="button" (click)="abierta.atender('TOMAR')">{{ abierta.esperaba() ? 'Responder yo' : 'Deshacer' }}</button> }</p> }
            <div class="hilo" #hilo (scroll)="alDesplazar()" (wheel)="soltar()" (touchmove)="soltar()" (pointerdown)="soltar()" (keydown)="soltar()" tabindex="0" role="region" aria-label="Mensajes">
              <div class="contenido" #contenido role="log" [attr.aria-live]="anuncia() ? 'polite' : 'off'" [attr.aria-busy]="abierta.cargandoHilo()">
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
                    <li [class.saliente]="r.m.direction === 'SALIENTE'" [class.primera]="r.primera" [class.en-duda]="r.enDuda">
                      <app-burbuja-chat [mensaje]="r.m" [conversacionId]="c.conversation_id" [primera]="r.primera" [copiable]="r.copiable" [menu]="menuMensaje"
                                        [cdkContextMenuTriggerFor]="menuMensaje" cdkContextMenuTriggerTransformOriginOn=".menu-chat" [cdkContextMenuTriggerData]="{ texto: r.copiable }" [cdkContextMenuDisabled]="!r.copiable" appPulsacionLarga />
                      @if (r.repetible; as t) {
                        <button type="button" class="reintentar" (click)="reintentar(t, r.m)" [disabled]="abierta.ocupada()">Reintentar</button>
                      }
                      @if (r.enDuda) {
                        <button type="button" class="reintentar" (click)="preguntarSiSeguir(r.m)" [disabled]="siguiendo()">Seguir sin esperar</button>
                      }
                    </li>
                  } @empty {
                    @if (abierta.errorHilo(); as e) {
                      <li class="vacio" role="alert">{{ e }} <button type="button" (click)="abierta.cargarHilo({ reemplazar: true })" [disabled]="abierta.cargandoHilo()">Reintentar</button></li>
                    } @else { <li class="vacio">{{ abierta.cargandoHilo() ? 'Cargando el chat…' : 'Todavía no hay mensajes.' }}</li> }
                  }
                  @for (x of saliendo(); track x.clave) {
                    @if (x.p; as p) {
                      <li class="saliente primera">
                        <app-pendiente-chat class="pendiente" [texto]="p.texto" [incierto]="p.estado === 'sin-confirmar'" [espera]="!!abierta.envioIncierto()" />
                      </li>
                    } @else if (x.a; as a) {
                      <li class="saliente" [class.primera]="x.primera">
                        <app-archivo-en-camino [archivo]="a" [conversacionId]="c.conversation_id" [ahora]="ahora()" [primera]="x.primera" [incierto]="incierto() === a.datos.archivo_id" [espera]="!!abierta.envioIncierto()" [vencida]="vencida()"
                                               (plantilla)="responderEl.elegirPlantilla()" (cancelar)="subidas.cancelar(a.datos.archivo_id)" (reintentar)="subidas.reintentar(a.datos.archivo_id)" />
                      </li>
                    }
                  }
                </ol>
              </div>
            </div>
            @if (nuevos() > 0 || lejos()) { <app-bajar-chat [nuevos]="nuevos()" (bajar)="verNuevos()" /> }
          </div>
          <app-turno-chat #turno [ahora]="ahora()" (resolver)="preguntarSiResuelto()" (alCuadro)="escribirle()" />
          <app-adjuntos-chat #adjuntos [ahora]="ahora()" [persona]="nombre(c)" (terminado)="escribirle()" />
          <app-responder #responderEl [ahora]="ahora()" [motivo]="ventanaDeRed()" [persona]="c.contacto?.nombre ?? c.nombre ?? null" (pedirArchivos)="adjuntos.elegir($event)" />
        } @else if (listos()) {
          <app-sin-chat [esperan]="esperando()" [sinChats]="sinChats()" [sinElegir]="eligiendo()" [total]="pendientes.total()" [ahora]="ahora()" [cuentas]="conCuentas() ? cuentas() : []"
                        (abrir)="abrir($event)" (verTodas)="irALoUrgente([])" />
        }
      </article>

      @if (conFicha() && abierta.conversacion(); as c) {
        <div class="tras-ficha" (click)="cerrarFicha()" aria-hidden="true"></div>
        <app-ficha-chat class="ficha" animate.leave="se-va" [chat]="c" [ahora]="ahora()" [cuenta]="cuentaDelChat()" [otros]="otros()" [tapa]="tapa()"
                        (cerrar)="cerrarFicha()" (irA)="irAlOtro($event)" />
      }
      <app-aviso-cuenta [llamado]="llamado()" [visible]="llamando()" (ver)="atenderLlamado()" (cerrar)="llamando.set(false)" />
      <app-aviso-breve [aviso]="aLaVista()" [visible]="conBreve() || conRevisar()" (cerrar)="cerrarAviso()" />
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

    @if (enDuda(); as m) {
      <app-dialogo appCapa titulo="¿Seguir sin esperar?" (cerrar)="enDuda.set(null)">
        <p class="pregunta">No sabemos si llegó {{ nombrarEnvio(m) }}. Puede que sí. Si sigues, no se manda otra vez y sale lo que estaba esperando. Después puedes preguntarle si le llegó.</p>
        <p class="botones">
          <button type="button" (click)="enDuda.set(null)">Cancelar</button>
          <button type="button" class="primary" data-foco (click)="seguirSinEsperar(m)">Seguir sin esperar</button>
        </p>
      </app-dialogo>
    }

    <ng-template #menu>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Más opciones" />
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="historial.emit()"><app-icono nombre="reloj" />Chats antiguos</button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="exportar.emit(cuentaActual()?.red === 'whatsapp' ? cuenta() : '')"><app-icono nombre="descargar" />Exportar a Excel</button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="cambiarTema()"><app-icono [nombre]="oscuro() ? 'sol' : 'luna'" />{{ oscuro() ? 'Modo claro' : 'Modo oscuro' }}</button>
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
  /** De qué número son los chats que se ven; vacío si son de varios. */
  readonly exportar = output<string>();
  readonly historial = output<void>();

  protected readonly abierta = inject(ConversacionAbierta);
  protected readonly envio = inject(EnvioConversacion);
  protected readonly subidas = inject(SubidasDeChat);
  /** El archivo que se mandó y no se sabe si llegó. */
  protected readonly incierto = computed(() => this.envio.cola().find((m) => m.estado === 'sin-confirmar')?.archivo?.archivo_id);
  /** Lo que está saliendo, en el orden en que va a llegar: los textos y los archivos, cada uno con su burbuja. */
  protected readonly saliendo = computed(() => {
    const cola = this.envio.cola();
    const archivos = this.abierta.sesion().archivos();
    const sinEntrar = archivos.filter((a) => !cola.some((m) => m.archivo?.archivo_id === a.datos.archivo_id));
    const todo: { clave: unknown; p?: MensajeEnCola; a?: ArchivoEnCamino; primera: boolean }[] = [];
    const poner = (a: ArchivoEnCamino) => todo.push({ clave: a.datos.archivo_id, a, primera: !todo.at(-1)?.a || a.estado === 'fallo' });
    for (const p of cola) {
      // Lo escrito después de un sticker que todavía no entra en la cola va debajo de él.
      if (p.tras) sinEntrar.splice(0, sinEntrar.findIndex((a) => a.datos.archivo_id === p.tras) + 1).forEach(poner);
      if (!p.archivo) todo.push({ clave: p, p, primera: true });
      else archivos.filter((a) => a.datos.archivo_id === p.archivo!.archivo_id).forEach(poner);
    }
    sinEntrar.forEach(poner);
    return todo;
  });
  protected readonly pendientes = inject(AtencionPendiente);
  private readonly conteo = inject(ConteoCuentas);
  private readonly bandeja = inject(BandejaApi);
  private readonly numerosApi = inject(NumerosApi);
  private readonly capas = inject(Capas);
  private readonly inyector = inject(Injector);
  protected readonly menuCrm = inject(MenuCrm);
  private readonly raiz = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  private readonly cambios = inject(ChangeDetectorRef);
  private readonly router = inject(Router, { optional: true });
  private capaFicha: Capa | null = null;
  private readonly location = inject(Location, { optional: true });

  protected readonly todos = TODOS;
  private readonly numeros = signal<Numero[]>([]);
  private readonly redes = signal<CuentaDeRed[]>([]);
  private redesListas = false;
  /** No se sabe cuáles hay porque no se pudieron traer: se reintenta con cada sondeo. */
  protected readonly numerosFallo = signal(false);
  /** Ya se sabe qué números hay: antes no se puede decir si hay que elegir uno. */
  protected readonly listos = signal(false);
  /** Cuántas cuentas había la última vez: mientras se cargan, se guarda su sitio y nada salta al llegar. */
  private readonly habia = cuantasGuardadas();
  protected readonly siluetas = computed(() => (this.listos() ? 0 : this.habia));
  protected readonly cuentas = computed(() => cuentasDe(this.numeros(), this.redes()));
  /** Con un solo número, o si no se pudo saber cuáles hay, no hay nada que elegir. */
  protected readonly conCuentas = computed(() => this.numeros().length > 1);
  /** Qué WhatsApp se está viendo (`CuentaChat.clave` o `TODOS`). Vacío: todavía no se elige, o solo hay uno. */
  protected readonly cuenta = signal('');
  protected readonly cuentaActual = computed(() => this.cuentas().find((k) => k.clave === this.cuenta()) ?? null);
  /** No caben los WhatsApp al lado de sus chats: son la primera pantalla. */
  protected readonly angosto = signal(esCelular());
  protected readonly eligiendo = computed(() => this.angosto() && (this.conCuentas() || this.siluetas() > 0) && !this.cuenta() && !this.llegando());

  protected readonly filtro = signal<FiltroBandeja>(FILTRO_BANDEJA_VACIO);
  /** Lo que hay en el buscador. El filtro lo sigue un momento después, cuando se deja de escribir. */
  protected readonly escrito = signal('');
  /** En una lista que junta varias cuentas, solo las de WhatsApp o las de una red (`Origen.clave`). */
  protected readonly soloDe = signal('');
  protected readonly chats = signal<ConversacionBandejaApi[]>([]);
  protected readonly siguiente = signal<string | null>(null);
  protected readonly cargando = signal(true);
  protected readonly cargandoMas = signal(false);
  protected readonly errorLista = signal<string | null>(null);
  protected readonly avisoLista = signal<string | null>(null);
  /** «Cargar más» falló: se dice al lado del botón, que es donde se está mirando. */
  protected readonly errorMas = signal<string | null>(null);
  /** El último refresco falló: lo que se ve puede ser viejo. */
  protected readonly listaVieja = signal(false);
  protected readonly bloqueo = signal<string | null>(null);
  protected readonly archivadas = signal(0);
  /** El lector de pantalla lee lo que llega, no los mensajes que ya estaban al abrir el chat. */
  protected readonly anuncia = signal(false);
  /** Se llegó al chat por un enlace: su fila se acerca a la vista cuando esté en la lista. */
  private porAcercar = false;

  /** El navegador sabe si hay internet antes de que falle nada. */
  protected readonly enLinea = signal(globalThis.navigator?.onLine !== false);
  protected readonly sinRed = computed(() => !this.enLinea() || this.pendientes.sinConexion());

  /** El aviso con «Deshacer»: el último se conserva mientras se va. */
  private readonly breve = signal<Breve | null>(null);
  protected readonly conBreve = signal(false);
  /** Lo que salió mal en chats que no se están viendo. No es de una sola vez: sigue mientras falte revisar alguno. */
  private readonly revisar = computed<(Breve & { cuales: string }) | null>(() => {
    const sesiones = this.abierta.porRevisar();
    const chat = sesiones[0]?.conversacion();
    if (!chat) return null;
    const s = sesiones[0];
    const quien = nombreDeChat(chat);
    const texto = sesiones.length > 1
      ? `${sesiones.length} ${sesiones.every((x) => x.envioIncierto()) ? 'mensajes sin confirmar' : 'chats por revisar'}`
      : s.envioIncierto() ? `No sabemos si llegó tu mensaje a ${quien}`
      : s.errorEnvio() ? `No salió tu mensaje a ${quien}`
      : `Falta revisar un cambio en el chat de ${quien}`;
    return { texto, accion: 'Ver', hacer: () => this.abrir(chat), queda: true, cuales: sesiones.map((x) => `${x.id} ${x.envio()}`).join() };
  });
  /** Los que se cerraron con la ✕: vuelve a salir si hay otros. */
  private readonly revisarCerrado = signal('');
  protected readonly conRevisar = computed(() => !!this.revisar() && this.revisar()!.cuales !== this.revisarCerrado());
  /** «Deshacer» dura unos segundos; debajo sigue lo que hay que revisar. */
  protected readonly aLaVista = computed<Breve | null>(() => (this.conRevisar() && !this.conBreve() ? this.revisar() : this.breve()));
  /** Cuántos chats de cada WhatsApp tienen algo sin confirmar: su marca en la columna. */
  protected readonly porRevisarEn = computed<Readonly<Record<string, number>>>(() => {
    const r: Record<string, number> = {};
    for (const s of this.abierta.porRevisar()) {
      const clave = this.claveDe(s.conversacion()!);
      r[clave] = (r[clave] ?? 0) + 1;
    }
    return r;
  });

  protected readonly conFicha = signal(false);
  private readonly ancho = signal(Infinity);
  /** La ficha no cabe al lado del chat y lo tapa: lo de atrás no recibe el foco. Son los anchos de `bandeja.scss`. */
  protected readonly tapa = computed(() => this.conFicha() && !!this.abierta.conversacion() && (this.angosto() || this.ancho() < (this.conCuentas() ? 1360 : 1180)));
  protected readonly resolviendo = signal(false);
  /** El mensaje que se quiere dejar de esperar, mientras se confirma. */
  protected readonly enDuda = signal<MensajeBandeja | null>(null);
  protected readonly siguiendo = signal(false);
  protected readonly nombrarEnvio = nombrarEnvio;
  protected readonly nombre = nombreDeChat;
  /** Pasaron las 24 horas: solo se le puede mandar una plantilla. */
  protected readonly vencida = computed(() => !ventanaAbierta(this.abierta.ventanaHasta(), this.ahora()));
  protected readonly nuevos = signal(0);
  /** Se subió: lo último ya no se ve. */
  protected readonly lejos = signal(false);
  protected readonly ahora = signal(Date.now());

  /** Qué se pide al bot; nulo si todavía no hay de qué WhatsApp. Pedir lo mismo otra vez no vuelve a cargar la lista. */
  private readonly pedido = computed(() => {
    if (!this.cuenta() && (!this.listos() || this.conCuentas())) return null;
    return { ...consultaBandeja(this.filtro()), ...consultaDeCuenta(this.soloDe() || this.cuenta()) };
  }, { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) });
  /** Todavía no escribió nadie. */
  protected readonly sinChats = computed(() => !this.cargando() && !this.errorLista() && !this.chats().length && this.filtro().vista === 'todas' && !this.buscando() && !this.soloDe() && !this.archivadas());
  /** De toda la lista, Tab para en un solo chat: el último en que se estuvo, el abierto o el primero. */
  protected readonly enfocada = signal<string | null>(null);
  protected readonly conFoco = computed(() => {
    const ids = this.chats().map((c) => c.conversation_id);
    return [this.enfocada(), this.abiertaId()].find((id) => id && ids.includes(id)) ?? ids[0] ?? null;
  });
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
    const conVentana = minutosDeVentana(this.abierta.ventanaHasta(), ahora) !== null;
    const nuestro = this.abierta.conversacion()?.responsable === 'CONSOLA';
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
      return { m, dia: cambia ? diaDeMensaje(m.occurred_at, ahora) : null, nuevos, primera, copiable: textoCopiable(m), repetible: conVentana ? repetible(m, mensajes.slice(i + 1)) : null, enDuda: nuestro && sePuedeSeguir(m, ahora) };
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
  private readonly responder = viewChild(Responder);
  private readonly hilo = viewChild<ElementRef<HTMLElement>>('hilo');
  private readonly contenido = viewChild<ElementRef<HTMLElement>>('contenido');
  /** El hilo está abajo del todo: los mensajes nuevos se ven sin hacer nada. */
  private alFondo = true;
  /** Hasta cuándo se sostiene el hilo en lo primero que faltaba leer. */
  private sostener = 0;
  private topeAnterior = 0;
  /** Hasta cuándo lo que se mueva el hilo es por el teclado, que cambia el alto, y no por la persona. */
  private acomodando = 0;
  /** El hilo que llegue es el de un chat que se acaba de abrir: se lee entero. */
  private recienAbierto = false;
  private enCola = 0;
  private sondeos = 0;
  /** De dónde se abrió la ficha: al cerrarla se vuelve ahí. */
  private antesDeLaFicha: HTMLElement | null = null;
  private ultimoCambio = this.abierta.cambios();
  /** Sube cada vez que la persona elige qué ver o se pone a escribir: lo que se estaba abriendo solo ya no se abre. */
  private decision = 0;
  /** Los cambios de cada chat que todavía no contesta el servidor: van de uno en uno y en orden. */
  private readonly marcando = new Map<string, { cambio: CambioMarcas }[]>();
  private readonly turnoMarcas = new Map<string, Promise<unknown>>();
  private espera_: ReturnType<typeof setTimeout> | undefined;
  /** El navegador todavía está yendo a otra página: la URL se pone al día cuando termine. */
  private reponiendo: ReturnType<typeof setTimeout> | undefined;
  /** Se pasó de la ficha al chat de la misma persona en otro WhatsApp: ocupa la página de la ficha y «atrás» vuelve al de antes. */
  private saltando = false;
  /** Cuántos faltaban leer en el chat que se acaba de abrir, hasta que llegue su hilo. */
  private faltaban = 0;
  /** Se entró con un enlace a un chat que todavía no abre: hasta saber de qué WhatsApp es, no se elige ninguno ni se toca la URL. */
  private readonly llegando = signal(false);

  ngOnInit(): void {
    const numeros = this.cargarNumeros();
    void this.bandeja.cuentasDeRedes().catch(() => []).then((c) => {
      this.redes.set(c);
      this.redesListas = true;
      this.acomodar();
      this.recordarCuantas();
    });
    const consulta = this.consulta();
    const id = consulta?.get('id');
    if (consulta) {
      this.ponerFiltro(filtroBandejaDesdeQuery(consulta));
      this.soloDe.set(consulta.get('solo') ?? '');
    }
    // Un enlace que ya dice qué ver (la campana, Inicio) no es de ningún WhatsApp en particular; el de un chat, es del suyo.
    this.cuenta.set(consulta?.get('numero') ?? (id ? '' : YA_DICE_QUE_VER.some((p) => consulta?.get(p)) ? TODOS : cuentaGuardada()));
    if (!id) return;
    // Se vuelve con «atrás» a un chat que tenía la ficha abierta (se fue a Contactos, por ejemplo).
    const conFicha = this.pagina().capa === 'ficha';
    this.llegando.set(true);
    void Promise.all([this.abrirPorId(id, consulta!.get('tel')), numeros]).then(([abrio]) => {
      const c = this.abierta.conversacion();
      if (c) this.ponerEnSuCuenta(c);
      if (abrio && conFicha && c?.conversation_id === id) this.abrirFicha(true);
      this.llegando.set(false);
      this.acomodar();
    });
  }

  constructor() {
    const destruir = inject(DestroyRef);
    this.capas.encender();
    this.capas.pasarDeLargo();
    destruir.onDestroy(() => {
      this.capas.apagar();
      // Lo que esté saliendo o por comprobar se queda en su sesión.
      this.abierta.cerrar();
    });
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
    effect(() => {
      this.filtro();
      this.soloDe();
      this.abiertaId();
      this.cuenta();
      if (this.listos() && !this.llegando()) untracked(() => !this.reponiendo && this.sincronizarUrl());
    });
    effect(() => {
      const id = this.abiertaId();
      if (!this.porAcercar || !this.chats().some((c) => c.conversation_id === id)) return;
      this.porAcercar = false;
      afterNextRender(() => this.raiz.querySelector('.cv-fila.activa')?.scrollIntoView?.({ block: 'nearest' }), { injector: this.inyector });
    });
    effect((alLimpiar) => {
      const listo = !!this.abiertaId() && !this.abierta.cargandoHilo();
      if (!listo) return this.anuncia.set(false);
      const t = setTimeout(() => this.anuncia.set(true), 500);
      alLimpiar(() => clearTimeout(t));
    });
    // Tomar, devolver, resolver o escribir: la lista se pone al día enseguida.
    effect(() => {
      const n = this.abierta.cambios();
      if (n === this.ultimoCambio) return;
      this.ultimoCambio = n;
      untracked(() => void this.cargarLista(true));
    });
    // El botón que se pulsó desaparece al cambiar quién responde: el cursor pasa al cuadro.
    let habiaAccion = false;
    effect(() => {
      const hay = this.abierta.accionEnCurso() !== null;
      if (habiaAccion && !hay) afterNextRender(() => document.activeElement === document.body && this.responder()?.enfocar(), { injector: this.inyector });
      habiaAccion = hay;
    });
    // Lo que se acaba de escribir se ve, aunque se estuviera leyendo más arriba.
    effect(() => {
      const cuantos = this.envio.cola().filter((m) => !m.archivo).length + this.abierta.sesion().archivos().length;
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
      const t = setTimeout(() => this.abierta.aviso.set(null), this.abierta.devuelto() ? DURA_DESHACER_MS : DURA_AVISO_MS);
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
        this.medirLejos();
      });
      observador.observe(hilo);
      observador.observe(contenido);
      alLimpiar(() => observador.disconnect());
    });

    // En cuanto se cierra la ventana, todo lo dice a la vez: sin esto, «Te quedan 1 min» seguiría medio minuto más.
    effect((alLimpiar) => {
      const falta = Date.parse(this.abierta.ventanaHasta() ?? '') - this.ahora();
      if (!(falta > 0 && falta < 60_000)) return;
      const t = setTimeout(() => this.ahora.set(Date.now()), falta + 20);
      alLimpiar(() => clearTimeout(t));
    });
    // Se pasó a otro chat con la pregunta abierta.
    effect(() => {
      this.abiertaId();
      untracked(() => this.enDuda.set(null));
    });

    const reloj = setInterval(() => void this.sondear(), SONDEO_BANDEJA_MS);
    const minuto = setInterval(() => this.ahora.set(Date.now()), 30_000);
    const alVolver = () => void this.sondear();
    document.addEventListener('visibilitychange', alVolver);
    const alCambiarLaRed = () => {
      this.enLinea.set(navigator.onLine);
      if (!navigator.onLine) return;
      this.abierta.volvioLaRed();
      void this.sondear();
    };
    window.addEventListener('online', alCambiarLaRed);
    window.addEventListener('offline', alCambiarLaRed);
    const atras = this.location?.subscribe(() => this.alNavegar());
    destruir.onDestroy(() => {
      clearInterval(reloj);
      clearInterval(minuto);
      clearTimeout(this.espera_);
      clearTimeout(this.reponiendo);
      document.removeEventListener('visibilitychange', alVolver);
      window.removeEventListener('online', alCambiarLaRed);
      window.removeEventListener('offline', alCambiarLaRed);
      atras?.unsubscribe();
    });
    const raiz = this.raiz;
    if (typeof ResizeObserver !== 'undefined') {
      const observador = new ResizeObserver(() => this.ancho.set(raiz.clientWidth));
      observador.observe(raiz);
      destruir.onDestroy(() => observador.disconnect());
    }
    this.seguirAlTeclado(raiz, destruir);
  }

  // ---------------------------------------------------------------- los WhatsApp

  /** Sin los números (bot caído) no hay entre qué elegir: van todos los chats juntos, y se vuelve a preguntar. */
  protected async cargarNumeros(): Promise<void> {
    const tarde = this.listos();
    try {
      const numeros = await this.numerosApi.listar();
      this.numerosFallo.set(false);
      this.numeros.set(numeros.filter((x) => x.estado !== 'POR_CONECTAR'));
      // Llegaron cuando ya se estaba usando la lista de todos: se queda esa, con los números al lado.
      if (tarde && this.conCuentas() && !this.cuenta()) this.cuenta.set(TODOS);
    } catch {
      this.numerosFallo.set(true);
    }
    this.listos.set(true);
    this.acomodar();
    this.recordarCuantas();
  }

  private recordarCuantas(): void {
    if (this.listos() && this.redesListas && !this.numerosFallo()) guardarCuantas(this.conCuentas() ? this.cuentas().length : 0);
  }

  /** Con los números y las redes ya sabidos: que lo elegido exista. Un filtro que no se ve escondería chats. */
  private acomodar(): void {
    if (!this.listos() || this.llegando()) return;
    const cuenta = this.cuenta();
    // Un origen que no está entre los del menú (un enlace viejo) escondería chats sin decirlo.
    if (this.soloDe() && this.redesListas && !this.origenes().some((o) => o.clave === this.soloDe())) this.soloDe.set('');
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
    this.decidir();
    const c = this.abierta.conversacion();
    if (c && clave !== TODOS && this.claveDe(c) !== clave) this.cerrar();
    if (recordar) guardarCuenta(clave);
    this.ponerCuenta(clave, { vista, q: '' });
  }

  protected ponerCuenta(clave: string, filtro: FiltroBandeja = FILTRO_BANDEJA_VACIO): void {
    if (clave !== this.cuenta() || this.soloDe()) this.chats.set([]);
    this.soloDe.set('');
    this.cuenta.set(clave);
    this.ponerFiltro({ ...filtro });
  }

  /** El buscador enseña siempre lo mismo que filtra la lista: lo que se escribía a medias se olvida. */
  private ponerFiltro(f: FiltroBandeja): void {
    clearTimeout(this.espera_);
    this.escrito.set(f.q);
    this.filtro.set(f);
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
    this.decidir();
    this.ponerFiltro({ vista, q: '' });
  }

  protected buscar(q: string): void {
    this.escrito.set(q);
    clearTimeout(this.espera_);
    this.espera_ = setTimeout(() => this.filtro.update((f) => ({ ...f, q })), ESPERA_BUSQUEDA_MS);
  }

  /** Flecha abajo y arriba, Inicio y Fin: de un chat a otro. */
  protected moverse(e: KeyboardEvent): void {
    const filas = [...(e.currentTarget as HTMLElement).querySelectorAll<HTMLElement>('.cv-fila')];
    const i = filas.indexOf(e.target as HTMLElement);
    const a = ({ ArrowDown: i + 1, ArrowUp: i - 1, Home: 0, End: filas.length - 1 } as Record<string, number>)[e.key];
    if (i < 0 || a === undefined) return;
    e.preventDefault();
    filas[a]?.focus();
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
    return esCelular();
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
    this.errorMas.set(null);
    try {
      const pagina = await this.bandeja.listar(pedido, cursor);
      if (!pagina) return;
      const vistos = new Set(this.chats().map((c) => c.conversation_id));
      this.chats.update((c) => [...c, ...pagina.items.filter((x) => !vistos.has(x.conversation_id))]);
      this.siguiente.set(pagina.next_cursor ?? null);
    } catch (e) {
      if (this.pedido() === pedido) this.errorMas.set(textoDeCarga('más chats', falloDe(e)));
    } finally {
      this.cargandoMas.set(false);
    }
  }

  /** La primera página. En silencio (sondeo) se conserva lo que se cargó con «Cargar más» y el chat abierto. */
  protected async cargarLista(silencioso = false): Promise<void> {
    const pedido = this.pedido();
    // «Cargar más» en marcha: pedir otra vez la primera página descartaría la que viene en camino.
    if (!pedido || (silencioso && this.cargandoMas())) return;
    if (!silencioso) {
      this.cargando.set(true);
      this.siguiente.set(null);
      this.errorMas.set(null);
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
      this.listaVieja.set(false);
      const abierta = pagina.items.find((c) => c.conversation_id === this.abiertaId());
      if (abierta && !this.abierta.enCurso()) this.abierta.actualizar(abierta);
    } catch (e) {
      if (!silencioso) this.chats.set([]);
      if (this.chats().length === 0) this.errorLista.set(textoDeCarga('los chats', falloDe(e)));
      else this.listaVieja.set(true);
    } finally {
      if (!silencioso) this.cargando.set(false);
    }
  }

  /** Cada 5 s: la lista, el estado del chat abierto y su hilo. En pausa solo con una acción en curso: lo que falta comprobar ya está guardado. */
  private async sondear(): Promise<void> {
    if (this.numerosFallo() && document.visibilityState === 'visible') void this.cargarNumeros();
    if (document.visibilityState !== 'visible' || this.abierta.enCurso()) return;
    this.sondeos++;
    if (this.faltaContar() && (this.eligiendo() || this.sondeos % CONTAR_CADA === 0)) void this.conteo.contar();
    const id = this.abiertaId();
    await this.cargarLista(true);
    if (!id || id !== this.abiertaId()) return;
    if (!this.chats().some((x) => x.conversation_id === id)) await this.abierta.refrescar();
    const llegaron = await this.abierta.cargarHilo({ silencioso: true });
    if (llegaron > 0 && !this.alFondo) this.nuevos.update((n) => n + llegaron);
  }

  private avisar(b: Breve): void {
    this.breve.set(b);
    this.conBreve.set(true);
  }

  protected cerrarAviso(): void {
    if (this.conBreve()) this.conBreve.set(false);
    else this.revisarCerrado.set(this.revisar()?.cuales ?? '');
  }

  /** Manda un cambio de un chat cuando terminen los que ya se pidieron de él: el último que se pide es el que queda. */
  private enOrden(id: string, cambio: CambioMarcas): Promise<unknown> {
    const mio = { cambio };
    this.marcando.set(id, [...(this.marcando.get(id) ?? []), mio]);
    const p = (this.turnoMarcas.get(id) ?? Promise.resolve()).catch(() => undefined).then(() => this.bandeja.marcar(id, cambio)).finally(() => {
      const quedan = this.marcando.get(id)!.filter((x) => x !== mio);
      if (quedan.length) this.marcando.set(id, quedan);
      else {
        this.marcando.delete(id);
        this.turnoMarcas.delete(id);
      }
    });
    this.turnoMarcas.set(id, p);
    return p;
  }

  /** Fijar, archivar, marcar como leído o no. Se ve al instante; si falla, se deshace y se dice. */
  protected async marcar(c: ConversacionBandejaApi, cambio: CambioMarcas, deshace = false): Promise<void> {
    const id = c.conversation_id;
    // Marcar como no leído el chat abierto lo cierra, como en WhatsApp: si no, se volvería a leer solo.
    if ((cambio.leida === false || cambio.archivada) && id === this.abiertaId()) this.volverA(2);
    this.cambiar(id, {
      ...(cambio.leida === undefined ? {} : { marcada_no_leida: !cambio.leida, ...(cambio.leida ? { no_leidos: 0 } : {}) }),
      ...(cambio.fijada === undefined ? {} : { fijada: cambio.fijada }),
      ...(cambio.archivada === undefined ? {} : { archivada: cambio.archivada }),
    });
    if (cambio.archivada !== undefined && !deshace) {
      const antes = !cambio.archivada;
      // Archivar también quita el alfiler: al deshacer se vuelve a poner.
      const como: CambioMarcas = { archivada: antes, ...(cambio.archivada && c.fijada ? { fijada: true } : {}) };
      this.avisar({ texto: cambio.archivada ? 'Chat archivado' : 'Chat desarchivado', accion: 'Deshacer', hacer: () => void this.marcar(c, como, true) });
    }
    try {
      await this.enOrden(id, cambio);
    } catch {
      // Si después se pidió otra cosa sobre lo mismo, manda eso.
      const despues = this.marcando.get(id) ?? [];
      const pisado = (Object.keys(cambio) as (keyof CambioMarcas)[]).some((k) => despues.some((x) => k in x.cambio));
      if (!pisado) {
        this.conBreve.set(false);
        this.avisoLista.set('No se pudo guardar el cambio en ese chat. Inténtalo otra vez.');
        this.cambiar(id, {
          ...(cambio.leida === undefined ? {} : { no_leidos: c.no_leidos, marcada_no_leida: c.marcada_no_leida }),
          ...(cambio.fijada === undefined ? {} : { fijada: c.fijada }),
          ...(cambio.archivada === undefined ? {} : { archivada: c.archivada }),
        });
        return;
      }
    }
    // Con otro cambio de ese chat en camino, la lista de ahora ya sería vieja.
    if (!this.marcando.has(id)) void this.cargarLista(true);
  }

  private cambiar(id: string, cambio: Partial<ConversacionBandejaApi>): void {
    this.chats.update((l) => l.map((x) => (x.conversation_id === id ? { ...x, ...cambio } : x)));
    const abierta = this.abierta.conversacion();
    if (abierta?.conversation_id === id) this.abierta.actualizar({ ...abierta, ...cambio });
  }

  // ---------------------------------------------------------------- abrir y cerrar

  /** La persona eligió qué ver, o ya está escribiendo. */
  protected decidir(): void {
    this.decision++;
  }

  protected abrir(c: ConversacionBandejaApi, deEnlace = false): void {
    this.decidir();
    // Se eligió este mientras cargaba el del enlace: manda este, también en la URL.
    if (!deEnlace) this.llegando.set(false);
    const otro = c.conversation_id !== this.abiertaId();
    this.abierta.abrir(c);
    this.bloqueo.set(null);
    this.ponerEnSuCuenta(c);
    // Ya estaba abierto: se pulsa para escribir.
    if (!otro) return this.responder()?.enfocar();
    this.alFondo = true;
    this.sostener = 0;
    this.topeAnterior = 0;
    this.recienAbierto = true;
    this.nuevos.set(0);
    this.lejos.set(false);
    this.primerNoLeido.set(null);
    this.faltaban = c.no_leidos ?? 0;
  }

  /** Al chat de la misma persona en otro WhatsApp. Si la ficha lo iba a tapar, se cierra. */
  protected irAlOtro(c: ConversacionBandejaApi): void {
    if (this.tapa()) {
      this.saltando = this.capas.saltar(this.capaFicha);
      this.conFicha.set(false);
    }
    this.abrir(c);
  }

  /** Las flechas de volver: 2 son los chats y 1, los WhatsApp. Si lo que se ve sumó páginas al navegador, se vuelve por ellas. */
  protected volverA(nivel: 1 | 2): void {
    const debajo = this.pagina().debajo ?? 0;
    if (nivel === 2 && debajo > 0 && this.enLaUrl().has('id')) {
      // La del chat y las de lo que tenga encima.
      this.location!.historyGo(-1 - this.capas.salir());
      return;
    }
    const encima = this.capas.salir();
    this.cerrar();
    if (nivel === 2) return;
    this.ponerCuenta('');
    // Los WhatsApp son la primera página: se quitan todas las demás de una vez.
    if (debajo + encima > 0) this.capas.retroceder(debajo + encima);
  }

  private cerrar(): void {
    this.decidir();
    this.abierta.cerrar();
    this.conFicha.set(false);
    this.capas.olvidar();
    this.bloqueo.set(null);
  }

  /**
   * «Atrás» y «adelante» en el celular. Atrás cierra lo que esté encima del chat y, si no hay nada, el chat; después, la búsqueda, el
   * filtro o los archivados; después, los chats de ese WhatsApp, y quedan todos los WhatsApp. Adelante lo vuelve a abrir.
   */
  private alNavegar(): void {
    // Fue la propia pantalla, que quitó una página de más: manda lo que se ve.
    const propio = this.capas.atras();
    if (this.capas.yendo()) return;
    if (this.location?.path().split('?')[0] !== '/conversaciones') return;
    const parametros = this.enLaUrl();
    // De eso se encarga la pantalla que tiene a las dos.
    if (pestanaDesdeQuery(parametros) === 'historial') return;
    if (this.capas.pasarDeLargo()) return;
    if (propio) return this.reponerUrl();
    const id = parametros.get('id');
    const cuenta = parametros.get('numero') ?? '';
    const filtro = filtroBandejaDesdeQuery(parametros);
    const solo = parametros.get('solo') ?? '';
    const abierta = this.abiertaId();
    const seCierra = !id && !!abierta;
    if (seCierra) this.cerrar();
    // De un chat se vuelve a la lista de SU WhatsApp, aunque se llegara a él desde otro (por un aviso o la ficha).
    const cambia = cuenta !== this.cuenta() && (cuenta ? !seCierra : this.angosto());
    const f = this.filtro();
    const otroFiltro = filtro.vista !== f.vista || filtro.q !== f.q.trim() || solo !== this.soloDe();
    if (this.conCuentas() && cambia) this.ponerCuenta(cuenta, filtro);
    else if (otroFiltro && !seCierra) this.ponerFiltro(filtro);
    if (!seCierra) this.soloDe.set(solo);
    else if (otroFiltro || (cuenta && cuenta !== this.cuenta())) this.reponerUrl();
    if (id && id !== abierta) void this.abrirPorId(id, null);
    else if (id && this.pagina().capa === 'ficha') this.abrirFicha(true);
  }

  /** La URL vuelve a decir lo que se ve cuando el navegador termina de ir a la otra página: antes, la borraría. */
  private reponerUrl(): void {
    clearTimeout(this.reponiendo);
    this.reponiendo = setTimeout(() => {
      this.reponiendo = undefined;
      if (this.llegando()) return;
      if (this.router?.currentNavigation()) this.reponerUrl();
      else if (this.location?.path().split('?')[0] === '/conversaciones') this.sincronizarUrl();
    }, 50);
  }

  /** Lo que el navegador recuerda de esta página, en el celular. */
  private pagina(): Pagina {
    return (this.angosto() && (this.location?.getState() as Pagina | null)) || {};
  }

  protected abrirFicha(yaEnHistorial = false): void {
    if (this.conFicha()) return;
    this.antesDeLaFicha = document.activeElement as HTMLElement | null;
    // En el celular la ficha los tapa: «atrás» debe volver al chat, no a ellos.
    if (this.angosto()) this.responder()?.cerrarEmojis();
    this.conFicha.set(true);
    this.capaFicha = this.capas.abrir('ficha', () => this.ocultarFicha(), { yaEnHistorial });
  }

  protected cerrarFicha(): void {
    this.ocultarFicha();
    this.capas.cerrada(this.capaFicha);
  }

  /**
   * Escape cierra lo que esté más arriba: la ficha y, si no está, el chat, como en WhatsApp de la computadora. Los menús, los diálogos y
   * lo que se abre desde el cuadro se cierran solos antes, y en un buscador con algo escrito, Escape lo borra.
   */
  protected alEscapar(evento: Event): void {
    const e = evento as KeyboardEvent;
    const donde = e.target instanceof HTMLElement ? e.target : document.body;
    // Con una ventana, un menú o el menú del CRM abiertos, Escape es suyo, esté donde esté el foco.
    if (e.defaultPrevented || e.repeat || e.isComposing || document.querySelector('[role="dialog"]:not(app-ficha-chat), .cdk-overlay-container [role="menu"]')) return;
    if (this.menuCrm.abierto()) return this.menuCrm.cerrar();
    if (donde !== document.body && !this.raiz.contains(donde)) return;
    if (this.conFicha()) return this.cerrarFicha();
    if (donde instanceof HTMLInputElement && donde.type === 'search' && donde.value) return;
    if (this.abiertaId() && !conHojas()) this.cerrarChat();
  }

  /** Lo escrito queda como borrador, y el foco, en ese chat de la lista. */
  protected cerrarChat(): void {
    this.enfocada.set(this.abiertaId());
    this.volverA(2);
    afterNextRender(() => {
      if (document.activeElement === document.body) this.raiz.querySelector<HTMLElement>('.cv-fila[tabindex="0"]')?.focus({ preventScroll: true });
    }, { injector: this.inyector });
  }

  private ocultarFicha(): void {
    this.conFicha.set(false);
    // El foco se va con la ficha: vuelve a lo que la abrió.
    afterNextRender(() => {
      const foco = document.activeElement;
      if ((foco === document.body || foco?.closest('app-ficha-chat')) && this.antesDeLaFicha?.isConnected) this.antesDeLaFicha.focus({ preventScroll: true });
    }, { injector: this.inyector });
  }

  /**
   * Un enlace `?id=` (la campana, Inicio, una ficha) o «atrás»: se busca en lo que ya hay y, si no, en el bot. Si mientras se busca la
   * persona elige otra cosa o empieza a escribir, ya no se abre. Dice si lo abrió.
   */
  private async abrirPorId(id: string, telefono: string | null): Promise<boolean> {
    this.decidir();
    const decision = this.decision;
    const conocida = [...this.chats(), ...this.esperando()].find((c) => c.conversation_id === id);
    try {
      const c = conocida ?? (await this.bandeja.localizar(id, telefono));
      if (decision !== this.decision) return false;
      this.porAcercar = !!c;
      if (c) this.abrir(c, true);
      else this.bloqueo.set('No encontramos ese chat. Búscalo por su nombre o su teléfono.');
      return !!c;
    } catch (e) {
      if (decision === this.decision) this.bloqueo.set(textoDeCarga('los mensajes de ese chat', falloDe(e)));
      return false;
    }
  }

  /** Dos pulsaciones seguidas mandan uno solo. */
  protected reintentar(texto: string, m: MensajeBandeja): void {
    if (archivoDe(m)) return this.subidas.reenviar(m);
    if (!this.envio.cola().some((m) => m.texto === texto)) void this.envio.mandar({ type: 'text', body: texto }, texto);
  }

  protected escribirle(): void {
    this.responder()?.enfocar();
  }

  protected preguntarSiResuelto(): void {
    // El segundo clic de un doble clic caería en el fondo de la pregunta y la cerraría.
    ignorarElDobleClic();
    this.resolviendo.set(true);
  }

  protected resolver(): void {
    this.resolviendo.set(false);
    void this.abierta.atender('CERRAR');
  }

  protected preguntarSiSeguir(m: MensajeBandeja): void {
    ignorarElDobleClic();
    this.enDuda.set(m);
  }

  protected async seguirSinEsperar(m: MensajeBandeja): Promise<void> {
    this.enDuda.set(null);
    this.siguiendo.set(true);
    try {
      await this.abierta.seguirSinEsperar(m);
    } finally {
      this.siguiendo.set(false);
    }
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
    void this.enOrden(id, { leida: true, hasta: mensajes[mensajes.length - 1].sequence }).then(() => this.cargarLista(true), () => undefined);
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

  private medirLejos(): void {
    const h = this.hilo()?.nativeElement;
    this.lejos.set(!!h && h.scrollHeight - h.scrollTop - h.clientHeight > LEJOS_PX);
  }

  protected verNuevos(): void {
    this.lejos.set(false);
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
    this.acomodando = 0;
  }

  protected alDesplazar(): void {
    const h = this.hilo()?.nativeElement;
    if (!h) return;
    const subio = h.scrollTop < this.topeAnterior - 1;
    this.topeAnterior = h.scrollTop;
    // Deja de seguir lo último solo quien sube: una foto que termina de cargar o el teclado que se va también alejan el final.
    if (subio && this.alFondo && Date.now() < this.acomodando) this.bajar();
    else if (h.scrollHeight - h.scrollTop - h.clientHeight < 48) this.alFondo = true;
    else if (subio) this.alFondo = false;
    this.medirLejos();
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

  private enLaUrl(): URLSearchParams {
    return new URLSearchParams(this.location?.path().split('?')[1] ?? '');
  }

  /**
   * Cuántas páginas hay por encima de la primera pantalla: los chats de un WhatsApp, lo que se aparta de ellos (los archivados, un
   * filtro de «Más» o una búsqueda) y el chat abierto. Los filtros que están siempre a la vista no suman.
   */
  private hondura(query: URLSearchParams): number {
    const numero = this.conCuentas() && (query.has('numero') || query.has('id'));
    return Number(numero) + Number(apartado(query)) + Number(query.has('id'));
  }

  /** La URL refleja lo que se ve, sin navegar. En el celular, lo que se abre encima de otra cosa suma una página: «atrás» vuelve por ellas. */
  private sincronizarUrl(): void {
    if (!this.location) return;
    const [cuenta, abierta] = [this.cuenta(), this.abiertaId()];
    const camino = [new URLSearchParams(cuenta ? { numero: cuenta } : {})];
    const lista = new URLSearchParams(queryDesdeFiltroBandeja(this.filtro()));
    if (this.soloDe()) lista.set('solo', this.soloDe());
    if (cuenta) lista.set('numero', cuenta);
    if (apartado(lista)) camino.push(lista);
    else camino[0] = lista;
    if (abierta) camino.push(new URLSearchParams([...lista, ['id', abierta]]));
    const query = camino.at(-1)!;

    const url = this.enLaUrl();
    const sube = this.hondura(query) - this.hondura(url);
    let debajo = this.pagina().debajo ?? 0;
    const saltando = this.saltando;
    this.saltando = false;
    const enChat = url.has('id');
    // Falta llegar a una página que se pidió: al llegar se vuelve a pasar por aquí.
    if (this.angosto() && !saltando && this.capas.yendo()) return;
    if (this.angosto() && !saltando && !enChat && sube > 0) {
      // De los WhatsApp directo a un chat (un aviso): debajo queda su lista.
      for (const q of camino.slice(-sube)) {
        const estado = { debajo: ++debajo };
        if (this.capas.ocupar()) this.location.replaceState('/conversaciones', q.toString(), estado);
        else this.location.go('/conversaciones', q.toString(), estado);
      }
      return;
    }
    if (this.angosto() && !saltando) {
      // El menú donde se eligió todavía tiene su página: cuando se quite, se vuelve a pasar por aquí.
      if (this.capas.porQuitar()) return;
      // Se quitó desde la pantalla el filtro, la búsqueda o el chat: es lo mismo que «atrás». Con un chat abierto al lado de la lista,
      // filtrar no suma ni quita páginas: la suya siempre es una, y al cerrarlo la lista de debajo se pone al día.
      const sobran = Math.min(debajo, enChat ? Number(!abierta) : -sube);
      if (sobran > 0) return this.capas.retroceder(sobran);
    }
    this.location.replaceState('/conversaciones', query.toString(), saltando ? { debajo: debajo + 1 } : this.location.getState());
  }

  /** En el celular el teclado tapa la página en vez de achicarla: el chat toma el alto que queda a la vista. */
  private seguirAlTeclado(raiz: HTMLElement, destruir: DestroyRef): void {
    const vista = globalThis.visualViewport;
    if (!vista) return;
    const medir = () => {
      // Con los dedos se amplió la página: lo que se ve es un trozo, no una pantalla más baja.
      if (vista.scale > 1.01) return;
      const teclado = Math.round(window.innerHeight - vista.height);
      if (teclado > ALTO_TECLADO_PX) raiz.style.setProperty('--alto-teclado', `${teclado}px`);
      raiz.classList.toggle('poco-alto', vista.height < 260);
      raiz.style.setProperty('--alto-visible', `${vista.height}px`);
      this.acomodando = Date.now() + ACOMODA_MS;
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

/** Esa URL no es la de todos los chats de un WhatsApp, sino la de una parte: los archivados, un filtro de «Más» o una búsqueda. */
const apartado = (query: URLSearchParams) => VISTAS_EN_MAS.includes(query.get('vista') as IdVistaBandeja) || !!query.get('q') || !!query.get('solo');

/** El texto de un mensaje del equipo que no salió, si nadie lo volvió a mandar después. */
function repetible(m: MensajeBandeja, despues: readonly MensajeBandeja[]): string | null {
  if (m.source !== 'MANUAL' || estadoEntrega(m)?.clave !== 'no-salio') return null;
  const texto = textoDe(m);
  return texto && !despues.some((x) => x.direction === 'SALIENTE' && textoDe(x) === texto) ? texto : null;
}
/** De un archivo, el propio archivo: solo si el CRM todavía lo tiene. */
const textoDe = (m: MensajeBandeja) => (m.content['type'] === 'text' ? cuerpoMensaje(m).trim() : datosDe(m) ? `archivo ${archivoDe(m)}` : '');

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
