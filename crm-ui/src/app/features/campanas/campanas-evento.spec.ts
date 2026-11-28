import { provideHttpClient } from '@angular/common/http';
import { GruposApi } from '../../core/grupos/grupos-api';
import { gruposFalsos } from '../../core/grupos/grupos-prueba';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Preparacion } from '../../core/campanas/campanas-api';
import { campanaDePrueba } from '../../core/campanas/campanas-prueba';
import { CampanasEvento, condicionesDeCampana, lugarDeCampana } from './campanas-evento';

const EVENTO = {
  id: 'e1', slug: 'renaser-week', nombre: 'RENASER WEEK', descripcion: null, publicado: true,
  lugar: { sede: 'Arequipa', direccion: null, mapsUrl: null, lat: null, lng: null },
  dias: [
    { id: 'd17', fecha: '2026-09-17', inicio: '19:00', fin: '22:00', inscritos: 0 },
    { id: 'd16', fecha: '2026-09-16', inicio: '19:00', fin: '22:00', inscritos: 3 },
  ],
  mensajeria: { recordatoriosMin: [], qrMin: 0, encuestaPostMin: 0, topeMensajesDia: 8, cierreRegistroMin: 0, origen: 'CRM' },
  info: [], plantillas: { confirmacion: '', recordatorio: '', ubicacion: '', qr: '', encuesta: '' },
  enlaceRegistro: '/pase?evento=renaser-week', inscripcionWhatsapp: false, quienDirige: 'Ana Torres',
};

