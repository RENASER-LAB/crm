import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { EnlaceWhatsApp } from './enlace-whatsapp';

describe('EnlaceWhatsApp', () => {
  function pintar(saludoGuardado: string | null = null) {
    const f = TestBed.createComponent(EnlaceWhatsApp);
    f.componentRef.setInput('codigo', '7k2m9qxa');
    f.componentRef.setInput('nombre', 'Riqueza · Mié 16');
    f.componentRef.setInput('saludoGuardado', saludoGuardado);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('propone la frase y copia el enlace wa.me sin código', async () => {
    const escribir = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: escribir }, configurable: true });
    const { f, el } = pintar();
    expect(el.querySelector<HTMLInputElement>('input')?.value).toBe('Hola, quiero info de Riqueza · Mié 16');
    expect(el.textContent).toContain('Frase de entrada');
    expect(el.textContent).toContain('Escríbela única: el bot reconoce la campaña por esta frase.');
    expect(el.textContent).not.toContain('(c:');

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Copiar enlace'))!.click();
    await f.whenStable();
    const enlace = new URL(escribir.mock.calls[0][0]);
    expect(enlace.searchParams.get('text')).toBe('Hola, quiero info de Riqueza · Mié 16');
  });

  it('editar el saludo ofrece guardarlo, y el QR sale del mismo enlace', () => {
    const { f, el } = pintar('Hola, quiero ir a Riqueza');
    const guardar = vi.fn();
    f.componentInstance.guardar.subscribe(guardar);
    expect([...el.querySelectorAll('button')].some((b) => b.textContent?.includes('Guardar frase'))).toBe(false);

    const input = el.querySelector<HTMLInputElement>('input')!;
    input.value = 'Hola, quiero mi cupo';
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Guardar frase'))!.click();
    expect(guardar).toHaveBeenCalledWith('Hola, quiero mi cupo');

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Ver QR'))!.click();
    f.detectChanges();
    expect(el.querySelector('.qr-codigo svg')).not.toBeNull();
  });

  it('una frase de menos de 8 caracteres no se puede guardar', () => {
    const { f, el } = pintar('Hola, quiero ir a Riqueza');
    const input = el.querySelector<HTMLInputElement>('input')!;
    input.value = 'Hola';
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('8');
    const g = [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Guardar frase'))!;
    expect(g.disabled).toBe(true);
  });

  it('muestra los avisos del backend (choque con otra campaña)', () => {
    const { f, el } = pintar('Quiero mi entrada gratis');
    f.componentRef.setInput('avisos', ['Esta frase también la usa «Riqueza gratis».']);
    f.detectChanges();
    expect(el.querySelector('[role="status"]')?.textContent).toContain('Riqueza gratis');
  });
});
