import { Location } from '@angular/common';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Sesion } from '../../core/auth/sesion';
import { IdPestana, pestanaDesdeQuery } from '../../core/conversaciones/filtros';
import { Icono } from '../../shared/icono';
import { Dialogo } from '../../shared/ui/dialogo';
import { BandejaConversaciones } from './bandeja';
import { ExportarContactos } from './exportar-contactos';
import { CapaDeDialogo, Capas } from './capas';
import { HistorialConversaciones } from './historial';

const HISTORIAL = 'pestana=historial';

type Lector = { get(nombre: string): string | null };

/**
 * «Conversaciones» (`/conversaciones`): los WhatsApp de la empresa y sus chats, a pantalla completa, y, desde su menú, el historial
 * del bot anterior, de solo lectura.
 *
 * Qué se abre lo decide `pestanaDesdeQuery`. Un enlace con solo `?id=` (Interesados, la ficha de contacto) puede ser de una
 * conversación del bot anterior: se pregunta primero al CRM y, si la conoce, se abre en el historial.
 */
@Component({
  selector: 'app-conversation-list',
  imports: [CapaDeDialogo, BandejaConversaciones, HistorialConversaciones, ExportarContactos, Dialogo, Icono],
  template: `
    @if (resolviendo()) {
      <p class="abriendo" aria-live="polite">Abriendo el chat…</p>
    } @else if (pestana() === 'historial') {
      <div class="historial">
        <button type="button" class="volver" (click)="ir('bandeja')"><app-icono nombre="volver" />Chats</button>
        <h1>Chats antiguos</h1>
        <app-historial-conversaciones [consulta]="consulta()" />
      </div>
    } @else {
      <div class="chats">
        <app-bandeja-conversaciones [consulta]="consulta()" (exportar)="exportar($event)" (historial)="ir('historial')" />
      </div>
    }
    @if (exportando()) {
      <app-dialogo appCapa titulo="Exportar a Excel" (cerrar)="exportando.set(false)">
        <app-exportar-contactos [numero]="numero()" />
        <button type="button" class="cerrar" (click)="exportando.set(false)">Cerrar</button>
      </app-dialogo>
    }
  `,
  styles: `
    :host { display: block; }
    .chats { container: chats / inline-size; }
    .abriendo { margin: 0; padding: var(--e-5); color: var(--texto-sec); }
    .historial { display: grid; gap: var(--e-3); max-width: 1200px; margin: 0 auto; padding: var(--e-5) var(--e-4); }
    .historial h1 { margin: 0; }
    .volver { display: inline-flex; align-items: center; justify-self: start; gap: 0.3rem; min-height: 2.75rem; padding: 0 0.6rem 0 0; border: 0; background: none; color: var(--acento-texto); }
    .cerrar { align-self: flex-end; border-radius: var(--r-full); }
  `,
})
export class ConversationList {
  private readonly sesion = inject(Sesion);
  private readonly location = inject(Location);
  private readonly capas = inject(Capas);
  /** Al historial se entró desde los chats: «Chats» es lo mismo que «atrás». */
  private desdeLosChats = false;

  private readonly inicial: Lector | null = inject(ActivatedRoute, { optional: true })?.snapshot.queryParamMap ?? null;
  protected readonly pestana = signal<IdPestana>(this.inicial ? pestanaDesdeQuery(this.inicial) : 'bandeja');
  /** La URL con que se entró a lo que se ve. */
  protected readonly consulta = signal<Lector | null>(this.inicial);
  protected readonly resolviendo = signal(false);
  protected readonly exportando = signal(false);
  /** De qué número son los chats que se estaban viendo. */
  protected readonly numero = signal('');

  constructor() {
    const oye = this.location.subscribe(() => this.alNavegar());
    inject(DestroyRef).onDestroy(() => oye.unsubscribe());
    const id = this.inicial?.get('id');
    if (!id || this.inicial?.get('pestana') || this.pestana() !== 'bandeja') return;
    this.resolviendo.set(true);
    void this.esDelHistorial(id).then((historial) => {
      if (historial) this.pestana.set('historial');
      this.resolviendo.set(false);
    });
  }

  protected exportar(numero: string): void {
    this.numero.set(numero);
    this.exportando.set(true);
  }

  protected async ir(pestana: IdPestana): Promise<void> {
    if (pestana === 'historial') {
      // Suma una página, o usa la del menú donde se eligió, que se cierra después de avisar: «atrás» vuelve a la misma lista.
      await new Promise((r) => setTimeout(r));
      if (this.capas.ocupar()) this.location.replaceState('/conversaciones', HISTORIAL);
      else this.location.go('/conversaciones', HISTORIAL);
      this.desdeLosChats = true;
    } else if (this.desdeLosChats) {
      return this.location.back();
    } else {
      this.location.replaceState('/conversaciones');
    }
    this.consulta.set(null);
    this.pestana.set(pestana);
  }

  /** «Atrás» y «adelante» entre los chats y el historial. Lo de dentro de cada uno lo atiende cada uno. */
  private alNavegar(): void {
    const [ruta, query] = this.location.path().split('?');
    if (ruta !== '/conversaciones' || this.resolviendo()) return;
    const url = new URLSearchParams(query);
    const pestana = pestanaDesdeQuery(url);
    if (pestana === this.pestana()) return;
    this.desdeLosChats = pestana === 'historial';
    this.consulta.set(url);
    this.pestana.set(pestana);
  }

  /** ¿Es una conversación del bot anterior? El CRM la conoce en `/api/conversaciones/{id}`. */
  private async esDelHistorial(id: string): Promise<boolean> {
    try {
      const cabecera = this.sesion.cabecera();
      const r = await fetch(`/api/conversaciones/${encodeURIComponent(id)}`, {
        headers: cabecera ? { Authorization: cabecera } : {},
      });
      return r.ok;
    } catch {
      return false;
    }
  }
}
