import { Component, computed, inject, signal } from '@angular/core';
import {
  ACCIONES,
  AccionBot,
  BotonBot,
  LIMITES,
  MenuBot,
  RespuestaBot,
  RespuestaGuardar,
  RespuestasBotApi,
  agregarDisparadores,
  botonesParaGuardar,
  cuerpoRespuesta,
  largo,
  respuestaVacia,
  saludoCon,
  validarMenu,
  validarRespuesta,
  vistaPrevia,
} from '../../core/bot/respuestas-bot';
import { EventoAdminResumen, GestionEventos, errorLegible } from '../../core/eventos/gestion-eventos';
import { Campana, CampanasApi } from '../../core/campanas/campanas-api';
import { ActivatedRoute } from '@angular/router';
import { RespuestaRedactada, aplicarRedaccion, erroresDeMarcadores, marcadores, trozos } from '../../core/ia/asistente-ia';
import { FlujosEvento } from './flujos-evento';
import { InterruptorBot } from './interruptor-bot';
import { RedactarIa } from './redactar-ia';
import { VistaWhatsApp } from './vista-whatsapp';

/**
 * `/bot`: lo que contesta el bot de WhatsApp, sin pasar por Meta.
 *
 * Arriba el menú de bienvenida (lo primero que ve quien escribe); abajo las respuestas «si
 * preguntan por X, responde Y», generales o de un evento. Cada una se ve como le llegará a la
 * persona, con sus botones.
 *
 * Nada de `confirm()`: borrar o volver al menú de fábrica se confirma en la misma fila, que en el
 * celular no tapa la pantalla ni se pulsa sin querer.
 */

type MenuBorrador = Pick<MenuBot, 'saludo' | 'opciones'>;

interface Edicion {
  /** `null`: es nueva. */
  id: string | null;
  datos: RespuestaGuardar;
}

interface Aviso {
  texto: string;
  malo: boolean;
}

const BOTON_NUEVO: BotonBot = { titulo: '', accion: 'MENU', destino: null };

/** Con quién se muestra la vista previa del saludo. */
export const NOMBRE_DE_EJEMPLO = 'Ana';

