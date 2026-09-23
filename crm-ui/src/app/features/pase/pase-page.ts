import { Component, computed, inject, signal } from '@angular/core';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import { codificarPase } from '../../core/qr/pase';
import { svgDe } from '../../core/qr/qr-svg';
import { formatoDia } from '../../shared/fechas';

/**
 * Saca tu entrada: `/pase`.
 *
 * El enlace que se reparte por WhatsApp. Sustituye a las landings de campaña, y
 * la diferencia está en de dónde salen las sesiones: aquéllas las llevaban
 * escritas dentro y había que recompilar con cada evento nuevo; ésta las lee de
 * `/api/eventos`, así que los del mes que viene aparecen solos en cuanto se
 * siembran.
 *
 * **Sirve igual para inscribirse y para recuperar la entrada perdida.** No hay
 * dos flujos porque `/api/intake` es idempotente por teléfono y evento: a quien
 * ya está inscrito le devuelve 200 con su mismo ticket, y a quien no, 201 con
 * uno nuevo. Quien perdió el correo pone su número y recupera su QR.
 *
 * Las tres decisiones de {@link EntradaPage} valen aquí igual —el QR sobre
 * blanco pase lo que pase, y empujar a la captura de pantalla—, con una cuarta
 * propia: **el formulario pide lo mínimo**. Nombre, celular y correo. Cada campo
 * de más es gente que abandona a mitad, y nada más se usa en la puerta.
 */

interface DiaApi {
  id: string;
  fecha: string;
  inicio?: string;
  fin?: string;
}

interface EventoApi {
  id: string;
  slug: string;
  nombre: string;
  sede?: string;
  dias: DiaApi[];
}

interface TicketApi {
  diaEventoId?: string;
  fecha?: string;
  token?: string;
}

interface IntakeResponse {
  asistenteId?: string;
  estado?: string;
  tickets?: TicketApi[];
}

/** Número del bot de WhatsApp para recibir confirmaciones de asistencia. */
const BOT_WHATSAPP_NUMERO = '51928439930';
const PREFIJO_PAIS = '+51';
const CONSENTIMIENTO_VERSION = '2026-09-v1';
const CONSENTIMIENTO_TEXTO =
  'Autorizo a RENASER a enviarme por WhatsApp y correo mi entrada, los recordatorios y la ' +
  'información de esta sesión. Puedo pedir la baja en cualquier momento respondiendo BAJA.';

/**
 * El evento a preseleccionar: el que pide el enlace (`/pase?evento=<slug>`, el que
 * reparte la gestión de eventos) si está abierto; si no, el primero abierto. Un
 * slug pedido que ya cerró o no existe no deja el formulario en blanco.
 */
export function slugInicial(abiertos: readonly { slug: string }[], pedido: string | null): string {
  if (pedido && abiertos.some((e) => e.slug === pedido)) return pedido;
  return abiertos[0]?.slug ?? '';
}

