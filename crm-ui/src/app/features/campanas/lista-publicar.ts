import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  Campana,
  CampanasApi,
  Conflicto,
  Pieza,
  Preparacion,
  enlaceDelAnuncio,
  errorDeArchivo,
  errorDeCodigo,
  errorDeSubida,
  nuevaClave,
  sinCodigoDelCrm,
} from '../../core/campanas/campanas-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { CuentaMeta, MarcasApi, estadoConProblema } from '../../core/marcas/marcas';
import { ConversacionBotValidacion, RecorridosApi } from '../../core/recorridos/recorridos-api';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';
import { EnlaceWhatsApp } from './enlace-whatsapp';

/**
 * La «Lista para publicar» de una campaña (specs/011, historias 3 a 5): cada pieza —cada landing, el flyer,
 * el enlace de WhatsApp con su QR, el evento publicado y «el bot lo reconoce»— con su estado en palabras, por
 * qué está pendiente y el botón que lo resuelve. Mientras la IA prepara algo, el avance se ve en texto y se
 * vuelve a preguntar cada 5 segundos; lo listo se puede revisar sin esperar al resto.
 *
 * Abajo, «Otra landing para otro anuncio» (un clic) y «Aprobar y publicar», que publica el evento y enciende
 * la inscripción por WhatsApp sin volver a la pantalla del evento. Publicar se confirma aquí mismo: es lo
 * único de la lista que no se deshace.
 */

/** Cómo se dice cada estado, con texto (el color nunca es la única pista). */
export const ESTADOS: Record<Pieza['estado'], { texto: string; tono: TonoEtiqueta; signo: string }> = {
  LISTO: { texto: 'Lista', tono: 'ok', signo: '✓' },
  PENDIENTE: { texto: 'Falta', tono: 'aviso', signo: '•' },
  EN_CURSO: { texto: 'Preparándose', tono: 'info', signo: '…' },
  FALLIDO: { texto: 'No salió', tono: 'mal', signo: '!' },
};

/** El id de la landing de una pieza `landing:<id>`, o `null`. */
export function landingDe(p: Pick<Pieza, 'clave'>): string | null {
  return p.clave.startsWith('landing:') ? p.clave.slice('landing:'.length) : null;
}

/** La landing y el flyer son opcionales: no bloquean «Aprobar y publicar» (hay campañas solo por WhatsApp). */
export function esOpcional(p: Pick<Pieza, 'clave'>): boolean {
  return p.clave.startsWith('landing') || p.clave === 'flyer';
}

/** Una pieza opcional que no está lista ni en camino: se muestra neutra, sin «Falta». */
export function sinHacer(p: Pick<Pieza, 'clave' | 'estado'>): boolean {
  return esOpcional(p) && p.estado !== 'LISTO' && p.estado !== 'EN_CURSO';
}

/** Hay algo preparándose: vale la pena volver a preguntar. */
export function hayEnCurso(p: Preparacion | null): boolean {
  return !!p?.piezas.some((x) => x.estado === 'EN_CURSO');
}

/** Lo que dice la confirmación de «Aprobar y publicar», según la entrada de la campaña. */
export function textoConfirmar(dePago: boolean, sinLanding = false, sinFlyer = false, cobraElCrm = false): string {
  const base = dePago && cobraElCrm
    ? 'Se publicará el evento y se encenderá la inscripción por WhatsApp: cada persona recibe su código de pago y su entrada llega al pagar.'
    : dePago
      ? 'Se publicará el evento. La gente se inscribe pagando por su enlace; la inscripción por WhatsApp queda apagada.'
      : 'Se publicará el evento y se encenderá la inscripción por WhatsApp: el enlace empieza a inscribir desde ya.';
  const sin = [sinLanding ? 'landing' : '', sinFlyer ? 'flyer' : ''].filter(Boolean).join(' ni ');
  return sin ? `${base} Sin ${sin}: la gente entrará por el enlace de WhatsApp.` : base;
}

const SONDEO_MS = 5000;

