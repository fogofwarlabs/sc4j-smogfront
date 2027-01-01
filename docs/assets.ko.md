# 에셋

[English](assets.md) | **한국어**

`assets/`에는 모델, 원본 그림, 그리고 `src/main/resources/smogfront/`의 파일을 만드는 스크립트가 있습니다. 게임 빌드와 실행에는 필요 없습니다.

- [준비](#준비)
- [구성](#구성)
- [스프라이트](#스프라이트)
- [지형 타일](#지형-타일)
- [그림과 글꼴](#그림과-글꼴)
- [맵](#맵)
- [팩 색인](#팩-색인)

## 준비

Python 3.12와 `assets/requirements.txt`가 필요하고, 스프라이트와 지형 타일에는 Blender 5.2 LTS도 필요합니다. 명령은 저장소 루트에서 실행합니다.

```powershell
python -m pip install -r assets/requirements.txt
```

Blender 실행 파일은 `--blender <실행 파일>`, 환경 변수 `BLENDER`, 경로의 `blender` 순으로 찾습니다. 렌더한 프레임, 스프라이트 미리보기, 로그는 `.cache/`에 저장됩니다.

## 구성

| 경로 | 내용 |
|---|---|
| `assets/models/<진영>/<에셋>.blend` | 애니메이션 클립이 있는 3D 모델 |
| `assets/models/loops.json` | 모델마다 클립 목록, 반복하는 클립은 `true` |
| `assets/render/` | 모델에서 스프라이트와 생산 아이콘 만들기 |
| `assets/terrain/` | 지형 타일셋 |
| `assets/2d/` | 인터페이스, 이펙트, 메뉴 그림, 글꼴. 원본 그림은 `assets/2d/source/` |
| `assets/fonts/` | 글꼴 시트의 한글 글꼴 |
| `assets/maps/` | 커스텀 맵, 캠페인 임무, 맵 도구 |
| `assets/pack_index.py` | 팩 색인 |

## 스프라이트

```powershell
python assets/render/bake.py [--blender <실행 파일>] [--workers 3] [--resume] [에셋 ...]
```

모델을 렌더해 시트를 `pack/sprites/<에셋>/`에, 아이콘을 `pack/icons/production/`에 쓰고 팩 색인을 씁니다. 에셋 이름이 없으면 모든 모델을 굽습니다. `--resume`은 이미 렌더한 프레임을 그대로 둡니다.

| 스크립트 | 역할 |
|---|---|
| `render_sprites.py` | Blender에서 모델의 프레임 렌더 |
| `assemble.py` | 프레임으로 시트 만들기 |
| `icons.py` | 생산 아이콘 그리기 |
| `frames.py` | 렌더한 프레임 읽기 |
| `blocks.py` | `.blocks` 파일 읽기와 쓰기 |
| `scale.py` | 시트의 미터당 픽셀, 사람 모델 목록 |
| `parts.py` | 포탑처럼 모델의 한 부분인 에셋과 그 방향 수 |
| `muzzles.py` | 모델에서 탄이 나가는 부분 |
| `flyers.py` | 비행 유닛의 에셋 |

모델 규칙:

- 클립은 클립 이름의 NLA 트랙이며, 오브젝트나 머티리얼 노드 트리에 있습니다.
- `team` 머티리얼이 팀 색을 나타냅니다.
- 클립에 트랙이 없는 부분은 Construct나 SetUp이 움직이면 그 끝의 모습으로, 아니면 처음으로 움직이는 클립의 시작 모습으로 있습니다.
- Walk, Drive, Fly 클립이 있는 에셋과 모듈 `faber-jack-*`, `faber-hauler-*`는 16방향으로, 모델의 부분은 `parts.py`가 정한 방향 수로, 나머지 에셋은 한 방향으로 렌더합니다.
- 공격하는 에셋은 `muzzles.py`에 항목이 필요합니다. 도구 `check-pack`이 항목 없는 유닛을 알려 줍니다.
- 기본 크기가 아닌 에셋은 `render_sprites.py`의 `SCALES`에 비율이 있습니다.

시트는 클립 하나입니다. `<에셋>-<클립>.blocks`와 `<에셋>-<클립>-team.blocks`에는 그림과 팀 색 마스크(팀 색이 있는 클립만)의 BC3 블록이, `<에셋>-<클립>.json`에는 프레임 크기, 열, 행, 기준점, 총구, 애니메이션이 있습니다. 열은 프레임, 행은 위에서 시계 방향으로 도는 방향입니다.

시점은 지면에서 55도 위의 직교 투영입니다. 시트는 미터당 32픽셀이고, 사람 시트는 42.67픽셀이라 사람이 실제의 4/3 크기로 보입니다. 게임은 모든 시트를 확대 1에서 절반 크기로 그립니다.

## 지형 타일

```powershell
python assets/terrain/build.py [--tileset <이름>] [--blender <실행 파일>]
```

타일셋 `smogland`, `mire`, `frost`를 렌더해 `pack/tiles/<이름>.png`와 `.json`에 쓰고 팩 색인을 씁니다. 지형 종류와 색은 `fields.py`에 있습니다.

## 그림과 글꼴

| 명령 | 만드는 것 |
|---|---|
| `python assets/2d/cut.py` | 아이콘, 커서, 이펙트, 데칼, 문장, 로고, 스모그 밀도, 런처 배너 |
| `python assets/2d/front_cut.py` | 메뉴 배경, 패널, 버튼, 초상화 |
| `python assets/2d/hud_cut.py` | 게임 화면의 판, 테두리, 버튼 |
| `python assets/2d/puffs.py` | 연기 아틀라스 |
| `python assets/2d/blast.py` | 파편과 그을음 그림 |
| `python assets/2d/sludge.py` | 슬러지의 빛과 거품 |
| `python assets/2d/editor_icons.py` | 맵 편집기 아이콘 |
| `python assets/2d/font.py` | 글꼴 시트. 한국어 텍스트가 바뀌면 실행 |

실행한 뒤에는 `python assets/pack_index.py`를 실행합니다.

인터페이스 그림은 화면 픽셀 단위이고, 큰 인터페이스 배율용 `-2x` 판이 있습니다. 생산 아이콘에는 `-3x`와 `-4x`도 있고, 메뉴 배경은 크기가 하나입니다. 월드 그림은 크기가 하나입니다.

## 맵

맵 파일의 `terrain.rows`는 유닛이 다니고 건설하는 곳을 정하는 지형 코드이고, `terrain.tiles`는 칸마다의 타일로 그림일 뿐입니다.

| 명령 | 하는 일 |
|---|---|
| `python assets/maps/preview.py [--tiles] [map.json] [out.png]` | 맵을 `build/maps/<맵>.png`나 지정한 파일에 그리고 대칭, 길, 건설 자리 검사. 맵을 안 주면 Ash Basin |
| `python assets/maps/groundtiles.py [--replace] [map.json ...]` | 지형 코드로 맵의 타일 고르기. 맵을 안 주면 모든 맵. `--replace`는 이미 있는 타일도 바꿈 |

| 명령 | 만드는 것 |
|---|---|
| `python assets/maps/act_one.py` | 캠페인 1막의 임무 |
| `python assets/maps/long_seal.py`, `pall_runner.py`, `smog_hunt.py`, `stack_barons.py` | 그 이름의 커스텀 맵 |
| `python assets/maps/test_missions.py` | 시나리오가 플레이하는 `test` 캠페인의 맵 |

이 스크립트는 맵 파일 전체를 쓰므로, 파일이나 편집기에서 고친 내용은 사라집니다. 나머지 맵에는 스크립트가 없습니다.

## 팩 색인

`python assets/pack_index.py`는 팩의 파일로 `pack.json`을 쓰고, 유닛과 이동 프로필이 가리키는 시트로 `content.json`의 `animationKinds`, `visuals`, `animationSets` 항목을 씁니다. `content.json`의 나머지 항목은 손으로 고칩니다.
