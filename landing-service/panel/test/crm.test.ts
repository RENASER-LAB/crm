import path from 'node:path';
import { promises as fs } from 'node:fs';
import { describe, it, expect } from 'vitest';
import { appDePrueba, datosEvento, multipart, repoTemporal } from './ayuda.ts';
import { ErrorCrm, clienteCrm, datosDesdeCrm, medicionParaCrm, ponenteDesdeCrm, sesionesDesdeCrm, type ClienteCrm, type MedicionCrm } from '../src/crm.ts';
import { Evento, Marca } from '@rn/contratos';
import { rutasDesde } from '../src/rutas.ts';

const EVENTO = {
  id: 'ev-1', slug: 'alto-rendimiento-nov', nombre: 'Sistema de Alto Rendimiento', sede: 'Arequipa', lugar: { sede: 'Arequipa', direccion: 'Av. Ejército 101', mapsUrl: null },
  dias: [{ id: 'd1', fecha: '2099-11-14', inicio: '18:00:00', fin: '21:00:00', sede: 'Hotel Libertador', direccion: null, mapsUrl: 'https://maps.app.goo.gl/x' },
    { id: 'd2', fecha: '2099-11-21', inicio: '18:00', fin: null }],
};
const CAMPANA = { id: 'ca-1', eventoId: 'ev-1', nombre: 'Riqueza · sábado 14', codigo: 'k2m4p6r8', saludoWa: null, dias: [EVENTO.dias[0]], variantes: [{ id: '0190a1b2-0000-7000-8000-000000000001', nombre: 'Generador', codigo: 'a1b2c3d4', estado: 'ACTIVA', etiqueta: 'Sin HTML' }] };
const VARIANTE = { ...CAMPANA.variantes[0], campanaId: 'ca-1', saludoWa: 'Hola, quiero ir a Riqueza', versionVigente: null as number | null, versionAprobada: null as number | null, hallazgosAbiertos: 0, enlacePropio: null as string | null };

