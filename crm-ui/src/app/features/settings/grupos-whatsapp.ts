import { Component, computed, inject, signal } from '@angular/core';
import { GrupoWhatsapp, GruposApi, leerErrorGrupo, resumen, usoEnLlano } from '../../core/grupos/grupos-api';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { AdministradorasGrupo } from '../grupos/administradoras-grupo';
import { GrupoForm } from './grupo-form';

/**
 * «Grupos de WhatsApp» en Ajustes (spec 013): un grupo por zona más el de quienes viven fuera del Perú. El bot
 * le manda a cada persona el de su ciudad; si la ciudad no tiene grupo, el de la campaña o el evento, y si
 * tampoco, el general. Para abrir una zona nueva (Tacna) basta «Agregar un grupo»: no hay que pedir nada a
 * un desarrollador.
 *
 * Mismo patrón que «Lo que el bot sabe en general»: formulario en línea, confirmación dentro de la tarjeta, sin
 * `confirm()` del navegador. «Quitar» borra lo que nadie usa y apaga lo que una campaña o un evento tiene.
 */
@Component({
  selector: 'app-grupos-whatsapp',
  imports: [EstadoVacio, Etiqueta, GrupoForm, AdministradorasGrupo],
  template: `
    <div class="card bloque">
      <p class="muted ayuda">
        El bot le manda a cada persona el grupo de su ciudad. Si su ciudad no tiene grupo, le manda el de la campaña o
        el evento; si tampoco, el general. Para una zona nueva, agrega su grupo aquí.
      </p>

      <div class="avisos" aria-live="polite">
        @if (aviso(); as a) { <p class="aviso ok" role="status">{{ a }}</p> }
      </div>

      @if (cargando() && !lista().length) {
        <p class="muted">Cargando los grupos…</p>
      } @else if (errorCarga()) {
        <div class="fila-error" role="status">
          <p>No pudimos cargar los grupos.</p>
          <button type="button" (click)="cargar()">Reintentar</button>
        </div>
      } @else {
        @if (editando() === 'nuevo') {
          <app-grupo-form (guardado)="guardado($event)" (cancelado)="editando.set(null)" />
        } @else if (editando() === null) {
          <button type="button" class="agregar" (click)="editando.set('nuevo')">Agregar un grupo</button>
        }

        <ul class="lista">
          @for (g of lista(); track g.id) {
            <li class="grupo" [attr.data-grupo]="g.id" [class.apagado]="!g.activo">
              @if (editando() === g.id) {
                <app-grupo-form [grupo]="g" (guardado)="guardado($event)" (cancelado)="editando.set(null)" />
              } @else {
                <div class="cabeza">
                  <b class="nombre" [attr.title]="g.nombre">{{ g.nombre }}</b>
                  <app-etiqueta [texto]="g.activo ? 'Activo' : 'Apagado'" [tono]="g.activo ? 'ok' : 'neutro'" />
                </div>
                <p class="detalle">{{ resumen(g) }}</p>
                <p class="detalle muted"><span class="enlace-texto" [attr.title]="g.enlace">{{ g.enlace }}</span> · {{ uso(g) }}</p>
                @if (confirmando() === g.id) {
                  <div class="confirmar" role="group" aria-label="Confirmar">
                    <p>{{ g.enUso.campanas + g.enUso.eventos > 0
                      ? 'Este grupo lo usan campañas o eventos: se apaga, no se borra. El bot deja de mandarlo en un minuto.'
                      : '¿Borrar este grupo? Nadie lo usa; no se puede deshacer.' }}</p>
                    <div class="acciones">
                      <button type="button" (click)="confirmando.set(null)" [disabled]="quitando() === g.id">No</button>
                      <button type="button" class="primary" (click)="quitar(g)" [disabled]="quitando() === g.id">
                        {{ quitando() === g.id ? 'Quitando…' : g.enUso.campanas + g.enUso.eventos > 0 ? 'Sí, apagar' : 'Sí, borrar' }}
                      </button>
                    </div>
                  </div>
                } @else {
                  <div class="acciones">
                    <button type="button" (click)="editando.set(g.id)" [disabled]="ocupado()">Cambiar</button>
                    <button type="button" class="administradoras" (click)="administradoras.set(administradoras() === g.id ? null : g.id)"
                            [attr.aria-expanded]="administradoras() === g.id">Administradoras</button>
                    @if (g.activo) {
                      <button type="button" (click)="confirmando.set(g.id)" [disabled]="ocupado()">Quitar</button>
                    } @else {
                      <button type="button" (click)="encender(g)" [disabled]="ocupado()">
                        {{ encendiendo() === g.id ? 'Encendiendo…' : 'Encender' }}</button>
                      <button type="button" (click)="confirmando.set(g.id)" [disabled]="ocupado()">Quitar</button>
                    }
                  </div>
                }
                @if (administradoras() === g.id) { <app-administradoras-grupo [grupoId]="g.id" /> }
              }
            </li>
          } @empty {
            @if (editando() === null) {
              <li class="sin-grupos">
                <app-estado-vacio titulo="Todavía no hay grupos"
                                  texto="Agrega el de Arequipa, el de Cusco y el de quienes viven fuera del Perú. Cada campaña elige el suyo." />
              </li>
            }
          }
        </ul>
      }
    </div>
  `,
  styles: `
    :host { display: block; }
    .bloque { padding: var(--e-4); display: grid; gap: var(--e-3); }
    .ayuda { margin: 0; font-size: var(--fs-sm); max-width: 65ch; }
    .avisos:empty { display: none; }
    .aviso { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); font-size: var(--fs-sm); }
    .aviso.ok { background: var(--ok-fondo); color: var(--ok-texto); }
    .fila-error { display: flex; align-items: center; justify-content: space-between; gap: var(--e-3); }
    .fila-error p { margin: 0; color: var(--texto-sec); }
    .agregar { justify-self: start; }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; }
    .grupo { display: grid; gap: var(--e-2); padding: var(--e-3) 0; border-top: 1px solid var(--borde); min-width: 0; }
    .grupo:first-child { border-top: 0; }
    .grupo.apagado { color: var(--texto-sec); }
    .cabeza { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; min-width: 0; }
    .nombre { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .detalle { margin: 0; font-size: var(--fs-sm); overflow-wrap: anywhere; }
    .enlace-texto { overflow-wrap: anywhere; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .sin-grupos { list-style: none; }
    .confirmar {
      display: grid; gap: var(--e-3); padding: var(--e-3); border-radius: var(--r-md);
      background: var(--superficie-2); border: 1px solid var(--borde);
      transition: opacity var(--dur-media, 200ms) var(--ease-out, cubic-bezier(0.23, 1, 0.32, 1)),
        transform var(--dur-media, 200ms) var(--ease-out, cubic-bezier(0.23, 1, 0.32, 1));
      @starting-style { opacity: 0; transform: scale(0.97); }
    }
    @media (prefers-reduced-motion: reduce) { .confirmar { @starting-style { transform: none; } } }
    .confirmar p { margin: 0; font-weight: 550; }
  `,
})
export class GruposWhatsapp {
  private readonly api = inject(GruposApi);

