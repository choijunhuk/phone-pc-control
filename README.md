# Phone PC Control

Android에서 본인 Mac·Windows PC의 화면을 보고 터치패드·키보드로 조작하는 원격제어 앱입니다.

**현재 버전: 0.1.0-alpha.1.** 기본 화면 제어와 승인한 프로그램 실행을 구현했습니다. 게임 고속 스트리밍은 별도 Sunshine/Moonlight를 사용하는 동반 앱 경로이며, 가상 확장 디스플레이는 별도 OS 도구가 필요합니다. 전체 기획의 통합 완료 버전은 아닙니다.

## 다운로드와 시작

[다운로드 페이지](https://github.com/choijunhuk/phone-pc-control/releases/tag/v0.1.0-alpha.1)에서 Android APK와 PC용 패키지를 받습니다. 비공개 저장소이므로 GitHub 로그인이 필요합니다.

| 기기 | 파일 |
| --- | --- |
| Android 8 이상 | `app-release.apk` (앱 서명, 디버그 아님) |
| Mac (Apple Silicon) | `PhonePC-v0.1.0-alpha.1-macos.dmg` (Java 포함, Apple 서명·공증 없음) |
| Windows x64 | `PhonePC-v0.1.0-alpha.1-windows.zip` (Java 포함, 코드 서명 없음) |

PC 호스트 실행 → Android 컴퓨터 추가 → PC 주소·인증서 지문·만료 코드 입력 → PC에서 승인 → 연결. 첫 버전은 수동 등록이며 QR은 후속 작업입니다. 자세한 내용은 [설치·연결 안내](docs/installation.md)에 있습니다.

## 구현된 기능

- HTTPS 인증서 고정 검증, PC 승인 등록, 암호화된 휴대폰 자격정보, PC 기기 차단.
- 모니터 선택·JPEG 원격 화면, 상대 터치패드와 직접 터치, 클릭·드래그·두 손가락 스크롤.
- 한글 등 확정 문자열 전송(PC 클립보드 임시 사용), 특수키와 수정키.
- PC가 허용한 터미널·Claude Code·로컬 앱/게임 실행.
- 화면 우선 UI, 접히는 도구, 화질/갱신 속도, 실행 버튼 숨김, 기본 화면 캡처 차단 설정.
- PC 입력/앱 실행 권한 저장, 인증서 재설정·재등록 안내.
- Moonlight 실행/설치 바로가기와 외부 가상 모니터 추가 후 목록 새로고침.

## 게임·확장 화면·외부 연결

[설정 안내](docs/companions.md)에 Sunshine/Moonlight, Mac DeskPad, Windows Virtual Display Driver, 사설망 연결 순서를 정리했습니다. 이 앱은 이들의 스트리밍·드라이버 기능을 내장하지 않습니다. 일반 JPEG 화면을 고속 게임 스트리밍으로 표시하지 않습니다. Mac Sunshine 게임패드 등 OS별 제약은 안내를 확인하세요.

직접 구현하지 않은 부분: QR 등록, 내장 오디오·게임패드·고속 비디오·가상 디스플레이 생성, 별도 PTY 터미널, 자동 외부 중계·자동 업데이트. 해당 항목은 전체 기획에 유지합니다. 현재 Claude는 PC의 실제 터미널 창으로 조작합니다.

## 빌드와 검증

```sh
./host/build.sh --self-test
cd android
./gradlew :app:assembleDebug :app:protocolSelfTest :app:lintDebug
```

JDK 17, Android SDK 36 필요. `tools/package-host.sh`(Mac), `tools/package-host.ps1`(Windows)로 Java를 포함한 호스트를 만듭니다. macOS 패키지 내부 버전은 jpackage 제약 때문에 `1.0.0`, 공개 버전은 `0.1.0-alpha.1`입니다.

에뮬레이터에 APK를 설치한 뒤 `python3 integration/smoke_android.py`를 실행하면 실제 Android 앱과 loopback HTTPS 호스트 사이의 등록·화면·입력·실행·재접속을 확인합니다. 호스트는 테스트 대역이며 실제 PC를 캡처하거나 조작하지 않습니다. `ADB` 환경변수로 ADB 경로를 지정할 수 있습니다.

[검증 기록](docs/verification.md) · [제품 상세 계획](docs/product-experience.md) · [프로토콜](docs/protocol.md) · [초기 기획](.omx/plans/phone-pc-control.md)
