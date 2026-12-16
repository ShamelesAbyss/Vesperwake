from pathlib import Path
import sys

GRID = ((0,1,1,0),(2,2,4,2),(3,4,3,3),(5,5,5,255))
COLORS = ((13,9,34),(84,121,104),(80,54,81),(41,36,63),(63,49,93),(21,17,39))

def texel(x,y,grid=GRID):
    tx,lx=divmod(x,8)
    ty,ly=divmod(y,8)
    ident=grid[ty][tx]
    if ident>=len(COLORS):
        return (255,0,255,255)
    c=COLORS[ident]
    if ident and not ly:
        c=tuple(a+b for a,b in zip(c,(12,9,16)))
    elif ident==4 and abs(lx-4)+abs(ly-4)<=2:
        c=(209,140,237)
    elif ident==1 and ly==1:
        c=(139,156,122)
    elif ident and (lx*3+ly*5+tx+ty)%8==0:
        c=tuple(a+b for a,b in zip(c,(6,4,8)))
    return (*c,255)

assert texel(0,0)==(13,9,34,255)
assert texel(8,0)==(96,130,120,255)
assert texel(12,1)==(139,156,122,255)
assert texel(20,12)==(209,140,237,255)
assert texel(30,30)==(255,0,255,255)
def atlas_bytes(grid=GRID):
    if len(grid)!=4 or any(len(row)!=4 for row in grid):
        raise ValueError("expected 4×4 tile grid")
    return bytes(c for y in range(32) for x in range(32) for c in texel(x,y,grid))

if __name__=="__main__":
    if len(sys.argv)!=2:
        raise SystemExit("usage: terrain_atlas_reference.py OUTPUT_RGBA")
    Path(sys.argv[1]).write_bytes(atlas_bytes())
