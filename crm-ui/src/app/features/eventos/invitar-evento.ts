import { Component, OnDestroy, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Invitaciones, InvitacionesApi, ResumenInvitaciones } from '../../core/eventos/invitaciones-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { Dialogo } from '../../shared/ui/dialogo';
import { EstadoVacio } from '../../shared/ui/estado-vacio';

/** Cada cuánto se vuelve a preguntar mientras quedan invitaciones por salir. */
export const INTERVALO_CONSULTA_MS = 5000;

export interface TramoMensaje {
  texto: string;
  negrita: boolean;
}

/**
 * Parte el texto de WhatsApp en tramos: lo que va entre `*asteriscos*` en una sola línea es negrita. Se devuelve como
 * datos (no como HTML) para que el texto del mensaje nunca se interprete como marcado. Los saltos de línea los respeta
 * el CSS con `white-space: pre-wrap`.
 */
export function tramosWhatsApp(texto: string): TramoMensaje[] {
  const tramos: TramoMensaje[] = [];
  const re = /\*([^*\n]+)\*/g;
  let desde = 0;
  for (let m = re.exec(texto); m; m = re.exec(texto)) {
    if (m.index > desde) tramos.push({ texto: texto.slice(desde, m.index), negrita: false });
    tramos.push({ texto: m[1], negrita: true });
    desde = m.index + m[0].length;
  }
  if (desde < texto.length) tramos.push({ texto: texto.slice(desde), negrita: false });
  return tramos;
}

/**
 * `/eventos/:id/invitar`: la pestaña «Invitar» del evento (spec 034).
 *
 * Una sola tarjeta de una columna. Lista para enviar: cuántas personas pueden recibir la invitación, por qué número,
 * el mensaje tal como llegará y un botón que pide confirmar. Sin campaña activa el botón queda apagado y dice por qué.
 * Con nadie que califique, un estado vacío. Después de enviar (o si ya hay envíos) la misma tarjeta pasa a cuatro
 * cifras y, mientras queden pendientes, se actualiza sola cada 5 s; deja de preguntar al salir de la vista.
 */
