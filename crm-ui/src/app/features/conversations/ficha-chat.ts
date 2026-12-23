import { ChangeDetectionStrategy, Component, ElementRef, afterNextRender, computed, inject, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { RedesAutoApi } from '../../core/redes-auto/redes-auto-api';
import type { Regla } from '../../core/redes-auto/tipos';
import { Icono } from '../../shared/icono';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { vinoDe } from '../redes/automatizaciones/conversacion-red';
import type { CuentaChat } from './cuentas';
import { FotoChat } from './foto-chat';
import { nombreDeChat, telefonoDeChat } from './identidad';
import { PaseHumanoTarjeta } from './pase-humano';
import { etiquetaPostulante } from './presentacion';
import { ScorecardChip } from './scorecard-chip';
import { turnoDe } from './turno';

/** La misma persona, en otro WhatsApp de la empresa. */
export interface OtroChat {
  chat: ConversacionBandejaApi;
  cuenta: CuentaChat;
}

/**
 * La información del contacto, al lado del chat: su ficha, el seguimiento, por qué pidió una persona (spec 042), de qué publicación
 * vino (spec 014), el puntaje del coach (spec 043) y si también escribió a otro WhatsApp de la empresa.
 */
@Component({
  selector: 'app-ficha-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, Icono, FotoChat, Etiqueta, PaseHumanoTarjeta, ScorecardChip],
  host: { role: 'dialog', 'aria-label': 'Información del contacto', tabindex: '-1', '(keydown)': 'alTabular($event)', '[attr.aria-modal]': "tapa() ? 'true' : null" },
  template: `
    @let c = chat();
    <header>
      <button type="button" class="redondo volver" (click)="cerrar.emit()" aria-label="Volver al chat"><app-icono nombre="atras" /></button>
      <h2>Información del contacto</h2>
      <button type="button" class="redondo cerrar" (click)="cerrar.emit()" aria-label="Cerrar la información del contacto"><app-icono nombre="cerrar" /></button>
    </header>
    <div class="persona">
      <app-foto-chat [chat]="c" />
      <b>{{ nombre() }}</b>
      @if (telefono() !== nombre()) { <span class="telefono">{{ telefono() }}</span> }
      @if (c.contacto?.id; as contactoId) { <a class="enlace" [routerLink]="['/contactos', contactoId]">Ver en Contactos</a> }
      @else { <span class="sec">No está en Contactos.</span> }
    </div>
    @if (postulante(); as po) { <app-etiqueta class="postulante" [texto]="po" tono="acento" /> }
    <dl>
      <div><dt>Estado</dt><dd>{{ estado() }}</dd></div>
      @if (cuenta(); as k) { <div><dt>Te escribe a</dt><dd>{{ k.nombre }}@if (k.detalle) { <span class="telefono">{{ k.detalle }}</span> }</dd></div> }
    </dl>
    @if (otros().length) {
      <section aria-label="También te escribió a">
        <h3>También te escribió a</h3>
        @for (o of otros(); track o.chat.conversation_id) {
          <button type="button" class="otro" [attr.data-cuenta]="o.cuenta.color" (click)="irA.emit(o.chat)">
            <span class="celular"><app-icono nombre="celular" /></span><span>{{ o.cuenta.corto }}</span><app-icono nombre="desplegar" />
          </button>
        }
      </section>
    }
    <app-pase-humano [conversacionId]="c.conversation_id" [revision]="c.revision" />
    @if (origen(); as o) {
      <section class="vino-de" aria-label="De dónde vino esta conversación">
        <b>{{ o.titulo }}</b>
        @if (o.usuario) { <span>de {{ o.usuario }}</span> }
        @if (o.publicacion) { <span>en {{ o.publicacion }}</span> }
        @if (o.palabras) { <span>Palabra de la regla: {{ o.palabras }}</span> }
      </section>
    }
    <section class="puntaje"><h3>¿Cómo respondió el bot?</h3><app-scorecard-chip [conversacionId]="c.conversation_id" [detalle]="true" /></section>
    @if (c.contacto?.id; as contactoId) {
      <a class="programar" [routerLink]="['/contactos', contactoId]" [queryParams]="{ seguimiento: 'nuevo', conversacion: c.conversation_id }"><app-icono nombre="eventos" />Recordarme escribirle</a>
    }
  `,
  styles: `
    :host { outline: none; display: grid; align-content: start; gap: 1.25rem; padding: 0 1.125rem calc(1.25rem + env(safe-area-inset-bottom)); background: var(--superficie); overflow-y: auto; overscroll-behavior: contain; }
    header { position: sticky; top: 0; z-index: 1; display: flex; align-items: center; gap: 4px; min-height: 3.75rem; margin: 0 -1.125rem; padding: 0 0.375rem 0 1.125rem; background: var(--superficie); border-bottom: 1px solid var(--borde); }
    h2 { flex: 1; margin: 0; font-size: 1.0625rem; font-weight: 600; }
    h3 { margin: 0; font-size: var(--fs-sm); font-weight: 600; color: var(--texto-sec); }
    .redondo { display: grid; place-items: center; width: 2.75rem; min-height: 2.75rem; padding: 0; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); }
    .volver { display: none; }
    .persona { display: grid; justify-items: center; gap: 0.3rem; text-align: center; overflow-wrap: anywhere; }
    .persona app-foto-chat { --foto: 6rem; }
    .persona b { font-size: 1.25rem; font-weight: 600; line-height: 1.3; }
    .enlace { display: inline-flex; align-items: center; min-height: 2.75rem; padding: 0 0.75rem; color: var(--acento-texto); font-weight: 600; text-decoration: none; }
    .postulante { justify-self: center; }
    section { display: grid; justify-items: start; gap: 0.625rem; }
    dl { display: grid; gap: 0.55rem; width: 100%; margin: 0; font-size: var(--fs-sm); }
    dl div { display: flex; justify-content: space-between; gap: 1rem; }
    dt { flex: none; color: var(--texto-sec); }
    dd { display: grid; min-width: 0; margin: 0; text-align: right; font-weight: 550; overflow-wrap: anywhere; }
    dd .telefono { font-weight: 400; }
    .otro { display: flex; align-items: center; gap: 0.75rem; width: 100%; min-height: 3rem; padding: 0.25rem 0.5rem; border: 0; border-radius: 0.625rem; background: var(--superficie-2); color: var(--texto); font-weight: 550; text-align: left; }
    .otro > span:nth-child(2) { flex: 1; min-width: 0; overflow-wrap: anywhere; }
    .otro > app-icono { color: var(--texto-sec); }
    .celular { display: grid; place-items: center; flex: none; width: 2rem; height: 2rem; border-radius: 0.5rem; background: var(--cuenta); color: #fff; }
    .programar { display: flex; align-items: center; justify-content: center; gap: var(--e-2); min-height: 2.875rem; padding: 0 1rem; border: 1px solid var(--borde-fuerte); border-radius: var(--r-full); color: var(--texto); font-weight: 600; text-decoration: none; }
    .telefono { font-variant-numeric: tabular-nums; color: var(--texto-sec); }
    .sec { margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); }
    .puntaje app-scorecard-chip { display: grid; justify-items: start; }
    .vino-de { gap: 0.15rem; padding: var(--e-3); border-radius: var(--r-md); background: var(--acento-suave); color: var(--acento-texto); font-size: var(--fs-sm); overflow-wrap: anywhere; }
    @media (hover: hover) and (pointer: fine) { .programar:hover { background: var(--superficie-2); } }
    @container chats (max-width: 700px) {
      header { padding: 0 4px; }
      .volver { display: grid; }
      .cerrar { display: none; }
    }
  `,
})
export class FichaChat {
  private readonly redes = inject(RedesAutoApi);
  private readonly raiz = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;

  readonly chat = input.required<ConversacionBandejaApi>();
  readonly ahora = input.required<number>();
  /** A qué WhatsApp de la empresa escribió; nulo si solo hay uno. */
  readonly cuenta = input<CuentaChat | null>(null);
  /** La misma persona, en los demás WhatsApp. */
  readonly otros = input<readonly OtroChat[]>([]);
  /** No cabe al lado: tapa el chat. */
  readonly tapa = input(false);
  readonly cerrar = output<void>();
  readonly irA = output<ConversacionBandejaApi>();

  /** Las reglas de redes, para ponerle nombre a «Vino de». Solo se piden si el chat vino de una. */
  private readonly reglas = signal<Regla[]>([]);
  private pedidas = false;

  protected readonly nombre = computed(() => nombreDeChat(this.chat()));
  protected readonly telefono = computed(() => telefonoDeChat(this.chat()));
  protected readonly estado = computed(() => turnoDe(this.chat(), this.ahora()).titulo);
  protected readonly postulante = computed(() => etiquetaPostulante(this.chat()));
  protected readonly origen = computed(() => {
    if (this.chat().origen) this.traerReglas();
    return vinoDe(this.chat(), this.reglas());
  });

  constructor() {
    // Se entra a ella: el foco va a su botón de cerrar, el que se vea.
    const raiz = this.raiz;
    afterNextRender(() => {
      const botones = [...raiz.querySelectorAll<HTMLElement>('header button')];
      (botones.find((b) => b.offsetParent) ?? raiz).focus({ preventScroll: true });
    });
  }

  /** Mientras tapa el chat, Tab da la vuelta aquí dentro. */
  protected alTabular(e: KeyboardEvent): void {
    if (e.key !== 'Tab' || !this.tapa()) return;
    const paradas = [...this.raiz.querySelectorAll<HTMLElement>('a[href], button:not(:disabled), summary')].filter((x) => x.checkVisibility?.() ?? true);
    const [primera, ultima] = [paradas[0], paradas.at(-1)];
    const foco = document.activeElement;
    if (e.shiftKey ? foco !== primera && foco !== this.raiz : foco !== ultima) return;
    e.preventDefault();
    (e.shiftKey ? ultima : primera)?.focus();
  }

  private traerReglas(): void {
    if (this.pedidas) return;
    this.pedidas = true;
    void this.redes.reglas().then((r) => this.reglas.set(r)).catch(() => undefined);
  }
}
