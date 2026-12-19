# Omega

Omega는 Delta에서 영감을 받은 안드로이드용 통합 에뮬레이터입니다. 여러 기종의 게임을 안드로이드 런처처럼 생긴 홈 화면 하나에 모아 두고, 기종마다 추천 코어로 실행합니다. 코어는 기종별·게임별로 바꿀 수 있습니다.

- 안드로이드 8.0 이상, arm64-v8a
- 구글 플레이가 아니라 [GitHub 릴리스](https://github.com/sinjunyoung/Omega/releases)로 배포
- 한글패치 롬도 게임 코드로 원본 게임을 찾아내므로 한글 제목과 박스아트가 제대로 표시됩니다

## 지원 기종

표의 첫 번째 코어가 기본값입니다. 코어는 처음 실행할 때 내려받습니다. libretro 코어는 [libretro 빌드봇](https://buildbot.libretro.com/nightly/android/latest/)(arm64-v8a 나이틀리)에서, Omega 빌드 코어는 [`cores`](https://github.com/sinjunyoung/Omega/releases/tag/cores) 릴리스에서 받습니다. 받은 파일은 SHA-256으로 검사하고, 이전 빌드는 되돌릴 수 있도록 남겨 둡니다.

| 기종 | 코어 | BIOS |
|---|---|---|
| FC (패미컴) | Mesen, FCEUmm | |
| SFC (슈퍼 패미컴) | bsnes, Snes9x | |
| 게임보이 / 게임보이 컬러 | SameBoy, Gambatte | |
| 게임보이 어드밴스 | mGBA | |
| 원더스완 / 원더스완 컬러 | Beetle Cygne | |
| 네오지오 포켓 / 네오지오 포켓 컬러 | Beetle NeoPop, RACE | |
| PC 엔진 | Beetle PCE Fast, Geargrafx | |
| 마스터 시스템 | Genesis Plus GX, PicoDrive | |
| 게임 기어 | Genesis Plus GX, PicoDrive | |
| PC 엔진 CD | Beetle PCE Fast, Geargrafx | `syscard3.pce` 필요 |
| 닌텐도 64 | Mupen64Plus-Next | |
| 닌텐도 DS | melonDS (Omega 빌드), melonDS DS | |
| 닌텐도 3DS | Azahar RF (Omega 빌드), Azahar (Omega 빌드) | |
| 게임큐브 / Wii | Dolphin | |
| Wii U | Cemu (Omega 빌드) | `wud` `wux`만 키 파일(`keys.txt`) 필요 |
| 메가드라이브 | Genesis Plus GX | |
| 메가CD | Genesis Plus GX, PicoDrive | 필요 |
| 새턴 | YabaSanshiro, Beetle Saturn, Yabause | 필요 |
| 드림캐스트 | Flycast | 선택 |
| NAOMI / NAOMI 2 | Flycast | `naomi.zip` / `naomi2.zip` 필요 |
| 플레이스테이션 | Beetle PSX HW, SwanStation, PCSX-ReARMed | Beetle PSX HW·SwanStation은 필요 |
| 플레이스테이션 2 | ARMSX2 (Omega 빌드) | 필요 |
| 플레이스테이션 3 | ARMSX3 (Omega 빌드) | 시스템 소프트웨어(`PS3UPDAT.PUP`)는 처음 실행할 때 소니 서버에서 자동으로 받습니다 |
| PSP | PPSSPP (Omega 빌드) | |
| PS Vita | Vita3K Plus (Omega 빌드) | 펌웨어·폰트는 처음 실행할 때 소니 서버에서 자동으로 받습니다 |
| Xbox | hakuX (Omega 빌드) | |
| Xbox 360 | Xenia Edge (Omega 빌드) | |
| 아케이드 | FinalBurn Neo (Omega 빌드) | 보드별 (네오지오는 기본 UniBIOS) |
| MSX / MSX2 | blueMSX, fMSX | blueMSX는 필요 없음(처음 실행할 때 `Machines`·`Databases`를 함께 받음). fMSX는 `MSX2P.ROM` `MSX2PEXT.ROM` 필요, 디스크 게임은 `DISK.ROM`도 |
| PC-98 | Neko Project II Kai | |
| RPG 쯔꾸르 2000 / 2003 | EasyRPG Player | |
| RPG 쯔꾸르 XP / VX / VX Ace | mkxp-z (Omega 빌드) | |

FinalBurn Neo 빌드는 롬 CRC 검사를 건너뛰므로 한글패치처럼 수정한 롬셋도 실행됩니다.

Azahar RF는 [rfandango/azahar-rf](https://github.com/rfandango/azahar-rf)를 빌드한 두 번째 3DS 코어입니다. 파이프라인을 조각으로 만들어(`VK_EXT_graphics_pipeline_library`) 새 셰이더가 나올 때 끊김이 적고, 반복 작업 생략·오른쪽 눈 건너뛰기가 기본으로 켜져 있습니다. 3DS 기본(추천) 코어이고 Vulkan 전용입니다(업스트림이 OpenGL·libretro 빌드를 관리하지 않아 OpenGL 없이 빌드). 기존 Azahar와 3DS 설정·세이브 폴더(`saves/Azahar`)를 함께 씁니다.

Xbox·Xbox 360·Wii U·PS Vita·플레이스테이션 3는 상태 저장을 지원하지 않습니다.

Xenia Edge는 [WizzardSK/xenia-libretro](https://github.com/WizzardSK/xenia-libretro)(Xenia Edge의 libretro 코어)를 빌드한 것이고 Vulkan 전용입니다. Xbox 360 본체 저장소(게임 세이브·프로필·타이틀 업데이트·DLC)는 다른 기종 세이브와 함께 `saves/Xbox360/content/`에 있습니다. 업데이트·DLC 패키지는 `system/Xenia-Edge/install/`에 넣어 두면 다음 실행 때 설치됩니다.

ARMSX3는 [ARMSX2/ARMSX3](https://github.com/ARMSX2/ARMSX3)(안드로이드용 RPCS3)에 [WizzardSK/rpcs3-libretro](https://github.com/WizzardSK/rpcs3-libretro)의 libretro 계층을 붙여 빌드한 것이고 Vulkan 전용입니다. PS3 본체 하드디스크(`dev_hdd0`: 게임 세이브·트로피·설치한 게임)는 다른 기종 세이브와 함께 `saves/PS3/dev_hdd0/`에 있고, 시스템 소프트웨어(`dev_flash`)는 `system/rpcs3/`에 있습니다. 스냅드래곤 기기를 기준으로 만들어진 에뮬레이터입니다.

## 게임 폴더 만들기

홈 화면에서 **+ › 폴더 추가**로 롬 폴더를 고르면 하위 폴더까지 전부 찾습니다. 기종은 대부분 **확장자와 파일 내용(헤더·디스크 정보)** 으로 판별하므로 폴더 이름은 자유롭게 지어도 됩니다. 아래 [폴더 이름 규칙](#폴더-이름-규칙)은 파일 내용만으로 구분이 안 될 때만 사용합니다.

예를 들면 다음과 같이 정리하면 됩니다. 기종별로 폴더를 나누지 않고 한 폴더에 섞어 두어도 똑같이 인식합니다.

```
Roms/
├── FC/
│   └── 슈퍼 마리오브라더스 3 (K).nes
├── GBA/
│   ├── 포켓몬스터 에메랄드.zip           ← zip 안에 .gba 하나
│   ├── boxart/
│   │   └── 포켓몬스터 에메랄드.png       ← 같은 이름의 이미지를 박스아트로 사용
│   └── video/
│       └── 포켓몬스터 에메랄드-video.mp4  ← 같은 이름(또는 -video)의 영상을 테마 영상으로 사용
├── PS1/
│   ├── 파이널 판타지 VII.m3u           ← 디스크 여러 장은 m3u로 묶기
│   ├── 파이널 판타지 VII (Disc 1).chd   ← m3u가 가리키는 디스크는 목록에 따로 표시되지 않음
│   ├── 파이널 판타지 VII (Disc 2).chd
│   ├── 파이널 판타지 VII (Disc 3).chd
│   ├── 크로노 크로스 (Disc 1).cue        ← cue가 가리키는 bin도 목록에 따로 표시되지 않음
│   └── 크로노 크로스 (Disc 1).bin
├── Arcade/
│   ├── kof98.zip                       ← 롬셋 이름 그대로 (이름을 바꾸면 인식 안 됨)
│   └── neogeo.zip                      ← BIOS 롬셋은 목록에 표시되지 않음
├── naomi/
│   ├── ikaruga.zip
│   └── ikaruga/                        ← 롬셋 zip과 같은 이름의 폴더 안 chd는 GD-ROM으로 취급
│       └── gdl-0010.chd
├── PC98/                               ← 기종 폴더: 안의 디스크·cmd를 각각 게임으로
│   ├── 동급생.hdi
│   └── 졸업.fdi
├── PC98 Games/
│   └── 프린세스 메이커 2/                ← 일반 폴더: 폴더 하나 = 게임 하나
│       ├── PM2.hdi
│       └── np2kai/font.bmp            ← 있으면 실행할 때 이 폰트를 사용
├── WiiU/
│   ├── 젤다의 전설 야생의 숨결.wua
│   └── 마리오 카트 8/                   ← 압축 푼 게임 폴더(code/ + meta/) 또는 NUS 폴더(title.tmd)
│       ├── code/
│       └── meta/
├── Xbox/
│   └── 헤일로.iso                       ← XISO (default.xbe가 있는 Xbox 디스크)
├── Xbox360/
│   ├── 헤일로 3.iso                     ← default.xex가 있는 Xbox 360 디스크
│   ├── 기어스 오브 워/default.xex        ← 압축 푼 게임 폴더
│   └── 4D5307E6/00007000/<40자리 이름>   ← GOD(Games on Demand)·XBLA 패키지 (옆의 .data 폴더째로)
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
| FC (패미컴) | `nes` `fds` `unf` `unif` | 확장자. zip 안에 넣어도 됩니다 |
| SFC (슈퍼 패미컴) | `sfc` `smc` `fig` `swc` | 확장자. zip 안에 넣어도 됩니다 |
| 게임보이 | `gb` | 확장자. zip 안에 넣어도 됩니다 |
| 게임보이 컬러 | `gbc` | 확장자. zip 안에 넣어도 됩니다 |
| 게임보이 어드밴스 | `gba` | 확장자. zip 안에 넣어도 됩니다 |
| 원더스완 | `ws` | 확장자. zip 안에 넣어도 됩니다. 세로 게임은 게임 중 SELECT를 누르면 화면이 세로로 돕니다 |
| 원더스완 컬러 | `wsc` | 확장자. zip 안에 넣어도 됩니다. 세로 게임은 게임 중 SELECT를 누르면 화면이 세로로 돕니다 |
| 네오지오 포켓 / 네오지오 포켓 컬러 | `ngp` `ngc` `ngpc` `npc` | 롬 헤더의 컬러 표시로 흑백·컬러를 나눕니다 (한글패치는 컬러 게임도 `ngp`인 경우가 많아서). zip 안에 넣어도 됩니다 |
| PC 엔진 | `pce` | 확장자. zip 안에 넣어도 됩니다 |
| 마스터 시스템 | `sms` | 확장자. zip 안에 넣어도 됩니다 |
| 게임 기어 | `gg` | 확장자. zip 안에 넣어도 됩니다 |
| 닌텐도 64 | `n64` `z64` `v64` | 확장자. zip 안에 넣어도 됩니다 |
| 닌텐도 DS | `nds` | 확장자. zip 안에 넣어도 됩니다 |
| 닌텐도 3DS | `3ds` `cci` `cxi` `bcci` `bcxi` `3dsx` `zcci` `zcxi` `z3dsx` | 확장자. zip으로 묶으면 인식하지 않습니다 |
| 메가드라이브 | `md` `gen` `smd` `bin` | `bin`은 메가드라이브 헤더(SEGA)가 있을 때만 인식합니다. zip 안에 넣어도 됩니다 |
| 메가CD | `cue` `chd` `iso` `m3u` | 디스크 헤더로 판별 |
| PC 엔진 CD | `cue` `chd` `ccd` `m3u` | 데이터 트랙(보통 2번 트랙)의 NEC 크레딧·`PC Engine CD-ROM SYSTEM` 부트 섹터로 판별. 이게 없는 게임즈 익스프레스 디스크는 `pcecd` `pcenginecd` `tg16cd` 폴더에 넣으십시오. Geargrafx는 `cue` `chd`만 실행하고 나머지는 Beetle PCE Fast로 실행합니다 |
| 새턴 | `cue` `chd` `iso` `m3u` `ccd` `mds` `toc` | 디스크 헤더로 판별 |
| 드림캐스트 | `gdi` `cdi` `cue` `chd` `m3u` `ccd` `mds` `toc` | `gdi` `cdi`는 확장자, 나머지는 디스크 헤더로 판별 |
| 플레이스테이션 | `cue` `chd` `iso` `pbp` `m3u` `ccd` `mds` `toc` | 디스크의 SYSTEM.CNF로 판별. `bin`만 단독으로 두면 인식하지 않으므로 `cue`와 함께 두십시오 |
| 플레이스테이션 2 | `iso` `chd` `cso` `cue` `m3u` | 디스크의 SYSTEM.CNF(BOOT2)로 PS1과 구분 |
| PSP | `iso` `cso` `pbp` `chd` | 디스크(UMD) 정보로 판별. PS1 eboot(`pbp`)은 PS1으로 분류됩니다 |
| PS Vita | `vpk`, 게임 폴더를 묶은 `zip`, `eboot.bin`이 있는 게임 폴더, `pkg` | `eboot.bin`과 `sce_sys/param.sfo`가 함께 있어야 합니다(zip은 맨 위나 한 단계 아래 폴더). zip·vpk는 **무압축**으로 만들어야 합니다(안의 파일이 이미 압축돼 있어 용량 차이도 거의 없음). 압축된 zip은 로딩이 느리다는 안내가 표시됩니다. zip 안에 `app/` `patch/` `addcont/` `license/`로 같이 넣은 업데이트·DLC도 함께 실행합니다. `pkg`는 게임 본편만 목록에 나오며, 라이선스(`<pkg 이름>.zrif`, `.rif`, `work.bin`)를 옆에 두어야 합니다. 설치하지 않고 그대로 실행합니다(압축을 풀지 않고 필요한 파일만 그때그때 읽음). 실기처럼 `app` 위에 `patch`, 그 위에 `rePatch`를 덮어 읽고, `addcont` 위에는 `reAddcont`를 덮어 읽습니다. `system/vita3k/ux0/rePatch/<TITLE ID>/`, `ux0/reAddcont/<TITLE ID>/<DLC>/`에 넣거나 zip 안에 `rePatch/` `reAddcont/` 폴더로 같이 넣으면 됩니다 |
| 게임큐브 | `iso` `gcm` `rvz` `wia` `gcz` `ciso` `m3u` | 디스크 헤더로 Wii와 구분. 디스크 여러 장은 `m3u`로 묶으십시오 |
| Wii | `iso` `rvz` `wia` `gcz` `ciso` `wbfs` `wad` `m3u` | 디스크 헤더로 게임큐브와 구분 (`wbfs` `wad`는 항상 Wii) |
| Wii U | `wud` `wux` `wua` `rpx` `iso`, 압축 푼 게임 폴더(`code/` + `meta/`), NUS 폴더(`title.tmd` + `title.tik`) | `wud` `wux`는 키 파일이 있어야 실행됩니다(플랫폼 메뉴 › **키 파일 설정**). 업데이트·DLC 폴더는 게임으로 표시하지 않습니다 |
| 플레이스테이션 3 | `iso` `pkg` | 디스크는 맨 위의 `PS3_DISC.SFB`로 판별하고, `PS3_GAME/PARAM.SFO`·`ICON0.PNG`에서 타이틀 ID·제목(한국어가 있으면 한국어)·아이콘을 읽습니다. 암호화된 Redump ISO는 같은 이름의 `.dkey`나 `.key` 파일을 옆에 두어야 실행됩니다. `pkg`는 게임 본편(`PARAM.SFO`의 `CATEGORY`가 HG)만 목록에 나오고 업데이트·DLC는 나오지 않습니다. 처음 실행할 때 `saves/PS3/dev_hdd0/game/`에 설치한 뒤 바로 시작하고, 다음부터는 설치된 게임을 바로 시작합니다. PSN 게임은 라이선스(`<콘텐츠 ID>.rap`)를 `pkg` 옆에 두십시오 |
| Xbox | `iso` | XDVDFS 디스크(XISO)의 `default.xbe`로 판별합니다. 제목은 인증서에서, 아이콘은 대시보드용 타이틀 이미지(`$$XTIMAGE`)에서 읽습니다 |
| Xbox 360 | `iso` `m3u` `zar` `xcp`, `default.xex`가 있는 게임 폴더, GOD·XBLA 패키지 | 디스크는 `default.xex`로 Xbox와 구분하고, 그 안의 타이틀 정보(XDBF)에서 제목·아이콘을 읽습니다(LZX 압축된 실행 파일은 제외). 패키지는 확장자가 없는 파일로, 이름이 40자리 16진수이거나 `00007000`(GOD)·`000D0000`(XBLA) 폴더 안에 있으면 헤더를 읽어 게임만 표시합니다(업데이트·DLC 제외). `<이름>.data` 폴더는 패키지와 같이 두십시오. 디스크 여러 장은 `m3u`로 묶으십시오 |
| 아케이드 (FBNeo) | `zip` `7z` | **롬셋 이름**(예: `kof98.zip`)을 게임 DB와 대조해 판별합니다. 파일 이름을 바꾸면 안 됩니다 |
| NAOMI / NAOMI 2 | `zip` `7z` | 게임 DB에 있는 롬셋 이름이면 어디에 두어도 인식합니다. DB에 없는 롬셋은 `naomi` / `naomi2` 폴더에 넣어야 합니다 |
| MSX / MSX2 | 카트리지 `rom` `mx1` `mx2`, 디스크 `dsk`, 테이프 `cas`, `m3u` | 롬에 MSX1·MSX2 구분이나 게임 코드가 없어 한 기종(MSX)으로 묶습니다. `rom` `mx1` `mx2`는 MSX 카트리지 표시(`AB`)가 있을 때만 인식하고 zip 안에 넣어도 됩니다. 디스크 여러 장은 `m3u`로 묶으십시오. blueMSX는 MSX2+ 기기로 실행하므로 MSX1·MSX2 게임 모두 돌아갑니다. blueMSX는 게임 중 SELECT를 누르면 화면 키보드가 열립니다 |
| PC-98 | 하드디스크 `hdi` `nhd` `thd` `hdn` `slh` `hd4` `hd5` `hd9` `h01` `hdb` `vhd`<br>플로피 `hdm` `fdi` `fdd` `d88` `88d` `d98` `98d` `nfd` `2hd` `tfd` `dup` `xdf` `fim` `ddb` `dd6` `dcp` `dcu`<br>np2kai 명령 파일 `cmd` | 아래 [PC-98](#pc-98) 참고 |
| RPG 쯔꾸르 2000 / 2003 | `RPG_RT.ldb`가 있는 폴더, 또는 그 폴더를 압축한 `zip` | zip은 맨 위나 한 단계 아래 폴더에 `RPG_RT.ldb`가 있어야 합니다 |
| RPG 쯔꾸르 XP / VX / VX Ace | `Game.ini` + (`rgssad` `rgss2a` `rgss3a` 또는 `Data/Scripts.rxdata` `.rvdata` `.rvdata2`)가 있는 폴더, 또는 그 폴더를 압축한 `zip` | zip은 **맨 위에 Game.ini**를 두고 **무압축**으로 만들어야 합니다. 압축된 zip은 실행할 때마다 느려진다는 안내가 표시됩니다 |

- 이름이 `.`으로 시작하는 파일과 폴더는 건너뜁니다.
- `m3u`와 `cue`가 가리키는 파일은 목록에 따로 표시되지 않습니다. 디스크가 여러 장이면 `m3u`로 묶어 두면 한 게임으로 표시됩니다.
- 반디집 기본 설정(CP949 파일 이름)으로 만든 zip도 읽습니다.
- `ccd`(+`img`), `mds`(+`mdf`), `toc` 디스크는 그 형식을 여는 코어가 있는 기종에서만 인식합니다. 메가CD(Genesis Plus GX·PicoDrive)와 플레이스테이션 2(ARMSX2)는 세 형식 모두 열지 못합니다. 고른 코어가 못 여는 형식이면 그 형식을 여는 다른 코어로 실행합니다.

### 폴더 이름 규칙

대소문자와 기호는 무시합니다 (`Mega-CD`, `mega cd`, `megacd` 모두 같습니다). **게임 파일 바로 위 폴더와 그 위 폴더**까지 확인합니다.

| 폴더 이름 | 쓰는 경우 |
|---|---|
| `naomi` / `naomi2` | 게임 DB에 없는 NAOMI·NAOMI 2 롬셋 zip·7z |
| `dc` `dreamcast` `segadreamcast` | 디스크 헤더로 판별되지 않는 `cue` `chd` `m3u`를 드림캐스트로 |
| `ss` `saturn` `segasaturn` | 디스크 헤더로 판별되지 않는 `cue` `chd` `iso` `m3u`를 새턴으로 |
| `mcd` `megacd` `segacd` | 디스크 헤더로 판별되지 않는 `cue` `chd` `iso` `m3u`를 메가CD로 |
| `gc` `ngc` `gamecube` | 디스크 헤더로 판별되지 않는 이미지를 게임큐브로 |
| `wii` | 디스크 헤더로 판별되지 않는 이미지를 Wii로 |
| `pc98` `pc9801` `pc9821` `pc9800` `nec98` `necpc98` | 안에 있는 PC-98 디스크·cmd 파일을 각각 별도 게임으로 (PC-98 기종 폴더는 바로 위 폴더만 확인합니다) |
| `boxart` `boxarts` | 게임 옆에 두면 같은 이름의 이미지(`png` `jpg` `jpeg` `webp`)를 박스아트로 사용합니다 |
| `video` `videos` | 게임 옆에 두면 `<게임 파일 이름>.mp4` 또는 `<게임 파일 이름>-video.mp4`를 그 게임의 영상으로 사용합니다 |

NAOMI GD-ROM 게임처럼 롬셋 zip 옆에 **같은 이름의 폴더**가 있으면, 그 폴더 안의 `chd`는 롬셋의 디스크로 보고 목록에 따로 넣지 않습니다.

### PC-98

- **일반 폴더**: 폴더 하나가 게임 하나입니다. 폴더 안에 np2kai `cmd` 파일(내용이 `np2kai`로 시작)이 있으면 그 파일로 실행하고, 없으면 하드디스크 이미지, 그것도 없으면 플로피 이미지를 사용합니다. 같은 종류가 여러 개면 파일 이름순으로 첫 번째를 사용합니다.
- **기종 폴더**(`pc98` 등 위 표의 이름): 폴더 안의 `cmd` 파일과 디스크 이미지를 각각 별도 게임으로 잡습니다. `cmd` 파일이 사용하는 디스크는 따로 표시되지 않습니다.
- 게임 폴더에 `np2kai/font.bmp`가 있으면 그 게임을 실행할 때만 해당 폰트를 사용합니다.

### BIOS

홈 화면의 **+ › BIOS 추가**로 파일을 고르면 이름과 MD5로 판별해 알맞은 위치에 복사합니다. `/Omega/system`에 직접 넣어도 됩니다.

| 기종 | 파일 | 위치 (`/Omega/system` 기준) |
|---|---|---|
| 플레이스테이션 | `scph5500.bin`(일본) `scph5501.bin`(북미) `scph5502.bin`(유럽) `scph1001.bin` `scph7001.bin` `scph101.bin` | 바로 아래 |
| 플레이스테이션 2 | `scph10000.bin` 등 SCPH 모델 파일 (`SCPH-70012.bin`, `scph70012.rom` 같은 이름도 인식) | `pcsx2/bios/` |
| 메가CD | `bios_CD_J.bin` `bios_CD_U.bin` `bios_CD_E.bin` | 바로 아래 |
| PC 엔진 CD | `syscard3.pce`(필수), `syscard2.pce` `syscard1.pce` `gexpress.pce`(필요한 일부 게임만) | 바로 아래 |
| 새턴 | `sega_101.bin`(일본) `mpr-17933.bin`(북미) `saturn_bios.bin` | 바로 아래 |
| 드림캐스트 | `dc_boot.bin` `dc_flash.bin` | `dc/` |
| NAOMI / NAOMI 2 | `naomi.zip` / `naomi2.zip` | `dc/` |
| 아케이드 | `neogeo.zip` `pgm.zip` 등 보드 BIOS 롬셋 | `fbneo/` |
| Wii U (키 파일) | `keys.txt` (`Wii U keys.txt` `wiiu_keys.txt` 같은 이름도 인식) | `Cemu/` |

## 게임 이름이 정해지는 방식

### 1. 게임 찾기 (게임 DB)

롬마다 아래 순서로 게임 DB에서 게임을 찾습니다. 앞 단계에서 찾으면 거기서 끝납니다. 한글패치 롬은 파일 내용이 바뀌어도 **게임 코드는 그대로**이므로 원본 게임으로 찾아집니다. CRC는 사용하지 않습니다.

1. **게임 코드**: 롬 헤더나 디스크에 들어 있는 고유 코드

   | 기종 | 사용하는 코드 |
   |---|---|
   | SFC | 확장 헤더의 게임 코드 (확장 헤더가 있는 후기 롬만) |
   | 게임보이 컬러 | 헤더의 게임 코드 (컬러 전용·겸용 롬만) |
   | 게임보이 어드밴스 | 헤더의 게임 코드 (예: `BPEE`) |
   | 원더스완 / 원더스완 컬러 | 롬 끝 헤더의 제작사·컬러 표시·게임 번호로 만든 카탈로그 번호 (예: `SWJ-BPRC09`) |
   | 네오지오 포켓 / 네오지오 포켓 컬러 | 헤더의 카탈로그 번호 (예: `0033`) |
   | 닌텐도 64 | 헤더의 게임 코드 (`z64` `v64` `n64` 바이트 순서 자동 처리) |
   | 닌텐도 DS | 헤더의 게임 코드 |
   | 닌텐도 3DS | 프로덕트 코드 |
   | 메가드라이브 | 헤더의 시리얼 |
   | 메가CD · 새턴 · 드림캐스트 | 디스크 헤더의 시리얼 |
   | 플레이스테이션 · 플레이스테이션 2 | SYSTEM.CNF의 실행 파일 이름 (예: `SLPS_012.34`) |
   | PSP | PARAM.SFO의 DISC_ID (예: `ULJM05000`) |
   | PS Vita | param.sfo의 TITLE_ID (예: `PCSG00001`) |
   | 게임큐브 · Wii | 디스크의 게임 ID |
   | Wii U | `meta.xml`의 제품 코드 4자리 (예: `ALZE`) |
   | 플레이스테이션 3 | PARAM.SFO의 TITLE_ID (예: `BLJM60250`, `NPUB30001`) |
   | Xbox | `default.xbe` 인증서의 타이틀 ID |
   | Xbox 360 | `default.xex`(디스크·게임 폴더)나 패키지 헤더의 타이틀 ID (예: `4D5307E6`) |
   | 아케이드 · NAOMI | **파일 이름 = 롬셋 이름** (예: `kof98`). 따라서 아케이드 롬셋은 이름을 바꾸면 안 됩니다 |
   | FC · PC 엔진 · PC 엔진 CD · 마스터 시스템 · 게임 기어 | 코드가 없으므로 이름으로 찾습니다 (3~5단계) |

2. **헤더 제목** (게임보이·게임보이 컬러): 코드가 없는 흑백 게임보이 롬은 헤더의 제목과 버전으로 찾습니다.
3. **롬 안의 제목**: NDS 배너, 3DS SMDH, PSP·PS Vita·PS3 PARAM.SFO, 드림캐스트 디스크 헤더, Wii U `meta.xml`, Xbox `default.xbe`, Xbox 360 `default.xex`의 타이틀 정보(XDBF, 한국어가 있으면 한국어)·패키지 헤더에 적힌 제목이 DB 이름과 같으면 그 게임으로 판단합니다.
4. **파일 이름**: zip이면 안에 든 파일 이름, 그다음 zip 파일 이름을 DB 이름과 대조합니다. `(J)` `[!]` 같은 괄호 태그, 대소문자, 기호, 앞의 `The`는 무시합니다.
5. **비슷한 이름**: 숫자↔로마 숫자(`2` ↔ `II`), `Legend of Zelda, The` 같은 관사 위치, 이름 앞부분 일치(6글자 이상), ` - `나 `: ` 앞의 본제목만으로 다시 찾습니다.

같은 게임이 지역별로 여러 개면 파일 이름의 지역 태그를 보고 고릅니다: `(J)` `(Japan)` `(JP)` → 일본, `(U)` `(USA)` `(US)` → 북미, `(E)` `(Europe)` `(EU)` → 유럽, `(K)` `(Korea)` `(KR)` → 한국, `(W)` `(World)` → 월드.

### 2. 표시할 이름 고르기

홈 화면에 표시되는 이름은 아래 중 **먼저 있는 것**입니다.

1. 직접 바꾼 이름 (게임 메뉴 › **게임 이름 변경**)
2. 게임 DB의 **한글 제목** (나무위키 표기 기준)
3. 롬 안의 제목이 한글이면 그 제목 (한글패치된 NDS·3DS·PSP 등)
4. 게임 DB의 **영문 제목** (괄호 태그를 떼고 `Zelda, The` → `The Zelda`로 정리)
5. 롬 안의 제목 (영문 등)
6. **파일 이름** (확장자 제외, zip이면 zip 파일 이름)

### 게임 DB로 찾지 않는 기종

PC-98, RPG 쯔꾸르 2000/2003, RPG 쯔꾸르 XP/VX/VX Ace는 게임 코드가 없으므로 DB로 찾지 않고 이름을 그대로 사용합니다. 이 기종들도 **게임 이름 변경**으로 바꿀 수 있습니다.

| 기종 | 이름 |
|---|---|
| RPG 쯔꾸르 (폴더) | 게임 폴더 이름 (`RPG_RT.ldb` / `Game.ini`가 있는 폴더) |
| RPG 쯔꾸르 (zip) | zip 파일 이름 |
| PC-98 (일반 폴더) | 게임 폴더 이름 |
| PC-98 (기종 폴더 안) | 디스크·cmd 파일 이름 |

## 박스아트와 미디어

### 박스아트

아래 순서로 찾습니다.

1. **직접 지정한 썸네일**: `/Omega/boxart/<기종>/<파일 이름>.png`. 게임 중 메뉴의 **화면 캡처 후 썸네일 지정**으로 현재 화면을 저장하거나, 같은 이름으로 직접 넣어도 됩니다.
   - `<기종>`: `NES` `SNES` `GB` `GBC` `GBA` `WS` `WSC` `NGP` `NGPC` `PCE` `PCECD` `SMS` `GG` `N64` `NDS` `N3DS` `GENESIS` `SEGACD` `SATURN` `DC` `NAOMI` `NAOMI2` `PS1` `PS2` `PS3` `PSP` `VITA` `GC` `WII` `WIIU` `XBOX` `XBOX360` `ARCADE` `MSX` `PC98` `EASYRPG` `RGSS`
   - `<파일 이름>`: 표시 이름이 아니라 롬 파일 이름(확장자 제외)입니다. 폴더로 된 게임(PC-98·쯔꾸르)은 폴더 이름입니다.
2. **게임 옆 `boxart` / `boxarts` 폴더**: 롬과 같은 폴더에 있으면 그 안에서 롬 파일 이름(또는 zip 안의 파일 이름)과 같은 이미지를 사용합니다. 폴더로 된 게임은 게임 폴더 옆에 두면 됩니다.
3. **스크래퍼가 받은 커버**: `/Omega/media/<시스템>/covers/`
4. **libretro-thumbnails**: 게임 DB로 찾은 게임은 기기가 유휴 상태일 때 백그라운드로 내려받습니다. 게임 옆에 `boxart` 폴더가 있으면 내려받지 않습니다.
5. **롬 안의 아이콘**: 롬에 아이콘이 있으면 사용합니다. NDS·3DS·Wii U·PS Vita는 아이콘이 있으면 libretro-thumbnails를 받지 않고 아이콘을 씁니다.

### 스크래퍼 (ScreenScraper)

[ScreenScraper](https://www.screenscraper.fr)에서 박스아트·3D 박스·스크린샷·타이틀 화면·로고(마키)·영상과 게임 설명을 받아 테마에 표시합니다. 홈 화면 **⋮ › 스크래퍼**에서 켜고 끕니다(기본 켜짐).

- 폴더를 스캔한 뒤 새 게임을 자동으로 받습니다. **지금 스크래핑**, **못 찾은 게임 다시 찾기**로 직접 돌릴 수도 있습니다.
- 받은 파일은 `/Omega/media/<시스템>/<종류>/<게임 파일 이름>.<확장자>`에 저장합니다. `<시스템>`은 ES-DE 시스템 이름입니다(예: `famicom` `sfc` `gba` `n3ds` `psx` `megadrive` `fbneo` `wiiu` `xbox`). 폴더 이름이 ES-DE의 `downloaded_media`와 같으므로(`covers` `3dboxes` `screenshots` `titlescreens` `marquees` `videos`) ES-DE와 그대로 주고받을 수 있습니다.
- 계정은 선택 사항입니다. ScreenScraper 계정을 넣으면 하루 한도와 동시 요청 수가 늘고, 사이트가 비회원을 막을 때도 받을 수 있습니다. 하루 한도를 다 쓰면 멈췄다가 다음 날 이어서 받습니다.
- 게임을 실행하는 동안에는 박스아트 다운로드와 스크래퍼가 멈추고, 게임을 끝내면 다시 시작합니다.

### 영상

테마가 영상을 표시하면 게임 옆 `video` / `videos` 폴더의 `<게임 파일 이름>.mp4`(또는 `-video.mp4`)를 먼저 쓰고, 없으면 스크래퍼가 받은 영상을 씁니다.

## 사용법

### 게임 추가

홈 화면에서 **+**를 누르고 **폴더 추가**(또는 **파일 추가**)를 선택합니다. 추가한 폴더는 하위 폴더까지 찾아 기종별로 정리합니다. 폴더 추가는 파일을 원래 위치에 둔 채로 읽고, **파일 추가**로 가져온 파일은 `/Omega/roms`에 복사됩니다.

### 네트워크 폴더 (삼바)

**+ › 네트워크 폴더 추가**로 NAS나 PC의 공유 폴더(SMB)를 롬 폴더로 추가합니다. 같은 네트워크의 서버를 찾아 서버 → 공유 폴더 → 폴더 순서로 고르며, 찾지 못하면 주소를 직접 넣습니다.

- 파일 하나로 된 게임은 복사하지 않고 네트워크에서 바로 실행합니다.
- 폴더째로 된 게임(PC-98·쯔꾸르 등)은 실행 전에 기기로 복사합니다. zip으로 묶어 두면 복사 없이 바로 실행됩니다.
- 비밀번호는 안드로이드 키스토어로 암호화해 저장하며 백업에 포함하지 않습니다.

### 실행

게임 아이콘을 누르면 됩니다. 해당 기종을 처음 실행할 때 코어를 내려받습니다.

### 게임 중 단축키

단축키 버튼(기본 **SELECT**)을 누른 채로 함께 누릅니다. 키 설정 화면 맨 아래 **단축키** 묶음에서 바꿀 수 있습니다.

| 조합 | 동작 |
|---|---|
| SELECT + START | 메뉴 (컨트롤러의 홈/가이드 버튼도 메뉴) |
| SELECT + R1 | 상태 저장 |
| SELECT + L1 | 상태 불러오기 |
| SELECT + ← / → | 상태 저장 슬롯 변경 |
| SELECT + R2 | 빨리감기 켜기·끄기 |
| SELECT + L2 | 종료 |
| L3 | NDS·3DS 화면 바꾸기 |

조합으로 누른 버튼은 게임에 전달되지 않습니다. SELECT를 짧게 누르면 뗄 때 게임에 전달되고, 0.5초 넘게 누르고 있으면 그때부터 전달됩니다.

### 화면 가상 패드

컨트롤러가 없으면 화면에 기종별 가상 패드가 표시됩니다. 버튼 배치와 이름은 키 설정 화면과 같고, 스틱이 있는 기종은 아날로그 스틱도 표시합니다. 가로·세로 화면 모두 지원합니다.

### 설정

- **전체**: 홈 화면의 **⋮** 메뉴
- **플랫폼**: 기종 폴더의 **⋮** 메뉴
- **게임**: 게임 아이콘을 길게 누르거나 **⋮** 버튼

설정은 전체 › 플랫폼 › 게임 3단계입니다. 게임 설정이 플랫폼보다, 플랫폼 설정이 전체보다 우선합니다.

## 기능

- **라이브러리**: 폴더 일괄 추가, 즐겨찾기, 최근 플레이, 컬렉션, 폴더, 랜덤 게임, 라이브러리에서 제외한 게임 복원
- **키 설정**: 기종별 자동 배치, 버튼별 재지정(스틱·트리거 포함), 이름을 붙인 키셋 저장·불러오기
- **상태 저장**: 1~9번 슬롯에 저장하고, 0번은 자동 세이브 슬롯(불러오기만 가능)입니다. 슬롯마다 화면과 저장 시간을 보여 주며, 압축해서 저장합니다
- **자동 세이브**: 스위치 하나로 종료·백그라운드로 갈 때 저장하고 다음 시작 때 이어 합니다. 기본은 꺼져 있고, 전체·플랫폼·게임별로 켤 수 있습니다. 3DS·PS Vita 같은 고사양 게임은 종료·시작이 느려질 수 있습니다
- **빨리감기**: 기기가 실제로 낸 속도에 맞춰 음정을 유지하는 소리. 1배속보다 느려지면 소리를 늘여서 끊기지 않게 합니다
- **그래픽**: RetroArch GLSL 셰이더 프리셋(전처리 + 화면 효과 2단계), 원래 픽셀 크기로 그리는 CRT/LCD 필터, 코어가 지원하는 최대까지의 내부 해상도 배율, 렌더러 선택(Vulkan 지원 코어는 Vulkan 기본), 게임보이 화면 색, 3DS 정확한 셰이더 곱셈
- **그래픽 드라이버**: 기기 GPU를 알아내 맞는 드라이버만 보여 줍니다. Adreno는 세대별 추천 Turnip 빌드(나머지는 접어 둠), Mali는 MaliSX2 최신 버전. AdrenoTools 형식 zip을 직접 추가할 수도 있습니다. Vulkan 렌더러를 쓰는 코어에만 적용됩니다
- **시스템**: 코어 선택, PS1 BIOS, 네오지오 BIOS, 3DS 모델(New 3DS/구형)과 CPU 클럭, 자동 세이브. 플랫폼·게임 메뉴와 게임 중 메뉴의 **시스템**에서 바꿉니다
- **NDS / 3DS**: 두 화면 배치 직접 조정, 화면 바꾸기 단축키, 보조 디스플레이 출력
- **Wii**: 플랫폼·게임별 컨트롤러 종류 (클래식 컨트롤러 Pro, 눈차크, 가로·세로 Wii 리모컨)
- **Wii U**: 플랫폼 메뉴 › **키 파일 설정**에서 `keys.txt` 추가 (`wud` `wux`용)
- **Xbox**: 내부 해상도 1~4배, 정확도(정확도 우선·균형·속도 우선), 언어(한국어 포함), 비디오 지역
- **Xbox 360**: 내부 해상도 1~8배(기본 1배 = 720p), 본체 언어(한국어 포함)
- **플레이스테이션 3**: 내부 해상도 1~8배(기본 1배 = 720p), 본체 언어(기본 한국어), 결정 버튼(✕/○)
- **PS Vita**: 압축을 풀어 둔 게임 데이터는 다음 실행에 재사용하며, 플랫폼 메뉴의 **캐시 비우기**로 지울 수 있습니다
- **RPG 쯔꾸르 XP/VX/VX Ace**: 게임이 글자 입력을 요청하면 키보드가 자동으로 표시됩니다 (한글·영어)
- **백업**: 세이브 파일과 상태 저장을 구글 드라이브에 백업·복원
- **업데이트**: 앱·코어·게임 DB·셰이더 팩을 GitHub 릴리스에서 업데이트 (코어는 설치된 것만 하루 한 번 확인)
- **테마**: 기본 테마(어두운·밝은)와 [ES-DE](https://es-de.org) 테마. ES-DE 테마는 홈 화면 메뉴의 **테마 받기**로 내려받거나 `/Omega/themes`에 직접 넣습니다. 시스템 뷰·게임 목록 뷰, 효과음, 영상을 지원합니다

## /Omega 폴더

처음 실행할 때 모든 파일 접근 권한을 한 번 요청합니다. 허용하면 사용자 데이터를 내부 저장소의 `/Omega`에 두므로 앱을 지워도 남고, 파일 관리자로 바로 넣고 뺄 수 있습니다. 허용하지 않으면 앱 내부에 저장하며, 나중에 허용하면 그때 `/Omega`로 옮깁니다. `/Omega` 안의 `saves` `states` `system` `boxart`는 롬 폴더로 추가해도 게임으로 찾지 않습니다.

| 폴더 | 내용 |
|---|---|
| `/Omega/system` | BIOS ([BIOS](#bios) 표 참고) |
| `/Omega/saves` | 게임 세이브 |
| `/Omega/states` | 상태 저장 |
| `/Omega/roms` | 앱으로 가져온 롬 |
| `/Omega/boxart/<기종>/<파일 이름>.png` | 직접 지정한 썸네일 |
| `/Omega/media/<시스템>/<종류>` | 스크래퍼가 받은 미디어 (ES-DE `downloaded_media`와 같은 구조) |
| `/Omega/themes` | ES-DE 테마 |
| `/Omega/data` | 라이브러리(`library.db`)와 플레이 기록(`plays.db`) |
| `/Omega/logs` | 실행할 때마다 남는 로그 (`날짜_시간.log.txt`, 최근 10개). 직전 종료 사유(최대 5개)가 함께 남고, 네이티브 크래시는 옆에 `.tombstone<n>.pb`로 저장됩니다. 문제가 생기면 이 파일을 보내 주십시오 |

## 게임 DB

`data/gamedb.sqlite`는 `tools/gamedb/build_gamedb.py`가 `data/gamedb/`의 원천 자료로 생성하며, 저장소에는 커밋하지 않습니다. APK에도 포함하지 않습니다. CI가 매번 빌드해 바뀌었을 때만 [`gamedb`](https://github.com/sinjunyoung/Omega/releases/tag/gamedb) 릴리스에 올리고, Omega는 처음 실행할 때 내려받아 계속 최신 상태로 유지합니다.

DB에는 게임 코드·이름, 한글 제목, 개발사, 유통사, 발매 연도, 장르가 들어 있습니다.

## 빌드

- Android NDK와 CMake 3.22.1이 설치된 Android Studio
- arm64-v8a 전용 (CI는 에뮬레이터 스모크 테스트용으로 x86_64도 빌드)
- Omega 빌드 코어(`cores/`)는 `cores` 워크플로가 빌드해 `cores` 릴리스에 올립니다. APK에는 포함되지 않습니다

`main`에 push할 때마다 앱을 빌드하고 x86_64 에뮬레이터에서 실행해 보며, 스모크 테스트를 통과하면 APK를 `nightly` 프리릴리스로 올립니다. `v*` 태그를 push하면 릴리스 APK를 빌드합니다. 업데이트가 덮어 설치되도록 저장소의 `keystore/debug.keystore`로 서명합니다.

윈도우에서 `adb`가 `PATH`에 있으면 `tools\deploy.bat`이 연결된 기기에 최신 나이틀리를 설치하고 로그를 받아옵니다.

### 스레드 규칙 (개발)

- **코어 스레드** (`emulation/CoreThread`): 모든 코어는 앱이 살아 있는 동안 하나뿐인 `OmegaCore` 스레드에서 로드·실행·언로드됩니다. 코어를 부르는 작업(상태 저장, 디스크, 옵션, 자동 세이브)은 이 스레드의 큐로 보내며, 큐는 순서대로 돌고 프레임 사이에도 처리됩니다. 다음 게임의 로드는 앞 게임의 종료 뒤에 실행됩니다
- **네이티브 호출**: `LibretroNative` 주석에 코어 스레드 전용과 어느 스레드에서나 되는 호출(화면 surface·배치, 필터·셰이더, 입력)이 나뉘어 있습니다. 다른 스레드에서 부르는 호출은 `LibretroCore`가 읽기 잠금으로 감싸서, 언로드가 진행 중인 호출을 기다린 뒤 호스트를 해제합니다. 코어 스레드 전용 호출을 다른 데서 부르면 로그에 한 번 남습니다
- **게임 시작**: `ui/game/GameRun`의 상태 머신(대기 → 준비 → 로딩 → 실행 / 실패)이 순서를 정하고, 상태가 바뀔 때마다 로그를 남깁니다. 화면은 상태를 그리기만 합니다
- **파일·DB**: 파일이나 DB를 읽고 쓰는 Store(`RomMetadataStore`, `PlayStatsStore`, `StateStore`, `ThumbnailStore`, `IconStore`, `HomeLayoutStore`, `GameMarksStore`)는 메인 스레드에서 부르지 않습니다. `plays.db`는 전용 스레드 하나(`PlayStatsStore.later`·`io`), 홈 레이아웃·marks 파일도 직렬 스레드 하나에서 순서대로 씁니다. SharedPreferences로 된 설정 Store는 어디서나 됩니다. 예외는 `marks.json`(앱 내부 저장소의 작은 파일)을 홈 화면을 만들 때 한 번 읽는 것뿐입니다

## 라이선스

Omega는 [GNU General Public License v3.0](LICENSE)을 따릅니다.

`cores/`의 에뮬레이터 소스는 각자의 라이선스를 따릅니다. 함께 포함된 외부 코드: [libchdr](https://github.com/rtissera/libchdr) (BSD-3-Clause), [libadrenotools](https://github.com/bylaws/libadrenotools) (BSD-2-Clause), [volk](https://github.com/zeux/volk) (MIT). 셰이더 프리셋은 [libretro/glsl-shaders](https://github.com/libretro/glsl-shaders)에서 실행 중에 내려받습니다.
