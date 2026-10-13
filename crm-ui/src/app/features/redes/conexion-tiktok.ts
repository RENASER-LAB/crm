import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { fechaDeDia } from '../../core/redes/formato';
import { EstadoTiktok, IR_A_URL, TiktokApi, avisoDeErrorTiktok } from '../../core/redes/tiktok-api';
import { SettingsStore } from '../../core/settings/settings-store';
import { Icono } from '../../shared/icono';

/**
 * Los cuatro permisos que pide el CRM (FR-002), en palabras. Solo lectura: ninguno publica, manda
 * mensajes ni se lleva datos de la cuenta.
 */
export const PERMISOS_TIKTOK: readonly { permiso: string; texto: string }[] = [
  { permiso: 'user.info.basic', texto: 'El nombre y la foto de la cuenta.' },
  { permiso: 'user.info.profile', texto: 'El usuario (@) y el perfil.' },
  {
    permiso: 'user.info.stats',
    texto: 'Sus cifras: seguidores, seguidos, «me gusta» totales y número de vídeos.',
  },
  {
    permiso: 'video.list',
    texto: 'Sus vídeos públicos, con sus vistas, «me gusta», comentarios y compartidos.',
  },
];

/** El texto de un permiso por su nombre; uno que no conocemos, tal cual. */
export function permisoEnPalabras(permiso: string): string {
  return PERMISOS_TIKTOK.find((p) => p.permiso === permiso)?.texto ?? permiso;
}

/**
 * Conectar o reconectar TikTok (specs/007, historia 1; FR-002, FR-005, FR-013). Ocupa Resumen y
 * Contenido mientras TikTok no esté conectado:
 *
 * - **Sin la app en el servidor**: «No disponible todavía», sin botón; Instagram y Facebook siguen.
 * - **Sin conectar**: qué pide el CRM, en palabras, y «Conectar TikTok».
 * - **Hay que reconectar**: el motivo y «Reconectar TikTok»; la última foto sigue a la vista debajo.
 *
 * Pulsar el botón pide al servidor la URL de TikTok con el `staffUsuario` de Ajustes (va a la
 * auditoría) y navega a ella en la misma pestaña. Sin nombre en Ajustes no se puede: lo dice.
 */
