import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ClientesApi } from '../../core/clientes/clientes-api';
import { PersonaApi } from '../../core/clientes/persona-api';
import { MarcasApi } from '../../core/marcas/marcas';
import { CitasPersona } from './citas-persona';
import { ClientesPersona } from './clientes-persona';
import { HistorialPersona } from './historial-persona';

const MARCAS = [
  { id: 'm1', nombre: 'Paraíso', archivada: false },
  { id: 'm2', nombre: 'Escuela', archivada: false },
  { id: 'm3', nombre: 'Vieja', archivada: true },
];
const CLIENTE = { id: 'k1', marcaId: 'm1', marca: 'Paraíso', programa: 'Curso A', compradoEn: '2026-10-03', nota: 'Pagó al contado', origen: 'MANUAL' };

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}
const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const boton = (f: ComponentFixture<unknown>, texto: string) => [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto)!;
function escribir(f: ComponentFixture<unknown>, nombre: string, valor: string): void {
  const c = el(f).querySelector<HTMLInputElement>(`[name="${nombre}"]`)!;
  c.value = valor;
  c.dispatchEvent(new Event(c.tagName === 'SELECT' ? 'change' : 'input'));
  f.detectChanges();
}

describe('Ficha: cliente, citas e historial (spec 040, U-05)', () => {
  const clientes = { deLaPersona: vi.fn(), marcar: vi.fn(), quitar: vi.fn() };
  const persona = { citas: vi.fn(), historial: vi.fn() };
  const marcas = { listar: vi.fn() };

  beforeEach(() => {
    vi.resetAllMocks();
    marcas.listar.mockResolvedValue(MARCAS);
    TestBed.configureTestingModule({
      providers: [{ provide: ClientesApi, useValue: clientes }, { provide: PersonaApi, useValue: persona }, { provide: MarcasApi, useValue: marcas }],
    });
  });

  describe('ClientesPersona', () => {
    async function pintar(lista: object[] = [CLIENTE]) {
      clientes.deLaPersona.mockResolvedValue(lista);
      const f = TestBed.createComponent(ClientesPersona);
      f.componentRef.setInput('contactoId', 'p1');
      f.detectChanges();
      await asentar(f);
      return f;
    }

    it('muestra la insignia «Cliente · programa» por marca', async () => {
      const f = await pintar();
      const fila = el(f).querySelector('[data-cliente="k1"]')!;
      expect(fila.textContent).toContain('Cliente · Curso A');
      expect(fila.textContent).toContain('Paraíso');
      expect(fila.textContent).toContain('Pagó al contado');
    });

    it('sin marca de cliente lo dice', async () => {
      const f = await pintar([]);
      expect(el(f).textContent).toContain('No figura como cliente de ninguna marca');
    });

    it('agrega una marca de cliente con programa, fecha y nota, y solo ofrece marcas sin archivar', async () => {
      const f = await pintar([]);
      clientes.marcar.mockResolvedValue(CLIENTE);
      boton(f, 'Marcar como cliente').click();
      f.detectChanges();
      const opciones = [...el(f).querySelectorAll('[name="marcaId"] option')].map((o) => o.textContent);
      expect(opciones).toEqual(['Paraíso', 'Escuela']);
      escribir(f, 'marcaId', 'm2');
      boton(f, 'Guardar').click();
      f.detectChanges();
      expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('programa');
      escribir(f, 'programa', ' Curso B ');
      escribir(f, 'compradoEn', '2999-01-01');
      boton(f, 'Guardar').click();
      f.detectChanges();
      expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('futura');
      escribir(f, 'compradoEn', '2026-10-03');
      escribir(f, 'nota', 'Beca');
      boton(f, 'Guardar').click();
      await asentar(f);
      expect(clientes.marcar).toHaveBeenCalledWith('p1', { marcaId: 'm2', programa: 'Curso B', compradoEn: '2026-10-03', nota: 'Beca' });
      expect(clientes.deLaPersona).toHaveBeenCalledTimes(2);
    });

    it('cambiar parte de lo guardado; quitar pide confirmar y dice que vuelve a ser lead', async () => {
      const f = await pintar();
      boton(f, 'Cambiar').click();
      f.detectChanges();
      expect(el(f).querySelector<HTMLInputElement>('[name="programa"]')!.value).toBe('Curso A');
      boton(f, 'Cancelar').click();
      f.detectChanges();
      boton(f, 'Quitar').click();
      f.detectChanges();
      expect(el(f).textContent).toContain('Vuelve a ser un lead de Paraíso');
      expect(clientes.quitar).not.toHaveBeenCalled();
      clientes.quitar.mockResolvedValue(undefined);
      clientes.deLaPersona.mockResolvedValue([]);
      boton(f, 'Sí, quitar').click();
      await asentar(f);
      expect(clientes.quitar).toHaveBeenCalledWith('p1', 'k1');
      expect(el(f).textContent).toContain('No figura como cliente');
    });

    it('si falla la carga ofrece Reintentar', async () => {
      clientes.deLaPersona.mockRejectedValueOnce(new Error('x')).mockResolvedValue([CLIENTE]);
      const f = TestBed.createComponent(ClientesPersona);
      f.componentRef.setInput('contactoId', 'p1');
      f.detectChanges();
      await asentar(f);
      expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('No se pudo cargar');
      boton(f, 'Reintentar').click();
      await asentar(f);
      expect(el(f).textContent).toContain('Cliente · Curso A');
    });
  });

  describe('CitasPersona', () => {
    it('lista las citas de la persona en la zona de la agenda, con su estado', async () => {
      persona.citas.mockResolvedValue([{ id: 'c1', agenda: 'Asesoría', marca: 'Paraíso', inicio: '2026-12-03T20:30:00Z', zona: 'America/Lima', estado: 'AGENDADA', origen: 'BOT' }]);
      const f = TestBed.createComponent(CitasPersona);
      f.componentRef.setInput('contactoId', 'p1');
      f.detectChanges();
      await asentar(f);
      const c = el(f).querySelector('[data-cita="c1"]')!;
      expect(c.textContent).toContain('15:30');
      expect(c.textContent).toContain('Agendada');
      expect(c.textContent).toContain('por chat');
    });

    it('sin citas lo dice, y un error ofrece Reintentar', async () => {
      persona.citas.mockRejectedValueOnce(new Error('x')).mockResolvedValue([]);
      const f = TestBed.createComponent(CitasPersona);
      f.componentRef.setInput('contactoId', 'p1');
      f.detectChanges();
      await asentar(f);
      expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('No se pudieron cargar las citas');
      boton(f, 'Reintentar').click();
      await asentar(f);
      expect(el(f).textContent).toContain('Todavía no tiene citas');
    });
  });

  describe('HistorialPersona', () => {
    const MSG = (id: string, numero: string, dir: 'ENTRANTE' | 'SALIENTE' = 'ENTRANTE') => ({ id, numero, direccion: dir, texto: `texto ${id}`, occurredAt: '2026-11-03T20:30:00Z' });
    async function pintar() {
      const f = TestBed.createComponent(HistorialPersona);
      f.componentRef.setInput('contactoId', 'p1');
      f.detectChanges();
      await asentar(f);
      await asentar(f);
      return f;
    }

    it('un solo hilo de la primera marca con el número rotulado en cada mensaje', async () => {
      persona.historial.mockResolvedValue({ items: [MSG('a', 'Ventas ···222'), MSG('b', 'Eventos ···333', 'SALIENTE')], siguiente: null });
      const f = await pintar();
      expect(persona.historial).toHaveBeenCalledWith('p1', 'm1', null);
      expect(el(f).querySelector('[data-mensaje="a"]')?.textContent).toContain('Ventas ···222');
      expect(el(f).querySelector('[data-mensaje="b"]')?.textContent).toContain('Eventos ···333');
      expect(el(f).querySelector('[data-mensaje="b"]')?.classList).toContain('saliente');
      expect(el(f).querySelector('#mas-historial')).toBeNull();
    });

    it('mezcla por hora lo que hizo el agente, con estado y motivo en llano (spec 041)', async () => {
      const accion = (id: string, herramienta: string, estado: string, motivo: string | null) =>
        ({ id, numero: 'Ventas ···222', direccion: 'SALIENTE', tipo: 'ACCION_AGENTE', herramienta, estado, motivo, resumen: null, occurredAt: '2026-11-03T20:31:00Z' });
      persona.historial.mockResolvedValue({
        items: [MSG('a', 'Ventas ···222'), accion('x1', 'pasar_a_humano', 'EJECUTADA', null), accion('x2', 'enviar_grupo', 'RECHAZADA', 'sin pago validado')],
        siguiente: null,
      });
      const f = await pintar();
      expect(el(f).querySelector('[data-accion="x1"]')?.textContent).toContain('El agente hizo: pasó la conversación al equipo (Hecho)');
      expect(el(f).querySelector('[data-accion="x2"]')?.textContent).toContain('No se hizo: sin pago validado');
      expect(el(f).querySelectorAll('[data-mensaje]')).toHaveLength(1);
    });

    it('carga más por cursor sin perder lo ya mostrado', async () => {
      persona.historial
        .mockResolvedValueOnce({ items: [MSG('a', 'Ventas ···222')], siguiente: 'c2' })
        .mockResolvedValueOnce({ items: [MSG('z', 'Ventas ···222')], siguiente: null });
      const f = await pintar();
      el(f).querySelector<HTMLButtonElement>('#mas-historial')!.click();
      await asentar(f);
      expect(persona.historial).toHaveBeenLastCalledWith('p1', 'm1', 'c2');
      expect(el(f).querySelectorAll('[data-mensaje]')).toHaveLength(2);
      expect(el(f).querySelector('#mas-historial')).toBeNull();
    });

    it('al cambiar de marca empieza de nuevo; sin mensajes lo dice', async () => {
      persona.historial.mockResolvedValueOnce({ items: [MSG('a', 'Ventas ···222')], siguiente: null }).mockResolvedValue({ items: [], siguiente: null });
      const f = await pintar();
      escribir(f, 'marca', 'm2');
      await asentar(f);
      await asentar(f);
      expect(persona.historial).toHaveBeenLastCalledWith('p1', 'm2', null);
      expect(el(f).textContent).toContain('Todavía no hay mensajes con esta persona en esta marca');
      expect(el(f).querySelector('[data-mensaje]')).toBeNull();
    });

    it('un error ofrece Reintentar', async () => {
      persona.historial.mockRejectedValueOnce(new Error('x')).mockResolvedValue({ items: [MSG('a', 'Ventas ···222')], siguiente: null });
      const f = await pintar();
      expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('No se pudo cargar el historial');
      boton(f, 'Reintentar').click();
      await asentar(f);
      expect(el(f).querySelector('[data-mensaje="a"]')).not.toBeNull();
    });
  });
});
