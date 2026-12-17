import re, json, datetime, os
OUT='project'
P={
'chat':'<path d="M4 5h16v11H9l-5 4z"/>','buscar':'<circle cx="11" cy="11" r="6.5"/><path d="m16 16 4.5 4.5"/>','mas':'<path d="M12 5v14M5 12h14"/>',
'puntos':'<circle cx="12" cy="5" r="1.4" fill="currentColor"/><circle cx="12" cy="12" r="1.4" fill="currentColor"/><circle cx="12" cy="19" r="1.4" fill="currentColor"/>',
'abajo':'<path d="m6 9 6 6 6-6"/>','atras':'<path d="m15 5-7 7 7 7"/>','cerrar':'<path d="M6 6l12 12M18 6 6 18"/>','enviar':'<path d="M4 12 20 4l-5 16-3.5-6.5z"/>',
'mic':'<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3"/>','sticker':'<path d="M20 13V7a3 3 0 0 0-3-3H7a3 3 0 0 0-3 3v10a3 3 0 0 0 3 3h6z"/><path d="M13 20c0-5 2-7 7-7M9 9.5v.5M14.5 9.5v.5M8.8 13.5c1 1 2.2 1.4 3.6 1.2"/>',
'pin':'<path d="M9 4h6l-1 6 3 3H7l3-3zM12 13v7"/>','mudo':'<path d="M6 16V11a6 6 0 0 1 9.5-4.9M18 11v5l1.5 2H8M10 21h4M4 4l16 16"/>','archivo':'<path d="M4 4h16v4H4zM5.5 8v12h13V8M10 12h4"/>',
'bot':'<rect x="4.5" y="8" width="15" height="11" rx="3"/><path d="M12 4v4M9 13v1M15 13v1"/>','gente':'<circle cx="9" cy="8" r="3.5"/><path d="M3 20c0-4 2.5-6 6-6s6 2 6 6M16 5a3.5 3.5 0 0 1 0 6.5M17.5 14.5c2.3.7 3.5 2.5 3.5 5.5"/>',
'reloj':'<circle cx="12" cy="12" r="8.5"/><path d="M12 7v5.2l3.3 2"/>','info':'<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5M12 7.8v.4"/>','foto':'<rect x="3.5" y="5" width="17" height="14" rx="2.5"/><circle cx="9" cy="10" r="1.6"/><path d="m4.5 17 5-4 3.5 2.5 3-3 4 4"/>',
'camara':'<path d="M4 8h3.5L9 5.5h6L16.5 8H20v11H4z"/><circle cx="12" cy="13" r="3.2"/>','doc':'<path d="M6 3.5h8l4 4v13H6z"/><path d="M14 3.5v4h4M9 12h6M9 15.5h6"/>','persona':'<circle cx="12" cy="8" r="4"/><path d="M4.5 20.5c.5-4.5 3.5-6.5 7.5-6.5s7 2 7.500 6.500"/>',
'lugar':'<path d="M12 21s6.500-6 6.500-11a6.500 6.500 0 0 0-13 0c0 5 6.500 11 6.500 11z"/><circle cx="12" cy="10" r="2.300"/>','plantilla':'<rect x="4" y="4" width="16" height="16" rx="2.5"/><path d="M8 9h8M8 12.500h8M8 16h4"/>',
'play':'<path d="M8 5.500v13l10.500-6.500z" fill="currentColor"/>','basura':'<path d="M5 7h14M10 4h4M7 7l1 13h8l1-13"/>','rayo':'<path d="M13 3 5.500 13.500H11L10 21l8-11h-5.500z"/>','luna':'<path d="M19.500 14A8 8 0 0 1 10 4.500 8 8 0 1 0 19.500 14z"/>','sol':'<circle cx="12" cy="12" r="4"/><path d="M12 3v2M12 19v2M3 12h2M19 12h2M5.600 5.600 7 7M17 17l1.400 1.400M18.400 5.600 17 7M7 17l-1.400 1.400"/>',
'casa':'<path d="M4 11 12 4l8 7v9h-5v-5H9v5H4z"/>','pago':'<rect x="3.500" y="6" width="17" height="12" rx="2"/><path d="M3.500 10h17M7 14.500h3"/>','estrella':'<path d="m12 4 2.400 5 5.600.7-4.100 3.800 1.100 5.500L12 16.300 7 19l1.100-5.500L4 9.700 9.600 9z"/>','ok':'<path d="m5 12.500 4.500 4.500L19 7.500"/>','calendario':'<rect x="4" y="5.500" width="16" height="14.500" rx="2"/><path d="M4 10h16M8.500 3.500v4M15.500 3.500v4"/>',
'compartir':'<path d="M12 15V4M8 7.500 12 4l4 3.500M7 11H5v9h14v-9h-2"/>','masrec':'<rect x="4.500" y="4.500" width="15" height="15" rx="3"/><path d="M12 8.500v7M8.500 12h7"/>','campana':'<path d="M6 16v-5a6 6 0 0 1 12 0v5l1.500 2h-15zM10 21h4"/>'}
def ic(n,s=22,extra=''): return f'<svg aria-hidden="true" width="{s}" height="{s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" style="flex: none; {extra}">{P[n]}</svg>'
def chk(col,doble): 
    d='M1.500 8.500 5 12l7-8M8 11l1 1 7-8' if doble else 'M3 8.500 6.500 12l7-8'
    return f'<svg aria-hidden="true" width="17" height="15" viewBox="0 0 18 16" fill="none" stroke="{col}" stroke-width="1.700" stroke-linecap="round" stroke-linejoin="round" style="flex: none"><path d="{d}"/></svg>'
SALA='<svg role="img" aria-label="Foto de un comprobante de pago" viewBox="0 0 260 170" style="display: block; width: 100%; height: auto; border-radius: 10px"><rect width="260" height="170" fill="#5b2a86"/><rect x="62" y="14" width="136" height="168" rx="10" fill="#ffffff"/><circle cx="130" cy="44" r="14" fill="#12a594"/><path d="m123 44 5 5 9-10" stroke="#fff" stroke-width="3" fill="none" stroke-linecap="round"/><rect x="88" y="70" width="84" height="9" rx="4" fill="#2b1745"/><rect x="100" y="87" width="60" height="16" rx="5" fill="#5b2a86"/><rect x="80" y="116" width="100" height="6" rx="3" fill="#cfc7da"/><rect x="80" y="130" width="72" height="6" rx="3" fill="#cfc7da"/><rect x="80" y="144" width="88" height="6" rx="3" fill="#cfc7da"/></svg>'
STK='<svg role="img" aria-label="Sticker de una mano con el pulgar arriba" width="116" height="116" viewBox="0 0 120 120"><path d="M34 54h16l12-30c9 0 13 6 11 15l-3 13h21c8 0 11 7 8 13l-9 28c-2 6-6 8-11 8H50l-5-4H34z" fill="#ffc531" stroke="#ffffff" stroke-width="10" stroke-linejoin="round"/><path d="M34 54h16l12-30c9 0 13 6 11 15l-3 13h21c8 0 11 7 8 13l-9 28c-2 6-6 8-11 8H50l-5-4H34z" fill="#ffc531" stroke="#7a3b06" stroke-width="3" stroke-linejoin="round"/><rect x="20" y="50" width="17" height="50" rx="5" fill="#1d4ed8"/></svg>'
ONDA='<svg aria-hidden="true" viewBox="0 0 150 28" width="150" height="28" stroke="currentColor" stroke-width="2.500" stroke-linecap="round" style="min-width: 0; flex: 0 1 150px"><path d="M3 12v4M9 9v10M15 5v18M21 10v8M27 7v14M33 3v22M39 9v10M45 12v4M51 8v12M57 4v20M63 10v8M69 6v16M75 11v6M81 8v12M87 3v22M93 9v10M99 12v4M105 7v14M111 10v8M117 5v18M123 9v10M129 12v4M135 10v8M141 12v4"/></svg>'

