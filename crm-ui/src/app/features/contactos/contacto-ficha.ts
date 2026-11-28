import { Component, computed, inject, input, resource, signal } from '@angular/core';
import { DatePipe, Location } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import {
  AtribucionContacto,
  ContactoFicha,
  ContactosApi,
  Etapa,
  EtiquetaUso,
  HitoLinea,
  TemperaturaContacto,
  etiquetaEtapa,
  etiquetaMotivo,
  limpiarEtiqueta,
} from '../../core/contactos/contactos';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { etiquetaOrigen, etiquetaTemperatura } from '../../core/interesados/interesados';
import { RedesAutoApi, nombreRed } from '../../core/redes-auto/redes-auto-api';
import { SettingsStore } from '../../core/settings/settings-store';
import { ConversacionesPersona, MensajesNoEnviados } from './conversaciones-persona';
import { CitasPersona } from './citas-persona';
import { ClientesPersona } from './clientes-persona';
import { CalificacionPersona } from './calificacion-persona';
import { HistorialPersona } from './historial-persona';
import { SeguimientosPersona } from './seguimientos-persona';

/** Cómo se dice cada estado de un ticket en la ficha. */
const TICKET: Record<string, string> = {
  VIGENTE: 'Vigente',
  USADO: 'Usado en la puerta',
  INVALIDADO: 'Reemplazado',
  VENCIDO: 'Vencido',
};

/** Un icono de texto por tipo de hito: la línea se lee de un vistazo sin leer cada título. */
const MARCA: Record<HitoLinea['tipo'], string> = {
  INSCRIPCION: '📝',
  INTERES: '✨',
  MENSAJE_ENTRANTE: '💬',
  MENSAJE_SALIENTE: '↪',
  ESCANEO: '🎟',
  CAMBIO_ESTADO: '•',
  NOTA: '🗒',
  BAJA: '⛔',
};

/**
 * `/contactos/:id`: la ficha 360 de una persona (GoHighLevel la llama «Contact»).
 *
 * Todo lo que el CRM sabe de un teléfono en una pantalla: sus eventos y en qué quedó en cada uno,
 * sus entradas, lo que le interesó, los últimos mensajes, el consentimiento, la baja, lo que el
 * equipo anotó (etiquetas y notas) y lo que quedó en hacer con ella (seguimiento, del bot). El teléfono va completo, como al abrir una conversación: aquí
 * se viene a llamar o a escribir.
 *
 * `:id` es el id del contacto, pero también vale el de un asistente, un interesado o una
 * conversación; al cargar, la URL se corrige al id del contacto, que es el que conviene guardar.
 */
