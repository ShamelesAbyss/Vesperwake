# SPDX-License-Identifier: Apache-2.0
"""Developer audit, stdlib only. Run from any directory. No APK writes or runtime flags.

python tools/roots_coverage.py --out ../roots-coverage.csv [--apk preview.apk]
    [--survey ../roots-survey-regions.csv] [--zones ../roots-survey-zones.csv]
    [--table ../coverage.md]
Run separately for each terrain profile. A V2 survey automatically reads its
adjacent roots-survey-zones.csv. Counts are observations in possibly overlapping
windows. A TRL1 match measures the field producer at the support, before camera
gating, occlusion, scene encoding, quad admission and drawing.
Source links are candidate production call sites, never proof of display.
Regional counts refer to trees. full_clear_gap is the longest eligible run
without an accepted tree in one surveyed window. water_anchors counts water
matter above accepted supports. Neither measures the hydraulic simulation.
"""
import argparse
import csv
import gzip
import hashlib
from pathlib import Path
import re
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'app/src/main'
JAVA = APP / 'java/com/shamelessabyss/vesperwake'
ASSETS = APP / 'assets/prisma'
CPP = APP / 'cpp'
RS = ROOT / 'engine/eidolith/src'
UNKNOWN = 'unknown'
ATLAS = 'lanternfen.rgba.gz'
BOTH, CLASSIC, WORLD = 'Both', 'Classic', 'Continental'
rows = {}


def add(names, profile, role, trigger, use='visual only', producer=''):
    for name in names.split():
        rows[name] = dict(family=name, profile=profile, role=role, conditions=trigger,
                          encounter_and_persistence=use, producer=producer)


add('RANGE WOOD MOON', BOTH, 'sky', 'Lanternfen vista or expedition horizon above screen bottom')
add('SPAN', CLASSIC, 'backdrop', 'five spans around x=4+floorMod(seed,4) at datum-5')
add('CYPRESS', BOTH, 'backdrop', 'spring flanks or verge habitat 3/4 or hash%11=0')
add('SPOUT FALL', CLASSIC, 'effect', 'spring lip datum-4 with lower obstruction in live raster')
add('BASIN', CLASSIC, 'effect', 'fall strikes datum with four supported open neighbor columns')
add('SHOAL', CLASSIC, 'bank detail', 'fall strikes datum with open supported columns -5 and -4')
add('MIST', BOTH, 'effect', 'fall impacts or expedition camera >9 below local surface')
add('REED', BOTH, 'detail', 'exposed moss outside occupied road at unit>=14, heron or verge 7/8')
add('SKIPPER', CLASSIC, 'actor', 'Mosskipper sighting on bank', 'approach to see movement')
add('GLASS', CLASSIC, 'actor', 'Glassback sighting and strike warning', 'avoid windup, geometric fallback')
add('PICK', BOTH, 'hand', 'actor pass with AIR guide, phase plus equipment offset',
    'mine in reach, upgraded pick changes pose, terrain edits save')
add('ROOTS', BOTH, 'detail', 'lit air underground below tile 1/2, road stump, impact or shallow dry backing')
add('MOTH', BOTH, 'effect', 'in-view mirror moth around light or nonwestern spire')
add('SPIRE GRIT', BOTH, 'detail', 'nonwestern spire out of combat, deep parallax spire, verge 6 chips or duel sparks')
add('WILLOW', WORLD, 'backdrop', 'verge residual branch on first exposed solid with two cells clear',
    'cosmetic, separate from harvestable Wickwillow')
add('FRACTURE', WORLD, 'detail', 'verge 6 hash%3!=0, deep parallax hunt attachment, deep backing or Dig cursor')
add('WHEEL INTAKE', CLASSIC, 'structure', 'western plan in view, status >=0 except 1/2',
    'visit western catchment, flow drives wheel, damage affects structure')
