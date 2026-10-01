import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { RespuestaBot, RespuestasBotApi } from '../../core/bot/respuestas-bot';
import { analizarFlujos, salidas } from '../../core/bot/flujos';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { CampanasApi } from '../../core/campanas/campanas-api';
import { HttpErrorResponse } from '@angular/common/http';

interface Aviso {
  texto: string;
  malo: boolean;
  detalles: string[];
}

/**
 * «Flujos del evento» en `/bot`: cómo navega la persona por las respuestas de un evento, sin
 * escribir.
 *
 * - El árbol sale de `analizarFlujos`: cada entrada (lo que se ve en la tarjeta del evento) y a
 *   dónde lleva cada botón. Debajo, lo que queda suelto: respuestas a las que solo se llega por
 *   palabras, respuestas sin salida y botones rotos.
 * - «✨ Crear flujos sugeridos» crea 6 flujos con los datos del evento, **como borradores
 *   apagados**: nada cambia en WhatsApp hasta que alguien los revisa y los activa. Lo que el CRM no
 *   sabe queda como `[COMPLETAR …]` y el servidor no deja activar mientras quede uno.
 * - El interruptor «Responder con IA cuando nada coincide» es del evento y nace apagado.
 *
 * Tocar una respuesta del árbol la abre en el editor de siempre (`editar`).
 *
 * Con `campanaId` es **la ruta de una campaña** (FR-021): el mismo árbol, pero con las respuestas de
 * la campaña. En vez de los sugeridos y la IA, ofrece «Copiar la ruta del evento» (como borradores,
 * para no empezar de cero) y el interruptor «Ruta activa»: apagada, quien llega por la campaña sigue
 * la ruta del evento.
 */
