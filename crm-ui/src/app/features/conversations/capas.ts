import { Location } from '@angular/common';
import { DestroyRef, Directive, ElementRef, Injectable, inject } from '@angular/core';
import { Router } from '@angular/router';
import { Dialogo } from '../../shared/ui/dialogo';

/** Como la barra de abajo de la consola: hasta aquí, el chat ocupa toda la pantalla. */
export const CELULAR = '(max-width: 899px)';
/** Hasta aquí los menús del chat suben desde abajo, como una hoja. */
const HOJA = '(max-width: 700px)';
/** Lo que se elige en un menú puede abrir otra cosa: se espera a verla antes de quitar la página del menú. */
const ESPERA_MS = 50;

export function esCelular(): boolean {
  return !!globalThis.matchMedia?.(CELULAR).matches;
}
export function conHojas(): boolean {
  return !!globalThis.matchMedia?.(HOJA).matches;
}

export interface Capa {
  readonly nombre: string;
  readonly cerrar: () => void;
  /** Cuántas páginas del navegador se van con ella: la suya y las de lo que se cerró debajo. */
  paginas: number;
}

/**
 * Lo que en el celular se abre encima de los chats (la ficha, las plantillas, un menú, una foto): «atrás» lo cierra y deja lo
 * de abajo, como en una app. Cada cosa abierta suma como mucho una página al navegador; si se cierra de otro modo, esa página se quita.
 * La de algo que se cierra con otra cosa encima no se puede quitar todavía: se va con lo de encima.
 * Solo funciona con la bandeja en pantalla, que es quien atiende el «atrás».
 */
@Injectable({ providedIn: 'root' })
export class Capas {
  private readonly location = inject(Location, { optional: true });
  private readonly router = inject(Router, { optional: true });
  private readonly abiertas: Capa[] = [];
  private encendida = false;
  /** Cuántos «atrás» pidió la propia pantalla: esos no cierran nada más. */
  private propios = 0;
  /** Páginas de lo que ya se cerró, por quitar. */
  private sobran = 0;
  private espera: ReturnType<typeof setTimeout> | undefined;

  encender(): void {
    this.propios = 0;
    this.encendida = true;
  }

  apagar(): void {
    this.encendida = false;
    this.olvidar();
  }

  /** `yaEnHistorial`: se volvió a una página del navegador que ya la tenía abierta. `siempre`: también en la computadora, si al salir se perdería algo. */
  abrir(nombre: string, cerrar: () => void, { yaEnHistorial = false, siempre = false } = {}): Capa | null {
    if (!this.encendida || !this.location || !(siempre || esCelular())) return null;
    const capa: Capa = { nombre, cerrar, paginas: 1 };
    this.abiertas.push(capa);
    if (yaEnHistorial) return capa;
    // Hay un «atrás» en camino (el del menú donde se eligió): su página se suma al llegar. Antes, ese «atrás» se la llevaría a ella.
    if (this.propios > 0) capa.paginas = 0;
    else this.sumar(capa);
    return capa;
  }

  private sumar(capa: Capa): void {
    capa.paginas = 1;
    const location = this.location!;
    const estado = { ...(location.getState() as object | null), capa: capa.nombre };
    // Salió de un menú que se acaba de cerrar: ocupa su página, y las que falten quitar se irán con ella.
    if (this.sobran) {
      capa.paginas = this.sobran;
      this.noQuitar();
      location.replaceState(location.path(), '', estado);
    } else {
      location.go(location.path(), '', estado);
    }
  }

  /** Se cerró con su botón, o al elegir algo. */
  cerrada(capa: Capa | null): void {
    const i = capa ? this.abiertas.indexOf(capa) : -1;
    if (!capa || i < 0) return;
    this.abiertas.splice(i, 1);
    const encima = this.abiertas[i];
    if (encima) {
      encima.paginas += capa.paginas;
      return;
    }
    // Se cerró antes de que su página llegara a sumarse.
    if (!capa.paginas) return;
    const donde = this.location!.path();
    this.sobran += capa.paginas;
    clearTimeout(this.espera);
    this.espera = setTimeout(() => {
      const paginas = this.sobran;
      this.sobran = 0;
      // Lo elegido llevó a otra pantalla: volver atrás lo desharía.
      if (this.router?.currentNavigation() || this.location!.path() !== donde) return;
      if (this.encendida) this.propios++;
      this.location!.historyGo(-paginas);
    }, ESPERA_MS);
  }

