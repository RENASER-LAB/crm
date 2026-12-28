import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { FalloBandeja, falloDe } from '../../../core/conversaciones/bandeja-api';
import { StickerGuardado, StickersApi } from '../../../core/conversaciones/stickers-api';
import { CLAVE_STICKERS, ColeccionStickers, recordarSticker, stickersRecientes, textoDeSticker } from './coleccion';

const sticker = (id: string): StickerGuardado => ({ id, huella: 'h' + id, animado: false, bytes: 10 });

describe('Los stickers del equipo (spec 055)', () => {
  let api: { [k in keyof StickersApi]: ReturnType<typeof vi.fn> };
  let coleccion: ColeccionStickers;
  const ids = () => coleccion.lista()?.map((s) => s.id);

  beforeEach(async () => {
    localStorage.removeItem(CLAVE_STICKERS);
    api = { todos: vi.fn(async () => [sticker('b'), sticker('a')]), crear: vi.fn(), guardar: vi.fn(), quitar: vi.fn(async () => undefined), recuperar: vi.fn(async () => undefined) };
    TestBed.configureTestingModule({ providers: [{ provide: StickersApi, useValue: api }] });
    coleccion = TestBed.inject(ColeccionStickers);
    await coleccion.cargar();
  });

  it('el que se guarda sale primero, y el que ya estaba se queda en su sitio', async () => {
    api.guardar.mockResolvedValueOnce(sticker('c')).mockResolvedValueOnce(sticker('a'));
    await coleccion.guardar('chat', 'm1', false);
    expect(ids()).toEqual(['c', 'b', 'a']);
    await coleccion.guardar('chat', 'm2', true);
    expect(ids()).toEqual(['c', 'b', 'a']);
    expect(api.guardar).toHaveBeenLastCalledWith('chat', 'm2', true);
  });

  it('el que se quita se va al instante y, si no se pudo, vuelve a su sitio', async () => {
    api.quitar.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
    const quitando = coleccion.quitar('b');
    expect(ids()).toEqual(['a']);
    await expect(quitando).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(ids()).toEqual(['b', 'a']);
  });

  it('quitar dos seguidos y que falle el primero devuelve solo ese, en su sitio', async () => {
    api.todos.mockResolvedValueOnce(['d', 'c', 'b', 'a'].map(sticker));
    await coleccion.cargar();
    let fallar!: (e: unknown) => void;
    api.quitar.mockReturnValueOnce(new Promise((_, r) => (fallar = r)));
    const primero = coleccion.quitar('c');
    await coleccion.quitar('b');
    expect(ids()).toEqual(['d', 'a']);
    fallar(new HttpErrorResponse({ status: 0 }));
    await expect(primero).rejects.toBeInstanceOf(HttpErrorResponse);
    expect(ids()).toEqual(['d', 'c', 'a']);
  });

  it('una lista pedida antes de quitar uno no lo trae de vuelta', async () => {
    let contestar!: (l: StickerGuardado[]) => void;
    api.todos.mockReturnValueOnce(new Promise((r) => (contestar = r)));
    const cargando = coleccion.cargar();
    await coleccion.quitar('b');
    contestar([sticker('b'), sticker('a')]);
    await cargando;
    expect(ids()).toEqual(['a']);
  });

  it('si no carga lo dice, sin borrar los que ya se veían', async () => {
    api.todos.mockRejectedValueOnce(new HttpErrorResponse({ status: 503 }));
    await coleccion.cargar();
    expect(coleccion.fallo()?.status).toBe(503);
    expect(ids()).toEqual(['b', 'a']);
  });

  it('recuerda los ocho últimos que se mandaron, sin repetir; con basura guardada, ninguno', () => {
    for (const id of ['1', '2', '3', '4', '5', '6', '7', '8', '9', '3']) recordarSticker(id);
    expect(stickersRecientes()).toEqual(['3', '9', '8', '7', '6', '5', '4', '2']);
    localStorage.setItem(CLAVE_STICKERS, '{"no":"lista"}');
    expect(stickersRecientes()).toEqual([]);
    localStorage.setItem(CLAVE_STICKERS, 'roto');
    expect(stickersRecientes()).toEqual([]);
  });

  it('los motivos se dicen en llano', () => {
    const fallo = (status: number, code = ''): FalloBandeja => falloDe(new HttpErrorResponse({ status, error: { code, message: 'jerga' } }));
    expect(textoDeSticker('No se pudo guardar.', fallo(409, 'stickers_llenos'))).toContain('Ya hay 200 stickers');
    expect(textoDeSticker('No se pudo guardar.', fallo(422, 'sticker_medidas'))).toContain('512 × 512');
    expect(textoDeSticker('No se pudo guardar.', fallo(0))).not.toContain('jerga');
  });
});
