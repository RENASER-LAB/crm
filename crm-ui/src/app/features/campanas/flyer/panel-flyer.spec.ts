import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { campanaDePrueba } from '../../../core/campanas/campanas-prueba';
import { SettingsStore } from '../../../core/settings/settings-store';
import { EXPORTAR_PNG, GUARDAR_ARCHIVO } from './descarga';
import { SinLetras } from './exportar-png';
import { MEDIR_IMAGEN } from './foto-flyer';
import { PanelFlyer } from './panel-flyer';
import { contenidoParaPlantilla, marcaParaPlantilla } from './para-plantilla';

const C = 'c1';
const BASE = `/api/admin/campanas/${C}/flyer`;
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
const V1: VersionFlyer = {
  id: 'v1',
  numero: 1,
  angulo: 'ESPEJO',
  contenido: CONTENIDO,
  hallazgos: [],
  bloqueada: false,
};
const V2: VersionFlyer = {
  id: 'v2',
  numero: 2,
  angulo: 'CASO',
  contenido: { ...CONTENIDO, titular: 'Cambiar sí es posible' },
  hallazgos: [],
  bloqueada: false,
  sinCaso: true,
  titularSobra: 1,
};

function vista(cambios: Partial<FlyerVista> = {}): FlyerVista {
  return {
    campanaId: C,
    archivada: false,
    marca: { nombre: 'RENASER', firma: null },
    nombrePonente: 'Ana Torres',
    datos: DATOS,
    faltan: [],
    versiones: [{ id: 'v1', numero: 1 }],
    versionEnUso: V1,
    costo: { conocido: 0.008548, moneda: 'USD', usosSinCosto: 1 },
    ...cambios,
  } as FlyerVista;
}

