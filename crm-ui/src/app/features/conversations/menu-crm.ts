import { Injectable, signal } from '@angular/core';

/**
 * El menú del CRM, visto desde los chats. En Conversaciones no está siempre a la vista: al lado de la columna de los WhatsApp serían
 * dos columnas de iconos compitiendo. Lo abre «Menú del CRM» y lo pinta el armazón (`app.html`), con el nombre de cada sección.
 */
@Injectable({ providedIn: 'root' })
export class MenuCrm {
  readonly abierto = signal(false);
  /** Desde dónde se abrió: al cerrarlo, el foco vuelve ahí. */
  private desde: HTMLElement | null = null;

  abrir(): void {
    this.desde = document.activeElement as HTMLElement | null;
    this.abierto.set(true);
  }

  cerrar(): void {
    if (!this.abierto()) return;
    this.abierto.set(false);
    const desde = this.desde;
    this.desde = null;
    // Mientras está abierto lo de atrás no recibe el foco: se espera a que se pinte cerrado.
    setTimeout(() => desde?.isConnected && desde.focus({ preventScroll: true }));
  }
}
