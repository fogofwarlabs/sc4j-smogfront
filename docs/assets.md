# Assets

**English** | [한국어](assets.ko.md)

`assets/` holds the models, the source pictures and the scripts that build files of `src/main/resources/smogfront/`. The game builds and runs without them.

- [Requirements](#requirements)
- [Layout](#layout)
- [Sprites](#sprites)
- [Ground tiles](#ground-tiles)
- [Pictures and fonts](#pictures-and-fonts)
- [Maps](#maps)
- [Pack index](#pack-index)

## Requirements

Python 3.12 with `assets/requirements.txt`, and Blender 5.2 LTS for the sprites and the ground tiles. Run the commands from the repository root.

```powershell
python -m pip install -r assets/requirements.txt
```

The scripts take the Blender executable from `--blender <executable>`, else from the environment variable `BLENDER`, else `blender` on the path. They write rendered frames, sprite previews and logs to `.cache/`.

## Layout

| Path | Contents |
|---|---|
| `assets/models/<faction>/<asset>.blend` | 3D models with their animation clips |
| `assets/models/loops.json` | clips of every model, `true` for a clip that loops |
| `assets/render/` | sprites and production icons from the models |
| `assets/terrain/` | ground tilesets |
| `assets/2d/` | interface, effects, menu pictures and fonts; the pictures they are cut from are in `assets/2d/source/` |
| `assets/fonts/` | Hangul fonts of the font sheets |
| `assets/maps/` | custom maps, campaign missions and map tools |
| `assets/pack_index.py` | index of the pack |

## Sprites

```powershell
python assets/render/bake.py [--blender <executable>] [--workers 3] [--resume] [asset ...]
```

Renders the models, writes their sheets to `pack/sprites/<asset>/` and their icons to `pack/icons/production/`, and writes the pack index. Without asset names it bakes every model; `--resume` keeps the frames that are already rendered.

| Script | Part |
|---|---|
| `render_sprites.py` | renders the frames of a model in Blender |
| `assemble.py` | builds the sheets from the frames |
| `icons.py` | draws the production icons |
| `frames.py` | reads the rendered frames |
| `blocks.py` | reads and writes `.blocks` files |
| `scale.py` | pixels per metre of the sheets, and the models of people |
| `parts.py` | assets that are a part of a model, such as a turret, with their facings |
| `muzzles.py` | parts of a model that shots leave from |
| `flyers.py` | assets of flying units |

Rules of a model:

- A clip is an NLA track with the name of the clip, on objects or on material node trees.
- The material named `team` shows the team colour.
- A part without a track in a clip stands as at the end of Construct or SetUp when one of them moves it, else as at the start of the first clip that moves it.
- An asset with a Walk, Drive or Fly clip and the modules `faber-jack-*` and `faber-hauler-*` are rendered in 16 facings, a part in the facings `parts.py` gives, any other asset in one.
- An asset that shoots needs an entry in `muzzles.py`; the tool `check-pack` names a unit without one.
- An asset that is not at the standing scale has its share in `SCALES` of `render_sprites.py`.

A sheet is one clip: `<asset>-<clip>.blocks` and `<asset>-<clip>-team.blocks` with the BC3 blocks of the picture and of the team colour mask (only for a clip with team colour), and `<asset>-<clip>.json` with the frame size, columns, rows, anchor, muzzles and animations. Columns are frames, rows are facings, clockwise from up.

The view is orthographic, 55 degrees above the ground. Sheets hold 32 pixels per metre, those of people 42.67, which shows people at four thirds of their true size. The game draws every sheet at half its size at zoom 1.

## Ground tiles

```powershell
python assets/terrain/build.py [--tileset <name>] [--blender <executable>]
```

Renders the tileset `smogland`, `mire` or `frost` to `pack/tiles/<name>.png` and `.json`, and writes the pack index. `fields.py` holds the ground types and their colours.

## Pictures and fonts

| Command | Writes |
|---|---|
| `python assets/2d/cut.py` | icons, cursors, effects, decals, emblems, logo, smog density, launcher banner |
| `python assets/2d/front_cut.py` | menu backdrop, panel, buttons, portraits |
| `python assets/2d/hud_cut.py` | plates, frames and buttons of the game screen |
| `python assets/2d/puffs.py` | smoke atlas |
| `python assets/2d/blast.py` | debris and scorch pictures |
| `python assets/2d/sludge.py` | glints and bubbles of the sludge |
| `python assets/2d/editor_icons.py` | icons of the map editor |
| `python assets/2d/font.py` | font sheets; run it after a change of the Korean texts |

Run `python assets/pack_index.py` after them.

Interface pictures are in screen pixels and have a `-2x` version for larger interface scales, production icons also `-3x` and `-4x`; the menu backdrop has one size. World pictures have one size.

## Maps

`terrain.rows` of a map file holds the ground codes, which decide where units go and build; `terrain.tiles` holds the tile of every cell, which is only the picture.

| Command | Does |
|---|---|
| `python assets/maps/preview.py [--tiles] [map.json] [out.png]` | draws a map to `build/maps/<map>.png` or the given file and checks its symmetry, ways and building sites; draws Ash Basin when no map is named |
| `python assets/maps/groundtiles.py [--replace] [map.json ...]` | picks the tiles of the named maps, or of every map, from their ground codes; `--replace` overwrites the tiles of a map that has them |

| Command | Writes |
|---|---|
| `python assets/maps/act_one.py` | missions of the campaign's first act |
| `python assets/maps/long_seal.py`, `pall_runner.py`, `smog_hunt.py`, `stack_barons.py` | custom map of that name |
| `python assets/maps/test_missions.py` | maps of the campaign `test`, which the scenarios play |

These scripts write whole map files, so a change made in the file or in the editor is lost. The other maps have no script.

## Pack index

`python assets/pack_index.py` writes `pack.json` from the files of the pack, and the entries `animationKinds`, `visuals` and `animationSets` of `content.json` from the sheets that units and motion profiles name. The other entries of `content.json` are edited by hand.