@Component({
  selector: 'app-flujos-evento',
  imports: [NgTemplateOutlet],
  template: `
    <div class="flujos" role="region" aria-labelledby="t-flujos">
      @if (campanaId()) {
        <div class="cabecera">
          <h3 id="t-flujos">Ruta de la campaña</h3>
          <span class="acciones">
            <button type="button" (click)="copiarDelEvento()" [disabled]="copiando()">
              {{ copiando() ? 'Copiando…' : 'Copiar la ruta del evento' }}
            </button>
          </span>
        </div>
        <p class="muted ayuda">
          Quien llega por esta campaña (su enlace de WhatsApp o su landing) recibe esta ruta en vez de la del evento.
          Copia la del evento como <strong>borrador</strong>, edítala y enciéndela. Los cambios se ven en el siguiente mensaje.
        </p>
        <label class="interruptor ia">
          <input type="checkbox" role="switch" [checked]="rutaActiva() === true" [disabled]="rutaActiva() === null || guardandoRuta()"
                 (change)="cambiarRuta($event)" />
          <span>
            <strong>Ruta activa</strong>
            <small class="muted">{{ rutaActiva() ? 'Encendida: el bot usa esta ruta con la gente de la campaña.' :
              'Apagada: la gente de la campaña sigue la ruta del evento.' }}</small>
          </span>
        </label>
      } @else {
        <div class="cabecera">
          <h3 id="t-flujos">Flujos del evento</h3>
          <span class="acciones">
            <button type="button" class="primary" (click)="crearSugeridos()" [disabled]="creando()">
              {{ creando() ? 'Creando…' : '✨ Crear flujos sugeridos' }}
            </button>
            @if (borradores().length) {
              <button type="button" (click)="activarBorradores()" [disabled]="activando()">
                {{ activando() ? 'Activando…' : 'Activar todos los borradores (' + borradores().length + ')' }}
              </button>
            }
          </span>
        </div>
        <p class="muted ayuda">
          Cada flujo empieza en una respuesta de <strong>entrada</strong>: sale como opción cuando alguien elige este
          evento en WhatsApp. Los botones «Mostrar otra respuesta» llevan al siguiente paso. Los sugeridos se crean
          como <strong>borrador</strong> (apagados): revísalos, completa lo marcado y actívalos.
        </p>

        <label class="interruptor ia">
          <input type="checkbox" role="switch" [checked]="ia() === true" [disabled]="ia() === null || guardandoIa()"
                 (change)="cambiarIa($event)" />
          <span>
            <strong>Responder con IA cuando nada coincide</strong>
            <small class="muted">Solo con los datos del evento y sus respuestas activas; después ofrece los flujos. Si no
              sabe, pasa al equipo como siempre. {{ ia() ? 'Encendido.' : 'Apagado.' }}</small>
          </span>
        </label>
      }

      <div class="aviso" aria-live="polite">
        @if (aviso(); as a) {
          <div [class.error]="a.malo" [class.ok]="!a.malo">
            <p>{{ a.texto }}</p>
            @if (a.detalles.length) {
              <ul>@for (d of a.detalles; track d) { <li>{{ d }}</li> }</ul>
            }
          </div>
        }
      </div>

      @if (analisis().arboles.length === 0) {
        @if (campanaId()) {
          <p class="vacio">Esta campaña todavía no tiene ruta propia: copia la del evento o crea respuestas y marca una
            como «entrada».</p>
        } @else {
          <p class="vacio">Este evento todavía no tiene flujos: nada sale en su tarjeta. Crea los sugeridos o marca una
            respuesta como «entrada» al editarla.</p>
        }
      } @else {
        <ul class="arbol raiz" aria-label="Árbol de flujos">
          @for (n of analisis().arboles; track n.respuesta.id) {
            <ng-container *ngTemplateOutlet="nodo; context: { $implicit: n }" />
          }
        </ul>
      }

      @if (analisis().soloPorPalabras.length) {
        <div class="suelto">
          <span class="etiqueta">Solo por palabras</span>
          <small class="muted">Funcionan si la persona escribe sus palabras, pero no se llega a ellas tocando botones.</small>
          <p class="chips">
            @for (r of analisis().soloPorPalabras; track r.id) {
              <button type="button" class="chip" (click)="editar.emit(r)">{{ r.titulo }}</button>
            }
          </p>
        </div>
      }
      @if (analisis().sinSalida.length) {
        <div class="suelto">
          <span class="etiqueta">Sin salida</span>
          <small class="muted">Al leerlas, la persona no tiene ningún botón: la conversación se corta. Añade «✍️ Inscribirme»,
            «🙋 Hablar con alguien» o «🏠 Menú».</small>
          <p class="chips">
            @for (r of analisis().sinSalida; track r.id) {
              <button type="button" class="chip alerta" (click)="editar.emit(r)">{{ r.titulo }}</button>
            }
          </p>
        </div>
      }
      @if (analisis().rotos.length) {
        <div class="suelto">
          <span class="etiqueta">Botones rotos</span>
          <ul class="rotos">
            @for (b of analisis().rotos; track $index) {
              <li>«{{ b.boton.titulo }}» en <button type="button" class="enlace" (click)="editar.emit(b.desde)">{{ b.desde.titulo }}</button>
                {{ b.motivo === 'apagada' ? 'lleva a una respuesta apagada (el bot manda el menú)' : 'lleva a una respuesta que ya no existe' }}</li>
            }
          </ul>
        </div>
      }
    </div>

    <ng-template #nodo let-n>
      <li class="nodo">
        <div class="linea">
          @if (n.via) { <span class="via">↳ «{{ n.via }}»</span> }
          <button type="button" class="titulo" (click)="editar.emit(n.respuesta)">{{ n.respuesta.titulo }}</button>
          @if (n.respuesta.borrador) { <span class="badge borrador">Borrador</span> }
          @else if (!n.respuesta.activo) { <span class="badge apagada">Apagada</span> }
          @if (n.repetida) { <span class="muted">(vuelve arriba)</span> }
          @for (s of salidas(n.respuesta); track s) { <span class="salida">{{ s }}</span> }
        </div>
        @if (n.hijos.length) {
          <ul class="arbol">
            @for (h of n.hijos; track $index) {
              <ng-container *ngTemplateOutlet="nodo; context: { $implicit: h }" />
            }
          </ul>
        }
      </li>
    </ng-template>
  `,
  styles: `
    .flujos { display: flex; flex-direction: column; gap: var(--e-3); padding: var(--e-4); border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie-2, transparent); }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-2); }
    h3 { margin: 0; font-size: 1rem; }
    .acciones { display: inline-flex; flex-wrap: wrap; gap: var(--e-2); }
    .ayuda { margin: 0; font-size: 0.875rem; }
    .interruptor { display: flex; align-items: flex-start; gap: var(--e-2); font-size: 0.875rem; }
    .interruptor input { width: 1.1rem; height: 1.1rem; margin-top: 0.15rem; accent-color: var(--tinta); flex: none; }
    .interruptor span { display: flex; flex-direction: column; gap: 0.1rem; }
    .aviso { font-size: 0.875rem; }
    .aviso p, .aviso ul { margin: 0; }
    .aviso ul { padding-left: var(--e-5); }
    .aviso .ok { padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--ok-fondo); }
    .aviso .error { padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--mal-fondo); color: var(--peligro); }
    .vacio { margin: 0; font-size: 0.875rem; color: var(--texto-sec); }
    .arbol { list-style: none; margin: 0; padding-left: var(--e-5); border-left: 1px dashed var(--borde-fuerte, var(--borde)); display: flex; flex-direction: column; gap: var(--e-1); }
    .arbol.raiz { padding-left: 0; border-left: none; gap: var(--e-3); }
    .nodo { display: flex; flex-direction: column; gap: var(--e-1); min-width: 0; }
    .linea { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-1) var(--e-2); font-size: 0.875rem; }
    .via { color: var(--texto-sec); }
    button.titulo { border: none; background: none; padding: 0; font-weight: 600; color: var(--texto); text-align: left; cursor: pointer; }
    button.titulo:hover { text-decoration: underline; }
    .badge { padding: 0 0.45rem; border-radius: var(--r-full); font-size: 0.875rem; }
    .badge.borrador { background: var(--aviso-fondo); color: var(--ambar-texto, var(--texto)); }
    .badge.apagada { background: var(--c-100); color: var(--texto-sec); }
    .salida { padding: 0 0.45rem; border-radius: var(--r-full); border: 1px solid var(--borde); font-size: 0.875rem; color: var(--texto-sec); }
    .suelto { display: flex; flex-direction: column; gap: var(--e-1); }
    .suelto small { font-size: 0.875rem; }
    .chips { display: flex; flex-wrap: wrap; gap: var(--e-1); margin: 0; }
    .chip { padding: 0.1rem 0.55rem; border-radius: var(--r-full); border: none; background: var(--c-100); font-size: 0.875rem; font-weight: 400; }
    .chip.alerta { background: var(--mal-fondo); color: var(--peligro); }
    .rotos { margin: 0; padding-left: var(--e-5); font-size: 0.875rem; }
    button.enlace { border: none; background: none; padding: 0; color: var(--texto-sec); text-decoration: underline; font-weight: 400; }
    @media (max-width: 40rem) { .flujos { padding: var(--e-3); } .acciones { width: 100%; } .acciones button { flex: 1 1 auto; } }
  `,
})
export class FlujosEvento {
  private readonly api = inject(RespuestasBotApi);

