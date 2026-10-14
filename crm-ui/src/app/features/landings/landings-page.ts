import { Component, DestroyRef, ElementRef, inject, signal, viewChild } from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';
import { ActivatedRoute, Router } from '@angular/router';
import { AparienciaStore, type Apariencia } from '../../core/apariencia/apariencia';
import { hashValido, mensajeGenerador, rutaInterna, urlGenerador } from '../../core/generador/generador';

/** Lo que tiene una pantalla con cambios que se pueden perder al salir. */
export interface ConCambiosSinGuardar {
  puedeSalir(): Promise<boolean>;
}

/** Cuánto se espera a que el generador conteste si tiene algo sin guardar. */
const ESPERA_CAMBIOS_MS = 600;

/**
 * El color de acento de la consola, en hex: el azul y la tinta cambian con el tema (los valores de --azul y de
 * la tinta en styles.scss); uno elegido en Ajustes ya es un hex.
 */
export function acentoEnHex(a: Pick<Apariencia, 'acento'>, oscuro: boolean): string {
  if (a.acento === 'azul') return oscuro ? '#2f5fe0' : '#1d4ed8';
  if (a.acento === 'tinta') return oscuro ? '#ececef' : '#18181b';
  return a.acento;
}

/** El src del iframe: el panel en modo consola, con el tema y el acento de la consola y adónde ir. */
export function srcGenerador(base: string, op: { tema: 'claro' | 'oscuro'; acento: string | null; varianteId: string | null; hash: string | null }): string {
  const url = new URL(base);
  url.searchParams.set('consola', '1');
  url.searchParams.set('tema', op.tema);
  if (op.acento && /^#[0-9a-f]{6}$/i.test(op.acento)) url.searchParams.set('acento', op.acento);
  if (op.varianteId && /^[0-9a-f-]{36}$/i.test(op.varianteId)) url.searchParams.set('crm_variante', op.varianteId);
  if (hashValido(op.hash)) url.hash = op.hash;
  return url.toString();
}

/**
 * «Landings»: el generador de landings (specs/010) dentro de la consola. Es el mismo panel de siempre
 * (landing-service/panel), abierto en un iframe con el tema de la consola; entra con la clave de la sesión
 * (core/generador). Lo que el panel abre (datos de un evento, su diseño) queda en la URL (?h=…), así que
 * recargar o compartir el enlace vuelve al mismo lugar. Si tiene cambios sin guardar, avisa antes de salir.
 */
@Component({
  selector: 'app-landings-page',
  template: `
    @switch (estado()) {
      @case ('buscando') {
        <p class="estado" role="status">Abriendo el generador de landings…</p>
      }
      @case ('apagado') {
        <section class="card apagado" role="alert">
          <h1>El generador de landings no responde</h1>
          <p>No se pudo abrir {{ base }}. En el servidor se enciende una vez, siguiendo <code>deploy/landings.md</code>;
            en local, arranca el panel con <code>npm start</code> en <code>landing-service/panel</code>.</p>
          <p><button type="button" (click)="buscar()">Volver a intentar</button></p>
        </section>
      }
      @default {
        <iframe #marco [src]="src" title="Generador de landings" allow="clipboard-write"></iframe>
      }
    }
  `,
  styles: `
    :host { display: block; height: calc(100dvh - 4rem - 1px); }
    @media (max-width: 899px) {
      :host { height: calc(100dvh - 4rem - 1px - var(--tabbar-alto) - env(safe-area-inset-bottom)); }
    }
    iframe { display: block; width: 100%; height: 100%; border: 0; background: var(--bg); }
    .estado { padding: var(--e-5) var(--e-4); color: var(--texto-sec); }
    .apagado { margin: var(--e-5) var(--e-4); display: flex; flex-direction: column; gap: var(--e-3); max-width: 40rem; }
    .apagado h1 { font-size: 1.25rem; }
  `,
})
export class LandingsPage implements ConCambiosSinGuardar {
  private readonly router = inject(Router);
  private readonly ruta = inject(ActivatedRoute);
  private readonly sanitizer = inject(DomSanitizer);
  private readonly apariencia = inject(AparienciaStore);
  private readonly marco = viewChild<ElementRef<HTMLIFrameElement>>('marco');

  protected readonly base = urlGenerador();
  private readonly origen = new URL(this.base).origin;
  protected readonly estado = signal<'buscando' | 'listo' | 'apagado'>('buscando');

  /** Se arma una sola vez: lo que el panel avisa después (?h=) no lo vuelve a cargar. */
  protected readonly src = this.sanitizer.bypassSecurityTrustResourceUrl(this.armarSrc());

  private preguntas = 0;
  private readonly esperando = new Map<number, (hay: boolean) => void>();

  constructor() {
    const escuchar = (ev: MessageEvent) => this.recibir(ev);
    window.addEventListener('message', escuchar);
    inject(DestroyRef).onDestroy(() => window.removeEventListener('message', escuchar));
    void this.buscar();
  }

  private armarSrc(): string {
    // Del store y no del <html>: al abrir /landings directo, el tema todavía no se pintó.
    const q = this.ruta.snapshot.queryParamMap, oscuro = this.apariencia.oscuro();
    return srcGenerador(this.base, {
      tema: oscuro ? 'oscuro' : 'claro', acento: acentoEnHex(this.apariencia.apariencia(), oscuro),
      varianteId: q.get('crm_variante'), hash: q.get('h'),
    });
  }

  /** ¿Está encendido? Con no-cors no se lee la respuesta, pero si el servidor no está, falla la red. */
  protected async buscar(): Promise<void> {
    this.estado.set('buscando');
    try {
      await fetch(`${this.base}api/estado`, { mode: 'no-cors', credentials: 'include', signal: AbortSignal.timeout(8000) });
      this.estado.set('listo');
    } catch {
      this.estado.set('apagado');
    }
  }

  private recibir(ev: MessageEvent): void {
    if (ev.origin !== this.origen || (this.marco() && ev.source !== this.marco()!.nativeElement.contentWindow)) return;
    const m = mensajeGenerador(ev.data);
    if (!m) return;
    if (m.tipo === 'ruta') {
      void this.router.navigate([], {
        relativeTo: this.ruta, queryParams: { h: hashValido(m.hash) ? m.hash : null },
        queryParamsHandling: 'merge', replaceUrl: true,
      });
    } else if (m.tipo === 'navegar') {
      if (rutaInterna(m.ruta)) void this.router.navigateByUrl(m.ruta);
    } else {
      this.esperando.get(m.id)?.(m.hay);
    }
  }

  /** Antes de salir de «Landings»: si el generador tiene cambios sin guardar, se pregunta. */
  async puedeSalir(): Promise<boolean> {
    const ventana = this.estado() === 'listo' ? this.marco()?.nativeElement.contentWindow : null;
    if (!ventana) return true;
    const id = ++this.preguntas;
    const hay = await new Promise<boolean>(listo => {
      const fin = setTimeout(() => listo(false), ESPERA_CAMBIOS_MS); // sin respuesta: se deja salir
      this.esperando.set(id, h => { clearTimeout(fin); listo(h); });
      ventana.postMessage({ rn: 'generador', tipo: '¿cambios?', id }, this.origen);
    });
    this.esperando.delete(id);
    return !hay || confirm('Tienes cambios sin guardar en el generador de landings. ¿Salir igual?');
  }
}
