import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { Component, DestroyRef, computed, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  Campana,
  CampanasApi,
  Pasos,
  VarianteDetalle,
  errorDeArchivo,
  errorDeCodigo,
  errorDeSubida,
  estadoDerivado,
  guiaDe,
  SeccionVariante,
  sinCodigoDelCrm,
  tamanoLegible,
  tonoDeEtiqueta,
} from '../../core/campanas/campanas-api';
import { EventoAdminResumen, GestionEventos, errorLegible } from '../../core/eventos/gestion-eventos';
import { Aprobar } from './aprobar';
import { EnlaceWhatsApp } from './enlace-whatsapp';
import { Hallazgos } from './hallazgos';
import { RutaUrl } from './ruta-url';
import { VistaPrevia } from './vista-previa';
import { GuiaVariante } from './guia-variante';
import { MedicionLanding } from './medicion-landing';
import { PaginaFinal } from './pagina-final';
import { fechaDeCampana, lugarDeCampana } from './campanas-evento';
import { PasosLanding } from './pasos-landing';

/** Cada cuánto se vuelve a mirar el paso 6 mientras faltan comprobaciones. */
export const SONDEO_PASOS_MS = 5000;

/** Título y explicación de la tarjeta de cada paso (spec 033 y su maqueta). La lista de la izquierda usa los del servidor. */
export function cabeceraDePaso(n: number, generador: boolean): { titulo: string; explicacion: string } {
  switch (n) {
    case 1:
      return generador
        ? { titulo: 'Página', explicacion: 'La página la envía el generador de landings.' }
        : { titulo: 'Página', explicacion: 'Pega o sube el código de la página.' };
    case 2:
      return { titulo: 'Revisión', explicacion: 'El CRM compara la página con la campaña: fechas, horas, sede y formulario.' };
    case 3:
      return generador
        ? { titulo: 'Medición', explicacion: 'El Pixel y las etapas que trae la página. Aquí se ven; no se cambian.' }
        : { titulo: 'Medición', explicacion: 'El Pixel de Meta y las etapas que cuenta el CRM.' };
    case 4:
      return generador
        ? { titulo: 'El link', explicacion: 'Dónde se va a abrir la página.' }
        : {
            titulo: 'Dirección en Systeme.io',
            explicacion: 'Dónde va a vivir la página, para que el formulario pueda inscribir desde ahí.',
          };
    case 5:
      return { titulo: 'Aprobar', explicacion: 'Revisa el resumen. Nada sale a la calle antes de este botón.' };
    default:
      return { titulo: 'Comprobar que funciona', explicacion: 'El CRM confirma cada punto con la página de verdad.' };
  }
}

