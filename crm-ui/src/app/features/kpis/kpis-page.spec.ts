import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { Kpis, rangoUltimos } from '../../core/kpis/kpis';
import { SettingsStore } from '../../core/settings/settings-store';
import { KpisPage, diasDeLaUrl } from './kpis-page';

const KPIS: Kpis = {
  rango: { desde: '2026-09-01', hasta: '2026-09-03', eventoId: 'ev1', zona: 'America/Lima' },
  embudo: {
    conversacionesIniciadas: 40,
    interesados: 10,
    inscritos: 8,
    inscritosPorCanal: [{ clave: 'LANDING', cantidad: 6 }, { clave: 'WHATSAPP', cantidad: 2 }],
    confirmados: 6,
    asistieron: 3,
  },
  bot: {
    mensajesEntrantes: 120,
    entrantesTexto: 50,
    entrantesBoton: 70,
    respuestasPorOrigen: [{ clave: 'AGENTE', cantidad: 30 }, { clave: 'AGENDA', cantidad: 12 }, { clave: 'MENU', cantidad: 9 }],
    respuestasDelBot: 39,
    fallbacks: 5,
    pidieronPersona: 4,
    primeraRespuestaMedianaSeg: 90,
    conversacionesConRespuesta: 35,
    topMenu: [{ id: 'bot:PROXIMOS_EVENTOS', titulo: 'Próximos eventos', veces: 18 }],
    topRespuestas: [{ id: 'r1', titulo: 'Precios y pagos', veces: 7 }],
    inscripcionesEmpezadas: 5,
    inscripcionesTerminadas: 2,
  },
  canal: {
    total: 20,
    porEstado: [{ clave: 'DELIVERED', cantidad: 15 }, { clave: 'RECHAZADO', cantidad: 5 }],
    topMotivosRechazo: [{ clave: 'VENTANA_CERRADA', cantidad: 5 }],
    plantillasConFallos: [{ plantilla: 'recordatorio_evento', etiqueta: 'Recordatorio', fallos: 3, total: 10 }],
  },
  serie: [
    { fecha: '2026-09-01', inscritos: 3, conversaciones: 10 },
    { fecha: '2026-09-02', inscritos: 5, conversaciones: 20 },
    { fecha: '2026-09-03', inscritos: 0, conversaciones: 10 },
  ],
};

