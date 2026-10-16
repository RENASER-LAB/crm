import { ChangeDetectionStrategy, Component, input, signal } from '@angular/core';
import { inject } from '@angular/core';
import { Decision, FalloRedesAuto, OfreceCampana, ReglaNueva, RedesAutoApi, SimulacionCompleta, TipoEvento, motivoLegible } from '../../../core/redes-auto/redes-auto-api';
import { Etiqueta } from '../../../shared/ui/etiqueta';
import type { TonoEtiqueta } from '../../../shared/ui/etiqueta';

/** El código que da el simulador, en palabras. Lo que no se conoce se deja como llegó (ya viene en llano) o neutro. */
export function resultadoDeSimulacion(r: string): { texto: string; tono: TonoEtiqueta } {
  const c = r.trim().toUpperCase();
  switch (c) {
    case 'COINCIDE':
    case 'COINCIDIO':
      return { texto: 'Coincide', tono: 'ok' };
    case 'NO_COINCIDE':
    case 'NO_COINCIDIO':
      return { texto: 'No coincide', tono: 'neutro' };
    case 'EXCLUIDO':
      return { texto: 'Lo deja pasar', tono: 'aviso' };
    case 'RESPONDERIA':
    case 'ENVIARIA':
      return { texto: 'Respondería', tono: 'ok' };
    case 'OMITIDO':
    case 'SALTADO':
      return { texto: 'No haría nada', tono: 'neutro' };
    default:
      return { texto: r.trim() || 'Sin dato', tono: 'neutro' };
  }
}

/** Los pasos del simulador, en palabras de la consola. */
export function pasoDeSimulacion(p: string): string {
  const c = p.trim().toUpperCase();
  const MAPA: Record<string, string> = {
    ALCANCE: 'Publicación',
    DISPARADOR: 'Palabras',
    PALABRAS: 'Palabras',
    EXCLUSION: 'Palabras que no se atienden',
    EXCLUSIONES: 'Palabras que no se atienden',
    GUARDAS: 'Reglas de seguridad',
    RESPONDER_PUBLICO: 'Respuesta pública',
    ENVIAR_DM: 'Mensaje privado',
    ETIQUETAR: 'Etiqueta',
  };
  return MAPA[c] ?? p.trim();
}

/**
 * «Probar con un ejemplo» (spec 014, FR-018): la regla que se está escribiendo (o una guardada) contra un comentario
 * inventado. No envía nada ni toca ninguna cuenta: el CRM llama al simulador del portero con un canal falso.
 */
@Component({
  selector: 'app-auto-simulador',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Etiqueta],
  template: `
    <section class="simulador" aria-labelledby="sim-titulo">
      <h4 id="sim-titulo">Probar con un ejemplo</h4>
      <p class="ayuda">Escribe un comentario como lo escribiría una persona. No se envía nada a nadie.</p>
      <div class="entrada">
        <label class="sr-only" for="sim-texto">Comentario de ejemplo</label>
        <input id="sim-texto" type="text" [value]="texto()" (input)="texto.set($any($event.target).value)"
               (keydown.enter)="probar()" placeholder="Por ejemplo: catálogo!!! 😍" maxlength="300" />
        <button type="button" (click)="probar()" [disabled]="probando() || !texto().trim() || !regla()">
          {{ probando() ? 'Probando…' : 'Probar' }}
        </button>
      </div>
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
      @if (simulacion(); as s) {
        <ol class="decisiones" aria-label="Qué haría la regla">
          @for (x of s.decisiones; track $index) {
            <li>
              <span class="paso">{{ paso(x) }}</span>
              <app-etiqueta [texto]="resultado(x).texto" [tono]="resultado(x).tono" />
              @if (x.motivo) { <span class="motivo">{{ motivo(x.motivo) }}</span> }
            </li>
          } @empty {
            <li class="motivo">La regla no tomó ninguna decisión con este ejemplo.</li>
          }
        </ol>
        @if (s.por_cuenta.length) {
          <h5>Qué ofrecería en cada cuenta</h5>
          <ul class="cuentas" aria-label="Qué ofrecería en cada cuenta">
            @for (c of s.por_cuenta; track c.cuenta_id) {
              <li>
                <span>En <strong>&#64;{{ c.usuario }}</strong> {{ ofrece(c.ofrece) }}</span>
                @if (c.aviso) { <span class="aviso">{{ c.aviso }}</span> }
              </li>
            }
          </ul>
        }
        @if (s.mensaje_directo.length) {
          <h5>Si alguien escribe y ninguna regla lo atiende</h5>
          <ul class="cuentas" aria-label="Qué pasa con un mensaje sin regla">
            @for (c of s.mensaje_directo; track c.cuenta_id) {
              <li><span><strong>&#64;{{ c.usuario }}</strong>: {{ c.que_hace }}</span></li>
            }
          </ul>
        }
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    .simulador { padding: var(--e-4); background: var(--superficie-2); border-radius: var(--r-md); }
    h4 { margin: 0 0 var(--e-1); font-size: var(--fs-base); }
    .ayuda { margin: 0 0 var(--e-3); font-size: var(--fs-xs); color: var(--texto-sec); }
    .entrada { display: flex; gap: var(--e-2); }
    .entrada input { flex: 1; min-width: 0; }
    .error { margin: var(--e-2) 0 0; color: var(--mal-texto); font-size: var(--fs-sm); }
    .decisiones { list-style: none; margin: var(--e-3) 0 0; padding: 0; display: grid; gap: var(--e-2); animation: entra 150ms var(--ease-out); }
    .decisiones li { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); }
    .paso { font-weight: 600; min-width: 11rem; }
    .motivo { color: var(--texto-sec); }
    h5 { margin: var(--e-4) 0 var(--e-1); font-size: var(--fs-sm); }
    .cuentas { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); font-size: var(--fs-sm); }
    .cuentas li { display: grid; gap: var(--e-1); }
    .aviso { color: var(--aviso-texto, var(--info-texto)); font-weight: 550; }
    @keyframes entra { from { opacity: 0; } }
  `,
})
export class SimuladorAuto {
  private readonly api = inject(RedesAutoApi);

  /** La regla a probar: un borrador o una guardada. Nula si el formulario aún no se puede armar. */
  readonly regla = input.required<ReglaNueva | { id: string } | null>();
  readonly tipo = input<TipoEvento>('comentario');

  protected readonly texto = signal('');
  protected readonly probando = signal(false);
  protected readonly simulacion = signal<SimulacionCompleta | null>(null);
  protected readonly error = signal<string | null>(null);

  protected async probar(): Promise<void> {
    const regla = this.regla();
    const texto = this.texto().trim();
    if (!regla || !texto || this.probando()) return;
    this.probando.set(true);
    this.error.set(null);
    try {
      this.simulacion.set(await this.api.simularCompleto(regla, { tipo: this.tipo(), texto }));
    } catch (e) {
      this.simulacion.set(null);
      this.error.set(e instanceof FalloRedesAuto ? e.message : 'No se pudo probar. Vuelve a intentarlo.');
    } finally {
      this.probando.set(false);
    }
  }

  protected ofrece = (o: OfreceCampana | null): string =>
    o ? `esto ofrecería «${o.nombre ?? o.codigo}» (${o.origen === 'REGLA' ? 'de la regla' : 'de la cuenta'})` : 'no ofrecería ninguna campaña';
  protected paso = (d: Decision) => pasoDeSimulacion(d.paso);
  protected resultado = (d: Decision) => resultadoDeSimulacion(d.resultado);
  protected motivo = (m: string) => motivoLegible(m);
}
