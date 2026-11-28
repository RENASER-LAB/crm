import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { leerErrorAgente } from '../../core/agente/agente-api';
import { EstadoAgenteNumero, LIMITE_COMPLEMENTO } from '../../core/agente/agente-modelos';
import { CambioNumero, Numero, NumerosApi } from '../../core/numeros/numeros-api';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';

export const MOTIVOS_RESPALDO: Record<string, string> = {
  timeout: 'tardó demasiado',
  saturado: 'hay mucha gente a la vez',
  sin_sesion: 'no hay cuenta de ChatGPT conectada',
  sesion_vencida: 'la cuenta de ChatGPT venció',
  limite_plan: 'se acabó el cupo del plan',
  salida_invalida: 'la respuesta no pasó las revisiones',
  error: 'hubo un error',
};

/**
 * Interruptor y ajustes del agente de un número (spec 041, R11). Encender pide confirmación y dice qué cambia; sin el permiso
 * `agente:encender` el interruptor se ve apagado con el motivo. Los ajustes (espera, tope, complemento) se guardan aparte.
 */
@Component({
  selector: 'app-agente-numero',
  imports: [Etiqueta],
  template: `
    <div class="agente" [attr.data-agente]="estado()">
      <div class="fila">
        <strong>Agente con IA</strong>
        <app-etiqueta [texto]="rotulo().texto" [tono]="rotulo().tono" />
        <button type="button" class="interruptor" [disabled]="ocupado() || !puede()" [attr.aria-describedby]="puede() ? null : idMotivo"
                (click)="encendido() ? cambiarEncendido(false) : confirmando.set(true)">
          {{ encendido() ? 'Apagar' : 'Encender' }}
        </button>
        <button type="button" (click)="ajustes.set(!ajustes())" [attr.aria-expanded]="ajustes()">Ajustes</button>
      </div>
      @if (!puede()) {
        <small class="muted" [id]="idMotivo">Solo quien tiene el permiso para encender el agente puede cambiarlo.</small>
      }
      @if (confirmando()) {
        <div class="confirma" role="group" aria-label="Confirmar encender el agente">
          <p>Al encender, el agente contesta solo a quienes escriben a este número, con las instrucciones de la marca. Si falla, la
             persona recibe el menú de siempre. Puedes apagarlo cuando quieras.</p>
          <div class="fila">
            <button type="button" (click)="confirmando.set(false)" [disabled]="ocupado()">Cancelar</button>
            <button type="button" class="primary" (click)="cambiarEncendido(true)" [disabled]="ocupado()">Sí, encender</button>
          </div>
        </div>
      }
      @if (ajustes()) {
        <form class="ajustes" (submit)="$event.preventDefault(); guardar()" aria-label="Ajustes del agente">
          <label class="campo"><span class="etiqueta">Espera antes de contestar (segundos)</span>
            <input type="number" name="espera" min="3" max="15" [value]="espera()" [disabled]="ocupado()" (input)="espera.set($any($event.target).valueAsNumber)" />
            <small class="muted">De 3 a 15: junta los mensajes seguidos de una persona.</small></label>
          <label class="campo"><span class="etiqueta">Respuestas por día</span>
            <input type="number" name="tope" min="1" max="100" [value]="tope()" [disabled]="ocupado()" (input)="tope.set($any($event.target).valueAsNumber)" />
            <small class="muted">De 1 a 100: pasado el tope, pasa a una persona.</small></label>
          <label class="campo"><span class="etiqueta">Complemento para este número <span class="muted">(opcional)</span></span>
            <textarea name="complemento" rows="3" [maxLength]="limComplemento" [value]="complemento()" [disabled]="ocupado()"
                      (input)="complemento.set($any($event.target).value)"></textarea>
            <small class="muted contador">{{ complemento().length }} / {{ limComplemento }}</small></label>
          @if (errores().length) { <p class="error" role="alert">{{ errores()[0] }}</p> }
          <div class="fila"><button type="submit" class="primary" [disabled]="ocupado() || !hayCambios()">{{ ocupado() ? 'Guardando…' : 'Guardar ajustes' }}</button></div>
        </form>
      }
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
    </div>
  `,
  styles: `
    :host { display: block; }
    .agente { display: grid; gap: var(--e-2); border-top: 1px solid var(--borde); padding-top: var(--e-2); }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    p { margin: 0; }
    .confirma, .ajustes { display: grid; gap: var(--e-2); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-sm); }
    .campo { display: grid; gap: 0.25rem; min-width: 0; }
    .contador { justify-self: end; font-variant-numeric: tabular-nums; }
    .error { color: var(--mal-texto); }
  `,
})
export class AgenteNumero {
  private readonly api = inject(NumerosApi);

