import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { EventoDetalle, MENSAJERIA_POR_DEFECTO, Plantillas } from '../../core/eventos/gestion-eventos';
import { PlantillaWa } from '../../core/plantillas/plantillas-api';
import {
  Borrador,
  EventoEditor,
  plantillasSiCambiaron,
  infoDesdeTextos,
  textoCierre,
  textosDesdeInfo,
  validarBorrador,
} from './evento-editor';

const DETALLE: EventoDetalle = {
  id: 'e1',
  slug: 'dirige-18',
  nombre: 'Dirige tu Vida',
  descripcion: null,
  publicado: true,
  lugar: { sede: 'Arequipa', direccion: null, mapsUrl: null, lat: null, lng: null },
  dias: [
    { id: 'd1', fecha: '2026-09-18', inicio: '18:00', fin: '23:59', inscritos: 3 },
    { id: 'd2', fecha: '2026-09-19', inicio: '18:00', fin: '23:59', inscritos: 0 },
  ],
  mensajeria: { ...MENSAJERIA_POR_DEFECTO, origen: 'VAULT' },
  info: [],
  plantillas: {
    confirmacion: 'confirmacion_registro', recordatorio: 'recordatorio_evento',
    ubicacion: 'ubicacion_evento', qr: 'entrada_evento', encuesta: 'encuesta_post_evento',
  },
  enlaceRegistro: '/pase?evento=dirige-18',
  inscripcionWhatsapp: false,
};

const CATALOGO: PlantillaWa[] = [
  {
    nombre: 'recordatorio_corto', idioma: 'es', categoria: 'UTILIDAD', estado: 'APROBADA', motivoRechazo: null,
    cuerpo: 'Hola {{1}}, {{2}} empieza en {{3}}. Nos vemos en {{4}}, gracias.', variables: 4, botones: [],
    actualizadoEn: '2026-10-01T10:00:00Z', origen: 'CRM',
  },
];

