import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { RedesAutoApi } from '../../core/redes-auto/redes-auto-api';
import type { Regla } from '../../core/redes-auto/tipos';
import { Icono } from '../../shared/icono';
import { Avatar } from '../../shared/ui/avatar';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { vinoDe } from '../redes/automatizaciones/conversacion-red';
import { estadoDeChat, nombreDeChat, signoDeChat, telefonoDeChat } from './identidad';
import { PaseHumanoTarjeta } from './pase-humano';
import { etiquetaPostulante } from './presentacion';
import { ScorecardChip } from './scorecard-chip';

/**
 * La información del contacto, al lado del chat (spec 052): su ficha, el seguimiento, por qué pidió una persona (spec 042), de
 * qué publicación vino (spec 014) y el puntaje del coach (spec 043). Antes todo esto iba encima de los mensajes.
 */
@Component({
  selector: 'app-ficha-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, Icono, Avatar, Etiqueta, PaseHumanoTarjeta, ScorecardChip],
  template: `
    @let c = chat();
    <header>
      <button type="button" class="redondo volver" (click)="cerrar.emit()" aria-label="Volver al chat"><app-icono nombre="volver" /></button>
      <h2>Ficha del contacto</h2>
      <button type="button" class="redondo cerrar" (click)="cerrar.emit()" aria-label="Cerrar la ficha"><app-icono nombre="cerrar" /></button>
    </header>
    <div class="persona">
      <app-avatar [nombre]="nombre()" [signo]="signo()" tamano="lg" />
      <b>{{ nombre() }}</b>
      <span class="telefono">{{ telefono() }}</span>
      @if (c.contacto?.id; as contactoId) { <a class="enlace" [routerLink]="['/contactos', contactoId]">Ver en Contactos</a> }
      @else { <span class="sec">No está en Contactos.</span> }
    </div>
    @if (postulante(); as po) {
      <section aria-label="Etiquetas"><h3>Etiquetas</h3><app-etiqueta class="postulante" [texto]="po" tono="acento" /></section>
    }
    <section aria-label="Datos">
      <h3>Datos</h3>
      <dl>
        <div><dt>Estado</dt><dd>{{ chat().state === 'PENDIENTE_HUMANO' ? 'Te espera' : estado().texto }}</dd></div>
        @if (numero(); as n) { <div><dt>Escribe a</dt><dd>{{ n }}</dd></div> }
      </dl>
    </section>
    <app-pase-humano [conversacionId]="c.conversation_id" [revision]="c.revision" />
    @if (origen(); as o) {
      <section class="vino-de" aria-label="De dónde vino esta conversación">
        <b>{{ o.titulo }}</b>
        @if (o.usuario) { <span>de {{ o.usuario }}</span> }
        @if (o.publicacion) { <span>en {{ o.publicacion }}</span> }
        @if (o.palabras) { <span>Palabra de la regla: {{ o.palabras }}</span> }
      </section>
    }
    <section class="puntaje"><h3>Puntaje del coach</h3><app-scorecard-chip [conversacionId]="c.conversation_id" [detalle]="true" /></section>
    @if (c.contacto?.id; as contactoId) {
      <a class="programar" [routerLink]="['/contactos', contactoId]" [queryParams]="{ seguimiento: 'nuevo', conversacion: c.conversation_id }"><app-icono nombre="eventos" />Programar seguimiento</a>
    }
  `,
  styles: `
    :host { display: grid; align-content: start; gap: 1.25rem; padding: 0 1.125rem 1.25rem; background: var(--superficie); overflow-y: auto; }
    header { position: sticky; top: 0; z-index: 1; display: flex; align-items: center; gap: 4px; min-height: 4rem; margin: 0 -1.125rem; padding: 0 0.375rem 0 1.125rem; background: var(--superficie); border-bottom: 1px solid var(--borde); }
    h2 { flex: 1; margin: 0; font-size: 1.0625rem; }
    h3 { margin: 0; font-size: var(--fs-sm); font-weight: 600; color: var(--texto-sec); }
    .redondo { display: grid; place-items: center; width: 2.75rem; min-height: 2.75rem; padding: 0; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); }
    .volver { display: none; }
    .persona { display: grid; justify-items: center; gap: 0.3rem; text-align: center; overflow-wrap: anywhere; }
    .persona app-avatar { --lado: 5.5rem; font-size: 2rem; }
    .persona b { font-size: var(--fs-lg); font-weight: 700; line-height: 1.3; }
    .enlace { display: inline-flex; align-items: center; min-height: 2.75rem; padding: 0 0.75rem; color: var(--acento-texto); font-weight: 600; text-decoration: none; }
    section { display: grid; justify-items: start; gap: 0.625rem; }
    dl { display: grid; gap: 0.55rem; width: 100%; margin: 0; font-size: var(--fs-sm); }
    dl div { display: flex; justify-content: space-between; gap: 1rem; }
    dt { color: var(--texto-sec); }
    dd { margin: 0; text-align: right; font-weight: 500; }
    .programar { display: flex; align-items: center; justify-content: center; gap: var(--e-2); min-height: 2.875rem; padding: 0 1rem; border: 1px solid var(--borde); border-radius: var(--r-full); color: var(--texto); font-weight: 600; text-decoration: none; }
    .programar:hover { background: var(--superficie-2); }
    .telefono { font-variant-numeric: tabular-nums; color: var(--texto-sec); }
    .sec { margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); }
    .puntaje app-scorecard-chip { display: grid; justify-items: start; }
    .vino-de { gap: 0.15rem; padding: var(--e-3); border-radius: var(--r-md); background: var(--acento-suave); font-size: var(--fs-sm); overflow-wrap: anywhere; }
    @container chats (max-width: 700px) {
      header { padding: 0 4px; }
      .volver { display: grid; }
      .cerrar { display: none; }
    }
  `,
})
export class FichaChat {
  private readonly redes = inject(RedesAutoApi);

  readonly chat = input.required<ConversacionBandejaApi>();
  readonly ahora = input.required<number>();
  readonly numero = input<string | null>(null);
  readonly cerrar = output<void>();

  /** Las reglas de redes, para ponerle nombre a «Vino de». Solo se piden si el chat vino de una. */
  private readonly reglas = signal<Regla[]>([]);
  private pedidas = false;

  protected readonly nombre = computed(() => nombreDeChat(this.chat()));
  protected readonly signo = computed(() => signoDeChat(this.chat()));
  protected readonly telefono = computed(() => telefonoDeChat(this.chat()));
  protected readonly estado = computed(() => estadoDeChat(this.chat(), this.ahora()));
  protected readonly postulante = computed(() => etiquetaPostulante(this.chat()));
  protected readonly origen = computed(() => {
    if (this.chat().origen) this.traerReglas();
    return vinoDe(this.chat(), this.reglas());
  });

  private traerReglas(): void {
    if (this.pedidas) return;
    this.pedidas = true;
    void this.redes.reglas().then((r) => this.reglas.set(r)).catch(() => undefined);
  }
}
