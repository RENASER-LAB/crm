import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Sesion } from '../../core/auth/sesion';
import { IdPestana, pestanaDesdeQuery } from '../../core/conversaciones/filtros';
import { Icono } from '../../shared/icono';
import { Dialogo } from '../../shared/ui/dialogo';
import { BandejaConversaciones } from './bandeja';
import { ExportarContactos } from './exportar-contactos';
import { CapaDeDialogo } from './capas';
import { HistorialConversaciones } from './historial';

type Lector = { get(nombre: string): string | null };

/**
 * «Conversaciones» (`/conversaciones`): los chats del bot nuevo, a pantalla completa (specs 011 y 052), y, desde su menú, el
 * historial del bot anterior, de solo lectura.
 *
 * Qué se abre lo decide `pestanaDesdeQuery`. Un enlace con solo `?id=` (Interesados, la ficha de contacto) puede ser de una
 * conversación del bot anterior: se pregunta primero al CRM y, si la conoce, se abre en el historial.
 */
@Component({
  selector: 'app-conversation-list',
  imports: [CapaDeDialogo, BandejaConversaciones, HistorialConversaciones, ExportarContactos, Dialogo, Icono],
  template: `
    @if (resolviendo()) {
      <p class="abriendo" aria-live="polite">Abriendo la conversación…</p>
    } @else if (pestana() === 'historial') {
      <div class="historial">
        <button type="button" class="volver" (click)="ir('bandeja')"><app-icono nombre="volver" />Chats</button>
        <h1>Historial del bot anterior</h1>
        <app-historial-conversaciones [consulta]="consulta()" />
      </div>
    } @else {
      <div class="chats">
        <app-bandeja-conversaciones [consulta]="consulta()" (exportar)="exportando.set(true)" (historial)="ir('historial')" />
      </div>
    }
    @if (exportando()) {
      <app-dialogo appCapa titulo="Exportar a Excel" (cerrar)="exportando.set(false)">
        <app-exportar-contactos />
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
    .cerrar { align-self: flex-end; }
  `,
})
export class ConversationList {
  private readonly sesion = inject(Sesion);

  private readonly inicial: Lector | null = inject(ActivatedRoute, { optional: true })?.snapshot.queryParamMap ?? null;
  protected readonly pestana = signal<IdPestana>(this.inicial ? pestanaDesdeQuery(this.inicial) : 'bandeja');
  /** La URL con que se entró. Solo la usa lo que se abre al entrar: al cambiar se empieza limpio. */
  protected readonly consulta = signal<Lector | null>(this.inicial);
  protected readonly resolviendo = signal(false);
  protected readonly exportando = signal(false);

  constructor() {
    const id = this.inicial?.get('id');
    if (!id || this.inicial?.get('pestana') || this.pestana() !== 'bandeja') return;
    this.resolviendo.set(true);
    void this.esDelHistorial(id).then((historial) => {
      if (historial) this.pestana.set('historial');
      this.resolviendo.set(false);
    });
  }

  protected ir(pestana: IdPestana): void {
    this.consulta.set(null);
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
