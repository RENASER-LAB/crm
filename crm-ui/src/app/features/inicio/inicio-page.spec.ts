import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { DiaDetalle, EventoAdminResumen } from '../../core/eventos/gestion-eventos';
import {
  cuentaRegresiva,
  elegirProximo,
  horaEnLima,
  instanteLima,
  lineaDelDia,
  proximoDia,
  saludo,
} from './inicio-datos';
import { InicioPage, URL_PENDIENTES_INICIO } from './inicio-page';

const evento = (extra: Partial<EventoAdminResumen>): EventoAdminResumen => ({
  id: 'e1', slug: 'dirige', nombre: 'Dirige tu Vida', sede: 'Arequipa', publicado: true,
  primerDia: '2099-03-14', ultimoDia: '2099-03-14', dias: 1, registrados: 48, confirmados: 31,
  ...extra,
});

const dia = (fecha: string, inicio = '09:00', fin = '13:00'): DiaDetalle => ({ id: fecha, fecha, inicio, fin, inscritos: 0 });

describe('inicio: cuentas', () => {
  it('saluda según la hora de Lima', () => {
    expect(saludo(6)).toBe('Buenos días');
    expect(saludo(13)).toBe('Buenas tardes');
    expect(saludo(21)).toBe('Buenas noches');
    expect(saludo(2)).toBe('Buenas noches');
    // 14:30 UTC son las 09:30 en Lima.
    expect(horaEnLima(new Date('2026-09-24T14:30:00Z'))).toBe(9);
  });

  it('elige el próximo evento: el del selector si viene, si no el publicado más cercano', () => {
    const lista = [
      evento({ id: 'pasado', primerDia: '2026-01-01', ultimoDia: '2026-01-02' }),
      evento({ id: 'borrador', publicado: false, primerDia: '2026-10-01', ultimoDia: '2026-10-01' }),
      evento({ id: 'lejos', primerDia: '2026-12-01', ultimoDia: '2026-12-01' }),
      evento({ id: 'cerca', primerDia: '2026-10-05', ultimoDia: '2026-10-06' }),
      evento({ id: 'sin-fechas', primerDia: null, ultimoDia: null }),
    ];
    expect(elegirProximo(lista, '2026-09-24')?.id).toBe('cerca');
    expect(elegirProximo(lista, '2026-09-24', 'lejos')?.id).toBe('lejos');
    expect(elegirProximo(lista, '2026-09-24', 'pasado')?.id).toBe('cerca');
    // Un evento de varios días sigue siendo «próximo» mientras no termine.
    expect(elegirProximo(lista, '2026-10-06')?.id).toBe('cerca');
    expect(elegirProximo([lista[0]], '2026-09-24')).toBeNull();
  });

  it('toma el primer día que no ha terminado y cuenta hacia atrás en hora de Lima', () => {
    const ahora = new Date('2026-09-26T15:00:00Z'); // 10:00 en Lima
    const dias = [dia('2026-09-27'), dia('2026-09-26', '08:00', '09:30'), dia('2026-09-26', '11:00', '12:00')];
    expect(proximoDia(dias, ahora)?.inicio).toBe('11:00');

    const inicio = instanteLima('2026-09-26', '11:00');
    expect(inicio.toISOString()).toBe('2026-09-26T16:00:00.000Z');
    expect(cuentaRegresiva(inicio, instanteLima('2026-09-26', '12:00'), ahora)).toBe('Falta 1 h');
    expect(cuentaRegresiva(inicio, inicio, new Date('2026-09-26T15:48:00Z'))).toBe('Faltan 12 min');
    expect(cuentaRegresiva(inicio, instanteLima('2026-09-26', '12:00'), new Date('2026-09-26T16:10:00Z'))).toBe('En curso ahora');
    expect(cuentaRegresiva(instanteLima('2026-09-29', '09:00'), instanteLima('2026-09-29', '10:00'), ahora)).toBe('Faltan 2 días');
    expect(cuentaRegresiva(instanteLima('2026-09-27', '14:00'), instanteLima('2026-09-27', '15:00'), ahora)).toBe('Falta 1 día y 4 h');
  });

  it('la línea del día prioriza a quien espera respuesta', () => {
    expect(lineaDelDia(3, true)).toContain('Hay 3 conversaciones esperando');
    expect(lineaDelDia(1, false)).toContain('Hay 1 conversación esperando');
    expect(lineaDelDia(0, true)).toContain('Hoy hay evento');
    expect(lineaDelDia(null, false)).toContain('Todo en orden');
  });
});

