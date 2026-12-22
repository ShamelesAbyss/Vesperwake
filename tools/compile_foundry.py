#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Compile pinned Chimera runtime cells into LUMEN's resident nearest-filtered scene.
python tools/compile_foundry.py CACHE [--fetch]  (Python 3.11+, Pillow, authenticated gh)
No changes to source files, APNGs, contact sheets, or progression metadata.
"""
import csv
import hashlib
import io
import json
import subprocess
import sys
import zlib
import zipfile
from pathlib import Path

from PIL import Image

PIN = 'e3c0edecd41eeb636d62c0dbb94f80b6be7778bf'
BASE = Path(__file__).resolve().parents[1]
CPP = BASE / 'app/src/main/cpp'
CACHE = Path(sys.argv[1])
CACHE.mkdir(parents=True, exist_ok=True)
# Body clips only. Zero-based manifest order, one entry per action, followed
# by east-facing Phase One clips where explicitly included in an actor ZIP.
# species : idle travel flee rest tell attack recover graze
ROLES = {
    4: (1,0,5,9,6,5,4,7), 5: (1,2,4,7,7,5,8,2),
    6: (0,2,4,8,1,4,3,5), 7: (0,1,5,8,3,9,6,8),
    8: (0,5,7,8,0,4,6,2), 9: (0,1,7,8,2,3,4,0),
    10: (0,5,7,8,1,3,6,2), 11: (0,1,7,8,2,3,4,0),
    12: (0,1,6,8,4,2,7,5), 13: (0,1,7,8,2,3,4,9),
    14: (1,0,5,6,8,5,2,7), 15: (0,2,9,0,1,5,7,8),
    16: (1,0,7,5,1,9,4,6), 17: (2,1,7,2,4,5,6,3),
    18: (7,0,8,6,5,2,4,1), 19: (6,7,2,0,1,9,4,5),
    20: (0,1,5,7,6,3,8,2), 21: (0,1,7,9,2,3,5,8),
    22: (0,1,2,5,7,4,8,6), 23: (0,2,8,10,3,4,6,1),
    24: (0,8,5,9,1,2,6,4), 25: (0,1,3,2,4,5,6,8),
    26: (6,7,10,1,3,5,2,0), 27: (0,1,9,1,7,3,5,0),
    28: (0,4,3,2,8,7,5,6), 29: (7,0,1,5,8,2,6,4),
    30: (0,1,7,5,6,8,2,3), 31: (0,1,8,0,2,3,5,7),
    32: (0,1,3,6,4,5,8,2), 33: (0,1,5,0,2,3,6,7),
    34: (5,0,6,4,7,2,3,1), 35: (0,1,5,5,4,3,6,7),
    36: (5,0,8,1,6,4,9,7), 37: (0,1,8,9,5,6,7,4),
    38: (2,1,7,3,6,4,5,0), 39: (0,1,8,9,2,5,7,4),
    40: (0,1,7,8,2,6,4,3), 41: (1,2,8,3,5,4,7,1),
    42: (0,1,3,7,2,8,6,5), 43: (1,2,6,3,3,4,8,7),
}


# WLD1 duel rows. Tell, second tell, impact, opening, defeat, player defeat.
# Bell and Furnace have neutral facing. Regent uses two multipart subfolders.
DUELS = {
    1: ('thorn-windup','crown-opens','thorn-thrust','stagger','seed-settle','open-arch-idle'),
    2: ('engraved-windup','reinforcement-guard','pendulum-strike','clapper-reveal','inert-collapse','suspension-idle'),
    3: ('raise-grab-recover','mantle-reveal','close-pincer-snap','pearl-shield-reaction','seabed-settle','poised-idle'),
    4: ('inscribe','climb','gale','stagger','spent','hover'),
    5: ('brace-shield','pilon-walk','fore-pile-stomp','lost-footing','kiln-shutdown','cold-suspension'),
    6: ('pressure-telegraph','arrival','attack','hurt','defeat','idle'),
    7: ('warning-displacement','gathering-entrance','outward-division','asymmetric-recoil','quiet-low-settle','empty-vigil'),
    8: ('raise-amber-halo','mantle-offering','weathered-mantle-sweep','expose-narrow-recess','spent-low-repose','enshrined-idle'),
    9: ('catch','arrival','conduit','stagger','spent','idle'),
    10: ('rise','mantle','decree','recoil','spent','throne-idle'),
}


def boss_clips(z):
    if 'PART-MANIFEST.json' in z.namelist():
        part=json.loads(z.read('PART-MANIFEST.json'))
        for name in part['included_clip_directories']:
            prefix='runtime/'+name+'/'
            c=json.loads(z.read(prefix+'manifest.json'))
            yield name, c['loop'], {d:[(prefix+c['atlas'], f['rect'], c['pivot_px'], f['duration_ms'])
                                      for f in c['poses'] if f['facing']==d] for d in ('east','west')}
        return
    m=json.loads(z.read('manifest.json'))
    if 'render_origin_px' in m:
        assert m['facing']=='neutral'
        for c in m['clips']:
            yield c['name'],c['loop'],{'east':[(c['atlas'],f['rect'],m['render_origin_px'],f['duration_ms'])
                                               for f in c['frames']]}
        return
    for name,loop,dirs in clips(z,m):
        yield name,loop,{'east':dirs['neutral']} if 'neutral' in dirs else dirs


def motion_clip(z, ref):
    c = json.loads(z.read(ref['manifest']))
    sheet = (Path(ref['manifest']).parent / c['atlas']).as_posix()
    return c['name'], c['loop'], {
        d: [(sheet, f['rect'], c['origin_px'], f['duration_ms'])
            for f in c['poses'] if f['facing'] == d] for d in ('east', 'west')}


def clips(z, m):
    """Yield name, looping and lists of (texture, XYWH, pivot, duration_ms) by facing."""
    def cells(c, pivot, rect='rects'):
        rs, ds = c[rect], c['durations_ms']
        assert len(rs) == len(ds)
        return [(c.get('atlas', m.get('atlas')), r, pivot, t) for r, t in zip(rs, ds)]

    if 'new_clips' in m:
        for ref in m['new_clips']:
            yield motion_clip(z,ref)
        if 'legacy/manifest.json' in z.namelist():
            legacy = json.loads(z.read('legacy/manifest.json'))
            rows = legacy['clips']
            if isinstance(rows, dict):
                rows = [dict(name=n, rects=c['frames'], **c) for n, c in rows.items()]
            for c in rows:
                if c['facing'] != 'east':
                    continue
                name = c['name']
                directions = {}
                for alt in rows:
                    if alt['name'].replace('-west','-east') == name:
                        alt['atlas'] = 'legacy/' + legacy['atlas']
                        directions[alt['facing']] = cells(alt, legacy['origin_px'])
                yield name, c['loop'], directions
        return
    if 'tracks' in m:
        for c in m['tracks']:
            if 'layers' in c:
                c['atlas'] = c['layers']['body']
            yield c['id'], c['loop'], {'east': cells(c, m['pivot_px'])}
        return
    for c in m['clips']:
        if c.get('direction') == 'west':
            continue
        loop = c.get('loop', c.get('playback') == 'loop')
        if 'direction' in c:
            loop = not c['clip_plays_once']
            faces = {a['direction']: cells(a, a['actor_pivot_px']) for a in m['clips'] if a['name'] == c['name']}
        elif 'orientations' in c:
            faces = {o['facing']: cells(dict(c, rects=o['rects']), c['origin_px']) for o in c['orientations']}
        elif 'poses' in c:
            faces = {d: [(c['atlas'], f['rect'], (f['origin_px'][0], f['origin_px'][1]+f.get('render_lift_px',0)),
                          f['duration_ms']) for f in p] for d, p in c['poses'].items()}
        elif 'pivot' in m:
            faces = {'east': cells(c, m['pivot'])}
            if 'west_rects' in c:
                faces['west'] = cells(c, m['pivot'], 'west_rects')
        else:
            faces = {'east': [(c['atlas'], f['atlas_rect_xywh'], f['anchor_px'], f['duration_ms']) for f in c['frames']]}
        yield c['name'], loop, faces


# Fixed density per sheet, not per pose. Keep original pivot and timing even
# when a spreading wing or an attack changes the occupied rectangle.
def cell(sheet, rect, pivot, density):
    x,y,w,h = rect
    assert x>=0 and y>=0 and x+w<=sheet.width and y+h<=sheet.height
    sprite = sheet.crop((x,y,x+w,y+h))
    scale = density/max(w,h)
    width,height = round(w*scale), round(h*scale)
    sprite = sprite.resize((width,height), Image.Resampling.LANCZOS)
    bounds = sprite.getbbox()
    assert bounds
    return sprite.crop(bounds), (round(pivot[0]*width/w)-bounds[0], round(pivot[1]*height/h)-bounds[1])


def compile_atlas():
    frames, tracks, actors, images, labels = [], [], [], [], []
    seen = {}
    def process(kind,slug,label,loop,faces,z,density):
        labels.append((kind,slug,label,'both' if 'west' in faces else ('neutral' if density!=42 else 'reflect'),int(loop),
                       len(faces['east']),sum(f[-1] for f in faces['east'])))
        first = len(frames)
        for direction in ('east','west'):
            if direction not in faces:
                break
            assert len(faces[direction]) == len(faces['east'])
            tex = None
            elapsed = 0
            for sheet,rect,pivot,ms in faces[direction]:
                assert 0 < ms < 65536
                if tex is None:
                    tex = Image.open(io.BytesIO(z.read(sheet))).convert('RGBA')
                image,origin = cell(tex, rect, pivot, density)
                key = image.size,image.tobytes()
                if key not in seen:
                    seen[key]=len(images)
                    images.append(image)
                elapsed+=ms
                frames.append((seen[key],*origin,elapsed))
            assert elapsed == labels[-1][-1]
        tracks.append((first,len(faces['east']),int('west' in faces),int(loop)))

    packs=json.loads((BASE/'tools/foundry-packs.json').read_text())
    assert [x[0] for x in packs] == list(range(4,44))
    with (BASE/'docs/LIVING_ATLAS.tsv').open(encoding='utf8') as fd:
        ledger={row['game_cross_reference']:row for row in csv.DictReader(fd, delimiter='\t')}
    def fetch(path,blob,sha):
        file = CACHE / Path(path).name
        if not file.exists() and '--fetch' in sys.argv:
            data = subprocess.check_output(['gh','api','repos/ShamelesAbyss/Chimera-Foundry/git/blobs/'+blob,
                                            '-H','Accept: application/vnd.github.raw+json'])
            assert hashlib.sha256(data).hexdigest() == sha
            file.write_bytes(data)
        assert hashlib.sha256(file.read_bytes()).hexdigest() == sha
        return zipfile.ZipFile(file)
    for kind,slug,path,blob,sha in packs:
        with fetch(path,blob,sha) as z:
            m = json.loads(z.read('manifest.json'))
            assert ledger[f'WLD1 actor {kind}']['reference_name'].lower().replace(' ','-') == slug
            available = list(clips(z,m))
            lut = {}
            for index in sorted(set(ROLES[kind])):
                label, loop, faces = available[index]
                assert not label.startswith('detached') and 'east' in faces
                lut[index] = len(tracks)
                process(kind,slug,label,loop,faces,z,42)
            actors.append([lut[i] for i in ROLES[kind]])
    boss_packs=json.loads((BASE/'tools/foundry-bosses.json').read_text())
    duels={}
    for kind,slug,path,blob,sha in boss_packs:
        with fetch(path,blob,sha) as z:
            for label,loop,faces in boss_clips(z):
                if label in DUELS[kind]:
                    assert (kind,label) not in duels
                    duels[kind,label] = len(tracks)
                    process('duel-'+str(kind),slug,label,loop,faces,z,68)
    assert len(duels)==60
    # Append the two actual Market roles on a separate shelf. Stable body
    # and duel coordinates let us audit the existing atlas independently.
    start_market = len(images)
    keepers = []
    market = {
        'wick-tender': (30, ('towpath-idle', 'towpath-greeting', 'lift-and-inspect')),
        'pitch-keeper': (45, ('cloudpine-wind-listen', 'inspect-amber-catch', 'cap-and-seal')),
    }
    for kind,slug,path,blob,sha in json.loads((BASE/'tools/foundry-market.json').read_text()):
        assert kind == len(keepers) and slug == list(market)[kind]
        role = ('bank','home')[kind]
        assert ledger[f'RRT1 Market {role}']['reference_name'].lower().replace(' ','-') == slug
        with fetch(path,blob,sha) as z:
            m = json.loads(z.read('manifest.json'))
            density, names = market[slug]
            refs = {ref['name']: ref for ref in m['new_clips']}
            row = []
            for name in names:
                label, loop, faces = motion_clip(z, refs[name])
                assert label == name and all(len(f)==6 for f in faces.values())
                row.append(len(tracks))
                process('market-'+str(kind),slug,label,loop,faces,z,density)
            keepers.append(row)
    assert len(keepers)==2
    width = 1792
    x=y=height=0
    coords={}
    order = sorted(range(start_market),key=lambda i:-images[i].height)
    for index in order + list(range(start_market,len(images))):
        if index == start_market:
            x=0
            y=(height+15)&~15
        image=images[index]
        if x+image.width+2>width:
            x=0
            y=height
        coords[index]=(x+1,y+1+512,image.width,image.height)
        x+=image.width+2
        height=max(height,y+image.height+2)
    height=(height+15)&~15
    print(len(images),'unique cells',len(frames),'frames',len(tracks),'tracks',width,height)
    assert height<=1536
    page=Image.new('RGBA',(width,height))
    for i,image in enumerate(images):
        x,y,_,_=coords[i]
        page.paste(image,(x,y-512))
    packed=zlib.compress(page.tobytes(),9)
    (CPP/'foundry.rgba.z').write_bytes(packed)
    with (CPP/'foundry_cells.inc').open('w',encoding='utf8',newline='\n') as out:
        out.write('// Generated by tools/compile_foundry.py from Chimera Foundry '+PIN+'\n')
        out.write(f'constexpr unsigned width={width}, height={height+512}, bytes={len(packed)};\n')
        def array(decl,values):
            out.write('constexpr '+decl+'={\n')
            for row in values:
                out.write('    {'+','.join(str(a) for a in row)+'},\n')
            out.write('};\n')
        array('Frame cells[]', [(*coords[i],dx,dy,t) for i,dx,dy,t in frames])
        array('Track tracks[]',tracks)
        array('unsigned short bodies[][8]',actors)
        array('unsigned short bosses[][6]',[[duels[k,l] for l in row] for k,row in DUELS.items()])
        array('unsigned short market[][3]',keepers)
    with (BASE/'docs/FOUNDRY_RUNTIME.tsv').open('w',encoding='utf8',newline='') as out:
        writer=csv.writer(out,delimiter='\t',lineterminator='\n')
        writer.writerow(['WLD1','actor','motion','facing','loop','frames_per_facing','duration_ms'])
        writer.writerows(labels)


if __name__ == '__main__':
    compile_atlas()
