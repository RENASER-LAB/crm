import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { AnalisisHabilitado } from './analisis-habilitado';

describe('AnalisisHabilitado', () => {
  function preparar() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    return { servicio: TestBed.inject(AnalisisHabilitado), http: TestBed.inject(HttpTestingController) };
  }

  it('empieza apagado y se enciende con lo que dice el servidor', async () => {
    const { servicio, http } = preparar();
    expect(servicio.habilitado()).toBe(false);
    const p = servicio.consultar();
    http.expectOne('/api/admin/redes/analisis/estado').flush({ habilitado: true });
    await p;
    expect(servicio.habilitado()).toBe(true);
    http.verify();
  });

  it('si el servidor dice que no, o no responde, queda apagado', async () => {
    const { servicio, http } = preparar();
    let p = servicio.consultar();
    http.expectOne('/api/admin/redes/analisis/estado').flush({ habilitado: false });
    await p;
    expect(servicio.habilitado()).toBe(false);

    p = servicio.consultar();
    http.expectOne('/api/admin/redes/analisis/estado').flush(null, { status: 500, statusText: 'Error' });
    await p;
    expect(servicio.habilitado()).toBe(false);
    http.verify();
  });
});