@Component({
  selector: 'app-invitar-evento',
  imports: [RouterLink, Dialogo, EstadoVacio],
  template: `
    <header class="page-head">
      <a class="volver" [routerLink]="['/eventos', eventoId]" aria-label="Volver al evento">‹</a>
      <h1>Invitar</h1>
    </header>
    <nav class="pestanas" aria-label="Secciones del evento">
      <a [routerLink]="['/eventos', eventoId]">Evento</a>
      <a [routerLink]="['/eventos', eventoId, 'campanas']">Campañas</a>
      <a [routerLink]="['/eventos', eventoId, 'tablero']">Tablero</a>
      <a class="activa" aria-current="page">Invitar</a>
    </nav>

    @if (cargando()) {
      <p class="card estado" id="invitar-cargando" role="status">Cargando…</p>
    } @else if (errorCarga(); as e) {
      <div class="card estado" id="invitar-error" role="alert">
        <p>{{ e }}</p>
        <button type="button" id="invitar-reintentar" (click)="cargar()">Reintentar</button>
      </div>
    } @else if (datos(); as d) {
      <section class="card tarjeta" aria-label="Invitación del evento">
        @if (conResultado()) {
          <h2 class="etiqueta">Resultado</h2>
          <dl class="cifras" id="invitar-resultado">
            <div><dt>Enviadas</dt><dd>{{ d.resumen.enviadas }}</dd></div>
            <div><dt>Ya conversaban</dt><dd>{{ d.resumen.yaConversaban }}</dd></div>
            <div><dt>Fuera</dt><dd>{{ d.resumen.fuera }}</dd></div>
            <div><dt>Dijeron sí</dt><dd>{{ d.resumen.dijeronSi }}</dd></div>
          </dl>
          @if (d.resumen.pendientes > 0) {
            <p class="pendientes" id="invitar-pendientes" role="status">Enviando… {{ d.resumen.pendientes }} pendientes</p>
          } @else if (d.puedeInvitar && d.publico > 0) {
            <button type="button" class="primary" id="invitar-nuevas" (click)="confirmando.set(true)" [disabled]="ocupado()">
              Invitar a {{ d.publico === 1 ? 'la persona nueva' : 'las ' + d.publico + ' nuevas' }}
            </button>
          }
        } @else if (!d.puedeInvitar) {
          <p class="razon" id="invitar-razon">{{ d.razon ?? 'Este evento no se puede invitar por ahora.' }}</p>
          <button type="button" class="primary" id="invitar-enviar" disabled>Enviar invitación</button>
        } @else if (d.publico === 0) {
          <app-estado-vacio id="invitar-vacio" titulo="Nadie puede recibirla todavía"
            texto="Solo se invita a quien ya escribió a este número y no se dio de baja." />
        } @else {
          <div class="publico">
            <span class="cifra" id="invitar-publico">{{ d.publico }}</span>
            <span class="que">{{ d.publico === 1 ? 'persona puede recibirla' : 'personas pueden recibirla' }}</span>
            @if (d.numero) { <span class="numero">por el {{ d.numero }}</span> }
          </div>
          <div class="chat" aria-label="Así se verá el mensaje">
            <p class="burbuja" id="invitar-previa">@for (t of tramos(); track $index) {@if (t.negrita) {<strong>{{ t.texto }}</strong>} @else {{{ t.texto }}}}</p>
            <div class="botones-wa" aria-hidden="true">
              <span>Sí, inscribirme</span>
              <span>Ahora no</span>
            </div>
          </div>
          @if (errorEnvio(); as e) { <p class="error" role="alert">{{ e }}</p> }
          <button type="button" class="primary" id="invitar-enviar" (click)="confirmando.set(true)" [disabled]="ocupado()">
            Enviar invitación
          </button>
        }
      </section>
    }

    @if (confirmando()) {
      <app-dialogo titulo="¿Enviar la invitación?" (cerrar)="cancelar()">
        <p>Le escribiremos por WhatsApp a {{ datos()?.publico }} {{ datos()?.publico === 1 ? 'persona' : 'personas' }}. No se repite a quien ya la recibió.</p>
        <div class="botones">
          <button type="button" (click)="cancelar()">Cancelar</button>
          <button type="button" class="primary" id="invitar-confirmar" data-foco (click)="enviar()" [disabled]="ocupado()">
            {{ ocupado() ? 'Enviando…' : 'Enviar' }}
          </button>
        </div>
      </app-dialogo>
    }
  `,
  styles: `
    :host { display: block; max-width: 32rem; }
    .page-head { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); }
    .page-head h1 { margin: 0; }
    .volver { display: inline-grid; place-items: center; width: 2.75rem; height: 2.75rem; color: var(--texto-sec);
              text-decoration: none; font-size: 1.5rem; line-height: 1; }
    .pestanas { display: flex; gap: var(--e-1); margin-bottom: var(--e-4); border-bottom: 1px solid var(--borde); overflow-x: auto; }
    .pestanas a { display: inline-flex; align-items: center; min-height: 2.75rem; padding: var(--e-2) var(--e-3); color: var(--texto-sec);
                  text-decoration: none; border-bottom: 2px solid transparent; white-space: nowrap; }
    .pestanas a.activa { color: var(--texto); border-bottom-color: var(--tinta); font-weight: 600; }

    .card.estado { padding: var(--e-5); text-align: center; color: var(--texto-sec); display: grid; justify-items: center; gap: var(--e-3); }
    .card.estado p { margin: 0; }
    .tarjeta { padding: var(--e-5); display: flex; flex-direction: column; gap: var(--e-4); animation: entra 200ms var(--ease-out) both; }
    .etiqueta { margin: 0; font-size: var(--fs-sm); font-weight: 600; color: var(--texto-sec); }

    .publico { display: flex; flex-direction: column; align-items: center; text-align: center; gap: 0.15rem; }
    .cifra { font-size: clamp(3rem, 2rem + 6vw, 4.5rem); font-weight: 700; line-height: 1; font-variant-numeric: tabular-nums; }
    .que { font-size: var(--fs-base); }
    .numero { font-size: var(--fs-sm); color: var(--texto-sec); overflow-wrap: anywhere; }

    .chat { display: flex; flex-direction: column; gap: var(--e-1); padding: var(--e-3); border-radius: var(--r-md); background: var(--superficie-2); }
    .burbuja { margin: 0; padding: var(--e-3); background: var(--superficie); border: 1px solid var(--borde);
               border-radius: var(--r-md) var(--r-md) var(--r-md) var(--r-sm); white-space: pre-wrap; overflow-wrap: anywhere;
               font-size: var(--fs-sm); }
    .botones-wa { display: grid; gap: var(--e-1); }
    .botones-wa span { text-align: center; padding: var(--e-2); background: var(--superficie); border: 1px solid var(--borde);
                       border-radius: var(--r-md); color: var(--acento-texto); font-size: var(--fs-sm); font-weight: 600; }

    .razon { margin: 0; color: var(--texto-sec); }
    .error { margin: 0; color: var(--peligro); font-size: var(--fs-sm); }
    button.primary { min-height: 2.75rem; width: 100%; transition: transform 160ms ease-out; }
    button.primary:active:not(:disabled) { transform: scale(0.97); }

    .cifras { margin: 0; display: grid; grid-template-columns: repeat(2, 1fr); gap: var(--e-3); }
    .cifras div { display: flex; flex-direction: column-reverse; align-items: center; text-align: center; gap: 0.15rem;
                  padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); }
    .cifras dd { margin: 0; font-size: var(--fs-2xl); font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; }
    .cifras dt { font-size: var(--fs-sm); color: var(--texto-sec); }
    .pendientes { margin: 0; text-align: center; font-size: var(--fs-sm); color: var(--texto-sec); }

    .botones { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: var(--e-2); }
    p { margin: 0; }

    @keyframes entra { from { opacity: 0; transform: scale(0.96); } to { opacity: 1; transform: scale(1); } }
    @media (hover: hover) and (pointer: fine) { .pestanas a:not(.activa):hover { color: var(--texto); } }
    @media (prefers-reduced-motion: reduce) {
      .tarjeta { animation-name: entra-opacidad; }
      button.primary { transition: none; }
      button.primary:active:not(:disabled) { transform: none; }
      @keyframes entra-opacidad { from { opacity: 0; } to { opacity: 1; } }
    }
  `,
})
export class InvitarEvento implements OnDestroy {
  private readonly api = inject(InvitacionesApi);
  private readonly ruta = inject(ActivatedRoute);