  readonly eventoId = input.required<string>();
  /** La ruta de una campaña en vez de los flujos del evento. */
  readonly campanaId = input<string | null>(null);
  /** Las del evento: activas, apagadas y borradores. */
  readonly respuestas = input<RespuestaBot[]>([]);
  /** Las generales: los botones del evento también pueden llevar a ellas. */
  readonly generales = input<RespuestaBot[]>([]);
  /** Algo cambió en el servidor: quien lo usa recarga la lista del evento. */
  readonly cambio = output<void>();
  readonly editar = output<RespuestaBot>();

  protected readonly salidas = salidas;
  protected readonly analisis = computed(() => analizarFlujos(this.respuestas(), this.generales()));
  protected readonly borradores = computed(() => this.respuestas().filter((r) => r.borrador));
  /** `null`: todavía no se sabe (cargando o error). */
  protected readonly ia = signal<boolean | null>(null);
  protected readonly guardandoIa = signal(false);
  protected readonly creando = signal(false);
  protected readonly activando = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);
  /** `null`: todavía no se sabe. */
  protected readonly rutaActiva = signal<boolean | null>(null);
  protected readonly guardandoRuta = signal(false);
  protected readonly copiando = signal(false);
  private readonly campanas = inject(CampanasApi);

  constructor() {
    effect(() => {
      const id = this.eventoId();
      const campana = this.campanaId();
      this.aviso.set(null);
      if (campana) void this.cargarRuta(campana);
      else void this.cargarIa(id);
    });
  }

  protected async copiarDelEvento(): Promise<void> {
    const id = this.campanaId();
    if (!id || this.copiando()) return;
    this.copiando.set(true);
    try {
      await this.campanas.copiarRutaDelEvento(id);
      this.aviso.set({
        texto: 'Listo: las respuestas del evento se copiaron a la campaña como borrador. Edítalas, actívalas y enciende la ruta.',
        malo: false,
        detalles: [],
      });
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo copiar la ruta del evento.'), malo: true, detalles: [] });
    } finally {
      this.copiando.set(false);
    }
  }

  protected async cambiarRuta(e: Event): Promise<void> {
    const id = this.campanaId();
    const interruptor = e.target as HTMLInputElement;
    const activa = interruptor.checked;
    if (!id) return;
    this.guardandoRuta.set(true);
    try {
      await this.campanas.cambiarRuta(id, activa);
      this.rutaActiva.set(activa);
      this.aviso.set({
        texto: activa ? 'Ruta encendida: la gente de la campaña ya la recibe.' : 'Ruta apagada: la gente de la campaña sigue la del evento.',
        malo: false,
        detalles: [],
      });
    } catch (error) {
      interruptor.checked = !activa;
      const sinEntrada = error instanceof HttpErrorResponse && error.status === 409;
      this.aviso.set({
        texto: sinEntrada
          ? 'Para encenderla, la ruta necesita al menos una respuesta activa marcada como «entrada».'
          : errorLegible(error, 'No se pudo cambiar la ruta.'),
        malo: true,
        detalles: [],
      });
    } finally {
      this.guardandoRuta.set(false);
    }
  }

  private async cargarRuta(campanaId: string): Promise<void> {
    this.rutaActiva.set(null);
    try {
      const c = await this.campanas.campana(campanaId);
      if (campanaId === this.campanaId()) this.rutaActiva.set(c.rutaActiva);
    } catch {
      this.rutaActiva.set(null);
    }
  }

  protected async crearSugeridos(): Promise<void> {
    if (this.creando()) return;
    this.creando.set(true);
    this.aviso.set(null);
    try {
      const r = await this.api.flujosSugeridos(this.eventoId());
      const entradas = r.creadas.filter((c) => c.inicio).length;
      const texto = r.creadas.length
        ? `Listo: ${entradas} flujos (${r.creadas.length} respuestas) creados como borrador con ` +
          (r.origen === 'IA' ? 'textos de la IA' : 'plantillas (la IA no estaba disponible)') +
          '. Revísalos, completa lo marcado y actívalos.'
        : 'No se creó nada nuevo.';
      this.aviso.set({ texto, malo: false, detalles: r.omitidos });
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudieron crear los flujos sugeridos.'), malo: true, detalles: [] });
    } finally {
      this.creando.set(false);
    }
  }

  protected async activarBorradores(): Promise<void> {
    if (this.activando()) return;
    this.activando.set(true);
    try {
      const r = await this.api.activarBorradores(this.eventoId());
      const texto = r.activadas.length
        ? `${r.activadas.length} activadas: el bot ya las usa.`
        : 'Ninguna se pudo activar todavía.';
      this.aviso.set({
        texto: r.pendientes.length ? `${texto} Faltan datos en ${r.pendientes.length}:` : texto,
        malo: r.activadas.length === 0 && r.pendientes.length > 0,
        detalles: r.pendientes.map((p) => `«${p.titulo}»: ${p.motivo}`),
      });
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudieron activar los borradores.'), malo: true, detalles: [] });
    } finally {
      this.activando.set(false);
    }
  }

  protected async cambiarIa(e: Event): Promise<void> {
    const interruptor = e.target as HTMLInputElement;
    const activo = interruptor.checked;
    this.guardandoIa.set(true);
    try {
      this.ia.set(await this.api.cambiarRespuestaIa(this.eventoId(), activo));
      this.aviso.set({
        texto: activo
          ? 'Respuesta con IA encendida: si nada coincide, el bot intenta responder con los datos del evento.'
          : 'Respuesta con IA apagada: si nada coincide, pasa al equipo como siempre.',
        malo: false,
        detalles: [],
      });
    } catch (error) {
      interruptor.checked = !activo;
      this.aviso.set({ texto: errorLegible(error, 'No se pudo cambiar.'), malo: true, detalles: [] });
    } finally {
      this.guardandoIa.set(false);
    }
  }

  private async cargarIa(eventoId: string): Promise<void> {
    this.ia.set(null);
    try {
      const activo = await this.api.respuestaIa(eventoId);
      if (eventoId === this.eventoId()) this.ia.set(activo);
    } catch {
      this.ia.set(null);
    }
  }
}
