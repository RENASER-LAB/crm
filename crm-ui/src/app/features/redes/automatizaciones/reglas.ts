import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { CuentaAuto, FalloRedesAuto, RedesAutoApi, Regla, etiquetaModo, nombreRed } from '../../../core/redes-auto/redes-auto-api';
import { EstadoVacio } from '../../../shared/ui/estado-vacio';
import { Etiqueta } from '../../../shared/ui/etiqueta';
import { Interruptor } from './interruptor';
import { ReglaEditor } from './regla-editor';
import { dondeAplica, resumenDeReglaDisparo } from './regla-modelo';

/**
 * Redes ▸ Automatizaciones ▸ **Reglas** (spec 014, US3): la lista y, al lado, el editor. Una regla dice «cuando
 * alguien comente tal palabra en tal publicación, responde esto en público y esto en privado».
 */
@Component({
  selector: 'app-auto-reglas',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EstadoVacio, Etiqueta, Interruptor, ReglaEditor],
  template: `
    <header class="cabecera">
      <p class="intro">Cada regla responde cuando alguien comenta una palabra en una publicación.</p>
      <button type="button" class="primary" (click)="nueva()" [disabled]="!cuentas().length && !cargando()">Crear regla</button>
    </header>

    @if (aviso(); as a) {
      <p class="mensaje" [attr.data-tono]="a.tono" [attr.role]="a.tono === 'mal' ? 'alert' : 'status'">{{ a.texto }}</p>
    }

    <div class="zona" [class.con-editor]="editando() !== undefined">
      <div class="lista">
        @if (error(); as e) {
          <p class="mensaje" data-tono="mal" role="alert">{{ e }} <button type="button" (click)="cargar()">Reintentar</button></p>
        } @else if (cargando() && !reglas().length) {
          <p class="cargando" role="status">Cargando reglas…</p>
        } @else if (!reglas().length) {
          <app-estado-vacio titulo="Todavía no hay reglas" texto="Crea la primera: elige una publicación, la palabra que activa la respuesta y qué se contesta." icono="bot">
            <button type="button" class="primary" (click)="nueva()" [disabled]="!cuentas().length">Crear la primera regla</button>
            @if (!cuentas().length) { <p class="nota">Antes conecta una cuenta en «Cuentas».</p> }
          </app-estado-vacio>
        } @else {
          <ul class="filas" aria-label="Reglas">
            @for (r of reglas(); track r.id) {
              <li class="fila" [class.abierta]="editando()?.id === r.id" [class.apagada]="!r.activa">
                <div class="quien">
                  <p class="titulo" [title]="resumen(r)"><strong>{{ resumen(r) }}</strong></p>
                  <p class="detalle">
                    <span [title]="donde(r)">{{ donde(r) }}</span>
                    <span aria-hidden="true">·</span>
                    <span>{{ cuentaDe(r) }}</span>
                    <span aria-hidden="true">·</span>
                    <span>{{ modo(r) }}</span>
                    @if (r.campana_nombre) { <app-etiqueta [texto]="r.campana_nombre" tono="acento" /> } @else if (r.campana_modo === 'CUENTA') { <app-etiqueta texto="La campaña de cada cuenta" tono="info" /> }
                  </p>
                </div>
                <div class="acciones">
                  <app-interruptor
                    [encendido]="r.activa"
                    [etiqueta]="'Regla ' + resumen(r)"
                    textoEncendido="Encendida"
                    textoApagado="Apagada"
                    [deshabilitado]="cambiando() === r.id"
                    [enCurso]="cambiando() === r.id ? (r.activa ? 'Apagando…' : 'Encendiendo…') : null"
                    (cambiar)="activar(r, $event)"
                  />
                  <button type="button" (click)="editar(r)" [attr.aria-label]="'Cambiar la regla ' + resumen(r)">Cambiar</button>
                  @if (borrando() === r.id) {
                    <span class="confirmar" role="group" aria-label="Borrar la regla">
                      <span>¿Borrar?</span>
                      <button type="button" class="peligro" (click)="borrar(r)">Sí, borrar</button>
                      <button type="button" (click)="borrando.set(null)">No</button>
                    </span>
                  } @else {
                    <button type="button" class="texto" (click)="borrando.set(r.id)" [attr.aria-label]="'Borrar la regla ' + resumen(r)">Borrar</button>
                  }
                </div>
              </li>
            }
          </ul>
        }
      </div>

      @if (editando() !== undefined) {
        <aside class="lateral" aria-label="Editor de la regla">
          <app-auto-regla-editor [regla]="editando() ?? null" [cuentas]="cuentas()" (guardada)="guardada($event)" (cancelar)="editando.set(undefined)" />
        </aside>
      }
    </div>
  `,
  styles: `
    :host { display: block; }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-3); margin-bottom: var(--e-4); }
    .intro { margin: 0; color: var(--texto-sec); max-width: 46ch; }
    .cargando, .nota { color: var(--texto-sec); }
    .mensaje { margin: 0 0 var(--e-3); padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--info-fondo); color: var(--info-texto); font-size: var(--fs-sm); font-weight: 550; animation: entra 150ms var(--ease-out); }
    .mensaje[data-tono='ok'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .mensaje[data-tono='mal'] { background: var(--mal-fondo); color: var(--mal-texto); }
    @keyframes entra { from { opacity: 0; } }

    .zona { display: grid; gap: var(--e-5); align-items: start; }
    .zona.con-editor { grid-template-columns: minmax(0, 1fr) minmax(24rem, 34rem); }
    @media (max-width: 70rem) { .zona.con-editor { grid-template-columns: minmax(0, 1fr); } }
    .lateral { position: sticky; top: var(--e-3); max-height: calc(100dvh - 2 * var(--e-3)); overflow-y: auto; }

    .filas { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center; gap: var(--e-4); min-height: 4rem; padding: var(--e-3) var(--e-4); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); }
    .fila.abierta { border-color: var(--acento); }
    .fila.apagada .titulo { color: var(--texto-sec); }
    .titulo { margin: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .detalle { margin: var(--e-1) 0 0; display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: var(--fs-xs); color: var(--texto-sec); }
    .detalle span[title] { max-width: 22rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .acciones { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: var(--e-2); }
    .texto { background: transparent; border-color: transparent; color: var(--texto-sec); font-weight: 500; }
    .confirmar { display: inline-flex; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); animation: entra 150ms var(--ease-out); }
    .peligro { background: var(--mal-texto); border-color: var(--mal-texto); color: #fff; }
    @media (hover: hover) and (pointer: fine) { .texto:hover:not(:disabled) { color: var(--mal-texto); } }
  `,
})
export class ReglasAuto implements OnInit {
  private readonly api = inject(RedesAutoApi);

