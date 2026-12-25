import math
G='#E2B65B'; 
def T(x,y,t,s=12,c='#FFF6E0',w=400,a='start',sp=0):
    return f'<text x="{x}" y="{y}" font-size="{s}" fill="{c}" font-weight="{w}" text-anchor="{a}" letter-spacing="{sp}">{t}</text>'
def gem(x,y,r,c,stroke='url(#gold)'):
    return f'<path d="M{x} {y-r}L{x+r} {y}L{x} {y+r}L{x-r} {y}z" fill="{c}" stroke="{stroke}" stroke-width="1.4"/><path d="M{x-r*.45} {y-r*.1}L{x} {y-r*.55}" stroke="#fff" stroke-opacity=".8" stroke-width="1.1"/>'
def div(x1,x2,y,c):
    m=(x1+x2)/2
    return f'<path d="M{x1} {y}H{m-9}M{m+9} {y}H{x2}" stroke="#E2B65B" stroke-opacity=".7"/>'+gem(m,y,4.5,c)
def corner(x,y,sx,sy):
    return f'<g transform="translate({x} {y}) scale({sx} {sy})" fill="none" stroke="url(#gold)" stroke-linecap="round"><path d="M-3 24V4Q-3 -3 4 -3H24" stroke-width="3"/><path d="M6 19Q6 6 19 6" stroke-width="1.2"/><circle cx="8.5" cy="8.5" r="1.8" fill="#FFE7A8" stroke="none"/></g>'
def panel(x,y,w,h,bg,acc):
    s=f'<rect x="{x+3}" y="{y+5}" width="{w}" height="{h}" rx="8" fill="#000" opacity=".28"/><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="7" fill="url(#{bg})" stroke="url(#gold)" stroke-width="2"/><rect x="{x+5}" y="{y+5}" width="{w-10}" height="{h-10}" rx="4" fill="none" stroke="{acc}" stroke-opacity=".55"/>'
    for a,b,p,q in((x,y,1,1),(x+w,y,-1,1),(x,y+h,1,-1),(x+w,y+h,-1,-1)): s+=corner(a,b,p,q)
    return s
