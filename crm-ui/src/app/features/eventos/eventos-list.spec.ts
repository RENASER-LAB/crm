import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { EventosList } from './eventos-list';

describe('EventosList', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it('pinta cada evento con su estado y sus cifras', async () => {
    const f = TestBed.createComponent(EventosList);
    f.detectChanges();
    http.expectOne('/api/admin/eventos').flush([
      {
        id: 'e1', slug: 'dirige-18', nombre: 'Dirige tu Vida · Vie 18', sede: 'Arequipa', publicado: true,
        primerDia: '2026-09-18', ultimoDia: '2026-09-18', dias: 1, registrados: 40, confirmados: 25,
      },
      {
        id: 'e2', slug: 'borrador', nombre: 'Taller nuevo', sede: null, publicado: false,
        primerDia: null, ultimoDia: null, dias: 0, registrados: 0, confirmados: 0,
      },
    ]);
    await f.whenStable();
    f.detectChanges();

    const texto = (f.nativeElement as HTMLElement).textContent ?? '';
    expect(texto).toContain('Dirige tu Vida · Vie 18');
    expect(texto).toContain('Publicado');
    expect(texto).toContain('40');
    expect(texto).toContain('Taller nuevo');
    expect(texto).toContain('Borrador');
    expect(texto).toContain('Sin fechas');
    http.verify();
  });
});