  readonly numero = input.required<Numero>();
  readonly cambiado = output<void>();

  protected readonly idMotivo = `agente-motivo-${Math.random().toString(36).slice(2, 8)}`;
  protected readonly limComplemento = LIMITE_COMPLEMENTO;
  protected readonly confirmando = signal(false);
  protected readonly ajustes = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly espera = signal(8);
  protected readonly tope = signal(20);
  protected readonly complemento = signal('');

  protected readonly encendido = computed(() => !!this.numero().agenteIa);
  protected readonly puede = computed(() => this.numero().agentePuedeEncender !== false);
  protected readonly estado = computed<EstadoAgenteNumero>(() => this.numero().agenteEstado ?? (this.encendido() ? 'ENCENDIDO' : 'APAGADO'));
  protected readonly rotulo = computed<{ texto: string; tono: TonoEtiqueta }>(() => {
    const n = this.numero();
    switch (this.estado()) {
      case 'ENCENDIDO': return { texto: 'Encendido', tono: 'ok' };
      case 'SIN_INSTRUCCIONES': return { texto: 'Encendido, sin instrucciones', tono: 'aviso' };
      case 'RESPALDO': {
        const m = n.agenteMotivoRespaldo;
        return { texto: `En respaldo${m ? ` (${MOTIVOS_RESPALDO[m] ?? m})` : ''}`, tono: 'aviso' };
      }
      default: return { texto: 'Apagado', tono: 'neutro' };
    }
  });
  protected readonly errores = computed(() => {
    const e: string[] = [];
    if (!(this.espera() >= 3 && this.espera() <= 15)) e.push('La espera va de 3 a 15 segundos.');
    if (!(this.tope() >= 1 && this.tope() <= 100)) e.push('El tope va de 1 a 100 respuestas por día.');
    if (this.complemento().length > LIMITE_COMPLEMENTO) e.push(`El complemento va hasta ${LIMITE_COMPLEMENTO} caracteres.`);
    return e;
  });

  constructor() {
    effect(() => {
      const n = this.numero();
      untracked(() => {
        this.espera.set(n.agenteEsperaS ?? 8);
        this.tope.set(n.agenteTopeDia ?? 20);
        this.complemento.set(n.agenteInstrucciones ?? '');
      });
    });
  }

  private cambios(): CambioNumero {
    const n = this.numero();
    const c: CambioNumero = {};
    if (this.espera() !== (n.agenteEsperaS ?? 8)) c.agenteEsperaS = this.espera();
    if (this.tope() !== (n.agenteTopeDia ?? 20)) c.agenteTopeDia = this.tope();
    if (this.complemento().trim() !== (n.agenteInstrucciones ?? '')) c.agenteInstrucciones = this.complemento().trim() || null;
    return c;
  }

  protected hayCambios(): boolean {
    return Object.keys(this.cambios()).length > 0 && this.errores().length === 0;
  }

  protected async cambiarEncendido(valor: boolean): Promise<void> {
    await this.enviar({ agenteIa: valor });
    this.confirmando.set(false);
  }

  protected async guardar(): Promise<void> {
    if (!this.hayCambios()) return;
    await this.enviar(this.cambios());
  }

  private async enviar(cambio: CambioNumero): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.api.actualizar(this.numero().id, this.numero().revision, cambio);
      this.cambiado.emit();
    } catch (e) {
      this.error.set(leerErrorAgente(e).message);
      if (leerErrorAgente(e).conflicto) this.cambiado.emit();
    } finally {
      this.ocupado.set(false);
    }
  }
}