person='''<g id="b"><rect x="8" y="46" width="44" height="50" fill="#2C7A7B"/><rect x="26" y="46" width="8" height="50" fill="#F0E2C4"/><path d="M8 46h18v8H8zM34 46h18v8H34z" fill="#379596"/><rect x="8" y="84" width="44" height="6" fill="#8A5A2B"/><rect x="26" y="83" width="8" height="8" fill="#E2B65B"/><rect x="-6" y="46" width="14" height="46" fill="#246566"/><rect x="52" y="46" width="14" height="46" fill="#246566"/><rect x="-6" y="46" width="14" height="5" fill="#E2B65B"/><rect x="52" y="46" width="14" height="5" fill="#E2B65B"/><rect x="8" y="2" width="44" height="44" fill="#E9BE97"/><rect x="8" y="40" width="44" height="6" fill="#CF9A72"/><rect x="4" y="0" width="52" height="14" fill="#D9663B"/><rect x="4" y="0" width="52" height="4" fill="#EE8455"/><rect x="50" y="10" width="12" height="7" fill="#B9502A"/><rect x="4" y="14" width="8" height="34" fill="#7A3B2E"/><rect x="48" y="14" width="8" height="34" fill="#7A3B2E"/><rect x="18" y="22" width="6" height="8" fill="#2A2320"/><rect x="36" y="22" width="6" height="8" fill="#2A2320"/><rect x="18" y="22" width="2" height="3" fill="#fff"/><rect x="36" y="22" width="2" height="3" fill="#fff"/><rect x="14" y="32" width="6" height="3" fill="#E08E74"/><rect x="40" y="32" width="6" height="3" fill="#E08E74"/><rect x="24" y="36" width="12" height="3" fill="#A8644A"/></g>'''
isl='''<g id="s"><rect width="128" height="84" fill="url(#night)"/><circle cx="104" cy="18" r="9" fill="#FFE9B0"/><circle cx="100" cy="16" r="8" fill="#3b3f78"/><g fill="#FFE9B0"><rect x="14" y="14" width="2" height="2"/><rect x="40" y="8" width="2" height="2"/><rect x="82" y="10" width="2" height="2"/><rect x="118" y="44" width="2" height="2"/><rect x="8" y="42" width="2" height="2"/></g><path d="M16 58h96l-12 10h-10l-10 10H50l-9-10H28z" fill="#7B6A5E"/><path d="M28 62h72l-6 6H34z" fill="#93806F"/><rect x="12" y="51" width="104" height="8" fill="#5FAE57"/><rect x="12" y="51" width="104" height="3" fill="#7CC96F"/><rect x="42" y="30" width="44" height="22" fill="#8A5A34"/><path d="M42 37h44M42 44h44" stroke="#6E4527"/><path d="M36 31l9-13h38l9 13z" fill="#6B3A2A"/><path d="M45 18h38l3 4H42z" fill="#8A4C37"/><rect x="59" y="38" width="10" height="14" fill="#4A2D1C"/><circle cx="50" cy="41" r="9" fill="#FFCF6B" opacity=".25"/><circle cx="78" cy="41" r="9" fill="#FFCF6B" opacity=".25"/><rect x="46" y="37" width="8" height="8" fill="#FFD67A"/><rect x="74" y="37" width="8" height="8" fill="#FFD67A"/><rect x="24" y="42" width="4" height="10" fill="#5A3B25"/><rect x="17" y="28" width="18" height="16" fill="#2F7046"/><rect x="17" y="28" width="18" height="5" fill="#44905c"/><rect x="100" y="44" width="4" height="8" fill="#5A3B25"/><rect x="94" y="32" width="16" height="14" fill="#2F7046"/><rect x="94" y="32" width="16" height="4" fill="#44905c"/></g>'''
lg=lambda i,a:f'<linearGradient id="{i}" x1="0" y1="0" x2="0" y2="1">'+''.join(f'<stop offset="{p}" stop-color="{c}"/>' for p,c in a)+'</linearGradient>'
defs='<defs><radialGradient id="glow"><stop offset="0" stop-color="#FFB95A" stop-opacity=".35"/><stop offset="1" stop-color="#FFB95A" stop-opacity="0"/></radialGradient><radialGradient id="glow2"><stop offset="0" stop-color="#FFDF8F" stop-opacity=".7"/><stop offset="1" stop-color="#FFCF6B" stop-opacity="0"/></radialGradient>'+lg('gold',[(0,'#FFE7A8'),(.5,'#E2B65B'),(1,'#A97428')])+lg('sky',[(0,'#5FB4E5'),(1,'#CDEBF6')])+lg('night',[(0,'#262a5c'),(1,'#6a5a94')])+lg('navy',[(0,'#26345C'),(1,'#121A31')])+lg('amber',[(0,'#33304F'),(1,'#141A30')])+lg('ghost',[(0,'#3C2A63'),(1,'#171330')])+lg('wild',[(0,'#1F4A45'),(1,'#101F2B')])+lg('rib',[(0,'#C9553A'),(1,'#8E3224')])+person+isl+'<clipPath id="c1"><rect x="8" y="8" width="484" height="330" rx="14"/></clipPath><clipPath id="po"><rect x="252" y="42" width="78" height="92" rx="5"/></clipPath></defs>'
S='xlink:href'
hot=''.join(f'<rect x="{150+k*29}" y="298" width="26" height="26" rx="4" fill="#141B2A" fill-opacity=".75" stroke="{"#FFE7A8" if k==3 else "#F3E6C8"}" stroke-opacity="{1 if k==3 else .45}" stroke-width="{2 if k==3 else 1}"/>' for k in range(7))
def cloud(x,y,k=1): return f'<g transform="translate({x} {y}) scale({k})"><rect y="10" width="70" height="13" fill="#fff"/><rect x="14" width="36" height="12" fill="#fff"/><rect y="19" width="70" height="4" fill="#DDEFF8"/></g>'

