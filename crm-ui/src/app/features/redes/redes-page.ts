import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Red } from '../../core/redes/ficha';
import { fechaDeDia, fechaHoraLima, fechaLima } from '../../core/redes/formato';
import {
  AvisoRedes,
  CuentaInstagram,
  EstadoRedes,
  PERIODOS,
  PaginaFacebook,
  Periodo,
  Publicacion,
  PublicacionFacebook,
  PublicacionesPagina,
  RedesApi,
  ResumenCuenta,
  ResumenPagina,
  avisoDeError,
} from '../../core/redes/redes-api';
import {
  EstadoTiktok,
  IR_A_URL,
  ResumenTiktok,
  TiktokApi,
  VideosTiktok,
  avisoDeErrorTiktok,
} from '../../core/redes/tiktok-api';
import { SettingsStore } from '../../core/settings/settings-store';
import { miles } from '../../shared/numeros';
import { Avatar } from '../../shared/ui/avatar';
import { OpcionPestana, Pestanas } from '../../shared/ui/pestanas';
import { Automatizaciones } from './automatizaciones/automatizaciones';
import { ContenidoPagina, inicioDelPeriodo } from './contenido-pagina';
import { ConexionTiktokVista } from './conexion-tiktok';
import { ContenidoRedes, idFila } from './contenido-redes';
import { ContenidoTiktok } from './contenido-tiktok';
import { FichaPublicacion } from './ficha-publicacion';
import { ResumenPaginaVista } from './resumen-pagina';
import { ResumenRedes } from './resumen-redes';
import { ResumenTiktokVista } from './resumen-tiktok';

/** Las pestañas de la sección: las cinco de la spec 006 (FR-002) y «Automatizaciones» (spec 014). */
export const PESTANAS_REDES: readonly OpcionPestana[] = [
  { valor: 'resumen', etiqueta: 'Resumen' },
  { valor: 'contenido', etiqueta: 'Contenido' },
  { valor: 'pipeline', etiqueta: 'Pipeline' },
  { valor: 'calendario', etiqueta: 'Calendario' },
  { valor: 'generador', etiqueta: 'Generador' },
  { valor: 'automatizaciones', etiqueta: 'Automatizaciones' },
];

/** Comodidades de cada navegador, no datos del equipo (FR-002, FR-007). */
export const CLAVE_PESTANA = 'crm.redes.pestana';
export const CLAVE_CUENTA = 'crm.redes.cuenta';
export const CLAVE_DIAS = 'crm.redes.dias';

function leer(clave: string): string | null {
  try {
    return localStorage.getItem(clave);
  } catch {
    return null; // modo privado o almacenamiento bloqueado
  }
}

function guardar(clave: string, valor: string): void {
  try {
    localStorage.setItem(clave, valor);
  } catch {
    /* sin almacenamiento: la sección sigue, solo no se recuerda */
  }
}

function pestanaGuardada(): string {
  const valor = leer(CLAVE_PESTANA);
  return PESTANAS_REDES.some((p) => p.valor === valor) ? valor! : 'resumen';
}

function diasGuardados(): Periodo {
  const n = Number(leer(CLAVE_DIAS));
  return (PERIODOS as readonly number[]).includes(n) ? (n as Periodo) : 30;
}

/**
 * Una cuenta de Instagram o una página de Facebook del selector (specs/008, FR-017), o la cuenta de
 * TikTok (specs/007, R10), que es una sola y no lleva id.
 */
export interface Eleccion {
  red: 'ig' | 'fb' | 'tt';
  id: string;
}

/** La opción de TikTok: el valor `tt` del selector. */
export const TIKTOK: Eleccion = { red: 'tt', id: '' };

/**
 * Lee `ig:{id}`, `fb:{id}` o `tt` (el valor del selector y de `crm.redes.cuenta`). Un valor de solo
 * dígitos es el que guardaba la 006 y se lee como Instagram. Cualquier otra cosa, nula.
 */
export function leerEleccion(valor: string | null | undefined): Eleccion | null {
  if (valor === 'tt') return TIKTOK;
  const conRed = /^(ig|fb):([0-9]+)$/.exec(valor ?? '');
  if (conRed) return { red: conRed[1] as Eleccion['red'], id: conRed[2] };
  return valor && /^[0-9]+$/.test(valor) ? { red: 'ig', id: valor } : null;
}

export function valorDeEleccion(e: Eleccion | null): string {
  if (!e) return '';
  return e.red === 'tt' ? 'tt' : `${e.red}:${e.id}`;
}

/** TikTok sale en el selector salvo con el modo apagado o si su estado no se pudo leer. */
function tiktokVisible(e: EstadoTiktok | null | undefined): boolean {
  return !!e && e.modo !== 'apagado';
}

/**
 * Lo que dice la página al volver de TikTok, por el `resultado` de la vuelta
 * (`/redes?red=tiktok&tiktok=<resultado>`, contracts/redes-tiktok-api.yaml).
 */
export function avisoDeVuelta(
  resultado: string,
  usuario: string | null | undefined,
): AvisoCabecera | null {
  switch (resultado) {
    case 'conectada':
      return {
        tono: 'ok',
        texto: usuario ? `Conectada como @${usuario}.` : 'TikTok quedó conectado.',
      };
    case 'cancelada':
      return {
        tono: 'aviso',
        texto:
          'Se canceló en TikTok y no se conectó nada. Puedes volver a pulsar «Conectar TikTok» cuando quieras.',
      };
    case 'faltan-permisos':
      return {
        tono: 'aviso',
        texto:
          'En TikTok no se aceptaron todos los permisos que pide el CRM, así que sigue sin conectar. Vuelve a pulsar «Conectar TikTok» y deja aceptados los cuatro.',
      };
    case 'enlace-caducado':
      return {
        tono: 'mal',
        texto: 'El enlace de conexión no es válido o caducó; vuelve a pulsar «Conectar TikTok».',
      };
    case 'no-disponible':
      return {
        tono: 'aviso',
        texto:
          'TikTok no está disponible todavía: falta configurar la app de TikTok en el servidor.',
      };
    case 'fallo':
      return {
        tono: 'mal',
        texto:
          'TikTok no respondió al conectar y no se guardó nada. Vuelve a intentarlo en unos minutos.',
      };
    default:
      return null;
  }
}

/**
 * La ficha abierta en Contenido: su red, la cuenta de Instagram o la página de Facebook, y la fila
 * (specs/008, T040). La red decide qué ficha pide el panel.
 */
export interface FichaAbierta {
  red: Red;
  /** El `igId` o el `paginaId`. */
  cuentaId: string;
  publicacion: Publicacion | PublicacionFacebook;
}