@Component({
  selector: 'app-pase-page',
  template: `
    <main class="pase">
      @if (entrada(); as e) {
        <!-- ------------------------------------------------ ya tiene su entrada -->
        <article class="listo">
          <p class="kicker">Tu entrada está lista</p>
          <h1>{{ e.sesion }}</h1>
          <p class="fecha">{{ dia(e.fecha) }}</p>

          <div class="lienzo">
            <div class="qr-codigo" [innerHTML]="svg()"></div>
          </div>

          <p class="nombre">{{ e.nombre }}</p>
          <p class="captura">
            <strong>Hazle una captura de pantalla.</strong> En la puerta se lee desde tu
            teléfono, y así la tienes aunque te quedes sin datos.
          </p>

          <div class="avisoGrupo">
            <strong>Confirma tu asistencia por WhatsApp.</strong> Haz clic abajo para enviar tu
            mensaje de confirmación a nuestro bot y asegurar tu lugar.
          </div>

          <div class="acciones">
            <a class="boton grupo" [href]="enlaceWhatsApp(e)" target="_blank" rel="noopener">
              Confirmar asistencia por WhatsApp
            </a>
            <a class="boton secundario" [href]="e.enlace">Abrir mi entrada en una página</a>
          </div>

          <p class="nota">También te la enviamos a {{ e.correo }}.</p>
        </article>
      } @else {
        <!-- ------------------------------------------------ formulario -->
        <form class="formulario" (submit)="enviar($event)">
          <p class="kicker">RENASER</p>
          <h1>Saca tu entrada</h1>
          <p class="entradilla">
            Elige tu sesión y te damos tu código QR al instante. También te llega por correo.
          </p>

          @if (cargando()) {
            <p class="aviso">Cargando las sesiones…</p>
          } @else if (eventos().length === 0) {
            <p class="aviso malo">
              No hay sesiones abiertas ahora mismo. Escríbenos por WhatsApp y te ayudamos.
            </p>
          } @else {
            <label>
              <span>Sesión</span>
              <select name="sesion" [value]="slug()" (change)="elegir($event)" required>
                @for (ev of eventos(); track ev.slug) {
                  <option [value]="ev.slug" [disabled]="sesionCerrada(ev)">
                    {{ ev.nombre }} · {{ dia(primerDia(ev)) }}{{ sesionCerrada(ev) ? ' (Cerrado)' : '' }}
                  </option>
                }
              </select>
            </label>

            <label>
              <span>Nombre y apellidos</span>
              <input name="nombre" [value]="nombre()" (input)="nombre.set(valor($event))"
                     autocomplete="name" required />
            </label>

            <label>
              <span>Celular</span>
              <input name="telefono" type="tel" [value]="telefono()"
                     (input)="telefono.set(valor($event))" autocomplete="tel"
                     placeholder="999 888 777" required />
            </label>

            <label>
              <span>Correo electrónico</span>
              <input name="correo" type="email" [value]="correo()"
                     (input)="correo.set(valor($event))" autocomplete="email" required />
            </label>

            <label class="consentimiento">
              <input type="checkbox" [checked]="acepta()" (change)="acepta.set(marcado($event))" />
              <span>{{ textoConsentimiento }}</span>
            </label>

            @if (error(); as msg) {
              <p class="aviso malo">{{ msg }}</p>
            }

            <button type="submit" [disabled]="enviando()">
              {{ enviando() ? 'Un momento…' : 'Sacar mi entrada' }}
            </button>

            <p class="nota">
              Si ya te inscribiste, pon el mismo número y recuperas tu entrada.
            </p>
          }
        </form>
      }
    </main>
  `,
  styles: `
    /* Paleta clara fijada a mano, como en /entrada y por el mismo motivo: el QR
       necesita contraste y un tema oscuro heredado del sistema lo arruinaría. */
    :host {
      display: block;
      min-height: 100dvh;
      background: #f4f5f7;
      color: #18181b;
      font: 15px/1.55 system-ui, -apple-system, 'Segoe UI', sans-serif;
      padding: 24px 16px 48px;
    }

    .pase { max-width: 440px; margin: 0 auto; }

    .formulario, .listo {
      background: #fff;
      border: 1px solid #e4e4e7;
      border-radius: 20px;
      padding: 26px 22px;
      box-shadow: 0 18px 50px rgb(0 0 0 / 8%);
    }

    .kicker {
      margin: 0;
      font-size: 10.5px;
      font-weight: 800;
      letter-spacing: .14em;
      text-transform: uppercase;
      color: #15803d;
    }

    h1 {
      margin: 8px 0 6px;
      font-size: 25px;
      line-height: 1.15;
      letter-spacing: -.03em;
    }

    .entradilla { margin: 0 0 20px; color: #52525b; }

    label {
      display: block;
      margin-bottom: 14px;
    }

    label > span {
      display: block;
      margin-bottom: 5px;
      font-size: 12.5px;
      font-weight: 600;
      color: #3f3f46;
    }

    input:not([type='checkbox']), select {
      width: 100%;
      min-height: 46px;
      padding: 0 12px;
      border: 1px solid #d4d4d8;
      border-radius: 12px;
      background: #fff;
      color: inherit;
      font: inherit;
    }

    input:focus-visible, select:focus-visible, button:focus-visible, .boton:focus-visible {
      outline: 2px solid #15803d;
      outline-offset: 2px;
    }

    .consentimiento {
      display: flex;
      gap: 10px;
      align-items: flex-start;
      margin: 4px 0 16px;
      font-size: 12.5px;
      line-height: 1.45;
      color: #44484d;
      cursor: pointer;
    }

    .consentimiento input {
      flex: 0 0 auto;
      width: 18px;
      height: 18px;
      margin: 1px 0 0;
      accent-color: #111;
      cursor: pointer;
    }

    button[type='submit'] {
      width: 100%;
      min-height: 50px;
      border: 0;
      border-radius: 999px;
      background: #18181b;
      color: #fff;
      font-size: 14px;
      font-weight: 800;
      cursor: pointer;
    }

    button[type='submit']:disabled { opacity: .6; cursor: progress; }

    .aviso { margin: 10px 0 0; font-size: 12.5px; line-height: 1.45; color: #44484d; }
    .aviso.malo { color: #b42318; font-weight: 600; }

    /* ------------------------------------------------------------- éxito */

    .listo { text-align: center; }
    .listo .fecha { margin: 0 0 18px; font-size: 13px; color: #71717a; }

    .lienzo {
      padding: 12px;
      background: #fff;
      border: 1px solid #e4e4e7;
      border-radius: 14px;
    }

    .nombre { margin: 14px 0 0; font-weight: 700; }
    .captura { margin: 14px 0 0; color: #3f3f46; }

    /* El motivo en recuadro y no como nota al pie: sin él, el botón verde es un
       enlace más y quien lo ve no sabe qué se pierde si no entra. */
    .avisoGrupo {
      margin: 16px 0 0;
      padding: 11px 13px;
      border-radius: 12px;
      background: #e7f7ed;
      border: 1px solid #9ad9b4;
      color: #14532d;
      font-size: 13px;
      line-height: 1.45;
      font-weight: 600;
      text-align: left;
    }

    .acciones { display: flex; flex-direction: column; gap: 8px; margin-top: 16px; }

    .boton {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-height: 46px;
      padding: 0 20px;
      border-radius: 999px;
      background: #18181b;
      color: #fff;
      font-size: 13px;
      font-weight: 800;
      text-decoration: none;
    }

    .boton.secundario { background: #fff; color: #18181b; border: 1px solid #d4d4d8; }

    /* El verde de WhatsApp, no el de la marca: se reconoce a dónde lleva antes
       de leer el texto. */
    .boton.grupo {
      background: #25d366;
      color: #07351d;
      min-height: 52px;
      font-size: 14px;
      box-shadow: 0 8px 20px -6px rgb(37 211 102 / 55%);
    }

    .nota { margin: 14px 0 0; font-size: 11.5px; color: #71717a; }

    @media (prefers-reduced-motion: reduce) {
      * { transition: none !important; animation: none !important; }
    }
  `,
})
export class PasePage {
  private readonly sanitizer = inject(DomSanitizer);

