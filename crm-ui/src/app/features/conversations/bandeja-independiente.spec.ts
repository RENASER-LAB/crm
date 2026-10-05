import { urlBandejaIndependiente } from './bandeja-independiente';

function documentoCon(content: string | null): Document {
  const doc = document.implementation.createHTMLDocument('x');
  if (content !== null) {
    const meta = doc.createElement('meta');
    meta.name = 'renaser-bandeja-url';
    meta.content = content;
    doc.head.appendChild(meta);
  }
  return doc;
}

describe('urlBandejaIndependiente', () => {
  it('sin meta o vacía no hay enlace', () => {
    expect(urlBandejaIndependiente(documentoCon(null))).toBeNull();
    expect(urlBandejaIndependiente(documentoCon('  '))).toBeNull();
  });

  it('acepta https y http solo en loopback', () => {
    expect(urlBandejaIndependiente(documentoCon('https://atencion.renaser.pe/'))).toBe('https://atencion.renaser.pe/');
    expect(urlBandejaIndependiente(documentoCon('http://127.0.0.1:4201/'))).toBe('http://127.0.0.1:4201/');
    expect(urlBandejaIndependiente(documentoCon('http://atencion.renaser.pe/'))).toBeNull();
    expect(urlBandejaIndependiente(documentoCon('javascript:alert(1)'))).toBeNull();
    expect(urlBandejaIndependiente(documentoCon('no es url'))).toBeNull();
  });
});