@Component({
  selector: 'app-lista-publicar',
  imports: [RouterLink, Etiqueta, EnlaceWhatsApp],
  template: `
    <section class="lista" [attr.aria-label]="'Lista para publicar de ' + campana().nombre">
      <div class="cabecera">
        <h3>Lista para publicar</h3>
        @if (prep(); as p) {
          @if (p.publicada) {
            <app-etiqueta texto="Publicada" tono="ok" />
          } @else if (p.lista) {
            <app-etiqueta texto="Todo listo" tono="ok" />
          } @else {
            <span class="muted cuenta">{{ faltan() }}</span>
          }
        }
      </div>

      @if (cargando() && !prep()) {
        <p class="muted">Cargando lo que falta…</p>
      } @else if (errorCarga()) {
        <p class="caja mal">{{ errorCarga() }} <button type="button" class="enlace" (click)="cargar()">Reintentar</button></p>
      } @else if (prep(); as p) {
        <ul class="piezas">
          @for (pz of p.piezas; track pz.clave) {
            <li class="pieza" [attr.data-estado]="pz.estado" [attr.data-opcional]="sinHacer(pz) ? 'true' : null">
              <span class="signo" aria-hidden="true">{{ sinHacer(pz) ? '–' : estados[pz.estado].signo }}</span>
              <div class="cuerpo">
                <div class="linea">
                  <strong class="titulo" [title]="pz.titulo">{{ pz.titulo }}</strong>
                  @if (sinHacer(pz)) { <app-etiqueta texto="Opcional" tono="neutro" /> }
                  @else { <app-etiqueta [texto]="estados[pz.estado].texto" [tono]="estados[pz.estado].tono" /> }
                </div>
                @if (textoOpcional(pz) ?? pz.motivo; as motivo) { <p class="motivo">{{ motivo }}</p> }
                @if (pz.estado === 'EN_CURSO' && pz.borrador) {
                  <p class="muted avance" aria-live="polite">La IA va en: {{ pz.borrador.etapa ?? 'preparando' }}</p>
                }
                <div class="botones">
                  @switch (tipo(pz)) {
                    @case ('landing') {
                      @if (pz.accion === 'SUBIR' || pz.accion === 'REINTENTAR') {
                        <label class="boton subir" [class.primary]="pz.estado === 'FALLIDO'" [class.ocupado]="ocupado() === pz.clave + ':subir'">
                          <input type="file" accept=".html,.htm,text/html" (change)="subir(pz, $event)"
                                 [disabled]="ocupado() !== null" />
                          {{ ocupado() === pz.clave + ':subir' ? 'Subiendo…' : 'Subir landing hecha afuera' }}
                        </label>
                        @if (pegando() !== pz.clave) {
                          <button type="button" class="boton" (click)="abrirPegar(pz.clave)" [disabled]="ocupado() !== null">
                            Pegar código</button>
                        } @else {
                          <div class="pegar">
                            <label class="campo">
                              <span class="etiqueta">Código de la página</span>
                              <textarea #codigo rows="8" wrap="off" spellcheck="false" autocomplete="off"
                                        [disabled]="ocupado() !== null"
                                        placeholder="Pega aquí todo el código: los &lt;style&gt;, el &lt;div&gt; y los &lt;script&gt;"
                                        (input)="hayCodigo.set(!!codigo.value.trim())"></textarea>
                            </label>
                            <p class="ayuda">En Systeme.io, abre el bloque de código de la página, selecciona todo (Ctrl+A),
                              cópialo y pégalo aquí.</p>
                            @if (aviso(); as a) {
                              <p class="aviso-pegar" role="status" [class.error]="a.malo">{{ a.texto }}</p>
                            }
                            <span class="botones">
                              <button type="button" class="boton primary" (click)="subirCodigo(pz, codigo)"
                                      [disabled]="!hayCodigo() || ocupado() !== null">
                                {{ ocupado() === pz.clave + ':subir' ? 'Subiendo…' : 'Subir el código' }}</button>
                              <button type="button" class="boton" (click)="cerrarPegar()" [disabled]="ocupado() !== null">
                                Cancelar</button>
                            </span>
                          </div>
                        }
                      }
                      @if (pz.accion === 'REINTENTAR' && pz.borrador) {
                        <button type="button" (click)="reintentar(pz)" [disabled]="ocupado() === pz.clave">
                          {{ ocupado() === pz.clave ? 'Reintentando…' : 'Reintentar con IA' }}</button>
                      }
                      @if (pz.accion === 'APROBAR' || pz.accion === 'ARREGLAR') {
                        <a class="boton primary" [routerLink]="['/variantes', landingDe(pz)]">
                          {{ pz.accion === 'APROBAR' ? 'Revisar y aprobar' : 'Arreglar' }}</a>
                      }
                      @if (pz.estado === 'LISTO') {
                        <a class="boton" [routerLink]="['/variantes', landingDe(pz)]">Ver</a>
                        @if (enlaceDe(pz); as enlace) {
                          <button type="button" (click)="copiar(enlace, pz.clave)" [attr.title]="enlace">
                            {{ copiado() === pz.clave ? 'Copiado ✓' : 'Copiar enlace del anuncio' }}</button>
                        }
                      }
                    }
                    @case ('flyer') {
                      @if (pz.accion === 'REINTENTAR' && pz.borrador) {
                        <button type="button" (click)="reintentar(pz)" [disabled]="ocupado() === pz.clave">
                          {{ ocupado() === pz.clave ? 'Reintentando…' : 'Reintentar con IA' }}</button>
                      }
                      @if (pz.estado !== 'EN_CURSO') {
                        <a class="boton" [class.primary]="pz.estado !== 'LISTO'" [routerLink]="['/campanas', campana().id, 'flyer']">
                          {{ pz.estado === 'LISTO' ? 'Ver el flyer' : pz.accion === 'APROBAR' ? 'Elegir versión' : 'Hacer el flyer' }}</a>
                      }
                    }
                    @case ('grupo') {
                      @if (pz.accion === 'ELEGIR_GRUPO') {
                        <button type="button" (click)="irAGrupo.emit()">Elegir grupo</button>
                      }
                    }
                    @case ('enlace') {
                      @if (pz.estado === 'LISTO') {
                        <button type="button" (click)="verEnlace.set(!verEnlace())" [attr.aria-expanded]="verEnlace()">
                          {{ verEnlace() ? 'Ocultar enlace y QR' : 'Ver enlace y QR' }}</button>
                      }
                    }
                  }
                </div>
                @if (tipo(pz) === 'enlace' && verEnlace()) {
                  <div class="enlace-wa">
                    <app-enlace-whatsapp [codigo]="campana().codigo" [nombre]="campana().nombre"
                                         [saludoGuardado]="campana().saludoWa" titulo="Enlace de WhatsApp de la campaña"
                                         (guardar)="guardarSaludo.emit($event)" />
                  </div>
                }
              </div>
            </li>
          }
          <!-- La conversación propia del bot (spec 012): sin ella el bot responde como siempre y no bloquea. -->
          @if (bot(); as b) {
            <li class="pieza" data-pieza="conversacion-bot" [attr.data-estado]="!b.conConversacionPropia ? 'NINGUNA' : b.lista ? 'LISTO' : 'PENDIENTE'">
              <span class="signo" aria-hidden="true">{{ !b.conConversacionPropia ? '–' : b.lista ? '✓' : '•' }}</span>
              <div class="cuerpo">
                <div class="linea">
                  <strong class="titulo">Conversación del bot</strong>
                  @if (!b.conConversacionPropia) { <app-etiqueta texto="Como siempre" tono="neutro" /> }
                  @else if (b.lista) { <app-etiqueta texto="Lista" tono="ok" /> }
                  @else { <app-etiqueta texto="Falta" tono="aviso" /> }
                </div>
                @if (!b.conConversacionPropia) {
                  <p class="motivo">El bot responde como siempre. Si quieres, arma una conversación propia para esta campaña.</p>
                } @else if (!b.lista) {
                  @for (f of b.faltas.slice(0, 3); track $index) { <p class="motivo">{{ f.mensaje }}</p> }
                  @if (b.faltas.length > 3) { <p class="motivo">y {{ b.faltas.length - 3 }} cosas más.</p> }
                }
                <div class="botones">
                  <button type="button" [class.primary]="b.conConversacionPropia && !b.lista" (click)="irAConversacion.emit()">
                    {{ !b.conConversacionPropia ? 'Armar la conversación' : b.lista ? 'Ver la conversación' : 'Completar la conversación' }}</button>
                </div>
              </div>
            </li>
          }
          @for (n of creandoLanding(); track n) {
            <li class="pieza" data-estado="EN_CURSO">
              <span class="signo" aria-hidden="true">…</span>
              <div class="cuerpo"><div class="linea"><strong>{{ n }}</strong>
                <app-etiqueta texto="Creando…" tono="info" /></div></div>
            </li>
          }
        </ul>

        @if (variantesConCuenta().length) {
          <ul class="cuentas-anuncian" aria-label="Cuentas que anuncian esta campaña">
            @for (v of variantesConCuenta(); track v.id) {
              <li [attr.data-variante]="v.nombre">
                <strong>{{ v.nombre }}</strong> · {{ v.cuenta?.usuario }}
                <span class="muted">({{ v.cuenta?.marca || 'Sin asignar' }})</span> · código <code>{{ v.codigo }}</code>
              </li>
            }
          </ul>
        }

        <form class="otra" (submit)="$event.preventDefault(); otraLanding()">
          <label class="campo">
            <span class="etiqueta">Otra landing para otro anuncio</span>
            <input [value]="nombreOtra()" (input)="nombreOtra.set(valor($event))" maxlength="80"
                   placeholder="Nombre del anuncio (opcional), ej.: Anuncio TikTok" />
            <small class="muted">Tiene su propio enlace: así se sabe cuántos vinieron de cada anuncio.</small>
          </label>
          @if (cuentasQueAnuncian().length) {
            <label class="campo">
              <span class="etiqueta">Para la cuenta <span class="muted">(opcional)</span></span>
              <select id="otra-cuenta" [value]="cuentaOtra()" (change)="cuentaOtra.set(valor($event))">
                <option value="">Sin cuenta</option>
                @for (c of cuentasQueAnuncian(); track c.id) {
                  <option [value]="c.id">{{ c.usuario || c.nombre }} · {{ c.marcaNombre || 'Sin asignar' }}</option>
                }
              </select>
              <small class="muted">De cualquier marca. Misma landing, mismo formulario y mismo bot: el código distingue de qué cuenta vino cada registro.</small>
            </label>
          }
          <label class="ia"><input type="checkbox" [checked]="otraConIa()" (change)="otraConIa.set(marcado($event))" />
            Prepararla con IA</label>
          <button type="submit" [disabled]="ocupado() !== null">+ Otra landing</button>
        </form>

        @if (!p.publicada) {
          <div class="publicar">
            @if (confirmando()) {
              <div class="confirmar" role="group" aria-label="Confirmar publicación">
                <p>{{ textoConfirmar(p.dePago ?? campana().acceso === 'PAGO', sinLanding(p), sinFlyer(p), campana().modoCobro === 'CRM') }}</p>
                <span class="acciones">
                  <button type="button" class="primary" (click)="publicar(true)" [disabled]="publicando()">
                    {{ publicando() ? 'Publicando…' : 'Sí, publicar ahora' }}</button>
                  <button type="button" class="enlace" (click)="confirmando.set(false)" [disabled]="publicando()">Volver</button>
                </span>
              </div>
            } @else {
              <span class="acciones">
                <button type="button" class="primary grande" [attr.aria-disabled]="!p.lista" (click)="pedirPublicar(p)">
                  Aprobar y publicar</button>
                <button type="button" [attr.aria-disabled]="!p.lista" (click)="noPublicarTodavia(p)" [disabled]="publicando()">
                  No publicar todavía</button>
              </span>
              @if (!p.lista) { <small class="muted">Se activa cuando lo obligatorio esté listo; la landing y el flyer son opcionales.</small> }
            }
          </div>
        } @else {
          <p class="caja ok publicada">
            {{ campana().acceso === 'PAGO'
              ? (campana().modoCobro === 'CRM' ? 'Publicada. El enlace de WhatsApp inscribe y cada persona recibe su código de pago.'
                : 'Publicada. La gente se inscribe pagando por su enlace.')
              : 'Publicada. El enlace de WhatsApp ya inscribe.' }}</p>
        }
      }
      <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
    </section>
  `,
  styleUrl: './campanas.css',
  styles: `
    .lista { display: flex; flex-direction: column; gap: var(--e-3); }
    .cuenta { font-size: var(--fs-sm); }
    .piezas { list-style: none; margin: 0; padding: 0; border: 1px solid var(--borde); border-radius: var(--r-md); }
    .pieza { display: grid; grid-template-columns: 2rem minmax(0, 1fr); gap: var(--e-3); padding: var(--e-3); min-height: 3rem; }
    .pieza + .pieza { border-top: 1px solid var(--borde); }
    .signo { display: inline-grid; place-items: center; width: 1.75rem; height: 1.75rem; border-radius: 50%;
             font-weight: 700; background: var(--aviso-fondo); color: var(--aviso-texto);
             transition: background-color var(--t-normal) ease, color var(--t-normal) ease; }
    .pieza[data-estado='LISTO'] .signo { background: var(--ok-fondo); color: var(--ok-texto); }
    .pieza[data-opcional='true'] .signo { background: var(--superficie-2); color: var(--texto-sec); }
    .pieza[data-estado='EN_CURSO'] .signo { background: var(--info-fondo); color: var(--info-texto); }
    .pieza[data-estado='FALLIDO']:not([data-opcional='true']) .signo { background: var(--mal-fondo); color: var(--mal-texto); }
    .cuerpo { min-width: 0; display: flex; flex-direction: column; gap: var(--e-1); }
    .linea { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); min-width: 0; }
    .titulo { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 100%; }
    .motivo { font-size: var(--fs-sm); color: var(--texto-sec); max-width: 65ch; }
    .avance { font-size: var(--fs-sm); }
    .botones { display: flex; flex-wrap: wrap; gap: var(--e-2); margin-top: var(--e-1); }
    .botones:empty { display: none; }
    .boton { display: inline-flex; align-items: center; min-height: 2.5rem; padding: 0.4rem 0.9rem; border-radius: var(--r-sm);
             border: 1px solid var(--borde-fuerte); background: var(--superficie); color: var(--texto); text-decoration: none;
             font-weight: 550; cursor: pointer; }
    .boton.primary { background: var(--tinta); border-color: var(--tinta); color: var(--sobre-tinta); }
    .subir { position: relative; }
    .subir input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
    .subir.ocupado { opacity: 0.7; cursor: progress; }
    .pegar { flex-basis: 100%; display: flex; flex-direction: column; gap: var(--e-2); }
    .pegar textarea { width: 100%; min-height: 10rem; font-family: var(--mono, monospace); font-size: 0.8125rem; }
    .aviso-pegar { font-size: var(--fs-sm); font-weight: 550; }
    .aviso-pegar.error { color: var(--mal-texto); }
    .pegar .ayuda { font-size: var(--fs-sm); color: var(--texto-sec); max-width: 65ch; }
    .enlace-wa { margin-top: var(--e-2); padding: var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2); }
    .otra { display: flex; flex-wrap: wrap; align-items: flex-end; gap: var(--e-2) var(--e-3); padding: var(--e-3);
            border: 1px dashed var(--borde-fuerte); border-radius: var(--r-md); }
    .otra .campo { flex: 1 1 18rem; }
    .otra .ia { display: inline-flex; align-items: center; gap: var(--e-2); min-height: 2.5rem; font-size: var(--fs-sm); }
    .otra button { min-height: 2.5rem; }
    .publicar { display: flex; flex-direction: column; gap: var(--e-2); }
    .grande { min-height: 3rem; font-size: var(--fs-md); }
    /* La confirmación aparece en su sitio: ocasional, breve y desde casi su tamaño (R13 reglas 1, 5 y 7). */
    .confirmar { display: flex; flex-direction: column; gap: var(--e-2); padding: var(--e-3); border-radius: var(--r-md);
                 background: var(--acento-suave); animation: aparecer 180ms cubic-bezier(0.23, 1, 0.32, 1); }
    .publicada { animation: aparecer 240ms cubic-bezier(0.23, 1, 0.32, 1); }
    @keyframes aparecer { from { opacity: 0; transform: scale(0.97); } to { opacity: 1; transform: none; } }
    @media (prefers-reduced-motion: reduce) {
      .confirmar, .publicada { animation-name: aparecer-quieto; }
      @keyframes aparecer-quieto { from { opacity: 0; } to { opacity: 1; } }
    }
    @media (hover: hover) and (pointer: fine) {
      .boton:hover { border-color: var(--tinta); }
    }
    .boton:active, .otra button:active { transform: scale(0.97); }
  `,
})
export class ListaPublicar {
  private readonly api = inject(CampanasApi);
  private readonly recorridos = inject(RecorridosApi);
  private readonly marcas = inject(MarcasApi);