TEMAS={
'A':dict(c=dict(bg='#f0f3f0',sup='#ffffff',sup2='#eef2ee',borde='#dde4de',tx='#10201a',tx2='#51625a',ac='#0f7a3d',sac='#ffffff',acs='#dff3e6',act='#0b6431',out='#d8f5dc',**{'in':'#ffffff'},hilo='#e9efe8'),
         o=dict(bg='#0c1512',sup='#121e19',sup2='#1b2a23',borde='#26382f',tx='#e8f1ec',tx2='#a9bbb1',ac='#1f9d57',sac='#06150d',acs='#173a27',act='#7fe0a5',out='#14512f',**{'in':'#1d2b25'},hilo='#0c1512')),
'B':dict(c=dict(bg='#f4f6fb',sup='#ffffff',sup2='#eef1f8',borde='#dfe4ef',tx='#0f172a',tx2='#4b5a70',ac='#1d4ed8',sac='#ffffff',acs='#e6edff',act='#1d4ed8',out='#dbe6ff',**{'in':'#ffffff'},hilo='#edf1f9'),
         o=dict(bg='#0b1120',sup='#121a2e',sup2='#1a2540',borde='#263556',tx='#e8edf6',tx2='#b0bdd3',ac='#2f5fe0',sac='#ffffff',acs='#1c2a52',act='#9dbbff',out='#22408a',**{'in':'#1a2540'},hilo='#0b1120')),
'C':dict(c=dict(bg='#f3f5f6',sup='#ffffff',sup2='#edf1f2',borde='#dbe2e4',tx='#12211f',tx2='#4e605f',ac='#0b6b63',sac='#ffffff',acs='#dcf0ed',act='#095851',out='#d4efe9',**{'in':'#ffffff'},hilo='#eaeff0'),
         o=dict(bg='#0b1416',sup='#131f22',sup2='#1b2a2e',borde='#29393e',tx='#e7f0f0',tx2='#a9babc',ac='#2aa093',sac='#04130f',acs='#15393a',act='#83ded2',out='#12504a',**{'in':'#1b2a2e'},hilo='#0b1416'))}
COM_C=dict(esp='#fdebc8',espt='#7d3f04',okf='#dcf5e3',okt='#146c32',leido='#1a66c9',nota='#fff6d6',notat='#6b4a05',mal='#b42318')
COM_O=dict(esp='#47320d',espt='#f5c878',okf='#163a26',okt='#8fe0ad',leido='#7db8ff',nota='#3a300f',notat='#f2dc97',mal='#ff9d90')
def css(v):
    f=lambda d:';'.join(f'--{k}:{x}' for k,x in d.items())
    return f'''<link href="https://fonts.googleapis.com/css2?family=Geist:wght@400;500;600;700&display=swap" rel="stylesheet">
<style>
body{{margin:0}}
a{{color:#1d4ed8}}a:hover{{color:#163fae}}
.conv{{font-family:Geist,system-ui,sans-serif;font-size:16px;line-height:1.4}}
.claro{{{f(TEMAS[v]['c'])};{f(COM_C)};color-scheme:light}}
.oscuro{{{f(TEMAS[v]['o'])};{f(COM_O)};color-scheme:dark}}
.conv button{{font:inherit;color:inherit;cursor:pointer}}
.conv input{{font:inherit;color:inherit}}
.conv button:focus-visible,.conv input:focus-visible{{outline:2px solid var(--ac);outline-offset:-2px}}
.conv ::placeholder{{color:var(--tx2);opacity:1}}
</style>'''
BI='display: inline-flex; align-items: center; justify-content: center; width: 44px; height: 44px; flex: none; border: 0; border-radius: 22px; background: transparent; color: var(--tx2)'
def bi(n,accion,label,extra='',s=22): return f'<button type="button" aria-label="{label}" title="{label}" onClick="{{{{{accion}}}}}" style="{BI}; {extra}">{ic(n,s)}</button>'
def av(o='x',s=48): return f'<span aria-hidden="true" style="display: inline-flex; align-items: center; justify-content: center; width: {s}px; height: {s}px; flex: none; border-radius: {s//2}px; background: {{{{{o}.avF}}}}; color: {{{{{o}.avT}}}}; font-weight: 600; font-size: {round(s*.36)}px">{{{{{o}.ini}}}}</span>'
PREST='display: inline-flex; align-items: center; gap: 5px; padding: 2px 9px; border-radius: 10px; font-size: 13px; font-weight: 600; white-space: nowrap'

def fila(v,mov):
    punto='' if v=='B' else '<span style="width: 8px; height: 8px; border-radius: 4px; background: {{x.numC}}"></span>'
    tagnum='<sc-if value="{{x.verNum}}"><span style="display: inline-flex; align-items: center; gap: 5px; font-size: 13px; color: var(--tx2); white-space: nowrap">'+punto+'{{x.numN}}</span></sc-if>'
    estado={
     'A':f'<sc-if value="{{{{x.esEspera}}}}"><span style="{PREST}; background: {{{{x.estF}}}}; color: {{{{x.estC}}}}">{{{{x.estT}}}}</span></sc-if><sc-if value="{{{{x.esBot}}}}"><span style="{PREST}; padding: 2px 0; font-weight: 400; color: var(--tx2)">{ic("bot",16)}Bot</span></sc-if>',
     'B':f'<span style="{PREST}; background: {{{{x.estF}}}}; color: {{{{x.estC}}}}">{{{{x.estT}}}}</span>',
     'C':f'<sc-if value="{{{{x.esEspera}}}}"><span style="{PREST}; background: {{{{x.estF}}}}; color: {{{{x.estC}}}}">{ic("reloj",15)}{{{{x.estT}}}}</span></sc-if>'}[v]
    venc=f'<sc-if value="{{{{x.porVencer}}}}"><span style="{PREST}; background: var(--esp); color: var(--espt)">{{{{x.queda}}}}</span></sc-if>'
    franja='<span aria-hidden="true" style="width: 5px; align-self: stretch; border-radius: 3px; background: {{x.numC}}; flex: none"></span>' if v=='B' else ''
    pad='10px 16px' if mov else '10px 14px'
    return f'''<button type="button" aria-current="{{{{x.actual}}}}" onClick="{{{{x.abrir}}}}" style="display: flex; align-items: center; gap: 12px; width: 100%; box-sizing: border-box; padding: {pad}; border: 0; border-bottom: 1px solid var(--borde); background: {{{{x.fondo}}}}; text-align: left">
{franja}{av('x',50 if mov else 46)}
<span style="display: flex; flex-direction: column; gap: 3px; flex: 1; min-width: 0">
<span style="display: flex; align-items: baseline; gap: 8px"><span style="flex: 1; min-width: 0; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap">{{{{x.nom}}}}</span><span style="font-size: 13px; color: {{{{x.colH}}}}; font-weight: {{{{x.pesoH}}}}">{{{{x.hora}}}}</span></span>
<span style="display: flex; align-items: center; gap: 6px; color: var(--tx2); font-size: 15px"><sc-if value="{{{{x.mio}}}}">{chk('{{x.chk}}',True)}</sc-if><span style="flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap">{{{{x.previa}}}}</span><sc-if value="{{{{x.sil}}}}">{ic('mudo',17)}</sc-if><sc-if value="{{{{x.fij}}}}">{ic('pin',17)}</sc-if><sc-if value="{{{{x.hayNl}}}}"><span aria-label="{{{{x.nl}}}} sin leer" style="min-width: 22px; height: 22px; box-sizing: border-box; padding: 0 6px; border-radius: 11px; background: var(--ac); color: var(--sac); font-size: 13px; font-weight: 700; line-height: 22px; text-align: center">{{{{x.nl}}}}</span></sc-if></span>
<span style="display: flex; align-items: center; gap: 10px; min-height: 22px">{tagnum}{estado}{venc}</span>
</span></button>'''

def lista(v,mov):
    vacia='<sc-if value="{{vacia}}" hint-placeholder-val="{{ false }}"><p style="margin: 0; padding: 32px 24px; color: var(--tx2); text-align: center">No hay chats aquí. Prueba con otro filtro u otro número.</p></sc-if>'
    f=fila(v,mov)
    if v=='C':
        sec=f'''<sc-if value="{{{{porSecciones}}}}"><sc-for list="{{{{secciones}}}}" as="g" hint-placeholder-count="3"><section><h2 style="margin: 0; padding: 14px 16px 6px; font-size: 14px; font-weight: 600; color: {{{{g.urge}}}}">{{{{g.t}}}} ({{{{g.n}}}})</h2><sc-for list="{{{{g.items}}}}" as="x">{f}</sc-for></section></sc-for><sc-if value="{{{{sinSecciones}}}}" hint-placeholder-val="{{{{ false }}}}"><p style="margin: 0; padding: 32px 24px; color: var(--tx2); text-align: center">No hay chats en este número.</p></sc-if></sc-if>
<sc-if value="{{{{plana}}}}" hint-placeholder-val="{{{{ false }}}}"><sc-for list="{{{{chats}}}}" as="x">{f}</sc-for>{vacia}</sc-if>'''
        return f'<div style="flex: 1; min-height: 0; overflow-y: auto">{sec}</div>'
    arch=f'''<sc-if value="{{{{hayArch}}}}"><button type="button" onClick="{{{{verArch}}}}" style="display: flex; align-items: center; gap: 14px; width: 100%; min-height: 46px; padding: 8px 18px; border: 0; border-bottom: 1px solid var(--borde); background: transparent; text-align: left; font-weight: 500; color: var(--tx2)">{ic('archivo')}<span style="flex: 1">Archivados</span><span>{{{{nArch}}}}</span></button></sc-if><sc-if value="{{{{enArch}}}}" hint-placeholder-val="{{{{ false }}}}"><button type="button" onClick="{{{{salirArch}}}}" style="display: flex; align-items: center; gap: 10px; width: 100%; min-height: 46px; padding: 8px 14px; border: 0; border-bottom: 1px solid var(--borde); background: transparent; text-align: left; font-weight: 600">{ic('atras')}Archivados</button></sc-if>'''
    return f'<div style="flex: 1; min-height: 0; overflow-y: auto">{arch}<sc-for list="{{{{chats}}}}" as="x" hint-placeholder-count="6">{f}</sc-for>{vacia}</div>'

