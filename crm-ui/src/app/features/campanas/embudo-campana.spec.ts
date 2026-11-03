import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { EtapaContada, MetaCampana, RecorridoCampana } from '../../core/campanas/campanas-api';
import { EmbudoCampanaVista, filasDelRecorrido } from './embudo-campana';

const etapa = (orden: number, nombre: string, personas: number): EtapaContada =>
  ({ evento: `Etapa_X_${orden}`, nombre, orden, disparador: 'entro', personas });

const EMBUDO = { total: { registros: 30, pidioEntrada: 20, confirmados: 15, asistieron: 10 }, porVariante: [], bot: { entradas: 0, inscritosPorChat: 0 } };
const A = [etapa(1, 'Entró', 100), etapa(2, 'Vio precios', 80), etapa(3, 'Empezó formulario', 20), etapa(4, 'Se registró', 15)];
const RECORRIDO: RecorridoCampana = {
  visitas: 140, etapas: [etapa(1, 'Entró', 140), etapa(2, 'Vio precios', 100), etapa(3, 'Empezó formulario', 30)],
  porVariante: [
    { varianteId: 'va', nombre: 'Verde', versionAprobada: 2, visitas: 100, etapas: A, porVersion: [
      { version: 1, visitas: 60, etapas: [etapa(1, 'Entró', 60), etapa(2, 'Vio precios', 30)] },
      { version: 2, visitas: 40, etapas: [etapa(1, 'Entró', 40), etapa(2, 'Vio precios', 38)] },
    ] },
    { varianteId: 'vb', nombre: 'Azul', versionAprobada: 1, visitas: 40, etapas: [etapa(1, 'Entró', 40)], porVersion: [] },
  ],
};

