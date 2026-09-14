import { Component } from '@angular/core';

@Component({
  selector: 'app-scanner',
  template: `
    <section class="door">
      <p>Escáner pendiente (Día 1: cámara · Día 2: verificación Ed25519 + cola offline).</p>
    </section>
  `,
  styles: `
    .door { min-height: 100dvh; display: grid; place-items: center; background: #111827; color: #fff; text-align: center; padding: 1rem; }
  `,
})
export class Scanner {}