BUSCAR=f'''<label style="display: flex; align-items: center; gap: 10px; height: 44px; padding: 0 14px; border-radius: 22px; background: var(--sup2); color: var(--tx2)">{ic('buscar',20)}<input id="buscar" type="search" value="{{{{q}}}}" onChange="{{{{buscar}}}}" aria-label="Buscar por nombre, teléfono o mensaje" placeholder="Buscar nombre, teléfono o mensaje" style="flex: 1; min-width: 0; height: 100%; border: 0; outline: 0; background: transparent; color: var(--tx)"></label>'''
CHIPS='''<div role="group" aria-label="Filtrar chats" style="display: flex; gap: 6px; overflow-x: auto; scrollbar-width: none"><sc-for list="{{filtros}}" as="f" hint-placeholder-count="5"><button type="button" aria-pressed="{{f.on}}" onClick="{{f.ir}}" style="flex: none; display: inline-flex; align-items: center; gap: 6px; height: @@Hpx; padding: 0 @@Ppx; border: 1px solid {{f.b}}; border-radius: 22px; background: {{f.f}}; color: {{f.c}}; font-size: @@Fpx; font-weight: 500; white-space: nowrap">{{f.t}}<sc-if value="{{f.hayN}}"><span style="font-weight: 700">{{f.n}}</span></sc-if></button></sc-for></div>'''
def chips(m): return CHIPS.replace('@@H','44' if m else '36').replace('@@P','13' if m else '11').replace('@@F','15' if m else '14')
def numlista(mov):
    return f'''<label style="display: flex; align-items: center; gap: 10px; height: 44px; margin: 4px 12px 8px; padding: 0 14px; border-radius: 22px; background: var(--sup2); color: var(--tx2)">{ic('buscar',20)}<input id="buscar-numero" value="{{{{qn}}}}" onChange="{{{{buscarNum}}}}" aria-label="Buscar número" placeholder="Buscar número" style="flex: 1; min-width: 0; height: 100%; border: 0; outline: 0; background: transparent; color: var(--tx)"></label>
<button type="button" aria-pressed="{{{{todos.sel}}}}" onClick="{{{{todos.elegir}}}}" style="display: flex; align-items: center; gap: 12px; width: 100%; min-height: 56px; padding: 8px 16px; border: 0; background: {{{{todos.fondo}}}}; text-align: left"><span style="display: inline-flex; align-items: center; justify-content: center; width: 38px; height: 38px; border-radius: 12px; background: var(--ac); color: var(--sac)">{ic('chat',20)}</span><span style="flex: 1; font-weight: 600">Todos los números</span><sc-if value="{{{{todos.hayNl}}}}"><span style="font-weight: 700; color: var(--act)">{{{{todos.nl}}}}</span></sc-if></button>
<sc-for list="{{{{numerosB}}}}" as="k" hint-placeholder-count="4"><button type="button" aria-pressed="{{{{k.sel}}}}" onClick="{{{{k.elegir}}}}" style="display: flex; align-items: center; gap: 12px; width: 100%; min-height: 56px; padding: 8px 16px; border: 0; background: {{{{k.fondo}}}}; text-align: left"><span aria-hidden="true" style="display: inline-flex; align-items: center; justify-content: center; width: 38px; height: 38px; border-radius: 12px; background: {{{{k.c}}}}; color: #ffffff; font-size: 14px; font-weight: 700">{{{{k.i}}}}</span><span style="display: flex; flex-direction: column; flex: 1"><span style="font-weight: 600">{{{{k.n}}}}</span><span style="font-size: 14px; color: var(--tx2)">{{{{k.t}}}}</span></span><sc-if value="{{{{k.hayNl}}}}"><span style="font-weight: 700; color: var(--act)">{{{{k.nl}}}}</span></sc-if></button></sc-for>'''
def numboton(): return f'''<button type="button" aria-label="Cambiar de número. Ahora: {{{{numActual}}}}" onClick="{{{{abreNum}}}}" style="display: flex; align-items: center; gap: 10px; min-height: 44px; padding: 4px 8px; margin-left: -8px; border: 0; border-radius: 12px; background: transparent; text-align: left; min-width: 0; flex: 1"><span aria-hidden="true" style="width: 12px; height: 12px; flex: none; border-radius: 6px; background: {{{{numColor}}}}"></span><span style="display: flex; flex-direction: column; min-width: 0"><span style="display: inline-flex; align-items: center; gap: 4px; font-size: 19px; font-weight: 700; line-height: 1.2; white-space: nowrap">{{{{numActual}}}}{ic('abajo',20)}</span><span style="font-size: 14px; color: var(--tx2); white-space: nowrap">{{{{numTel}}}}</span></span></button>'''
HOJA_FONDO='<button type="button" aria-label="Cerrar" onClick="{{cierraPanel}}" style="position: absolute; inset: 0; z-index: 5; border: 0; background: rgb(8 14 24 / 0.45)"></button>'
def hoja(cond,titulo,cuerpo): return f'''<sc-if value="{{{{{cond}}}}}" hint-placeholder-val="{{{{ false }}}}">{HOJA_FONDO}<div role="dialog" aria-label="{titulo}" style="position: absolute; left: 0; right: 0; bottom: 0; z-index: 6; max-height: 76%; overflow-y: auto; padding: 8px 0 22px; border-radius: 22px 22px 0 0; background: var(--sup)"><div style="display: flex; align-items: center; padding: 2px 8px 4px 18px"><h2 style="flex: 1; margin: 0; font-size: 18px">{titulo}</h2>{bi('cerrar','cierraPanel','Cerrar')}</div>{cuerpo}</div></sc-if>'''
def flota(cond,pos,cuerpo,w=280): return f'<sc-if value="{{{{{cond}}}}}" hint-placeholder-val="{{{{ false }}}}"><div style="position: absolute; {pos}; z-index: 6; width: {w}px; padding: 8px 0; border: 1px solid var(--borde); border-radius: 16px; background: var(--sup); box-shadow: 0 16px 40px -10px rgb(8 14 24 / 0.4)">{cuerpo}</div></sc-if>'
def item(n,acc,t,col=''): return f'<button type="button" onClick="{{{{{acc}}}}}" style="display: flex; align-items: center; gap: 14px; width: 100%; min-height: 46px; padding: 8px 18px; border: 0; background: transparent; text-align: left; {col}">{ic(n)}{t}</button>'
MENU=lambda: ('<sc-if value="{{noBot}}">'+item('bot','alBot','Devolver al bot')+'</sc-if><sc-if value="{{esBot}}" hint-placeholder-val="{{ false }}">'+item('gente','alEquipo','Atender yo')+'</sc-if>'+item('ok','resolver','Resolver')+item('pin','fijar','{{fijarT}}')+item('mudo','silenciar','{{silT}}')+item('chat','noLeido','Marcar como no leído')+item('archivo','archivar','{{archT}}'))
def adj(): 
    o=[('foto','mandaFoto','Fotos y videos'),('camara','camara','Cámara'),('doc','mandaDoc','Documento'),('persona','contacto','Contacto'),('lugar','ubicacion','Ubicación'),('plantilla','abrePlant','Plantilla')]
    return o
