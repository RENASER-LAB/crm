import { Component, computed, inject, input, linkedSignal, output, signal } from '@angular/core';
import {
  CasoSeguimiento,
  SeguimientoApi,
  descripcionModalidad,
  etiquetaEstadoCaso,
  etiquetaEtapa,
  mensajeDeSeguimiento,
  porcentaje,
  puedeEnviarse,
} from '../../core/seguimiento/seguimiento';

type Modo = 'ninguno' | 'enviar' | 'descartar' | 'recalcular';

/**
 * Un caso del seguimiento (specs/031): puntaje con su desglose, etiquetas con la frase que las respalda, el borrador editable
 * y las acciones. Habla con la API ella misma y avisa con `cambio` para que la pantalla vuelva a leer la lista.
 * Un caso bloqueado no tiene botón para enviar. No se muestra el teléfono ni se escribe nada de la persona en la consola.
 */
@Component({
  selector: 'app-caso-card',
  template: `
    @let c = caso();
    <article class="card caso" [attr.data-caso]="c.id" [attr.data-estado]="c.estado" [attr.aria-labelledby]="'n-' + c.id">
      <header class="cabecera">
        <h3 [id]="'n-' + c.id">{{ c.nombre }}</h3>
        <span class="puntaje" data-puntaje [attr.aria-label]="'Puntaje ' + c.puntaje.total + ' de 100'">
          {{ c.puntaje.total }}<small>/100</small>
        </span>
        <span class="chip estado" [attr.data-estado]="c.estado" data-estado>{{ estado(c.estado) }}</span>
        @if (c.verificarPago) {
          <span class="chip verificar" data-verificar-pago>Verificar pago</span>
        }
      </header>

      <p class="muted meta">
        {{ c.evento.nombre }} · {{ c.acceso === 'PAGO' ? 'De pago' : 'Gratis' }} · {{ etapa(c.etapa) }}
      </p>

      @if (c.estado === 'BLOQUEADO' || c.motivoBloqueo) {
        <p class="bloqueado" role="alert" data-bloqueado>
          <b>Bloqueado: no se le escribe.</b>
          @if (c.motivoBloqueo) { <span> {{ c.motivoBloqueo }}</span> }
        </p>
      }

      <section aria-label="Cómo se calculó el puntaje">
        <ul class="desglose" data-desglose>
          @for (s of c.puntaje.desglose; track s.senal) {
            <li>
              <span class="senal">{{ s.etiqueta }}</span>
              <span class="barra" aria-hidden="true"><span [style.width.%]="pct(s.puntos, s.maximo)"></span></span>
              <span class="valor">{{ s.puntos }}/{{ s.maximo }}</span>
            </li>
          }
        </ul>
        @if (c.puntaje.ajuste !== 0) {
          <p class="muted ajuste" data-ajuste>
            Ajuste de la IA: {{ c.puntaje.ajuste > 0 ? '+' : '' }}{{ c.puntaje.ajuste }}
            @if (c.puntaje.motivoAjuste) { ({{ c.puntaje.motivoAjuste }}) }
          </p>
        }
      </section>

      @if (c.etiquetas.length) {
        <ul class="etiquetas" aria-label="Lo que dijo la persona" data-etiquetas>
          @for (e of c.etiquetas; track e.codigo) {
            <li>
              <span class="chip etiqueta">{{ e.texto }}</span>
              <q class="frase">{{ e.frase }}</q>
            </li>
          }
        </ul>
      }

      @if (c.analisisEnCola) {
        <p class="muted" role="status" data-analizando>Analizando… la pantalla se actualiza sola.</p>
      }

      @if (c.borrador; as b) {
        <div class="borrador">
          <label [for]="'b-' + c.id">Borrador del mensaje</label>
          <textarea
            [id]="'b-' + c.id"
            rows="5"
            maxlength="1000"
            [value]="texto()"
            [disabled]="!editable()"
            (input)="texto.set($any($event.target).value)"
          ></textarea>
          <p class="muted" data-modalidad>{{ modalidad(b) }}</p>
          @if (b.modalidad === 'PLANTILLA') {
            <p class="aviso-plantilla" role="note" data-aviso-plantilla>
              <strong>Ojo:</strong> pasaron las 24 horas, así que <strong>no saldrá el texto que ves arriba</strong>, aunque lo edites.
              Saldrá la plantilla «{{ b.plantilla ?? 'seguimiento_interes' }}» solo con el nombre y el evento.
            </p>
          }
        </div>
      }

      @if (c.ultimoEnvio; as u) {
        <p class="muted" data-envio>
          Último envío: {{ u.resultado === 'ENVIADO' ? 'enviado' : u.resultado }}@if (u.motivo) { ({{ u.motivo }}) }
        </p>
      }

      <p class="muted tomado" data-tomado>
        @if (c.tomadoPor) { Lo tiene: <b>{{ c.tomadoPor }}</b> } @else { Nadie lo ha tomado }
      </p>

      @if (error()) {
        <p class="error" role="alert" data-error>{{ error() }}</p>
      }

      @switch (modo()) {
        @case ('enviar') {
          <div class="confirmar" role="group" aria-label="Confirmar el envío">
            <p>¿Enviar este mensaje a {{ c.nombre }} por WhatsApp? Ya no se puede deshacer.</p>
            <button type="button" class="primary" [disabled]="ocupado()" (click)="aprobar()">Sí, enviar</button>
            <button type="button" [disabled]="ocupado()" (click)="modo.set('ninguno')">Cancelar</button>
          </div>
        }
        @case ('descartar') {
          <div class="confirmar" role="group" aria-label="Descartar el caso">
            <label [for]="'m-' + c.id">Motivo (opcional)</label>
            <input [id]="'m-' + c.id" type="text" maxlength="200" [value]="motivo()" (input)="motivo.set($any($event.target).value)" />
            <button type="button" [disabled]="ocupado()" (click)="descartar()">Descartar caso</button>
            <button type="button" [disabled]="ocupado()" (click)="modo.set('ninguno')">Cancelar</button>
          </div>
        }
        @case ('recalcular') {
          <div class="confirmar" role="group" aria-label="Recalcular con un comentario">
            <label [for]="'r-' + c.id">Comentario para la IA (opcional)</label>
            <textarea
              [id]="'r-' + c.id"
              rows="3"
              maxlength="500"
              [value]="comentario()"
              (input)="comentario.set($any($event.target).value)"
            ></textarea>
            <p class="muted">No escribas teléfonos ni correos.</p>
            <button type="button" class="primary" [disabled]="ocupado()" (click)="recalcular()">Recalcular</button>
            <button type="button" [disabled]="ocupado()" (click)="modo.set('ninguno')">Cancelar</button>
          </div>
        }
        @default {
          <div class="acciones">
            @if (!c.tomadoPor) {
              <button type="button" [disabled]="ocupado()" (click)="tomar()">Tomar</button>
            } @else {
              <button type="button" [disabled]="ocupado()" (click)="soltar()">Soltar</button>
            }
            @if (puedeEnviar()) {
              <button type="button" class="primary" [disabled]="ocupado() || !texto().trim()" (click)="modo.set('enviar')">
                Aprobar y enviar
              </button>
            }
            @if (abierto()) {
              <button type="button" [disabled]="ocupado()" (click)="modo.set('descartar')">Descartar</button>
              <button type="button" [disabled]="ocupado() || c.analisisEnCola" (click)="modo.set('recalcular')">
                Recalcular con comentario
              </button>
            }
          </div>
        }
      }
    </article>
  `,
  styles: `
    :host { display: block; }
    .caso { display: grid; gap: var(--e-3); padding: var(--e-4); min-width: 0; }
    .cabecera { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .cabecera h3 { margin: 0; font-size: 1.05rem; overflow-wrap: anywhere; flex: 1 1 10rem; }
    .puntaje { font-size: 1.5rem; font-weight: 700; font-variant-numeric: tabular-nums; }
    .puntaje small { font-size: 0.8rem; font-weight: 500; }
    .chip { padding: 0.15rem 0.65rem; border-radius: 999px; font-size: 0.875rem; font-weight: 650;
            background: var(--info-fondo); color: var(--info-texto); }
    .estado[data-estado='ENVIADO'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .estado[data-estado='BLOQUEADO'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .estado[data-estado='DESCARTADO'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .aviso-plantilla { margin: 0; padding: var(--e-2) var(--e-3); border: 1px solid currentColor; border-radius: 0.5rem;
                       background: var(--aviso-fondo); color: var(--aviso-texto); }
    .verificar { background: var(--aviso-fondo); color: var(--aviso-texto); border: 1px solid currentColor; }
    .meta, .ajuste, .tomado { margin: 0; }
    .bloqueado { margin: 0; padding: var(--e-2) var(--e-3); border-radius: 8px; background: var(--mal-fondo); color: var(--mal-texto);
                 border: 1px solid currentColor; }
    .desglose { list-style: none; margin: 0; padding: 0; display: grid; gap: 0.35rem; }
    .desglose li { display: grid; grid-template-columns: minmax(6rem, 12rem) 1fr 4rem; gap: var(--e-2); align-items: center; }
    .senal { overflow-wrap: anywhere; }
    .barra { height: 0.6rem; border-radius: 999px; background: var(--borde, #ddd); overflow: hidden; }
    .barra > span { display: block; height: 100%; background: var(--info-texto); }
    .valor { text-align: right; font-variant-numeric: tabular-nums; white-space: nowrap; }
    .etiquetas { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .etiquetas li { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: baseline; }
    .frase { overflow-wrap: anywhere; font-style: italic; }
    .borrador { display: grid; gap: 0.25rem; }
    .borrador textarea { width: 100%; box-sizing: border-box; font: inherit; }
    .borrador p { margin: 0; }
    .acciones, .confirmar { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .confirmar { display: grid; justify-items: start; }
    .confirmar textarea, .confirmar input { width: 100%; box-sizing: border-box; font: inherit; }
    .confirmar p { margin: 0; }
    .acciones button, .confirmar button { min-height: 2.75rem; }
    .error { margin: 0; color: var(--mal-texto); }
    @media (max-width: 480px) {
      .desglose li { grid-template-columns: 1fr 3.5rem; }
      .desglose .barra { grid-column: 1 / -1; grid-row: 2; }
    }
  `,
})
export class CasoCard {
  private readonly api = inject(SeguimientoApi);

