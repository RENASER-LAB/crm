import { Component, computed, inject, resource } from '@angular/core';
import { AgenteApi } from '../../core/agente/agente-api';
import { EstadoAgente as Estado } from '../../core/agente/agente-modelos';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';

interface Punto { clave: string; texto: string; tono: TonoEtiqueta }

/** Cuántos pedidos caben en la cola antes de decir «saturado» si el CRM no informa el máximo (plan 041, A-04). */
const COLA_MAX = 3;

export function puntosDe(e: Estado): Punto[] {
  const p: Punto[] = [];
  if (!e.listo) return [{ clave: 'servicio', texto: 'Servicio de modelos sin respuesta', tono: 'mal' }];
  p.push(e.sesionChatgpt
    ? { clave: 'sesion', texto: 'Suscripción de ChatGPT conectada', tono: 'ok' }
    : { clave: 'sesion', texto: 'Suscripción de ChatGPT sin conectar', tono: 'mal' });
  if (e.pausaLimiteHasta) p.push({ clave: 'limite', texto: 'Cupo del plan agotado: en pausa', tono: 'aviso' });
  if (e.cola >= (e.colaMax ?? COLA_MAX)) p.push({ clave: 'saturado', texto: 'Saturado: hay cola', tono: 'aviso' });
  p.push(e.respaldoClave
    ? { clave: 'respaldo', texto: 'Respaldo con clave disponible', tono: 'neutro' }
    : { clave: 'respaldo', texto: 'Sin respaldo con clave', tono: 'neutro' });
  return p;
}

/** Estado del modelo del agente (spec 041, R18), solo lectura: lo que el CRM lee del servicio de modelos y de las mediciones del bot. */
@Component({
  selector: 'app-estado-agente',
  imports: [Etiqueta],
  template: `
    <div class="estado" aria-labelledby="t-estado-agente">
      <div class="fila"><strong id="t-estado-agente">Modelo del agente</strong>
        <button type="button" class="enlace" (click)="estado.reload()" [disabled]="estado.isLoading()">Actualizar</button></div>
      @if (estado.error() && !estado.hasValue()) {
        <p class="fila" role="alert">No se pudo ver el estado del modelo. <button type="button" class="enlace" (click)="estado.reload()">Reintentar</button></p>
      } @else if (!estado.hasValue()) {
        <p class="muted" role="status">Mirando el modelo…</p>
      } @else {
        <p class="fila" role="status">
          @for (p of puntos(); track p.clave) { <app-etiqueta [texto]="p.texto" [tono]="p.tono" /> }
        </p>
        @if (estado.value().mediciones; as m) {
          <p class="muted medidas">Tarda {{ seg(m.p50Ms) }} s lo normal y {{ seg(m.p95Ms) }} s en los casos lentos ·
            {{ m.pctRespaldo }} % fue a respaldo · {{ m.pctSaturado }} % encontró saturación</p>
        }
      }
    </div>
  `,
  styles: `
    :host { display: block; }
    .estado { display: grid; gap: var(--e-2); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-sm); }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; margin: 0; }
    .medidas { margin: 0; font-size: var(--fs-sm); }
  `,
})
export class EstadoAgente {
  private readonly api = inject(AgenteApi);
  protected readonly estado = resource({ loader: () => this.api.estado() });
  protected readonly puntos = computed(() => (this.estado.hasValue() ? puntosDe(this.estado.value()) : []));
  protected seg(ms: number): string {
    return (ms / 1000).toFixed(1);
  }
}