ADJ_D=lambda: ''.join(item(*x) for x in adj())
ADJ_M=lambda: '<div style="display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px 8px; padding: 12px 16px">'+''.join(f'<button type="button" onClick="{{{{{a}}}}}" style="display: flex; flex-direction: column; align-items: center; gap: 8px; padding: 8px 0; border: 0; background: transparent; font-size: 15px"><span style="display: inline-flex; align-items: center; justify-content: center; width: 56px; height: 56px; border-radius: 18px; background: var(--acs); color: var(--act)">{ic(n,26)}</span>{t}</button>' for n,a,t in adj())+'</div>'
PLANT=f'''<p style="margin: 0; padding: 0 18px 10px; font-size: 15px; color: var(--tx2)">Aprobadas por WhatsApp. Cada envío tiene costo.</p><div style="display: flex; flex-direction: column; gap: 10px; padding: 0 16px 8px"><sc-for list="{{{{plantillas}}}}" as="p" hint-placeholder-count="3"><div style="display: flex; flex-direction: column; gap: 8px; padding: 14px; border-radius: 14px; background: var(--sup2)"><span style="font-weight: 600">{{{{p.n}}}}</span><span style="font-size: 15px; color: var(--tx2)">{{{{p.t}}}}</span><button type="button" onClick="{{{{p.usar}}}}" style="align-self: flex-start; min-height: 44px; padding: 0 18px; border: 0; border-radius: 22px; background: var(--ac); color: var(--sac); font-weight: 600">Enviar esta plantilla</button></div></sc-for></div>'''
STICK=f'''<div style="display: flex; gap: 10px; align-items: center; padding: 10px 18px"><button type="button" aria-label="Enviar sticker de pulgar arriba" onClick="{{{{mandaSticker}}}}" style="border: 0; padding: 6px; border-radius: 14px; background: var(--sup2)">{STK.replace('width="116" height="116"','width="84" height="84"')}</button><span style="color: var(--tx2); font-size: 15px">Aquí estarán los stickers del equipo y los emojis.</span></div>'''

def burbujas(v,mov):
    mx='272px' if mov else '500px'
    bt=BI.replace('44px; height: 44px','36px; height: 44px')
    return f'''<sc-for list="{{{{mensajes}}}}" as="m" hint-placeholder-count="5">
<div style="display: flex; flex-direction: column; align-items: {{{{m.lado}}}}; margin-bottom: {{{{m.margen}}}}">
<sc-if value="{{{{m.dia}}}}"><span style="align-self: center; margin: 4px 0 10px; padding: 4px 12px; border-radius: 10px; background: var(--sup); color: var(--tx2); font-size: 14px">{{{{m.dia}}}}</span></sc-if>
<sc-if value="{{{{m.esNota}}}}"><span style="align-self: center; max-width: 90%; padding: 8px 14px; border-radius: 12px; background: var(--nota); color: var(--notat); font-size: 15px">{{{{m.t}}}}</span></sc-if>
<sc-if value="{{{{m.esGlobo}}}}"><div style="display: flex; flex-direction: {{{{m.dir}}}}; align-items: center; max-width: 100%">
<div style="position: relative; box-sizing: border-box; max-width: {mx}; min-width: 92px; padding: 8px 12px 7px; border-radius: {{{{m.radio}}}}; background: {{{{m.fondo}}}}; box-shadow: {{{{m.sombra}}}}; display: flex; flex-direction: column; gap: 4px">
<sc-if value="{{{{m.hayAutor}}}}"><span style="display: inline-flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 600; color: var(--act)">{ic('bot',15)}{{{{m.autor}}}}</span></sc-if>
<sc-if value="{{{{m.plantilla}}}}" hint-placeholder-val="{{{{ false }}}}"><span style="display: inline-flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 600; color: var(--act)">{ic('plantilla',15)}Plantilla</span></sc-if>
<sc-if value="{{{{m.hayCita}}}}" hint-placeholder-val="{{{{ false }}}}"><span style="display: flex; flex-direction: column; padding: 7px 10px; border-radius: 9px; background: rgb(120 140 150 / 0.16); font-size: 14px"><b style="color: var(--act)">{{{{m.citaQ}}}}</b><span>{{{{m.citaT}}}}</span></span></sc-if>
<sc-if value="{{{{m.foto}}}}" hint-placeholder-val="{{{{ false }}}}"><button type="button" aria-label="Ampliar foto" onClick="{{{{m.verFoto}}}}" style="display: block; width: 240px; max-width: 100%; margin: -2px -6px 2px; padding: 0; border: 0; background: transparent">{SALA}</button></sc-if>
<sc-if value="{{{{m.audio}}}}" hint-placeholder-val="{{{{ false }}}}"><span style="display: flex; align-items: center; gap: 10px; color: var(--act)"><button type="button" aria-label="Escuchar nota de voz" style="{BI}; background: var(--ac); color: var(--sac)">{ic('play',20)}</button>{ONDA}<span style="font-size: 14px; color: var(--tx2)">{{{{m.x}}}}</span></span></sc-if>
<sc-if value="{{{{m.doc}}}}" hint-placeholder-val="{{{{ false }}}}"><span style="display: flex; align-items: center; gap: 12px; min-width: 222px; padding: 6px 4px"><span style="display: inline-flex; align-items: center; justify-content: center; width: 42px; height: 46px; border-radius: 9px; background: #b42318; color: #ffffff">{ic('doc',24)}</span><span style="display: flex; flex-direction: column"><span style="font-weight: 600; overflow-wrap: break-word">{{{{m.t}}}}</span><span style="font-size: 14px; color: var(--tx2); white-space: nowrap">{{{{m.x}}}}</span></span></span></sc-if>
<sc-if value="{{{{m.sticker}}}}" hint-placeholder-val="{{{{ false }}}}">{STK}</sc-if>
<span style="display: flex; flex-wrap: wrap; align-items: flex-end; justify-content: flex-end; column-gap: 12px"><sc-if value="{{{{m.conTexto}}}}"><span style="flex: 1 1 auto; min-width: 0; overflow-wrap: anywhere">{{{{m.t}}}}</span></sc-if>
<span style="display: flex; align-items: center; gap: 4px; font-size: 13px; color: var(--tx2)"><sc-if value="{{{{m.dest}}}}" hint-placeholder-val="{{{{ false }}}}">{ic('estrella',14)}</sc-if>{{{{m.h}}}}<sc-if value="{{{{m.hayEst}}}}"><span title="{{{{m.estT}}}}" style="display: inline-flex"><sc-if value="{{{{m.doble}}}}">{chk('{{m.chk}}',True)}</sc-if><sc-if value="{{{{m.simple}}}}" hint-placeholder-val="{{{{ false }}}}">{chk('{{m.chk}}',False)}</sc-if></span></sc-if></span></span>
<sc-if value="{{{{m.hayReac}}}}" hint-placeholder-val="{{{{ false }}}}"><span aria-label="Reacción" style="position: absolute; left: 10px; bottom: -17px; padding: 1px 8px; border: 1px solid var(--borde); border-radius: 13px; background: var(--sup); font-size: 15px">{{{{m.reac}}}}</span></sc-if>
</div>
<button type="button" aria-label="Opciones del mensaje" aria-expanded="{{{{m.abierto}}}}" onClick="{{{{m.abrirMenu}}}}" style="{bt}; opacity: 0.75">{ic('abajo',18)}</button></div></sc-if>
<sc-if value="{{{{m.abierto}}}}" hint-placeholder-val="{{{{ false }}}}"><div style="width: 270px; margin-top: 8px; padding: 6px 0; border: 1px solid var(--borde); border-radius: 16px; background: var(--sup); box-shadow: 0 12px 30px -10px rgb(8 14 24 / 0.35)"><div style="display: flex; justify-content: space-around; padding: 2px 8px 6px; border-bottom: 1px solid var(--borde)"><sc-for list="{{{{m.reacciones}}}}" as="r" hint-placeholder-count="5"><button type="button" aria-label="{{{{r.aria}}}}" onClick="{{{{r.poner}}}}" style="{BI}; font-size: 22px">{{{{r.e}}}}</button></sc-for></div>{item('atras','m.responder','Responder')}{item('enviar','m.reenviar','Reenviar')}{item('estrella','m.destacar','{{m.destT}}')}{item('doc','m.copiar','Copiar')}</div></sc-if>
</div></sc-for>'''

