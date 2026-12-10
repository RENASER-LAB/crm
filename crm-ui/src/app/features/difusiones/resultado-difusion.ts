import { Component, OnDestroy, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { DetalleDifusion, DifusionesApi, errorDeDifusion, sigueEnCurso } from '../../core/difusiones/difusiones-api';
import { formatoFechaHora } from '../../shared/fechas';

/** Cada cuánto se vuelve a preguntar mientras queden mensajes en espera o por salir. */
export const INTERVALO_RESULTADO_MS = 10000;

const ESTADOS: Record<string, string> = { PENDIENTE: 'Pendiente', EN_CURSO: 'En curso', ENVIANDO: 'Enviando', TERMINADA: 'Terminada', CANCELADA: 'Cancelada' };

/** «sin_permiso» → «Sin permiso». Lo que el CRM mande y no conozcamos se lee igual de bien. */
export function motivoLegible(codigo: string): string {
  const t = codigo.replaceAll('_', ' ').trim();
  return t ? t.charAt(0).toUpperCase() + t.slice(1) : 'Otro motivo';
}

/**
 * `/difusiones/:id`: cuatro cifras (enviados, no enviados, en espera, respondieron) y, debajo, por qué no salieron
 * algunos. Mientras haya mensajes en espera se actualiza sola cada 10 s; deja de preguntar al salir de la pantalla.
 */
@Component({
  selector: 'app-resultado-difusion',
  imports: [RouterLink],
  template: `
    <header class="page-head">
      <a class="volver" routerLink="/difusiones" aria-label="Volver a difusiones">‹</a>
      <h1>Resultado de la difusión</h1>
    </header>

    @if (cargando()) {
      <p class="card estado" id="difusion-cargando" role="status">Cargando…</p>
    } @else if (errorCarga(); as e) {
      <div class="card estado" id="difusion-error" role="alert">
        <p>{{ e }}</p>
        <button type="button" id="difusion-reintentar" (click)="cargar()">Reintentar</button>
      </div>
    } @else if (datos(); as d) {
      <section class="card tarjeta" aria-label="Resultado de la difusión">
        <div class="cabeza">
          <p><strong>{{ d.plantilla }}</strong></p>
          <p class="muted peque">{{ fecha(d.creadoEn) }} · para {{ d.publico }} {{ d.publico === 1 ? 'persona' : 'personas' }}</p>
          <p class="estado-texto" id="difusion-estado" role="status">{{ estado() }}@if (enCurso()) { · se actualiza sola }</p>
        </div>
        <dl class="cifras" id="difusion-cifras">
          <div><dt>Enviados</dt><dd>{{ d.enviados }}</dd></div>
          <div><dt>No enviados</dt><dd>{{ d.noEnviados }}</dd></div>
          <div><dt>En espera</dt><dd>{{ d.enEspera }}</dd></div>
          <div><dt>Respondieron</dt><dd>{{ d.respondieron ?? '—' }}</dd></div>
        </dl>
        @if (motivos().length) {
          <div id="difusion-motivos">
            <h2 class="etiqueta">Por qué no salieron</h2>
            <ul class="motivos">
              @for (m of motivos(); track m.codigo) { <li><span>{{ m.texto }}</span><strong>{{ m.cantidad }}</strong></li> }
            </ul>
          </div>
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; max-width: 36rem; }
    .page-head h1 { margin: 0; }
    .volver { display: inline-grid; place-items: center; width: 2.75rem; height: 2.75rem; color: var(--texto-sec); text-decoration: none; font-size: 1.5rem; line-height: 1; }
    p { margin: 0; }
    .peque { font-size: var(--fs-sm); }
    .card.estado { padding: var(--e-5); text-align: center; color: var(--texto-sec); display: grid; justify-items: center; gap: var(--e-3); }
    .tarjeta { padding: var(--e-5); display: flex; flex-direction: column; gap: var(--e-4); animation: entra 200ms var(--ease-out) both; }
    .cabeza { display: grid; gap: 0.15rem; }
    .estado-texto { font-size: var(--fs-sm); color: var(--texto-sec); }
    .etiqueta { margin: 0 0 var(--e-2); font-size: var(--fs-sm); font-weight: 600; color: var(--texto-sec); }
    .cifras { margin: 0; display: grid; grid-template-columns: repeat(2, 1fr); gap: var(--e-3); }
    .cifras div { display: flex; flex-direction: column-reverse; align-items: center; text-align: center; gap: 0.15rem; padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); }
    .cifras dd { margin: 0; font-size: var(--fs-2xl); font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; }
    .cifras dt { font-size: var(--fs-sm); color: var(--texto-sec); }
    .motivos { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-1); }
    .motivos li { display: flex; justify-content: space-between; gap: var(--e-3); padding: var(--e-2) 0; border-bottom: 1px solid var(--borde); }
    button { min-height: 2.75rem; }
    @keyframes entra { from { opacity: 0; transform: scale(0.96); } to { opacity: 1; transform: scale(1); } }
    @media (prefers-reduced-motion: reduce) {
      .tarjeta { animation-name: entra-opacidad; }
      @keyframes entra-opacidad { from { opacity: 0; } to { opacity: 1; } }
    }
  `,
})
export class ResultadoDifusion implements OnDestroy {
  private readonly api = inject(DifusionesApi);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';

  protected readonly fecha = formatoFechaHora;
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly datos = signal<DetalleDifusion | null>(null);

  protected readonly estado = computed(() => ESTADOS[this.datos()?.estado ?? ''] ?? this.datos()?.estado ?? '');
  protected readonly enCurso = computed(() => {
    const d = this.datos();
    return !!d && sigueEnCurso(d);
  });
  protected readonly motivos = computed(() =>
    Object.entries(this.datos()?.motivos ?? {})
      .filter(([, n]) => n > 0)
      .map(([codigo, cantidad]) => ({ codigo, texto: motivoLegible(codigo), cantidad }))
      .sort((a, b) => b.cantidad - a.cantidad),
  );

  private temporizador: ReturnType<typeof setTimeout> | null = null;
  private destruido = false;

  constructor() {
    void this.cargar();
  }

  ngOnDestroy(): void {
    this.destruido = true;
    this.detener();
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      this.datos.set(await this.api.consultar(this.id));
      this.programar();
    } catch (e) {
      this.errorCarga.set(errorDeDifusion(e, 'No se pudo cargar la difusión.'));
    } finally {
      this.cargando.set(false);
    }
  }

  private detener(): void {
    if (this.temporizador) clearTimeout(this.temporizador);
    this.temporizador = null;
  }

  private programar(): void {
    this.detener();
    if (this.destruido || !this.enCurso()) return;
    this.temporizador = setTimeout(async () => {
      this.temporizador = null;
      try {
        const d = await this.api.consultar(this.id);
        if (this.destruido) return;
        this.datos.set(d);
      } catch {
        // Un fallo suelto no corta el seguimiento: se reintenta en el siguiente turno.
      }
      this.programar();
    }, INTERVALO_RESULTADO_MS);
  }
}