describe('filasDelRecorrido', () => {
  it('cuenta lo que es de las visitas, lo que se pierde desde la anterior y marca dónde se pierde más', () => {
    const f = filasDelRecorrido(A, 100);
    expect(f.map(x => x.deLasVisitas)).toEqual(['100 %', '80 %', '20 %', '15 %']);
    expect(f.map(x => x.caida)).toEqual(['', '−20 %', '−75 %', '−25 %']);
    expect(f.map(x => x.mayorCaida)).toEqual([false, false, true, false]);
  });

  it('sin caídas (o de menos del 10 %) no marca nada, y una etapa con más gente que la anterior no es caída', () => {
    expect(filasDelRecorrido([etapa(1, 'Entró', 50), etapa(2, 'Vio', 48)], 50).some(x => x.mayorCaida)).toBe(false);
    expect(filasDelRecorrido([etapa(1, 'Vio', 10), etapa(2, 'Bajó', 30)], 30)[1].caida).toBe('');
  });

  it('QA F-04: una etapa del total que solo midió Meta no es una caída ni la base de la siguiente', () => {
    const f = filasDelRecorrido([etapa(1, 'Entró', 4), { ...etapa(2, 'Vio precios', 0), meta: 2, sinVisitas: true },
      etapa(3, 'Bajó a la mitad', 2)], 4);
    expect(f.map(x => x.caida)).toEqual(['', '', '−50 %']);
    expect(f.map(x => x.mayorCaida)).toEqual([false, false, true]);
    expect(f[1].deLasVisitas).toBe('');
    // Dentro de una landing, un 0 después de 4 sigue siendo una caída.
    expect(filasDelRecorrido([etapa(1, 'Entró', 4), etapa(2, 'Vio precios', 0)], 4)[1].caida).toBe('−100 %');
  });

  it('QA F-03: sin visitas en el CRM, las barras de Meta se miden con lo que registró Meta', () => {
    const f = filasDelRecorrido([{ ...etapa(1, 'Entró', 0), meta: 4 }, { ...etapa(2, 'Bajó', 0), meta: 2 }], 0);
    expect(f.map(x => x.anchoMeta)).toEqual([100, 50]);
    expect(f.map(x => x.ancho)).toEqual([0, 0]);
    expect(f.map(x => x.caida)).toEqual(['', '']);
    expect(f.map(x => x.deLasVisitas)).toEqual(['', '']);
  });

  describe('matriz del total de la campaña (QA F-05 y F-06)', () => {
    const fila = (orden: number, nombre: string, personas: number, extra: Partial<EtapaContada> = {}): EtapaContada =>
      ({ ...etapa(orden, nombre, personas), ...extra });

    it('F-05: etapas distintas en dos landings, sin caídas entre filas de otras landings', () => {
      // Landing 1: Entró 10 → Bajó 5; landing 2: Entró 2 → Vio precios 2 → Bajó 2.
      const f = filasDelRecorrido([fila(1, 'Entró', 12, { eventos: ['Etapa_C_Entro', 'Etapa_D_Entro'] }),
        fila(2, 'Vio precios', 2, { sinCaida: true }), fila(3, 'Bajó a la mitad', 7, { sinCaida: true })], 12);
      expect(f.map(x => x.nombre)).toEqual(['Entró', 'Vio precios', 'Bajó a la mitad']);
      expect(f.map(x => x.caida)).toEqual(['', '', '']);
      expect(f.map(x => x.mayorCaida)).toEqual([false, false, false]);
      expect(f.map(x => x.deLasVisitas)).toEqual(['100 %', '17 %', '58 %']);
    });

    it('F-06: una landing sin Pixel y otra con Pixel: Meta se compara con las visitas de la que tiene Pixel', () => {
      const [entro] = filasDelRecorrido([fila(1, 'Entró', 12, { meta: 2, personasComparables: 2 })], 12);
      expect(entro.recibio).toBe('Meta recibió 100 %');
      expect(entro.personas).toBe(12);
      const [mezcla] = filasDelRecorrido([fila(1, 'Entró', 4, { meta: 6, personasComparables: 0 })], 4);
      expect(mezcla.recibio).toBe('Meta recibió 6');
      const [ninguna] = filasDelRecorrido([fila(1, 'Entró', 10)], 10);
      expect(ninguna.recibio).toBe('Meta no la informó');
    });

    it('una landing de prueba o anterior a la spec junto a una real: Meta con la real; las caídas, con las dos', () => {
      const f = filasDelRecorrido([fila(1, 'Entró', 8, { meta: 3, personasComparables: 3 }),
        fila(2, 'Bajó a la mitad', 4, { meta: 1, personasComparables: 1 })], 8);
      expect(f.map(x => x.recibio)).toEqual(['Meta recibió 100 %', 'Meta recibió 100 %']);
      expect(f.map(x => x.caida)).toEqual(['', '−50 %']);
      expect(f.map(x => x.mayorCaida)).toEqual([false, true]);
    });

    it('la misma visita en dos landings: visitas distintas en el CRM y en la base de Meta', () => {
      const f = filasDelRecorrido([fila(1, 'Entró', 5, { meta: 4, personasComparables: 4 }),
        fila(2, 'Bajó', 3, { meta: 1, personasComparables: 2 })], 5);
      expect(f.map(x => x.recibio)).toEqual(['Meta recibió 100 %', 'Meta recibió 50 %']);
      expect(f.map(x => x.caida)).toEqual(['', '−40 %']);
    });

    it('órdenes contradictorios: esas filas y la siguiente no muestran caída; después vuelve a compararse', () => {
      const f = filasDelRecorrido([fila(1, 'Entró', 20), fila(2, 'Vio precios', 12, { sinCaida: true }),
        fila(3, 'Bajó a la mitad', 12, { sinCaida: true }), fila(4, 'Tocó WhatsApp', 3, { sinCaida: true }),
        fila(5, 'Se registró', 2)], 20);
      expect(f.map(x => x.caida)).toEqual(['', '', '', '', '−33 %']);
      expect(f.map(x => x.mayorCaida)).toEqual([false, false, false, false, true]);
    });

    it('una landing sin datos no suma filas; una solo de Meta no corta la caída de la que tiene visitas', () => {
      const f = filasDelRecorrido([fila(1, 'Entró', 4, { meta: 3, personasComparables: 0 }),
        fila(2, 'Vio precios', 0, { meta: 2, personasComparables: 0, sinVisitas: true }),
        fila(3, 'Bajó a la mitad', 2, { meta: 1, personasComparables: 0 })], 4);
      expect(f.map(x => x.caida)).toEqual(['', '', '−50 %']);
      expect(f.map(x => x.mayorCaida)).toEqual([false, false, true]);
      expect(f.map(x => x.recibio)).toEqual(['Meta recibió 3', 'Meta recibió 2', 'Meta recibió 1']);
    });

    it('una sola landing: el total es esa landing, con sus caídas y su base de Meta', () => {
      const f = filasDelRecorrido([fila(1, 'Entró', 10, { meta: 9, personasComparables: 10 }),
        fila(2, 'Vio precios', 0, { personasComparables: 0 }), fila(3, 'Bajó a la mitad', 4, { meta: 3, personasComparables: 4 })], 10);
      expect(f.map(x => x.caida)).toEqual(['', '−100 %', '']);
      expect(f.map(x => x.mayorCaida)).toEqual([false, true, false]);
      expect(f.map(x => x.recibio)).toEqual(['Meta recibió 90 %', 'Meta no la informó', 'Meta recibió 75 %']);
      // En una landing sola (sin base aparte), Meta se compara con sus visitas.
      expect(filasDelRecorrido([fila(1, 'Entró', 10, { meta: 9 })], 10)[0].recibio).toBe('Meta recibió 90 %');
    });
  });
});