describe('EventoEditor · un evento que ya existe', () => {
  let http: HttpTestingController;

  class Editor extends EventoEditor {
    public get avisoActual() {
      return this.aviso();
    }
    public escribirDireccion(texto: string): void {
      this.cambiarLugar('direccion', texto);
    }
    public get pendiente(): boolean {
      return this.hayCambios();
    }
    public pulsarGuardar(): Promise<void> {
      return this.guardar();
    }
    public elegir(p: Plantillas): void {
      this.cambiarPlantillas(p);
    }
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'e1' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function editorCargado(): Promise<Editor> {
    const editor = TestBed.runInInjectionContext(() => new Editor());
    http.expectOne('/api/admin/eventos/e1').flush(DETALLE);
    http.expectOne('/api/admin/plantillas').flush(CATALOGO);
    await new Promise((listo) => setTimeout(listo, 0));
    return editor;
  }

  /** El caso de producción: un evento de antes, sin dirección, con la secuencia por defecto. */
  it('escribir la dirección y pulsar Guardar la manda al servidor y deja el botón sin cambios', async () => {
    const editor = await editorCargado();
    expect(editor.pendiente).toBe(false); // recién cargado: Guardar desactivado

    editor.escribirDireccion('Av. Ejército 101, 2.º piso');
    expect(editor.pendiente).toBe(true); // ahora Guardar se activa

    const guardado = editor.pulsarGuardar();
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1' });
    expect(req.request.body.lugar.direccion).toBe('Av. Ejército 101, 2.º piso');
    expect(req.request.body.lugar.sede).toBe('Arequipa');
    expect(req.request.body.inscripcionWhatsapp).toBe(false); // opcional: nace apagada y se respeta
    req.flush({ ...DETALLE, lugar: { ...DETALLE.lugar, direccion: 'Av. Ejército 101, 2.º piso' } });
    await guardado;

    expect(editor.avisoActual?.malo).toBe(false);
    expect(editor.avisoActual?.texto).toContain('guardados');
    expect(editor.pendiente).toBe(false);
    http.verify();
  });

  it('el PUT no lleva plantillas si no cambiaron; si se elige otra, va con todas', async () => {
    const editor = await editorCargado();
    editor.escribirDireccion('Calle Mercaderes 200');
    let guardado = editor.pulsarGuardar();
    let req = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1' });
    expect(req.request.body.plantillas).toBeUndefined();
    req.flush(DETALLE);
    await guardado;

    editor.elegir({ ...DETALLE.plantillas, recordatorio: 'recordatorio_corto' });
    expect(editor.pendiente).toBe(true);
    guardado = editor.pulsarGuardar();
    req = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1' });
    expect(req.request.body.plantillas).toEqual({ ...DETALLE.plantillas, recordatorio: 'recordatorio_corto' });
    req.flush({ ...DETALLE, plantillas: { ...DETALLE.plantillas, recordatorio: 'recordatorio_corto' } });
    await guardado;
    expect(editor.pendiente).toBe(false);
    http.verify();
  });

  it('guardar no toca los días que ya tiene el evento: el PUT no los lleva', async () => {
    const editor = await editorCargado();
    editor.escribirDireccion('Calle Mercaderes 200');
    const guardado = editor.pulsarGuardar();
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1' });
    expect(req.request.body.dias).toBeUndefined();
    req.flush(DETALLE);
    await guardado;
    http.verify();
  });

  it('muestra los días que ya tiene, con un enlace a Campañas para cambiarlos', async () => {
    const f = TestBed.createComponent(EventoEditor);
    f.detectChanges();
    http.expectOne('/api/admin/eventos/e1').flush(DETALLE);
    await new Promise((listo) => setTimeout(listo, 0));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Las fechas, horarios y sedes se definen en cada campaña');
    expect(el.querySelectorAll('.dias-resumen li')).toHaveLength(2);
    expect(el.querySelector('.fechas-campanas a')?.getAttribute('href')).toBe('/eventos/e1/campanas');
    expect(el.querySelector('input[type=date]')).toBeNull();
  });

  it('lo de siempre se ve en llano con «Cambiar», sin opciones avanzadas ni términos técnicos', async () => {
    const f = TestBed.createComponent(EventoEditor);
    f.detectChanges();
    http.expectOne('/api/admin/eventos/e1').flush({ ...DETALLE, quienDirige: 'Ana Torres', quienDirigeRol: null });
    await new Promise((listo) => setTimeout(listo, 0));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const texto = el.textContent ?? '';
    expect(el.querySelector('details')).toBeNull();
    expect(texto).toContain('8 mensajes por persona');
    expect(texto).toContain('hasta 3 h después de empezar');
    expect(texto).toContain('los de siempre');
    expect(texto).not.toMatch(/identificador|slug|latitud/i);
    expect(el.querySelector<HTMLInputElement>('input[placeholder="Ej.: Ana Torres"]')!.value).toBe('Ana Torres');
    // El flujo de mensajes se abre con «Cambiar».
    expect(el.querySelector('app-flujo-mensajes')).toBeNull();
    [...el.querySelectorAll<HTMLButtonElement>('button.cambiar')].at(-1)!.click();
    f.detectChanges();
    expect(el.querySelector('app-flujo-mensajes')).not.toBeNull();
  });

  it('guardar manda quién dirige y su rol', async () => {
    const editor = await editorCargado();
    editor.escribirDireccion('Calle Mercaderes 200');
    const guardado = editor.pulsarGuardar();
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1' });
    expect(req.request.body.quienDirige).toBe('');
    expect(req.request.body.quienDirigeRol).toBe('');
    req.flush(DETALLE);
    await guardado;
    http.verify();
  });
});

describe('EventoEditor · cierre del registro en llano', () => {
  it('dice antes, al empezar o después', () => {
    expect(textoCierre(30)).toBe('30 min antes de empezar');
    expect(textoCierre(0)).toBe('al empezar');
    expect(textoCierre(-180)).toBe('hasta 3 h después de empezar');
  });
});

describe('EventoEditor · reglas del borrador', () => {
  const base: Borrador = {
    nombre: 'Taller', slug: 'taller', descripcion: '', publicado: false, inscripcionWhatsapp: false,
    lugar: { sede: '', direccion: '', mapsUrl: '', lat: null, lng: null },
    mensajeria: { ...MENSAJERIA_POR_DEFECTO },
    plantillas: { ...DETALLE.plantillas },
    comoLlegar: '',
    horario: '',
  };

  it('un evento nuevo solo necesita su nombre (y el identificador que sale de él)', () => {
    expect(validarBorrador(base, true)).toEqual([]);
  });

  it('latitud sin longitud no vale', () => {
    expect(validarBorrador({ ...base, lugar: { ...base.lugar, lat: -16.4, lng: null } }, true).join())
      .toContain('Latitud y longitud');
  });

  it('un nombre vacío no se guarda', () => {
    expect(validarBorrador({ ...base, nombre: '  ' }, true)).toContain('El evento necesita un nombre.');
  });
});

describe('EventoEditor · lo que el bot sabe', () => {
  it('cada texto no vacío es una entrada de info con su tipo', () => {
    expect(infoDesdeTextos('  Puerta lateral. ', 'Abren 17:30.')).toEqual([
      { tipo: 'UBICACION', texto: 'Puerta lateral.' },
      { tipo: 'HORARIO', texto: 'Abren 17:30.' },
    ]);
    expect(infoDesdeTextos('', '   ')).toEqual([]);
  });

  it('varias entradas del mismo tipo se juntan, una por línea', () => {
    expect(textosDesdeInfo([
      { tipo: 'UBICACION', texto: 'Por el lobby.' },
      { tipo: 'HORARIO', texto: 'Abren 17:30.' },
      { tipo: 'UBICACION', texto: 'Segundo piso.' },
    ])).toEqual({ comoLlegar: 'Por el lobby.\nSegundo piso.', horario: 'Abren 17:30.' });
  });
});

describe('EventoEditor · crear', () => {
  it('con solo el nombre crea el evento, sin días ni lugar', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'nuevo' }) } } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    class Nuevo extends EventoEditor {
      public escribir(nombre: string): void {
        this.nombrar(nombre);
      }
      public pulsarGuardar(): Promise<void> {
        return this.guardar();
      }
    }
    const editor = TestBed.runInInjectionContext(() => new Nuevo());
    http.expectOne('/api/admin/plantillas').flush([]);
    editor.escribir('Dirige tu Vida');
    const guardado = editor.pulsarGuardar();

    const req = http.expectOne({ method: 'POST', url: '/api/admin/eventos' });
    expect(req.request.body.nombre).toBe('Dirige tu Vida');
    expect(req.request.body.slug).toBe('dirige-tu-vida');
    expect(req.request.body.dias).toEqual([]);
    expect(req.request.body.lugar).toEqual({ sede: null, direccion: null, mapsUrl: null, lat: null, lng: null });
    req.flush({ ...DETALLE, id: 'e2', dias: [] });
    await guardado;
    http.verify();
  });
});