const PREPARACION: Preparacion = {
  campanaId: 'c1', lista: false, publicada: false,
  piezas: [
    { clave: 'landing:v1', titulo: 'Hero negro', estado: 'PENDIENTE', motivo: 'Tiene 2 problemas que impiden publicarla.', accion: 'ARREGLAR' },
    { clave: 'flyer', titulo: 'Flyer', estado: 'PENDIENTE', motivo: 'Todavía no tiene flyer.', accion: 'ARREGLAR' },
    { clave: 'enlace', titulo: 'Enlace de WhatsApp y QR', estado: 'LISTO' },
    { clave: 'evento', titulo: 'Evento publicado e inscripción por WhatsApp', estado: 'PENDIENTE', motivo: 'Se publica al pulsar «Aprobar y publicar».' },
    { clave: 'bot', titulo: 'El bot reconoce el evento', estado: 'PENDIENTE' },
  ],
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
        { provide: GruposApi, useValue: gruposFalsos() },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'e1' }), queryParamMap: convertToParamMap({}) } },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // La lista para publicar pide las cuentas desde las que se puede anunciar (spec 029, fase 2); aquí no importa.
    http.match('/api/admin/cuentas-meta').forEach((r) => r.flush({ cuentas: [], permisosFaltantes: [] }));
    http.verify();
  });

  async function asentar(f: { detectChanges(): void }) {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  }

  async function pintar() {
    const f = TestBed.createComponent(CampanasEvento);
    f.detectChanges();
    http.expectOne('/api/admin/eventos/e1').flush(EVENTO);
    http.expectOne('/api/admin/eventos/e1/campanas').flush([
      campanaDePrueba({ version: 4, ciudad: 'Arequipa', cupos: 40, acceso: 'GRATIS', modalidad: 'PRESENCIAL' }),
      campanaDePrueba({ id: 'c9', nombre: 'Vieja', estado: 'ARCHIVADA', variantes: [] }),
    ]);
    await asentar(f);
    http.expectOne('/api/admin/campanas/c1/preparacion').flush(PREPARACION);
    http.expectOne('/api/admin/campanas/c1/recorrido/validacion').flush({ lista: true, faltas: [], conConversacionPropia: false });
    await asentar(f);
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('lista las campañas con sus fechas, lugar, condiciones y su lista para publicar', async () => {
    const { el } = await pintar();
    const texto = el.textContent ?? '';
    expect(texto).toContain('Riqueza · Mié 16');
    expect(el.querySelector('.fechas-campana')?.textContent).toContain('19:00–22:00');
    expect(el.querySelector('.fechas-campana')?.textContent).toContain('3 inscritos');
    expect(el.querySelector('.lugar')?.textContent).toContain('Arequipa · Hotel Libertador · Calle Bolívar 105');
    expect(el.querySelector('.condiciones')?.textContent).toContain('Gratis · 40 cupos · Presencial');
    expect(texto).toContain('Lista para publicar');
    expect(texto).toContain('Tiene 2 problemas que impiden publicarla.');
    expect(el.querySelector<HTMLAnchorElement>('a.boton.primary[href="/variantes/v1"]')?.textContent).toContain('Arreglar');
    expect(texto).toContain('Archivadas (1)');
    expect(texto).not.toMatch(/variante/i);
  });

  it('«Calendario de grupos» y «Lecciones» piden sus datos solo al abrirlos (spec 044, U-01 y U-03)', async () => {
    const { f, el } = await pintar();
    expect(el.querySelector('app-calendario-grupos')).toBeNull();
    expect(el.querySelector('app-lecciones-campana')).toBeNull();
    const abrir = (clase: string) => {
      const d = el.querySelector<HTMLDetailsElement>(`[data-campana="c1"] details.${clase}`)!;
      d.open = true;
      d.dispatchEvent(new Event('toggle'));
      f.detectChanges();
    };
    abrir('calendario-grupos');
    http.expectOne((r) => r.url === '/api/admin/campanas/c1/publicaciones-grupo').flush({ publicadorActivo: false, publicaciones: [] });
    abrir('lecciones');
    http.expectOne('/api/admin/campanas/c1/lecciones').flush({ activas: false, lecciones: [] });
    await asentar(f);
    expect(el.querySelectorAll('app-calendario-grupos')).toHaveLength(1);
    expect(el.querySelectorAll('app-lecciones-campana')).toHaveLength(1);
  });

  it('«Nueva campaña» y «Copiar» abren el alta con el evento elegido', async () => {
    const { el } = await pintar();
    expect(el.querySelector<HTMLAnchorElement>('a.nueva')?.getAttribute('href')).toBe('/eventos/nuevo?evento=e1');
    const copiar = [...el.querySelectorAll<HTMLAnchorElement>('a.enlace')].find((a) => a.textContent?.trim() === 'Copiar');
    expect(copiar?.getAttribute('href')).toBe('/eventos/nuevo?evento=e1&copiar=c1');
  });

  it('cada campaña activa tiene su enlace «Flyer»', async () => {
    const { el } = await pintar();
    const enlace = el.querySelector<HTMLAnchorElement>('a.flyer');
    expect(enlace?.textContent?.trim()).toBe('Flyer');
    expect(enlace?.getAttribute('href')).toBe(`/campanas/${campanaDePrueba().id}/flyer`);
  });

  it('editar manda los días con su id, la versión leída y los datos de la campaña', async () => {
    const { f, el } = await pintar();
    [...el.querySelectorAll<HTMLButtonElement>('button.enlace')].find((b) => b.textContent?.trim() === 'Editar')!.click();
    f.detectChanges();
    const form = el.querySelector('app-campana-form')!;
    // La fecha con inscritos no se puede quitar.
    expect(form.querySelector<HTMLButtonElement>('button.quitar')!.disabled).toBe(true);
    escribir(form.querySelectorAll('input[type=time]')[0], '18:30');
    f.detectChanges();
    form.querySelector<HTMLButtonElement>('button[type=submit]')!.click();

    const req = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1' });
    expect(req.request.body.expectedVersion).toBe(4);
    expect(req.request.body.cupos).toBe(40);
    expect(req.request.body.ciudad).toBe('Arequipa');
    expect(req.request.body.dias).toEqual([
      { id: 'd16', fecha: '2026-09-16', inicio: '18:30', fin: '22:00',
        sede: 'Hotel Libertador', direccion: 'Calle Bolívar 105', mapsUrl: 'https://maps.app.goo.gl/abc' },
    ]);
    req.flush({ detail: 'La fecha del 16 de setiembre tiene 3 inscritos: no se puede quitar.' }, { status: 409, statusText: 'Conflict' });
    await asentar(f);
    expect(el.textContent).toContain('tiene 3 inscritos: no se puede quitar');
    // Sigue en edición para corregir.
    expect(el.querySelectorAll('app-campana-form')).toHaveLength(1);
  });

  it('si otra persona guardó antes, lo dice y ofrece recargar sin pisar sus cambios', async () => {
    const { f, el } = await pintar();
    [...el.querySelectorAll<HTMLButtonElement>('button.enlace')].find((b) => b.textContent?.trim() === 'Editar')!.click();
    f.detectChanges();
    el.querySelector('app-campana-form')!.querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1' }).flush(
      { detail: 'Otra persona cambió esta campaña. Recarga para ver sus cambios.', codigo: 'version_obsoleta' },
      { status: 409, statusText: 'Conflict' },
    );
    await asentar(f);
    expect(el.textContent).toContain('Otra persona cambió esta campaña');
    expect([...el.querySelectorAll('button')].some((b) => b.textContent?.trim() === 'Recargar')).toBe(true);
  });

  it('el lugar junta sede y dirección; las condiciones se dicen en una línea', () => {
    expect(lugarDeCampana([{ sede: 'Cusco', direccion: null }])).toBe('Cusco');
    expect(lugarDeCampana([{ sede: ' ', direccion: null }])).toBeNull();
    expect(condicionesDeCampana(campanaDePrueba({ acceso: 'PAGO', precio: 150, cupos: null, modalidad: 'MIXTA' })))
      .toBe('De pago · S/ 150 · sin límite de cupos · Presencial y virtual');
  });
});
