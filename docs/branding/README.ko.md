# 브랜딩

[English](README.md) | **한국어**

스모그프론트 모드의 런처 그림: 아이콘과 넓은 배너입니다.

- [파일](#파일)
- [내보내기](#내보내기)

## 파일

| 파일 | 내용 |
|---|---|
| `icon.svg` | 런처 아이콘, 원본(512 x 512) |
| `icon.png` | 런처 아이콘, 1024 x 1024픽셀 |
| `icon-tower.png` | 런처 아이콘 안의 탑(1024 x 1024). `icon.svg`에 JPEG 사본이 들어 있습니다 |
| `banner-wide.png` | 넓은 배너, 런처 배너의 원본(1920 x 640) |

모드 jar에는 리소스에 있는 내보내기 파일이 들어갑니다.

| 파일 | 원본 |
|---|---|
| `src/main/resources/meta/icon.png`(512 x 512) | `icon.svg` |
| `src/main/resources/meta/banner.png`(1792 x 256) | `banner-wide.png`에서 탑이 있는 띠 |

## 내보내기

`python assets/2d/cut.py`가 런처 배너를 씁니다([에셋](../assets.ko.md)).

아이콘은 `icon.svg`에서 1024와 512 크기로 내보냅니다. SVG는 필터를 쓰므로 ImageMagick의 내장 SVG 렌더러가 아니라 브라우저 엔진으로 렌더합니다.

1. SVG 옆에 SVG를 크기 `S`로 보여 주는 페이지를 씁니다.

   ```html
   <!doctype html><html><body style="margin:0;background:transparent"><img src="icon.svg" width="S" height="S" style="display:block"></body></html>
   ```

2. Chromium 기반 브라우저(Chrome, Chromium, Edge)를 헤드리스 모드로 실행해 투명 스크린숏을 찍습니다.

   ```text
   <browser> --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files --default-background-color=00000000 --window-size=S,S --screenshot=<out>.png <page>.html
   ```
