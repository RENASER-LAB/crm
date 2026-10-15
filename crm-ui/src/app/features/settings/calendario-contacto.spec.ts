import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ErrorConversacion, RecorridosApi } from '../../core/recorridos/recorridos-api';
import { CalendarioContactoTarjeta, erroresCalendario } from './calendario-contacto';

const CAL = {
  hora_inicio: '08:00:00', hora_fin: '20:00:00', revision: 4, tope_comercial_dia: 1, tope_comercial_semana: 3,
  tope_transaccional_dia: 3, zona: 'America/Lima', actualizado_por: 'Ana', actualizado_en: null,
};

describe('erroresCalendario', () => {
  const ok = { horaInicio: '08:00', horaFin: '20:00', comercialDia: '1', comercialSemana: '3', transaccionalDia: '3' };
  it('acepta un calendario razonable', () => expect(erroresCalendario(ok)).toEqual([]));
  it('pide horas en orden, números enteros y una semana que no sea menor que un día', () => {
    expect(erroresCalendario({ ...ok, horaInicio: '21:00' })[0]).toContain('antes que la hora de fin');
    expect(erroresCalendario({ ...ok, comercialDia: 'a' })[0]).toContain('invitaciones por día');
    expect(erroresCalendario({ ...ok, comercialDia: '4', comercialSemana: '2' })[0]).toContain('por semana no pueden ser menos');
  });
});

describe('CalendarioContactoTarjeta', () => {
  const api = { calendario: vi.fn(), guardarCalendario: vi.fn() };
  let f: ComponentFixture<CalendarioContactoTarjeta>;
  let el: HTMLElement;

  async function montar() {
    TestBed.configureTestingModule({ providers: [{ provide: RecorridosApi, useValue: api }] });
    f = TestBed.createComponent(CalendarioContactoTarjeta);
    el = f.nativeElement as HTMLElement;
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
  }
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const guardar = () => el.querySelector<HTMLButtonElement>('button[type="submit"]')!;
  function escribir(etiqueta: string, valor: string) {
    const input = [...el.querySelectorAll('label')].find((l) => l.textContent?.includes(etiqueta))!.querySelector('input')!;
    input.value = valor;
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  beforeEach(() => {
    vi.resetAllMocks();
    api.calendario.mockResolvedValue(CAL);
  });

  it('muestra el horario y los máximos con palabras de todos los días', async () => {
    await montar();
    expect(texto()).toContain('Horario de contacto (hora de Lima)');
    expect(texto()).toContain('Invitaciones por persona al día');
    expect(texto()).toContain('Avisos del evento al día');
    expect(el.querySelector<HTMLInputElement>('input[type="time"]')!.value).toBe('08:00');
    expect(guardar().disabled).toBe(true);
  });

  it('guarda lo cambiado con la revisión que vio y dice «Guardado»', async () => {
    api.guardarCalendario.mockResolvedValue({ ...CAL, revision: 5, tope_comercial_dia: 2 });
    await montar();
    escribir('Invitaciones por persona al día', '2');
    expect(guardar().disabled).toBe(false);
    guardar().click();
    f.detectChanges();
    expect(guardar().textContent?.trim()).toBe('Guardando…');
    await f.whenStable();
    f.detectChanges();
    const [cambio, clave] = api.guardarCalendario.mock.calls[0];
    expect(cambio).toMatchObject({ expected_revision: 4, tope_comercial_dia: 2, hora_inicio: '08:00', hora_fin: '20:00' });
    expect(clave).toBeTruthy();
    expect(texto()).toContain('Guardado.');
  });

  it('un dato mal puesto se explica y no deja guardar', async () => {
    await montar();
    escribir('Desde las', '22:00');
    expect(texto()).toContain('antes que la hora de fin');
    expect(guardar().disabled).toBe(true);
  });

  it('sin el permiso del bot lo dice, sin cerrar nada', async () => {
    api.guardarCalendario.mockRejectedValue(new ErrorConversacion(502, 'bandeja_credencial', 'No se pudo guardar: falta un permiso del bot.'));
    await montar();
    escribir('Avisos del evento al día', '5');
    guardar().click();
    await f.whenStable();
    f.detectChanges();
    expect(texto()).toContain('No se pudo guardar: falta un permiso del bot.');
  });

  it('si otra persona cambió antes, carga lo último y lo avisa', async () => {
    api.guardarCalendario.mockRejectedValue(new ErrorConversacion(409, 'revision_obsoleta', 'x'));
    await montar();
    escribir('Avisos del evento al día', '5');
    api.calendario.mockResolvedValue({ ...CAL, revision: 6 });
    guardar().click();
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    expect(api.calendario).toHaveBeenCalledTimes(2);
    expect(texto()).toContain('Otra persona cambió el calendario antes');
  });

  it('si no carga, ofrece reintentar', async () => {
    api.calendario.mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }));
    await montar();
    expect(texto()).toContain('No se pudo cargar el calendario de contacto.');
    api.calendario.mockResolvedValue(CAL);
    [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Reintentar')!.click();
    await f.whenStable();
    f.detectChanges();
    expect(texto()).toContain('Horario de contacto');
  });
});