def compositor(v,mov):
    pm='10px 8px 18px' if mov else '10px 14px 14px'
    ar='' if mov else flota('pAdj','left: 12px; bottom: calc(100% + 8px)',ADJ_D())+flota('pStick','left: 60px; bottom: calc(100% + 8px)',STICK,330)+flota('pPlant','left: 12px; bottom: calc(100% + 8px); max-height: 620px; overflow-y: auto','<h2 style="margin: 0; padding: 8px 18px 2px; font-size: 18px">Elige una plantilla</h2>'+PLANT,430)
    ray='' if mov else bi('rayo','abreRapidas','Respuestas rápidas')
    return f'''<footer style="position: relative; display: flex; flex-direction: column; gap: 8px; padding: {pm}; border-top: 1px solid var(--borde); background: var(--sup)">{ar}
<sc-if value="{{{{verRapidas}}}}" hint-placeholder-val="{{{{ false }}}}"><div style="display: flex; flex-direction: column; border-radius: 14px; background: var(--sup2)"><span style="padding: 10px 16px 2px; font-size: 14px; color: var(--tx2)">Respuestas rápidas</span><sc-for list="{{{{rapidas}}}}" as="r" hint-placeholder-count="3"><button type="button" onClick="{{{{r.poner}}}}" style="min-height: 44px; padding: 8px 16px; border: 0; background: transparent; text-align: left">{{{{r.t}}}}</button></sc-for></div></sc-if>
<sc-if value="{{{{hayCita}}}}" hint-placeholder-val="{{{{ false }}}}"><div style="display: flex; align-items: center; gap: 8px; padding: 6px 4px 6px 14px; border-radius: 12px; background: var(--sup2)"><span style="display: flex; flex-direction: column; flex: 1; min-width: 0; font-size: 15px"><b style="color: var(--act)">{{{{citaQ}}}}</b><span style="overflow: hidden; text-overflow: ellipsis; white-space: nowrap">{{{{citaT}}}}</span></span>{bi('cerrar','quitarCita','Quitar cita')}</div></sc-if>
<sc-if value="{{{{porVencer}}}}" hint-placeholder-val="{{{{ false }}}}"><div style="display: flex; align-items: center; gap: 10px; padding: 9px 14px; border-radius: 12px; background: var(--esp); color: var(--espt); font-size: 15px">{ic('reloj',20)}<span><b>{{{{quedaT}}}}</b> para escribir con normalidad.</span></div></sc-if>
<sc-if value="{{{{cerradaSinP}}}}" hint-placeholder-val="{{{{ false }}}}"><div style="display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 14px 16px; border-radius: 14px; background: var(--esp); color: var(--espt)">{ic('reloj',24)}<span style="display: flex; flex-direction: column; flex: 1 1 200px"><b>Pasaron 24 horas desde su último mensaje</b><span style="font-size: 15px">WhatsApp solo permite enviarle una plantilla. Cuando responda, podrás escribirle otra vez.</span></span><button type="button" onClick="{{{{abrePlant}}}}" style="flex: {'1 1 100%' if mov else 'none'}; min-height: 46px; padding: 0 20px; border: 0; border-radius: 23px; background: var(--ac); color: var(--sac); font-weight: 600">Elegir plantilla</button></div></sc-if>
<sc-if value="{{{{cerradaConP}}}}" hint-placeholder-val="{{{{ false }}}}"><div style="display: flex; align-items: center; gap: 12px; padding: 14px 16px; border-radius: 14px; background: var(--sup2)">{ic('ok',24)}<span style="display: flex; flex-direction: column"><b>Plantilla enviada</b><span style="font-size: 15px; color: var(--tx2)">Cuando {{{{c.nom}}}} responda, se abrirá el chat por 24 horas.</span></span></div></sc-if>
<sc-if value="{{{{grabando}}}}" hint-placeholder-val="{{{{ false }}}}"><div style="display: flex; align-items: center; gap: 10px">{bi('basura','descartar','Descartar nota de voz','color: var(--mal)')}<span style="display: flex; align-items: center; gap: 10px; flex: 1; min-width: 0; height: 48px; padding: 0 16px; border-radius: 24px; background: var(--sup2); color: var(--act)"><span style="width: 10px; height: 10px; border-radius: 5px; background: var(--mal)"></span><span style="color: var(--tx)">0:07</span>{ONDA}</span>{bi('enviar','enviarAudio','Enviar nota de voz','width: 48px; height: 48px; border-radius: 24px; background: var(--ac); color: var(--sac)')}</div></sc-if>
<sc-if value="{{{{escribiendo}}}}"><div style="display: flex; align-items: center; gap: {'2px' if mov else '4px'}">{bi('mas','adjuntar','Adjuntar','',25)}{'' if mov else bi('sticker','abreStick','Stickers y emojis')}{ray}<span style="display: flex; align-items: center; flex: 1; min-width: 0; height: 48px; padding: 0 {'2px' if mov else '18px'} 0 18px; border-radius: 24px; background: var(--sup2)"><input id="mensaje" autocomplete="off" aria-label="Escribe un mensaje" placeholder="{'Mensaje' if mov else 'Escribe un mensaje o / para respuestas rápidas'}" value="{{{{borrador}}}}" onChange="{{{{escribir}}}}" onKeyDown="{{{{tecla}}}}" style="flex: 1; min-width: 0; height: 100%; border: 0; outline: 0; background: transparent">{bi('sticker','abreStick','Stickers y emojis') if mov else ''}</span><span style="width: 6px"></span><sc-if value="{{{{conTexto}}}}" hint-placeholder-val="{{{{ false }}}}">{bi('enviar','enviar','Enviar','width: 48px; height: 48px; border-radius: 24px; background: var(--ac); color: var(--sac)')}</sc-if><sc-if value="{{{{sinTexto}}}}">{bi('mic','grabar','Grabar nota de voz','width: 48px; height: 48px; border-radius: 24px; background: var(--ac); color: var(--sac)')}</sc-if></div></sc-if>
</footer>'''
VENT=f'<span style="{PREST}; font-weight: 500; background: {{{{relojF}}}}; color: {{{{relojC}}}}">{ic("reloj",16)}{{{{quedaT}}}}</span>'
def seg(full=False): 
    w='flex: 1; ' if full else ''
    return f'''<div role="group" aria-label="Quién atiende" style="display: flex; padding: 4px; border-radius: 24px; background: var(--sup2)"><button type="button" aria-pressed="{{{{botOn}}}}" onClick="{{{{alBot}}}}" style="{w}display: inline-flex; align-items: center; justify-content: center; gap: 7px; height: 40px; padding: 0 16px; border: 0; border-radius: 20px; background: {{{{segB}}}}; box-shadow: {{{{segBs}}}}; font-weight: 600; font-size: 15px">{ic('bot',19)}Bot</button><button type="button" aria-pressed="{{{{eqOn}}}}" onClick="{{{{alEquipo}}}}" style="{w}display: inline-flex; align-items: center; justify-content: center; gap: 7px; height: 40px; padding: 0 16px; border: 0; border-radius: 20px; background: {{{{segE}}}}; box-shadow: {{{{segEs}}}}; font-weight: 600; font-size: 15px">{ic('gente',19)}Equipo</button></div>'''
def cab(v,mov):
    quien=f'''<button type="button" aria-label="Ver ficha de {{{{c.nom}}}}" onClick="{{{{{'irFicha' if mov else 'alternaFicha'}}}}}" style="display: flex; align-items: center; gap: 11px; flex: 1; min-width: 0; min-height: 48px; padding: 2px 4px; border: 0; border-radius: 12px; background: transparent; text-align: left">{av('c',42)}<span style="display: flex; flex-direction: column; min-width: 0"><span style="font-weight: 600; font-size: 17px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap">{{{{c.nom}}}}</span><span style="display: inline-flex; align-items: center; gap: 6px; font-size: 14px; color: var(--tx2); white-space: nowrap"><span aria-hidden="true" style="width: 8px; height: 8px; border-radius: 4px; background: {{{{numC}}}}"></span>{{{{numN}}}}{'' if mov else ' · {{numT}}'}</span></span></button>'''
    menu='' if mov else flota('pMenu','right: 14px; top: calc(100% + 4px)',MENU())
    izq=bi('atras','irLista','Volver a los chats','',26) if mov else ''
    der='' if mov else (VENT+(seg() if v=='B' else ''))
    arriba=f'border-top: 5px solid {{{{numC}}}};' if v=='B' and mov else ''
    h=f'''<header style="position: relative; display: flex; align-items: center; gap: {'2px' if mov else '10px'}; min-height: 64px; padding: 6px {'4px' if mov else '14px'}; box-sizing: border-box; {arriba} border-bottom: 1px solid var(--borde); background: var(--sup)">{izq}{quien}{der}{bi('puntos','abreMenu','Opciones del chat')}{menu}</header>'''
    if v=='B' and mov: h+=f'<div style="display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 6px 12px; border-bottom: 1px solid var(--borde); background: var(--sup)">{seg()}{VENT}</div>'
    if v=='A' or (v=='C' and mov): h+=f'''<div style="display: flex; align-items: center; gap: 10px; min-height: 44px; padding: 4px {'6px 4px 14px' if mov else '10px 4px 18px'}; border-bottom: 1px solid var(--borde); background: var(--sup); font-size: 15px; color: var(--tx2)"><span style="flex: 1">{{{{estadoT}}}}</span><sc-if value="{{{{noBot}}}}"><button type="button" onClick="{{{{alBot}}}}" style="min-height: 44px; padding: 0 12px; border: 0; background: transparent; color: var(--act); font-weight: 600; white-space: nowrap">Devolver al bot</button></sc-if></div>'''
    return h