import random
M=[("Cozy","Chaleureuse","#F2A541","#FFD98A","#4A2D1C","#3A2B3C","#191A2E",["...xxx...","..x...x..",".xxxxxxx.",".x#ooo#x.",".x#owo#x.",".x#owo#x.",".x#ooo#x.",".xxxxxxx.","..x...x.."]),
("Spooky","Effrayante","#A97BFF","#E4D2FF","#2A1550","#3C2A63","#171330",["#.........#","##..#.#..##","###.###.###","####o#o####","###########","#.##.#.##.#",".....#....."]),
("Wild","Sauvage","#5CCB7F","#C6F5C0","#1F5A34","#1F4A3C","#0F2023",["......###","....####o","..#####o#",".####oo##",".###o####","####o###.","##.o###..","..o......",".x......."]),
("Mysterious","Mystérieuse","#4FA3FF","#D6EBFF","#123A78","#1C3A6E","#0D1632",["...#####...","..#ooooo#..",".#ooxxxoo#.","#oooxwxooo#",".#ooxxxoo#.","..#ooooo#..","...#####..."]),
("Cheerful","Joyeuse","#FFD23F","#FFF3B8","#A06A00","#5A4A1E","#26210F",["....#....",".#..#..#.","..#ooo#..","..ooooo..","##oowoo##","..ooooo..","..#ooo#..",".#..#..#.","....#...."]),
("Dreamy","Rêveuse","#FF93C9","#FFDDF0","#7A2A58","#5A3363","#241737",["...####..","..##o....",".##o....w",".##o.....",".##o..w..",".##oo....","..##oo..#","...#####."]),
("Grim","Sinistre","#C23B3B","#E9D9CF","#2B0B0F","#421A22","#160A10",["..#####..",".#ooooo#.","#ooooooo#","#oxxoxxo#","#oxxoxxo#","#oooxooo#",".#ooooo#.","..#o#o#..","..#####.."]),
("Peaceful","Paisible","#4FD0C5","#D5FFF7","#12574F","#1B4A52","#0D1F2C",[".....#.....","....#o#....",".#..#o#..#.",".##.#o#.##.","##o##o##o##",".##oo#oo##.","..#######.."]),
("Lonely","Solitaire","#9FB0C8","#EAF1FA","#3C485C","#39445A","#171C29",["....#....","...###...","...#o#...","..##o##..",".##oo###.",".#oo####.",".#oo####.",".#######.","..#####.."]),
("Frosty","Glaciale","#A8E6FF","#FFFFFF","#3A7C9C","#2C5D7C","#102538",["....#....",".#..#..#.","..#.o.#..","...#o#...","##oowoo##","...#o#...","..#.o.#..",".#..#..#.","....#...."]),
("Regal","Majestueuse","#F3E2B0","#FFFFFF","#8A6A1E","#5B1F3F","#220C1E",["#...#...#","#...#...#","##.###.##","#########","#o##w##o#","#########","xxxxxxxxx"]),
("Rowdy","Tapageuse","#E8743B","#FFD0A6","#5B2A12","#4E2A1C","#1D1210",[".wwwww...","wwwwwww..","x#####x##","x#o#o#x.#","x#o#o#x.#","x#o#o#x##","x#####x..","xxxxxxx.."])]
def pix(rows,cx,cy,u,c):
    w=max(map(len,rows)); x0=cx-w*u/2; y0=cy-len(rows)*u/2; s=''
    for j,r in enumerate(rows):
        i=0
        while i<len(r):
            n=i
            while n<len(r) and r[n]==r[i]: n+=1
            if r[i]!='.': s+=f'<rect x="{x0+i*u:.1f}" y="{y0+j*u:.1f}" width="{(n-i)*u+.15:.2f}" height="{u+.15:.2f}" fill="{c[r[i]]}"/>'
            i=n
    return s
