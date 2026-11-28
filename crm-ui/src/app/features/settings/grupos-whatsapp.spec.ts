import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { GrupoWhatsapp, GruposApi } from '../../core/grupos/grupos-api';
import { GruposWhatsapp } from './grupos-whatsapp';

const AQP: GrupoWhatsapp = {
  id: 'g-aqp', nombre: 'Arequipa', enlace: 'https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX', ciudades: ['Arequipa'],
  fueraDelPeru: false, activo: true, revision: 1, enUso: { campanas: 1, eventos: 0 },
};
const CUSCO: GrupoWhatsapp = {
  id: 'g-cusco', nombre: 'Cusco', enlace: 'https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7', ciudades: ['Cusco'],
  fueraDelPeru: false, activo: true, revision: 1, enUso: { campanas: 0, eventos: 0 },
};

describe('GruposWhatsapp (Ajustes)', () => {
  const api = { listar: vi.fn(), crear: vi.fn(), cambiar: vi.fn(), quitar: vi.fn() };
  let fixture: ComponentFixture<GruposWhatsapp>;
  let el: HTMLElement;

  async function montar() {
    TestBed.configureTestingModule({ providers: [{ provide: GruposApi, useValue: api }] });
    fixture = TestBed.createComponent(GruposWhatsapp);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  }

  const listo = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const boton = (t: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === t) as HTMLButtonElement | undefined;
  const escribir = (selector: string, valor: string) => {
    const campo = el.querySelector<HTMLInputElement>(selector)!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.resetAllMocks();
    api.listar.mockResolvedValue([AQP, CUSCO]);
  });

  it('«Administradoras» abre quién publica en ese grupo, solo en ese grupo (spec 044, U-02)', async () => {
    TestBed.configureTestingModule({ providers: [{ provide: GruposApi, useValue: api }, provideHttpClient(), provideHttpClientTesting()] });
    fixture = TestBed.createComponent(GruposWhatsapp);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
    const http = TestBed.inject(HttpTestingController);
    expect(el.querySelector('app-administradoras-grupo')).toBeNull();
    (el.querySelector('[data-grupo="g-cusco"] button.administradoras') as HTMLButtonElement).click();
    fixture.detectChanges();
    http.expectOne({ method: 'GET', url: '/api/admin/grupos-whatsapp/g-cusco/administradores' }).flush({ administradora: null, segundoAdministrador: null });
    await listo();
    expect(el.querySelectorAll('app-administradoras-grupo')).toHaveLength(1);
    expect(el.querySelector('[data-grupo="g-cusco"] app-administradoras-grupo')).toBeTruthy();
    http.verify();
  });

  it('lista los grupos con sus ciudades y quién los usa', async () => {
    await montar();
    expect(texto()).toContain('Arequipa');
    expect(texto()).toContain('Ciudades: Cusco');
    expect(texto()).toContain('Lo usan 1 campaña');
    expect(texto()).toContain('Nadie lo usa todavía');
    expect(texto()).toContain('Activo');
  });

  it('agrega Tacna: cuerpo limpio, clave de idempotencia y avisa que el bot lo usa en un minuto', async () => {
    await montar();
    boton('Agregar un grupo')!.click();
    fixture.detectChanges();
    escribir('form input[placeholder="Ej.: Tacna"]', 'Tacna');
    escribir('form input[placeholder^="https://chat"]', 'https://chat.whatsapp.com/ABCDEFGHIJKLMNOPQRSTUV?mode=ems_copy_t');
    escribir('form input[placeholder^="Ej.: Tacna,"]', 'Tacna, Ilo,  tacna');
    expect(texto()).toContain('Van 2.');

    api.crear.mockResolvedValue({ ...CUSCO, id: 'g-tacna', nombre: 'Tacna', ciudades: ['Tacna', 'Ilo'] });
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    const [cuerpo, clave] = api.crear.mock.calls[0]!;
    expect(cuerpo).toEqual({ nombre: 'Tacna', enlace: 'https://chat.whatsapp.com/ABCDEFGHIJKLMNOPQRSTUV?mode=ems_copy_t', ciudades: ['Tacna', 'Ilo'], fueraDelPeru: false });
    expect(clave).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7/);
    expect(texto()).toContain('Guardado. El bot lo usa en un minuto.');
    expect(texto()).toContain('Tacna');
  });

  it('un enlace que no es de grupo se marca junto a su campo y no se pierde lo escrito', async () => {
    await montar();
    boton('Agregar un grupo')!.click();
    fixture.detectChanges();
    escribir('form input[placeholder="Ej.: Tacna"]', 'Lima');
    escribir('form input[placeholder^="https://chat"]', 'https://wa.me/51999');
    api.crear.mockRejectedValue(new HttpErrorResponse({ status: 422, error: { campos: { enlace: 'Ese no es un enlace de invitación de grupo.' } } }));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    expect(texto()).toContain('Ese no es un enlace de invitación de grupo.');
    expect(el.querySelector<HTMLInputElement>('form input[placeholder="Ej.: Tacna"]')!.value).toBe('Lima');
  });

  it('quitar uno en uso avisa que se apaga y lo deja apagado; uno sin uso se borra', async () => {
    await montar();
    // Arequipa está en uso.
    [...el.querySelectorAll<HTMLElement>('li.grupo')[0]!.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Quitar')!.click();
    fixture.detectChanges();
    expect(texto()).toContain('se apaga, no se borra');
    api.quitar.mockResolvedValue('DESACTIVADO');
    boton('Sí, apagar')!.click();
    await listo();
    expect(api.quitar).toHaveBeenCalledWith('g-aqp');
    expect(texto()).toContain('Apagado');

    const filas = el.querySelectorAll<HTMLElement>('li.grupo');
    const cusco = [...filas].find((f) => f.textContent?.includes('Cusco'))!;
    [...cusco.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Quitar')!.click();
    fixture.detectChanges();
    expect(texto()).toContain('¿Borrar este grupo?');
    api.quitar.mockResolvedValue('BORRADO');
    boton('Sí, borrar')!.click();
    await listo();
    expect(texto()).not.toContain('Ciudades: Cusco');
    expect(texto()).toContain('Borrado.');
  });

  it('un grupo apagado se puede encender; si choca una ciudad, dice cuál', async () => {
    api.listar.mockResolvedValue([{ ...AQP, activo: false }]);
    await montar();
    api.cambiar.mockRejectedValue(new HttpErrorResponse({ status: 422, error: { campos: { ciudades: '«Arequipa» ya la cubre el grupo «Arequipa 2».' } } }));
    boton('Encender')!.click();
    await listo();
    expect(texto()).toContain('ya la cubre el grupo «Arequipa 2»');
    expect(api.cambiar).toHaveBeenCalledWith('g-aqp', expect.objectContaining({ nombre: 'Arequipa' }), 1, true);
  });
});
