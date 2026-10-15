import { Component, computed, inject, signal } from '@angular/core';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { CalendarioContacto, ErrorConversacion, RecorridosApi } from '../../core/recorridos/recorridos-api';
import { nuevoId } from '../../shared/id';

interface Formulario {
  horaInicio: string;
  horaFin: string;
  comercialDia: string;
  comercialSemana: string;
  transaccionalDia: string;
}

const hhmm = (h: string) => h.slice(0, 5);

function formularioDe(c: CalendarioContacto): Formulario {
  return {
    horaInicio: hhmm(c.hora_inicio),
    horaFin: hhmm(c.hora_fin),
    comercialDia: String(c.tope_comercial_dia),
    comercialSemana: String(c.tope_comercial_semana),
    transaccionalDia: String(c.tope_transaccional_dia),
  };
}

const entero = (t: string) => (/^\d{1,2}$/.test(t.trim()) ? Number(t) : null);

/** Lo que está mal del formulario, en palabras; vacío si se puede guardar. */
export function erroresCalendario(f: Formulario): string[] {
  const out: string[] = [];
  if (!f.horaInicio || !f.horaFin) out.push('Elige la hora en que empieza y la hora en que termina el contacto.');
  else if (f.horaInicio >= f.horaFin) out.push('La hora de inicio debe ser antes que la hora de fin.');
  for (const [t, nombre] of [
    [f.comercialDia, 'invitaciones por día'],
    [f.comercialSemana, 'invitaciones por semana'],
    [f.transaccionalDia, 'avisos del evento por día'],
  ] as const) {
    if (entero(t) === null) out.push(`En «${nombre}» escribe un número entre 0 y 99.`);
  }
  const d = entero(f.comercialDia);
  const s = entero(f.comercialSemana);
  if (d !== null && s !== null && s < d) out.push('Las invitaciones por semana no pueden ser menos que las de un día.');
  return out;
}

/**
 * «Calendario de contacto» en Ajustes (spec 012, historia 6): hasta cuándo y cuánto le escribe el bot a una misma
 * persona por iniciativa propia, sumando todas las campañas. Las respuestas a lo que la persona escribe no cuentan.
 * Lo guarda el bot por el proxy del CRM, con la revisión que se vio: si otra persona cambió antes, se carga lo último.
 */
