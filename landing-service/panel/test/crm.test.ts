import path from 'node:path';
import { promises as fs } from 'node:fs';
import { describe, it, expect } from 'vitest';
import { appDePrueba, datosEvento, multipart, repoTemporal } from './ayuda.ts';
import { ErrorCrm, sesionesDesdeCrm, type ClienteCrm } from '../src/crm.ts';

const EVENTO = {
  id: 'ev-1', slug: 'alto-rendimiento-nov', nombre: 'Sistema de Alto Rendimiento', sede: 'Arequipa', lugar: { sede: 'Arequipa', direccion: 'Av. Ejército 101', mapsUrl: null },
  dias: [{ id: 'd1', fecha: '2099-11-14', inicio: '18:00:00', fin: '21:00:00', sede: 'Hotel Libertador', direccion: null, mapsUrl: 'https://maps.app.goo.gl/x' },
    { id: 'd2', fecha: '2099-11-21', inicio: '18:00', fin: null }],
};
const CAMPANA = { id: 'ca-1', eventoId: 'ev-1', nombre: 'Riqueza · sábado 14', codigo: 'k2m4p6r8', saludoWa: null, dias: [EVENTO.dias[0]], variantes: [{ id: '0190a1b2-0000-7000-8000-000000000001', nombre: 'Generador', codigo: 'a1b2c3d4', estado: 'ACTIVA', etiqueta: 'Sin HTML' }] };
const VARIANTE = { ...CAMPANA.variantes[0], campanaId: 'ca-1', saludoWa: 'Hola, quiero ir a Riqueza', versionVigente: null as number | null, versionAprobada: null as number | null, hallazgosAbiertos: 0 };

/** Un CRM de mentira: guarda lo que se le sube y puede rechazar la primera subida con 409. */
function crmFalso(op: { conflicto?: boolean } = {}) {
  const subidas: { varianteId: string; numero: number; bytes: number }[] = [];
  let conflicto = !!op.conflicto;
  const cliente = {
    base: 'http://crm.local',
    async get(ruta: string) {
      if (ruta === '/api/admin/eventos') return [{ id: 'ev-1', slug: EVENTO.slug, nombre: EVENTO.nombre, primerDia: '2099-11-14', ultimoDia: '2099-11-21' }];
      if (ruta === '/api/admin/eventos/ev-1') return EVENTO;
      if (ruta === '/api/admin/eventos/ev-1/campanas') return [{ id: 'ca-1', estado: 'ACTIVA' }];
      if (ruta === '/api/admin/campanas/ca-1') return CAMPANA;
      if (ruta.startsWith('/api/admin/variantes/')) return VARIANTE;
      throw new ErrorCrm(404, `No existe ${ruta}`);
    },
    async post() { return { id: 'nueva', nombre: 'Generador', codigo: 'z9y8x7w6' }; },
    async subirSitio(varianteId: string, numero: number, zip: Buffer) {
      if (conflicto) { conflicto = false; VARIANTE.versionVigente = (VARIANTE.versionVigente ?? 0) + 1; throw new ErrorCrm(409, 'Otra subida se adelantó'); }
      subidas.push({ varianteId, numero, bytes: zip.length });
      VARIANTE.versionVigente = numero;
      return { ...VARIANTE, etiqueta: `v${numero} en revisión` };
    },
  } as unknown as ClienteCrm;
  return { cliente, subidas };
}

