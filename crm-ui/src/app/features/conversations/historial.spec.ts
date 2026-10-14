import { TestBed } from '@angular/core/testing';
import { convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { HistorialConversaciones, etiquetaAtencion, urlLista } from './historial';

/**
 * Lo que la vista decide por su cuenta sobre un mensaje.
 *
 * La traducción de estados ya NO vive aquí: se hace en el backend, en un único sitio. Antes
 * había un mapa local que hablaba de `ENCOLADO`, `ENTREGADO` y `LEIDO`, palabras que el backend
 * nunca escribió —los estados reales son los del webhook de Meta— así que ninguna coincidía y
 * todas caían al `toLowerCase()` de respaldo. Estas pruebas cubren lo que queda: distinguir un
 * envío que no salió y leer los parámetros guardados.
 */
describe('Historial · lo que decide la vista', () => {
  class Vista extends HistorialConversaciones {
    public esFallido(m: unknown): boolean {
      return this.fallido(m as never);
    }

    public verParametros(params: string): string {
      return this.parametros(params);
    }
  }

  const vista = () => Object.create(Vista.prototype) as Vista;

  const mensaje = (direccion: string, estado: string | null) => ({ direccion, estado });

  describe('un envío que no salió se marca como tal', () => {
    it.each(['FAILED', 'RECHAZADO', 'SUPRIMIDO'])('%s es fallido', (estado) => {
      expect(vista().esFallido(mensaje('SALIENTE', estado))).toBe(true);
    });

    it.each(['ACEPTADO', 'SENT', 'DELIVERED', 'READ', 'DIFERIDO', null])(
      '%s no lo es',
      (estado) => {
        expect(vista().esFallido(mensaje('SALIENTE', estado))).toBe(false);
      },
    );

    it('un entrante nunca es un envío fallido, diga lo que diga su estado', () => {
      expect(vista().esFallido(mensaje('ENTRANTE', 'FAILED'))).toBe(false);
    });
  });

  describe('parámetros de la plantilla', () => {
    it('une los valores con los que se mandó', () => {
      expect(vista().verParametros('["Ana Quispe","Dirige tu Vida"]')).toBe(
        'Ana Quispe · Dirige tu Vida',
      );
    });

    it('si no es JSON se enseña crudo, sin romper la conversación', () => {
      expect(vista().verParametros('no es json')).toBe('no es json');
    });

    it('un JSON que no es una lista tampoco se inventa un formato', () => {
      expect(vista().verParametros('{"a":1}')).toBe('{"a":1}');
    });
  });
});

describe('Historial · las que necesitaban a una persona', () => {
  it('el filtro va a la API junto a la búsqueda', () => {
    expect(urlLista('', false)).toBe('/api/conversaciones');
    expect(urlLista('', true)).toBe('/api/conversaciones?pendientes=true');
    expect(urlLista(' ana ', true)).toBe('/api/conversaciones?q=ana&pendientes=true');
  });

  it('cada caso tiene su etiqueta, y sin caso no hay etiqueta', () => {
    expect(etiquetaAtencion('RESPONDER')).toBe('Responder');
    expect(etiquetaAtencion('PASADO_AL_EQUIPO')).toBe('Pasado al equipo');
    expect(etiquetaAtencion(null)).toBeNull();
    expect(etiquetaAtencion(undefined)).toBeNull(); // un backend viejo no manda el campo
  });
});

describe('Historial · filtrar directamente por chat', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('la URL trae la vista y el evento, van a la API y los chips enseñan cuántas hay', async () => {
    const pedidas: string[] = [];
    vi.stubGlobal('fetch', vi.fn((url: string) => {
      pedidas.push(url);
      const cuerpo = url === '/api/admin/eventos'
        ? [{ id: 'e1', nombre: 'Dirige tu Vida' }]
        : url === '/api/admin/contactos/etiquetas'
          ? [{ etiqueta: 'vip', personas: 2 }]
          : {
              items: [{
                id: 'c1', telefono: '+51******333', nombre: 'Rosa', asistenteId: null, evento: null,
                ultimoMensaje: 'hola', ultimoMensajeDireccion: 'ENTRANTE', ultimaActividad: '2026-09-24T15:00:00Z',
                sinLeer: 1, ventanaAbierta: true, atencion: 'RESPONDER', ultimoRespondio: 'PERSONA',
                temperatura: 'CALIENTE', etiquetas: ['vip'], contactoId: 'k1',
              }],
              total: 1,
              conteos: { todas: 7, 'atencion.CUALQUIERA': 3, 'atencion.RESPONDER': 2, 'atencion.PASADO_AL_EQUIPO': 1, sinLeer: 2 },
            };
      return Promise.resolve(new Response(JSON.stringify(cuerpo), { status: 200 }));
    }));
    TestBed.configureTestingModule({ providers: [provideRouter([])] });

    const f = TestBed.createComponent(HistorialConversaciones);
    f.componentRef.setInput('consulta', convertToParamMap({ vista: 'pendientes', evento: 'e1' }));
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;

    expect(pedidas).toContain('/api/conversaciones?atencion=CUALQUIERA&eventoId=e1');
    const vistas = [...el.querySelectorAll('.vistas .chip')].map((c) => c.textContent?.replace(/\s+/g, ' ').trim());
    expect(vistas).toEqual(['Todas 7', 'Por atender 3', 'Responder 2', 'Pasado al equipo 1', 'Sin leer 2']);
    expect(el.querySelector('.vistas .chip.activo')?.textContent).toContain('Por atender');
    // El evento puesto se ve como chip que se puede quitar, con su nombre.
    expect(el.querySelector('.chip.puesto')?.textContent).toContain('Dirige tu Vida');
    expect(el.textContent).toContain('#vip'.slice(1));

    // Tocar «Sin leer» cambia la vista y vuelve a pedir la lista con el evento puesto.
    [...el.querySelectorAll<HTMLButtonElement>('.vistas .chip')].find((c) => c.textContent?.includes('Sin leer'))?.click();
    f.detectChanges();
    await f.whenStable();
    expect(pedidas).toContain('/api/conversaciones?sinLeer=true&eventoId=e1');
    f.destroy();
  });
});