@Component({
  selector: 'app-conexion-tiktok',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, Icono],
  template: `
    <section class="card panel" [attr.data-estado]="caso()" aria-labelledby="t-conexion-tiktok">
      <div class="cabeza">
        <span class="icono" aria-hidden="true"><app-icono nombre="tiktok" /></span>
        <h2 id="t-conexion-tiktok">{{ titulo() }}</h2>
      </div>

      @switch (caso()) {
        @case ('sin-app') {
          <p>
            Falta configurar la app de TikTok en el servidor: la clave de la app, su secreto y la
            dirección de vuelta. Lo hace el dueño, una vez. Mientras tanto, Instagram, Facebook, el
            pipeline, el calendario y el generador funcionan igual.
          </p>
        }
        @case ('reconectar') {
          <p class="aviso" role="note">
            TikTok ya no deja que el CRM lea la cuenta{{
              estado().cuenta?.usuario ? ' @' + estado().cuenta?.usuario : ''
            }}: {{ estado().motivo || 'el permiso caducó o se retiró.' }}
          </p>
          <p>Vuelve a entrar con la cuenta del centro y acepta los permisos para seguir.</p>
        }
        @default {
          <p>
            Entra con la cuenta de TikTok del centro y acepta. El CRM solo pide leer, nunca publicar
            ni mandar mensajes:
          </p>
        }
      }

      @if (caso() !== 'sin-app') {
        <ul class="permisos-tiktok">
          @for (p of permisos; track p.permiso) {
            <li>{{ p.texto }}</li>
          }
        </ul>
        @if (faltan().length) {
          <p class="aviso" role="note">
            En la última conexión faltó aceptar: {{ faltan().join(' ') }} Sin eso no se puede leer
            la cuenta.
          </p>
        }
        @if (estado().modo === 'fake') {
          <p class="nota">Modo de prueba: se conecta la cuenta ficticia sin salir del CRM.</p>
        }

        <div class="acciones">
          @if (!staff().trim()) {
            <p class="falta-nombre">
              Pon tu nombre en <a routerLink="/ajustes">Ajustes</a> para conectar: queda en la
              auditoría quién lo hizo.
            </p>
          } @else {
            <button type="button" class="primary grande" (click)="conectar()" [disabled]="yendo()">
              {{ yendo() ? 'Abriendo TikTok…' : boton() }}
            </button>
          }
        </div>
        @if (error(); as e) {
          <p class="aviso mal" role="alert">{{ e }}</p>
        }
      }

      @if (estado().ultimaFoto; as dia) {
        <p class="nota" data-ultima-foto>
          La última foto guardada de la cuenta es del {{ fecha(dia) }}. Las fotos guardadas se
          conservan aunque se desconecte.
        </p>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
    }
    .panel {
      padding: var(--e-5);
      display: grid;
      gap: var(--e-3);
      max-width: 46rem;
    }
    .panel p {
      margin: 0;
    }
    .cabeza {
      display: flex;
      align-items: center;
      gap: var(--e-3);
    }
    .cabeza h2 {
      font-size: var(--fs-lg);
    }
    .icono {
      display: grid;
      place-items: center;
      width: 2.5rem;
      height: 2.5rem;
      flex: none;
      border-radius: var(--r-md);
      background: var(--tono-2-fondo);
      color: var(--tono-2-texto);
      app-icono {
        width: 1.3rem;
        height: 1.3rem;
      }
    }
    .permisos-tiktok {
      margin: 0;
      padding-left: 1.25rem;
      display: grid;
      gap: var(--e-1);
    }
    .acciones {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--e-3);
    }
    /* 44 px también con ratón: es la acción principal de la pantalla. */
    button.grande {
      min-height: 2.75rem;
      padding-inline: var(--e-5);
    }
    .aviso {
      padding: var(--e-3) var(--e-4);
      border: 1px solid currentColor;
      border-radius: var(--r-md);
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      font-size: var(--fs-sm);
    }
    .aviso.mal {
      background: var(--mal-fondo);
      color: var(--mal-texto);
    }
    .nota,
    .falta-nombre {
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .falta-nombre a {
      color: var(--acento-texto);
      font-weight: 600;
    }
  `,
})
export class ConexionTiktokVista {
  private readonly api = inject(TiktokApi);
  private readonly irA = inject(IR_A_URL);
  protected readonly staff = inject(SettingsStore).staffUsuario;

  readonly estado = input.required<EstadoTiktok>();

  protected readonly permisos = PERMISOS_TIKTOK;
  protected readonly fecha = fechaDeDia;
  protected readonly yendo = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly caso = computed<'sin-app' | 'reconectar' | 'sin-conectar'>(() => {
    const e = this.estado();
    if (e.app === 'FALTA') return 'sin-app';
    return e.conexion === 'RECONECTAR' ? 'reconectar' : 'sin-conectar';
  });

  protected readonly titulo = computed(() => {
    switch (this.caso()) {
      case 'sin-app':
        return 'TikTok no está disponible todavía';
      case 'reconectar':
        return 'Hay que reconectar TikTok';
      default:
        return 'Conectar la cuenta de TikTok';
    }
  });

  protected readonly boton = computed(() =>
    this.caso() === 'reconectar' ? 'Reconectar TikTok' : 'Conectar TikTok',
  );

  protected readonly faltan = computed(() =>
    (this.estado().faltanPermisos ?? []).map(permisoEnPalabras),
  );

  /** Pide la URL de TikTok y va a ella. Si falla, lo dice y deja volver a intentarlo. */
  async conectar(): Promise<void> {
    const staff = this.staff().trim();
    if (!staff || this.yendo()) return;
    this.yendo.set(true);
    this.error.set(null);
    try {
      this.irA(await this.api.iniciarConexion(staff));
    } catch (e) {
      this.error.set(avisoDeErrorTiktok(e).texto);
      this.yendo.set(false);
    }
  }
}