describe('EmbudoCampanaVista', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar(recorrido: RecorridoCampana) {
    const f = TestBed.createComponent(EmbudoCampanaVista);
    f.componentRef.setInput('campanaId', 'c1');
    f.detectChanges();
    http.expectOne('/api/admin/campanas/c1/embudo').flush(EMBUDO);
    http.expectOne('/api/admin/campanas/c1/recorrido').flush(recorrido);
    await new Promise(r => setTimeout(r)); // las dos respuestas se esperan juntas (allSettled)
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  const filas = (el: HTMLElement) => [...el.querySelectorAll('.recorrido li')].map(li => li.textContent?.replace(/\s+/g, ' ').trim());

  it('muestra el recorrido de toda la campaña, dónde se va más gente y cuántos llegaron al CRM', async () => {
    const { el } = await pintar(RECORRIDO);
    expect(filas(el)[0]).toContain('Entró');
    expect(el.querySelector('.recorrido li.peor')?.textContent).toContain('Empezó formulario');
    expect(el.textContent).toContain('Aquí se va más gente');
    expect(el.textContent).toContain('140 visitas');
    expect(el.textContent).toContain('30 llegaron al CRM como registro (21 %)');
  });

  it('se puede mirar una landing y comparar sus versiones', async () => {
    const { f, el } = await pintar(RECORRIDO);
    const [landing] = el.querySelectorAll<HTMLSelectElement>('.filtros select');
    landing.value = 'va';
    landing.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(el.textContent).toContain('100 visitas');
    const version = el.querySelectorAll<HTMLSelectElement>('.filtros select')[1];
    expect([...version.options].map(o => o.textContent?.trim())).toEqual(['Todas', 'v1', 'v2 (publicada)']);
    version.value = '1';
    version.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(el.textContent).toContain('60 visitas');
    expect(filas(el)[1]).toContain('−50 %');
  });

  it('sin visitas medidas, explica cómo empezar a medir', async () => {
    const { el } = await pintar({ visitas: 0, etapas: [], porVariante: [] });
    expect(el.textContent).toContain('Todavía no hay visitas medidas');
    expect(el.querySelector('.recorrido')).toBeNull();
  });

  describe('con lo que registró Meta (specs/025)', () => {
    const conMeta = (orden: number, nombre: string, personas: number, meta: number | null): EtapaContada =>
      ({ evento: `Etapa_Mujeres_Imperios_${orden}`, nombre, orden, disparador: 'entro', personas, meta });
    const META: MetaCampana = {
      estado: 'OK', pixelNombre: 'Pixel de Alto Rendimiento', actualizadoEn: new Date(Date.now() - 12 * 60_000).toISOString(),
      intentadoEn: new Date(Date.now() - 12 * 60_000).toISOString(), desde: '2026-10-13T15:00:00Z',
      proximaLectura: new Date(Date.now() + 18 * 60_000).toISOString(), cadaMinutos: 30,
      pixeles: [{ id: '778440021931735', nombre: 'Pixel de Alto Rendimiento', estado: 'OK' }],
    };
    const etapasMeta = [conMeta(1, 'Entró', 412, 358), conMeta(2, 'Bajó a la mitad', 268, 231), conMeta(3, 'Tocó WhatsApp', 61, null)];
    const CON_META: RecorridoCampana = {
      visitas: 412, etapas: etapasMeta, meta: META,
      porVariante: [
        { varianteId: 'va', nombre: 'Landing 1', versionAprobada: 1, visitas: 412, etapas: etapasMeta, porVersion: [],
          meta: { tipo: 'SUBIDA', estado: 'OK', pixelId: '778440021931735' } },
        { varianteId: 'vb', nombre: 'Landing del generador', versionAprobada: 1, visitas: 0, etapas: [], porVersion: [],
          meta: { tipo: 'GENERADOR', estado: 'PRUEBA', pixelId: '778440021931735' } },
      ],
    };

    it('AC-14: cada etapa con «En el CRM», «En Meta» y lo que recibió Meta; la franja dice cuándo y desde cuándo', async () => {
      const { el } = await pintar(CON_META);
      const texto = (el.textContent ?? '').replace(/\s+/g, ' ');
      expect(texto).toContain('Meta actualizado hace 12 min');
      expect(texto).toContain('Se lee sola cada 30 minutos · Meta: desde el 13/10 · Pixel de Alto Rendimiento');
      expect(texto).toContain('En el CRM');
      expect(texto).toContain('En Meta');
      expect(filas(el)[0]).toContain('En el CRM: 412');
      expect(filas(el)[0]).toContain('En Meta: 358');
      expect(filas(el)[0]).toContain('Meta recibió 87 %');
      expect(filas(el)[2]).toContain('Meta no la informó');
      expect(filas(el)[2]).toContain('En Meta: —');
      expect(texto).toContain('Meta casi siempre recibe un poco menos: bloqueadores de anuncios, iPhone');
      // AC-21: la del generador en modo de prueba lo dice.
      expect(texto).toContain('Landing del generador: esta landing no envía datos a Meta: se publicó en modo de prueba.');
      // «Actualizar ahora» reemplaza al enlace «Actualizar».
      expect([...el.querySelectorAll('button')].map((b) => b.textContent?.trim())).not.toContain('Actualizar');
    });

    it('AC-14/20: una etapa configurada que el CRM no contó se ve con 0 y lo que registró Meta (QA F-01)', async () => {
      const etapas = [conMeta(1, 'Entró', 1, 1), conMeta(2, 'Vio precios', 0, 2), conMeta(3, 'Tocó pagar', 0, null)];
      const { el } = await pintar({ ...CON_META, visitas: 1, etapas });
      const f = filas(el);
      expect(f).toHaveLength(3);
      expect(f[1]).toContain('Vio precios');
      expect(f[1]).toContain('En el CRM: 0');
      expect(f[1]).toContain('En Meta: 2');
      expect(f[1]).toContain('Meta recibió 2');
      // 0 en los dos lados: Meta no la informó (no hay cifra) y el CRM dice 0.
      expect(f[2]).toContain('En el CRM: 0');
      expect(f[2]).toContain('En Meta: —');
      expect(f[2]).toContain('Meta no la informó');
    });

    it('QA F-04: en el total, una etapa del mismo nombre en dos landings es una fila con sus dos nombres en Meta', async () => {
      const etapas: EtapaContada[] = [
        { ...conMeta(1, 'Entró', 6, 5), eventos: ['Etapa_Mujeres_Imperios_1', 'Etapa_Otra_Entro'] },
        conMeta(2, 'Bajó a la mitad', 3, 2)];
      const { el } = await pintar({ ...CON_META, visitas: 6, etapas });
      const f = filas(el);
      expect(f).toHaveLength(2);
      expect(f[0]).toContain('En el CRM: 6');
      expect(f[0]).toContain('Etapa_Mujeres_Imperios_1 · Etapa_Otra_Entro');
      expect(f[1]).toContain('−50 % desde la anterior');
      expect(el.querySelector('.recorrido li.peor')?.textContent).toContain('Bajó a la mitad');
    });

    it('QA F-05/F-06: el total no inventa caídas entre landings y compara con Meta solo lo que Meta podía recibir', async () => {
      const etapas: EtapaContada[] = [
        { ...conMeta(1, 'Entró', 12, 2), eventos: ['Etapa_Mujeres_Imperios_1', 'Etapa_Otra_Entro'], personasComparables: 2 },
        { ...conMeta(2, 'Vio precios', 2, null), sinCaida: true, personasComparables: 2 },
        { ...conMeta(3, 'Bajó a la mitad', 7, null), sinCaida: true, personasComparables: 2 }];
      const { el } = await pintar({ ...CON_META, visitas: 12, etapas });
      const f = filas(el);
      expect([...el.querySelectorAll('.recorrido li .etiqueta')].map((x) => x.textContent?.trim()))
        .toEqual(['Entró', 'Vio precios', 'Bajó a la mitad']);
      expect(f[0]).toContain('En el CRM: 12');
      expect(f[0]).toContain('Meta recibió 100 %');
      expect(f.join(' ')).not.toContain('desde la anterior');
      expect(el.querySelector('.recorrido li.peor')).toBeNull();
      expect(el.textContent).not.toContain('Aquí se va más gente');
    });

    it('QA F-03: sin visitas en el CRM y con lo que registró Meta, cada etapa muestra sus dos cifras y no culpa al pegado', async () => {
      const deLaLanding = [conMeta(1, 'Entró', 0, 3), conMeta(2, 'Bajó a la mitad', 0, 2)];
      const soloMeta = deLaLanding.map((e) => ({ ...e, sinVisitas: true }));
      const { el } = await pintar({ ...CON_META, visitas: 0, etapas: soloMeta, porVariante: [
        { ...CON_META.porVariante[0], visitas: 0, etapas: deLaLanding },
        // Una landing sin visitas ni datos de Meta no se elige sola.
        { varianteId: 'vc', nombre: 'Landing vacía', versionAprobada: 1, visitas: 0, etapas: [conMeta(1, 'Entró', 0, null)], porVersion: [],
          meta: { tipo: 'SUBIDA', estado: 'SIN_PIXEL' } },
      ] });
      const texto = (el.textContent ?? '').replace(/\s+/g, ' ');
      const f = filas(el);
      expect(f).toHaveLength(2);
      expect(f[0]).toContain('En el CRM: 0');
      expect(f[0]).toContain('En Meta: 3');
      expect(f[1]).toContain('En Meta: 2');
      expect(f.join(' ')).not.toContain('desde la anterior');
      expect(texto).toContain('El CRM todavía no contó visitas, pero Meta sí registró estas etapas: el código está bien pegado en la página.');
      expect(texto).not.toContain('Todavía no hay visitas medidas');
      expect(texto).not.toContain('pegada completa');
      expect(texto).not.toContain('0 visitas');
      expect(el.querySelector('.filtros')).toBeNull();
    });

    it('QA F-03/F-04: una landing que solo midió Meta se puede mirar sola junto a la que tiene visitas', async () => {
      const soloMeta = [conMeta(1, 'Entró', 0, 3)];
      const { f, el } = await pintar({ ...CON_META, porVariante: [CON_META.porVariante[0],
        { varianteId: 'vm', nombre: 'Landing solo Meta', versionAprobada: 1, visitas: 0, etapas: soloMeta, porVersion: [],
          meta: { tipo: 'SUBIDA', estado: 'OK', pixelId: '1556298582507183' } }] });
      const landing = el.querySelector<HTMLSelectElement>('.filtros select')!;
      expect([...landing.options].map(o => o.textContent?.trim())).toEqual(['Toda la campaña', 'Landing 1', 'Landing solo Meta']);
      landing.value = 'vm';
      landing.dispatchEvent(new Event('change'));
      f.detectChanges();
      expect(filas(el)[0]).toContain('En Meta: 3');
      expect(el.textContent).toContain('El CRM todavía no contó visitas');
    });

    it('AC-15: «Actualizar ahora» lee en ese momento, dice «Actualizando…» y se desactiva 60 s', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        const { f, el } = await pintar(CON_META);
        const boton = () => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => /Actualiz/.test(b.textContent ?? ''))!;
        boton().click();
        f.detectChanges();
        expect(boton().textContent?.trim()).toBe('Actualizando…');
        expect(boton().disabled).toBe(true);
        expect(el.textContent).toContain('Leyendo los datos de Meta…');
        http.expectOne('/api/admin/campanas/c1/embudo').flush(EMBUDO);
        const lectura = http.expectOne('/api/admin/campanas/c1/meta/actualizar');
        expect(lectura.request.method).toBe('POST');
        lectura.flush({ ...CON_META, meta: { ...META, actualizadoEn: new Date().toISOString() } });
        await new Promise((r) => setTimeout(r));
        await f.whenStable();
        f.detectChanges();
        expect(boton().textContent?.trim()).toBe('Actualizar ahora');
        expect(boton().disabled).toBe(true);
        expect(el.textContent).toContain('Otra vez en 60 s');
        expect(el.textContent).toContain('Meta actualizado hace un momento');
        boton().click();
        http.expectNone('/api/admin/campanas/c1/meta/actualizar');
        vi.advanceTimersByTime(60_000);
        f.detectChanges();
        expect(boton().disabled).toBe(false);
      } finally {
        vi.useRealTimers();
      }
    });

    it('AC-16: sin acceso al Pixel o con Meta caído se ven los últimos datos con su hora y el motivo en llano', async () => {
      const caido = await pintar({ ...CON_META, meta: { ...META, estado: 'NO_RESPONDE', actualizadoEn: '2026-10-20T19:30:00Z',
        proximaLectura: '2026-10-20T20:30:00Z' } });
      const t = (caido.el.textContent ?? '').replace(/\s+/g, ' ');
      expect(t).toContain('Meta actualizado a las 14:30');
      expect(t).toContain('Meta no respondió. Se reintenta en la próxima lectura, a las 15:30. Mientras tanto ves los datos de las 14:30.');
      expect(filas(caido.el)[0]).toContain('En Meta: 358');
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
      http = TestBed.inject(HttpTestingController);
      const sinToken = await pintar({ ...CON_META, meta: { ...META, estado: 'SIN_TOKEN', actualizadoEn: null },
        etapas: CON_META.etapas.map((e) => ({ ...e, meta: null })) });
      expect(sinToken.el.textContent).toContain('Falta conectar la cuenta de Meta del CRM.');
      const boton = [...sinToken.el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Actualizar ahora'))!;
      expect(boton.disabled).toBe(true);
      expect(sinToken.el.textContent).not.toContain('Meta no la informó');
    });

    it('con una sola versión elegida, Meta no se compara: no separa por versión', async () => {
      const r: RecorridoCampana = { ...CON_META, porVariante: [{ ...CON_META.porVariante[0], porVersion: [
        { version: 1, visitas: 300, etapas: etapasMeta }, { version: 2, visitas: 112, etapas: etapasMeta }] }] };
      const { f, el } = await pintar(r);
      const version = el.querySelector<HTMLSelectElement>('.filtros select')!;
      version.value = '2';
      version.dispatchEvent(new Event('change'));
      f.detectChanges();
      expect(el.textContent).toContain('Meta no separa las cifras por versión');
      expect(el.textContent).not.toContain('En Meta:');
    });
  });
});
