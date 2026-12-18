# Omega

Omega는 Delta에서 영감을 받은 안드로이드용 통합 에뮬레이터예요. 여러 기종의 게임을 안드로이드 런처처럼 생긴 홈 화면 하나에 모아 두고, 기종마다 추천 코어로 실행해요. 코어는 기종별·게임별로 바꿀 수 있어요.

- 안드로이드 8.0 이상, arm64-v8a
- 구글 플레이가 아니라 [GitHub 릴리스](https://github.com/sinjunyoung/Omega/releases)로 배포
- 한글패치 롬도 게임 코드로 원본 게임을 찾아내서 한글 제목과 박스아트가 제대로 나와요

## 지원 기종

표의 첫 번째 코어가 기본값이에요. 코어는 처음 실행할 때 내려받아요. libretro 코어는 [libretro 빌드봇](https://buildbot.libretro.com/nightly/android/latest/)(arm64-v8a 나이틀리)에서, Omega 빌드 코어는 [`cores`](https://github.com/sinjunyoung/Omega/releases/tag/cores) 릴리스에서 받아요. 받은 파일은 SHA-256으로 검사하고, 이전 빌드는 되돌릴 수 있게 남겨둬요.

| 기종 | 코어 | BIOS |
|---|---|---|
| FC (패미컴) | Mesen, FCEUmm | |
| SFC (슈퍼 패미컴) | bsnes, Snes9x | |
| 게임보이 / 게임보이 컬러 | SameBoy, Gambatte | |
| 게임보이 어드밴스 | mGBA | |
| 닌텐도 64 | Mupen64Plus-Next | |
| 닌텐도 DS | melonDS (Omega 빌드), melonDS DS | |
| 닌텐도 3DS | Azahar (Omega 빌드), Citra, Panda3DS | |
| 게임큐브 / Wii | Dolphin | |
| 메가드라이브 | Genesis Plus GX | |
| 메가CD | Genesis Plus GX, PicoDrive | 필요 |
| 새턴 | YabaSanshiro, Beetle Saturn, Yabause | 필요 |
| 드림캐스트 | Flycast | 선택 |
| NAOMI / NAOMI 2 | Flycast | `naomi.zip` / `naomi2.zip` 필요 |
| 플레이스테이션 | Beetle PSX HW, SwanStation, PCSX-ReARMed | Beetle PSX HW·SwanStation은 필요 |
| 플레이스테이션 2 | ARMSX2 (Omega 빌드) | 필요 |
| PSP | PPSSPP (Omega 빌드) | |
| 아케이드 | FinalBurn Neo (Omega 빌드) | 보드별 (네오지오는 기본 UniBIOS) |
| PC-98 | Neko Project II Kai | |
| RPG 쯔꾸르 2000 / 2003 | EasyRPG Player | |
| RPG 쯔꾸르 XP / VX / VX Ace | mkxp-z (Omega 빌드) | |

FinalBurn Neo 빌드는 롬 CRC 검사를 건너뛰어서 한글패치처럼 수정한 롬셋도 실행돼요.

## 게임 폴더 만들기

홈 화면에서 **+ › 폴더 추가**로 롬 폴더를 고르면 하위 폴더까지 전부 찾아요. 기종은 대부분 **확장자와 파일 내용(헤더·디스크 정보)** 으로 알아내기 때문에 폴더 이름은 마음대로 지어도 돼요. 아래 [폴더 이름 규칙](#폴더-이름-규칙)은 파일 내용만으로 구분이 안 될 때만 써요.

예를 들면 이렇게 정리하면 돼요. 기종별로 폴더를 나누지 않고 한 폴더에 섞어 둬도 인식은 똑같이 돼요.

```
Roms/
├── FC/
│   └── 슈퍼 마리오브라더스 3 (K).nes
├── GBA/
│   ├── 포켓몬스터 에메랄드.zip           ← zip 안에 .gba 하나
│   └── boxart/
│       └── 포켓몬스터 에메랄드.png       ← 같은 이름 이미지를 박스아트로 사용
├── PS1/
│   ├── 파이널 판타지 VII.m3u           ← 디스크 여러 장은 m3u로 묶기
│   ├── 파이널 판타지 VII (Disc 1).chd   ← m3u가 가리키는 디스크는 목록에 따로 안 나와요
│   ├── 파이널 판타지 VII (Disc 2).chd
│   ├── 파이널 판타지 VII (Disc 3).chd
│   ├── 크로노 크로스 (Disc 1).cue        ← cue가 가리키는 bin도 목록에 따로 안 나와요
│   └── 크로노 크로스 (Disc 1).bin
├── Arcade/
│   ├── kof98.zip                       ← 롬셋 이름 그대로 (이름 바꾸면 인식 안 돼요)
│   └── neogeo.zip                      ← BIOS 롬셋은 목록에 안 나와요
├── naomi/
│   ├── ikaruga.zip
│   └── ikaruga/                        ← 롬셋 zip과 같은 이름 폴더 안의 chd는 GD-ROM으로 취급
│       └── gdl-0010.chd
├── PC98/                               ← 기종 폴더: 안의 디스크·cmd를 각각 게임으로
│   ├── 동급생.hdi
│   └── 졸업.fdi
├── PC98 Games/
│   └── 프린세스 메이커 2/                ← 일반 폴더: 폴더 하나 = 게임 하나
│       ├── PM2.hdi
│       └── np2kai/font.bmp            ← 있으면 실행할 때 이 폰트를 사용
├── 쯔꾸르/
│   ├── 어떤 2000 게임/RPG_RT.ldb        ← EasyRPG (폴더째로)
│   ├── 어떤 XP 게임.zip                 ← RGSS (zip 맨 위에 Game.ini, 무압축)
│   └── 어떤 VX Ace 게임/
│       ├── Game.ini
│       └── Game.rgss3a
```

### 기종별 확장자

| 기종 | 확장자 | 판별 방법 · 주의할 점 |
|---|---|---|
| FC (패미컴) | `nes` `fds` `unf` `unif` | 확장자. zip 안에 넣어도 돼요 |
| SFC (슈퍼 패미컴) | `sfc` `smc` `fig` `swc` | 확장자. zip 안에 넣어도 돼요 |
| 게임보이 | `gb` | 확장자. zip 안에 넣어도 돼요 |
| 게임보이 컬러 | `gbc` | 확장자. zip 안에 넣어도 돼요 |
| 게임보이 어드밴스 | `gba` | 확장자. zip 안에 넣어도 돼요 |
| 닌텐도 64 | `n64` `z64` `v64` | 확장자. zip 안에 넣어도 돼요 |
| 닌텐도 DS | `nds` | 확장자. zip 안에 넣어도 돼요 |
| 닌텐도 3DS | `3ds` `cci` `cxi` `bcci` `bcxi` `3dsx` `zcci` `zcxi` `z3dsx` | 확장자. zip으로 묶으면 인식 안 돼요. Citra·Panda3DS는 `3ds` `3dsx` `cci` `cxi`만 실행돼요 |
| 메가드라이브 | `md` `gen` `smd` `bin` | `bin`은 메가드라이브 헤더(SEGA)가 있을 때만. zip 안에 넣어도 돼요 |
| 메가CD | `cue` `chd` `iso` `m3u` | 디스크 헤더로 판별 |
| 새턴 | `cue` `chd` `iso` `m3u` | 디스크 헤더로 판별 |
| 드림캐스트 | `gdi` `cdi` `cue` `chd` `m3u` | `gdi` `cdi`는 확장자, 나머지는 디스크 헤더로 판별 |
| 플레이스테이션 | `cue` `chd` `iso` `pbp` `m3u` | 디스크의 SYSTEM.CNF로 판별. `bin`만 단독으로 두면 인식 안 되니 `cue`와 함께 두세요 |
| 플레이스테이션 2 | `iso` `chd` `cso` `cue` `m3u` | 디스크의 SYSTEM.CNF(BOOT2)로 PS1과 구분 |
| PSP | `iso` `cso` `pbp` `chd` | 디스크(UMD) 정보로 판별. PS1 eboot(`pbp`)은 PS1으로 분류돼요 |
| 게임큐브 | `iso` `gcm` `rvz` `wia` `gcz` `ciso` | 디스크 헤더로 Wii와 구분 |
| Wii | `iso` `rvz` `wia` `gcz` `ciso` `wbfs` `wad` | 디스크 헤더로 게임큐브와 구분 (`wbfs` `wad`는 항상 Wii) |
| 아케이드 (FBNeo) | `zip` `7z` | **롬셋 이름**(예: `kof98.zip`)을 게임 DB와 맞춰 판별. 파일 이름을 바꾸면 안 돼요 |
| NAOMI / NAOMI 2 | `zip` `7z` | 게임 DB에 있는 롬셋 이름이면 어디 둬도 인식. DB에 없는 롬셋은 `naomi` / `naomi2` 폴더에 넣어야 해요 |
| PC-98 | 하드디스크 `hdi` `nhd` `thd` `hdn` `slh` `hd4` `hd5` `hd9` `h01` `hdb` `vhd`<br>플로피 `hdm` `fdi` `fdd` `d88` `88d` `d98` `98d` `nfd` `2hd` `tfd` `dup` `xdf` `fim` `ddb` `dd6` `dcp` `dcu`<br>np2kai 명령 파일 `cmd` | 아래 [PC-98](#pc-98) 참고 |
| RPG 쯔꾸르 2000 / 2003 | `RPG_RT.ldb`가 있는 폴더, 또는 그 폴더를 압축한 `zip` | zip은 맨 위나 한 단계 아래 폴더에 `RPG_RT.ldb`가 있어야 해요 |
| RPG 쯔꾸르 XP / VX / VX Ace | `Game.ini` + (`rgssad` `rgss2a` `rgss3a` 또는 `Data/Scripts.rxdata` `.rvdata` `.rvdata2`)가 있는 폴더, 또는 그 폴더를 압축한 `zip` | zip은 **맨 위에 Game.ini**, **무압축**으로 만들어야 해요. 압축된 zip은 실행할 때마다 느려진다고 알려줘요 |

- 이름이 `.`으로 시작하는 파일과 폴더는 건너뛰어요.
- `m3u`와 `cue`가 가리키는 파일은 목록에 따로 나오지 않아요. 디스크가 여러 장이면 `m3u`로 묶어 두면 한 게임으로 보여요.
- 반디집 기본 설정(CP949 파일 이름)으로 만든 zip도 읽어요.

### 폴더 이름 규칙

대소문자와 기호는 무시해요 (`Mega-CD`, `mega cd`, `megacd` 모두 같아요). **게임 파일 바로 위 폴더와 그 위 폴더**까지 봐요.

| 폴더 이름 | 쓰는 경우 |
|---|---|
| `naomi` / `naomi2` | 게임 DB에 없는 NAOMI·NAOMI 2 롬셋 zip·7z |
| `dc` `dreamcast` `segadreamcast` | 디스크 헤더로 판별이 안 되는 `cue` `chd` `m3u`를 드림캐스트로 |
| `ss` `saturn` `segasaturn` | 디스크 헤더로 판별이 안 되는 `cue` `chd` `iso` `m3u`를 새턴으로 |
| `mcd` `megacd` `segacd` | 디스크 헤더로 판별이 안 되는 `cue` `chd` `iso` `m3u`를 메가CD로 |
| `gc` `ngc` `gamecube` | 디스크 헤더로 판별이 안 되는 이미지를 게임큐브로 |
| `wii` | 디스크 헤더로 판별이 안 되는 이미지를 Wii로 |
| `pc98` `pc9801` `pc9821` `pc9800` `nec98` `necpc98` | 안에 있는 PC-98 디스크·cmd 파일을 각각 별도 게임으로 (PC-98 기종 폴더는 바로 위 폴더만 봐요) |
| `boxart` | 게임 옆에 두면 같은 이름의 이미지(`png` `jpg` `jpeg` `webp`)를 박스아트로 써요 |

NAOMI GD-ROM 게임처럼 롬셋 zip 옆에 **같은 이름의 폴더**가 있으면, 그 폴더 안의 `chd`는 롬셋의 디스크로 보고 목록에 따로 넣지 않아요.

### PC-98

- **일반 폴더**: 폴더 하나가 게임 하나예요. 폴더 안에 np2kai `cmd` 파일(내용이 `np2kai`로 시작)이 있으면 그걸로 실행하고, 없으면 하드디스크 이미지, 그것도 없으면 플로피 이미지를 써요. 같은 종류가 여러 개면 파일 이름순으로 첫 번째예요.
- **기종 폴더**(`pc98` 등 위 표의 이름): 폴더 안의 `cmd` 파일과 디스크 이미지를 각각 별도 게임으로 잡아요. `cmd` 파일이 쓰는 디스크는 따로 나오지 않아요.
- 게임 폴더에 `np2kai/font.bmp`가 있으면 그 게임을 실행할 때만 그 폰트를 써요.

### BIOS

홈 화면의 **+ › BIOS 추가**로 파일을 고르면 이름과 MD5로 알아보고 알맞은 자리에 복사해요. 직접 `/Omega/system`에 넣어도 돼요.

| 기종 | 파일 | 위치 (`/Omega/system` 기준) |
|---|---|---|
| 플레이스테이션 | `scph5500.bin`(일본) `scph5501.bin`(북미) `scph5502.bin`(유럽) `scph1001.bin` `scph7001.bin` `scph101.bin` | 바로 아래 |
| 플레이스테이션 2 | `scph10000.bin` 등 SCPH 모델 파일 (`SCPH-70012.bin`, `scph70012.rom` 같은 이름도 인식) | `pcsx2/bios/` |
| 메가CD | `bios_CD_J.bin` `bios_CD_U.bin` `bios_CD_E.bin` | 바로 아래 |
| 새턴 | `sega_101.bin`(일본) `mpr-17933.bin`(북미) `saturn_bios.bin` | 바로 아래 |
| 드림캐스트 | `dc_boot.bin` `dc_flash.bin` | `dc/` |
| NAOMI / NAOMI 2 | `naomi.zip` / `naomi2.zip` | `dc/` |
| 아케이드 | `neogeo.zip` `pgm.zip` 등 보드 BIOS 롬셋 | `fbneo/` |

## 게임 이름이 정해지는 방식

### 1. 게임 찾기 (게임 DB)

롬마다 아래 순서로 게임 DB에서 게임을 찾아요. 앞 단계에서 찾으면 거기서 끝이에요. 한글패치 롬은 파일 내용이 바뀌어도 **게임 코드는 그대로**라서 원본 게임으로 찾아져요. CRC는 쓰지 않아요.

1. **게임 코드**: 롬 헤더나 디스크에 들어 있는 고유 코드

   | 기종 | 쓰는 코드 |
   |---|---|
   | SFC | 확장 헤더의 게임 코드 (확장 헤더가 있는 후기 롬만) |
   | 게임보이 컬러 | 헤더의 게임 코드 (컬러 전용·겸용 롬만) |
   | 게임보이 어드밴스 | 헤더의 게임 코드 (예: `BPEE`) |
   | 닌텐도 64 | 헤더의 게임 코드 (`z64` `v64` `n64` 바이트 순서 자동 처리) |
   | 닌텐도 DS | 헤더의 게임 코드 |
   | 닌텐도 3DS | 프로덕트 코드 |
   | 메가드라이브 | 헤더의 시리얼 |
   | 메가CD · 새턴 · 드림캐스트 | 디스크 헤더의 시리얼 |
   | 플레이스테이션 · 플레이스테이션 2 | SYSTEM.CNF의 실행 파일 이름 (예: `SLPS_012.34`) |
   | PSP | PARAM.SFO의 DISC_ID (예: `ULJM05000`) |
   | 게임큐브 · Wii | 디스크의 게임 ID |
   | 아케이드 · NAOMI | **파일 이름 = 롬셋 이름** (예: `kof98`). 그래서 아케이드 롬셋은 이름을 바꾸면 안 돼요 |
   | FC | 코드가 없어서 이름으로 찾아요 (3~5단계) |

2. **헤더 제목** (게임보이·게임보이 컬러): 코드가 없는 흑백 게임보이 롬은 헤더의 제목과 버전으로 찾아요.
3. **롬 안의 제목**: NDS 배너, 3DS SMDH, PSP PARAM.SFO, 드림캐스트 디스크 헤더에 적힌 제목이 DB 이름과 같으면 그 게임이에요.
4. **파일 이름**: zip이면 안에 든 파일 이름, 그다음 zip 파일 이름을 DB 이름과 맞춰 봐요. `(J)` `[!]` 같은 괄호 태그, 대소문자, 기호, 앞의 `The`는 무시해요.
5. **비슷한 이름**: 숫자↔로마 숫자(`2` ↔ `II`), `Legend of Zelda, The` 같은 관사 위치, 이름 앞부분 일치(6글자 이상), ` - `나 `: ` 앞의 본제목만으로 다시 찾아봐요.

같은 게임이 지역별로 여러 개면 파일 이름의 지역 태그를 보고 골라요: `(J)` `(Japan)` `(JP)` → 일본, `(U)` `(USA)` `(US)` → 북미, `(E)` `(Europe)` `(EU)` → 유럽, `(K)` `(Korea)` `(KR)` → 한국, `(W)` `(World)` → 월드.

### 2. 표시할 이름 고르기

홈 화면에 나오는 이름은 아래 중 **먼저 있는 것**이에요.

1. 직접 바꾼 이름 (게임 메뉴 › **게임 이름 변경**)
2. 게임 DB의 **한글 제목** (나무위키 표기 기준)
3. 롬 안의 제목이 한글이면 그 제목 (한글패치된 NDS·3DS·PSP 등)
4. 게임 DB의 **영문 제목** (괄호 태그를 떼고 `Zelda, The` → `The Zelda`로 정리)
5. 롬 안의 제목 (영문 등)
6. **파일 이름** (확장자 제외, zip이면 zip 파일 이름)

### 게임 DB로 찾지 않는 기종

PC-98, RPG 쯔꾸르 2000/2003, RPG 쯔꾸르 XP/VX/VX Ace는 게임 코드가 없어서 DB로 찾지 않고 이름을 그대로 써요. 이것도 **게임 이름 변경**으로 바꿀 수 있어요.

| 기종 | 이름 |
|---|---|
| RPG 쯔꾸르 (폴더) | 게임 폴더 이름 (`RPG_RT.ldb` / `Game.ini`가 있는 폴더) |
| RPG 쯔꾸르 (zip) | zip 파일 이름 |
| PC-98 (일반 폴더) | 게임 폴더 이름 |
| PC-98 (기종 폴더 안) | 디스크·cmd 파일 이름 |

## 박스아트

아래 순서로 찾아요.

1. **직접 지정한 썸네일**: `/Omega/boxart/<기종>/<파일 이름>.png`. 게임 중 메뉴의 **화면 캡처 후 썸네일 지정**으로 지금 화면을 저장하거나, 같은 이름으로 직접 넣어도 돼요.
   - `<기종>`: `NES` `SNES` `GB` `GBC` `GBA` `N64` `NDS` `N3DS` `GENESIS` `SEGACD` `SATURN` `DC` `NAOMI` `NAOMI2` `PS1` `PS2` `PSP` `GC` `WII` `ARCADE` `PC98` `EASYRPG` `RGSS`
   - `<파일 이름>`: 표시 이름이 아니라 롬 파일 이름(확장자 제외). 폴더로 된 게임(PC-98·쯔꾸르)은 폴더 이름이에요.
2. **게임 옆 `boxart` 폴더**: 롬과 같은 폴더에 `boxart` 폴더가 있으면 그 안에서 롬 파일 이름(또는 zip 안 파일 이름)과 같은 이미지를 써요. 이 폴더가 있으면 다운로드는 하지 않아요. 폴더로 된 게임은 게임 폴더 옆에 두면 돼요.
3. **롬 안의 아이콘**: NDS·3DS는 롬에 든 아이콘을 써요.
4. **다운로드**: 게임 DB로 찾은 게임은 기기가 쉬고 있을 때 libretro-thumbnails에서 백그라운드로 받아요.

## 사용법

### 게임 추가

홈 화면에서 **+**를 누르고 **폴더 추가**(또는 **파일 추가**)를 골라요. 추가한 폴더는 하위 폴더까지 찾아서 기종별로 정리해요. 폴더 추가는 파일을 그 자리에 둔 채로 읽고, **파일 추가**로 가져온 파일은 `/Omega/roms`에 복사돼요.

### 실행

게임 아이콘을 누르면 돼요. 그 기종을 처음 실행할 때 코어를 내려받아요.

### 게임 중 단축키

단축키 버튼(기본 **SELECT**)을 누른 채로 함께 눌러요. 키 설정 화면 맨 아래 **단축키** 묶음에서 바꿀 수 있어요.

| 조합 | 동작 |
|---|---|
| SELECT + START | 메뉴 (컨트롤러의 홈/가이드 버튼도 메뉴) |
| SELECT + R1 | 상태 저장 |
| SELECT + L1 | 상태 불러오기 |
| SELECT + ← / → | 상태 저장 슬롯 바꾸기 |
| SELECT + R2 | 빨리감기 켜기·끄기 |
| SELECT + L2 | 종료 |
| L3 | NDS·3DS 화면 바꾸기 |

조합으로 누른 버튼은 게임에 전달되지 않아요. SELECT를 짧게 누르면 뗄 때 게임에 전달되고, 0.5초 넘게 누르고 있으면 그때부터 전달돼요.

### 설정

- **전체**: 홈 화면의 **⋮** 메뉴
- **플랫폼**: 기종 폴더의 **⋮** 메뉴
- **게임**: 게임 아이콘을 길게 누르거나 **⋮** 버튼

설정은 전체 › 플랫폼 › 게임 3단계예요. 게임 설정이 플랫폼보다, 플랫폼 설정이 전체보다 우선해요.

## 기능

- **라이브러리**: 폴더 일괄 추가, 즐겨찾기, 최근 플레이, 컬렉션, 폴더, 랜덤 게임, 라이브러리에서 뺀 게임 되살리기
- **키 설정**: 기종별 자동 배치, 버튼별 재지정(스틱·트리거 포함), 이름 붙인 키셋 저장·불러오기
- **상태 저장**: 0번 슬롯은 종료할 때 자동 저장, 1~9번 슬롯. 압축해서 저장해요
- **빨리감기**: 기기가 실제로 낸 속도에 맞춰 음정을 유지하는 소리
- **그래픽**: RetroArch GLSL 셰이더 프리셋(전처리 + 화면 효과 2단계), 원래 픽셀 크기로 그리는 CRT/LCD 필터, 코어가 지원하는 최대까지의 내부 해상도 배율, 렌더러 선택(Vulkan 지원 코어는 Vulkan 기본), Vulkan 코어용 커스텀 Adreno GPU 드라이버, 게임보이 화면 색
- **NDS / 3DS**: 두 화면 배치 직접 조정, 화면 바꾸기 단축키, 보조 디스플레이 출력
- **Wii**: 플랫폼·게임별 컨트롤러 종류 (클래식 컨트롤러 Pro, 눈차크, 가로·세로 Wii 리모컨)
- **RPG 쯔꾸르 XP/VX/VX Ace**: 게임이 글자 입력을 요청하면 키보드가 자동으로 떠요 (한글·영어)
- **백업**: 세이브 파일을 구글 드라이브에 백업
- **업데이트**: 앱·코어·게임 DB를 GitHub 릴리스에서 업데이트
- **테마**: 기기 설정 따라가기, 다크, 라이트

## /Omega 폴더

처음 실행할 때 모든 파일 접근 권한을 한 번 요청해요. 허용하면 사용자 데이터를 내부 저장소의 `/Omega`에 두어서 앱을 지워도 남고, 파일 관리자로 바로 넣고 뺄 수 있어요. 허용하지 않으면 앱 내부에 저장해요. `/Omega` 안의 `saves` `states` `system` `boxart`는 롬 폴더로 추가해도 게임으로 찾지 않아요.

| 폴더 | 내용 |
|---|---|
| `/Omega/system` | BIOS ([BIOS](#bios) 표 참고) |
| `/Omega/saves` | 게임 세이브 |
| `/Omega/states` | 상태 저장 |
| `/Omega/roms` | 앱으로 가져온 롬 |
| `/Omega/boxart/<기종>/<파일 이름>.png` | 직접 지정한 썸네일 |
| `/Omega/logs` | 실행할 때마다 남는 로그 (`날짜_시간.log.txt`, 최근 10개). 문제가 생기면 이 파일을 보내주세요 |

## 게임 DB

`data/gamedb.sqlite`는 `tools/gamedb/build_gamedb.py`가 `data/gamedb/`의 원천 자료로 만들고, 저장소에는 커밋하지 않아요. APK에도 넣지 않아요. CI가 매번 빌드해서 바뀌었을 때만 [`gamedb`](https://github.com/sinjunyoung/Omega/releases/tag/gamedb) 릴리스에 올리고, Omega는 처음 실행할 때 내려받아 계속 최신으로 유지해요.

DB에는 게임 코드·이름, 한글 제목, 개발사, 유통사, 발매 연도, 장르가 들어 있어요.

## 빌드

- Android NDK와 CMake 3.22.1이 설치된 Android Studio
- arm64-v8a 전용 (CI는 에뮬레이터 스모크 테스트용으로 x86_64도 빌드)
- Omega 빌드 코어(`cores/`)는 `cores` 워크플로가 빌드해서 `cores` 릴리스에 올려요. APK에는 들어가지 않아요

`main`에 push할 때마다 앱을 빌드하고 x86_64 에뮬레이터에서 실행해 보고, 스모크 테스트를 통과하면 APK를 `nightly` 프리릴리스로 올려요. `v*` 태그를 push하면 릴리스 APK를 빌드해요. 업데이트가 덮어 설치되도록 저장소의 `keystore/debug.keystore`로 서명해요.

윈도우에서 `adb`가 `PATH`에 있으면 `tools\deploy.bat`이 연결된 기기에 최신 나이틀리를 설치하고 로그를 받아와요.

## 라이선스

Omega는 [GNU General Public License v3.0](LICENSE)을 따라요.

`cores/`의 에뮬레이터 소스는 각자의 라이선스를 따라요. 함께 들어 있는 외부 코드: [libchdr](https://github.com/rtissera/libchdr) (BSD-3-Clause), [libadrenotools](https://github.com/bylaws/libadrenotools) (BSD-2-Clause), [volk](https://github.com/zeux/volk) (MIT). 셰이더 프리셋은 [libretro/glsl-shaders](https://github.com/libretro/glsl-shaders)에서 실행 중에 내려받아요.