def hilo(v,mov):
    pad='14px 12px' if mov else '20px 44px'
    return f'''{cab(v,mov)}<div style="flex: 1; min-height: 0; overflow-y: auto; display: flex; flex-direction: column-reverse; background: var(--hilo)"><div style="display: flex; flex-direction: column; gap: 8px; padding: {pad}">{burbujas(v,mov)}</div></div>{compositor(v,mov)}'''

def ficha(v,mov):
    tit='margin: 0; font-size: 15px; font-weight: 600; color: var(--tx2)'
    dato=lambda a,b:f'<div style="display: flex; justify-content: space-between; gap: 16px"><dt style="color: var(--tx2)">{a}</dt><dd style="margin: 0; text-align: right; font-weight: 500">{b}</dd></div>'
    b2='display: inline-flex; align-items: center; justify-content: center; gap: 8px; min-height: 46px; padding: 0 16px; border-radius: 23px; font-weight: 600'
    acc=''
    if v=='C': acc=f'''<section style="display: flex; flex-direction: column; gap: 12px; padding: 16px; border-radius: 16px; background: var(--sup2)"><h3 style="{tit}">Quién atiende</h3><div style="display: flex; flex-direction: column; background: var(--sup); border-radius: 24px">{seg(True)}</div><span style="font-size: 15px">{{{{estadoT}}}}</span><h3 style="{tit}">Tiempo para responder</h3><span aria-hidden="true" style="display: block; height: 8px; border-radius: 4px; background: var(--borde)"><span style="display: block; width: {{{{pctVentana}}}}; height: 8px; border-radius: 4px; background: var(--ac)"></span></span><span style="font-weight: 600">{{{{quedaT}}}}</span><button type="button" onClick="{{{{resolver}}}}" style="{b2}; border: 0; background: var(--ac); color: var(--sac)">{ic('ok',20)}Resolver chat</button></section>'''
    cier=bi('atras','irChat','Volver al chat','',26) if mov else bi('cerrar','alternaFicha','Cerrar ficha')
    return f'''<header style="display: flex; align-items: center; gap: 4px; min-height: 64px; box-sizing: border-box; padding: 6px {'4px' if mov else '8px 6px 18px'}; border-bottom: 1px solid var(--borde)">{cier if mov else ''}<h2 style="flex: 1; margin: 0; font-size: 17px">Ficha del contacto</h2>{'' if mov else cier}</header>
<div style="flex: 1; min-height: 0; overflow-y: auto; display: flex; flex-direction: column; gap: 20px; padding: 20px 18px">
<div style="display: flex; flex-direction: column; align-items: center; gap: 6px; text-align: center">{av('c',88)}<span style="font-size: 20px; font-weight: 700">{{{{c.nom}}}}</span><span style="color: var(--tx2)">{{{{c.tel}}}}</span><button type="button" onClick="{{{{subirFoto}}}}" style="min-height: 44px; padding: 0 12px; border: 0; background: transparent; color: var(--act); font-weight: 600">Subir foto</button></div>
{acc}<sc-if value="{{{{hayEtq}}}}"><section style="display: flex; flex-direction: column; gap: 10px"><h3 style="{tit}">Etiquetas</h3><div style="display: flex; flex-wrap: wrap; gap: 8px"><sc-for list="{{{{etiquetas}}}}" as="t" hint-placeholder-count="2"><span style="padding: 4px 12px; border-radius: 14px; background: var(--acs); color: var(--act); font-size: 15px; font-weight: 500">{{{{t.t}}}}</span></sc-for></div></section></sc-if>
<section style="display: flex; flex-direction: column; gap: 10px"><h3 style="{tit}">Datos</h3><dl style="display: flex; flex-direction: column; gap: 9px; margin: 0; font-size: 15px">{dato('Evento','{{c.ev}}')}{dato('Calificación','{{c.cal}}')}{dato('Escribe a','{{numN}}')}</dl></section>
<section style="display: flex; flex-direction: column; gap: 10px"><h3 style="{tit}">Archivos del chat</h3><div style="display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px"><span style="display: flex; align-items: center; justify-content: center; aspect-ratio: 1; border-radius: 12px; background: var(--sup2); color: var(--tx2)">{ic('foto',26)}</span><span style="display: flex; align-items: center; justify-content: center; aspect-ratio: 1; border-radius: 12px; background: var(--sup2); color: var(--tx2)">{ic('doc',26)}</span><span style="display: flex; align-items: center; justify-content: center; aspect-ratio: 1; border-radius: 12px; background: var(--sup2); color: var(--tx2)">{ic('mic',26)}</span></div></section>
<button type="button" onClick="{{{{programar}}}}" style="{b2}; border: 1px solid var(--borde); background: transparent">{ic('calendario',20)}Programar seguimiento</button></div>'''

def comunes(): return f'''<sc-if value="{{{{ver}}}}" hint-placeholder-val="{{{{ false }}}}"><div role="dialog" aria-label="Foto" style="position: absolute; inset: 0; z-index: 9; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 16px; padding: 20px; box-sizing: border-box; background: rgb(6 10 18 / 0.9); color: #ffffff"><div style="width: 100%; max-width: 620px">{SALA}</div><button type="button" onClick="{{{{cerrarVer}}}}" style="min-height: 46px; padding: 0 22px; border: 1px solid #ffffff; border-radius: 23px; background: transparent; color: #ffffff; font-weight: 600">Cerrar</button></div></sc-if>
<sc-if value="{{{{hayAviso}}}}" hint-placeholder-val="{{{{ false }}}}"><div role="status" style="position: absolute; left: 50%; top: 78px; z-index: 10; transform: translateX(-50%); width: max-content; max-width: 86%; box-sizing: border-box; padding: 11px 18px; border-radius: 22px; background: var(--tx); color: var(--sup); font-size: 15px; font-weight: 500">{{{{aviso}}}}</div></sc-if>'''
def tema(): return f'<sc-if value="{{{{claro}}}}">{bi("luna","cambiarTema","Usar modo oscuro")}</sc-if><sc-if value="{{{{oscuro}}}}" hint-placeholder-val="{{{{ false }}}}">{bi("sol","cambiarTema","Usar modo claro")}</sc-if>'
def crm():
    i=lambda n,t,on=False:f'<span title="{t}" style="display: inline-flex; align-items: center; justify-content: center; width: 44px; height: 44px; border-radius: 12px; {"background: #2f5fe0; color: #ffffff" if on else "color: #b9c5da"}">{ic(n)}</span>'
    return f'<nav aria-label="Menú del CRM" style="display: flex; flex-direction: column; align-items: center; gap: 8px; width: 64px; flex: none; padding: 14px 0; box-sizing: border-box; background: #0f1b3d">{i("casa","Inicio")}{i("chat","Conversaciones",True)}{i("pago","Pagos por validar")}{i("calendario","Eventos")}{i("gente","Contactos")}</nav>'
