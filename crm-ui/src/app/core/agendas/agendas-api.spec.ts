import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';
import { avisoDeZona, instanteDelDia, diaEnZona, errorDeAgenda, formatoEnZona, motivoSinActivar } from './agendas-api';

const plantilla = (tipo: 'CONFIRMACION' | 'PREPARACION', estado: string) => ({ tipo, nombre: 'x', estado });

describe('Agendas (spec 040, C7)', () => {
  it('no deja activar sin número ni con una plantilla que no esté aprobada, y dice cuál', () => {
    expect(motivoSinActivar({ cuentaId: null }, [])).toContain('número');
    expect(motivoSinActivar({ cuentaId: 'c1' }, [plantilla('CONFIRMACION', 'APROBADA'), plantilla('PREPARACION', 'PENDIENTE')]))
      .toBe('Falta la plantilla aprobada de: preparación.');
    expect(motivoSinActivar({ cuentaId: 'c1' }, [plantilla('CONFIRMACION', 'NO_EXISTE'), plantilla('PREPARACION', 'RECHAZADA')]))
      .toBe('Falta la plantilla aprobada de: confirmación, preparación.');
    expect(motivoSinActivar({ cuentaId: 'c1' }, [plantilla('CONFIRMACION', 'APROBADA')])).toBeNull();
  });

  it('avisa cuando la zona de la agenda no es la del navegador', () => {
    expect(avisoDeZona('America/Lima', 'America/Lima')).toBeNull();
    expect(avisoDeZona('America/Lima', 'Europe/Madrid')).toContain('America/Lima');
  });

  it('muestra los instantes en la zona de la agenda y no en la del navegador', () => {
    // 2026-11-03T20:30Z = 15:30 en Lima (UTC-5).
    expect(formatoEnZona('2026-11-03T20:30:00Z', 'America/Lima')).toContain('15:30');
    expect(diaEnZona('2026-11-04T02:00:00Z', 'America/Lima')).toBe('2026-11-03');
  });

  it('pide las citas por instantes: un día va como su primer y su último instante, y un instante pasa igual', () => {
    expect(instanteDelDia('2026-11-03', false)).toBe(new Date(2026, 10, 3, 0, 0, 0, 0).toISOString());
    expect(instanteDelDia('2026-11-03', true)).toBe(new Date(2026, 10, 3, 23, 59, 59, 999).toISOString());
    expect(instanteDelDia('2026-11-03T05:00:00Z', false)).toBe('2026-11-03T05:00:00Z');
  });

  it('traduce los rechazos del CRM', () => {
    const e = (status: number, code: string) => new HttpErrorResponse({ status, error: { code } });
    expect(errorDeAgenda(e(409, 'horario_ocupado'))).toContain('ya lo tomaron');
    expect(errorDeAgenda(e(409, 'ya_tiene_cita'))).toContain('reagéndala');
    expect(errorDeAgenda(e(409, 'agenda_incompleta'))).toContain('plantilla aprobada');
    expect(errorDeAgenda(e(422, 'horario_invalido'))).toContain('ya no existe');
  });
});