/** Un CRM de mentira: guarda lo que se le sube y puede rechazar la primera subida con 409. */
function crmFalso(op: { conflicto?: boolean } = {}) {
  const subidas: { varianteId: string; numero: number; bytes: number; medicion?: MedicionCrm | null }[] = [];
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
    async subirSitio(varianteId: string, numero: number, zip: Buffer, medicion?: MedicionCrm | null) {
      if (conflicto) { conflicto = false; VARIANTE.versionVigente = (VARIANTE.versionVigente ?? 0) + 1; throw new ErrorCrm(409, 'Otra subida se adelantó'); }
      subidas.push({ varianteId, numero, bytes: zip.length, medicion });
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
    expect(subidas.map(({ medicion, ...x }) => x)).toEqual([{ varianteId: VARIANTE.id, numero: 2, bytes: 13 }]);
    // Con la versión va su medición (specs/025 del CRM): el Pixel por defecto de la marca («Landings Renaser»),
    // compilado con el real, y sus etapas.
    const medicion = subidas[0].medicion!;
    expect(medicion).toMatchObject({ pixelId: '1476988044315421', modo: 'real', prefijo: brief.seguimiento.prefijo_eventos });
    expect(medicion.etapas[0]).toEqual({ nombre: 'Entró', disparador: 'entro', orden: 1, evento: `Etapa_${brief.seguimiento.prefijo_eventos}_Entro` });
    expect(medicion.etapas.map(e => e.orden)).toEqual(medicion.etapas.map((_, i) => i + 1));
    const paraCrm = exportados.filter(x => x.base);
    expect(paraCrm.map(x => x.base)).toEqual(['/l/a1b2c3d4/v1/', '/l/a1b2c3d4/v2/']);
    expect(paraCrm[0]).toMatchObject({ pixel: 'real', crmUrl: 'https://crm.renaser.test' });
    expect(pub.json()).toMatchObject({ numero: 2, urls: { publica: 'https://crm.renaser.test/l/a1b2c3d4/', vista: 'https://crm.renaser.test/l/a1b2c3d4/v2/?rn_vista=1' } });
    await app.close();
  });

  it('con «Ruta URL» en el CRM, el link de los anuncios es el del subdominio de las landings', async () => {
    VARIANTE.versionVigente = null;
    VARIANTE.enlacePropio = 'https://eventos.renaser.test/riqueza';
    try {
      const raiz = await repoTemporal();
      const { cliente } = crmFalso();
      const { app, cola } = await appDePrueba(raiz, {
        crm: cliente, crmPublico: 'https://crm.renaser.test/',
        exportar: async (evento, op = {}) => {
          if (op.salida) await fs.writeFile(path.join(op.salida, `${evento}.zip`), 'zip-de-prueba');
          return { ok: true, salida: '' };
        },
      });
      const m = multipart({ datos: JSON.stringify(datosEvento({ sesiones: [{ ciudad: 'Arequipa', lugar: 'Hotel', direccion: '', fecha: '2099-11-14', hora_inicio: '18:00', hora_fin: '21:00', hora_registro: null }] })) });
      const { evento } = (await app.inject({ method: 'POST', url: '/api/eventos', ...m })).json();
      await cola.vaciar();
      expect((await app.inject({ method: 'PUT', url: `/api/eventos/${evento}/crm`, payload: { varianteId: VARIANTE.id } })).statusCode).toBe(200);
      await fs.mkdir(path.join(raiz, 'sitio', 'src', 'eventos', evento), { recursive: true });
      await fs.writeFile(path.join(raiz, 'sitio', 'src', 'eventos', evento, 'evento.json'), '{}');

      const pub = (await app.inject({ method: 'POST', url: `/api/eventos/${evento}/crm/publicar` })).json();
      expect(pub.urls.publica).toBe('https://eventos.renaser.test/riqueza');
      expect(pub.mensaje).toContain('https://eventos.renaser.test/riqueza');
      expect(pub).not.toHaveProperty('enlacePropio');
      VARIANTE.versionAprobada = 1;
      expect((await app.inject(`/api/eventos/${evento}/crm`)).json().urls.publica).toBe('https://eventos.renaser.test/riqueza');
      await app.close();
    } finally {
      VARIANTE.enlacePropio = null;
      VARIANTE.versionAprobada = null;
    }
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

  it('crear una landing en el CRM va con su Idempotency-Key y sin borrador de la IA del CRM', async () => {
    const llamadas: { ruta: string; json: unknown; cabeceras?: Record<string, string> }[] = [];
    const cliente = { ...crmFalso().cliente, async post(ruta: string, json: unknown, cabeceras?: Record<string, string>) {
      llamadas.push({ ruta, json, cabeceras });
      return { id: 'nueva', nombre: 'Generador', codigo: 'z9y8x7w6' };
    } } as unknown as ClienteCrm;
    const { app } = await appDePrueba(await repoTemporal(), { crm: cliente });
    const res = await app.inject({ method: 'POST', url: '/api/crm/campanas/ca-1/variantes', payload: { nombre: 'Del panel' } });
    expect(res.statusCode, res.body).toBe(200);
    expect(llamadas[0]).toMatchObject({ ruta: '/api/admin/campanas/ca-1/variantes', json: { nombre: 'Del panel', prepararConIA: false } });
    expect(llamadas[0].cabeceras?.['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/);
    await app.close();
  });

  describe('una landing pedida por el CRM (specs/011 del CRM)', () => {
    const futuro = (dias: number) => new Date(Date.now() + dias * 864e5).toISOString().slice(0, 10);
    const pedido = (extra: Record<string, unknown> = {}) => ({
      crm_variante_id: VARIANTE.id, campana: 'Sistema de Alto Rendimiento', programa: 'Dos días para ordenar tu vida.',
      quien_dirige: 'kelin merma', quien_dirige_rol: 'Facilitadora',
      sesiones: [{ ciudad: 'Arequipa', lugar: 'Hotel Libertador', direccion: 'Calle Bolívar 105', mapa_url: 'https://maps.app.goo.gl/x',
        fecha: futuro(40), hora_inicio: '18:00', hora_fin: '21:00', hora_registro: '17:30' }],
      acceso: 'pagado', cupos: 40, modalidad: 'PRESENCIAL',
      planes: [{ nombre: 'Entrada', precio: 150, moneda: 'PEN', link_pago: 'https://pay.hotmart.com/x' }], ...extra,
    });

    it('quien dirige es el ponente de la marca con ese nombre; si no está, uno nuevo sin foto', async () => {
      const raiz = await repoTemporal();
      const r = rutasDesde(raiz);
      expect(await ponenteDesdeCrm(r, 'KELIN MERMA', null)).toBe('kelin');
      expect(await ponenteDesdeCrm(r, 'Kelin', null)).toBe('kelin');
      expect(await ponenteDesdeCrm(r, 'Ana Torres', 'Coach')).toBe('ana-torres');
      const marca = JSON.parse(await fs.readFile(path.join(raiz, 'marca', 'marca.json'), 'utf8'));
      expect(marca.ponentes.find((p: any) => p.id === 'ana-torres')).toMatchObject({ nombre: 'Ana Torres', cargo: 'Coach', fotos: [] });
      expect(await ponenteDesdeCrm(r, 'Ana Torres', null)).toBe('ana-torres');
      expect(await ponenteDesdeCrm(r, null, null)).toBe('kelin');
    });

    it('arma los datos con formulario corto, sin cuestionario y con lo de la campaña', () => {
      const d = datosDesdeCrm(pedido() as never, 'kelin');
      expect(d).toMatchObject({ modo: 'corto', cuestionario: null, acceso: 'pagado', cupos: 40, ponentes: ['kelin'], crm_variante_id: VARIANTE.id });
      expect(d.indicaciones).toContain('Lo dirige kelin merma (Facilitadora).');
      expect(d.planes[0]).toMatchObject({ precio: 150, link_pago: 'https://pay.hotmart.com/x' });
    });

    it('crea el evento vinculado, con fechas, lugar y precio fijos, y lo deja en la cola', async () => {
      const raiz = await repoTemporal();
      const { app, cola } = await appDePrueba(raiz, { crm: crmFalso().cliente, crmPublico: 'https://crm.renaser.test' });
      const res = await app.inject({ method: 'POST', url: '/api/crm/landings', payload: pedido() });
      expect(res.statusCode, res.body).toBe(201);
      const { evento, trabajo_id } = res.json();
      await cola.vaciar();

      const brief = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', evento, 'brief.json'), 'utf8'));
      expect(brief.sesiones[0]).toMatchObject({ lugar: 'Hotel Libertador', hora_inicio: '18:00', mapa_url: 'https://maps.app.goo.gl/x' });
      expect(brief.planes[0]).toMatchObject({ precio: 150, link_pago: 'https://pay.hotmart.com/x' });
      expect(brief.seguimiento.crm_campana.codigo).toBe('a1b2c3d4');
      const panel = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', evento, 'panel.json'), 'utf8'));
      expect(panel).toMatchObject({ origen: 'crm', crm: { varianteId: VARIANTE.id } });
      const trabajo = (await app.inject(`/api/trabajos/${trabajo_id}`)).json();
      expect(trabajo.terminado).toBe(true);

      // En el panel, sus fechas y precios no se cambian: vienen de la campaña.
      const datos = (await app.inject(`/api/eventos/${evento}/datos`)).json();
      expect(datos.fijos_del_crm).toBe(true);
      const otraFecha = { ...datos.datos, sesiones: [{ ...datos.datos.sesiones[0], fecha: futuro(50) }] };
      const put = await app.inject({ method: 'PUT', url: `/api/eventos/${evento}/datos`, payload: otraFecha });
      expect(put.json().avisos[0]).toContain('vienen de la campaña del CRM');
      const despues = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', evento, 'brief.json'), 'utf8'));
      expect(despues.sesiones[0].fecha).toBe(futuro(40));
      await app.close();
    });

    it('sin datos o sin CRM conectado lo dice en llano', async () => {
      const raiz = await repoTemporal();
      const sin = await appDePrueba(raiz, { crm: null });
      expect((await sin.app.inject({ method: 'POST', url: '/api/crm/landings', payload: pedido() })).statusCode).toBe(503);
      await sin.app.close();
      const con = await appDePrueba(raiz, { crm: crmFalso().cliente });
      const malo = await con.app.inject({ method: 'POST', url: '/api/crm/landings', payload: pedido({ sesiones: [] }) });
      expect(malo.statusCode).toBe(400);
      expect(malo.json().detalles.join()).toContain('La campaña no tiene fechas');
      await con.app.close();
    });
  });

  describe('la medición que se manda al CRM al publicar (specs/025 del CRM)', () => {
    const marca = async () => Marca.parse(JSON.parse(await fs.readFile(path.join(await repoTemporal(), 'marca', 'marca.json'), 'utf8')));
    const evento = (seguimiento: Record<string, unknown>) => Evento.parse({
      evento: 'crea-tu-reino', campana: 'Crea tu Reino', seo: { titulo: 'Crea tu Reino', descripcion: 'Crea tu Reino · Arequipa' },
      sesiones: [{ id: 'arequipa', ciudad: 'Arequipa', lugar: 'Hotel', direccion: '', fecha: '2099-11-14', hora_inicio: '18:00', hora_fin: '21:00' }],
      acceso: { tipo: 'pagado', cupos: null }, ponentes: ['kelin'], registro: { modo: 'corto' },
      planes: [{ id: 'general', nombre: 'General', precio: 100, link_pago: 'https://pay.hotmart.com/X' }], seguimiento,
    });

    it('con el Pixel real 778440021931735 y el prefijo Crea_Reino, sus etapas con el nombre que reciben Meta y el CRM', async () => {
      const m = medicionParaCrm(evento({ pixel_id: '778440021931735', prefijo_eventos: 'Crea_Reino' }), await marca(), 'real');
      expect(m.pixelId).toBe('778440021931735');
      expect(m.modo).toBe('real');
      expect(m.prefijo).toBe('Crea_Reino');
      expect(m.etapas.map(e => e.evento)).toEqual(['Etapa_Crea_Reino_Entro', 'Etapa_Crea_Reino_Vio_Ponentes', 'Etapa_Crea_Reino_Vio_Precios',
        'Etapa_Crea_Reino_Empezo_Formulario', 'Etapa_Crea_Reino_Se_Registro', 'Etapa_Crea_Reino_Toco_Pagar']);
    });

    it('compilada con el Pixel de prueba, o sin Pixel, va como «prueba»', async () => {
      expect(medicionParaCrm(evento({ pixel_id: '778440021931735' }), await marca(), 'stub').modo).toBe('prueba');
      const sinPixeles = Marca.parse({ ...(await marca()), pixels: [] });
      expect(medicionParaCrm(evento({}), sinPixeles, 'real')).toMatchObject({ pixelId: null, modo: 'prueba' });
    });

    it('el cliente la manda junto al zip, como texto JSON en «medicion»', async () => {
      let cuerpo: FormData | null = null;
      const cliente = clienteCrm('http://crm.local', { fetchImpl: (async (_url: string, init: RequestInit) => {
        cuerpo = init.body as FormData;
        return new Response('{}', { status: 201 });
      }) as unknown as typeof fetch });
      const m = medicionParaCrm(evento({ pixel_id: '778440021931735', prefijo_eventos: 'Crea_Reino' }), await marca(), 'real');
      await cliente.subirSitio('v1', 2, Buffer.from('zip'), m);
      expect(cuerpo!.get('numero')).toBe('2');
      expect(JSON.parse(String(cuerpo!.get('medicion')))).toEqual(m);
    });
  });
});