describe('PanelFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<PanelFlyer>;
  /** Los PNG que «salieron» y los archivos que «se guardaron». */
  let exportados: string[];
  let guardados: string[];
  let exportar: (svg: string) => Promise<Blob>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => el().textContent ?? '';
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim().startsWith(etiqueta));
  const asentar = async () => {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  beforeEach(() => {
    exportados = [];
    guardados = [];
    exportar = async (svg) => {
      exportados.push(svg);
      return new Blob(['png'], { type: 'image/png' });
    };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: C }) } },
        },
        { provide: EXPORTAR_PNG, useValue: (svg: string) => exportar(svg) },
        { provide: GUARDAR_ARCHIVO, useValue: (_: Blob, nombre: string) => guardados.push(nombre) },
        { provide: MEDIR_IMAGEN, useValue: async () => ({ ancho: 2000, alto: 3000 }) },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar(respuesta: FlyerVista) {
    f = TestBed.createComponent(PanelFlyer);
    f.detectChanges();
    http.expectOne(BASE).flush(respuesta);
    http
      .expectOne(`/api/admin/campanas/${C}`)
      .flush(campanaDePrueba({ id: C, eventoId: 'e1', nombre: 'Sábado' }));
    await asentar();
  }

  it('compone la versión en uso en vertical, con las filas del servidor y sin la sede bajo la marca', async () => {
    await pintar(vista());
    const svg = el().querySelector('.lienzo svg');
    expect(svg?.getAttribute('width')).toBe('1080');
    expect(svg?.getAttribute('height')).toBe('1350');
    const leido = Array.from(svg!.querySelectorAll('text')).map((t) => t.textContent ?? '');
    const unido = leido.join(' ').replace(/\s+/g, ' ');
    expect(unido).toContain('RESUELVES LO DE TODOS');
    expect(leido).toContain('sábado 17 de octubre');
    expect(leido).toContain('ANA TORRES');
    expect(leido.filter((t) => /auditorio umacollo/i.test(t))).toHaveLength(1);
    expect(texto()).toContain('v1 · El espejo');
    expect(texto()).toContain('En uso');
    expect(boton('Poner en uso')).toBeUndefined();
    expect(el().querySelector('a.volver')?.getAttribute('href')).toBe('/eventos/e1/campanas');
  });

  it('el costo dice lo conocido y cuántos usos no tienen costo, nunca «0»', async () => {
    await pintar(vista());
    expect(el().querySelector('.costo')?.textContent).toContain(
      'Costo de IA: US$ 0.0085, más 1 uso con costo desconocido',
    );
  });

  it('generar manda el ángulo elegido con un idPeticion, enseña la nueva y ofrece ponerla en uso', async () => {
    await pintar(vista());
    el().querySelector<HTMLInputElement>('input[value="CASO"]')!.click();
    f.detectChanges();
    boton('Generar')!.click();
    f.detectChanges();
    expect(boton('Generando')?.disabled).toBe(true);

    const req = http.expectOne({ method: 'POST', url: `${BASE}/versiones` });
    expect(req.request.body).toEqual({ idPeticion: expect.any(String), angulo: 'CASO' });
    req.flush(V2, { status: 201, statusText: 'Created' });
    await asentar();
    http.expectOne(BASE).flush(vista({ versiones: [{ id: 'v2' }, { id: 'v1' }] }));
    await asentar();

    expect(texto()).toContain('v2 · El caso');
    expect(texto()).toContain('No está en uso');
    expect(texto()).toContain('«El caso» no encontró un caso verificable');
    expect(texto()).toContain('Al titular le sobra 1 palabra');

    boton('Poner en uso')!.click();
    const enUso = http.expectOne({ method: 'PUT', url: `${BASE}/en-uso` });
    expect(enUso.request.body).toEqual({ versionId: 'v2' });
    enUso.flush(vista({ versionEnUso: V2 }));
    await asentar();
    expect(texto()).toContain('En uso');
    expect(boton('Poner en uso')).toBeUndefined();
  });

  it('si la IA no está, lo dice con su motivo y ofrece escribirlo a mano; nada falla en silencio', async () => {
    await pintar(vista());
    boton('Generar')!.click();
    http
      .expectOne(`${BASE}/versiones`)
      .flush(
        { detail: 'La IA no está disponible ahora: tiempo_agotado', motivo: 'tiempo_agotado' },
        { status: 503, statusText: 'No disponible' },
      );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'la IA tardó demasiado en responder',
    );
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('escríbelo a mano');
    expect(boton('Generar')?.disabled).toBe(false);
  });

  it('si a la campaña le falta un dato, lo dice y no deja generar', async () => {
    await pintar(vista({ faltan: ['SEDE'], versionEnUso: null, versiones: [] }));
    expect(texto()).toContain('Para generar falta la sede en la campaña.');
    expect(boton('Generar')?.disabled).toBe(true);
    expect(texto()).toContain('Todavía no hay versiones.');
  });

  it('una versión con un hallazgo no se pone en uso; descartarlo pide un motivo y lo firma con el nombre de Ajustes', async () => {
    TestBed.inject(SettingsStore).staffUsuario.set('Ana Torres');
    const conHallazgo: VersionFlyer = {
      ...V2,
      sinCaso: false,
      titularSobra: null,
      bloqueada: true,
      hallazgos: [
        { id: 'h1', tipo: 'HORA_DISTINTA', campo: 'pie', fragmento: '7 pm', estado: 'ABIERTO' },
      ],
    };
    await pintar(vista({ versionEnUso: null, versiones: [{ id: 'v2' }] }));
    // Se enseña la versión que acaba de llegar con su hallazgo, como tras generar.
    f.componentInstance['mostrada'].set(conHallazgo);
    f.detectChanges();
    expect(texto()).toContain('La v2 tiene un hallazgo');
    expect(texto()).toContain('La hora no coincide con la del evento');
    expect(texto()).toContain('En el pie: «7 pm»');
    expect(boton('Poner en uso')).toBeUndefined();

    boton('Descartar')!.click();
    f.detectChanges();
    const motivo = el().querySelector('textarea')!;
    motivo.value = 'Es';
    motivo.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(boton('Descartar con este motivo')?.disabled).toBe(true);
    motivo.value = 'Es la hora de apertura de puertas';
    motivo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton('Descartar con este motivo')!.click();

    const req = http.expectOne({ method: 'POST', url: `${BASE}/hallazgos/h1/descarte` });
    expect(req.request.body).toEqual({
      motivo: 'Es la hora de apertura de puertas',
      actor: 'Ana Torres',
    });
    req.flush({
      ...conHallazgo,
      bloqueada: false,
      hallazgos: [
        {
          ...conHallazgo.hallazgos![0],
          estado: 'DESCARTADO',
          descartadoPor: 'Ana Torres',
          motivoDescarte: 'Es la hora de apertura de puertas',
        },
      ],
    });
    await asentar();
    http.expectOne(BASE).flush(vista({ versionEnUso: null, versiones: [{ id: 'v2' }] }));
    await asentar();
    expect(texto()).toContain('1 hallazgo descartado');
    expect(boton('Poner en uso')).toBeDefined();
  });

  it('una campaña archivada se ve, con su aviso, y no deja generar', async () => {
    await pintar(vista({ archivada: true }));
    expect(texto()).toContain('Campaña archivada');
    expect(boton('Generar')).toBeUndefined();
    expect(el().querySelector('.lienzo svg')).not.toBeNull();
  });

  it('sin versiones dice que todavía no hay; con versiones pero ninguna en uso, que ninguna lo está', async () => {
    await pintar(vista({ versionEnUso: null }));
    expect(texto()).toContain('Ninguna versión está en uso.');
    expect(el().querySelector('.lienzo')).toBeNull();
  });

  it('una campaña que no existe lo dice', async () => {
    f = TestBed.createComponent(PanelFlyer);
    f.detectChanges();
    http.expectOne(BASE).flush({}, { status: 404, statusText: 'No existe' });
    http.expectOne(`/api/admin/campanas/${C}`).flush({}, { status: 404, statusText: 'No existe' });
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Esta campaña no existe.');
  });

  // ---- T036: formatos, descarga, avisos y foto

  /** Responde el registro de cada formato con 204, o con un 409 de hallazgos nuevos. */
  async function servirDescargas(formatos: string[], estado = 204) {
    for (const formato of formatos) {
      await asentar();
      const req = http.expectOne({ method: 'POST', url: `${BASE}/descargas` });
      expect(req.request.body).toEqual({
        idPeticion: expect.any(String),
        versionId: 'v1',
        formato,
      });
      if (estado === 204) {
        req.flush(null, { status: 204, statusText: 'No Content' });
      } else {
        req.flush(
          {
            detail:
              'La v1 tiene hallazgos abiertos, 1 de ellos nuevos al revisarla con los días de hoy',
          },
          { status: estado, statusText: 'Conflict' },
        );
        return;
      }
    }
  }

  it('cambia de formato sin pedir nada: la vista previa toma las medidas de cada uno', async () => {
    await pintar(vista());
    boton('Historia')!.click();
    f.detectChanges();
    expect(el().querySelector('.lienzo svg')?.getAttribute('height')).toBe('1920');
    expect(boton('Historia')?.getAttribute('aria-pressed')).toBe('true');
    boton('Cuadrado')!.click();
    f.detectChanges();
    expect(el().querySelector('.lienzo svg')?.getAttribute('height')).toBe('1080');
  });

  it('descargar compone el PNG, registra la descarga y solo con el 204 guarda el archivo', async () => {
    await pintar(vista());
    boton('Historia')!.click();
    f.detectChanges();
    boton('Descargar PNG')!.click();
    await servirDescargas(['HISTORIA']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(exportados).toHaveLength(1);
    expect(exportados[0]).toContain('height="1920"');
    expect(guardados).toEqual(['flyer-sabado-v1-historia.png']);
  });

  it('«Descargar los tres» baja vertical, cuadrado e historia, cada uno con su registro', async () => {
    await pintar(vista());
    boton('Descargar los tres')!.click();
    await servirDescargas(['VERTICAL', 'CUADRADO', 'HISTORIA']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(guardados).toEqual([
      'flyer-sabado-v1-vertical.png',
      'flyer-sabado-v1-cuadrado.png',
      'flyer-sabado-v1-historia.png',
    ]);
  });

  it('un 409 al registrar no guarda nada, lo dice y recarga la versión con sus hallazgos nuevos', async () => {
    await pintar(vista());
    boton('Descargar PNG')!.click();
    await servirDescargas(['VERTICAL'], 409);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    http.expectOne(`${BASE}/versiones/v1`).flush({
      ...V1,
      bloqueada: true,
      hallazgos: [
        {
          id: 'h9',
          tipo: 'FECHA_FUERA_DEL_EVENTO',
          campo: 'pie',
          fragmento: 'domingo 18',
          estado: 'ABIERTO',
        },
      ],
    });
    await asentar();
    expect(guardados).toEqual([]);
    expect(texto()).toContain('hallazgos abiertos');
    expect(texto()).toContain('Una fecha que no es del evento');
    expect(boton('Descargar PNG')?.disabled).toBe(true);
  });

  it('si las letras no cargan, no registra ni descarga y lo dice', async () => {
    exportar = async () => {
      throw new SinLetras('La tipografía del flyer no terminó de cargar: no se descarga.');
    };
    await pintar(vista());
    boton('Descargar PNG')!.click();
    await asentar();
    expect(guardados).toEqual([]);
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'La tipografía del flyer no terminó de cargar',
    );
  });

  it('con días que no caben no se puede descargar, y dice por qué', async () => {
    await pintar(vista({ diasNoCaben: true }));
    expect(boton('Descargar PNG')?.disabled).toBe(true);
    expect(texto()).toContain(
      'Los días anunciados no caben en el flyer: limítalos abajo para poder descargar.',
    );
  });

  it('avisa si los datos cambiaron desde la última descarga y si la campaña ya pasó', async () => {
    await pintar(vista({ datosCambiados: true, campanaPasada: true }));
    expect(texto()).toContain('Los datos de la campaña cambiaron desde la última descarga');
    expect(texto()).toContain('Todos los días que anuncia el flyer ya pasaron.');
  });

  it('con foto, la vista previa la lleva con su encuadre', async () => {
    await pintar(vista({ foto: { tipo: 'image/jpeg', foco: 'DERECHA', bytes: 1000 } }));
    http.expectOne(`${BASE}/foto`).flush(new Blob(['jpeg'], { type: 'image/jpeg' }));
    await asentar();
    await asentar();
    const imagen = el().querySelector('.lienzo svg image');
    expect(imagen?.getAttribute('href')).toMatch(/^data:image\/jpeg;base64,/);
    expect(imagen?.getAttribute('preserveAspectRatio')).toBe('xMaxYMid slice');
  });
});

describe('para la plantilla', () => {
  it('pasa los nombres del servidor a los de la plantilla, con las filas de datos', () => {
    const c = contenidoParaPlantilla(CONTENIDO, DATOS);
    expect(c.titular_acento).toBe('y lo tuyo espera');
    expect(c.nota_margen).toBe('Lo que nadie te pregunta');
    expect(c.pregunta).toBeNull();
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
