import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Interaccion, RedesAutoApi } from '../../../core/redes-auto/redes-auto-api';
import { RegistroAuto } from './registro';

const HOY = new Date().toISOString();
const SIN_RESPUESTA: Interaccion = {
  id: 'i1', ocurrio_en: HOY, cuenta_id: 'c1', tipo: 'COMENTARIO', texto: 'no quiero catálogo',
  resultado: 'IGNORADO', motivo: 'EXCLUIDO', pierna_publica: 'SALTADA', pierna_privada: 'SALTADA',
};
const INCIERTA: Interaccion = {
  id: 'i2', ocurrio_en: HOY, tipo: 'COMENTARIO', texto: '<img src=x onerror=alert(1)> catálogo!!', resultado: 'COINCIDIO',
  motivo: 'INCIERTO', pierna_publica: 'ENVIADA', pierna_privada: 'INCIERTA',
};

describe('RegistroAuto', () => {
  const api = { interacciones: vi.fn(), cuentas: vi.fn() };
  let fixture: ComponentFixture<RegistroAuto>;
  let el: HTMLElement;
  const listo = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';

  beforeEach(async () => {
    vi.resetAllMocks();
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    api.cuentas.mockResolvedValue([{ id: 'c1', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA' }]);
    api.interacciones.mockResolvedValue([SIN_RESPUESTA, INCIERTA]);
    TestBed.configureTestingModule({ providers: [{ provide: RedesAutoApi, useValue: api }] });
    fixture = TestBed.createComponent(RegistroAuto);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  });
  afterEach(() => vi.useRealTimers());

  it('cada movimiento dice el porqué en palabras llanas y qué hacer', () => {
    expect(texto()).toContain('Comentario');
    expect(texto()).toContain('Instagram @renaser');
    expect(texto()).toContain('No respondió');
    expect(texto()).toContain('Por qué: Tenía una de las palabras que la regla pide no atender.');
    expect(texto()).toContain('Qué hacer: Si querías atenderlo');
  });

  it('muestra quién escribió (su usuario), de qué publicación y cómo va cada parte de la respuesta', async () => {
    api.interacciones.mockResolvedValue([
      { id: 'i3', ocurrio_en: HOY, tipo: 'COMENTARIO', texto: 'catálogo', resultado: 'COINCIDIO', usuario: 'rosa_ig',
        publicacion_externa: '1800', publicacion_titulo: 'Reel del taller', pierna_publica: 'ENVIADA', pierna_privada: 'OMITIDA' },
    ]);
    fixture.componentInstance['cargar']();
    await listo();
    expect(texto()).toContain('@rosa_ig · Comentario');
    expect(texto()).toContain('En: Reel del taller');
    expect(texto()).toContain('Respuesta pública publicada');
    expect(texto()).toContain('Mensaje privado omitido');
  });

  it('lo incierto no se puede reenviar: ni botón ni verbo de reenvío', () => {
    expect(texto()).toContain('No sabemos si el mensaje privado salió');
    expect(texto()).toContain('No lo reenviamos solos');
    expect([...el.querySelectorAll('button')].map((b) => b.textContent?.toLowerCase()).join(' ')).not.toContain('reenviar');
  });

  it('el texto de un tercero se pinta como texto, nunca como HTML', () => {
    expect(el.querySelector('img')).toBeNull();
    expect(texto()).toContain('<img src=x onerror=alert(1)>');
  });

  it('busca por usuario o comentario tras una pausa corta', async () => {
    const campo = el.querySelector<HTMLInputElement>('input[type="search"]')!;
    campo.value = 'maria';
    campo.dispatchEvent(new Event('input'));
    expect(api.interacciones).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(400);
    await listo();
    expect(api.interacciones).toHaveBeenLastCalledWith(expect.objectContaining({ q: 'maria' }));
  });

  it('sin resultados dice que pruebe otra búsqueda', async () => {
    api.interacciones.mockResolvedValue([]);
    const sel = el.querySelectorAll<HTMLSelectElement>('select')[1];
    sel.value = 'COINCIDIO';
    sel.dispatchEvent(new Event('change'));
    await listo();
    expect(texto()).toContain('No encontramos nada con esa búsqueda');
  });
});
