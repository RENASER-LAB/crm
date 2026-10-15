import { vi } from 'vitest';

/** Un `GruposApi` de pega para las pruebas de pantallas que montan el selector de grupo (spec 013): sin grupos. */
export function gruposFalsos() {
  return {
    listar: vi.fn().mockResolvedValue([]),
    crear: vi.fn(),
    cambiar: vi.fn(),
    quitar: vi.fn(),
    deCampana: vi.fn().mockResolvedValue({ propioId: null, efectivo: null }),
    deEvento: vi.fn().mockResolvedValue({ propioId: null, efectivo: null }),
    asignarACampana: vi.fn().mockResolvedValue({ propioId: null, efectivo: null }),
    asignarAEvento: vi.fn().mockResolvedValue({ propioId: null, efectivo: null }),
  };
}