def pat(m,x,y,w,h,a):
    R=random.Random(m); s=''; q=lambda d,sw=1.4:f'<path d="{d}" fill="none" stroke="{a}" stroke-width="{sw}"/>'
    sq=lambda X,Y,W,H=None:f'<rect x="{X:.0f}" y="{Y:.0f}" width="{W}" height="{H or W}" fill="{a}"/>'
    pts=[(x+(i+.5)*w/9+R.uniform(-7,7),y+(j+.5)*h/4+R.uniform(-6,6)) for i in range(9) for j in range(4)]
    if m=="Cozy":
        for j in range(int(h/14)+1):
            s+=q(f'M{x} {y+j*14}h{w}',1)
            for i in range(int(w/28)+1): s+=q(f'M{x+i*28+(j%2)*14} {y+j*14}v14',1)
    elif m=="Spooky":
        for X,Y,d in((x,y,1),(x+w,y+h,-1)):
            for r in(18,34,50): s+=q(f'M{X+d*r} {Y}Q{X+d*r*.55} {Y+d*r*.55} {X} {Y+d*r}')
            for A,B in((60,14),(46,46),(14,60)): s+=q(f'M{X} {Y}l{d*A} {d*B}')
    elif m=="Wild":
        for i,X in enumerate(range(int(x)+12,int(x+w),30)):
            L=h*(.35+.5*R.random()); s+=q(f'M{X} {y}v{L:.0f}',2)
            for k in range(8,int(L),12): s+=sq(X+(1 if k%24==8 else -7),y+k,6,5)
    elif m=="Mysterious":
        for j in range(5): s+=q(f'M{x} {y+12+j*h/5}'+''.join(f'q{w/16} {-9 if i%2 else 9} {w/8} 0' for i in range(8)),1.6)
    elif m=="Cheerful":
        for i,(X,Y) in enumerate(pts): s+=sq(X,Y,*((7,3),(3,7),(4,4))[i%3])
    elif m=="Dreamy":
        for X,Y in pts[::3]: s+=sq(X,Y,26,7)+sq(X+6,Y-6,13,7)
    elif m=="Grim":
        for X,Y in pts[::5]: s+=q(f'M{X:.0f} {Y:.0f}l8 9l-6 7l9 8l-4 9M{X+8:.0f} {Y+9:.0f}l9 2l5 7',1.6)
    elif m=="Peaceful":
        for j in range(int(h/15)+1): s+=q(f'M{x} {y+j*15+6}'+'q6 -8 12 0t12 0'*int(w/24+1),1.3)
    elif m=="Lonely":
        for X,Y in pts: s+=q(f'M{X:.0f} {Y:.0f}l-4 13',1.5)
    elif m=="Frosty":
        for X in range(int(x),int(x+w),17):
            L=R.randint(12,34); s+=f'<path d="M{X} {y}h13l-6.500 {L}z" fill="{a}"/><path d="M{X+4} {y+h}h11l-5 -{R.randint(8,22)}z" fill="{a}"/>'
    elif m=="Regal":
        for i in range(-6,int(w/18)+7): s+=q(f'M{x+i*18} {y}l{h} {h}M{x+i*18+h} {y}l{-h} {h}',1)
    elif m=="Rowdy":
        for i in range(-6,int(w/22)+2): s+=q(f'M{x+i*22} {y+h}l{h*.7} {-h}',5)
    return s
cid=[0]
def mpanel(x,y,w,h,mo,k=1):
    n,f,a,l,d,t,b,ic=mo; cid[0]+=1; i=cid[0]
    s=f'<clipPath id="z{i}"><rect x="{x+5}" y="{y+5}" width="{w-10}" height="{h-10}" rx="4"/></clipPath><linearGradient id="g{i}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{t}"/><stop offset="1" stop-color="{b}"/></linearGradient><rect x="{x+3}" y="{y+5}" width="{w}" height="{h}" rx="8" fill="#000" opacity=".3"/><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="7" fill="url(#g{i})"/><g clip-path="url(#z{i})" opacity=".16">{pat(n,x+5,y+5,w-10,h-10,a)}</g><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="7" fill="none" stroke="url(#gold)" stroke-width="2.5"/><rect x="{x+5}" y="{y+5}" width="{w-10}" height="{h-10}" rx="4" fill="none" stroke="{a}" stroke-opacity=".75" stroke-width="1.3"/>'
    for A,B,p,q in((x,y,1,1),(x+w,y,-1,1),(x,y+h,1,-1),(x+w,y+h,-1,-1)): s+=corner(A,B,p,q)
    return s
def crest(cx,cy,mo,r=21,u=2.9):
    n,f,a,l,d,t,b,ic=mo
    return f'<path d="M{cx} {cy-r}L{cx+r} {cy}L{cx} {cy+r}L{cx-r} {cy}z" fill="{b}" stroke="url(#gold)" stroke-width="2.5"/><path d="M{cx} {cy-r+5}L{cx+r-5} {cy}L{cx} {cy+r-5}L{cx-r+5} {cy}z" fill="{t}" stroke="{a}" stroke-opacity=".8"/>'+pix(ic,cx,cy,u*(.82 if len(ic[0])>9 else .94),{'#':a,'o':l,'x':d if n!="Cozy" else '#8A5A2B','w':'#FFFFFF'})

# ---- files for the mod (see README.md)
import cairosvg,sys
OUT=sys.argv[1] if len(sys.argv)>1 else 'card-art'
def save(name,w,h,inner):
    svg=f'<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="{w}" height="{h}" viewBox="0 0 {w} {h}">{defs}{inner}</svg>'
    cairosvg.svg2png(bytestring=svg.encode(),write_to=f'{OUT}/{name}.png',output_width=w*2,output_height=h*2)
