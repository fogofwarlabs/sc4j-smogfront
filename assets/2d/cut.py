# Cuts the pictures of source/ into game files in the pack: icons, cursors, effect sheets, projectiles, decals, emblems, logo and the
# density picture of the smog, and the wide banner of docs/branding/ into the launcher banner of the mod. Each picture gets a base size
# and, for interface pictures, a "-2x" version for larger interface scales. World pictures have one size; the effect sheets are block
# sheets (assets/render/blocks.py) at the density of the sprites.
# Usage: python assets/2d/cut.py, then python assets/pack_index.py
import os, sys, json
from PIL import Image
import numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'render'))
from blocks import write_blocks
from scale import BASE_PPM, WORLD_PPM

HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, 'source'); OUT = os.path.normpath(os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'smogfront', 'pack'))
META = os.path.normpath(os.path.join(HERE, '..', '..', 'src', 'main', 'resources', 'meta'))  # launcher banner
BRANDING = os.path.normpath(os.path.join(HERE, '..', '..', 'docs', 'branding'))
report = []

def load(path):
    a = np.array(Image.open(os.path.join(ROOT, path)).convert('RGBA')).astype(np.float32)
    return a

def clean_alpha(a, floor=16.0, top=250.0):
    out = a.copy(); out[..., 3] = np.clip((a[..., 3] - floor) * 255.0 / (top - floor), 0, 255); return out

def black_to_alpha(a):
    peak = a[..., :3].max(axis=2); alpha = np.clip(peak * 1.15, 0, 255)
    out = np.zeros_like(a); np.divide(a[..., :3] * 255.0, alpha[..., None], out=out[..., :3], where=alpha[..., None] > 0)
    out[..., :3] = np.clip(out[..., :3], 0, 255); out[..., 3] = alpha; return out

def segments(profile, expected, gap):
    runs = []; start = None
    for i, on in enumerate(list(profile) + [False]):
        if on and start is None: start = i
        elif not on and start is not None: runs.append([start, i]); start = None
    merged = []
    for run in runs:
        if merged and run[0] - merged[-1][1] < gap: merged[-1][1] = run[1]
        else: merged.append(run)
    while len(merged) > expected:
        gaps = [merged[i + 1][0] - merged[i][1] for i in range(len(merged) - 1)]; i = int(np.argmin(gaps))
        merged[i][1] = merged[i + 1][1]; del merged[i + 1]
    return merged if len(merged) == expected else None

