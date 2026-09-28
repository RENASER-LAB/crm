import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { EstadoBot, RespuestasBotApi } from '../../core/bot/respuestas-bot';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoFechaHora } from '../../shared/fechas';

/**
 * Pausar o reanudar el bot, arriba de `/bot`.
 *
 * En pausa nadie recibe respuestas automáticas: sirve cuando sale algo que el bot todavía no sabe
 * atender (una campaña sin evento en el CRM) y lo atiende una persona. Los mensajes se siguen
 * guardando y se ven en `/conversaciones`. Pausar pide confirmación en la misma fila, como borrar
 * una respuesta; reanudar no, porque devolver al bot a lo de siempre no rompe nada.
 */
@Component({
  selector: 'app-interruptor-bot',
  imports: [RouterLink],
  template: `
    @if (estado(); as e) {
      <section class="card interruptor" [class.pausado]="!e.activo" aria-live="polite">
        <div class="texto">
          @if (e.activo) {
            <strong>Bot activo</strong>
            <span class="muted">Contesta solo a quien escribe.</span>
          } @else {
            <strong>Bot en pausa</strong>
            <span>
              Nadie recibe respuestas automáticas. Los mensajes llegan a
              <a routerLink="/conversaciones">Conversaciones</a> y los contesta el equipo.
            </span>
            @if (e.cambiadoPor) {
              <span class="muted">Pausado por {{ e.cambiadoPor }} · {{ fechaHora(e.cambiadoEn) }}</span>
            }
          }
        </div>

        <div class="acciones">
          @if (!staff().trim()) {
            <span class="error">Pon tu nombre en <a routerLink="/ajustes">Ajustes</a> para cambiarlo.</span>
          } @else if (e.activo && confirmando()) {
            <span>¿Pausar? Nadie recibirá respuestas del bot.</span>
            <button type="button" (click)="confirmando.set(false)" [disabled]="guardando()">Cancelar</button>
            <button type="button" class="peligro-lleno" (click)="cambiar(false)" [disabled]="guardando()">
              Sí, pausar
            </button>
          } @else if (e.activo) {
            <button type="button" (click)="confirmando.set(true)">Pausar bot</button>
          } @else {
            <button type="button" class="primary" (click)="cambiar(true)" [disabled]="guardando()">
              {{ guardando() ? 'Reanudando…' : 'Reanudar bot' }}
            </button>
          }
        </div>

        @if (error(); as msg) {
          <p class="error aviso">{{ msg }}</p>
        }
      </section>
    } @else if (error(); as msg) {
      <p class="card error aviso">{{ msg }}</p>
    }
  `,
  styles: `
    .interruptor {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-3);
      padding: var(--e-3) var(--e-4);
      margin-bottom: var(--e-5);
      border-left: 3px solid var(--puerta-ok);
    }
    .interruptor.pausado { border-left-color: var(--peligro); }
    .pausado strong { color: var(--peligro); }
    .texto { display: flex; flex-direction: column; gap: 0.15rem; max-width: 60ch; }
    .acciones { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .aviso { margin: 0; flex-basis: 100%; font-size: 0.875rem; }
    button.peligro-lleno { background: var(--peligro); border-color: var(--peligro); color: var(--c-0); }
    button.peligro-lleno:hover:not(:disabled) { background: var(--peligro); opacity: 0.9; }
  `,
})
export class InterruptorBot {
  private readonly api = inject(RespuestasBotApi);
  private readonly settings = inject(SettingsStore);

  protected readonly staff = this.settings.staffUsuario;
  protected readonly estado = signal<EstadoBot | null>(null);
  protected readonly confirmando = signal(false);
  protected readonly guardando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly fechaHora = formatoFechaHora;

  constructor() {
    void this.cargar();
  }

  private async cargar(): Promise<void> {
    try {
      this.estado.set(await this.api.estado());
    } catch (e) {
      this.error.set(errorLegible(e, 'No se pudo leer si el bot está activo.'));
    }
  }

  protected async cambiar(activo: boolean): Promise<void> {
    this.guardando.set(true);
    this.error.set(null);
    try {
      this.estado.set(await this.api.cambiarEstado(activo, this.staff().trim()));
      this.confirmando.set(false);
    } catch (e) {
      this.error.set(errorLegible(e, activo ? 'No se pudo reanudar el bot.' : 'No se pudo pausar el bot.'));
    } finally {
      this.guardando.set(false);
    }
  }
}
