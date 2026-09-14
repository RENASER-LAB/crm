import { Component, input } from '@angular/core';

@Component({
  selector: 'app-attendee-detail',
  template: `
    <section>
      <h1>Asistente</h1>
      <p class="muted">Detalle pendiente (Día 1). id: <code>{{ id() }}</code></p>
    </section>
  `,
})
export class AttendeeDetail {
  /** Viene del parámetro de ruta gracias a withComponentInputBinding(). */
  readonly id = input.required<string>();
}
