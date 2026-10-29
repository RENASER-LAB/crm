import { Component, DestroyRef, computed, effect, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Sesion } from '../../core/auth/sesion';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import { IdPestana, pestanaDesdeQuery } from '../../core/conversaciones/filtros';
import { OpcionPestana, Pestanas } from '../../shared/ui/pestanas';
import { calcularAvisos } from './avisos';
import { BandejaConversaciones } from './bandeja';
import { ExportarContactos } from './exportar-contactos';
import { HistorialConversaciones } from './historial';

type Lector = { get(nombre: string): string | null };

/**
 * «Conversaciones» (`/conversaciones`): una sola pantalla para atender WhatsApp (spec 011).
 *
 * Dos pestañas: **«Bandeja»**, la del bot nuevo, donde se toma, se responde, se devuelve al bot y se
 * resuelve; e **«Historial»**, el chat del bot antiguo, de solo lectura. Ya no hay que abrir la
 * bandeja aparte ni entrar con otro usuario: quien entró a la consola atiende desde aquí.
 *
 * Arriba, la franja de avisos: cuántas esperan, cuántas llevan más de 15 min y si estamos fuera
 * del horario de atención (hora de Lima). Sale del mismo contador que el menú y la campana.
 *
 * Qué pestaña abre la URL lo decide `pestanaDesdeQuery`. Un enlace con solo `?id=` (Interesados, la
 * ficha de contacto) puede ser de una conversación del chat viejo: se pregunta primero al CRM y, si
 * la conoce, se abre en «Historial».
 */
@Component({
  selector: 'app-conversation-list',
  imports: [Pestanas, BandejaConversaciones, HistorialConversaciones, ExportarContactos],
  template: `
    <header class="cabecera">
      <h1>Conversaciones</h1>
      @if (franja(); as f) {
        <p class="franja" [class.urgente]="f.urgente" role="status">{{ f.texto }}</p>
      }
      <button type="button" class="exportar" [attr.aria-expanded]="exportando()" aria-controls="panel-exportar"
              (click)="exportando.set(!exportando())">Exportar a Excel</button>
    </header>

    @if (exportando()) {
      <app-exportar-contactos id="panel-exportar" />
    }

    @if (resolviendo()) {
      <p class="cv-nota" aria-live="polite">Abriendo la conversación…</p>
    } @else {
      <app-pestanas [opciones]="opciones()" [(seleccionada)]="pestana" etiqueta="Conversaciones" variante="subrayado">
        @if (pestana() === 'historial') {
          <app-historial-conversaciones [consulta]="consultaPara('historial')" />
        } @else {
          <app-bandeja-conversaciones [consulta]="consultaPara('bandeja')" />
        }
      </app-pestanas>
    }
  `,
  styles: `
    :host { display: block; }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2) var(--e-4); margin-bottom: var(--e-3); }
    .franja {
      margin: 0;
      padding: 0.35rem 0.75rem;
      border-radius: var(--r-full);
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      font-size: var(--fs-sm);
      font-weight: 550;
    }
    .exportar { margin-left: auto; font-weight: 550; font-size: var(--fs-sm); }
    .franja.urgente { background: var(--mal-fondo); color: var(--mal-texto); }
  `,
})
export class ConversationList {
  private readonly sesion = inject(Sesion);
  protected readonly atencion = inject(AtencionPendiente);

  /** La URL con que se entró. Solo la usa la pestaña que abre; al cambiar de pestaña se empieza limpio. */
  private readonly inicial: Lector | null = inject(ActivatedRoute, { optional: true })?.snapshot.queryParamMap ?? null;
  private pestanaInicial: IdPestana = this.inicial ? pestanaDesdeQuery(this.inicial) : 'bandeja';
  /** Ya se cambió de pestaña: la URL de entrada no se vuelve a aplicar. */
  private consumida = false;

  protected readonly pestana = signal<string | undefined>(this.pestanaInicial);
  protected readonly resolviendo = signal(false);
  protected readonly exportando = signal(false);
  protected readonly ahora = signal(Date.now());

  protected readonly opciones = computed<OpcionPestana[]>(() => [
    { valor: 'bandeja', etiqueta: 'Bandeja', contador: this.atencion.total(), tipoContador: 'urgente' },
    { valor: 'historial', etiqueta: 'Historial' },
  ]);

  /** La franja de avisos: esperan, demoradas, horario y, si el bot no contesta, que puede no estar al día. */
  protected readonly franja = computed(() => {
    const avisos = calcularAvisos(this.atencion.items(), this.ahora(), { total: this.atencion.total() });
    const partes = avisos.texto ? [avisos.texto] : [];
    if (this.atencion.sinConexion()) partes.push('Sin conexión con el bot: lo que ves puede no estar al día');
    return partes.length ? { texto: partes.join(' · '), urgente: avisos.demoradas > 0 || this.atencion.sinConexion() } : null;
  });

  constructor() {
    effect(() => {
      if (this.pestana() !== this.pestanaInicial) this.consumida = true;
    });
    const minuto = setInterval(() => this.ahora.set(Date.now()), 30_000);
    inject(DestroyRef).onDestroy(() => clearInterval(minuto));

    const id = this.inicial?.get('id');
    if (id && !this.inicial?.get('pestana') && this.pestanaInicial === 'bandeja') {
      this.resolviendo.set(true);
      void this.esDelHistorial(id).then((historial) => {
        if (historial) {
          this.pestanaInicial = 'historial';
          this.pestana.set('historial');
        }
        this.resolviendo.set(false);
      });
    }
  }

  /** Los parámetros de la URL para la pestaña que se abrió al entrar; las demás empiezan limpias. */
  protected consultaPara(pestana: IdPestana): Lector | null {
    return !this.consumida && pestana === this.pestanaInicial ? this.inicial : null;
  }

  /** ¿Es una conversación del chat viejo? El CRM la conoce en `/api/conversaciones/{id}`. */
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
