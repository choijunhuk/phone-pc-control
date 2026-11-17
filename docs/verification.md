# 검증 기록 — 0.1.0-alpha.1

완료 증거와 계획/미실시를 구분한다. 현재는 개발 알파이며 전체 통합 제품 완료를 뜻하지 않는다.

| 검사 | 상태 | 증거/범위 |
| --- | --- | --- |
| Java 호스트 컴파일·loopback HTTPS self-test | PASS | `./host/build.sh --self-test`: 등록, TLS pin, 인증, 입력 검증, lease, 차단, 자격정보·설정 저장, 인증서 재설정 |
| Android Debug 빌드·lint | PASS | `:app:assembleDebug :app:lintDebug` |
| Android 순수 Java 프로토콜 테스트 | PASS | `:app:protocolSelfTest`: 주소/지문/터치 좌표·상대 이동 값 |
| Android APK → HTTPS 호스트 통합 | PASS | API36 ARM64 에뮬레이터: 등록·화면 수신·클릭·허용 실행·설정·연결 해제·저장 정보 재접속. 테스트용 Desktop 구현 사용 |
| macOS 호스트 DMG 생성·첫 실행 | PASS | Java/keytool 포함, hdiutil verify VALID. 새 환경 3회 실행 및 GitHub 배포 DMG 새 실행 → 인증서 검증을 켠 HTTPS 요청이 HTTP401 반환 |
| Android signed Release 빌드·검사 | PASS | 전용 RSA3072 키의 v2 서명, debuggable=false 확인. GitHub 배포 APK를 내려받아 API36 에뮬레이터에 설치 후 동일 통합 테스트 통과 |
| GitHub Actions Mac·Windows·Android | PASS | [CI 44030747581](https://github.com/choijunhuk/phone-pc-control/actions/runs/44030747581): Mac·Windows 호스트 테스트/패키징, Android build/lint, x86 API35 에뮬레이터 통합 4 jobs PASS |
| 실제 Mac 화면 캡처 | PASS | `integration/NativeCaptureSmoke.java`: 실제 Swing 테스트 창이 AWT JPEG에 포함됨 확인. 이미지 저장·키/마우스 입력 없음 |
| 실제 PC 키/한글 입력 | NOT_RUN | 입력·클립보드·권한 조합은 실물 데스크톱에서 별도 검증 필요 |
| 실제 Galaxy/Android 휴대폰 | NOT_RUN | 연결된 실물 기기 없음 |
| 실제 Windows 설치/실행 | NOT_RUN | CI 빌드·headless 통과와 Windows 데스크톱 수락은 구분 |
| Sunshine/Moonlight 게임·오디오·패드 | NOT_RUN | 앱에는 동반 앱 실행/설치 안내만 통합 |
| DeskPad/VDD 확장 화면 전체 경로 | NOT_RUN | 가상 모니터 생성은 외부 도구가 제공 |
| 외부 사설망·Wi-Fi/LTE 전환 | NOT_RUN | 설치 경로 안내, 네트워크 검증 별도 |

## 알려진 제약

기본 화면은 순차 JPEG 요청이며 2/4/8fps 설정은 요청 목표값이다. 네트워크·캡처 지연을 포함한 실제 갱신률이나 입력 지연을 보장하지 않는다. 게임용 고속 영상은 동반 앱 경로로 분리했다.

문자 전송은 PC 클립보드에 임시로 텍스트를 넣고 붙여넣는다. 기존 텍스트는 가능한 경우 복구하되, 텍스트 외 데이터가 있으면 덮어쓰지 않고 거절한다. 붙여넣기가 막힌 터미널·보안 화면에서 동작을 보장하지 않는다.

macOS 화면 기록/손쉬운 사용 권한, Windows UAC 보안 데스크톱, 잠금 화면, 관리자 창은 플랫폼 제약이다. 캡처 권한이 없을 때 OS가 검은 화면을 반환하면 자동 판별이 불완전할 수 있다.

TLS SAN은 첫 호스트 실행 시 주소로 생성한다. 주소가 바뀌면 호스트의 인증서 재설정 → 앱 재시작 → 새 지문 확인 및 재등록 절차를 거친다. 재설정은 기존 자격정보를 보호된 백업에 보관하고 활성 등록을 초기화한다.

앱 서명 키는 저장소 밖에서 생성·보관하며 GitHub의 암호화된 저장소 secrets로 릴리스 빌드에 전달한다. 개인 키·비밀번호는 저장소에 커밋하지 않는다. Apple Developer ID 공증/Windows Authenticode 서명은 수행하지 않았다.

## 배포 파일 검증

[릴리스 워크플로 44031696085](https://github.com/choijunhuk/phone-pc-control/actions/runs/44031696085) PASS. [다운로드](https://github.com/choijunhuk/phone-pc-control/releases/tag/v0.1.0-alpha.1)에서 파일을 다시 받아 GitHub digest와 대조했다. APK 서명 인증서는 보관된 릴리스 키와 일치한다. Windows ZIP 안의 PhonePC.exe·Java·keytool PE 파일 존재를 확인했다. 실제 Windows GUI 실행과는 별도 증거다.

| 파일 | SHA-256 |
| --- | --- |
| app-release.apk | 9d242bfec2d05529de295131b6217fe071de038603b1155543b3961c754456b8 |
| PhonePC-v0.1.0-alpha.1-macos.dmg | a1c2c917ea4903e7e31bb1754c5940ab8f9c05e30f2803946df74a029406ba27 |
| PhonePC-v0.1.0-alpha.1-windows.zip | eff91616d2decd9bf56b1ebcb97624e54cb6724d248f877ef58207ce1c5623de |

SHA256SUMS.txt도 릴리스에 첨부했다. 다운로드 파일 3개와 체크섬 파일까지 네 파일의 GitHub digest 대조를 통과했다.