COL='display: flex; flex-direction: column; min-height: 0;'
def escritorio(v):
    if v=='B':
        riel=f'''<nav aria-label="Números de WhatsApp" style="{COL} width: 104px; flex: none; gap: 4px; padding: 10px 8px; box-sizing: border-box; overflow-y: auto; border-right: 1px solid var(--borde); background: var(--bg)"><button type="button" aria-pressed="{{{{todos.sel}}}}" onClick="{{{{todos.elegir}}}}" style="position: relative; display: flex; flex-direction: column; align-items: center; gap: 5px; padding: 8px 2px; border: 0; border-radius: 14px; background: {{{{todos.fondo}}}}; font-size: 14px; font-weight: 500"><span style="display: inline-flex; align-items: center; justify-content: center; width: 48px; height: 48px; border-radius: 16px; background: var(--ac); color: var(--sac)">{ic('chat',24)}</span>Todos</button><sc-for list="{{{{numeros}}}}" as="k" hint-placeholder-count="4"><button type="button" aria-label="{{{{k.aria}}}}" aria-pressed="{{{{k.sel}}}}" onClick="{{{{k.elegir}}}}" style="position: relative; display: flex; flex-direction: column; align-items: center; gap: 5px; padding: 8px 2px; border: 0; border-radius: 14px; background: {{{{k.fondo}}}}; font-size: 14px; font-weight: 500"><span style="display: inline-flex; align-items: center; justify-content: center; width: 48px; height: 48px; border-radius: 16px; background: {{{{k.c}}}}; color: #ffffff; font-weight: 700">{{{{k.i}}}}</span>{{{{k.n}}}}<sc-if value="{{{{k.hayNl}}}}"><span aria-hidden="true" style="position: absolute; top: 3px; right: 12px; min-width: 22px; height: 22px; box-sizing: border-box; padding: 0 5px; border: 2px solid var(--bg); border-radius: 11px; background: #b42318; color: #ffffff; font-size: 12px; font-weight: 700; line-height: 18px; text-align: center">{{{{k.nl}}}}</span></sc-if></button></sc-for></nav>'''
        cabl=f'<div style="display: flex; align-items: center"><span style="display: flex; flex-direction: column; flex: 1; min-width: 0"><h1 style="margin: 0; font-size: 20px; line-height: 1.2">{{{{numActual}}}}</h1><span style="font-size: 14px; color: var(--tx2)">{{{{numTel}}}}</span></span>{tema()}</div>'
    else:
        riel=''
        cabl=f'<div style="position: relative; display: flex; align-items: center">{numboton()}{tema()}{flota("pNum","left: -4px; top: calc(100% + 6px)",numlista(False),330)}</div>'
    if v=='C':
        tabs='''<div role="group" aria-label="Filtrar chats" style="display: flex; margin: 0 -14px -12px; padding: 0 6px"><sc-for list="{{tabs}}" as="f" hint-placeholder-count="4"><button type="button" aria-pressed="{{f.on}}" onClick="{{f.ir}}" style="flex: 1 1 auto; min-height: 44px; padding: 0 6px; border: 0; border-bottom: 3px solid {{f.barra}}; background: transparent; color: {{f.tabC}}; font-size: 15px; font-weight: 600; white-space: nowrap">{{f.t}} <sc-if value="{{f.hayN}}"><span>({{f.n}})</span></sc-if></button></sc-for></div>'''
    else: tabs=chips(False)
    izq=f'''<section aria-label="Chats" style="{COL} width: {376 if v!='C' else 392}px; flex: none; border-right: 1px solid var(--borde); background: var(--sup)"><div style="position: relative; z-index: 4; display: flex; flex-direction: column; gap: 12px; padding: 12px 14px; border-bottom: 1px solid var(--borde)">{cabl}{BUSCAR}{tabs}</div>{lista(v,False)}</section>'''
    return f'''<div style="display: flex; height: 100vh; min-height: 620px; min-width: 1120px; background: var(--bg); color: var(--tx); position: relative; overflow: hidden">{crm()}{riel}{izq}
<section aria-label="Chat abierto" style="{COL} flex: 1; min-width: 0">{hilo(v,False)}</section>
<sc-if value="{{{{ficha}}}}" hint-placeholder-val="{{{{ {'true' if v=='C' else 'false'} }}}}"><aside aria-label="Ficha del contacto" style="{COL} width: 320px; flex: none; border-left: 1px solid var(--borde); background: var(--sup)">{ficha(v,False)}</aside></sc-if>{comunes()}</div>'''
def movil(v):
    if v=='B':
        cab1=f'''<div style="display: flex; align-items: center; padding: 8px 6px 0 16px"><h1 style="flex: 1; margin: 0; font-size: 25px">Chats</h1>{tema()}</div><div role="group" aria-label="Números de WhatsApp" style="display: flex; gap: 8px; overflow-x: auto; scrollbar-width: none; padding: 2px 16px"><button type="button" aria-pressed="{{{{todos.sel}}}}" onClick="{{{{todos.elegir}}}}" style="flex: none; height: 48px; padding: 0 18px; border: 1px solid {{{{todos.chipB}}}}; border-radius: 16px; background: {{{{todos.chip}}}}; color: {{{{todos.chipTx}}}}; font-weight: 600">Todos</button><sc-for list="{{{{numeros}}}}" as="k" hint-placeholder-count="4"><button type="button" aria-label="{{{{k.aria}}}}" aria-pressed="{{{{k.sel}}}}" onClick="{{{{k.elegir}}}}" style="flex: none; display: inline-flex; align-items: center; gap: 8px; height: 48px; padding: 0 16px 0 12px; border: 1px solid {{{{k.chipB}}}}; border-radius: 16px; background: {{{{k.chip}}}}; color: {{{{k.chipTx}}}}; font-weight: 600"><span aria-hidden="true" style="width: 12px; height: 12px; border: 2px solid #ffffff; box-sizing: border-box; border-radius: 6px; background: {{{{k.c}}}}"></span>{{{{k.n}}}}<sc-if value="{{{{k.hayNl}}}}"><span style="font-weight: 700">{{{{k.nl}}}}</span></sc-if></button></sc-for></div>'''
        ch=chips(True); pie=''
    else:
        cab1=f'<div style="display: flex; align-items: center; padding: 8px 6px 0 16px">{numboton()}{tema()}</div>'
        ch=chips(True) if v=='A' else ''
        ico=[('todos','chat'),('espera','reloj'),('equipo','gente'),('bot','bot')] if v=='C' else [('todos','chat'),('espera','reloj'),('archivados','archivo')]
        icos=''.join(f'<sc-if value="{{{{f.es_{i}}}}}">{ic(n,24)}</sc-if>' for i,n in ico)
        pie=f'''<nav aria-label="Secciones" style="display: flex; padding: 6px 4px 14px; border-top: 1px solid var(--borde); background: var(--sup)"><sc-for list="{{{{tabs}}}}" as="f" hint-placeholder-count="{len(ico)}"><button type="button" aria-pressed="{{{{f.on}}}}" onClick="{{{{f.ir}}}}" style="position: relative; flex: 1; display: flex; flex-direction: column; align-items: center; gap: 3px; min-height: 52px; padding: 4px 0; border: 0; background: transparent; color: {{{{f.tabC}}}}; font-size: 14px; font-weight: 600">{icos}{{{{f.t}}}}<sc-if value="{{{{f.hayN}}}}"><span aria-hidden="true" style="position: absolute; top: 0; left: calc(50% + 8px); min-width: 20px; height: 20px; box-sizing: border-box; padding: 0 5px; border-radius: 10px; background: #b42318; color: #ffffff; font-size: 12px; font-weight: 700; line-height: 20px; text-align: center">{{{{f.n}}}}</span></sc-if></button></sc-for></nav>'''
    pant=f'''<sc-if value="{{{{enLista}}}}"><section aria-label="Chats" style="{COL} flex: 1; background: var(--sup)"><div style="display: flex; flex-direction: column; gap: 10px; padding-bottom: 12px; border-bottom: 1px solid var(--borde)">{cab1}<div style="padding: 0 16px">{BUSCAR}</div>{'<div style="padding: 0 0 0 16px">'+ch+'</div>' if ch else ''}</div>{lista(v,True)}{pie}</section>{hoja('pNum','Números',numlista(True)) if v!='B' else ''}</sc-if>
<sc-if value="{{{{enChat}}}}" hint-placeholder-val="{{{{ false }}}}"><section aria-label="Chat abierto" style="{COL} flex: 1">{hilo(v,True)}</section>{hoja('pMenu','Opciones del chat',MENU())}{hoja('pAdj','Adjuntar',ADJ_M())}{hoja('pStick','Stickers y emojis',STICK)}{hoja('pPlant','Elige una plantilla',PLANT)}</sc-if>
<sc-if value="{{{{enFicha}}}}" hint-placeholder-val="{{{{ false }}}}"><section aria-label="Ficha" style="{COL} flex: 1; background: var(--sup)">{ficha(v,True)}</section></sc-if>'''
    return f'<div style="position: relative; display: flex; flex-direction: column; width: 390px; height: 844px; box-sizing: border-box; overflow: hidden; background: var(--bg); color: var(--tx)">{pant}{comunes()}</div>'

LOG=open('logica.js').read()
def doc(nombre,titulo,v,cuerpo,w,h,mov,inicio='{}'):
    js=LOG.replace('CFG.ficha','true' if v=='C' and not mov else 'false').replace('CFG.movil','true' if mov else 'false').replace('CFG.inicio || {}',inicio).replace('CFG.v',f"'{v}'")
    if '"' in titulo: raise 1
    b=f'<div class="{{{{tema}}}}">{cuerpo}</div>'
    b=re.sub(r'<sc-if value="([^"]+)">',r'<sc-if value="\1" hint-placeholder-val="{{ true }}">',b)
    b=re.sub(r'<sc-for list="([^"]+)" as="(\w+)">',r'<sc-for list="\1" as="\2" hint-placeholder-count="3">',b)
    props=json.dumps({"oscuro":{"editor":"boolean","default":False},"$preview":{"width":w,"height":h}})
    open(f'{OUT}/{nombre}','w').write(f'''<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8">
<title>{titulo}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
{css(v)}
</helmet>
{b}
</x-dc>
<script type="text/x-dc" data-dc-script data-props='{props}'>
{js}
</script>
</body>
</html>
''')
    boards[nombre]=dict(x=0,y=0,w=w,h=h,title=titulo,is_interactive=True)
