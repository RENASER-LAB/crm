class Component extends DCLogic {
  state = Object.assign({
    sel: 'lucia', num: 'todos', filtro: 'todos', q: '', qn: '', borrador: '', panel: '', menuMsg: '', resp: '',
    grab: false, ficha: CFG.ficha, pantalla: 'lista', ver: false, aviso: '', oscuro: null, orden: 100,
    chats: [
      { id: 'lucia', nom: 'Lucía Paredes', tel: '+51 900 555 014', num: 've', est: 'espera', esp: '18 min', ven: 1380, hora: '10:41', ord: 90, nl: 2, fij: true, tono: 0, etq: ['Interesada', 'Pago por Yape'], ev: 'Taller de oratoria, 24 de enero', cal: '82 de 100' },
      { id: 'marco', nom: 'Marco Quispe', tel: '+51 900 555 027', num: 'ev', est: 'equipo', esp: '', ven: 1310, hora: '10:36', ord: 80, nl: 0, tono: 1, etq: ['Inscrito'], ev: 'Conferencia de liderazgo, 17 de enero', cal: '74 de 100' },
      { id: 'carmen', nom: 'Carmen Flores', tel: '+51 900 555 033', num: 'ev', est: 'espera', esp: '42 min', ven: 1398, hora: '10:17', ord: 75, nl: 1, tono: 2, etq: ['Inscrita'], ev: 'Conferencia de liderazgo, 17 de enero', cal: '91 de 100' },
      { id: 'ana', nom: 'Ana Belén Ríos', tel: '+51 900 555 048', num: 'co', est: 'equipo', esp: '', ven: 52, hora: 'Ayer', ord: 60, nl: 0, tono: 3, etq: ['Empresa'], ev: 'Sin evento', cal: '68 de 100' },
      { id: 'rosa', nom: 'Rosa Huamán', tel: '+51 900 555 051', num: 'ev', est: 'bot', esp: '', ven: 1290, hora: '09:58', ord: 70, nl: 0, tono: 4, etq: ['Nuevo'], ev: 'Sin evento', cal: 'Sin calificar' },
      { id: 'nuevo', nom: '+51 900 555 210', tel: 'No está en Contactos', num: 've', est: 'bot', esp: '', ven: 1240, hora: '09:12', ord: 68, nl: 0, sil: true, tono: 5, etq: [], ev: 'Sin evento', cal: 'Sin calificar' },
      { id: 'diego', nom: 'Diego Salas', tel: '+51 900 555 066', num: 'co', est: 'equipo', esp: '', ven: 0, hora: 'Lunes', ord: 50, nl: 0, tono: 1, etq: ['Empresa', 'Cotización'], ev: 'Sin evento', cal: '77 de 100' },
      { id: 'jorge', nom: 'Jorge Medina', tel: '+51 900 555 072', num: 'so', est: 'resuelta', esp: '', ven: 0, hora: 'Lunes', ord: 45, nl: 0, tono: 2, etq: ['Inscrito'], ev: 'Taller de oratoria, 24 de enero', cal: '60 de 100' },
      { id: 'pedro', nom: 'Pedro Ccori', tel: '+51 900 555 089', num: 'so', est: 'bot', esp: '', ven: 800, hora: 'Domingo', ord: 40, nl: 0, arch: true, tono: 0, etq: ['Postulante'], ev: 'Sin evento', cal: 'Sin calificar' },
    ],
    msgs: {
      lucia: [
        { id: 'l1', dia: 'Hoy', de: 'c', tipo: 'texto', t: 'Hola, vi el taller de oratoria. ¿Todavía hay cupos?', h: '10:02' },
        { id: 'l2', de: 'b', tipo: 'texto', t: 'Hola, Lucía. Sí, quedan cupos para el sábado 24 de enero. La entrada cuesta S/ 120.', h: '10:02', est: 'leido' },
        { id: 'l3', de: 'b', tipo: 'doc', t: 'Temario del taller.pdf', x: '4 páginas · 820 KB', h: '10:03', est: 'leido', reac: '👍' },
        { id: 'l4', de: 'n', tipo: 'nota', t: 'Nota interna: pidió hablar con alguien por el pago.', h: '10:23' },
        { id: 'l5', de: 'c', tipo: 'foto', t: 'Ya hice el Yape, ¿me confirman?', h: '10:24' },
        { id: 'l6', de: 'c', tipo: 'audio', x: '0:14', h: '10:41' },
      ],
      marco: [
        { id: 'm1', dia: 'Hoy', de: 'c', tipo: 'texto', t: '¿Puedo llevar a mi hermano a la conferencia?', h: '10:20' },
        { id: 'm2', de: 'e', tipo: 'texto', t: 'Claro, Marco. Solo necesito su nombre para separar la entrada.', h: '10:31', est: 'leido', cita: { q: 'Marco Quispe', t: '¿Puedo llevar a mi hermano a la conferencia?' } },
        { id: 'm3', de: 'c', tipo: 'texto', t: 'Se llama Iván Quispe', h: '10:34' },
        { id: 'm4', de: 'c', tipo: 'sticker', h: '10:34' },
        { id: 'm5', de: 'e', tipo: 'texto', t: 'Listo, los dos quedaron inscritos.', h: '10:36', est: 'entregado' },
      ],
      carmen: [
        { id: 'c1', dia: 'Hoy', de: 'c', tipo: 'texto', t: 'Me llegó el QR, pero dice otro día. ¿Me ayudan?', h: '10:15' },
        { id: 'c2', de: 'b', tipo: 'texto', t: 'Le paso tu caso a una persona del equipo. Te escribirá por aquí.', h: '10:15', est: 'leido' },
        { id: 'c3', de: 'c', tipo: 'texto', t: 'Gracias, espero', h: '10:17' },
      ],
      ana: [
        { id: 'a1', dia: 'Ayer', de: 'c', tipo: 'texto', t: '¿Me mandan la propuesta para 30 personas?', h: '11:34' },
        { id: 'a2', de: 'e', tipo: 'texto', t: 'Hola, Ana. La estamos preparando y te la envío mañana.', h: '11:50', est: 'leido' },
      ],
      rosa: [
        { id: 'r1', dia: 'Hoy', de: 'c', tipo: 'texto', t: '¿Dónde será la conferencia?', h: '09:57' },
        { id: 'r2', de: 'b', tipo: 'texto', t: 'Será en el auditorio principal, en Arequipa. ¿Quieres que te ayude a inscribirte?', h: '09:58', est: 'entregado' },
      ],
      nuevo: [
        { id: 'n1', dia: 'Hoy', de: 'c', tipo: 'texto', t: 'Buenas, información por favor', h: '09:11' },
        { id: 'n2', de: 'b', tipo: 'texto', t: 'Hola, gracias por escribir. ¿Sobre qué evento quieres información?', h: '09:12', est: 'enviado' },
      ],
      diego: [
        { id: 'd1', dia: 'Lunes', de: 'c', tipo: 'texto', t: '¿La cotización incluye los materiales?', h: '16:05' },
        { id: 'd2', de: 'e', tipo: 'texto', t: 'Sí, incluye materiales y certificados. ¿La aprobamos para enero?', h: '16:20', est: 'leido' },
      ],
      jorge: [
        { id: 'j1', dia: 'Lunes', de: 'c', tipo: 'texto', t: 'Ya pude entrar, gracias', h: '12:40' },
        { id: 'j2', de: 'e', tipo: 'texto', t: 'Qué bueno, Jorge. Aquí estamos para lo que necesites.', h: '12:42', est: 'leido' },
      ],
      pedro: [
        { id: 'p1', dia: 'Domingo', de: 'b', tipo: 'texto', t: 'Hola, Pedro. Tu prueba del puesto ya está disponible.', h: '15:53', est: 'entregado' },
      ],
    },
  }, CFG.inicio || {});

  NUMS = [
    { id: 'ev', n: 'Eventos', t: '+51 900 000 101', c: '#1d4ed8', i: 'EV' },
    { id: 've', n: 'Ventas', t: '+51 900 000 102', c: '#a84a08', i: 'VE' },
    { id: 'co', n: 'Consultoría', t: '+51 900 000 103', c: '#0b6b63', i: 'CO' },
    { id: 'so', n: 'Soporte', t: '+51 900 000 104', c: '#9d174d', i: 'SO' },
  ];
  TONOS = [['#dbe6ff', '#1e3a8a'], ['#d5f0e6', '#085041'], ['#faeada', '#7a3b06'], ['#eee3fb', '#4c1d95'], ['#f9e1ea', '#72243e'], ['#dfe5ef', '#1e293b']];
  EST = {
    espera: ['Te espera', 'var(--esp)', 'var(--espt)'], equipo: ['Equipo', 'var(--acs)', 'var(--act)'],
    bot: ['Bot', 'var(--sup2)', 'var(--tx2)'], resuelta: ['Resuelta', 'var(--okf)', 'var(--okt)'],
  };
  PLANT = [
    { id: 'seg', n: 'Retomar conversación', t: 'Hola, {n}. Queremos continuar con tu consulta. ¿Te parece si seguimos por aquí?' },
    { id: 'doc', n: 'Documento listo', t: 'Hola, {n}. Ya tenemos listo el documento que pediste. Responde a este mensaje y te lo enviamos.' },
    { id: 'rec', n: 'Recordatorio de evento', t: 'Hola, {n}. Tu evento se acerca. Responde a este mensaje si necesitas ayuda.' },
  ];
  RAPIDAS = ['Gracias por escribir. En un momento te ayudo.', 'Recibimos tu pago. Te envío tu entrada por aquí.', '¿Me confirmas tu nombre completo, por favor?'];

  avisar = (t) => { this.setState({ aviso: t, panel: '', menuMsg: '' }); clearTimeout(this.tAviso); this.tAviso = setTimeout(() => this.setState({ aviso: '' }), 2600); };
  componentWillUnmount() { clearTimeout(this.tAviso); }
  cambiar = (p, aviso) => { this.setState((s) => ({ chats: s.chats.map((c) => (c.id === s.sel ? { ...c, ...p } : c)), panel: '' })); if (aviso) this.avisar(aviso); };
  abrir = (id) => this.setState((s) => ({ sel: id, pantalla: 'chat', panel: '', menuMsg: '', resp: '', borrador: '', grab: false, chats: s.chats.map((c) => (c.id === id ? { ...c, nl: 0 } : c)) }));
  agregar = (m) => this.setState((s) => {
    const cita = s.resp ? (s.msgs[s.sel] || []).find((x) => x.id === s.resp) : null;
    const c = s.chats.find((x) => x.id === s.sel);
    const nuevo = { id: 'x' + s.orden, de: 'e', h: '10:42', est: 'enviado', ...(cita ? { cita: { q: cita.de === 'c' ? c.nom : 'Equipo', t: this.resumen(cita) } } : {}), ...m };
    return {
      orden: s.orden + 1, borrador: '', resp: '', panel: '', menuMsg: '', grab: false,
      msgs: { ...s.msgs, [s.sel]: [...s.msgs[s.sel], nuevo] },
      chats: s.chats.map((x) => (x.id === s.sel ? { ...x, est: 'equipo', esp: '', nl: 0, hora: '10:42', ord: s.orden, plant: m.tipo === 'plantilla' ? true : x.plant } : x)),
    };
  });
  resumen = (m) => ({ foto: 'Foto' + (m.t ? ': ' + m.t : ''), audio: 'Nota de voz ' + (m.x || ''), doc: m.t, sticker: 'Sticker', nota: m.t }[m.tipo] ?? m.t);
  quedan = (v) => (v >= 60 ? Math.floor(v / 60) + ' h' + (v % 60 ? ' ' + (v % 60) + ' min' : '') : v + ' min');

  renderVals() {
    const s = this.state;
    const oscuro = s.oscuro ?? this.props.oscuro ?? false;
    const num = (id) => this.NUMS.find((n) => n.id === id);
    const vivos = s.chats.filter((c) => !c.arch);
    const nl = (id) => vivos.filter((c) => (id === 'todos' || c.num === id) && c.nl).reduce((a, c) => a + c.nl, 0);
    const cambiarNum = (id) => () => this.setState({ num: id, panel: '', qn: '' });
    const decoraNum = (n) => ({ ...n, nl: nl(n.id), hayNl: nl(n.id) > 0, on: s.num === n.id, fondo: s.num === n.id ? 'var(--acs)' : 'transparent', borde: s.num === n.id ? n.c : 'transparent', chip: s.num === n.id ? n.c : 'var(--sup)', chipTx: s.num === n.id ? '#ffffff' : 'var(--tx)', chipB: s.num === n.id ? n.c : 'var(--borde)', sel: s.num === n.id ? 'true' : 'false', elegir: cambiarNum(n.id), aria: n.n + (nl(n.id) ? ', ' + nl(n.id) + ' sin leer' : '') });
    const todos = decoraNum({ id: 'todos', n: 'Todos', t: 'Todos los números', c: 'var(--ac)', i: 'Todos' });
    const q = s.q.trim().toLowerCase();
    const pasa = {
      todos: (c) => !c.arch, noleidos: (c) => !c.arch && c.nl > 0, espera: (c) => !c.arch && c.est === 'espera', equipo: (c) => !c.arch && c.est === 'equipo',
      bot: (c) => !c.arch && c.est === 'bot', resuelta: (c) => !c.arch && c.est === 'resuelta', archivados: (c) => c.arch,
    };
    const fila = (c) => {
      const m = (s.msgs[c.id] || []).filter((x) => x.tipo !== 'nota').slice(-1)[0] || { t: '' };
      const e = this.EST[c.est]; const n = num(c.num); const on = c.id === s.sel && !CFG.movil;
      return {
        ...c, ini: /^\+/.test(c.nom) ? '#' : c.nom.split(' ').slice(0, 2).map((p) => p[0]).join(''), avF: this.TONOS[c.tono][0], avT: this.TONOS[c.tono][1],
        previa: (m.de === 'b' ? 'Bot: ' : '') + this.resumen(m), mio: m.de === 'e', chk: m.est === 'leido' ? 'var(--leido)' : 'var(--tx2)',
        numN: n.n, numC: n.c, verNum: s.num === 'todos', estT: c.est === 'espera' ? 'Espera ' + c.esp : e[0], estF: e[1], estC: e[2], esEspera: c.est === 'espera', esBot: c.est === 'bot',
        cerrada: c.ven <= 0, porVencer: c.ven > 0 && c.ven <= 120, queda: 'Quedan ' + this.quedan(c.ven), hayNl: c.nl > 0, pesoH: c.nl ? '600' : '400', colH: c.nl ? 'var(--act)' : 'var(--tx2)',
        fondo: on ? 'var(--acs)' : 'transparent', actual: on ? 'true' : 'false', abrir: () => this.abrir(c.id),
      };
    };
    const base = s.chats.filter((c) => (s.num === 'todos' || c.num === s.num) && (!q || c.nom.toLowerCase().includes(q) || c.tel.replace(/\s/g, '').includes(q.replace(/\s/g, '')) || (s.msgs[c.id] || []).some((m) => (m.t || '').toLowerCase().includes(q))));
    const orden = (a, b) => (b.fij ? 1 : 0) - (a.fij ? 1 : 0) || b.ord - a.ord;
    const lista = base.filter(pasa[s.filtro] || pasa.todos).sort(orden).map(fila);
    const cuenta = (f) => base.filter(pasa[f]).length;
    const filtro = (id, t, icono) => ({ id, t, n: cuenta(id), hayN: (id === 'noleidos' || id === 'espera') && cuenta(id) > 0, on: s.filtro === id ? 'true' : 'false', f: s.filtro === id ? 'var(--acs)' : 'transparent', b: s.filtro === id ? 'var(--ac)' : 'var(--borde)', c: s.filtro === id ? 'var(--act)' : 'var(--tx)', barra: s.filtro === id ? 'var(--ac)' : 'transparent', tabC: s.filtro === id ? 'var(--act)' : 'var(--tx2)', ['es_' + id]: true, ir: () => this.setState({ filtro: id, pantalla: 'lista' }) });
    const vivas = base.filter((c) => !c.arch);
    const secciones = [
      { t: 'Te esperan', f: (c) => c.est === 'espera' }, { t: 'Por vencer', f: (c) => c.est === 'equipo' && c.ven > 0 && c.ven <= 120 },
      { t: 'Con el equipo', f: (c) => c.est === 'equipo' && !(c.ven > 0 && c.ven <= 120) }, { t: 'Con el bot', f: (c) => c.est === 'bot' }, { t: 'Resueltas', f: (c) => c.est === 'resuelta' },
    ].map((x) => ({ t: x.t, items: vivas.filter(x.f).sort(orden).map(fila) })).filter((x) => x.items.length).map((x) => ({ ...x, n: x.items.length, urge: x.t === 'Te esperan' ? 'var(--espt)' : 'var(--tx2)' }));

    const c0 = s.chats.find((c) => c.id === s.sel); const c = fila(c0); const n = num(c.num);
    const msgs = (s.msgs[s.sel] || []).map((m) => {
      const mio = m.de !== 'c'; const st = m.tipo === 'sticker';
      const menu = (p, extra) => () => { this.setState((z) => ({ menuMsg: '', ...(p ? { msgs: { ...z.msgs, [z.sel]: z.msgs[z.sel].map((k) => (k.id === m.id ? { ...k, ...p } : k)) } } : {}), ...(extra || {}) })); };
      return {
        ...m, lado: mio ? 'flex-end' : 'flex-start', dir: mio ? 'row-reverse' : 'row', fondo: st ? 'transparent' : mio ? 'var(--out)' : 'var(--in)', sombra: st ? 'none' : '0 1px 1px rgb(15 27 61 / 0.12)',
        radio: mio ? '14px 14px 4px 14px' : '14px 14px 14px 4px', esNota: m.tipo === 'nota', esGlobo: m.tipo !== 'nota', foto: m.tipo === 'foto', audio: m.tipo === 'audio', doc: m.tipo === 'doc', sticker: st,
        plantilla: m.tipo === 'plantilla', conTexto: !!m.t && m.tipo !== 'doc' && m.tipo !== 'nota', autor: m.de === 'b' ? 'Bot' : '', hayAutor: m.de === 'b', hayCita: !!m.cita, citaQ: m.cita?.q, citaT: m.cita?.t,
        hayEst: mio && !!m.est, doble: m.est === 'leido' || m.est === 'entregado', simple: m.est === 'enviado', chk: m.est === 'leido' ? 'var(--leido)' : 'var(--tx2)', estT: { leido: 'Leído', entregado: 'Entregado', enviado: 'Enviado' }[m.est],
        margen: m.reac ? '14px' : '0px', hayReac: !!m.reac, abierto: s.menuMsg === m.id, abrirMenu: () => this.setState({ menuMsg: s.menuMsg === m.id ? '' : m.id, panel: '' }), verFoto: () => this.setState({ ver: true }),
        reacciones: ['👍', '❤️', '😂', '😮', '🙏'].map((e) => ({ e, aria: 'Reaccionar con ' + e, poner: menu({ reac: m.reac === e ? '' : e }) })),
        responder: menu(null, { resp: m.id }), destacar: menu({ dest: !m.dest }), dest: !!m.dest, destT: m.dest ? 'Quitar destacado' : 'Destacar', reenviar: () => this.avisar('Se abrirá la lista de chats para reenviarlo.'), copiar: () => this.avisar('Mensaje copiado.'),
      };
    });
    const cita = s.resp ? msgs.find((m) => m.id === s.resp) : null;
    const abre = (p) => () => this.setState({ panel: s.panel === p ? '' : p, menuMsg: '', qn: '' });
    const nombre = /^\+/.test(c.nom) ? 'qué tal' : c.nom.split(' ')[0];
    const cerrada = c0.ven <= 0; const texto = s.borrador; const rapida = texto.startsWith('/');
    const enviar = () => { const t = this.state.borrador.trim(); if (t && !t.startsWith('/')) this.agregar({ tipo: 'texto', t }); };
    return {
      tema: oscuro ? 'conv oscuro' : 'conv claro', oscuro, claro: !oscuro, temaT: oscuro ? 'Usar modo claro' : 'Usar modo oscuro', cambiarTema: () => this.setState({ oscuro: !oscuro }),
      todos, numeros: this.NUMS.map(decoraNum), numerosB: this.NUMS.map(decoraNum).filter((x) => (x.n + x.t).toLowerCase().includes(s.qn.toLowerCase())), numActual: s.num === 'todos' ? 'Todos los números' : num(s.num).n, numTel: s.num === 'todos' ? '4 números conectados' : num(s.num).t, numColor: s.num === 'todos' ? 'var(--ac)' : num(s.num).c, totalNl: nl('todos'),
      qn: s.qn, buscarNum: (e) => this.setState({ qn: e.target.value }), q: s.q, buscar: (e) => this.setState({ q: e.target.value }),
      filtros: [filtro('todos', 'Todos'), filtro('noleidos', 'No leídos'), filtro('espera', 'Te esperan'), filtro('bot', 'Bot')],
      tabs: CFG.v === 'C' ? [filtro('todos', 'Todo'), filtro('espera', 'Te esperan'), filtro('equipo', 'Equipo'), filtro('bot', 'Bot')] : [filtro('todos', 'Chats'), filtro('espera', 'Te esperan'), filtro('archivados', 'Archivados')],
      chats: lista, vacia: lista.length === 0, secciones, porSecciones: s.filtro === 'todos', plana: s.filtro !== 'todos', sinSecciones: secciones.length === 0, nArch: s.chats.filter((x) => x.arch).length, hayArch: s.filtro === 'todos' && s.chats.some((x) => x.arch), enArch: s.filtro === 'archivados', verArch: () => this.setState({ filtro: 'archivados' }), salirArch: () => this.setState({ filtro: 'todos' }),
      c, numN: n.n, numT: n.t, numC: n.c, mensajes: msgs, etiquetas: c0.etq.map((t) => ({ t })), hayEtq: c0.etq.length > 0,
      esBot: c.est === 'bot', noBot: c.est !== 'bot', botOn: c.est === 'bot' ? 'true' : 'false', eqOn: c.est !== 'bot' ? 'true' : 'false', segB: c.est === 'bot' ? 'var(--sup)' : 'transparent', segE: c.est !== 'bot' ? 'var(--sup)' : 'transparent', segBs: c.est === 'bot' ? '0 1px 3px rgb(15 27 61 / .2)' : 'none', segEs: c.est !== 'bot' ? '0 1px 3px rgb(15 27 61 / .2)' : 'none',
      estadoT: { espera: 'Te espera hace ' + c.esp + '.', equipo: 'Equipo. El bot está en pausa.', bot: 'Bot. Si escribes, pasa al equipo.', resuelta: 'Resuelta. Te avisamos si escribe.' }[c.est],
      alBot: () => this.cambiar({ est: 'bot', esp: '' }, 'El bot vuelve a atender este chat.'), alEquipo: () => this.cambiar({ est: 'equipo', esp: '' }, 'Ahora lo atiende el equipo.'), resolver: () => this.cambiar({ est: 'resuelta', esp: '' }, 'Chat resuelto.'),
      fijar: () => this.cambiar({ fij: !c0.fij }, c0.fij ? 'Chat desfijado.' : 'Chat fijado arriba.'), fijarT: c0.fij ? 'Desfijar' : 'Fijar arriba', silenciar: () => this.cambiar({ sil: !c0.sil }, c0.sil ? 'Avisos activados.' : 'Chat silenciado.'), silT: c0.sil ? 'Activar avisos' : 'Silenciar', archivar: () => { this.cambiar({ arch: !c0.arch }, c0.arch ? 'Chat desarchivado.' : 'Chat archivado.'); this.setState({ pantalla: 'lista' }); }, archT: c0.arch ? 'Desarchivar' : 'Archivar', noLeido: () => { this.cambiar({ nl: 1 }, 'Marcado como no leído.'); this.setState({ pantalla: 'lista' }); },
      abierta: !cerrada, cerrada, cerradaSinP: cerrada && !c0.plant, cerradaConP: cerrada && !!c0.plant, porVencer: c.porVencer, quedaT: cerrada ? 'Solo plantillas' : 'Quedan ' + this.quedan(c0.ven), relojC: cerrada || c.porVencer ? 'var(--espt)' : 'var(--tx2)', relojF: cerrada || c.porVencer ? 'var(--esp)' : 'transparent', pctVentana: Math.round((c0.ven / 1440) * 100) + '%',
      borrador: texto, escribir: (e) => this.setState({ borrador: e.target.value, panel: '' }), tecla: (e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); enviar(); } }, enviar, conTexto: !!texto.trim(), sinTexto: !texto.trim(),
      rapidas: this.RAPIDAS.map((t) => ({ t, poner: () => this.setState({ borrador: t, panel: '' }) })), verRapidas: rapida || s.panel === 'rapidas', abreRapidas: abre('rapidas'),
      hayCita: !!cita, citaQ: cita ? (cita.de === 'c' ? c.nom : 'Equipo') : '', citaT: cita ? this.resumen(cita) : '', quitarCita: () => this.setState({ resp: '' }),
      grabando: s.grab && !cerrada, escribiendo: !s.grab && !cerrada, grabar: () => this.setState({ grab: true, panel: '' }), descartar: () => this.setState({ grab: false }), enviarAudio: () => this.agregar({ tipo: 'audio', x: '0:07' }),
      pAdj: s.panel === 'adj', pMenu: s.panel === 'menu', pNum: s.panel === 'num', pPlant: s.panel === 'plant', pStick: s.panel === 'stick', adjuntar: abre('adj'), abreMenu: abre('menu'), abreNum: abre('num'), abrePlant: abre('plant'), abreStick: abre('stick'), cierraPanel: () => this.setState({ panel: '' }),
      mandaFoto: () => this.agregar({ tipo: 'foto', t: '' }), mandaDoc: () => this.agregar({ tipo: 'doc', t: 'Propuesta 30 personas.pdf', x: '6 páginas · 1,2 MB' }), mandaSticker: () => this.agregar({ tipo: 'sticker' }), camara: () => this.avisar('En el celular se abrirá la cámara.'), contacto: () => this.avisar('Podrás elegir un contacto del CRM.'), ubicacion: () => this.avisar('Podrás enviar la dirección del evento.'),
      plantillas: this.PLANT.map((p) => ({ n: p.n, t: p.t.replace('{n}', nombre), usar: () => this.agregar({ tipo: 'plantilla', t: p.t.replace('{n}', nombre), est: 'enviado' }) })),
      ficha: s.ficha, sinFicha: !s.ficha, alternaFicha: () => this.setState({ ficha: !s.ficha, panel: '' }), subirFoto: () => this.avisar('Podrás subir una foto para este contacto.'), programar: () => this.avisar('Podrás programar un seguimiento.'),
      enLista: s.pantalla === 'lista', enChat: s.pantalla === 'chat', enFicha: s.pantalla === 'ficha', irLista: () => this.setState({ pantalla: 'lista', panel: '', menuMsg: '' }), irChat: () => this.setState({ pantalla: 'chat' }), irFicha: () => this.setState({ pantalla: 'ficha', panel: '' }),
      ver: s.ver, cerrarVer: () => this.setState({ ver: false }), aviso: s.aviso, hayAviso: !!s.aviso,
    };
  }
}