/** Lo que va detrás del elemento `i` de una lista de `n` en español: «a, b y c». */
export function separador(i: number, n: number): string {
  if (i >= n - 1) return '';
  return i === n - 2 ? ' y ' : ', ';
}

/** Un aviso de la cabecera: el tono decide el color y si se anuncia con urgencia. */
export interface AvisoCabecera {
  tono: 'ok' | 'aviso' | 'mal';
  texto: string;
}

/**
 * `/redes`: las cuentas de Instagram del equipo, el pipeline de contenido, su calendario y el
 * generador de guiones (specs/006-redes-sociales). Trae al CRM el «Renaser Command Center», con el
 * diseño de la consola.
 *
 * La cabecera (T017) elige la cuenta y el periodo, los recuerda en este navegador, pide «Actualizar»
 * a Meta y avisa de la clave y de la copia guardada. Cada pestaña llega con su historia.
 *
 * Desde la 008 (historia 2) el selector tiene dos grupos, «Instagram» y «Facebook», y recuerda
 * `ig:{id}` o `fb:{id}`. Las páginas se piden aparte: si fallan o faltan permisos de Facebook,
 * Instagram sigue igual y un aviso dice qué permisos faltan, por su nombre (FR-017, FR-020).
 *
 * Desde la 007 hay un tercer grupo, «TikTok», con una sola opción de valor `tt` (research R10): no
 * sale con el modo apagado, y si su estado falla, Instagram y Facebook siguen igual. Con TikTok
 * elegido, Resumen y Contenido enseñan su cuenta, o «Conectar TikTok» / «Reconectar TikTok»
 * mientras no se pueda leer. La vuelta de TikTok (`?red=tiktok&tiktok=<resultado>`) elige TikTok,
 * dice cómo fue y limpia la URL; «Desconectar» va en la cabecera, con confirmación.
 */