boards={}
T={'A':'A. Clásica','B':'B. Números a la vista','C':'C. Por atender'}
F={'A':'Main.dc.html','B':'B-computadora.dc.html','C':'C-computadora.dc.html'}
Y={'A':0,'B':1320,'C':2640}
for v in 'ABC':
    doc(F[v],T[v]+', computadora',v,escritorio(v),1440,900,False); boards[F[v]].update(y=Y[v],expand='fill')
    doc(f'{v}-celular.dc.html',T[v]+', celular',v,movil(v),390,844,True); boards[f'{v}-celular.dc.html'].update(x=1520,y=Y[v])
    doc(f'{v}-celular-chat.dc.html',T[v]+', celular con el chat abierto',v,movil(v),390,844,True,"{ pantalla: 'chat' }"); boards[f'{v}-celular-chat.dc.html'].update(x=1990,y=Y[v])
RESP="{ pantalla: 'chat', sel: 'diego', chats: undefined }"
pasos=[('24h-1-por-vencer','1. Está por cerrarse',"{ pantalla: 'chat', sel: 'ana' }"),('24h-2-cerrado','2. Pasaron las 24 horas',"{ pantalla: 'chat', sel: 'diego' }"),('24h-3-plantillas','3. Eliges una plantilla',"{ pantalla: 'chat', sel: 'diego', panel: 'plant' }"),('24h-4-responde','4. La persona responde','__R__')]
for i,(n,t,ini) in enumerate(pasos):
    f=n+'.dc.html'; f='P'+f
    doc(f,t,'A',movil('A'),390,844,True,ini if ini!='__R__' else "{ pantalla: 'chat', sel: 'diego' }"); boards[f].update(x=i*470,y=3960)
    if ini=='__R__':
        s=open(f'{OUT}/{f}').read()
        s=s.replace("est: 'equipo', esp: '', ven: 0, hora: 'Lunes', ord: 50","est: 'espera', esp: '1 min', ven: 1439, hora: '10:41', ord: 95")
        s=s.replace("t: 'Sí, incluye materiales y certificados. ¿La aprobamos para enero?', h: '16:20', est: 'leido' },","t: 'Sí, incluye materiales y certificados. ¿La aprobamos para enero?', h: '16:20', est: 'leido' },\n        { id: 'd3', dia: 'Hoy', de: 'e', tipo: 'plantilla', t: 'Hola, Diego. Queremos continuar con tu consulta. ¿Te parece si seguimos por aquí?', h: '10:30', est: 'leido' },\n        { id: 'd4', de: 'c', tipo: 'texto', t: 'Sí, por favor. Aprobamos la cotización.', h: '10:41' },")
        open(f'{OUT}/{f}','w').write(s)
# Instalación y aviso (estáticos)
def estatico(n,t,cuerpo,x):
    b=f'''<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8">
<title>{t}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
<link href="https://fonts.googleapis.com/css2?family=Geist:wght@400;500;600;700&display=swap" rel="stylesheet">
<style>
body{{margin:0}}
a{{color:#0b6431}}a:hover{{color:#084a24}}
</style>
</helmet>
{cuerpo}
</x-dc>
<script type="text/x-dc" data-dc-script data-props='{json.dumps({"$preview":{"width":390,"height":844}})}'>
class Component extends DCLogic {{
renderVals() {{ return {{}}; }}
}}
</script>
</body>
</html>
'''
    open(f'{OUT}/{n}','w').write(b); boards[n]=dict(x=x,y=3960,w=390,h=844,title=t)
APP='<span aria-hidden="true" style="display: inline-flex; align-items: center; justify-content: center; width: {0}px; height: {0}px; flex: none; border-radius: {1}px; background: #0f7a3d; color: #ffffff">{2}</span>'
paso=lambda n,i,t:f'<li style="display: flex; align-items: center; gap: 14px"><span style="display: inline-flex; align-items: center; justify-content: center; width: 44px; height: 44px; flex: none; border-radius: 14px; background: #dff3e6; color: #0b6431">{ic(i,24)}</span><span>{t}</span></li>'
tarj='display: flex; flex-direction: column; gap: 16px; padding: 20px; border-radius: 20px; background: #ffffff'
estatico('PWA-instalar.dc.html','Instalar la app',f'''<div style="width: 390px; height: 844px; box-sizing: border-box; padding: 36px 20px 24px; display: flex; flex-direction: column; gap: 20px; background: #eaf0ea; color: #10201a; font-family: Geist, system-ui, sans-serif; font-size: 16px; line-height: 1.4">
<div style="display: flex; align-items: center; gap: 16px">{APP.format(64,18,ic('chat',34))}<h1 style="margin: 0; font-size: 25px; line-height: 1.2">Instala Conversaciones en tu celular</h1></div>
<section style="{tarj}"><h2 style="margin: 0; font-size: 18px">En Android</h2><ol style="display: flex; flex-direction: column; gap: 12px; margin: 0; padding: 0; list-style: none">{paso(1,'masrec','Pulsa «Instalar» y confirma.')}</ol><button type="button" style="min-height: 48px; border: 0; border-radius: 24px; background: #0f7a3d; color: #ffffff; font: inherit; font-weight: 600">Instalar</button></section>
<section style="{tarj}"><h2 style="margin: 0; font-size: 18px">En iPhone</h2><ol style="display: flex; flex-direction: column; gap: 14px; margin: 0; padding: 0; list-style: none">{paso(1,'compartir','Pulsa Compartir en Safari.')}{paso(2,'masrec','Elige «Agregar a inicio».')}{paso(3,'campana','Abre la app y activa los avisos.')}</ol><p style="margin: 0; font-size: 15px; color: #51625a">Necesita iOS 16.4 o superior.</p></section></div>''',2040)
noti=lambda n,t,num,h:f'<div style="display: flex; align-items: center; gap: 12px; padding: 14px; border-radius: 20px; background: #f3f6fb; color: #0f172a">{APP.format(42,12,ic("chat",23))}<span style="display: flex; flex-direction: column; flex: 1; min-width: 0"><span style="display: flex; justify-content: space-between; gap: 8px"><b>{n}</b><span style="font-size: 14px; color: #4b5a70">{h}</span></span><span>{t}</span><span style="font-size: 14px; color: #4b5a70">{num}</span></span></div>'
estatico('PWA-avisos.dc.html','Avisos con la app cerrada',f'''<div style="width: 390px; height: 844px; box-sizing: border-box; padding: 76px 14px 40px; display: flex; flex-direction: column; gap: 12px; background: #17305e; color: #ffffff; font-family: Geist, system-ui, sans-serif; font-size: 16px; line-height: 1.4">
<div style="display: flex; flex-direction: column; align-items: center; padding-bottom: 44px"><span style="font-size: 18px">Martes, 13 de enero</span><h1 style="margin: 0; font-size: 84px; font-weight: 600; line-height: 1.05; font-variant-numeric: tabular-nums">10:42</h1></div>
{noti('Lucía Paredes','Nota de voz (0:14)','Ventas','ahora')}{noti('Carmen Flores','Gracias, espero','Eventos','25 min')}
<div style="margin-top: auto; display: flex; flex-direction: column; align-items: center; gap: 8px"><span style="position: relative; display: inline-flex">{APP.format(66,18,ic('chat',35))}<span aria-label="3 sin leer" style="position: absolute; top: -8px; right: -8px; display: block; min-width: 28px; height: 28px; box-sizing: border-box; padding: 0 8px; border-radius: 14px; background: #b42318; font-weight: 700; line-height: 28px; text-align: center">3</span></span><span>Conversaciones</span></div></div>''',2510)
tit=lambda t,x,y,w:dict(x=x,y=y-250,text=t,kind='title1',maxW=w)
idx=dict(v=3,createdOnFiles=dict(v=1,at=datetime.datetime.utcnow().strftime('%Y-%m-%dT%H:%M:%SZ')),title='Propuestas para Conversaciones',launch=dict(view='canvas'),pages=[],boards=boards,order=list(boards),
 notes=dict(a=tit('A. Clásica: igual que WhatsApp',0,0,2380),b=tit('B. Números a la vista: cambias de número con un toque',0,1320,2380),c=tit('C. Por atender: primero lo urgente',0,2640,2380),d=tit('Cuando pasan 24 horas',0,3960,1800),e=tit('App instalada',2040,3960,860)),designSystems=[])
json.dump(idx,open(f'{OUT}/canvas.json','w'),ensure_ascii=False,indent=1)
