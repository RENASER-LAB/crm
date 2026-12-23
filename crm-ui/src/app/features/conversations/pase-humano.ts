import { ChangeDetectionStrategy, Component, DestroyRef, effect, inject, input, signal, untracked } from '@angular/core';
import { AlertaPase, PaseApi, PaseHumano, estadoDeAlerta, minutosEsperando, textoDeMotivo } from '../../core/conversaciones/pase-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

const ESTADO: Record<PaseHumano['estado'], string> = { ABIERTO: 'Nadie le ha respondido', ATENDIDO: 'Atendido', CERRADO: 'Cerrado' };

/**
 * La tarjeta del pase a humano (spec 042, R19): arriba de la conversación, por qué espera a una persona, el resumen
 * de 3 líneas y cómo van las alertas, para atenderla sin leer todo el hilo. Solo presentación: sin pase no se ve y,
 * si el bot no responde, tampoco molesta (la conversación sigue funcionando).
 */
@Component({
  selector: 'app-pase-humano',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Etiqueta],
  template: `
    @if (pase(); as p) {
      <section class="pase" aria-label="Pase a una persona">
        <header>
          <b class="motivo">{{ motivo(p) }}</b>
          <app-etiqueta [texto]="estado(p)" [tono]="p.estado === 'ABIERTO' ? 'mal' : 'neutro'" />
          @if (p.estado === 'ABIERTO') { <span class="espera">Espera hace {{ minutos(p) }} min</span> }
        </header>
        @if (p.resumen.length) {
          <ol class="resumen" aria-label="Resumen">
            @for (linea of p.resumen; track $index) { <li>{{ linea }}</li> }
          </ol>
        }
        @if (p.alertas.length) {
          <ul class="alertas" aria-label="Alertas al equipo">
            @for (a of p.alertas; track a.nivel) {
              <li [attr.data-estado]="a.estado">
                <b>Alerta {{ a.nivel }}</b>
                @if (a.responsable) { <span>a {{ a.responsable }}</span> }
                <span class="muted">· {{ texto(a) }}</span>
              </li>
            }
          </ul>
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; }
    .pase { display: grid; gap: var(--e-2); padding: var(--e-3); border-radius: var(--r-md); background: var(--aviso-fondo); }
    header { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .motivo { flex-basis: 100%; color: var(--aviso-texto); }
    .espera { font-size: var(--fs-sm); font-weight: 650; color: var(--mal-texto); }
    .resumen { margin: 0; padding-left: 1.2rem; display: grid; gap: 0.15rem; font-size: var(--fs-sm); color: var(--texto); }
    .alertas { margin: 0; padding: 0; list-style: none; display: flex; flex-wrap: wrap; gap: var(--e-1) var(--e-3); font-size: var(--fs-xs); }
    .alertas [data-estado='FALLIDA'] { color: var(--mal-texto); }
    .muted { color: var(--texto-sec); }
  `,
})
export class PaseHumanoTarjeta {
  private readonly api = inject(PaseApi);

  readonly conversacionId = input.required<string>();
  /** Sube con cada cambio de la conversación (tomar, devolver, resolver): se vuelve a leer el pase. */
  readonly revision = input<number>(0);

  protected readonly pase = signal<PaseHumano | null>(null);
  protected readonly ahora = signal(Date.now());
  private turno = 0;

  constructor() {
    effect(() => {
      const id = this.conversacionId();
      this.revision();
      untracked(() => void this.cargar(id));
    });
    const reloj = setInterval(() => this.ahora.set(Date.now()), 30_000);
    inject(DestroyRef).onDestroy(() => clearInterval(reloj));
  }

  private async cargar(id: string): Promise<void> {
    const mio = ++this.turno;
    try {
      const p = await this.api.leer(id);
      if (mio === this.turno) this.pase.set(p);
    } catch {
      if (mio === this.turno) this.pase.set(null);
    }
  }

  protected motivo(p: PaseHumano): string {
    return textoDeMotivo(p);
  }
  protected estado(p: PaseHumano): string {
    return ESTADO[p.estado];
  }
  protected minutos(p: PaseHumano): number {
    return minutosEsperando(p.abierto_en, this.ahora());
  }
  protected texto(a: AlertaPase): string {
    return estadoDeAlerta(a);
  }
}