  readonly caso = input.required<CasoSeguimiento>();
  /** El caso cambió (o el CRM lo rechazó): la pantalla vuelve a leer la lista. */
  readonly cambio = output<void>();

  /** El texto editable: arranca con el del borrador y se rehace si la IA lo reescribe. */
  private readonly textoDelBorrador = computed(() => this.caso().borrador?.texto ?? '');
  /** Se rehace solo si cambia el texto del borrador: refrescar la lista no pisa lo que la persona está editando. */
  protected readonly texto = linkedSignal(() => this.textoDelBorrador());
  protected readonly modo = signal<Modo>('ninguno');
  protected readonly motivo = signal('');
  protected readonly comentario = signal('');
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly puedeEnviar = computed(() => puedeEnviarse(this.caso()));
  protected readonly abierto = computed(() => this.caso().estado !== 'ENVIADO' && this.caso().estado !== 'DESCARTADO');
  protected readonly editable = computed(() => this.puedeEnviar());

  protected readonly estado = etiquetaEstadoCaso;
  protected readonly etapa = etiquetaEtapa;
  protected readonly modalidad = descripcionModalidad;
  protected readonly pct = porcentaje;

  protected tomar(): Promise<void> {
    return this.correr(() => this.api.tomar(this.caso().id));
  }

  protected soltar(): Promise<void> {
    return this.correr(() => this.api.soltar(this.caso().id));
  }

  /** Envía el texto final del recuadro, no el del borrador original. */
  protected aprobar(): Promise<void> {
    return this.correr(() => this.api.aprobar(this.caso().id, this.texto().trim()));
  }

  protected descartar(): Promise<void> {
    return this.correr(() => this.api.descartar(this.caso().id, this.motivo().trim() || null));
  }

  protected recalcular(): Promise<void> {
    return this.correr(() => this.api.recalcular(this.caso().id, this.comentario().trim() || null));
  }

  private async correr(accion: () => Promise<unknown>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await accion();
      this.modo.set('ninguno');
      this.motivo.set('');
      this.comentario.set('');
      this.cambio.emit();
    } catch (e) {
      this.modo.set('ninguno');
      this.error.set(mensajeDeSeguimiento(e));
      this.cambio.emit();
    } finally {
      this.ocupado.set(false);
    }
  }
}
