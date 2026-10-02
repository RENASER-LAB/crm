import { Component, inject, input, signal } from '@angular/core';
import { Router } from '@angular/router';
import { AparienciaStore } from '../../core/apariencia/apariencia';
import { Sesion } from '../../core/auth/sesion';

/**
 * `/login`: la clave del panel, y de vuelta a donde se quería ir.
 *
 * Pantalla partida (specs/004, T015): a la izquierda el marino del lateral con la marca; a la
 * derecha el formulario. En el celular queda solo el formulario, con la marca arriba. Es una
 * pantalla pública: no lleva el tema oscuro ni la paleta de la consola, solo sus colores de marca.
 */
@Component({
  selector: 'app-login-page',
  template: `
    <main class="login">
      <section class="panel-marca">
        <div class="marca grande">
          @if (apariencia.apariencia().logo; as logo) {
            <img class="marca-logo" [src]="logo" alt="" />
          } @else {
            <span class="marca-icono" aria-hidden="true">{{ apariencia.inicial() }}</span>
          }
          <span class="marca-texto">
            <span class="marca-nombre">{{ apariencia.apariencia().nombre }}</span>
            <span class="marca-sub">CRM de eventos</span>
          </span>
        </div>
      </section>

      <section class="lado-form">
        <form (submit)="entrar($event)">
          <div class="marca marca-movil">
            @if (apariencia.apariencia().logo; as logo) {
              <img class="marca-logo" [src]="logo" alt="" />
            } @else {
              <span class="marca-icono" aria-hidden="true">{{ apariencia.inicial() }}</span>
            }
            <span class="marca-texto">
              <span class="marca-nombre">{{ apariencia.apariencia().nombre }}</span>
              <span class="marca-sub">CRM de eventos</span>
            </span>
          </div>

          <h1>Entrar al panel</h1>
          <p class="muted">Ingresa la clave del panel para continuar.</p>

          @if (vencida()) {
            <p class="aviso" role="status">Tu sesión venció o la clave cambió. Vuelve a ingresarla.</p>
          }

          <label class="campo">
            <span>Clave del panel</span>
            <input type="password" name="clave" autocomplete="current-password" required autofocus
                   [value]="clave()" (input)="clave.set(valor($event))" [attr.aria-invalid]="!!error()" />
          </label>

          <label class="recordar">
            <input type="checkbox" [checked]="recordar()" (change)="recordar.set(marcado($event))" />
            <span>Recordar en este equipo</span>
          </label>

          @if (error()) {
            <p class="error" role="alert">{{ error() }}</p>
          }

          <button type="submit" class="entrar" [disabled]="entrando() || !clave()">
            {{ entrando() ? 'Entrando…' : 'Entrar' }}
          </button>
        </form>
      </section>
    </main>
  `,
  styles: `
    .login {
      min-height: 100dvh;
      display: grid;
      grid-template-columns: minmax(0, 5fr) minmax(0, 7fr);
      background: var(--superficie);
      @media (max-width: 799px) { grid-template-columns: minmax(0, 1fr); }
    }

    /* El marino del lateral, con un brillo azul abajo para que no sea un bloque plano. */
    .panel-marca {
      display: flex;
      align-items: center;
      padding: var(--e-6);
      background:
        radial-gradient(120% 70% at 0% 100%, rgb(29 78 216 / 0.45), transparent 60%),
        var(--lateral-fondo);
      color: var(--lateral-texto-fuerte);
      @media (max-width: 799px) { display: none; }
    }

    .marca { display: flex; align-items: center; gap: var(--e-3); min-width: 0; }
    .marca-icono, .marca-logo { flex: none; width: 2.75rem; height: 2.75rem; border-radius: var(--r-md); }
    .marca-icono {
      display: grid;
      place-items: center;
      background: var(--azul);
      color: var(--sobre-azul);
      font-weight: 700;
      font-size: 1.15rem;
    }
    .marca-logo { object-fit: contain; }
    .marca-texto { display: flex; flex-direction: column; min-width: 0; line-height: 1.2; }
    .marca-nombre { font-size: var(--fs-lg); font-weight: 700; letter-spacing: -0.015em; }
    .marca-sub { font-size: var(--fs-sm); color: var(--texto-sec); }

    .grande {
      gap: var(--e-4);
      .marca-icono, .marca-logo { width: 3.5rem; height: 3.5rem; border-radius: var(--r-lg); font-size: 1.5rem; }
      .marca-nombre { font-size: var(--fs-2xl); }
      .marca-sub { font-size: var(--fs-md); color: var(--lateral-titulo); }
    }

    .marca-movil { margin-bottom: var(--e-2); @media (min-width: 800px) { display: none; } }

    .lado-form { display: grid; place-items: center; padding: var(--e-6) var(--e-4); }
    form { width: min(24rem, 100%); display: flex; flex-direction: column; gap: var(--e-4); }
    h1 { margin: 0; font-size: var(--fs-xl); font-weight: 700; letter-spacing: -0.02em; }
    p { margin: 0; font-size: var(--fs-sm); }
    .muted { margin-top: calc(var(--e-2) * -1); color: var(--texto-sec); }
    .campo { display: flex; flex-direction: column; gap: var(--e-1); font-size: var(--fs-sm); font-weight: 600; }
    .campo input { min-height: 2.75rem; border-radius: var(--r-md); }
    .campo input:focus { border-color: var(--azul); }
    .recordar { display: flex; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); }
    .error { color: var(--peligro); }
    .aviso { color: var(--texto-sec); }

    .entrar {
      min-height: 2.75rem;
      border: 1px solid var(--azul);
      border-radius: var(--r-md);
      background: var(--azul);
      color: var(--sobre-azul);
      font-weight: 600;
      &:hover:not(:disabled) { background: color-mix(in srgb, var(--azul) 88%, #000); }
    }
  `,
})
export class LoginPage {
  private readonly sesion = inject(Sesion);
  private readonly router = inject(Router);
  protected readonly apariencia = inject(AparienciaStore);

  /** A dónde volver tras entrar (lo pone la guarda). Solo rutas internas. */
  readonly volver = input<string>();
  readonly vencida = input<string>();

  protected readonly clave = signal('');
  protected readonly recordar = signal(false);
  protected readonly entrando = signal(false);
  protected readonly error = signal<string | null>(null);

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected async entrar(e: Event): Promise<void> {
    e.preventDefault();
    this.entrando.set(true);
    this.error.set(null);
    try {
      const ok = await this.sesion.entrar(this.clave(), this.recordar());
      if (!ok) {
        this.error.set('Clave incorrecta.');
        return;
      }
      await this.router.navigateByUrl(destinoSeguro(this.volver()));
    } catch {
      this.error.set('No pudimos comprobar la clave. Revisa la conexión y vuelve a intentarlo.');
    } finally {
      this.entrando.set(false);
    }
  }
}

/** Solo rutas del propio CRM: un `?volver=https://otro-sitio` no puede sacar a nadie de aquí. */
export function destinoSeguro(volver: string | undefined): string {
  if (!volver || !volver.startsWith('/') || volver.startsWith('//') || volver.startsWith('/login')) {
    return '/inicio';
  }
  return volver;
}