def split(a, columns, rows, threshold=40.0, grid=False):
    """The parts of a sheet in reading order, each cut to its own bounds; by empty gaps, else by an even grid."""
    solid = a[..., 3] > threshold; h, w = solid.shape; parts = []
    even_rows = [[h * r // rows, h * (r + 1) // rows] for r in range(rows)]
    bands = even_rows if grid else segments(solid.any(axis=1), rows, 6) or even_rows
    for top, bottom in bands:
        even_columns = [[w * c // columns, w * (c + 1) // columns] for c in range(columns)]
        cells = even_columns if grid else segments(solid[top:bottom].any(axis=0), columns, 10) or even_columns
        for left, right in cells:
            ys, xs = np.nonzero(solid[top:bottom, left:right])
            if len(xs) == 0: parts.append(a[top:bottom, left:right]); continue
            parts.append(a[top + ys.min():top + ys.max() + 1, left + xs.min():left + xs.max() + 1])
    return parts

def image_of(a): return Image.fromarray(a.round().clip(0, 255).astype(np.uint8), 'RGBA')

def resize(a, size):
    """Resizes with premultiplied alpha, so edges keep their colour."""
    p = a.copy(); p[..., :3] *= p[..., 3:4] / 255.0
    r = np.array(Image.fromarray(p.round().clip(0, 255).astype(np.uint8), 'RGBa').resize(size, Image.LANCZOS)).astype(np.float32)
    out = r.copy(); np.divide(r[..., :3] * 255.0, r[..., 3:4], out=out[..., :3], where=r[..., 3:4] > 0); return out

def fit(a, box, margin=0.06, align='center'):
    """The part scaled to fit a box of (width, height) with a margin, on a transparent canvas of that box."""
    bw, bh = box; h, w = a.shape[:2]
    k = min(bw * (1 - 2 * margin) / w, bh * (1 - 2 * margin) / h)
    size = (max(1, round(w * k)), max(1, round(h * k))); small = resize(a, size)
    canvas = np.zeros((bh, bw, 4), np.float32); x = (bw - size[0]) // 2; y = (bh - size[1]) // 2 if align == 'center' else bh - size[1] - round(bh * margin)
    canvas[y:y + size[1], x:x + size[0]] = small; return canvas

def save(a, path, definition=None):
    target = os.path.join(OUT, path); os.makedirs(os.path.dirname(target), exist_ok=True)
    image_of(a).save(target, optimize=True)
    if definition is not None: json.dump(definition, open(target[:-4] + '.json', 'w', newline='\n'), indent=1)

def save_pair(part, folder, name, base, margin=0.06, definition=None):
    for n, suffix in ((1, ''), (2, '-2x')):
        d = None
        if definition is not None:
            d = {'image': name + suffix + '.png'}; d.update({k: ({kk: vv * n for kk, vv in v.items()} if isinstance(v, dict) else v) for k, v in definition.items()})
        save(fit(part, (base[0] * n, base[1] * n), margin), '%s/%s%s.png' % (folder, name, suffix), d)

# icons and cursors
SHEETS = [
    ('icons/icons-commands.png', 5, 2, 'icons/command', (32, 32), ['move', 'stop', 'attack', 'patrol', 'hold', 'gather', 'build', 'repair', 'rally', 'cancel']),
    ('icons/icons-upgrades.png', 5, 2, 'icons/upgrade', (32, 32), ['infantry-weapon', 'infantry-armour', 'vehicle-weapon', 'vehicle-plating', 'air-weapon', 'air-plating', 'range', 'speed', 'sight', 'energy']),
    ('icons/icons-resources.png', 3, 2, 'icons/resource', (24, 24), ['alloy', 'condensate', 'energy', 'supply-seren', 'supply-faber', 'supply-caligo']),
    ('icons/icons-abilities-1.png', 5, 2, 'icons/ability', (32, 32), ['brace', 'siege-stance', 'purify', 'lockdown', 'deploy', 'pack', 'swap-module', 'capture', 'salvage', 'remote-stop']),
    ('icons/icons-abilities-2.png', 5, 2, 'icons/ability', (32, 32), ['emergency-repair', 'pressure-wave', 'hijack', 'overcharge', 'rebuild', 'tether', 'smoke-screen', 'deep-smog', 'choke', 'dive']),
    ('icons/icons-abilities-3.png', 5, 2, 'icons/ability', (32, 32), ['rouse-machine', 'set-up-camp', 'upgrade-camp', 'lift', 'drop', 'return-cargo', 'dismantle', 'advanced-build', 'follow', 'scatter']),
]
def opaque(a):
    """Scales the alpha so the solid parts of a picture are fully solid, and its light parts to one brightness."""
    solid = a[..., 3][a[..., 3] > 40]; peak = np.percentile(solid, 90) if len(solid) else 255.0
    out = a.copy(); out[..., 3] = np.clip(a[..., 3] * 255.0 / peak, 0, 255)
    light = np.percentile(a[..., :3].max(axis=2)[a[..., 3] > 40], 90) if len(solid) else 225.0  # every sheet gets the same light ash
    out[..., :3] = np.clip(a[..., :3] * 228.0 / light, 0, 255); return out
for path, columns, rows, folder, base, names in SHEETS:
    parts = split(clean_alpha(load(path)), columns, rows, grid='abilities' in path)
    if 'abilities' in path: parts = [opaque(part) for part in parts]  # per icon: the icons of a sheet differ
    for part, name in zip(parts, names): save_pair(part, folder, name, base)
    report.append('%s: %d pictures of %dx%d and 2x' % (folder, len(parts), base[0], base[1]))
# cursor hot spots as fractions of the picture: the pointer's tip, else the centre
HOT = {'pointer': (0.08, 0.08), 'rally': (0.2, 0.92)}
parts = split(clean_alpha(load('icons/cursors.png')), 4, 2, grid=True)  # some cursors are made of separate pieces
for part, name in zip(parts, ['pointer', 'select', 'attack', 'move', 'forbidden', 'rally', 'scroll', 'target']):
    fx, fy = HOT.get(name, (0.5, 0.5)); anchor = None
    for n, suffix in ((1, ''), (2, '-2x')):
        size = 32 * n; picture = fit(part, (size, size), 0.03)
        ys, xs = np.nonzero(picture[..., 3] > 40)
        # the engine takes a detail only when its anchor is exactly n times the base anchor
        anchor = {'x': int(round(xs.min() + (xs.max() - xs.min()) * fx)), 'y': int(round(ys.min() + (ys.max() - ys.min()) * fy))} if anchor is None else {'x': anchor['x'] * 2, 'y': anchor['y'] * 2}
        save(picture, 'cursors/%s%s.png' % (name, suffix), {'image': name + suffix + '.png', 'anchor': anchor})
report.append('cursors: %d pictures of 32x32 and 2x, with hot spots' % len(parts))

# effects: 8 frames in one row; black background becomes alpha. Base sizes are at WORLD_PPM pixels per metre; the sheets hold BASE_PPM, as
# block sheets (blocks.py) the game draws at WORLD_PPM / BASE_PPM of their size at zoom 1.
EFFECT_SCALE = BASE_PPM // WORLD_PPM
EFFECTS = [  # name, on black, base frame (width, height), anchor as fractions
    ('fx-explosion-small', True, (36, 48), (0.5, 0.5)), ('fx-explosion-large', True, (84, 112), (0.5, 0.5)), ('fx-muzzle-flash', True, (36, 48), (0.1, 0.5)),
    ('fx-impact-sparks', True, (24, 32), (0.5, 0.5)), ('fx-weld-sparks', True, (18, 24), (0.5, 0.5)), ('fx-fire-loop', True, (36, 48), (0.5, 0.92)),
    ('fx-smoke-puff', False, (36, 48), (0.5, 0.5)), ('fx-dust-puff', False, (36, 48), (0.5, 0.5)),
    ('fx-smoke-screen', False, (96, 128), (0.5, 0.62)), ('fx-choke', False, (48, 64), (0.5, 0.5), 110.0), ('fx-bone-hit', False, (36, 48), (0.5, 0.5)),
]
for name, on_black, base, anchor, *floor in EFFECTS:
    a = load('effects/%s.png' % name); a = black_to_alpha(a) if on_black else clean_alpha(a, floor[0] if floor else 24.0)
    h, w = a.shape[:2]; ch, cw = h // 2, w // 4
    crossing = max(a[:, cw * c - 1:cw * c + 1, 3].mean() for c in (1, 2, 3)) + a[ch - 1:ch + 1, :, 3].mean()
    if crossing > 5.0:  # the effect reaches the cell border: fade every cell out toward its edges so no straight cut shows
        vy = (np.arange(ch) + 0.5) / ch * 2 - 1; vx = (np.arange(cw) + 0.5) / cw * 2 - 1; radius = np.sqrt(vy[:, None] ** 2 + vx[None, :] ** 2)
        fade = np.tile(np.clip((1.0 - radius) / 0.28, 0, 1), (2, 4)); a[:ch * 2, :cw * 4, 3] *= fade * fade * (3 - 2 * fade)
    n = EFFECT_SCALE; fw, fh = base[0] * n, base[1] * n; sheet = np.zeros((fh, fw * 8, 4), np.float32)
    for i in range(8):
        cell = a[(i // 4) * ch:(i // 4 + 1) * ch, (i % 4) * cw:(i % 4 + 1) * cw]
        if cell.shape[0] < fh or cell.shape[1] < fw: sys.exit('effects/%s: source cells of %dx%d are smaller than %dx%d' % (name, cell.shape[1], cell.shape[0], fw, fh))
        sheet[:, i * fw:(i + 1) * fw] = resize(cell, (fw, fh))
    target = os.path.join(OUT, 'effects', name); colour = sheet.round().clip(0, 255).astype(np.uint8)
    write_blocks(target + '.blocks', colour, np.zeros(colour.shape[:2], np.uint8), 8, fw, fh, 8)
    json.dump({'blocks': name + '.blocks', 'frameWidth': fw, 'frameHeight': fh, 'columns': 8, 'rows': 1, 'pixelsPerMetre': BASE_PPM, 'texelsPerUnit': n,
               'anchor': {'x': round(base[0] * anchor[0]) * n, 'y': round(base[1] * anchor[1]) * n}}, open(target + '.json', 'w', newline='\n'), indent=1)
    if os.path.exists(target + '.png'): os.remove(target + '.png')
    report.append('effects/%s: 8 frames of %dx%d; alpha on the cell borders %.1f of 255' % (name, fw, fh, crossing))
parts = split(black_to_alpha(load('effects/fx-projectiles.png')), 3, 2, 30.0)
for part, name in zip(parts, ['tracer', 'shell', 'rocket', 'missile', 'gas-bolt', 'flame']):
    h, w = part.shape[:2]; k = 20.0 / max(w, 1) if name in ('tracer', 'shell', 'flame') else 32.0 / max(w, 1)
    for n, suffix in ((1, ''),):
        size = (max(2, round(w * k) * n), max(2, round(h * k) * n)); save(resize(part, size), 'effects/projectile-%s%s.png' % (name, suffix))
count = len(parts)
parts = split(clean_alpha(load('effects/fx-projectiles-caligo.png'), 30.0), 3, 2, 30.0, grid=True)
for part, name in zip(parts, ['harpoon-tethered', 'harpoon', 'smoke-pot', 'shot', 'smoke-bolt', 'claw']):
    h, w = part.shape[:2]; k = (20.0 if name == 'shot' else 32.0) / max(w, 1)
    for n, suffix in ((1, ''),):
        size = (max(2, round(w * k) * n), max(2, round(h * k) * n)); save(resize(part, size), 'effects/projectile-%s%s.png' % (name, suffix))
report.append('effects/projectile-*: %d pictures, facing right' % (count + len(parts)))

# decals: one metre is 16 pixels at the base size
DECALS = [('terrain/decals-scorch.png', ['scorch-small-1', 'scorch-small-2', 'scorch-small-3', 'scorch-large-1', 'scorch-large-2', 'scorch-large-3'], [24, 24, 24, 56, 56, 56], 30.0),
          ('terrain/decals-craters.png', ['crater-1', 'crater-2', 'crater-3', 'stain-oil', 'stain-rust', 'debris'], [36, 56, 44, 40, 48, 40], 70.0)]
for path, names, widths, floor in DECALS:
    parts = split(clean_alpha(load(path), floor), 3, 2, 30.0)
    for part, name, width in zip(parts, names, widths):
        h, w = part.shape[:2]
        for n, suffix in ((1, ''),): save(resize(part, (width * n, max(2, round(h * width / w)) * n)), 'decals/%s%s.png' % (name, suffix))
    report.append('decals from %s: %d pictures' % (path, len(parts)))

# menu art
for name in ('emblem-seren', 'emblem-faber', 'emblem-caligo'):
    part = split(clean_alpha(load('menu/%s.png' % name)), 1, 1)[0]; save_pair(part, 'emblems', name[7:], (128, 128), 0.02)
part = split(clean_alpha(load('menu/logo.png'), 20.0), 1, 1, 24.0)[0]; h, w = part.shape[:2]
for n, suffix in ((1, ''), (2, '-2x')): save(resize(part, (640 * n, round(h * 640 / w) * n)), 'screens/logo%s.png' % suffix)
os.makedirs(META, exist_ok=True)
banner = Image.open(os.path.join(BRANDING, 'banner-wide.png')).convert('RGB')
# the launcher shows the banner as a strip of about 7:1 with the caption over its lower part: cut the band with the towers
banner = banner.resize((1792, 1792 * banner.height // banner.width), Image.LANCZOS); top = round(banner.height * 0.34)
banner.crop((0, top, 1792, top + 256)).save(os.path.join(META, 'banner.png'), optimize=True)
report.append('emblems 128x128 and 2x; logo 640 wide and 2x; meta/banner.png 1792x256')

# the density picture of the smog, 8 m wide
smog = Image.open(os.path.join(ROOT, 'terrain/smog-overlay.png')).convert('L')
smog.resize((128, 128), Image.LANCZOS).save(os.path.join(OUT, 'tiles', 'smog-density.png'))
report.append('tiles/smog-density: 128x128, grey')
print('\n'.join(report))