  readonly textoConsentimiento = CONSENTIMIENTO_TEXTO;

  protected readonly eventos = signal<EventoApi[]>([]);
  protected readonly cargando = signal(true);
  protected readonly slug = signal('');
  protected readonly nombre = signal('');
  protected readonly telefono = signal('');
  protected readonly correo = signal('');
  protected readonly acepta = signal(false);
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly entrada = signal<{
    sesion: string;
    fecha: string;
    nombre: string;
    correo: string;
    token: string;
    enlace: string;
  } | null>(null);

  /**
   * El QR lleva el token crudo, no una URL: es lo que el escáner de la puerta
   * espera, y una URL alargaría la carga útil obligando a una versión de QR con
   * más módulos —peor de leer desde una pantalla—.
   */
  protected readonly svg = computed<SafeHtml>(() => {
    const e = this.entrada();
    if (!e) return '';
    // El contenido lo genera `svgDe` a partir del token, no del usuario.
    return this.sanitizer.bypassSecurityTrustHtml(
      svgDe(e.token, { titulo: 'Código QR de tu entrada' }),
    );
  });

  constructor() {
    void this.cargarEventos();
  }

  protected dia(fecha: string): string {
    return fecha ? formatoDia(fecha) : '';
  }

  protected primerDia(ev: EventoApi): string {
    return ev.dias?.[0]?.fecha ?? '';
  }

  /** Detecta si una sesión ya pasó según la fecha local (America/Lima). */
  protected sesionCerrada(ev: EventoApi): boolean {
    const fecha = this.primerDia(ev);
    if (!fecha) return false;
    const hoy = new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Lima' }).format(new Date());
    return fecha < hoy;
  }

  /** Enlace para enviar mensaje de confirmación al bot de WhatsApp. */
  protected enlaceWhatsApp(e: { sesion: string; nombre: string }): string {
    const texto = `¡Hola! Ya completé mi registro para ${e.sesion}. Mi nombre es ${e.nombre}.`;
    return `https://wa.me/${BOT_WHATSAPP_NUMERO}?text=${encodeURIComponent(texto)}`;
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected elegir(e: Event): void {
    this.slug.set((e.target as HTMLSelectElement).value);
  }

  private async cargarEventos(): Promise<void> {
    try {
      const r = await fetch('/api/eventos');
      if (!r.ok) throw new Error(String(r.status));
      const lista = (await r.json()) as EventoApi[];
      // Sin días no se puede inscribir a nadie: se esconden en vez de ofrecer
      // una opción que fallaría al enviar.
      const conDias = lista.filter((ev) => ev.dias?.length);
      // Las sesiones que ya pasaron no se ofrecen siquiera. Enseñarlas en gris
      // invita a intentarlo, y el alta fallaría igual: `cierre_registro_min` las
      // cierra en el servidor. La fila del evento se conserva —ahí viven los
      // asistentes, sus consentimientos y los escaneos de la puerta—; lo único
      // que desaparece es la opción en el desplegable.
      const abiertas = conDias.filter((ev) => !this.sesionCerrada(ev));
      this.eventos.set(abiertas);
      if (abiertas.length === 0) {
        this.error.set('No hay sesiones abiertas en este momento.');
        return;
      }
      this.slug.set(slugInicial(abiertas, new URLSearchParams(location.search).get('evento')));
    } catch {
      this.error.set('No pudimos cargar las sesiones. Recarga la página en un momento.');
    } finally {
      this.cargando.set(false);
    }
  }

  protected async enviar(evento: Event): Promise<void> {
    evento.preventDefault();
    if (this.enviando()) return;

    const fallo = this.validar();
    if (fallo) {
      this.error.set(fallo);
      return;
    }

    this.error.set(null);
    this.enviando.set(true);

    const ev = this.eventos().find((x) => x.slug === this.slug());
    const fecha = ev ? this.primerDia(ev) : '';

    try {
      const r = await fetch('/api/intake', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          eventoSlug: this.slug(),
          nombre: this.nombre().trim(),
          telefono: this.e164(),
          email: this.correo().trim(),
          dias: fecha ? [fecha] : [],
          // Los nombres no son los obvios y el backend rechaza con 400 si se
          // equivocan: `textoVersion`, `textoAceptado` y `canalOrigen`, que es un
          // enum cerrado —LANDING, CTWA, IMPORTACION—. Se manda LANDING porque es
          // el mismo camino: una pagina publica que la persona rellena a mano.
          consentimiento: {
            aceptado: true,
            textoVersion: CONSENTIMIENTO_VERSION,
            textoAceptado: CONSENTIMIENTO_TEXTO,
            canalOrigen: 'LANDING',
          },
        }),
      });

