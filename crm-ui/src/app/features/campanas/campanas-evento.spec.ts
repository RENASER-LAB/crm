import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { campanaDePrueba } from '../../core/campanas/campanas-prueba';
import { CampanasEvento } from './campanas-evento';

const EVENTO = {
  id: 'e1', slug: 'renaser-week', nombre: 'RENASER WEEK', descripcion: null, publicado: true,
  lugar: { sede: 'Arequipa', direccion: null, mapsUrl: null, lat: null, lng: null },
  dias: [
    { id: 'd17', fecha: '2026-09-17', inicio: '19:00', fin: '22:00', inscritos: 0 },
    { id: 'd16', fecha: '2026-09-16', inicio: '19:00', fin: '22:00', inscritos: 3 },
  ],
  mensajeria: { recordatoriosMin: [], qrMin: 0, encuestaPostMin: 0, topeMensajesDia: 8, cierreRegistroMin: 0, origen: 'CRM' },
  info: [], plantillas: { confirmacion: '', recordatorio: '', ubicacion: '', qr: '', encuesta: '' },
  enlaceRegistro: '/pase?evento=renaser-week', inscripcionWhatsapp: false,
};

describe('CampanasEvento', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'e1' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar() {
    const f = TestBed.createComponent(CampanasEvento);
    f.detectChanges();
    http.expectOne('/api/admin/eventos/e1').flush(EVENTO);
    http.expectOne('/api/admin/eventos/e1/campanas').flush([
      campanaDePrueba(),
      campanaDePrueba({ id: 'c9', nombre: 'Vieja', estado: 'ARCHIVADA', variantes: [] }),
    ]);
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('lista las campañas con su día y sus variantes, con el estado derivado como chip', async () => {
    const { el } = await pintar();
    const texto = el.textContent ?? '';
    expect(texto).toContain('Riqueza · Mié 16');
    expect(texto).toContain('Hero negro');
    expect(el.querySelector('.variante .estado')?.getAttribute('data-tono')).toBe('mal');
    expect(el.querySelector('a.variante')?.getAttribute('href')).toBe('/variantes/v1');
    expect(texto).toContain('Archivadas (1)');
    // Los días del evento en orden, para elegir el de una campaña nueva.
    const opciones = [...el.querySelectorAll('select')[0].querySelectorAll('option')].map((o) => o.value);
    expect(opciones).toEqual(['', 'd16', 'd17']);
  });

  it('avisa si el evento no tiene inscripción por WhatsApp', async () => {
    const { el } = await pintar();
    expect(el.textContent).toContain('no tiene la inscripción por WhatsApp');
  });

  it('crea una campaña atada a un día', async () => {
    const { f, el } = await pintar();
    const input = el.querySelector<HTMLInputElement>('input')!;
    input.value = 'Poder · Sáb 19';
    input.dispatchEvent(new Event('input'));
    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = 'd17';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('form button[type=submit]')!.click();

    const req = http.expectOne({ method: 'POST', url: '/api/admin/eventos/e1/campanas' });
    expect(req.request.body).toEqual({ nombre: 'Poder · Sáb 19', diaEventoId: 'd17', saludoWa: null });
    req.flush(campanaDePrueba({ id: 'c2', nombre: 'Poder · Sáb 19', diaEventoId: 'd17', variantes: [] }));
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    expect(el.textContent).toContain('Campaña «Poder · Sáb 19» creada');
  });

  it('un nombre repetido se explica en claro', async () => {
    const { f, el } = await pintar();
    const input = el.querySelector<HTMLInputElement>('input')!;
    input.value = 'Riqueza · Mié 16';
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('form button[type=submit]')!.click();
    http.expectOne('/api/admin/eventos/e1/campanas').flush(null, { status: 409, statusText: 'Conflict' });
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    expect(el.textContent).toContain('Ya hay una campaña con ese nombre');
  });
});
