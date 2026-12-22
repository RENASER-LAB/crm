import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ConteoCuentas } from './conteo-cuentas';

describe('lo pendiente de cada cuenta', () => {
  let conteo: ConteoCuentas;
  let http: HttpTestingController;
  const pedidos = () => http.match((r) => r.url === '/api/bandeja/conversaciones');
  const unRato = () => new Promise((r) => setTimeout(r, 0));

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), ConteoCuentas] });
    conteo = TestBed.inject(ConteoCuentas);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('una página que solo habla de los WhatsApp no borra lo que se sabía de Instagram', () => {
    conteo.anotar([{ cuentaId: 'r1', no_leidas: 2, esperan: 1 }, { cuentaId: 'ig1', no_leidas: 5, esperan: 3 }], null);
    conteo.anotar([{ cuentaId: 'k1', no_leidas: 4, esperan: 0 }], ['r1', 'k1']);
    expect(conteo.de('k1')).toEqual({ sinLeer: 4, esperan: 0 });
    expect(conteo.de('r1')).toEqual({ sinLeer: 0, esperan: 0 }); // no vino: ya no tiene nada pendiente
    expect(conteo.de('ig1')).toEqual({ sinLeer: 5, esperan: 3 });
    expect(conteo.de('no-existe')).toEqual({ sinLeer: 0, esperan: 0 });
  });

  it('pregunta por todas a la vez con una página de un chat, y no dos veces seguidas', async () => {
    void conteo.contar();
    void conteo.contar();
    await unRato();
    const [pedido, ...mas] = pedidos();
    expect(mas).toEqual([]);
    expect(pedido.request.params.get('limit')).toBe('1');
    expect(pedido.request.params.get('archivadas')).toBe('false');
    expect(pedido.request.params.has('cuenta')).toBe(false);
    pedido.flush({ items: [], no_leidas_por_cuenta: [{ cuentaId: 'r1', no_leidas: 2, esperan: 1 }] });
    await unRato();
    expect(conteo.de('r1')).toEqual({ sinLeer: 2, esperan: 1 });
  });

  it('si falla se queda lo último que se supo: un cero falso haría creer que nadie espera', async () => {
    conteo.anotar([{ cuentaId: 'r1', no_leidas: 2, esperan: 1 }], null);
    void conteo.contar();
    await unRato();
    pedidos()[0].flush({}, { status: 503, statusText: 'x' });
    await unRato();
    expect(conteo.de('r1')).toEqual({ sinLeer: 2, esperan: 1 });
    // Y se puede volver a preguntar.
    void conteo.contar();
    await unRato();
    pedidos()[0].flush({ items: [], no_leidas_por_cuenta: [] });
    await unRato();
    expect(conteo.de('r1')).toEqual({ sinLeer: 0, esperan: 0 });
  });
});