describe('EventoEditor · números que lo atienden (spec 025)', () => {
  const CON_NUMEROS: EventoDetalle = {
    ...DETALLE,
    numeros: [
      { cuentaId: 'k1', nombre: 'Kelin Merma', numeroVisible: '51969485100' },
      { cuentaId: 'r1', nombre: 'Renaser', numeroVisible: '51900000001' },
    ],
  };
  class Editor extends EventoEditor {
    public get numerosActuales() {
      return this.borrador().numeros;
    }
    public marcar(ids: string[]): void {
      this.cambiarNumeros(ids);
    }
    public get pendiente(): boolean {
      return this.hayCambios();
    }
    public pulsarGuardar(): Promise<void> {
      return this.guardar();
    }
    public hay(n: number): void {
      this.hayNumeros.set(n);
    }
    public get erroresActuales() {
      return this.errores();
    }
  }
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'e1' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  async function cargado(): Promise<Editor> {
    const editor = TestBed.runInInjectionContext(() => new Editor());
    http.expectOne('/api/admin/eventos/e1').flush(CON_NUMEROS);
    http.expectOne('/api/admin/plantillas').flush([]);
    await new Promise((listo) => setTimeout(listo, 0));
    return editor;
  }

  it('muestra los números que ya tiene el evento, en orden, y Guardar sigue apagado', async () => {
    const editor = await cargado();
    expect(editor.numerosActuales).toEqual(['k1', 'r1']);
    expect(editor.pendiente).toBe(false);
  });

  it('sin tocar los números el PUT no los manda (ausente = sin cambios); si se cambian, van en orden', async () => {
    const editor = await cargado();
    editor.marcar(['k1', 'r1']);
    expect(editor.pendiente).toBe(false);
    editor.marcar(['r1']);
    expect(editor.pendiente).toBe(true);
    const p = editor.pulsarGuardar();
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1' });
    expect(req.request.body.numeros).toEqual(['r1']);
    req.flush({ ...CON_NUMEROS, numeros: [CON_NUMEROS.numeros![1]] });
    await p;
    expect(editor.pendiente).toBe(false);
  });

  it('con números para elegir, dejar el evento sin ninguno no se guarda', async () => {
    const editor = await cargado();
    editor.hay(2);
    editor.marcar([]);
    await editor.pulsarGuardar();
    http.expectNone({ method: 'PUT', url: '/api/admin/eventos/e1' });
    expect(editor.erroresActuales).toEqual(['Elige al menos un número de WhatsApp que atienda el evento.']);
    expect(validarBorrador({ ...({} as Borrador), nombre: 'x', slug: '', lugar: { sede: '', direccion: '', mapsUrl: '', lat: null, lng: null },
      mensajeria: MENSAJERIA_POR_DEFECTO, numeros: [] } as Borrador, false, true)).toContain('Elige al menos un número de WhatsApp que atienda el evento.');
  });

  it('si la lista no cargó (bot caído) o el CRM aún no manda numeros, se guarda lo demás sin tocarlos', async () => {
    const editor = TestBed.runInInjectionContext(() => new Editor());
    http.expectOne('/api/admin/eventos/e1').flush(DETALLE); // sin `numeros`
    http.expectOne('/api/admin/plantillas').flush([]);
    await new Promise((listo) => setTimeout(listo, 0));
    expect(editor.numerosActuales).toEqual([]);
    const p = editor.pulsarGuardar();
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1' });
    expect('numeros' in req.request.body).toBe(false);
    req.flush(DETALLE);
    await p;
  });
});

describe('EventoEditor · plantillas', () => {
  it('solo viajan si alguna cambió', () => {
    const p = DETALLE.plantillas;
    expect(plantillasSiCambiaron({ ...p }, p)).toBeUndefined();
    expect(plantillasSiCambiaron({ ...p, qr: 'entrada_v2' }, p)).toEqual({ ...p, qr: 'entrada_v2' });
  });
});
