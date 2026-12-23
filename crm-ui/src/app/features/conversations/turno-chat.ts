import { ChangeDetectionStrategy, Component, ElementRef, computed, effect, inject, input, output, signal, untracked, viewChild } from '@angular/core';
import { PaseApi } from '../../core/conversaciones/pase-api';
import { Icono } from '../../shared/icono';
import { esDeRed } from '../redes/automatizaciones/conversacion-red';
import { ConversacionAbierta } from './conversacion-abierta';
import { AVISO_VENTANA_MIN, duracionCorta, minutosDeVentana } from './presentacion';
import { turnoDe } from './turno';

const CAMBIO = { TOMAR: 'pausar el bot', DEVOLVER: 'pasárselo al bot', CERRAR: 'marcarlo como resuelto' } as const;

/**
 * Quién responde este chat, justo encima de donde se escribe. Es el único sitio que lo dice: reemplaza al interruptor
 * «Bot | Equipo», a la nota interna del hilo, al reloj de la cabecera y al aviso del cuadro.
 *
 * - No hay nada que pulsar antes de escribir: al mandar un mensaje el bot se calla solo (`envio.ts`).
 * - Si el bot pidió ayuda dice por qué, y «Ver resumen» enseña lo que ya habló con la persona.
 * - Si se pierde la respuesta de un cambio, «Comprobar» repite el MISMO intento.
 */
