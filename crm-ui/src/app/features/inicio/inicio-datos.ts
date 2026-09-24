import type { DiaDetalle, EventoAdminResumen } from '../../core/eventos/gestion-eventos';

/**
 * Cuentas puras de la pantalla de Inicio: saludo, próximo evento y cuenta regresiva.
 *
 * Perú no cambia de hora en verano: la hora de pared de un evento es siempre UTC-5, así que
 * un «2026-09-26 09:00» se convierte en instante sin depender de la zona del navegador.
 */

const LIMA = 'America/Lima';

/** Hora (0–23) en Lima. */
export function horaEnLima(ahora: Date): number {
  const h = new Intl.DateTimeFormat('en-GB', { timeZone: LIMA, hour: '2-digit', hourCycle: 'h23' }).format(ahora);
  return Number(h) % 24;
}

export function saludo(hora: number): string {
  if (hora >= 5 && hora < 12) return 'Buenos días';
  if (hora >= 12 && hora < 19) return 'Buenas tardes';
  return 'Buenas noches';
}

/** «jueves, 24 de septiembre», en Lima. */
export function fechaLarga(ahora: Date): string {
  return new Intl.DateTimeFormat('es-PE', { timeZone: LIMA, weekday: 'long', day: 'numeric', month: 'long' }).format(ahora);
}

/** Fecha y hora de pared del evento → instante. */
export function instanteLima(fecha: string, hora: string): Date {
  return new Date(`${fecha}T${hora.slice(0, 5)}:00-05:00`);
}

/**
 * El evento que toca mirar: el que el equipo eligió arriba si todavía viene, y si no el que
 * empieza antes entre los que no han terminado. Los publicados van primero: un borrador
 * rara vez es «el próximo evento» para la gente de la puerta.
 */
export function elegirProximo(
  lista: readonly EventoAdminResumen[],
  hoy: string,
  elegido: string | null = null,
): EventoAdminResumen | null {
  const vigentes = lista.filter((e) => e.primerDia && (e.ultimoDia ?? e.primerDia) >= hoy);
  const delSelector = elegido ? vigentes.find((e) => e.id === elegido) : undefined;
  if (delSelector) return delSelector;
  return (
    [...vigentes].sort(
      (a, b) => Number(b.publicado) - Number(a.publicado) || a.primerDia!.localeCompare(b.primerDia!),
    )[0] ?? null
  );
}

/** El primer día que todavía no terminó. */
export function proximoDia(dias: readonly DiaDetalle[], ahora: Date): DiaDetalle | null {
  return (
    [...dias]
      .sort((a, b) => (a.fecha + a.inicio).localeCompare(b.fecha + b.inicio))
      .find((d) => instanteLima(d.fecha, d.fin) > ahora) ?? null
  );
}

/** «Faltan 3 días», «Falta 1 día y 4 h», «Faltan 2 h 15 min», «Faltan 8 min», «En curso». */
export function cuentaRegresiva(inicio: Date, fin: Date, ahora: Date): string {
  if (ahora >= fin) return 'Terminó';
  if (ahora >= inicio) return 'En curso ahora';
  const min = Math.ceil((inicio.getTime() - ahora.getTime()) / 60_000);
  const dias = Math.floor(min / 1440);
  const horas = Math.floor((min % 1440) / 60);
  const minutos = min % 60;
  if (dias >= 2) return `Faltan ${dias} días`;
  if (dias === 1) return horas ? `Falta 1 día y ${horas} h` : 'Falta 1 día';
  if (horas > 0) return minutos ? `Faltan ${horas} h ${minutos} min` : horas === 1 ? 'Falta 1 h' : `Faltan ${horas} h`;
  return minutos === 1 ? 'Falta 1 min' : `Faltan ${minutos} min`;
}

/** Una línea amable bajo el saludo, según lo que hay pendiente. */
export function lineaDelDia(pendientes: number | null, hayEventoHoy: boolean): string {
  if (pendientes && pendientes > 0) {
    return pendientes === 1
      ? 'Hay 1 conversación esperando respuesta. Empecemos por ahí.'
      : `Hay ${pendientes} conversaciones esperando respuesta. Empecemos por ahí.`;
  }
  if (hayEventoHoy) return 'Hoy hay evento. Que todo salga muy bien.';
  return 'Todo en orden por ahora. Aquí tienes el resumen del día.';
}
