import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { DisenosFlyer } from './disenos-flyer';
import type { FormatoFlyer } from './plantilla';

const BASE = '/api/admin/campanas/c1/flyer';
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const V3: VersionFlyer = {
  id: 'v3',
  numero: 3,
  angulo: 'CASO',
  diseno: 'CLARO',
  origen: 'IA',
  bloqueada: false,
  hallazgos: [],
  contenido: {
    antetitulo: 'Sesión privada',
    titular: 'Resuelves lo de todos',
    titularAcento: 'y lo tuyo sigue esperando',
    bajada: 'Una tarde para mirar tus prioridades con calma.',
    puntos: ['Un plan'],
    accion: 'Reserva tu lugar',
  },
};
const V7: VersionFlyer = { ...V3, id: 'v7', numero: 7, diseno: 'DORADO', origen: 'PERSONA' };
const VISTA = {
  campanaId: 'c1',
  marca: { nombre: 'RENASER' },
  programa: 'Sistema de alto rendimiento',
  datos: [
    { etiqueta: 'FECHA', valor: 'sábado 17 de octubre' },
    { etiqueta: 'HORA', valor: '5:00 p. m.' },
    { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
  ],
  versionEnUso: null,
  versiones: [{ id: 'v3', numero: 3 }],
} as unknown as FlyerVista;

@Component({
  imports: [DisenosFlyer],
  template: `<app-disenos-flyer
    campanaId="c1"
    [vista]="vista()"
    [version]="version()"
    [formato]="formato()"
    (creada)="creadas.push($event)"
  />`,
})
class Anfitrion {
  readonly vista = signal<FlyerVista>(VISTA);
  readonly version = signal<VersionFlyer>(V3);
  readonly formato = signal<FormatoFlyer>('vertical');
  readonly creadas: VersionFlyer[] = [];
}

/** La pestaña Diseños: el mismo texto en otro diseño, sin IA (specs/005, T009, FR-108). */
describe('DisenosFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const miniaturas = () => [...el().querySelectorAll<HTMLElement>('.miniatura')];
  const miniatura = (nombre: string) =>
    miniaturas().find((m) => m.querySelector('strong')?.textContent?.trim() === nombre)!;
  const aviso = () => el().querySelector('.caja')?.textContent?.trim() ?? '';
  const asentar = async () => {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  function crear(vista: FlyerVista = VISTA) {
    f = TestBed.createComponent(Anfitrion);
    f.componentInstance.vista.set(vista);
    f.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(SettingsStore).staffUsuario.set('Ana Torres');
  });

  afterEach(() => http.verify());

  it('las cuatro con el texto de la versión abierta, en el formato elegido y con la suya marcada', () => {
    crear();
    expect(miniaturas().map((m) => m.querySelector('strong')?.textContent?.trim())).toEqual([
      'Editorial',
      'Dorado',
      'Claro',
      'Retrato',
    ]);
    expect(miniaturas().every((m) => m.tagName === 'BUTTON')).toBe(true);
    for (const m of miniaturas()) {
      // El titular va partido en líneas: se compara sin espacios.
      const texto = m.querySelector('svg')?.textContent?.toLowerCase().replace(/\s+/g, '');
      expect(texto).toContain('resuelveslodetodos');
      expect(m.querySelector('svg')?.getAttribute('height')).toBe('1350');
    }
    const marcadas = miniaturas().filter((m) => m.getAttribute('aria-current') === 'true');
    expect(marcadas).toEqual([miniatura('Claro')]);
    expect(miniatura('Claro').textContent).toContain('El de la v3');
    expect(el().querySelector('.nota')?.textContent).toContain(
      'El mismo texto de la v3 en otro diseño, sin IA',
    );

    f.componentInstance.formato.set('historia');
    f.detectChanges();
    expect(miniaturas().map((m) => m.querySelector('svg')?.getAttribute('height'))).toEqual([
      '1920',
      '1920',
      '1920',
      '1920',
    ]);
  });

  it('elegir otro pide la versión nueva con su cuerpo, la emite y no deja pedir otra mientras espera', async () => {
    crear();
    miniatura('Dorado').click();
    f.detectChanges();
    const req = http.expectOne({ method: 'POST', url: `${BASE}/versiones/v3/diseno` });
    expect(req.request.body).toEqual({
      idPeticion: expect.stringMatching(UUID),
      diseno: 'DORADO',
      actor: 'Ana Torres',
    });
    expect(miniatura('Dorado').textContent).toContain('Creando…');
    expect(miniatura('Retrato').getAttribute('aria-disabled')).toBe('true');
    miniatura('Retrato').click();
    http.expectNone(`${BASE}/versiones/v3/diseno`);

    req.flush(V7, { status: 201, statusText: 'Created' });
    await asentar();
    expect(f.componentInstance.creadas).toEqual([V7]);
    // Ni hallazgos ni cambio de la versión en uso: nada que avisar.
    expect(aviso()).toBe('');
    expect(miniatura('Dorado').textContent).not.toContain('Creando…');
  });

  it('sin nombre en Ajustes, el actor va en null y el servidor firma «consola»', async () => {
    TestBed.inject(SettingsStore).staffUsuario.set('   ');
    crear();
    miniatura('Retrato').click();
    const req = http.expectOne(`${BASE}/versiones/v3/diseno`);
    expect(req.request.body.actor).toBeNull();
    req.flush({ ...V7, diseno: 'RETRATO' }, { status: 201, statusText: 'Created' });
    await asentar();
  });

  it('reintentar tras un fallo repite el idPeticion; otro diseño pide uno nuevo', async () => {
    crear();
    miniatura('Dorado').click();
    const primera = http.expectOne(`${BASE}/versiones/v3/diseno`);
    const id = primera.request.body.idPeticion;
    primera.flush({}, { status: 0, statusText: 'Sin red' });
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'No hay conexión con el CRM: no se pudo crear la versión en el diseño dorado.',
    );
    expect(f.componentInstance.creadas).toEqual([]);

    miniatura('Dorado').click();
    const reintento = http.expectOne(`${BASE}/versiones/v3/diseno`);
    expect(reintento.request.body).toEqual({
      idPeticion: id,
      diseno: 'DORADO',
      actor: 'Ana Torres',
    });
    reintento.flush({}, { status: 500, statusText: 'Error' });
    await asentar();

    miniatura('Retrato').click();
    const otro = http.expectOne(`${BASE}/versiones/v3/diseno`);
    expect(otro.request.body.idPeticion).not.toBe(id);
    expect(otro.request.body.diseno).toBe('RETRATO');
    otro.flush({ ...V7, diseno: 'RETRATO' }, { status: 201, statusText: 'Created' });
    await asentar();
    expect(f.componentInstance.creadas.map((v) => v.diseno)).toEqual(['RETRATO']);
  });

  it('el suyo no se pide, y el 422 de «el mismo diseño» se avisa sin crear nada', async () => {
    crear();
    expect(miniatura('Claro').getAttribute('aria-disabled')).toBe('true');
    miniatura('Claro').click();
    http.expectNone(`${BASE}/versiones/v3/diseno`);

    miniatura('Editorial').click();
    http
      .expectOne(`${BASE}/versiones/v3/diseno`)
      .flush(null, { status: 422, statusText: 'No procesable' });
    await asentar();
    expect(aviso()).toBe('La v3 ya está en el diseño editorial.');

    miniatura('Editorial').click();
    http
      .expectOne(`${BASE}/versiones/v3/diseno`)
      .flush(
        { detail: 'La v3 ya está en el diseño EDITORIAL' },
        { status: 422, statusText: 'No procesable' },
      );
    await asentar();
    expect(aviso()).toBe('La v3 ya está en el diseño EDITORIAL');
    expect(f.componentInstance.creadas).toEqual([]);
  });

  it('avisa si la nueva salió con hallazgos o si pasó a estar en uso en lugar de la base', async () => {
    crear({ ...VISTA, versionEnUso: V3 } as FlyerVista);
    miniatura('Dorado').click();
    http
      .expectOne(`${BASE}/versiones/v3/diseno`)
      .flush({ ...V7, bloqueada: true }, { status: 201, statusText: 'Created' });
    await asentar();
    expect(el().querySelector('[role="status"].aviso')?.textContent).toContain(
      'La v7 salió con hallazgos: la v3 sigue en uso hasta que la v7 quede sin hallazgos.',
    );
    // El panel abre la nueva: el aviso sigue mientras se ve, y se va al abrir otra.
    f.componentInstance.version.set({ ...V7, bloqueada: true });
    f.detectChanges();
    expect(aviso()).toContain('La v7 salió con hallazgos');
    f.componentInstance.version.set({ ...V3, id: 'v1', numero: 1 });
    f.detectChanges();
    expect(aviso()).toBe('');

    f.componentInstance.version.set(V3);
    f.detectChanges();
    miniatura('Retrato').click();
    http
      .expectOne(`${BASE}/versiones/v3/diseno`)
      .flush(
        { ...V7, id: 'v8', numero: 8, diseno: 'RETRATO' },
        { status: 201, statusText: 'Created' },
      );
    await asentar();
    expect(el().querySelector('[role="status"].ok')?.textContent).toContain(
      'La v8 pasó a estar en uso en lugar de la v3.',
    );
    expect(f.componentInstance.creadas.map((v) => v.id)).toEqual(['v7', 'v8']);
  });

  it('en una campaña archivada los cuatro solo se ven: sin botones ni peticiones', () => {
    crear({ ...VISTA, archivada: true } as FlyerVista);
    expect(miniaturas()).toHaveLength(4);
    expect(el().querySelectorAll('button')).toHaveLength(0);
    expect(miniatura('Claro').getAttribute('aria-current')).toBe('true');
    expect(el().querySelector('.nota')?.textContent).toContain(
      'Campaña archivada: los diseños se ven, pero no se crea ninguna versión.',
    );
    miniatura('Dorado').click();
    http.expectNone(`${BASE}/versiones/v3/diseno`);
  });
});