add('FIND', BOTH, 'object and UI', 'spring slots with nonzero support, HUD or wild action 100..119, missing axe parts, stall and pack icons',
    'road harvest or use, slot flags gate repeat collection')
add('HERON', CLASSIC, 'actor', 'road outside combat with a[7]!=0', 'approach river, observe alert pose')
claim = 'trigger hunt at station, win and claim, WLD1 records history'
add('REGENT', BOTH, 'encounter', 'road combat or grounded dry Lanternfen Fen Crown', 'road combat or '+claim)
add('CARILLON', WORLD, 'encounter', 'Bell Eater in grounded Hollow Deeps vault', claim)
add('WIDOW', WORLD, 'encounter', 'Pearl Widow in grounded wet Auroral Sea', claim)
add('SCRIBE', WORLD, 'encounter', 'Storm Kite in open Thunderwreath sky or boss 6/10 arm', claim)
add('MASK', WORLD, 'encounter', 'hunt 5..10 by station, blight and age or boss 7 arm', claim)
add('HALO', WORLD, 'effect', 'duel, wild p[21]>8 or active upgraded relic or Market recovery marker')
add('RELIC', WORLD, 'hand', 'outside duel with WLD1 tools p[22]!=0', 'wild equipment and upgrades persist')
add('HATCHET', WORLD, 'hand', 'Grove open with owned axe, materials 120..122 then craft 123',
    'chop in reach, hone or reinforce, persists through death')
trees = ('rank winner over x±2 on natural non-air/non-bedrock/non-Lumen ledge, '
         '4 clear tiles (6 ancient), outside ruin guard, slope <=3 and climate gate beyond home, '
         'V2 reserves sites and weights deep substrate and flooded ground, or plant')
chop = 'Grove chop and take logs, changed roots and regrowth journaled'
add('BOUGH BOLE', WORLD, 'tree component', trees, chop)
ZONES = {'TRL1.FloodedClayVault':'1','TRL1.UnstableSandArch':'2','TRL1.DeepCrystalShaleCavern':'3'}
for name, zone in ZONES.items():
    add(name, 'Continental V2', 'deep backdrop', 'WorldPlan underground zone '+zone+
        ', TRL1 region 2'+zone+' and matching background and hazard, underground view',
        producer=r'trails.rs:f\[25\] = deep.background|WaterRoad.kt:3\s*\+\s*a\[25\]|eidolith_ruins.hpp:return drawDeepBackdrop|eidolith_lumen_vk.cpp:drawRuin\(')

for i, terrain in enumerate(['east x14..86 selected rise with clear crest',
                             'west x-95..-14 three-column gallery at depth 9..17',
                             'eastern shelf depth 2..6, three wet cells and earth bank'], 1):
    name = ('ridge', 'gallery', 'coast')[i-1]
    add('TRL1.'+name, WORLD, 'native structure', terrain, 'visit site, terrain edits persist',
        'trails.rs:fn plan|WaterRoad.kt:fun horizon|eidolith_lumen_vk.cpp:drawRuin\\(')
    add('WLD1.'+name, WORLD, 'native actor', terrain+' with clear '+('wet' if i == 3 else 'dry')+' ray',
        'observe or disturb, live movement transient', 'wild.rs:fn habitat_ok|WaterRoad.kt:fun animal|eidolith_lumen_vk.cpp:drawWild\\(')

for layer, condition in enumerate([
    'moss or surface earth', 'depth 1 earth by band', 'packed flag or edited earth',
    'depth 1 fen, Sporewood or band', 'depth 1 fen beside wet bank',
    'depth 3 band or untouched depth 4 sand plug', 'depth 3 alternate band',
    'depth 2 earth', 'loose source or poured sand', 'remaining earth',
    'stone adjusted depth <=7', 'stone adjusted depth 8..20', 'stone adjusted depth >20',
    'pinned support', 'dry air depth 0..2', 'dry air depth 3..9', 'dry air depth >=10',
    'wall flag in air'], 1):
    name = 'topsoil loam packed peat mud redClay paleClay silt sand sandstone shale limestone basalt brace shallowWall deepWall abyssWall wallpaper'.split()[layer-1]
    action = {9:'undercut or pour, cave-in and settled matter saved',
              14:'fit or remove timber brace, saved',
              18:'fit or remove wallpaper, saved'}.get(layer, 'visual backing' if layer>14 else 'dig base tile, edits persist, appearance derived')
    add('drift.'+name, WORLD, 'layer '+str(layer), condition, action,
        'drift.rs:fn layer|RootsScene.kt:geology|MainActivity.kt:scenery.*soil')
