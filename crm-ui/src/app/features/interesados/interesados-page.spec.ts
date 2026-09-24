import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { InteresadosPage } from './interesados-page';

describe('InteresadosPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.removeItem('crm.eventoId');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  const interesado = (extra: Record<string, unknown>) => ({
    id: 'i1', telefono: '+51******333', nombre: null, eventoId: 'e1', evento: 'Dirige tu Vida',
    origen: 'MENU', temperatura: 'TIBIO', primerContacto: '2026-09-24T15:00:00Z',
    ultimoContacto: '2026-09-24T16:00:00Z', convertidoEn: null, asistenteId: null, conversacionId: null,
    ...extra,
  });

  async function pintar() {
    const f = TestBed.createComponent(InteresadosPage);
    f.detectChanges();
    http.expectOne('/api/admin/eventos').flush([{ id: 'e1', nombre: 'Dirige tu Vida' }]);
    http.expectOne((r) => r.url === '/api/admin/interesados' && r.params.get('soloSinConvertir') === 'true')
      .flush({
        items: [
          interesado({ id: 'i1', nombre: 'Rosa Díaz', temperatura: 'CALIENTE', origen: 'INSCRIPCION_A_MEDIAS',
            conversacionId: 'c1' }),
          interesado({ id: 'i2', eventoId: null, evento: null, origen: 'CONSULTA', temperatura: 'FRIO' }),
        ],
        total: 2,
        conteos: { FRIO: 1, TIBIO: 0, CALIENTE: 1 },
      });
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  it('pinta cada interesado con su temperatura, lo que hizo y el enlace a su conversación', async () => {
    const f = await pintar();
    const el = f.nativeElement as HTMLElement;
    const texto = el.textContent ?? '';

    expect(texto).toContain('Rosa Díaz');
    expect(texto).toContain('Empezó a inscribirse');
    expect(texto).toContain('Sin evento · Escribió');
    expect(texto).toContain('+51******333');
    expect(texto).toContain('Sin conversación');

    const enlace = el.querySelector<HTMLAnchorElement>('a.abrir');
    expect(enlace?.getAttribute('href')).toBe('/conversaciones?id=c1');

    const chips = [...el.querySelectorAll('.chip')].map((c) => c.textContent?.replace(/\s+/g, ' ').trim());
    expect(chips).toEqual(['Todos 2', 'Caliente 1', 'Tibio 0', 'Frío 1']);
  });

  it('tocar una temperatura vuelve a pedir la lista filtrada', async () => {
    const f = await pintar();
    const caliente = [...(f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.chip')]
      .find((c) => c.textContent?.includes('Caliente'));
    caliente?.click();
    // Sin whenStable aquí: esperaría a la petición que justamente hay que contestar.
    TestBed.tick();

    http.expectOne((r) => r.url === '/api/admin/interesados' && r.params.get('temperatura') === 'CALIENTE')
      .flush({ items: [], total: 0, conteos: { FRIO: 1, TIBIO: 0, CALIENTE: 1 } });
    await f.whenStable();
    f.detectChanges();

    expect((f.nativeElement as HTMLElement).textContent).toContain('Nadie con esa temperatura por ahora.');
  });
});