@Component({
  selector: 'app-turno-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  template: `
    @if (abierta.tomaIncierta(); as intento) {
      <div class="turno" data-turno="te-toca">
        <span class="icono"><app-icono nombre="reloj" /></span>
        <p><b>No sabemos si se hizo</b>&ngsp;<span>Se cortó la conexión al {{ cambio[intento.cuerpo.action] }}.</span></p>
        <button type="button" class="verificar" (click)="abierta.atender(intento.cuerpo.action)" [disabled]="abierta.enCurso()">
          {{ abierta.enCurso() ? 'Comprobando…' : 'Comprobar' }}
        </button>
      </div>
    } @else if (turno(); as t) {
      <div class="turno" [attr.data-turno]="t.clave" role="group" aria-label="Quién responde">
        <span class="icono"><app-icono [nombre]="t.icono" /></span>
        <p aria-live="polite"><b>{{ t.titulo }}</b>&ngsp;<span class="detalle" [title]="t.detalle">{{ t.detalle }}</span></p>
        @if (t.clave === 'te-toca' && resumen().length) {
          <button type="button" (click)="alternarResumen($event)" [attr.aria-expanded]="abierto()">{{ abierto() ? 'Ocultar' : 'Ver resumen' }}</button>
        }
        @if (t.clave === 'tu' || t.clave === 'celular') {
          <button type="button" (click)="abierta.atender('DEVOLVER')" [disabled]="abierta.ocupada()">Que siga el bot</button>
        }
        @if (t.clave === 'tu') {
          <button #resuelve type="button" class="resolver" (click)="resolver.emit()" [disabled]="abierta.ocupada()">Marcar resuelto</button>
        }
      </div>
      @if (t.clave === 'te-toca' && abierto() && resumen().length) {
        <ul class="resumen" aria-label="Resumen de lo que habló con el bot">@for (r of resumen(); track $index) { <li>{{ r }}</li> }</ul>
      }
    }
    @if (quedan(); as q) {
      <p class="ventana"><app-icono nombre="reloj" /><span>Te quedan <b>{{ q }}</b> para escribirle. {{ despues() }}</span></p>
    }
  `,
  styles: `
    :host { display: block; background: var(--chat-campo); }
    .turno { display: flex; align-items: center; gap: 0.75rem; min-height: 3rem; padding: 0.375rem 1rem; }
    .icono { display: grid; place-items: center; flex: none; width: 2rem; height: 2rem; border-radius: 50%; background: var(--superficie); color: var(--texto-sec); }
    .icono app-icono { width: 1.2rem; height: 1.2rem; }
    p { flex: 1; min-width: 0; margin: 0; font-size: var(--fs-sm); line-height: 1.35; color: var(--texto-sec); overflow-wrap: anywhere; }
    b { color: var(--texto); font-weight: 650; }
    .turno b { margin-right: 0.1rem; }
    [data-turno='te-toca'] { background: var(--aviso-fondo); }
    [data-turno='te-toca'] :is(p, b) { color: var(--aviso-texto); }
    [data-turno='te-toca'] .icono { background: var(--aviso-texto); color: var(--aviso-fondo); }
    [data-turno='tu'] .icono { background: var(--acento); color: var(--sobre-acento); }
    button { flex: none; min-height: 2.25rem; padding: 0 0.875rem; border: 1px solid var(--borde-fuerte); border-radius: var(--r-full); background: var(--superficie); color: var(--acento-texto); font-size: var(--fs-xs); font-weight: 600; }
    [data-turno='te-toca'] button { border-color: transparent; color: var(--aviso-texto); }
    [data-turno='te-toca'] button.verificar { background: var(--aviso-texto); color: var(--aviso-fondo); }
    .resumen { display: grid; gap: 0.2rem; margin: 0; padding: 0 1rem 0.75rem 4.75rem; background: var(--aviso-fondo); color: var(--aviso-texto); font-size: var(--fs-sm); line-height: 1.4; }
    .ventana { display: flex; align-items: center; gap: 0.75rem; padding: 0.35rem 1rem 0.35rem 1.4rem; color: var(--urge-texto); }
    .ventana b { color: inherit; }
    .ventana app-icono { flex: none; width: 1.2rem; height: 1.2rem; margin-right: 0.4rem; }
    @media (pointer: coarse), (max-width: 700px) { button { min-height: 2.75rem; } }
    @container chat-abierto (max-width: 620px) {
      .turno { gap: 0.625rem; padding-inline: 0.75rem; }
      .turno b { display: block; }
      /* Un motivo largo no se come los mensajes: entero, está en la información del contacto. */
      .detalle { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; }
      .resumen { padding-left: 4.25rem; }
      .resolver { display: none; }
    }
  `,
})
export class TurnoChat {
  protected readonly abierta = inject(ConversacionAbierta);
  private readonly pases = inject(PaseApi);

  readonly ahora = input(Date.now());
  /** Marcar como resuelto: quien lo usa pide confirmación. */
  readonly resolver = output<void>();
  /** Ya se leyó: lo siguiente es escribir. */
  readonly alCuadro = output<void>();

  private readonly resuelve = viewChild<ElementRef<HTMLElement>>('resuelve');
  /** Lo que ya se ofrece aquí no se repite en el «⋮» del chat. «Marcar resuelto» no cabe en una franja angosta: ahí sigue en «⋮». */
  readonly ofrece = (accion: 'DEVOLVER' | 'CERRAR'): boolean => {
    const clave = this.turno()?.clave;
    if (accion === 'DEVOLVER') return clave === 'tu' || clave === 'celular';
    return !!this.resuelve()?.nativeElement.offsetParent;
  };

  protected readonly cambio = CAMBIO;
  protected readonly abierto = signal(false);
  /** Lo que la persona ya habló con el bot, en tres líneas. */
  protected readonly resumen = signal<string[]>([]);

  protected readonly turno = computed(() => {
    const c = this.abierta.conversacion();
    if (!c || c.responsable === 'OTRA_PERSONA') return null; // lo dice el cuadro para escribir, que está cerrado
    return turnoDe(c, this.ahora(), this.abierta.accionEnCurso());
  });

  /** «52 min», solo cuando queda poco para que WhatsApp deje de aceptar mensajes normales. */
  protected readonly quedan = computed(() => {
    const c = this.abierta.conversacion();
    if (!c || c.responsable === 'OTRA_PERSONA') return null;
    const m = minutosDeVentana(this.abierta.atencion()?.window_until ?? c.window_until, this.ahora());
    return m !== null && m <= AVISO_VENTANA_MIN ? duracionCorta(m) : null;
  });
  protected readonly despues = computed(() => {
    const c = this.abierta.conversacion();
    return c && esDeRed(c) ? 'Después tendrás que esperar a que te escriba.' : 'Después solo podrás mandarle una plantilla.';
  });

  private readonly pase = computed(() => {
    const c = this.abierta.conversacion();
    return c?.state === 'PENDIENTE_HUMANO' && c.pase ? `${c.conversation_id} ${c.pase.motivo}` : null;
  });

  constructor() {
    effect(() => {
      const pase = this.pase();
      untracked(() => void this.traerResumen(pase));
    });
  }

  protected alternarResumen(e: MouseEvent): void {
    this.abierto.update((a) => !a);
    // Con el teclado (`detail` 0) el foco se queda en el botón, para poder ocultarlo.
    if (e.detail) this.alCuadro.emit();
  }

  private async traerResumen(pase: string | null): Promise<void> {
    this.abierto.set(false);
    this.resumen.set([]);
    const id = this.abierta.conversacion()?.conversation_id;
    if (!pase || !id) return;
    const p = await this.pases.leer(id).catch(() => null);
    if (p && pase === this.pase()) this.resumen.set(p.resumen);
  }
}