describe('KpisPage', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<KpisPage>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    // El evento elegido tiene que estar en la lista: si no, la barra lo olvida y se vuelve a pedir.
    eventos = [{ id: 'ev1', nombre: 'Dirige tu vida' }];
    TestBed.inject(SettingsStore).eventoId.set('ev1');
  });

  const texto = () => (f.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
  /**
   * Deja correr los resource y contesta la lista de eventos de la barra cuando aparezca. Sin
   * whenStable: esperaría a esa petición, que sale cuando le toca y no en un momento fijo.
   */
  const listo = async () => {
    for (let i = 0; i < 5; i++) {
      await new Promise((r) => setTimeout(r, 0));
      http.match('/api/eventos').forEach((r) => r.flush(eventos));
      f.detectChanges();
    }
  };
  let eventos: { id: string; nombre: string }[] = [];

  it('pide los últimos 30 días del evento elegido y pinta embudo, bot, gráfico y canal', async () => {
    f = TestBed.createComponent(KpisPage);
    f.detectChanges();

    const { desde, hasta } = rangoUltimos(30);
    const req = http.expectOne((r) => r.url === '/api/admin/kpis');
    expect(req.request.params.get('eventoId')).toBe('ev1');
    expect(req.request.params.get('desde')).toBe(desde);
    expect(req.request.params.get('hasta')).toBe(hasta);
    req.flush(KPIS);
    await listo();

    const t = texto();
    expect(t).toContain('Ventas y bot · Dirige tu vida');
    // embudo con conversiones
    expect(t).toContain('25 % de las conversaciones nuevas');
    expect(t).toContain('20 % de los interesados se inscribió por el chat');
    expect(t).toContain('75 % de los inscritos');
    expect(t).toContain('50 % de los que confirmaron');
    expect(t).toContain('6 Página web');
    expect(t).toContain('2 Chat de WhatsApp');
    // bot
    expect(t).toContain('90 %'); // 5 fallbacks de 50 textos
    expect(t).toContain('1 min 30 s');
    expect(t).toContain('Próximos eventos');
    expect(t).toContain('Precios y pagos');
    expect(t).toContain('Mensajes programados');
    // canal
    expect(t).toContain('Frenado por nuestras reglas');
    expect(t).toContain('Pasaron más de 24 h desde que escribió');
    expect(t).toContain('3 de 10');
    // gráfico
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelectorAll('svg rect').length).toBe(3);
    expect(el.querySelector('svg')?.getAttribute('aria-label')).toBe('8 inscritos y 40 conversaciones nuevas en 3 días');
    http.verify();
  });

  it('cambiar a 7 días vuelve a pedir con el rango nuevo', async () => {
    f = TestBed.createComponent(KpisPage);
    f.detectChanges();
    http.expectOne((r) => r.url === '/api/admin/kpis').flush(KPIS);
    await listo();

    const siete = [...(f.nativeElement as HTMLElement).querySelectorAll('button')].find((b) => b.textContent?.trim() === '7 días')!;
    siete.click();
    f.detectChanges();

    const req = http.expectOne((r) => r.url === '/api/admin/kpis');
    expect(req.request.params.get('desde')).toBe(rangoUltimos(7).desde);
    req.flush(KPIS);
    await listo();
    expect(siete.classList.contains('activo')).toBe(true);
  });

  it('con flujos, enseña por dónde entra la gente y cuántos llegan a Inscribirme', async () => {
    f = TestBed.createComponent(KpisPage);
    f.detectChanges();
    http.expectOne((r) => r.url === '/api/admin/kpis').flush({
      ...KPIS,
      flujos: {
        porFlujo: [{ respuestaId: 'r1', titulo: '💰 Precio y pago', personas: 8, inscribirme: 2 }],
        iaRespondio: 5, iaNoSupo: 1, flujosOfrecidos: 3,
      },
    });
    await listo();

    const t = texto();
    expect(t).toContain('Flujos del bot');
    expect(t).toContain('💰 Precio y pago82 (25 %)');
    expect(t).toContain('5Respondió la IA1 veces no supo');
    expect(t).toContain('3Flujos ofrecidos');
  });

  it('un backend sin flujos no enseña el bloque', async () => {
    f = TestBed.createComponent(KpisPage);
    f.detectChanges();
    http.expectOne((r) => r.url === '/api/admin/kpis').flush(KPIS);
    await listo();
    expect(texto()).not.toContain('Flujos del bot');
  });

  it('si el servidor falla lo dice con palabras de la consola', async () => {
    f = TestBed.createComponent(KpisPage);
    f.detectChanges();
    http.expectOne((r) => r.url === '/api/admin/kpis').flush('x', { status: 500, statusText: 'Error' });
    await listo();
    expect(texto()).toContain('No se pudieron cargar los KPIs.');
  });

  it('?dias=7 (la tarjeta de Inicio) abre con los últimos 7 días elegidos', async () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ dias: '7' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(SettingsStore).eventoId.set('ev1');
    f = TestBed.createComponent(KpisPage);
    f.detectChanges();
    const req = http.expectOne((r) => r.url === '/api/admin/kpis');
    expect(req.request.params.get('desde')).toBe(rangoUltimos(7).desde);
    req.flush(null, { status: 503, statusText: 'x' });
    await listo();
    const activo = (f.nativeElement as HTMLElement).querySelector('.rapidos .activo');
    expect(activo?.textContent?.trim()).toBe('7 días');
  });
});

describe('diasDeLaUrl', () => {
  it('solo acepta los rangos de los botones; lo demás deja 30', () => {
    expect(diasDeLaUrl('7')).toBe(7);
    expect(diasDeLaUrl('90')).toBe(90);
    expect(diasDeLaUrl('5')).toBe(30);
    expect(diasDeLaUrl('abc')).toBe(30);
    expect(diasDeLaUrl(null)).toBe(30);
  });
});
