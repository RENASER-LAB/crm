import { Component, DestroyRef, afterNextRender, computed, inject, resource, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Html5Qrcode, Html5QrcodeScannerState, Html5QrcodeSupportedFormats } from 'html5-qrcode';
import { Api } from '../../core/api/api';
import { apiAsistentesGet } from '../../core/api/fn/operations/api-asistentes-get';
import { apiCheckinManualPost } from '../../core/api/fn/operations/api-checkin-manual-post';
import { AsistenteResumen } from '../../core/api/models/asistente-resumen';
import { ScanResult } from '../../core/api/models/scan-result';
import { DiasStore } from '../../core/eventos/dias-store';
import { MIN_MOTIVO, puedeRegistrarManual } from '../../core/checkin/checkin-manual';
import { ClavePublicaStore } from '../../core/checkin/clave-publica-store';
import { ColaEscaneos } from '../../core/checkin/cola-escaneos';
import { estaVencido, leerToken } from '../../core/checkin/ticket';
import { VerificadorTicket } from '../../core/checkin/verificador-ticket';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoHora } from '../../shared/fechas';

/**
 * Lado de la caja de escaneo, en píxeles CSS.
 *
 * La caja es literalmente la resolución con la que se decodifica: la librería
 * recorta esa región del vídeo y la dibuja en un lienzo de ese tamaño. El coste
 * por fotograma crece con el cuadrado del lado, así que el techo importa tanto
 * como el suelo.
 *
 * El QR del ticket mide 61 módulos y la zona muda añade 8: 69 en total. Con 480
 * px salen unos 7 píxeles por módulo, de sobra —el umbral práctico ronda los 3—
 * y por encima de ahí no se gana lectura, solo se paga cómputo.
 *
 * Sin este techo, en un portátil la caja salía de `min(100vw, 100dvh) * 0.9`, o
 * sea unos 810 px: 656 000 píxeles por fotograma, veinticuatro veces por
 * segundo. En un celular la misma fórmula da ~350 px y por eso allí nunca se
 * notó. Con el techo, el portátil baja a un tercio del trabajo.
 */
const LADO_MINIMO = 300;
const LADO_MAXIMO = 480;

const ID_LECTOR = 'lector-qr';

/** Cuánto se queda en pantalla un resultado antes de volver a escanear. */
const MS_RESULTADO = 2500;

type Fase = 'iniciando' | 'escaneando' | 'resultado' | 'bloqueado' | 'manual';

/** `INVALIDO` cubre firma mala, formato raro y vencido: los tres son rojo. */
type Veredicto = 'VALIDO' | 'YA_ESCANEADO' | 'INVALIDO';

interface Resultado {
  veredicto: Veredicto;
  token: string;
  nombre?: string;
  primerEscaneo?: string;
}

