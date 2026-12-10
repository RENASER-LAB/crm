import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { ExtrasMarca } from './extras-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca', slug: 'marca', iniciales: 'M', color: '#0f766e', archivada: false, cuentas: 1 };

describe('ExtrasMarca (spec 040)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('abre en Material y ofrece Agendas y Clientes como pestañas', async () => {
    const f: ComponentFixture<ExtrasMarca> = TestBed.createComponent(ExtrasMarca);
    f.componentRef.setInput('marca', MARCA);
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/marcas/m1/material?estado=ACTIVA').flush({ items: [], total: 0 });
    http.expectOne('/api/admin/marcas/m1/biblioteca/ajustes').flush({ maxImagenMb: 5, maxAudioMb: 16, maxVideoMb: 16, maxPdfMb: 100, textoEnvio: null });
    await f.whenStable();
    f.detectChanges();
    const pestanas = [...(f.nativeElement as HTMLElement).querySelectorAll('[role="tab"]')].map((t) => t.textContent?.trim());
    expect(pestanas).toEqual(['Material', 'Agendas', 'Clientes']);
    expect((f.nativeElement as HTMLElement).querySelector('app-material-marca')).not.toBeNull();
    expect((f.nativeElement as HTMLElement).querySelector('app-clientes-marca')).toBeNull();
  });
});