@Component({
  selector: 'app-contacto-ficha',
  imports: [DatePipe, RouterLink, SeguimientosPersona, ConversacionesPersona, MensajesNoEnviados, ClientesPersona, CitasPersona, HistorialPersona, CalificacionPersona],
  template: `
    <a routerLink="/contactos" class="volver">← Contactos</a>

    @if (ficha.error()) {
      <p class="card vacio error">{{ errorCarga() }}</p>
    } @else if (ficha.isLoading() && !ficha.value()) {
      <p class="card vacio">Cargando…</p>
    } @else if (ficha.value(); as f) {
      <header class="cabeza">
        <div>
          <h1>{{ f.nombre ?? f.telefono }}@if (f.vip) { <span class="insignia-vip" title="Pagó su entrada VIP">VIP</span> }</h1>
          <p class="meta">
            <a class="num" [href]="'tel:' + f.telefono">{{ f.telefono }}</a>
            @if (f.email) { · {{ f.email }} }
            @if (f.canalOrigen) { · llegó por {{ canal(f.canalOrigen) }} }
          </p>
          @if (f.nombres.length > 1) {
            <p class="muted otros">También se presentó como {{ otrosNombres(f) }}.</p>
          }
          @if (f.baja) {
            <p class="aviso-baja">Pidió no recibir más mensajes{{ f.bajaDesde ? ' el ' + (f.bajaDesde | date: 'short') : '' }}. No se le escribe por WhatsApp.</p>
          }
        </div>
        <div class="acciones">
          @if (f.conversacion; as c) {
            <a class="boton-enlace primary" routerLink="/conversaciones" [queryParams]="{ id: c.id }">Abrir conversación</a>
          }
          <button type="button" (click)="copiar(f.telefono)">{{ copiado() ? 'Copiado ✓' : 'Copiar teléfono' }}</button>
        </div>
      </header>

      <div class="rejilla">
        <div class="principal">
          <section class="card bloque">
            <h2>Eventos</h2>
            @for (i of f.inscripciones; track i.asistenteId) {
              <article class="evento">
                <div class="fila-evento">
                  <b>{{ i.evento ?? 'Evento' }}</b>
                  <span class="badge" [attr.data-estado]="i.estado">{{ i.estado }}</span>
                  <span class="pildora" [attr.data-etapa]="i.etapa">{{ etapa(i.etapa) }}</span>
                  @if (motivo(i.motivo); as m) { <span class="muted peque">{{ m }}</span> }
                  <a class="peque" [routerLink]="['/asistentes', i.asistenteId]">Ver inscripción</a>
                </div>
                <p class="muted peque">
                  Inscrito el {{ i.inscritoEn | date: 'short' }}
                  @if (i.dias.length) { · días: {{ i.dias.join(', ') }} }
                </p>
                @if (i.tickets.length) {
                  <ul class="tickets">
                    @for (t of i.tickets; track t.id) {
                      <li [attr.data-ticket]="t.estado">
                        Entrada {{ t.dia ?? '' }} — {{ ticket(t.estado) }}
                        @if (t.escaneadoEn) { ({{ t.escaneadoEn | date: 'short' }}) }
                      </li>
                    }
                  </ul>
                }
              </article>
            }
            @for (x of interesSinInscripcion(); track $index) {
              <article class="evento">
                <div class="fila-evento">
                  <b>{{ x.evento ?? 'Sin evento' }}</b>
                  <span class="pildora" [attr.data-temperatura]="x.temperatura">{{ temperatura(x.temperatura) }}</span>
                  @if (x.etapa) { <span class="pildora" [attr.data-etapa]="x.etapa">{{ etapa(x.etapa) }}</span> }
                  @if (motivo(x.motivo); as m) { <span class="muted peque">{{ m }}</span> }
                </div>
                <p class="muted peque">{{ origen(x.origen) }} · último contacto {{ x.ultimoContacto | date: 'short' }}</p>
              </article>
            }
            @if (f.inscripciones.length === 0 && interesSinInscripcion().length === 0) {
              <p class="muted">Todavía no está en ningún evento.</p>
            }
          </section>

          @if (f.calificaciones?.length) {
            <section class="card bloque" aria-labelledby="t-calificacion">
              <app-calificacion-persona [calificaciones]="f.calificaciones!" />
            </section>
          }

          <section class="card bloque" aria-labelledby="t-conv-persona">
            <app-conversaciones-persona [contactoId]="f.id" />
          </section>

          <section class="card bloque" aria-labelledby="t-historial-persona">
            <app-historial-persona [contactoId]="f.id" />
          </section>

          <section class="card bloque">
            <div class="titulo-bloque">
              <h2>Últimos mensajes</h2>
              @if (f.conversacion; as c) {
                <span class="pildora" [attr.data-etapa]="c.ventanaAbierta ? 'ASISTIO' : 'PERDIDO'">
                  {{ c.ventanaAbierta ? 'Ventana abierta' : 'Ventana cerrada' }}
                </span>
                <a class="peque" routerLink="/conversaciones" [queryParams]="{ id: c.id }">Ver todo</a>
              }
            </div>
            @for (m of f.ultimosMensajes; track m.id) {
              <p class="mensaje" [class.saliente]="m.direccion === 'SALIENTE'">
                <span class="texto">{{ m.texto ?? '—' }}</span>
                <span class="muted peque">{{ m.creadoEn | date: 'short' }}</span>
              </p>
            } @empty {
              <p class="muted">No hay mensajes con esta persona.</p>
            }
          </section>

          <section class="card bloque">
            <h2>Historia</h2>
            <ol class="linea">
              @for (h of f.linea; track $index) {
                <li [attr.data-tipo]="h.tipo">
                  <span class="marca" aria-hidden="true">{{ marca(h.tipo) }}</span>
                  <span class="cuerpo">
                    <b>{{ h.titulo }}</b>
                    @if (h.detalle) { <span class="muted">{{ h.detalle }}</span> }
                  </span>
                  <time class="muted peque">{{ h.cuando | date: 'short' }}</time>
                </li>
              } @empty {
                <li class="muted">Sin movimientos todavía.</li>
              }
            </ol>
          </section>
        </div>

        <aside class="lateral">
          <!-- Lo que el equipo quedó en hacer con esta persona (spec 011, R4). Arriba: es lo que se viene a hacer. -->
          <app-seguimientos-persona [contactoId]="f.id" [conversacionId]="conversacion() ?? null"
                                    [abrirAlInicio]="seguimiento() === 'nuevo'" />

          <section class="card bloque" aria-labelledby="t-clientes-persona">
            <app-clientes-persona [contactoId]="f.id" />
          </section>

          <section class="card bloque" aria-labelledby="t-citas-persona">
            <app-citas-persona [contactoId]="f.id" />
          </section>

          <section class="card bloque" aria-labelledby="t-no-enviados">
            <app-mensajes-no-enviados [contactoId]="f.id" />
          </section>

          @if (f.contactosRed?.length) {
            <section class="card bloque" aria-labelledby="t-redes">
              <h2 id="t-redes">De las redes</h2>
              @for (c of f.contactosRed; track c.id) {
                <article class="origen">
                  <p class="peque">
                    <b>{{ nombreDeRed(c) }}</b>
                    @if (c.campana) { <span>· {{ c.campana }}</span> }
                  </p>
                  @if (c.cuenta) { <p class="muted peque">Escribió a &#64;{{ c.cuenta }}</p> }
                  @if (c.unidaA) {
                    <p class="fila-evento">
                      <span class="pildora">Unida a otra ficha de red</span>
                      <button type="button" class="deshacer" (click)="deshacerUnion(c.id)" [disabled]="guardando()">Deshacer unión</button>
                    </p>
                    <p class="muted peque">La unió el mismo teléfono confirmado por WhatsApp. Deshacerla no borra nada.</p>
                  }
                </article>
              }
            </section>
          }

          @if (f.atribuciones?.length) {
            <section class="card bloque" aria-labelledby="t-origen">
              <h2 id="t-origen">Origen</h2>
              @for (a of f.atribuciones; track $index) {
                <article class="origen">
                  <p class="peque">
                    <b>{{ a.campana ?? 'Campaña' }}</b>
                    @if (a.variante) {
                      · @if (a.varianteId) { <a [routerLink]="['/variantes', a.varianteId]">{{ a.variante }}</a> } @else { {{ a.variante }} }
                    }
                    @if (a.version) { · v{{ a.version }} }
                  </p>
                  <p class="fila-evento">
                    <span class="pildora">{{ a.canal === 'WHATSAPP' ? 'Por WhatsApp' : 'Por la landing' }}</span>
                    @if (a.primera) { <span class="pildora" data-etapa="INSCRITO">Primera</span> }
                    @if (a.desdeArchivada) { <span class="pildora" data-etapa="PERDIDO">Desde variante archivada</span> }
                    <span class="muted peque">{{ a.creadoEn | date: 'short' }}</span>
                  </p>
                  @if (utms(a).length) {
                    <p class="utms">@for (u of utms(a); track u) { <code>{{ u }}</code> }</p>
                  }
                </article>
              }
            </section>
          }

          <section class="card bloque">
            <h2>Etiquetas</h2>
            <div class="etiquetas">
              @for (t of f.etiquetas; track t) {
                <span class="pildora etiqueta-quitable">
                  #{{ t }}
                  <button type="button" class="quitar" (click)="quitarEtiqueta(f.id, t)" [attr.aria-label]="'Quitar ' + t">×</button>
                </span>
              } @empty {
                <span class="muted peque">Sin etiquetas.</span>
              }
            </div>
            <form class="en-linea" (submit)="$event.preventDefault(); ponerEtiqueta(f.id)">
              <input type="text" list="etiquetas-ficha" placeholder="vip, beca, arequipa…" aria-label="Nueva etiqueta"
                     maxlength="40" [value]="nuevaEtiqueta()" (input)="nuevaEtiqueta.set($any($event.target).value)" />
              <datalist id="etiquetas-ficha">
                @for (e of sugerencias(); track e.etiqueta) { <option [value]="e.etiqueta"></option> }
              </datalist>
              <button type="submit" [disabled]="!nuevaEtiqueta().trim() || guardando()">Añadir</button>
            </form>
          </section>

          <section class="card bloque">
            <h2>Notas del equipo</h2>
            <form class="nota-nueva" (submit)="$event.preventDefault(); guardarNota(f.id)">
              <textarea rows="3" maxlength="2000" placeholder="Algo que el equipo deba saber de esta persona"
                        aria-label="Nueva nota" [value]="nuevaNota()" (input)="nuevaNota.set($any($event.target).value)"></textarea>
              <div class="pie-nota">
                <span class="muted peque num">{{ nuevaNota().length }}/2000</span>
                <button type="submit" class="primary" [disabled]="!nuevaNota().trim() || guardando()">Guardar nota</button>
              </div>
            </form>
            @for (n of f.notas; track n.id) {
              <article class="nota">
                <p>{{ n.texto }}</p>
                <p class="muted peque">
                  {{ n.autor }} · {{ n.creadoEn | date: 'short' }}
                  <button type="button" class="enlace" (click)="borrarNota(f.id, n.id)">Borrar</button>
                </p>
              </article>
            }
          </section>

          <section class="card bloque">
            <h2>Consentimiento</h2>
            @for (c of f.consentimientos; track $index) {
              <p class="peque">
                {{ c.aceptado ? 'Aceptó' : 'No aceptó' }} ({{ c.textoVersion }}) por {{ canal(c.canalOrigen) }}
                @if (c.evento) { para {{ c.evento }} } el {{ c.otorgadoEn | date: 'short' }}
                @if (c.revocadoEn) { · <b>revocado</b> el {{ c.revocadoEn | date: 'short' }} }
              </p>
            } @empty {
              <p class="muted peque">Sin consentimiento registrado: nunca se inscribió.</p>
            }
          </section>
        </aside>
      </div>

      @if (aviso(); as a) { <p class="toast" role="status">{{ a }}</p> }
    }
  `,
  styles: `
    :host { display: block; }
    .volver { display: inline-block; margin-bottom: var(--e-3); color: var(--texto-sec); text-decoration: none; font-size: var(--fs-sm); }

    .cabeza { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: flex-start; justify-content: space-between; margin-bottom: var(--e-4); }
    .cabeza h1 { margin: 0; }
    .insignia-vip { margin-left: var(--e-2); padding: 0.1rem 0.55rem; border-radius: var(--r-full); background: var(--aviso-fondo); color: var(--aviso-texto);
                    font-size: var(--fs-sm); font-weight: 700; vertical-align: middle; }
    .meta { margin: var(--e-1) 0 0; color: var(--texto-sec); }
    .meta a { color: var(--texto); font-weight: 600; }
    .otros { margin: var(--e-1) 0 0; font-size: var(--fs-sm); }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .aviso-baja {
      margin: var(--e-2) 0 0;
      padding: var(--e-2) var(--e-3);
      border-radius: var(--r-sm);
      background: var(--mal-fondo);
      color: var(--mal-texto);
      font-size: var(--fs-sm);
      font-weight: 600;
    }

    .rejilla { display: grid; grid-template-columns: minmax(0, 1.7fr) minmax(0, 1fr); gap: var(--e-4); align-items: start; }
    .principal, .lateral { display: grid; gap: var(--e-4); min-width: 0; }
    .bloque { padding: var(--e-4); }
    .bloque h2 { margin: 0 0 var(--e-3); font-size: var(--fs-md); }
    .titulo-bloque { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; margin-bottom: var(--e-3); }
    .titulo-bloque h2 { margin: 0; margin-right: auto; }
    .peque { font-size: var(--fs-sm); }

    .evento { padding: var(--e-2) 0; border-top: 1px solid var(--borde); }
    .evento:first-of-type { border-top: 0; padding-top: 0; }
    .fila-evento { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .evento p { margin: var(--e-1) 0 0; }
    .tickets { margin: var(--e-1) 0 0; padding-left: var(--e-4); font-size: var(--fs-sm); }
    .tickets [data-ticket='USADO'] { color: var(--ok-texto); }
    .tickets [data-ticket='INVALIDADO'], .tickets [data-ticket='VENCIDO'] { color: var(--texto-ter); }

    .mensaje { display: flex; justify-content: space-between; gap: var(--e-3); margin: 0; padding: var(--e-2) 0; border-top: 1px solid var(--borde); }
    .mensaje .texto { overflow-wrap: anywhere; }
    .mensaje.saliente .texto::before { content: '↪ '; color: var(--texto-ter); }

    .linea { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .linea li { display: grid; grid-template-columns: 1.5rem 1fr auto; gap: var(--e-2); align-items: baseline; }
    .linea .cuerpo { display: grid; gap: 2px; min-width: 0; overflow-wrap: anywhere; }
    .linea time { white-space: nowrap; }
    .marca { text-align: center; }

    .origen { padding: var(--e-2) 0; border-top: 1px solid var(--borde); display: grid; gap: var(--e-1); }
    .origen:first-of-type { border-top: 0; padding-top: 0; }
    .origen p { margin: 0; }
    .utms { display: flex; flex-wrap: wrap; gap: var(--e-1); }
    .utms code { font-family: var(--mono); font-size: var(--fs-xs); padding: 0.05rem 0.4rem; border-radius: var(--r-sm); background: var(--c-100); overflow-wrap: anywhere; }

    .etiquetas { display: flex; flex-wrap: wrap; gap: var(--e-1); margin-bottom: var(--e-3); }
    .etiqueta-quitable { padding-right: 0.25rem; }
    .quitar { padding: 0 0.3rem; border: 0; background: transparent; line-height: 1; font-size: var(--fs-md); color: inherit; }
    .en-linea { display: flex; gap: var(--e-2); }
    .en-linea input { flex: 1; min-width: 0; }

    .nota-nueva textarea {
      width: 100%;
      font: inherit;
      padding: var(--e-2);
      border: 1px solid var(--borde-fuerte);
      border-radius: var(--r-sm);
      background: var(--superficie);
      color: inherit;
      resize: vertical;
    }
    .pie-nota { display: flex; justify-content: space-between; align-items: center; margin: var(--e-1) 0 var(--e-3); }
    .nota { border-top: 1px solid var(--borde); padding: var(--e-2) 0; }
    .nota p { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
    .enlace { border: 0; background: transparent; padding: 0 0 0 var(--e-2); color: var(--peligro); font-size: var(--fs-sm); }

    .toast {
      position: fixed;
      bottom: var(--e-5);
      left: 50%;
      transform: translateX(-50%);
      padding: var(--e-2) var(--e-4);
      border-radius: var(--r-md);
      background: var(--tinta);
      color: var(--sobre-tinta);
      font-size: var(--fs-sm);
      z-index: var(--z-overlay);
    }

    @media (max-width: 860px) {
      .rejilla { grid-template-columns: 1fr; }
      .cabeza .acciones { width: 100%; }
    }
  `,
})
export class ContactoFichaPage {
  private readonly api = inject(ContactosApi);
  private readonly settings = inject(SettingsStore);
  private readonly location = inject(Location, { optional: true });
  private readonly redes = inject(RedesAutoApi);
  protected nombreDeRed = (c: { red: string; usuario?: string | null }) => `${nombreRed(c.red.toLowerCase())}${c.usuario ? ` · @${c.usuario}` : ''}`;