@Component({
  selector: 'app-scanner',
  imports: [RouterLink],
  template: `
    <div class="puerta" [attr.data-veredicto]="fase() === 'resultado' ? resultado()?.veredicto : null">
      <!-- Discreto y arriba a la izquierda: se necesita para salir, pero no
           debe caer bajo el pulgar mientras se escanea. -->
      <a routerLink="/asistentes" class="salir">← Consola</a>

      <!-- Quien está en la puerta tiene que poder ver de un vistazo si algo
           quedó sin enviar. -->
      <div class="estado">
        @if (!enLinea()) {
          <span class="chip">Sin red</span>
        }
        @if (cola.pendientes() > 0) {
          <span class="chip">{{ cola.pendientes() }} por enviar</span>
        }
        @if (!cola.persiste()) {
          <span class="chip alerta">Sin almacenamiento: no cierres la app</span>
        }
      </div>

      @switch (fase()) {
        @case ('bloqueado') {
          <div class="aviso">
            <p class="titulo">{{ motivoBloqueo() }}</p>
            <p class="detalle">{{ detalleBloqueo() }}</p>
            <div class="botones-aviso">
              <button class="reintentar" (click)="arrancar()">Reintentar</button>
              <!-- Sin cámara la puerta no se puede detener: hay otra vía. -->
              <button class="reintentar" (click)="abrirManual()">Registrar a mano</button>
            </div>
          </div>
        }

        @case ('iniciando') {
          <p class="aviso">Abriendo la cámara…</p>
        }

        @case ('manual') {
          <div class="manual">
            <header>
              <h1>Registrar a mano</h1>
              <button class="reintentar" (click)="cerrarManual()">Volver</button>
            </header>

            @if (!staff().trim()) {
              <p class="alerta-manual">
                Falta tu nombre en Ajustes. Sin eso no se puede registrar quién
                autorizó la entrada.
              </p>
            } @else if (!enLinea()) {
              <!-- Honesto antes que inútil: el dispositivo no tiene la lista de
                   asistentes, así que sin red no puede identificar a nadie. -->
              <p class="alerta-manual">
                Sin red no se puede buscar a la persona. El escáner sí funciona
                sin red: si la cámara responde, usa el código.
              </p>
            } @else if (!diaElegido()) {
              <p class="alerta-manual">
                Elige primero un evento en la consola, en la barra superior.
              </p>
            } @else {
              @if (!seleccionado()) {
                <input
                  class="buscador"
                  type="search"
                  placeholder="Nombre o teléfono"
                  autocomplete="off"
                  [value]="busqueda()"
                  (input)="buscar($any($event.target).value)"
                />

                @if (encontrados.isLoading()) {
                  <p class="pista-manual">Buscando…</p>
                } @else if (encontrados.value(); as pagina) {
                  <ul class="resultados">
                    @for (a of pagina.items; track a.id) {
                      <li>
                        <button (click)="elegir(a)">
                          <span class="nombre-res">{{ a.nombre }}</span>
                          <span class="dato-res">{{ a.telefonoEnmascarado }} · {{ a.estado }}</span>
                        </button>
                      </li>
                    } @empty {
                      <li class="pista-manual">Nadie coincide con esa búsqueda.</li>
                    }
                  </ul>
                } @else {
                  <p class="pista-manual">Escribe un nombre o un teléfono.</p>
                }
              } @else {
                <div class="elegido">
                  <span class="nombre-res">{{ seleccionado()!.nombre }}</span>
                  <button class="reintentar" (click)="seleccionado.set(null)">Cambiar</button>
                </div>

                <label>
                  <span class="etiqueta-manual">Motivo</span>
                  <textarea
                    rows="2"
                    placeholder="Por qué se deja entrar sin escanear"
                    [value]="motivoManual()"
                    (input)="motivoManual.set($any($event.target).value)"
                  ></textarea>
                </label>
                <p class="pista-manual">
                  Queda en la auditoría con tu nombre. Mínimo {{ minMotivo }} caracteres.
                </p>

                <button class="admitir" (click)="registrarManual()" [disabled]="!puedeRegistrar() || enviandoManual()">
                  {{ enviandoManual() ? 'Registrando…' : 'Registrar entrada' }}
                </button>
              }

              @if (avisoManual(); as msg) {
                <p class="alerta-manual">{{ msg }}</p>
              }
            }
          </div>
        }

        @case ('resultado') {
          @if (resultado(); as r) {
            <!-- Sin diálogo ni confirmación: la puerta no tiene tiempo. Se
                 toca en cualquier parte para seguir, o se va solo. -->
            <button class="resultado" (click)="seguir()">
              @switch (r.veredicto) {
                @case ('VALIDO') {
                  <span class="marca">✓</span>
                  <span class="nombre">{{ r.nombre }}</span>
                  <span class="dictamen">PASA</span>
                }
                @case ('YA_ESCANEADO') {
                  <span class="marca">!</span>
                  <span class="dictamen">YA ENTRÓ a las {{ hora(r.primerEscaneo) }}</span>
                  <span class="nombre">{{ r.nombre }}</span>
                }
                @case ('INVALIDO') {
                  <span class="marca">✕</span>
                  <span class="dictamen">NO VÁLIDO</span>
                }
              }
            </button>
          }
        }
      }

      <!-- El lector vive siempre en el DOM: html5-qrcode monta su vídeo aquí y
           desmontarlo entre escaneos obliga a reabrir la cámara cada vez.

           Solo se oculta al mostrar un resultado o un bloqueo. Durante
           'iniciando' TIENE que estar visible: la librería mide este
           contenedor para calcular la región de escaneo, y si lo mide en cero
           escanea un área nula, con la cámara encendida y sin leer nunca. -->
      <div class="visor">
        <div id="lector-qr" [class.oculto]="fase() === 'resultado' || fase() === 'bloqueado' || fase() === 'manual'"></div>

        @if (fase() === 'escaneando') {
          <!-- Las esquinas dicen DÓNDE poner el código; el barrido dice que el
               lector está vivo. Sin esa señal, una cámara quieta parece
               colgada aunque esté analizando 24 fotogramas por segundo. -->
          <div class="marco" [class.acierto]="destello()" aria-hidden="true">
            <i></i><i></i><i></i><i></i>
            <span class="barrido"></span>
          </div>
        }
      </div>

      @if (fase() === 'escaneando') {
        <p class="pista">
          Apunta al código
          @if (resolucion(); as r) {
            <span class="diag">{{ r }}</span>
          }
        </p>
        <!-- Discreto y abajo: se necesita cuando la cámara falla, pero no debe
             caer bajo el pulgar mientras se escanea. -->
        <button class="via-manual" (click)="abrirManual()">Registrar a mano</button>
      }
    </div>
  `,
  styles: `
    :host { display: block; }

    .puerta {
      position: relative;
      min-height: 100dvh;
      display: grid;
      place-items: center;
      /* El marino del lateral de la consola (specs/004, T016): solo el marco mientras se
         escanea. Los tres veredictos de abajo y sus --puerta-* no cambian. */
      background: var(--lateral-fondo);
      color: #fff;
      overflow: hidden;
      transition: background-color 160ms var(--curva);

      &[data-veredicto='VALIDO'] { background: var(--puerta-ok); color: var(--puerta-ok-texto); }
      &[data-veredicto='INVALIDO'] { background: var(--puerta-bad); color: var(--puerta-bad-texto); }

      /* El amarillo invierte también el texto: es la señal extra que impide
         confundirlo con el rojo cuando solo se ve el color de reojo. */
      &[data-veredicto='YA_ESCANEADO'] {
        background: var(--puerta-warn);
        color: var(--puerta-warn-texto);
        .salir { background: rgb(0 0 0 / 0.12); color: rgb(0 0 0 / 0.7); }
        .marca { font-weight: 600; }
        /* Aquí lo urgente es que YA ENTRÓ y a qué hora. El nombre solo
           confirma de quién se trata, así que no compite. */
        .nombre { font-size: clamp(1.2rem, 4vw, 2rem); font-weight: 550; opacity: 0.8; }
      }
    }

    .salir {
      position: absolute;
      top: env(safe-area-inset-top, 0);
      left: 0;
      z-index: 2;
      display: inline-flex;
      align-items: center;
      min-height: 2.75rem;
      margin: var(--e-3);
      padding: 0 var(--e-4);
      color: rgb(255 255 255 / 0.85);
      font-size: var(--fs-sm);
      font-weight: 600;
      text-decoration: none;
      border: 1px solid rgb(255 255 255 / 0.16);
      border-radius: var(--r-full);
      background: rgb(0 0 0 / 0.25);
    }

    /* El vídeo que inyecta html5-qrcode se estiliza en styles.scss: los
       estilos de componente están encapsulados y no alcanzan al DOM ajeno. */
    .estado {
      position: absolute;
      top: env(safe-area-inset-top, 0);
      right: 0;
      z-index: 2;
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--e-1);
      margin: var(--e-3);
      max-width: 60vw;
    }

    .chip {
      padding: 0.2rem var(--e-2);
      border-radius: var(--r-sm);
      background: rgb(0 0 0 / 0.3);
      color: rgb(255 255 255 / 0.85);
      font-size: 0.875rem;
      font-weight: 550;
      &.alerta { background: var(--puerta-bad); color: #fff; }
    }

    .visor { position: relative; display: grid; place-items: center; }

    /* La caja de escaneo es el 90 % del lado de la vista, que ahora es
       cuadrada. El marco se dibuja encima con esa misma proporción. */
    .marco {
      position: absolute;
      inset: 0;
      margin: auto;
      width: 90%;
      aspect-ratio: 1;
      pointer-events: none;
      overflow: hidden;
      transition: box-shadow 140ms ease-out;

      i {
        position: absolute;
        width: 13%;
        aspect-ratio: 1;
        border: 3px solid rgb(255 255 255 / 0.9);
      }
      i:nth-child(1) { top: 0; left: 0; border-right: 0; border-bottom: 0; border-radius: 12px 0 0 0; }
      i:nth-child(2) { top: 0; right: 0; border-left: 0; border-bottom: 0; border-radius: 0 12px 0 0; }
      i:nth-child(3) { bottom: 0; left: 0; border-right: 0; border-top: 0; border-radius: 0 0 0 12px; }
      i:nth-child(4) { bottom: 0; right: 0; border-left: 0; border-top: 0; border-radius: 0 0 12px 0; }
    }

    .barrido {
      position: absolute;
      left: 6%;
      right: 6%;
      height: 2px;
      border-radius: 2px;
      /* Las esquinas siguen blancas, que es lo que más se ve en un pasillo oscuro; el barrido
         toma el azul claro de la consola. */
      background: linear-gradient(90deg, transparent, rgb(147 180 255 / 0.95), transparent);
      animation: barrer 2.4s cubic-bezier(0.45, 0, 0.55, 1) infinite;
    }

    @keyframes barrer {
      0%   { top: 4%;  opacity: 0; }
      12%  { opacity: 1; }
      88%  { opacity: 1; }
      100% { top: 96%; opacity: 0; }
    }

    /* Acuse de lectura: un destello corto. El veredicto llega detrás, así que
       esto no puede durar nada o se comería el tiempo de la puerta. */
    .marco.acierto {
      box-shadow: inset 0 0 0 9999px rgb(255 255 255 / 0.55);
      i { border-color: #fff; }
      .barrido { opacity: 0; }
    }

    @media (prefers-reduced-motion: reduce) {
      .barrido { animation: none; top: 50%; }
      .marco { transition: none; }
    }

    #lector-qr {
      width: min(100vw, 100dvh);
      max-width: 100%;
      /* Altura mínima para que el contenedor nunca se mida en cero mientras
         está vacío: la librería calcula con eso la región de escaneo. */
      min-height: 240px;
      &.oculto { display: none; }
    }

    .diag {
      display: block;
      margin-top: 0.15rem;
      font-size: 0.875rem;
      color: rgb(255 255 255 / 0.45);
    }

    .pista {
      position: absolute;
      bottom: calc(env(safe-area-inset-bottom, 0px) + var(--e-5));
      margin: 0;
      font-size: 1rem;
      color: rgb(255 255 255 / 0.7);
    }

    .botones-aviso { display: flex; gap: var(--e-2); justify-content: center; flex-wrap: wrap; }

    .via-manual {
      position: absolute;
      bottom: calc(env(safe-area-inset-bottom, 0px) + var(--e-2));
      right: var(--e-3);
      z-index: 2;
      min-height: 2.75rem;
      padding: 0 var(--e-4);
      background: rgb(0 0 0 / 0.3);
      border: 1px solid rgb(255 255 255 / 0.25);
      color: rgb(255 255 255 / 0.85);
      font-size: var(--fs-sm);
      font-weight: 600;
      border-radius: var(--r-full);
    }

    /* ==========  Registro a mano  ==========
       Misma exigencia que el resto de la puerta: se usa de pie, con una mano y
       con gente esperando. Objetivos grandes y contraste alto. */
    .manual {
      width: min(34rem, 100%);
      padding: var(--e-4);
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
      color: #fff;

      header { display: flex; align-items: center; justify-content: space-between; gap: var(--e-3); }
      h1 { font-size: 1.35rem; margin: 0; }
      label { display: flex; flex-direction: column; gap: var(--e-1); }
    }

    .etiqueta-manual {
      font-size: 0.875rem;
      font-weight: 600;
      letter-spacing: 0.06em;
      text-transform: uppercase;
      color: rgb(255 255 255 / 0.6);
    }

    .buscador, .manual textarea {
      font: inherit;
      width: 100%;
      padding: var(--e-3);
      font-size: 1.05rem;
      border-radius: var(--r-sm);
      border: 1px solid rgb(255 255 255 / 0.3);
      background: rgb(255 255 255 / 0.08);
      color: #fff;
      resize: vertical;
    }
    .buscador::placeholder, .manual textarea::placeholder { color: rgb(255 255 255 / 0.6); }

    .resultados {
      list-style: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
      max-height: 45vh;
      overflow-y: auto;

      li > button {
        width: 100%;
        text-align: left;
        display: flex;
        flex-direction: column;
        gap: 0.15rem;
        padding: var(--e-3);
        background: rgb(255 255 255 / 0.08);
        border: 1px solid rgb(255 255 255 / 0.18);
        color: #fff;
      }
      li > button:hover:not(:disabled) { background: rgb(255 255 255 / 0.16); }
    }

    .nombre-res { font-size: 1.1rem; font-weight: 600; }
    .dato-res { font-size: 0.875rem; color: rgb(255 255 255 / 0.65); }

    .elegido {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-3);
      padding: var(--e-3);
      border-radius: var(--r-sm);
      background: rgb(255 255 255 / 0.08);
    }

    .admitir {
      padding: var(--e-3);
      font-size: 1.1rem;
      font-weight: 600;
      background: var(--puerta-ok);
      border-color: var(--puerta-ok);
      color: #fff;
    }
    .admitir:hover:not(:disabled) { background: #126b34; }

    .pista-manual { margin: 0; font-size: 0.875rem; color: rgb(255 255 255 / 0.6); }

    .alerta-manual {
      margin: 0;
      padding: var(--e-3);
      border-radius: var(--r-sm);
      background: rgb(180 35 24 / 0.25);
      border: 1px solid rgb(255 255 255 / 0.2);
      font-size: 0.95rem;
    }

    .aviso {
      max-width: 32rem;
      padding: var(--e-5);
      text-align: center;
      .titulo { font-size: 1.25rem; font-weight: 600; margin: 0 0 var(--e-2); }
      .detalle { color: rgb(255 255 255 / 0.75); margin: 0 0 var(--e-4); }
    }

    .reintentar {
      background: rgb(255 255 255 / 0.12);
      border-color: rgb(255 255 255 / 0.3);
      color: #fff;
      &:hover:not(:disabled) { background: rgb(255 255 255 / 0.2); }
    }

    /* ==========  El dictamen  ==========
       Tiene que leerse a dos metros, con poca luz y de reojo. Todo lo que no
       sea el color y una palabra sobra. */
    /* Entrada muy corta: lo justo para que el cambio se sienta y no tanto como
       para retrasar la lectura. Por encima de unos 150 ms estorbaría. */
    @keyframes aparecer {
      from { opacity: 0; transform: scale(0.97); }
      to   { opacity: 1; transform: none; }
    }

    .resultado {
      appearance: none;
      width: 100%;
      min-height: 100dvh;
      animation: aparecer 130ms ease-out;
      border: 0;
      background: none;
      color: inherit;
      display: grid;
      place-content: center;
      gap: var(--e-3);
      padding: var(--e-5);
      text-align: center;
      cursor: pointer;
      &:active:not(:disabled) { transform: none; }

      .marca { font-size: clamp(4rem, 18vh, 9rem); line-height: 1; font-weight: 300; }

      .nombre {
        font-size: clamp(2rem, 9vw, 4.5rem);
        font-weight: 620;
        line-height: 1.05;
        letter-spacing: -0.02em;
        text-wrap: balance;
      }

      .dictamen {
        font-size: clamp(1.6rem, 7vw, 3.5rem);
        font-weight: 700;
        letter-spacing: 0.02em;
        text-wrap: balance;
      }

      .token {
        font-family: var(--mono);
        font-size: 0.875rem;
        word-break: break-all;
        color: rgb(255 255 255 / 0.65);
        max-width: 34rem;
      }

      .pendiente { font-size: 0.9rem; color: rgb(255 255 255 / 0.6); }
    }
  `,
})
export class Scanner {
  private readonly settings = inject(SettingsStore);
  private readonly verificador = inject(VerificadorTicket);
  private readonly claveStore = inject(ClavePublicaStore);

