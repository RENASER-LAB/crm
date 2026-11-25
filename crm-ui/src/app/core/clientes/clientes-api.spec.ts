import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';
import { errorDeArchivoClientes, errorDeClientes, errorDeFechaCompra } from './clientes-api';

describe('Clientes de la marca (spec 040, C8)', () => {
  it('un Excel no se admite y dice cómo guardarlo como CSV; un CSV sirve', () => {
    expect(errorDeArchivoClientes({ name: 'lista.xlsx', size: 10 })).toContain('CSV UTF-8');
    expect(errorDeArchivoClientes({ name: 'lista.XLS', size: 10 })).toContain('Guardar como');
    expect(errorDeArchivoClientes({ name: 'lista.txt', size: 10 })).toContain('columnas telefono');
    expect(errorDeArchivoClientes({ name: 'lista.csv', size: 0 })).toContain('vacío');
    expect(errorDeArchivoClientes({ name: 'lista.csv', size: 10 })).toBeNull();
  });

  it('la fecha de compra no puede ser futura', () => {
    expect(errorDeFechaCompra(null, '2026-11-25')).toBeNull();
    expect(errorDeFechaCompra('2026-11-25', '2026-11-25')).toBeNull();
    expect(errorDeFechaCompra('2026-11-26', '2026-11-25')).toContain('futura');
  });

  it('traduce los rechazos del CRM', () => {
    expect(errorDeClientes(new HttpErrorResponse({ status: 422, error: { code: 'demasiadas_filas' } }))).toContain('5000');
    expect(errorDeClientes(new HttpErrorResponse({ status: 409, error: { code: 'marca_archivada' } }))).toContain('archivada');
  });
});