add('grove.stair', WORLD, 'construction', 'valid placement, 2 timber', 'build stair 129, journaled',
    'grove.rs:const STAIR|eidolith_grove.hpp:drawTree')
add('market.stall', WORLD, 'trade', 'Market page, supported spawn vicinity and clear reach',
    'sell timber or purchase lamp, soil or wood, balances saved', 'hearth.rs:fn hearth_anchor|RootsScene.kt:p\\[27\\] and 8|MainActivity.kt:roots.*hands')
add('market.pack', WORLD, 'recovery', 'Market page after fatal injury with cargo', 'respawn and recover at marker, packs saved',
    'hearth.rs:fn hearth_damage|RootsScene.kt:p\\[13\\]>0|MainActivity.kt:roots.*hands')
add('market.coins', WORLD, 'UI', 'market open', 'integer wallet persists',
    'hearth.rs:fn hearth_frame|RootsPanel.kt:p\\[15\\]')
add('lamp ore', BOTH, 'light and mineral', 'exposed vein or placed Lumen',
    'mine or place, tile edits persist', 'MainActivity.kt:oreAppearance\\[i\\]')
for channel in ['terrain','surveyor']:
    add(channel, BOTH, 'PNG', 'visible terrain or player pose', 'world and player saved',
        'MainActivity.kt:PrismaAtlas.'+channel.upper()+'_ASSET')
add('grove.logs', WORLD, 'harvest', 'after falling, stage 5', 'take logs for timber, stump persists',
    'grove.rs:const LOGS|eidolith_grove.hpp:if\\(stage==5\\)')
add('grove.stump', WORLD, 'regrowth', 'stage 6 after harvest', 'wait for growth journal',
    'grove.rs:const STUMP|eidolith_grove.hpp:stage==6')
add('grove.sapling', WORLD, 'growth', 'player planting or growth, stage 1', 'protected journal root',
    'grove.rs:const SAPLING|eidolith_grove.hpp:small=stage==1')
add('grove.kit', WORLD, 'craft', 'Grove page before axe', 'collect branch, bark cord and flake to craft axe',
    'grove.rs:fn grove_frame|RootsScene.kt:p\\[23\\] and')
add('drift.warning', WORLD, 'effect', 'Dig page, loose roof 2..4', 'brace or escape',
    'drift.rs:fn drift_frame|RootsScene.kt:p\\[17\\] in 2\\.\\.4')
add('rain', BOTH, 'effect', 'rain window and effects pass', producer='MainActivity.kt:Lanternfen.rain')
add('steppe', BOTH, 'detail', 'exposed moss outside occupied road at unit>=14', producer='MainActivity.kt:SteppeSurface.variant')


def read(path):
    return path.read_text(encoding='utf-8') if path.exists() else ''


def digest(data):
    return hashlib.sha256(data).hexdigest()


def apk_asset(apk, filename, expected):
    if not apk:
        return UNKNOWN
    for key in dict.fromkeys([filename.removesuffix('.gz'), filename]):
        try:
            data = apk.read('assets/prisma/'+key)
        except KeyError:
            continue
        if key.endswith('.gz'):
            data = gzip.decompress(data)
        if data == expected:
            return 'matched '+key
        return 'bytes differ '+key
    return 'absent'