PLAIN=("Plain","","#E2B65B","#FFE7A8","#7A5520","#26345C","#121A31",["....#....","....#....","...#o#...","..#ooo#..","##oowoo##","..#ooo#..","...#o#...","....#....","....#...."])
for mo in M+[PLAIN]:
    key="NONE" if mo is PLAIN else mo[0].upper()
    save("CardBig_"+key,420,220,mpanel(8,26,402,184,mo)+crest(210,26,mo,24,3.1))
    save("CardSmall_"+key,230,55,mpanel(6,6,216,40,mo)+crest(26,27,mo,20,2.6))
    save("CardOrnament_"+key,32,32,crest(16,16,mo,14.5,1.95))
F=[("Golden","Dorée","#E2B65B","#FFE7A8","#A97428"),("Wooden","En bois","#8E5E34","#B98350","#5A3820"),("Stone","En pierre","#8B93A3","#C3CAD6","#5A6170"),("Leafy","Feuillue","#4C9A55","#8BD88C","#2C6238"),("Crystal","En cristal","#6FC9F2","#E0F7FF","#3579A8"),("Cloudy","En nuage","#DCE9F5","#FFFFFF","#A3BBD2")]
leaf=["..##","####","#o#.","o#.."]
for i,(n,f,c,l,d) in enumerate(F):
    x,y,w,h=15,15,220,228
    s=f'<rect x="{x+3}" y="{y+5}" width="{w}" height="{h}" rx="8" fill="#000" opacity=".25"/><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="7" fill="url(#navy)" stroke="{d}" stroke-width="9"/><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="7" fill="none" stroke="{c}" stroke-width="6"/><rect x="{x-1.5}" y="{y-1.5}" width="{w+3}" height="{h+3}" rx="8" fill="none" stroke="{l}" stroke-width="1.3"/>'
    if n=="Stone": s+=f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="7" fill="none" stroke="{d}" stroke-width="7" stroke-dasharray="2 19"/>'
    if n=="Wooden": s+=f'<rect x="{x+1.5}" y="{y+1.5}" width="{w-3}" height="{h-3}" rx="6" fill="none" stroke="{d}" stroke-width="1" stroke-dasharray="22 5"/>'
    if n=="Leafy": s+=''.join(f'<rect x="{x+20+k*(w-44)/8}" y="{y-6 if k%2 else y-1}" width="8" height="6" fill="{l if k%3 else d}"/><rect x="{x+20+k*(w-44)/8}" y="{y+h-4 if k%2 else y+h+1}" width="8" height="6" fill="{l if k%3==1 else d}"/>' for k in range(9))
    if n=="Cloudy": s+=''.join(f'<rect x="{x+16+k*34}" y="{y-9}" width="22" height="9" fill="#fff"/><rect x="{x+10+k*34}" y="{y-4}" width="32" height="8" fill="{c}"/><rect x="{x+16+k*34}" y="{y+h-3}" width="24" height="9" fill="#fff"/>' for k in range(6))
    for A,B,p,q in((x,y,1,1),(x+w,y,-1,1),(x,y+h,1,-1),(x+w,y+h,-1,-1)):
        if n=="Golden": s+=corner(A,B,p,q)+gem(A,B,6,'#C9553A')
        elif n=="Wooden": s+=f'<rect x="{A-8}" y="{B-8}" width="16" height="16" fill="{c}" stroke="{d}" stroke-width="2"/><rect x="{A-2.5}" y="{B-2.5}" width="5" height="5" fill="#E8D9B0"/>'
        elif n=="Stone": s+=f'<rect x="{A-9}" y="{B-9}" width="18" height="18" fill="{c}" stroke="{d}" stroke-width="2"/><rect x="{A-6}" y="{B-6}" width="8" height="3" fill="{l}"/>'
        elif n=="Leafy": s+=f'<g transform="translate({A} {B}) scale({p} {q})">'+pix(["..#o","####","#o##","####",".x#."],0,0,4.6,{'#':c,'o':l,'x':d})+'</g>'
        elif n=="Crystal": s+=f'<g transform="translate({A} {B}) scale({p} {q})"><path d="M-10 -10L10 -4L4 4L-4 10z" fill="{c}" stroke="{d}"/><path d="M-10 -10L4 4L-4 10z" fill="{l}"/><path d="M12 -5l9 -2l-3 7z" fill="{l}" stroke="{d}" stroke-width=".7"/></g>'
        else: s+=f'<rect x="{A-13}" y="{B-7}" width="26" height="14" fill="#fff"/><rect x="{A-7}" y="{B-12}" width="14" height="22" fill="#fff"/><rect x="{A-13}" y="{B+4}" width="26" height="4" fill="{c}"/>'
    save("CharFrame_"+n.upper(),250,260,s)