@Component({
  selector: 'app-redes-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    Pestanas,
    Avatar,
    ResumenRedes,
    ResumenPaginaVista,
    ContenidoRedes,
    ContenidoPagina,
    FichaPublicacion,
    ConexionTiktokVista,
    ResumenTiktokVista,
    ContenidoTiktok,
    Automatizaciones,
  ],
  template: `
    <header class="page-head cabecera">
      <div class="quien">
        @if (foto(); as url) {
          <img
            class="foto"
            [src]="url"
            alt=""
            referrerpolicy="no-referrer"
            (error)="fotoFalla.set(true)"
          />
        } @else if (nombreAvatar(); as nombre) {
          <app-avatar [nombre]="nombre" tamano="lg" />
        }
        <div>
          <p class="etiqueta-seccion">Redes sociales</p>
          <h1>{{ titulo() }}</h1>
          @if (subtitulo()) {
            <p class="muted sub">{{ subtitulo() }}</p>
          }
        </div>
      </div>
      @if (pestana() !== 'automatizaciones') {
      <div class="acciones controles">
        @if (cuentas().length || paginas().length || hayTiktok()) {
          <label class="sr-only" for="redes-cuenta">{{ etiquetaSelector() }}</label>
          <select
            id="redes-cuenta"
            [value]="valorElegido()"
            (change)="elegirCuenta($any($event.target).value)"
          >
            <!-- [selected] además de [value] en el <select>: el valor se fija antes de que existan las
                 opciones (y las páginas llegan después) y el navegador enseñaba la primera, no la
                 abierta. -->
            @if (cuentas().length) {
              <optgroup label="Instagram">
                @for (c of cuentas(); track c.igId) {
                  <option [value]="'ig:' + c.igId" [selected]="'ig:' + c.igId === valorElegido()">
                    {{ '@' + c.usuario }} · {{ seguidoresCortos(c) }}
                  </option>
                }
              </optgroup>
            }
            @if (paginas().length) {
              <optgroup label="Facebook">
                @for (p of paginas(); track p.paginaId) {
                  <option
                    [value]="'fb:' + p.paginaId"
                    [selected]="'fb:' + p.paginaId === valorElegido()"
                  >
                    {{ p.nombre
                    }}{{ p.puedeVerEstadisticas === false ? ' · sin estadísticas' : '' }}
                  </option>
                }
              </optgroup>
            }
            @if (hayTiktok()) {
              <optgroup label="TikTok">
                <option value="tt" [selected]="valorElegido() === 'tt'">
                  {{ opcionTiktok() }}
                </option>
              </optgroup>
            }
          </select>
        }
        <div class="periodos" role="group" aria-label="Periodo">
          @for (d of periodos; track d) {
            <button
              type="button"
              class="chip"
              [class.activo]="dias() === d"
              [attr.aria-pressed]="dias() === d"
              (click)="elegirPeriodo(d)"
            >
              {{ d }} días
            </button>
          }
        </div>
        <button type="button" (click)="actualizar()" [disabled]="cargando()">
          {{ cargando() ? 'Actualizando…' : 'Actualizar' }}
        </button>
        @if (esTiktok() && tiktokLee()) {
          <button
            type="button"
            id="tt-desconectar"
            [attr.aria-expanded]="confirmandoDesconexion()"
            aria-controls="tt-confirmar"
            (click)="pedirDesconexion()"
          >
            Desconectar
          </button>
        }
      </div>
      }
    </header>

    @if (esTiktok() && confirmandoDesconexion()) {
      <!-- Desconectar pide confirmación en la misma pantalla, como pausar el bot. -->
      <div
        id="tt-confirmar"
        class="aviso-cabecera confirmar"
        data-tono="aviso"
        role="group"
        aria-labelledby="tt-confirmar-texto"
        (keydown.escape)="cancelarDesconexion()"
      >
        <p id="tt-confirmar-texto">
          ¿Desconectar TikTok? El CRM retira su permiso en TikTok y deja de leer la cuenta. Las
          fotos guardadas se conservan.
        </p>
        @if (!staff().trim()) {
          <p>
            Pon tu nombre en <a routerLink="/ajustes">Ajustes</a> para desconectar: queda en la
            auditoría quién lo hizo.
          </p>
        }
        <div class="botones">
          <button type="button" id="tt-cancelar" (click)="cancelarDesconexion()">Cancelar</button>
          <button
            type="button"
            class="peligro-lleno"
            [disabled]="desconectando() || !staff().trim()"
            (click)="desconectarTiktok()"
          >
            {{ desconectando() ? 'Desconectando…' : 'Sí, desconectar' }}
          </button>
        </div>
      </div>
    }

    @if (venceTiktok(); as vence) {
      <div class="aviso-cabecera vence" data-tono="aviso" role="status">
        <p>
          La conexión con TikTok vence el {{ vence }}. Para que no se corte, hay que reconectar
          antes: se entra otra vez con la cuenta del centro y se aceptan los permisos.
        </p>
        @if (staff().trim()) {
          <button type="button" (click)="reconectarAhora()" [disabled]="reconectando()">
            {{ reconectando() ? 'Abriendo TikTok…' : 'Reconectar ahora' }}
          </button>
        } @else {
          <p>Pon tu nombre en <a routerLink="/ajustes">Ajustes</a> para reconectar.</p>
        }
      </div>
    }

    @for (a of avisos(); track a.texto) {
      <p
        class="aviso-cabecera"
        [attr.data-tono]="a.tono"
        [attr.role]="a.tono === 'mal' ? 'alert' : 'status'"
      >
        {{ a.texto }}
      </p>
    }

    @let faltan = faltanFacebook();
    @if (faltan.length) {
      <!-- FR-020: qué permisos faltan, por su nombre, y qué hace el dueño. Nunca la clave. El
           separador va en su <span> para que no quede un espacio antes de la coma ni del punto. -->
      <div class="aviso-cabecera permisos" data-tono="aviso" role="status">
        <p>
          <strong>Faltan permisos de Facebook en la clave de Meta:</strong>{{ ' ' }}
          @for (permiso of faltan; track permiso; let i = $index) {
            <code>{{ permiso }}</code
            ><span>{{ separador(i, faltan.length) }}</span>
          }
          <span>.</span>
          Sin ellos no se pueden ver las páginas de Facebook. Instagram sigue funcionando igual.
        </p>
        <p>
          Qué hacer: el dueño añade esos permisos a la app «Renaser Command Center» en Meta, genera
          una clave nueva del usuario del sistema con ellos y la pone en el servidor.
        </p>
      </div>
    }

    @if (lineaPeriodo(); as linea) {
      <p class="linea-periodo">{{ linea }}</p>
    }

    <app-pestanas
      [opciones]="pestanas"
      etiqueta="Secciones de Redes sociales"
      variante="subrayado"
      [(seleccionada)]="pestana"
    >
      @switch (pestana()) {
        @case ('resumen') {
          @if (esTiktok()) {
            @if (estadoTiktok(); as et) {
              <div class="tiktok">
                @if (!tiktokConectada()) {
                  <app-conexion-tiktok [estado]="et" />
                }
                @if (tiktokLee()) {
                  @if (resumenTiktok(); as rt) {
                    <app-resumen-tiktok [resumen]="rt" [cargando]="cargando()" />
                  } @else if (cargando()) {
                    <p class="vacio">Leyendo TikTok…</p>
                  } @else if (tiktokConectada()) {
                    <p class="vacio">No hay datos de TikTok para enseñar.</p>
                  }
                }
              </div>
            }
          } @else if (esPagina()) {
            <!-- Historia 4 (T047): el resumen de la página en el periodo elegido. -->
            @if (resumenPagina(); as rp) {
              <app-resumen-pagina
                [resumen]="rp"
                [cargando]="cargando()"
                (verContenido)="irAContenido()"
              />
            } @else if (cargando()) {
              <p class="vacio">Leyendo Facebook…</p>
            } @else {
              <p class="vacio">No hay datos de esta página para enseñar.</p>
            }
          } @else if (resumen(); as r) {
            <app-resumen-redes [resumen]="r" [cargando]="cargando()" />
          } @else if (cargando()) {
            <p class="vacio">Leyendo Instagram…</p>
          } @else {
            <p class="vacio">No hay datos de Instagram para enseñar.</p>
          }
        }
        @case ('contenido') {
          @if (esTiktok()) {
            @if (estadoTiktok(); as et) {
              <div class="tiktok">
                @if (!tiktokConectada()) {
                  <app-conexion-tiktok [estado]="et" />
                }
                @if (tiktokLee()) {
                  @if (videosTiktok(); as vt) {
                    <app-contenido-tiktok [videos]="vt" />
                  } @else if (cargando()) {
                    <p class="vacio">Leyendo TikTok…</p>
                  } @else if (tiktokConectada()) {
                    <p class="vacio">No hay vídeos de TikTok para enseñar.</p>
                  }
                }
              </div>
            }
          } @else if (esPagina()) {
            @if (publicacionesPagina(); as pp) {
              @let fb = abierta()?.red === 'FACEBOOK' ? abierta() : null;
              <div class="contenido" [class.con-ficha]="fb">
                <div class="lista" (keydown.escape)="cerrarFicha()">
                  <app-contenido-pagina
                    [publicaciones]="pp"
                    [pagina]="pagina()"
                    [dias]="dias()"
                    [elegida]="fb?.publicacion?.id ?? null"
                    [compacta]="!!fb"
                    (abrir)="abrirFichaPagina($event)"
                  />
                </div>
                @if (fb) {
                  <app-ficha-publicacion
                    red="FACEBOOK"
                    [cuentaId]="fb.cuentaId"
                    [publicacion]="fb.publicacion"
                    [paginaNombre]="pagina()?.nombre"
                    (cerrar)="cerrarFicha()"
                  />
                }
              </div>
            } @else if (cargando()) {
              <p class="vacio">Leyendo Facebook…</p>
            } @else {
              <p class="vacio">No hay publicaciones de esta página para enseñar.</p>
            }
          } @else if (resumen(); as r) {
            @let ig = abierta()?.red === 'INSTAGRAM' ? abierta() : null;
            <div class="contenido" [class.con-ficha]="ig">
              <div class="lista" (keydown.escape)="cerrarFicha()">
                <app-contenido-redes
                  [resumen]="r"
                  [elegida]="ig?.publicacion?.id ?? null"
                  [compacta]="!!ig"
                  (abrir)="abrirFicha($event)"
                />
              </div>
              @if (ig) {
                <app-ficha-publicacion
                  red="INSTAGRAM"
                  [cuentaId]="ig.cuentaId"
                  [publicacion]="ig.publicacion"
                  [usuario]="r.cuenta.usuario"
                  (cerrar)="cerrarFicha()"
                />
              }
            </div>
          } @else if (cargando()) {
            <p class="vacio">Leyendo Instagram…</p>
          } @else {
            <p class="vacio">No hay publicaciones de Instagram para enseñar.</p>
          }
        }
        @case ('pipeline') {
          <p class="vacio">Aquí irá el pipeline de ideas.</p>
        }
        @case ('calendario') {
          <p class="vacio">Aquí irá el calendario.</p>
        }
        @case ('generador') {
          <p class="vacio">Aquí irá el generador de guiones.</p>
        }
        @case ('automatizaciones') {
          <app-automatizaciones />
        }
      }
    </app-pestanas>
  `,
  styles: `
    .cabecera {
      align-items: flex-end;
    }
    .quien {
      display: flex;
      align-items: center;
      gap: var(--e-3);
      min-width: 0;
    }
    .quien h1 {
      margin: 0;
      overflow-wrap: anywhere;
    }
    .foto {
      width: 3.25rem;
      height: 3.25rem;
      border-radius: var(--r-full);
      object-fit: cover;
      border: 2px solid var(--acento);
      background: var(--superficie-2);
      flex: none;
    }
    .etiqueta-seccion {
      margin: 0;
      font-size: var(--fs-xs);
      font-weight: 600;
      color: var(--acento-texto);
      text-transform: uppercase;
      letter-spacing: 0.06em;
    }
    .controles {
      flex-wrap: wrap;
    }
    .controles select {
      max-width: 18rem;
    }
    .periodos {
      display: flex;
      gap: var(--e-2);
    }
    .aviso-cabecera {
      margin: 0 0 var(--e-3);
      padding: var(--e-3) var(--e-4);
      border-radius: var(--r-md);
      border: 1px solid;
      font-size: var(--fs-sm);
    }
    .aviso-cabecera[data-tono='aviso'] {
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      border-color: currentColor;
    }
    .aviso-cabecera[data-tono='mal'] {
      background: var(--mal-fondo);
      color: var(--mal-texto);
      border-color: currentColor;
    }
    .aviso-cabecera[data-tono='ok'] {
      background: var(--ok-fondo);
      color: var(--ok-texto);
      border-color: currentColor;
    }
    /* La confirmación de Desconectar y el aviso de que vence: texto y botones en la misma caja. */
    .confirmar,
    .vence {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--e-2) var(--e-4);
    }
    .confirmar p,
    .vence p {
      margin: 0;
      flex: 1 1 22rem;
    }
    .confirmar a,
    .vence a {
      color: inherit;
      font-weight: 650;
    }
    .confirmar .botones {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2);
    }
    .confirmar button,
    .vence button {
      min-height: 2.75rem;
      color: var(--texto);
    }
    button.peligro-lleno {
      background: var(--peligro);
      border-color: var(--peligro);
      color: var(--c-0);
    }
    button.peligro-lleno:hover:not(:disabled) {
      background: var(--peligro);
      opacity: 0.9;
    }
    .tiktok {
      display: grid;
      gap: var(--e-4);
    }
    .permisos p {
      margin: 0;
    }
    .permisos p + p {
      margin-top: var(--e-2);
    }
    .permisos code {
      color: inherit;
      overflow-wrap: anywhere;
    }
    /* Contenido con la ficha (specs/008, FR-003): dos columnas desde 1366 px; por debajo, el panel
       tapa la lista él solo (position: fixed en ficha-publicacion.ts). */
    .contenido {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--e-4);
    }
    .lista {
      min-width: 0;
    }
    @media (min-width: 1366px) {
      .contenido.con-ficha {
        grid-template-columns: minmax(0, 1fr) 30rem;
        align-items: start;
      }
    }
    .linea-periodo {
      margin: 0 0 var(--e-4);
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class RedesPage implements OnInit {
  private readonly api = inject(RedesApi);
  private readonly tiktokApi = inject(TiktokApi);
  private readonly irA = inject(IR_A_URL);
  private readonly documento = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly ruta = inject(ActivatedRoute, { optional: true });
  private readonly router = inject(Router, { optional: true });
  /** Quién conecta o desconecta TikTok: va a la auditoría (research R14). */
  protected readonly staff = inject(SettingsStore).staffUsuario;

  protected readonly pestanas = PESTANAS_REDES;
  protected readonly periodos = PERIODOS;
  protected readonly separador = separador;
  protected readonly pestana = signal<string | undefined>(pestanaGuardada());

  readonly estado = signal<EstadoRedes | null>(null);
  readonly cuentas = signal<CuentaInstagram[]>([]);
  /** Las páginas de Facebook que la clave lee (specs/008, historia 2). */
  readonly paginas = signal<PaginaFacebook[]>([]);
  /** La cuenta o la página elegida en el selector. */
  readonly elegida = signal<Eleccion | null>(null);
  readonly ig = computed(() => {
    const e = this.elegida();
    return e?.red === 'ig' ? e.id : null;
  });
  readonly esPagina = computed(() => this.elegida()?.red === 'fb');
  readonly esTiktok = computed(() => this.elegida()?.red === 'tt');
  readonly pagina = computed(() => {
    const e = this.elegida();
    return e?.red === 'fb' ? (this.paginas().find((p) => p.paginaId === e.id) ?? null) : null;
  });
  readonly dias = signal<Periodo>(diasGuardados());
  readonly resumen = signal<ResumenCuenta | null>(null);
  /** Contenido de la página elegida (FR-018). */
  readonly publicacionesPagina = signal<PublicacionesPagina | null>(null);
  /** Resumen de la página elegida en el periodo (historia 4, FR-027 a FR-034). */
  readonly resumenPagina = signal<ResumenPagina | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<AvisoRedes | null>(null);
  /** Si fallaron las páginas: se avisa, pero Instagram sigue igual (FR-020). */
  readonly errorPaginas = signal<AvisoRedes | null>(null);
  /** La ficha abierta en Contenido, con su red (specs/008, historias 1 y 3). */
  readonly abierta = signal<FichaAbierta | null>(null);
  /** La URL de la foto caduca: si no carga, van las iniciales. */
  protected readonly fotoFalla = signal(false);

  // ---------------------------------------------------------------- TikTok (specs/007)

  /** El estado de TikTok; nulo si no se pudo leer (entonces no sale en el selector). */
  readonly estadoTiktok = signal<EstadoTiktok | null>(null);
  readonly resumenTiktok = signal<ResumenTiktok | null>(null);
  readonly videosTiktok = signal<VideosTiktok | null>(null);
  /** El `resultado` de la vuelta de TikTok, mientras la persona siga en TikTok. */
  readonly vueltaTiktok = signal<string | null>(null);
  /** Lo que pasó al desconectar o al ir a reconectar. */
  private readonly avisoTiktok = signal<AvisoCabecera | null>(null);
  readonly confirmandoDesconexion = signal(false);
  protected readonly desconectando = signal(false);
  protected readonly reconectando = signal(false);

  protected readonly hayTiktok = computed(() => tiktokVisible(this.estadoTiktok()));
  /** Con la app lista y una conexión, activa o por reconectar: hay datos (o su última foto). */
  readonly tiktokLee = computed(() => {
    const e = this.estadoTiktok();
    return e?.app === 'LISTA' && (e.conexion === 'ACTIVA' || e.conexion === 'RECONECTAR');
  });
  readonly tiktokConectada = computed(() => {
    const e = this.estadoTiktok();
    return e?.app === 'LISTA' && e.conexion === 'ACTIVA';
  });
  private readonly cuentaTiktok = computed(
    () => this.resumenTiktok()?.cuenta ?? this.estadoTiktok()?.cuenta ?? null,
  );

  protected readonly etiquetaSelector = computed(() =>
    this.hayTiktok()
      ? 'Cuenta de Instagram, página de Facebook o TikTok'
      : 'Cuenta de Instagram o página de Facebook',
  );

  /** «@usuario · 45,210 seg.», «TikTok · sin conectar» o «TikTok · no disponible todavía». */
  protected readonly opcionTiktok = computed(() => {
    const e = this.estadoTiktok();
    if (!e || e.app === 'FALTA') return 'TikTok · no disponible todavía';
    const usuario = e.cuenta?.usuario;
    if (e.conexion === 'SIN_CONECTAR' || !usuario) return 'TikTok · sin conectar';
    if (e.conexion === 'RECONECTAR') return `@${usuario} · hay que reconectar`;
    return e.cuenta?.seguidores != null
      ? `@${usuario} · ${miles(e.cuenta.seguidores)} seg.`
      : `@${usuario}`;
  });

  /** La fecha en que vence el permiso de renovación, si quedan menos de 30 días (R3). */
  protected readonly venceTiktok = computed(() => {
    const e = this.estadoTiktok();
    if (!this.esTiktok() || e?.conexion !== 'ACTIVA' || !e.renovacionVenceEn) return null;
    return fechaLima(e.renovacionVenceEn);
  });
  private readonly copiaDeCuentas = signal<{ copia: boolean; generadoEn?: string } | null>(null);
  private readonly faltanEnPaginas = signal<string[]>([]);
  /** Solo cuenta la última petición: un cambio rápido de cuenta no pinta una respuesta vieja. */
  private peticion = 0;

  protected readonly valorElegido = computed(() => valorDeEleccion(this.elegida()));

  /** Los permisos de Facebook que faltan, del estado o de la lista de páginas, sin repetir. */
  readonly faltanFacebook = computed(() => [
    ...new Set([...(this.estado()?.faltanFacebook ?? []), ...this.faltanEnPaginas()]),
  ]);

  protected readonly titulo = computed(() => {
    if (this.pestana() === 'automatizaciones') return 'Automatizaciones';
    if (this.esTiktok()) {
      const usuario = this.cuentaTiktok()?.usuario;
      return usuario ? '@' + usuario : 'TikTok';
    }
    if (this.esPagina()) return this.pagina()?.nombre ?? 'Redes sociales';
    const usuario =
      this.resumen()?.cuenta.usuario ?? this.cuentas().find((c) => c.igId === this.ig())?.usuario;
    return usuario ? '@' + usuario : 'Redes sociales';
  });

  protected readonly subtitulo = computed(() => {
    if (this.pestana() === 'automatizaciones') {
      return 'Responden solas a quien comenta una palabra y siguen la conversación por mensaje privado y WhatsApp.';
    }
    if (this.esTiktok()) {
      const c = this.cuentaTiktok();
      const ahora = this.resumenTiktok()?.ahora;
      const seguidores = ahora?.seguidores ?? c?.seguidores;
      return [
        'Cuenta de TikTok',
        c?.nombre,
        seguidores != null ? `${miles(seguidores)} seguidores` : null,
        ahora?.videos != null ? `${miles(ahora.videos)} vídeos` : null,
      ]
        .filter(Boolean)
        .join(' · ');
    }
    if (this.esPagina()) {
      const p = this.pagina();
      if (!p) return '';
      // Los seguidores de hoy llegan con el resumen de la página (followers_count).
      const rp = this.resumenPagina();
      const seguidores = rp?.pagina?.paginaId === p.paginaId ? rp.pagina.seguidores : null;
      return [
        'Página de Facebook',
        p.puedeVerEstadisticas === false ? 'sin permiso de estadísticas' : null,
        seguidores != null ? `${miles(seguidores)} seguidores` : null,
      ]
        .filter(Boolean)
        .join(' · ');
    }
    const c = this.resumen()?.cuenta;
    if (!c) return '';
    return [
      c.nombre ?? c.paginaNombre,
      c.seguidores != null ? `${miles(c.seguidores)} seguidores` : null,
      c.publicaciones != null ? `${miles(c.publicaciones)} publicaciones` : null,
    ]
      .filter(Boolean)
      .join(' · ');
  });

  protected readonly foto = computed(() => {
    if (this.fotoFalla() || this.pestana() === 'automatizaciones') return null;
    if (this.esTiktok()) return this.cuentaTiktok()?.foto ?? null;
    if (this.esPagina()) return this.pagina()?.foto ?? null;
    return this.resumen()?.cuenta.foto ?? null;
  });

  protected readonly nombreAvatar = computed(() => {
    if (this.pestana() === 'automatizaciones') return null;
    if (this.esTiktok()) return this.cuentaTiktok()?.usuario ?? null;
    return this.esPagina()
      ? (this.pagina()?.nombre ?? null)
      : (this.resumen()?.cuenta?.usuario ?? null);
  });

  /** Lo que se ve de TikTok: los vídeos en Contenido y el resumen en lo demás. */
  private readonly lecturaTiktok = computed(() =>
    this.pestana() === 'contenido' ? this.videosTiktok() : this.resumenTiktok(),
  );

  /** Con una página, lo que se ve depende de la pestaña: el resumen o las publicaciones. */
  private readonly enResumenDePagina = computed(
    () => this.esPagina() && this.pestana() === 'resumen',
  );

  protected readonly lineaPeriodo = computed(() => {
    if (this.pestana() === 'automatizaciones') return '';
    if (this.esTiktok()) {
      // Los periodos de TikTok son días de Lima, sin hora: se escriben tal cual.
      const t = this.lecturaTiktok();
      if (!t?.periodo) return '';
      return `Periodo ${fechaDeDia(t.periodo.desde)} – ${fechaDeDia(t.periodo.hasta)} · datos de TikTok del ${fechaHoraLima(t.generadoEn)}`;
    }
    if (this.enResumenDePagina()) {
      const rp = this.resumenPagina();
      if (!rp?.periodo) return '';
      // Sin la tarea «Estadísticas» no hay cifras: no se compara nada.
      const comparado = (rp.avisos ?? []).includes('SIN_PERMISO_ESTADISTICAS')
        ? ''
        : ` · comparado con los ${rp.periodo.dias} días anteriores`;
      return `Periodo ${fechaLima(rp.periodo.desde)} – ${fechaLima(rp.periodo.hasta)}${comparado} · datos de Meta del ${fechaHoraLima(rp.generadoEn)}`;
    }
    if (this.esPagina()) {
      // Las 25 de una página no dependen del periodo: solo la marca. Se cuenta desde la lectura.
      const pp = this.publicacionesPagina();
      const desde = inicioDelPeriodo(pp?.generadoEn, this.dias());
      if (!pp || !desde) return '';
      return `Periodo ${fechaLima(desde)} – ${fechaLima(pp.generadoEn)} · datos de Meta del ${fechaHoraLima(pp.generadoEn)}`;
    }
    const r = this.resumen();
    if (!r) return '';
    return `Periodo ${fechaLima(r.periodo.desde)} – ${fechaLima(r.periodo.hasta)} · comparado con los ${r.periodo.dias} días anteriores · datos de Meta del ${fechaHoraLima(r.generadoEn)}`;
  });

  readonly avisos = computed<AvisoCabecera[]>(() => {
    const lista: AvisoCabecera[] = [];
    const e = this.estado();
    if (e?.clave === 'INVALIDA') {
      lista.push({
        tono: 'mal',
        texto: 'La clave de Meta no es válida: hay que generar una nueva y ponerla en el servidor.',
      });
    } else if (e?.clave === 'FALTA') {
      lista.push({
        tono: 'aviso',
        texto:
          'Falta la clave de Meta en el servidor. Mientras tanto, el pipeline, el calendario y el generador funcionan.',
      });
    } else if (e?.clave === 'TEMPORAL') {
      lista.push({
        tono: 'aviso',
        texto: `La clave de Meta es temporal: vence el ${fechaHoraLima(e.venceEn)}. Hay que cambiarla por la permanente del usuario del sistema para que la sección no se corte.`,
      });
    }
    const vuelta = this.vueltaTiktok();
    if (vuelta) {
      const a = avisoDeVuelta(vuelta, this.estadoTiktok()?.cuenta?.usuario);
      if (a) lista.push(a);
    }
    const avisoTiktok = this.avisoTiktok();
    if (avisoTiktok) lista.push(avisoTiktok);
    const copiaTiktok = this.esTiktok() ? this.lecturaTiktok() : null;
    const copia = this.esTiktok()
      ? null
      : this.enResumenDePagina()
        ? this.resumenPagina()
        : this.esPagina()
          ? this.publicacionesPagina()
          : this.resumen();
    if (copiaTiktok?.copia) {
      // La copia de TikTok es la última foto diaria guardada (R7).
      lista.push({
        tono: 'aviso',
        texto: `Se muestra la última foto guardada, del ${fechaHoraLima(copiaTiktok.generadoEn)}, porque no se pudo leer TikTok: ${copiaTiktok.copiaMotivo ?? 'sin motivo'}.`,
      });
    } else if (copia?.copia) {
      lista.push({
        tono: 'aviso',
        texto: `Se muestra la última copia guardada, del ${fechaHoraLima(copia.generadoEn)}, porque Meta no respondió: ${copia.copiaMotivo ?? 'sin motivo'}.`,
      });
    } else if (this.copiaDeCuentas()?.copia && !copia && !this.esPagina() && !this.esTiktok()) {
      lista.push({
        tono: 'aviso',
        texto: `La lista de cuentas es la última copia guardada, del ${fechaHoraLima(this.copiaDeCuentas()?.generadoEn)}.`,
      });
    }
    const err = this.error();
    if (err && !lista.some((a) => a.texto === err.texto))
      lista.push({ tono: 'mal', texto: err.texto });
    // Las páginas que no se leyeron no tocan Instagram. Si es el mismo fallo (la clave), una vez.
    const errPaginas = this.errorPaginas();
    if (errPaginas && errPaginas.texto !== err?.texto)
      lista.push({
        tono: 'aviso',
        texto: `Las páginas de Facebook no se pudieron leer. ${errPaginas.texto} Instagram funciona igual.`,
      });
    return lista;
  });

  constructor() {
    effect(() => {
      const valor = this.pestana();
      if (valor) guardar(CLAVE_PESTANA, valor);
      // Fuera de Contenido no hay ficha: al volver, no se abre sola ni se lleva el foco.
      if (valor !== 'contenido') this.abierta.set(null);
      // Con una página o TikTok, cada pestaña pide lo suyo la primera vez que se abre (historia 4).
      untracked(() => {
        this.cargarLoQueFaltaDeLaPagina();
        this.cargarLoQueFaltaDeTiktok();
      });
    });
  }

  ngOnInit(): void {
    this.leerVueltaDeTiktok();
    void this.cargar(false);
  }

  /**
   * Al volver de TikTok (`?red=tiktok&tiktok=<resultado>`): TikTok queda elegido, se recuerda el
   * resultado para el aviso y los parámetros salen de la URL, sin dejar una entrada en el historial.
   */
  private leerVueltaDeTiktok(): void {
    const q = this.ruta?.snapshot.queryParamMap;
    if (q?.get('red') !== 'tiktok') return;
    guardar(CLAVE_CUENTA, valorDeEleccion(TIKTOK));
    const resultado = q.get('tiktok');
    if (resultado) this.vueltaTiktok.set(resultado);
    // Se vuelve a ver la cuenta: Resumen, salvo que estuviera en Contenido.
    if (this.pestana() !== 'contenido') this.pestana.set('resumen');
    void this.router?.navigate([], {
      relativeTo: this.ruta,
      queryParams: { red: null, tiktok: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  protected seguidoresCortos(c: CuentaInstagram): string {
    return c.seguidores != null ? `${miles(c.seguidores)} seg.` : 'sin dato';
  }

  /** Tocar una fila abre su ficha; con una abierta, la cambia sin cerrarla (FR-001, FR-002). */
  abrirFicha(publicacion: Publicacion): void {
    const igId = this.ig();
    if (!igId) return;
    this.abierta.set({ red: 'INSTAGRAM', cuentaId: igId, publicacion });
  }

  /** Lo mismo con una publicación de la página elegida (historia 3, T040). */
  abrirFichaPagina(publicacion: PublicacionFacebook): void {
    const e = this.elegida();
    if (e?.red !== 'fb') return;
    this.abierta.set({ red: 'FACEBOOK', cuentaId: e.id, publicacion });
  }

  /** Cierra la ficha y devuelve el foco al botón de su fila (FR-002). */
  cerrarFicha(): void {
    const a = this.abierta();
    if (!a) return;
    this.abierta.set(null);
    this.documento.getElementById(idFila(a.publicacion.id))?.focus();
  }

  /** Desde el Resumen de una página sin estadísticas: abre Contenido y deja el foco en su pestaña. */
  irAContenido(): void {
    this.pestana.set('contenido');
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>('[role="tab"][aria-selected="true"]')
          ?.focus(),
      { injector: this.injector },
    );
  }

  /** `ig:{id}` o `fb:{id}`, el valor de una opción del selector. */
  elegirCuenta(valor: string): void {
    const e = leerEleccion(valor);
    if (!e || valorDeEleccion(e) === this.valorElegido()) return;
    // La ficha abierta es de la otra cuenta.
    this.abierta.set(null);
    this.fotoFalla.set(false);
    this.elegida.set(e);
    guardar(CLAVE_CUENTA, valorDeEleccion(e));
    if (e.red !== 'ig') {
      // Ni el resumen de Instagram ni lo de otra página bajo el nombre de esta.
      this.resumen.set(null);
      this.publicacionesPagina.set(null);
      this.resumenPagina.set(null);
    }
    if (e.red !== 'tt') {
      // Los avisos de TikTok son de TikTok.
      this.vueltaTiktok.set(null);
      this.avisoTiktok.set(null);
      this.confirmandoDesconexion.set(false);
    }
    void this.cargarElegida(false);
  }

  elegirPeriodo(dias: Periodo): void {
    if (dias === this.dias()) return;
    this.dias.set(dias);
    guardar(CLAVE_DIAS, String(dias));
    // Con una página, en Contenido el periodo solo cambia la marca: no hay nada que pedir. En Resumen
    // se pide el de la página; si no se ve, se pide al abrir Resumen.
    if (this.esTiktok()) this.cargarLoQueFaltaDeTiktok();
    else if (!this.esPagina()) void this.cargarResumen(false);
    else if (this.enResumenDePagina()) void this.cargarResumenPagina(false);
  }

  actualizar(): Promise<void> {
    return this.cargar(true);
  }

  /**
   * El estado, las cuentas, las páginas y lo de la elegida. Las páginas van aparte: Instagram no las
   * espera, salvo para abrir una página que se había elegido antes.
   */
  private async cargar(actualizar: boolean): Promise<void> {
    this.cargando.set(true);
    this.error.set(null);
    const paginas = this.cargarPaginas(actualizar);
    const tiktok = this.cargarEstadoTiktok();
    const antes = this.elegida();
    const [estado, cuentas] = await Promise.allSettled([
      this.api.estado(actualizar),
      this.api.cuentas(actualizar),
    ]);
    if (estado.status === 'fulfilled') this.estado.set(estado.value);
    if (cuentas.status === 'rejected') {
      this.error.set(avisoDeError(cuentas.reason));
      // TikTok no depende de Meta: si estaba elegido, se abre igual.
      const quiereTiktok = [leerEleccion(leer(CLAVE_CUENTA)), antes].some((e) => e?.red === 'tt');
      if (quiereTiktok && tiktokVisible(await tiktok) && this.elegida() === antes) {
        this.elegida.set(TIKTOK);
        return this.cargarElegida(actualizar);
      }
      this.cargando.set(false);
      return;
    }
    const lista = cuentas.value.cuentas;
    this.cuentas.set(lista);
    this.copiaDeCuentas.set({ copia: cuentas.value.copia, generadoEn: cuentas.value.generadoEn });
    const elegida = await this.escoger(lista, cuentas.value.porDefecto, paginas, tiktok);
    // Si la persona eligió otra mientras se leía, manda la suya (y su propia carga).
    if (this.elegida() !== antes) return;
    this.elegida.set(elegida);
    if (!elegida) {
      this.cargando.set(false);
      return;
    }
    await this.cargarElegida(actualizar);
  }

  /**
   * La guardada en este navegador, la que estaba abierta, la de por defecto o la primera; sin cuentas
   * ni páginas, TikTok si está.
   */
  private async escoger(
    lista: CuentaInstagram[],
    porDefecto: string | undefined,
    paginas: Promise<PaginaFacebook[]>,
    tiktok: Promise<EstadoTiktok | null>,
  ): Promise<Eleccion | null> {
    for (const c of [leerEleccion(leer(CLAVE_CUENTA)), this.elegida()]) {
      if (c?.red === 'ig' && lista.some((x) => x.igId === c.id)) return c;
      if (c?.red === 'fb' && (await paginas).some((p) => p.paginaId === c.id)) return c;
      if (c?.red === 'tt' && tiktokVisible(await tiktok)) return TIKTOK;
    }
    const ig = [porDefecto, lista[0]?.igId].find((id) => !!id && lista.some((c) => c.igId === id));
    if (ig) return { red: 'ig', id: ig };
    const primera = (await paginas)[0];
    if (primera) return { red: 'fb', id: primera.paginaId };
    return tiktokVisible(await tiktok) ? TIKTOK : null;
  }

  /** Nunca falla: si el estado de TikTok no se lee, TikTok no sale y lo demás sigue igual. */
  private async cargarEstadoTiktok(): Promise<EstadoTiktok | null> {
    try {
      const e = await this.tiktokApi.estado();
      this.estadoTiktok.set(e);
      return e;
    } catch {
      this.estadoTiktok.set(null);
      return null;
    }
  }

  /** Nunca falla: si las páginas no se leen, se avisa y la lista queda vacía. */
  private async cargarPaginas(actualizar: boolean): Promise<PaginaFacebook[]> {
    try {
      const r = await this.api.paginas(actualizar);
      this.paginas.set(r.paginas);
      this.faltanEnPaginas.set(r.faltanFacebook ?? []);
      this.errorPaginas.set(null);
      return r.paginas;
    } catch (e) {
      this.paginas.set([]);
      this.errorPaginas.set(avisoDeError(e));
      return [];
    }
  }

  /**
   * Lo de la elegida. Con una página, solo lo de la pestaña abierta: el resumen en Resumen y las
   * publicaciones en Contenido; lo otro se pide al cambiar de pestaña.
   */
  private async cargarElegida(actualizar: boolean): Promise<void> {
    if (this.esTiktok()) return this.cargarTiktok(actualizar);
    if (!this.esPagina()) return this.cargarResumen(actualizar);
    const pestana = this.pestana();
    if (pestana === 'resumen') return this.cargarResumenPagina(actualizar);
    if (pestana === 'contenido') return this.cargarPublicaciones(actualizar);
    this.cargando.set(false);
  }

  /** Al abrir Resumen o Contenido con una página, pide lo que no está (o es de otra página o periodo). */
  private cargarLoQueFaltaDeLaPagina(): void {
    const e = this.elegida();
    if (e?.red !== 'fb') return;
    const pestana = this.pestana();
    if (pestana === 'resumen') {
      const rp = this.resumenPagina();
      if (rp?.pagina?.paginaId !== e.id || rp?.periodo?.dias !== this.dias())
        void this.cargarResumenPagina(false);
    } else if (pestana === 'contenido') {
      if (this.publicacionesPagina()?.paginaId !== e.id) void this.cargarPublicaciones(false);
    }
  }

  /**
   * Lo de TikTok en la pestaña abierta: el resumen en Resumen y los vídeos en Contenido. Sin conexión
   * no se pide nada (lo dice la pantalla de conectar); por reconectar, sí: llega la última foto.
   */
  private async cargarTiktok(actualizar: boolean): Promise<void> {
    const pestana = this.pestana();
    if (this.tiktokLee() && pestana === 'resumen') return this.cargarResumenTiktok(actualizar);
    if (this.tiktokLee() && pestana === 'contenido') return this.cargarVideosTiktok(actualizar);
    this.cargando.set(false);
  }

  /** Al abrir Resumen o Contenido, o al cambiar el periodo, pide lo que no está o es de otro periodo. */
  private cargarLoQueFaltaDeTiktok(): void {
    if (!this.esTiktok() || !this.tiktokLee()) return;
    const pestana = this.pestana();
    if (pestana === 'resumen' && this.resumenTiktok()?.periodo?.dias !== this.dias())
      void this.cargarResumenTiktok(false);
    else if (pestana === 'contenido' && this.videosTiktok()?.periodo?.dias !== this.dias())
      void this.cargarVideosTiktok(false);
  }

  private cargarResumenTiktok(actualizar: boolean): Promise<void> {
    return this.leerTiktok(
      () => this.tiktokApi.resumen(this.dias(), actualizar),
      (r) => this.resumenTiktok.set(r),
    );
  }

  private cargarVideosTiktok(actualizar: boolean): Promise<void> {
    return this.leerTiktok(
      () => this.tiktokApi.videos(this.dias(), actualizar),
      (v) => this.videosTiktok.set(v),
    );
  }

  /**
   * Una lectura de TikTok, con la misma regla que las demás: solo cuenta la última. Si el servidor
   * dice que no hay conexión, hay que reconectar o falta la app, el estado cambió desde que se leyó:
   * se vuelve a pedir y la pantalla de conectar lo explica, sin un error encima.
   */
  private async leerTiktok<T>(
    pedir: () => Promise<T>,
    poner: (v: T | null) => void,
  ): Promise<void> {
    const esta = ++this.peticion;
    this.cargando.set(true);
    this.error.set(null);
    try {
      const r = await pedir();
      if (esta !== this.peticion) return;
      this.fotoFalla.set(false);
      poner(r);
    } catch (e) {
      if (esta !== this.peticion) return;
      poner(null);
      const aviso = avisoDeErrorTiktok(e);
      if (
        aviso.codigo === 'SIN_CONEXION' ||
        aviso.codigo === 'RECONECTAR' ||
        aviso.codigo === 'SIN_APP'
      )
        void this.cargarEstadoTiktok();
      else this.error.set({ codigo: 'OTRO', texto: aviso.texto });
    } finally {
      if (esta === this.peticion) this.cargando.set(false);
    }
  }

  /** Muestra la confirmación y deja el foco en «Cancelar», lo que no rompe nada. */
  pedirDesconexion(): void {
    this.confirmandoDesconexion.set(true);
    this.enfocar('#tt-cancelar');
  }

  cancelarDesconexion(): void {
    this.confirmandoDesconexion.set(false);
    this.enfocar('#tt-desconectar');
  }

  /**
   * Retira el permiso en TikTok y borra los guardados (FR-006). Las fotos se conservan. Después,
   * TikTok queda «sin conectar» y la pantalla ofrece conectar otra vez.
   */
  async desconectarTiktok(): Promise<void> {
    const staff = this.staff().trim();
    if (!staff || this.desconectando()) return;
    this.desconectando.set(true);
    this.avisoTiktok.set(null);
    try {
      await this.tiktokApi.desconectar(staff);
      this.confirmandoDesconexion.set(false);
      this.vueltaTiktok.set(null);
      this.resumenTiktok.set(null);
      this.videosTiktok.set(null);
      this.avisoTiktok.set({
        tono: 'ok',
        texto:
          'TikTok quedó desconectado: el CRM ya no puede leer la cuenta. Las fotos guardadas se conservan.',
      });
      await this.cargarEstadoTiktok();
    } catch (e) {
      this.avisoTiktok.set({
        tono: 'mal',
        texto: `No se pudo desconectar TikTok. ${avisoDeErrorTiktok(e).texto}`,
      });
    } finally {
      this.desconectando.set(false);
    }
  }

  /** Antes de que venza: vuelve a pasar por TikTok sin desconectar (misma cuenta, misma fila). */
  async reconectarAhora(): Promise<void> {
    const staff = this.staff().trim();
    if (!staff || this.reconectando()) return;
    this.reconectando.set(true);
    this.avisoTiktok.set(null);
    try {
      this.irA(await this.tiktokApi.iniciarConexion(staff));
    } catch (e) {
      this.avisoTiktok.set({ tono: 'mal', texto: avisoDeErrorTiktok(e).texto });
      this.reconectando.set(false);
    }
  }

  private enfocar(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }

  private async cargarResumen(actualizar: boolean): Promise<void> {
    const ig = this.ig();
    if (!ig) return;
    const esta = ++this.peticion;
    this.cargando.set(true);
    this.error.set(null);
    try {
      const r = await this.api.resumen(ig, this.dias(), actualizar);
      if (esta !== this.peticion) return;
      this.fotoFalla.set(false);
      this.resumen.set(r);
    } catch (e) {
      if (esta !== this.peticion) return;
      this.resumen.set(null);
      this.error.set(avisoDeError(e));
    } finally {
      if (esta === this.peticion) this.cargando.set(false);
    }
  }

  /** El resumen de la página elegida en el periodo (historia 4). Sin ANALYZE llega con su aviso. */
  private async cargarResumenPagina(actualizar: boolean): Promise<void> {
    const pagina = this.esPagina() ? this.elegida()?.id : null;
    if (!pagina) return;
    const esta = ++this.peticion;
    this.cargando.set(true);
    this.error.set(null);
    try {
      const r = await this.api.resumenPagina(pagina, this.dias(), actualizar);
      if (esta !== this.peticion) return;
      this.resumenPagina.set(r);
    } catch (e) {
      if (esta !== this.peticion) return;
      this.resumenPagina.set(null);
      this.error.set(avisoDeError(e));
    } finally {
      if (esta === this.peticion) this.cargando.set(false);
    }
  }

  /** Las 25 últimas de la página elegida (FR-018). */
  private async cargarPublicaciones(actualizar: boolean): Promise<void> {
    const pagina = this.esPagina() ? this.elegida()?.id : null;
    if (!pagina) return;
    const esta = ++this.peticion;
    this.cargando.set(true);
    this.error.set(null);
    try {
      const r = await this.api.publicacionesPagina(pagina, actualizar);
      if (esta !== this.peticion) return;
      this.publicacionesPagina.set(r);
    } catch (e) {
      if (esta !== this.peticion) return;
      this.publicacionesPagina.set(null);
      this.error.set(avisoDeError(e));
    } finally {
      if (esta === this.peticion) this.cargando.set(false);
    }
  }
}
