<h1 align="center">
  <img src="docs/branding/icon.png" alt="스모그프론트 아이콘" width="160">
  <br>
  스모그프론트
</h1>

<p align="center">스모그에 덮인 행성에서 싸우는 실시간 전략 게임. SC4J 모드입니다.</p>

<p align="center">
  <a href="https://github.com/fogofwarlabs/sc4j-smogfront/releases"><img src="https://img.shields.io/github/v/release/fogofwarlabs/sc4j-smogfront" alt="릴리즈"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue" alt="라이선스: Apache-2.0"></a>
</p>

<p align="center"><a href="README.md">English</a> | <b>한국어</b></p>

---

![세렌 기지](docs/images/base.png)

![스모그 속 스택 주변의 파베르 기계](docs/images/smog.png)

스모그프론트는 [SC4J](https://github.com/fogofwarlabs/sc4j/blob/main/README.ko.md)에서 실행되며 다른 게임은 필요 없습니다. 모드 id는 `smogfront`, jar는 `smogfront.jar`입니다.

- [게임](#게임)
- [설치](#설치)
- [소스에서 빌드](#소스에서-빌드)
- [테스트](#테스트)
- [저장소 구성](#저장소-구성)
- [문서](#문서)
- [기여](#기여)
- [릴리즈](#릴리즈)
- [라이선스](#라이선스)

## 게임

스택과 벤트가 맵에 스모그를 퍼뜨립니다. 스모그는 가까이 있지 않은 적에게서 지상 유닛을 가리고, 세렌 유닛은 스모그 안에서 시야가 절반이 됩니다. 스택을 끄면 그 스모그가 물러갑니다.

| 진영 | 특징 |
|---|---|
| 세렌 | 돔, 보행 병기, 항공기. 스모그를 걷어 냄 |
| 파베르 | 차량이 이동해 건물로 전개 |
| 칼리고 | 스모그 안에서 싸우는 무리와 짐승 |

| 모드 | 내용 |
|---|---|
| 캠페인 | 세렌 임무 네 개 |
| 전투 | 2~8인용 맵 일곱 개에서 컴퓨터와 대전 |
| 멀티플레이 | LAN과 Beacon.Link 방. 팀, 컴퓨터 플레이어, 관전자 지원 |
| 커스텀 게임 | 자체 규칙이 있는 맵 다섯 개 |
| 맵 편집기 | 맵의 지형, 오브젝트, 지역, 트리거, 텍스트 편집 |

영어와 한국어를 지원합니다.

## 설치

SC4J 런처에서 저장소 `fogofwarlabs/sc4j-smogfront`의 모드를 설치합니다.

## 소스에서 빌드

빌드에는 JDK 25가 필요합니다. 명령은 저장소 루트에서 실행하며, Linux와 macOS에서는 `.\gradlew.bat` 대신 `./gradlew`를, 경로에는 `/`를 씁니다.

```powershell
git clone https://github.com/fogofwarlabs/sc4j-smogfront.git
cd sc4j-smogfront
.\gradlew.bat build
```

엔진 버전은 `gradle.properties`의 `sc4jVersion`이며 Maven Central에서 가져옵니다(스냅숏 버전은 그 스냅숏 저장소에서). `-Psc4j.engine.dir=<폴더>`로 엔진 체크아웃을 지정하면 그것을 대신 씁니다.

| 명령 | 결과 |
|---|---|
| `.\gradlew.bat jar` | `build/libs/smogfront.jar` |
| `.\gradlew.bat run` | `build/sc4j-run/`의 사용자 데이터로 게임 실행. `-Psc4j.install=<폴더>`를 주면 그 SC4J 설치본의 사용자 데이터 사용 |
| `.\gradlew.bat installMod -Psc4j.install=<폴더>` | `smogfront.jar`를 SC4J 설치본의 `mods/`에 복사 |

## 테스트

| 명령 | 실행 |
|---|---|
| `.\gradlew.bat run --args="--tool check-pack"` | 팩의 스프라이트, 타일, 그림을 읽고 유닛의 총구와 캠페인을 검사 |
| `.\gradlew.bat run --args="--task simulate -- --ticks 6000"` | 창 없이 컴퓨터 플레이어끼리 한 게임 |
| `.\gradlew.bat run --args="--task scenario -- --name <시나리오>"` | 창 없이 게임 규칙 시나리오 하나. `--name`이 없으면 전부 |

## 저장소 구성

| 경로 | 내용 |
|---|---|
| `src/main/java` | 게임 규칙, 컴퓨터 플레이어, 클라이언트, 맵 편집기, 시나리오 |
| `src/main/resources/smogfront/pack` | 스프라이트, 타일, 인터페이스, 소리, 음악, 콘텐츠 표(`content.json`) |
| `src/main/resources/smogfront/maps`, `campaigns` | 맵과 캠페인 |
| `src/main/resources/smogfront/text` | 영어와 한국어 텍스트 |
| `assets/` | 모델, 원본 그림, 게임의 그림, 글꼴, 일부 맵을 만드는 스크립트 |
| `docs/` | 에셋 안내, 런처 그림, 스크린숏 |
| `licenses/` | 서드파티 라이선스 전문 |

## 문서

| 문서 | 주제 |
|---|---|
| [에셋](docs/assets.ko.md) | 스프라이트, 타일, 그림, 글꼴, 맵 만들기 |
| [브랜딩](docs/branding/README.ko.md) | 런처 아이콘과 배너 |
| [모드 제작 가이드](https://github.com/fogofwarlabs/sc4j/blob/main/docs/mod-guide.ko.md) | SC4J 모드 만들기 |

## 기여

엔진의 [기여 안내](https://github.com/fogofwarlabs/sc4j/blob/main/CONTRIBUTING.ko.md)를 따릅니다. 규칙을 바꾸면 시나리오도 실행합니다.

## 릴리즈

`develop`에서 `gradle.properties`에 `version=X.Y.Z`와 릴리즈된 `sc4jVersion`을 정합니다. `develop`에서 `main`으로 가는 ``Release version `X.Y.Z` `` 제목의 풀 리퀘스트를 merge commit으로 병합합니다. `main`에 푸시되면 `smogfront.jar`와 `smogfront.jar.sha256`이 붙은 GitHub 릴리즈 `vX.Y.Z`가 만들어집니다.

## 라이선스

[Apache License 2.0](LICENSE). 서드파티 자료: [NOTICE](NOTICE), [`licenses/`](licenses/).