  /** El `:id` de la ruta (withComponentInputBinding) o puesto a mano en las pruebas. */
  readonly id = input.required<string>();
  /**
   * `?seguimiento=nuevo&conversacion=<id>`: «Programar seguimiento» desde Conversaciones abre la ficha
   * con el formulario listo y la conversación ya elegida.
   */
  readonly seguimiento = input<string | undefined>();
  readonly conversacion = input<string | undefined>();

  protected readonly ficha = resource<ContactoFicha, string>({
    params: () => this.id(),
    loader: async ({ params }) => {
      const f = await this.api.ficha(params);
      if (f.id !== params) this.location?.replaceState(`/contactos/${f.id}`);
      return f;
    },
  });

  protected readonly etiquetasUso = resource<EtiquetaUso[], unknown>({
    loader: () => this.api.etiquetasEnUso().catch(() => []),
  });

  protected readonly nuevaEtiqueta = signal('');
  protected readonly nuevaNota = signal('');
  protected readonly guardando = signal(false);
  protected readonly copiado = signal(false);
  protected readonly aviso = signal<string | null>(null);

  /** Las sugerencias sin las que ya tiene. */
  protected readonly sugerencias = computed(() => {
    const tiene = new Set(this.ficha.value()?.etiquetas ?? []);
    return (this.etiquetasUso.value() ?? []).filter((e) => !tiene.has(e.etiqueta));
  });