  readonly campana = input.required<Campana>();
  /** Cambió algo que la página debe volver a leer (una landing nueva, la campaña publicada). */
  readonly cambio = output<void>();
  readonly guardarSaludo = output<string | null>();
  /** Se pidió ir a «Conversación del bot» de esta campaña. */
  readonly irAConversacion = output<void>();
  /** Sube cuando la conversación del bot cambió: se vuelve a mirar lo que falta. */
  readonly refrescoBot = input(0);
  /** Sube cuando se eligió otro grupo de WhatsApp: se vuelve a leer la lista. */
  readonly refrescoGrupo = input(0);
  /** Se pidió elegir el grupo de WhatsApp de esta campaña. */
  readonly irAGrupo = output<void>();

  protected readonly estados = ESTADOS;
  protected readonly landingDe = landingDe;
  protected readonly textoConfirmar = textoConfirmar;
  protected readonly sinHacer = sinHacer;
  protected readonly bot = signal<ConversacionBotValidacion | null>(null);
  protected readonly prep = signal<(Preparacion & { dePago?: boolean }) | null>(null);
  protected readonly cargando = signal(false);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly ocupado = signal<string | null>(null);
  protected readonly copiado = signal<string | null>(null);
  /** La pieza (landing) cuyo cuadro «Pegar código» está abierto. */
  protected readonly pegando = signal<string | null>(null);
  protected readonly hayCodigo = signal(false);
  protected readonly verEnlace = signal(false);
  protected readonly confirmando = signal(false);
  protected readonly publicando = signal(false);
  protected readonly nombreOtra = signal('');
  protected readonly otraConIa = signal(true);
  /** Las páginas y los Instagram desde los que se puede anunciar (spec 029, fase 2); vacío si no cargaron. */
  protected readonly cuentasQueAnuncian = signal<CuentaMeta[]>([]);
  protected readonly cuentaOtra = signal('');
  protected readonly variantesConCuenta = computed(() => (this.campana().variantes ?? []).filter((v) => !!v.cuenta));
  protected readonly creandoLanding = signal<string[]>([]);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);
  /** La misma clave en los reintentos de una misma publicación. */
  private clavePublicar: string | null = null;
  private temporizador: ReturnType<typeof setTimeout> | null = null;

  protected readonly faltan = computed(() => {
    const n = this.prep()?.piezas.filter((p) => p.estado !== 'LISTO' && p.clave !== 'evento' && p.clave !== 'bot' && p.clave !== 'grupo' && !esOpcional(p)).length ?? 0;
    return n === 1 ? 'Falta 1 cosa' : `Faltan ${n} cosas`;
  });

  constructor() {
    effect(() => {
      this.campana().id;
      untracked(() => void this.cargar());
    });
    effect(() => {
      this.refrescoBot();
      this.campana().id;
      untracked(() => void this.cargarBot());
    });
    effect(() => {
      if (this.refrescoGrupo() > 0) untracked(() => void this.cargar());
    });
    void this.marcas.cuentas().then(
      (r) => this.cuentasQueAnuncian.set(r.cuentas.filter((c) => (c.tipo === 'instagram' || c.tipo === 'facebook') && !estadoConProblema(c.estado))),
      () => undefined,
    );
    inject(DestroyRef).onDestroy(() => this.parar());
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  /** El texto de una pieza opcional sin hacer, o `null` si vale el motivo del servidor. */
  protected textoOpcional(p: Pieza): string | null {
    if (!sinHacer(p)) return null;
    if (p.clave === 'flyer') return p.accion === 'ARREGLAR' ? 'Sin flyer' : null;
    return p.accion === 'SUBIR' || p.accion === 'REINTENTAR'
      ? `Sin landing: la gente entrará por el enlace de WhatsApp.${p.estado === 'FALLIDO' && p.motivo ? ' ' + p.motivo : ''}`
      : null;
  }

  protected sinLanding(p: Preparacion): boolean {
    return !p.piezas.some((x) => x.clave.startsWith('landing') && x.estado === 'LISTO');
  }

  protected sinFlyer(p: Preparacion): boolean {
    return !p.piezas.some((x) => x.clave === 'flyer' && x.estado === 'LISTO');
  }

  protected tipo(p: Pieza): 'landing' | 'flyer' | 'enlace' | 'grupo' | 'otro' {
    if (p.clave.startsWith('landing')) return 'landing';
    return p.clave === 'flyer' || p.clave === 'enlace' || p.clave === 'grupo' ? p.clave : 'otro';
  }

  /** El link del anuncio de la landing de una pieza: su «Ruta URL» si la tiene; si no, `/l/<código>/`. */
  protected enlaceDe(p: Pieza): string | null {
    const id = landingDe(p);
    const v = this.campana().variantes.find((x) => x.id === id);
    return v ? enlaceDelAnuncio(v) : null;
  }

  async cargar(): Promise<void> {
    this.parar();
    this.cargando.set(true);
    try {
      this.prep.set(await this.api.preparacion(this.campana().id));
      this.errorCarga.set(null);
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudo cargar la lista para publicar.'));
    } finally {
      this.cargando.set(false);
    }
    // Solo se vuelve a preguntar mientras algo se prepara, y sin apilar consultas.
    if (hayEnCurso(this.prep())) this.temporizador = setTimeout(() => void this.cargar(), SONDEO_MS);
  }

  /** Si no se puede leer, el renglón no se muestra: la conversación del bot nunca bloquea la lista. */
  private async cargarBot(): Promise<void> {
    try {
      this.bot.set(await this.recorridos.validacion(this.campana().id));
    } catch {
      this.bot.set(null);
    }
  }

  private parar(): void {
    if (this.temporizador) clearTimeout(this.temporizador);
    this.temporizador = null;
  }

  protected async reintentar(p: Pieza): Promise<void> {
    if (!p.borrador) return;
    await this.hacer(p.clave, async () => {
      await this.api.reintentarBorrador(this.campana().id, p.borrador!.id);
      return 'Se volvió a pedir a la IA.';
    });
  }

  protected async subir(p: Pieza, evento: Event): Promise<void> {
    const entrada = evento.target as HTMLInputElement;
    const archivo = entrada.files?.[0];
    entrada.value = '';
    if (archivo) await this.subirArchivo(p, archivo);
  }

  protected abrirPegar(clave: string): void {
    this.pegando.set(clave);
    this.aviso.set(null);
    this.hayCodigo.set(false);
  }

  protected cerrarPegar(): void {
    this.pegando.set(null);
    this.hayCodigo.set(false);
  }

  /** El código copiado de Systeme.io se sube igual que un archivo. */
  protected async subirCodigo(p: Pieza, area: HTMLTextAreaElement): Promise<void> {
    const problema = errorDeCodigo(area.value);
    if (problema) {
      this.aviso.set({ texto: problema, malo: true });
      return;
    }
    const id = landingDe(p);
    if (await this.subirArchivo(p, new File([area.value], `${id ?? 'landing'}-pegado.html`, { type: 'text/html' }))) {
      this.cerrarPegar();
    }
  }

  /** `true` si se subió. La página final del CRM vuelve sin su registro ni su medición (el montaje los pone). */
  private async subirArchivo(p: Pieza, archivo: File): Promise<boolean> {
    const id = landingDe(p);
    if (!id) return false;
    const problema = errorDeArchivo(archivo);
    if (problema) {
      this.aviso.set({ texto: problema, malo: true });
      return false;
    }
    let subida = false;
    await this.hacer(p.clave + ':subir', async () => {
      try {
        const { html, quitado } = sinCodigoDelCrm(await archivo.text());
        await this.api.subirVersion(id, quitado ? new File([html], archivo.name, { type: 'text/html' }) : archivo);
      } catch (e) {
        throw new Error(errorDeSubida(e) ?? errorLegible(e, 'No se pudo subir la landing.'));
      }
      subida = true;
      return 'Landing subida: se está revisando.';
    });
    return subida;
  }

  protected async otraLanding(): Promise<void> {
    const nombre = this.nombreOtra().trim();
    const visible = nombre || 'Landing nueva';
    this.creandoLanding.update((l) => [...l, visible]);
    await this.hacer('otra', async () => {
      try {
        const v = await this.api.crearVariante(this.campana().id, {
          nombre: nombre || null,
          prepararConIA: this.otraConIa(),
          ...(this.cuentaOtra() ? { redCuentaId: this.cuentaOtra() } : {}),
        });
        this.nombreOtra.set('');
        this.cuentaOtra.set('');
        this.cambio.emit();
        return `«${v.nombre}» creada.${this.otraConIa() ? ' La IA la está preparando.' : ' Sube su página cuando la tengas.'}`;
      } finally {
        this.creandoLanding.update((l) => l.filter((x) => x !== visible));
      }
    });
  }

  protected pedirPublicar(p: Preparacion): void {
    if (!p.lista) {
      this.aviso.set({ texto: 'Todavía falta algo de la lista: resuélvelo primero.', malo: true });
      return;
    }
    this.clavePublicar ??= nuevaClave();
    this.confirmando.set(true);
  }

  protected async noPublicarTodavia(p: Preparacion): Promise<void> {
    if (!p.lista) {
      this.aviso.set({ texto: 'Todavía falta algo de la lista: resuélvelo primero.', malo: true });
      return;
    }
    await this.publicar(false);
  }

  protected async publicar(ahora: boolean): Promise<void> {
    const clave = ahora ? (this.clavePublicar ??= nuevaClave()) : nuevaClave();
    this.publicando.set(true);
    try {
      this.prep.set(await this.api.publicar(this.campana().id, ahora, clave));
      this.confirmando.set(false);
      this.clavePublicar = null;
      this.aviso.set({ texto: ahora ? 'Campaña publicada.' : 'Todo listo. Nada se ve todavía.', malo: false });
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({
        texto: e instanceof Conflicto ? e.message : errorLegible(e, 'No se pudo publicar. Vuelve a intentarlo.'),
        malo: true,
      });
      if (e instanceof Conflicto) {
        this.confirmando.set(false);
        void this.cargar();
      }
    } finally {
      this.publicando.set(false);
    }
  }

  protected async copiar(texto: string, clave: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(texto);
      this.copiado.set(clave);
    } catch {
      this.aviso.set({ texto: `No se pudo copiar: ${texto}`, malo: true });
    }
  }

  private async hacer(clave: string, op: () => Promise<string>): Promise<void> {
    this.ocupado.set(clave);
    try {
      this.aviso.set({ texto: await op(), malo: false });
      await this.cargar();
    } catch (e) {
      this.aviso.set({ texto: e instanceof Error && !(e instanceof Conflicto) && e.message ? e.message : errorLegible(e, 'No se pudo.'), malo: true });
    } finally {
      this.ocupado.set(null);
    }
  }
}
