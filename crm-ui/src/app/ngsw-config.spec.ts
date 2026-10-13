import { describe, expect, it } from 'vitest';
import config from '../../ngsw-config.json';

/**
 * El service worker de la consola (specs/007, T029; research R2). Sin `navigationUrls`, Angular
 * serviría `index.html` desde su caché a cualquier navegación sin extensión, también a la vuelta de
 * TikTok (`/api/redes/tiktok/callback?...`): el router la mandaría a `/inicio` y el código de TikTok
 * nunca llegaría al servidor.
 */
describe('ngsw-config.json', () => {
  const urls = (config as { navigationUrls?: string[] }).navigationUrls ?? [];

  it('deja pasar al servidor las navegaciones a /api y a /webhooks', () => {
    expect(urls).toContain('!/api/**');
    expect(urls).toContain('!/webhooks/**');
  });

  it('conserva las de Angular por defecto, así que las pantallas de la consola siguen offline', () => {
    expect(urls.slice(0, 4)).toEqual(['/**', '!/**/*.*', '!/**/*__*', '!/**/*__*/**']);
  });
});