  /** El interés en eventos donde no se inscribió (lo inscrito ya sale arriba con su estado). */
  protected readonly interesSinInscripcion = computed(() => {
    const f = this.ficha.value();
    if (!f) return [];
    const inscrito = new Set(f.inscripciones.map((i) => i.eventoId));
    return f.interes.filter((i) => !i.eventoId || !inscrito.has(i.eventoId));
  });

  protected readonly errorCarga = computed(() => {
    const e = this.ficha.error();
    if (!e) return '';
    return e instanceof HttpErrorResponse && e.status === 404
      ? 'No encontramos a esa persona. Puede que el enlace esté incompleto.'
      : errorLegible(e, 'No se pudo abrir la ficha.');
  });

  /** Suelta la unión de una ficha de red a otra del mismo teléfono; no se borró nada, así que solo se separa. */
  protected async deshacerUnion(contacto: string): Promise<void> {
    await this.guardar(async () => {
      await this.redes.deshacerUnion(contacto);
      this.ficha.reload();
    });
  }

  protected async ponerEtiqueta(clave: string): Promise<void> {
    const etiqueta = limpiarEtiqueta(this.nuevaEtiqueta());
    if (!etiqueta) return;
    await this.guardar(async () => {
      const r = await this.api.etiquetar(clave, etiqueta);
      this.actualizar({ etiquetas: r.etiquetas });
      this.nuevaEtiqueta.set('');
      this.etiquetasUso.reload();
    });
  }

