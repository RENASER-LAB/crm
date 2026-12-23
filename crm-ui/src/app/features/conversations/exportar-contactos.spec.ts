import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { GUARDAR_ARCHIVO } from '../campanas/flyer/descarga';
import { ExportarContactos, ordenarPorFecha } from './exportar-contactos';

const EXCEL = '/api/bandeja/contactos/excel';
const evento = (id: string, nombre: string, primerDia: string | null) => ({
  id,
  slug: id,
  nombre,
  sede: null,
  publicado: true,
  primerDia,
  ultimoDia: primerDia,
  dias: 1,
  registrados: 0,
  confirmados: 0,
});

describe('ExportarContactos · panel «Exportar a Excel» (spec 024)', () => {
  let f: ComponentFixture<ExportarContactos>;
  let http: HttpTestingController;
  let guardados: string[];
  const el = () => f.nativeElement as HTMLElement;
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };
  const boton = () => el().querySelector<HTMLButtonElement>('button')!;
  const select = () => el().querySelector<HTMLSelectElement>('select')!;

  beforeEach(async () => {
    guardados = [];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: GUARDAR_ARCHIVO, useValue: (_: Blob, nombre: string) => guardados.push(nombre) },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(ExportarContactos);
    f.detectChanges();
    await paso();
    http
      .expectOne('/api/admin/eventos')
      .flush([
        evento('e1', 'Viejo', '2026-09-01'),
        evento('e2', 'Sin fecha', null),
        evento('e3', 'Nuevo', '2026-11-05'),
      ]);
    await paso();
  });

  it('lista «Todos los chats» y luego los eventos del más reciente al más antiguo', () => {
    expect([...select().options].map((o) => o.textContent?.trim())).toEqual([
      'Todos los chats',
      'Nuevo',
      'Viejo',
      'Sin fecha',
    ]);
    expect(el().querySelector('label')?.textContent).toContain('Qué chats exportar');
    expect(ordenarPorFecha([]).length).toBe(0);
  });

  it('descarga global: pide sin evento, muestra «Descargando…» y guarda con el nombre del servidor', async () => {
    boton().click();
    await paso();
    // Apagarlo de verdad le quitaría el foco: quien usa teclado no sabría que terminó.
    expect(boton().disabled).toBe(false);
    expect(boton().getAttribute('aria-disabled')).toBe('true');
    expect(boton().textContent).toContain('Descargando…');
    boton().click(); // una segunda pulsación no baja otro
    const req = http.expectOne((r) => r.url === EXCEL);
    expect(req.request.params.has('eventoId')).toBe(false);
    req.flush(new Blob(['x']), {
      headers: {
        'Content-Disposition': 'attachment; filename="contactos-bot-todos-2026-10-29.xlsx"',
      },
    });
    await paso();
    expect(guardados).toEqual(['contactos-bot-todos-2026-10-29.xlsx']);
    expect(boton().hasAttribute('aria-disabled')).toBe(false);
    expect(boton().textContent).toContain('Descargar');
  });

  it('con un evento elegido manda su id', async () => {
    select().value = 'e3';
    select().dispatchEvent(new Event('change'));
    boton().click();
    await paso();
    const req = http.expectOne((r) => r.url === EXCEL);
    expect(req.request.params.get('eventoId')).toBe('e3');
    req.flush(new Blob(['x']), {
      headers: { 'Content-Disposition': 'attachment; filename="a.xlsx"' },
    });
    await paso();
  });

  it('204 de un evento: avisa que nadie le ha escrito y no descarga', async () => {
    select().value = 'e1';
    select().dispatchEvent(new Event('change'));
    boton().click();
    await paso();
    http.expectOne((r) => r.url === EXCEL).flush(null, { status: 204, statusText: 'No Content' });
    await paso();
    expect(el().querySelector('[aria-live="polite"]')?.textContent).toContain(
      'Nadie de este evento le ha escrito al bot todavía',
    );
    expect(guardados).toEqual([]);
  });

  it('204 global: el aviso no habla de evento', async () => {
    boton().click();
    await paso();
    http.expectOne((r) => r.url === EXCEL).flush(null, { status: 204, statusText: 'No Content' });
    await paso();
    expect(el().querySelector('[aria-live="polite"]')?.textContent?.trim()).toBe(
      'Nadie le ha escrito al bot todavía',
    );
  });

  it('si el bot no responde (503) avisa y no descarga nada', async () => {
    boton().click();
    await paso();
    http
      .expectOne((r) => r.url === EXCEL)
      .flush(new Blob(['{}']), { status: 503, statusText: 'Service Unavailable' });
    await paso();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'No se pudo armar la lista, intenta en un momento',
    );
    expect(guardados).toEqual([]);
    expect(boton().disabled).toBe(false);
  });
  describe('por número de WhatsApp (spec 025, AC-10)', () => {
    const NUMEROS = [
      { id: 'r1', nombre: 'Renaser', numeroVisible: '51900000001', principal: true, estado: 'ACTIVO' },
      { id: 'k1', nombre: 'Kelin Merma', numeroVisible: '51969485100', principal: false, estado: 'ACTIVO' },
    ];
    const selects = () => el().querySelectorAll<HTMLSelectElement>('select');

    it('con un solo número (o ninguno) no hay opción de número', async () => {
      http.expectOne('/api/admin/numeros-whatsapp').flush([NUMEROS[0]]);
      await paso();
      expect(selects()).toHaveLength(1);
    });

    it('con varios, «De qué número» manda cuentaId, solo o junto al evento', async () => {
      http.expectOne('/api/admin/numeros-whatsapp').flush(NUMEROS);
      await paso();
      expect(selects()).toHaveLength(2);
      const numero = selects()[1];
      expect([...numero.options].map((o) => o.textContent?.trim())).toEqual([
        'Todos los números', 'Renaser · +51 900 000 001', 'Kelin Merma · +51 969 485 100',
      ]);
      numero.value = 'k1';
      numero.dispatchEvent(new Event('change'));
      boton().click();
      await paso();
      let req = http.expectOne((r) => r.url === EXCEL);
      expect(req.request.params.get('cuentaId')).toBe('k1');
      expect(req.request.params.has('eventoId')).toBe(false);
      req.flush(new Blob(['x']), { headers: { 'Content-Disposition': 'attachment; filename="k.xlsx"' } });
      await paso();

      select().value = 'e3';
      select().dispatchEvent(new Event('change'));
      boton().click();
      await paso();
      req = http.expectOne((r) => r.url === EXCEL);
      expect(req.request.params.get('cuentaId')).toBe('k1');
      expect(req.request.params.get('eventoId')).toBe('e3');
      req.flush(null, { status: 204, statusText: 'No Content' });
      await paso();
      expect(el().querySelector('[aria-live="polite"]')?.textContent).toContain(
        'Nadie de este evento le ha escrito a este número todavía',
      );
    });

    it('abierto desde los chats de un número, ya viene elegido', async () => {
      f.componentRef.setInput('numero', 'k1');
      http.expectOne('/api/admin/numeros-whatsapp').flush(NUMEROS);
      await paso();
      expect(selects()[1].value).toBe('k1');
      boton().click();
      await paso();
      const req = http.expectOne((r) => r.url === EXCEL);
      expect(req.request.params.get('cuentaId')).toBe('k1');
      req.flush(new Blob(['x']), { headers: { 'Content-Disposition': 'attachment; filename="k.xlsx"' } });
      await paso();
    });

    it('sin elegir número no manda cuentaId', async () => {
      http.expectOne('/api/admin/numeros-whatsapp').flush(NUMEROS);
      await paso();
      boton().click();
      await paso();
      const req = http.expectOne((r) => r.url === EXCEL);
      expect(req.request.params.has('cuentaId')).toBe(false);
      req.flush(null, { status: 204, statusText: 'No Content' });
      await paso();
    });
  });
});
