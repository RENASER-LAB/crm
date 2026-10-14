import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { EtapaContada, RecorridoCampana } from '../../core/campanas/campanas-api';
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
});