  protected async quitarEtiqueta(clave: string, etiqueta: string): Promise<void> {
    await this.guardar(async () => {
      const r = await this.api.desetiquetar(clave, etiqueta);
      this.actualizar({ etiquetas: r.etiquetas });
    });
  }

  protected async guardarNota(clave: string): Promise<void> {
    const texto = this.nuevaNota().trim();
    if (!texto) return;
    await this.guardar(async () => {
      await this.api.anotar(clave, texto, this.settings.staffUsuario() || null);
      this.nuevaNota.set('');
      this.ficha.reload();
    });
  }

  protected async borrarNota(clave: string, notaId: string): Promise<void> {
    await this.guardar(async () => {
      await this.api.borrarNota(clave, notaId);
      this.ficha.reload();
    });
  }

  protected async copiar(telefono: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(telefono);
      this.copiado.set(true);
      setTimeout(() => this.copiado.set(false), 2000);
    } catch {
      this.mostrar('No se pudo copiar. Mantén pulsado el número para copiarlo.');
    }
  }

  protected etapa(e: Etapa | null): string {
    return etiquetaEtapa(e);
  }

  protected motivo(m: Parameters<typeof etiquetaMotivo>[0]): string | null {
    return etiquetaMotivo(m);
  }

  protected temperatura(t: TemperaturaContacto): string {
    return etiquetaTemperatura(t);
  }

  protected origen(o: string): string {
    return etiquetaOrigen(o);
  }

  protected ticket(estado: string): string {
    return TICKET[estado] ?? estado;
  }

  protected marca(tipo: HitoLinea['tipo']): string {
    return MARCA[tipo] ?? '•';
  }

  /** Las UTM con valor, como «utm_source: meta». */
  protected utms(a: AtribucionContacto): string[] {
    return Object.entries(a.utm ?? {})
      .filter(([, v]) => !!v)
      .map(([k, v]) => `${k}: ${v}`);
  }

  protected canal(c: string): string {
    switch (c) {
      case 'LANDING':
        return 'la página de inscripción';
      case 'CTWA':
        return 'un anuncio de WhatsApp';
      case 'WHATSAPP':
        return 'WhatsApp';
      case 'IMPORTACION':
        return 'una importación';
      default:
        return c.toLowerCase();
    }
  }

  protected otrosNombres(f: ContactoFicha): string {
    return f.nombres.filter((n) => n !== f.nombre).join(', ');
  }

  private actualizar(cambio: Partial<ContactoFicha>): void {
    const actual = this.ficha.value();
    if (actual) this.ficha.set({ ...actual, ...cambio });
  }

  private async guardar(accion: () => Promise<void>): Promise<void> {
    this.guardando.set(true);
    try {
      await accion();
    } catch (e) {
      this.mostrar(errorLegible(e, 'No se pudo guardar.'));
    } finally {
      this.guardando.set(false);
    }
  }

  private mostrar(texto: string): void {
    this.aviso.set(texto);
    setTimeout(() => this.aviso.set(null), 4000);
  }
}