  protected readonly resumen = resumen;
  protected readonly lista = signal<GrupoWhatsapp[]>([]);
  protected readonly cargando = signal(false);
  protected readonly errorCarga = signal(false);
  protected readonly aviso = signal<string | null>(null);
  /** `'nuevo'`, el id del que se cambia, o `null`. */
  protected readonly editando = signal<string | null>(null);
  protected readonly confirmando = signal<string | null>(null);
  /** El grupo cuya ficha de administradoras está abierta (spec 044). */
  protected readonly administradoras = signal<string | null>(null);
  protected readonly quitando = signal<string | null>(null);
  protected readonly encendiendo = signal<string | null>(null);
  protected readonly ocupado = computed(
    () => this.quitando() !== null || this.encendiendo() !== null || this.editando() !== null,
  );

  constructor() {
    void this.cargar();
  }

  async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      this.lista.set(await this.api.listar());
      this.errorCarga.set(false);
    } catch {
      this.errorCarga.set(true);
    } finally {
      this.cargando.set(false);
    }
  }

  protected uso(g: GrupoWhatsapp): string {
    return usoEnLlano(g);
  }

  protected guardado(g: GrupoWhatsapp): void {
    this.editando.set(null);
    this.lista.update((l) => [g, ...l.filter((x) => x.id !== g.id)].sort(ordenar));
    this.aviso.set('Guardado. El bot lo usa en un minuto.');
  }

  protected async quitar(g: GrupoWhatsapp): Promise<void> {
    this.quitando.set(g.id);
    this.aviso.set(null);
    try {
      const resultado = await this.api.quitar(g.id);
      this.confirmando.set(null);
      if (resultado === 'BORRADO') {
        this.lista.update((l) => l.filter((x) => x.id !== g.id));
        this.aviso.set('Borrado.');
      } else {
        this.lista.update((l) => l.map((x) => (x.id === g.id ? { ...x, activo: false } : x)).sort(ordenar));
        this.aviso.set('Apagado. Lo tienen campañas o eventos, así que sigue en la lista; el bot deja de mandarlo en un minuto.');
      }
    } catch (err) {
      this.aviso.set(leerErrorGrupo(err).incierto ? 'No sabemos si se quitó. Vuelve a pulsar «Quitar».' : 'No se pudo quitar. Vuelve a intentarlo.');
    } finally {
      this.quitando.set(null);
    }
  }

  protected async encender(g: GrupoWhatsapp): Promise<void> {
    this.encendiendo.set(g.id);
    this.aviso.set(null);
    try {
      const nuevo = await this.api.cambiar(g.id, { nombre: g.nombre, enlace: g.enlace, ciudades: g.ciudades ?? [], fueraDelPeru: g.fueraDelPeru }, g.revision, true);
      this.lista.update((l) => l.map((x) => (x.id === g.id ? nuevo : x)).sort(ordenar));
      this.aviso.set('Encendido. El bot lo usa en un minuto.');
    } catch (err) {
      const e = leerErrorGrupo(err);
      this.aviso.set(e.campos.ciudades ?? e.campos.fueraDelPeru ?? e.campos.enlace ?? e.mensaje);
    } finally {
      this.encendiendo.set(null);
    }
  }
}

function ordenar(a: GrupoWhatsapp, b: GrupoWhatsapp): number {
  return Number(b.activo) - Number(a.activo) || a.nombre.localeCompare(b.nombre, 'es');
}