      if (!r.ok) {
        const cuerpo = await r.text().catch(() => '');
        let detalle = cuerpo;
        let codigo: string | undefined;
        try {
          const parsed = JSON.parse(cuerpo) as { detail?: string; message?: string; code?: string };
          detalle = parsed.detail ?? parsed.message ?? cuerpo;
          codigo = parsed.code;
        } catch {
          /* no era JSON: sirve el texto crudo */
        }
        console.error('intake %d (%s): %s', r.status, codigo, detalle);
        if (codigo === 'REGISTRO_CERRADO') {
          throw new Error('registro-cerrado');
        }
        if (codigo === 'SUPRIMIDO') {
          throw new Error('suprimido');
        }
        if (codigo === 'SIN_CONSENTIMIENTO') {
          throw new Error('sin-consentimiento');
        }
        throw new Error(detalle || `HTTP ${r.status}`);
      }

      const datos = (await r.json()) as IntakeResponse;
      const token = datos.tickets?.find((t) => t.token)?.token;
      if (!token) throw new Error('sin-ticket');

      const enlace = `/entrada#${codificarPase({
        token,
        nombre: this.nombre().trim(),
        sesion: ev?.nombre ?? '',
        fecha,
      })}`;

      this.entrada.set({
        sesion: ev?.nombre ?? 'Tu entrada',
        fecha,
        nombre: this.nombre().trim(),
        correo: this.correo().trim(),
        token,
        enlace,
      });
    } catch (e) {
      const msg = e instanceof Error ? e.message : '';
      if (msg === 'registro-cerrado') {
        this.error.set(
          'El registro para esta sesión ya cerró. Elige otra fecha o contáctanos por WhatsApp.',
        );
      } else if (msg === 'suprimido') {
        this.error.set(
          'Este número pidió no recibir más mensajes. Escríbenos por WhatsApp si quieres volver a activarlo.',
        );
      } else if (msg === 'sin-consentimiento') {
        this.error.set('Necesitamos tu autorización para enviarte la entrada.');
      } else if (msg === 'sin-ticket') {
        this.error.set(
          'Tu inscripción quedó registrada, pero no pudimos generar el QR. Escríbenos por WhatsApp.',
        );
      } else {
        this.error.set(
          'No pudimos completar tu inscripción. Revisa tus datos y vuelve a intentarlo.',
        );
      }
    } finally {
      this.enviando.set(false);
    }
  }

  /** Acepta lo que la gente escribe de verdad: con espacios, guiones o prefijo. */
  private e164(): string {
    const limpio = this.telefono().replace(/[^\d+]/g, '');
    if (limpio.startsWith('+')) return limpio;
    const sinCeros = limpio.replace(/^0+/, '');
    return `${PREFIJO_PAIS}${sinCeros}`;
  }

  private validar(): string | null {
    if (!this.slug()) return 'Elige la sesión a la que quieres venir.';
    if (this.nombre().trim().length < 3) return 'Escribe tu nombre y apellidos.';
    if (!/^\+\d{8,15}$/.test(this.e164())) return 'Revisa tu número de celular.';
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(this.correo().trim())) {
      return 'Revisa tu correo electrónico.';
    }
    if (!this.acepta()) return 'Necesitamos tu autorización para enviarte la entrada.';
    return null;
  }
}
