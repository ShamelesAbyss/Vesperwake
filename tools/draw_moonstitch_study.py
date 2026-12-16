from pathlib import Path
import re
import sys
from html import escape

root=Path(sys.argv[1])
infile=Path(sys.argv[2])
output=Path(sys.argv[3])
source=(root/'app/src/main/java/com/shamelessabyss/vesperwake/TrailCampPainter.kt').read_text()
def points(name):
    matches=re.findall(rf'{name}\.(?:moveTo|lineTo)\(x\+?(-?)tile\*([.0-9]+)f?,y([+-])tile\*([.0-9]+)f\)',source)
    if len(matches)!=3:
        # Exact alternate syntax for the center x+tile node in the roof.
        subs=source.replace("x+tile,y-","x+tile*1.0f,y-")
        matches=re.findall(rf'{name}\.(?:moveTo|lineTo)\(x\+?(-?)tile\*([.0-9]+)f?,y([+-])tile\*([.0-9]+)f\)',subs)
    assert len(matches)==3,(name,matches)
    return [(float(a+b),float(c+d)) for a,b,c,d in matches]
roof=points('roof')
ridge=points('ridge')
roof_color=re.search(r'paint.color=0xff([\da-f]{6})\.toInt\(\)\s+roof\.rewind',source)[1]
ridge_color=re.search(r'\(alpha shl 24\) or 0x00([\da-f]{6})',source)[1]
width=float(re.search(r'paint.strokeWidth=tile\*([.0-9]+)f',source)[1])
rows=[(float(day), detail=="true", int(alpha)) for day,detail,alpha in
      (x.split(",") for x in infile.read_text().strip().splitlines())]
assert rows==[(.8,True,0),(.375,True,128),(.15,True,255),(.15,False,0)]
panels=[("Daylight","#b98582"),("Twilight","#9e86a5"),("Night","#9281b0"),("Reduced detail","#9a91aa")]
def pos(p):
    return " ".join(f"{151+(x-1)*63:.2f},{135+y*63:.2f}" for x,y in p)
def text(x,y,body,size=16,color="#f2eafa"):
    return f'<text x="{x}" y="{y}" font-family="DejaVu Sans" font-size="{size}" fill="{color}">{escape(body)}</text>'
board=['<svg xmlns="http://www.w3.org/2000/svg" width="1152" height="458" viewBox="0 0 1152 458">',
'<title>Moonstitch · Vesperwake renderer geometry study</title>',
'<desc>Four static camp roof vectors at real measured opacity values from Kotlin. Not Android screenshots.</desc>',
'<defs><linearGradient id="night" x2="0" y2="1"><stop stop-color="#1b1828"/><stop offset="1" stop-color="#0b0a13"/></linearGradient></defs>',
'<rect width="1152" height="458" rx="18" fill="url(#night)"/>',
'<path d="M36 131H1116 M36 408H1116" stroke="#60506d"/>',
text(36,44,"VESPERWAKE  /  OPERATION GENESIS  /  FIELD STUDY",15,"#cfaaff"),
text(36,91,"Moonstitch",41),
text(38,116,"A painted detail on a real camp roof. No glow, no gameplay effect.",16,"#b5a9c5"),
text(36,438,"Source-vector study · alpha sampled by production Kotlin · not a gameplay screenshot",14,"#aaa1bc")]
for i,((day,detail,alpha),(name,ink)) in enumerate(zip(rows,panels)):
    x=36+i*274
    board.extend([f'<g transform="translate({x},154)"><rect width="258" height="226" rx="11" fill="#161422" stroke="#655671"/>',
        f'<path d="M20 170H237" stroke="{ink}" opacity=".38"/>',
        f'<g transform="translate(-21,4)"><polygon points="{pos(roof)}" fill="#{roof_color}"/>',
        f'<polyline points="{pos(ridge)}" fill="none" stroke="#{ridge_color}" stroke-width="{width*63:.3f}" opacity="{alpha/255:.6f}"/>',
        '<rect x="138.4" y="152.0" width="25.2" height="17.64" fill="#251f31"/>',
        '<rect x="145.33" y="156.42" width="11.34" height="5.04" fill="#cdbfd6"/></g>',
        text(17,35,name,21),text(17,59,f"Day value {day:g}   ·   "+("full detail" if detail else "detail gated"),13,"#bdb0c6"),
        text(17,201,f"Stitch alpha {alpha}/255",16,ink),'</g>'])
board.append('</svg>')
output.write_text("\n".join(board)+"\n")