def frames(data, coords):
    x, y, w, h, count, ticks = coords
    if min(w,h,count) < 1 or ticks < 0 or len(data) != 512**2*4:
        raise ValueError('invalid metadata or page length')
    for f in range(count):
        l = x + f*(w+4)
        if min(l,y)<2 or l+w>510 or y+h>510:
            raise ValueError('overflow')
        pixels = bytearray()
        for j in range(y-2,y+h+2):
            i = 4*(512*j+l)
            if j < y or j >= y+h:
                edge = data[i-8:i+4*w+8]
            else:
                pixels.extend(data[i:i+4*w])
                edge = data[i-8:i]+data[i+4*w:i+4*w+8]
            if any(edge[3::4]):
                raise ValueError('occupied gutter frame '+str(f))
        yield l, pixels


def locate(path, pattern):
    for i, line in enumerate(read(path).splitlines(), 1):
        if not line.lstrip().startswith('//') and re.search(pattern, line):
            return f'{path.name}:{i}'
    return 'missing '+path.name


def link(spec):
    file, pattern = spec.split(':',1)
    base = {'.hpp':CPP, '.cpp':CPP, '.kt':JAVA, '.rs':RS}[Path(file).suffix]
    return locate(base/file, pattern)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--game-root', type=Path, help='Clean Vesperwake worktree for the APK revision')
    p.add_argument('--out', type=Path, required=True)
    p.add_argument('--apk', type=Path)
    p.add_argument('--survey', type=Path, help='roots-survey-regions.csv, one row per habitat in a sampled window')
    p.add_argument('--zones', type=Path, help='V2 roots-survey-zones.csv, one row per zone in a sampled window')
    p.add_argument('--table', type=Path)
    global ROOT, APP, JAVA, ASSETS, CPP, RS
    args = p.parse_args()
    if args.game_root:
        ROOT = args.game_root.resolve(strict=True)
        APP = ROOT / 'app/src/main'
        JAVA = APP / 'java/com/shamelessabyss/vesperwake'
        ASSETS = APP / 'assets/prisma'
        CPP = APP / 'cpp'
        RS = ROOT / 'engine/eidolith/src'
        if not (JAVA/'MainActivity.kt').is_file() or not (RS/'roots.rs').is_file():
            p.error('expected a Vesperwake source checkout')
    git = ['git', '-c', 'safe.directory='+ROOT.as_posix(), '-C', str(ROOT)]
    try:
        rev = subprocess.check_output(git+['rev-parse','HEAD'], text=True).strip()
        if subprocess.check_output(git+['status','--porcelain','--','app/src','engine/eidolith/src','engine/eidolith/examples/roots_survey.rs','tools/lanternfen.py','tools/roots_coverage.py']):
            rev += '+working'
    except (OSError, subprocess.CalledProcessError):
        rev = UNKNOWN
    atlas = gzip.decompress((ASSETS/ATLAS).read_bytes())
    apk = zipfile.ZipFile(args.apk) if args.apk else None
    packaged = apk_asset(apk, ATLAS, atlas)
    apk_sha = digest(args.apk.read_bytes()) if apk else UNKNOWN
    metadata = {}
    for name, numbers in re.findall(r'^\s+([A-Z_0-9]+)\(([\d, ]+)\)', read(JAVA/'FenArt.kt'), re.M):
        if name in metadata:
            raise ValueError('duplicate name '+name)
        metadata[name] = tuple(map(int,numbers.split(',')))
        if name not in rows:
            add(name, UNKNOWN, 'UNASSIGNED', UNKNOWN, UNKNOWN)
    callers = {}
    for path in sorted(JAVA.glob('*.kt')):
        for i,line in enumerate(read(path).splitlines(),1):
            if line.lstrip().startswith('//') or 'art==FenArt.' in line:
                continue
            for name in set(re.findall(r'FenArt\.([A-Z_0-9]+)',line)):
                callers.setdefault(name,[]).append(f'{path.name}:{i}')
    native = CPP/'eidolith_grove.hpp'
    tree_links = 'grove.rs:fn trees_frame|RootsScene.kt:forest|MainActivity.kt:scenery.*canopy|eidolith_lumen_vk.cpp:drawTree\\('
    for name, coords in [('BOUGH',(2,282,23,14,4)), ('BOLE',(283,320,16,22,1))]:
        if metadata.get(name,())[:5] != coords:
            raise ValueError('native UV contract '+name)
        callers[name] = [locate(native, r'320\.f:282\.f')] + list(map(link,tree_links.split('|')))
    for key in ('SPAN','INTAKE','FALL','WHEEL','BASIN','MIST'):
        if key in rows and any(c.startswith('RiverScene.kt:') for c in callers.get(key,[])):
            rows[key]['profile']=BOTH
            rows[key]['conditions']+=' / Deep Country when accepted by RiverScene.waterworks'
    add('kit.worn', WORLD, 'gear', 'Deep Country, one or more worn items, action pose allows hands',
        'equip, stow, spend ammunition, retain BLT1', 'kit.rs:fn kit_frame|MainActivity.kt:kit.outfit|KitArt.kt:fun RootsPanel.outfit')
    add('channel.home', WORLD, 'receiver', 'active Home pilot, clear channel and native flow',
        'bore, divert and harvest, saved LET1', 'leat.rs:fn river_frame|RiverScene.kt:if.stream|MainActivity.kt:scenery.*waterworks')
    add('channel.flint', WORLD, 'ore', 'uncovered and intact reserved flint face',
        'mine each flake once, depleted VSPR', 'leat.rs:let flint_face|RootsScene.kt:0x600000|MainActivity.kt:roots.*hands')
    add('range.visitor', WORLD, 'fauna', 'V2 habitat, media and movement admission',
        'dodge, approach herbs or drive away, transient', 'wild.rs:fn local_fauna|WaterRoad.kt:fun animal|MainActivity.kt:road.*animal')
    survey = {}
    versions = set()
    windows = set()
    zones = {}
    zone_hash = UNKNOWN
    survey_hash = digest(args.survey.read_bytes()) if args.survey else UNKNOWN
    if args.survey:
        with args.survey.open(encoding='utf-8-sig') as f:
            for s in csv.DictReader(f):
                versions.add(s.get('terrain_version','1'))
                windows.add((s['seed'],s['size'],s['window'],s['left_x'],s['top_y'],s['y_offset']))
                survey.setdefault(s['habitat'],[]).append(s)
        if versions not in ({'1'},{'2'}):
            p.error('use a nonempty single-profile survey')
        if versions=={'2'} and not args.zones:
            adjacent = args.survey.with_name('roots-survey-zones.csv')
            if adjacent.exists():
                args.zones = adjacent
    profile = next(iter(versions),UNKNOWN)
    if args.zones:
        if profile!='2':
            p.error('--zones requires a V2 regional survey')
        zone_hash = digest(args.zones.read_bytes())
        with args.zones.open(encoding='utf-8-sig') as f:
            for s in csv.DictReader(f):
                key = (s['seed'],s['size'],s['window'],s['left_x'],s['top_y'],s['y_offset'])
                if s['terrain_version']!='2' or s['zone_id'] not in ZONES.values() or key not in windows:
                    p.error('zone survey does not match the V2 terrain windows')
                zones.setdefault(s['zone_id'],[]).append(s)
    habitats = re.search(r'pub enum Habitat \{([^}]+)',read(RS/'genesis.rs'))[1]
    species = re.findall(r'grain\([^)]+\),\s*// ([^\n]+)',read(RS/'grove.rs'))
    for habitat, wood in zip(re.findall(r'(\w+),',habitats),species,strict=True):
        add('grove.'+habitat, WORLD, 'species', wood+' in '+habitat+' / '+trees, chop, tree_links)
    occupied = {}
    errors = []
    for name, row in rows.items():
        flags = []
        source = row['producer']
        row.update(revision=rev, apk_sha256=apk_sha, asset_sha256='n/a', packaged='code only',
                   frames='n/a', source_alpha_texels='n/a', sample=UNKNOWN)
        for key in 'loaded eligible accepted visible emitted admitted sampled_pixels interacted capture'.split():
            row[key] = UNKNOWN
        row['survey_sha256'] = survey_hash if row['role']=='species' else 'n/a'
        row['survey_terrain'] = profile if row['role']=='species' or name in ZONES else 'n/a'
        row['measurement'] = 'tree packet' if row['role']=='species' else UNKNOWN
        row['culling'] = 'pass and batch limit, HUD reservation'
        if name in ('BOUGH','BOLE','grove.stair','grove.logs','grove.stump','grove.sapling') or row['role']=='species':
            row['culling'] = 'artReady, 24 nearby columns nearest first, native room >=44, forest <=352 quads, behind terrain'
        elif name.startswith('drift.'):
            row['culling'] = 'actor pass, Dig or active RRT1, 16x28 window, ordinary batch'
        elif name.startswith('WLD1.'):
            row['culling'] = 'one actor packet, bounds expanded 3 tiles, native room >=48'
        elif name in ZONES:
            row['culling'] = 'expedition background, replaces horizon, cap 96 behind tile and light passes'
            row['measurement'] = 'TRL1 packet at four-clear support'
            row['survey_sha256'] = zone_hash
            samples = zones.get(ZONES[name],[])
            if samples:
                row['eligible'] = sum(int(s['eligible']) for s in samples)
                row['accepted'] = sum(int(s['trl1_packets']) for s in samples)
                first = next((s for s in samples if int(s['trl1_packets'])),None)
                if first:
                    row['sample'] = 'V2 / {seed} {size} ({first_x},{first_y}) local / {window}'.format(**first)
                if row['eligible']!=row['accepted']:
                    flags.append('TRL1 producer mismatch')
            elif profile=='2':
                flags.append('zone unsampled')
            else:
                row['survey_terrain']='n/a'
        elif name.startswith('TRL1.'):
            row['culling'] = 'one site packet, native cap 400, per-box clipping behind tiles'
        elif not source:
            priority = 'critical' if 'art==FenArt.'+name in read(JAVA/'Lanternfen.kt') else 'ordinary'
            row['culling'] = 'artReady, frame and size gate, '+priority+' quad budget'
        if (name.startswith(('market.', 'grove.', 'drift.')) or name in ('HATCHET','BOLE','BOUGH')):
            row['culling'] = 'WLD1 outside duel, '+row['culling']
        if not source:
            row['producer'] = ', '.join(callers.get(name,[]))
            if name=='HATCHET':
                row['producer'] += ', '+link('MainActivity.kt:roots.*hands')
            if not re.search(r"""(?:sprite|inset)\(['"]"""+name+r"""['"]""",read(ROOT/'tools/lanternfen.py')):
                flags.append('check generator')
            row.update(asset_sha256=digest(atlas), packaged=packaged)
            if name not in metadata:
                flags.append('missing metadata')
            else:
                coords = metadata[name]
                row['frames'] = coords[4]
                counts = []
                seen = set()
                try:
                    for i,(x,pixels) in enumerate(frames(atlas,coords)):
                        counts.append(sum(1 for a in pixels[3::4] if a))
                        if not counts[-1]:
                            flags.append(f'empty frame {i}')
                        if digest(pixels) in seen:
                            flags.append(f'duplicate frame {i}')
                        seen.add(digest(pixels))
                        for y in range(coords[1],coords[1]+coords[3]):
                            for j in range(x,x+coords[2]):
                                if (j,y) in occupied:
                                    raise ValueError('overlap with '+occupied[j,y])
                                occupied[j,y] = name
                except ValueError as e:
                    flags.append(str(e))
                row['source_alpha_texels'] = '/'.join(map(str,counts))
            if row['role']=='UNASSIGNED':
                flags.append('unassigned')
            if name=='SHOAL' and 'FenArt.SHOAL,0,' in read(JAVA/'Lanternfen.kt'):
                flags.append('frames 1 and 2 unselected')
        else:
            row['producer'] = ', '.join(map(link,source.split('|')))
            if name in ('terrain','surveyor'):
                filename = name+'_atlas.png'
                data = (ASSETS/filename).read_bytes()
                row.update(asset_sha256=digest(data), packaged=apk_asset(apk,filename,data))
        if (not source and not callers.get(name)) or 'missing ' in row['producer']:
            flags.append('unresolved source link')
        if row['packaged'].startswith(('absent','bytes differ')):
            flags.append('verify APK')
        row.update(direct_target=UNKNOWN, left_target=UNKNOWN, right_target=UNKNOWN,
                   overlap=UNKNOWN,site_overlap=UNKNOWN,ordered_packet_diff=UNKNOWN,
                   water_anchors=UNKNOWN,full_clear_gap=UNKNOWN)
        if row['role']=='species' and args.survey:
            samples = survey.get(name.split('.')[1],[])
            for key in ['eligible','accepted','direct_target','left_target','right_target']:
                row[key] = sum(int(s[key]) for s in samples) if samples else UNKNOWN
            first = next((s for s in samples if int(s['accepted'])),None)
            if not first:
                flags.append('no observed placement' if samples else 'habitat unsampled')
            else:
                row['sample'] = 'V'+profile+' / {species} / {seed} {size} ({first_x},{first_y}) local / {window}'.format(**first)
            for key in ['overlap','site_overlap','ordered_packet_diff','water_anchors','full_clear_gap']:
                aggregate = max if key=='full_clear_gap' else sum
                n = aggregate(int(s[key]) for s in samples) if samples else UNKNOWN
                row[key] = n
                if samples and n and key not in ('water_anchors','full_clear_gap'):
                    flags.append(key+'='+str(n))
            lost = row['accepted']-sum(int(s['direct_target']) for s in samples) if samples else 0
            if lost:
                flags.append('direct target misses='+str(lost))
        row['review'] = ', '.join(flags) or 'runtime unverified'
        if flags:
            errors.append(name+' '+row['review'])
    with args.out.open('w',newline='',encoding='utf-8') as f:
        w = csv.DictWriter(f,fieldnames=list(next(iter(rows.values()))))
        w.writeheader()
        w.writerows(rows.values())
    if apk:
        apk.close()
    if args.table:
        with args.table.open('w',encoding='utf-8') as f:
            print('# Roots asset coverage\n\nBase',rev,'\n\nAtlas in APK',packaged,file=f)
            print('\nTerrain profile',profile,'across',len(windows),'windows. Counts are tree packets or Deep Country field packets on four-cell-clear supports. Windows may overlap. Rendering and interaction stages remain unknown. Source links and frame alpha counts are in the CSV.',file=f)
            if args.zones:
                print('\nZone survey SHA256',zone_hash,'. Field packets precede the camera depth check.',file=f)
            print('\nTree survey SHA256',survey_hash,'. Longest eligible empty runs and water matter over anchor tiles are recorded per species in the CSV. The latter is a terrain query.',file=f)
            print('\n|Family|Profile|Role|Placement or trigger|Eligible|Accepted|Review|\n|---|---|---|---|---:|---:|---|',file=f)
            for r in rows.values():
                print('|{family}|{profile}|{role}|{conditions}|{eligible}|{accepted}|{review}|'.format(**r),file=f)
    print(len(metadata),'FenArt families,',sum(v[4] for v in metadata.values()),'frames,',len(rows),'total rows')
    if args.survey:
        print('V'+profile,len(windows),'windows,',sum(r['accepted'] for r in rows.values() if r['role']=='species' and isinstance(r['accepted'],int)), 'accepted trees')
    print('\n'.join(errors))


if __name__ == '__main__':
    main()
