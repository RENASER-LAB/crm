import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ContactosPage } from './contactos-page';

describe('ContactosPage', () => {
  let http: HttpTestingController;

  function configurar(query: Record<string, string> = {}) {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(query) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  }

  afterEach(() => http.verify());

  const contacto = (extra: Record<string, unknown>) => ({
    id: 'k1', telefono: '+51 9** *** 001', nombre: 'Rosa Díaz', etapa: 'CONFIRMADO', temperatura: 'CALIENTE',
    eventos: [{ eventoId: 'e1', evento: 'Dirige tu Vida', etapa: 'CONFIRMADO', motivo: null }],
    etiquetas: ['vip'], ultimaActividad: '2026-09-24T16:00:00Z', conversacionId: 'c1', baja: false,
    ...extra,
  });

  async function pintar(query: Record<string, string> = {}) {
    configurar(query);
    const f = TestBed.createComponent(ContactosPage);
    f.detectChanges();
    http.expectOne('/api/admin/eventos').flush([{ id: 'e1', nombre: 'Dirige tu Vida' }]);
    if (query['evento']) http.expectOne('/api/admin/eventos/' + query['evento'] + '/campanas').flush([{ id: 'ca1', nombre: 'Riqueza gratis' }]);
    http.expectOne('/api/admin/contactos/etiquetas').flush([{ etiqueta: 'vip', personas: 1 }]);
    const pedida = http.expectOne((r) => r.url === '/api/admin/contactos');
    const params = pedida.request.params;
    pedida.flush({
      items: [
        contacto({}),
        contacto({ id: 'k2', nombre: null, telefono: '+51 9** *** 002', etapa: 'NUEVO', temperatura: 'FRIO', eventos: [], etiquetas: [], conversacionId: null }),
      ],
      total: 2,
      conteos: { todas: 2, NUEVO: 1, INTERESADO: 0, INSCRITO: 0, CONFIRMADO: 1, ASISTIO: 0, CITA: 0, CLIENTE: 0, PERDIDO: 0 },
    });
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement, params };
  }

  it('pinta cada persona una vez, con su etapa, temperatura, etiquetas, eventos y el enlace a su ficha', async () => {
    const { el } = await pintar();
    const texto = el.textContent ?? '';
    expect(texto).toContain('Rosa Díaz');
    expect(texto).toContain('#vip');
    expect(texto).toContain('Dirige tu Vida (Confirmado)');
    expect(texto).toContain('Sin evento');
    expect(el.querySelector('a[href="/contactos/k1"]')).not.toBeNull();

    const chips = [...el.querySelectorAll('.chip')].map((c) => c.textContent?.replace(/\s+/g, ' ').trim());
    expect(chips).toEqual(['Todas 2', 'Nuevo 1', 'Interesado 0', 'Inscrito 0', 'Confirmado 1', 'Asistió 0', 'Cita 0', 'Cliente 0', 'Perdido 0']);
  });

  it('los filtros de la URL llegan a la API, y tocar una etapa vuelve a pedir la lista', async () => {
    const { f, el, params } = await pintar({ evento: 'e1', etiqueta: 'VIP' });
    expect(params.get('eventoId')).toBe('e1');
    expect(params.get('etiqueta')).toBe('vip');

    [...el.querySelectorAll<HTMLButtonElement>('.chip')].find((c) => c.textContent?.includes('Nuevo'))?.click();
    TestBed.tick();
    http.expectOne((r) => r.url === '/api/admin/contactos' && r.params.get('etapa') === 'NUEVO')
      .flush({ items: [], total: 0, conteos: {} });
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('Nadie coincide con estos filtros.');
  });

  it('las etapas Cita y Cliente son filtros, y la campaña se filtra dentro de un evento', async () => {
    const { f, el } = await pintar({ evento: 'e1' });
    const campana = el.querySelector<HTMLSelectElement>('select[aria-label="Campaña"]')!;
    campana.value = 'ca1';
    campana.dispatchEvent(new Event('change'));
    TestBed.tick();
    http.expectOne((r) => r.url === '/api/admin/contactos' && r.params.get('campanaId') === 'ca1')
      .flush({ items: [], total: 0, conteos: {} });
    await f.whenStable();
    f.detectChanges();

    [...el.querySelectorAll<HTMLButtonElement>('.chip')].find((c) => c.textContent?.includes('Cita'))?.click();
    TestBed.tick();
    const p = http.expectOne((r) => r.url === '/api/admin/contactos' && r.params.get('etapa') === 'CITA');
    expect(p.request.params.get('campanaId')).toBe('ca1');
    p.flush({ items: [], total: 0, conteos: {} });
  });
});