  protected readonly eventoId = this.ruta.snapshot.paramMap.get('id') ?? '';

  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly errorEnvio = signal<string | null>(null);
  protected readonly datos = signal<Invitaciones | null>(null);
  protected readonly confirmando = signal(false);
  protected readonly ocupado = signal(false);

  protected readonly tramos = computed(() => tramosWhatsApp(this.datos()?.previa ?? ''));
  /** Ya salió algo (o está saliendo): la tarjeta enseña el resultado en vez de la invitación. */
  protected readonly conResultado = computed(() => {
    const r = this.datos()?.resumen;
    return !!r && r.enviadas + r.yaConversaban + r.fuera + r.dijeronSi + r.pendientes > 0;
  });

  private temporizador: ReturnType<typeof setTimeout> | null = null;
  private destruido = false;

  constructor() {
    void this.cargar();
  }

  ngOnDestroy(): void {
    this.destruido = true;
    this.detenerConsulta();
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      this.datos.set(await this.api.consultar(this.eventoId));
      this.programarConsulta();
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudo cargar la invitación.'));
    } finally {
      this.cargando.set(false);
    }
  }

  protected cancelar(): void {
    if (!this.ocupado()) this.confirmando.set(false);
  }

  protected async enviar(): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.errorEnvio.set(null);
    try {
      const resumen = await this.api.enviar(this.eventoId);
      this.fijarResumen(resumen);
      this.confirmando.set(false);
      this.programarConsulta();
    } catch (e) {
      this.confirmando.set(false);
      this.errorEnvio.set(errorLegible(e, 'No se pudo enviar la invitación.'));
    } finally {
      this.ocupado.set(false);
    }
  }

  private fijarResumen(resumen: ResumenInvitaciones): void {
    this.datos.update((d) => (d ? { ...d, resumen } : d));
  }

  private detenerConsulta(): void {
    if (this.temporizador) clearTimeout(this.temporizador);
    this.temporizador = null;
  }

  /** Mientras queden pendientes, vuelve a preguntar cada 5 s; con 0 o al salir de la vista, para. */
  private programarConsulta(): void {
    this.detenerConsulta();
    if (this.destruido || (this.datos()?.resumen.pendientes ?? 0) <= 0) return;
    this.temporizador = setTimeout(async () => {
      this.temporizador = null;
      try {
        const d = await this.api.consultar(this.eventoId);
        if (this.destruido) return;
        this.datos.set(d);
      } catch {
        // Un fallo suelto no corta el seguimiento: se reintenta en el siguiente turno.
      }
      this.programarConsulta();
    }, INTERVALO_CONSULTA_MS);
  }
}
