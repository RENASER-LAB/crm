import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { Icono } from '../../shared/icono';
import { ConversacionAbierta } from './conversacion-abierta';
import { atendidaDesdeCelular } from './presentacion';

const NOMBRE = { TOMAR: 'pasar al equipo', DEVOLVER: 'devolver al bot', CERRAR: 'marcar como resuelta' } as const;

/**
 * «Bot | Equipo»: quién lleva el chat, y con un toque lo lleva el otro (spec 052). Reemplaza a «Tomar» y «Devolver al bot».
 *
 * - Marcado «Equipo»: el bot está en pausa, porque alguien lo tomó o porque el chat espera a una persona.
 * - Ninguno marcado: está resuelto, o el dueño del número lo atiende desde su celular.
 * - Si se pierde la respuesta, el interruptor se cambia por «Verificar», que repite el MISMO intento.
 */
@Component({
  selector: 'app-atencion',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  template: `
    @if (abierta.tomaIncierta(); as intento) {
      <button type="button" class="primary verificar" (click)="abierta.atender(intento.cuerpo.action)" [disabled]="abierta.enCurso()">
        {{ abierta.enCurso() ? 'Verificando…' : 'Verificar' }}
        <span class="sr-only">si se pudo {{ nombre[intento.cuerpo.action] }}</span>
      </button>
    } @else {
      <div class="interruptor" role="group" aria-label="Quién lleva este chat">
        <button type="button" [class.activo]="lleva() === 'bot'" [attr.aria-pressed]="lleva() === 'bot'" [disabled]="bloqueado()" (click)="pasar('bot')">
          <app-icono nombre="bot" />Bot
        </button>
        <button type="button" [class.activo]="lleva() === 'equipo'" [attr.aria-pressed]="lleva() === 'equipo'" [disabled]="bloqueado()" (click)="pasar('equipo')">
          <app-icono nombre="asistentes" />Equipo
        </button>
      </div>
    }
  `,
  styles: `
    :host { display: inline-flex; }
    .interruptor { display: inline-flex; padding: 4px; border-radius: var(--r-full); background: var(--chat-campo); }
    .interruptor button {
      display: inline-flex; align-items: center; gap: 0.45rem; min-height: 2.5rem; padding: 0 var(--atencion-lado, 1rem); border: 0; border-radius: var(--r-full);
      background: none; color: var(--texto); font-size: var(--fs-sm); font-weight: 600;
    }
    .interruptor .activo, .interruptor .activo:hover { background: var(--superficie); box-shadow: 0 1px 3px rgb(15 27 61 / 0.2); opacity: 1; }
    .interruptor app-icono { width: 1.2rem; height: 1.2rem; }
    @container chats (max-width: 700px) { .interruptor { padding: 2px 4px; } .interruptor button { min-height: 2.75rem; } }
    .verificar { min-height: 2.5rem; padding: 0 var(--e-4); border-radius: var(--r-full); }
  `,
})
export class AtencionConversacion {
  protected readonly abierta = inject(ConversacionAbierta);
  protected readonly nombre = NOMBRE;

  protected readonly bloqueado = computed(
    () => this.abierta.ocupada() || this.abierta.conversacion()?.responsable === 'OTRA_PERSONA',
  );

  /** Quién lo lleva; mientras se cambia, a quién va: el interruptor responde al instante. */
  protected readonly lleva = computed<'bot' | 'equipo' | null>(() => {
    const c = this.abierta.conversacion();
    if (!c) return null;
    const accion = this.abierta.accionEnCurso();
    if (accion === 'DEVOLVER') return 'bot';
    if (accion === 'TOMAR') return 'equipo';
    if (c.state === 'TOMADA' || c.state === 'PENDIENTE_HUMANO') return 'equipo';
    return c.state === 'CERRADA' || atendidaDesdeCelular(c, Date.now()) ? null : 'bot';
  });

  protected pasar(a: 'bot' | 'equipo'): void {
    if (this.lleva() !== a) void this.abierta.atender(a === 'bot' ? 'DEVOLVER' : 'TOMAR');
  }
}
