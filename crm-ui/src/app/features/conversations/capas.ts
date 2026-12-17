import { Location } from '@angular/common';
import { DestroyRef, Directive, Injectable, inject } from '@angular/core';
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
}

/**
 * Lo que en el celular se abre encima de los chats (la ficha, las plantillas, un menú, una foto): «atrás» lo cierra y deja lo
 * de abajo, como en una app. Cada cosa abierta suma una página al navegador; si se cierra de otro modo, esa página se quita.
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

  /** `yaEnHistorial`: se volvió a una página del navegador que ya la tenía abierta. */
  abrir(nombre: string, cerrar: () => void, yaEnHistorial = false): Capa | null {
    if (!this.encendida || !this.location || !esCelular()) return null;
    const capa = { nombre, cerrar };
    this.abiertas.push(capa);
    if (yaEnHistorial) return capa;
    const estado = { ...(this.location.getState() as object | null), capa: nombre };
    // Salió de un menú que se acaba de cerrar: ocupa su página.
    if (this.sobran) {
      this.noQuitar();
      this.location.replaceState(this.location.path(), '', estado);
    } else {
      this.location.go(this.location.path(), '', estado);
    }
    return capa;
  }

  /** Se cerró con su botón, o al elegir algo. */
  cerrada(capa: Capa | null): void {
    if (!capa || this.abiertas.at(-1) !== capa) return;
    this.abiertas.pop();
    const donde = this.location!.path();
    this.sobran++;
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

  /** Se sale de todo lo abierto de una vez: cuántas páginas hay que retroceder. */
  salir(): number {
    const paginas = this.abiertas.length + this.sobran;
    this.olvidar();
    this.noQuitar();
    return paginas;
  }

  /** El chat se fue con todo lo que tenía encima. */
  olvidar(): void {
    this.abiertas.length = 0;
  }

  /** «Atrás» del navegador: cierra lo último que se abrió. */
  atras(): void {
    if (this.propios > 0) this.propios--;
    else this.abiertas.pop()?.cerrar();
  }

  private noQuitar(): void {
    this.sobran = 0;
    clearTimeout(this.espera);
  }
}

/** Un diálogo de los chats que «atrás» cierra: `<app-dialogo appCapa …>`. */
@Directive({ selector: 'app-dialogo[appCapa]' })
export class CapaDeDialogo {
  constructor() {
    const capas = inject(Capas);
    const dialogo = inject(Dialogo);
    const capa = capas.abrir('dialogo', () => dialogo.cerrar.emit());
    inject(DestroyRef).onDestroy(() => capas.cerrada(capa));
  }
}