  /** Falta quitar la página de algo que se acaba de cerrar. */
  porQuitar(): boolean {
    return this.sobran > 0;
  }

  /** Lo que se eligió en un menú suma una página: puede ocupar la del menú, que ya sobra. */
  ocupar(): boolean {
    if (!this.sobran) return false;
    if (--this.sobran === 0) this.noQuitar();
    return true;
  }

  /** Lo que se ve cambió como si se hubiera pulsado «atrás»: se quitan esas páginas, y nada más se cierra. */
  retroceder(paginas = 1): void {
    this.propios++;
    this.location!.historyGo(-paginas);
  }

  /** De esa capa se pasó a otro sitio, que ocupa su página. Falso si no tenía. */
  saltar(capa: Capa | null): boolean {
    if (!capa || this.abiertas.at(-1) !== capa) return false;
    this.abiertas.pop();
    if (!capa.paginas) return false;
    // Lo que se cerró debajo no tiene ya con qué irse: se queda con lo que siga abierto.
    const debajo = this.abiertas.at(-1);
    if (debajo) debajo.paginas += capa.paginas - 1;
    return true;
  }

  /** Falta llegar a la página que pidió la propia pantalla. */
  yendo(): boolean {
    return this.propios > 0;
  }

  /** La página en la que se está es de algo que ya no está abierto (se recargó, o se volvió con «adelante»): se pasa de largo. */
  pasarDeLargo(): boolean {
    const nombre = (this.location?.getState() as { capa?: string } | null)?.capa;
    // La ficha sí se vuelve a abrir: lo hace la bandeja.
    if (!this.encendida || !nombre || nombre === 'ficha' || this.sobran || this.abiertas.some((c) => c.nombre === nombre)) return false;
    this.retroceder();
    return true;
  }

  /** Se sale de todo lo abierto de una vez: cuántas páginas hay que retroceder. */
  salir(): number {
    const paginas = this.abiertas.reduce((n, c) => n + c.paginas, this.sobran);
    this.olvidar();
    this.noQuitar();
    return paginas;
  }

  /** El chat se fue con todo lo que tenía encima. */
  olvidar(): void {
    this.abiertas.length = 0;
  }

  /** «Atrás» del navegador: cierra lo último que se abrió. Verdadero si lo pidió la propia pantalla: ahí no hay nada que cerrar. */
  atras(): boolean {
    if (this.propios > 0) {
      if (--this.propios === 0) for (const capa of this.abiertas) if (!capa.paginas) this.sumar(capa);
      return true;
    }
    // Se pulsó justo cuando se iba a quitar esa página: ya se quitó.
    if (this.sobran > 0) {
      if (--this.sobran === 0) this.noQuitar();
      return true;
    }
    const capa = this.abiertas.pop();
    capa?.cerrar();
    if (capa && capa.paginas > 1) {
      this.propios++;
      this.location!.historyGo(1 - capa.paginas);
    }
    return false;
  }

  private noQuitar(): void {
    this.sobran = 0;
    clearTimeout(this.espera);
  }
}

/** Un diálogo de los chats que «atrás» cierra: `<app-dialogo appCapa …>`. También Escape, aunque un clic en una parte vacía se haya llevado el foco. */
@Directive({ selector: 'app-dialogo[appCapa]', host: { '(document:keydown.escape)': 'alEscapar($event)' } })
export class CapaDeDialogo {
  private readonly dialogo = inject(Dialogo);
  private readonly raiz = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;

  protected alEscapar(e: Event): void {
    // Con el foco dentro ya lo cierra el diálogo.
    if (e.defaultPrevented || this.raiz.contains(e.target as Node) || (e as KeyboardEvent).repeat) return;
    e.preventDefault();
    this.dialogo.cerrar.emit();
  }

  constructor() {
    const capas = inject(Capas);
    const capa = capas.abrir('dialogo', () => this.dialogo.cerrar.emit());
    inject(DestroyRef).onDestroy(() => capas.cerrada(capa));
  }
}
