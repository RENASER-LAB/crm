import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal } from '@angular/core';
import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { PaseApi } from '../../core/conversaciones/pase-api';
import { Icono } from '../../shared/icono';
import { duracionEspera, minutosEsperando } from './avisos';
import { CuentaChat, cuentaDeChat } from './cuentas';
import { FotoChat } from './foto-chat';
import { nombreDeChat } from './identidad';

/** Cuántas personas se listan; el resto está en «Ver todas». */
const A_LA_VISTA = 5;

/** Un pase es de un chat y un motivo: si el bot lo vuelve a pasar por otra cosa, la espera es otra. */
const claveDePase = (c: ConversacionBandejaApi) => (c.pase ? `${c.conversation_id} ${c.pase.motivo}` : null);

/** Lo que se ve al lado de la lista sin ningún chat abierto: a quién hay que responder, sea del WhatsApp que sea. */
@Component({
  selector: 'app-sin-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono, FotoChat],
  template: `
    @if (personas().length) {
      <h2>Te toca responder a {{ total() === 1 ? '1 persona' : (total() > 99 ? 'más de 99' : total()) + ' personas' }}</h2>
      <ul>
        @for (p of personas(); track p.chat.conversation_id) {
          <li>
            <button type="button" (click)="abrir.emit(p.chat)">
              <app-foto-chat [chat]="p.chat" />
              <span class="datos">
                <b>{{ p.nombre }}</b>
                <span class="espera">@if (p.cuenta) { <span class="de" [attr.data-cuenta]="p.cuenta.color">{{ p.cuenta.corto }}</span>&ngsp;}<span>espera hace {{ p.hace }}</span></span>
              </span>
              <app-icono nombre="desplegar" />
            </button>
          </li>
        }
      </ul>
      @if (total() > personas().length) { <button type="button" class="todas" (click)="verTodas.emit()">Ver todas</button> }
    } @else {
      <app-icono class="dibujo" nombre="conversaciones" />
      <p class="vacio">{{ sinElegir() ? 'Elige un WhatsApp para ver sus chats.' : sinChats() ? 'Cuando alguien te escriba, su chat aparecerá aquí.' : 'Elige un chat para leerlo y responder.' }}</p>
    }
  `,
  styles: `
    :host { display: grid; justify-items: center; align-content: center; gap: 1rem; flex: 1; min-height: 0; padding: 1.5rem; overflow-y: auto; }
    h2 { font-size: var(--fs-lg); font-weight: 650; text-align: center; }
    ul { display: grid; width: min(26rem, 100%); margin: 0; padding: 0.375rem 0; border-radius: 0.75rem; background: var(--chat-entrante); list-style: none; box-shadow: 0 1px 1px rgb(0 0 0 / 0.1); }
    li button { display: flex; align-items: center; gap: 0.875rem; width: 100%; min-height: 4.25rem; padding: 0.5rem 1rem; border: 0; border-radius: 0; background: none; text-align: left; font-weight: 400; }
    app-foto-chat { --foto: 2.75rem; }
    .datos { display: grid; flex: 1; min-width: 0; font-size: var(--fs-sm); color: var(--texto-sec); }
    .datos > *, .de { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    b { font-size: var(--fs-base); font-weight: 600; color: var(--texto); }
    /* Si el nombre del WhatsApp es largo, se corta él y no cuánto lleva esperando. */
    .espera { display: flex; }
    .espera :last-child { flex: none; }
    .de { color: var(--cuenta-texto); font-weight: 600; }
    .de + ::before { content: '·'; padding: 0 0.3rem; }
    li app-icono { flex: none; color: var(--texto-sec); }
    .todas { border-color: transparent; border-radius: var(--r-full); background: none; color: var(--acento-texto); font-weight: 600; }
    .dibujo { width: 3rem; height: 3rem; color: var(--texto-sec); }
    .vacio { margin: 0; color: var(--texto-sec); }
    @media (hover: hover) and (pointer: fine) { li button:hover:not(:disabled) { background: var(--fila-encima); } }
  `,
})
export class SinChat {
  /** Las que esperan respuesta: hasta 10, las más recientes (`AtencionPendiente`). */
  readonly esperan = input.required<readonly ConversacionBandejaApi[]>();
  readonly total = input(0);
  readonly ahora = input.required<number>();
  /** Con un solo número no hay que decir de cuál es. */
  readonly cuentas = input<readonly CuentaChat[]>([]);

  /** Todavía no hay ninguno: no se puede pedir que elija. */
  readonly sinChats = input(false);
  /** Al lado no está la lista, sino los WhatsApp. */
  readonly sinElegir = input(false);

  readonly abrir = output<ConversacionBandejaApi>();
  readonly verTodas = output<void>();

  private readonly pases = inject(PaseApi);
  /** Desde cuándo esperan de verdad: lo dice el pase. La lista solo trae la última actividad, que cambia si la persona insiste. */
  private readonly desde = signal<Readonly<Record<string, string>>>({});
  private readonly pedidos = new Set<string>();

  constructor() {
    effect(() => {
      for (const c of this.esperan()) {
        const pase = claveDePase(c);
        if (!pase || this.pedidos.has(pase)) continue;
        this.pedidos.add(pase);
        void this.pases.leer(c.conversation_id).then(
          (p) => p?.abierto_en && this.desde.update((d) => ({ ...d, [pase]: p.abierto_en! })),
          () => this.pedidos.delete(pase),
        );
      }
    });
  }

  /** Primero quien más lleva esperando. */
  protected readonly personas = computed(() =>
    this.esperan()
      .map((chat) => ({ chat, minutos: minutosEsperando({ last_activity: this.desde()[claveDePase(chat) ?? ''] ?? chat.last_activity }, this.ahora()) }))
      .sort((a, b) => (b.minutos ?? 0) - (a.minutos ?? 0))
      .slice(0, A_LA_VISTA)
      .map(({ chat, minutos }) => ({ chat, nombre: nombreDeChat(chat), cuenta: cuentaDeChat(chat, this.cuentas()), hace: duracionEspera(minutos) })),
  );
}