describe('Historial · abrir una desde otra pantalla', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('?id= abre ese hilo al entrar (así llega desde Interesados)', async () => {
    const pedidas: string[] = [];
    vi.stubGlobal('fetch', vi.fn((url: string) => {
      pedidas.push(url);
      const cuerpo = url === '/api/conversaciones/c1'
        ? { id: 'c1', telefono: '+51******333', telefonoEnmascarado: '+51******333', nombre: 'Rosa',
            evento: null, estadoAsistente: null, ventanaAbierta: true, ventanaExpiraEn: null, mensajes: [] }
        : { items: [], total: 0 };
      return Promise.resolve(new Response(JSON.stringify(cuerpo), { status: 200 }));
    }));
    TestBed.configureTestingModule({ providers: [provideRouter([])] });

    const f = TestBed.createComponent(HistorialConversaciones);
    f.componentRef.setInput('consulta', convertToParamMap({ pestana: 'historial', id: 'c1' }));
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();

    expect(pedidas).toContain('/api/conversaciones/c1');
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Rosa');
    f.destroy();
  });
});

describe('Historial · de solo lectura (FR-008)', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('dice que es el bot antiguo y no tiene caja de respuesta', async () => {
    vi.stubGlobal('fetch', vi.fn((url: string) => {
      const cuerpo = url === '/api/conversaciones/c1'
        ? { id: 'c1', telefono: '+51******333', telefonoEnmascarado: '+51******333', nombre: 'Rosa', evento: null,
            estadoAsistente: null, ventanaAbierta: true, ventanaExpiraEn: null,
            mensajes: [{ id: 'm1', direccion: 'ENTRANTE', tipo: 'text', texto: 'hola', plantilla: null, botonId: null,
              flowId: null, flowDatos: null, estado: null, etiqueta: null, estadoLegible: null, motivo: null, params: null,
              creadoEn: '2026-09-24T15:00:00Z' }] }
        : { items: [], total: 0 };
      return Promise.resolve(new Response(JSON.stringify(cuerpo), { status: 200 }));
    }));
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const f = TestBed.createComponent(HistorialConversaciones);
    f.componentRef.setInput('consulta', convertToParamMap({ id: 'c1' }));
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();

    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('.solo-lectura')?.textContent).toContain('solo lectura');
    expect(el.textContent).toContain('hola');
    expect(el.querySelector('textarea')).toBeNull();
    expect(el.querySelector('app-responder')).toBeNull();
    expect(el.textContent).not.toContain('Abrir bandeja de atención');
    f.destroy();
  });
});
