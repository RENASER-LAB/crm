import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Responsables y minutos de las alertas por marca (spec 042, R20). La consola habla con el CRM (`/api/admin`):
 * `GET|PUT /marcas/{id}/escalamiento`. El teléfono de un responsable ya guardado viaja enmascarado; solo se
 * escribe uno completo al agregar o cambiar a la persona.
 */

export type RolResponsable = 'RESPONSABLE' | 'JEFE';

export interface ResponsableGuardado {
  id: string;
  nombre: string;
  telefonoEnmascarado: string;
  rol: RolResponsable;
  activo: boolean;
  /** «HH:MM» o null: sin silencio. */
  silencioDesde: string | null;
  silencioHasta: string | null;
  /** Número de WhatsApp al que aplica; null = toda la marca. */
  cuentaId: string | null;
}

/** Lo que se manda: `telefono` solo cuando se escribió uno; sin él el CRM conserva el que ya tiene (por `id`). */
export interface ResponsableAGuardar {
  id?: string;
  nombre: string;
  telefono?: string;
  rol: RolResponsable;
  activo: boolean;
  silencioDesde: string | null;
  silencioHasta: string | null;
  cuentaId: string | null;
}

/** Qué plantillas de alerta están aprobadas en el número de la marca (null: el CRM no lo sabe). */
export interface PlantillasDeAlerta {
  alertaPaseHumano: boolean;
  alertaPaseSinAtender: boolean;
}

export interface EscalamientoMarca {
  activo: boolean;
  minutosSiguiente: number;
  minutosJefe: number;
  responsables: ResponsableGuardado[];
  plantillas: PlantillasDeAlerta | null;
}

export interface GuardarEscalamiento {
  activo: boolean;
  minutosSiguiente: number;
  minutosJefe: number;
  responsables: ResponsableAGuardar[];
}

export const MINUTOS_SIGUIENTE = 5;
export const MINUTOS_JEFE = 15;

const E164 = /^\+[1-9]\d{7,14}$/;

/** El teléfono sin espacios, guiones ni paréntesis: «+51 911 000 001» → «+51911000001». */
export function normalizarTelefono(t: string): string {
  return t.replace(/[\s\-().]/g, '');
}

/** ¿Es un teléfono con código de país, ya sin espacios? Una sola regla para todas las listas de personas del equipo. */
export function telefonoValido(t: string): boolean {
  return E164.test(normalizarTelefono(t));
}

/** Los problemas del formulario, en llano; vacío = se puede guardar. Una sola regla para la pantalla y las pruebas. */
export function validarEscalamiento(g: GuardarEscalamiento): string[] {
  const m: string[] = [];
  const fuera = (n: number) => !Number.isInteger(n) || n < 1 || n > 60;
  if (fuera(g.minutosSiguiente) || fuera(g.minutosJefe)) m.push('Los minutos van de 1 a 60.');
  else if (g.minutosJefe <= g.minutosSiguiente) m.push('El aviso al jefe debe ir después del aviso al siguiente.');
  if (g.responsables.some((r) => !r.nombre.trim())) m.push('Cada responsable necesita nombre.');
  if (g.responsables.filter((r) => r.rol === 'JEFE').length > 1) m.push('Solo puede haber un jefe.');
  const telefonos = g.responsables.filter((r) => r.telefono !== undefined).map((r) => normalizarTelefono(r.telefono ?? ''));
  if (telefonos.some((t) => !E164.test(t))) m.push('Escribe cada teléfono con código de país, por ejemplo +51 911 000 001.');
  else if (new Set(telefonos).size !== telefonos.length) m.push('Un teléfono no puede repetirse en la lista.');
  if (g.responsables.some((r) => r.id === undefined && r.telefono === undefined)) m.push('Cada responsable nuevo necesita su teléfono.');
  return m;
}

const POR_CODIGO: Record<string, string> = {
  telefono_repetido: 'Un teléfono se repite en la lista.',
  telefono_invalido: 'Revisa los teléfonos: deben llevar código de país.',
  minutos_invalidos: 'Revisa los minutos: van de 1 a 60 y el del jefe va después.',
  jefe_repetido: 'Solo puede haber un jefe.',
};

/** Un fallo del CRM ya en llano. Nunca muestra el `message` crudo. */
export function errorDeEscalamiento(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const codigo = (e.error as { code?: unknown } | null)?.code;
    if (typeof codigo === 'string' && POR_CODIGO[codigo]) return POR_CODIGO[codigo];
    if (e.status === 0) return 'No hay conexión con el servidor.';
    if (e.status === 403) return 'No tienes permiso para cambiar las alertas.';
    if (e.status === 409) return 'Alguien cambió esta lista mientras la editabas. Ya cargamos la vigente: revisa y vuelve a guardar.';
    if (e.status === 422) return 'El CRM no aceptó los datos. Revisa los teléfonos y los minutos.';
  }
  return 'No se pudo guardar. Revisa la conexión y vuelve a intentarlo.';
}

@Injectable({ providedIn: 'root' })
export class EscalamientoApi {
  private readonly http = inject(HttpClient);

  private url(marcaId: string): string {
    return `/api/admin/marcas/${encodeURIComponent(marcaId)}/escalamiento`;
  }

  /** Una marca sin regla trae la de fábrica: apagada, 5 y 15 minutos, sin responsables. */
  async leer(marcaId: string): Promise<EscalamientoMarca> {
    const r = await firstValueFrom(this.http.get<Partial<EscalamientoMarca> | null>(this.url(marcaId)));
    return {
      activo: r?.activo ?? false,
      minutosSiguiente: r?.minutosSiguiente ?? MINUTOS_SIGUIENTE,
      minutosJefe: r?.minutosJefe ?? MINUTOS_JEFE,
      responsables: r?.responsables ?? [],
      plantillas: r?.plantillas ?? null,
    };
  }

  guardar(marcaId: string, cuerpo: GuardarEscalamiento): Promise<EscalamientoMarca> {
    return firstValueFrom(this.http.put<EscalamientoMarca>(this.url(marcaId), cuerpo));
  }
}
