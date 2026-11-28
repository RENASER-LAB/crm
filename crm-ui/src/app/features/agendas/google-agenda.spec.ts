import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Agenda } from '../../core/agendas/agendas-api';
import { GoogleAgenda } from './google-agenda';

const AGENDA = { id: 'a1', responsable: 'Kelin' } as Agenda;
const RUTA = '/api/admin/agendas/a1/google';

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('GoogleAgenda (spec 040, C7)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(estado: object): Promise<ComponentFixture<GoogleAgenda>> {
    const f = TestBed.createComponent(GoogleAgenda);
    f.componentRef.setInput('agenda', AGENDA);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: RUTA }).flush(estado);
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<GoogleAgenda>) => f.nativeElement as HTMLElement;

  it('sin credenciales de Google en el servidor avisa y no ofrece conectar', async () => {
    const f = await pintar({ configurado: false, conectado: false });
    expect(el(f).querySelector('#google-sin-credenciales')?.textContent).toContain('todavía no tiene las credenciales de Google');
    expect(el(f).querySelector('#conectar-google')).toBeNull();
  });

  it('conectar pide la dirección de Google al CRM y va hacia allá', async () => {
    const f = await pintar({ configurado: true, conectado: false });
    expect(el(f).textContent).toContain('No conectado');
    const ir = vi.spyOn(f.componentInstance as unknown as { ir(u: string): void }, 'ir').mockImplementation(() => undefined);
    el(f).querySelector<HTMLButtonElement>('#conectar-google')!.click();
    f.detectChanges();
    http.expectOne({ method: 'POST', url: RUTA }).flush({ url: 'https://accounts.google.com/o/oauth2/auth?x=1' });
    await asentar(f);
    expect(ir).toHaveBeenCalledWith('https://accounts.google.com/o/oauth2/auth?x=1');
  });

  it('conectado muestra el estado y desconecta', async () => {
    const f = await pintar({ configurado: true, conectado: true, cuenta: 'kelin@ejemplo.pe' });
    expect(el(f).textContent).toContain('Conectado');
    expect(el(f).textContent).toContain('kelin@ejemplo.pe');
    el(f).querySelector<HTMLButtonElement>('#desconectar-google')!.click();
    f.detectChanges();
    http.expectOne({ method: 'DELETE', url: RUTA }).flush(null);
    await asentar(f);
    TestBed.tick();
    http.expectOne({ method: 'GET', url: RUTA }).flush({ configurado: true, conectado: false });
    await asentar(f);
    expect(el(f).textContent).toContain('No conectado');
  });
});
