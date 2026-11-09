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

  it('el filtro Archivados pide solo los archivados y deja restaurarlos', async () => {
    const f = TestBed.createComponent(EventosList);
    f.detectChanges();
    http.expectOne('/api/admin/eventos').flush([]);
    await f.whenStable();
    f.detectChanges();

    const raiz = f.nativeElement as HTMLElement;
    raiz.querySelector<HTMLButtonElement>('#filtro-archivados')!.click();
    f.detectChanges();
    http.expectOne('/api/admin/eventos?archivados=true').flush([
      {
        id: 'e9', slug: 'viejo', nombre: 'Taller viejo', sede: null, publicado: true, archivado: true,
        primerDia: null, ultimoDia: null, dias: 0, registrados: 12, confirmados: 8,
      },
    ]);
    await f.whenStable();
    f.detectChanges();

    expect(raiz.textContent).toContain('Taller viejo');
    expect(raiz.textContent).toContain('Archivado');
    raiz.querySelector<HTMLButtonElement>('button.restaurar')!.click();
    const req = http.expectOne('/api/admin/eventos/e9/restaurar');
    expect(req.request.method).toBe('POST');
    req.flush({});
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    // Al restaurar se vuelve a pedir la lista de archivados (ya sin ese evento).
    http.expectOne('/api/admin/eventos?archivados=true').flush([]);
    await f.whenStable();
    f.detectChanges();
    expect(raiz.textContent).toContain('No hay eventos archivados');
    http.verify();
  });
});
