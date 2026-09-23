import { Component, inject, input, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Sesion } from '../../core/auth/sesion';

/** `/login`: la clave del panel, y de vuelta a donde se quería ir. */
@Component({
  selector: 'app-login-page',
  template: `
    <main class="login">
      <form class="card" (submit)="entrar($event)">
        <span class="marca-icono" aria-hidden="true">R</span>
        <h1>Renaser <b>CRM</b></h1>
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

        <button type="submit" [disabled]="entrando() || !clave()">
          {{ entrando() ? 'Entrando…' : 'Entrar' }}
        </button>
      </form>
    </main>
  `,
  styles: `
    .login { min-height: 100dvh; display: grid; place-items: center; padding: var(--e-4); background: var(--bg); }
    form { width: min(24rem, 100%); padding: var(--e-5); display: flex; flex-direction: column; gap: var(--e-4); }
    .marca-icono {
      width: 2.5rem; height: 2.5rem; border-radius: var(--r-sm); display: grid; place-items: center;
      background: var(--tinta); color: var(--bg); font-weight: 700;
    }
    h1 { margin: 0; font-size: 1.4rem; font-weight: 500; }
    p { margin: 0; font-size: 0.9rem; }
    .campo { display: flex; flex-direction: column; gap: var(--e-1); font-size: 0.875rem; font-weight: 600; }
    .recordar { display: flex; align-items: center; gap: var(--e-2); font-size: 0.875rem; }
    .error { color: var(--peligro); }
    .aviso { color: var(--texto-sec); }
    button { padding: 0.65rem; font-weight: 600; }
  `,
})
export class LoginPage {
  private readonly sesion = inject(Sesion);
  private readonly router = inject(Router);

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
    return '/eventos';
  }
  return volver;
}