  private readonly api = inject(Api);
  private readonly diasStore = inject(DiasStore);

  protected readonly cola = inject(ColaEscaneos);
  protected readonly enLinea = signal(navigator.onLine);

  protected readonly minMotivo = MIN_MOTIVO;
  protected readonly staff = this.settings.staffUsuario;

  protected readonly busqueda = signal('');
  protected readonly seleccionado = signal<AsistenteResumen | null>(null);
  protected readonly motivoManual = signal('');
  protected readonly enviandoManual = signal(false);
  protected readonly avisoManual = signal<string | null>(null);

  /** En la puerta manda el día de hoy; si no hay, el primero del evento. */
  protected readonly diaElegido = computed(() => {
    const dias = this.diasStore.dias.value() ?? [];
    const hoy = new Date().toLocaleDateString('sv-SE'); // AAAA-MM-DD local
    return (dias.find((d) => d.fecha === hoy) ?? dias[0])?.diaEventoId ?? null;
  });

  protected readonly encontrados = resource({
    params: () => {
      const q = this.busqueda().trim();
      return this.fase() === 'manual' && q.length >= 2 ? { q } : undefined;
    },
    loader: ({ params }) =>
      this.api.invoke(apiAsistentesGet, {
        q: params.q,
        eventoId: this.settings.eventoId() ?? undefined,
        size: 8,
      }),
  });