/** «https://renaser.systeme.io/arequipa-ig» → «renaser.systeme.io/arequipa-ig», para el resumen del paso 5. */
export function sinEsquema(url: string): string {
  return url.replace(/^https?:\/\//, '').replace(/\/$/, '');
}

/** Fechas, lugar y entrada de la campaña, en una línea: los datos fijos de todas sus landings. */
export function datosFijosDeCampana(c: Campana): string {
  const fechas = [...(c.dias ?? [])].sort((a, b) => a.fecha.localeCompare(b.fecha)).map(fechaDeCampana);
  const lugar = lugarDeCampana(c.dias ?? []);
  const entrada = c.acceso === 'PAGO' ? `De pago${c.precio != null ? ` · S/ ${c.precio}` : ''}` : 'Gratis';
  return [fechas.join(', ') || 'sin fechas todavía', lugar ?? 'sin lugar todavía', entrada].join(' · ');
}

/**
 * `/variantes/:id`: una landing de una campaña, de principio a fin.
 *
 * Subir el HTML (arrastrando o eligiendo el archivo, o pegando el código del bloque de Systeme.io) → verlo en escritorio y móvil → la revisión
 * contra el evento → confirmar los días y aprobar → la medición en Meta y en el CRM (specs/025) → compartir: su
 * «Ruta URL», el enlace de WhatsApp de la variante y, al final, la página final para Systeme.io (una landing subida;
 * un sitio del generador se publica al aprobar). Debajo, el historial de versiones y duplicar o archivar.
 */
@Component({
  selector: 'app-variante-detalle',
  imports: [RouterLink, DatePipe, NgTemplateOutlet, PasosLanding, VistaPrevia, Hallazgos, Aprobar, EnlaceWhatsApp, GuiaVariante, MedicionLanding, RutaUrl, PaginaFinal],
  template: `
    @if (cargando()) {
      <p class="card vacio">Cargando la landing…</p>
    } @else if (errorCarga()) {
      <p class="card vacio error">{{ errorCarga() }}</p>
    } @else if (variante(); as v) {
      <header class="page-head">
        @if (campana(); as c) {
          <a class="volver" [routerLink]="['/eventos', c.eventoId, 'campanas']" aria-label="Volver a las campañas">‹</a>
        }
        <div class="titulo">
          <h1>{{ v.nombre }}</h1>
          <p class="muted">{{ campana()?.nombre ?? 'Campaña' }} · código <code>{{ v.codigo }}</code></p>
        </div>
        <span class="estado" [attr.data-tono]="tono()">{{ etiqueta() }}</span>
      </header>
      @if (v.estado === 'ARCHIVADA') {
        <p class="caja aviso">Landing archivada. Si su página sigue publicada en algún sitio, los registros entran igual y
          se marcan como de una landing archivada.</p>
      }

      <!-- ============================================================ piezas (las usan los dos modos) -->

      <ng-template #tplSubir>
        <p class="generador">
          <a class="boton-enlace" routerLink="/landings" [queryParams]="{ crm_variante: v.id }">Crear con el generador de landings (IA)</a>
          <span class="muted">Diseña la landing con las fechas de esta campaña y la sube aquí sola. O sube una página hecha afuera:</span>
        </p>
        <label class="zona" [class.encima]="encima()" (dragover)="$event.preventDefault(); encima.set(true)"
               (dragleave)="encima.set(false)" (drop)="soltar($event)">
          <input type="file" accept=".html,.htm,text/html" (change)="elegir($event)" [disabled]="subiendo()" />
          <strong>{{ subiendo() ? 'Subiendo…' : 'Arrastra aquí el archivo de la página que entregó diseño' }}</strong>
          <span class="muted">o toca para elegirlo · máximo 5 MB</span>
        </label>
        @if (pegando()) {
          <div class="pegar">
            <label class="campo">
              <span class="etiqueta">Código de la página</span>
              <textarea #codigo rows="8" wrap="off" spellcheck="false" autocomplete="off" [disabled]="subiendo()"
                        placeholder="Pega aquí todo el código: los &lt;style&gt;, el &lt;div&gt; y los &lt;script&gt;"
                        (input)="hayCodigo.set(!!codigo.value.trim())"></textarea>
            </label>
            <p class="ayuda">En Systeme.io, abre el bloque de código de la página, selecciona todo (Ctrl+A), cópialo
              y pégalo aquí. No copies el «Ver código fuente» de la página publicada: trae todo lo de Systeme.io.</p>
            <span class="acciones">
              <button type="button" class="primary" (click)="subirCodigo(codigo)" [disabled]="!hayCodigo() || subiendo()">
                {{ subiendo() ? 'Subiendo…' : 'Subir el código' }}</button>
              <button type="button" class="enlace" (click)="cerrarPegar()" [disabled]="subiendo()">Cancelar</button>
            </span>
          </div>
        } @else {
          <button type="button" class="enlace pegar-abrir" (click)="pegando.set(true)" [disabled]="subiendo()">
            ¿Lo tienes en Systeme.io? Pega el código</button>
        }
        <p class="mensaje" aria-live="polite">@if (avisoSubida(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
      </ng-template>

      <ng-template #tplPrevia let-n>
        @if (campana(); as c) {
          <!-- Las fechas, el lugar y el precio son datos de la campaña (specs/011, FR-021): la IA no los
               escribe y aquí no se cambian. -->
          <p class="caja datos-fijos">
            <strong>Datos de la campaña:</strong> {{ datosFijos(c) }}.
            <a [routerLink]="['/eventos', c.eventoId, 'campanas']">Se cambian en la campaña</a>
          </p>
        }
        <app-vista-previa [varianteId]="v.id" [version]="n" />
      </ng-template>

      <ng-template #tplVersionesYMas>
        @if (v.versiones.length) {
          <section class="card seccion" aria-labelledby="t-versiones">
            <h2 id="t-versiones">Versiones</h2>
            <ol class="versiones" reversed>
              @for (ver of versiones(); track ver.numero) {
                <li [class.vista]="ver.numero === versionVista()">
                  <strong>v{{ ver.numero }}</strong>
                  @if (ver.numero === v.versionVigente) { <span class="estado" data-tono="info">Vigente</span> }
                  @if (ver.numero === v.versionAprobada) { <span class="estado" data-tono="ok">Aprobada</span> }
                  <small class="muted">{{ ver.subidoEn | date: 'short' }} · {{ ver.subidoPor }} · {{ tamano(ver.bytes) }}</small>
                  <button type="button" class="enlace" (click)="version.set(ver.numero)" [disabled]="ver.numero === versionVista()">
                    {{ ver.numero === versionVista() ? 'En la vista previa' : 'Ver' }}</button>
                </li>
              }
            </ol>
          </section>
        }

        <details class="card seccion mas">
          <summary>Renombrar, duplicar o archivar</summary>
          <form class="fila" (submit)="$event.preventDefault(); renombrar()">
            <label class="campo">
              <span class="etiqueta">Nombre</span>
              <input [value]="nombre()" (input)="nombre.set(valor($event))" maxlength="80" />
            </label>
            <button type="submit" [disabled]="!nombre().trim() || nombre().trim() === v.nombre || ocupado()">Renombrar</button>
          </form>

          @if (v.versionVigente) {
            <form class="fila" (submit)="$event.preventDefault(); duplicar()">
              <label class="campo">
                <span class="etiqueta">Duplicar en el evento</span>
                <select (change)="elegirEventoDestino(valor($event))">
                  @for (e of eventos(); track e.id) { <option [value]="e.id" [selected]="e.id === eventoDestino()">{{ e.nombre }}</option> }
                </select>
              </label>
              <label class="campo">
                <span class="etiqueta">En la campaña</span>
                <select (change)="campanaDestino.set(valor($event))">
                  <option value="" [selected]="!campanaDestino()">Elige…</option>
                  @for (c of destinos(); track c.id) { <option [value]="c.id" [selected]="c.id === campanaDestino()">{{ c.nombre }}</option> }
                </select>
              </label>
              <label class="campo">
                <span class="etiqueta">Nombre de la copia</span>
                <input [value]="nombreCopia()" (input)="nombreCopia.set(valor($event))" maxlength="80" />
              </label>
              <button type="submit" [disabled]="!campanaDestino() || !nombreCopia().trim() || ocupado()">Duplicar</button>
            </form>
            <p class="ayuda">La copia nace con la página actual como v1 y se revisa desde cero: no hereda descartes ni días.</p>
          }

          @if (v.estado === 'ACTIVA') {
            <span class="acciones">
              @if (confirmandoArchivar()) {
                ¿Archivar «{{ v.nombre }}»?
                <button type="button" class="peligro-lleno" (click)="archivar()">Sí, archivar</button>
                <button type="button" class="enlace" (click)="confirmandoArchivar.set(false)">No</button>
              } @else {
                <button type="button" class="enlace peligro" (click)="confirmandoArchivar.set(true)">Archivar landing</button>
              }
            </span>
          }
          <p class="mensaje" aria-live="polite">@if (avisoMas(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
        </details>
      </ng-template>

      @if (modoPasos() && pasos(); as p) {
        <!-- ============================================================ modo pasos (spec 033) -->
        @let paso = pasoVisto();
        <div class="con-pasos">
          <app-pasos-landing [pasos]="p.pasos" [elegido]="elegido()" (elegir)="elegirPaso($event)" />

          <section class="card seccion paso" [attr.data-paso]="elegido()" aria-labelledby="t-paso">
            <p class="paso-num">Paso {{ elegido() }} de {{ p.pasos.length }}</p>
            <h2 id="t-paso">{{ tituloTarjeta() }}</h2>
            <p class="explica">{{ explicacion() }}</p>

            @if (paso?.estado === 'BLOQUEADO') {
              <p class="caja candado"><span aria-hidden="true">🔒 </span>Primero termina el paso {{ p.pasoActual }}:
                «{{ tituloDe(p.pasoActual) }}». Los pasos van en orden para que nada salga a medias.</p>
            } @else {
              @switch (elegido()) {
                @case (1) { <ng-container *ngTemplateOutlet="tplSubir" /> }
                @case (2) {
                  @if (versionVista(); as n) {
                    <ng-container *ngTemplateOutlet="tplPrevia; context: { $implicit: n }" />
                    <app-hallazgos [varianteId]="v.id" [revision]="v.revision" (cambio)="recargar()" />
                  }
                }
                @case (3) {
                  @if (v.medicion) {
                    <app-medicion-landing [variante]="v" (guardada)="medicionGuardada($event)" />
                  } @else {
                    <p class="caja">Esta landing todavía no tiene medición.</p>
                  }
                }
                @case (4) {
                  @if (esGenerador()) {
                    <app-ruta-url [variante]="v" (guardada)="rutaGuardada($event)" />
                  } @else {
                    <form class="direccion" (submit)="$event.preventDefault(); guardarDireccion()">
                      <label class="campo">
                        <span class="etiqueta">¿En qué dirección va a estar la página?</span>
                        <!-- type="text": la validación y su motivo en llano los da el servidor (422), no el navegador. -->
                      <input type="text" inputmode="url" autocomplete="off" spellcheck="false" maxlength="500"
                               placeholder="https://renaser.systeme.io/mi-landing" [value]="direccionEscrita()"
                               (input)="direccionEscrita.set(valor($event))" [disabled]="guardandoDireccion()" />
                      </label>
                      <button type="submit" [disabled]="guardandoDireccion() || !direccionCambiada()">
                        {{ guardandoDireccion() ? 'Guardando…' : 'Guardar dirección' }}</button>
                    </form>
                    @if (p.direccion.modo === 'OTRA_WEB' && p.direccion.dominio; as dominio) {
                      @if (p.direccion.habilitado) {
                        <p class="caja ok dominio" role="status">✓ {{ dominio }} puede inscribir. Las inscripciones de ese
                          dominio entran al CRM.</p>
                      } @else {
                        <div class="caja aviso dominio" role="status">
                          <p><strong>{{ dominio }} todavía no puede inscribir.</strong> El navegador bloquearía el formulario.
                            Pídele al equipo técnico que lo habilite; vale para todas las landings de ese dominio.</p>
                          <button type="button" (click)="comprobarDominio()" [disabled]="comprobandoDominio()">
                            {{ comprobandoDominio() ? 'Comprobando…' : 'Ya lo habilitaron · comprobar' }}</button>
                        </div>
                      }
                    }
                    <details class="alternativa" [open]="p.direccion.modo === 'LINK_DEL_CRM'">
                      <summary>¿La sirve el CRM en su propio link?</summary>
                      <app-ruta-url [variante]="v" (guardada)="rutaElegidaEnSubida($event)" />
                    </details>
                  }
                  <p class="mensaje" aria-live="polite">@if (avisoPaso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
                }
                @case (5) {
                  <ul class="resumen">
                    @for (r of resumen(); track r.titulo) {
                      <li [class.falta]="!r.hecho">
                        <span>{{ r.hecho ? '✓' : '…' }} {{ r.titulo }}</span>
                        <span class="valor">{{ r.valor }}</span>
                      </li>
                    }
                  </ul>
                  @if (aprobadaEnPasos()) {
                    @if (p.direccion.modo === 'OTRA_WEB') {
                      <div class="entregar">
                        <p><strong>Aprobada. Ahora pégala en Systeme.io</strong></p>
                        <p class="ayuda">Copia el código final, pégalo en el bloque «Código HTML» y publica la página en
                          Systeme.io.</p>
                        <app-pagina-final [variante]="v" [diaCampana]="campana()?.diaEventoId ?? null"
                                          [evento]="eventoDeCampana()" [enPasos]="true" />
                      </div>
                    } @else {
                      <p class="caja ok">Aprobada. El link ya abre:
                        @if (p.direccion.link; as link) { <a [href]="link" target="_blank" rel="noopener">{{ link }}</a> }</p>
                    }
                  } @else {
                    <app-aprobar [variante]="v" [diaCampana]="campana()?.diaEventoId ?? null" [evento]="eventoDeCampana()"
                                 [enPasos]="true" (cambio)="recargar()" />
                  }
                }
                @case (6) {
                  <span class="acciones">
                    <button type="button" (click)="abrirPrueba()" [disabled]="abriendoPrueba()">
                      {{ abriendoPrueba() ? 'Preparando…' : 'Abrir la página para probar ↗' }}</button>
                    <small class="muted">El enlace de prueba vale 24 horas</small>
                  </span>
                  @if (enlacePrueba(); as url) {
                    <p class="ayuda enlace-prueba">¿No se abrió? <a [href]="url" target="_blank" rel="noopener">Ábrela desde aquí</a>.</p>
                  }
                  <ul class="comprobaciones">
                    @for (c of p.comprobaciones; track c.clave) {
                      <li [class.ok]="c.ok" [attr.data-clave]="c.clave">
                        <div>
                          <p class="titulo-c"><span class="marca" aria-hidden="true">{{ c.ok ? '✓' : '…' }}</span> {{ c.titulo }}
                            <span class="sr-only">{{ c.ok ? '(hecho)' : '(falta)' }}</span></p>
                          <p class="detalle">{{ c.detalle }}</p>
                          @if (c.clave === 'ABRIO' && !c.ok && errorLink(); as e) {
                            <p class="detalle error">{{ e }}</p>
                          }
                        </div>
                        @if (c.clave === 'META' && !c.ok) {
                          <button type="button" (click)="metaVisto()" [disabled]="marcandoMeta()">
                            {{ marcandoMeta() ? 'Guardando…' : 'Ya lo vi en Meta' }}</button>
                        }
                        @if (c.clave === 'ABRIO' && !c.ok && errorLink()) {
                          <button type="button" (click)="comprobarLink()" [disabled]="comprobandoLink()">
                            {{ comprobandoLink() ? 'Comprobando…' : 'Reintentar' }}</button>
                        }
                      </li>
                    }
                  </ul>
                  @if (p.estado === 'PUBLICADA') {
                    <div class="publicada" role="status">
                      <strong>Publicada. Ya puedes ponerla en tus anuncios.</strong>
                      @if (enlaceLanding(); as link) {
                        <a class="boton-enlace primary" [href]="link" target="_blank" rel="noopener">Ver la landing</a>
                      }
                    </div>
                  }
                  <p class="mensaje" aria-live="polite">@if (avisoPaso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
                }
              }
            }

            <footer class="pie">
              @if (elegido() > 1) {
                <button type="button" (click)="elegirPaso(elegido() - 1)">← Anterior</button>
              }
              @if (botonSeguir(); as b) {
                <button type="button" class="primary" [disabled]="b.deshabilitado" (click)="elegirPaso(elegido() + 1)">{{ b.texto }}</button>
              }
            </footer>
          </section>
        </div>

        <ng-container *ngTemplateOutlet="tplVersionesYMas" />
      } @else {
        <!-- ============================================================ modo normal -->
        @if (guia(); as g) { <app-guia-variante [guia]="g" (ir)="irA($event)" /> }

        <!-- Paso 1 · Subir -->
        <section class="card seccion" id="paso-subir" aria-labelledby="t-subir">
          <p class="paso-num">Paso 1</p>
          <h2 id="t-subir">{{ v.versionVigente ? 'Subir una versión nueva (si diseño te mandó cambios)' : 'Sube la página de la landing' }}</h2>
          <ng-container *ngTemplateOutlet="tplSubir" />
        </section>

        @if (versionVista(); as n) {
          <section class="card seccion" aria-labelledby="t-previa">
            <p class="paso-num">Así se verá</p>
            <h2 id="t-previa">Vista previa en computadora y celular</h2>
            <ng-container *ngTemplateOutlet="tplPrevia; context: { $implicit: n }" />
          </section>

          <section class="card seccion" id="paso-revision">
            <p class="paso-num">Paso 2</p>
            <app-hallazgos [varianteId]="v.id" [revision]="v.revision" (cambio)="recargar()" />
          </section>

          <section class="card seccion" id="paso-aprobar">
            <p class="paso-num">Paso 3</p>
            <app-aprobar [variante]="v" [diaCampana]="campana()?.diaEventoId ?? null" [evento]="eventoDeCampana()"
                         (cambio)="recargar()" />
          </section>
        }

        @if (v.medicion) {
          <!-- specs/025: entre el Paso 3 y el Paso 4; la guía de 4 pasos no cambia. -->
          <section class="card seccion" id="paso-medicion" aria-labelledby="t-medir">
            <app-medicion-landing [variante]="v" (guardada)="medicionGuardada($event)" />
          </section>
        }

        <section class="card seccion" id="paso-compartir">
          <p class="paso-num">Paso 4 · {{ conPaginaFinal() ? 'Compartir y copiar la página final' : 'Compartir' }}</p>
          <app-ruta-url [variante]="v" (guardada)="rutaGuardada($event)" />
          <app-enlace-whatsapp [codigo]="v.codigo" [nombre]="nombreParaSaludo()" [saludoGuardado]="v.saludoWa"
                               titulo="Enlace de WhatsApp de esta landing" [avisos]="avisosFrase()" (guardar)="guardarSaludo($event)" />
          @if (conPaginaFinal()) {
            <!-- Lo último del recorrido: se copia cuando ya se aprobó y se revisó la medición. Siempre lleva la
                 medición, así que guardar o cambiar las etapas y el Pixel después no pide volver a copiarla. -->
            <app-pagina-final id="pagina-final" [variante]="v" [diaCampana]="campana()?.diaEventoId ?? null"
                              [evento]="eventoDeCampana()" />
          }
        </section>

        <ng-container *ngTemplateOutlet="tplVersionesYMas" />
      }
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { max-width: 72rem; }
    .volver { color: var(--texto-sec); text-decoration: none; font-size: 1.5rem; line-height: 1; }
    .titulo { flex: 1 1 14rem; min-width: 0; }
    .titulo h1 { overflow-wrap: anywhere; }
    .zona {
      position: relative; display: flex; flex-direction: column; align-items: center; gap: var(--e-1);
      padding: var(--e-6) var(--e-4); border: 2px dashed var(--borde-fuerte); border-radius: var(--r-md);
      text-align: center; cursor: pointer; transition: background-color var(--t-rapido);
    }
    .zona.encima, .zona:hover { background: var(--superficie-2); border-color: var(--tinta); }
    .zona input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
    .pegar-abrir { align-self: flex-start; }
    .pegar { display: flex; flex-direction: column; gap: var(--e-2); }
    .pegar textarea { min-height: 10rem; font-family: var(--mono, monospace); font-size: 0.8125rem; }
    .versiones { margin: 0; padding-left: var(--e-5); display: flex; flex-direction: column; gap: var(--e-2); }
    .versiones li { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-1) var(--e-2); }
    .versiones li.vista strong { text-decoration: underline; }
    .mas summary { cursor: pointer; font-weight: 600; }
    .mas[open] { gap: var(--e-4); }

    /* Modo pasos (spec 033): los seis pasos a la izquierda y el elegido a la derecha. */
    .con-pasos { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--e-4); margin-bottom: var(--e-4); }
    @media (min-width: 768px) { .con-pasos { grid-template-columns: 15rem minmax(0, 1fr); align-items: start; } }
    .paso { margin-bottom: 0; min-width: 0; }
    .paso h2 { font-size: 1.25rem; }
    .explica { color: var(--texto-sec); }
    .candado { border: 1px dashed var(--borde-fuerte); background: var(--superficie-2); }
    .pie { display: flex; flex-wrap: wrap; justify-content: space-between; gap: var(--e-2); padding-top: var(--e-3); border-top: 1px solid var(--borde); }
    .pie .primary { margin-left: auto; }
    .direccion { display: flex; flex-wrap: wrap; align-items: flex-end; gap: var(--e-2); }
    .direccion .campo { flex: 1 1 18rem; }
    .direccion input { font-family: var(--mono, monospace); }
    .dominio { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-2) var(--e-3); overflow-wrap: anywhere; }
    .dominio p { flex: 1 1 18rem; }
    .alternativa { display: flex; flex-direction: column; gap: var(--e-2); }
    .alternativa summary { cursor: pointer; color: var(--texto-sec); font-size: 0.875rem; }
    .alternativa[open] summary { margin-bottom: var(--e-3); }
    .resumen, .comprobaciones { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .resumen li {
      display: flex; flex-wrap: wrap; justify-content: space-between; gap: var(--e-1) var(--e-3);
      padding: var(--e-2) var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-sm);
    }
    .resumen li.falta { color: var(--texto-sec); }
    .resumen .valor { color: var(--texto-sec); overflow-wrap: anywhere; min-width: 0; }
    .entregar { display: flex; flex-direction: column; gap: var(--e-2); padding: var(--e-3) var(--e-4); border: 1px solid var(--tinta); border-radius: var(--r-md); }
    .comprobaciones li {
      display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-2) var(--e-3);
      padding: var(--e-2) var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-sm);
    }
    .comprobaciones li > div { flex: 1 1 16rem; min-width: 0; }
    .comprobaciones .titulo-c { font-weight: 600; overflow-wrap: anywhere; }
    .comprobaciones li.ok .marca { color: var(--ok-texto); }
    .comprobaciones .detalle { font-size: 0.875rem; color: var(--texto-sec); overflow-wrap: anywhere; }
    .comprobaciones .detalle.error { color: var(--peligro); }
    .publicada {
      display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-2) var(--e-3);
      padding: var(--e-3) var(--e-4); border-radius: var(--r-md); background: var(--ok-fondo); color: var(--ok-texto);
    }
  `,
})
export class VarianteDetallePage {
  private readonly api = inject(CampanasApi);
  private readonly gestion = inject(GestionEventos);
  private readonly router = inject(Router);
  private id = '';

  protected readonly variante = signal<VarianteDetalle | null>(null);
  protected readonly campana = signal<Campana | null>(null);

  /** En qué paso va y qué hacer ahora (arriba de todo, ver GuiaVariante). */
  protected readonly guia = computed(() => {
    const v = this.variante();
    if (!v || this.pasos()?.estado === 'PUBLICADA') return null;
    return guiaDe(v, this.campana()?.diaEventoId ?? null);
  });

  protected irA(seccion: SeccionVariante): void {
    // En el paso 4 de una landing subida, lo que falta es la página final, al final de la sección; un sitio del
    // generador ya está publicado y su link se ve al aprobar.
    const destino = seccion !== 'compartir' ? 'paso-' + seccion : this.conPaginaFinal() ? 'pagina-final' : 'paso-aprobar';
    document.getElementById(destino)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);

  /** La versión en la vista previa; `null` = la vigente. */
  protected readonly version = signal<number | null>(null);
  protected readonly versionVista = computed(() => this.version() ?? this.variante()?.versionVigente ?? null);
  protected readonly versiones = computed(() => [...(this.variante()?.versiones ?? [])].sort((a, b) => b.numero - a.numero));
  protected readonly etiqueta = computed(() => {
    const v = this.variante();
    if (!v) return '';
    const p = this.pasos();
    if (p && v.estado !== 'ARCHIVADA') return p.etiqueta;
    return v.etiqueta || estadoDerivado(v);
  });
  protected readonly tono = computed(() => tonoDeEtiqueta(this.etiqueta()));

  // ------------------------------------------------------------------ los seis pasos (spec 033)

  /** Los pasos del servidor; `null` si el backend todavía no los tiene (la pantalla sigue como antes). */
  protected readonly pasos = signal<Pasos | null>(null);
  /** El paso que eligió la persona; `null` = el que toca. */
  private readonly pasoElegido = signal<number | null>(null);
  /** Se publicó con la pantalla abierta: se queda en el paso 6 para ver «Publicada…» (al volver, modo normal). */
  private readonly publicadaAhora = signal(false);

  protected readonly modoPasos = computed(() => {
    const p = this.pasos();
    if (!p || this.variante()?.estado === 'ARCHIVADA') return false;
    return p.estado === 'PREPARANDO' || p.estado === 'APROBADA' || (p.estado === 'PUBLICADA' && this.publicadaAhora());
  });
  protected readonly elegido = computed(() => this.pasoElegido() ?? this.pasos()?.pasoActual ?? 1);
  protected readonly pasoVisto = computed(() => this.pasos()?.pasos.find((x) => x.n === this.elegido()) ?? null);
  protected readonly esGenerador = computed(() => this.pasos()?.origen === 'GENERADOR');
  protected readonly tituloTarjeta = computed(() => cabeceraDePaso(this.elegido(), this.esGenerador()).titulo);
  protected readonly explicacion = computed(() => cabeceraDePaso(this.elegido(), this.esGenerador()).explicacion);
  protected readonly aprobadaEnPasos = computed(() => {
    const p = this.pasos();
    return !!p && (p.estado === 'APROBADA' || p.estado === 'PUBLICADA');
  });
  protected readonly enlaceLanding = computed(() => {
    const d = this.pasos()?.direccion;
    return d ? (d.modo === 'OTRA_WEB' ? d.direccion : d.link) ?? d.direccion ?? d.link : null;
  });

  protected tituloDe(n: number): string {
    return this.pasos()?.pasos.find((x) => x.n === n)?.titulo ?? '';
  }

  /** El resumen del paso 5: los pasos 1–4 con lo que se hizo en cada uno. */
  protected readonly resumen = computed(() => {
    const p = this.pasos();
    if (!p) return [];
    return p.pasos
      .filter((x) => x.n <= 4)
      .map((x) => {
        let valor = x.nota;
        if (x.clave === 'DIRECCION') {
          const d = p.direccion;
          const dir = d.modo === 'LINK_DEL_CRM' ? d.link : (d.direccion ?? d.link);
          if (dir) valor = sinEsquema(dir);
        }
        return { titulo: x.titulo, valor, hecho: x.estado === 'HECHO' };
      });
  });

  /** El único botón principal del pie: seguir al siguiente paso. Sin botón en el 6 y en el 5 antes de aprobar. */
  protected readonly botonSeguir = computed(() => {
    const p = this.pasos();
    const visto = this.pasoVisto();
    const n = this.elegido();
    if (!p || !visto || visto.estado === 'BLOQUEADO' || n >= p.pasos.length) return null;
    if (n === 5 && visto.estado !== 'HECHO') return null;
    const hecho = visto.estado === 'HECHO';
    if (n === 4 && !this.esGenerador() && p.direccion.dominio && p.direccion.habilitado === false && p.direccion.modo === 'OTRA_WEB') {
      return { texto: 'Falta que el dominio esté habilitado', deshabilitado: true };
    }
    return { texto: `Seguir al paso ${n + 1}`, deshabilitado: !hecho };
  });

  protected elegirPaso(n: number): void {
    const total = this.pasos()?.pasos.length ?? 6;
    if (n < 1 || n > total) return;
    this.pasoElegido.set(n);
    this.avisoPaso.set(null);
  }

  protected readonly avisoPaso = signal<{ texto: string; malo: boolean } | null>(null);

  // Paso 4 · la dirección en Systeme.io
  protected readonly direccionEscrita = signal('');
  protected readonly guardandoDireccion = signal(false);
  protected readonly comprobandoDominio = signal(false);
  protected readonly direccionCambiada = computed(
    () => this.direccionEscrita().trim() !== (this.pasos()?.direccion.direccion ?? ''),
  );

  protected async guardarDireccion(): Promise<void> {
    const v = this.variante();
    if (!v || this.guardandoDireccion()) return;
    const texto = this.direccionEscrita().trim();
    this.guardandoDireccion.set(true);
    this.avisoPaso.set(null);
    try {
      this.ponerPasos(await this.api.fijarDireccion(v.id, texto || null));
      this.avisoPaso.set({ texto: texto ? 'Dirección guardada.' : 'Dirección quitada.', malo: false });
    } catch (e) {
      this.avisoPaso.set({ texto: errorLegible(e, 'No se pudo guardar la dirección.'), malo: true });
    } finally {
      this.guardandoDireccion.set(false);
    }
  }

  /** «Ya lo habilitaron · comprobar»: el servidor vuelve a mirar la configuración. */
  protected async comprobarDominio(): Promise<void> {
    this.comprobandoDominio.set(true);
    try {
      await this.recargarPasos();
      const d = this.pasos()?.direccion;
      if (d?.habilitado === false) this.avisoPaso.set({ texto: `${d.dominio} sigue sin poder inscribir.`, malo: true });
    } finally {
      this.comprobandoDominio.set(false);
    }
  }

  /** Una subida que elige el link del CRM deja de tener dirección en otra web. */
  protected async rutaElegidaEnSubida(v: VarianteDetalle): Promise<void> {
    this.variante.set(v);
    if (this.pasos()?.direccion.direccion) {
      try {
        this.ponerPasos(await this.api.fijarDireccion(v.id, null));
        this.direccionEscrita.set('');
        return;
      } catch (e) {
        this.avisoPaso.set({ texto: errorLegible(e, 'No se pudo quitar la dirección de Systeme.io.'), malo: true });
      }
    }
    await this.recargarPasos();
  }

  protected rutaGuardada(v: VarianteDetalle): void {
    this.variante.set(v);
    void this.recargarPasos();
  }

  protected medicionGuardada(v: VarianteDetalle): void {
    this.variante.set(v);
    void this.recargarPasos();
  }

  // Paso 6 · comprobar
  protected readonly abriendoPrueba = signal(false);
  /** Por si el navegador bloquea la pestaña nueva: el mismo enlace, a mano. */
  protected readonly enlacePrueba = signal<string | null>(null);
  protected readonly marcandoMeta = signal(false);
  protected readonly comprobandoLink = signal(false);
  protected readonly errorLink = signal<string | null>(null);
  /** El link del CRM se comprueba solo una vez al entrar al paso 6; después, con «Reintentar». */
  private linkComprobadoPara: string | null = null;

  protected async abrirPrueba(): Promise<void> {
    const v = this.variante();
    if (!v) return;
    this.abriendoPrueba.set(true);
    this.avisoPaso.set(null);
    try {
      const { url } = await this.api.enlacePrueba(v.id);
      this.enlacePrueba.set(url);
      window.open(url, '_blank', 'noopener');
      this.avisoPaso.set({ texto: 'El enlace de prueba vale 24 horas. Llena el formulario de la página que se abrió.', malo: false });
    } catch (e) {
      this.avisoPaso.set({ texto: errorLegible(e, 'No se pudo preparar el enlace de prueba.'), malo: true });
    } finally {
      this.abriendoPrueba.set(false);
    }
  }

  protected async metaVisto(): Promise<void> {
    const v = this.variante();
    if (!v) return;
    this.marcandoMeta.set(true);
    try {
      this.ponerPasos(await this.api.marcarMetaVisto(v.id));
    } catch (e) {
      this.avisoPaso.set({ texto: errorLegible(e, 'No se pudo guardar.'), malo: true });
    } finally {
      this.marcandoMeta.set(false);
    }
  }

  protected async comprobarLink(): Promise<void> {
    const v = this.variante();
    if (!v || this.comprobandoLink()) return;
    this.comprobandoLink.set(true);
    try {
      this.ponerPasos(await this.api.comprobarLink(v.id));
      this.errorLink.set(null);
    } catch (e) {
      this.errorLink.set(errorLegible(e, 'No pudimos abrir el link.'));
    } finally {
      this.comprobandoLink.set(false);
    }
  }

  /** Guarda los pasos que llegan del servidor y nota si la landing se acaba de publicar. */
  private ponerPasos(p: Pasos): void {
    const antes = this.pasos();
    if (p.estado === 'PUBLICADA' && antes && antes.estado !== 'PUBLICADA') {
      this.publicadaAhora.set(true);
      this.avisoPaso.set(null); // «el enlace vale 24 horas» ya no sirve: está publicada
    }
    this.pasos.set(p);
  }

  async recargarPasos(): Promise<void> {
    const id = this.id;
    try {
      const p = await this.api.pasos(id);
      if (id === this.id) this.ponerPasos(p);
    } catch {
      // Sin pasos (backend viejo o fallo de red): se queda con lo que había.
    }
  }
  protected readonly nombreParaSaludo = computed(() => this.campana()?.nombre ?? this.variante()?.nombre ?? '');

  protected readonly encima = signal(false);
  protected readonly subiendo = signal(false);
  protected readonly avisoSubida = signal<{ texto: string; malo: boolean } | null>(null);
  /** «Pega el código»: el bloque HTML tal como está en Systeme.io, sin pasar por un archivo. */
  protected readonly pegando = signal(false);
  protected readonly hayCodigo = signal(false);

  protected readonly nombre = signal('');
  protected readonly ocupado = signal(false);
  protected readonly confirmandoArchivar = signal(false);
  protected readonly avisoMas = signal<{ texto: string; malo: boolean } | null>(null);
  protected readonly eventos = signal<EventoAdminResumen[]>([]);
  /** «jue, 2 oct · 18:00–21:00 · Hotel Libertador · Gratis»: lo que la landing toma de su campaña. */
  protected datosFijos(c: Campana): string {
    return datosFijosDeCampana(c);
  }

  protected readonly eventoDeCampana = computed(() => {
    const id = this.campana()?.eventoId;
    return this.eventos().find((e) => e.id === id) ?? null;
  });
  protected readonly eventoDestino = signal('');
  protected readonly destinos = signal<Campana[]>([]);
  protected readonly campanaDestino = signal('');
  protected readonly nombreCopia = signal('');

  protected readonly tamano = tamanoLegible;

  constructor() {
    const destroyRef = inject(DestroyRef);
    let sondeo: ReturnType<typeof setInterval> | null = null;
    const parar = () => {
      if (sondeo) clearInterval(sondeo);
      sondeo = null;
    };
    destroyRef.onDestroy(parar);

    // Paso 6: mientras falten comprobaciones, se vuelve a mirar cada 5 s; se para al salir del paso o al publicarse.
    effect((onCleanup) => {
      const enSeis = this.modoPasos() && this.elegido() === 6 && this.pasos()?.estado === 'APROBADA';
      if (!enSeis) return;
      sondeo = setInterval(() => void this.recargarPasos(), SONDEO_PASOS_MS);
      onCleanup(parar);
    });

    // Paso 6 de una landing en el link del CRM: el CRM abre el link una vez al entrar; si falla, «Reintentar».
    effect(() => {
      const p = this.pasos();
      if (!this.modoPasos() || this.elegido() !== 6 || p?.estado !== 'APROBADA' || p.direccion.modo !== 'LINK_DEL_CRM') return;
      const abrio = p.comprobaciones.find((c) => c.clave === 'ABRIO');
      if (!abrio || abrio.ok || this.linkComprobadoPara === p.varianteId) return;
      this.linkComprobadoPara = p.varianteId;
      untracked(() => void this.comprobarLink());
    });

    // Al duplicar se navega a otra variante con el mismo componente: se escucha el parámetro.
    inject(ActivatedRoute)
      .paramMap.pipe(takeUntilDestroyed())
      .subscribe((p) => {
        this.id = p.get('id') ?? '';
        this.cargando.set(true);
        this.errorCarga.set(null);
        this.version.set(null);
        this.avisoSubida.set(null);
        this.pasos.set(null);
        this.pasoElegido.set(null);
        this.publicadaAhora.set(false);
        this.errorLink.set(null);
        this.linkComprobadoPara = null;
        this.enlacePrueba.set(null);
        void this.cargar();
      });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  /** La versión vigente es un sitio del generador de landings (specs/010): se publica, no se descarga. */
  protected readonly esSitio = computed(() => {
    const v = this.variante();
    return !!v?.versiones.find(x => x.numero === v.versionVigente)?.sitio;
  });

  /**
   * La página final se copia en el Paso 4: una landing subida (la vigente o la aprobada no es un sitio del
   * generador). Un sitio del generador se publica al aprobar y no se descarga.
   */
  protected readonly conPaginaFinal = computed(() => {
    const v = this.variante();
    if (!v?.versionVigente) return false;
    const aprobada = v.versiones.find((x) => x.numero === v.versionAprobada);
    return aprobada ? !aprobada.sitio : !this.esSitio();
  });

  // ------------------------------------------------------------------ subir

  protected elegir(e: Event): void {
    const input = e.target as HTMLInputElement;
    const archivo = input.files?.[0];
    input.value = '';
    if (archivo) void this.subir(archivo);
  }

  protected soltar(e: DragEvent): void {
    e.preventDefault();
    this.encima.set(false);
    const archivo = e.dataTransfer?.files?.[0];
    if (archivo) void this.subir(archivo);
  }

  /** El código pegado se sube igual que un archivo: la vista previa, la revisión y la medición no notan la diferencia. */
  protected async subirCodigo(area: HTMLTextAreaElement): Promise<void> {
    const v = this.variante();
    if (!v || this.subiendo()) return;
    const error = errorDeCodigo(area.value);
    if (error) return this.avisoSubida.set({ texto: error, malo: true });
    const subida = await this.subir(new File([area.value], `${v.codigo}-pegado.html`, { type: 'text/html' }));
    if (subida) {
      area.value = '';
      this.cerrarPegar();
    }
  }

  protected cerrarPegar(): void {
    this.pegando.set(false);
    this.hayCodigo.set(false);
  }

  /** `true` si se subió (o ya era la vigente). */
  protected async subir(archivo: File): Promise<boolean> {
    const v = this.variante();
    if (!v || this.subiendo()) return false;
    const error = errorDeArchivo(archivo);
    if (error) {
      this.avisoSubida.set({ texto: error, malo: true });
      return false;
    }

    this.subiendo.set(true);
    this.avisoSubida.set(null);
    try {
      // La página final del CRM (lo que quedó en Systeme.io) vuelve sin el registro ni la medición del CRM.
      const { html, quitado } = sinCodigoDelCrm(await archivo.text());
      const r = await this.api.subirVersion(v.id, quitado ? new File([html], archivo.name, { type: 'text/html' }) : archivo);
      await this.recargar();
      this.version.set(null);
      const n = this.variante()?.versionVigente;
      const nota = quitado
        ? ' Traía el registro y la medición del CRM: se quitaron, y la página final los vuelve a poner.'
        : '';
      this.avisoSubida.set(
        r.sinCambios
          ? { texto: 'Esa página ya es la vigente: no se creó otra versión.' + nota, malo: false }
          : { texto: `Subida la v${n}. La revisión empieza sola.` + nota, malo: false },
      );
      return true;
    } catch (e) {
      this.avisoSubida.set({ texto: errorDeSubida(e) ?? errorLegible(e, 'No se pudo subir el HTML.'), malo: true });
      return false;
    } finally {
      this.subiendo.set(false);
    }
  }

  // ------------------------------------------------------------------ más

  /** Avisos del backend al guardar la frase de entrada (choque con otra campaña). */
  protected readonly avisosFrase = signal<string[]>([]);

  protected async guardarSaludo(saludoWa: string | null): Promise<void> {
    const v = this.variante();
    if (!v) return;
    await this.hacer(async () => {
      const r = await this.api.editarVariante(v.id, { saludoWa });
      this.avisosFrase.set((r && r.avisos) || []);
      this.variante.set({ ...v, saludoWa });
      return 'Frase guardada.';
    }, 'No se pudo guardar la frase.');
  }

  protected async renombrar(): Promise<void> {
    const v = this.variante();
    const nombre = this.nombre().trim();
    if (!v || !nombre) return;
    await this.hacer(async () => {
      await this.api.editarVariante(v.id, { nombre });
      this.variante.set({ ...v, nombre });
      return 'Nombre guardado.';
    }, 'No se pudo renombrar (¿ya hay otra landing con ese nombre en la campaña?).');
  }

  protected async elegirEventoDestino(eventoId: string): Promise<void> {
    this.eventoDestino.set(eventoId);
    this.campanaDestino.set('');
    try {
      const lista = await this.api.listar(eventoId);
      if (this.eventoDestino() === eventoId) this.destinos.set(lista.filter((c) => c.estado === 'ACTIVA'));
    } catch {
      this.destinos.set([]);
    }
  }

  protected async duplicar(): Promise<void> {
    const v = this.variante();
    if (!v) return;
    await this.hacer(async () => {
      const copia = await this.api.duplicar(v.id, { campanaId: this.campanaDestino(), nombre: this.nombreCopia().trim() });
      await this.router.navigate(['/variantes', copia.id]);
      return `Copia «${copia.nombre}» creada.`;
    }, 'No se pudo duplicar (¿ya hay una landing con ese nombre en esa campaña?).');
  }

  protected async archivar(): Promise<void> {
    const v = this.variante();
    this.confirmandoArchivar.set(false);
    if (!v) return;
    await this.hacer(async () => {
      await this.api.archivarVariante(v.id);
      await this.recargar();
      return 'Landing archivada.';
    }, 'No se pudo archivar.');
  }

  /** Vuelve a pedir el detalle (tras subir, descartar, aprobar o mientras se revisa). */
  async recargar(): Promise<void> {
    try {
      const pasos = this.recargarPasos();
      this.variante.set(await this.api.variante(this.id));
      await pasos;
    } catch (e) {
      this.avisoSubida.set({ texto: errorLegible(e, 'No se pudo actualizar la variante.'), malo: true });
    }
  }

  private async hacer(op: () => Promise<string>, respaldo: string): Promise<void> {
    this.ocupado.set(true);
    try {
      this.avisoMas.set({ texto: await op(), malo: false });
    } catch (e) {
      this.avisoMas.set({ texto: errorLegible(e, respaldo), malo: true });
    } finally {
      this.ocupado.set(false);
    }
  }

  private async cargar(): Promise<void> {
    try {
      const v = await this.api.variante(this.id);
      this.variante.set(v);
      this.nombre.set(v.nombre);
      this.nombreCopia.set(`${v.nombre} (copia)`);
      // Los pasos se piden a la vez que la campaña; si fallan (backend sin pasos), la pantalla es la de siempre.
      const id = this.id;
      const [c, pasos] = await Promise.all([this.api.campana(v.campanaId), this.api.pasos(id).catch(() => null)]);
      if (id === this.id) {
        this.pasos.set(pasos);
        // Se abre en el primer paso sin terminar y se queda ahí hasta que la persona siga: si el servidor da otro paso
        // por hecho (p. ej. al comprobar el dominio), la tarjeta no salta sola.
        this.pasoElegido.set(pasos?.pasoActual ?? null);
        this.direccionEscrita.set(pasos?.direccion.direccion ?? '');
      }
      this.campana.set(c);
      this.cargando.set(false);
      // Para duplicar: por defecto, otra campaña del mismo evento.
      this.eventoDestino.set(c.eventoId);
      const [eventos, delEvento] = await Promise.all([
        this.gestion.listar().catch(() => [] as EventoAdminResumen[]),
        this.api.listar(c.eventoId).catch(() => [] as Campana[]),
      ]);
      this.eventos.set(eventos);
      this.destinos.set(delEvento.filter((x) => x.estado === 'ACTIVA'));
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudo cargar la variante.'));
    } finally {
      this.cargando.set(false);
    }
  }
}
