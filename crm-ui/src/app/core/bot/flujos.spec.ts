import { describe, expect, it } from 'vitest';
import { RespuestaBot } from './respuestas-bot';
import { analizarFlujos } from './flujos';

function r(id: string, extra: Partial<RespuestaBot> = {}): RespuestaBot {
  return {
    id, eventoId: 'e1', titulo: id, disparadores: [id], texto: `texto ${id}`, botones: [], activo: true, orden: 0,
    ...extra,
  };
}
const ir = (titulo: string, destino: string) => ({ titulo, accion: 'RESPUESTA' as const, destino });
const accion = (titulo: string, a: 'INSCRIBIRME' | 'MENU' | 'HABLAR_CON_PERSONA') => ({ titulo, accion: a, destino: null });

describe('analizarFlujos', () => {
  it('las entradas son las marcadas inicio o las que abre el menú, en el orden de la lista', () => {
    const lista = [r('precio', { inicio: true }), r('pagar'), r('llegar', { inicio: true }), r('menu')];
    const a = analizarFlujos(lista, [], ['menu']);
    expect(a.entradas.map((x) => x.id)).toEqual(['precio', 'llegar', 'menu']);
  });

  it('sigue los botones «Mostrar otra respuesta» y arma un árbol por entrada', () => {
    const lista = [
      r('precio', { inicio: true, botones: [ir('💳 Cómo pagar', 'pagar'), accion('✍️ Inscribirme', 'INSCRIBIRME')] }),
      r('pagar', { botones: [ir('📍 Llegar', 'llegar'), accion('🏠 Menú', 'MENU')] }),
      r('llegar', { botones: [accion('✍️ Inscribirme', 'INSCRIBIRME')] }),
    ];
    const a = analizarFlujos(lista);
    expect(a.arboles).toHaveLength(1);
    const raiz = a.arboles[0];
    expect(raiz.respuesta.id).toBe('precio');
    expect(raiz.hijos.map((h) => [h.via, h.respuesta.id])).toEqual([['💳 Cómo pagar', 'pagar']]);
    expect(raiz.hijos[0].hijos[0].respuesta.id).toBe('llegar');
    expect([...a.alcanzables].sort()).toEqual(['llegar', 'pagar', 'precio']);
    expect(a.soloPorPalabras).toEqual([]);
  });

  it('las activas a las que no se llega tocando quedan «solo por palabras»; las apagadas no cuentan', () => {
    const lista = [
      r('precio', { inicio: true, botones: [accion('🏠 Menú', 'MENU')] }),
      r('suelta', { botones: [accion('🏠 Menú', 'MENU')] }),
      r('borrador', { activo: false, borrador: true, botones: [accion('🏠 Menú', 'MENU')] }),
    ];
    expect(analizarFlujos(lista).soloPorPalabras.map((x) => x.id)).toEqual(['suelta']);
  });

  it('sin salida: sin botones, o con botones que llevan a respuestas que ya no existen', () => {
    const lista = [
      r('muda', { inicio: true }),
      r('rota', { botones: [ir('Ver', 'no-existe')] }),
      r('ok', { botones: [accion('✍️ Inscribirme', 'INSCRIBIRME')] }),
    ];
    const a = analizarFlujos(lista);
    expect(a.sinSalida.map((x) => x.id)).toEqual(['muda', 'rota']);
    expect(a.rotos).toEqual([{ desde: lista[1], boton: lista[1].botones[0], motivo: 'no-existe' }]);
  });

  it('un botón activo hacia una respuesta apagada es un botón roto (el bot manda el menú)', () => {
    const lista = [
      r('precio', { inicio: true, botones: [ir('💳 Cómo pagar', 'pagar')] }),
      r('pagar', { activo: false, botones: [accion('🏠 Menú', 'MENU')] }),
    ];
    expect(analizarFlujos(lista).rotos.map((x) => [x.desde.id, x.motivo])).toEqual([['precio', 'apagada']]);
  });

  it('los botones a respuestas generales cuentan como salida y como destino', () => {
    const general = r('faq', { eventoId: null, botones: [accion('🏠 Menú', 'MENU')] });
    const lista = [r('precio', { inicio: true, botones: [ir('Preguntas', 'faq')] })];
    const a = analizarFlujos(lista, [general]);
    expect(a.sinSalida).toEqual([]);
    expect(a.arboles[0].hijos[0].respuesta.id).toBe('faq');
  });

  it('un ciclo no se dibuja sin fin: la segunda vez queda marcada como repetida', () => {
    const lista = [
      r('a', { inicio: true, botones: [ir('A→B', 'b')] }),
      r('b', { botones: [ir('B→A', 'a')] }),
    ];
    const raiz = analizarFlujos(lista).arboles[0];
    expect(raiz.hijos[0].respuesta.id).toBe('b');
    expect(raiz.hijos[0].hijos[0]).toMatchObject({ repetida: true, hijos: [] });
    expect(raiz.hijos[0].hijos[0].respuesta.id).toBe('a');
  });
});