describe('InicioPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.removeItem('crm.eventoId');
    localStorage.removeItem('crm.staffUsuario');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  const esperar = () => new Promise((r) => setTimeout(r));

  async function pintar(responder: {
    kpis?: 'ok' | 404;
    interesados?: 'ok' | 401;
    eventos?: 'ok' | 'vacio' | 500;
  }) {
    const f = TestBed.createComponent(InicioPage);
    f.detectChanges();
    await esperar();

    const listado = http.expectOne('/api/admin/eventos');
    if (responder.eventos === 500) listado.flush('x', { status: 500, statusText: 'Error' });
    else listado.flush(responder.eventos === 'vacio' ? [] : [evento({})]);

    http.expectOne(URL_PENDIENTES_INICIO).flush({
      items: [
        { id: 'c1', telefono: '+51******101', nombre: 'Rosa Díaz', evento: 'Dirige tu Vida', ultimoMensaje: '¿Hay estacionamiento?',
          ultimaActividad: '2026-09-24T15:00:00Z', atencion: 'PASADO_AL_EQUIPO' },
      ],
      total: 3,
    });

    const interesados = http.expectOne(
      (r) => r.url === '/api/admin/interesados' && r.params.get('temperatura') === 'CALIENTE' && r.params.get('soloSinConvertir') === 'true',
    );
    if (responder.interesados === 401) interesados.flush(null, { status: 401, statusText: 'Unauthorized' });
    else
      interesados.flush({
        items: [{ id: 'i1', telefono: '+51******202', nombre: 'Julio Quispe', eventoId: 'e1', evento: 'Dirige tu Vida',
          origen: 'INSCRIPCION_A_MEDIAS', temperatura: 'CALIENTE', primerContacto: '2026-09-24T14:00:00Z',
          ultimoContacto: '2026-09-24T14:10:00Z', convertidoEn: null, asistenteId: null, conversacionId: 'c9' }],
        total: 1,
        conteos: { CALIENTE: 1 },
      });

    const kpis = http.expectOne((r) => r.url === '/api/admin/kpis' && r.params.has('desde') && r.params.has('hasta'));
    if (responder.kpis === 404) kpis.flush(null, { status: 404, statusText: 'Not Found' });
    else
      kpis.flush({
        embudo: { conversacionesIniciadas: 57, interesados: 20, inscritos: 23, inscritosPorCanal: [], confirmados: 17, asistieron: 0 },
        bot: { fallbacks: 3, entrantesTexto: 40 },
      });

    await esperar();
    if (responder.eventos !== 500 && responder.eventos !== 'vacio') {
      http.expectOne('/api/admin/eventos/e1').flush({
        id: 'e1', slug: 'dirige', nombre: 'Dirige tu Vida', lugar: { sede: 'Hotel Libertador' },
        dias: [dia('2099-03-14', '09:00', '13:00')], enlaceRegistro: '/pase?evento=dirige',
      });
    }
    await esperar();
    await f.whenStable();
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('pinta saludo, próximo evento con atajos, lo pendiente y las cifras de la semana', async () => {
    const el = await pintar({});
    const texto = el.textContent ?? '';

    expect(el.querySelector('h1')?.textContent).toMatch(/^Buen(os días|as tardes|as noches)$/);
    expect(texto).toContain('Hay 3 conversaciones esperando respuesta');

    expect(texto).toContain('Dirige tu Vida');
    expect(texto).toContain('09:00 a 13:00');
    expect(texto).toContain('Hotel Libertador');
    expect(texto).toMatch(/Registrados\s*48/);
    expect(texto).toMatch(/Confirmados\s*31/);
    expect(texto).toMatch(/Faltan \d+ días/);
    expect(el.querySelector('a[href="/eventos/e1"]')?.textContent).toContain('Ver evento');
    expect(el.querySelector('a[href="/escaner"]')?.textContent).toContain('Abrir escáner');
    expect(texto).toContain('Copiar enlace de registro');

    expect(texto).toContain('Rosa Díaz');
    expect(texto).toContain('Pidió una persona');
    expect(el.querySelector('a[href="/conversaciones?id=c1"]')).not.toBeNull();
    expect(texto).toContain('Julio Quispe');
    expect(texto).toContain('Empezó a inscribirse');
    expect(el.querySelector('a[href="/conversaciones?id=c9"]')).not.toBeNull();

    expect(texto).toMatch(/57\s*Conversaciones nuevas/);
    expect(texto).toMatch(/23\s*Inscritos/);
    expect(texto).toMatch(/17\s*Confirmados/);
    expect(texto).toMatch(/92 %\s*Resuelto por el bot/);
  });

  it('si los KPIs y los interesados fallan, el resto de la pantalla se ve igual', async () => {
    const el = await pintar({ kpis: 404, interesados: 401 });
    const texto = el.textContent ?? '';

    expect(texto).toContain('Las cifras de la semana no están disponibles ahora.');
    expect(texto).toContain('No pudimos ver los interesados ahora.');
    expect(texto).toContain('Dirige tu Vida');
    expect(texto).toContain('Rosa Díaz');
    expect(texto).toContain('Lo que necesita tu atención');
  });

  it('sin eventos próximos invita a crear uno; si la lista falla ofrece reintentar', async () => {
    let el = await pintar({ eventos: 'vacio' });
    expect(el.textContent).toContain('No hay eventos próximos.');
    expect(el.querySelector('a[href="/eventos/nuevo"]')).not.toBeNull();

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    el = await pintar({ eventos: 500 });
    expect(el.textContent).toContain('No pudimos cargar tus eventos.');
    expect(el.textContent).toContain('Reintentar');
    expect(el.textContent).toContain('Rosa Díaz');
  });
});
