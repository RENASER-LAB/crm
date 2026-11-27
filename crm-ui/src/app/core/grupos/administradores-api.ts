import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { falloEnLlano } from '../../shared/error-http';
import { normalizarTelefono, telefonoValido } from '../escalamiento/escalamiento-api';

/**
 * La administradora de un grupo y su segundo administrador (spec 044, FR-04): `GET|PUT /api/admin/grupos-whatsapp/{id}/administradores`.
 * El teléfono ya guardado llega enmascarado; solo se escribe uno completo al agregar o cambiar a la persona.
 */
export interface AdministradorGuardado {
  nombre: string;
  telefonoEnmascarado: string;
  activo: boolean;
}

/** `telefono` solo cuando se escribió uno; sin él el CRM conserva el que tiene. */
export interface AdministradorAGuardar {
  nombre: string;
  telefono?: string;
  activo: boolean;
}

export interface AdministradoresGuardados {
  administradora: AdministradorGuardado | null;
  segundoAdministrador: AdministradorGuardado | null;
}

export interface AdministradoresAGuardar {
  administradora: AdministradorAGuardar | null;
  segundoAdministrador: AdministradorAGuardar | null;
}

export function validarAdministradores(a: AdministradoresAGuardar): string[] {
  const m: string[] = [];
  const personas = [a.administradora, a.segundoAdministrador].filter((p): p is AdministradorAGuardar => !!p);
  if (!a.administradora && a.segundoAdministrador) m.push('Falta la administradora: el segundo administrador es su respaldo.');
  if (personas.some((p) => !p.nombre.trim())) m.push('Cada persona necesita su nombre.');
  const telefonos = personas.filter((p) => p.telefono !== undefined).map((p) => p.telefono ?? '');
  if (telefonos.some((t) => !telefonoValido(t))) m.push('Escribe cada teléfono con código de país, por ejemplo +51 911 000 001.');
  else if (a.administradora?.telefono && a.segundoAdministrador?.telefono && normalizarTelefono(a.administradora.telefono) === normalizarTelefono(a.segundoAdministrador.telefono)) {
    m.push('La administradora y el segundo administrador no pueden tener el mismo teléfono.');
  }
  return m;
}

export const errorDeAdministradores = (e: unknown): string => falloEnLlano(e, { telefono_repetido: 'Ese teléfono ya está en la lista de otro grupo.' });

@Injectable({ providedIn: 'root' })
export class AdministradoresApi {
  private readonly http = inject(HttpClient);

  leer(grupoId: string): Promise<AdministradoresGuardados> {
    return firstValueFrom(this.http.get<AdministradoresGuardados>(`/api/admin/grupos-whatsapp/${grupoId}/administradores`));
  }

  guardar(grupoId: string, a: AdministradoresAGuardar): Promise<AdministradoresGuardados> {
    return firstValueFrom(this.http.put<AdministradoresGuardados>(`/api/admin/grupos-whatsapp/${grupoId}/administradores`, a));
  }
}