@Component({
  selector: 'app-calendario-contacto',
  template: `
    <div class="card bloque">
      <p class="muted ayuda">
        Cuándo y cuánto le escribe el bot a una misma persona por su cuenta, sumando todas tus campañas. Cuando alguien
        te escribe, el bot le contesta igual: esto solo limita invitaciones y avisos que el bot manda sin que le hayan escrito.
        Los avisos de un evento al que ya se inscribió pasan primero.
      </p>

      @if (cargando()) {
        <p class="muted">Cargando el calendario de contacto…</p>
      } @else if (errorCarga()) {
        <div class="fila-error" role="status">
          <p>{{ errorCarga() }}</p>
          <button type="button" (click)="cargar()">Reintentar</button>
        </div>
      } @else if (f(); as v) {
        <form (submit)="$event.preventDefault(); guardar()">
          <fieldset>
            <legend>Horario de contacto{{ zona() ? ' (' + zona() + ')' : '' }}</legend>
            <div class="par">
              <label><span class="etiqueta">Desde las</span>
                <input type="time" [value]="v.horaInicio" (input)="poner('horaInicio', $event)" /></label>
              <label><span class="etiqueta">Hasta las</span>
                <input type="time" [value]="v.horaFin" (input)="poner('horaFin', $event)" /></label>
            </div>
            <small class="muted">Fuera de este horario el bot no manda nada por su cuenta: lo deja para la mañana siguiente.</small>
          </fieldset>

          <fieldset>
            <legend>Máximo de mensajes</legend>
            <div class="par">
              <label><span class="etiqueta">Invitaciones por persona al día</span>
                <input type="number" min="0" max="99" inputmode="numeric" [value]="v.comercialDia" (input)="poner('comercialDia', $event)" /></label>
              <label><span class="etiqueta">Invitaciones por persona a la semana</span>
                <input type="number" min="0" max="99" inputmode="numeric" [value]="v.comercialSemana" (input)="poner('comercialSemana', $event)" /></label>
              <label><span class="etiqueta">Avisos del evento al día</span>
                <input type="number" min="0" max="99" inputmode="numeric" [value]="v.transaccionalDia" (input)="poner('transaccionalDia', $event)" /></label>
            </div>
            <small class="muted">Una invitación es ofrecerle otro evento. Un aviso del evento es lo que le mandas por algo en lo que ya está inscrita:
              confirmación, recordatorio, entrada. Con 0 no se manda ese tipo.</small>
          </fieldset>

          @for (e of errores(); track e) { <p class="error" role="status">{{ e }}</p> }

          <div class="pie">
            <button type="submit" class="primary" [disabled]="guardando() || errores().length > 0 || !hayCambios()">
              {{ guardando() ? 'Guardando…' : 'Guardar' }}</button>
            <span class="estado" aria-live="polite" [class.error]="aviso()?.malo">{{ aviso()?.texto ?? '' }}</span>
          </div>
        </form>
      }
    </div>
  `,
  styles: `
    .bloque { padding: var(--e-4); display: flex; flex-direction: column; gap: var(--e-3); }
    .ayuda { margin: 0; max-width: 60ch; }
    form { display: flex; flex-direction: column; gap: var(--e-4); }
    fieldset { border: 0; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); min-width: 0; }
    legend { font-weight: 600; padding: 0; margin-bottom: var(--e-1); }
    .par { display: flex; flex-wrap: wrap; gap: var(--e-3); }
    label { display: flex; flex-direction: column; gap: var(--e-1); flex: 1 1 11rem; max-width: 16rem; }
    input { min-height: 2.5rem; font: inherit; padding: 0.4rem 0.6rem; border: 1px solid var(--borde-fuerte); border-radius: var(--r-sm);
            background: var(--superficie); color: inherit; }
    small { max-width: 60ch; }
    .pie { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); }
    .pie button { min-height: 2.5rem; }
    .fila-error { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); }
    .fila-error p { margin: 0; }
    .estado { font-size: var(--fs-sm); color: var(--ok-texto); }
    .estado.error, .error { color: var(--mal-texto); }
    .error { margin: 0; font-size: var(--fs-sm); }
  `,
})
export class CalendarioContactoTarjeta {
  private readonly api = inject(RecorridosApi);

  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly guardando = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);
  protected readonly f = signal<Formulario | null>(null);
  private readonly original = signal<CalendarioContacto | null>(null);

  protected readonly zona = computed(() => (this.original()?.zona === 'America/Lima' ? 'hora de Lima' : (this.original()?.zona ?? '')));
  protected readonly errores = computed(() => (this.f() ? erroresCalendario(this.f()!) : []));
  protected readonly hayCambios = computed(() => {
    const o = this.original();
    return !!o && !!this.f() && JSON.stringify(formularioDe(o)) !== JSON.stringify(this.f());
  });

  constructor() {
    void this.cargar();
  }

  async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      this.poner_(await this.api.calendario());
      this.errorCarga.set(null);
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudo cargar el calendario de contacto.'));
    } finally {
      this.cargando.set(false);
    }
  }

  private poner_(c: CalendarioContacto): void {
    this.original.set(c);
    this.f.set(formularioDe(c));
  }

  protected poner(campo: keyof Formulario, e: Event): void {
    this.f.update((v) => (v ? { ...v, [campo]: (e.target as HTMLInputElement).value } : v));
    this.aviso.set(null);
  }

  protected async guardar(): Promise<void> {
    const v = this.f();
    const o = this.original();
    if (!v || !o || this.errores().length) return;
    this.guardando.set(true);
    this.aviso.set(null);
    try {
      const nuevo = await this.api.guardarCalendario(
        {
          expected_revision: o.revision,
          hora_inicio: v.horaInicio,
          hora_fin: v.horaFin,
          tope_comercial_dia: Number(v.comercialDia),
          tope_comercial_semana: Number(v.comercialSemana),
          tope_transaccional_dia: Number(v.transaccionalDia),
        },
        nuevoId(),
      );
      this.poner_(nuevo);
      this.aviso.set({ texto: 'Guardado. Vale desde el siguiente mensaje que el bot mande.', malo: false });
    } catch (e) {
      if (e instanceof ErrorConversacion && e.status === 409) {
        await this.cargar();
        this.aviso.set({ texto: 'Otra persona cambió el calendario antes. Se cargó lo último: revisa y guarda de nuevo.', malo: true });
      } else {
        this.aviso.set({ texto: e instanceof ErrorConversacion ? e.message : errorLegible(e, 'No se pudo guardar el calendario.'), malo: true });
      }
    } finally {
      this.guardando.set(false);
    }
  }
}
