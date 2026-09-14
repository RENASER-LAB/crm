import { Component, DestroyRef, afterNextRender, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Html5Qrcode, Html5QrcodeScannerState } from 'html5-qrcode';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoHora } from '../../shared/fechas';

const ID_LECTOR = 'lector-qr';

/** Cuánto se queda en pantalla un resultado antes de volver a escanear. */
const MS_RESULTADO = 2500;

type Fase = 'iniciando' | 'escaneando' | 'resultado' | 'bloqueado';

/**
 * `LEIDO` es provisional del Día 1: el QR se lee pero todavía no se verifica
 * la firma. El Día 2 entran los tres veredictos reales.
 */
type Veredicto = 'LEIDO' | 'VALIDO' | 'YA_ESCANEADO' | 'INVALIDO';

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

      @switch (fase()) {
        @case ('bloqueado') {
          <div class="aviso">
            <p class="titulo">{{ motivoBloqueo() }}</p>
            <p class="detalle">{{ detalleBloqueo() }}</p>
            <button class="reintentar" (click)="arrancar()">Reintentar</button>
          </div>
        }

        @case ('iniciando') {
          <p class="aviso">Abriendo la cámara…</p>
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
                @case ('LEIDO') {
                  <span class="dictamen">QR leído</span>
                  <span class="token">{{ r.token }}</span>
                  <span class="pendiente">Sin verificar — la firma entra el Día 2</span>
                }
              }
            </button>
          }
        }
      }

      <!-- El lector vive siempre en el DOM: html5-qrcode monta su vídeo aquí y
           desmontarlo entre escaneos obliga a reabrir la cámara cada vez. -->
      <div id="lector-qr" [class.oculto]="fase() !== 'escaneando'"></div>

      @if (fase() === 'escaneando') {
        <p class="pista">Apunta al código</p>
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
      background: #18181b;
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
      margin: var(--e-3);
      padding: var(--e-2) var(--e-3);
      color: rgb(255 255 255 / 0.75);
      font-size: 0.875rem;
      text-decoration: none;
      border-radius: var(--r-sm);
      background: rgb(0 0 0 / 0.25);
    }

    /* El vídeo que inyecta html5-qrcode se estiliza en styles.scss: los
       estilos de componente están encapsulados y no alcanzan al DOM ajeno. */
    #lector-qr {
      width: min(100vw, 100dvh);
      max-width: 100%;
      &.oculto { display: none; }
    }

    .pista {
      position: absolute;
      bottom: calc(env(safe-area-inset-bottom, 0px) + var(--e-5));
      margin: 0;
      font-size: 1rem;
      color: rgb(255 255 255 / 0.7);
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
    .resultado {
      appearance: none;
      width: 100%;
      min-height: 100dvh;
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
        font-size: 0.8rem;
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

  protected readonly fase = signal<Fase>('iniciando');
  protected readonly resultado = signal<Resultado | null>(null);
  protected readonly motivoBloqueo = signal('');
  protected readonly detalleBloqueo = signal('');

  protected readonly hora = formatoHora;

  private lector?: Html5Qrcode;
  private temporizador?: ReturnType<typeof setTimeout>;
  private wakeLock: WakeLockSentinel | null = null;

  constructor() {
    afterNextRender(() => void this.arrancar());

    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.temporizador);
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

    try {
      this.lector ??= new Html5Qrcode(ID_LECTOR);
      await this.lector.start(
        { facingMode: 'environment' },
        {
          fps: 10,
          qrbox: (anchoVista, altoVista) => {
            const lado = Math.floor(Math.min(anchoVista, altoVista) * 0.7);
            return { width: lado, height: lado };
          },
        },
        (texto) => this.alLeer(texto),
        // Se dispara varias veces por segundo mientras no hay QR a la vista.
        // No es un error: no se registra ni se muestra.
        () => {},
      );
      this.fase.set('escaneando');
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
  private alLeer(token: string): void {
    if (this.fase() !== 'escaneando') return;

    this.pausar();
    this.fase.set('resultado');

    // Día 1: solo se lee. La verificación Ed25519 y el envío al servidor
    // entran el Día 2 (ver docs/P3-tareas-estimadas.md, D2.1 y D2.4).
    this.resultado.set({ veredicto: 'LEIDO', token });

    navigator.vibrate?.(60);

    clearTimeout(this.temporizador);
    this.temporizador = setTimeout(() => this.seguir(), MS_RESULTADO);
  }

  /** Vuelve a escanear. Lo llama el toque en pantalla o el temporizador. */
  protected seguir(): void {
    clearTimeout(this.temporizador);
    if (this.fase() !== 'resultado') return;

    this.resultado.set(null);
    this.fase.set('escaneando');

    if (this.lector?.getState() === Html5QrcodeScannerState.PAUSED) {
      this.lector.resume();
    }
  }

  private pausar(): void {
    if (this.lector?.getState() === Html5QrcodeScannerState.SCANNING) {
      // `true` congela el último fotograma en vez de dejar el marco en negro.
      this.lector.pause(true);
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
