import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { campanaDePrueba } from '../../core/campanas/campanas-prueba';
import { CampanasEvento, lugarDeCampana } from './campanas-evento';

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

/** Escribe en un input como lo haría una persona. */
function escribir(input: Element | null, valor: string): void {
  const i = input as HTMLInputElement;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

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

  async function asentar(f: { detectChanges(): void }) {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  }

  it('lista las campañas con sus fechas, horario y sede, y sus variantes', async () => {
    const { el } = await pintar();
    const texto = el.textContent ?? '';
    expect(texto).toContain('Riqueza · Mié 16');
    expect(el.querySelector('.fechas-campana')?.textContent).toContain('19:00–22:00');
    expect(el.querySelector('.fechas-campana')?.textContent).toContain('3 inscritos');
    expect(el.querySelector('.lugar')?.textContent).toContain('Hotel Libertador · Calle Bolívar 105');
    expect(el.querySelector<HTMLAnchorElement>('.lugar a')?.href).toBe('https://maps.app.goo.gl/abc');
    expect(texto).toContain('Hero negro');
    expect(el.querySelector('.variante .estado')?.getAttribute('data-tono')).toBe('mal');
    expect(el.querySelector('a.variante')?.getAttribute('href')).toBe('/variantes/v1');
    expect(texto).toContain('Archivadas (1)');
    // Ya no se elige un «día del evento»: cada campaña pone sus fechas.
    expect(el.querySelector('select')).toBeNull();
  });

  it('cada campaña activa tiene su enlace «Flyer» (specs/003, T017)', async () => {
    const { el } = await pintar();
    const enlace = el.querySelector<HTMLAnchorElement>('a.flyer');
    expect(enlace?.textContent?.trim()).toBe('Flyer');
    expect(enlace?.getAttribute('href')).toBe(`/campanas/${campanaDePrueba().id}/flyer`);
  });

  it('avisa si el evento no tiene inscripción por WhatsApp', async () => {
    const { el } = await pintar();
    expect(el.textContent).toContain('no tiene la inscripción por WhatsApp');
  });

  it('crea una campaña con dos fechas y la sede en cada una', async () => {
    const { f, el } = await pintar();
    const form = el.querySelector('app-campana-form')!;
    escribir(form.querySelector('input'), 'Poder · Sáb 19');
    escribir(form.querySelector('input[type=date]'), '2099-10-02');
    escribir(form.querySelectorAll('input[type=time]')[0], '17:00');
    escribir(form.querySelectorAll('input[type=time]')[1], '20:00');
    f.detectChanges();
    form.querySelector<HTMLButtonElement>('button.agregar')!.click();
    f.detectChanges();
    escribir(form.querySelectorAll('input[type=date]')[1], '2099-10-03');
    escribir(form.querySelector('input[placeholder^="Ej.: Hotel"]'), 'Hotel Libertador');
    escribir(form.querySelector('input[placeholder^="Ej.: Calle"]'), 'Calle Bolívar 105');
    f.detectChanges();
    form.querySelector<HTMLButtonElement>('button[type=submit]')!.click();

    const req = http.expectOne({ method: 'POST', url: '/api/admin/eventos/e1/campanas' });
    const lugar = { sede: 'Hotel Libertador', direccion: 'Calle Bolívar 105', mapsUrl: null };
    expect(req.request.body).toEqual({
      nombre: 'Poder · Sáb 19',
      saludoWa: null,
      dias: [
        { fecha: '2099-10-02', inicio: '17:00', fin: '20:00', ...lugar },
        { fecha: '2099-10-03', inicio: '17:00', fin: '20:00', ...lugar },
      ],
    });
    req.flush(campanaDePrueba({ id: 'c2', nombre: 'Poder · Sáb 19', diaEventoId: null, variantes: [] }));
    await asentar(f);
    http.expectOne('/api/admin/eventos/e1').flush(EVENTO);
    await asentar(f);
    expect(el.textContent).toContain('Campaña «Poder · Sáb 19» creada');
    // El formulario vuelve a empezar.
    expect(form.querySelector<HTMLInputElement>('input')!.value).toBe('');
  });

  it('no deja crear sin fecha ni con una hora de fin antes del inicio, y lo dice junto al campo', async () => {
    const { f, el } = await pintar();
    const form = el.querySelector('app-campana-form')!;
    escribir(form.querySelector('input'), 'Sin fecha');
    escribir(form.querySelectorAll('input[type=time]')[1], '17:00');
    f.detectChanges();
    form.querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    f.detectChanges();

    http.expectNone({ method: 'POST', url: '/api/admin/eventos/e1/campanas' });
    expect(form.querySelector('.error-campo')?.textContent).toContain('Elige la fecha.');
    expect(form.querySelector('input[type=date]')?.getAttribute('aria-invalid')).toBe('true');

    escribir(form.querySelector('input[type=date]'), '2099-10-02');
    f.detectChanges();
    expect(form.querySelector('.error-campo')?.textContent).toContain('La hora de fin tiene que ser después del inicio.');
  });

  it('editar manda los días con su id y enseña el 409 del servidor tal cual', async () => {
    const { f, el } = await pintar();
    [...el.querySelectorAll<HTMLButtonElement>('button.enlace')].find((b) => b.textContent?.trim() === 'Editar')!.click();
    f.detectChanges();
    const form = el.querySelectorAll('app-campana-form')[1];
    // La fecha con inscritos no se puede quitar.
    expect(form.querySelector<HTMLButtonElement>('button.quitar')!.disabled).toBe(true);
    escribir(form.querySelectorAll('input[type=time]')[0], '18:30');
    f.detectChanges();
    form.querySelector<HTMLButtonElement>('button[type=submit]')!.click();

    const req = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1' });
    expect(req.request.body.dias).toEqual([
      { id: 'd16', fecha: '2026-09-16', inicio: '18:30', fin: '22:00',
        sede: 'Hotel Libertador', direccion: 'Calle Bolívar 105', mapsUrl: 'https://maps.app.goo.gl/abc' },
    ]);
    req.flush({ detail: 'La fecha del 16 de setiembre tiene 3 inscritos: no se puede quitar.' }, { status: 409, statusText: 'Conflict' });
    await asentar(f);
    expect(el.textContent).toContain('tiene 3 inscritos: no se puede quitar');
    // Sigue en edición para corregir.
    expect(el.querySelectorAll('app-campana-form')).toHaveLength(2);
  });

  it('un nombre repetido se explica en claro', async () => {
    const { f, el } = await pintar();
    const form = el.querySelector('app-campana-form')!;
    escribir(form.querySelector('input'), 'Riqueza · Mié 16');
    escribir(form.querySelector('input[type=date]'), '2099-10-02');
    f.detectChanges();
    form.querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    http.expectOne('/api/admin/eventos/e1/campanas').flush(null, { status: 409, statusText: 'Conflict' });
    await asentar(f);
    expect(el.textContent).toContain('Ya hay una campaña con ese nombre');
  });

  it('el lugar de una campaña junta sede y dirección, o nada', () => {
    expect(lugarDeCampana([{ sede: 'Cusco', direccion: null }])).toBe('Cusco');
    expect(lugarDeCampana([{ sede: ' ', direccion: null }])).toBeNull();
  });
});
