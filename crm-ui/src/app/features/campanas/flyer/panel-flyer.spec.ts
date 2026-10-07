import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista } from '../../../core/api/models';
import { campanaDePrueba } from '../../../core/campanas/campanas-prueba';
import { PanelFlyer } from './panel-flyer';
import { contenidoParaPlantilla, marcaParaPlantilla } from './para-plantilla';

const C = 'c1';
const CONTENIDO = {
  antetitulo: 'SESIÓN PRIVADA',
  titular: 'Resuelves lo de todos',
  titularAcento: 'y lo tuyo espera',
  bajada: 'Una tarde para mirar tus prioridades con calma.',
  puntos: ['Tus prioridades, claras'],
  accion: 'RESERVA TU LUGAR',
  notaMargen: 'Lo que nadie te pregunta',
};
const DATOS = [
  { etiqueta: 'FECHA', valor: 'sábado 17 de octubre' },
  { etiqueta: 'HORA', valor: '5:00 p. m.' },
  { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
];

function vista(cambios: Partial<FlyerVista> = {}): FlyerVista {
  return {
    campanaId: C,
    archivada: false,
    marca: { nombre: 'RENASER', firma: null },
    nombrePonente: 'Ana Torres',
    datos: DATOS,
    versiones: [{ id: 'v1', numero: 1 }],
    versionEnUso: { id: 'v1', numero: 1, contenido: CONTENIDO },
    ...cambios,
  } as FlyerVista;
}

describe('PanelFlyer', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: C }) } },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar(respuesta: FlyerVista | { error: number }) {
    const f = TestBed.createComponent(PanelFlyer);
    f.detectChanges();
    const req = http.expectOne(`/api/admin/campanas/${C}/flyer`);
    if ('error' in respuesta) {
      req.flush({}, { status: respuesta.error, statusText: 'Error' });
    } else {
      req.flush(respuesta);
    }
    http
      .expectOne(`/api/admin/campanas/${C}`)
      .flush(campanaDePrueba({ id: C, eventoId: 'e1', nombre: 'Sábado' }));
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('compone la versión en uso en vertical, con las filas del servidor y sin la sede bajo la marca', async () => {
    const el = await pintar(vista());
    const svg = el.querySelector('.lienzo svg');
    expect(svg?.getAttribute('width')).toBe('1080');
    expect(svg?.getAttribute('height')).toBe('1350');
    const leido = Array.from(svg!.querySelectorAll('text')).map((t) => t.textContent ?? '');
    // El titular va en varias líneas: se comprueba el texto unido.
    const unido = leido.join(' ').replace(/\s+/g, ' ');
    expect(unido).toContain('RESUELVES LO DE TODOS');
    expect(unido).toContain('Y LO TUYO ESPERA');
    expect(leido).toContain('sábado 17 de octubre');
    expect(leido).toContain('ANA TORRES');
    // La sede sale una vez, en su fila de datos (entrevista de T017).
    expect(leido.filter((t) => /auditorio umacollo/i.test(t))).toHaveLength(1);
    expect(el.textContent).toContain('Versión en uso · v1');
    expect(el.querySelector('.lienzo')?.getAttribute('aria-label')).toBe(
      'Flyer: Resuelves lo de todos y lo tuyo espera',
    );
    expect(el.querySelector('a.volver')?.getAttribute('href')).toBe('/eventos/e1/campanas');
  });

  it('sin versiones dice que todavía no hay', async () => {
    const el = await pintar(vista({ versiones: [], versionEnUso: null }));
    expect(el.textContent).toContain('Todavía no hay versiones.');
  });

  it('con versiones pero ninguna en uso dice que ninguna está en uso', async () => {
    const el = await pintar(vista({ versionEnUso: null }));
    expect(el.textContent).toContain('Ninguna versión está en uso.');
    expect(el.querySelector('.lienzo')).toBeNull();
  });

  it('una campaña archivada se ve, con su aviso', async () => {
    const el = await pintar(vista({ archivada: true }));
    expect(el.textContent).toContain('Campaña archivada');
    expect(el.querySelector('.lienzo svg')).not.toBeNull();
  });

  it('una campaña que no existe lo dice', async () => {
    const f = TestBed.createComponent(PanelFlyer);
    f.detectChanges();
    http
      .expectOne(`/api/admin/campanas/${C}/flyer`)
      .flush({}, { status: 404, statusText: 'No existe' });
    http.expectOne(`/api/admin/campanas/${C}`).flush({}, { status: 404, statusText: 'No existe' });
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[role="alert"]')?.textContent).toContain(
      'Esta campaña no existe.',
    );
  });
});

describe('para la plantilla', () => {
  it('pasa los nombres del servidor a los de la plantilla, con las filas de datos', () => {
    const c = contenidoParaPlantilla(CONTENIDO, DATOS);
    expect(c.titular_acento).toBe('y lo tuyo espera');
    expect(c.nota_margen).toBe('Lo que nadie te pregunta');
    expect(c.pregunta).toBeNull();
    expect(c.pie).toBeNull();
    expect(c.datos).toEqual(DATOS);
    expect(contenidoParaPlantilla(CONTENIDO, undefined).datos).toEqual([]);
  });

  it('la marca lleva el nombre, la firma y el ponente, nunca la sede', () => {
    expect(marcaParaPlantilla(vista())).toEqual({
      nombre: 'RENASER',
      firma: null,
      lugar: null,
      ponente: 'Ana Torres',
    });
    expect(marcaParaPlantilla({} as FlyerVista)).toEqual({
      nombre: 'RENASER',
      firma: null,
      lugar: null,
      ponente: null,
    });
  });
});