@Component({
  selector: 'app-bot-page',
  imports: [VistaWhatsApp, RedactarIa, FlujosEvento, InterruptorBot],
  template: `
    <header class="page-head">
      <h1>Bot de WhatsApp</h1>
      <p class="muted intro">Lo que el bot contesta cuando alguien escribe. Son mensajes con botones: no necesitan
        aprobación de Meta y salen al momento.</p>
    </header>

    <app-interruptor-bot />

    @if (cargando()) {
      <p class="card vacio">Cargando…</p>
    } @else if (errorCarga()) {
      <p class="card vacio error">{{ errorCarga() }}</p>
    } @else {
      <!-- ============================== Menú -->
      <section class="card seccion" aria-labelledby="t-menu">
        <div class="cabecera">
          <h2 id="t-menu">Menú de bienvenida</h2>
          @if (menuPorDefecto()) { <span class="badge">El que trae el CRM</span> }
        </div>
        <p class="muted ayuda">Lo primero que ve quien le escribe al bot, con sus opciones para tocar.</p>

        <div class="dos-columnas">
          <div class="formulario">
            <label class="campo">
              <span class="etiqueta">Saludo</span>
              <textarea rows="3" [value]="menu().saludo" (input)="cambiarSaludo(valor($event))"></textarea>
              <small class="muted">Escribe <code>{{ '{' }}nombre{{ '}' }}</code> pegado a la palabra anterior donde quieras el
                nombre de la persona: «¡Hola{{ '{' }}nombre{{ '}' }}!» sale «¡Hola Ana!», o «¡Hola!» si no sabemos cómo se llama.
                <span class="contador" [class.error]="largo(menu().saludo) > limites.texto">{{ largo(menu().saludo) }}/{{ limites.texto }}</span></small>
            </label>

            <fieldset class="botones">
              <legend class="etiqueta">Opciones ({{ menu().opciones.length }}/{{ limites.opcionesDelMenu }})</legend>
              @for (o of menu().opciones; track $index; let i = $index, primero = $first, ultimo = $last) {
                <div class="boton-fila">
                  <input [value]="o.titulo" (input)="cambiarOpcion(i, 'titulo', valor($event))"
                         [attr.aria-label]="'Texto de la opción ' + (i + 1)" placeholder="Texto del botón" />
                  <span class="contador" [class.error]="largo(o.titulo) > limites.tituloBoton">{{ largo(o.titulo) }}/{{ limites.tituloBoton }}</span>
                  <select (change)="cambiarOpcion(i, 'accion', valor($event))"
                          [attr.aria-label]="'Qué hace la opción ' + (i + 1)">
                    @for (a of acciones; track a.valor) { <option [value]="a.valor" [selected]="a.valor === o.accion">{{ a.etiqueta }}</option> }
                  </select>
                  @if (o.accion === 'RESPUESTA') {
                    <select (change)="cambiarOpcion(i, 'destino', valor($event))"
                            [attr.aria-label]="'Respuesta que muestra la opción ' + (i + 1)">
                      <option value="">Elige una respuesta…</option>
                      @for (r of generales(); track r.id) { <option [value]="r.id" [selected]="r.id === o.destino">{{ r.titulo }}</option> }
                    </select>
                  }
                  <span class="mover">
                    <button type="button" class="icono" (click)="moverOpcion(i, -1)" [disabled]="primero" aria-label="Subir">↑</button>
                    <button type="button" class="icono" (click)="moverOpcion(i, 1)" [disabled]="ultimo" aria-label="Bajar">↓</button>
                    <button type="button" class="icono peligro" (click)="quitarOpcion(i)" aria-label="Quitar opción">✕</button>
                  </span>
                </div>
              }
              @if (menu().opciones.length < limites.opcionesDelMenu) {
                <button type="button" class="agregar" (click)="agregarOpcion()">+ Añadir opción</button>
              }
              <small class="muted">Hasta 3 opciones salen como botones; con más, WhatsApp las muestra en una lista
                que se abre con «Ver opciones». Las opciones que muestran otra respuesta solo pueden usar respuestas generales.</small>
            </fieldset>

            @if (erroresMenu().length) {
              <ul class="errores error" role="alert">
                @for (e of erroresMenu(); track e) { <li>{{ e }}</li> }
              </ul>
            }
            <div class="acciones">
              <button type="button" class="primary" (click)="guardarMenu()" [disabled]="!menuCambiado() || guardandoMenu()">
                {{ guardandoMenu() ? 'Guardando…' : 'Guardar menú' }}
              </button>
              @if (!menuPorDefecto()) {
                @if (confirmandoRestablecer()) {
                  <span class="confirmar" role="group" aria-label="Confirmar">
                    ¿Volver al menú que trae el CRM?
                    <button type="button" class="peligro-lleno" (click)="restablecerMenu()">Sí, volver</button>
                    <button type="button" class="enlace" (click)="confirmandoRestablecer.set(false)">No</button>
                  </span>
                } @else {
                  <button type="button" class="enlace" (click)="confirmandoRestablecer.set(true)">Volver al de fábrica</button>
                }
              }
              <span class="aviso" aria-live="polite">
                @if (avisoMenu(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }
              </span>
            </div>
          </div>

          <div class="previa">
            <span class="etiqueta">Así lo ve {{ nombreEjemplo }}</span>
            <app-vista-whatsapp [vista]="previaMenu()" />
          </div>
        </div>
      </section>

      <!-- ============================== Respuestas -->
      <section class="card seccion" aria-labelledby="t-respuestas">
        <div class="cabecera">
          <h2 id="t-respuestas">Respuestas</h2>
          <label class="filtro">
            <span class="sr-only">Para quién</span>
            <select (change)="elegirFiltro(valor($event))">
              <option value="" [selected]="!filtro()">Generales (para todos)</option>
              @for (e of eventos(); track e.id) { <option [value]="e.id" [selected]="e.id === filtro()">{{ e.nombre }}</option> }
            </select>
          </label>
        </div>
        @if (filtro()) {
          <div class="ruta" role="group" aria-label="Ruta de">
            <span class="etiqueta">Ruta de</span>
            <button type="button" class="chip" [class.activo]="!rutaCampana()" [attr.aria-pressed]="!rutaCampana()"
                    (click)="elegirRuta(false)">Evento</button>
            <button type="button" class="chip" [class.activo]="rutaCampana()" [attr.aria-pressed]="rutaCampana()"
                    (click)="elegirRuta(true)" [disabled]="campanas().length === 0"
                    [title]="campanas().length ? '' : 'Este evento no tiene campañas activas'">Campaña</button>
            @if (rutaCampana()) {
              <select (change)="elegirCampana(valor($event))" aria-label="Campaña">
                <option value="" [selected]="!campanaId()">Elige la campaña…</option>
                @for (c of campanas(); track c.id) { <option [value]="c.id" [selected]="c.id === campanaId()">{{ c.nombre }}</option> }
              </select>
            }
          </div>
        }
        <p class="muted ayuda">
          @if (campanaId()) {
            Solo para quien llega por esta campaña, si su ruta está activa. Van antes que las del evento y las generales.
          } @else if (filtro()) {
            Solo para quien escribe por este evento. Van antes que las generales.
          } @else {
            Valen para cualquiera que escriba. Si alguien escribe una de sus palabras, el bot manda la respuesta.
          }
        </p>

        @if (filtro() && (!rutaCampana() || campanaId())) {
          <app-flujos-evento [eventoId]="filtro()" [campanaId]="campanaId() || null" [respuestas]="delGrupo()"
                             [generales]="generales()" (cambio)="recargarEvento()" (editar)="editar($event)" />
        }

        <div class="aviso" aria-live="polite">
          @if (avisoRespuestas(); as a) { <p [class.error]="a.malo">{{ a.texto }}</p> }
        </div>

        @if (rutaCampana() && !campanaId()) {
          <p class="vacio">Elige la campaña para ver y editar su ruta.</p>
        } @else if (lista().length === 0 && !edicion()) {
          <p class="vacio">Todavía no hay respuestas aquí.</p>
        }
        <ul class="respuestas">
          @for (r of lista(); track r.id; let primero = $first, ultimo = $last) {
            <li [class.apagada]="!r.activo">
              <div class="resumen">
                <strong>{{ r.titulo }}
                  @if (r.inicio) { <span class="badge-mini entrada">Entrada</span> }
                  @if (r.borrador) { <span class="badge-mini borrador">Borrador</span> }
                </strong>
                <span class="chips">
                  @for (d of r.disparadores; track d) { <span class="chip">{{ d }}</span> }
                </span>
              </div>
              <div class="fila-acciones">
                <label class="interruptor">
                  <input type="checkbox" role="switch" [checked]="r.activo" (change)="alternarActivo(r, $event)" />
                  <span>{{ r.activo ? 'Activa' : 'Apagada' }}</span>
                </label>
                <button type="button" class="icono" (click)="mover(r, -1)" [disabled]="primero" aria-label="Subir">↑</button>
                <button type="button" class="icono" (click)="mover(r, 1)" [disabled]="ultimo" aria-label="Bajar">↓</button>
                <button type="button" class="enlace" (click)="editar(r)">Editar</button>
                @if (confirmandoBorrar() === r.id) {
                  <span class="confirmar" role="group" aria-label="Confirmar borrado">
                    ¿Borrar «{{ r.titulo }}»?
                    <button type="button" class="peligro-lleno" (click)="borrar(r)">Sí, borrar</button>
                    <button type="button" class="enlace" (click)="confirmandoBorrar.set(null)">No</button>
                  </span>
                } @else {
                  <button type="button" class="enlace peligro" (click)="confirmandoBorrar.set(r.id)">Borrar</button>
                }
              </div>
            </li>
          }
        </ul>

        @if (edicion(); as ed) {
          <app-redactar-ia [eventoId]="ed.datos.eventoId" (redactada)="aplicarIa($event)" />
          <div class="editor" role="region" aria-label="Editar respuesta">
            <h3>{{ ed.id ? 'Editar respuesta' : 'Nueva respuesta' }}</h3>
            <div class="dos-columnas">
              <div class="formulario">
                <label class="campo">
                  <span class="etiqueta">Título</span>
                  <input [value]="ed.datos.titulo" (input)="cambiarDato('titulo', valor($event))"
                         placeholder="Para reconocerla en la lista. Ej.: Precios" />
                </label>

                <div class="campo">
                  <label class="etiqueta" for="palabra">Palabras que la activan</label>
                  <div class="chips editable">
                    @for (d of ed.datos.disparadores; track d; let i = $index) {
                      <span class="chip">{{ d }}
                        <button type="button" class="quitar-chip" (click)="quitarDisparador(i)" [attr.aria-label]="'Quitar ' + d">✕</button>
                      </span>
                    }
                    <input id="palabra" class="palabra" [value]="palabra()" (input)="escribirPalabra(valor($event))"
                           (keydown.enter)="$event.preventDefault(); agregarPalabra()" (blur)="agregarPalabra()"
                           placeholder="Ej.: precio, cuánto cuesta" />
                  </div>
                  <small class="muted">Separa con comas o pulsa Enter. No importan mayúsculas ni tildes.</small>
                </div>

                <label class="campo">
                  <span class="etiqueta">Mensaje</span>
                  <textarea rows="5" [value]="ed.datos.texto" (input)="cambiarDato('texto', valor($event))"
                            placeholder="Lo que contesta el bot."></textarea>
                  <small class="contador" [class.error]="largo(ed.datos.texto) > limites.texto">{{ largo(ed.datos.texto) }}/{{ limites.texto }}</small>
                </label>
                @if (ed.datos.eventoId) {
                  <label class="interruptor">
                    <input type="checkbox" [checked]="!!ed.datos.inicio" (change)="cambiarInicio($event)" />
                    <span>Entrada de flujo: sale como opción cuando alguien elige este evento en WhatsApp
                      <small class="muted">(se ve su título, hasta 24 caracteres)</small></span>
                  </label>
                }
                @if (marcadores(ed.datos.titulo + ' ' + ed.datos.texto).length) {
                  <div class="por-completar" role="note">
                    <span class="etiqueta">Completa lo marcado antes de guardar</span>
                    <p>
                      @for (t of trozos(ed.datos.texto); track $index) {
                        @if (t.marcador) { <mark>{{ t.texto }}</mark> } @else { <span>{{ t.texto }}</span> }
                      }
                    </p>
                  </div>
                }

                <fieldset class="botones">
                  <legend class="etiqueta">Botones ({{ ed.datos.botones.length }}/{{ limites.botonesPorRespuesta }}, opcionales)</legend>
                  @for (b of ed.datos.botones; track $index; let i = $index) {
                    <div class="boton-fila">
                      <input [value]="b.titulo" (input)="cambiarBoton(i, 'titulo', valor($event))"
                             [attr.aria-label]="'Texto del botón ' + (i + 1)" placeholder="Texto del botón" />
                      <span class="contador" [class.error]="largo(b.titulo) > limites.tituloBoton">{{ largo(b.titulo) }}/{{ limites.tituloBoton }}</span>
                      <select (change)="cambiarBoton(i, 'accion', valor($event))"
                              [attr.aria-label]="'Qué hace el botón ' + (i + 1)">
                        @for (a of acciones; track a.valor) { <option [value]="a.valor" [selected]="a.valor === b.accion">{{ a.etiqueta }}</option> }
                      </select>
                      @if (b.accion === 'RESPUESTA') {
                        <select (change)="cambiarBoton(i, 'destino', valor($event))"
                                [attr.aria-label]="'Respuesta que muestra el botón ' + (i + 1)">
                          <option value="">Elige una respuesta…</option>
                          @for (r of destinos(); track r.id) { <option [value]="r.id" [selected]="r.id === b.destino">{{ r.titulo }}</option> }
                        </select>
                      }
                      <button type="button" class="icono peligro" (click)="quitarBoton(i)" aria-label="Quitar botón">✕</button>
                    </div>
                  }
                  @if (ed.datos.botones.length < limites.botonesPorRespuesta) {
                    <button type="button" class="agregar" (click)="agregarBoton()">+ Añadir botón</button>
                  }
                </fieldset>

                @if (erroresRespuesta().length) {
                  <ul class="errores error" role="alert">
                    @for (e of erroresRespuesta(); track e) { <li>{{ e }}</li> }
                  </ul>
                }
                <div class="acciones">
                  <button type="button" class="primary" (click)="guardarRespuesta()" [disabled]="guardandoRespuesta()">
                    {{ guardandoRespuesta() ? 'Guardando…' : ed.id ? 'Guardar cambios' : 'Crear respuesta' }}
                  </button>
                  <button type="button" class="enlace" (click)="cancelar()">Cancelar</button>
                </div>
              </div>
              <div class="previa">
                <span class="etiqueta">Así le llega</span>
                <app-vista-whatsapp [vista]="previaRespuesta()" />
              </div>
            </div>
          </div>
        } @else if (!rutaCampana() || campanaId()) {
          <button type="button" class="agregar" (click)="nueva()">+ Nueva respuesta</button>
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; max-width: 64rem; }
    .intro { margin: 0; flex-basis: 100%; font-size: 0.875rem; }
    input::placeholder, textarea::placeholder { font-style: italic; color: var(--texto-ter); opacity: 1; }
    .seccion { padding: var(--e-5); margin-bottom: var(--e-4); display: flex; flex-direction: column; gap: var(--e-4); overflow: visible; }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); justify-content: space-between; }
    h2 { margin: 0; font-size: 1.05rem; }
    h3 { margin: 0 0 var(--e-3); font-size: 1rem; }
    .ayuda { margin: calc(-1 * var(--e-2)) 0 0; font-size: 0.875rem; }
    .campo { display: flex; flex-direction: column; gap: var(--e-1); }
    textarea { font: inherit; padding: 0.45rem 0.7rem; border: 1px solid var(--c-300); border-radius: var(--r-sm); resize: vertical; }
    code { font-family: var(--mono); font-size: 0.875rem; }
    .contador { font-size: 0.875rem; color: var(--texto-sec); white-space: nowrap; }
    .contador.error { color: var(--peligro); font-weight: 600; }
    small .contador { float: right; }

    .dos-columnas { display: grid; grid-template-columns: minmax(0, 1fr) 20rem; gap: var(--e-5); align-items: start; }
    .formulario { display: flex; flex-direction: column; gap: var(--e-4); min-width: 0; }
    .previa { display: flex; flex-direction: column; gap: var(--e-2); position: sticky; top: var(--e-4); }

    .botones { border: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .botones legend { margin-bottom: var(--e-2); }
    .boton-fila { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .boton-fila > input { flex: 1 1 10rem; min-width: 0; }
    .boton-fila > select { flex: 1 1 12rem; min-width: 0; }
    .mover { display: inline-flex; gap: var(--e-1); }
    button.icono { padding: 0.3rem 0.55rem; line-height: 1; }
    button.agregar { align-self: flex-start; }
    button.enlace { border: none; background: none; padding: var(--e-1); color: var(--texto-sec); text-decoration: underline; font-weight: 400; }
    .peligro { color: var(--peligro); }
    button.enlace.peligro { color: var(--peligro); }
    button.peligro-lleno { background: var(--peligro); border-color: var(--peligro); color: var(--c-0); }
    button.peligro-lleno:hover:not(:disabled) { background: var(--peligro); opacity: 0.9; }

    .acciones { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); }
    .confirmar { display: inline-flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: 0.875rem; }
    .aviso { font-size: 0.875rem; }
    .aviso p { margin: 0; }
    .errores { margin: 0; padding-left: var(--e-5); font-size: 0.875rem; }

    .filtro select { max-width: 100%; }
    .ruta { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .ruta select { flex: 1 1 14rem; min-width: 0; }
    .respuestas { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; }
    .respuestas li {
      display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-2) var(--e-4);
      padding: var(--e-3) 0; border-bottom: 1px solid var(--borde);
    }
    .respuestas li.apagada .resumen { opacity: 0.55; }
    .resumen { display: flex; flex-direction: column; gap: var(--e-1); min-width: 0; flex: 1 1 16rem; }
    .fila-acciones { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .chips { display: flex; flex-wrap: wrap; gap: var(--e-1); }
    .chip {
      display: inline-flex; align-items: center; gap: var(--e-1);
      padding: 0.1rem 0.55rem; border-radius: 999px; background: var(--c-100); font-size: 0.875rem;
    }
    /* El selector «Evento | Campaña»: el fondo de arriba pisaba el del chip activo global y dejaba
       el texto blanco sobre gris claro, ilegible. */
    .chip.activo { background: var(--tinta); border-color: var(--tinta); color: var(--sobre-tinta); }
    .chips.editable { align-items: center; padding: var(--e-1); border: 1px solid var(--c-300); border-radius: var(--r-sm); }
    .chips.editable .palabra { flex: 1 1 10rem; border: none; min-width: 0; padding: 0.3rem; }
    .quitar-chip { border: none; background: none; padding: 0 0.1rem; font-size: 0.875rem; line-height: 1; color: var(--texto-sec); }
    .interruptor { display: inline-flex; align-items: center; gap: var(--e-2); font-size: 0.875rem; }
    .interruptor input { width: 1.1rem; height: 1.1rem; accent-color: var(--tinta); }
    .badge-mini { margin-left: var(--e-1); padding: 0 0.45rem; border-radius: 999px; font-size: 0.875rem; font-weight: 500; vertical-align: middle; }
    .badge-mini.entrada { background: var(--info-fondo, var(--c-100)); }
    .badge-mini.borrador { background: var(--aviso-fondo); }
    app-flujos-evento { display: block; }
    .editor { padding-top: var(--e-4); border-top: 1px dashed var(--borde); }
    /* El «✨ Redactar con IA» abre el editor: la línea discontinua pasa a estar encima de él. */
    app-redactar-ia { display: block; padding-top: var(--e-4); border-top: 1px dashed var(--borde); }
    app-redactar-ia + .editor { border-top: none; padding-top: var(--e-2); }
    .por-completar { display: flex; flex-direction: column; gap: var(--e-1); padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--aviso-fondo); color: var(--aviso-texto); font-size: 0.875rem; }
    .por-completar p { margin: 0; white-space: pre-wrap; }
    .por-completar mark { padding: 0 0.2rem; border-radius: 0.25rem; background: var(--c-0); color: var(--peligro); font-weight: 700; }
    .vacio { margin: 0; padding: var(--e-4); }

    @media (max-width: 48rem) {
      .dos-columnas { grid-template-columns: minmax(0, 1fr); }
      .previa { position: static; }
    }
    @media (max-width: 40rem) {
      .seccion { padding: var(--e-4); }
      .boton-fila { padding-bottom: var(--e-2); border-bottom: 1px dashed var(--borde); }
    }
  `,
})
export class BotPage {
  private readonly api = inject(RespuestasBotApi);
  private readonly gestion = inject(GestionEventos);

