import { Injectable, effect, signal } from '@angular/core';

const CLAVE_DISPOSITIVO = 'crm.dispositivoId';
const CLAVE_STAFF = 'crm.staffUsuario';
const CLAVE_EVENTO = 'crm.eventoId';

function leer(clave: string): string | null {
  try {
    return localStorage.getItem(clave);
  } catch {
    return null; // modo privado o almacenamiento bloqueado
  }
}

function escribir(clave: string, valor: string | null): void {
  try {
    if (valor === null) localStorage.removeItem(clave);
    else localStorage.setItem(clave, valor);
  } catch {
    /* sin almacenamiento: la sesión sigue, solo no se recuerda */
  }
}

/**
 * Ajustes del puesto de trabajo, en el dispositivo.
 *
 * El contrato exige `dispositivoId` en cada escaneo y `staffUsuario` en el
 * check-in manual, y no hay autenticación: los produce la UI.
 */
@Injectable({ providedIn: 'root' })
export class SettingsStore {
  /** Identifica el dispositivo ante el servidor. Se genera una vez y no cambia. */
  readonly dispositivoId: string;

  /** Nombre de quien opera. Queda en la auditoría de todo check-in manual. */
  readonly staffUsuario = signal<string>(leer(CLAVE_STAFF) ?? '');

  /** Evento activo: filtra la lista de asistentes y elige el panel de métricas. */
  readonly eventoId = signal<string | null>(leer(CLAVE_EVENTO));

  constructor() {
    this.dispositivoId = leer(CLAVE_DISPOSITIVO) ?? crypto.randomUUID();
    escribir(CLAVE_DISPOSITIVO, this.dispositivoId);

    effect(() => escribir(CLAVE_STAFF, this.staffUsuario() || null));
    effect(() => escribir(CLAVE_EVENTO, this.eventoId()));
  }
}