  protected readonly reglas = signal<Regla[]>([]);
  protected readonly cuentas = signal<CuentaAuto[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<{ tono: 'ok' | 'mal'; texto: string } | null>(null);
  /** `undefined` = editor cerrado; `null` = regla nueva; una regla = cambiarla. */
  protected readonly editando = signal<Regla | null | undefined>(undefined);
  protected readonly cambiando = signal<string | null>(null);
  protected readonly borrando = signal<string | null>(null);

  private readonly porCuenta = computed(() => new Map(this.cuentas().map((c) => [c.id, c])));

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      const [reglas, cuentas] = await Promise.all([this.api.reglas(), this.api.cuentas()]);
      this.reglas.set(reglas);
      this.cuentas.set(cuentas);
      this.error.set(null);
    } catch (e) {
      this.error.set(e instanceof FalloRedesAuto ? e.message : 'No se pudo cargar.');
    } finally {
      this.cargando.set(false);
    }
  }

  protected nueva(): void {
    this.aviso.set(null);
    this.editando.set(null);
  }

  protected editar(r: Regla): void {
    this.aviso.set(null);
    this.editando.set(r);
  }

  protected guardada(r: Regla): void {
    const existia = this.reglas().some((x) => x.id === r.id);
    this.reglas.update((l) => (existia ? l.map((x) => (x.id === r.id ? r : x)) : [r, ...l]));
    this.editando.set(undefined);
    this.aviso.set({ tono: 'ok', texto: existia ? 'Guardamos los cambios de la regla.' : 'La regla quedó creada.' });
  }

  protected async activar(r: Regla, activa: boolean): Promise<void> {
    this.cambiando.set(r.id);
    this.aviso.set(null);
    try {
      const nueva = await this.api.activarRegla(r.id, activa);
      this.reglas.update((l) => l.map((x) => (x.id === r.id ? { ...x, ...nueva } : x)));
    } catch (e) {
      this.aviso.set({ tono: 'mal', texto: e instanceof FalloRedesAuto ? e.message : 'No se pudo cambiar la regla.' });
    } finally {
      this.cambiando.set(null);
    }
  }

  protected async borrar(r: Regla): Promise<void> {
    this.borrando.set(null);
    try {
      await this.api.borrarRegla(r.id);
      this.reglas.update((l) => l.filter((x) => x.id !== r.id));
      if (this.editando()?.id === r.id) this.editando.set(undefined);
      this.aviso.set({ tono: 'ok', texto: 'La regla se borró. Lo que ya se respondió no se toca.' });
    } catch (e) {
      this.aviso.set({ tono: 'mal', texto: e instanceof FalloRedesAuto ? e.message : 'No se pudo borrar.' });
    }
  }

  protected resumen = (r: Regla) => resumenDeReglaDisparo(r);
  protected donde = (r: Regla) => dondeAplica(r);
  protected modo = (r: Regla) => etiquetaModo(r.parametros.modo);
  protected cuentaDe(r: Regla): string {
    const c = r.cuenta_id ? this.porCuenta().get(r.cuenta_id) : null;
    return c ? `${nombreRed(c.red)} @${c.usuario}` : 'Todas las cuentas';
  }
}