  protected readonly acciones = ACCIONES;
  protected readonly limites = LIMITES;
  protected readonly nombreEjemplo = NOMBRE_DE_EJEMPLO;
  protected readonly largo = largo;
  protected readonly marcadores = marcadores;
  protected readonly trozos = trozos;

  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);

  // ---- menú
  protected readonly menu = signal<MenuBorrador>({ saludo: '', opciones: [] });
  private readonly menuGuardado = signal<MenuBorrador>({ saludo: '', opciones: [] });
  protected readonly menuPorDefecto = signal(false);
  protected readonly erroresMenu = signal<string[]>([]);
  protected readonly avisoMenu = signal<Aviso | null>(null);
  protected readonly guardandoMenu = signal(false);
  protected readonly confirmandoRestablecer = signal(false);
  protected readonly menuCambiado = computed(() => JSON.stringify(this.menu()) !== JSON.stringify(this.menuGuardado()));
  protected readonly previaMenu = computed(() =>
    vistaPrevia(saludoCon(this.menu().saludo, NOMBRE_DE_EJEMPLO), this.menu().opciones),
  );

  // ---- respuestas
  protected readonly eventos = signal<EventoAdminResumen[]>([]);
  /** `''`: las generales; si no, el id del evento. */
  protected readonly filtro = signal('');
  protected readonly generales = signal<RespuestaBot[]>([]);
  protected readonly delEvento = signal<RespuestaBot[]>([]);
  // ---- ruta de una campaña (dentro de un evento)
  private readonly campanasApi = inject(CampanasApi);
  protected readonly campanas = signal<Campana[]>([]);
  /** El selector «Evento | Campaña» está en Campaña. */
  protected readonly rutaCampana = signal(false);
  /** `''`: ninguna campaña elegida. */
  protected readonly campanaId = signal('');
  protected readonly delCampana = signal<RespuestaBot[]>([]);
  /** Las respuestas del grupo que se edita: la campaña, el evento o las generales. */
  protected readonly delGrupo = computed(() => (this.campanaId() ? this.delCampana() : this.delEvento()));
  protected readonly lista = computed(() => {
    if (!this.filtro()) return this.generales();
    if (this.rutaCampana()) return this.campanaId() ? this.delCampana() : [];
    return this.delEvento();
  });
  /** A dónde puede llevar un botón: las del mismo grupo y las generales. */
  protected readonly destinos = computed(() => {
    const propio = this.edicion()?.id ?? null;
    const todas = this.filtro() ? [...this.delGrupo(), ...this.generales()] : this.generales();
    return todas.filter((r) => r.id !== propio);
  });
  protected readonly edicion = signal<Edicion | null>(null);
  protected readonly palabra = signal('');
  protected readonly erroresRespuesta = signal<string[]>([]);
  protected readonly avisoRespuestas = signal<Aviso | null>(null);
  protected readonly guardandoRespuesta = signal(false);
  protected readonly confirmandoBorrar = signal<string | null>(null);
  protected readonly previaRespuesta = computed(() => {
    const ed = this.edicion();
    return vistaPrevia(ed?.datos.texto ?? '', ed?.datos.botones ?? []);
  });

  /** `/bot?evento=…&campana=…` (desde la pestaña Campañas) abre directamente esa ruta. */
  private readonly pedido = inject(ActivatedRoute).snapshot.queryParamMap;

  constructor() {
    void this.cargar();
  }

  // ------------------------------------------------------------------ campos

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }


  // ------------------------------------------------------------------ menú

  protected cambiarSaludo(saludo: string): void {
    this.menu.update((m) => ({ ...m, saludo }));
  }

  protected cambiarOpcion(i: number, campo: keyof BotonBot, valor: string): void {
    this.menu.update((m) => ({ ...m, opciones: cambiarEn(m.opciones, i, campo, valor) }));
  }

  protected agregarOpcion(): void {
    this.menu.update((m) => ({ ...m, opciones: [...m.opciones, { ...BOTON_NUEVO }] }));
  }

  protected quitarOpcion(i: number): void {
    this.menu.update((m) => ({ ...m, opciones: m.opciones.filter((_, j) => j !== i) }));
  }

  protected moverOpcion(i: number, delta: number): void {
    this.menu.update((m) => ({ ...m, opciones: mover(m.opciones, i, delta) }));
  }

  protected async guardarMenu(): Promise<void> {
    const menu = this.menu();
    const errores = validarMenu(menu, this.generales());
    this.erroresMenu.set(errores);
    if (errores.length) return;
    this.guardandoMenu.set(true);
    try {
      this.aplicarMenu(await this.api.guardarMenu({ saludo: menu.saludo.trim(), opciones: botonesParaGuardar(menu.opciones) }));
      this.avisoMenu.set({ texto: 'Menú guardado. El bot ya lo usa.', malo: false });
    } catch (e) {
      this.avisoMenu.set({ texto: errorLegible(e, 'No se pudo guardar el menú.'), malo: true });
    } finally {
      this.guardandoMenu.set(false);
    }
  }

  protected async restablecerMenu(): Promise<void> {
    this.confirmandoRestablecer.set(false);
    try {
      this.aplicarMenu(await this.api.restablecerMenu());
      this.avisoMenu.set({ texto: 'Listo: el bot vuelve a usar el menú que trae el CRM.', malo: false });
    } catch (e) {
      this.avisoMenu.set({ texto: errorLegible(e, 'No se pudo restablecer el menú.'), malo: true });
    }
  }

  // ------------------------------------------------------------------ respuestas: lista

  protected async elegirFiltro(eventoId: string): Promise<void> {
    this.filtro.set(eventoId);
    this.edicion.set(null);
    this.confirmandoBorrar.set(null);
    this.avisoRespuestas.set(null);
    this.rutaCampana.set(false);
    this.campanaId.set('');
    this.campanas.set([]);
    if (!eventoId) return;
    try {
      this.delEvento.set(await this.api.listar(eventoId));
    } catch (e) {
      this.delEvento.set([]);
      this.avisarRespuestas(errorLegible(e, 'No se pudieron cargar las respuestas de ese evento.'), true);
    }
    // Sin campañas (o sin su API todavía) se trabaja igual con la ruta del evento.
    try {
      const lista = await this.campanasApi.listar(eventoId);
      if (this.filtro() === eventoId) this.campanas.set(lista.filter((c) => c.estado === 'ACTIVA'));
    } catch {
      this.campanas.set([]);
    }
  }

  /** «Evento | Campaña». */
  protected elegirRuta(campana: boolean): void {
    this.rutaCampana.set(campana);
    this.edicion.set(null);
    this.confirmandoBorrar.set(null);
    this.avisoRespuestas.set(null);
    if (!campana) this.campanaId.set('');
    else if (this.campanas().length === 1) void this.elegirCampana(this.campanas()[0].id);
  }

  protected async elegirCampana(campanaId: string): Promise<void> {
    this.campanaId.set(campanaId);
    this.edicion.set(null);
    this.confirmandoBorrar.set(null);
    this.delCampana.set([]);
    if (!campanaId) return;
    try {
      const lista = await this.api.listar(this.filtro(), campanaId);
      if (this.campanaId() === campanaId) this.delCampana.set(lista);
    } catch (e) {
      this.avisarRespuestas(errorLegible(e, 'No se pudo cargar la ruta de la campaña.'), true);
    }
  }

  protected async alternarActivo(r: RespuestaBot, e: Event): Promise<void> {
    const interruptor = e.target as HTMLInputElement;
    const activo = interruptor.checked;
    try {
      this.reemplazar(await this.api.activar(r.id, activo));
      this.avisarRespuestas(activo ? `«${r.titulo}» está activa.` : `«${r.titulo}» está apagada: el bot no la usa.`, false);
    } catch (error) {
      this.avisarRespuestas(errorLegible(error, 'No se pudo cambiar.'), true);
      interruptor.checked = r.activo; // el interruptor vuelve a como estaba
    }
  }

  protected async mover(r: RespuestaBot, delta: number): Promise<void> {
    const lista = this.lista();
    const i = lista.findIndex((x) => x.id === r.id);
    const ids = mover(lista, i, delta).map((x) => x.id);
    try {
      this.ponerLista(await this.api.reordenar(r.eventoId, ids, this.campanaId() || null));
    } catch (e) {
      this.avisarRespuestas(errorLegible(e, 'No se pudo cambiar el orden.'), true);
    }
  }

  protected async borrar(r: RespuestaBot): Promise<void> {
    this.confirmandoBorrar.set(null);
    try {
      await this.api.borrar(r.id);
      this.ponerLista(this.lista().filter((x) => x.id !== r.id));
      if (this.edicion()?.id === r.id) this.edicion.set(null);
      this.avisarRespuestas(`«${r.titulo}» borrada.`, false);
    } catch (e) {
      this.avisarRespuestas(errorLegible(e, 'No se pudo borrar.'), true);
    }
  }

  // ------------------------------------------------------------------ respuestas: formulario

  protected nueva(): void {
    this.abrir({ id: null, datos: respuestaVacia(this.filtro() || null, this.campanaId() || null) });
  }

  protected editar(r: RespuestaBot): void {
    this.abrir({
      id: r.id,
      datos: {
        eventoId: r.eventoId,
        ...(r.campanaId ? { campanaId: r.campanaId } : {}),
        titulo: r.titulo,
        disparadores: [...r.disparadores],
        texto: r.texto,
        botones: r.botones.map((b) => ({ ...b })),
        activo: r.activo,
        ...(r.eventoId ? { inicio: !!r.inicio } : {}),
      },
    });
  }

  protected cambiarInicio(e: Event): void {
    const inicio = (e.target as HTMLInputElement).checked;
    this.actualizarDatos((d) => ({ ...d, inicio }));
  }

  /** «Flujos del evento» cambió algo en el servidor (sugeridos, activados): se vuelve a leer la lista. */
  protected async recargarEvento(): Promise<void> {
    const eventoId = this.filtro();
    if (!eventoId) return;
    const campanaId = this.campanaId();
    if (campanaId) {
      try {
        const lista = await this.api.listar(eventoId, campanaId);
        if (this.campanaId() === campanaId) this.delCampana.set(lista);
      } catch (e) {
        this.avisarRespuestas(errorLegible(e, 'No se pudo recargar la ruta de la campaña.'), true);
      }
      return;
    }
    try {
      const lista = await this.api.listar(eventoId);
      if (this.filtro() === eventoId) this.delEvento.set(lista);
    } catch (e) {
      this.avisarRespuestas(errorLegible(e, 'No se pudieron recargar las respuestas del evento.'), true);
    }
  }

  protected cancelar(): void {
    this.edicion.set(null);
    this.erroresRespuesta.set([]);
  }

  protected cambiarDato(campo: 'titulo' | 'texto', valor: string): void {
    this.actualizarDatos((d) => ({ ...d, [campo]: valor }));
  }

  protected escribirPalabra(texto: string): void {
    // Una coma cierra la palabra: se convierte en chip y el campo queda con lo que viene después.
    if (texto.includes(',')) {
      const partes = texto.split(',');
      const resto = partes.pop() ?? '';
      this.actualizarDatos((d) => ({ ...d, disparadores: agregarDisparadores(d.disparadores, partes.join(',')) }));
      this.palabra.set(resto);
    } else {
      this.palabra.set(texto);
    }
  }

  protected agregarPalabra(): void {
    const texto = this.palabra();
    if (!texto.trim()) return;
    this.actualizarDatos((d) => ({ ...d, disparadores: agregarDisparadores(d.disparadores, texto) }));
    this.palabra.set('');
  }

  protected quitarDisparador(i: number): void {
    this.actualizarDatos((d) => ({ ...d, disparadores: d.disparadores.filter((_, j) => j !== i) }));
  }

  protected agregarBoton(): void {
    this.actualizarDatos((d) => ({ ...d, botones: [...d.botones, { ...BOTON_NUEVO }] }));
  }

  protected quitarBoton(i: number): void {
    this.actualizarDatos((d) => ({ ...d, botones: d.botones.filter((_, j) => j !== i) }));
  }

  protected cambiarBoton(i: number, campo: keyof BotonBot, valor: string): void {
    this.actualizarDatos((d) => ({ ...d, botones: cambiarEn(d.botones, i, campo, valor) }));
  }

  /** El borrador de la IA llena el formulario. No se guarda: la persona revisa y pulsa Guardar. */
  protected aplicarIa(r: RespuestaRedactada): void {
    this.actualizarDatos((d) => aplicarRedaccion(d, r));
    this.palabra.set('');
    this.erroresRespuesta.set([]);
  }

  protected async guardarRespuesta(): Promise<void> {
    const ed = this.edicion();
    if (!ed) return;
    const cuerpo = cuerpoRespuesta(ed.datos, this.palabra());
    const errores = [...validarRespuesta(cuerpo, this.destinos(), ed.id), ...erroresDeMarcadores(cuerpo)];
    this.erroresRespuesta.set(errores);
    if (errores.length) return;
    this.guardandoRespuesta.set(true);
    try {
      const guardada = ed.id ? await this.api.actualizar(ed.id, cuerpo) : await this.api.crear(cuerpo);
      if (ed.id) this.reemplazar(guardada);
      else this.ponerLista([...this.lista(), guardada]);
      this.edicion.set(null);
      this.palabra.set('');
      this.avisarRespuestas(ed.id ? 'Cambios guardados.' : `«${guardada.titulo}» creada. El bot ya la usa.`, false);
    } catch (e) {
      this.erroresRespuesta.set([errorLegible(e, 'No se pudo guardar la respuesta.')]);
    } finally {
      this.guardandoRespuesta.set(false);
    }
  }

  // ------------------------------------------------------------------ interno

  private async cargar(): Promise<void> {
    try {
      const [menu, generales] = await Promise.all([this.api.menu(), this.api.listar(null)]);
      this.aplicarMenu(menu);
      this.generales.set(generales);
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudo cargar el bot.'));
    } finally {
      this.cargando.set(false);
    }
    // Sin la lista de eventos se puede trabajar igual con las generales.
    try {
      this.eventos.set(await this.gestion.listar());
    } catch {
      this.eventos.set([]);
    }
    const evento = this.pedido.get('evento');
    const campana = this.pedido.get('campana');
    if (evento && this.eventos().some((e) => e.id === evento)) {
      await this.elegirFiltro(evento);
      if (campana && this.campanas().some((c) => c.id === campana)) {
        this.rutaCampana.set(true);
        await this.elegirCampana(campana);
      }
    }
  }

  private aplicarMenu(m: MenuBot): void {
    const borrador = { saludo: m.saludo, opciones: m.opciones.map((o) => ({ ...o })) };
    this.menu.set(borrador);
    this.menuGuardado.set({ saludo: m.saludo, opciones: m.opciones.map((o) => ({ ...o })) });
    this.menuPorDefecto.set(m.porDefecto);
    this.erroresMenu.set([]);
  }

  private abrir(ed: Edicion): void {
    this.edicion.set(ed);
    this.palabra.set('');
    this.erroresRespuesta.set([]);
    this.confirmandoBorrar.set(null);
  }

  private actualizarDatos(cambio: (d: RespuestaGuardar) => RespuestaGuardar): void {
    this.edicion.update((ed) => (ed ? { ...ed, datos: cambio(ed.datos) } : ed));
  }

  private ponerLista(lista: RespuestaBot[]): void {
    if (this.campanaId()) this.delCampana.set(lista);
    else if (this.filtro()) this.delEvento.set(lista);
    else this.generales.set(lista);
  }

  private reemplazar(r: RespuestaBot): void {
    this.ponerLista(this.lista().map((x) => (x.id === r.id ? r : x)));
  }

  private avisarRespuestas(texto: string, malo: boolean): void {
    this.avisoRespuestas.set({ texto, malo });
  }
}

/** Cambia un campo de un botón. Elegir otra acción que no sea «Mostrar otra respuesta» borra el destino. */
export function cambiarEn(botones: readonly BotonBot[], i: number, campo: keyof BotonBot, valor: string): BotonBot[] {
  return botones.map((b, j) => {
    if (j !== i) return b;
    if (campo === 'accion') {
      const accion = valor as AccionBot;
      return { ...b, accion, destino: accion === 'RESPUESTA' ? b.destino : null };
    }
    if (campo === 'destino') return { ...b, destino: valor || null };
    return { ...b, titulo: valor };
  });
}

/** Mueve el elemento `i` una posición (`delta` = -1 sube, 1 baja). Fuera de rango, igual. */
export function mover<T>(lista: readonly T[], i: number, delta: number): T[] {
  const j = i + delta;
  if (i < 0 || j < 0 || j >= lista.length) return [...lista];
  const copia = [...lista];
  [copia[i], copia[j]] = [copia[j], copia[i]];
  return copia;
}
