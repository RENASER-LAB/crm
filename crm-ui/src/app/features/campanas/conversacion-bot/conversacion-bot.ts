import { Component, DestroyRef, ElementRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import type { RecorridoFlujo } from '../../../core/api/models';
import { Campana } from '../../../core/campanas/campanas-api';
import { errorLegible } from '../../../core/eventos/gestion-eventos';
import {
  ACCIONES,
  AccionTipo,
  CAMPOS,
  CampoDato,
  ConversacionBotCampana,
  ConversacionBotVersion,
  ErrorConversacion,
  MAX_BOTON,
  MAX_BOTON_LISTA,
  MAX_PASOS_SEGUIMIENTO,
  MAX_TEXTO,
  MAX_VARIANTES_SEGUIMIENTO,
  RecorridoDefinicion,
  RecorridoOpcion,
  RecorridoPaso,
  RecorridoSeguimientoPaso,
  RecorridosApi,
  TipoConversacion,
  accionesDe,
  avisosLocales,
  etapaLlana,
  idDeOpcion,
  iguales,
  marcadoresDe,
  maxBotones,
  queHace,
  seguimientoSugerido,
  tiempoLlano,
  vistaPrevia,
  vistaSeguimiento,
} from '../../../core/recorridos/recorridos-api';
import { PlantillasApi } from '../../../core/plantillas/plantillas-api';
import { formatoDia } from '../../../shared/fechas';
import { nuevoId } from '../../../shared/id';
import { Etiqueta } from '../../../shared/ui/etiqueta';
import { Automatizaciones } from './automatizaciones';

type EstadoGuardado = 'limpio' | 'pendiente' | 'guardando' | 'guardado' | 'error';

/** Cuánto se espera tras la última tecla antes de guardar el borrador solo. */
export const ESPERA_GUARDAR_MS = 900;

/** «15 oct» de un instante ISO. */
const DIA_MES = new Intl.DateTimeFormat('es-PE', { day: 'numeric', month: 'short' });

/** «Versión 3 · 15 oct · Ana · motivo». */
export function lineaDeVersion(v: Pick<ConversacionBotVersion, 'numero' | 'aprobadaEn' | 'aprobadaPor' | 'motivo'>): string {
  const d = new Date(v.aprobadaEn);
  const cuando = isNaN(d.getTime()) ? null : DIA_MES.format(d).replace('.', '');
  return ['Versión ' + v.numero, cuando, v.aprobadaPor, v.motivo?.trim() || null].filter(Boolean).join(' · ');
}

/** La versión a la que se vuelve: la que sigue hacia atrás de la que usa el bot, o `null` si no hay. */
export function versionAnterior(vs: readonly ConversacionBotVersion[]): ConversacionBotVersion | null {
  const actual = vs.find((v) => v.vigente);
  if (!actual) return null;
  return [...vs].filter((v) => v.numero < actual.numero).sort((a, b) => b.numero - a.numero)[0] ?? null;
}

/** Los datos de la campaña con que se llena la vista «como en WhatsApp». */
export function datosDeVista(c: Campana): Record<string, string | null> {
  const dia = [...(c.dias ?? [])].sort((a, b) => a.fecha.localeCompare(b.fecha))[0];
  const sede = (c.dias ?? []).find((d) => d.sede?.trim() || d.direccion?.trim());
  return {
    evento: c.nombre,
    fecha: dia ? formatoDia(dia.fecha) : null,
    hora: dia ? dia.inicio.slice(0, 5) : null,
    lugar: sede ? [sede.sede?.trim(), sede.direccion?.trim()].filter(Boolean).join(' · ') : null,
    como_llegar: c.comoLlegar ?? null,
    precio: c.precio != null ? `${c.moneda === 'USD' ? 'US$' : 'S/'} ${c.precio}` : null,
    quien_dirige: c.quienDirige ?? null,
    enlace_pago: c.enlacePago ?? null,
    enlace: dia?.enlaceVirtual?.trim() || null,
    grupo: null,
  };
}

/**
 * «Conversación del bot» dentro de la campaña (spec 012, historias 3 y 4): lo que el bot dice y los botones que
 * ofrece a quien entra por esta campaña. Se parte de una plantilla (gratuito o de pago), se cambian los textos y se
 * eligen las acciones de los botones de una lista cerrada. «Publicar cambios» la deja en uso desde el siguiente
 * mensaje; quien ya iba a la mitad termina con la que empezó. Todo se confirma aquí mismo, nunca con un cuadro del
 * navegador.
 *
 * Interacción (specs/011 R13): nada de lo frecuente se anima; el estado del guardado se dice con palabras.
 */
@Component({
  selector: 'app-conversacion-bot',
  imports: [Etiqueta, Automatizaciones],
  template: `
    <section class="conv" aria-labelledby="t-conv">
      <div class="cabecera">
        <h3 id="t-conv">Conversación del bot</h3>
        @if (flujo(); as f) {
          @if (f.versionVigente != null && !hayCambios()) {
            <app-etiqueta [texto]="'El bot usa la versión ' + f.versionVigente" tono="ok" />
          } @else if (f.versionVigente != null) {
            <app-etiqueta texto="Tiene cambios sin publicar" tono="aviso" />
          } @else if (def()) {
            <app-etiqueta texto="Todavía no la usa el bot" tono="aviso" />
          }
        }
      </div>

      @if (cargando() && !flujo()) {
        <p class="muted">Cargando la conversación del bot…</p>
      } @else if (errorCarga()) {
        <p class="caja mal">{{ errorCarga() }} <button type="button" class="enlace" (click)="cargar()">Reintentar</button></p>
      } @else if (!def()) {
        <div class="vacio">
          <p>Esta campaña no tiene una conversación propia: el bot responde como siempre. Si quieres que reciba a la
            gente con tus mensajes y botones, empieza con una plantilla y cámbiala a tu gusto.</p>
          <div class="acciones">
            @for (t of tipos; track t.tipo) {
              <button type="button" [class.primary]="t.tipo === sugerido()" [disabled]="creando() !== null" (click)="empezar(t.tipo)">
                {{ creando() === t.tipo ? 'Creando…' : t.boton }}</button>
            }
          </div>
          <small class="muted">Te sugerimos la de {{ sugerido() === 'PAGADO' ? 'pago' : 'evento gratuito' }}, porque así es esta campaña.</small>
        </div>
      } @else {
        <div class="pestanas" role="tablist" aria-label="Qué quieres editar">
          <button type="button" role="tab" id="tab-mensajes" [attr.aria-selected]="pestana() === 'mensajes'" [class.activa]="pestana() === 'mensajes'"
                  (click)="pestana.set('mensajes')">Mensajes</button>
          <button type="button" role="tab" id="tab-auto" [attr.aria-selected]="pestana() === 'automatizaciones'" [class.activa]="pestana() === 'automatizaciones'"
                  (click)="pestana.set('automatizaciones')">Automatizaciones</button>
        </div>

        @if (pestana() === 'automatizaciones') {
          <app-automatizaciones [campanaId]="campana().id" [flujos]="def()!.flujos ?? []" [tipo]="tipo()" [pasos]="def()!.pasos"
                                [faltas]="flujo()?.avisos ?? []" [guardando]="guardado() === 'pendiente' || guardado() === 'guardando'"
                                (cambio)="cambiarFlujos($event)" />
        } @else {
        <p class="muted ayuda">Estos son los mensajes que el bot manda, en orden. Cambia los textos y los botones; no se usa
          hasta que pulses «Publicar cambios».</p>

        @for (a of avisosGenerales(); track a) { <p class="caja aviso-paso" role="status">{{ a }}</p> }

        <ol class="pasos">
          @for (p of def()!.pasos; track p.id; let i = $index) {
            <li class="paso" [attr.data-paso]="p.id">
              <div class="paso-cab">
                <strong class="paso-titulo">{{ i + 1 }}. {{ p.titulo }}</strong>
                <span class="muted etapa">{{ etapaLlana(p.estado) }}</span>
              </div>

              @if (p.mensaje.texto !== undefined) {
                <label class="campo">
                  <span class="etiqueta">Mensaje</span>
                  <textarea [id]="'msg-' + p.id" rows="4" [value]="p.mensaje.texto" (input)="cambiarTexto(p, $event)"
                            [attr.aria-describedby]="'cnt-' + p.id"></textarea>
                </label>
                <div class="bajo-texto">
                  <span [id]="'cnt-' + p.id" class="num contador" [class.excede]="(p.mensaje.texto?.length ?? 0) > maxTexto">
                    {{ p.mensaje.texto?.length ?? 0 }} de {{ maxTexto }}</span>
                  <span class="insertar" role="group" aria-label="Insertar un dato de la campaña">
                    @for (m of marcadores(); track m.marca) {
                      <button type="button" class="chico" (mousedown)="$event.preventDefault()" (click)="insertar(p, m.marca)">
                        Insertar {{ m.texto }}</button>
                    }
                  </span>
                </div>
              } @else {
                <p class="plantilla">Este mensaje usa la plantilla de WhatsApp «{{ p.mensaje.plantilla }}», ya aprobada. Su texto no se cambia aquí.</p>
              }

              <div class="botones-paso">
                <span class="etiqueta">Botones</span>
                @for (o of p.opciones; track o.id) {
                  <div class="boton-fila">
                    <input class="b-texto" type="text" [value]="o.texto" [attr.maxlength]="topeBoton(p)" [attr.aria-label]="'Texto del botón ' + o.texto"
                           (input)="cambiarBoton(p, o, $event)" />
                    <select [attr.aria-label]="'Qué hace el botón ' + o.texto" (change)="cambiarAccion(p, o, $event)">
                      @for (a of acciones(); track a) {
                        <option [value]="a" [selected]="a === o.accion.tipo">{{ nombreAccion(a) }}</option>
                      }
                    </select>
                    @if (o.accion.tipo === 'IR_A_PASO') {
                      <select aria-label="A qué mensaje pasa" (change)="cambiarDestino(p, o, $event)">
                        <option value="" [selected]="!o.accion.paso">Elige un mensaje…</option>
                        @for (d of otrosPasos(p); track d.id) {
                          <option [value]="d.id" [selected]="d.id === o.accion.paso">{{ d.titulo }}</option>
                        }
                      </select>
                    }
                    @if (o.accion.tipo === 'DATO_EVENTO') {
                      <select aria-label="Qué dato da" (change)="cambiarCampo(p, o, $event)">
                        <option value="" [selected]="!o.accion.campo">Elige un dato…</option>
                        @for (c of campos; track c) {
                          <option [value]="c" [selected]="c === o.accion.campo">{{ campoLlano(c) }}</option>
                        }
                      </select>
                    }
                    <button type="button" class="chico peligro" (click)="quitarBoton(p, o)" [attr.aria-label]="'Quitar el botón ' + o.texto">Quitar</button>
                    <p class="que"><b>¿Qué hace?</b> {{ queHace(o, def()!.pasos) }}</p>
                  </div>
                } @empty {
                  <p class="muted">Este mensaje no tiene botones: la persona escribe con sus palabras.</p>
                }
                @if (p.opciones.length < maxBotones(p)) {
                  <button type="button" class="chico" (click)="agregarBoton(p)">+ Agregar un botón</button>
                } @else {
                  <small class="muted">WhatsApp admite hasta {{ maxBotones(p) }} botones en este mensaje.</small>
                }
              </div>

              @for (a of avisosDe(p); track a) { <p class="aviso-paso" role="status"><span aria-hidden="true">!</span> {{ a }}</p> }

              <button type="button" class="enlace ver-wa" [attr.aria-expanded]="verWa().has(p.id)" (click)="alternarWa(p.id)">
                {{ verWa().has(p.id) ? 'Ocultar cómo se ve' : 'Ver como en WhatsApp' }}</button>
              @if (verWa().has(p.id)) {
                <div class="wa" aria-label="Así lo vería la persona">
                  <p class="burbuja">{{ preview(p) }}</p>
                  @if (p.opciones.length) {
                    <ul class="wa-botones">@for (o of p.opciones; track o.id) { <li>{{ o.texto || '(sin texto)' }}</li> }</ul>
                  }
                </div>
              }
            </li>
          }
        </ol>

        <section class="seg" aria-labelledby="t-seg">
          <h4 id="t-seg">Seguimiento si no responde</h4>
          @if (def()!.seguimiento; as sg) {
            <label class="interruptor">
              <input type="checkbox" role="switch" [checked]="sg.activo" (change)="alternarSeguimiento($event)" />
              <span>Activo</span>
            </label>
            <small class="muted">Viene apagado hasta que Kelin confirme los textos.</small>
            <ol class="pasos-seg">
              @for (sp of sg.pasos; track $index; let i = $index) {
                <li class="paso-seg" [attr.data-seg]="i">
                  <strong class="tiempo">{{ tiempoLlano(sp.tras_minutos) }}</strong>
                  @if (sp.tipo === 'TEXTO') {
                    @for (v of sp.variantes ?? []; track $index; let j = $index) {
                      <div class="variante">
                        <textarea rows="2" [value]="v" [attr.aria-label]="'Texto ' + (j + 1) + ' del seguimiento de ' + tiempoLlano(sp.tras_minutos)"
                                  (input)="cambiarVariante(i, j, $event)"></textarea>
                        @if ((sp.variantes?.length ?? 0) > 1) {
                          <button type="button" class="chico peligro" (click)="quitarVariante(i, j)"
                                  [attr.aria-label]="'Quitar el texto ' + (j + 1) + ' de ' + tiempoLlano(sp.tras_minutos)">Quitar</button>
                        }
                      </div>
                    }
                    @if ((sp.variantes?.length ?? 0) < maxVariantes) {
                      <button type="button" class="chico" (click)="agregarVariante(i)">+ Otro texto</button>
                    }
                  } @else {
                    <label class="campo">
                      <span class="etiqueta">Plantilla de WhatsApp</span>
                      <select [attr.aria-label]="'Plantilla del seguimiento de ' + tiempoLlano(sp.tras_minutos)" (change)="cambiarPlantillaSeg(i, $event)">
                        @for (n of nombresPlantilla(sp); track n) {
                          <option [value]="n" [selected]="n === sp.plantilla">{{ n }}</option>
                        }
                      </select>
                    </label>
                  }
                  <div class="wa" aria-label="Así lo vería la persona">
                    @for (t of vistasSeg(sp); track $index) { <p class="burbuja">{{ t }}</p> }
                  </div>
                </li>
              }
            </ol>
          } @else {
            <p class="muted">Si la persona no responde, el bot le escribe de nuevo a los 15 min, 3 h, 20 h y a los días 2 y 4.</p>
            <div class="acciones"><button type="button" (click)="agregarSeguimiento()">Agregar seguimiento</button></div>
          }
        </section>

        }

        <div class="guardado" aria-live="polite">
          <span class="estado-guardado" [attr.data-estado]="guardado()">{{ textoGuardado() }}</span>
          @if (errorGuardado(); as e) { <span class="error">{{ e }}</span> }
        </div>

        @if (!confirmando()) {
          <div class="acciones">
            @if (esModelo()) {
              <small class="muted">Es el modelo de fábrica: los cambios se guardan solos y no se publican.</small>
            } @else {
              <button type="button" class="primary grande" [disabled]="!hayCambios() || publicando() || guardado() === 'guardando'"
                      (click)="confirmando.set('publicar')">Publicar cambios</button>
              @if (anterior(); as ant) {
                <button type="button" (click)="confirmando.set('volver')">Volver a la versión anterior</button>
              }
              @if (flujo()?.versionVigente != null) {
                <button type="button" class="enlace" (click)="confirmando.set('quitar')">Que el bot responda como siempre</button>
              }
            }
          </div>
          @if (!hayCambios() && flujo()?.versionVigente != null) {
            <small class="muted">No hay cambios nuevos que publicar.</small>
          }
        } @else {
          <div class="confirmar" role="group" aria-label="Confirmar">
            @switch (confirmando()) {
              @case ('publicar') {
                <p>Desde el siguiente mensaje, el bot usará esta conversación con quien entre por esta campaña. Quien ya va a la
                  mitad termina con la que empezó.</p>
                <label class="campo"><span class="etiqueta">Qué cambió (opcional)</span>
                  <input type="text" maxlength="300" [value]="motivo()" (input)="motivo.set(valor($event))" /></label>
                <span class="acciones">
                  <button type="button" class="primary" [disabled]="publicando()" (click)="publicar()">{{ publicando() ? 'Publicando…' : 'Sí, publicar' }}</button>
                  <button type="button" class="enlace" [disabled]="publicando()" (click)="cancelar()">Volver</button>
                </span>
              }
              @case ('volver') {
                <p>El bot volverá a usar la {{ anterior() ? lineaDeVersion(anterior()!) : 'versión anterior' }}. Tus cambios sin publicar se conservan.</p>
                <label class="campo"><span class="etiqueta">Por qué vuelves atrás</span>
                  <input type="text" maxlength="300" [value]="motivo()" (input)="motivo.set(valor($event))" /></label>
                <span class="acciones">
                  <button type="button" class="primary" [disabled]="publicando() || !motivoValido()" (click)="volver()">{{ publicando() ? 'Volviendo…' : 'Sí, volver a esa' }}</button>
                  <button type="button" class="enlace" [disabled]="publicando()" (click)="cancelar()">No</button>
                </span>
              }
              @case ('quitar') {
                <p>El bot dejará de usar estos mensajes en esta campaña y responderá como siempre. Las versiones quedan guardadas.</p>
                <label class="campo"><span class="etiqueta">Por qué lo quitas</span>
                  <input type="text" maxlength="300" [value]="motivo()" (input)="motivo.set(valor($event))" /></label>
                <span class="acciones">
                  <button type="button" class="primary" [disabled]="publicando() || !motivoValido()" (click)="quitar()">{{ publicando() ? 'Quitando…' : 'Sí, que responda como siempre' }}</button>
                  <button type="button" class="enlace" [disabled]="publicando()" (click)="cancelar()">No</button>
                </span>
              }
            }
          </div>
        }

        @if (faltasPublicar().length) {
          <ul class="caja mal faltas" role="alert">
            @for (f of faltasPublicar(); track $index) { <li>{{ f }}</li> }
          </ul>
        }

        @if (flujo()?.versiones?.length) {
          <div class="historial">
            <h4>Versiones publicadas</h4>
            <ul>
              @for (v of flujo()!.versiones; track v.numero) {
                <li [class.actual]="v.vigente">{{ lineaDeVersion(v) }}
                  @if (v.vigente) { <app-etiqueta texto="La que usa el bot" tono="ok" /> }</li>
              }
            </ul>
          </div>
        }

        @if (flujo()?.conteoPorEstado?.length) {
          <div class="conteo">
            <h4>Personas en esta conversación</h4>
            <ul>
              @for (c of flujo()!.conteoPorEstado; track c.estado) {
                <li><span>{{ etapaLlana(c.estado) }}</span>
                  <span class="num">{{ c.total }} {{ c.total === 1 ? 'persona' : 'personas' }}@if (c.abiertos) { · {{ c.abiertos }} en curso }</span></li>
              }
            </ul>
          </div>
        }
      }
      <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
    </section>
  `,
  styleUrl: '../campanas.css',
  styles: `
    .conv { display: flex; flex-direction: column; gap: var(--e-3); }
    .ayuda { margin: 0; max-width: 65ch; }
    .vacio { display: flex; flex-direction: column; gap: var(--e-3); padding: var(--e-3); border: 1px dashed var(--borde-fuerte); border-radius: var(--r-md); }
    .vacio p { margin: 0; max-width: 65ch; }
    .acciones { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .pestanas { display: flex; gap: var(--e-1); border-bottom: 1px solid var(--borde); }
    .pestanas button { min-height: 2.5rem; border: none; border-bottom: 2px solid transparent; border-radius: 0; background: transparent; font-weight: 600; color: var(--texto-sec); }
    .pestanas button.activa { color: var(--texto); border-bottom-color: var(--tinta); }
    .conv button:not(.enlace) { min-height: 2.5rem; }
    .conv .chico { min-height: 2.5rem; padding: 0.3rem 0.7rem; font-size: var(--fs-sm); }
    .grande { min-height: 3rem; font-size: var(--fs-md); }
    .pasos { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-3); }
    .paso { display: flex; flex-direction: column; gap: var(--e-2); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie); }
    .paso-cab { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-2); }
    .etapa { font-size: var(--fs-sm); }
    .campo { display: flex; flex-direction: column; gap: var(--e-1); }
    textarea, .b-texto, select, .confirmar input { font: inherit; min-height: 2.5rem; padding: 0.4rem 0.6rem; border: 1px solid var(--borde-fuerte);
      border-radius: var(--r-sm); background: var(--superficie); color: inherit; max-width: 100%; }
    textarea { width: 100%; resize: vertical; font-size: 1rem; }
    .bajo-texto { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .contador { font-size: var(--fs-sm); color: var(--texto-sec); }
    .contador.excede { color: var(--mal-texto); font-weight: 700; }
    .insertar { display: flex; flex-wrap: wrap; gap: var(--e-1); }
    .plantilla { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2); }
    .botones-paso { display: flex; flex-direction: column; align-items: flex-start; gap: var(--e-2); }
    .boton-fila { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); width: 100%; padding: var(--e-2); border-radius: var(--r-sm); background: var(--superficie-2); }
    .b-texto { flex: 1 1 11rem; min-width: 0; }
    .que { flex-basis: 100%; margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); }
    .peligro { color: var(--mal-texto); }
    .aviso-paso { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--aviso-fondo); color: var(--aviso-texto); font-size: var(--fs-sm); }
    .ver-wa { align-self: flex-start; min-height: 2.5rem; }
    .wa { display: flex; flex-direction: column; gap: var(--e-1); max-width: 22rem; padding: var(--e-3); border-radius: var(--r-md); background: var(--superficie-2); }
    .burbuja { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--superficie); border: 1px solid var(--borde); white-space: pre-wrap; overflow-wrap: anywhere; }
    .wa-botones { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-1); }
    .wa-botones li { text-align: center; padding: var(--e-2); border-radius: var(--r-sm); background: var(--superficie); border: 1px solid var(--borde); color: var(--acento); font-weight: 600; }
    .seg { display: flex; flex-direction: column; gap: var(--e-2); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie); }
    .seg h4 { margin: 0; font-size: var(--fs-md); }
    .interruptor { display: inline-flex; align-items: center; gap: var(--e-2); min-height: 2.5rem; font-weight: 600; }
    .interruptor input { width: 1.25rem; height: 1.25rem; }
    .pasos-seg { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-3); }
    .paso-seg { display: flex; flex-direction: column; align-items: flex-start; gap: var(--e-2); padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2);
                animation: aparecer 200ms cubic-bezier(0.23, 1, 0.32, 1); }
    .paso-seg .variante { display: flex; flex-wrap: wrap; align-items: flex-start; gap: var(--e-2); width: 100%; }
    .paso-seg textarea { flex: 1 1 14rem; min-width: 0; }
    .paso-seg .campo { width: 100%; }
    .tiempo { font-size: var(--fs-md); }
    @media (prefers-reduced-motion: reduce) { .paso-seg { animation-name: aparecer-quieto; } }
    .guardado { min-height: 1.5rem; display: flex; flex-wrap: wrap; gap: var(--e-2); font-size: var(--fs-sm); }
    .estado-guardado[data-estado='guardado'] { color: var(--ok-texto); }
    .estado-guardado { color: var(--texto-sec); }
    .confirmar { display: flex; flex-direction: column; gap: var(--e-2); padding: var(--e-3); border-radius: var(--r-md); background: var(--acento-suave);
                 animation: aparecer 180ms cubic-bezier(0.23, 1, 0.32, 1); }
    .confirmar p { margin: 0; max-width: 65ch; }
    @keyframes aparecer { from { opacity: 0; transform: scale(0.97); } to { opacity: 1; transform: none; } }
    @media (prefers-reduced-motion: reduce) {
      .confirmar { animation-name: aparecer-quieto; }
      @keyframes aparecer-quieto { from { opacity: 0; } to { opacity: 1; } }
    }
    .faltas { margin: 0; padding-left: var(--e-5); }
    .historial h4, .conteo h4 { margin: 0 0 var(--e-1); font-size: var(--fs-sm); }
    .historial ul, .conteo ul { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-1); font-size: var(--fs-sm); }
    .historial li { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .conteo li { display: flex; justify-content: space-between; gap: var(--e-3); padding: var(--e-1) 0; border-top: 1px solid var(--borde); }
    @media (hover: hover) and (pointer: fine) { .conv button:not(:disabled):hover { border-color: var(--tinta); } }
    .conv button:active { transform: scale(0.97); }
  `,
})
export class ConversacionBot {
  private readonly api = inject(RecorridosApi);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly plantillasApi = inject(PlantillasApi);

  readonly campana = input.required<Campana>();
  /** La campaña es un playbook de fábrica (spec 039): se edita su borrador, pero no se publica. */
  readonly esModelo = input(false);
  /** Cambió lo que usa el bot: la lista para publicar debe volver a mirar. */
  readonly cambio = output<void>();

  protected readonly tipos: { tipo: TipoConversacion; boton: string }[] = [
    { tipo: 'GRATUITO', boton: 'Empezar con la plantilla de evento gratuito' },
    { tipo: 'PAGADO', boton: 'Empezar con la plantilla de evento de pago' },
  ];
  protected readonly maxTexto = MAX_TEXTO;
  protected readonly maxVariantes = MAX_VARIANTES_SEGUIMIENTO;
  protected readonly tiempoLlano = tiempoLlano;
  protected readonly campos = Object.keys(CAMPOS) as CampoDato[];
  protected readonly etapaLlana = etapaLlana;
  protected readonly queHace = queHace;
  protected readonly maxBotones = maxBotones;
  protected readonly lineaDeVersion = lineaDeVersion;

  protected readonly flujo = signal<ConversacionBotCampana | null>(null);
  protected readonly def = signal<RecorridoDefinicion | null>(null);
  protected readonly cargando = signal(false);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly creando = signal<TipoConversacion | null>(null);
  protected readonly guardado = signal<EstadoGuardado>('limpio');
  protected readonly errorGuardado = signal<string | null>(null);
  protected readonly pestana = signal<'mensajes' | 'automatizaciones'>('mensajes');
  protected readonly confirmando = signal<'publicar' | 'volver' | 'quitar' | null>(null);
  protected readonly publicando = signal(false);
  protected readonly motivo = signal('');
  protected readonly faltasPublicar = signal<string[]>([]);
  protected readonly verWa = signal<Set<string>>(new Set());
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);
  /** Nombres de las plantillas aprobadas del número, para elegir en los pasos de seguimiento; `null` mientras no se piden. */
  protected readonly plantillasAprobadas = signal<string[] | null>(null);
  private pidioPlantillas = false;

  private temporizador: ReturnType<typeof setTimeout> | null = null;
  private guardandoAhora: Promise<void> | null = null;
  private cambiosPendientes = false;

  protected readonly tipo = computed<TipoConversacion>(() => this.def()?.tipo ?? this.flujo()?.tipo ?? this.sugerido());
  protected readonly sugerido = computed<TipoConversacion>(() => this.flujo()?.tipoSugerido ?? (this.campana().acceso === 'PAGO' ? 'PAGADO' : 'GRATUITO'));
  protected readonly marcadores = computed(() => marcadoresDe(this.tipo()));
  protected readonly acciones = computed(() => accionesDe(this.tipo()));
  protected readonly anterior = computed(() => versionAnterior(this.flujo()?.versiones ?? []));
  protected readonly motivoValido = computed(() => this.motivo().trim().length >= 3);

  /** Hay algo distinto de lo que usa el bot (o nada se usa todavía). */
  protected readonly hayCambios = computed(() => {
    const vigente = this.flujo()?.versiones.find((v) => v.vigente)?.definicion;
    return !!this.def() && !iguales(this.def(), vigente);
  });

  protected readonly textoGuardado = computed(() => {
    switch (this.guardado()) {
      case 'pendiente': return 'Cambios sin guardar…';
      case 'guardando': return 'Guardando…';
      case 'guardado': return 'Guardado';
      case 'error': return 'No se pudo guardar';
      default: return '';
    }
  });

  /** Lo que el servidor dice de todo el flujo (no de un paso). */
  protected readonly avisosGenerales = computed(() => (this.flujo()?.avisos ?? []).filter((a) => !a.paso).map((a) => a.mensaje));

  constructor() {
    effect(() => {
      this.campana().id;
      untracked(() => void this.cargar());
    });
    effect(() => {
      // Las plantillas se piden una sola vez, y solo si el seguimiento tiene algún paso de plantilla.
      const hay = this.def()?.seguimiento?.pasos.some((x) => x.tipo === 'PLANTILLA');
      if (hay) untracked(() => void this.cargarPlantillas());
    });
    inject(DestroyRef).onDestroy(() => {
      if (this.temporizador) clearTimeout(this.temporizador);
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected nombreAccion(a: AccionTipo): string {
    return ACCIONES[a].nombre;
  }

  protected campoLlano(c: CampoDato): string {
    const t = CAMPOS[c];
    return t.charAt(0).toUpperCase() + t.slice(1);
  }

  protected topeBoton(p: RecorridoPaso): number {
    return p.presentacion === 'LISTA' ? MAX_BOTON_LISTA : MAX_BOTON;
  }

  protected otrosPasos(p: RecorridoPaso): RecorridoPaso[] {
    return (this.def()?.pasos ?? []).filter((x) => x.id !== p.id && !x.alcanza_por_hecho);
  }

  protected preview(p: RecorridoPaso): string {
    return vistaPrevia(p.mensaje.texto ?? `[Plantilla de WhatsApp «${p.mensaje.plantilla}»]`, datosDeVista(this.campana()));
  }

  /** Lo que se ve al instante más lo que dice el servidor de ese paso, sin repetir. */
  protected avisosDe(p: RecorridoPaso): string[] {
    const delServidor = (this.flujo()?.avisos ?? []).filter((a) => a.paso === p.id).map((a) => a.mensaje);
    return [...new Set([...avisosLocales(p), ...delServidor])];
  }

  /** Los textos de la burbuja: cada variante, o la plantilla. */
  protected vistasSeg(sp: RecorridoSeguimientoPaso): string[] {
    const datos = datosDeVista(this.campana());
    return sp.tipo === 'TEXTO'
      ? (sp.variantes ?? []).map((v) => vistaSeguimiento(v, datos))
      : [`[Plantilla de WhatsApp «${sp.plantilla}»]`];
  }

  /** Las aprobadas del número y, si la elegida no está entre ellas, también esa, para no perderla. */
  protected nombresPlantilla(sp: RecorridoSeguimientoPaso): string[] {
    const n = new Set(this.plantillasAprobadas() ?? []);
    if (sp.plantilla) n.add(sp.plantilla);
    return [...n];
  }

  private async cargarPlantillas(): Promise<void> {
    if (this.pidioPlantillas) return;
    this.pidioPlantillas = true;
    try {
      this.plantillasAprobadas.set((await this.plantillasApi.listar()).filter((p) => p.estado === 'APROBADA').map((p) => p.nombre));
    } catch {
      this.plantillasAprobadas.set([]); // se sigue viendo la elegida
    }
  }

  protected alternarWa(id: string): void {
    this.verWa.update((s) => {
      const n = new Set(s);
      if (!n.delete(id)) n.add(id);
      return n;
    });
  }

  // ------------------------------------------------------------------ cargar y empezar

  async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      this.poner(await this.api.flujo(this.campana().id));
      this.errorCarga.set(null);
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudo cargar la conversación del bot.'));
    } finally {
      this.cargando.set(false);
    }
  }

  /** Lo que mandó el servidor pasa a ser lo que se edita: el borrador, o la que usa el bot. */
  private poner(f: ConversacionBotCampana): void {
    this.flujo.set(f);
    const base = f.borrador ?? f.versiones.find((v) => v.vigente)?.definicion ?? null;
    this.def.set(base ? (structuredClone(base) as RecorridoDefinicion) : null);
    this.guardado.set('limpio');
    this.errorGuardado.set(null);
  }

  protected async empezar(tipo: TipoConversacion): Promise<void> {
    this.creando.set(tipo);
    try {
      this.poner(await this.api.crearDesdePlantilla(this.campana().id, tipo, nuevoId()));
      this.aviso.set({ texto: 'Listo: cambia lo que quieras. El bot no la usa hasta que la publiques.', malo: false });
    } catch (e) {
      if (e instanceof ErrorConversacion && e.actual) {
        this.poner(e.actual);
        this.aviso.set({ texto: 'Esta campaña ya tenía una conversación: se cargó.', malo: false });
      } else {
        this.aviso.set({ texto: errorTexto(e, 'No se pudo crear desde la plantilla.'), malo: true });
      }
    } finally {
      this.creando.set(null);
    }
  }

  // ------------------------------------------------------------------ edición

  /** Aplica un cambio a una copia de la definición y programa el guardado del borrador. */
  private editar(fn: (d: RecorridoDefinicion) => void): void {
    const d = structuredClone(this.def()!) as RecorridoDefinicion;
    fn(d);
    this.def.set(d);
    this.cambiosPendientes = true;
    this.faltasPublicar.set([]);
    this.guardado.set('pendiente');
    if (this.temporizador) clearTimeout(this.temporizador);
    this.temporizador = setTimeout(() => void this.guardar(), ESPERA_GUARDAR_MS);
  }

  protected cambiarTexto(p: RecorridoPaso, e: Event): void {
    const t = (e.target as HTMLTextAreaElement).value;
    this.editar((d) => (this.paso(d, p).mensaje = { texto: t }));
  }

  protected insertar(p: RecorridoPaso, marca: string): void {
    const area = this.host.nativeElement.querySelector<HTMLTextAreaElement>(`#msg-${p.id}`);
    const actual = p.mensaje.texto ?? '';
    const ini = area?.selectionStart ?? actual.length;
    const fin = area?.selectionEnd ?? actual.length;
    const dato = `{{${marca}}}`;
    const nuevo = actual.slice(0, ini) + dato + actual.slice(fin);
    this.editar((d) => (this.paso(d, p).mensaje = { texto: nuevo }));
    if (area) {
      area.value = nuevo;
      area.focus();
      area.setSelectionRange(ini + dato.length, ini + dato.length);
    }
  }

  protected cambiarBoton(p: RecorridoPaso, o: RecorridoOpcion, e: Event): void {
    const t = (e.target as HTMLInputElement).value;
    this.editar((d) => (this.opcion(d, p, o).texto = t));
  }

  protected cambiarAccion(p: RecorridoPaso, o: RecorridoOpcion, e: Event): void {
    const tipo = (e.target as HTMLSelectElement).value as AccionTipo;
    this.editar((d) => {
      const op = this.opcion(d, p, o);
      op.accion = { tipo };
      if (tipo === 'DATO_EVENTO') op.accion.campo = 'fecha';
      if (tipo === 'IR_A_PASO') op.accion.paso = this.otrosPasos(p)[0]?.id;
    });
  }

  protected cambiarDestino(p: RecorridoPaso, o: RecorridoOpcion, e: Event): void {
    const paso = (e.target as HTMLSelectElement).value;
    this.editar((d) => (this.opcion(d, p, o).accion = { tipo: 'IR_A_PASO', ...(paso ? { paso } : {}) }));
  }

  protected cambiarCampo(p: RecorridoPaso, o: RecorridoOpcion, e: Event): void {
    const campo = (e.target as HTMLSelectElement).value as CampoDato | '';
    this.editar((d) => (this.opcion(d, p, o).accion = { tipo: 'DATO_EVENTO', ...(campo ? { campo } : {}) }));
  }

  protected quitarBoton(p: RecorridoPaso, o: RecorridoOpcion): void {
    this.editar((d) => (this.paso(d, p).opciones = this.paso(d, p).opciones.filter((x) => x.id !== o.id)));
  }

  protected agregarBoton(p: RecorridoPaso): void {
    this.editar((d) => {
      const q = this.paso(d, p);
      q.opciones = [...q.opciones, { id: idDeOpcion(q), texto: 'Hablar con una persona', accion: { tipo: 'DERIVAR' } }];
    });
  }

  // ------------------------------------------------------------------ automatizaciones (spec 039)

  /** Sin flujos, el bloque no existe: la definición, su huella y el bot quedan como antes. */
  protected cambiarFlujos(flujos: RecorridoFlujo[]): void {
    this.editar((d) => {
      if (flujos.length) d.flujos = flujos;
      else delete d.flujos;
    });
  }

  // ------------------------------------------------------------------ seguimiento si no responde

  protected agregarSeguimiento(): void {
    this.editar((d) => (d.seguimiento = seguimientoSugerido()));
  }

  protected alternarSeguimiento(e: Event): void {
    const activo = (e.target as HTMLInputElement).checked;
    this.editar((d) => { if (d.seguimiento) d.seguimiento.activo = activo; });
  }

  private pasoSeg(d: RecorridoDefinicion, i: number): RecorridoSeguimientoPaso {
    return d.seguimiento!.pasos.slice(0, MAX_PASOS_SEGUIMIENTO)[i];
  }

  protected cambiarVariante(i: number, j: number, e: Event): void {
    const t = (e.target as HTMLTextAreaElement).value;
    this.editar((d) => (this.pasoSeg(d, i).variantes![j] = t));
  }

  protected agregarVariante(i: number): void {
    this.editar((d) => {
      const sp = this.pasoSeg(d, i);
      if ((sp.variantes?.length ?? 0) < MAX_VARIANTES_SEGUIMIENTO) sp.variantes = [...(sp.variantes ?? []), ''];
    });
  }

  protected quitarVariante(i: number, j: number): void {
    this.editar((d) => {
      const sp = this.pasoSeg(d, i);
      if ((sp.variantes?.length ?? 0) > 1) sp.variantes = sp.variantes!.filter((_, k) => k !== j);
    });
  }

  protected cambiarPlantillaSeg(i: number, e: Event): void {
    const n = (e.target as HTMLSelectElement).value;
    this.editar((d) => (this.pasoSeg(d, i).plantilla = n));
  }

  private paso(d: RecorridoDefinicion, p: RecorridoPaso): RecorridoPaso {
    return d.pasos.find((x) => x.id === p.id)!;
  }

  private opcion(d: RecorridoDefinicion, p: RecorridoPaso, o: RecorridoOpcion): RecorridoOpcion {
    return this.paso(d, p).opciones.find((x) => x.id === o.id)!;
  }

  // ------------------------------------------------------------------ guardar

  /** Guarda el borrador; si hubo más cambios mientras tanto, vuelve a programar. */
  protected guardar(): Promise<void> {
    if (this.temporizador) clearTimeout(this.temporizador);
    this.temporizador = null;
    if (this.guardandoAhora) return this.guardandoAhora;
    if (!this.cambiosPendientes || !this.def()) return Promise.resolve();
    this.guardandoAhora = (async () => {
      this.cambiosPendientes = false;
      this.guardado.set('guardando');
      this.errorGuardado.set(null);
      const enviado = this.def()!;
      try {
        const f = await this.api.guardarBorrador(this.campana().id, this.flujo()?.borradorRevision ?? 0, enviado, nuevoId());
        // Solo la revisión y los avisos: el texto que se está escribiendo no se pisa.
        this.flujo.set({ ...f, versiones: f.versiones ?? this.flujo()?.versiones ?? [] });
        this.guardado.set(this.cambiosPendientes ? 'pendiente' : 'guardado');
      } catch (e) {
        if (e instanceof ErrorConversacion && e.status === 409 && e.actual) {
          this.poner(e.actual);
          this.cambiosPendientes = false;
          this.aviso.set({ texto: 'Otra persona cambió esta conversación antes. Se cargó lo último.', malo: true });
        } else {
          this.cambiosPendientes = true;
          this.guardado.set('error');
          this.errorGuardado.set(errorTexto(e, 'No se pudo guardar. Tus cambios siguen aquí.'));
        }
      } finally {
        this.guardandoAhora = null;
      }
      if (this.cambiosPendientes && this.guardado() === 'pendiente') await this.guardar();
    })();
    return this.guardandoAhora;
  }

  // ------------------------------------------------------------------ publicar, volver y quitar

  protected cancelar(): void {
    this.confirmando.set(null);
    this.motivo.set('');
  }

  protected async publicar(): Promise<void> {
    this.publicando.set(true);
    this.faltasPublicar.set([]);
    try {
      await this.guardar();
      if (this.guardado() === 'error') return;
      const v = await this.api.publicar(this.campana().id, this.motivo().trim() || null, nuevoId());
      this.poner(await this.api.flujo(this.campana().id));
      this.cancelar();
      this.aviso.set({ texto: `Publicada: la versión ${v.numero} es la que usa el bot desde el siguiente mensaje.`, malo: false });
      this.cambio.emit();
    } catch (e) {
      if (e instanceof ErrorConversacion && e.status === 422) {
        this.faltasPublicar.set(e.faltas.length ? e.faltas.map((f) => f.mensaje) : [e.message]);
        this.confirmando.set(null);
        void this.cargarAvisos();
      } else if (e instanceof ErrorConversacion && e.codigo === 'sin_cambios') {
        this.aviso.set({ texto: 'No hay cambios nuevos que publicar.', malo: false });
        this.cancelar();
      } else {
        this.aviso.set({ texto: errorTexto(e, 'No se pudo publicar. Vuelve a intentarlo.'), malo: true });
      }
    } finally {
      this.publicando.set(false);
    }
  }

  /** Pide de nuevo los avisos por paso sin pisar lo que se está editando. */
  private async cargarAvisos(): Promise<void> {
    try {
      const f = await this.api.flujo(this.campana().id);
      this.flujo.update((a) => (a ? { ...a, avisos: f.avisos } : f));
    } catch {
      /* los avisos locales ya se ven */
    }
  }

  protected async volver(): Promise<void> {
    const ant = this.anterior();
    if (!ant) return;
    this.publicando.set(true);
    try {
      this.poner(await this.api.volverA(this.campana().id, ant.numero, this.motivo().trim(), nuevoId()));
      this.cancelar();
      this.aviso.set({ texto: `Listo: el bot vuelve a usar la versión ${ant.numero}.`, malo: false });
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({ texto: errorTexto(e, 'No se pudo volver a la versión anterior.'), malo: true });
    } finally {
      this.publicando.set(false);
    }
  }

  protected async quitar(): Promise<void> {
    this.publicando.set(true);
    try {
      await this.api.quitar(this.campana().id, this.motivo().trim(), nuevoId());
      this.cancelar();
      await this.cargar();
      this.aviso.set({ texto: 'Listo: en esta campaña el bot responde como siempre.', malo: false });
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({ texto: errorTexto(e, 'No se pudo quitar la conversación.'), malo: true });
    } finally {
      this.publicando.set(false);
    }
  }
}

function errorTexto(e: unknown, respaldo: string): string {
  return e instanceof ErrorConversacion ? e.message : errorLegible(e, respaldo);
}