  protected readonly fase = signal<Fase>('iniciando');
  protected readonly resultado = signal<Resultado | null>(null);
  protected readonly motivoBloqueo = signal('');
  /** Resolución real que entrega la cámara. Diagnostica por qué no decodifica. */
  protected readonly resolucion = signal<string | null>(null);

  /** Acuse visual del instante en que se lee un código. */
  protected readonly destello = signal(false);
  protected readonly detalleBloqueo = signal('');

  protected readonly hora = formatoHora;

  private lector?: Html5Qrcode;
  private temporizador?: ReturnType<typeof setTimeout>;
  private reboteBusqueda?: ReturnType<typeof setTimeout>;
  private wakeLock: WakeLockSentinel | null = null;

  constructor() {
    afterNextRender(() => void this.arrancar());

    // Al volver la red se vacía la cola sola: nadie en la puerta va a acordarse
    // de pulsar un botón de sincronizar.
    const alConectar = () => {
      this.enLinea.set(true);
      void this.cola.sincronizar();
    };
    const alDesconectar = () => this.enLinea.set(false);
    window.addEventListener('online', alConectar);
    window.addEventListener('offline', alDesconectar);

    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.temporizador);
      clearTimeout(this.reboteBusqueda);
      window.removeEventListener('online', alConectar);
      window.removeEventListener('offline', alDesconectar);
      void this.apagar();
    });
  }

  protected async arrancar(): Promise<void> {
    // getUserMedia solo existe en contexto seguro. Por IP en la red local eso
    // significa HTTPS: `npm run start:lan`.
    if (!window.isSecureContext || !navigator.mediaDevices) {
      this.bloquear(
        'La cámara necesita HTTPS',
        'Este navegador solo permite abrir la cámara en una conexión segura. Levanta la app con «npm run start:lan» y entra por https.',
      );
      return;
    }

    this.fase.set('iniciando');

    await this.cola.iniciar();

    // Sin clave pública no se puede verificar nada, y decirlo vale más que
    // dejar pasar a todo el mundo con un verde falso.
    if (!(await this.claveStore.asegurar())) {
      this.bloquear(
        'Sin clave de verificación',
        'Conéctate a la red una vez para descargar la clave del servidor. Sin ella no se puede validar ningún código.',
      );
      return;
    }

    void this.cola.sincronizar();

    try {
      this.lector ??= new Html5Qrcode(ID_LECTOR, {
        // Solo QR: sin esto la librería prueba todos los formatos de código de
        // barras en cada fotograma y decodifica bastante más lento.
        formatsToSupport: [Html5QrcodeSupportedFormats.QR_CODE],
        // Donde el navegador trae detector nativo, es mucho más robusto que el
        // decodificador en JavaScript.
        experimentalFeatures: { useBarCodeDetectorIfSupported: true },
        verbose: false,
      });
      await this.lector.start(
        { facingMode: 'environment' },
        {
          // La librería recorta la región y la dibuja en un lienzo del TAMAÑO
          // DE LA CAJA en píxeles CSS: esa caja es, literalmente, la resolución
          // con la que se decodifica. Una caja chica convierte un QR de 61
          // módulos en una mancha, por mucha resolución que dé la cámara.
          fps: 24,
          // Vista CUADRADA. Es el cambio que más rinde y no es cosmético: la
          // caja de escaneo mide `min(ancho, alto)`, así que con una vista
          // apaisada de 16:9 el alto la limita a poco más de la mitad del
          // ancho. Al pedir 1:1, la caja pasa a valer el lado entero: para el
          // mismo espacio en pantalla, casi el doble de píxeles por módulo.
          // Además, apuntar a un código cuadrado con una vista cuadrada es lo
          // natural.
          aspectRatio: 1,
          qrbox: (anchoVista, altoVista) => {
            const menor = Math.min(anchoVista, altoVista);
            const lado = menor > 0 ? Math.floor(menor * 0.9) : LADO_MINIMO;
            return {
              width: Math.min(Math.max(lado, LADO_MINIMO), LADO_MAXIMO),
              height: Math.min(Math.max(lado, LADO_MINIMO), LADO_MAXIMO),
            };
          },
          // Sin esto, cada fotograma que falla se reintenta con la imagen
          // espejada: el doble de trabajo por fotograma. Un QR en la pantalla
          // de un celular frente a la cámara nunca llega espejado.
          disableFlip: true,
        },
        (texto) => void this.alLeer(texto),
        // Se dispara varias veces por segundo mientras no hay QR a la vista.
        // No es un error: no se registra ni se muestra.
        () => {},
      );
      // El decodificador no trabaja sobre el vídeo nativo: la librería recorta
      // la caja y la reescala al tamaño de la caja en píxeles CSS. Pedir más
      // resolución de la que cabe en esa caja solo añade un reescalado con
      // suavizado, y el suavizado emborrona justo los módulos. Se pide algo
      // cuadrado y generoso, no lo máximo posible.
      try {
        await this.lector.applyVideoConstraints({
          width: { ideal: 1440 },
          height: { ideal: 1440 },
        } as MediaTrackConstraints);
      } catch {
        /* la cámara no acepta esa resolución; se sigue con la que dé */
      }

      this.fase.set('escaneando');
      this.publicarResolucion();
      void this.mantenerPantallaEncendida();
    } catch (error) {
      this.bloquear(
        'No se pudo abrir la cámara',
        error instanceof Error && /permission|denied|NotAllowed/i.test(error.message)
          ? 'El navegador denegó el permiso. Actívalo para este sitio y vuelve a intentar.'
          : 'No se encontró una cámara disponible en este dispositivo.',
      );
    }
  }

  /** Un QR a la vista dispara esto muchas veces por segundo: se pausa al primero. */
  private async alLeer(token: string): Promise<void> {
    if (this.fase() !== 'escaneando') return;

    // El destello se enciende y se apaga solo: cuando el veredicto aparece, el
    // marco ya no está en pantalla.
    this.destello.set(true);
    setTimeout(() => this.destello.set(false), 160);

    this.fase.set('resultado');

    const escaneadoEn = new Date().toISOString();
    const ticket = leerToken(token);

    // Firma mala o formato ajeno. La decisión es local y definitiva: no
    // depende del reloj ni de la red, así que ni se encola ni se envía.
    if (!ticket || !(await this.verificador.verificar(ticket))) {
      this.mostrar({ veredicto: 'INVALIDO', token });
      return;
    }

    // Ya pasó por esta puerta. El amarillo sale sin red, con la hora guardada.
    const local = await this.cola.escaneoLocalDe(ticket.claims.t);
    if (local) {
      this.mostrar({
        veredicto: 'YA_ESCANEADO',
        token,
        nombre: local.nombre,
        primerEscaneo: local.escaneadoEn,
      });
      return;
    }

    // Vencido según el reloj de ESTE celular. Se muestra rojo, pero igual se
    // manda si hay red: un dispositivo con la hora corrida no puede dejar a
    // alguien fuera por su cuenta, y el servidor tiene la última palabra.
    const vencido = estaVencido(ticket.claims);
    this.mostrar({ veredicto: vencido ? 'INVALIDO' : 'VALIDO', token });

    if (!vencido) {
      // Primero al disco, después a la red. Si la app muere entre medias, el
      // ingreso no se pierde.
      await this.cola.registrarLocal({ ticketId: ticket.claims.t, escaneadoEn });
      await this.cola.encolar(token, this.settings.dispositivoId, escaneadoEn);
    }

    const respuesta = await this.cola.enviarUno(token, this.settings.dispositivoId, escaneadoEn);
    if (respuesta) await this.aplicarVeredictoDelServidor(ticket.claims.t, token, respuesta, escaneadoEn);
  }

  /**
   * El servidor manda. Si aquí se dijo VALIDO y allá YA_ESCANEADO, es que otro
   * dispositivo dejó pasar a esa persona antes: se muestra la corrección.
   */
  private async aplicarVeredictoDelServidor(
    ticketId: string,
    token: string,
    respuesta: ScanResult,
    escaneadoEn: string,
  ): Promise<void> {
    // El nombre solo puede venir del servidor: el token no lleva PII. Guardarlo
    // hace que un segundo escaneo sin red ya pueda mostrarlo.
    if (respuesta.nombre) {
      await this.cola.registrarLocal({
        ticketId,
        escaneadoEn: respuesta.primerEscaneo ?? escaneadoEn,
        nombre: respuesta.nombre,
      });
    }

    const actual = this.resultado();
    // Si ya se pasó a la siguiente persona, corregir la pantalla sería peor.
    if (!actual || actual.token !== token) return;

    const veredicto = this.traducir(respuesta.resultado);
    this.mostrar(
      {
        veredicto,
        token,
        nombre: respuesta.nombre,
        primerEscaneo: respuesta.primerEscaneo ?? escaneadoEn,
      },
      // Solo si el veredicto cambió: hay que darle tiempo de leer lo nuevo.
      actual.veredicto !== veredicto,
    );
  }

  /** `VENCIDO` e `INVALIDO` del contrato son el mismo rojo en la puerta. */
  private traducir(resultado: ScanResult['resultado']): Veredicto {
    switch (resultado) {
      case 'VALIDO':
        return 'VALIDO';
      case 'YA_ESCANEADO':
        return 'YA_ESCANEADO';
      default:
        return 'INVALIDO';
    }
  }

  /** Pinta el veredicto y arranca la cuenta atrás para volver a escanear. */
  private mostrar(resultado: Resultado, reiniciarCuenta = true): void {
    this.resultado.set(resultado);
    if (!reiniciarCuenta) return;

    // Dos patrones distintos: en la puerta se siente antes de mirar.
    navigator.vibrate?.(resultado.veredicto === 'VALIDO' ? 60 : [60, 70, 60]);

    clearTimeout(this.temporizador);
    this.temporizador = setTimeout(() => this.seguir(), MS_RESULTADO);
  }

  /** Vuelve a escanear. Lo llama el toque en pantalla o el temporizador. */
  protected seguir(): void {
    clearTimeout(this.temporizador);
    if (this.fase() !== 'resultado') return;

    this.resultado.set(null);
    this.fase.set('escaneando');

    // Ya no se pausa, pero si por lo que fuera el lector quedó detenido, en una
    // puerta es preferible reabrirlo a quedarse con la imagen congelada.
    try {
      const estado = this.lector?.getState();
      if (estado === Html5QrcodeScannerState.PAUSED) this.lector!.resume();
      else if (estado !== Html5QrcodeScannerState.SCANNING) void this.arrancar();
    } catch {
      void this.arrancar();
    }
  }

  /** La lee del vídeo ya montado: es lo que de verdad entrega la cámara. */
  private publicarResolucion(): void {
    const video = document.querySelector<HTMLVideoElement>(`#${ID_LECTOR} video`);
    const mostrar = () => {
      if (!video?.videoWidth) return;
      const leyendo = this.lector?.getState() === Html5QrcodeScannerState.SCANNING;
      this.resolucion.set(`${video.videoWidth}×${video.videoHeight}${leyendo ? '' : ' · detenido'}`);
    };
    mostrar();
    video?.addEventListener('loadedmetadata', mostrar, { once: true });
  }

  /**
   * Vía de escape cuando la cámara no responde o el código está ilegible.
   *
   * Necesita red: el dispositivo no guarda la lista de asistentes, así que sin
   * conexión no puede identificar a nadie. Pre-descargarla pondría datos
   * personales en el celular de la puerta, y esa es una decisión del equipo,
   * no de esta pantalla.
   */
  protected abrirManual(): void {
    clearTimeout(this.temporizador);
    clearTimeout(this.reboteBusqueda);
    this.avisoManual.set(null);
    this.busqueda.set('');
    this.seleccionado.set(null);
    this.motivoManual.set('');
    this.fase.set('manual');
  }

  protected cerrarManual(): void {
    this.avisoManual.set(null);
    // Si la cámara nunca arrancó, volver a escanear no tendría sentido.
    if (this.lector?.getState() === Html5QrcodeScannerState.SCANNING) {
      this.fase.set('escaneando');
    } else {
      void this.arrancar();
    }
  }

  protected buscar(valor: string): void {
    clearTimeout(this.reboteBusqueda);
    this.reboteBusqueda = setTimeout(() => this.busqueda.set(valor.trim()), 300);
  }

  protected elegir(asistente: AsistenteResumen): void {
    this.avisoManual.set(null);
    this.seleccionado.set(asistente);
  }

  /** La regla vive en core/checkin/checkin-manual, compartida con la consola. */
  protected puedeRegistrar(): boolean {
    return puedeRegistrarManual({
      asistenteId: this.seleccionado()?.id,
      diaEventoId: this.diaElegido(),
      motivo: this.motivoManual(),
      staffUsuario: this.staff(),
    });
  }

  protected async registrarManual(): Promise<void> {
    const asistenteId = this.seleccionado()?.id;
    const diaEventoId = this.diaElegido();
    if (!asistenteId || !diaEventoId || !this.puedeRegistrar()) return;

    this.enviandoManual.set(true);
    try {
      const r = await this.api.invoke(apiCheckinManualPost, {
        body: {
          asistenteId,
          diaEventoId,
          motivo: this.motivoManual().trim(),
          staffUsuario: this.staff().trim(),
        },
      });

      // Se reutiliza la misma pantalla de veredicto: a dos metros, un ingreso
      // a mano tiene que leerse igual que uno escaneado.
      this.fase.set('resultado');
      this.mostrar({
        veredicto: this.traducir(r.resultado),
        token: `manual:${asistenteId}`,
        nombre: r.nombre ?? this.seleccionado()?.nombre,
        primerEscaneo: r.primerEscaneo ?? new Date().toISOString(),
      });
    } catch {
      this.avisoManual.set('No se pudo registrar. Revisa la conexión e inténtalo otra vez.');
    } finally {
      this.enviandoManual.set(false);
    }
  }

  private bloquear(motivo: string, detalle: string): void {
    this.motivoBloqueo.set(motivo);
    this.detalleBloqueo.set(detalle);
    this.fase.set('bloqueado');
  }

  /** En la puerta la pantalla no puede apagarse sola entre persona y persona. */
  private async mantenerPantallaEncendida(): Promise<void> {
    try {
      this.wakeLock = (await navigator.wakeLock?.request('screen')) ?? null;
    } catch {
      /* el navegador no lo permite; el escáner funciona igual */
    }
  }

  /** Sin esto la cámara queda encendida al salir de la pantalla. */
  private async apagar(): Promise<void> {
    try {
      await this.wakeLock?.release();
    } catch {
      /* ya liberado */
    }
    this.wakeLock = null;

    const estado = this.lector?.getState();
    if (estado === Html5QrcodeScannerState.SCANNING || estado === Html5QrcodeScannerState.PAUSED) {
      try {
        await this.lector!.stop();
      } catch {
        /* ya detenido */
      }
    }
    this.lector?.clear();
    this.lector = undefined;
  }
}
