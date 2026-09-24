import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { EventoDetalle, MENSAJERIA_POR_DEFECTO } from '../../core/eventos/gestion-eventos';
import {
  Borrador,
  EventoEditor,
  infoDesdeTextos,
  puedeModificarDia,
  textosDesdeInfo,
  validarBorrador,
  diasParaCrear,
  errorDeDia,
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

describe('EventoEditor · días con inscritos', () => {
  let http: HttpTestingController;

  class Editor extends EventoEditor {
    public quitar(diaId: string): Promise<void> {
      const d = this.diasVisibles().find((x) => x.id === diaId)!;
      return this.quitarDia(d);
    }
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
    public cambiarHora(diaId: string, inicio: string): Promise<void> {
      this.empezarEdicionDia(this.diasVisibles().find((x) => x.id === diaId)!);
      this.editarCampoDia('inicio', inicio);
      return this.confirmarEdicionDia();
    }
    public get fechaBloqueada(): boolean {
      return this.soloHora();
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
    await new Promise((listo) => setTimeout(listo, 0));
    return editor;
  }

  it('no deja quitar un día con inscritos: ni siquiera se lo pide al servidor', async () => {
    const editor = await editorCargado();

    await editor.quitar('d1');

    http.expectNone((r) => r.method === 'DELETE');
    expect(editor.avisoActual?.malo).toBe(true);
    http.verify();
  });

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

  it('con inscritos la hora de inicio sí se cambia, con la misma fecha', async () => {
    const editor = TestBed.runInInjectionContext(() => new Editor());
    const futuro = { ...DETALLE.dias[0], fecha: '2099-09-26', inicio: '17:00' };
    http.expectOne('/api/admin/eventos/e1').flush({ ...DETALLE, dias: [futuro] });
    await new Promise((listo) => setTimeout(listo, 0));

    const cambio = editor.cambiarHora('d1', '16:30');
    expect(editor.fechaBloqueada).toBe(true);
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1/dias/d1' });
    expect(req.request.body).toEqual({ fecha: '2099-09-26', inicio: '16:30', fin: '23:59' });
    req.flush(DETALLE);
    await cambio;

    http.verify();
  });

  it('un día sin inscritos sí se quita', async () => {
    const editor = await editorCargado();

    const quitado = editor.quitar('d2');
    http.expectOne({ method: 'DELETE', url: '/api/admin/eventos/e1/dias/d2' })
      .flush({ ...DETALLE, dias: [DETALLE.dias[0]] });
    await quitado;

    http.verify();
  });

  it('la regla es la misma que aplica el backend', () => {
    expect(puedeModificarDia({ inscritos: 0 })).toBe(true);
    expect(puedeModificarDia({ inscritos: 1 })).toBe(false);
  });
});

describe('EventoEditor · reglas del borrador', () => {
  const base: Borrador = {
    nombre: 'Taller', slug: 'taller', descripcion: '', publicado: false, inscripcionWhatsapp: false,
    lugar: { sede: '', direccion: '', mapsUrl: '', lat: null, lng: null },
    mensajeria: { ...MENSAJERIA_POR_DEFECTO },
    comoLlegar: '',
    horario: '',
    dias: [{ fecha: '2026-10-01', inicio: '18:00', fin: '21:00' }],
  };

  it('un evento nuevo bien rellenado se puede guardar', () => {
    expect(validarBorrador(base, true)).toEqual([]);
  });

  it('un evento nuevo sin días no se guarda', () => {
    expect(validarBorrador({ ...base, dias: [] }, true)).toContain('Añade al menos un día.');
  });

  it('un día que termina antes de empezar no se guarda', () => {
    const errores = validarBorrador({ ...base, dias: [{ fecha: '2026-10-01', inicio: '21:00', fin: '18:00' }] }, true);
    expect(errores.join()).toContain('después del inicio');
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

describe('EventoEditor · días al crear', () => {
  const pendiente = { fecha: '2099-05-10', inicio: '19:00', fin: '21:00' };

  it('un día escrito sin pulsar «Añadir día» también cuenta', () => {
    expect(diasParaCrear([], pendiente)).toEqual([pendiente]);
  });

  it('no lo duplica si ya estaba añadido, ni cuenta una fila vacía', () => {
    expect(diasParaCrear([pendiente], pendiente)).toHaveLength(1);
    expect(diasParaCrear([], { ...pendiente, fecha: '' })).toEqual([]);
  });

  it('una fecha que ya pasó no se acepta', () => {
    expect(errorDeDia({ fecha: '2026-09-22', inicio: '19:00', fin: '21:00' }, '2026-09-23')).toBe('Esa fecha ya pasó.');
    expect(errorDeDia({ fecha: '2026-09-23', inicio: '19:00', fin: '21:00' }, '2026-09-23')).toBeNull();
  });
});
