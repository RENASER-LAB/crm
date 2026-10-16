import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { EventosStore } from '../../../core/eventos/eventos-store';
import { OpcionesCampana } from '../../../core/redes-auto/opciones-campana';
import { CuentaAuto, FalloRedesAuto, RedesAutoApi, SaludCuenta } from '../../../core/redes-auto/redes-auto-api';
import { EmbudoAuto, filasDeEmbudo, pasosLegibles, rangoDe } from './embudo';
import { PuenteAuto } from './puente-qr';
import { FilaSalud, SaludAuto, resumenDeSalud, textoCupo } from './salud';

const A: CuentaAuto = { id: 'a', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA' };
const B: CuentaAuto = { id: 'b', red: 'facebook', usuario: 'Renaser Consulting', estado: 'ACTIVA' };
const BIEN: SaludCuenta = {
  cuenta_id: 'a', token: { estado: 'OK', vence_en: '2026-12-01T00:00:00Z' }, webhook: { suscrito: true, ultimo_evento_en: new Date().toISOString() },
  cola: { pendientes: 3 }, cupo: { privada: { usados: 12, tope: 100 }, dm: { usados: 4, tope: 200 }, publica: { usados: 0, tope: 60 } }, ultimo_error: null, latido_en: new Date().toISOString(),
};

describe('salud: lectura pura', () => {
  const fila = (c: Partial<CuentaAuto>, s: Partial<SaludCuenta> | null): FilaSalud => ({
    cuenta: { ...A, ...c }, salud: s ? { ...BIEN, ...s } : null, error: null,
  });
  it('dice en una frase cómo está cada cuenta', () => {
    expect(resumenDeSalud(fila({}, {})).texto).toBe('Todo bien');
    expect(resumenDeSalud(fila({ estado: 'PAUSADA' }, {})).texto).toBe('Apagada a propósito');
    expect(resumenDeSalud(fila({ estado: 'REQUIERE_RECONEXION' }, {})).tono).toBe('mal');
    expect(resumenDeSalud(fila({}, { token: { estado: 'VENCIDO' } })).texto).toBe('El permiso ya no sirve');
    expect(resumenDeSalud(fila({}, { webhook: { suscrito: false } })).texto).toBe('No recibe avisos de la red');
    expect(resumenDeSalud(fila({}, { token: { estado: 'POR_VENCER' } })).texto).toBe('El permiso vence pronto');
    expect(resumenDeSalud(fila({}, null)).texto).toBe('No pudimos revisarla');
    expect(textoCupo({ usados: 12, tope: 100 })).toBe('12 de 100');
    expect(textoCupo(undefined)).toBe('—');
  });
});

describe('SaludAuto', () => {
  const api = { cuentas: vi.fn(), salud: vi.fn() };
  let fixture: ComponentFixture<SaludAuto>;
  let el: HTMLElement;
  const listo = async () => {
    await fixture.whenStable();
    await new Promise((r) => setTimeout(r, 0));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';

  beforeEach(async () => {
    vi.resetAllMocks();
    api.cuentas.mockResolvedValue([A, B]);
    api.salud.mockImplementation((id: string) =>
      id === 'a' ? Promise.resolve(BIEN) : Promise.reject(new FalloRedesAuto(503, null, 'El servicio de redes no responde ahora mismo.')),
    );
    TestBed.configureTestingModule({ providers: [{ provide: RedesAutoApi, useValue: api }] });
    fixture = TestBed.createComponent(SaludAuto);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  });

  it('muestra todas las cuentas y cuenta cuántas están bien', () => {
    expect(texto()).toContain('1 de 2 cuentas están bien. 1 necesita atención.');
    expect(texto()).toContain('Todo bien');
    expect(texto()).toContain('Privados 12 de 100');
    expect(texto()).toContain('Mensajes esperando');
    expect(el.querySelector('dd.num')?.textContent?.trim()).toBe('3');
  });

  it('una cuenta que no se pudo revisar no tumba a las demás', () => {
    expect(texto()).toContain('No pudimos revisar esta cuenta.');
    expect(texto()).toContain('@renaser');
    expect(texto()).toContain('@Renaser Consulting');
  });
});

describe('embudo: lectura pura', () => {
  it('ordena las cinco etapas y marca como pendiente la que no vino, sin inventar ceros', () => {
    const filas = filasDeEmbudo([{ etapa: 'DM', personas: 80 }, { etapa: 'COMENTARIO', personas: 100 }, { etapa: 'WHATSAPP', personas: 30 }]);
    expect(filas.map((f) => f.etiqueta)).toEqual(['Comentaron', 'Les escribimos en privado', 'Pasaron a WhatsApp', 'Se inscribieron', 'Asistieron']);
    expect(filas[3]).toMatchObject({ valor: null, pendiente: true });
  });
  it('dice de cuántos comentaron pasó cada etapa', () => {
    const filas = filasDeEmbudo([{ etapa: 'COMENTARIO', personas: 200 }, { etapa: 'DM', personas: 150 }, { etapa: 'WHATSAPP', personas: 50 }]);
    const pasos = pasosLegibles(filas);
    expect(pasos[0].texto).toContain('150 de 200');
    expect(pasos[0].texto).toContain('75');
    expect(pasos[2].texto).toBe('Todavía sin dato');
  });
  it('arma el rango de fechas', () => {
    expect(rangoDe(30, new Date(2026, 9, 15))).toEqual({ desde: '2026-09-15', hasta: '2026-10-15' });
  });
});

describe('EmbudoAuto', () => {
  const api = { cuentas: vi.fn(), publicaciones: vi.fn(), embudo: vi.fn() };
  let fixture: ComponentFixture<EmbudoAuto>;
  let el: HTMLElement;
  const listo = async () => {
    await fixture.whenStable();
    await new Promise((r) => setTimeout(r, 0));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  beforeEach(async () => {
    vi.resetAllMocks();
    api.cuentas.mockResolvedValue([A]);
    api.publicaciones.mockResolvedValue([{ id: 'p1', titulo: 'Reel del 12/10' }]);
    api.embudo.mockResolvedValue({ publicaciones: [{ id: 'p1', titulo: 'Reel del 12/10', etapas: [{ etapa: 'COMENTARIO', personas: 70 }] }, { id: 'p2', titulo: 'Foto del taller', etapas: [{ etapa: 'COMENTARIO', personas: 50 }] }], etapas: [{ etapa: 'COMENTARIO', personas: 120 }, { etapa: 'DM', personas: 100 }, { etapa: 'WHATSAPP', personas: 40 }, { etapa: 'INSCRIPCION', personas: 9 }, { etapa: 'ASISTENCIA', personas: null }] });
    TestBed.configureTestingModule({ providers: [{ provide: RedesAutoApi, useValue: api }] });
    fixture = TestBed.createComponent(EmbudoAuto);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  });
  it('dibuja las etapas y vuelve a pedir al cambiar el periodo o la publicación', async () => {
    expect(el.textContent).toContain('Pasaron a WhatsApp');
    expect(el.textContent).toContain('Asistieron');
    expect(el.textContent).toContain('Publicación por publicación');
    expect(el.textContent).toContain('Foto del taller');
    const periodo = [...el.querySelectorAll<HTMLButtonElement>('.periodos button')].find((b) => b.textContent?.includes('7'))!;
    periodo.click();
    await listo();
    expect(api.embudo).toHaveBeenCalledTimes(2);
    const cuenta = el.querySelectorAll<HTMLSelectElement>('select')[0];
    cuenta.value = 'a';
    cuenta.dispatchEvent(new Event('change'));
    await listo();
    const pub = el.querySelectorAll<HTMLSelectElement>('select')[1];
    pub.value = 'p1';
    pub.dispatchEvent(new Event('change'));
    await listo();
    expect(api.embudo).toHaveBeenLastCalledWith('a', 'p1', expect.any(String), expect.any(String));
  });
});

describe('PuenteAuto', () => {
  const api = { puente: vi.fn() };
  let fixture: ComponentFixture<PuenteAuto>;
  let el: HTMLElement;
  const listo = async () => {
    await fixture.whenStable();
    await new Promise((r) => setTimeout(r, 0));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  beforeEach(async () => {
    vi.resetAllMocks();
    api.puente.mockResolvedValue({ enlace: 'https://wa.me/51999888777?text=(c%3Aoct)', qr_png: 'iVBORw0KGgo=', entradas: 42 });
    TestBed.configureTestingModule({
      providers: [
        { provide: RedesAutoApi, useValue: api },
        { provide: OpcionesCampana, useValue: { deEventos: vi.fn().mockResolvedValue([{ id: 'camp1', nombre: 'Octubre', codigo: 'oct', evento: 'E' }]) } },
        { provide: EventosStore, useValue: { eventos: { isLoading: () => false, value: signal([{ id: 'e1', nombre: 'E' }]) } } },
      ],
    });
    fixture = TestBed.createComponent(PuenteAuto);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  });
  it('al elegir la campaña da el enlace, el QR y cuántas personas entraron', async () => {
    expect(el.textContent).toContain('Elige una campaña');
    const sel = el.querySelectorAll<HTMLSelectElement>('select')[0];
    sel.value = 'camp1';
    sel.dispatchEvent(new Event('change'));
    await listo();
    expect(api.puente).toHaveBeenCalledWith('camp1', 'tiktok');
    expect((el.querySelector('input[readonly]') as HTMLInputElement).value).toContain('wa.me');
    expect(el.querySelector('img')?.getAttribute('src')).toBe('data:image/png;base64,iVBORw0KGgo=');
    expect(el.textContent).toContain('42');
    expect(el.textContent).toContain('personas entraron');
  });
});
