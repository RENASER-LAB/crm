import { describe, expect, it } from 'vitest';
import { LINK_PAGO_JS } from '../src/lib/link-pago';

const linkPago = new Function(`return (${LINK_PAGO_JS})`)() as (h: string, o: object) => string;
const origen = { evento: 'alquimia-nov-2026', pagina: 'landing', utm: { source: 'facebook', campaign: 'Alquimia Nov', content: 'anuncio-3' }, fbclid: 'IwAR0abc' };

describe('link de pago de Hotmart', () => {
  it('le suma el evento, la campaña, las UTM y el fbclid', () => {
    const u = new URL(linkPago('https://pay.hotmart.com/X123?off=ab12', origen));
    expect(u.searchParams.get('off')).toBe('ab12');
    expect(u.searchParams.get('src')).toBe('alquimia-nov-2026');
    expect(u.searchParams.get('sck')).toBe('landing_facebook_Alquimia-Nov_anuncio-3');
    expect(u.searchParams.get('utm_source')).toBe('facebook');
    expect(u.searchParams.get('utm_campaign')).toBe('Alquimia Nov');
    expect(u.searchParams.get('fbclid')).toBe('IwAR0abc');
  });
  it('no pisa lo que el link ya trae y funciona sin UTM', () => {
    const u = new URL(linkPago('https://go.hotmart.com/X123?src=propio', { evento: 'e', pagina: 'corta', utm: {}, fbclid: null }));
    expect(u.searchParams.get('src')).toBe('propio');
    expect(u.searchParams.get('sck')).toBe('corta');
    expect(u.searchParams.has('utm_source')).toBe(false);
    expect(u.searchParams.has('fbclid')).toBe(false);
  });
  it('deja igual los links que no son de Hotmart', () => {
    for (const h of ['https://pagolink.niubiz.com.pe/pagar/abc', 'https://hotmart.com.falso.pe/x', 'https://wa.me/51999', ''])
      expect(linkPago(h, origen)).toBe(h);
  });
});