describe('CRM', () => {
  it('las sesiones salen de los días de la campaña, con su lugar', () => {
    expect(sesionesDesdeCrm(EVENTO, CAMPANA as never)).toEqual([{ ciudad: 'Arequipa', lugar: 'Hotel Libertador', direccion: 'Av. Ejército 101', mapa_url: 'https://maps.app.goo.gl/x', fecha: '2099-11-14', hora_inicio: '18:00', hora_fin: '21:00', hora_registro: null }]);
    // Sin días propios, los del evento; sin hora de fin, tres horas.
    expect(sesionesDesdeCrm(EVENTO, null).map(s => [s.fecha, s.hora_fin])).toEqual([['2099-11-14', '21:00'], ['2099-11-21', '21:00']]);
  });

  it('sin CRM_API no hay CRM y las rutas lo dicen claro', async () => {
    const { app } = await appDePrueba(await repoTemporal(), { crm: null });
    expect((await app.inject('/api/crm')).json()).toEqual({ conectado: false, publico: null });
    expect((await app.inject('/api/crm/eventos')).statusCode).toBe(503);
    await app.close();
  });

  it('lista eventos y campañas, conecta una landing y la publica en su variante', async () => {
    VARIANTE.versionVigente = null;
    const raiz = await repoTemporal();
    const { cliente, subidas } = crmFalso({ conflicto: true });
    const exportados: any[] = [];
    const { app, cola } = await appDePrueba(raiz, {
      crm: cliente, crmPublico: 'https://crm.renaser.test/',
      exportar: async (evento, op = {}) => {
        exportados.push({ evento, ...op });
        if (op.salida) await fs.writeFile(path.join(op.salida, `${evento}.zip`), 'zip-de-prueba');
        return { ok: true, salida: '' };
      },
    });
    const det = (await app.inject('/api/crm/eventos/ev-1')).json();
    expect(det.campanas[0]).toMatchObject({ nombre: 'Riqueza · sábado 14', variantes: [{ codigo: 'a1b2c3d4' }] });
    expect(det.campanas[0].sesiones).toHaveLength(1);

    // Un evento creado en el panel; después se conecta con la variante.
    const m = multipart({ datos: JSON.stringify(datosEvento({ sesiones: [{ ciudad: 'Arequipa', lugar: 'Hotel', direccion: '', fecha: '2099-11-15', hora_inicio: '18:00', hora_fin: '21:00', hora_registro: null }] })) });
    const { evento } = (await app.inject({ method: 'POST', url: '/api/eventos', ...m })).json();
    await cola.vaciar();
    const con = await app.inject({ method: 'PUT', url: `/api/eventos/${evento}/crm`, payload: { varianteId: VARIANTE.id } });
    expect(con.statusCode, con.body).toBe(200);
    // La fecha de la landing no está en el evento del CRM: se avisa.
    expect(con.json().avisos[0]).toMatch(/2099-11-15/);
    const brief = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', evento, 'brief.json'), 'utf8'));
    expect(brief.seguimiento).toMatchObject({ crm_evento: 'alto-rendimiento-nov', crm_campana: { codigo: 'a1b2c3d4', whatsapp: '51928439930', saludo: 'Hola, quiero ir a Riqueza' } });
    expect((await app.inject(`/api/eventos/${evento}/crm`)).json()).toMatchObject({ vinculo: { codigo: 'a1b2c3d4', campana: 'Riqueza · sábado 14' }, urls: { consola: `https://crm.renaser.test/variantes/${VARIANTE.id}` } });

    // Publicar: sin páginas todavía, no; con páginas, compila para /l/<código>/v<n>/ y sube.
    expect((await app.inject({ method: 'POST', url: `/api/eventos/${evento}/crm/publicar` })).statusCode).toBe(409);
    await fs.mkdir(path.join(raiz, 'sitio', 'src', 'eventos', evento), { recursive: true });
    await fs.writeFile(path.join(raiz, 'sitio', 'src', 'eventos', evento, 'evento.json'), '{}');
    const pub = await app.inject({ method: 'POST', url: `/api/eventos/${evento}/crm/publicar` });
    expect(pub.statusCode, pub.body).toBe(200);
    // El CRM rechazó la v1 porque otra se adelantó: se volvió a compilar como v2.
    expect(subidas).toEqual([{ varianteId: VARIANTE.id, numero: 2, bytes: 13 }]);
    const paraCrm = exportados.filter(x => x.base);
    expect(paraCrm.map(x => x.base)).toEqual(['/l/a1b2c3d4/v1/', '/l/a1b2c3d4/v2/']);
    expect(paraCrm[0]).toMatchObject({ pixel: 'real', crmUrl: 'https://crm.renaser.test' });
    expect(pub.json()).toMatchObject({ numero: 2, urls: { publica: 'https://crm.renaser.test/l/a1b2c3d4/', vista: 'https://crm.renaser.test/l/a1b2c3d4/v2/?rn_vista=1' } });
    await app.close();
  });

  it('un evento nuevo desde una campaña ya sale con su código y su WhatsApp', async () => {
    const raiz = await repoTemporal();
    const { app, cola } = await appDePrueba(raiz, { crm: crmFalso().cliente, crmPublico: 'https://crm.renaser.test' });
    const m = multipart({ datos: JSON.stringify(datosEvento({ crm_variante_id: VARIANTE.id })) });
    const res = await app.inject({ method: 'POST', url: '/api/eventos', ...m });
    expect(res.statusCode, res.body).toBe(201);
    const { evento } = res.json();
    await cola.vaciar();
    const brief = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', evento, 'brief.json'), 'utf8'));
    expect(brief.seguimiento.crm_campana.codigo).toBe('a1b2c3d4');
    const panel = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', evento, 'panel.json'), 'utf8'));
    expect(panel.crm).toMatchObject({ varianteId: VARIANTE.id, eventoSlug: 'alto-rendimiento-nov' });
    await app.close();
  });
});
